package net.jejer.hipda.feature.app

import android.app.Application
import android.content.res.Configuration
import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import dagger.hilt.internal.GeneratedComponentManager
import dagger.internal.Provider
import java.net.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.FakeCredentialsStore
import net.jejer.hipda.data.message.ForegroundUnreadPoller
import net.jejer.hipda.data.message.NotificationPollResult
import net.jejer.hipda.data.message.NotifyReadStateStore
import net.jejer.hipda.data.message.NotifyRepository
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.ui.HiNextApplication
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(application = HiNextApplication::class, sdk = [35], qualifiers = "w411dp-h891dp-port")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class M1IndependentProbesTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val server = MockWebServer()
    private val forum = ProbeForum()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clock = AtomicLong(1_000L)
    private val challengePrompts = AtomicInteger()
    private val credentials = FakeCredentialsStore()
    private lateinit var component: Any
    private lateinit var client: OkHttpClient
    private var controller: ActivityController<MainActivity>? = null

    private val auth: AuthRepository get() = dependency("defaultAuthRepositoryProvider")
    private val unread: NotifyRepository get() = dependency("defaultNotifyRepositoryProvider")
    private val readState: NotifyReadStateStore get() = dependency("notifyReadStateStoreProvider")
    private val host: NextAppHostViewModel
        get() = ViewModelProvider(requireNotNull(controller).get())[NextAppHostViewModel::class.java]

    @Before
    fun connectRealActivityToLocalForum() {
        server.dispatcher = forum
        server.start()
        val base = server.url("/")
        client = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .addInterceptor { chain ->
                val request = chain.request()
                val url = request.url
                if (url.host == base.host && url.port == base.port && url.scheme == base.scheme) {
                    chain.proceed(request)
                } else {
                    // Saved HTML includes CDN artwork. Resolve it against the same local server.
                    check(url.encodedPath.endsWith(".jpg") || url.encodedPath.endsWith(".png") ||
                        url.encodedPath.endsWith(".gif")) { "Unexpected external URL: $url" }
                    val localImage = base.newBuilder().encodedPath(url.encodedPath).build()
                    chain.proceed(request.newBuilder().url(localImage).build())
                }
            }
            .build()

        val app = ApplicationProvider.getApplicationContext<Application>()
        component = (app as GeneratedComponentManager<*>).generatedComponent()
        // Replace network and persistence inputs on the generated graph before the first Activity.
        // All injected feature renderers, ViewModels and repositories are production instances.
        install("provideSettingsRepositoryProvider") {
            FakeSettingsRepository(AppSettings(forumServer = base.toString(), notificationsEnabled = false))
        }
        install("provideCredentialsStoreProvider") { credentials }
        install("provideOkHttpClientProvider") { client }
        install("siteAccessGatewayProvider") {
            SiteAccessGateway(client, ChallengeDetector()) {
                challengePrompts.incrementAndGet()
                SolveResult.Cancelled
            }
        }
        install("foregroundUnreadPollerProvider") {
            ForegroundUnreadPoller(unread, auth, clock::get)
        }
    }

    @After
    fun closeForum() {
        forum.releaseHeldResponses()
        controller?.close()
        scope.cancel()
        if (::client.isInitialized) {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
        server.close()
    }

    @Test
    fun resumedHostBudgetsColdStartTwentyRestartsBoundaryAndChallenge() {
        activate(ALICE)
        forum.poll.set { smsPage(ALICE, reminders = 3) }
        launchActivity()
        await("cold start publishes poll response") { pmCount() == 1 && unread.notifyUnreadCount.value == 3 }

        repeat(20) { resumeAgain() }
        clock.addAndGet(59_999L)
        host.selectDestination(ShellDestination.Search)
        settle()
        assertEquals("20 foreground returns and 59,999 ms navigation", 1, pmCount())

        forum.challengePoll = true
        clock.incrementAndGet()
        host.selectDestination(ShellDestination.Mine)
        await("new poll at exactly 60,000 ms finishes") {
            pmCount() >= 2 && client.dispatcher.runningCallsCount() == 0
        }
        repeat(20) { resumeAgain() }
        settle()
        assertEquals("challenge must still consume the polling budget", 2, pmCount())
        assertEquals("silent poll must not open verification", 0, challengePrompts.get())
        assertEquals("challenge must preserve previous unread count", 3, unread.notifyUnreadCount.value)
    }

    @Test
    fun lateHydrationIsObservedDuringResumeAndConcurrentTriggersCoalesce() {
        launchActivity()
        repeat(20) { resumeAgain() }
        settle()
        assertEquals("signed-out polling budget", 0, pmCount())

        val held = forum.holdNext("pm.php", "newpm") { smsPage(ALICE, reminders = 2) }
        activate(ALICE)
        await("hydration triggers poll") { held.arrived }
        assertEquals(Lifecycle.State.RESUMED, requireNotNull(controller).get().lifecycle.currentState)

        clock.addAndGet(60_000L)
        val poller = requireNotNull(controller).get().foregroundUnreadPoller
        val otherAttempts = List(20) { scope.async { poller.pollIfDue() } }
        host.selectDestination(ShellDestination.Search)
        compose.waitForIdle()
        runBlocking { otherAttempts.forEach { assertEquals(false, it.await()) } }
        assertEquals("in-flight poll owns the budget even after 60 seconds", 1, pmCount())
        held.release()
        await("hydrated account gets unread count") { unread.notifyUnreadCount.value == 2 }
    }

    @Test
    fun overlayLoginAndAccountSwitchEachPollOnceWhileActivityStaysResumed() {
        launchActivity()
        assertEquals("logged-out cold start", 0, pmCount())
        forum.poll.set { smsPage(ALICE, reminders = 1) }
        submitLogin(ALICE)
        await("overlay closes and Alice polls") {
            auth.currentAccount.value?.uid == ALICE.uid &&
                host.state.value.loginOverlayMode == null && pmCount() == 1 && unread.notifyUnreadCount.value == 1
        }
        forum.poll.set { smsPage(BOB, reminders = 2) }
        submitLogin(BOB)
        await("overlay closes and Bob polls") {
            auth.currentAccount.value?.uid == BOB.uid &&
                host.state.value.loginOverlayMode == null && pmCount() == 2 && unread.notifyUnreadCount.value == 2
        }
        repeat(20) { resumeAgain() }
        settle()
        assertEquals(Lifecycle.State.RESUMED, requireNotNull(controller).get().lifecycle.currentState)
        assertEquals(listOf(ALICE.username, BOB.username), forum.submittedLogins)
        assertEquals("one pm.php check per overlay account", 2, pmCount())
    }

    @Test
    fun latePollWithNoSessionUidCannotClearNewOwnersCountsOrSuppression() {
        activate(ALICE)
        forum.poll.set { smsPage(ALICE, reminders = 2) }
        launchActivity()
        await("Alice initial poll") { unread.notifyUnreadCount.value == 2 }
        val held = forum.holdNext("pm.php", "newpm") { smsPage(ALICE, omitSessionUid = true) }
        clock.addAndGet(60_000L)
        val poller = requireNotNull(controller).get().foregroundUnreadPoller
        val oldPoll = scope.async { poller.pollIfDue() }
        await("Alice refresh is in flight") { held.arrived }

        runBlocking { readState.markAllRead(BOB.uid, emptySet(), suppressedServerCount = 4, timestampMs = 1) }
        forum.poll.set { smsPage(BOB, reminders = 7, rows = listOf(SmsRow(PEER, "Bob's unread", true))) }
        activate(BOB)
        await("Bob poll publishes count minus his saved suppression") {
            pmCount() == 3 && unread.notifyUnreadCount.value == 3 && unread.smsUnreadCount.value == 1
        }
        held.release()
        assertTrue(runBlocking { oldPoll.await() })
        assertEquals(3, unread.notifyUnreadCount.value)
        assertEquals(1, unread.smsUnreadCount.value)
        assertEquals(4, runBlocking { readState.getState(BOB.uid) }.suppressedServerNotifyCount)

        val afterSwitch = forum.holdNext("pm.php", "newpm") { smsPage(BOB, reminders = 12, omitSessionUid = true) }
        val afterSwitchPoll = scope.async { unread.pollUnreadCounts(AccessPriority.BackgroundSilent) }
        await("Bob refresh is in flight") { afterSwitch.arrived }
        runBlocking { auth.logout() }
        await("logout clears current counts") {
            auth.currentAccount.value == null && unread.notifyUnreadCount.value == 0 && unread.smsUnreadCount.value == 0
        }
        afterSwitch.release()
        assertTrue(runBlocking { afterSwitchPoll.await() } is NotificationPollResult.AuthRequired)
        assertEquals(0, unread.notifyUnreadCount.value)
        assertEquals(0, unread.smsUnreadCount.value)
        assertEquals(4, pmCount())
        assertEquals(4, runBlocking { readState.getState(BOB.uid) }.suppressedServerNotifyCount)
    }

    @Test
    fun threadPagesPublishPromptsWithoutExtraRequestsAndDropLateAccountResponses() {
        activate(ALICE)
        val lists: ThreadListRepository = dependency("defaultThreadListRepositoryProvider")
        val details: ThreadDetailRepository = dependency("defaultThreadDetailRepositoryProvider")
        suspend fun list() = lists.loadPage(ThreadListQuery(2), minVisibleItems = 1, maxAutoBackfillPages = 1)
        suspend fun detail() = details.loadPage("2100000", recordHistory = false)

        forum.list.set { threadPage("thread_list/forum_2_p1_lastpost.html", ALICE, 3, 2) }
        forum.detail.set { threadPage("thread_detail/thread_p1.html", ALICE, 5, 4) }
        assertTrue(runBlocking { list() } is ThreadListBatchResult)
        assertEquals(3, unread.notifyUnreadCount.value)
        assertEquals(2, unread.smsUnreadCount.value)
        assertTrue(runBlocking { detail() } is ThreadDetailLoadResult.Success)
        assertEquals(5, unread.notifyUnreadCount.value)
        assertEquals(4, unread.smsUnreadCount.value)
        assertEquals(2, forum.requests.size)
        forum.detail.set { threadPage("thread_detail/thread_p1.html", ALICE, 7, 5) }
        val vote = runBlocking { details.submitPollVote(2, "2100000", "local123", listOf("1")) }
        assertTrue("valid local vote landing page: $vote", vote is PollVoteResult.Success)
        assertEquals(7, unread.notifyUnreadCount.value)
        assertEquals(5, unread.smsUnreadCount.value)
        assertEquals("vote landing page must avoid a follow-up GET", 3, forum.requests.size)

        val lateList = forum.holdNext("forumdisplay.php") {
            threadPage("thread_list/forum_2_p1_lastpost.html", ALICE, 0, 0, omitSessionUid = true)
        }
        val lateDetail = forum.holdNext("viewthread.php") {
            threadPage("thread_detail/thread_p1.html", ALICE, 99, 9, omitSessionUid = true)
        }
        val listCall = scope.async { list() }
        val detailCall = scope.async { detail() }
        await("both Alice pages are blocked at the server") { lateList.arrived && lateDetail.arrived }

        runBlocking { readState.markAllRead(BOB.uid, emptySet(), suppressedServerCount = 4, timestampMs = 1) }
        activate(BOB)
        forum.poll.set { smsPage(BOB, reminders = 6, rows = listOf(SmsRow(PEER, "Bob's unread", true))) }
        assertTrue(runBlocking { unread.pollUnreadCounts(AccessPriority.BackgroundSilent) } is NotificationPollResult.Success)
        assertEquals(2, unread.notifyUnreadCount.value)
        lateList.release()
        lateDetail.release()
        runBlocking {
            assertTrue(listCall.await() is ThreadListBatchResult)
            assertTrue(detailCall.await() is ThreadDetailLoadResult.Success)
        }
        assertEquals(2, unread.notifyUnreadCount.value)
        assertEquals(1, unread.smsUnreadCount.value)
        assertEquals(4, runBlocking { readState.getState(BOB.uid) }.suppressedServerNotifyCount)

        val signedOutDetail = forum.holdNext("viewthread.php") {
            threadPage("thread_detail/thread_p1.html", BOB, 99, 9, omitSessionUid = true)
        }
        val signedOutCall = scope.async { detail() }
        await("Bob page is in flight") { signedOutDetail.arrived }
        runBlocking { auth.logout() }
        signedOutDetail.release()
        assertTrue(runBlocking { signedOutCall.await() } is ThreadDetailLoadResult.Success)
        assertEquals(0, unread.notifyUnreadCount.value)
        assertEquals(0, unread.smsUnreadCount.value)
        assertEquals("one request per page plus the explicit poll", 7, forum.requests.size)
    }

    @Test
    fun smsListReentryUsesUnreadWatermarkAfterReadingTwoConversations() {
        activate(ALICE)
        forum.sms.set {
            smsPage(ALICE, rows = listOf(SmsRow(PEER, "First unread", true), SmsRow(OTHER, "Second unread", true)))
        }
        launchActivity()
        enterMessages()
        waitForText("Second unread")
        assertEquals(2, unread.smsUnreadCount.value)
        assertEquals(1, pmCount("privatepm"))

        leaveMessages()
        enterMessages()
        settle()
        assertEquals("2 to 2", 1, pmCount("privatepm"))

        for (peer in listOf(PEER, OTHER)) {
            compose.onNodeWithText(peer.username).performClick()
            waitForText("Message from " + peer.username)
            await("conversation marks one conversation read") {
                unread.smsUnreadCount.value == if (peer == PEER) 1 else 0
            }
            pressBack()
        }
        leaveMessages()
        enterMessages()
        settle()
        assertEquals("0 to 0", 1, pmCount("privatepm"))

        leaveMessages()
        forum.sms.set { smsPage(ALICE, rows = listOf(SmsRow(PEER, "New unread after zero", true))) }
        forum.poll.set { forum.sms.get().invoke() }
        clock.addAndGet(60_000L)
        host.selectDestination(ShellDestination.Search)
        await("later poll publishes exactly one unread") { unread.smsUnreadCount.value == 1 }
        enterMessages()
        waitForText("New unread after zero")
        repeat(4) {
            leaveMessages()
            enterMessages()
        }
        settle()
        assertEquals("2 to 0 to 1, followed by unchanged 1", 2, pmCount("privatepm"))
    }

    @Test
    fun reminderReentryRefreshesOnceAfterMarkAllReadAndPreservesZeroWatermark() {
        activate(ALICE)
        forum.poll.set { smsPage(ALICE, reminders = 2) }
        forum.notice.set { reminderPage("First reminder", "Second reminder") }
        launchActivity()
        await("reminder-only initial poll") { unread.notifyUnreadCount.value == 2 }
        enterMessages()
        waitForText("Second reminder")
        assertEquals(1, forum.count("notice.php"))
        compose.onNodeWithText("全部已读").performClick()
        await("mark all read drops the watermark to zero") { unread.notifyUnreadCount.value == 0 }

        leaveMessages()
        enterMessages()
        settle()
        assertEquals("0 to 0", 1, forum.count("notice.php"))

        leaveMessages()
        // Mark-all suppresses the two server prompts until a genuine zero is observed.
        forum.poll.set { smsPage(ALICE) }
        clock.addAndGet(60_000L)
        host.selectDestination(ShellDestination.Search)
        await("zero server prompts clear suppression") {
            pmCount() == 2 && client.dispatcher.runningCallsCount() == 0 &&
                runBlocking { readState.getState(ALICE.uid) }.suppressedServerNotifyCount == 0
        }
        forum.notice.set { reminderPage("New reminder after zero") }
        forum.poll.set { smsPage(ALICE, reminders = 1) }
        clock.addAndGet(60_000L)
        host.selectDestination(ShellDestination.Mine)
        await("one new reminder") { unread.notifyUnreadCount.value == 1 }
        enterMessages()
        waitForText("New reminder after zero")
        leaveMessages()
        enterMessages()
        settle()
        assertEquals("2 to 0 to 1 and then 1 to 1", 2, forum.count("notice.php"))
    }

    @Test
    fun failedMessageLoadsDoNotRetryOnReentryUntilUnreadRisesAndPullToRefreshStillWorks() {
        fun rows(count: Int, summary: String) = List(count) { index ->
            val peer = PEER.copy(uid = (20_000 + index).toString(), username = "FailureProbePeer$index")
            SmsRow(peer, "$summary ${index + 1}", unread = true)
        }

        fun selectTab(label: String) {
            val tab = compose.onNode(hasText(label) and hasClickAction())
            tab.performClick()
            tab.assertIsSelected()
            settle()
        }

        fun assertQuietReentries(failure: String, active: String, other: String) {
            val smsBefore = pmCount("privatepm")
            val noticeBefore = forum.count("notice.php")
            val pollBefore = pmCount()
            val promptsBefore = challengePrompts.get()
            repeat(10) {
                leaveMessages()
                enterMessages()
                compose.onNode(hasText(active) and hasClickAction()).assertIsSelected()
                selectTab(other)
                selectTab(active)
            }
            assertEquals("$failure: no automatic SMS requests", smsBefore, pmCount("privatepm"))
            assertEquals("$failure: no automatic reminder requests", noticeBefore, forum.count("notice.php"))
            assertEquals("$failure: no additional background checks", pollBefore, pmCount())
            assertEquals("$failure: no new verification prompt", promptsBefore, challengePrompts.get())
        }

        fun publishUnread(smsCount: Int, reminderCount: Int) {
            forum.poll.set { smsPage(ALICE, reminders = reminderCount, rows = rows(smsCount, "Unread")) }
            assertTrue(runBlocking { unread.pollUnreadCounts(AccessPriority.BackgroundSilent) } is NotificationPollResult.Success)
            assertEquals(smsCount, unread.smsUnreadCount.value)
            assertEquals(reminderCount, unread.notifyUnreadCount.value)
        }

        fun pullToRefresh() {
            compose.onRoot().performTouchInput {
                swipeDown(startY = height * 0.27f, endY = height * 0.72f)
            }
        }

        activate(ALICE)
        forum.poll.set { smsPage(ALICE, reminders = 1, rows = rows(1, "Unread")) }
        forum.notice.set { reminderPage("Initial reminder") }
        forum.smsFailure = MockResponse.Builder().code(500).build()
        launchActivity()
        await("both tabs start with unread") { unread.smsUnreadCount.value == 1 && unread.notifyUnreadCount.value == 1 }
        enterMessages()
        waitForText("加载失败")
        assertEquals("first SMS load got one HTTP 500", 1, pmCount("privatepm"))
        selectTab("提醒")
        waitForText("Initial reminder")
        assertEquals(1, forum.count("notice.php"))
        selectTab("短消息")
        assertQuietReentries("HTTP 500 on first load", "短消息", "提醒")

        leaveMessages()
        forum.smsFailure = null
        forum.sms.set { smsPage(ALICE, reminders = 1, rows = rows(2, "SMS after HTTP 500")) }
        publishUnread(smsCount = 2, reminderCount = 1)
        enterMessages()
        waitForText("SMS after HTTP 500 2")
        assertEquals("SMS unread 1 to 2 retriggers exactly once", 2, pmCount("privatepm"))

        selectTab("提醒")
        leaveMessages()
        forum.noticeFailure = MockResponse.Builder()
            .body("Response interrupted before the entire body was sent")
            .onResponseBody(SocketEffect.CloseSocket())
            .build()
        publishUnread(smsCount = 2, reminderCount = 2)
        enterMessages()
        waitForText("网络连接失败")
        assertEquals("reminder reentry received an interrupted response", 2, forum.count("notice.php"))
        assertQuietReentries("disconnection on reminder reentry", "提醒", "短消息")

        leaveMessages()
        forum.noticeFailure = null
        forum.notice.set { reminderPage("Initial reminder", "Second reminder", "Reminder after disconnection") }
        publishUnread(smsCount = 2, reminderCount = 3)
        enterMessages()
        waitForText("Reminder after disconnection")
        assertEquals("reminder unread 2 to 3 retriggers exactly once", 3, forum.count("notice.php"))

        forum.notice.set { reminderPage("Initial reminder", "Second reminder", "Reminder after manual pull") }
        pullToRefresh()
        waitForText("Reminder after manual pull")
        assertEquals("manual reminder pull with unchanged unread sends one request", 4, forum.count("notice.php"))

        selectTab("短消息")
        leaveMessages()
        forum.smsFailure = challengeResponse()
        publishUnread(smsCount = 3, reminderCount = 3)
        enterMessages()
        waitForText("安全验证未完成")
        assertEquals("one verification was opened and cancelled", 1, challengePrompts.get())
        assertEquals("one SMS request got the challenge", 3, pmCount("privatepm"))
        assertQuietReentries("cancelled verification on SMS reentry", "短消息", "提醒")

        leaveMessages()
        forum.smsFailure = null
        forum.sms.set { smsPage(ALICE, reminders = 3, rows = rows(4, "SMS after cancelled verification")) }
        publishUnread(smsCount = 4, reminderCount = 3)
        enterMessages()
        waitForText("SMS after cancelled verification 4")
        assertEquals("SMS unread 3 to 4 retriggers exactly once", 4, pmCount("privatepm"))

        forum.sms.set { smsPage(ALICE, reminders = 3, rows = rows(4, "SMS after manual pull")) }
        pullToRefresh()
        waitForText("SMS after manual pull 1")
        assertEquals("manual SMS pull with unchanged unread sends one request", 5, pmCount("privatepm"))
        assertEquals("no further verification after cancellation", 1, challengePrompts.get())
    }

    @Test
    fun onlyRemindersOpensRemindersAndManualSmsChoiceRespectsBothAndNeither() {
        activate(ALICE)
        forum.poll.set { smsPage(ALICE, reminders = 3) }
        launchActivity()
        await("poll publishes only reminders") { unread.notifyUnreadCount.value == 3 }
        enterMessages()
        assertEquals(ShellSidebarEntry.Notify, host.state.value.activeMessageEntry)
        await("reminders requested on entry") { forum.count("notice.php") == 1 }
        compose.onNode(hasText("短消息") and hasClickAction()).performClick()
        await("manual switch to SMS") { host.state.value.activeMessageEntry == ShellSidebarEntry.Sms }
        await("SMS requested after manual switch") { pmCount("privatepm") == 1 }
        settle()

        leaveMessages()
        unread.updateSmsUnreadState(setOf(PEER.uid), 1)
        unread.updateFromPageMeta(PromptCounts(thread = 3))
        enterMessages()
        assertEquals("both unread preserves SMS", ShellSidebarEntry.Sms, host.state.value.activeMessageEntry)

        leaveMessages()
        unread.updateSmsUnreadState(emptySet(), 0)
        unread.updateFromPageMeta(PromptCounts())
        enterMessages()
        assertEquals("neither unread preserves SMS", ShellSidebarEntry.Sms, host.state.value.activeMessageEntry)
    }

    @Test
    fun listAndBubbleAvatarsOpenThreadsAndManualProfileTabSurvivesRotation() {
        activate(ALICE)
        forum.sms.set { smsPage(ALICE, rows = listOf(SmsRow(PEER, "Open this conversation"), SmsRow(null, "No UID"))) }
        launchActivity()
        enterMessages()
        waitForText("No UID")
        compose.onNode(hasContentDescription("No UID 头像") and hasClickAction(), useUnmergedTree = true)
            .assertDoesNotExist()

        avatar(40).performTouchInput { click() }
        val firstProfile = assertPeerThreads()
        assertEquals("avatar tap must not open parent conversation", 0, forum.conversationCount())
        compose.onNode(hasText("资料") and hasClickAction()).performClick()
        assertSelectedProfileTab("资料")
        val before = requireNotNull(controller).get()
        val landscape = Configuration(before.resources.configuration).apply {
            orientation = Configuration.ORIENTATION_LANDSCAPE
            screenWidthDp = 520
            screenHeightDp = 411
        }
        val activityController = requireNotNull(controller)
        activityController.configurationChange(landscape)
        val after = activityController.get()
        if (!after.window.decorView.isAttachedToWindow) activityController.visible()
        settle()
        assertNotSame(before, after)
        assertSelectedProfileTab("资料")
        assertEquals(firstProfile, host.state.value.detailDrilldownStack.last())
        assertEquals("rotation is within the foreground poll budget", 1, pmCount())

        pressBack()
        compose.onNodeWithText("Open this conversation").performClick()
        waitForText("Message from " + PEER.username)
        avatar(32).performTouchInput { click() }
        val secondProfile = assertPeerThreads()
        assertNotEquals("new entry for the same uid must have a fresh ID", firstProfile.navId, secondProfile.navId)
        assertEquals("only the explicit row click fetches a conversation", 1, forum.conversationCount())
    }

    @Test
    @Config(qualifiers = "w710dp-h880dp-port")
    fun compactListAvatarHasFortyEightDpTouchTargetAndDoesNotOpenConversation() {
        activate(ALICE)
        forum.sms.set { smsPage(ALICE, rows = listOf(SmsRow(PEER, "Compact conversation"))) }
        launchActivity()
        host.selectSidebarEntry(ShellSidebarEntry.Sms)
        waitForText("Compact conversation")
        avatar(20).performTouchInput { click() }
        assertPeerThreads()
        assertEquals(0, forum.conversationCount())
    }

    private fun launchActivity() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        settle()
    }

    private fun resumeAgain() {
        val activity = requireNotNull(controller)
        activity.pause().stop()
        shadowOf(Looper.getMainLooper()).idle()
        activity.restart().start().resume()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun submitLogin(account: SavedAccount) {
        host.openLoginOverlay(LoginOverlayMode.Login)
        waitForText("登录 HiPDA")
        compose.onNodeWithText("用户名").performTextInput(account.username)
        compose.onNodeWithText("密码").performTextInput("probe-password")
        compose.onNode(hasText("登录") and hasClickAction()).performClick()
    }

    private fun activate(account: SavedAccount) {
        runBlocking {
            credentials.upsert(account)
            credentials.setActive(account.uid)
        }
        await("active account is ${account.uid}") { auth.currentAccount.value?.uid == account.uid }
    }

    private fun enterMessages() {
        settle()
        destination(ShellDestination.Messages).performClick()
        await("Messages destination") { host.state.value.selectedDestination == ShellDestination.Messages }
    }

    private fun leaveMessages() {
        destination(ShellDestination.Forum).performClick()
        await("Forum destination") { host.state.value.selectedDestination == ShellDestination.Forum }
    }

    private fun destination(destination: ShellDestination): SemanticsNodeInteraction =
        compose.onNodeWithTag(HiShellTestTags.navItem(destination))

    private fun pressBack() {
        requireNotNull(controller).get().onBackPressedDispatcher.onBackPressed()
        settle()
    }

    private fun avatar(visualSize: Int): SemanticsNodeInteraction {
        val node = compose.onNode(
            hasContentDescription("${PEER.username} 头像") and hasClickAction() and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
            useUnmergedTree = true,
        )
        val semantics = node.fetchSemanticsNode()
        val minimum = with(compose.density) { 48.dp.toPx() }
        val visual = with(compose.density) { visualSize.dp.toPx() }
        assertEquals("visual avatar width", visual, semantics.boundsInRoot.width, 1f)
        assertTrue("touch width ${semantics.touchBoundsInRoot.width} < $minimum", semantics.touchBoundsInRoot.width >= minimum)
        assertTrue("touch height ${semantics.touchBoundsInRoot.height} < $minimum", semantics.touchBoundsInRoot.height >= minimum)
        return node
    }

    private fun assertPeerThreads(): DetailDrilldownEntry.UserProfile {
        assertSelectedProfileTab("TA 的帖子")
        waitForText("TA 还没有发过帖子")
        val profile = host.state.value.detailDrilldownStack.last() as DetailDrilldownEntry.UserProfile
        assertEquals(PEER.uid, profile.uid)
        assertTrue(forum.requests.any { it.encodedPath.endsWith("/search.php") && it.queryParameter("srchuid") == PEER.uid })
        return profile
    }

    private fun assertSelectedProfileTab(label: String) {
        waitForText(label)
        compose.onNode(hasText(label) and hasClickAction()).assertIsSelected()
    }

    private fun waitForText(value: String) {
        await("visible text $value") {
            compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty()
        }
        settle()
    }

    private fun pmCount(filter: String = "newpm") = forum.count("pm.php", filter)

    private fun settle() {
        compose.waitForIdle()
        await("OkHttp requests finish") { client.dispatcher.runningCallsCount() == 0 }
        compose.waitForIdle()
    }

    private fun await(description: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(description, 8_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                condition()
            }
        } catch (timeout: ComposeTimeoutException) {
            val lifecycle = controller?.get()?.lifecycle?.currentState
            val account = auth.currentAccount.value?.uid
            val counts = "SMS=${unread.smsUnreadCount.value}, reminders=${unread.notifyUnreadCount.value}"
            throw AssertionError("$description. Lifecycle=$lifecycle, account=$account, $counts, requests=${forum.requests}", timeout)
        }
    }

    private fun install(name: String, provider: () -> Any) {
        val singleton by lazy(provider)
        component.javaClass.getDeclaredField(name).apply { isAccessible = true }
            .set(component, Provider { singleton })
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> dependency(name: String): T {
        val field = component.javaClass.getDeclaredField(name).apply { isAccessible = true }
        return (field.get(component) as Provider<T>).get()
    }
}

