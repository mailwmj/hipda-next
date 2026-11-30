package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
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
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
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
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U22 窄屏「版块切换 = 侧边栏」4 张新增 Roborazzi 截图基线：
 * - `forum_sidebar_w411_light` / `forum_sidebar_w411_dark`（411×891 侧栏模式顶栏，无标签行、左侧菜单按钮）
 * - `forum_sidebar_drawer_open_w411_light` / `forum_sidebar_drawer_open_w411_dark`（411×891 240dp 侧栏浮层打开态）
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ForumSidebarScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun forum_sidebar_w411_light() = captureSidebarForum(
        name = "forum_sidebar_w411_light",
        themeMode = HiThemeMode.LIGHT,
        openDrawer = false,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun forum_sidebar_w411_dark() = captureSidebarForum(
        name = "forum_sidebar_w411_dark",
        themeMode = HiThemeMode.DARK,
        openDrawer = false,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun forum_sidebar_drawer_open_w411_light() = captureSidebarForum(
        name = "forum_sidebar_drawer_open_w411_light",
        themeMode = HiThemeMode.LIGHT,
        openDrawer = true,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun forum_sidebar_drawer_open_w411_dark() = captureSidebarForum(
        name = "forum_sidebar_drawer_open_w411_dark",
        themeMode = HiThemeMode.DARK,
        openDrawer = true,
    )

    private fun captureSidebarForum(
        name: String,
        themeMode: HiThemeMode,
        openDrawer: Boolean,
    ) {
        val followedForums = ForumMetadataRegistry.DefaultFollowedForumIds
        val harness = SidebarScreenshotHarness(followedForums)
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()

        try {
            composeRule.setContent {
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
                            managesGlassSource = { it == ShellDestination.Forum },
                        ) { _, padding ->
                            val listState = rememberLazyListState()
                            val chromeSpec = ForumChromeSpec(
                                showForumTabs = false,
                                useGlassTopBar = true,
                                externalGlassState = shellGlassState,
                                onOpenSidebar = onOpenSidebarDrawer,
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
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("展开侧栏").assertIsDisplayed()

            if (openDrawer) {
                composeRule.onNodeWithContentDescription("展开侧栏").performClick()
                composeRule.waitForIdle()
                val drawerBounds = composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .boundsInRoot
                assertEquals("240dp 侧栏浮层宽度应精确匹配", 240f, with(composeRule.density) { drawerBounds.width.toDp().value }, 1.5f)
            }

            composeRule.assertGlassSurfaceCountAtMost(2)
            composeRule.onRoot().captureHiSnapshot(name)
        } finally {
            offlineLoader.shutdown()
        }
    }

    private class SidebarScreenshotHarness(followedForums: List<Int>) {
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

        private val settingsRepo = FakeSettingsRepository(
            AppSettings(followedForums = followedForums, forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
        )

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
            todayProvider = { java.time.LocalDate.of(2026, 11, 26) },
        )

        private fun emptyMeta() = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiPDA"), "fh", null, PromptCounts())

        private fun sampleForumItems(): List<ThreadListItem> = listOf(
            ThreadListItem(
                ThreadSummary("1001", "【公告】2026 冬季版规更新与客户端使用建议汇总", null, "公告", true, false, false, "站务组", "1", null, "2026-11-20", "10分钟前", "站务组", "128", "6.4k", false, 5),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1002", "Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 流畅度实测记录", null, "数码", false, true, false, "linus_cn", "2", null, "2026-11-26", "刚刚", "mira", "64", "2180", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1003", "已读标题对比度校准样例：深色与 OLED 纯黑模式下与未读清晰可辨", null, null, false, false, false, "old_timer", "3", null, "2026-11-25", "18分钟前", "kane", "31", "940", false, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("1004", "周末大家最常看哪几个版块？来投个票统计下默认关注排序", null, "投票", false, false, true, "poll_host", "4", null, "2026-11-25", "35分钟前", "yuki", "89", "3120", false, 4),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1005", "秋日山脊徒步实拍：富士直出色彩与便携三脚架选购心得", null, "摄影", false, false, false, "shutter_bug", "5", null, "2026-11-25", "1小时前", "lens", "45", "1620", true, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("1006", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", null, "折腾", false, false, false, "nas_builder", "6", null, "2026-11-24", "2小时前", "dev", "72", "2850", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1007", "手冲耶加雪菲水温分段萃取笔记：浅烘豆风味平衡实践", null, "生活", false, false, false, "coffee_note", "7", null, "2026-11-24", "3小时前", "barista", "19", "710", false, 1),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1008", "客制化机械键盘消音棉与卫星轴润脂对比记录（附实测录音）", null, null, false, false, false, "keycap_fan", "8", null, "2026-11-24", "5小时前", "tactile", "53", "1940", true, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("1009", "长途自驾秋季赏枫路线与沿途补能服务区实测攻略", null, "出行", false, false, false, "roadtrip", "9", null, "2026-11-23", "昨天", "driver", "38", "1450", true, 2),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1010", "今年读完最推荐的五本非虚构电子书与墨水屏排版心得", null, "读书", false, false, false, "eink_reader", "10", null, "2026-11-23", "昨天", "page", "27", "880", false, 1),
                isVisited = false,
            ),
        )
    }
}
