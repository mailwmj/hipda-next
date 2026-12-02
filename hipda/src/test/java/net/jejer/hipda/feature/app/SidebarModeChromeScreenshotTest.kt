package net.jejer.hipda.feature.app

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.MyRepliesResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.RemovedSearchHistoryEntry
import net.jejer.hipda.data.search.ResolvedForumLink
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.LocalRootSidebarMenuSpec
import net.jejer.hipda.feature.common.RootSidebarMenuSpec
import net.jejer.hipda.feature.forum.ForumPane
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.messages.FakeAuthRepository
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.messages.FakeSmsRepository
import net.jejer.hipda.feature.messages.MessagesListScreen
import net.jejer.hipda.feature.messages.MessagesListViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.ForumMetadataRegistry
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.HiSidebarAccount
import net.jejer.hipda.ui.shell.HiSidebarState
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U31 侧边栏模式窄屏根页新增 Roborazzi 截图基线（共 3 张）：
 * - `u31_forum_sidebar_unread_w411_light` / `u31_forum_sidebar_unread_w411_dark`（无底部胶囊 + 菜单按钮 7 条未读角标）
 * - `u31_messages_sidebar_w411_light`（无底部胶囊 + 消息根页左上菜单按钮与 4 条未读角标）
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class SidebarModeChromeScreenshotTest {

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u31_forum_sidebar_unread_w411_light() = captureForumWithUnread(
        name = "u31_forum_sidebar_unread_w411_light",
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u31_forum_sidebar_unread_w411_dark() = captureForumWithUnread(
        name = "u31_forum_sidebar_unread_w411_dark",
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u31_messages_sidebar_w411_light() = withAnimatorDurationScale(0f) {
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val smsRepo = FakeSmsRepository(initialConversations = sampleConversations())
        val notifyRepo = FakeNotifyRepository(initialEntries = sampleNotifications(), initialSmsUnread = 2)
        val authRepo = FakeAuthRepository(signedIn = true)
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }, clock = System::currentTimeMillis, gatewayScope = scope)
        val vm = MessagesListViewModel(smsRepo, notifyRepo, authRepo, gateway)

        try {
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        HiAdaptiveShell(
                            selected = ShellDestination.Messages,
                            onSelect = {},
                            sidebarState = HiSidebarState(
                                selectedEntry = ShellSidebarEntry.Sms,
                                followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
                                unreadSmsCount = 2,
                                unreadNotifyCount = 2,
                                account = HiSidebarAccount(username = "HiUser"),
                            ),
                            allowNarrowModalSidebar = true,
                            messagesUnreadCount = 4,
                            managesGlassSource = { true },
                        ) { _, padding ->
                            val listState = rememberLazyListState()
                            val menu = onOpenSidebarDrawer?.let { RootSidebarMenuSpec(it, sidebarUnreadCount) }
                            CompositionLocalProvider(LocalRootSidebarMenuSpec provides menu) {
                                MessagesListScreen(
                                    entry = ShellSidebarEntry.Sms,
                                    isSidebar = paneLayout.isSidebar,
                                    showBack = false,
                                    onBack = null,
                                    selectedConversationUid = null,
                                    onSelectMessageEntry = {},
                                    onOpenConversation = {},
                                    onOpenThread = {},
                                    onOpenUserProfile = { _, _, _ -> },
                                    onOpenLogin = {},
                                    contentPadding = padding,
                                    listState = listState,
                                    viewModel = vm,
                                    referenceDate = LocalDate.of(2026, 11, 29),
                                )
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
            onNodeWithContentDescription("展开侧栏，4 条未读").assertIsDisplayed()
            onAllNodesWithText("4", useUnmergedTree = true).onFirst().assertIsDisplayed()
            assertGlassSurfaceCountAtMost(0)
            onRoot().captureHiSnapshot("u31_messages_sidebar_w411_light")
        } finally {
            scope.cancel()
            offlineLoader.shutdown()
        }
    }

    private fun captureForumWithUnread(
        name: String,
        themeMode: HiThemeMode,
    ) = withAnimatorDurationScale(0f) {
        val followedForums = ForumMetadataRegistry.DefaultFollowedForumIds
        val harness = ForumHarness(followedForums)
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()

        try {
            setContent {
                HiTheme(themeMode = themeMode, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        HiAdaptiveShell(
                            selected = ShellDestination.Forum,
                            onSelect = {},
                            sidebarState = HiSidebarState(
                                selectedEntry = ShellSidebarEntry.Forum(2),
                                followedForumIds = followedForums,
                                unreadSmsCount = 2,
                                unreadNotifyCount = 5,
                                account = HiSidebarAccount(username = "HiPDA"),
                            ),
                            allowNarrowModalSidebar = true,
                            messagesUnreadCount = 7,
                            managesGlassSource = { it == ShellDestination.Forum },
                        ) { _, padding ->
                            val listState = rememberLazyListState()
                            val chromeSpec = ForumChromeSpec(
                                showForumTabs = false,
                                useGlassTopBar = true,
                                externalGlassState = shellGlassState,
                                onOpenSidebar = onOpenSidebarDrawer,
                                sidebarUnreadCount = sidebarUnreadCount,
                            )
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = chromeSpec,
                                selectedTid = null,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                modifier = Modifier.fillMaxSize(),
                                listState = listState,
                                contentPadding = padding,
                                shellContentScope = this,
                                viewModel = harness.viewModel,
                            )
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
            onNodeWithContentDescription("展开侧栏，7 条未读").assertIsDisplayed()
            onAllNodesWithText("7", useUnmergedTree = true).onFirst().assertIsDisplayed()
            assertGlassSurfaceCountAtMost(1)
            onRoot().captureHiSnapshot(name)
        } finally {
            offlineLoader.shutdown()
        }
    }

    private fun sampleConversations(): List<SmsConversationItem> = listOf(
        SmsConversationItem("20002", "coffee_note", null, "2026-11-29 14:20", "耶加雪菲浅烘豆的参数表格发你了", isNew = true),
        SmsConversationItem("20001", "linus_cn", null, "2026-11-29 10:05", "折叠屏三栏排版已核对完毕，周末有空一起聊聊", isNew = true),
        SmsConversationItem("20003", "shutter_bug", null, "2026-11-28 21:30", "富士直出色彩参数已经整理进主帖", isNew = false),
        SmsConversationItem("20004", "nas_builder", null, "2026-11-22 18:10", "静音风扇实测满载 28 分贝，很满意", isNew = false),
        SmsConversationItem("20005", "eink_reader", null, "2025-12-28 18:32", "墨水屏今年最推荐的五本书单", isNew = false),
    )

    private fun sampleNotifications(): List<NotifyEntry> = listOf(
        NotifyEntry("n1", NotifyItem(NotifyKind.REPLY, "Galaxy Z Fold8 展开态三栏阅读排版实测", "回复了您", "linus_cn", "20001", null, "2602293", "9001", "2026-11-29 14:12", true), isRead = false),
        NotifyEntry("n2", NotifyItem(NotifyKind.THREAD, "秋日山脊徒步实拍：富士直出色彩分享", "回复了您的帖子", "shutter_bug", "20003", null, "2602294", "9002", "2026-11-28 22:05", true), isRead = false),
    )

    private class ForumHarness(followedForums: List<Int>) {
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private val currentItems: List<ThreadListItem> = sampleForumItems()
        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

        private val threadRepo = object : ThreadListRepository {
            override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) =
                refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult {
                stateFor(query).value = ThreadListLoadState(query, currentItems, 1, 3, true, 1, emptyMeta(), isLoading = false)
                return ThreadListBatchResult(query, false, currentItems.map(ThreadListItem::summary), currentItems, 1, 3, true, 1, emptyMeta())
            }
            override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) =
                refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
            override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { l -> l.map { ThreadListItem(it, false) } }
        }

        private val searchRepo = object : SearchRepository {
            override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
            override suspend fun search(query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean) =
                getNewPosts(page, searchId, priority)
            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority) =
                SearchResult.Success(page, false, SearchPage("sid-1", 1, emptyList(), emptyMeta()))
            override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
            override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
            override suspend fun recordSearchHistory(query: String) = emptyList<String>()
            override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
            override suspend fun restoreSearchHistory(query: String, index: Int) = emptyList<String>()
            override suspend fun clearSearchHistory() = Unit
            override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
        }

        private val settingsRepo = FakeSettingsRepository(AppSettings(followedForums = followedForums, forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        private val account = SavedAccount("42", "HiPDA", "0".repeat(32), lastLoginAt = 1L)
        private val authRepo = object : AuthRepository {
            override val currentAccount: StateFlow<SavedAccount?> = MutableStateFlow(account).asStateFlow()
            override val savedAccounts: StateFlow<List<SavedAccount>> = MutableStateFlow(listOf(account)).asStateFlow()
            override val authState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.SignedIn(account)).asStateFlow()
            override val sessionEpoch: Long = 1L
            override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) = LoginResult.Failure("offline")
            override suspend fun switchAccount(uid: String) = LoginResult.Failure("offline")
            override suspend fun logout() = Unit
            override suspend fun removeAccount(uid: String) = Unit
            override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.NotLoggedIn
        }

        val viewModel = ForumViewModel(
            threadListRepository = threadRepo,
            searchRepository = searchRepo,
            settingsRepository = settingsRepo,
            authRepository = authRepo,
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { LocalDate.of(2026, 11, 26) },
        )

        private fun emptyMeta() = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiPDA"), "fh", null, PromptCounts())

        private fun sampleForumItems(): List<ThreadListItem> = listOf(
            ThreadListItem(ThreadSummary("1001", "【公告】2026 冬季版规更新与客户端使用建议汇总", null, "公告", true, false, false, "站务组", "1", null, "2026-11-20", "10分钟前", "站务组", "128", "6.4k", false, 5), isVisited = false),
            ThreadListItem(ThreadSummary("1002", "Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 流畅度实测记录", null, "数码", false, true, false, "linus_cn", "2", null, "2026-11-26", "刚刚", "mira", "64", "2180", true, 3), isVisited = false),
            ThreadListItem(ThreadSummary("1003", "已读标题对比度校准样例：深色与 OLED 纯黑模式下与未读清晰可辨", null, null, false, false, false, "old_timer", "3", null, "2026-11-25", "18分钟前", "kane", "31", "940", false, 2), isVisited = true),
            ThreadListItem(ThreadSummary("1004", "周末大家最常看哪几个版块？来投个票统计下默认关注排序", null, "投票", false, false, true, "poll_host", "4", null, "2026-11-25", "35分钟前", "yuki", "89", "3120", false, 4), isVisited = false),
            ThreadListItem(ThreadSummary("1005", "秋日山脊徒步实拍：富士直出色彩与便携三脚架选购心得", null, "摄影", false, false, false, "shutter_bug", "5", null, "2026-11-25", "1小时前", "lens", "45", "1620", true, 2), isVisited = true),
            ThreadListItem(ThreadSummary("1006", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", null, "折腾", false, false, false, "nas_builder", "6", null, "2026-11-24", "2小时前", "dev", "72", "2850", true, 3), isVisited = false),
            ThreadListItem(ThreadSummary("1007", "手冲耶加雪菲水温分段萃取笔记：浅烘豆风味平衡实践", null, "生活", false, false, false, "coffee_note", "7", null, "2026-11-24", "3小时前", "barista", "19", "710", false, 1), isVisited = false),
            ThreadListItem(ThreadSummary("1008", "客制化机械键盘消音棉与卫星轴润脂对比记录（附实测录音）", null, null, false, false, false, "keycap_fan", "8", null, "2026-11-24", "5小时前", "tactile", "53", "1940", true, 2), isVisited = true),
            ThreadListItem(ThreadSummary("1009", "长途自驾秋季赏枫路线与沿途补能服务区实测攻略", null, "出行", false, false, false, "roadtrip", "9", null, "2026-11-23", "昨天", "driver", "38", "1450", true, 2), isVisited = false),
            ThreadListItem(ThreadSummary("1010", "今年读完最推荐的五本非虚构电子书与墨水屏排版心得", null, "读书", false, false, false, "eink_reader", "10", null, "2026-11-23", "昨天", "page", "27", "880", false, 1), isVisited = false),
            ThreadListItem(ThreadSummary("1011", "家用软水机与前置过滤器一年维护成本复盘", null, "生活", false, false, false, "home_care", "11", null, "2026-11-22", "昨天", "owner", "22", "650", false, 1), isVisited = false),
            ThreadListItem(ThreadSummary("1012", "轻量化露营折叠桌椅对比与周末营地推荐清单", null, "出行", false, false, false, "camp_note", "12", null, "2026-11-21", "11-21", "hiker", "17", "520", true, 1), isVisited = false),
        )
    }
}