private val ALICE = SavedAccount("10000", "ProbeAlice", "0".repeat(32), lastLoginAt = 1)
private val BOB = SavedAccount("10001", "ProbeBob", "1".repeat(32), lastLoginAt = 2)
private val PEER = SavedAccount("20000", "ProbePeer", "2".repeat(32), lastLoginAt = 3)
private val OTHER = SavedAccount("20001", "ProbeOther", "3".repeat(32), lastLoginAt = 4)

private class ProbeForum : Dispatcher() {
    val requests = CopyOnWriteArrayList<HttpUrl>()
    val submittedLogins = CopyOnWriteArrayList<String>()
    val poll = AtomicReference<() -> String>({ smsPage(ALICE) })
    val list = AtomicReference<(() -> String)?>(null)
    val detail = AtomicReference<() -> String>({ threadPage("thread_detail/thread_p1.html", ALICE, 0, 0) })
    val sms = AtomicReference<() -> String>({ smsPage(ALICE) })
    val notice = AtomicReference<() -> String>({ reminderPage() })
    @Volatile var smsFailure: MockResponse? = null
    @Volatile var noticeFailure: MockResponse? = null
    @Volatile var challengePoll = false
    @Volatile private var signedIn: SavedAccount = ALICE
    private val heldResponses = CopyOnWriteArrayList<HeldResponse>()

