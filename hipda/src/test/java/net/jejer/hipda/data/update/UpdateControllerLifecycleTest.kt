package net.jejer.hipda.data.update

import android.app.Application
import android.content.pm.PackageInstaller
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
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
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * UPD-1 验收 1（24h 节流）、2（不自动下载）、3（自动/手动交叠与并发去重）、3b（忽略版本）、
 * 6（下载完整性与取消）、11（启动清理），以及 R-B2 / R-B3 / V-1 / V-2 回归测试。
 */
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
class UpdateControllerLifecycleTest {

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var updatesDir: File
    private val clients = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
        context = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(context)
        context.getSharedPreferences(DefaultUpdateController.PREFS_NAME, Application.MODE_PRIVATE).edit().clear().commit()
        updatesDir = updatesDirFor(context).apply {
            deleteRecursively()
            mkdirs()
        }
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        clients.forEach(::closeClient)
        clients.clear()
        server.close()
        updatesDir.deleteRecursively()
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
    }

    private fun forwardingClient(): OkHttpClient = createForwardingClient(server).also { clients += it }

    // -------------------------------------------------------------------------
    // 验收 1：24h 节流（含 0L 初始假时钟、失败计入冷却、时钟回拨过期）
    // -------------------------------------------------------------------------

    @Test
    fun autoCheck_throttles24hAcrossSequentialAndConcurrentCalls_andAdvancesAfter24hPlus1ms() = runBlocking {
        val fakeClock = AtomicLong(0L)
        val client = forwardingClient()
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_CURRENT_VC)))
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))

        val controller = createTestController(context, client, scope, clockMs = fakeClock)

        controller.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 1 }
        delay(50L)

        fakeClock.set(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS - 1L)
        repeat(5) { controller.autoCheckOnLaunch() }
        (1..10).map { async(Dispatchers.Default) { controller.autoCheckOnLaunch() } }.awaitAll()
        delay(80L)
        assertEquals("24h 内 5 次串行 + 10 路并发必须保持 1 次请求", 1, server.requestCount)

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
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))

        val controller = createTestController(context, client, scope, clockMs = fakeClock)
        controller.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 1 }
        delay(60L)
        assertEquals(UpdateState.Idle, controller.state.value)

        fakeClock.set(10_000_000L + 60_000L)
        controller.autoCheckOnLaunch()
        delay(60L)
        assertEquals("首次失败（500）后 24h 内仍应只发 1 次请求", 1, server.requestCount)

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
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC))
                }
        }
        val controller = createTestController(context, forwardingClient(), scope)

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
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC))
                } else {
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC_2))
                }
            }
        }

        val controller = createTestController(context, forwardingClient(), scope)
        controller.autoCheckOnLaunch()
        assertTrue(autoEntered.await(5, TimeUnit.SECONDS))

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(TEST_NEXT_VC_2, (controller.state.value as UpdateState.Available).manifest.versionCode)

        releaseAuto.countDown()
        delay(80L)
        assertEquals(TEST_NEXT_VC_2, (controller.state.value as UpdateState.Available).manifest.versionCode)

        val autoEntered2 = CountDownLatch(1)
        val releaseAuto2 = CountDownLatch(1)
        val manifestCalls2 = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = manifestCalls2.incrementAndGet()
                return if (n == 1) {
                    autoEntered2.countDown()
                    releaseAuto2.await(5, TimeUnit.SECONDS)
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC_3))
                } else {
                    MockResponse.Builder().code(500).body("err").build()
                }
            }
        }
        val controller2 = createTestController(
            context,
            forwardingClient(),
            scope,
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
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = apkBytes.size.toLong()))
                }
            }
        }

        val controller = createTestController(context, forwardingClient(), scope)
        controller.autoCheckOnLaunch()
        assertTrue(autoEntered.await(5, TimeUnit.SECONDS))

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }

        controller.startUpdate()
        assertTrue(apkEntered.await(5, TimeUnit.SECONDS))
        assertTrue(controller.state.value is UpdateState.Downloading)

        releaseAuto.countDown()
        delay(80L)
        assertTrue("挂起旧自动检查返回后必须仍是 Downloading", controller.state.value is UpdateState.Downloading)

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
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = apkBytes.size.toLong()))
                }
        }

        val controller = createTestController(context, forwardingClient(), scope)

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
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        assertEquals("并发 2 路 startUpdate 必须只有 1 个 APK 请求", 1, apkCount.get())
    }

    // -------------------------------------------------------------------------
    // 验收 3b：忽略版本
    // -------------------------------------------------------------------------

    @Test
    fun ignoreCurrent_skipsIgnoredVersionOnAuto_allowsHigherVersion_andManualIgnoresSkip() = runBlocking {
        val fakeClock = AtomicLong(1_000_000L)
        val client = forwardingClient()
        val controller = createTestController(context, client, scope, clockMs = fakeClock)

        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))
        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }

        controller.ignoreCurrent()
        assertEquals(UpdateState.Idle, controller.state.value)

        fakeClock.addAndGet(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS + 1L)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))
        controller.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 2 }
        delay(60L)
        assertEquals(UpdateState.Idle, controller.state.value)

        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(TEST_NEXT_VC, (controller.state.value as UpdateState.Available).manifest.versionCode)
        controller.dismiss()
        assertEquals(UpdateState.Idle, controller.state.value)

        fakeClock.addAndGet(DefaultUpdateController.AUTO_CHECK_INTERVAL_MS + 1L)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC_2)))
        controller.autoCheckOnLaunch()
        awaitCondition { controller.state.value is UpdateState.Available }
        assertEquals(TEST_NEXT_VC_2, (controller.state.value as UpdateState.Available).manifest.versionCode)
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
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = wrongSha, size = realBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(realBytes)).build())
        val c1 = createTestController(context, client, scope)
        c1.checkNow()
        awaitCondition { c1.state.value is UpdateState.Available }
        c1.startUpdate()
        awaitCondition { c1.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Verification, (c1.state.value as UpdateState.Failed).failure)
        assertTrue("sha256 不符后不得留残留文件", updatesDir.listFiles().orEmpty().isEmpty())

        // 2. Fewer bytes than manifest.size
        val shortBytes = ByteArray(512) { 7 }
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = realSha, size = realBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(shortBytes)).build())
        val c2 = createTestController(context, client, scope)
        c2.checkNow()
        awaitCondition { c2.state.value is UpdateState.Available }
        c2.startUpdate()
        awaitCondition { c2.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Verification, (c2.state.value as UpdateState.Failed).failure)
        assertTrue("少于 size 后不得留残留文件", updatesDir.listFiles().orEmpty().isEmpty())

        // 3. Server sends MORE bytes than manifest.size
        val oversized = ByteArray(2 * 1024 * 1024) { 9 }
        val bytesObservedOnWire = AtomicLong(0L)
        val countingClient = createForwardingClient(server).newBuilder()
            .addInterceptor { chain ->
                val resp = chain.proceed(chain.request())
                val body = resp.body
                val countingSource = object : ForwardingSource(body.source()) {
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
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = realSha, size = realBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).chunkedBody(Buffer().write(oversized), 4096).build())
        val c3 = createTestController(context, countingClient, scope)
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
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = expected.size.toLong())))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Length", expected.size.toString())
                .body(Buffer().write(ByteArray(4096) { 3 }))
                .onResponseBody(SocketEffect.CloseSocket())
                .build(),
        )

        val controller = createTestController(context, client, scope)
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

        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = totalSize)))
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .throttleBody(4096, 100, TimeUnit.MILLISECONDS)
                .body(Buffer().write(bodyBytes))
                .build(),
        )

        val controller = createTestController(context, client, scope)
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
        val apkBytes = "cached-valid-apk-$TEST_NEXT_VC".toByteArray()
        val sha = sha256Hex(apkBytes)
        File(updatesDir, "$TEST_NEXT_VC.apk").writeBytes(apkBytes)

        val apkRequests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkRequests.incrementAndGet()
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                } else {
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = apkBytes.size.toLong()))
                }
        }
        val controller = createTestController(context, forwardingClient(), scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }

        assertEquals("已通过校验的缓存 APK 必须直接复用，0 次下载请求", 0, apkRequests.get())
        assertEquals(apkBytes.toList(), TestPackageInstallerShadow.openedSessions.single().writtenBytes().toList())
    }

    // -------------------------------------------------------------------------
    // V-1 / V-2 回归（原样拷自 verify/UPD-1-probes @ eeb2a58）
    // -------------------------------------------------------------------------

    @Test
    fun probe_download_http206PartialContent_partialBody_mustFailAsDownloadError() = runBlocking {
        val fullBytes = "full-apk-bytes-for-206-probe".encodeToByteArray()
        val manifest = manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha256Hex(fullBytes), size = fullBytes.size.toLong())

        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        // 服务器未收到 Range 却返回 206 部分字节 -> HTTP 协议错误应为 Download，而非 Verification
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Range", "bytes 0-9/${fullBytes.size}")
                .body(Buffer().write(fullBytes.copyOfRange(0, 10)))
                .build(),
        )
        val cPartial = createTestController(context, forwardingClient(), scope)
        cPartial.checkNow()
        withTimeout(5_000) { cPartial.state.first { it is UpdateState.Available } }
        cPartial.startUpdate()
        val s1 = withTimeout(5_000) { cPartial.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals("HTTP 206 partial content must fail with Download (HTTP error), not Verification", UpdateFailure.Download, s1.failure)
        assertTrue("HTTP 206 不得残留部分文件", updatesDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun probe_download_http206PartialContent_matchingLength_mustBeRejected() = runBlocking {
        val fullBytes = "full-apk-bytes-for-206-probe".encodeToByteArray()
        val manifest = manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha256Hex(fullBytes), size = fullBytes.size.toLong())

        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        // 服务器返回 206（无 Range 请求）且恰好返回相等长度 -> 不应将 206 当作 200 OK 放行
        server.enqueue(MockResponse.Builder().code(200).body(manifest).build())
        server.enqueue(
            MockResponse.Builder()
                .code(206)
                .addHeader("Content-Range", "bytes 0-${fullBytes.size - 1}/${fullBytes.size * 2}")
                .body(Buffer().write(fullBytes))
                .build(),
        )
        val cFull206 = createTestController(context, forwardingClient(), scope)
        cFull206.checkNow()
        withTimeout(5_000) { cFull206.state.first { it is UpdateState.Available } }
        cFull206.startUpdate()
        val terminal2 = withTimeout(5_000) {
            cFull206.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("HTTP 206 must be rejected instead of proceeding to $terminal2", terminal2 is UpdateState.Failed)
        assertEquals(UpdateFailure.Download, (terminal2 as UpdateState.Failed).failure)
        assertTrue("HTTP 206 不得残留部分文件", updatesDir.listFiles().orEmpty().isEmpty())
    }

    // -------------------------------------------------------------------------
    // R-B2 回归：在状态收集回调里同步调用 onInstallPermissionResult / startUpdate / checkNow 均生效
    // -------------------------------------------------------------------------

    @Test
    fun stateCallback_syncOnInstallPermissionResultFromNeedsInstallPermission_succeeds() = runBlocking {
        val apkBytes = "rb2-needs-perm-apk".toByteArray()
        val manifest = manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha256Hex(apkBytes), size = apkBytes.size.toLong())
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        server.enqueue(jsonResponse(manifest))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())

        val controller = createTestController(context, forwardingClient(), scope)
        val triggered = AtomicBoolean(false)
        val collector = launch(Dispatchers.Unconfined) {
            controller.state.collect { st ->
                if (st is UpdateState.NeedsInstallPermission && triggered.compareAndSet(false, true)) {
                    shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
                    controller.onInstallPermissionResult()
                }
            }
        }
        try {
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            controller.startUpdate()
            awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
            assertTrue(triggered.get())
            assertEquals(apkBytes.toList(), TestPackageInstallerShadow.openedSessions.single().writtenBytes().toList())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun stateCallback_syncStartUpdateFromFailed_succeeds() = runBlocking {
        val apkBytes = "rb2-failed-retry-apk".toByteArray()
        val manifest = manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha256Hex(apkBytes), size = apkBytes.size.toLong())
        server.enqueue(jsonResponse(manifest))
        server.enqueue(MockResponse.Builder().code(500).body("transient").build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())

        val controller = createTestController(context, forwardingClient(), scope)
        val retried = AtomicBoolean(false)
        val collector = launch(Dispatchers.Unconfined) {
            controller.state.collect { st ->
                if (st is UpdateState.Failed && st.failure == UpdateFailure.Download && retried.compareAndSet(false, true)) {
                    controller.startUpdate()
                }
            }
        }
        try {
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            controller.startUpdate()
            awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
            assertTrue(retried.get())
            assertEquals(apkBytes.toList(), TestPackageInstallerShadow.openedSessions.single().writtenBytes().toList())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun stateCallback_syncCheckNowFromUpToDateAndFailedCheck_succeeds() = runBlocking {
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_CURRENT_VC)))
        server.enqueue(MockResponse.Builder().code(500).body("err").build())
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))

        val controller = createTestController(context, forwardingClient(), scope)
        val triggeredUpToDate = AtomicBoolean(false)
        val triggeredFailed = AtomicBoolean(false)
        val collector = launch(Dispatchers.Unconfined) {
            controller.state.collect { st ->
                if (st == UpdateState.UpToDate && triggeredUpToDate.compareAndSet(false, true)) {
                    controller.checkNow()
                } else if (st == UpdateState.Failed(null, UpdateFailure.Check) && triggeredFailed.compareAndSet(false, true)) {
                    controller.checkNow()
                }
            }
        }
        try {
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            assertTrue(triggeredUpToDate.get())
            assertTrue(triggeredFailed.get())
            assertEquals(TEST_NEXT_VC, (controller.state.value as UpdateState.Available).manifest.versionCode)
            assertEquals(3, server.requestCount)
        } finally {
            collector.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // R-B3 回归：cancel() 后立即重启同版本下载，旧协程清理不得误删新下载的 .part 文件
    // -------------------------------------------------------------------------

    @Test
    fun cancelThenImmediateRestartSameVersion_oldCleanupDoesNotDeleteNewPartFile() = runBlocking {
        val apkBytes = ByteArray(16 * 1024) { (it % 199).toByte() }
        val manifest = manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha256Hex(apkBytes), size = apkBytes.size.toLong())
        val firstDownloadWroteChunk = CountDownLatch(1)
        val allowFirstCleanup = CountDownLatch(1)
        val secondDownloadWroteChunk = CountDownLatch(1)
        val allowSecondFinish = CountDownLatch(1)
        val apkDownloadAttempt = AtomicInteger(0)

        val racingClient = createForwardingClient(server).newBuilder()
            .addInterceptor { chain ->
                val resp = chain.proceed(chain.request())
                if (!chain.request().url.encodedPath.endsWith(".apk")) return@addInterceptor resp
                val attempt = apkDownloadAttempt.incrementAndGet()
                val body = resp.body
                val gatedSource = object : ForwardingSource(body.source()) {
                    var readCalls = 0
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        readCalls++
                        if (attempt == 1 && readCalls == 2) {
                            firstDownloadWroteChunk.countDown()
                            // Hold old coroutine until test starts 2nd download, then fail so old finally runs cleanup
                            allowFirstCleanup.await(5, TimeUnit.SECONDS)
                            throw IOException("Simulated delayed cancel unwind")
                        }
                        if (attempt == 2 && readCalls == 2) {
                            secondDownloadWroteChunk.countDown()
                            allowSecondFinish.await(5, TimeUnit.SECONDS)
                        }
                        return super.read(sink, minOf(byteCount, 4096L))
                    }
                }
                resp.newBuilder()
                    .body(gatedSource.buffer().asResponseBody(body.contentType(), body.contentLength()))
                    .build()
            }
            .build()
            .also { clients += it }

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                } else {
                    jsonResponse(manifest)
                }
        }

        val controller = createTestController(context, racingClient, scope)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        assertTrue(firstDownloadWroteChunk.await(5, TimeUnit.SECONDS))

        // Cancel #1 while its IO thread is still unwinding, immediately restart same next version
        controller.cancel()
        assertEquals(UpdateState.Idle, controller.state.value)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        assertTrue(secondDownloadWroteChunk.await(5, TimeUnit.SECONDS))

        // Both distinct .part files exist concurrently before old cleanup unwinds
        assertEquals(2, updatesDir.listFiles().orEmpty().count { it.name.endsWith(".part") })

        // Let old download #1 unwind and run its finally cleanup -> must ONLY delete its own .part file
        allowFirstCleanup.countDown()
        awaitCondition { updatesDir.listFiles().orEmpty().count { it.name.endsWith(".part") } == 1 }

        // Now let download #2 complete -> renameTo & verify & commit MUST succeed
        allowSecondFinish.countDown()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }

        val session = TestPackageInstallerShadow.openedSessions.single()
        assertEquals(apkBytes.toList(), session.writtenBytes().toList())
        assertTrue(File(updatesDir, "$TEST_NEXT_VC.apk").isFile)
        assertTrue(updatesDir.listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    // -------------------------------------------------------------------------
    // 验收 11：初始化清理旧 APK、全部 .part 与遗留未提交会话
    // -------------------------------------------------------------------------

    @Test
    fun startupCleanup_deletesStaleApksAndAllParts_keepsNewerApk_andAbandonsOrphanSessions() = runBlocking {
        File(updatesDir, "$TEST_OLDER_VC.apk").writeBytes("old".toByteArray())
        File(updatesDir, "$TEST_CURRENT_VC.apk").writeBytes("current".toByteArray())
        File(updatesDir, "$TEST_NEXT_VC.apk").writeBytes("newer".toByteArray())
        File(updatesDir, "$TEST_NEXT_VC-1.apk.part").writeBytes("partial".toByteArray())

        val pi = context.packageManager.packageInstaller
        val sid1 = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        val sid2 = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))

        createTestController(
            context = context,
            httpClient = forwardingClient(),
            scope = scope,
        )

        awaitCondition {
            val files = updatesDir.listFiles().orEmpty().map { it.name }.sorted()
            files == listOf("$TEST_NEXT_VC.apk") && TestPackageInstallerShadow.abandonedSessionIds.containsAll(listOf(sid1, sid2))
        }

        val remaining = updatesDir.listFiles().orEmpty().map { it.name }.sorted()
        assertEquals(listOf("$TEST_NEXT_VC.apk"), remaining)
        assertTrue(TestPackageInstallerShadow.abandonedSessionIds.containsAll(listOf(sid1, sid2)))
        assertTrue(pi.mySessions.isEmpty())
    }
}
