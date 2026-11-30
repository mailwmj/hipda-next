package net.jejer.hipda.data.auth

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dagger.Provides
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.io.path.createTempDirectory
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.HttpClientModule
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.data.network.UserAgentProvider
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.di.AuthModule
import net.jejer.hipda.feature.settings.AndroidSettingsErrorLogStore
import net.jejer.hipda.ui.CrashLogExceptionHandler
import okhttp3.Cookie
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AuthLoginFailureLogTest {

    private lateinit var nowMs: AtomicLong
    private lateinit var cookieStore: InMemorySiteCookieStore
    private lateinit var webViewCookieAccess: RealisticFakeWebViewCookieAccess
    private lateinit var cookieDispatcher: ExecutorCoroutineDispatcher
    private lateinit var credentialsStore: FakeCredentialsStore
    private lateinit var settingsRepository: FakeSettingsRepository
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var logsDir: File
    private val clientsToClose = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        OkHttp.initialize(ApplicationProvider.getApplicationContext())
        nowMs = AtomicLong(1_764_500_000_000L)
        cookieStore = InMemorySiteCookieStore(clock = { nowMs.get() })
        webViewCookieAccess = RealisticFakeWebViewCookieAccess()
        cookieDispatcher = Executors.newSingleThreadExecutor { r ->
            Thread(r, "test-auth-failure-log-cookie").apply { isDaemon = true }
        }.asCoroutineDispatcher()
        credentialsStore = FakeCredentialsStore()
        server = MockWebServer()
        server.start()
        settingsRepository = FakeSettingsRepository(
            AppSettings(forumServer = server.url("").toString().trimEnd('/')),
        )
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        logsDir = createTempDirectory("u24-auth-log").toFile()
    }

    @After
    fun tearDown() {
        scope.cancel()
        cookieDispatcher.close()
        clientsToClose.forEach { client ->
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
        clientsToClose.clear()
        server.close()
        logsDir.deleteRecursively()
    }

    private fun createClient(transportDelegate: okhttp3.Interceptor? = null): OkHttpClient =
        HttpClientModule.provideOkHttpClient(
            siteCookieStore = cookieStore,
            userAgentProvider = UserAgentProvider { TEST_UA },
            transportInterceptor = TransportInterceptor(
                delegateFactory = { transportDelegate },
                isMainThread = { false },
            ),
        ).also(clientsToClose::add)

    private fun createRecoveryClient(primaryClient: OkHttpClient): OkHttpClient =
        HttpClientModule.provideRecoveryOkHttpClient(primaryClient).also(clientsToClose::add)

    private fun createRepo(
        primaryClient: OkHttpClient = createClient(),
        recoveryClient: OkHttpClient = createRecoveryClient(primaryClient),
        solver: ChallengeSolver = ChallengeSolver { SolveResult.Failed(IllegalStateException("Unexpected challenge")) },
        detector: ChallengeDetector = ChallengeDetector(),
        writer: LoginErrorLogWriter = FileLoginErrorLogWriter(logsDir = logsDir, clock = { nowMs.get() }),
    ): DefaultAuthRepository {
        val primaryGateway = SiteAccessGateway(primaryClient, detector, solver, { nowMs.get() }, scope, 5.seconds)
        val recoveryGateway = SiteAccessGateway(recoveryClient, detector, solver, { nowMs.get() }, scope, 5.seconds)
        return DefaultAuthRepository(
            credentialsStore = credentialsStore,
            siteCookieStore = cookieStore,
            settingsRepository = settingsRepository,
            siteAccessGateway = primaryGateway,
            recoveryGateway = recoveryGateway,
            clock = { nowMs.get() },
            scope = scope,
            webViewCookieAccess = webViewCookieAccess,
            cookieDispatcher = cookieDispatcher,
            loginErrorLogWriter = writer,
        )
    }

    private fun readLogLines(): List<String> {
        val file = File(logsDir, FileLoginErrorLogWriter.LOG_FILE_NAME)
        return if (file.isFile) file.readLines(Charsets.UTF_8) else emptyList()
    }

    @Test
    fun login_allReachableFailureBranches_returnExactReasonAndWriteExactlyOneStructuredLogLineEach() = runBlocking {
        val repo = createRepo()
        var expectedCount = 0

        // Local empty username / empty password validation MUST NOT write disk log
        assertTrue(repo.login("", "pw") is LoginResult.InvalidCredentials)
        assertTrue(repo.login("alice", "") is LoginResult.InvalidCredentials)
        assertEquals("Local blank input validation must not write login-errors.log", 0, readLogLines().size)

        // 1) Invalid server address
        val validServerUrl = server.url("").toString().trimEnd('/')
        settingsRepository.setForumServer("not a valid url")
        val badServerRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.InvalidServerAddress, (badServerRes as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=config reason=INVALID_SERVER_ADDRESS http=none site=none"))
        settingsRepository.setForumServer(validServerUrl)

        // 2) GET SiteAlert (div.alert_info)
        server.enqueue(gbkHtmlResponse("""<html><body><div class="alert_info"><p>密码错误次数过多，请 15 分钟后再试</p><a href="index.php">返回</a></div></body></html>"""))
        val siteAlertRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.SiteMessage, (siteAlertRes as LoginResult.Failure).reason)
        assertEquals("密码错误次数过多，请 15 分钟后再试", siteAlertRes.message)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=SITE_MESSAGE http=200 site=密码错误次数过多，请 15 分钟后再试"))

        // 3) GET FormUnavailable (no formhash, no alert)
        server.enqueue(gbkHtmlResponse("""<html><body><div id="umenu"><a href="logging.php?action=login">登录</a></div></body></html>"""))
        val formUnavailableRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.Other, (formUnavailableRes as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=FORM_UNAVAILABLE http=200 site=none"))

        // 4) GET ConflictingSession (different user persists even after clearing cookies)
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loggedInPageHtml("9001", "OtherUser")))
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loggedInPageHtml("9001", "OtherUser")))
        val conflictRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.Other, (conflictRes as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=CONFLICTING_SESSION http=200 site=none"))

        // 5) POST InvalidCredentials (security question error without "次")
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_sec_no_attempts")))
        server.enqueue(gbkXmlResponse("""<?xml version="1.0" encoding="gbk"?><root><![CDATA[登录失败，安全提问回答错误<script>hideWindow('login');</script>]]></root>"""))
        val secErrRes = repo.login("alice", "pw123", securityQuestionId = 1, securityAnswer = "WrongAns")
        assertEquals("登录失败，安全提问回答错误", (secErrRes as LoginResult.InvalidCredentials).message)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=submit reason=INVALID_CREDENTIALS http=200 site=登录失败，安全提问回答错误"))

        // 6a) POST UnrecognizedSubmitResponse with visible site summary
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_unknown_vis")))
        server.enqueue(gbkXmlResponse("""<?xml version="1.0" encoding="gbk"?><root><![CDATA[<p>安全提问选择错误，请重新填写</p><script>hide()</script>]]></root>"""))
        val unknownVisRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.UnrecognizedSubmitResponse, (unknownVisRes as LoginResult.Failure).reason)
        assertEquals("安全提问选择错误，请重新填写", unknownVisRes.message)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=submit reason=UNRECOGNIZED_SUBMIT_RESPONSE http=200 site=安全提问选择错误，请重新填写"))

        // 6b) POST UnrecognizedSubmitResponse without readable text -> message="" and site=none
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_unknown_empty")))
        server.enqueue(gbkXmlResponse("""<?xml version="1.0" encoding="gbk"?><root><![CDATA[<script>onlyScript()</script>]]></root>"""))
        val unknownEmptyRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.UnrecognizedSubmitResponse, (unknownEmptyRes as LoginResult.Failure).reason)
        assertEquals("", unknownEmptyRes.message)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=submit reason=UNRECOGNIZED_SUBMIT_RESPONSE http=200 site=none"))

        // 7) VERIFY SessionNotConfirmed (2 verify attempts -> strictly 1 log line)
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_verify_fail")))
        server.enqueue(
            gbkXmlResponse(
                """<?xml version="1.0" encoding="gbk"?><root><![CDATA[欢迎您回来，alice]]></root>""",
                headers = listOf("Set-Cookie" to "cdb_auth=temp_verify_tok; Path=/"),
            ),
        )
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loggedOutPageHtml("未确认1")))
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loggedOutPageHtml("未确认2")))
        val unconfirmedRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.SessionNotConfirmed, (unconfirmedRes as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=verify reason=SESSION_NOT_CONFIRMED http=200 site=none"))

        // 8) HTTP non-2xx at submit stage
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_http_503")))
        server.enqueue(MockResponse.Builder().code(503).addHeader("Content-Type", "text/html").body("Service Unavailable").build())
        val httpRes = repo.login("alice", "pw123")
        assertEquals(LoginFailureReason.HttpStatus(503), (httpRes as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=submit reason=HTTP_STATUS http=503 site=none"))

        // 9) IOException network error
        val ioRepo = createRepo(primaryClient = createClient { throw IOException("simulated timeout") })
        val ioRes = ioRepo.login("alice", "pw123")
        assertTrue(ioRes is LoginResult.NetworkError)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=NETWORK_ERROR http=none site=none"))

        // 10) ChallengeIncompleteException
        val incompleteRepo = createRepo(solver = ChallengeSolver { SolveResult.Cancelled })
        server.enqueue(
            MockResponse.Builder()
                .code(403)
                .addHeader("cf-mitigated", "challenge")
                .addHeader("Content-Type", "text/html")
                .body("Just a moment...")
                .build(),
        )
        val incompleteRes = incompleteRepo.login("alice", "pw123")
        assertTrue(incompleteRes is LoginResult.ChallengeRequired && !incompleteRes.rejected)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=CHALLENGE_INCOMPLETE http=none site=none"))

        // 11) ChallengeRejectedException (cleared once, still challenged -> rejected)
        val rejectedRepo = createRepo(solver = ChallengeSolver { SolveResult.Cleared })
        repeat(2) {
            server.enqueue(
                MockResponse.Builder()
                    .code(403)
                    .addHeader("cf-mitigated", "challenge")
                    .addHeader("Content-Type", "text/html")
                    .body("Just a moment...")
                    .build(),
            )
        }
        val rejectedRes = rejectedRepo.login("alice", "pw123")
        assertTrue(rejectedRes is LoginResult.ChallengeRequired && rejectedRes.rejected)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=CHALLENGE_REJECTED http=none site=none"))
    }

    @Test
    fun switchAccount_allFailureBranchesLogExactlyOneLineAndTrySilentReloginWritesZeroLines() = runBlocking {
        val account = SavedAccount(
            uid = "20002",
            username = "SwitchUser",
            passwordMd5 = computeLegacyPasswordMd5("SwitchPw!12"),
            securityQuestionId = 2,
            securityAnswer = "SwitchAns",
            lastLoginAt = 1_000L,
        )
        credentialsStore.upsert(account)
        credentialsStore.setActive(account.uid)

        val repo = createRepo()
        var expectedCount = 0

        // 1) Target account not found (must NOT leak uid)
        val notFound = repo.switchAccount("987654")
        assertEquals(LoginFailureReason.Other, (notFound as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        val notFoundLine = readLogLines().last()
        assertTrue(notFoundLine.contains("stage=account reason=ACCOUNT_NOT_FOUND http=none site=none"))
        assertFalse(notFoundLine.contains("987654"))

        // 2) Invalid server address in switchAccount
        val validServerUrl = server.url("").toString().trimEnd('/')
        settingsRepository.setForumServer("invalid-server")
        val badServer = repo.switchAccount(account.uid)
        assertEquals(LoginFailureReason.InvalidServerAddress, (badServer as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=config reason=INVALID_SERVER_ADDRESS http=none site=none"))
        settingsRepository.setForumServer(validServerUrl)

        // 3) switchAccount GET SiteAlert
        server.enqueue(gbkHtmlResponse("""<html><body><div class="alert_error">站点维护中</div></body></html>"""))
        val siteAlert = repo.switchAccount(account.uid)
        assertEquals(LoginFailureReason.SiteMessage, (siteAlert as LoginResult.Failure).reason)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=form reason=SITE_MESSAGE http=200 site=站点维护中"))

        // 4) switchAccount POST InvalidCredentials
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_sw_bad_pw")))
        server.enqueue(gbkXmlResponse("""<?xml version="1.0" encoding="gbk"?><root><![CDATA[登录失败，您还可以尝试 3 次]]></root>"""))
        val badCred = repo.switchAccount(account.uid)
        assertTrue(badCred is LoginResult.InvalidCredentials)
        expectedCount++
        assertEquals(expectedCount, readLogLines().size)
        assertTrue(readLogLines().last().contains("stage=submit reason=INVALID_CREDENTIALS http=200 site=登录失败，您还可以尝试 3 次"))

        // 5) trySilentRelogin failures MUST NOT write to login-errors.log
        val linesBeforeSilent = readLogLines().size
        server.enqueue(gbkHtmlResponse("""<html><body><div class="alert_info">后台维护</div></body></html>"""))
        val silentSite = repo.trySilentRelogin(failedEpoch = repo.sessionEpoch, priority = AccessPriority.UserBlocking)
        assertTrue(silentSite is SilentReloginResult.Failed)

        server.enqueue(MockResponse.Builder().code(502).addHeader("Content-Type", "text/html").body("Bad Gateway").build())
        val silentHttp = repo.trySilentRelogin(failedEpoch = repo.sessionEpoch, priority = AccessPriority.UserBlocking)
        assertTrue(silentHttp is SilentReloginResult.Failed)

        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml("fh_silent_bad")))
        server.enqueue(gbkXmlResponse("""<?xml version="1.0" encoding="gbk"?><root><![CDATA[登录失败，您还可以尝试 2 次]]></root>"""))
        val silentCred = repo.trySilentRelogin(failedEpoch = repo.sessionEpoch, priority = AccessPriority.UserBlocking)
        assertTrue(silentCred is SilentReloginResult.Failed)

        assertEquals(
            "trySilentRelogin must NEVER write to login-errors.log",
            linesBeforeSilent,
            readLogLines().size,
        )
    }

    @Test
    fun authModuleAndInjectConstructor_realProductionWiringWritesLoginErrorsToFilesLogs() = runBlocking {
        val context: Context = ApplicationProvider.getApplicationContext()
        val realLogsDir = File(context.filesDir, CrashLogExceptionHandler.LOGS_DIR_NAME)
        val realLogFile = File(realLogsDir, FileLoginErrorLogWriter.LOG_FILE_NAME)
        realLogFile.delete()

        // Verify Hilt annotations on AuthModule.provideLoginErrorLogWriter
        val provideWriter = AuthModule.Companion::class.java.getDeclaredMethod("provideLoginErrorLogWriter", Context::class.java)
        assertTrue(provideWriter.isAnnotationPresent(Provides::class.java))
        assertTrue(provideWriter.isAnnotationPresent(Singleton::class.java))
        assertEquals(LoginErrorLogWriter::class.java, provideWriter.returnType)

        val writer = AuthModule.provideLoginErrorLogWriter(context)
        val primaryClient = createClient()
        val recoveryClient = createRecoveryClient(primaryClient)
        val detector = ChallengeDetector()
        val solver = ChallengeSolver { SolveResult.Failed(IllegalStateException("Unexpected challenge")) }
        val primaryGateway = SiteAccessGateway(primaryClient, detector, solver, { nowMs.get() }, scope, 5.seconds)

        // Verify @Inject annotation on DefaultAuthRepository production constructor and construct via it
        val injectCtor = DefaultAuthRepository::class.java.constructors.single { it.isAnnotationPresent(Inject::class.java) }
        assertTrue(injectCtor.parameterTypes.contains(LoginErrorLogWriter::class.java))

        val repo = DefaultAuthRepository(
            credentialsStore = credentialsStore,
            siteCookieStore = cookieStore,
            webViewCookieAccess = webViewCookieAccess,
            cookieDispatcher = cookieDispatcher,
            settingsRepository = settingsRepository,
            siteAccessGateway = primaryGateway,
            recoveryHttpClient = recoveryClient,
            challengeDetector = detector,
            challengeSolver = solver,
            loginErrorLogWriter = writer,
        )

        try {
            server.enqueue(gbkHtmlResponse("""<html><body><div class="alert_info">真实接线验证提示</div></body></html>"""))
            val result = repo.login(username = "InjectUser", passwordOrMd5 = "InjectPass99")
            assertEquals(LoginFailureReason.SiteMessage, (result as LoginResult.Failure).reason)

            assertTrue("Expected real login-errors.log at ${realLogFile.path}", realLogFile.isFile)
            val content = realLogFile.readText(Charsets.UTF_8)
            assertTrue("Missing stage=form: $content", content.contains("stage=form"))
            assertTrue("Missing reason=SITE_MESSAGE: $content", content.contains("reason=SITE_MESSAGE"))
            assertTrue("Missing site message: $content", content.contains("site=真实接线验证提示"))
            assertFalse("Must not leak username: $content", content.contains("InjectUser"))
            assertFalse("Must not leak password: $content", content.contains("InjectPass99"))
        } finally {
            realLogFile.delete()
        }
    }

    @Test
    fun loginFailureLogs_redactBareAndKeyValueSecretsInBothRawDiskFileAndSettingsErrorLogStore() = runBlocking {
        val repo = createRepo()
        val forumUrl = server.url("/forum/")
        val username = "RealAlice99"
        val plainPassword = "PlainSecretPw!88"
        val md5Password = computeLegacyPasswordMd5(plainPassword)
        val securityAnswer = "MySecretAns"
        val formhash = "fh_bare_secret_77"
        val cdbAuth = "ck_auth_secret_11"
        val cdbSid = "ck_sid_secret_22"
        val cfClearance = "cf_clr_secret_33"
        val cfBm = "cf_bm_secret_44"

        cookieStore.saveFromResponse(
            forumUrl,
            listOf(
                Cookie.Builder().name("cf_clearance").value(cfClearance).hostOnlyDomain(forumUrl.host).path("/").build(),
                Cookie.Builder().name("__cf_bm").value(cfBm).hostOnlyDomain(forumUrl.host).path("/").build(),
            ),
        )

        // Case A: POST InvalidCredentials echoing bare securityAnswer, bare plainPassword, bare md5, bare formhash, and username
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml(formhash)))
        server.enqueue(
            gbkXmlResponse(
                """<?xml version="1.0" encoding="gbk"?><root><![CDATA[登录失败，用户 $username 安全提问回答 $securityAnswer 错误，回显 $plainPassword $md5Password $formhash]]></root>""",
                headers = listOf(
                    "Set-Cookie" to "cdb_auth=$cdbAuth; Path=/",
                    "Set-Cookie" to "cdb_sid=$cdbSid; Path=/forum",
                ),
            ),
        )
        val resA = repo.login(
            username = username,
            passwordOrMd5 = plainPassword,
            securityQuestionId = 1,
            securityAnswer = securityAnswer,
        )
        assertTrue(resA is LoginResult.InvalidCredentials)

        // Case B: POST UnrecognizedSubmitResponse echoing key=value cookies/tokens + bare secrets
        server.enqueue(gbkHtmlResponse(AuthTestFixtures.loginFormHtml(formhash)))
        server.enqueue(
            gbkXmlResponse(
                """<?xml version="1.0" encoding="gbk"?><root><![CDATA[异常提示 $username $securityAnswer $plainPassword formhash=$formhash cdb_auth=$cdbAuth cdb_sid=$cdbSid cf_clearance=$cfClearance __cf_bm=$cfBm]]></root>""",
            ),
        )
        val resB = repo.login(
            username = username,
            passwordOrMd5 = plainPassword,
            securityQuestionId = 1,
            securityAnswer = securityAnswer,
        )
        assertEquals(LoginFailureReason.UnrecognizedSubmitResponse, (resB as LoginResult.Failure).reason)

        // Case C: GET SiteAlert echoing bare password & username
        server.enqueue(
            gbkHtmlResponse(
                """<html><body><div class="alert_error">账号 $username 禁止登录 $plainPassword $md5Password</div></body></html>""",
            ),
        )
        val resC = repo.login(
            username = username,
            passwordOrMd5 = plainPassword,
            securityQuestionId = 1,
            securityAnswer = securityAnswer,
        )
        assertEquals(LoginFailureReason.SiteMessage, (resC as LoginResult.Failure).reason)

        val rawOnDisk = File(logsDir, FileLoginErrorLogWriter.LOG_FILE_NAME).readText(Charsets.UTF_8)
        val fromSettingsStore = AndroidSettingsErrorLogStore(logsDir).readSanitizedLogs()

        val allForbidden = listOf(
            username,
            plainPassword,
            md5Password,
            securityAnswer,
            formhash,
            cdbAuth,
            cdbSid,
            cfClearance,
            cfBm,
        )
        for (secret in allForbidden) {
            assertFalse("Raw login-errors.log leaked '$secret':\n$rawOnDisk", rawOnDisk.contains(secret, ignoreCase = true))
            assertFalse("Settings error log store leaked '$secret':\n$fromSettingsStore", fromSettingsStore.contains(secret, ignoreCase = true))
        }

        assertTrue("Disk log should contain [USER] placeholder:\n$rawOnDisk", rawOnDisk.contains("[USER]"))
        assertTrue("Disk log should contain [REDACTED] placeholder:\n$rawOnDisk", rawOnDisk.contains("[REDACTED]"))
        assertTrue("Settings store should include login-errors.log header:\n$fromSettingsStore", fromSettingsStore.contains("=== login-errors.log ==="))
    }

    companion object {
        private const val TEST_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
