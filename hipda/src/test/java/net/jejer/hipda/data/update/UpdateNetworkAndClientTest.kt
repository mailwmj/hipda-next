package net.jejer.hipda.data.update

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dagger.Provides
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.BuildConfig
import net.jejer.hipda.data.network.AppCookieInterceptor
import net.jejer.hipda.data.network.BrowserHeaderInterceptor
import net.jejer.hipda.data.network.ManualRedirectInterceptor
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.di.UpdateHttpClient
import net.jejer.hipda.di.UpdateModule
import okhttp3.CookieJar
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * UPD-1 验收 4（白名单与重定向反例）、验收 5（正常多跳）、验收 10b（@UpdateHttpClient 配置）、
 * 验收 10c（清单解析与大小上限），以及 V-4 / S1 回归测试。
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
class UpdateNetworkAndClientTest {

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private val clients = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
        context = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(context)
        context.getSharedPreferences(DefaultUpdateController.PREFS_NAME, Application.MODE_PRIVATE).edit().clear().commit()
        updatesDirFor(context).deleteRecursively()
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
        updatesDirFor(context).deleteRecursively()
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
    }

    private fun forwardingClient(origins: MutableList<String> = CopyOnWriteArrayList()): OkHttpClient =
        createForwardingClient(server, origins).also { clients += it }

    // -------------------------------------------------------------------------
    // 验收 10b：@UpdateHttpClient 客户端配置与 Hilt 注解
    // -------------------------------------------------------------------------

    @Test
    fun updateHttpClient_hasNoForumInterceptors_noCookies_expectedUa_andDoesNotAutoFollow302() {
        val method = UpdateModule.Companion::class.java.getDeclaredMethod("provideUpdateOkHttpClient")
        assertTrue(method.isAnnotationPresent(Provides::class.java))
        assertTrue(method.isAnnotationPresent(Singleton::class.java))
        assertTrue(method.isAnnotationPresent(UpdateHttpClient::class.java))

        val client = UpdateModule.provideUpdateOkHttpClient().also { clients += it }
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertEquals(CookieJar.NO_COOKIES, client.cookieJar)
        assertEquals(15_000, client.connectTimeoutMillis)
        assertEquals(30_000, client.readTimeoutMillis)
        assertTrue(client.networkInterceptors.isEmpty())
        assertTrue(
            "不得挂载任何论坛拦截器",
            client.interceptors.none {
                it is ManualRedirectInterceptor ||
                    it is BrowserHeaderInterceptor ||
                    it is AppCookieInterceptor ||
                    it is TransportInterceptor
            },
        )

        server.enqueue(redirectResponse("https://release-assets.githubusercontent.com/next.apk"))
        client.newCall(Request.Builder().url(server.url("/releases/latest/download/update.json")).build())
            .execute()
            .use { response ->
                assertEquals(302, response.code)
            }
        assertEquals(1, server.requestCount)
        val recorded = server.takeRequest()
        assertEquals("HiPDA-Next/${BuildConfig.VERSION_NAME}", recorded.headers["User-Agent"])
    }

    // -------------------------------------------------------------------------
    // 验收 4：白名单与重定向反例（每条单独测试，断言目标服务器 0 请求且失败）
    // -------------------------------------------------------------------------

    @Test
    fun whitelist_rejectsHttpGithubUrlWithZeroRequests() = assertDirectUrlRejected("http://github.com/mailwmj/hipda-next/releases/latest/download/update.json")

    @Test
    fun whitelist_rejectsEvilHostWithZeroRequests() = assertDirectUrlRejected("https://evil.example/update.json")

    @Test
    fun whitelist_rejectsSuffixSpoofHostWithZeroRequests() = assertDirectUrlRejected("https://github.com.evil.example/update.json")

    @Test
    fun whitelist_rejectsUserInfoUrlWithZeroRequests() = assertDirectUrlRejected("https://user@github.com/mailwmj/hipda-next/releases/latest/download/update.json")

    @Test
    fun whitelist_rejectsNonDefaultPortWithZeroRequests() = assertDirectUrlRejected("https://github.com:8443/mailwmj/hipda-next/releases/latest/download/update.json")

    @Test
    fun whitelist_rejectsBackslashParsingDifferentialUrlWithZeroRequests() = assertDirectUrlRejected("https://github.com\\@evil.example/update.json")

    @Test
    fun whitelist_rejectsRedirectDowngradeToHttpWithZeroSecondHopRequests() = runBlocking {
        val origins = CopyOnWriteArrayList<String>()
        val client = forwardingClient(origins)
        server.enqueue(redirectResponse("http://release-assets.githubusercontent.com/asset.json"))
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
        assertEquals("仅首跳到达服务器，降级后的 http 目标必须 0 请求", 1, server.requestCount)
        assertEquals(1, origins.size)
    }

    @Test
    fun whitelist_rejectsRedirectToEvilHostWithZeroSecondHopRequests() = runBlocking {
        val origins = CopyOnWriteArrayList<String>()
        val client = forwardingClient(origins)
        server.enqueue(redirectResponse("https://evil.example/update.json"))
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
        assertEquals("evil.example 目标必须 0 请求", 1, server.requestCount)
        assertFalse(origins.any { "evil.example" in it })
    }

    @Test
    fun whitelist_rejectsRedirectToBackslashDifferentialWithZeroSecondHopRequests() = runBlocking {
        val origins = CopyOnWriteArrayList<String>()
        val client = forwardingClient(origins)
        server.enqueue(redirectResponse("https://github.com\\@evil.example/asset"))
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun whitelist_rejectsSixConsecutiveRedirects() = runBlocking {
        val client = forwardingClient()
        repeat(7) { idx ->
            server.enqueue(redirectResponse("https://github.com/mailwmj/hipda-next/hop/${idx + 1}"))
        }
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
        assertEquals("初始 1 次 + 最多 5 跳重定向 = 最多 6 个请求，第 6 次 302 必须中止", 6, server.requestCount)
    }

    @Test
    fun whitelist_rejectsManifestApkUrlFileSchemeWithZeroApkRequests() =
        assertManifestBadApkUrlRejected("file:///sdcard/x.apk")

    @Test
    fun whitelist_rejectsManifestApkUrlContentSchemeWithZeroApkRequests() =
        assertManifestBadApkUrlRejected("content://com.example.provider/x.apk")

    @Test
    fun whitelist_rejectsManifestApkUrlJavascriptSchemeWithZeroApkRequests() =
        assertManifestBadApkUrlRejected("javascript:alert(1)")

    @Test
    fun whitelist_rejectsManifestApkUrlBackslashDifferentialWithZeroApkRequests() =
        assertManifestBadApkUrlRejected("https://github.com\\@evil.example/hipda.apk")

    // S1 回归：相对重定向 query 中含 "://" 或 "@"" 不应被误拒
    @Test
    fun whitelist_allowsRelativeRedirectWithSchemeDelimiterInQuery() = runBlocking {
        val client = forwardingClient()
        server.enqueue(redirectResponse("/asset/update.json?origin=https://foo@bar.com"))
        server.enqueue(redirectResponse("/asset/final.json?proto=https://"))
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC)))
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }

        assertEquals(TEST_NEXT_VC, (controller.state.value as UpdateState.Available).manifest.versionCode)
        assertEquals(3, server.requestCount)
    }

    private fun assertDirectUrlRejected(badUrl: String) = runBlocking {
        val origins = CopyOnWriteArrayList<String>()
        val client = forwardingClient(origins)
        try {
            UpdateNetwork.executeAllowedGet(client, badUrl) { _, _ -> Unit }
            fail("Expected disallowed URL to throw: $badUrl")
        } catch (_: IOException) {
            // Expected
        }
        assertEquals("被拒地址不得发出任何请求: $badUrl", 0, server.requestCount)
        assertTrue("被拒地址不得进入 OkHttp 拦截器: $origins", origins.isEmpty())
    }

    private fun assertManifestBadApkUrlRejected(badApkUrl: String) = runBlocking {
        val client = forwardingClient()
        server.enqueue(jsonResponse(manifestJsonString(apkUrl = badApkUrl)))
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
        assertEquals("除 update.json 外不得向非法 apkUrl 发起任何请求", 1, server.requestCount)
    }

    // -------------------------------------------------------------------------
    // 验收 5：正常多跳跳转（github.com -> release-assets.githubusercontent.com -> 200）
    // -------------------------------------------------------------------------

    @Test
    fun normalRedirects_githubToReleaseAssetsAndRelativeLocation_succeedsDownloadAndInstall() = runBlocking {
        val apkBytes = "valid-apk-payload-0.6.0".toByteArray()
        val sha = sha256Hex(apkBytes)
        val origins = CopyOnWriteArrayList<String>()
        val client = forwardingClient(origins)
        TestPackageManagerShadow.archiveLongVersionCode = TEST_NEXT_VC.toLong()

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val origHost = request.headers["X-Orig-Host"]
                return when (origHost to request.url.encodedPath) {
                    "github.com" to "/mailwmj/hipda-next/releases/latest/download/update.json" ->
                        redirectResponse("/mailwmj/hipda-next/releases/download/v0.6.0/update.json")
                    "github.com" to "/mailwmj/hipda-next/releases/download/v0.6.0/update.json" ->
                        redirectResponse("https://release-assets.githubusercontent.com/assets/update.json")
                    "release-assets.githubusercontent.com" to "/assets/update.json" ->
                        jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = apkBytes.size.toLong()))
                    "github.com" to "/mailwmj/hipda-next/releases/download/v0.6.0/hipda-next-v0.6.0.apk" ->
                        redirectResponse("https://objects.githubusercontent.com/redirect-hop/hipda-next-v0.6.0.apk")
                    "objects.githubusercontent.com" to "/redirect-hop/hipda-next-v0.6.0.apk" ->
                        redirectResponse("https://release-assets.githubusercontent.com/assets/hipda-next-v0.6.0.apk")
                    "release-assets.githubusercontent.com" to "/assets/hipda-next-v0.6.0.apk" ->
                        MockResponse.Builder().code(200).body(okio.Buffer().write(apkBytes)).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }

        val controller = createTestController(context, client, scope)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }

        controller.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }

        val session = TestPackageInstallerShadow.openedSessions.single()
        assertEquals(apkBytes.toList(), session.writtenBytes().toList())
        assertTrue(origins.contains("https://github.com:443/mailwmj/hipda-next/releases/latest/download/update.json"))
        assertTrue(origins.contains("https://release-assets.githubusercontent.com:443/assets/hipda-next-v0.6.0.apk"))
    }

    // -------------------------------------------------------------------------
    // 验收 10c：清单解析（未知字段、64 KiB 上限、字段边界、minSdk、versionCode）
    // -------------------------------------------------------------------------

    @Test
    fun manifestParsing_acceptsUnknownFields() = runBlocking {
        val client = forwardingClient()
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, extraFieldJson = "\"futureFlag\":true,\"channel\":\"stable\"")))
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        val available = controller.state.value as UpdateState.Available
        assertEquals(TEST_NEXT_VC, available.manifest.versionCode)
    }

    @Test
    fun manifestParsing_abortsWhenBodyExceeds64KiB() = runBlocking {
        val client = forwardingClient()
        val hugePadding = "a".repeat(70 * 1024)
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .chunkedBody("{\"notes\":\"$hugePadding\"}", 4096)
                .build(),
        )
        val controller = createTestController(context, client, scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Failed }
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
    }

    @Test
    fun manifestParsing_rejectsInvalidSizeAndSha256() = runBlocking {
        val client = forwardingClient()
        val invalidPayloads = listOf(
            manifestJsonString(size = 0L),
            manifestJsonString(size = 201L * 1024L * 1024L),
            manifestJsonString(sha256 = "not-a-valid-sha256"),
            manifestJsonString(sha256 = "z".repeat(64)),
            manifestJsonString(versionCode = 0),
            manifestJsonString(minSdk = 0),
        )
        for (payload in invalidPayloads) {
            server.enqueue(jsonResponse(payload))
            val controller = createTestController(context, client, scope)
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Failed }
            assertEquals("非法清单应判 Check 失败: $payload", UpdateState.Failed(null, UpdateFailure.Check), controller.state.value)
        }
    }

    // V-4 回归（原样拷自 verify/UPD-1-probes @ eeb2a58）
    @Test
    fun probe_manifest_negativeMinSdkRejectedAsInvalid() = runBlocking {
        // minSdk <= 0 is malformed negative value; should be rejected as Check failure instead of Available
        server.enqueue(MockResponse.Builder().code(200).body(manifestJsonString(minSdk = -1)).build())
        val c1 = createTestController(context, forwardingClient(), scope)
        c1.checkNow()
        val terminal = withTimeout(5_000) { c1.state.first { it != UpdateState.Idle && it != UpdateState.Checking } }
        assertEquals("Negative minSdk should be rejected as Failed(Check)", UpdateState.Failed(null, UpdateFailure.Check), terminal)
    }

    @Test
    fun manifestParsing_higherMinSdkOrNonNewerVersion_isUpToDateOnManualAndIdleOnAuto() = runBlocking {
        val client = forwardingClient()
        // 1. minSdk=35 > Build.VERSION.SDK_INT (34)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, minSdk = 35)))
        val manualMinSdkController = createTestController(context, client, scope)
        manualMinSdkController.checkNow()
        awaitCondition { manualMinSdkController.state.value == UpdateState.UpToDate }

        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, minSdk = 35)))
        val autoMinSdkController = createTestController(context, client, scope)
        autoMinSdkController.autoCheckOnLaunch()
        awaitCondition { server.requestCount == 2 }
        delay(50L)
        assertEquals(UpdateState.Idle, autoMinSdkController.state.value)

        // 2. versionCode <= BuildConfig.VERSION_CODE (same & older)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_CURRENT_VC, minSdk = 26)))
        val sameVersionController = createTestController(context, client, scope)
        sameVersionController.checkNow()
        awaitCondition { sameVersionController.state.value == UpdateState.UpToDate }

        server.enqueue(jsonResponse(manifestJsonString(versionCode = TEST_OLDER_VC, minSdk = 26)))
        val olderVersionController = createTestController(context, client, scope)
        olderVersionController.checkNow()
        awaitCondition { olderVersionController.state.value == UpdateState.UpToDate }
    }
}
