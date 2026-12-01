package net.jejer.hipda.data.update

import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import mockwebserver3.SocketHandler
import net.jejer.hipda.BuildConfig
import net.jejer.hipda.di.UpdateModule
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class UpdateProbesNetworkAndManifestTest {

    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var updatesDir: File
    private lateinit var scope: CoroutineScope
    private val interceptedUrls = CopyOnWriteArrayList<HttpUrl>()
    private val clientsToClose = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
        context = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(context)
        context.getSharedPreferences(DefaultUpdateController.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        updatesDir = updatesDirFor(context).apply {
            deleteRecursively()
            mkdirs()
        }
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        interceptedUrls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
        clientsToClose.forEach { client ->
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
        clientsToClose.clear()
        server.close()
        updatesDir.deleteRecursively()
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
    }

    private fun forwardingClient(): OkHttpClient {
        val base = UpdateModule.provideUpdateOkHttpClient()
        return base.newBuilder()
            .addInterceptor(
                Interceptor { chain ->
                    val req = chain.request()
                    val url = req.url
                    interceptedUrls.add(url)
                    val forwardedUrl = url.newBuilder()
                        .scheme("http")
                        .host(server.hostName)
                        .port(server.port)
                        .build()
                    val forwarded = req.newBuilder()
                        .url(forwardedUrl)
                        .header("X-Original-Host", url.host)
                        .header("X-Original-Url", url.toString())
                        .build()
                    chain.proceed(forwarded)
                },
            )
            .build()
            .also(clientsToClose::add)
    }

    private fun newController(
        client: OkHttpClient = forwardingClient(),
        clockMs: () -> Long = { 1_700_000_000_000L },
    ): DefaultUpdateController = DefaultUpdateController(
        context = context,
        httpClient = client,
        clockMs = clockMs,
        scope = scope,
    )

    private suspend fun awaitCheckTerminal(controller: DefaultUpdateController): UpdateState =
        withTimeout(5_000) {
            controller.state.first { it !is UpdateState.Idle && it !is UpdateState.Checking }
        }

    private fun validManifestJson(
        versionCode: Int = 600,
        versionName: String = "0.6.0",
        apkUrl: String = "https://github.com/mailwmj/hipda-next/releases/download/v0.6.0/hipda-next-v0.6.0.apk",
        sha256: String = "a".repeat(64),
        size: Long = 1024L,
        notes: String = "修复若干问题",
        minSdk: Int? = 26,
    ): String {
        val minSdkEntry = if (minSdk != null) ""","minSdk":$minSdk""" else ""
        return """{"versionCode":$versionCode,"versionName":"$versionName","apkUrl":"$apkUrl","sha256":"$sha256","size":$size,"notes":"$notes"$minSdkEntry}"""
    }

    // -------------------------------------------------------------------------
    // P1: @UpdateHttpClient 配置隔离检查
    // -------------------------------------------------------------------------

    @Test
    fun probe_clientConfig_noCookies_noRedirects_customUa_ignores302() = runBlocking {
        val client = UpdateModule.provideUpdateOkHttpClient().also(clientsToClose::add)
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertEquals(CookieJar.NO_COOKIES, client.cookieJar)

        val testClient = forwardingClient()
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "https://release-assets.githubusercontent.com/next")
                .addHeader("Set-Cookie", "user_session=leaked_secret; Path=/; HttpOnly")
                .build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("ok").build())

        testClient.newCall(
            Request.Builder().url("https://github.com/mailwmj/hipda-next/releases/latest/download/update.json").build(),
        ).execute().use { res ->
            assertEquals(302, res.code)
        }
        testClient.newCall(
            Request.Builder().url("https://github.com/mailwmj/hipda-next/releases/latest/download/update.json").build(),
        ).execute().use { res ->
            assertEquals(200, res.code)
        }

        assertEquals(2, server.requestCount)
        val req1 = server.takeRequest()
        val req2 = server.takeRequest()
        assertEquals("HiPDA-Next/${BuildConfig.VERSION_NAME}", req1.headers["User-Agent"])
        assertEquals(null, req2.headers["Cookie"])
    }

    // -------------------------------------------------------------------------
    // P2: 白名单绕过尝试（直连 apkUrl + check/download 3xx 重定向）
    // -------------------------------------------------------------------------

    @Test
    fun probe_whitelist_disallowedApkUrls_makeZeroApkRequestsAndFailCheck() = runBlocking {
        val disallowedUrls = listOf(
            "http://github.com/mailwmj/hipda-next/releases/download/v0.6.0/app.apk",
            "https://evil.example/app.apk",
            "https://github.com.evil.example/app.apk",
            "https://evilgithub.com/app.apk",
            "https://github.com./mailwmj/hipda-next/releases/download/v0.6.0/app.apk",
            "https://xn--gthub-1sa.com/app.apk",
            "https://g\u0456thub.com/app.apk",
            "https://[::1]/app.apk",
            "https://[2606:50c0:8000::154]/app.apk",
            "https://127.0.0.1/app.apk",
            "https://user@github.com/app.apk",
            "https://user:pass@github.com/app.apk",
            "https://@github.com/app.apk",
            "https://github.com:8443/app.apk",
            "https://github.com:80/app.apk",
            "https://github.com\\@evil.example/app.apk",
            "https://github.com\\evil.example/app.apk",
            "https://github.com%2F@evil.example/app.apk",
            "https://github.com%2Fevil.example/app.apk",
            "https://evil.example%40github.com/app.apk",
            "https://github.com%2E/app.apk",
            "file:///sdcard/Download/x.apk",
            "content://media/external/file/1",
            "javascript:alert(1)",
            "data:application/vnd.android.package-archive;base64,AA==",
        )

        disallowedUrls.forEach { badUrl ->
            val beforeCount = server.requestCount
            val beforeIntercepted = interceptedUrls.size
            server.enqueue(MockResponse.Builder().code(200).body(validManifestJson(apkUrl = badUrl)).build())

            val controller = newController()
            controller.checkNow()
            val terminal = awaitCheckTerminal(controller)
            assertEquals("Expected Failed(Check) for disallowed apkUrl: $badUrl", UpdateState.Failed(null, UpdateFailure.Check), terminal)
            assertEquals("Only update.json should be fetched for $badUrl", beforeCount + 1, server.requestCount)
            assertEquals("Only update.json should enter OkHttp for $badUrl", beforeIntercepted + 1, interceptedUrls.size)
        }
    }

    @Test
    fun probe_whitelist_disallowedRedirectsOnCheckAndDownload_neverHitForbiddenTarget() = runBlocking {
        val badLocations = listOf(
            "http://release-assets.githubusercontent.com/app.apk",
            "https://evil.example/app.apk",
            "https://github.com.evil.example/app.apk",
            "//evil.example/app.apk",
            "///evil.example/app.apk",
            "",
            "   ",
            "https://github.com./app.apk",
            "https://[::1]/app.apk",
            "https://github.com%2F@evil.example/app.apk",
            "https://github.com%2Fevil.example/app.apk",
            "https://github.com%2E/app.apk",
            "https://user@release-assets.githubusercontent.com/app.apk",
            "https://release-assets.githubusercontent.com:8443/app.apk",
            "file:///sdcard/evil.apk",
            "javascript:alert(1)",
        )

        // 1) Redirects during update.json check
        badLocations.forEach { loc ->
            val beforeReqs = server.requestCount
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", loc).build())
            val controller = newController()
            controller.checkNow()
            val terminal = awaitCheckTerminal(controller)
            assertEquals("Check redirect to '$loc' must fail", UpdateState.Failed(null, UpdateFailure.Check), terminal)
            assertEquals("Forbidden target '$loc' must receive 0 requests", beforeReqs + 1, server.requestCount)
        }

        // Missing Location header on 302
        val beforeMissing = server.requestCount
        server.enqueue(MockResponse.Builder().code(302).build())
        val cMissing = newController()
        cMissing.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(cMissing))
        assertEquals(beforeMissing + 1, server.requestCount)

        // 2) Redirects during APK download
        badLocations.forEach { loc ->
            val beforeReqs = server.requestCount
            val manifestJson = validManifestJson(size = 16L, sha256 = "b".repeat(64))
            server.enqueue(MockResponse.Builder().code(200).body(manifestJson).build())
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", loc).build())

            val controller = newController()
            controller.checkNow()
            val avail = awaitCheckTerminal(controller)
            assertTrue(avail is UpdateState.Available)
            controller.startUpdate()
            val dlFail = withTimeout(5_000) {
                controller.state.first { it is UpdateState.Failed }
            } as UpdateState.Failed
            assertEquals("APK redirect to '$loc' should fail with Download", UpdateFailure.Download, dlFail.failure)
            assertEquals("APK redirect to '$loc' must stop at 1st hop", beforeReqs + 2, server.requestCount)
        }
    }

    @Test
    fun probe_whitelist_validCaseMixedRelativeProtocolRelativeAnd5Hops_succeed() = runBlocking {
        val bodyBytes = "fake-apk-payload-0123456789".encodeToByteArray()
        val sha = sha256Hex(bodyBytes)
        val manifestJson = validManifestJson(
            apkUrl = "https://GitHub.COM/mailwmj/hipda-next/releases/latest/download/app.apk",
            sha256 = sha,
            size = bodyBytes.size.toLong(),
        )
        // Check: 5 valid hops (mixed case + relative + protocol-relative to allowed CDN + objects host) -> 200
        server.enqueue(MockResponse.Builder().code(301).addHeader("Location", "/mailwmj/hipda-next/releases/download/v0.6.0/update.json").build())
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "step2/update.json").build())
        server.enqueue(MockResponse.Builder().code(303).addHeader("Location", "//objects.githubusercontent.com/asset/update.json").build())
        server.enqueue(MockResponse.Builder().code(307).addHeader("Location", "https://Release-Assets.GithubUserContent.COM/final/update.json").build())
        server.enqueue(MockResponse.Builder().code(308).addHeader("Location", "/final2/update.json").build())
        server.enqueue(MockResponse.Builder().code(200).body(manifestJson).build())

        // Download: 2 hops -> 200
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "//release-assets.githubusercontent.com/cdn/app.apk").build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(bodyBytes)).build())

        val controller = newController()
        controller.checkNow()
        val avail = awaitCheckTerminal(controller)
        assertTrue("Expected Available after 5 valid hops, got $avail", avail is UpdateState.Available)

        controller.startUpdate()
        val postDl = withTimeout(5_000) {
            controller.state.first { it !is UpdateState.Available && it !is UpdateState.Downloading }
        }
        assertTrue("Expected NeedsInstallPermission, got $postDl", postDl is UpdateState.NeedsInstallPermission)
        assertEquals(8, server.requestCount)
    }

    @Test
    fun probe_redirects_sixHopsRejected_onCheckAndDownload() = runBlocking {
        // Check: 6 redirects -> fail before 7th request
        repeat(6) { idx ->
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://github.com/hop/$idx").build())
        }
        server.enqueue(MockResponse.Builder().code(200).body(validManifestJson()).build())
        val c1 = newController()
        c1.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(c1))
        assertEquals("Should stop after 6 responses (5 redirects followed + 6th 302 rejected)", 6, server.requestCount)
    }

    @Test
    fun probe_redirects_sixHopsRejected_onApkDownload() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(validManifestJson()).build())
        repeat(6) { idx ->
            server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://release-assets.githubusercontent.com/hop/$idx").build())
        }
        val controller = newController()
        controller.checkNow()
        assertTrue(awaitCheckTerminal(controller) is UpdateState.Available)

        controller.startUpdate()
        val terminal = withTimeout(5_000) { controller.state.first { it is UpdateState.Failed } } as UpdateState.Failed
        assertEquals(UpdateFailure.Download, terminal.failure)
        assertEquals(7, server.requestCount)
    }

    // -------------------------------------------------------------------------
    // P3: update.json 解析、边界、超大、UTF-8、BOM、minSdk、无 Content-Length
    // -------------------------------------------------------------------------

    @Test
    fun probe_manifest_missingAndWrongTypeAndBoundaryValues() = runBlocking {
        val invalidPayloads = listOf(
            """{"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":600,"apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":600,"versionName":"0.6.0","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":600,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","size":10,"notes":"x"}""",
            """{"versionCode":600,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","notes":"x"}""",
            """{"versionCode":600,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10}""",
            """{"versionCode":"abc","versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":true,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":600.5,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":600,"versionName":{"a":1},"apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            """{"versionCode":600,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":"abc","notes":"x"}""",
            """{"versionCode":600,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":null}""",
            validManifestJson(versionCode = -1),
            validManifestJson(versionCode = 0),
            """{"versionCode":2147483648,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            validManifestJson(versionName = "   "),
            validManifestJson(size = 0L),
            validManifestJson(size = -100L),
            validManifestJson(size = 200L * 1024L * 1024L + 1L),
            validManifestJson(sha256 = "a".repeat(63)),
            validManifestJson(sha256 = "a".repeat(65)),
            validManifestJson(sha256 = "g".repeat(64)),
            "",
            "{invalid json",
        )

        invalidPayloads.forEach { payload ->
            server.enqueue(MockResponse.Builder().code(200).body(payload).build())
            val c = newController()
            c.checkNow()
            assertEquals("Payload should fail check: $payload", UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(c))
        }
    }

    @Test
    fun probe_manifest_negativeMinSdkRejectedAsInvalid() = runBlocking {
        for (badMinSdk in listOf(-1, 0)) {
            server.enqueue(MockResponse.Builder().code(200).body(validManifestJson(minSdk = badMinSdk)).build())
            val c1 = newController()
            c1.checkNow()
            assertEquals(
                "minSdk=$badMinSdk should be rejected as Failed(Check)",
                UpdateState.Failed(null, UpdateFailure.Check),
                awaitCheckTerminal(c1),
            )
        }
    }

    @Test
    fun probe_manifest_stringQuotedInt_and_utf8Bom_handledWithoutCrash() = runBlocking {
        // kotlinx.serialization Json { ignoreUnknownKeys = true } coerces quoted integer strings; verify deterministic behavior
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"versionCode":"600","versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":10,"notes":"x"}""",
            ).build(),
        )
        val cQuoted = newController()
        cQuoted.checkNow()
        assertTrue(awaitCheckTerminal(cQuoted) is UpdateState.Available)

        // UTF-8 BOM prefix: EF BB BF + valid JSON -> kotlinx.serialization rejects leading BOM cleanly as Failed(Check) without crash
        val bomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + validManifestJson(notes = "带BOM中文").encodeToByteArray()
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(bomBytes)).build())
        val cBom = newController()
        cBom.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(cBom))
    }

    @Test
    fun probe_manifest_nonAsciiNotes_andExtraFields_andMaxIntVersionCode() = runBlocking {
        val validExtra = """{"versionCode":2147483647,"versionName":"9.9.9","apkUrl":"https://github.com/mailwmj/hipda-next/releases/download/v9.9.9/app.apk","sha256":"${"ABCDEF01".repeat(8)}","size":${200L * 1024L * 1024L},"notes":"第一行中文\n🚀 Emoji \"引号\" \\ 反斜杠","unknownNested":{"x":[1,2,3]}}"""
        server.enqueue(MockResponse.Builder().code(200).body(validExtra).build())
        val c1 = newController()
        c1.checkNow()
        val state1 = awaitCheckTerminal(c1)
        assertTrue("Expected Available, got $state1", state1 is UpdateState.Available)
        assertEquals("第一行中文\n🚀 Emoji \"引号\" \\ 反斜杠", (state1 as UpdateState.Available).manifest.notes)

        // Missing minSdk defaults to 26 -> Available on SDK 34; minSdk=35 > SDK 34 -> UpToDate
        server.enqueue(MockResponse.Builder().code(200).body(validManifestJson(minSdk = null)).build())
        val cDefault = newController()
        cDefault.checkNow()
        assertTrue(awaitCheckTerminal(cDefault) is UpdateState.Available)

        server.enqueue(MockResponse.Builder().code(200).body(validManifestJson(minSdk = 35)).build())
        val cHighMin = newController()
        cHighMin.checkNow()
        assertEquals(UpdateState.UpToDate, awaitCheckTerminal(cHighMin))
    }

    @Test
    @Config(sdk = [26])
    fun probe_manifest_minSdkBoundaryOnApi26() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(validManifestJson(minSdk = null)).build())
        val c26 = newController()
        c26.checkNow()
        assertTrue(awaitCheckTerminal(c26) is UpdateState.Available)

        server.enqueue(MockResponse.Builder().code(200).body(validManifestJson(minSdk = 27)).build())
        val c27 = newController()
        c27.checkNow()
        assertEquals(UpdateState.UpToDate, awaitCheckTerminal(c27))
    }

    @Test
    fun probe_manifest_64KiB_boundary_and_chunkedAndMissingContentLengthStreamingAbort() = runBlocking {
        // Exact 65536 bytes succeeds
        val prefix = """{"versionCode":600,"versionName":"0.6.0","apkUrl":"https://github.com/a.apk","sha256":"${"a".repeat(64)}","size":1024,"notes":""""
        val suffix = """"}"""
        val exactNotesLen = 65536 - prefix.toByteArray().size - suffix.toByteArray().size
        val exact64k = prefix + "x".repeat(exactNotesLen) + suffix
        assertEquals(65536, exact64k.toByteArray().size)
        server.enqueue(MockResponse.Builder().code(200).body(exact64k).build())
        val cExact = newController()
        cExact.checkNow()
        assertTrue(awaitCheckTerminal(cExact) is UpdateState.Available)

        // 65537 bytes (1 byte over 64 KiB) fails check
        val exactPlusOne = prefix + "x".repeat(exactNotesLen + 1) + suffix
        assertEquals(65537, exactPlusOne.toByteArray().size)
        server.enqueue(MockResponse.Builder().code(200).body(exactPlusOne).build())
        val cExactPlusOne = newController()
        cExactPlusOne.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(cExactPlusOne))

        // Chunked > 64 KiB stream (no Content-Length) aborts and fails check
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .chunkedBody(
                    Buffer().apply {
                        writeUtf8(prefix)
                        repeat(20) { writeUtf8("z".repeat(4096)) }
                        writeUtf8(suffix)
                    },
                    4096,
                )
                .build(),
        )
        val cOver = newController()
        cOver.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(cOver))

        // Content-Length > 64 KiB fails immediately
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .setHeader("Content-Length", (65537).toString())
                .body(exactPlusOne)
                .build(),
        )
        val cHeaderOver = newController()
        cHeaderOver.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(cHeaderOver))

        // HTTP 200 without Content-Length and without chunked encoding (Connection: close) > 64 KiB aborts
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .clearHeaders()
                .addHeader("Connection", "close")
                .socketHandler(
                    object : SocketHandler {
                        override fun handle(socket: okio.Socket) {
                            val sink = socket.sink.buffer()
                            sink.writeUtf8(exactPlusOne)
                            sink.flush()
                        }
                    },
                )
                .onResponseEnd(SocketEffect.CloseSocket())
                .build(),
        )
        val cNoLenOver = newController()
        cNoLenOver.checkNow()
        assertEquals(UpdateState.Failed(null, UpdateFailure.Check), awaitCheckTerminal(cNoLenOver))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class UpdateProbesManifestRegistrationTest {

    @Test
    fun probe_manifest_receiverExportedFalseAndRequestInstallPermission() {
        val app: Application = ApplicationProvider.getApplicationContext()
        val pm = app.packageManager
        val pkgInfo = pm.getPackageInfo(
            app.packageName,
            PackageManager.PackageInfoFlags.of((PackageManager.GET_RECEIVERS or PackageManager.GET_PERMISSIONS).toLong()),
        )
        assertTrue("android.permission.REQUEST_INSTALL_PACKAGES" in pkgInfo.requestedPermissions.orEmpty())
        val receiver = pkgInfo.receivers?.firstOrNull { it.name == UpdateInstallReceiver::class.java.name }
        assertNotNull("UpdateInstallReceiver must be registered in AndroidManifest.xml", receiver)
        assertFalse("UpdateInstallReceiver must have exported=false", receiver!!.exported)
    }
}