    fun count(file: String, filter: String? = null) = requests.count {
        it.pathSegments.last() == file && (filter == null || it.queryParameter("filter") == filter)
    }

    fun conversationCount() = requests.count {
        it.pathSegments.last() == "pm.php" && it.queryParameter("daterange") == "5"
    }

    fun holdNext(file: String, filter: String? = null, body: () -> String): HeldResponse =
        HeldResponse(file, filter, body).also(heldResponses::add)

    fun releaseHeldResponses() = heldResponses.forEach(HeldResponse::release)

    override fun dispatch(request: RecordedRequest): MockResponse {
        val url = request.url
        val file = url.pathSegments.last()
        val filter = url.queryParameter("filter")
        requests += url
        heldResponses.firstOrNull { it.file == file && it.filter == filter && it.claim() }?.let {
            return html(it.awaitBody())
        }
        return when (file) {
            // Lifecycle probes isolate the poll from unrelated page metadata writing the same counters.
            "forumdisplay.php" -> list.get()?.let { html(it()) } ?: MockResponse.Builder().code(500).build()
            "viewthread.php" -> html(detail.get().invoke())
            "pm.php" -> when (filter) {
                "newpm" -> if (challengePoll) challengeResponse() else html(poll.get().invoke())
                "privatepm" -> smsFailure ?: html(sms.get().invoke())
                else -> html(conversationPage(if (url.queryParameter("uid") == OTHER.uid) OTHER else PEER))
            }
            "notice.php" -> noticeFailure ?: html(notice.get().invoke())
            "misc.php" -> if (request.method == "POST" && url.queryParameter("action") == "votepoll") {
                html(detail.get().invoke())
            } else MockResponse.Builder().code(404).build()
            "space.php" -> html(fixture("user_info/user_profile.html"))
            "search.php" -> html(header(signedIn) + "<div class='alert_error'>没有相关帖子</div>")
            "logging.php" -> {
                if (request.method == "POST") {
                    val form = request.body?.utf8().orEmpty()
                    val account = listOf(ALICE, BOB).single { "username=${it.username}" in form }
                    signedIn = account
                    submittedLogins += account.username
                    html("<root><![CDATA[欢迎您回来]]></root>")
                } else html("<form><input name='formhash' value='fixture1'></form>")
            }
            "index.php" -> html(header(signedIn))
            else -> MockResponse.Builder().code(404).build()
        }
    }
}

