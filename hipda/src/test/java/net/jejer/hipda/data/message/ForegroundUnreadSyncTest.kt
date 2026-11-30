package net.jejer.hipda.data.message

import android.app.Application
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.charset.Charset
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.ForumHttpClient
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.auth.computeLegacyPasswordMd5
import net.jejer.hipda.data.local.HiDatabase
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
import net.jejer.hipda.data.threaddetail.DefaultThreadDetailRepository
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threadlist.DefaultThreadListRepository
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.bindForegroundUnreadPolling
import net.jejer.hipda.feature.messages.MessagesListViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsDetailPage
import net.jejer.hipda.parser.message.SmsListPage
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * M1 验收 1–3 自动化测试（纯离线 MockWebServer，严禁访问真实站点）：
 * 1. `DefaultThreadListRepository` / `DefaultThreadDetailRepository`（含投票落地页）顺带回传 `PromptCounts`
 *    且严格 0 额外请求；在途切号/登出旧响应丢弃、不串号且不清除目标账号持久化的 `suppressedServerNotifyCount`；
 * 2. `ForegroundUnreadPoller` 与 `MainActivity` 生命周期接线：60 秒节流、并发去重、Cloudflare 403
 *    走 `BackgroundSilent`（`ChallengeSolver` 调用 0 次、不重试风暴）、冷启动水合 `null -> A` 与浮层切号 `A -> B`
 *    在 Activity 全程 `RESUMED` 下立即触发且在途 A 响应隔离；
 * 3. `MessagesListViewModel` 有新未读重进自动刷新（含 0→0→1、2→归0→1 水位下调与连续重进 ≤ 1 请求）。
 *
 * 离线 HTML 夹具说明：
 * 真实 `4d4y.com` 的 `forumdisplay.php` 页头 `a#prompt_pm` 实时性与非空 `notice.php` DOM 尚无真实离线样本，
 * 以下夹具按现有 `DiscuzCommonParser`/`NotifyParser` 契约与旧版 `NotiHelper.java`（提交 `117b70c` L67–93：
 * 页头读 `prompt_threads`/`prompt_systempm`/`prompt_friend`，实时私信走 `pm.php?filter=newpm`）构造；
 * 构造夹具，真机实网根因与实时性待发版前真机探针确认。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ForegroundUnreadSyncTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var database: HiDatabase
    private lateinit var settingsRepository: MessageTestSettingsRepository
    private val clientsToClose = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(context)
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        settingsRepository = MessageTestSettingsRepository(
            AppSettings(forumServer = "${server.url("").toString().trimEnd('/')}/forum"),
        )
    }

    @After
    fun tearDown() {
        scope.cancel()
        runBlocking { scope.coroutineContext[Job]?.join() }
        database.close()
        clientsToClose.forEach { client ->
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
        clientsToClose.clear()
        server.close()
    }

    // -------------------------------------------------------------------------
    // 验收 1：列表与帖子页顺带回传未读（0 额外请求 + 切号防串号）
    // -------------------------------------------------------------------------

    @Test
    fun threadList_updatesUnreadFromPageMetaWithZeroExtraRequests_andIgnoresErrorOrGuestPages() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val authRepo = SwitchableAuthRepository(accountA)
        val stack = createSyncStack(authRepo)

        // 构造夹具（真机实网 prompt_pm 实时性待发版前真机探针确认）：带页头 PromptCounts 的版块列表页
        server.enqueue(
            gbkResponse(
                syntheticForumListHtml(
                    uid = accountA.uid,
                    username = accountA.username,
                    pm = 2,
                    threads = 3,
                    systemPm = 1,
                    friend = 1,
                ),
            ),
        )
        val result = stack.threadListRepo.loadPage(ThreadListQuery(fid = 2), startPage = 1)
        assertTrue("列表应加载成功，实际=$result", result is ThreadListBatchResult)
        assertEquals("列表加载应严格 0 额外请求", 1, server.requestCount)
        assertEquals("prompt_threads(3)+systempm(1)+friend(1)=5", 5, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals("prompt_pm=2 应抬高 smsUnreadCount", 2, stack.notifyRepo.smsUnreadCount.value)

        // 错误页（div.alert_error）不得误改未读数
        server.enqueue(
            gbkResponse(
                """
                <html><head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head><body>
                  <div id="umenu"><cite><a href="space.php?uid=${accountA.uid}" class="noborder">${accountA.username}</a></cite></div>
                  <div class="promptcontent"><a id="prompt_threads">帖子消息 (0)</a><a id="prompt_pm">私人消息 (9)</a></div>
                  <div class="alert_error">版块维护中</div>
                </body></html>
                """.trimIndent(),
            ),
        )
        stack.threadListRepo.loadPage(ThreadListQuery(fid = 2), startPage = 1)
        assertEquals(2, server.requestCount)
        assertEquals("错误页不得修改 notifyUnreadCount", 5, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals("错误页不得修改 smsUnreadCount", 2, stack.notifyRepo.smsUnreadCount.value)

        // 未登录态（游客）即使页面携带伪造页头也不得写入未读数
        authRepo.setAccount(null)
        withTimeout(3.seconds) { stack.notifyRepo.notifyUnreadCount.first { it == 0 } }
        server.enqueue(
            gbkResponse(
                syntheticForumListHtml(
                    uid = accountA.uid,
                    username = accountA.username,
                    pm = 4,
                    threads = 6,
                    systemPm = 0,
                    friend = 0,
                ),
            ),
        )
        stack.threadListRepo.loadPage(ThreadListQuery(fid = 2), startPage = 1)
        assertEquals(3, server.requestCount)
        assertEquals("未登录不得写入 notifyUnreadCount", 0, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals("未登录不得写入 smsUnreadCount", 0, stack.notifyRepo.smsUnreadCount.value)
    }

    @Test
    fun threadDetailAndPollLandedPage_updateUnreadWithZeroExtraRequests() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val authRepo = SwitchableAuthRepository(accountA)
        val stack = createSyncStack(authRepo)

        // 1. 帖子详情页顺带回传（构造夹具，真机实网实时性待发版前真机探针确认）
        server.enqueue(
            gbkResponse(
                syntheticThreadDetailHtml(
                    tid = "3474137",
                    uid = accountA.uid,
                    username = accountA.username,
                    pm = 1,
                    threads = 2,
                    systemPm = 0,
                    friend = 1,
                ),
            ),
        )
        val detailRes = stack.threadDetailRepo.loadPage(tid = "3474137", page = 1)
        assertTrue("帖详应加载成功，实际=$detailRes", detailRes is ThreadDetailLoadResult.Success)
        assertEquals("帖详加载应严格 0 额外请求", 1, server.requestCount)
        assertEquals(3, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals(1, stack.notifyRepo.smsUnreadCount.value)

        // 2. 投票直接落地 viewthread 第 1 页顺带回传（仅 1 次投票 POST，0 额外请求）
        server.enqueue(
            gbkResponse(
                syntheticThreadDetailHtml(
                    tid = "3474137",
                    uid = accountA.uid,
                    username = accountA.username,
                    pm = 3,
                    threads = 4,
                    systemPm = 1,
                    friend = 0,
                ),
            ),
        )
        val voteRes = stack.threadDetailRepo.submitPollVote(
            fid = 2,
            tid = "3474137",
            formhash = "fh_vote_01",
            optionIds = listOf("101"),
            maxChoices = 1,
        )
        assertTrue("投票落地页应成功，实际=$voteRes", voteRes is PollVoteResult.Success)
        assertEquals("投票落地页应严格 0 额外请求（总计 2）", 2, server.requestCount)
        assertEquals(5, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals(3, stack.notifyRepo.smsUnreadCount.value)
    }

    @Test
    fun threadListAndThreadDetail_inFlightAccountSwitchOrLogout_discardsStaleResponseAndPreservesTargetSuppression() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val accountB = testAccount("10002", "Bob")
        val authRepo = SwitchableAuthRepository(accountB)
        val stack = createSyncStack(authRepo)

        // 先为账号 B 持久化 suppressedServerNotifyCount = 3
        stack.notifyRepo.updateFromPageMeta(PromptCounts(thread = 3))
        stack.notifyRepo.markAllNotificationsRead()
        assertEquals(3, stack.readStateStore.getState(accountB.uid).suppressedServerNotifyCount)
        assertEquals(0, stack.notifyRepo.notifyUnreadCount.value)

        // 切至账号 A，发起版块列表请求并在途切回账号 B
        authRepo.setAccount(accountA)
        withTimeout(3.seconds) {
            stack.notifyRepo.notifyUnreadCount.first { it == 0 }
        }

        val listInFlight = CountDownLatch(1)
        val releaseList = CountDownLatch(1)
        val detailInFlight = CountDownLatch(1)
        val releaseDetail = CountDownLatch(1)
        val listPhase = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.startsWith("/forum/forumdisplay.php") -> {
                    val phase = listPhase.incrementAndGet()
                    if (phase == 1) {
                        listInFlight.countDown()
                        releaseList.await(5, TimeUnit.SECONDS)
                        // A 的旧响应含 notifyTotal = 0（不得清除 B 的 suppressedServerNotifyCount）
                        gbkResponse(syntheticForumListHtml(accountA.uid, accountA.username, pm = 4, threads = 0, systemPm = 0, friend = 0))
                    } else {
                        gbkResponse(syntheticForumListHtml(accountA.uid, accountA.username, pm = 5, threads = 7, systemPm = 0, friend = 0))
                    }
                }
                request.target.startsWith("/forum/viewthread.php") -> {
                    detailInFlight.countDown()
                    releaseDetail.await(5, TimeUnit.SECONDS)
                    gbkResponse(syntheticThreadDetailHtml("3474137", accountA.uid, accountA.username, pm = 6, threads = 0, systemPm = 0, friend = 0))
                }
                else -> MockResponse.Builder().code(404).build()
            }
        }

        val listJob = async(Dispatchers.Default) { stack.threadListRepo.loadPage(ThreadListQuery(fid = 2), startPage = 1) }
        assertTrue(listInFlight.await(5, TimeUnit.SECONDS))

        // 在途切号 A -> B
        authRepo.setAccount(accountB)
        releaseList.countDown()
        val listRes = listJob.await()
        assertTrue(listRes is ThreadListBatchResult)

        // 验证 B 的未读与持久化抑制计数均未被 A 的旧响应污染或清除
        assertEquals("A 的在途列表响应不得写入 B 的 smsUnreadCount", 0, stack.notifyRepo.smsUnreadCount.value)
        assertEquals("A 的在途列表响应不得写入 B 的 notifyUnreadCount", 0, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals(
            "A 的 notifyTotal=0 旧响应绝不得清除 B 持久化的 suppressedServerNotifyCount",
            3,
            stack.readStateStore.getState(accountB.uid).suppressedServerNotifyCount,
        )

        // 再验证帖详在途切号 A -> B 同样完全丢弃且保留 B 的抑制计数
        authRepo.setAccount(accountA)
        val detailJob = async(Dispatchers.Default) { stack.threadDetailRepo.loadPage(tid = "3474137", page = 1) }
        assertTrue(detailInFlight.await(5, TimeUnit.SECONDS))
        authRepo.setAccount(accountB)
        releaseDetail.countDown()
        val detailRes = detailJob.await()
        assertTrue(detailRes is ThreadDetailLoadResult.Success)

        assertEquals("A 的在途帖详响应不得写入 B 的 smsUnreadCount", 0, stack.notifyRepo.smsUnreadCount.value)
        assertEquals("A 的在途帖详响应不得写入 B 的 notifyUnreadCount", 0, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals(
            "A 的在途帖详 notifyTotal=0 绝不得清除 B 持久化的 suppressedServerNotifyCount",
            3,
            stack.readStateStore.getState(accountB.uid).suppressedServerNotifyCount,
        )

        // 验证 B 自己收到 serverNotify=3 时仍被持久化的 suppressedServerNotifyCount=3 正确抑制为 0
        stack.notifyRepo.updateFromPageMeta(PromptCounts(thread = 3))
        assertEquals("B 持久化抑制计数完整保留，serverNotify=3 应仍抑制为 0", 0, stack.notifyRepo.notifyUnreadCount.value)
    }

    // -------------------------------------------------------------------------
    // 验收 2：前台主动轮询 60 秒节流、并发去重、不弹验证页、冷启动水合与浮层切号
    // -------------------------------------------------------------------------

    @Test
    fun foregroundUnreadPoller_throttles60s_dedupsConcurrency_andNeverTriggersChallengeSolver() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val authRepo = SwitchableAuthRepository(accountA)
        val solverCalls = AtomicInteger(0)
        val stack = createSyncStack(
            authRepo = authRepo,
            solver = ChallengeSolver {
                solverCalls.incrementAndGet()
                SolveResult.Cleared
            },
        )
        val fakeClockMs = AtomicLong(0L)
        val poller = ForegroundUnreadPoller(
            notifyRepository = stack.notifyRepo,
            authRepository = authRepo,
            clockMs = { fakeClockMs.get() },
        )

        // 1. 首次调用（t=0）发出 1 次 pm.php?filter=newpm
        server.enqueue(gbkResponse(syntheticNewPmPollHtml(accountA.uid, accountA.username, unreadSmsCount = 1, threads = 2)))
        assertTrue(poller.pollIfDue())
        assertEquals(1, server.requestCount)
        assertEquals("/forum/pm.php?filter=newpm", server.takeRequest().target)
        assertEquals(1, stack.notifyRepo.smsUnreadCount.value)
        assertEquals(2, stack.notifyRepo.notifyUnreadCount.value)

        // 2. 60 秒内连续触发 & 10 路并发调用严格 0 新增请求
        fakeClockMs.set(30_000L)
        assertFalse(poller.pollIfDue())
        fakeClockMs.set(59_999L)
        val withinCooldownResults = (1..10).map { async(Dispatchers.Default) { poller.pollIfDue() } }.awaitAll()
        assertTrue("60 秒内所有调用都必须跳过", withinCooldownResults.none { it })
        assertEquals("60 秒内严格最多 1 次请求", 1, server.requestCount)

        // 3. 推进时钟至 60_000L 后发出第 2 次请求，并验证在途 10 路并发去重
        val inFlightLatch = CountDownLatch(1)
        val releaseLatch = CountDownLatch(1)
        val dispatchCount = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = dispatchCount.incrementAndGet()
                return if (n == 1) {
                    inFlightLatch.countDown()
                    releaseLatch.await(5, TimeUnit.SECONDS)
                    gbkResponse(syntheticNewPmPollHtml(accountA.uid, accountA.username, unreadSmsCount = 2, threads = 3))
                } else {
                    MockResponse.Builder()
                        .code(403)
                        .addHeader("cf-mitigated", "challenge")
                        .body("cf challenge")
                        .build()
                }
            }
        }

        fakeClockMs.set(60_000L)
        val firstConcurrent = async(Dispatchers.Default) { poller.pollIfDue() }
        assertTrue(inFlightLatch.await(5, TimeUnit.SECONDS))
        val otherConcurrent = (1..9).map { async(Dispatchers.Default) { poller.pollIfDue() } }.awaitAll()
        assertTrue("并发在途时其余 9 路必须直接跳过", otherConcurrent.none { it })
        releaseLatch.countDown()
        assertTrue(firstConcurrent.await())
        assertEquals("推进 60s 后 10 路并发严格只发第 2 次请求", 2, server.requestCount)
        assertEquals(2, stack.notifyRepo.smsUnreadCount.value)
        assertEquals(3, stack.notifyRepo.notifyUnreadCount.value)

        // 4. Cloudflare 403 验证响应：绝不调用 ChallengeSolver，且计入 60 秒冷却不重试风暴
        fakeClockMs.set(120_000L)
        assertTrue("到达冷却后发出第 3 次检查", poller.pollIfDue())
        assertEquals(3, server.requestCount)
        assertEquals("BackgroundSilent 遇 Cloudflare 403 时 ChallengeSolver 必须 0 次调用", 0, solverCalls.get())
        assertEquals("验证放弃不得清空已有未读数", 2, stack.notifyRepo.smsUnreadCount.value)
        assertEquals("验证放弃不得清空已有未读数", 3, stack.notifyRepo.notifyUnreadCount.value)

        fakeClockMs.set(179_999L)
        repeat(5) { assertFalse("验证放弃后 60 秒冷却内不得重试风暴", poller.pollIfDue()) }
        assertEquals("冷却内请求数保持 3", 3, server.requestCount)
        assertEquals(0, solverCalls.get())
    }

    @Test
    fun mainActivityLifecycleBinding_handlesColdStartHydration_overlaySwitch_inFlightIsolation_andResumeThrottle() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val accountB = testAccount("10002", "Bob")
        val authRepo = SwitchableAuthRepository(null)
        val stack = createSyncStack(authRepo)

        // 预先为账号 B 持久化 suppressedServerNotifyCount = 4
        authRepo.setAccount(accountB)
        withTimeout(3.seconds) { stack.notifyRepo.notifyUnreadCount.first { it == 0 } }
        stack.notifyRepo.updateFromPageMeta(PromptCounts(thread = 4))
        stack.notifyRepo.markAllNotificationsRead()
        assertEquals(4, stack.readStateStore.getState(accountB.uid).suppressedServerNotifyCount)

        // 回到冷启动初始态 currentAccount = null
        authRepo.setAccount(null)
        withTimeout(3.seconds) { stack.notifyRepo.notifyUnreadCount.first { it == 0 } }

        val fakeClockMs = AtomicLong(1_000L)
        val poller = ForegroundUnreadPoller(
            notifyRepository = stack.notifyRepo,
            authRepository = authRepo,
            clockMs = { fakeClockMs.get() },
        )
        val hostVm = NextAppHostViewModel()

        val aSecondPollInFlight = CountDownLatch(1)
        val releaseASecondPoll = CountDownLatch(1)
        val pollSeq = AtomicInteger(0)

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val seq = pollSeq.incrementAndGet()
                return when (seq) {
                    1 -> gbkResponse(syntheticNewPmPollHtml(accountA.uid, accountA.username, unreadSmsCount = 1, threads = 2))
                    2 -> {
                        aSecondPollInFlight.countDown()
                        releaseASecondPoll.await(5, TimeUnit.SECONDS)
                        // A 的在途旧响应含 notifyTotal = 0（切到 B 后必须完全丢弃且不清 B 的抑制计数）
                        gbkResponse(syntheticNewPmPollHtml(accountA.uid, accountA.username, unreadSmsCount = 5, threads = 0))
                    }
                    else -> gbkResponse(syntheticNewPmPollHtml(accountB.uid, accountB.username, unreadSmsCount = 1, threads = 4))
                }
            }
        }

        val owner = TestActivityLifecycleOwner()
        owner.bindForegroundUnreadPolling(authRepo, hostVm, poller)
        owner.moveTo(Lifecycle.State.RESUMED)
        drainMainLooper()

        // 1. 未登录保持 RESUMED -> 0 请求
        assertEquals("未登录不得发前台轮询", 0, server.requestCount)

        // 2. 冷启动异步水合 / LoginOverlay 登录（null -> A，Activity 全程 RESUMED）-> 立即触发 1 次检查
        authRepo.setAccount(accountA)
        awaitCondition { server.requestCount == 1 && stack.notifyRepo.notifyUnreadCount.value == 2 }
        assertEquals(1, stack.notifyRepo.smsUnreadCount.value)
        assertEquals(2, stack.notifyRepo.notifyUnreadCount.value)

        // 3. 60 秒内导航变化与后台回前台均不增发请求
        fakeClockMs.set(30_000L)
        hostVm.selectDestination(ShellDestination.Search)
        drainMainLooper()
        owner.moveTo(Lifecycle.State.STARTED)
        drainMainLooper()
        owner.moveTo(Lifecycle.State.RESUMED)
        drainMainLooper()
        assertEquals("60 秒内导航与回前台不得多发请求", 1, server.requestCount)

        // 4. 满 60 秒后导航触发 A 第 2 次轮询并阻塞在途，随即在 RESUMED 态浮层切号 A -> B
        fakeClockMs.set(61_000L)
        hostVm.selectDestination(ShellDestination.Forum)
        drainMainLooper()
        assertTrue(aSecondPollInFlight.await(5, TimeUnit.SECONDS))
        assertEquals(2, server.requestCount)

        // 浮层切号 A -> B（Activity 保持 RESUMED）：重置冷却立即为 B 发 1 次检查
        authRepo.setAccount(accountB)
        awaitCondition { server.requestCount == 3 && stack.notifyRepo.smsUnreadCount.value == 1 }
        // 释放 A 的在途旧响应（notifyTotal=0, sms=5）
        releaseASecondPoll.countDown()
        // 等待后台线程完成旧响应处理
        Thread.sleep(100)
        drainMainLooper()

        assertEquals("A 的在途响应不得污染 B 的 smsUnreadCount", 1, stack.notifyRepo.smsUnreadCount.value)
        assertEquals("B 的 serverNotify=4 应继续被持久化抑制计数 4 抑制为 0", 0, stack.notifyRepo.notifyUnreadCount.value)
        assertEquals(
            "A 的在途 notifyTotal=0 绝不得清除 B 持久化的 suppressedServerNotifyCount",
            4,
            stack.readStateStore.getState(accountB.uid).suppressedServerNotifyCount,
        )

        // 5. 切号后 B 在 60 秒内重复导航/回前台严格 <= 1 次请求
        fakeClockMs.set(90_000L)
        hostVm.selectDestination(ShellDestination.Mine)
        drainMainLooper()
        owner.moveTo(Lifecycle.State.STARTED)
        owner.moveTo(Lifecycle.State.RESUMED)
        drainMainLooper()
        assertEquals("切号后 B 的 60 秒内不得额外发请求", 3, server.requestCount)

        // 6. 登出 B -> null 跳过（0 请求）
        authRepo.setAccount(null)
        drainMainLooper()
        assertEquals(3, server.requestCount)

        owner.moveTo(Lifecycle.State.DESTROYED)
        drainMainLooper()
    }

    // -------------------------------------------------------------------------
    // 验收 3：消息页有新未读重进自动刷新（含 0→0→1、2→归0→1 与连续重进 ≤ 1 请求）
    // -------------------------------------------------------------------------

    @Test
    fun messagesListViewModel_autoRefreshesOnNewUnreadIncludingDropToZeroThenRise_boundedToAtMostOneRequest() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val authRepo = SwitchableAuthRepository(accountA)

        val smsLoads = AtomicInteger(0)
        val notifyLoads = AtomicInteger(0)
        val smsItemsFlow = MutableStateFlow(emptyList<SmsConversationItem>())
        val smsUnreadFlow = MutableStateFlow(0)
        val notifyUnreadFlow = MutableStateFlow(0)
        val notifyEntriesFlow = MutableStateFlow(emptyList<NotifyEntry>())

        val fakeSmsRepo = object : SmsRepository {
            override val cooldownUntilMs: StateFlow<Long> = MutableStateFlow(0L)
            override fun getRemainingCooldownSeconds(): Int = 0
            override suspend fun getConversations(unreadOnly: Boolean, priority: AccessPriority): MessageResult<SmsListPage> {
                smsLoads.incrementAndGet()
                return MessageResult.Success(SmsListPage(smsItemsFlow.value, loggedInMeta(accountA), hasContainer = true))
            }
            override suspend fun getConversationDetail(uid: String, priority: AccessPriority): MessageResult<SmsDetailPage> =
                MessageResult.Error("unused")
            override suspend fun sendSms(uid: String?, username: String?, message: String, priority: AccessPriority) = SmsSendOutcome.Sent
            override suspend fun clearConversation(uid: String, priority: AccessPriority) = SmsClearOutcome.Cleared
        }

        val fakeNotifyRepo = object : NotifyRepository {
            override val smsUnreadCount: StateFlow<Int> = smsUnreadFlow.asStateFlow()
            override val notifyUnreadCount: StateFlow<Int> = notifyUnreadFlow.asStateFlow()
            override val notifications: StateFlow<List<NotifyEntry>> = notifyEntriesFlow.asStateFlow()
            override suspend fun getNotifications(priority: AccessPriority): MessageResult<NotifyFeed> {
                notifyLoads.incrementAndGet()
                return MessageResult.Success(NotifyFeed(notifyEntriesFlow.value, loggedInMeta(accountA), hasFeedContainer = true))
            }
            override suspend fun markNotificationRead(key: String) = Unit
            override suspend fun markAllNotificationsRead() {
                notifyEntriesFlow.value = notifyEntriesFlow.value.map { it.copy(isRead = true) }
                notifyUnreadFlow.value = 0
            }
            override suspend fun pollUnreadCounts(priority: AccessPriority) = NotificationPollResult.Failed("unused")
            override fun updateFromPageMeta(promptCounts: PromptCounts) = Unit
            override fun updateSmsUnreadState(unreadConversationUids: Set<String>, unreadCount: Int) {
                smsUnreadFlow.value = unreadCount
            }
            override fun markSmsConversationRead(uid: String, hadUnreadMessages: Boolean) {
                smsUnreadFlow.value = (smsUnreadFlow.value - 1).coerceAtLeast(0)
            }
        }

        val gateway = SiteAccessGateway(
            client = OkHttpClient(),
            detector = ChallengeDetector(),
            solver = ChallengeSolver { SolveResult.Cancelled },
            clock = System::currentTimeMillis,
            gatewayScope = scope,
        )
        val vm = MessagesListViewModel(fakeSmsRepo, fakeNotifyRepo, authRepo, gateway)
        val stateCollector = scope.launch { vm.uiState.collect {} }
        try {
            // 路径 (a)：短消息首次 0 未读 -> 无新未读重进 0 请求 -> 升至 1 重进发 1 次刷新
            vm.bindEntry(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 1 && vm.uiState.value.sms.hasLoadedOnce && !vm.uiState.value.sms.isLoading }
            vm.bindEntry(ShellSidebarEntry.Sms)
            drainMainLooper()
            assertEquals("无新未读重进必须严格 0 请求", 1, smsLoads.get())

            val newSmsItem = SmsConversationItem("20001", "Peer1", null, "2026-11-30 10:00", "新短消息1", isNew = true)
            smsItemsFlow.value = listOf(newSmsItem)
            smsUnreadFlow.value = 1
            drainMainLooper()

            // 路径 (c)：同一批新未读连续重进多次严格 <= 1 请求
            repeat(4) { vm.bindEntry(ShellSidebarEntry.Sms) }
            awaitMainCondition { smsLoads.get() == 2 && vm.uiState.value.sms.items.size == 1 && !vm.uiState.value.sms.isRefreshing }
            vm.bindEntry(ShellSidebarEntry.Sms)
            drainMainLooper()
            assertEquals("同一批新未读连续重进严格只刷 1 次", 2, smsLoads.get())

            // 路径 (b) M1-B1（短消息）：先载入含 2 条未读 -> 点进会话归 0 -> 新来 1 条（0 -> 1）-> 重进必刷 1 次
            val twoSms = listOf(
                SmsConversationItem("20001", "Peer1", null, "2026-11-30 10:00", "未读1", isNew = true),
                SmsConversationItem("20002", "Peer2", null, "2026-11-30 10:01", "未读2", isNew = true),
            )
            smsItemsFlow.value = twoSms
            smsUnreadFlow.value = 2
            drainMainLooper()
            vm.bindEntry(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 3 && vm.uiState.value.sms.items.size == 2 && !vm.uiState.value.sms.isRefreshing }

            // 打开两个会话使未读回落至 0（水位必须同步下调至 0）
            fakeNotifyRepo.markSmsConversationRead("20001", hadUnreadMessages = true)
            fakeNotifyRepo.markSmsConversationRead("20002", hadUnreadMessages = true)
            drainMainLooper()
            assertEquals(0, smsUnreadFlow.value)

            // 归 0 后无新未读重进 -> 0 请求
            vm.bindEntry(ShellSidebarEntry.Sms)
            drainMainLooper()
            assertEquals("归 0 后无新未读重进不得刷新", 3, smsLoads.get())

            // 新来 1 条未读（0 -> 1，仍低于最初的 2，但高于已下调的水位 0）-> 重进必刷 1 次并展示新条目
            val arrivalAfterZero = SmsConversationItem("20003", "Peer3", null, "2026-11-30 10:05", "归零后新到", isNew = true)
            smsItemsFlow.value = listOf(arrivalAfterZero) + twoSms
            smsUnreadFlow.value = 1
            drainMainLooper()
            vm.bindEntry(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 4 && vm.uiState.value.sms.items.firstOrNull()?.uid == "20003" }
            assertEquals(4, smsLoads.get())

            // 路径 (b) M1-B1（提醒）：首次含 2 条未读 -> 点「全部已读」归 0 -> 新来 1 条（0 -> 1）-> 重进必刷 1 次
            val initialNotifies = listOf(
                NotifyEntry("k1", NotifyItem(NotifyKind.THREAD, "帖1", "回复1", "U1", "11", null, "101", "1", "2026-11-30 09:00", true), isRead = false),
                NotifyEntry("k2", NotifyItem(NotifyKind.THREAD, "帖2", "回复2", "U2", "12", null, "102", "2", "2026-11-30 09:05", true), isRead = false),
            )
            notifyEntriesFlow.value = initialNotifies
            notifyUnreadFlow.value = 2
            vm.bindEntry(ShellSidebarEntry.Notify)
            awaitMainCondition { notifyLoads.get() == 1 && vm.uiState.value.notify.hasLoadedOnce && !vm.uiState.value.notify.isLoading }

            vm.markAllNotificationsRead()
            awaitMainCondition { notifyUnreadFlow.value == 0 && !vm.uiState.value.notify.isMarkingAllRead }
            drainMainLooper()

            // 归 0 后新来 1 条提醒（0 -> 1）
            val newNotify = NotifyEntry("k3", NotifyItem(NotifyKind.REPLY, "新回复提醒", "新回复正文", "U3", "13", null, "103", "3", "2026-11-30 10:10", true), isRead = false)
            notifyEntriesFlow.value = listOf(newNotify) + notifyEntriesFlow.value
            notifyUnreadFlow.value = 1
            drainMainLooper()

            repeat(3) { vm.bindEntry(ShellSidebarEntry.Notify) }
            awaitMainCondition { notifyLoads.get() == 2 && !vm.uiState.value.notify.isRefreshing }
            assertEquals("提醒归 0 后新来 1 条重进严格只刷 1 次", 2, notifyLoads.get())
        } finally {
            stateCollector.cancel()
        }
    }

    @Test
    fun messagesListViewModel_failedOrCancelledAutoRefresh_doesNotRetrySameUnreadBatchUntilRiseOrManualRefresh() = runBlocking {
        val accountA = testAccount("10001", "Alice")
        val authRepo = SwitchableAuthRepository(accountA)

        val smsLoads = AtomicInteger(0)
        val notifyLoads = AtomicInteger(0)
        val smsUnreadFlow = MutableStateFlow(2)
        val notifyUnreadFlow = MutableStateFlow(0)
        val notifyEntriesFlow = MutableStateFlow(emptyList<NotifyEntry>())
        var nextSmsResult: () -> MessageResult<SmsListPage> = { MessageResult.Error("HTTP 500") }
        var nextNotifyResult: () -> MessageResult<NotifyFeed> = {
            MessageResult.Success(NotifyFeed(notifyEntriesFlow.value, loggedInMeta(accountA), hasFeedContainer = true))
        }

        val fakeSmsRepo = object : SmsRepository {
            override val cooldownUntilMs: StateFlow<Long> = MutableStateFlow(0L)
            override fun getRemainingCooldownSeconds(): Int = 0
            override suspend fun getConversations(unreadOnly: Boolean, priority: AccessPriority): MessageResult<SmsListPage> {
                smsLoads.incrementAndGet()
                return nextSmsResult()
            }
            override suspend fun getConversationDetail(uid: String, priority: AccessPriority): MessageResult<SmsDetailPage> =
                MessageResult.Error("unused")
            override suspend fun sendSms(uid: String?, username: String?, message: String, priority: AccessPriority) = SmsSendOutcome.Sent
            override suspend fun clearConversation(uid: String, priority: AccessPriority) = SmsClearOutcome.Cleared
        }

        val fakeNotifyRepo = object : NotifyRepository {
            override val smsUnreadCount: StateFlow<Int> = smsUnreadFlow.asStateFlow()
            override val notifyUnreadCount: StateFlow<Int> = notifyUnreadFlow.asStateFlow()
            override val notifications: StateFlow<List<NotifyEntry>> = notifyEntriesFlow.asStateFlow()
            override suspend fun getNotifications(priority: AccessPriority): MessageResult<NotifyFeed> {
                notifyLoads.incrementAndGet()
                return nextNotifyResult()
            }
            override suspend fun markNotificationRead(key: String) = Unit
            override suspend fun markAllNotificationsRead() { notifyUnreadFlow.value = 0 }
            override suspend fun pollUnreadCounts(priority: AccessPriority) = NotificationPollResult.Failed("unused")
            override fun updateFromPageMeta(promptCounts: PromptCounts) = Unit
            override fun updateSmsUnreadState(unreadConversationUids: Set<String>, unreadCount: Int) { smsUnreadFlow.value = unreadCount }
            override fun markSmsConversationRead(uid: String, hadUnreadMessages: Boolean) {
                smsUnreadFlow.value = (smsUnreadFlow.value - 1).coerceAtLeast(0)
            }
        }

        val gateway = SiteAccessGateway(
            client = OkHttpClient(),
            detector = ChallengeDetector(),
            solver = ChallengeSolver { SolveResult.Cancelled },
            clock = System::currentTimeMillis,
            gatewayScope = scope,
        )
        val vm = MessagesListViewModel(fakeSmsRepo, fakeNotifyRepo, authRepo, gateway)
        val stateCollector = scope.launch { vm.uiState.collect {} }
        try {
            // 1. 路径 B：进页前已有未读=2 且首屏拉取失败（HTTP 500）-> 反复重进同一批未读必须严格 0 额外自动请求
            vm.bindEntry(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 1 && vm.uiState.value.sms.hasLoadedOnce && !vm.uiState.value.sms.isLoading }
            repeat(4) { vm.bindEntry(ShellSidebarEntry.Sms) }
            drainMainLooper()
            assertEquals("首屏失败后同一批未读反复重进必须 0 额外自动请求", 1, smsLoads.get())

            // 用户手动刷新成功，恢复正常态
            nextSmsResult = {
                MessageResult.Success(
                    SmsListPage(
                        listOf(SmsConversationItem("20001", "Peer1", null, "2026-11-30 10:00", "已加载", isNew = true)),
                        loggedInMeta(accountA),
                        hasContainer = true,
                    ),
                )
            }
            vm.refresh(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 2 && vm.uiState.value.sms.items.size == 1 && !vm.uiState.value.sms.isRefreshing }

            // 2. 路径 A1：未读归 0 后升至 1，重进触发自动刷新遇到断网失败 -> 反复重进必须严格 0 额外请求
            smsUnreadFlow.value = 0
            drainMainLooper()
            smsUnreadFlow.value = 1
            drainMainLooper()
            nextSmsResult = { MessageResult.Error("网络连接失败") }
            vm.bindEntry(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 3 && !vm.uiState.value.sms.isRefreshing }
            repeat(5) { vm.bindEntry(ShellSidebarEntry.Sms) }
            drainMainLooper()
            assertEquals("刷新断网失败后同一批未读反复重进必须 0 额外自动请求", 3, smsLoads.get())

            // 3. 路径 A2：新未读上升（1 -> 2）触发 1 次刷新，用户取消 Cloudflare 验证（ChallengeRequired）-> 反复重进不得重复弹验证
            smsUnreadFlow.value = 2
            drainMainLooper()
            nextSmsResult = { MessageResult.ChallengeRequired(rejected = false) }
            vm.bindEntry(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 4 && !vm.uiState.value.sms.isRefreshing }
            repeat(5) { vm.bindEntry(ShellSidebarEntry.Sms) }
            drainMainLooper()
            assertEquals("取消验证后同一批未读反复重进必须 0 额外自动请求", 4, smsLoads.get())

            // 用户手动点击刷新不受限
            nextSmsResult = { MessageResult.Success(SmsListPage(emptyList(), loggedInMeta(accountA), hasContainer = true)) }
            vm.refresh(ShellSidebarEntry.Sms)
            awaitMainCondition { smsLoads.get() == 5 && !vm.uiState.value.sms.isRefreshing }

            // 4. 提醒标签对称验证：首屏成功（0）-> 升至 1 重进遇取消验证 -> 反复重进 0 额外请求 -> 升至 2 发 1 次
            vm.bindEntry(ShellSidebarEntry.Notify)
            awaitMainCondition { notifyLoads.get() == 1 && vm.uiState.value.notify.hasLoadedOnce && !vm.uiState.value.notify.isLoading }

            notifyUnreadFlow.value = 1
            drainMainLooper()
            nextNotifyResult = { MessageResult.ChallengeRequired(rejected = false) }
            vm.bindEntry(ShellSidebarEntry.Notify)
            awaitMainCondition { notifyLoads.get() == 2 && !vm.uiState.value.notify.isLoading && !vm.uiState.value.notify.isRefreshing }
            repeat(5) { vm.bindEntry(ShellSidebarEntry.Notify) }
            drainMainLooper()
            assertEquals("提醒刷新取消验证后同一批未读反复重进必须 0 额外自动请求", 2, notifyLoads.get())

            notifyUnreadFlow.value = 2
            drainMainLooper()
            nextNotifyResult = { MessageResult.Success(NotifyFeed(emptyList(), loggedInMeta(accountA), hasFeedContainer = true)) }
            vm.bindEntry(ShellSidebarEntry.Notify)
            awaitMainCondition { notifyLoads.get() == 3 && !vm.uiState.value.notify.isLoading && !vm.uiState.value.notify.isRefreshing }
            repeat(3) { vm.bindEntry(ShellSidebarEntry.Notify) }
            drainMainLooper()
            assertEquals("新未读上升后重进仅发 1 次刷新", 3, notifyLoads.get())
        } finally {
            stateCollector.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private data class SyncStack(
        val readStateStore: NotifyReadStateStore,
        val notifyRepo: DefaultNotifyRepository,
        val threadListRepo: DefaultThreadListRepository,
        val threadDetailRepo: DefaultThreadDetailRepository,
    )

    private fun createSyncStack(
        authRepo: AuthRepository,
        solver: ChallengeSolver = ChallengeSolver { SolveResult.Failed(IllegalStateException("Unexpected challenge")) },
    ): SyncStack {
        val cookieStore = InMemorySiteCookieStore(clock = { 1_700_000_000_000L })
        val client = HttpClientModule.provideOkHttpClient(
            siteCookieStore = cookieStore,
            userAgentProvider = UserAgentProvider { TEST_UA },
            transportInterceptor = TransportInterceptor(delegateFactory = { null }, isMainThread = { false }),
        ).also(clientsToClose::add)
        val gateway = SiteAccessGateway(
            client = client,
            detector = ChallengeDetector(),
            solver = solver,
            clock = { 1_700_000_000_000L },
            gatewayScope = scope,
            solveTimeout = 5.seconds,
        )
        val forumHttpClient = ForumHttpClient(gateway, settingsRepository, authRepo)
        val storeFile = File(tempFolder.newFolder(), "notify_read_state.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { storeFile },
        )
        val readStateStore = NotifyReadStateStore(dataStore)
        val notifyRepo = DefaultNotifyRepository(
            forumHttpClient = forumHttpClient,
            settingsRepository = settingsRepository,
            authRepository = authRepo,
            readStateStore = readStateStore,
            nowMs = { 1_700_000_000_000L },
            scope = scope,
        )
        val blacklistRepo = object : BlacklistRepository {
            override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
            override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
            override fun isBlocked(username: String): Boolean = false
            override suspend fun syncBlacklist(priority: AccessPriority) = error("unused")
            override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
            override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
        }
        val threadListRepo = DefaultThreadListRepository(
            forumHttpClient = forumHttpClient,
            authRepository = authRepo,
            settingsRepository = settingsRepository,
            blacklistRepository = blacklistRepo,
            browseHistoryDao = database.browseHistoryDao(),
            notifyRepository = notifyRepo,
        )
        val threadDetailRepo = DefaultThreadDetailRepository(
            forumHttpClient = forumHttpClient,
            authRepository = authRepo,
            settingsRepository = settingsRepository,
            blacklistRepository = blacklistRepo,
            browseHistoryDao = database.browseHistoryDao(),
            readingPositionDao = database.readingPositionDao(),
            notifyRepository = notifyRepo,
            clock = { 1_700_000_000_000L },
            maxBrowseHistory = DefaultThreadDetailRepository.DEFAULT_MAX_BROWSE_HISTORY,
        )
        return SyncStack(readStateStore, notifyRepo, threadListRepo, threadDetailRepo)
    }

    private class SwitchableAuthRepository(initial: SavedAccount?) : AuthRepository {
        private val _current = MutableStateFlow(initial)
        private val _saved = MutableStateFlow(listOfNotNull(initial))
        private val _state = MutableStateFlow<AuthState>(
            if (initial != null) AuthState.SignedIn(initial) else AuthState.SignedOut,
        )
        override val currentAccount: StateFlow<SavedAccount?> = _current.asStateFlow()
        override val savedAccounts: StateFlow<List<SavedAccount>> = _saved.asStateFlow()
        override val authState: StateFlow<AuthState> = _state.asStateFlow()
        override val sessionEpoch: Long = 1L

        fun setAccount(account: SavedAccount?) {
            _current.value = account
            if (account != null) {
                _saved.value = (_saved.value.filterNot { it.uid == account.uid } + account)
                _state.value = AuthState.SignedIn(account)
            } else {
                _state.value = AuthState.SignedOut
            }
        }

        override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String): LoginResult =
            LoginResult.Failure("unused")
        override suspend fun switchAccount(uid: String): LoginResult = LoginResult.Failure("unused")
        override suspend fun logout() = setAccount(null)
        override suspend fun removeAccount(uid: String) = Unit
        override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority): SilentReloginResult =
            SilentReloginResult.NotLoggedIn
    }

    private class TestActivityLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = registry
        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }

    private fun testAccount(uid: String, username: String) = SavedAccount(
        uid = uid,
        username = username,
        passwordMd5 = computeLegacyPasswordMd5("pw_$uid"),
        lastLoginAt = 1_000L,
    )

    private fun loggedInMeta(account: SavedAccount) = DiscuzPageMeta(
        session = DiscuzSessionInfo(true, account.uid, account.username),
        formhash = "fh_test",
        errorMessage = null,
        promptCounts = PromptCounts(),
    )

    private fun gbkResponse(html: String): MockResponse {
        val bytes = html.toByteArray(Charset.forName("GBK"))
        return MockResponse.Builder()
            .code(200)
            .addHeader("Content-Type", "text/html; charset=gbk")
            .body(Buffer().write(bytes))
            .build()
    }

    private fun promptHtml(pm: Int, threads: Int, systemPm: Int, friend: Int): String = """
        <div class="promptcontent">
          <a id="prompt_pm">私人消息 ($pm)</a>
          <a id="prompt_systempm">系统消息 ($systemPm)</a>
          <a id="prompt_friend">好友消息 ($friend)</a>
          <a id="prompt_threads">帖子消息 ($threads)</a>
        </div>
    """.trimIndent()

    // 构造夹具（按 DiscuzCommonParser / ThreadListParser 契约；真机实网 prompt_pm 实时性待发版前真机探针确认）
    private fun syntheticForumListHtml(
        uid: String,
        username: String,
        pm: Int,
        threads: Int,
        systemPm: Int,
        friend: Int,
    ): String = """
        <!DOCTYPE html>
        <html><head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head><body>
          <div id="umenu"><cite><a href="space.php?uid=$uid" class="noborder">$username</a></cite></div>
          ${promptHtml(pm, threads, systemPm, friend)}
          <div class="threadlist"><table>
            <tbody id="normalthread_3474137">
              <tr>
                <td class="folder"><img src="images/default/folder_common.gif" /></td>
                <th class="subject common">
                  <span id="thread_3474137"><a href="viewthread.php?tid=3474137">测试主题</a></span>
                </th>
                <td class="author"><cite><a href="space.php?uid=20001">Author1</a></cite><em>2026-11-30</em></td>
                <td class="nums"><strong>3</strong>/<em>42</em></td>
                <td class="lastpost"><em><a href="redirect.php?tid=3474137&goto=lastpost">2026-11-30 09:00</a></em><cite><a href="space.php?username=Author1">Author1</a></cite></td>
              </tr>
            </tbody>
          </table></div>
        </body></html>
    """.trimIndent()

    // 构造夹具（按 DiscuzCommonParser / ThreadDetailParser 契约；真机实网实时性待发版前真机探针确认）
    private fun syntheticThreadDetailHtml(
        tid: String,
        uid: String,
        username: String,
        pm: Int,
        threads: Int,
        systemPm: Int,
        friend: Int,
    ): String = """
        <!DOCTYPE html>
        <html><head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head><body>
          <div id="umenu"><cite><a href="space.php?uid=$uid" class="noborder">$username</a></cite></div>
          ${promptHtml(pm, threads, systemPm, friend)}
          <div id="nav"><a href="index.php">Hi!PDA</a> &raquo; <a href="forumdisplay.php?fid=2">Discovery</a> &raquo; 帖子标题</div>
          <div id="wrap">
            <div id="postlist">
              <div id="post_90001">
                <table id="pid90001" summary="pid90001">
                  <tr>
                    <td class="postauthor">
                      <div class="postinfo"><a href="space.php?uid=20001">Author1</a></div>
                    </td>
                    <td class="postcontent">
                      <div class="postinfo"><strong><a href="redirect.php?goto=findpost&ptid=$tid&pid=90001"><em>1</em>#</a></strong></div>
                      <div class="authorinfo"><em id="authorposton90001">发表于 2026-11-30 09:00</em></div>
                      <div class="defaultpost">
                        <div class="postmessage firstpost">
                          <div id="threadtitle"><h1>测试帖子标题</h1></div>
                          <div class="t_msgfontfix"><table cellspacing="0" cellpadding="0"><tr><td class="t_msgfont" id="postmessage_90001">测试正文内容</td></tr></table></div>
                        </div>
                      </div>
                    </td>
                  </tr>
                </table>
              </div>
            </div>
          </div>
        </body></html>
    """.trimIndent()

    // 构造夹具（按 SmsParser / NotiHelper.java:67-93 契约；真机实网实时性待发版前真机探针确认）
    private fun syntheticNewPmPollHtml(
        uid: String,
        username: String,
        unreadSmsCount: Int,
        threads: Int,
    ): String {
        val items = (1..unreadSmsCount).joinToString("\n") { i ->
            """
            <li>
              <p class="cite"><cite><a href="space.php?uid=${20000 + i}">Peer$i</a></cite> 2026-11-30 10:0$i <img src="images/default/notice_newpm.gif" /></p>
              <div class="summary">未读消息 $i</div>
            </li>
            """.trimIndent()
        }
        val body = if (unreadSmsCount > 0) """<ul class="pm_list">$items</ul>""" else """<p class="nodata">暂无数据</p>"""
        return """
            <!DOCTYPE html>
            <html><head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head><body>
              <div id="umenu"><cite><a href="space.php?uid=$uid" class="noborder">$username</a></cite></div>
              ${promptHtml(pm = unreadSmsCount, threads = threads, systemPm = 0, friend = 0)}
              $body
            </body></html>
        """.trimIndent()
    }

    private fun drainMainLooper() {
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            drainMainLooper()
            if (predicate()) return
            Thread.sleep(15)
        }
        drainMainLooper()
        assertTrue("Condition not met within ${timeoutMs}ms", predicate())
    }

    private fun awaitMainCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        awaitCondition(timeoutMs, predicate)
    }

    companion object {
        private const val TEST_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
