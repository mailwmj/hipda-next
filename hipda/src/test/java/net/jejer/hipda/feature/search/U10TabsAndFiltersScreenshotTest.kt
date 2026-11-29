package net.jejer.hipda.feature.search

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.R
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.*
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.*
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.compose.*
import net.jejer.hipda.feature.compose.emoji.EmojiPanelRendererImpl
import net.jejer.hipda.feature.mine.*
import net.jejer.hipda.parser.common.*
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.MyRepliesPage
import net.jejer.hipda.parser.simplelist.MyReplyItem
import net.jejer.hipda.parser.simplelist.MyThreadItem
import net.jejer.hipda.parser.simplelist.MyThreadsPage
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.designsystem.state.HiEmptyState
import net.jejer.hipda.ui.shell.*
import okhttp3.OkHttpClient
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U10 补充截图基线（补齐验收 2 要求独立审查员目视的缺口场景，前缀 `u10_`，共 8 张）：
 * - 收藏与关注：411 深色 + 933 三栏（2 张）
 * - 我的帖子：411 浅/深 + 933 三栏（3 张）
 * - 表情面板：749 居中模态完整编辑器内展开态（1 张）
 * - 搜索筛选展开态：411 浅/深版块筛选展开（2 张，呈现轻胶囊 + 无描边面板 + 横滑右缘渐隐）
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class U10TabsAndFiltersScreenshotTest {

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u10_mine_favorites_w411_dark() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                FavoritesScreenContent(
                    uiState = sampleFavoritesUiState(FavoriteKind.ATTENTION),
                    showBack = true,
                    onBack = {},
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u10_mine_favorites_w411_dark")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun u10_mine_favorites_threepane_w933_light() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Mine,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.FavoritesAndAttention,
                        followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
                        account = HiSidebarAccount(username = "HiUser"),
                    ),
                ) { _, padding ->
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(paneLayout.middlePaneWidthDp.dp).fillMaxHeight()) {
                            FavoritesScreenContent(
                                uiState = sampleFavoritesUiState(FavoriteKind.FAVORITE),
                                showBack = false,
                                onBack = null,
                                contentPadding = padding,
                            )
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            HiEmptyState(stringResource(R.string.shell_empty_select_thread))
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u10_mine_favorites_threepane_w933_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u10_mine_my_posts_w411_light() = captureMyPostsSinglePane(
        name = "u10_mine_my_posts_w411_light",
        themeMode = HiThemeMode.LIGHT,
        entry = ShellSidebarEntry.MyThreads,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u10_mine_my_posts_w411_dark() = captureMyPostsSinglePane(
        name = "u10_mine_my_posts_w411_dark",
        themeMode = HiThemeMode.DARK,
        entry = ShellSidebarEntry.MyReplies,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun u10_mine_my_posts_threepane_w933_dark() = withAnimatorDurationScale(0f) {
        val vm = buildMyPostsVm(MyPostsTab.Threads)
        setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Mine,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.MyThreads,
                        followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
                        account = HiSidebarAccount(username = "HiUser"),
                    ),
                ) { _, padding ->
                    val listState = rememberLazyListState()
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(paneLayout.middlePaneWidthDp.dp).fillMaxHeight()) {
                            MyPostsPane(
                                viewModel = vm,
                                entry = ShellSidebarEntry.MyThreads,
                                isSidebar = paneLayout.isSidebar,
                                showBack = false,
                                onBack = null,
                                onSelectMineEntry = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                contentPadding = padding,
                                listState = listState,
                            )
                        }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            HiEmptyState(stringResource(R.string.shell_empty_select_thread))
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u10_mine_my_posts_threepane_w933_dark")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun u10_emoji_panel_modal_w749_light() = withAnimatorDurationScale(0f) {
        val vm = FullEditorViewModel(
            FakePostRepository(),
            FakeImageUploadRepository(),
            FakeQuickReplyAuthRepository(),
            FakeComposeSettingsRepository(),
        ) { 10_000L }
        vm.open(
            FullEditorRequest.fromHandoff(
                FullEditorHandoff("2702001", 2, "居中模态编辑器内表情面板 :) ", 16, 16, threadAuthor = "linus_hi"),
            ),
        )
        val renderer = EmojiPanelRendererImpl()
        val emojiSlot: @Composable (QuickReplyEmojiPanelHost) -> Unit = { host -> renderer.Content(host, Modifier) }
        val staticScale = object : MotionDurationScale { override val scaleFactor: Float = 0f }

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), motionDurationScale = staticScale) {
                FullEditorPlacementFrame(FullEditorPlacement.CenteredModal, 749f, isSubmitting = false, onRequestClose = {}) { isModal ->
                    FullEditorScreen(viewModel = vm, onOpenLogin = {}, isModalCard = isModal, emojiPanelSlot = emojiSlot)
                }
            }
        }
        waitForIdle()
        onNodeWithContentDescription("表情").performClick()
        waitForIdle()
        onNodeWithContentDescription("酷猴表情").performClick()
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u10_emoji_panel_modal_w749_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u10_search_filter_forum_w411_light() = captureSearchExpanded("u10_search_filter_forum_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u10_search_filter_forum_w411_dark() = captureSearchExpanded("u10_search_filter_forum_w411_dark", HiThemeMode.DARK)

    private fun captureSearchExpanded(name: String, themeMode: HiThemeMode) = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = themeMode, seed = HiColorPresets.Brand.toSeed()) {
                SearchScreenContent(
                    uiState = SearchUiState(
                        selectedForumId = 2,
                        expandedFilterSection = SearchFilterSection.Forum,
                        recentHistory = listOf("Galaxy Z Fold8 三栏", "富士直出配色", "机械键盘消音棉"),
                    ),
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot(name)
    }

    private fun captureMyPostsSinglePane(name: String, themeMode: HiThemeMode, entry: ShellSidebarEntry) = withAnimatorDurationScale(0f) {
        val initialTab = if (entry == ShellSidebarEntry.MyReplies) MyPostsTab.Replies else MyPostsTab.Threads
        val vm = buildMyPostsVm(initialTab)
        setContent {
            HiTheme(themeMode = themeMode, seed = HiColorPresets.Brand.toSeed()) {
                MyPostsPane(
                    viewModel = vm,
                    entry = entry,
                    isSidebar = false,
                    showBack = true,
                    onBack = {},
                    onSelectMineEntry = {},
                    onOpenThread = {},
                    onOpenLogin = {},
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot(name)
    }

    private fun sampleFavoritesUiState(selectedKind: FavoriteKind) = FavoritesUiState(
        selectedKind = selectedKind,
        isSignedIn = true,
        tabs = mapOf(
            FavoriteKind.FAVORITE to PagedTabState(
                items = listOf(
                    FavoriteThreadItem("3468951", "2026 冬季版规更新与客户端常用技巧整理", "2026-11-26 08:30", "Discovery"),
                    FavoriteThreadItem("3468902", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", "2026-11-25 21:15", "Geek Talks"),
                    FavoriteThreadItem("3468810", "今年读完最推荐的五本非虚构电子书与墨水屏排版心得", "2026-11-24 19:40", "E-INK"),
                ),
                page = 1,
                hasMore = false,
                hasLoadedOnce = true,
            ),
            FavoriteKind.ATTENTION to PagedTabState(
                items = listOf(
                    FavoriteThreadItem("3469010", "持续更新：折叠屏多栏适配与动效手感讨论楼", "2026-11-26 11:20", "Geek Talks"),
                    FavoriteThreadItem("3468990", "秋日手冲豆单推荐与研磨刻度长期记录", "2026-11-25 18:05", "吃喝玩乐"),
                ),
                page = 1,
                hasMore = false,
                hasLoadedOnce = true,
            ),
        ),
    )

    private fun buildMyPostsVm(initialTab: MyPostsTab): MyPostsViewModel {
        val account = SavedAccount("10000", "HiUser", "0".repeat(32), lastLoginAt = 1L)
        val authRepo = object : AuthRepository {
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
        val emptyMeta = DiscuzPageMeta(DiscuzSessionInfo(true, "10000", "HiUser"), "fh", null, PromptCounts(0, 0))
        val searchRepo = object : SearchRepository {
            override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
            override suspend fun search(query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean) =
                SearchResult.Success(1, fullText, SearchPage("sid", 1, emptyList(), emptyMeta))
            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority) =
                SearchResult.Success(1, false, SearchPage("sid", 1, emptyList(), emptyMeta))
            override suspend fun getMyThreads(page: Int, priority: AccessPriority) = MyThreadsResult.Success(
                page = 1,
                threadsPage = MyThreadsPage(
                    maxPage = 1,
                    items = listOf(
                        MyThreadItem("9001", "Galaxy Z Fold8 三栏阅读排版体验分享", "2026-11-26", "Discovery"),
                        MyThreadItem("9002", "家用低功耗全闪 NAS 静音风扇实测记录", "2026-11-24", "Geek Talks"),
                    ),
                    meta = emptyMeta,
                    hasTable = true,
                ),
            )
            override suspend fun getMyReplies(page: Int, priority: AccessPriority) = MyRepliesResult.Success(
                page = 1,
                repliesPage = MyRepliesPage(
                    maxPage = 1,
                    items = listOf(
                        MyReplyItem("9011", "7701", "2026 冬季版规更新与客户端常用技巧整理", "荧光笔标签行和无边框轻胶囊确实清爽很多。", "2026-11-26", "Discovery"),
                        MyReplyItem("9012", "7702", "近期电子纸设备对比评测（墨水屏向）", "同意，1.65 行距在 7 寸墨水屏上读长帖很舒服。", "2026-11-25", "E-INK"),
                    ),
                    meta = emptyMeta,
                    hasTable = true,
                ),
            )
            override suspend fun recordSearchHistory(query: String): List<String> = emptyList()
            override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
            override suspend fun restoreSearchHistory(query: String, index: Int): List<String> = emptyList()
            override suspend fun clearSearchHistory() = Unit
            override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
        }
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        return MyPostsViewModel(searchRepo, authRepo, gateway, initialTab = initialTab)
    }
}