private class HeldResponse(val file: String, val filter: String?, private val body: () -> String) {
    private val claimed = AtomicInteger()
    private val unblocked = CountDownLatch(1)
    val arrived: Boolean get() = claimed.get() != 0

    fun claim() = claimed.compareAndSet(0, 1)
    fun release() = unblocked.countDown()

    fun awaitBody(): String {
        check(unblocked.await(20, TimeUnit.SECONDS)) { "Probe did not release $file $filter" }
        return body()
    }
}

private data class SmsRow(val peer: SavedAccount?, val summary: String, val unread: Boolean = false)

// Constructed from DiscuzCommonParser, SmsParser and offline samples. The real site's nonempty
// notice DOM and freshness of forumdisplay.php's private-message prompt still need device evidence.
private fun header(account: SavedAccount, reminders: Int = 0, pm: Int = 0, omitSessionUid: Boolean = false): String {
    val profileUrl = if (omitSessionUid) "space.php" else "space.php?uid=${account.uid}"
    return """
        <div id="umenu"><cite><a class="noborder" href="$profileUrl">${account.username}</a></cite></div>
        <div class="promptcontent">
          <a id="prompt_threads">回复 ($reminders)</a><a id="prompt_systempm">系统 (0)</a>
          <a id="prompt_friend">好友 (0)</a><a id="prompt_pm">短消息 ($pm)</a>
        </div>
    """.trimIndent()
}

