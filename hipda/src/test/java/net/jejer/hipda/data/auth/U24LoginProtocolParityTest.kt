package net.jejer.hipda.data.auth

import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.network.AppCookieInterceptor
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.ui.challenge.TestWebViewCookieAccess
import okhttp3.Cookie
import okhttp3.OkHttpClient
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class U24LoginProtocolParityTest {
    @Test
    fun successfulLoginPreservesBothCloudflareCookiesAndPostsExactGbkFields() = runBlocking {
        U24LoopbackForum().use { forum ->
            val repository = forum.repository()
            val cloudflare = mapOf("cf_clearance" to "probe-clearance", "__cf_bm" to "probe-bot")
            val stale = cloudflare + mapOf("cdb_auth" to "stale-auth", "cdb_sid" to "stale-sid")
            stale.forEach { (name, value) ->
                val header = "$name=$value; Path=/"
                forum.webView.seedCookie(forum.root, header)
                forum.cookies.saveFromResponse(forum.root, listOf(checkNotNull(Cookie.parse(forum.root, header))))
            }

            forum.server.enqueue(u24Html(U24_FORM))
            forum.server.enqueue(u24Html(U24_SUCCESS_XML, headers = listOf("Set-Cookie" to "cdb_auth=fresh-auth; Path=/")))
            forum.server.enqueue(u24Html(u24Session("8123", "验证会员")))

            val result = repository.login(U24_USERNAME, U24_PASSWORD, 2, U24_ANSWER)
            assertTrue("interactive login should succeed", result is LoginResult.Success)
            val account = (result as LoginResult.Success).account
            assertEquals("8123", account.uid)
            assertEquals("验证会员", account.username)
            assertEquals(U24_PASSWORD_MD5, account.passwordMd5)
            assertEquals(U24_ANSWER, account.securityAnswer)
            assertEquals("8123", forum.credentials.currentActiveUid())

            val form = forum.request()
            val submit = forum.request()
            val verify = forum.request()
            assertEquals(3, forum.server.requestCount)
            assertEquals("GET /forum/logging.php?action=login", "${form.method} ${form.target}")
            assertEquals("POST /forum/logging.php?action=login&loginsubmit=yes&inajax=1", "${submit.method} ${submit.target}")
            assertEquals("GET /forum/index.php", "${verify.method} ${verify.target}")
            assertEquals(cloudflare, cookiePairs(form.headers["Cookie"]))
            assertEquals(cloudflare, cookiePairs(submit.headers["Cookie"]))
            assertEquals(cloudflare + ("cdb_auth" to "fresh-auth"), cookiePairs(verify.headers["Cookie"]))
            val expectedFields = mapOf(
                "m_formhash" to U24_FORMHASH,
                "referer" to forum.server.url("/forum/index.php").toString(),
                "loginfield" to "username",
                "username" to U24_USERNAME,
                "password" to U24_PASSWORD_MD5,
                "questionid" to "2",
                "answer" to U24_ANSWER,
                "cookietime" to "2592000",
            )
            assertEquals("application/x-www-form-urlencoded; charset=GBK", submit.headers["Content-Type"])
            val pairs = checkNotNull(submit.body).utf8().split('&')
            assertEquals(expectedFields.size, pairs.size)
            assertEquals(expectedFields.mapValues { URLEncoder.encode(it.value, U24_GBK.name()) }, pairs.associate {
                it.substringBefore('=') to it.substringAfter('=')
            })
            assertEquals(cloudflare + ("cdb_auth" to "fresh-auth"), forum.cookies.snapshot().associate { it.name to it.value })
            assertEquals(cloudflare, cookiePairs(forum.webView.getCookie(forum.root.toString())))
        }
    }

    private fun cookiePairs(header: String?): Map<String, String> = checkNotNull(header).split("; ").associate {
        it.substringBefore('=') to it.substringAfter('=')
    }
}

internal class U24LoopbackForum(
    val solver: ChallengeSolver = ChallengeSolver { error("Unexpected challenge during login probe") },
) : AutoCloseable {
    val server = MockWebServer().apply { start() }
    val root = server.url("/")
    val credentials = FakeCredentialsStore()
    val settings = FakeSettingsRepository(AppSettings(forumServer = root.toString()))
    val cookies = InMemorySiteCookieStore()
    val webView = TestWebViewCookieAccess()
    val detector = ChallengeDetector()
    val client = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .callTimeout(5, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            check(chain.request().url.host == root.host && chain.request().url.port == root.port) {
                "Login probe attempted to call outside its MockWebServer"
            }
            chain.proceed(chain.request())
        }
        .addInterceptor(AppCookieInterceptor(cookies))
        .build()
    val gateway = SiteAccessGateway(client, detector, solver)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun repository(): DefaultAuthRepository = DefaultAuthRepository(
        credentialsStore = credentials,
        siteCookieStore = cookies,
        settingsRepository = settings,
        siteAccessGateway = gateway,
        recoveryGateway = gateway,
        clock = { 0L },
        scope = scope,
        webViewCookieAccess = webView,
        cookieDispatcher = Dispatchers.IO,
    )

    fun request(): RecordedRequest = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)) {
        "Expected an HTTP request to the loopback forum"
    }

    override fun close() {
        scope.cancel()
        client.connectionPool.evictAll()
        server.close()
    }
}

internal val U24_GBK: Charset = Charset.forName("GBK")
internal const val U24_USERNAME = "探针账号"
internal const val U24_PASSWORD = "ProbePass_4Q7"
internal const val U24_ANSWER = "蓝色星星"
internal const val U24_FORMHASH = "f07ab819"
internal val U24_PASSWORD_MD5 = MessageDigest.getInstance("MD5")
    .digest(U24_PASSWORD.toByteArray()).joinToString("") { "%02x".format(it) }
internal const val U24_FORM = """<form><input type="hidden" name="formhash" value="$U24_FORMHASH"></form>"""
internal const val U24_SUCCESS_XML = "<root><![CDATA[<p>欢迎您回来，探针账号</p>]]></root>"

internal fun u24Html(
    body: String,
    status: Int = 200,
    headers: List<Pair<String, String>> = emptyList(),
): MockResponse = MockResponse.Builder()
    .code(status)
    .addHeader("Content-Type", "text/html; charset=GBK")
    .apply { headers.forEach { (name, value) -> addHeader(name, value) } }
    .body(Buffer().write(body.toByteArray(U24_GBK)))
    .build()

internal fun u24Session(uid: String, username: String): String =
    """<div id="umenu"><cite><a href="space.php?uid=$uid">$username</a></cite></div>"""
