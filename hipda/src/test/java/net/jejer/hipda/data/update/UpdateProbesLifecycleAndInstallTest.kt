package net.jejer.hipda.data.update

import android.app.Application
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import mockwebserver3.SocketHandler
import net.jejer.hipda.di.UpdateModule
import okhttp3.Interceptor
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import okio.BufferedSink
import okio.buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    shadows = [
        TestPackageManagerShadow::class,
        TestPackageParserShadow::class,
        TestPackageInstallerShadow::class,
        TestPackageInstallerSessionShadow::class,
    ],
)
class UpdateProbesLifecycleAndInstallTest {

    private lateinit var app: Application
    private lateinit var server: MockWebServer
    private lateinit var updatesDir: File
    private val scopes = mutableListOf<CoroutineScope>()
    private val clients = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
        app = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(app)
        app.getSharedPreferences(DefaultUpdateController.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        updatesDir = updatesDirFor(app).apply {
            deleteRecursively()
            mkdirs()
        }
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        scopes.clear()
        clients.forEach { client ->
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
        clients.clear()
        server.close()
        updatesDir.deleteRecursively()
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
    }

    private fun forwardingClient(): OkHttpClient =
        UpdateModule.provideUpdateOkHttpClient().newBuilder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val forwardedUrl = req.url.newBuilder()
                        .scheme("http")
                        .host(server.hostName)
                        .port(server.port)
                        .build()
                    chain.proceed(req.newBuilder().url(forwardedUrl).build())
                },
            )
            .build()
            .also(clients::add)

    private fun newScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.IO).also(scopes::add)

    private fun makeManifestJson(
        versionCode: Int = 600,
        bytes: ByteArray = "apk-content-v600".encodeToByteArray(),
        apkUrl: String = TEST_APK_URL,
        shaOverride: String? = null,
        sizeOverride: Long? = null,
    ): String {
        val sha = shaOverride ?: sha256Hex(bytes)
        val sz = sizeOverride ?: bytes.size.toLong()
        return """{"versionCode":$versionCode,"versionName":"0.6.0","apkUrl":"$apkUrl","sha256":"$sha","size":$sz,"notes":"更新说明","minSdk":26}"""
    }

    private fun newController(
        clockMs: () -> Long = { 1_700_000_000_000L },
        scope: CoroutineScope = newScope(),
        client: OkHttpClient = forwardingClient(),
    ): DefaultUpdateController = DefaultUpdateController(
        context = app,
        httpClient = client,
        clockMs = clockMs,
        scope = scope,
    )

    private fun clearUpdatesDir() {
        updatesDir.listFiles().orEmpty().forEach { it.deleteRecursively() }
    }

    // -------------------------------------------------------------------------
    // P4: 24h 上限（含失败计入、时钟回拨、进程重启持久化、忽略版本、请求批数上限）
    // -------------------------------------------------------------------------

    @Test
    fun probe_autoCheck_24hCap_failedAttemptCounts_clockRollback_processRestart() = runBlocking {
        val clock = AtomicLong(1_700_000_000_000L)
        val dayMs = 24L * 60L * 60L * 1000L
        val manifestRequests = AtomicInteger(0)
        val apkRequests = AtomicInteger(0)
        val apkBytes = "apk-600".encodeToByteArray()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.target.endsWith("update.json")) {
                    when (manifestRequests.incrementAndGet()) {
                        1 -> MockResponse.Builder().code(500).body("server error").build()
                        2 -> MockResponse.Builder().code(200).body(makeManifestJson(versionCode = 600, bytes = apkBytes)).build()
                        3 -> MockResponse.Builder().code(200).body(makeManifestJson(versionCode = 600, bytes = apkBytes)).build()
                        else -> MockResponse.Builder().code(200).body(makeManifestJson(versionCode = 601, bytes = apkBytes)).build()
                    }
                } else {
                    apkRequests.incrementAndGet()
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                }
            }
        }

        // 1. 首次自动检查失败（500）也要记录时间，且保持 Idle
        val c1 = newController(clockMs = { clock.get() })
        c1.autoCheckOnLaunch()
        awaitCondition { manifestRequests.get() == 1 }
        delay(60L)
        assertEquals(UpdateState.Idle, c1.state.value)
        assertEquals(1, manifestRequests.get())

        // 2. 24h - 1ms 内再调 5 次 + 10 路并发 -> 仍为 1 次
        clock.addAndGet(dayMs - 1L)
        repeat(5) { c1.autoCheckOnLaunch() }
        (1..10).map { async(Dispatchers.Default) { c1.autoCheckOnLaunch() } }.awaitAll()
        delay(80L)
        assertEquals(1, manifestRequests.get())

        // 3. 模拟进程重启（新建 Controller 实例共享同一 SharedPreferences），仍在 24h 内 -> 0 新增请求
        val cRestartSameWindow = newController(clockMs = { clock.get() })
        cRestartSameWindow.autoCheckOnLaunch()
        delay(60L)
        assertEquals(1, manifestRequests.get())

        // 4. 时钟回拨（当前时间早于记录时间）-> 视为过期，发起第 2 次请求，得到 Available(600)
        clock.set(1_699_000_000_000L)
        val cRollback = newController(clockMs = { clock.get() })
        cRollback.autoCheckOnLaunch()
        val avail600 = withTimeout(5_000) {
            cRollback.state.first { it is UpdateState.Available }
        } as UpdateState.Available
        assertEquals(600, avail600.manifest.versionCode)
        assertEquals(2, manifestRequests.get())
        assertEquals("未点更新前 APK 请求数必须为 0", 0, apkRequests.get())

        // 5. 忽略 600 后重启进程，再推进 24h+1ms 自动检查仍返回 600 -> 保持 Idle
        cRollback.ignoreCurrent()
        assertEquals(UpdateState.Idle, cRollback.state.value)
        delay(60L)

        clock.addAndGet(dayMs + 1L)
        val cAfterIgnore = newController(clockMs = { clock.get() })
        cAfterIgnore.autoCheckOnLaunch()
        awaitCondition { manifestRequests.get() == 3 }
        delay(60L)
        assertEquals(UpdateState.Idle, cAfterIgnore.state.value)

        // 6. 再推进 24h（精确到达 +24h），服务端升到 601 -> Available(601)
        clock.addAndGet(dayMs)
        cAfterIgnore.autoCheckOnLaunch()
        val avail601 = withTimeout(5_000) {
            cAfterIgnore.state.first { it is UpdateState.Available }
        } as UpdateState.Available
        assertEquals(601, avail601.manifest.versionCode)
        assertEquals(4, manifestRequests.get())
        assertEquals(0, apkRequests.get())
    }

    @Test
    fun probe_requestBatchCounts_and_autoVsManualOverlap_and_ignoreBehavior() = runBlocking {
        val apkBytes = "apk-payload-batch".encodeToByteArray()
        val firstAutoGate = CountDownLatch(1)
        val firstAutoArrived = CountDownLatch(1)
        val reqLog = CopyOnWriteArrayList<String>()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                reqLog.add(request.target)
                return when {
                    request.target.endsWith("update.json") && reqLog.count { it.endsWith("update.json") } == 1 -> {
                        firstAutoArrived.countDown()
                        firstAutoGate.await(5, TimeUnit.SECONDS)
                        MockResponse.Builder().code(200).body(makeManifestJson(versionCode = 599, bytes = apkBytes)).build()
                    }
                    request.target.endsWith("update.json") -> {
                        MockResponse.Builder().code(200).body(makeManifestJson(versionCode = 600, bytes = apkBytes)).build()
                    }
                    else -> {
                        MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                    }
                }
            }
        }

        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val c = newController()

        // 自动检查在途时调 5 路并发 checkNow() -> 取消自动检查，并发手动只发 1 次请求
        c.autoCheckOnLaunch()
        assertTrue(firstAutoArrived.await(5, TimeUnit.SECONDS))
        (1..5).map { async(Dispatchers.Default) { c.checkNow() } }.awaitAll()

        val avail = withTimeout(5_000) { c.state.first { it is UpdateState.Available } } as UpdateState.Available
        assertEquals(600, avail.manifest.versionCode)
        assertEquals(2, reqLog.count { it.endsWith("update.json") })
        assertEquals(0, reqLog.count { !it.endsWith("update.json") })

        // 并发 startUpdate() -> update.json 0 次 + APK 1 次
        (1..3).map { async(Dispatchers.Default) { c.startUpdate() } }.awaitAll()
        withTimeout(5_000) { c.state.first { it is UpdateState.NeedsInstallPermission } }
        firstAutoGate.countDown()
        delay(80L)
        assertTrue(c.state.value is UpdateState.NeedsInstallPermission)

        // NeedsInstallPermission 期间调 checkNow() 和 autoCheckOnLaunch() -> 0 新增请求
        val countBefore = reqLog.size
        c.checkNow()
        c.autoCheckOnLaunch()
        delay(60L)
        assertEquals(countBefore, reqLog.size)
        assertEquals(1, reqLog.count { !it.endsWith("update.json") })
    }

    // -------------------------------------------------------------------------
    // P5: 下载异常（慢速进度、断流、多发字节、Content-Length 不符、HTTP 206、cancel 竞态、重建）
    // -------------------------------------------------------------------------

    @Test
    fun probe_download_slowStreamProgress_streamBreak_oversize_contentLengthMismatch() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val payload = ByteArray(1024 * 600) { (it % 251).toByte() } // 600 KiB
        val sha = sha256Hex(payload)
        val manifest = makeManifestJson(versionCode = 600, bytes = payload, shaOverride = sha)

        // 1) 慢速分块：确认进度节流更新且最终进入 NeedsInstallPermission
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    object : MockResponseBody {
                        override val contentLength: Long = payload.size.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            var offset = 0
                            while (offset < payload.size) {
                                val step = minOf(8192, payload.size - offset)
                                sink.write(payload, offset, step)
                                sink.flush()
                                offset += step
                            }
                        }
                    },
                )
                .build(),
        )
        val c1 = newController()
        val observed = CopyOnWriteArrayList<UpdateState>()
        val collectJob = launch { c1.state.collect { observed.add(it) } }
        c1.checkNow()
        withTimeout(5_000) { c1.state.first { it is UpdateState.Available } }
        c1.startUpdate()
        withTimeout(5_000) { c1.state.first { it is UpdateState.NeedsInstallPermission } }
        collectJob.cancel()
        val downloadingStates = observed.filterIsInstance<UpdateState.Downloading>()
        assertTrue("Expected throttled Downloading states > 1 and < 75, got ${downloadingStates.size}", downloadingStates.size in 2..74)
        assertEquals(payload.size.toLong(), downloadingStates.last().downloadedBytes)
        clearUpdatesDir()

        // 2) 中途断流（声明完整 Content-Length 但只写 1024 字节后关闭 socket）-> Failed(Download) 且无残留
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Length", payload.size.toString())
                .body(Buffer().write(payload.copyOfRange(0, 1024)))
                .onResponseBody(SocketEffect.CloseSocket())
                .build(),
        )
        val cBreak = newController()
        cBreak.checkNow()
        withTimeout(5_000) { cBreak.state.first { it is UpdateState.Available } }
        cBreak.startUpdate()
        val breakState = withTimeout(5_000) { cBreak.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Download, breakState.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // 3) Content-Length 小于 manifest.size（干净短包 EOF）-> Failed(Verification) 且无残留
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(payload.copyOfRange(0, 1024))).build())
        val cShort = newController()
        cShort.checkNow()
        withTimeout(5_000) { cShort.state.first { it is UpdateState.Available } }
        cShort.startUpdate()
        val shortState = withTimeout(5_000) { cShort.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, shortState.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // 4) 服务器发送多于 size（chunked 流 10 MiB，无 Content-Length）-> 超出处立刻中止 -> Failed(Verification) 且无残留
        val writtenByServer = AtomicLong(0L)
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    object : MockResponseBody {
                        override val contentLength: Long = -1L
                        override fun writeTo(sink: BufferedSink) {
                            val chunk = ByteArray(16 * 1024) { 0x55 }
                            repeat(640) {
                                sink.write(chunk)
                                sink.flush()
                                writtenByServer.addAndGet(chunk.size.toLong())
                            }
                        }
                    },
                )
                .build(),
        )
        val cOver = newController()
        cOver.checkNow()
        withTimeout(5_000) { cOver.state.first { it is UpdateState.Available } }
        cOver.startUpdate()
        val overState = withTimeout(5_000) { cOver.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, overState.failure)
        assertTrue("Expected early abort well below 10 MiB, server wrote ${writtenByServer.get()}", writtenByServer.get() < 5L * 1024L * 1024L)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // 5) Content-Length 声明大于 manifest.size -> 直接中止 -> Failed(Verification)
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Length", (payload.size + 10).toString())
                .body(Buffer().write(payload + ByteArray(10)))
                .build(),
        )
        val cClOver = newController()
        cClOver.checkNow()
        withTimeout(5_000) { cClOver.state.first { it is UpdateState.Available } }
        cClOver.startUpdate()
        val clOverState = withTimeout(5_000) { cClOver.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, clOverState.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())
    }

    @Test
    fun probe_download_http206PartialContent_partialBody_mustFailAsDownloadError() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val fullBytes = "full-apk-bytes-for-206-probe".encodeToByteArray()
        val manifest = makeManifestJson(versionCode = 600, bytes = fullBytes)

        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Range", "bytes 0-9/${fullBytes.size}")
                .body(Buffer().write(fullBytes.copyOfRange(0, 10)))
                .build(),
        )
        val cPartial = newController()
        cPartial.checkNow()
        withTimeout(5_000) { cPartial.state.first { it is UpdateState.Available } }
        cPartial.startUpdate()
        val s1 = withTimeout(5_000) { cPartial.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals("HTTP 206 partial content must fail with Download (HTTP error), not Verification", UpdateFailure.Download, s1.failure)
    }

    @Test
    fun probe_download_http206PartialContent_matchingLength_mustBeRejected() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val fullBytes = "full-apk-bytes-for-206-probe".encodeToByteArray()
        val manifest = makeManifestJson(versionCode = 600, bytes = fullBytes)

        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Range", "bytes 0-${fullBytes.size - 1}/${fullBytes.size * 2}")
                .body(Buffer().write(fullBytes))
                .build(),
        )
        val cFull206 = newController()
        cFull206.checkNow()
        withTimeout(5_000) { cFull206.state.first { it is UpdateState.Available } }
        cFull206.startUpdate()
        val terminal2 = withTimeout(5_000) {
            cFull206.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("HTTP 206 must be rejected instead of proceeding to $terminal2", terminal2 is UpdateState.Failed)
        assertEquals(UpdateFailure.Download, (terminal2 as UpdateState.Failed).failure)
    }

    @Test
    fun probe_download_cancelRacingWithCompletion_and_activityRecreation() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val payload = ByteArray(16 * 1024) { 0x2A }
        val manifest = makeManifestJson(versionCode = 600, bytes = payload)
        val firstChunkWritten = CountDownLatch(1)
        val releaseFinalChunk = CountDownLatch(1)

        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .body(
                    object : MockResponseBody {
                        override val contentLength: Long = payload.size.toLong()
                        override fun writeTo(sink: BufferedSink) {
                            sink.write(payload, 0, 8192)
                            sink.flush()
                            firstChunkWritten.countDown()
                            releaseFinalChunk.await(5, TimeUnit.SECONDS)
                            runCatching {
                                sink.write(payload, 8192, payload.size - 8192)
                                sink.flush()
                            }
                        }
                    },
                )
                .build(),
        )

        val c = newController()
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        assertTrue(firstChunkWritten.await(5, TimeUnit.SECONDS))

        // 模拟 Activity 重建：旧收集者取消，新收集者在下载中接管并收到后续状态
        val oldUiStates = CopyOnWriteArrayList<UpdateState>()
        val oldUiJob = launch { c.state.collect { oldUiStates.add(it) } }
        awaitCondition { oldUiStates.any { it is UpdateState.Downloading } }
        oldUiJob.cancel()
        assertTrue("Recreated UI must still observe Downloading", c.state.value is UpdateState.Downloading)

        // 同时触发 cancel() 与释放末包完成
        c.cancel()
        releaseFinalChunk.countDown()
        awaitCondition { updatesDir.list().orEmpty().none { it.endsWith(".part") } }
        delay(80L)
        assertEquals(UpdateState.Idle, c.state.value)
        assertTrue("Cancelled download must not leave .part", updatesDir.list().orEmpty().none { it.endsWith(".part") })
    }

    @Test
    fun probe_download_cancelThenImmediateRestart_doesNotDeleteNewPartFile() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val payload = ByteArray(16 * 1024) { 0x3C }
        val manifest = makeManifestJson(versionCode = 600, bytes = payload)
        val dl1Started = CountDownLatch(1)
        val dl1Release = CountDownLatch(1)
        val dlCount = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.target.endsWith("update.json")) {
                    MockResponse.Builder().code(200).body(manifest).build()
                } else if (dlCount.incrementAndGet() == 1) {
                    MockResponse.Builder()
                        .code(200)
                        .body(
                            object : MockResponseBody {
                                override val contentLength: Long = payload.size.toLong()
                                override fun writeTo(sink: BufferedSink) {
                                    sink.write(payload, 0, 4096)
                                    sink.flush()
                                    dl1Started.countDown()
                                    dl1Release.await(3, TimeUnit.SECONDS)
                                    runCatching {
                                        sink.write(payload, 4096, payload.size - 4096)
                                        sink.flush()
                                    }
                                }
                            },
                        )
                        .build()
                } else {
                    MockResponse.Builder().code(200).body(Buffer().write(payload)).build()
                }
            }
        }

        val c = newController()
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        assertTrue(dl1Started.await(5, TimeUnit.SECONDS))

        c.cancel()
        dl1Release.countDown()
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        val endState = withTimeout(5_000) {
            c.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("Expected NeedsInstallPermission after cancel+restart, got $endState", endState is UpdateState.NeedsInstallPermission)
    }

    // -------------------------------------------------------------------------
    // P6: ApkVerifier API 28-29 signingInfo=null 回退禁止 & 全量校验反例（通过 Robolectric shadow）
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [28])
    fun probe_apkVerifier_api28SigningInfoNullWithLegacySignatures_mustFailAndDeleteFile() = runBlocking {
        assertApi28Or29SigningInfoNullMustFail(28)
    }

    @Test
    @Config(sdk = [29])
    fun probe_apkVerifier_api29SigningInfoNullWithLegacySignatures_mustFailAndDeleteFile() = runBlocking {
        assertApi28Or29SigningInfoNullMustFail(29)
    }

    @Suppress("DEPRECATION")
    private suspend fun assertApi28Or29SigningInfoNullMustFail(sdkInt: Int) {
        val payload = "fake-apk-verifier-test".encodeToByteArray()
        val manifest = makeManifestJson(versionCode = 600, bytes = payload)
        val validSig = createTestSignature(primary = true)
        TestPackageManagerShadow.archiveSignatures = arrayOf(validSig)
        TestPackageManagerShadow.installedSignatures = arrayOf(validSig)
        TestPackageManagerShadow.forceNullSigningInfoWithLegacyFilled = true

        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(payload)).build())

        val c = newController()
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        val fail = withTimeout(5_000) { c.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals("API $sdkInt with null signingInfo must fail verification", UpdateFailure.Verification, fail.failure)
        assertFalse("Failed APK must be deleted", File(updatesDir, "600.apk").exists())
        val expectedFlags = (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong()
        assertTrue(TestPackageManagerShadow.archiveFlagsSeen.all { it == expectedFlags })
    }

    @Test
    @Config(sdk = [33])
    fun probe_apkVerifier_versionCodeMajor_wrongPackage_mismatchSigners_and_api33Flags() {
        val apkFile = File(updatesDir, "600.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val manifest = UpdateManifest(600, "0.6.0", TEST_APK_URL, "a".repeat(64), 3L, "n")
        val sigA = createTestSignature(primary = true)
        val sigB = createTestSignature(primary = false)

        // 1. versionCodeMajor != 0 (longVersionCode = (1L shl 32) or 600L)
        TestPackageManagerShadow.archivePackageName = TEST_PACKAGE_NAME
        TestPackageManagerShadow.archiveLongVersionCode = (1L shl 32) or 600L
        TestPackageManagerShadow.archiveSignatures = arrayOf(sigA)
        TestPackageManagerShadow.installedSignatures = arrayOf(sigA)
        assertFalse(verifyApkArchive(app, apkFile, manifest))

        // 2. 多签名子集不相等（[sigA, sigB] vs [sigA]）且 API 33 仅传 GET_SIGNING_CERTIFICATES
        TestPackageManagerShadow.archiveFlagsSeen.clear()
        TestPackageManagerShadow.archiveLongVersionCode = 600L
        TestPackageManagerShadow.archiveSignatures = arrayOf(sigA, sigB)
        TestPackageManagerShadow.installedSignatures = arrayOf(sigA)
        assertFalse(verifyApkArchive(app, apkFile, manifest))
        assertEquals(listOf(PackageManager.GET_SIGNING_CERTIFICATES.toLong()), TestPackageManagerShadow.archiveFlagsSeen.toList())

        // 3. 错误包名、降级版本（<= 503）、archive=null
        TestPackageManagerShadow.archiveSignatures = arrayOf(sigA)
        TestPackageManagerShadow.archivePackageName = "com.evil.pkg"
        assertFalse(verifyApkArchive(app, apkFile, manifest))

        TestPackageManagerShadow.archivePackageName = TEST_PACKAGE_NAME
        TestPackageManagerShadow.archiveLongVersionCode = 503L
        assertFalse(verifyApkArchive(app, apkFile, UpdateManifest(503, "0.5.3", TEST_APK_URL, "a".repeat(64), 3L, "n")))

        TestPackageManagerShadow.returnNullArchive = true
        assertFalse(verifyApkArchive(app, apkFile, manifest))
    }

    @Test
    @Config(sdk = [26])
    @Suppress("DEPRECATION")
    fun probe_apkVerifier_api26_usesLegacySignaturesAndFlag() {
        val apkFile = File(updatesDir, "600.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val manifest = UpdateManifest(600, "0.6.0", TEST_APK_URL, "a".repeat(64), 3L, "n", minSdk = 26)
        val sig = createTestSignature(primary = true)
        TestPackageManagerShadow.archiveSignatures = arrayOf(sig)
        TestPackageManagerShadow.installedSignatures = arrayOf(sig)
        assertTrue(verifyApkArchive(app, apkFile, manifest))
        assertEquals(listOf(PackageManager.GET_SIGNATURES.toLong()), TestPackageManagerShadow.archiveFlagsSeen.toList())
    }

    // -------------------------------------------------------------------------
    // P7: 安装回调（迟到旧 sessionId、重复广播、缺 EXTRA_INTENT、进程重启后回调、PendingIntent/Session）
    // -------------------------------------------------------------------------

    @Test
    fun probe_installCallbacks_staleSession_missingExtraIntent_duplicateBroadcasts_processRestart() = runBlocking {
        val apkBytes = "apk-install-probes".encodeToByteArray()
        val manifestJson = makeManifestJson(versionCode = 600, bytes = apkBytes)
        val c = newController()

        server.enqueue(MockResponse.Builder().code(200).body(manifestJson).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        val session1 = TestPackageInstallerShadow.openedSessions.single()
        val session1Id = session1.sessionId
        assertTrue(session1.committed)
        assertArrayEquals(apkBytes, session1.writtenBytes())
        assertTrue(session1.events.indexOf("fsync") < session1.events.indexOf("streamClose"))
        assertTrue(session1.events.indexOf("streamClose") < session1.events.indexOf("commit"))

        // 验证 PendingIntent 显式组件 + FLAG_MUTABLE + Receiver 不调用 startActivity
        val pi = createInstallStatusPendingIntent(app, session1Id)
        val shadowPi = shadowOf(pi)
        assertTrue(shadowPi.isBroadcast)
        assertEquals(ComponentName(app, UpdateInstallReceiver::class.java), shadowPi.savedIntent.component)
        assertTrue((shadowPi.flags and PendingIntent.FLAG_MUTABLE) != 0)
        assertTrue((shadowPi.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)

        // 1. STATUS_PENDING_USER_ACTION 无 EXTRA_INTENT -> abandon 会话 + Failed(Install)
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session1Id)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION),
        )
        assertTrue(session1.abandoned)
        assertEquals(UpdateFailure.Install, (c.state.value as UpdateState.Failed).failure)
        assertNull(shadowOf(app).nextStartedActivity)

        // 2. 重试 startUpdate() 建立 session2，再投递迟到的 session1 广播 -> 必须被忽略！
        c.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.count { it.committed } >= 2 }
        val session2Id = TestPackageInstallerShadow.openedSessions.last().sessionId

        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session1Id)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
        )
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session1Id)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, Intent("fake.confirm.1")),
        )
        assertFalse("Late session1 failure must not clear session2 or fail state", c.state.value is UpdateState.Failed)

        // 3. session2 正常收到 STATUS_PENDING_USER_ACTION -> ConfirmInstall -> 重复收到同状态仍为 ConfirmInstall -> onConfirmIntentLaunched() -> Installing
        val confirmIntent2 = Intent("fake.confirm.2")
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session2Id)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent2),
        )
        assertTrue(c.state.value is UpdateState.ConfirmInstall)
        assertNull(shadowOf(app).nextStartedActivity)
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session2Id)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent2),
        )
        assertTrue(c.state.value is UpdateState.ConfirmInstall)
        c.onConfirmIntentLaunched()
        assertTrue(c.state.value is UpdateState.Installing)

        // 4. 模拟进程重启后收到旧 sessionId 的各类回调 -> 不崩溃，新实例保持 Idle
        val restartedController = newController()
        for (status in listOf(
            PackageInstaller.STATUS_PENDING_USER_ACTION,
            PackageInstaller.STATUS_SUCCESS,
            PackageInstaller.STATUS_FAILURE_ABORTED,
            PackageInstaller.STATUS_FAILURE,
        )) {
            deliverInstallBroadcast(
                app,
                restartedController,
                Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, session2Id)
                    .putExtra(PackageInstaller.EXTRA_STATUS, status)
                    .putExtra(Intent.EXTRA_INTENT, confirmIntent2),
            )
            assertEquals(UpdateState.Idle, restartedController.state.value)
        }
    }

    @Test
    fun probe_installCallbacks_duplicatePendingUserActionWhileInstalling_mustNotRegressToConfirmInstall() = runBlocking {
        val apkBytes = "apk-dup-pending-while-installing".encodeToByteArray()
        val manifestJson = makeManifestJson(versionCode = 600, bytes = apkBytes)
        val c = newController()

        server.enqueue(MockResponse.Builder().code(200).body(manifestJson).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        val sid = TestPackageInstallerShadow.openedSessions.single().sessionId
        val confirmIntent = Intent("fake.confirm")

        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent),
        )
        c.onConfirmIntentLaunched()
        assertTrue(c.state.value is UpdateState.Installing)

        // 重复的 STATUS_PENDING_USER_ACTION 广播到达时，不应将 Installing 倒退回 ConfirmInstall
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent),
        )
        assertTrue(
            "Duplicate STATUS_PENDING_USER_ACTION while already Installing regressed to ${c.state.value}",
            c.state.value is UpdateState.Installing,
        )
    }

    @Test
    fun probe_installCallbacks_duplicateFailureAndAborted_and_launchFailedRetry() = runBlocking {
        val apkBytes = "apk-install-aborted".encodeToByteArray()
        val manifestJson = makeManifestJson(versionCode = 600, bytes = apkBytes)
        val c = newController()

        server.enqueue(MockResponse.Builder().code(200).body(manifestJson).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        val s1 = TestPackageInstallerShadow.openedSessions.single()
        val sid = s1.sessionId

        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, Intent("confirm")),
        )
        c.onConfirmIntentLaunchFailed()
        assertTrue(s1.abandoned)
        assertEquals(UpdateFailure.Install, (c.state.value as UpdateState.Failed).failure)

        c.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.count { it.committed } >= 2 }
        val sid2 = TestPackageInstallerShadow.openedSessions.last().sessionId
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid2)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertEquals(UpdateState.Idle, c.state.value)
        deliverInstallBroadcast(
            app,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid2)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_STORAGE),
        )
        assertEquals(UpdateState.Idle, c.state.value)
    }

    // -------------------------------------------------------------------------
    // P8 & P9: 未知来源权限续接、篡改缓存、启动清理、Manifest
    // -------------------------------------------------------------------------

    @Test
    fun probe_permissionWait_sameInstanceWhenStillFalse_tamperedCacheRejected_and_startupCleanup() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        File(updatesDir, "500.apk").writeText("old")
        File(updatesDir, "503.apk").writeText("equal")
        File(updatesDir, "601.apk").writeText("future")
        File(updatesDir, "601.apk.part").writeText("part")
        File(updatesDir, "bad.part").writeText("bad")

        val pi = app.packageManager.packageInstaller
        val orphan1 = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        val orphan2 = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))

        val c = newController()
        awaitCondition {
            updatesDir.list().orEmpty().toList() == listOf("601.apk") &&
                TestPackageInstallerShadow.abandonedSessionIds.containsAll(listOf(orphan1, orphan2))
        }
        assertFalse(File(updatesDir, "500.apk").exists())
        assertFalse(File(updatesDir, "503.apk").exists())
        assertFalse(File(updatesDir, "601.apk.part").exists())
        assertFalse(File(updatesDir, "bad.part").exists())
        assertTrue(File(updatesDir, "601.apk").exists())

        val apkBytes = "valid-apk-600".encodeToByteArray()
        server.enqueue(MockResponse.Builder().code(200).body(makeManifestJson(versionCode = 600, bytes = apkBytes)).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        val permState = withTimeout(5_000) { c.state.first { it is UpdateState.NeedsInstallPermission } }

        c.onInstallPermissionResult()
        assertSame("Still lacking permission must keep exact same state instance", permState, c.state.value)
        val cached = File(updatesDir, "600.apk")
        assertTrue(cached.exists())

        val raw = cached.readBytes()
        raw[0] = (raw[0].toInt() xor 0xFF).toByte()
        cached.writeBytes(raw)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        c.onInstallPermissionResult()

        val verifyFail = withTimeout(5_000) { c.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, verifyFail.failure)
        assertFalse("Tampered APK must be deleted", cached.exists())
        assertEquals("Must not re-download during onInstallPermissionResult", 2, server.requestCount)
    }

    // -------------------------------------------------------------------------
    // 第二轮新增探针（①–④）
    // -------------------------------------------------------------------------

    @Test
    fun probe_round2_cancelFollowedImmediatelyByStartUpdate_repeated20Times_noLostFileOrDeadlock() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val payload = ByteArray(32 * 1024) { (it % 199).toByte() }
        val expectedSha = sha256Hex(payload)
        val manifest = makeManifestJson(versionCode = 600, bytes = payload, shaOverride = expectedSha)
        val apkAttempt = AtomicInteger(0)
        val currentStarted = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target.endsWith("update.json")) {
                    return MockResponse.Builder().code(200).body(manifest).build()
                }
                val attempt = apkAttempt.incrementAndGet()
                return if (attempt <= 20) {
                    MockResponse.Builder()
                        .code(200)
                        .body(
                            object : MockResponseBody {
                                override val contentLength: Long = payload.size.toLong()
                                override fun writeTo(sink: BufferedSink) {
                                    sink.write(payload, 0, 4096)
                                    sink.flush()
                                    currentStarted.set(attempt)
                                    // 短暂流控以制造与 cancel()+立刻重启 的并发交错窗口
                                    Thread.sleep(30L)
                                    runCatching {
                                        sink.write(payload, 4096, payload.size - 4096)
                                        sink.flush()
                                    }
                                }
                            },
                        )
                        .build()
                } else {
                    MockResponse.Builder().code(200).body(Buffer().write(payload)).build()
                }
            }
        }

        val c = newController()
        for (round in 1..20) {
            c.checkNow()
            withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
            c.startUpdate()
            awaitCondition { currentStarted.get() >= round }
            c.cancel()
            assertEquals(UpdateState.Idle, c.state.value)
        }

        // 第 20 次 cancel 后紧接启动第 21 次（无等待窗口），不得误删新文件或卡死
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        val endState = withTimeout(5_000) {
            c.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("Expected NeedsInstallPermission after 20 cancel+restart cycles, got $endState", endState is UpdateState.NeedsInstallPermission)
        val finalFile = File(updatesDir, "600.apk")
        assertTrue("Final 600.apk must exist and not be deleted by stale cancelled tasks", finalFile.isFile)
        assertArrayEquals(payload, finalFile.readBytes())
        awaitCondition { updatesDir.list().orEmpty().none { it.endsWith(".part") } }
        assertEquals(listOf("600.apk"), updatesDir.list().orEmpty().toList())
    }

    @Test
    fun probe_round2_synchronousControllerCallsInsideStateCollector_noDeadlockOrLostState() = runBlocking {
        val apkBytes = "reentrant-collector-apk".encodeToByteArray()
        val upToDateJson = makeManifestJson(versionCode = 503, bytes = apkBytes)
        val newerJson = makeManifestJson(versionCode = 600, bytes = apkBytes)
        val manifestCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return if (request.target.endsWith("update.json")) {
                    if (manifestCalls.incrementAndGet() == 1) {
                        MockResponse.Builder().code(200).body(upToDateJson).build()
                    } else {
                        MockResponse.Builder().code(200).body(newerJson).build()
                    }
                } else {
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                }
            }
        }

        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val c = newController()
        val retriggeredUpToDate = AtomicBoolean(false)
        val startedFromAvailable = AtomicBoolean(false)
        val checkedInDownloading = AtomicBoolean(false)
        val retriedPermInCollector = AtomicBoolean(false)

        // Dispatchers.Unconfined + UNDISPATCHED 确保 StateFlow 赋新值时在同一线程同步重入 collect 回调
        val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val collectJob = collectorScope.launch(start = CoroutineStart.UNDISPATCHED) {
            c.state.collect { st ->
                when (st) {
                    is UpdateState.UpToDate -> if (retriggeredUpToDate.compareAndSet(false, true)) c.checkNow()
                    is UpdateState.Available -> if (startedFromAvailable.compareAndSet(false, true)) c.startUpdate()
                    is UpdateState.Downloading -> if (checkedInDownloading.compareAndSet(false, true)) c.checkNow()
                    is UpdateState.NeedsInstallPermission -> if (retriedPermInCollector.compareAndSet(false, true)) {
                        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
                        c.onInstallPermissionResult()
                    }
                    else -> Unit
                }
            }
        }

        c.checkNow()
        awaitCondition(timeoutMs = 5_000L) { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        collectJob.cancel()
        collectorScope.cancel()

        assertTrue(retriggeredUpToDate.get())
        assertTrue(startedFromAvailable.get())
        assertTrue(retriedPermInCollector.get())
        assertEquals("Downloading 时同步 checkNow 不得多发请求", 2, manifestCalls.get())
        assertArrayEquals(apkBytes, TestPackageInstallerShadow.openedSessions.single().writtenBytes())
    }

    @Test
    fun probe_round2_needsInstallPermissionDismiss_lateInstallCallbackDoesNotAdvanceState() = runBlocking {
        val apkBytes = "dismiss-perm-late-callback".encodeToByteArray()
        val manifest = makeManifestJson(versionCode = 600, bytes = apkBytes)
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)

        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())

        // 场景 A：NeedsInstallPermission -> dismiss() -> 迟到任意会话广播均不推进状态
        val cA = newController()
        cA.checkNow()
        withTimeout(5_000) { cA.state.first { it is UpdateState.Available } }
        cA.startUpdate()
        withTimeout(5_000) { cA.state.first { it is UpdateState.NeedsInstallPermission } }
        cA.dismiss()
        assertEquals(UpdateState.Idle, cA.state.value)
        deliverInstallBroadcast(
            app,
            cA,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, 9999)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, Intent("late.confirm")),
        )
        assertEquals(UpdateState.Idle, cA.state.value)

        // 场景 B：NeedsInstallPermission 下调 onInstallPermissionResult() 已创建并提交 sessionId，随后在广播到达前调 dismiss() -> 会话应被 abandon 且迟到回调不得推进为 ConfirmInstall/Failed
        val committedGate = CountDownLatch(1)
        val committedSid = AtomicInteger(-1)
        TestPackageInstallerShadow.onCommitHook = { sid, _ ->
            committedSid.set(sid)
            committedGate.countDown()
        }
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        val cB = newController()
        cB.checkNow()
        withTimeout(5_000) { cB.state.first { it is UpdateState.Available } }
        cB.startUpdate() // 复用已缓存 600.apk -> 直接落 NeedsInstallPermission
        withTimeout(5_000) { cB.state.first { it is UpdateState.NeedsInstallPermission } }

        shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        cB.onInstallPermissionResult()
        assertTrue(committedGate.await(5, TimeUnit.SECONDS))
        val sid = committedSid.get()
        assertTrue(sid > 0)
        assertTrue(cB.state.value is UpdateState.NeedsInstallPermission)

        cB.dismiss()
        assertEquals(UpdateState.Idle, cB.state.value)
        assertTrue("dismiss() from NeedsInstallPermission must abandon active session $sid", sid in TestPackageInstallerShadow.abandonedSessionIds)

        for (status in listOf(
            PackageInstaller.STATUS_PENDING_USER_ACTION,
            PackageInstaller.STATUS_FAILURE,
            PackageInstaller.STATUS_FAILURE_ABORTED,
            PackageInstaller.STATUS_SUCCESS,
        )) {
            deliverInstallBroadcast(
                app,
                cB,
                Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid)
                    .putExtra(PackageInstaller.EXTRA_STATUS, status)
                    .putExtra(Intent.EXTRA_INTENT, Intent("late.confirm")),
            )
            assertEquals("Late callback status=$status after dismiss must keep Idle", UpdateState.Idle, cB.state.value)
        }
    }

    @Test
    fun probe_round2_http200MissingContentLengthAndChunkedTransfer_enforcesSizeChecks() = runBlocking {
        shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val exactBytes = ByteArray(12 * 1024) { (it % 239).toByte() }
        val sha = sha256Hex(exactBytes)
        val manifest = makeManifestJson(versionCode = 600, bytes = exactBytes, shaOverride = sha)

        fun enqueueRawNoContentLengthApk(bodyBytes: ByteArray) {
            server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
            server.enqueue(
                MockResponse.Builder()
                    .code(200)
                    .clearHeaders()
                    .addHeader("Connection", "close")
                    .socketHandler(
                        object : SocketHandler {
                            override fun handle(socket: okio.Socket) {
                                runCatching {
                                    val sink = socket.sink.buffer()
                                    sink.write(bodyBytes)
                                    sink.flush()
                                }
                            }
                        },
                    )
                    .onResponseEnd(SocketEffect.CloseSocket())
                    .build(),
            )
        }

        val seenApkContentLengthHeaders = CopyOnWriteArrayList<String?>()
        val seenApkTransferEncodings = CopyOnWriteArrayList<String?>()
        val seenApkBodyLengths = CopyOnWriteArrayList<Long>()
        val inspectingClient = forwardingClient().newBuilder()
            .addNetworkInterceptor(
                Interceptor { chain ->
                    val resp = chain.proceed(chain.request())
                    if (chain.request().url.encodedPath.endsWith(".apk")) {
                        seenApkContentLengthHeaders += resp.header("Content-Length")
                        seenApkTransferEncodings += resp.header("Transfer-Encoding")
                        seenApkBodyLengths += resp.body.contentLength()
                    }
                    resp
                },
            )
            .build()
            .also(clients::add)

        // A1. HTTP 200 无 Content-Length 且非 chunked：短包 (< size) -> Failed(Verification)，无残留
        enqueueRawNoContentLengthApk(exactBytes.copyOfRange(0, exactBytes.size - 1))
        val cNoLenShort = newController(client = inspectingClient)
        cNoLenShort.checkNow()
        withTimeout(5_000) { cNoLenShort.state.first { it is UpdateState.Available } }
        cNoLenShort.startUpdate()
        val f1 = withTimeout(5_000) { cNoLenShort.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, f1.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // A2. HTTP 200 无 Content-Length 且非 chunked：超长 (> size) -> Failed(Verification)，无残留
        enqueueRawNoContentLengthApk(exactBytes + byteArrayOf(0x01))
        val cNoLenOver = newController(client = inspectingClient)
        cNoLenOver.checkNow()
        withTimeout(5_000) { cNoLenOver.state.first { it is UpdateState.Available } }
        cNoLenOver.startUpdate()
        val f2 = withTimeout(5_000) { cNoLenOver.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, f2.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // A3. HTTP 200 无 Content-Length 且非 chunked：精确等于 size + sha256 -> 成功进入 NeedsInstallPermission
        enqueueRawNoContentLengthApk(exactBytes)
        val cNoLenExact = newController(client = inspectingClient)
        cNoLenExact.checkNow()
        withTimeout(5_000) { cNoLenExact.state.first { it is UpdateState.Available } }
        cNoLenExact.startUpdate()
        val okNoLen = withTimeout(5_000) {
            cNoLenExact.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("Expected NeedsInstallPermission for exact no-Content-Length HTTP 200, got $okNoLen", okNoLen is UpdateState.NeedsInstallPermission)
        assertEquals(listOf<String?>(null, null, null), seenApkContentLengthHeaders)
        assertEquals(listOf<String?>(null, null, null), seenApkTransferEncodings)
        assertEquals(listOf(-1L, -1L, -1L), seenApkBodyLengths)
        clearUpdatesDir()

        // B1. Transfer-Encoding: chunked：短包 (< size) -> Failed(Verification)，无残留
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .chunkedBody(Buffer().write(exactBytes.copyOfRange(0, exactBytes.size - 1)), 2048)
                .build(),
        )
        val cChunkShort = newController()
        cChunkShort.checkNow()
        withTimeout(5_000) { cChunkShort.state.first { it is UpdateState.Available } }
        cChunkShort.startUpdate()
        val f3 = withTimeout(5_000) { cChunkShort.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, f3.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // B2. Transfer-Encoding: chunked：超长 (> size) -> Failed(Verification)，无残留
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .chunkedBody(Buffer().write(exactBytes + byteArrayOf(0x02)), 2048)
                .build(),
        )
        val cChunkOver = newController()
        cChunkOver.checkNow()
        withTimeout(5_000) { cChunkOver.state.first { it is UpdateState.Available } }
        cChunkOver.startUpdate()
        val f4 = withTimeout(5_000) { cChunkOver.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Verification, f4.failure)
        assertEquals(emptyList<String>(), updatesDir.list().orEmpty().toList())

        // B3. Transfer-Encoding: chunked：精确等于 size + sha256 -> 成功进入 NeedsInstallPermission
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .chunkedBody(Buffer().write(exactBytes), 2048)
                .build(),
        )
        val cChunkExact = newController()
        cChunkExact.checkNow()
        withTimeout(5_000) { cChunkExact.state.first { it is UpdateState.Available } }
        cChunkExact.startUpdate()
        val okChunk = withTimeout(5_000) {
            cChunkExact.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("Expected NeedsInstallPermission for exact chunked HTTP 200, got $okChunk", okChunk is UpdateState.NeedsInstallPermission)
    }
}