private fun smsPage(
    account: SavedAccount,
    reminders: Int = 0,
    rows: List<SmsRow> = emptyList(),
    omitSessionUid: Boolean = false,
): String = header(account, reminders, omitSessionUid = omitSessionUid) +
    "<ul class='pm_list'>" + rows.joinToString("") { row ->
        val peer = row.peer
        val profile = if (peer == null) "space.php" else "space.php?uid=${peer.uid}"
        val marker = if (row.unread) "<img src='images/default/notice_newpm.gif'>" else ""
        """
            <li class="s_clear"><a class="avatar" href="$profile"></a>
            <p class="cite"><cite><a href="$profile">${peer?.username ?: "No UID"}</a></cite>
            2025-12-28 18:32 $marker</p><div class="summary">${row.summary}</div></li>
        """.trimIndent()
    } + "</ul>"

private fun reminderPage(vararg reminders: String): String = header(ALICE, reminders = reminders.size) +
    "<ul class='feed'>" + reminders.joinToString("") { text ->
        "<li><div class='f_manage'><img src='images/default/notice_newpm.gif'>$text</div></li>"
    } + "</ul>"

private fun conversationPage(peer: SavedAccount): String = header(ALICE) + """
    <div id="pmlist"><ul class="pm_list"><li class="s_clear">
    <a class="avatar" href="space.php?uid=${peer.uid}"></a>
    <p class="cite"><cite><a href="space.php?uid=${peer.uid}">${peer.username}</a></cite>
    2025-12-28 18:32 <img src="images/default/notice_newpm.gif"></p>
    <div class="summary">Message from ${peer.username}</div></li></ul></div><input id="formhash" value="local123">
""".trimIndent()

private fun threadPage(
    sample: String,
    account: SavedAccount,
    reminders: Int,
    pm: Int,
    omitSessionUid: Boolean = false,
): String = Jsoup.parse(fixture(sample)).apply {
    select("#umenu, div.promptcontent").remove()
    body().prepend(header(account, reminders, pm, omitSessionUid))
}.outerHtml()

private fun fixture(path: String): String =
    requireNotNull(M1IndependentProbesTest::class.java.getResource("/samples/$path")).readText()

private fun challengeResponse(): MockResponse = MockResponse.Builder()
    .code(403)
    .addHeader("cf-mitigated", "challenge")
    .body("<title>Just a moment...</title>")
    .build()

private fun html(body: String): MockResponse = MockResponse.Builder()
    .addHeader("Content-Type", "text/html; charset=GBK")
    .body(Buffer().writeString(body, charset("GBK")))
    .build()
