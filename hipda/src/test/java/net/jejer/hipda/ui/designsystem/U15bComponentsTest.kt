package net.jejer.hipda.ui.designsystem

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthRequiredReason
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
import net.jejer.hipda.data.settings.LineSpacing
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.data.threaddetail.ThreadDetailError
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
import net.jejer.hipda.feature.common.UiError
import net.jejer.hipda.feature.common.UiErrorMapper
import net.jejer.hipda.feature.common.asString
import net.jejer.hipda.feature.common.toStateAction
import net.jejer.hipda.feature.forum.BalancedForumTabRow
import net.jejer.hipda.feature.forum.ForumPane
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.forum.NewThreadsPill
import net.jejer.hipda.feature.threaddetail.FilterCapsuleBar
import net.jejer.hipda.feature.threaddetail.ThreadDetailFilterUi
import net.jejer.hipda.feature.threaddetail.chrome.InlinePageJumpBar
import net.jejer.hipda.feature.threaddetail.media.PostImageBlock
import net.jejer.hipda.feature.threaddetail.media.captureTestNetworkState
import net.jejer.hipda.feature.threaddetail.media.configureTestNetworkState
import net.jejer.hipda.feature.threaddetail.media.restoreTestNetworkState
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.feedback.HiCountBadge
import net.jejer.hipda.ui.designsystem.state.HiEmptyState
import net.jejer.hipda.ui.designsystem.state.HiErrorState
import net.jejer.hipda.ui.designsystem.state.HiStateAction
import net.jejer.hipda.ui.shell.SidebarUnreadBadge
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U15b 通用组件收尾行为验证与补齐截图：
 * - `HiCountBadge` 0/1/99/100/1000 及 `SidebarUnreadBadge` 复用；
 * - 需登录 `UiError` 隐藏「查看详情」、其他错误保留；
 * - `FilterCapsuleBar` 32dp 视觉胶囊 + ≥ 48dp 触控区；
 * - 紧凑中栏（< 300dp）标题起点与顶栏对齐 16dp；
 * - 省流图片点击加载文案防数字与单位断行；
 * - 补齐角标 5/99/100、需登录浅色错态、暗色新帖胶囊、跳页条浅单行/深双行、暗色 340dp 标签横滑渐隐截图。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class U15bComponentsTest {

    // region Behavior Tests

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun countBadge_handlesZeroOneNinetyNineHundredAndThousand_andSidebarBadgeReusesIt() =
        withAnimatorDurationScale(0f) {
            var count by mutableIntStateOf(0)

            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HiCountBadge(count = count, modifier = Modifier.testTag("count_badge"))
                        SidebarUnreadBadge(count = count, compact = true, modifier = Modifier.testTag("sidebar_badge"))
                    }
                }
            }
            waitForIdle()
            onNodeWithTag("count_badge").assertDoesNotExist()
            onNodeWithTag("sidebar_badge").assertDoesNotExist()

            count = 1
            waitForIdle()
            onNodeWithTag("count_badge").assertIsDisplayed()
            onAllNodesWithText("1").onFirst().assertIsDisplayed()

            count = 99
            waitForIdle()
            onAllNodesWithText("99").onFirst().assertIsDisplayed()

            count = 100
            waitForIdle()
            assertEquals(2, onAllNodesWithText("99+").fetchSemanticsNodes().size)
            onNodeWithText("100").assertDoesNotExist()

            count = 1000
            waitForIdle()
            assertEquals(2, onAllNodesWithText("99+").fetchSemanticsNodes().size)
            onNodeWithText("1000").assertDoesNotExist()

            count = 0
            waitForIdle()
            onNodeWithTag("count_badge").assertDoesNotExist()
            onNodeWithTag("sidebar_badge").assertDoesNotExist()
        }

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun errorState_loginRequiredHidesViewDetails_whileOtherErrorsKeepViewDetails() =
        withAnimatorDurationScale(0f) {
            var currentError by mutableStateOf<UiError>(
                UiErrorMapper.map(ThreadDetailError.AuthRequired(AuthRequiredReason.NOT_LOGGED_IN, message = "raw_not_logged_in")),
            )

            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    Surface(Modifier.fillMaxSize()) {
                        // 刻意原样传入 currentError.details（与不改文件 MineCommon/MessagesListScreen 调用方式一致）
                        HiErrorState(
                            message = currentError.asString(),
                            details = currentError.details,
                            action = currentError.toStateAction(onRetry = {}, onLogin = {}),
                        )
                    }
                }
            }
            waitForIdle()
            onNodeWithText("需要登录才能查看").assertIsDisplayed()
            onNodeWithText("登录").assertIsDisplayed()
            onNodeWithText("查看详情").assertDoesNotExist()

            currentError = UiErrorMapper.map(
                ThreadDetailError.AuthRequired(AuthRequiredReason.RELOGIN_FAILED, message = "raw_relogin_failed"),
            )
            waitForIdle()
            onNodeWithText("登录已失效").assertIsDisplayed()
            onNodeWithText("登录").assertIsDisplayed()
            onNodeWithText("查看详情").assertDoesNotExist()

            currentError = UiErrorMapper.map(
                ThreadDetailError.NetworkError("SocketTimeoutException: connect timed out"),
            )
            waitForIdle()
            onNodeWithText("网络连接失败").assertIsDisplayed()
            onNodeWithText("重试").assertIsDisplayed()
            onNodeWithText("查看详情").assertIsDisplayed()

            currentError = UiErrorMapper.map(
                ThreadDetailError.SiteError("指定的主题不存在或已被删除"),
            )
            waitForIdle()
            onNodeWithText("帖子不存在或已被删除").assertIsDisplayed()
            onNodeWithText("查看详情").assertIsDisplayed()
        }

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun filterCapsuleBar_hasTouchTargetAtLeast48dp_andClearsFilterOnClick() =
        withAnimatorDurationScale(0f) {
            var clears = 0
            var filter by mutableStateOf<ThreadDetailFilterUi>(ThreadDetailFilterUi.AuthorOnly())

            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    Surface(Modifier.fillMaxSize()) {
                        FilterCapsuleBar(filter = filter, onClearFilter = { clears++ })
                    }
                }
            }
            waitForIdle()
            val minTouchPx = with(density) { 48.dp.toPx() } - 0.5f
            onNodeWithText("只看楼主").assertIsDisplayed()
            val exitNode = onNodeWithContentDescription("退出只看")
                .assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
                .fetchSemanticsNode()
            assertTrue("FilterCapsuleBar touch height 应 ≥ 48dp", exitNode.touchBoundsInRoot.height >= minTouchPx)
            assertTrue("FilterCapsuleBar touch width 应 ≥ 48dp", exitNode.touchBoundsInRoot.width >= minTouchPx)
            onNodeWithContentDescription("退出只看").performClick()
            waitForIdle()
            assertEquals(1, clears)

            filter = ThreadDetailFilterUi.UserOnly(uid = "2008", username = "坛友8")
            waitForIdle()
            onNodeWithText("只看 坛友8").assertIsDisplayed()
            onNodeWithContentDescription("退出只看").assertHeightIsAtLeast(48.dp).performClick()
            assertEquals(2, clears)
        }

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun compactMiddlePane_alignsThreadTitleStartToTopBarTitle16dp() =
        withAnimatorDurationScale(0f) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val titleText = "紧凑中栏 16dp 对齐校验主帖"
            val summary = ThreadSummary(
                tid = "7701",
                title = titleText,
                titleColor = null,
                typeName = "数码",
                isSticky = false,
                isNew = false,
                isPoll = false,
                author = "linus_hi",
                authorId = "1001",
                avatarUrl = null,
                timeCreate = "2026-11-26 10:00",
                timeUpdate = "2026-11-26 10:30",
                lastPostAuthor = "linus_hi",
                replyCountText = "12",
                viewCountText = "340",
                withPic = false,
                maxPage = 1,
            )
            val vm = ForumViewModel(
                threadListRepository = SingleItemThreadListRepository(summary),
                searchRepository = StubSearchRepository(),
                settingsRepository = StubSettingsRepository(),
                authRepository = StubAuthRepository(),
                siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
                todayProvider = { java.time.LocalDate.of(2026, 11, 26) },
            )

            setContent {
                CompositionLocalProvider(LocalHiImageLoader provides ImageLoader.Builder(context).build()) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.width(274.dp).fillMaxSize()) {
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                selectedTid = null,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                viewModel = vm,
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val topBarTitleLeftDp = with(density) { onNodeWithText("Discovery").fetchSemanticsNode().boundsInRoot.left.toDp() }
            val rowTitleLeftDp = with(density) {
                onNodeWithText(titleText, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left.toDp()
            }
            assertEquals("顶栏标题左起点应为 16dp", 16f, topBarTitleLeftDp.value, 0.5f)
            assertEquals(
                "紧凑中栏标题起点应与顶栏对齐 16dp（实际 topBar=$topBarTitleLeftDp, row=$rowTitleLeftDp）",
                topBarTitleLeftDp.value,
                rowTitleLeftDp.value,
                0.5f,
            )
        }

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun standardMiddlePane380dp_alignsThreadTitleStartToTopBarTitle16dp() =
        withAnimatorDurationScale(0f) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val titleText = "标准宽 380dp 16dp 对齐校验主帖"
            val summary = ThreadSummary(
                tid = "7702",
                title = titleText,
                titleColor = null,
                typeName = "技术",
                isSticky = false,
                isNew = false,
                isPoll = false,
                author = "linus_hi",
                authorId = "1001",
                avatarUrl = null,
                timeCreate = "2026-11-26 10:00",
                timeUpdate = "2026-11-26 10:30",
                lastPostAuthor = "linus_hi",
                replyCountText = "12",
                viewCountText = "340",
                withPic = false,
                maxPage = 1,
            )
            val vm = ForumViewModel(
                threadListRepository = SingleItemThreadListRepository(summary),
                searchRepository = StubSearchRepository(),
                settingsRepository = StubSettingsRepository(),
                authRepository = StubAuthRepository(),
                siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
                todayProvider = { java.time.LocalDate.of(2026, 11, 26) },
            )

            setContent {
                CompositionLocalProvider(LocalHiImageLoader provides ImageLoader.Builder(context).build()) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.width(380.dp).fillMaxSize()) {
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                selectedTid = null,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                viewModel = vm,
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val topBarTitleLeftDp = with(density) { onNodeWithText("Discovery").fetchSemanticsNode().boundsInRoot.left.toDp() }
            val rowTitleLeftDp = with(density) {
                onNodeWithText(titleText, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left.toDp()
            }
            assertEquals("顶栏标题左起点应为 16dp", 16f, topBarTitleLeftDp.value, 0.5f)
            assertEquals(
                "标准宽 380dp 标题起点应与顶栏对齐 16dp（实际 topBar=$topBarTitleLeftDp, row=$rowTitleLeftDp）",
                topBarTitleLeftDp.value,
                rowTitleLeftDp.value,
                0.5f,
            )
        }

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun tapToLoadImagePlaceholder_keepsExactLabelSemanticsInNarrowCard() =
        withAnimatorDurationScale(0f) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val saved = captureTestNetworkState(context)
            try {
                configureTestNetworkState(
                    context,
                    metered = true,
                    restrictStatus = ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
                )
                setContent {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        val listState = rememberLazyListState()
                        Box(Modifier.width(180.dp).padding(8.dp)) {
                            PostImageBlock(
                                image = ContentBlock.Image("https://img.example.invalid/u15b_250kb.jpg", null, 256_000L),
                                floorPostId = "u15b_img",
                                listState = listState,
                                onOpenImageViewer = {},
                            )
                        }
                    }
                }
                waitForIdle()
                onNodeWithText("点击加载图片（250 KB）").assertIsDisplayed()
            } finally {
                restoreTestNetworkState(context, saved)
            }
        }

    // endregion

    // region U15b Visual Screenshots

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun u15b_count_badge_w411_light() = captureCountBadgeSpecimen("u15b_count_badge_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun u15b_count_badge_w411_dark() = captureCountBadgeSpecimen("u15b_count_badge_w411_dark", HiThemeMode.DARK)

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun u15b_error_login_required_w411_light() = withAnimatorDurationScale(0f) {
        val err = UiErrorMapper.map(
            ThreadDetailError.AuthRequired(AuthRequiredReason.NOT_LOGGED_IN, message = "raw_unauth_detail"),
        )
        setContent {
            U15bSurface(HiThemeMode.LIGHT) {
                HiErrorState(
                    message = err.asString(),
                    modifier = Modifier.fillMaxSize(),
                    details = err.details,
                    action = err.toStateAction(onRetry = {}, onLogin = {}),
                )
            }
        }
        waitForIdle()
        onNodeWithText("查看详情").assertDoesNotExist()
        onRoot().captureHiSnapshot("u15b_error_login_required_w411_light")
    }

    @Test
    @Config(qualifiers = HiScreenshotTestSupport.Qualifiers.PHONE_411)
    fun u15b_new_threads_pill_w411_dark() = withAnimatorDurationScale(0f) {
        setContent {
            U15bSurface(HiThemeMode.DARK) {
                Box(Modifier.fillMaxSize().padding(top = 48.dp), contentAlignment = Alignment.TopCenter) {
                    NewThreadsPill(count = 3, onClick = {})
                }
            }
        }
        waitForIdle()
        onRoot().captureHiSnapshot("u15b_new_threads_pill_w411_dark")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u15b_jumpbar_compact_w411_dark() = withAnimatorDurationScale(0f) {
        setContent {
            U15bSurface(HiThemeMode.DARK) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
                    Surface(shape = HiShapeTokens.Large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        InlinePageJumpBar(
                            currentPage = 4,
                            lastPage = 12,
                            containerWidth = 379.dp,
                            onJumpToPage = {},
                            onCollapse = {},
                        )
                    }
                }
            }
        }
        waitForIdle()
        onRoot().captureHiSnapshot("u15b_jumpbar_compact_w411_dark")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun u15b_jumpbar_wide_w749_light() = withAnimatorDurationScale(0f) {
        setContent {
            U15bSurface(HiThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomCenter) {
                    Surface(shape = HiShapeTokens.Large, color = MaterialTheme.colorScheme.surfaceContainer) {
                        InlinePageJumpBar(
                            currentPage = 4,
                            lastPage = 12,
                            containerWidth = 560.dp,
                            onJumpToPage = {},
                            onCollapse = {},
                        )
                    }
                }
            }
        }
        waitForIdle()
        onRoot().captureHiSnapshot("u15b_jumpbar_wide_w749_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800)
    fun u15b_forum_tab_fade_w340_dark() = withAnimatorDurationScale(0f) {
        setContent {
            U15bSurface(HiThemeMode.DARK) {
                Column(Modifier.fillMaxWidth().padding(top = 16.dp)) {
                    BalancedForumTabRow(
                        selectedSource = ForumListSource.Forum(2),
                        followedForums = listOf(2, 6, 7, 59, 12, 25),
                        onSelectSource = {},
                        onManageForumsClick = {},
                    )
                }
            }
        }
        waitForIdle()
        onRoot().captureHiSnapshot("u15b_forum_tab_fade_w340_dark")
    }

    private fun captureCountBadgeSpecimen(name: String, themeMode: HiThemeMode) = withAnimatorDurationScale(0f) {
        setContent {
            U15bSurface(themeMode) {
                val cs = MaterialTheme.colorScheme
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Text("未读角标（5 / 99 / 100）", style = MaterialTheme.typography.titleMedium, color = cs.onSurface)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                        listOf(5, 99, 100).forEach { count ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(56.dp).clip(HiShapeTokens.Medium).background(cs.surfaceContainerHigh),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Outlined.Notifications, contentDescription = null, tint = cs.onSurfaceVariant)
                                    SidebarUnreadBadge(
                                        count = count,
                                        compact = true,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                                    )
                                }
                                HiCountBadge(count = count)
                                Text("count = $count", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    HiEmptyState(
                        message = "暂无帖子",
                        action = HiStateAction("刷新") {},
                        icon = Icons.AutoMirrored.Outlined.List,
                    )
                }
            }
        }
        waitForIdle()
        onRoot().captureHiSnapshot(name)
    }

    @Composable
    private fun U15bSurface(themeMode: HiThemeMode, content: @Composable () -> Unit) {
        HiTheme(themeMode = themeMode, seed = HiColorPresets.Brand.toSeed()) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
        }
    }

    // endregion

    // region Minimal Fakes

    private class SingleItemThreadListRepository(private val summary: ThreadSummary) : ThreadListRepository {
        private val items = listOf(ThreadListItem(summary = summary, isVisited = false))
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) {
            MutableStateFlow(ThreadListLoadState(q, items, 1, 1, false, 1, emptyMeta(), isLoading = false))
        }

        override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult =
            refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult {
            stateFor(query).value = ThreadListLoadState(query, items, 1, 1, false, 1, emptyMeta(), isLoading = false)
            return ThreadListBatchResult(query, false, listOf(summary), items, 1, 1, false, 1, emptyMeta())
        }

        override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult =
            refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
        override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
        private fun emptyMeta() = DiscuzPageMeta(DiscuzSessionInfo(true, "1001", "linus_hi"), "fh", null, PromptCounts())
    }

    private class StubSearchRepository : SearchRepository {
        override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
        override suspend fun search(query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean) =
            getNewPosts(page, searchId, priority)
        override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority) =
            SearchResult.Success(page, false, SearchPage("sid-1", 1, emptyList(), DiscuzPageMeta(DiscuzSessionInfo(true, "1001", "linus_hi"), "fh", null, PromptCounts())))
        override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
        override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
        override suspend fun recordSearchHistory(query: String) = emptyList<String>()
        override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
        override suspend fun restoreSearchHistory(query: String, index: Int) = emptyList<String>()
        override suspend fun clearSearchHistory() = Unit
        override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
    }

    private class StubSettingsRepository : SettingsRepository {
        override val settings: Flow<AppSettings> = MutableStateFlow(AppSettings())
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setPureBlack(enabled: Boolean) = Unit
        override suspend fun setThemeSeed(themeSeed: String) = Unit
        override suspend fun setFontStep(step: Int) = Unit
        override suspend fun setLineSpacing(lineSpacing: LineSpacing) = Unit
        override suspend fun setFollowedForums(forumIds: List<Int>) = Unit
        override suspend fun setShowStickyThreads(show: Boolean) = Unit
        override suspend fun setSortByPostTime(fid: Int, sortByPostTime: Boolean) = Unit
        override suspend fun setTailEnabled(enabled: Boolean) = Unit
        override suspend fun setTailText(text: String) = Unit
        override suspend fun setTailUrl(url: String) = Unit
        override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
        override suspend fun setSilentModeEnabled(enabled: Boolean) = Unit
        override suspend fun setSilentBeginMinutes(minutes: Int) = Unit
        override suspend fun setSilentEndMinutes(minutes: Int) = Unit
        override suspend fun setForumServer(server: String) = Unit
        override suspend fun setImageCacheLimitMb(limitMb: Int) = Unit
        override suspend fun setPaneSplitPortrait(split: PaneSplit) = Unit
        override suspend fun setPaneSplitLandscape(split: PaneSplit) = Unit
        override suspend fun setSidebarCollapsedPortrait(collapsed: Boolean) = Unit
        override suspend fun setSidebarCollapsedLandscape(collapsed: Boolean) = Unit
    }

    private class StubAuthRepository : AuthRepository {
        private val account = SavedAccount("1001", "linus_hi", "0".repeat(32), lastLoginAt = 1L)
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

    // endregion
}
