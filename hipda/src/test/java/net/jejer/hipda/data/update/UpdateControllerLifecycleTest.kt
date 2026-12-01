package net.jejer.hipda.data.update

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * UPD-1 验收 1（24h 节流）、2（不自动下载）、3（自动/手动交叠与并发去重）、3b（忽略版本）、6（下载完整性与取消）、11（启动清理）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class UpdateControllerLifecycleTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var updatesDir: File
    private val clients = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(context)
        context.getSharedPreferences(UpdatePrefsStore.PREFS_NAME, Application.MODE_PRIVATE).edit().clear().commit()
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        updatesDir = tempFolder.newFolder("updates")
    }

    @After
    fun tearDown() {
        scope.cancel()
        clients.forEach(::closeClient)
        clients.clear()
        server.close()
    }

    private fun forwardingClient(): OkHttpClient = createForwardingClient(server).also { clients += it }

    // -------------------------------------------------------------------------
    // 验收 1：24h 节流（含 0L 初始假时钟、失败计入冷却、时钟回拨过期）
    // -------------------------------------------------------------------------

    @Test
    fun autoCheck_throttles24hAcrossSequentialAndConcurrentCalls_andAdvancesAfter24hPlus1ms() = runBlocking {
        val fakeClock = AtomicLong(0L)
        val client = forwardingClient()
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 503)))
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600)))

        val controller = createTestController(context, client, scope, updatesDir, clockMs = fakeClock)

        // First call at t=0 -> 1 request (returns current version so state remains Idle)
        controller.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 1 }
        delay(50L)

        // 5 sequential calls + 10 concurrent calls within 24h -> still strictly 1 request
        fakeClock.set(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS - 1L)
        repeat(5) { controller.autoCheckOnLaunch() }
        (1..10).map { async(Dispatchers.Default) { controller.autoCheckOnLaunch() } }.awaitAll()
        delay(80L)
        assertEquals("24h 内 5 次串行 + 10 路并发必须保持 1 次请求", 1, server.requestCount)

        // Advance to 24h + 1ms -> 2nd request succeeds
        fakeClock.set(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS + 1L)
        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun autoCheck_http500Consumes24hThrottle_andClockRollbackExpiresThrottle() = runBlocking {
        val fakeClock = AtomicLong(10_000_000L)
        val client = forwardingClient()
        server.enqueue(MockResponse.Builder().code(500).body("boom").build())
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600)))

        val controller = createTestController(context, client, scope, updatesDir, clockMs = fakeClock)
        controller.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 1 }
        delay(60L)
        assertEquals(UpdateState.Idle, controller.state.value)

        // Within 24h after HTTP 500 -> 0 new requests
        fakeClock.set(10_000_000L + 60_000L)
        controller.autoCheckOnLaunch()
        delay(60L)
        assertEquals("首次失败（500）后 24h 内仍应只发 1 次请求", 1, server.requestCount)

        // Clock rolled backwards -> treated as expired -> sends request
        fakeClock.set(5_000_000L)
        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(2, server.requestCount)
    }

    // -------------------------------------------------------------------------
    // 验收 2：自动检查发现新版未点更新 -> APK 地址 0 请求
    // -------------------------------------------------------------------------

    @Test
    fun autoCheck_availableWithoutStartUpdate_issuesZeroApkRequests() = runBlocking {
        val apkRequests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkRequests.incrementAndGet()
                    MockResponse.Builder().code(200).body("apk").build()
                } else {
                    jsonResponse(manifestJsonString(versionCode = 600))
                }
        }
        val controller = createTestController(context, forwardingClient(), scope, updatesDir)

        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }
        delay(80L)

        assertEquals(1, server.requestCount)
        assertEquals("未调用 startUpdate() 时 APK 地址必须 0 请求", 0, apkRequests.get())
    }

    // -------------------------------------------------------------------------
    // 验收 3：自动与手动交叠（B4）及并发去重
    // -------------------------------------------------------------------------

    @Test
    fun autoCheckInFlight_checkNowCancelsAutoAndCompletesWithManualSemantics() = runBlocking {
        val autoEntered = CountDownLatch(1)
        val releaseAuto = CountDownLatch(1)
        val manifestCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = manifestCalls.incrementAndGet()
                return if (n == 1) {
                    autoEntered.countDown()
                    releaseAuto.await(5, TimeUnit.SECONDS)
                    jsonResponse(manifestJsonString(versionCode = 599))
                } else {
                    jsonResponse(manifestJsonString(versionCode = 600))
                }
            }
        }

        val controller = createTestController(context, forwardingClient(), scope, updatesDir)
        controller.autoCheckOnLaunch()
        assertTrue(autoEntered.await(5, TimeUnit.SECONDS))

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(600, (controller.state.value as UpdateState.Available).manifest.versionCode)

        // Now release old auto request and verify it cannot overwrite state
        releaseAuto.countDown()
        delay(80L)
        assertEquals(600, (controller.state.value as UpdateState.Available).manifest.versionCode)

        // Verify manual failure case when autoCheck was hanging
        val autoEntered2 = CountDownLatch(1)
        val releaseAuto2 = CountDownLatch(1)
        val manifestCalls2 = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = manifestCalls2.incrementAndGet()
                return if (n == 1) {
                    autoEntered2.countDown()
                    releaseAuto2.await(5, TimeUnit.SECONDS)
                    jsonResponse(manifestJsonString(versionCode = 601))
                } else {
                    MockResponse.Builder().code(500).body("err").build()
                }
            }
        }
        val controller2 = createTestController(
            context,
            forwardingClient(),
            scope,
            updatesDir,
            clockMs = AtomicLong(200_000_000L),
        )
        controller2.autoCheckOnLaunch()
        assertTrue(autoEntered2.await(5, TimeUnit.SECONDS))
        controller2.checkNow()
        awaitCondition { controller2.state.value == UpdateState.Failed(null, UpdateFailure.Check) }
        releaseAuto2.countDown()
        delay(80L)
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller2.state.value)
    }

    @Test
    fun downloading_ignoresCheckNow_andSurvivesDelayedOldAutoCheckTimeout() = runBlocking {
        val apkEntered = CountDownLatch(1)
        val releaseApk = CountDownLatch(1)
        val autoEntered = CountDownLatch(1)
        val releaseAuto = CountDownLatch(1)
        val apkBytes = "apk-content".toByteArray()
        val sha = sha256Hex(apkBytes)
        val manifestCalls = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkEntered.countDown()
                    releaseApk.await(5, TimeUnit.SECONDS)
                    return MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                }
                val n = manifestCalls.incrementAndGet()
                return if (n == 1) {
                    autoEntered.countDown()
                    releaseAuto.await(5, TimeUnit.SECONDS)
                    MockResponse.Builder().code(504).body("timeout").build()
                } else {
                    jsonResponse(manifestJsonString(versionCode = 600, sha256 = sha, size = apkBytes.size.toLong()))
                }
            }
        }

        val controller = createTestController(context, forwardingClient(), scope, updatesDir)
        controller.autoCheckOnLaunch()
        assertTrue(autoEntered.await(5, TimeUnit.SECONDS))

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }

        controller.startUpdate()
        assertTrue(apkEntered.await(5, TimeUnit.SECONDS))
        assertTrue(controller.state.value is UpdateState.Downloading)

        // Release old hanging auto check to return timeout/504 while Downloading
        releaseAuto.countDown()
        delay(80L)
        assertTrue("挂起旧自动检查返回后必须仍是 Downloading", controller.state.value is UpdateState.Downloading)

        // checkNow() while Downloading -> 0 new requests
        val countBefore = server.requestCount
        controller.checkNow()
        delay(60L)
        assertEquals("Downloading 时 checkNow 必须 0 新请求", countBefore, server.requestCount)
        assertTrue(controller.state.value is UpdateState.Downloading)

        releaseApk.countDown()
    }

    @Test
    fun concurrentCheckNow5Ways_andConcurrentStartUpdate2Ways_deduplicateToSingleRequestEach() = runBlocking {
        val manifestGate = CountDownLatch(1)
        val releaseManifest = CountDownLatch(1)
        val apkGate = CountDownLatch(1)
        val releaseApk = CountDownLatch(1)
        val apkBytes = "concurrent-apk".toByteArray()
        val sha = sha256Hex(apkBytes)
        val manifestCount = AtomicInteger(0)
        val apkCount = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkCount.incrementAndGet()
                    apkGate.countDown()
                    releaseApk.await(5, TimeUnit.SECONDS)
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                } else {
                    manifestCount.incrementAndGet()
                    manifestGate.countDown()
                    releaseManifest.await(5, TimeUnit.SECONDS)
                    jsonResponse(manifestJsonString(versionCode = 600, sha256 = sha, size = apkBytes.size.toLong()))
                }
        }

        val installer = FakeUpdateInstallerGateway(context, canInstall = true)
        val controller = createTestController(context, forwardingClient(), scope, updatesDir, installer = installer)

        val checkJobs = (1..5).map { async(Dispatchers.Default) { controller.checkNow() } }
        assertTrue(manifestGate.await(5, TimeUnit.SECONDS))
        checkJobs.awaitAll()
        releaseManifest.countDown()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals("并发 5 路 checkNow 必须只有 1 个请求", 1, manifestCount.get())

        val startJobs = (1..2).map { async(Dispatchers.Default) { controller.startUpdate() } }
        assertTrue(apkGate.await(5, TimeUnit.SECONDS))
        startJobs.awaitAll()
        releaseApk.countDown()
        awaitCondition { installer.createdSessions.any { it.committed } }
        assertEquals("并发 2 路 startUpdate 必须只有 1 个 APK 请求", 1, apkCount.get())
    }

    // -------------------------------------------------------------------------
    // 验收 3b：忽略版本
    // -------------------------------------------------------------------------

    @Test
    fun ignoreCurrent_skipsIgnoredVersionOnAuto_allowsHigherVersion_andManualIgnoresSkip() = runBlocking {
        val fakeClock = AtomicLong(1_000_000L)
        val client = forwardingClient()
        val controller = createTestController(context, client, scope, updatesDir, clockMs = fakeClock)

        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600)))
        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }

        controller.ignoreCurrent()
        assertEquals(UpdateState.Idle, controller.state.value)

        // Advance >24h: auto check returning 600 stays Idle
        fakeClock.addAndGet(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS + 1L)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600)))
        controller.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 2 }
        delay(60L)
        assertEquals(UpdateState.Idle, controller.state.value)

        // Manual check returning 600 STILL enters Available(600)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600)))
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(600, (controller.state.value as UpdateState.Available).manifest.versionCode)
        controller.dismiss()
        assertEquals(UpdateState.Idle, controller.state.value)

        // Advance >24h: auto check returning 601 enters Available(601)
        fakeClock.addAndGet(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS + 1L)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 601)))
        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(601, (controller.state.value as UpdateState.Available).manifest.versionCode)
    }

    // -------------------------------------------------------------------------
    // 验收 6：下载完整性、超限中止、断网、取消、缓存复用
    // -------------------------------------------------------------------------

    @Test
    fun downloadIntegrity_sha256Mismatch_shortBody_andOversizedStream_failVerificationWithNoLeftovers() = runBlocking {
        val client = forwardingClient()
        val realBytes = ByteArray(1024) { (it % 127).toByte() }
        val realSha = sha256Hex(realBytes)

        // 1. SHA-256 mismatch
        val wrongSha = "0".repeat(64)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600, sha256 = wrongSha, size = realBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(realBytes)).build())
        val c1 = createTestController(context, client, scope, updatesDir)
        c1.checkNow()
        awaitCondition { c1.state.value is UpdateState.Available }
        c1.startUpdate()
        awaitCondition { c1.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Verification, (c1.state.value as UpdateState.Failed).failure)
        assertTrue("sha256 不符后不得留残留文件", updatesDir.listFiles().orEmpty().isEmpty())

        // 2. Fewer bytes than manifest.size
        val shortBytes = ByteArray(512) { 7 }
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600, sha256 = realSha, size = realBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(shortBytes)).build())
        val c2 = createTestController(context, client, scope, updatesDir)
        c2.checkNow()
        awaitCondition { c2.state.value is UpdateState.Available }
        c2.startUpdate()
        awaitCondition { c2.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Verification, (c2.state.value as UpdateState.Failed).failure)
        assertTrue("少于 size 后不得留残留文件", updatesDir.listFiles().orEmpty().isEmpty())

        // 3. Server sends MORE bytes than manifest.size (chunked streaming -> abort at excess without reading whole body)
        val oversized = ByteArray(2 * 1024 * 1024) { 9 }
        val bytesObservedOnWire = AtomicLong(0L)
        val countingClient = createForwardingClient(server).newBuilder()
            .addInterceptor { chain ->
                val resp = chain.proceed(chain.request())
                val body = resp.body
                val countingSource = object : okio.ForwardingSource(body.source()) {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        val n = super.read(sink, byteCount)
                        if (n > 0) bytesObservedOnWire.addAndGet(n)
                        return n
                    }
                }
                resp.newBuilder()
                    .body(countingSource.buffer().asResponseBody(body.contentType(), body.contentLength()))
                    .build()
            }
            .build()
            .also { clients += it }
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600, sha256 = realSha, size = realBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).chunkedBody(Buffer().write(oversized), 4096).build())
        val c3 = createTestController(context, countingClient, scope, updatesDir)
        c3.checkNow()
        awaitCondition { c3.state.value is UpdateState.Available }
        bytesObservedOnWire.set(0L)
        c3.startUpdate()
        awaitCondition { c3.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Verification, (c3.state.value as UpdateState.Failed).failure)
        assertTrue(
            "超出 size 时必须在超出处中止，实际读取 ${bytesObservedOnWire.get()} 字节",
            bytesObservedOnWire.get() < 64 * 1024L,
        )
        assertTrue("超出 size 后不得留残留文件", updatesDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun downloadIntegrity_midStreamDisconnect_failsDownloadWithNoLeftovers() = runBlocking {
        val client = forwardingClient()
        val expected = ByteArray(16 * 1024) { 3 }
        val sha = sha256Hex(expected)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600, sha256 = sha, size = expected.size.toLong())))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Length", expected.size.toString())
                .body(Buffer().write(ByteArray(4096) { 3 }))
                .onResponseBody(SocketEffect.CloseSocket())
                .build(),
        )

        val controller = createTestController(context, client, scope, updatesDir)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateFailure.Download, (controller.state.value as UpdateState.Failed).failure)
        assertTrue("断网后不得留残留文件", updatesDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun cancelDuringDownload_abortsTransfer_cleansPartFile_andReturnsIdle() = runBlocking {
        val client = forwardingClient()
        val totalSize = 512 * 1024L
        val bodyBytes = ByteArray(totalSize.toInt()) { (it % 251).toByte() }
        val sha = sha256Hex(bodyBytes)

        server.enqueue(jsonResponse(manifestJsonString(versionCode = 600, sha256 = sha, size = totalSize)))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .throttleBody(4096, 100, TimeUnit.MILLISECONDS)
                .body(Buffer().write(bodyBytes))
                .build(),
        )

        val controller = createTestController(context, client, scope, updatesDir)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition {
            val s = controller.state.value
            s is UpdateState.Downloading && s.downloadedBytes > 0L
        }

        controller.cancel()
        assertEquals(UpdateState.Idle, controller.state.value)
        awaitCondition { updatesDir.listFiles().orEmpty().isEmpty() }
        assertTrue("cancel() 后缓存目录不得残留 .part 文件", updatesDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun startUpdate_reusesValidCachedApkWithoutRedownloading() = runBlocking {
        val apkBytes = "cached-valid-apk-600".toByteArray()
        val sha = sha256Hex(apkBytes)
        File(updatesDir, "600.apk").writeBytes(apkBytes)

        val apkRequests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkRequests.incrementAndGet()
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                } else {
                    jsonResponse(manifestJsonString(versionCode = 600, sha256 = sha, size = apkBytes.size.toLong()))
                }
        }
        val installer = FakeUpdateInstallerGateway(context, canInstall = true)
        val controller = createTestController(context, forwardingClient(), scope, updatesDir, installer = installer)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { installer.createdSessions.any { it.committed } }

        assertEquals("已通过校验的缓存 APK 必须直接复用，0 次下载请求", 0, apkRequests.get())
        assertEquals(apkBytes.toList(), installer.createdSessions.single().writtenBytes().toList())
    }

    // -------------------------------------------------------------------------
    // 验收 11：初始化清理旧 APK、全部 .part 与遗留未提交会话
    // -------------------------------------------------------------------------

    @Test
    fun startupCleanup_deletesStaleApksAndAllParts_keepsNewerApk_andAbandonsOrphanSessions() = runBlocking {
        File(updatesDir, "500.apk").writeBytes("old".toByteArray())
        File(updatesDir, "503.apk").writeBytes("current".toByteArray())
        File(updatesDir, "601.apk").writeBytes("newer".toByteArray())
        File(updatesDir, "601.apk.part").writeBytes("partial".toByteArray())

        val installer = FakeUpdateInstallerGateway(
            context = context,
            initialUncommittedSessions = listOf(11, 22),
        )
        createTestController(
            context = context,
            httpClient = forwardingClient(),
            scope = scope,
            updatesDir = updatesDir,
            installer = installer,
            currentVersionCode = 503,
        )

        awaitCondition {
            val files = updatesDir.listFiles().orEmpty().map { it.name }.sorted()
            files == listOf("601.apk") && installer.abandonedSessionIds.containsAll(listOf(11, 22))
        }

        val remaining = updatesDir.listFiles().orEmpty().map { it.name }.sorted()
        assertEquals(listOf("601.apk"), remaining)
        assertEquals(listOf(11, 22), installer.abandonedSessionIds.toList())
    }
}
