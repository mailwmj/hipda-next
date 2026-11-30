package net.jejer.hipda.data.auth

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.di.AuthModule
import net.jejer.hipda.feature.common.UiError
import net.jejer.hipda.feature.common.UiErrorMapper
import net.jejer.hipda.feature.settings.AndroidSettingsErrorLogStore
import okhttp3.Cookie
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class U24LoginFailureProbeTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun getAlertEchoDoesNotExposeCredentials() = runBlocking {
        verifyEchoes(Stage.Form, LoginFailureReason.SiteMessage, "SITE_MESSAGE")
    }

    @Test
    fun postAlertEchoDoesNotExposeCredentials() = runBlocking {
        verifyEchoes(Stage.Submit, LoginFailureReason.UnrecognizedSubmitResponse, "UNRECOGNIZED_SUBMIT_RESPONSE")
    }

    @Test
    fun verifyResponseWithEchoIgnoresTheBody() = runBlocking {
        verifyEchoes(Stage.Verify, LoginFailureReason.SessionNotConfirmed, "SESSION_NOT_CONFIRMED")
    }

    @Test
    fun httpErrorsAtEveryStageIgnoreTheirResponseBodies() = runBlocking {
        for (stage in Stage.entries) {
            verifyEchoes(stage, LoginFailureReason.HttpStatus(502), "HTTP_STATUS", status = 502)
        }
    }

    @Test
    fun interruptedBodiesAtEveryStageIgnorePartialPayloads() = runBlocking {
        for (stage in Stage.entries) {
            verifyEchoes(stage, null, "NETWORK_ERROR", disconnect = true)
        }
    }

    @Test
    fun explicitFailuresEachAppendARecordAndSilentFailureLeavesBytesUntouched() = runBlocking {
        withForum { forum, repository, log ->
            assertTrue(repository.login("", U24_PASSWORD) is LoginResult.InvalidCredentials)
            assertTrue(repository.login(U24_USERNAME, "") is LoginResult.InvalidCredentials)
            assertEquals(0, forum.server.requestCount)
            assertFalse(log.exists())

            forum.settings.setForumServer("invalid probe address")
            val config = repository.login(U24_USERNAME, U24_PASSWORD)
            assertEquals(LoginFailureReason.InvalidServerAddress, (config as LoginResult.Failure).reason)
            assertRecord(log, 1, "config", "INVALID_SERVER_ADDRESS", "none", "none")
            forum.settings.setForumServer(forum.root.toString())

            forum.server.enqueue(u24Html("<p>空表单</p>"))
            val missingForm = repository.login(U24_USERNAME, U24_PASSWORD)
            assertEquals(LoginFailureReason.Other, (missingForm as LoginResult.Failure).reason)
            assertRecord(log, 2, "form", "FORM_UNAVAILABLE", "200", "none")

            repeat(2) { forum.server.enqueue(u24Html(u24Session("99", "另一个账号"))) }
            val conflict = repository.login(U24_USERNAME, U24_PASSWORD)
            assertEquals(LoginFailureReason.Other, (conflict as LoginResult.Failure).reason)
            assertRecord(log, 3, "form", "CONFLICTING_SESSION", "200", "none")

            val unknownAccount = repository.switchAccount("8112")
            assertEquals(LoginFailureReason.Other, (unknownAccount as LoginResult.Failure).reason)
            assertRecord(log, 4, "account", "ACCOUNT_NOT_FOUND", "none", "none")

            forum.credentials.upsert(
                SavedAccount("8123", U24_USERNAME, U24_PASSWORD_MD5, 2, U24_ANSWER, lastLoginAt = 0),
            )
            forum.credentials.setActive("8123")
            val failure = u24Html("<root><![CDATA[<p>登录失败，安全提问回答错误</p>]]></root>")
            forum.server.enqueue(u24Html(U24_FORM))
            forum.server.enqueue(failure)
            val switchFailure = repository.switchAccount("8123")
            assertTrue(switchFailure is LoginResult.InvalidCredentials)
            assertEquals("登录失败，安全提问回答错误", (switchFailure as LoginResult.InvalidCredentials).message)
            assertEquals("安全提问回答错误", render(checkNotNull(UiErrorMapper.mapLoginResult(switchFailure))))
            assertRecord(log, 5, "submit", "INVALID_CREDENTIALS", "200", switchFailure.message)

            val beforeSilent = log.readBytes().toList()
            val requestCount = forum.server.requestCount
            forum.server.enqueue(u24Html(U24_FORM))
            forum.server.enqueue(failure)
            val silent = repository.trySilentRelogin(repository.sessionEpoch, AccessPriority.BackgroundSilent)
            assertEquals(SilentReloginFailureReason.INVALID_CREDENTIALS, (silent as SilentReloginResult.Failed).reason)
            assertEquals(requestCount + 2, forum.server.requestCount)
            assertEquals(beforeSilent, log.readBytes().toList())
        }
    }

    @Test
    fun cloudflareFailuresEachAppendExactlyOneRecord() = runBlocking {
        for ((solve, expected) in listOf(
            SolveResult.Cancelled to "CHALLENGE_INCOMPLETE",
            SolveResult.Cleared to "CHALLENGE_REJECTED",
        )) {
            withForum(solver = ChallengeSolver { solve }) { forum, repository, log ->
                val challenge = u24Html("验证探针", 403, listOf("cf-mitigated" to "challenge"))
                forum.server.enqueue(challenge)
                if (solve == SolveResult.Cleared) forum.server.enqueue(challenge)
                val result = repository.login(U24_USERNAME, U24_PASSWORD) as LoginResult.ChallengeRequired
                assertEquals(solve == SolveResult.Cleared, result.rejected)
                assertEquals(if (result.rejected) 2 else 1, forum.server.requestCount)
                assertRecord(log, 1, "form", expected, "none", "none")
            }
        }
    }

    @Test
    fun overlappingLoginFailuresProduceOneCompleteLineEach() = runBlocking {
        val logs = temp.newFolder()
        val log = File(logs, "login-errors.log")
        val sharedWriter = FileLoginErrorLogWriter(logs)
        U24LoopbackForum().use { forum ->
            val firstRepository = newRepository(forum, sharedWriter)
            val secondRepository = newRepository(forum, sharedWriter)
            val messages = listOf("首次失败提示", "后次失败提示")
            val bothRequests = CountDownLatch(2)
            val nextResponse = AtomicInteger()
            forum.server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val index = nextResponse.getAndIncrement()
                    bothRequests.countDown()
                    check(bothRequests.await(3, TimeUnit.SECONDS)) { "Both logins must be in flight" }
                    return u24Html("<div class=alert_info>${messages[index]}</div>")
                }
            }

            val outcomes = listOf(firstRepository, secondRepository).map { repo ->
                async(Dispatchers.Default) { repo.login(U24_USERNAME, U24_PASSWORD) }
            }.awaitAll()
            assertTrue(outcomes.all { (it as? LoginResult.Failure)?.reason == LoginFailureReason.SiteMessage })
            val lines = log.readLines()
            assertEquals(2, lines.size)
            assertTrue(lines.all { it.matches(Regex("$timestamp stage=form reason=SITE_MESSAGE http=200 site=.+")) })
            assertEquals(messages.toSet(), lines.map { it.substringAfter(" site=") }.toSet())
        }
    }

    @Test
    fun logRetainsTheMaximumNewestWholeLinesWithinSixteenKibibytes() = runBlocking {
        val logs = temp.newFolder()
        val log = File(logs, "login-errors.log")
        val writer = FileLoginErrorLogWriter(logs, clock = { 0L })
        val messages = (1..95).map { index -> "记录${index.toString().padStart(3, '0')} ${"中".repeat(90)}" }
        messages.forEach { writer.recordFailure(LoginFailureLogEntry("form", "SITE_MESSAGE", 200, it)) }

        val lines = log.readLines()
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.size < messages.size)
        assertTrue(log.length() <= 16_384)
        val prefix = lines.first().substringBefore(" site=") + " site="
        assertTrue(prefix.matches(Regex("$timestamp stage=form reason=SITE_MESSAGE http=200 site=")))
        assertEquals(messages.takeLast(lines.size).map { "$prefix$it" }, lines)
        val previousLine = "$prefix${messages[messages.size - lines.size - 1]}\n"
        assertTrue(log.length() + previousLine.toByteArray(Charsets.UTF_8).size > 16_384)
    }

    @Test
    fun productionProviderAndInjectConstructorWriteToFilesDirAndSettingsCanReadIt() = runBlocking {
        val files = temp.newFolder()
        val testContext = object : ContextWrapper(context) {
            override fun getFilesDir(): File = files
        }
        val writer = AuthModule.provideLoginErrorLogWriter(testContext)
        assertEquals(1, DefaultAuthRepository::class.java.constructors.count { it.isAnnotationPresent(Inject::class.java) })
        U24LoopbackForum().use { forum ->
            val repository = DefaultAuthRepository(
                credentialsStore = forum.credentials,
                siteCookieStore = forum.cookies,
                webViewCookieAccess = forum.webView,
                cookieDispatcher = Dispatchers.IO,
                settingsRepository = forum.settings,
                siteAccessGateway = forum.gateway,
                recoveryHttpClient = forum.client,
                challengeDetector = forum.detector,
                challengeSolver = forum.solver,
                loginErrorLogWriter = writer,
            )
            forum.server.enqueue(u24Html("<div class=alert_error>维护窗口已开始</div>"))
            assertEquals(LoginFailureReason.SiteMessage, (repository.login(U24_USERNAME, U24_PASSWORD) as LoginResult.Failure).reason)
            assertRecord(File(files, "logs/login-errors.log"), 1, "form", "SITE_MESSAGE", "200", "维护窗口已开始")
            assertTrue(AndroidSettingsErrorLogStore(testContext).readSanitizedLogs().contains("site=维护窗口已开始"))

            forum.server.enqueue(u24Html(U24_FORM))
            forum.server.enqueue(u24Html(U24_SUCCESS_XML))
            forum.server.enqueue(u24Html(u24Session("8123", U24_USERNAME)))
            assertTrue(repository.login(U24_USERNAME, U24_PASSWORD, 2, U24_ANSWER) is LoginResult.Success)
            assertRecord(File(files, "logs/login-errors.log"), 1, "form", "SITE_MESSAGE", "200", "维护窗口已开始")
        }
    }

    private enum class Stage(val code: String, val requestCount: Int) {
        Form("form", 1), Submit("submit", 2), Verify("verify", 3),
    }

    private data class Echo(val label: String, val token: String, val text: String = token)

    private val cookieValues = mapOf(
        "cdb_auth" to "probe-echo-auth",
        "cdb_sid" to "probe-echo-sid",
        "cf_clearance" to "probe-echo-clearance",
        "__cf_bm" to "probe-echo-bot",
    )

    private val echoes = listOf(
        Echo("password", U24_PASSWORD),
        Echo("keyed password", U24_PASSWORD, "password=$U24_PASSWORD"),
        Echo("MD5", U24_PASSWORD_MD5),
        Echo("answer", U24_ANSWER),
        Echo("username", U24_USERNAME),
        Echo("formhash", U24_FORMHASH),
        Echo("keyed formhash", U24_FORMHASH, "formhash=$U24_FORMHASH"),
    ) + listOf("GBK" to U24_GBK, "UTF-8" to Charsets.UTF_8).flatMap { (label, charset) ->
        val encoded = URLEncoder.encode(U24_ANSWER, charset.name())
        listOf(Echo("$label answer", encoded), Echo("keyed $label answer", encoded, "answer=$encoded"))
    } + cookieValues.flatMap { (name, value) ->
        listOf(Echo("bare $name", value), Echo("keyed $name", value, "$name=$value"))
    }

    private suspend fun verifyEchoes(
        stage: Stage,
        expectedReason: LoginFailureReason?,
        logReason: String,
        status: Int = 200,
        disconnect: Boolean = false,
    ) {
        val exposures = mutableListOf<String>()
        val cases = if (status != 200 || disconnect) {
            // These paths must omit the response entirely. Put every echo in the leading fragment.
            listOf(Echo("full response", "响应体探针", "响应体探针 ${echoes.joinToString(" ") { it.text }}"))
        } else {
            echoes
        }
        for (echo in cases) {
            withForum { forum, repository, log ->
                val headerCookies = cookieValues.map { (name, value) -> "Set-Cookie" to "$name=$value; Path=/" }
                val cfCookies = headerCookies.drop(2).map { checkNotNull(Cookie.parse(forum.root, it.second)) }
                forum.cookies.saveFromResponse(forum.root, cfCookies)
                if (stage != Stage.Form) forum.server.enqueue(u24Html(U24_FORM, headers = headerCookies))
                if (stage == Stage.Verify) forum.server.enqueue(u24Html(U24_SUCCESS_XML))

                // A GET alert can expose a known token via a link without supplying a usable login form.
                val hasFormhashLink = stage == Stage.Form && echo.token == U24_FORMHASH && echo.text == echo.token
                val tokenLink = if (hasFormhashLink) {
                    """ <a href="logging.php?action=logout&amp;formhash=$U24_FORMHASH">返回</a>"""
                } else {
                    ""
                }
                val html = "<div class=alert_error>站点提示 ${echo.text} 已拒绝$tokenLink</div>"
                val response = if (disconnect) {
                    MockResponse.Builder().addHeader("Content-Type", "text/html; charset=GBK")
                        .body(Buffer().write(html.repeat(12_000).toByteArray(U24_GBK)))
                        .onResponseBody(SocketEffect.CloseSocket())
                        .build()
                } else {
                    u24Html(html, status, headerCookies)
                }
                forum.server.enqueue(response)
                if (stage == Stage.Verify && status == 200 && !disconnect) {
                    forum.server.enqueue(response)
                }

                val result = repository.login(U24_USERNAME, U24_PASSWORD, 2, U24_ANSWER)
                if (expectedReason == null) {
                    assertTrue("${stage.code} must report a network error", result is LoginResult.NetworkError)
                } else {
                    assertEquals(expectedReason, (result as LoginResult.Failure).reason)
                }
                val retries = if (stage == Stage.Verify && status == 200 && !disconnect) 1 else 0
                assertEquals(stage.requestCount + retries, forum.server.requestCount)
                val site = if (stage == Stage.Verify || status != 200 || disconnect) "none" else null
                assertRecord(log, 1, stage.code, logReason, if (disconnect) "none" else status.toString(), site)

                val error = checkNotNull(UiErrorMapper.mapLoginResult(result))
                val surfaces = mapOf(
                    "disk" to log.readText(),
                    "settings" to AndroidSettingsErrorLogStore(log.parentFile!!).readSanitizedLogs(),
                    "UI text" to render(error),
                    "UI details" to error.details.orEmpty(),
                )
                assertTrue(surfaces.getValue("settings").contains("reason=$logReason"))
                if (hasFormhashLink) {
                    surfaces.forEach { (surface, value) ->
                        assertTrue("$surface must retain the alert with its formhash redacted",
                            value.contains("站点提示 [REDACTED] 已拒绝"))
                    }
                }
                val checked = if (cases.size == 1) cases + echoes else listOf(echo)
                for ((surface, value) in surfaces) {
                    for (candidate in checked) {
                        if (value.contains(candidate.token, ignoreCase = true)) {
                            exposures += "${stage.code}/$surface/${candidate.label}"
                        }
                    }
                }
            }
        }
        assertTrue("Synthetic credential exposure: ${exposures.joinToString()}", exposures.isEmpty())
    }

    private suspend fun withForum(
        solver: ChallengeSolver = ChallengeSolver { error("Unexpected challenge during login probe") },
        action: suspend (U24LoopbackForum, DefaultAuthRepository, File) -> Unit,
    ) {
        val dir = temp.newFolder()
        U24LoopbackForum(solver).use { forum ->
            action(forum, newRepository(forum, FileLoginErrorLogWriter(dir)), File(dir, "login-errors.log"))
        }
    }

    private fun newRepository(forum: U24LoopbackForum, writer: LoginErrorLogWriter) = DefaultAuthRepository(
        credentialsStore = forum.credentials,
        siteCookieStore = forum.cookies,
        settingsRepository = forum.settings,
        siteAccessGateway = forum.gateway,
        recoveryGateway = forum.gateway,
        clock = { 0L },
        scope = forum.scope,
        webViewCookieAccess = forum.webView,
        cookieDispatcher = Dispatchers.IO,
        loginErrorLogWriter = writer,
    )

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val timestamp = """\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}"""

    private fun render(error: UiError): String = context.getString(error.messageRes, *error.formatArgs.toTypedArray())

    private fun assertRecord(log: File, count: Int, stage: String, reason: String, http: String, site: String?) {
        assertTrue("Expected login-errors.log on disk", log.isFile)
        val lines = log.readLines()
        assertEquals("One line per explicit failure", count, lines.size)
        val prefix = " stage=$stage reason=$reason http=$http site="
        val body = site?.let(Regex::escape) ?: ".+"
        assertTrue("Expected one complete $stage/$reason record with status $http", lines.last().matches(Regex("$timestamp${Regex.escape(prefix)}$body")))
    }
}
