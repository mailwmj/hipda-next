package net.jejer.hipda.feature.app

import android.app.Application
import android.graphics.Color
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.search.MyRepliesResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.RemovedSearchHistoryEntry
import net.jejer.hipda.data.search.ResolvedForumLink
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.compose.FakeImageUploadRepository
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.imageviewer.ImageViewerMediaActions
import net.jejer.hipda.feature.imageviewer.ImageViewerRendererImpl
import net.jejer.hipda.feature.imageviewer.OriginalDownloadState
import net.jejer.hipda.feature.imageviewer.OriginalImageDownloader
import net.jejer.hipda.feature.login.LoginOverlayRendererImpl
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.messages.FakeSmsRepository
import net.jejer.hipda.feature.messages.MessagesPaneRendererImpl
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsMessageItem
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.SHELL_SIDEBAR_MODAL_WIDTH_DP
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * V-U30 独立真实链路探针（`NextAppRoot` + `HiAdaptiveShell` + `HiNavigationSidebar` + 真实根页面/二级页/浮层）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SidebarModalSwipeVerifyProbesTest {

    // ============================================================================================
    // 重点 1：侧边栏模式窄屏四个根页 & 600–839dp 图标轨根页 + 逐帧位移/线性暗罩/三种收回方式
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1a_narrow411_sidebarMode_allFourRoots_expand60_cancel30_fastFlick_andAllDismissWays() =
        withAnimatorDurationScale(1f) {
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            ) { harness ->
                var dispatcher: OnBackPressedDispatcher? = null
                setContent {
                    dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    harness.RenderRoot()
                }
                waitForIdle()

                // 依次覆盖 4 个真实根页面：论坛 -> 消息(短消息&提醒) -> 搜索 -> 我的
                verifyRootPageSwipeLifecycle(
                    rootName = "论坛(Discovery)",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("测试帖子标题 1001").assertIsDisplayed() },
                )

                // 通过侧栏切换至「消息」根页
                performSlowRightSwipe(distanceDp = 150f)
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms)).performClick()
                waitForIdle()
                assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)

                verifyRootPageSwipeLifecycle(
                    rootName = "消息(短消息)",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("peer_alice").assertIsDisplayed() },
                )

                // 切到「提醒」标签再验一次
                onNodeWithText("提醒").performClick()
                waitForIdle()
                verifyRootPageSwipeLifecycle(
                    rootName = "消息(提醒)",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("回复提醒测试标题").assertIsDisplayed() },
                )

                // 通过侧栏切换至「搜索」根页
                performSlowRightSwipe(distanceDp = 150f)
                onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
                waitForIdle()
                assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)

                // 展开搜索版块筛选 LazyRow：先左滑滚动使 canScrollBackward=true，再在 LazyRow 上右滑，子 LazyRow 必须优先消费回滚，不得拉出侧栏
                onNodeWithText("版块").performClick()
                waitForIdle()
                val allForumsNode = onNodeWithText("全部").assertIsDisplayed().fetchSemanticsNode()
                val rowY = allForumsNode.boundsInRoot.center.y
                onRoot().performTouchInput {
                    swipe(Offset(width * 0.85f, rowY), Offset(width * 0.15f, rowY), durationMillis = 200L)
                }
                waitForIdle()
                onRoot().performTouchInput {
                    swipe(Offset(width * 0.15f, rowY), Offset(width * 0.85f, rowY), durationMillis = 200L)
                }
                waitForIdle()
                assertDrawerClosedCleanly("横向滚动 LazyRow 右滑回滚时不得拉出侧栏")

                // 在搜索正文区执行完整 4 态探针
                verifyRootPageSwipeLifecycle(
                    rootName = "搜索",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("搜索记录关键词1").assertIsDisplayed() },
                )

                // 切至「我的」根页（MineMenuScreen）
                runOnIdle {
                    harness.hostViewModel.selectDestination(ShellDestination.Mine, ShellPaneLayoutMode.SinglePane)
                }
                waitForIdle()
                assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
                assertNull(harness.hostViewModel.state.value.activeMineSubPage)

                verifyRootPageSwipeLifecycle(
                    rootName = "我的",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("收藏与关注").assertIsDisplayed() },
                )
            }
        }

    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe1b_wide600to839_railRootPages_640SidebarSinglePane_and_749CompactThreePane() =
        withAnimatorDurationScale(1f) {
            var windowSize by mutableStateOf(DpSize(640.dp, 1024.dp))
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS),
            ) { harness ->
                var dispatcher: OnBackPressedDispatcher? = null
                setContent {
                    dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    VerifyResizableWindowHost(windowSize) {
                        harness.RenderRoot()
                    }
                }
                waitForIdle()

                // 1. 640dp 图标轨单栏（标签行模式下 ≥ 600dp 同样使用图标轨 + 240dp 浮层）
                verifyRootPageSwipeLifecycle(
                    rootName = "640dp 图标轨-论坛",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("测试帖子标题 1001").assertIsDisplayed() },
                    startXFraction = 0.25f,
                )
                // 切到图标轨下「浏览历史」根入口
                onNodeWithTag(HiShellTestTags.SidebarMineGroup).performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.History)).performClick()
                waitForIdle()
                verifyRootPageSwipeLifecycle(
                    rootName = "640dp 图标轨-浏览历史",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("浏览历史").assertIsDisplayed() },
                    startXFraction = 0.25f,
                )

                // 2. 749×559dp 紧凑三栏（680–839dp 图标轨），避开中右分隔线（338dp）起滑
                windowSize = DpSize(749.dp, 559.dp)
                waitForIdle()
                onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
                waitForIdle()
                verifyRootPageSwipeLifecycle(
                    rootName = "749dp 紧凑三栏-今日新帖",
                    dispatcherProvider = { dispatcher },
                    assertRootVisible = { onNodeWithText("今日新帖测试标题 9001").assertIsDisplayed() },
                    startXFraction = 0.15f,
                )

                // 3. 反例（680–839dp 子元素消费横向拖动优先）：拖中右分隔线向右调宽，只改栏宽、不得拉出侧栏
                val dividerBefore = onNodeWithTag(HiShellTestTags.PaneDivider).fetchSemanticsNode().boundsInRoot
                onHostTouchTarget().performTouchInput {
                    val startX = dividerBefore.center.x
                    val y = height * 0.5f
                    swipe(Offset(startX, y), Offset(startX + 45.dp.toPx(), y), durationMillis = 300L)
                }
                waitForIdle()
                val dividerAfter = onNodeWithTag(HiShellTestTags.PaneDivider).fetchSemanticsNode().boundsInRoot
                assertTrue("749dp 拖分隔线应移动中右分隔线，before=${dividerBefore.center.x}, after=${dividerAfter.center.x}", dividerAfter.center.x > dividerBefore.center.x + 20f)
                assertDrawerClosedCleanly()

                // 4. 749dp 设置右栏（外观与阅读）横向拖动字号 Slider：子控件消费拖动，不得拉出侧栏
                onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).performClick()
                waitForIdle()
                val initialFontStep = harness.settingsRepo.settingsFlow.value.fontStep
                val sliderNode = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
                    .performScrollTo()
                    .fetchSemanticsNode()
                onHostTouchTarget().performTouchInput {
                    val y = sliderNode.boundsInRoot.center.y
                    swipe(Offset(sliderNode.boundsInRoot.left + 20f, y), Offset(sliderNode.boundsInRoot.right - 10f, y), durationMillis = 250L)
                }
                waitForIdle()
                assertTrue("749dp 拖字号 Slider 应增大字号档位", harness.settingsRepo.settingsFlow.value.fontStep > initialFontStep)
                assertDrawerClosedCleanly()
            }
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1c_frameTracking_offsetEqualsFinger_capped240dp_linearScrimAlpha_andLeftDismissTracking() =
        withAnimatorDurationScale(1f) {
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            ) { harness ->
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    harness.RenderRoot()
                }
                waitForIdle()

                val sheetWidthPx = with(density) { SHELL_SIDEBAR_MODAL_WIDTH_DP.dp.toPx() }
                val tol1dpPx = with(density) { 1.dp.toPx() }
                val baseScrimPixel = sampleRightAreaLuminance()

                // 拖动中逐帧核查：位移 = 手指位移（±1dp，封顶 240dp）+ 暗罩透明度线性变化
                var startX = 0f
                var midY = 0f
                onRoot().performTouchInput {
                    startX = width * 0.25f
                    midY = height * 0.50f
                    down(Offset(startX, midY))
                    moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 50L)
                    // 移至 +60dp（25% = 0.25）
                    val step25 = 60.dp.toPx() - (touchSlop + 2f)
                    moveBy(Offset(step25, 0f), delayMillis = 60L)
                }
                waitForIdle()
                val drawerAt25 = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNode().boundsInRoot
                assertEquals("拖动 60dp 时浮层右缘应为 60dp（±1dp）", with(density) { 60.dp.toPx() }, drawerAt25.right, tol1dpPx)
                val darkAt25 = (baseScrimPixel - sampleRightAreaLuminance()).coerceAtLeast(0f)
                assertTrue("25% 时暗罩应可见变暗，darkAt25=$darkAt25", darkAt25 > 0.01f)

                // 继续移至 +120dp（50% = 0.50）
                onRoot().performTouchInput {
                    moveBy(Offset(60.dp.toPx(), 0f), delayMillis = 60L)
                }
                waitForIdle()
                val drawerAt50 = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNode().boundsInRoot
                assertEquals("拖动 120dp 时浮层右缘应为 120dp（±1dp）", with(density) { 120.dp.toPx() }, drawerAt50.right, tol1dpPx)
                val darkAt50 = (baseScrimPixel - sampleRightAreaLuminance()).coerceAtLeast(0f)
                val ratio50To25 = darkAt50 / darkAt25
                assertEquals("50% 暗罩变暗幅度应约为 25% 的 2 倍（线性），实际 ratio=$ratio50To25", 2.0f, ratio50To25, 0.25f)

                // 继续拖到 +280dp（超过 240dp 封顶）
                onRoot().performTouchInput {
                    moveBy(Offset(160.dp.toPx(), 0f), delayMillis = 60L)
                }
                waitForIdle()
                val drawerAtCap = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNode().boundsInRoot
                assertEquals("超过 240dp 后浮层位移必须封顶 240dp（±1dp）", sheetWidthPx, drawerAtCap.right, tol1dpPx)
                val darkAt100 = (baseScrimPixel - sampleRightAreaLuminance()).coerceAtLeast(0f)
                val ratio100To50 = darkAt100 / darkAt50
                assertEquals("100% 暗罩变暗幅度应约为 50% 的 2 倍（线性），实际 ratio=$ratio100To50", 2.0f, ratio100To50, 0.30f)

                // 松手展开并左滑跟手收回
                onRoot().performTouchInput { up() }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

                // 在已展开抽屉上缓慢左滑 -36dp（15% < 35%）-> 跟手左移，松手弹回打开态
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performTouchInput {
                    down(Offset(width * 0.85f, height * 0.50f))
                    moveBy(Offset(-(touchSlop + 2f), 0f), delayMillis = 50L)
                    moveBy(Offset(-(36.dp.toPx() - touchSlop - 2f), 0f), delayMillis = 200L)
                }
                waitForIdle()
                val drawerDismissDragSmall = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNode().boundsInRoot
                assertTrue("左滑中抽屉应跟手左移，实际 right=${drawerDismissDragSmall.right}, sheetWidth=$sheetWidthPx", drawerDismissDragSmall.right < sheetWidthPx - 10f)
                onRoot().performTouchInput { moveBy(Offset.Zero, delayMillis = 300L); up() }
                waitForIdle()
                val drawerAfterSmallRelease = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertEquals("不足 35% 慢松应弹回全展开", sheetWidthPx, drawerAfterSmallRelease.right, tol1dpPx)

                // 左滑 -120dp（50% > 35%）-> 跟手左移并在松手后收回无残留
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performTouchInput {
                    down(Offset(width * 0.85f, height * 0.50f))
                    moveBy(Offset(-(touchSlop + 2f), 0f), delayMillis = 50L)
                    moveBy(Offset(-(120.dp.toPx() - touchSlop - 2f), 0f), delayMillis = 150L)
                }
                waitForIdle()
                val drawerDismissHalf = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNode().boundsInRoot
                assertTrue("左滑 120dp 抽屉应跟手回到约一半位置，right=${drawerDismissHalf.right}", drawerDismissHalf.right < sheetWidthPx * 0.7f)
                onRoot().performTouchInput { up() }
                waitForIdle()
                assertDrawerClosedCleanly()
            }
        }

    // ============================================================================================
    // 重点 2：与 U29 互斥（二级页只返回、同一次手势不拉侧栏、连续两次快速右滑各只做一件事）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2a_mutualExclusionWithU29_secondaryPagesOnlyReturn_sameGestureNeverPullsSidebar_consecutiveFastSwipes() =
        withAnimatorDurationScale(1f) {
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR, swipeBackEnabled = true),
            ) { harness ->
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    harness.RenderRoot()
                }
                waitForIdle()

                // 1. 进入帖子详情（二级页），大距离右滑（单次手势跨 75% 屏宽，远超 240dp）：只返回论坛根页，绝不拉出侧栏
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

                mainClock.autoAdvance = false
                try {
                    onRoot().performTouchInput {
                        down(Offset(width * 0.15f, height * 0.50f))
                        moveBy(Offset(touchSlop + 4f, 0f), delayMillis = 30L)
                        moveBy(Offset(width * 0.75f, 0f), delayMillis = 250L)
                    }
                    mainClock.advanceTimeByFrame()
                    // 跟手过程中绝不得挂载侧栏浮层
                    assertEquals(0, onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().size)
                    onRoot().performTouchInput { up() }
                    mainClock.advanceTimeByFrame()
                    assertNull("松手后应立刻提交返回论坛根页", harness.hostViewModel.state.value.selectedThread)
                    assertEquals("同一次手势松手帧绝不得接着挂载侧栏", 0, onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().size)
                } finally {
                    mainClock.autoAdvance = true
                }
                waitForIdle()
                assertNull(harness.hostViewModel.state.value.selectedThread)
                assertDrawerClosedCleanly()

                // 2. 连续两次快速右滑：第 1 次从帖子详情返回（还在退场动画期间第 2 次快速右滑在根页拉出侧栏）
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

                // 第 1 次快速右滑：只返回
                performFastFlickRight(distanceDp = 120f)
                assertNull("第 1 次快速右滑应关闭帖子返回根页", harness.hostViewModel.state.value.selectedThread)
                assertDrawerClosedCleanly()

                // 第 2 次快速右滑：在根页只做一件事——拉出侧栏（不误切目的地）
                performFastFlickRight(distanceDp = 120f)
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
                assertNull(harness.hostViewModel.state.value.selectedThread)

                // 关闭侧栏并验证「连续两次快速右滑」在退场动画未完时仍各只做一件事
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput { click(Offset(width * 0.85f, centerY)) }
                waitForIdle()
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()

                mainClock.autoAdvance = false
                try {
                    // 快速右滑 1（提交退场，进入 Committing 动画中）
                    onRoot().performTouchInput {
                        down(Offset(width * 0.30f, height * 0.50f))
                        repeat(4) { moveBy(Offset(35.dp.toPx(), 0f), delayMillis = 12L) }
                        up()
                    }
                    mainClock.advanceTimeByFrame()
                    assertNull(harness.hostViewModel.state.value.selectedThread)
                    assertEquals(0, onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().size)

                    // 紧接着在退场中途发起快速右滑 2（根页已生效）
                    onRoot().performTouchInput {
                        down(Offset(width * 0.30f, height * 0.50f))
                        repeat(4) { moveBy(Offset(35.dp.toPx(), 0f), delayMillis = 12L) }
                        up()
                    }
                    mainClock.advanceTimeByFrame()
                } finally {
                    mainClock.autoAdvance = true
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput { click(Offset(width * 0.85f, centerY)) }
                waitForIdle()

                // 3. 其他二级页反例：用户资料下钻 / 短消息对话 / 我的子页(收藏与关注) / 设置子页 / 关闭整屏右滑返回时的帖子详情
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                runOnIdle { harness.hostViewModel.pushUserProfile("42", "资料测试") }
                waitForIdle()
                performSlowRightSwipe(distanceDp = 240f)
                assertTrue("用户资料右滑应弹出下钻回帖子", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
                assertDrawerClosedCleanly()

                // 关闭 U29 开关后在帖子详情右滑：既不返回也不得拉出侧栏
                runOnIdle { harness.settingsRepo.updateSettings { it.copy(swipeBackEnabled = false) } }
                waitForIdle()
                performSlowRightSwipe(distanceDp = 240f)
                assertEquals("关闭 U29 开关后右滑不得关闭帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
                assertDrawerClosedCleanly()

                // 恢复 U29 开关验证短消息对话 & 我的子页 & 设置详情
                runOnIdle {
                    harness.settingsRepo.updateSettings { it.copy(swipeBackEnabled = true) }
                    harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Sms, ShellPaneLayoutMode.SinglePane)
                }
                waitForIdle()
                onNodeWithText("peer_alice").performClick()
                waitForIdle()
                performSlowRightSwipe(distanceDp = 240f)
                assertNull("短消息对话右滑应回到消息列表且不拉出侧栏", harness.hostViewModel.state.value.selectedSmsConversation)
                assertDrawerClosedCleanly()

                runOnIdle {
                    harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.FavoritesAndAttention, ShellPaneLayoutMode.SinglePane)
                }
                waitForIdle()
                performSlowRightSwipe(distanceDp = 240f)
                assertNull("我的子页右滑应回到我的菜单且不拉出侧栏", harness.hostViewModel.state.value.activeMineSubPage)
                assertDrawerClosedCleanly()

                runOnIdle {
                    harness.hostViewModel.openSettingsGroup(SettingsGroup.Appearance, openDetailInSinglePane = true)
                }
                waitForIdle()
                performSlowRightSwipe(distanceDp = 240f)
                assertFalse("设置子页右滑应回到设置分组且不拉出侧栏", harness.hostViewModel.state.value.isSettingsDetailOpen)
                assertDrawerClosedCleanly()
            }
        }

    @Test
    @Config(qualifiers = "w640dp-h1024dp-xhdpi")
    fun probe2b_640dpSidebarSinglePane_threadDetailSwipeRight_onlyReturnsNeverPullsSidebar() =
        withAnimatorDurationScale(1f) {
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS, swipeBackEnabled = true),
            ) { harness ->
                setContent { harness.RenderRoot() }
                waitForIdle()

                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

                performFastFlickRight(distanceDp = 150f)
                assertNull("640dp 帖子详情右滑应走 U29 返回列表", harness.hostViewModel.state.value.selectedThread)
                assertDrawerClosedCleanly()

                // 回到根页后再右滑才打开侧栏
                performFastFlickRight(distanceDp = 150f)
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            }
        }

    // ============================================================================================
    // 重点 3：反例矩阵（标签行、≥ 840dp、看图、编辑器、快速回复、登录浮层、竖斜拖、系统边缘手势区）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3a_counterExamples_tabsMode_overlays_verticalDiagonal_andSystemEdgeGestureZone() =
        withAnimatorDurationScale(1f) {
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS),
            ) { harness ->
                var hostView: View? = null
                setContent {
                    hostView = LocalView.current
                    harness.RenderRoot(includeImageViewer = true)
                }
                waitForIdle()

                // 1. 标签行模式：根列表右滑切版块（Buy & Sell fid=6 -> Discovery fid=2），不拉侧栏
                runOnIdle { harness.hostViewModel.selectForumSource(ForumListSource.Forum(6)) }
                waitForIdle()
                onRoot().performTouchInput {
                    swipeRight(startX = width * 0.25f, endX = width * 0.90f, durationMillis = 250L)
                }
                waitForIdle()
                assertEquals(ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)
                assertDrawerClosedCleanly()

                // 切到侧边栏模式继续测其余反例
                runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.SIDEBAR) }
                waitForIdle()

                // 2. 系统边缘手势区起滑不拉侧栏（endX 移出可点帖子行边界避免 Compose clickable 误触发点击）：
                // (a) 未注 inset 时默认排除最左 16dp
                onRoot().performTouchInput {
                    swipeRight(startX = 10.dp.toPx(), endX = width + 20f, durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()

                // (b) 注入系统 systemGestures left = 30dp，从 20dp 起滑不得拉出；从 45dp 起滑可拉出
                val gestureLeftPx = with(density) { 30.dp.roundToPx() }
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of(gestureLeftPx, 0, 0, 0))
                    .build()
                runOnUiThread { ViewCompat.dispatchApplyWindowInsets(requireNotNull(hostView), insets) }
                waitForIdle()
                onRoot().performTouchInput {
                    swipeRight(startX = 20.dp.toPx(), endX = width + 20f, durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()

                onRoot().performTouchInput {
                    swipeRight(startX = 45.dp.toPx(), endX = 45.dp.toPx() + 180.dp.toPx(), durationMillis = 250L)
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput { click(Offset(width * 0.85f, centerY)) }
                waitForIdle()
                assertDrawerClosedCleanly()

                // 3. 竖向拖动 & 斜向拖动（|dx| ≤ 2|dy|）：不拉出侧栏且列表正常滚动
                val firstItemBefore = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.top
                onRoot().performTouchInput {
                    swipeUp(startY = height * 0.70f, endY = height * 0.30f, durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                val firstItemAfterVert = onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
                assertTrue("竖向拖动应正常滚动列表", firstItemAfterVert == null || firstItemAfterVert < firstItemBefore - 20f)

                val item4Before = onAllNodesWithText("测试帖子标题 1004").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
                onRoot().performTouchInput {
                    val start = Offset(width * 0.25f, height * 0.65f)
                    val end = Offset(start.x + 160.dp.toPx(), start.y - 100.dp.toPx()) // |dx| = 1.6|dy| <= 2|dy|
                    swipe(start, end, durationMillis = 280L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                if (item4Before != null) {
                    val item4After = onAllNodesWithText("测试帖子标题 1004").fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
                    assertTrue("斜向拖动应正常滚动列表", item4After == null || item4After < item4Before - 10f)
                }

                // 边界 |dx| == 2|dy|（精确 2:1 步进 320px / -160px）与近似斜向 |dx| = 1.9|dy| 均不得触发侧栏
                onRoot().performTouchInput {
                    val start = Offset(256f, 1024f)
                    down(start)
                    repeat(16) { moveBy(Offset(20f, -10f), delayMillis = 16L) }
                    up()
                }
                waitForIdle()
                assertDrawerClosedCleanly("精确 2:1 斜向（|dx| == 2|dy|）不得触发侧栏")

                onRoot().performTouchInput {
                    val start = Offset(width * 0.25f, height * 0.65f)
                    swipe(start, Offset(start.x + 190.dp.toPx(), start.y - 100.dp.toPx()), durationMillis = 280L)
                }
                waitForIdle()
                assertDrawerClosedCleanly("斜向 1.9:1 不得触发侧栏")

                // 4. 完整编辑器打开时无效（411dp 单栏下为 FullScreen，导航按钮语义为「返回」）
                onNodeWithContentDescription("发新帖").performClick()
                waitForIdle()
                onNodeWithText("发新帖").assertIsDisplayed()
                performSlowRightSwipe(distanceDp = 240f)
                assertDrawerClosedCleanly()
                onNodeWithContentDescription("返回").performClick()
                waitForIdle()
                // 若有草稿确认或直接关闭
                if (onAllNodesWithText("舍弃").fetchSemanticsNodes().isNotEmpty()) {
                    onNodeWithText("舍弃").performClick()
                    waitForIdle()
                }

                // 5. 登录浮层打开时无效
                runOnIdle { harness.hostViewModel.openLoginOverlay(LoginOverlayMode.Login) }
                waitForIdle()
                onNodeWithText("登录 HiPDA").assertIsDisplayed()
                performSlowRightSwipe(distanceDp = 240f)
                assertDrawerClosedCleanly()
                runOnIdle { harness.hostViewModel.dismissLoginOverlay() }
                waitForIdle()

                // 6. 看图打开时无效（回到顶部打开含图帖子，进入第 2 张图再右滑切回第 1 张，再右滑也不拉侧栏）
                onNodeWithTag(HiShellTestTags.SidebarList).let { /* root scroll back by reselect */ }
                runOnIdle { harness.hostViewModel.openThread(ThreadNavArgs("1001", "测试帖子标题 1001", 2)) }
                waitForIdle()
                onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image))[1]
                    .performScrollTo()
                    .performClick()
                waitForIdle()
                onNodeWithText("2 / 2").assertIsDisplayed()
                performSlowRightSwipe(distanceDp = 240f)
                onNodeWithText("1 / 2").assertIsDisplayed()
                assertDrawerClosedCleanly()
                performSlowRightSwipe(distanceDp = 240f)
                assertDrawerClosedCleanly()
            }
        }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun probe3b_counterExamples_840plusExpandedAndCollapsed_and_749QuickReplyAndFullEditorAndLoginAndImageViewer() =
        withAnimatorDurationScale(1f) {
            var windowSize by mutableStateOf(DpSize(933.dp, 696.dp))
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            ) { harness ->
                setContent {
                    VerifyResizableWindowHost(windowSize) {
                        harness.RenderRoot(includeImageViewer = true)
                    }
                }
                waitForIdle()

                // 1. ≥ 840dp 常驻展开与主动收起态均不拉出 240dp 浮层
                performSlowRightSwipe(distanceDp = 240f, startXFraction = 0.25f)
                assertDrawerClosedCleanly()
                onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
                waitForIdle()
                performSlowRightSwipe(distanceDp = 240f, startXFraction = 0.25f)
                assertDrawerClosedCleanly()

                // 2. 切到 749×559dp（680–839dp 图标轨三栏），测试快速回复 / 跳页条 / 编辑器 / 登录 / 看图打开时均无效
                windowSize = DpSize(749.dp, 559.dp)
                waitForIdle()

                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()

                // 打开快速回复（右栏底），在中栏跨出列宽右滑不得拉出侧栏（endX > 338dp 避开行点击）
                onNodeWithText("回复").performClick()
                waitForIdle()
                onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
                onHostTouchTarget().performTouchInput {
                    swipe(Offset(width * 0.15f, height * 0.45f), Offset(width * 0.55f, height * 0.45f), durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                onNodeWithContentDescription("收起回复面板").performClick()
                waitForIdle()

                // 打开内联跳页条，右滑不得拉出侧栏
                onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
                waitForIdle()
                onNodeWithText("最新回复").assertIsDisplayed()
                onHostTouchTarget().performTouchInput {
                    swipe(Offset(width * 0.15f, height * 0.45f), Offset(width * 0.55f, height * 0.45f), durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                onNodeWithContentDescription("关闭").performClick()
                waitForIdle()

                // 完整编辑器居中模态打开时右滑无效（滑在模态卡片内部避免点到外侧暗罩关闭）
                onNodeWithContentDescription("发新帖").performClick()
                waitForIdle()
                onNodeWithText("发新帖").assertIsDisplayed()
                onHostTouchTarget().performTouchInput {
                    swipe(Offset(width * 0.20f, height * 0.50f), Offset(width * 0.65f, height * 0.50f), durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                onNodeWithContentDescription("关闭").performClick()
                waitForIdle()

                // 登录浮层打开时右滑无效
                runOnIdle { harness.hostViewModel.openLoginOverlay(LoginOverlayMode.Login) }
                waitForIdle()
                onNodeWithText("登录 HiPDA").assertIsDisplayed()
                onHostTouchTarget().performTouchInput {
                    swipe(Offset(width * 0.25f, height * 0.50f), Offset(width * 0.65f, height * 0.50f), durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                runOnIdle { harness.hostViewModel.dismissLoginOverlay() }
                waitForIdle()

                // 看图全屏打开时右滑无效
                onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image))[1]
                    .performScrollTo()
                    .performClick()
                waitForIdle()
                onNodeWithText("2 / 2").assertIsDisplayed()
                onHostTouchTarget().performTouchInput {
                    swipe(Offset(width * 0.20f, height * 0.50f), Offset(width * 0.65f, height * 0.50f), durationMillis = 250L)
                }
                waitForIdle()
                assertDrawerClosedCleanly()
            }
        }

    // ============================================================================================
    // 重点 4：跟手中途旋转或宽度跨到 ≥ 840dp 不崩、无残留暗罩与焦点锁定；减少动效时不跟手但能打开
    // ============================================================================================

    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe4a_midDragExpandTo840Plus_and_midDragRotation_noCrashNoScrimNoFocusLock() =
        withAnimatorDurationScale(1f) {
            var windowSize by mutableStateOf(DpSize(749.dp, 559.dp))
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            ) { harness ->
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    VerifyResizableWindowHost(windowSize) {
                        harness.RenderRoot()
                    }
                }
                waitForIdle()

                // 场景 A：749×559dp 跟手拖出约 45%（手未松，浮层与暗罩已挂载，从 15% 起滑避开分隔线）
                onHostTouchTarget().performTouchInput {
                    down(Offset(width * 0.15f, height * 0.50f))
                    moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 40L)
                    moveBy(Offset(108.dp.toPx() - touchSlop - 2f, 0f), delayMillis = 50L)
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).assertIsDisplayed()
                // 底层在此刻仅处于 scrubbing（modalDrawerVisible 仍为 false）或若已提交则锁定；扩宽到 ≥ 840dp 后必须全面解除

                // 中途不松手跨过 840dp 断点（933×696dp）
                windowSize = DpSize(933.dp, 696.dp)
                waitForIdle()
                onHostTouchTarget().performTouchInput { up() }
                waitForIdle()

                assertDrawerClosedCleanly()
                onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
                // 验证无焦点锁定、无 hideFromAccessibility 残留：底层列表项可见且可点开帖子
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed().performClick()
                waitForIdle()
                assertEquals("扩宽到 ≥ 840dp 后底层必须可交互可聚焦", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
                runOnIdle { harness.hostViewModel.closeThread() }
                waitForIdle()

                // 缩回 749×559dp 不得复活任何残留浮层/暗罩
                windowSize = DpSize(749.dp, 559.dp)
                waitForIdle()
                assertDrawerClosedCleanly()

                // 场景 B：已完全展开浮层（焦点已锁在 SidebarModalDrawer 上），此时直接跨到 933×696dp
                performSlowRightSwipe(distanceDp = 150f, startXFraction = 0.15f)
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().assertIsFocused()
                windowSize = DpSize(933.dp, 696.dp)
                waitForIdle()
                assertDrawerClosedCleanly()
                // 跨回 749dp 也应保持关闭且底层可直接点击打开帖子
                windowSize = DpSize(749.dp, 559.dp)
                waitForIdle()
                assertDrawerClosedCleanly()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed().performClick()
                waitForIdle()
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
                runOnIdle { harness.hostViewModel.closeThread() }
                waitForIdle()

                // 场景 C：411×891dp（侧边栏模式）跟手拖到 40% 中途旋转至 891×411dp（CompactSinglePane）
                windowSize = DpSize(411.dp, 891.dp)
                waitForIdle()
                onHostTouchTarget().performTouchInput {
                    down(Offset(width * 0.25f, height * 0.50f))
                    moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 40L)
                    moveBy(Offset(96.dp.toPx() - touchSlop - 2f, 0f), delayMillis = 50L)
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

                // 中途旋转为矮屏 891×411dp，慢松低于 50% -> 平滑收回，无残留暗罩与焦点锁定
                windowSize = DpSize(891.dp, 411.dp)
                waitForIdle()
                onHostTouchTarget().performTouchInput {
                    moveBy(Offset.Zero, delayMillis = 300L)
                    up()
                }
                waitForIdle()
                assertDrawerClosedCleanly()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed().performClick()
                waitForIdle()
                assertEquals("旋转后底层可交互", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
                runOnIdle { harness.hostViewModel.closeThread() }
                waitForIdle()

                // 场景 D：749×559dp（标签行模式）跟手拖到 40% 中途缩窄/旋转至 559×749dp（标签行模式单栏不允许侧栏浮层）
                runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.TABS) }
                windowSize = DpSize(749.dp, 559.dp)
                waitForIdle()
                onHostTouchTarget().performTouchInput {
                    down(Offset(width * 0.15f, height * 0.50f))
                    moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 40L)
                    moveBy(Offset(100.dp.toPx() - touchSlop - 2f, 0f), delayMillis = 50L)
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                windowSize = DpSize(559.dp, 749.dp)
                waitForIdle()
                onHostTouchTarget().performTouchInput { up() }
                waitForIdle()
                assertDrawerClosedCleanly()
                onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed().performClick()
                waitForIdle()
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
            }
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4b_reducedMotion_doesNotTrackFingerMidDrag_butOpensOnReleaseOverHalfOrFlick() =
        withAnimatorDurationScale(0f) {
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            ) { harness ->
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    harness.RenderRoot()
                }
                waitForIdle()

                // 1. 拖动到 60%（144dp）且手未松：减少动效时不得跟手挂载浮层
                onRoot().performTouchInput {
                    down(Offset(width * 0.20f, height * 0.50f))
                    moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 40L)
                    moveBy(Offset(144.dp.toPx() - touchSlop - 2f, 0f), delayMillis = 200L)
                }
                waitForIdle()
                assertEquals(
                    "减少动效时拖动过程中不得跟手挂载 SidebarModalDrawer",
                    0,
                    onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().size,
                )

                // 松手后直接打开到位
                onRoot().performTouchInput {
                    moveBy(Offset.Zero, delayMillis = 250L)
                    up()
                }
                waitForIdle()
                val openedBounds = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertEquals(0f, openedBounds.left, 1f)
                assertEquals(with(density) { SHELL_SIDEBAR_MODAL_WIDTH_DP.dp.toPx() }, openedBounds.right, 1f)

                // 点暗罩关闭
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput { click(Offset(width * 0.85f, centerY)) }
                waitForIdle()
                assertDrawerClosedCleanly()

                // 2. 拖动 30% 慢松：不跟手也不打开
                performSlowRightSwipe(distanceDp = 72f)
                assertDrawerClosedCleanly()

                // 3. 快速短甩：直接打开
                performFastFlickRight(distanceDp = 80f)
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            }
        }

    // ============================================================================================
    // 重点 5：同屏玻璃区域 ≤ 3（含窄屏、680–839dp 满编三栏 + 浮层拖动与展开、铰链双栏）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe5_glassBudgetDuringSwipeOpenAndFullOpen_alwaysAtMost3Markers() =
        withAnimatorDurationScale(1f) {
            var windowSize by mutableStateOf(DpSize(411.dp, 891.dp))
            withRealChainHarness(
                initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            ) { harness ->
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    VerifyResizableWindowHost(windowSize) {
                        harness.RenderRoot(glassEnvironment = GlassEnvironmentState.RefractionAndBlur)
                    }
                }
                waitForIdle()

                // 1. 窄屏 411dp 静止 / 拖半程 / 全展开 / 收回全程 ≤ 3
                assertGlassBudgetClean()
                onHostTouchTarget().performTouchInput {
                    down(Offset(width * 0.25f, height * 0.50f))
                    moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 40L)
                    moveBy(Offset(140.dp.toPx() - touchSlop - 2f, 0f), delayMillis = 120L)
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                assertGlassBudgetClean()
                onHostTouchTarget().performTouchInput { up() }
                waitForIdle()
                assertGlassBudgetClean()
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput { click(Offset(width * 0.85f, centerY)) }
                waitForIdle()

                // 2. 749×559dp 满编三栏（中顶栏 1 + 右详情顶栏 1 + 右底部工具条 1 = 3）：拖出侧栏与全展开期间仍严格 ≤ 3
                windowSize = DpSize(749.dp, 559.dp)
                waitForIdle()
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                assertEquals(3, onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true).fetchSemanticsNodes().size)
                assertGlassBudgetClean()

                mainClock.autoAdvance = false
                try {
                    onHostTouchTarget().performTouchInput {
                        down(Offset(width * 0.12f, height * 0.50f))
                        moveBy(Offset(touchSlop + 2f, 0f), delayMillis = 40L)
                        moveBy(Offset(144.dp.toPx() - touchSlop - 2f, 0f), delayMillis = 120L)
                    }
                    mainClock.advanceTimeByFrame()
                    onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                    assertGlassBudgetClean()
                    onHostTouchTarget().performTouchInput { up() }
                    repeat(10) {
                        mainClock.advanceTimeByFrame()
                        assertGlassBudgetClean()
                    }
                } finally {
                    mainClock.autoAdvance = true
                }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                assertGlassBudgetClean()
            }
        }

    // ---- 独立探针辅助方法 ----

    @Composable
    private fun VerifyResizableWindowHost(windowSize: DpSize, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        val base = LocalWindowInfo.current
        val fakeWindowInfo = object : WindowInfo {
            override val isWindowFocused: Boolean get() = base.isWindowFocused
            override val containerDpSize: DpSize get() = windowSize
            override val containerSize: IntSize
                get() = with(density) { IntSize(windowSize.width.toPx().roundToInt(), windowSize.height.toPx().roundToInt()) }
        }
        CompositionLocalProvider(LocalWindowInfo provides fakeWindowInfo) {
            Box(modifier = Modifier.size(windowSize).testTag("verify_window_host")) { content() }
        }
    }

    private fun ComposeUiTest.onHostTouchTarget() =
        if (onAllNodesWithTag("verify_window_host").fetchSemanticsNodes().isNotEmpty()) {
            onNodeWithTag("verify_window_host")
        } else {
            onRoot()
        }

    private fun ComposeUiTest.verifyRootPageSwipeLifecycle(
        rootName: String,
        dispatcherProvider: () -> OnBackPressedDispatcher?,
        assertRootVisible: () -> Unit,
        startXFraction: Float = 0.25f,
    ) {
        assertRootVisible()
        assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

        // 1. 30% 慢松收回无残留
        performSlowRightSwipe(distanceDp = 72f, startXFraction = startXFraction)
        assertDrawerClosedCleanly("$rootName 30% 慢松后不得残留浮层或暗罩")
        assertRootVisible()

        // 2. 60% 展开 -> 左滑收回
        performSlowRightSwipe(distanceDp = 144f, startXFraction = startXFraction)
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performTouchInput {
            swipeLeft(startX = width * 0.85f, endX = width * 0.15f, durationMillis = 200L)
        }
        waitForIdle()
        assertDrawerClosedCleanly("$rootName 左滑收回后不得残留")

        // 3. 快甩展开 -> 点暗罩收回
        performFastFlickRight(distanceDp = 80f, startXFraction = startXFraction)
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput {
            click(Offset(width * 0.85f, centerY))
        }
        waitForIdle()
        assertDrawerClosedCleanly("$rootName 点暗罩后不得残留")

        // 4. 展开 -> 返回键收回
        performSlowRightSwipe(distanceDp = 144f, startXFraction = startXFraction)
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        runOnIdle { requireNotNull(dispatcherProvider()).onBackPressed() }
        waitForIdle()
        assertDrawerClosedCleanly("$rootName 按返回键后不得残留")
        assertRootVisible()
    }

    private fun ComposeUiTest.performSlowRightSwipe(distanceDp: Float, startXFraction: Float = 0.25f) {
        onHostTouchTarget().performTouchInput {
            val startX = width * startXFraction
            val y = height * 0.50f
            val distPx = distanceDp.dp.toPx()
            down(Offset(startX, y))
            repeat(6) {
                moveBy(Offset(distPx / 6f, 0f), delayMillis = 120L)
            }
            moveBy(Offset.Zero, delayMillis = 250L)
            up()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.performFastFlickRight(distanceDp: Float, startXFraction: Float = 0.25f) {
        onHostTouchTarget().performTouchInput {
            val startX = width * startXFraction
            val y = height * 0.50f
            val distPx = distanceDp.dp.toPx()
            down(Offset(startX, y))
            repeat(4) {
                moveBy(Offset(distPx / 4f, 0f), delayMillis = 10L)
            }
            up()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.assertDrawerClosedCleanly(message: String = "侧栏浮层与暗罩必须完全卸载") {
        assertEquals(message, 0, onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().size)
        assertEquals(message, 0, onAllNodesWithTag(HiShellTestTags.SidebarModalScrim).fetchSemanticsNodes().size)
    }

    private fun ComposeUiTest.assertGlassBudgetClean() {
        assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        val audit = auditGlassModifiers(onRoot().fetchSemanticsNode().layoutInfo)
        assertTrue("独立 LayerBackdrop 采样源必须 ≤ 2，实际=${audit.layerBackdropCount}", audit.layerBackdropCount <= 2)
        assertEquals("严禁父子嵌套 LayerBackdrop", 0, audit.nestedLayerBackdropCount)
    }

    private fun ComposeUiTest.sampleRightAreaLuminance(): Float {
        val map = onRoot().captureToImage().toPixelMap()
        val sampleX = (map.width * 0.85f).toInt().coerceIn(0, map.width - 1)
        val sampleY = (map.height * 0.50f).toInt().coerceIn(0, map.height - 1)
        val c = map[sampleX, sampleY]
        return (c.red + c.green + c.blue) / 3f
    }

    @OptIn(DelicateCoilApi::class)
    private class RealChainHarness(initialSettings: AppSettings) {
        private val context = ApplicationProvider.getApplicationContext<Application>()
        private val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java).allowMainThreadQueries().build()
        val settingsRepo = RecordingSettingsRepository(initialSettings)
        val authRepo = OfflineAuthRepository()
        val smsUnread = MutableStateFlow(1)
        val notifyUnread = MutableStateFlow(2)
        private val gateway = net.jejer.hipda.data.network.access.SiteAccessGateway(
            okhttp3.OkHttpClient(),
            net.jejer.hipda.data.network.ChallengeDetector(),
            net.jejer.hipda.data.network.access.ChallengeSolver { net.jejer.hipda.data.network.access.SolveResult.Cancelled },
        )
        private val threadListRepo = OfflineThreadListRepository()
        private val searchRepo = object : SearchRepository {
            override val searchHistory: Flow<List<String>> = MutableStateFlow(listOf("搜索记录关键词1", "搜索记录关键词2"))
            override suspend fun search(
                query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean,
            ): SearchResult = getNewPosts(page, searchId, priority)
            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority): SearchResult {
                val items = (1..8).map { idx ->
                    val tid = (9000 + idx).toString()
                    SearchItem(tid, null, "今日新帖测试标题 $tid", null, "新帖作者$idx", idx.toString(), null, "刚刚", "Discovery")
                }
                return SearchResult.Success(page, false, SearchPage("sid-1", 1, items, offlinePageMeta()))
            }
            override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
            override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
            override suspend fun recordSearchHistory(query: String): List<String> = emptyList()
            override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
            override suspend fun restoreSearchHistory(query: String, index: Int): List<String> = emptyList()
            override suspend fun clearSearchHistory() = Unit
            override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
        }
        private val threadDetailRepo = object : ThreadDetailRepository {
            override suspend fun loadPage(
                tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority,
            ): ThreadDetailLoadResult {
                val floors = listOf(
                    PostFloor(
                        postId = "${tid}_1", floor = 1, page = page, uid = "1", author = "楼主", avatarUrl = null,
                        timePost = "2026-12-01 10:00", isWarned = false, postStatus = null, signature = null, poll = null,
                        blocks = listOf(
                            ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 1 楼正文内容"))),
                            ContentBlock.Image("https://example.com/a.jpg", "https://example.com/a.jpg", 1024L),
                            ContentBlock.Image("https://example.com/b.jpg", "https://example.com/b.jpg", 1024L),
                        ),
                    ),
                    PostFloor(
                        postId = "${tid}_2", floor = 2, page = page, uid = "2", author = "楼友2", avatarUrl = null,
                        timePost = "2026-12-01 10:05", isWarned = false, postStatus = null, signature = null, poll = null,
                        blocks = listOf(ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 2 楼正文内容")))),
                    ),
                )
                return ThreadDetailLoadResult.Success(
                    page = ThreadDetailPage(tid, 2, "测试帖子标题 $tid", page, 2, floors, 2, offlinePageMeta(), true),
                    filter = filter,
                    forumName = forumName,
                    threadAuthorId = "1",
                )
            }
            override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
                loadPage(tid, 2, ThreadDetailFilter.All, recordHistory, forumName, priority)
            override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
                loadPage(tid ?: "1001", 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
            override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
            override suspend fun saveReadingPosition(tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?) = Unit
            override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
                floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, false) } }
            override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)
            override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors.map { ThreadDetailFloorItem(it, false) }
            override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors
            override suspend fun submitPollVote(fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority): PollVoteResult =
                throw UnsupportedOperationException()
        }
        val hostViewModel = NextAppHostViewModel(settingsRepo)
        private val forumViewModel = ForumViewModel(threadListRepo, searchRepo, settingsRepo, authRepo, gateway)
        private val fullEditorVm = FullEditorViewModel(FakePostRepository(), FakeImageUploadRepository(), authRepo, settingsRepo)
        private val loginRenderer = LoginOverlayRendererImpl(authRepo, gateway)
        private val smsRepo = FakeSmsRepository(
            initialConversations = (1..10).map { idx ->
                SmsConversationItem(
                    uid = "${2000 + idx}",
                    author = if (idx == 1) "peer_alice" else "peer_user_$idx",
                    avatarUrl = null,
                    time = "2026-12-01 10:${idx.toString().padStart(2, '0')}",
                    summary = "短消息摘要 $idx",
                    isNew = idx == 1,
                )
            },
            initialMessages = listOf(
                SmsMessageItem("2001", "peer_alice", null, "10:01", "你好，测试消息", isNew = false, isMine = false),
            ),
        )
        private val notifyRepo = FakeNotifyRepository(
            initialEntries = listOf(
                NotifyEntry("n1", NotifyItem(NotifyKind.REPLY, "回复提醒测试标题", "回复了您", "bob", "3001", null, "1001", "11", "2026-12-01 10:00", true), isRead = false),
            ),
            initialSmsUnread = 1,
        )
        private val messagesRenderer = MessagesPaneRendererImpl(smsRepo, notifyRepo, authRepo, gateway)
        private val searchMineRenderer = SearchMinePaneRendererImpl(
            searchRepository = searchRepo,
            favoriteRepository = EmptyFavRepo,
            browseHistoryDao = db.browseHistoryDao(),
            authRepository = authRepo,
            settingsRepository = settingsRepo,
            siteAccessGateway = gateway,
        )
        private val settingsRenderer = SettingsProfilePaneRendererImpl(
            appContext = context,
            settingsRepository = settingsRepo,
            notificationScheduler = NoOpNotificationScheduler,
            imageLoader = OfflineTestImageLoader,
            authRepository = authRepo,
            blacklistRepository = EmptyBlacklistRepo,
            userRepository = StubUserRepo,
            updateController = NoOpUpdateController,
        )
        private val imageViewerRenderer = ImageViewerRendererImpl(
            originalDownloader = object : OriginalImageDownloader {
                override fun download(url: String) = emptyFlow<OriginalDownloadState>()
            },
            mediaActions = object : ImageViewerMediaActions {
                override suspend fun saveImage(url: String, cachedFile: File?) = false
                override suspend fun shareImage(url: String, cachedFile: File?) = false
            },
        )
        private val offlineColorLoader: ImageLoader = object : ImageLoader {
            override val defaults: ImageRequest.Defaults = ImageRequest.Defaults.DEFAULT
            override val components: ComponentRegistry = ComponentRegistry()
            override val memoryCache: MemoryCache? = null
            override val diskCache: DiskCache? = null
            private fun ok(request: ImageRequest): ImageResult =
                SuccessResult(ColorImage(Color.LTGRAY, width = 200, height = 120), request, DataSource.MEMORY)
            override fun enqueue(request: ImageRequest): Disposable {
                val deferred = CompletableDeferred(ok(request))
                return object : Disposable {
                    override val job: Deferred<ImageResult> = deferred
                    override val isDisposed: Boolean get() = deferred.isCancelled
                    override fun dispose() { deferred.cancel() }
                }
            }
            override suspend fun execute(request: ImageRequest): ImageResult = ok(request)
            override fun shutdown() = Unit
            override fun newBuilder(): ImageLoader.Builder = throw UnsupportedOperationException()
        }

        private val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(threadDetailRepo, gateway) as T
                modelClass.isAssignableFrom(QuickReplyViewModel::class.java) -> QuickReplyViewModel(FakePostRepository(), authRepo) as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }
        private val parentOwner = object : androidx.lifecycle.ViewModelStoreOwner, androidx.lifecycle.HasDefaultViewModelProviderFactory {
            override val viewModelStore = androidx.lifecycle.ViewModelStore()
            override val defaultViewModelProviderFactory = vmFactory
        }

        init {
            SingletonImageLoader.setUnsafe(OfflineTestImageLoader)
            shadowOf(context).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        @Composable
        fun RenderRoot(
            glassEnvironment: GlassEnvironmentState = GlassEnvironmentState.RefractionAndBlur,
            includeImageViewer: Boolean = false,
        ) {
            val loader = if (includeImageViewer) offlineColorLoader else OfflineTestImageLoader
            ProvideGlassEnvironment(state = glassEnvironment) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                    NextAppRoot(
                        settingsFlow = settingsRepo.settings,
                        currentAccountFlow = authRepo.currentAccount,
                        smsUnreadCountFlow = smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                        imageLoader = loader,
                        loginOverlayRenderer = loginRenderer,
                        messagesPaneRenderer = messagesRenderer,
                        searchMinePaneRenderer = searchMineRenderer,
                        settingsProfilePaneRenderer = settingsRenderer,
                        imageViewerRenderer = if (includeImageViewer) imageViewerRenderer else null,
                        hostViewModel = hostViewModel,
                        forumViewModel = forumViewModel,
                        fullEditorViewModel = fullEditorVm,
                    )
                }
            }
        }

        fun close() {
            db.close()
        }
    }

    private fun withRealChainHarness(
        initialSettings: AppSettings,
        block: (RealChainHarness) -> Unit,
    ) {
        val harness = RealChainHarness(initialSettings)
        try {
            block(harness)
        } finally {
            harness.close()
        }
    }

    private object EmptyFavRepo : FavoriteRepository {
        override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override fun isFavorite(tid: String) = false
        override fun isAttention(tid: String) = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult =
            FavoriteListResult.Success(kind, page, FavoritesListPage(1, emptyList(), offlinePageMeta()))
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult = error("unused")
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
    }

    private object EmptyBlacklistRepo : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String) = false
        override suspend fun syncBlacklist(priority: AccessPriority) = BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) = BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) = BlacklistMutationResult.Success(username, emptySet())
    }

    private object StubUserRepo : UserRepository {
        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult = error("unused")
        override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult = error("unused")
    }

    private object NoOpNotificationScheduler : NotificationScheduler {
        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
        override suspend fun syncFromSettings() = Unit
        override fun schedule() = Unit
        override fun cancel() = Unit
    }

    private object NoOpUpdateController : UpdateController {
        override val state: StateFlow<UpdateState> = MutableStateFlow(UpdateState.Idle)
        override fun autoCheckOnLaunch() = Unit
        override fun checkNow() = Unit
        override fun startUpdate() = Unit
        override fun onInstallPermissionResult() = Unit
        override fun onConfirmIntentLaunched() = Unit
        override fun onConfirmIntentLaunchFailed() = Unit
        override fun cancel() = Unit
        override fun ignoreCurrent() = Unit
        override fun dismiss() = Unit
    }
}
