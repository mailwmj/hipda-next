package net.jejer.hipda.feature.forum

import android.app.Application
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runEmptyComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.WindowLayoutInfo
import java.io.File
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.ForumHttpClient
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
import net.jejer.hipda.data.settings.DataStoreSettingsRepository
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.threadlist.DefaultThreadListRepository
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.app.MultiPaneResizableWindowHost
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.OfflineAuthRepository
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.OfflineThreadDetailRepository
import net.jejer.hipda.feature.app.OfflineThreadListRepository
import net.jejer.hipda.feature.app.verticalHingeLayoutInfo
import net.jejer.hipda.feature.app.withWindowLayoutFlow
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.SearchMinePaneRenderer
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.mine.MineMenuScreen
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.user.UserProfile
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.ForumMetadataRegistry
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.calculateShellPaneLayout
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * V-U22 独立探针测试套件：全部挂接真实 `NextAppRoot` 链路、全离线运行（MockWebServer / 替身）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ForumSidebarSwitchProbeTest {

    // =========================================================================
    // 探针 1：逐帧（打开浮层 -> 选另一版块 -> 关闭与切换期间顶栏不跳、无空条；收起态同测）
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1a_expandedTopBar_openDrawerSelectForum_frameByFrameNoJumpAndNoBlankStrip() =
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(
                    followedForums = listOf(2, 6, 7),
                    forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                ),
            )
            setContent { harness.RenderRoot() }
            waitForIdle()

            // 基线测量：展开态顶栏按钮坐标及第一条帖子顶边
            val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
            val menuExpandedBounds = onNodeWithContentDescription("展开侧栏").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val newThreadUnmergedTop = onNodeWithContentDescription("发新帖", useUnmergedTree = true)
                .fetchSemanticsNode().positionInRoot.y
            val menuUnmergedTop = onNodeWithContentDescription("展开侧栏", useUnmergedTree = true)
                .fetchSemanticsNode().positionInRoot.y
            val baselineRowTop = onNodeWithText("测试帖子标题 1001").assertIsDisplayed().fetchSemanticsNode().positionInRoot.y
            assertTrue("菜单按钮触控区必须 ≥ 48×48dp", menuExpandedBounds.width >= titleRowHeightPx - 1f && menuExpandedBounds.height >= titleRowHeightPx - 1f)
            assertEquals("侧栏模式不得显示吸顶版块标签行", 0, onAllNodes(forumTabMatcher()).fetchSemanticsNodes().size)

            // 打开浮层
            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

            var sawForumBFrames = 0
            mainClock.autoAdvance = false
            try {
                onNode(
                    hasText("Buy & Sell") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer)),
                ).performClick()

                repeat(60) { frame ->
                    mainClock.advanceTimeByFrame()
                    val newThreadNow = onNodeWithContentDescription("发新帖", useUnmergedTree = true)
                        .fetchSemanticsNode().positionInRoot.y
                    val menuNow = onNodeWithContentDescription("展开侧栏", useUnmergedTree = true)
                        .fetchSemanticsNode().positionInRoot.y
                    assertEquals(
                        "探针 1a 第 $frame 帧：展开态顶栏纵向位置不得跳变（发新帖 y=$newThreadNow vs $newThreadUnmergedTop）",
                        newThreadUnmergedTop,
                        newThreadNow,
                        1.5f,
                    )
                    assertEquals(
                        "探针 1a 第 $frame 帧：展开态菜单按钮纵向位置不得跳变（y=$menuNow vs $menuUnmergedTop）",
                        menuUnmergedTop,
                        menuNow,
                        1.5f,
                    )
                    onAllNodesWithText("测试帖子标题 6001").fetchSemanticsNodes().firstOrNull()?.let { firstB ->
                        sawForumBFrames += 1
                        assertEquals(
                            "探针 1a 第 $frame 帧：版块 B 首条帖子顶边不得露空条",
                            baselineRowTop,
                            firstB.positionInRoot.y,
                            2f,
                        )
                    }
                }
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()

            assertTrue("应捕获到版块 B 入场帧（实际=$sawForumBFrames）", sawForumBFrames > 0)
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
            onNodeWithText("Buy & Sell").assertIsDisplayed()
            assertEquals("切换后首条帖子仍紧贴展开顶栏", baselineRowTop, onNodeWithText("测试帖子标题 6001").fetchSemanticsNode().boundsInRoot.top, 2f)
            assertEquals(0, onAllNodes(forumTabMatcher()).fetchSemanticsNodes().size)
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1b_collapsedTopBar_selectForumFromDrawer_frameByFrameStaysCollapsedAndNoBlankStrip() =
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(
                    followedForums = listOf(2, 6, 7),
                    forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                ),
            )
            var touchSlop = 0f
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            waitForIdle()

            val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
            val baselineRowTop = onNodeWithText("测试帖子标题 1001").assertIsDisplayed().fetchSemanticsNode().positionInRoot.y
            val expectedCollapsedFirstRowTop = baselineRowTop - titleRowHeightPx

            // 真实手势上滑使顶栏收起超过 50%，松手前/动画完成前点开菜单按钮，让顶栏在浮层打开后彻底收起至 100%
            mainClock.autoAdvance = false
            try {
                onNode(verticalScrollMatcher()).performTouchInput {
                    down(Offset(width * 0.5f, height * 0.7f))
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -titleRowHeightPx * 0.72f), delayMillis = 80L)
                    advanceEventTime(200L)
                    moveBy(Offset.Zero)
                    up()
                }
                mainClock.advanceTimeByFrame()
                // 此时 collapseFraction ~0.72 (< 0.99)，菜单钮仍可见可点；点击打开浮层并推进动画让顶栏完成收起至 1.0
                onNodeWithContentDescription("展开侧栏").performClick()
                repeat(40) { mainClock.advanceTimeByFrame() }
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()

            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            assertEquals(
                "前置条件：浮层打开期间顶栏应已完成彻底收起（上行按钮隐藏出无障碍树）",
                0,
                onAllNodesWithContentDescription("发新帖").fetchSemanticsNodes().size,
            )

            // 选中时顶栏已收起：逐帧点击版块 B 并校验顶栏保持收起、无 48dp 空条
            var sawCollapsedBFrames = 0
            mainClock.autoAdvance = false
            try {
                onNode(
                    hasText("Buy & Sell") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer)),
                ).performClick()

                repeat(60) { frame ->
                    mainClock.advanceTimeByFrame()
                    assertEquals(
                        "探针 1b 第 $frame 帧：收起态顶栏在浮层关闭与切版块期间绝不得回跳展开",
                        0,
                        onAllNodesWithContentDescription("发新帖").fetchSemanticsNodes().size,
                    )
                    onAllNodesWithText("测试帖子标题 6001").fetchSemanticsNodes().firstOrNull()?.let { firstB ->
                        sawCollapsedBFrames += 1
                        assertEquals(
                            "探针 1b 第 $frame 帧：收起态切入版块 B 首条帖子顶边不得露 48dp 空条（actual=${firstB.positionInRoot.y}, expected=$expectedCollapsedFirstRowTop）",
                            expectedCollapsedFirstRowTop,
                            firstB.positionInRoot.y,
                            2f,
                        )
                    }
                }
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()

            assertTrue("应捕获到收起态切入版块 B 的帧（实际=$sawCollapsedBFrames）", sawCollapsedBFrames > 0)
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
            assertEquals(
                "结束后版块 B 首条帖子仍紧贴收起后顶栏底边",
                expectedCollapsedFirstRowTop,
                onNodeWithText("测试帖子标题 6001").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top,
                2f,
            )
        }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1c_collapsedTopBar_dividerStaysVisibleAndHiddenButtonsBlockedFromFocusAndA11y() =
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(
                    followedForums = listOf(2, 6, 7),
                    forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                ),
            )
            var touchSlop = 0f
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            waitForIdle()

            val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
            // 下滑列表使顶栏彻底收起（collapseFraction == 1f, isScrolled == true）
            onNode(verticalScrollMatcher()).performTouchInput {
                down(Offset(width * 0.5f, height * 0.75f))
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -(titleRowHeightPx + 180f)), delayMillis = 120L)
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()

            // 1. 隐藏上行按钮必须从无障碍语义树隐藏
            assertEquals("收起态展开侧栏按钮不得暴露在无障碍树", 0, onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size)
            assertEquals("收起态发新帖按钮不得暴露在无障碍树", 0, onAllNodesWithContentDescription("发新帖").fetchSemanticsNodes().size)
            assertEquals("收起态更多按钮不得暴露在无障碍树", 0, onAllNodesWithContentDescription("更多").fetchSemanticsNodes().size)

            // 2. Tab 遍历不可落入被收起隐藏的上行区域；点击原菜单区域不误开侧栏浮层
            repeat(8) {
                onRoot().performKeyInput { pressKey(Key.Tab) }
                waitForIdle()
            }
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            onRoot().performTouchInput { click(Offset(24f, 24f)) }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

            // 3. 回到列表后单独验证无标签收起态 0.5dp 底线在真实像素上位于可见顶边（未被裁切到 < 0）
            if (harness.hostViewModel.state.value.selectedThread != null) {
                harness.hostViewModel.handleBack(net.jejer.hipda.ui.shell.ShellPaneLayoutMode.SinglePane)
                waitForIdle()
            }
            val bmp = onRoot().captureToImage().asAndroidBitmap()
            val xProbe = bmp.width - 120 // 右侧留白区，避开帖子标题文字
            val pTopLine = bmp.getPixel(xProbe, 0)
            val pBelow = bmp.getPixel(xProbe, 6)
            val dividerDelta = maxOf(
                abs(AndroidColor.red(pTopLine) - AndroidColor.red(pBelow)),
                abs(AndroidColor.green(pTopLine) - AndroidColor.green(pBelow)),
                abs(AndroidColor.blue(pTopLine) - AndroidColor.blue(pBelow)),
            )
            assertTrue("探针 1c：无标签收起态 0.5dp 底线必须仍可见于顶边（pixel delta=$dividerDelta）", dividerDelta >= 6)
        }

    // =========================================================================
    // 探针 2：形态切换（411×891 -> 933×696 -> 411×891、旋转、折叠/展开铰链双栏）
    // =========================================================================

    @Test
    @Config(qualifiers = "w933dp-h891dp-xhdpi")
    fun probe2a_drawerOpen_411x891_to_933x696_andBackTo_411x891_noResidualDrawerAndUnlocksFocusAndA11y() =
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(
                    followedForums = listOf(2, 6, 7),
                    forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                ),
            )
            val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
            var inputModeManager: InputModeManager? = null

            setContent {
                inputModeManager = LocalInputModeManager.current
                MultiPaneResizableWindowHost(windowSize.value) {
                    Box(Modifier.fillMaxSize()) {
                        harness.RenderRoot()
                    }
                }
            }
            waitForIdle()

            // 打开浮层：校验底层无障碍被锁定，且即便在 Keyboard 模式下连续按 Tab 焦点也不能逃逸到底层
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            assertEquals("浮层打开时底层列表文本应从无障碍树隐藏", 0, onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().size)
            runOnUiThread { inputModeManager?.requestInputMode(InputMode.Keyboard) }
            repeat(15) {
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performKeyInput { pressKey(Key.Tab) }
                waitForIdle()
            }
            assertEquals(0, onAllNodesWithContentDescription("发新帖").fetchSemanticsNodes().size)

            // 展开至 933×696（≥840dp 完整三栏）
            windowSize.value = DpSize(933.dp, 696.dp)
            waitForIdle()

            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.SidebarModalScrim).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
            onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
            runOnUiThread { inputModeManager?.requestInputMode(InputMode.Keyboard) }
            onNodeWithContentDescription("发新帖").performSemanticsAction(SemanticsActions.RequestFocus)
            waitForIdle()
            onNodeWithContentDescription("发新帖").assertIsFocused()

            // 折叠回 411×891：浮层不得残留，菜单与列表在无障碍树可见，且真实按键焦点/RequestFocus 不被锁死
            windowSize.value = DpSize(411.dp, 891.dp)
            waitForIdle()

            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.SidebarModalScrim).assertDoesNotExist()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
            runOnUiThread { inputModeManager?.requestInputMode(InputMode.Keyboard) }
            onNodeWithContentDescription("展开侧栏").performSemanticsAction(SemanticsActions.RequestFocus)
            waitForIdle()
            onNodeWithContentDescription("展开侧栏").assertIsFocused()
            onNodeWithContentDescription("展开侧栏").performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            onNodeWithContentDescription("发新帖").assertIsFocused()

            // 且底栏点击与帖子点击完全畅通
            onNodeWithText("测试帖子标题 1002").performClick()
            waitForIdle()
            assertEquals("1002", harness.hostViewModel.state.value.selectedThread?.tid)
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2b_drawerOpen_activityRotation_portraitTo933AndShort891x411AndBack() = runEmptyComposeUiTest {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(
                followedForums = listOf(2, 6, 7),
                forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
            ),
        )
        ProbeRotationActivity.activeHarness = harness
        ProbeRotationActivity.observedModes.clear()
        val controller = Robolectric.buildActivity(ProbeRotationActivity::class.java).setup()
        try {
            val act1 = controller.get()
            pumpFrames()
            assertEquals(ShellPaneLayoutMode.SinglePane, ProbeRotationActivity.observedModes.last())
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
            pumpFrames()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().size)

            // 1. 旋转到 933×696（完整三栏）
            RuntimeEnvironment.setQualifiers("w933dp-h696dp-land-xhdpi")
            val config933 = Configuration(act1.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 933
                screenHeightDp = 696
            }
            controller.configurationChange(config933)
            val act2 = controller.get()
            if (!act2.window.decorView.isAttachedToWindow) controller.visible()
            pumpFrames()
            assertNotSame(act1, act2)
            assertEquals(ShellPaneLayoutMode.ExpandedThreePane, ProbeRotationActivity.observedModes.last())
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
            onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
            onNodeWithContentDescription("发新帖").performSemanticsAction(SemanticsActions.RequestFocus)
            pumpFrames()
            onNodeWithContentDescription("发新帖").assertIsFocused()

            // 2. 旋转回 411×891（窄屏单栏）：浮层不得残留，列表可点可聚焦
            RuntimeEnvironment.setQualifiers("w411dp-h891dp-port-xhdpi")
            val config411 = Configuration(act2.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_PORTRAIT
                screenWidthDp = 411
                screenHeightDp = 891
            }
            controller.configurationChange(config411)
            val act3 = controller.get()
            if (!act3.window.decorView.isAttachedToWindow) controller.visible()
            pumpFrames()
            assertEquals(ShellPaneLayoutMode.SinglePane, ProbeRotationActivity.observedModes.last())
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
            onNodeWithContentDescription("展开侧栏").performSemanticsAction(SemanticsActions.RequestFocus)
            pumpFrames()
            onNodeWithContentDescription("展开侧栏").assertIsFocused()

            // 3. 在 411×891 重新打开浮层并旋转到 891×411 矮屏（< 480dp），不崩溃且可按 Escape 关闭并解锁无障碍与焦点
            onNodeWithContentDescription("展开侧栏").performClick()
            pumpFrames()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            RuntimeEnvironment.setQualifiers("w891dp-h411dp-land-xhdpi")
            val config891 = Configuration(act3.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 891
                screenHeightDp = 411
            }
            controller.configurationChange(config891)
            val act4 = controller.get()
            if (!act4.window.decorView.isAttachedToWindow) controller.visible()
            pumpFrames()
            assertEquals(ShellPaneLayoutMode.CompactSinglePane, ProbeRotationActivity.observedModes.last())
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performKeyInput { pressKey(Key.Escape) }
            pumpFrames()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
            onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
            onNodeWithContentDescription("展开侧栏").performSemanticsAction(SemanticsActions.RequestFocus)
            pumpFrames()
            onNodeWithContentDescription("展开侧栏").assertIsFocused()
        } finally {
            controller.destroy()
            ProbeRotationActivity.activeHarness = null
        }
    }

    @Test
    @Config(qualifiers = "w933dp-h891dp-xhdpi")
    fun probe2c_drawerOpen_foldAndUnfold_hingeTwoPane749x559_andCompactThreePane_andSinglePaneDetail() =
        withAnimatorDurationScale(1f) {
            val flatInfo = verticalHingeLayoutInfo(371f, 378f, 559f, density = 2f, isSeparating = false)
            val hingeInfo = verticalHingeLayoutInfo(371f, 378f, 559f, density = 2f, isSeparating = true)
            val layoutFlow = MutableStateFlow<WindowLayoutInfo>(flatInfo)

            withWindowLayoutFlow(layoutFlow) {
                val harness = MultiPaneTestHarness(
                    initialSettings = AppSettings(
                        followedForums = listOf(2, 6, 7),
                        forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                    ),
                )
                val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
                var inputModeManager: InputModeManager? = null
                setContent {
                    inputModeManager = LocalInputModeManager.current
                    MultiPaneResizableWindowHost(windowSize.value) { harness.RenderRoot() }
                }
                waitForIdle()

                // 1. 411×891 打开浮层 -> 展开至 749×559 铰链双栏 -> 浮层宽度 240dp 不跨铰链，关闭后紧凑胶囊可见且解锁焦点
                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

                layoutFlow.value = hingeInfo
                windowSize.value = DpSize(749.dp, 559.dp)
                waitForIdle()
                val drawerWidthDp = with(density) {
                    onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.width.toDp().value
                }
                assertEquals("铰链双栏浮层宽度应保持 240dp", 240f, drawerWidthDp, 1.5f)
                assertEquals("浮层打开态应锁定底层紧凑胶囊无障碍语义", 0, onAllNodes(hasTestTag(HiShellTestTags.CompactPill)).fetchSemanticsNodes().size)
                assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

                // 2. 铰链双栏浮层打开态 -> 展平到 749×559 紧凑三栏（浮层仍为模态覆盖并锁底层侧栏）-> 再展平到 933×696 完整三栏 -> 折回 749×559 铰链双栏
                layoutFlow.value = flatInfo
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                windowSize.value = DpSize(933.dp, 696.dp)
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed()

                layoutFlow.value = hingeInfo
                windowSize.value = DpSize(749.dp, 559.dp)
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
                runOnUiThread { inputModeManager?.requestInputMode(InputMode.Keyboard) }
                onNodeWithContentDescription("展开侧栏").performSemanticsAction(SemanticsActions.RequestFocus)
                waitForIdle()
                onNodeWithContentDescription("展开侧栏").assertIsFocused()

                // 3. 铰链双栏右栏已打开帖子时打开浮层 -> 合上折叠回 411×891（单栏二级页）-> 浮层自动关闭且退回列表不残留
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

                layoutFlow.value = flatInfo
                windowSize.value = DpSize(411.dp, 891.dp)
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).assertDoesNotExist()
                // 单栏详情页返回列表，浮层不得残留，底层无障碍与菜单按钮恢复
                onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
            }
        }

    // =========================================================================
    // 探针 3：返回键优先级 + 帖子详情（单栏）菜单按钮不可用
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3a_singlePane_drawerOpen_backClosesDrawerOnly_thenFollowsOriginalBackStack() =
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(
                    followedForums = listOf(2, 6, 7),
                    forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                ),
            )
            var backDispatcher: OnBackPressedDispatcher? = null
            setContent {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                harness.RenderRoot()
            }
            waitForIdle()

            // 通过浮层切到非默认版块 fid=6
            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            onNode(hasText("Buy & Sell") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer))).performClick()
            waitForIdle()
            assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)

            // 再次打开浮层后按系统返回：第 1 次仅关闭浮层，停留在 fid=6
            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

            runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals("第 1 次返回只关浮层，不得回退版块", ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
            onNodeWithText("测试帖子标题 6001").assertIsDisplayed()

            // 第 2 次返回：按原有返回栈回到默认版块 fid=2
            runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
            waitForIdle()
            assertEquals("第 2 次返回按原有返回栈回默认版块 fid=2", ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)
            onNodeWithText("测试帖子标题 1001").assertIsDisplayed()

            // 默认首页上返回不再被宿主截获
            assertFalse("默认版块首页再按返回应交还系统", requireNotNull(backDispatcher).hasEnabledCallbacks())
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3b_singlePane_threadDetailOpen_menuButtonUnavailableAndDrawerBlocked() =
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(
                    followedForums = listOf(2, 6, 7),
                    forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                ),
            )
            setContent { harness.RenderRoot() }
            waitForIdle()

            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()

            assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
            assertEquals("单栏帖子详情打开时菜单按钮不可用", 0, onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size)
            onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

            // 左缘右滑也不得打开任何抽屉
            onRoot().performTouchInput {
                down(Offset(4f, center.y))
                moveBy(Offset(260f, 0f), delayMillis = 80L)
                up()
            }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

            // 返回论坛列表后菜单按钮恢复可用
            onNodeWithContentDescription("返回").performClick()
            waitForIdle()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
        }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe3c_hingeTwoPane_threadAndPositionStackOpen_drawerOpen_backPriorityAndGlassBudget() =
        withAnimatorDurationScale(1f) {
            val hingeInfo = verticalHingeLayoutInfo(371f, 378f, 559f, density = 2f, isSeparating = true)
            withWindowLayoutFlow(flowOf(hingeInfo)) {
                val harness = MultiPaneTestHarness(
                    initialSettings = AppSettings(
                        followedForums = listOf(2, 6, 7),
                        forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                    ),
                )
                var backDispatcher: OnBackPressedDispatcher? = null
                setContent {
                    backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    harness.RenderRoot()
                }
                waitForIdle()

                // 打开帖子并建立 PositionStack（第 1 页 -> 跳末页第 3 页）
                onNodeWithText("测试帖子标题 1001").performClick()
                waitForIdle()
                onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
                waitForIdle()
                onNodeWithText("最新回复").performClick()
                waitForIdle()
                val detailVm = harness.createdDetailVms.single()
                assertEquals(3, detailVm.uiState.value.page)
                assertTrue(detailVm.uiState.value.canPopPositionStack)
                assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

                // 打开 240dp 模态浮层（铰链双栏左侧可用）
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

                // 返回 1：仅关浮层，PositionStack 与帖子完好无损
                runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                assertEquals(3, detailVm.uiState.value.page)
                assertTrue(detailVm.uiState.value.canPopPositionStack)
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

                // 返回 2：弹出 PositionStack 回到第 1 页
                runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
                waitForIdle()
                assertEquals(1, detailVm.uiState.value.page)
                assertFalse(detailVm.uiState.value.canPopPositionStack)
                assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

                // 返回 3：清空右栏回到占位
                runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
                waitForIdle()
                assertNull(harness.hostViewModel.state.value.selectedThread)
            }
        }

    // =========================================================================
    // 探针 4：请求上限（MockWebServer 14–15 条短页仅请求 1 批第 1 页；反复开关浮层 0 请求）
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4a_mockWebServer_drawerRepeatedOpenCloseZeroRequests_andSwitchTo14And15ItemShortPageOnlyRequestsPage1() =
        withAnimatorDurationScale(1f) {
            val context = ApplicationProvider.getApplicationContext<Application>()
            OkHttp.initialize(context)
            val database = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            val server = MockWebServer()
            val requestedTargets = CopyOnWriteArrayList<String>()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            var clientToClose: OkHttpClient? = null

            try {
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val target = request.target
                        requestedTargets += target
                        val fid = Regex("fid=(\\d+)").find(target)?.groupValues?.get(1)?.toIntOrNull() ?: 2
                        val page = Regex("page=(\\d+)").find(target)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                        val count = when {
                            fid == 6 && page == 1 -> 14
                            fid == 7 && page == 1 -> 15
                            else -> 30
                        }
                        val base = fid * 10000 + page * 100
                        val rows = (1..count).map { idx ->
                            syntheticRowHtml(fid = fid, tid = base + idx, title = "MWS短页_${fid}_p${page}_$idx")
                        }
                        return gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 3))
                    }
                }
                server.start()

                val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
                val settingsRepo = net.jejer.hipda.data.settings.FakeSettingsRepository(
                    AppSettings(
                        forumServer = serverUrl,
                        followedForums = listOf(2, 6, 7),
                        forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                    ),
                )
                val authRepo = OfflineAuthRepository()
                val client = HttpClientModule.provideOkHttpClient(
                    siteCookieStore = InMemorySiteCookieStore(clock = { 1_700_000_000_000L }),
                    userAgentProvider = UserAgentProvider { TEST_UA },
                    transportInterceptor = TransportInterceptor(delegateFactory = { null }, isMainThread = { false }),
                ).also { clientToClose = it }
                val gateway = SiteAccessGateway(
                    client = client,
                    detector = ChallengeDetector(),
                    solver = ChallengeSolver { SolveResult.Cancelled },
                    clock = { 1_700_000_000_000L },
                    gatewayScope = scope,
                    solveTimeout = 5.seconds,
                )
                val forumHttpClient = ForumHttpClient(gateway, settingsRepo, authRepo)
                val realRepo = DefaultThreadListRepository(
                    forumHttpClient = forumHttpClient,
                    authRepository = authRepo,
                    settingsRepository = settingsRepo,
                    blacklistRepository = StubBlacklistRepository(),
                    browseHistoryDao = database.browseHistoryDao(),
                )
                val loadMoreFids = CopyOnWriteArrayList<Int>()
                val countingRepo = object : ThreadListRepository by realRepo {
                    override suspend fun loadMore(
                        query: ThreadListQuery,
                        minVisibleItems: Int,
                        maxAutoBackfillPages: Int,
                        priority: AccessPriority,
                    ): ThreadListLoadResult {
                        loadMoreFids += query.fid
                        return realRepo.loadMore(query, minVisibleItems, maxAutoBackfillPages, priority)
                    }
                }
                val detailRepo = OfflineThreadDetailRepository()
                val hostVm = NextAppHostViewModel(settingsRepo, detailRepo)
                val searchRepo = OfflineSearchRepository()
                val forumVm = ForumViewModel(
                    countingRepo,
                    searchRepo,
                    settingsRepo,
                    authRepo,
                    gateway,
                    todayProvider = { LocalDate.of(2026, 11, 30) },
                )
                val vmFactory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                        modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                        modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                        modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                        else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
                    }
                }
                val owner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                    override val viewModelStore = ViewModelStore()
                    override val defaultViewModelProviderFactory = vmFactory
                }
                var backDispatcher: OnBackPressedDispatcher? = null
                var touchSlop = 0f

                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                            NextAppRoot(
                                settingsFlow = settingsRepo.settings,
                                currentAccountFlow = authRepo.currentAccount,
                                smsUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                                notifyUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                                imageLoader = OfflineTestImageLoader,
                                hostViewModel = hostVm,
                                forumViewModel = forumVm,
                            )
                        }
                    }
                }
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    onAllNodesWithText("MWS短页_2_p1_1").fetchSemanticsNodes().isNotEmpty()
                }
                waitForIdle()

                // 1. 反复开关浮层 4 次（点遮罩 / 系统返回 / Escape / 点收起侧栏），严格 0 请求
                val requestsBeforeToggle = requestedTargets.toList()
                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                // 411dp 下中心落于 240dp 抽屉内部，须点击右侧露出遮罩区（x=85%）
                onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput { click(Offset(width * 0.85f, height * 0.5f)) }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
                waitForIdle()

                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performKeyInput { pressKey(Key.Escape) }
                waitForIdle()

                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithContentDescription("收起侧栏").performClick()
                waitForIdle()

                assertEquals("反复开关侧栏浮层必须发出 0 次网络请求", requestsBeforeToggle, requestedTargets.toList())

                // 2. 展开态经浮层切换到 14 条短页版块（fid=6, hasMore=true）-> 仅请求 1 批第 1 页
                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNode(hasText("Buy & Sell") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer))).performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    onAllNodesWithText("MWS短页_6_p1_1").fetchSemanticsNodes().isNotEmpty()
                }
                repeat(12) {
                    mainClock.advanceTimeByFrame()
                    ShadowLooper.idleMainLooper()
                }
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    val s = forumVm.uiState.value
                    s.source == ForumListSource.Forum(6) && !s.isLoading && !s.isLoadingMore
                }
                waitForIdle()
                assertEquals(
                    "经浮层切到 14 条短页版块（fid=6）只允许请求 1 批第 1 页",
                    listOf("/forum/forumdisplay.php?fid=6&page=1"),
                    requestedTargets.filter { it.contains("fid=6") },
                )
                assertEquals("fid=6 不得触发 loadMore()", 0, loadMoreFids.count { it == 6 })

                // 3. 顶栏收起态经浮层切换到 15 条短页版块（fid=7, hasMore=true）-> 仅请求 1 批第 1 页
                val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
                mainClock.autoAdvance = false
                try {
                    onNode(verticalScrollMatcher()).performTouchInput {
                        down(Offset(width * 0.5f, height * 0.7f))
                        moveBy(Offset(0f, -touchSlop))
                        moveBy(Offset(0f, -titleRowHeightPx * 0.72f), delayMillis = 80L)
                        advanceEventTime(200L)
                        moveBy(Offset.Zero)
                        up()
                    }
                    mainClock.advanceTimeByFrame()
                    onNodeWithContentDescription("展开侧栏").performClick()
                    repeat(40) { mainClock.advanceTimeByFrame() }
                } finally {
                    mainClock.autoAdvance = true
                }
                waitForIdle()

                val geekTalksName = ForumMetadataRegistry.resolve(7).fullName
                onNode(hasText(geekTalksName) and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer))).performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    onAllNodesWithText("MWS短页_7_p1_1").fetchSemanticsNodes().isNotEmpty()
                }
                repeat(12) {
                    mainClock.advanceTimeByFrame()
                    ShadowLooper.idleMainLooper()
                }
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    val s = forumVm.uiState.value
                    s.source == ForumListSource.Forum(7) && !s.isLoading && !s.isLoadingMore
                }
                waitForIdle()
                assertEquals(
                    "收起态经浮层切到 15 条短页版块（fid=7）只允许请求 1 批第 1 页",
                    listOf("/forum/forumdisplay.php?fid=7&page=1"),
                    requestedTargets.filter { it.contains("fid=7") },
                )
                assertEquals("fid=7 初始对齐不得触发 loadMore()", 0, loadMoreFids.count { it == 7 })

                // 4. 手动上滑超过上行高度后第 2 页仍可正常续载（守卫未永久卡死）
                onNode(verticalScrollMatcher()).performTouchInput {
                    down(Offset(width * 0.5f, height * 0.75f))
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -(titleRowHeightPx + 180f)), delayMillis = 120L)
                    advanceEventTime(200L)
                    moveBy(Offset.Zero)
                    up()
                }
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    requestedTargets.any { it.contains("fid=7&page=2") } && !forumVm.uiState.value.isLoadingMore
                }
                assertEquals(
                    listOf("/forum/forumdisplay.php?fid=7&page=1", "/forum/forumdisplay.php?fid=7&page=2"),
                    requestedTargets.filter { it.contains("fid=7") },
                )
            } finally {
                scope.cancel()
                clientToClose?.let {
                    it.dispatcher.cancelAll()
                    it.dispatcher.executorService.shutdownNow()
                    it.connectionPool.evictAll()
                }
                server.close()
                database.close()
            }
        }

    // =========================================================================
    // 探针 5：运行期在设置里切换 标签行↔侧边栏 后回论坛，UI 与横滑随之启停
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5a_realSettingsUiToggle_withDataStore_updatesForumTabsMenuButtonAndSwipeImmediately() =
        withAnimatorDurationScale(1f) {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val dsFile = File(context.cacheDir, "probe_u22_settings_${System.nanoTime()}.preferences_pb")
            try {
                val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) { dsFile }
                val settingsRepo: SettingsRepository = DataStoreSettingsRepository(dataStore)
                val authRepo = OfflineAuthRepository()
                val threadListRepo = OfflineThreadListRepository()
                val searchRepo = OfflineSearchRepository()
                val detailRepo = OfflineThreadDetailRepository()
                val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
                val hostVm = NextAppHostViewModel(settingsRepo, detailRepo)
                val forumVm = ForumViewModel(threadListRepo, searchRepo, settingsRepo, authRepo, gateway)
                val settingsRenderer = SettingsProfilePaneRendererImpl(
                    appContext = context,
                    settingsRepository = settingsRepo,
                    notificationScheduler = NoOpNotificationScheduler,
                    imageLoader = OfflineTestImageLoader,
                    authRepository = authRepo,
                    blacklistRepository = StubBlacklistRepository(),
                    userRepository = StubUserRepository,
                )
                val mineRenderer = object : SearchMinePaneRenderer {
                    @Composable
                    override fun SearchContent(
                        showBack: Boolean,
                        onBack: (() -> Unit)?,
                        onOpenThread: (ThreadNavArgs) -> Unit,
                        onOpenForum: (fid: Int) -> Unit,
                        onOpenUserProfile: (uid: String, username: String) -> Unit,
                        onOpenLogin: () -> Unit,
                        contentPadding: PaddingValues,
                        listState: LazyListState,
                    ) = Unit

                    @Composable
                    override fun MineMenuContent(
                        account: SavedAccount?,
                        onAccountClick: () -> Unit,
                        onSelectSubEntry: (ShellSidebarEntry) -> Unit,
                        contentPadding: PaddingValues,
                    ) = MineMenuScreen(account, onAccountClick, onSelectSubEntry, contentPadding = contentPadding)

                    @Composable
                    override fun MineMenuContent(
                        account: SavedAccount?,
                        onAccountClick: () -> Unit,
                        onSelectSubEntry: (ShellSidebarEntry) -> Unit,
                        contentPadding: PaddingValues,
                        accountAvatarUrl: String?,
                    ) = MineMenuScreen(account, onAccountClick, onSelectSubEntry, contentPadding = contentPadding, accountAvatarUrl = accountAvatarUrl)

                    @Composable
                    override fun MineSubPageContent(
                        entry: ShellSidebarEntry,
                        isSidebar: Boolean,
                        showBack: Boolean,
                        onBack: (() -> Unit)?,
                        onSelectMineEntry: (ShellSidebarEntry) -> Unit,
                        onOpenThread: (ThreadNavArgs) -> Unit,
                        onOpenLogin: () -> Unit,
                        contentPadding: PaddingValues,
                        listState: LazyListState,
                    ) = Unit
                }
                val vmFactory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                        modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                        modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                        modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                        else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
                    }
                }
                val owner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                    override val viewModelStore = ViewModelStore()
                    override val defaultViewModelProviderFactory = vmFactory
                }
                var touchSlop = 0f

                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                            NextAppRoot(
                                settingsFlow = settingsRepo.settings,
                                currentAccountFlow = authRepo.currentAccount,
                                smsUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                                notifyUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                                imageLoader = OfflineTestImageLoader,
                                searchMinePaneRenderer = mineRenderer,
                                settingsProfilePaneRenderer = settingsRenderer,
                                hostViewModel = hostVm,
                                forumViewModel = forumVm,
                            )
                        }
                    }
                }
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty()
                }
                waitForIdle()

                // 1. 默认标签行模式：标签行可见，菜单按钮不存在，横滑可切版块
                onNode(tabMatcher("今日新帖")).assertIsDisplayed()
                assertEquals(0, onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size)
                onRoot().performTouchInput { horizontalSwipe(startXFrac = 0.85f, endXFrac = -0.05f, touchSlop = touchSlop) }
                waitForIdle()
                assertEquals("默认标签行模式下左滑应切到 Buy & Sell (6)", ForumListSource.Forum(6), hostVm.state.value.activeForumSource)
                onRoot().performTouchInput { horizontalSwipe(startXFrac = 0.15f, endXFrac = 1.05f, touchSlop = touchSlop) }
                waitForIdle()
                assertEquals(ForumListSource.Forum(2), hostVm.state.value.activeForumSource)

                // 2. 通过真实界面导航：我的 -> 设置 -> 论坛与发帖 -> 点击「侧边栏」
                onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
                waitForIdle()
                onNodeWithText("设置").performClick()
                waitForIdle()
                onNodeWithText("论坛与发帖").performClick()
                waitForIdle()

                onNodeWithText("版块切换").assertIsDisplayed()
                onNodeWithText("标签行").assertIsSelected()
                onNodeWithText("侧边栏").performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    runBlocking { settingsRepo.settings.first().forumSwitchStyle == ForumSwitchStyle.SIDEBAR }
                }
                waitForIdle()
                onNodeWithText("侧边栏").assertIsSelected()

                // 3. 回论坛：标签行立即消失，菜单按钮立即出现，横滑切版块停用
                onNodeWithContentDescription("返回").performClick()
                waitForIdle()
                onNodeWithContentDescription("返回").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
                waitForIdle()

                assertEquals("切为侧边栏后标签行必须立即消失", 0, onAllNodes(forumTabMatcher()).fetchSemanticsNodes().size)
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
                onRoot().performTouchInput { horizontalSwipe(startXFrac = 0.85f, endXFrac = -0.05f, touchSlop = touchSlop) }
                waitForIdle()
                assertEquals("侧边栏模式下列表左右滑不得切换版块", ForumListSource.Forum(2), hostVm.state.value.activeForumSource)
                assertNull("横滑松手越界后不得误进帖子详情", hostVm.state.value.selectedThread)

                // 4. 从侧边栏浮层内点 `+`（管理版块）直达「论坛与发帖」再切回「标签行」并回论坛
                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarManageForumsButton).assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                onNodeWithText("侧边栏").assertIsSelected()
                onNodeWithText("标签行").performClick()
                waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    runBlocking { settingsRepo.settings.first().forumSwitchStyle == ForumSwitchStyle.TABS }
                }
                waitForIdle()
                onNodeWithText("标签行").assertIsSelected()

                onNodeWithContentDescription("返回").performClick()
                waitForIdle()
                onNodeWithContentDescription("返回").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
                waitForIdle()

                // 5. 标签行立即恢复，菜单按钮立即消失，横滑恢复可用
                assertEquals("切回标签行后菜单按钮必须立即消失", 0, onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size)
                onNode(tabMatcher("今日新帖")).assertIsDisplayed()
                onRoot().performTouchInput { horizontalSwipe(startXFrac = 0.85f, endXFrac = -0.05f, touchSlop = touchSlop) }
                waitForIdle()
                assertEquals("切回标签行后左滑切版块必须立即恢复", ForumListSource.Forum(6), hostVm.state.value.activeForumSource)
            } finally {
                dsScope.cancel()
                dsFile.delete()
            }
        }

    @Test
    @Config(qualifiers = "w933dp-h891dp-xhdpi")
    fun probe5b_liveSettingsUpdateOnForum_nonForumGating_andLayoutScopeBoundaries() =
        withAnimatorDurationScale(1f) {
            val flatInfo = verticalHingeLayoutInfo(371f, 378f, 559f, density = 2f, isSeparating = false)
            val hingeInfo = verticalHingeLayoutInfo(371f, 378f, 559f, density = 2f, isSeparating = true)
            val layoutFlow = MutableStateFlow<WindowLayoutInfo>(flatInfo)

            withWindowLayoutFlow(layoutFlow) {
                val harness = MultiPaneTestHarness(
                    initialSettings = AppSettings(
                        followedForums = listOf(2, 6, 7),
                        forumSwitchStyle = ForumSwitchStyle.TABS,
                    ),
                )
                val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    MultiPaneResizableWindowHost(windowSize.value) { harness.RenderRoot() }
                }
                waitForIdle()

                // 1. 同一组合树停留在论坛时运行期 TABS -> SIDEBAR -> TABS，防止 destinationScope remember 漏键
                runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.SIDEBAR) }
                waitForIdle()
                assertEquals(0, onAllNodes(forumTabMatcher()).fetchSemanticsNodes().size)
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

                // 浮层打开态下切回 TABS：浮层立即关闭且解除底层锁
                runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.TABS) }
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                assertEquals(0, onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size)
                onNode(tabMatcher("今日新帖")).assertIsDisplayed()
                onNodeWithText("测试帖子标题 1001").assertIsDisplayed()

                // 2. 切回 SIDEBAR，校验非 Forum 目的地自动关闭浮层且不可重开
                runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.SIDEBAR) }
                waitForIdle()
                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                harness.hostViewModel.selectDestination(ShellDestination.Messages)
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                assertEquals(0, onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size)
                harness.hostViewModel.selectDestination(ShellDestination.Forum)
                waitForIdle()

                // 3. 铰链双栏 749×559：SIDEBAR 生效（隐藏标签行、停用横滑、顶栏纯色守 ≤3 玻璃、浮层可开且切往消息自动关闭）
                layoutFlow.value = hingeInfo
                windowSize.value = DpSize(749.dp, 559.dp)
                waitForIdle()
                assertEquals(0, onAllNodes(forumTabMatcher()).fetchSemanticsNodes().size)
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
                onRoot().performTouchInput {
                    down(Offset(width * 0.42f, height * 0.55f))
                    moveBy(Offset(-touchSlop, 0f))
                    moveBy(Offset(-width * 0.30f, 0f), delayMillis = 60L)
                    up()
                }
                waitForIdle()
                assertEquals("铰链双栏侧边栏模式下横滑不得切版块", ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)

                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
                harness.hostViewModel.selectDestination(ShellDestination.Search)
                waitForIdle()
                onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
                harness.hostViewModel.selectDestination(ShellDestination.Forum)
                waitForIdle()

                // 4. 640×1024 图标轨 / 749×559 紧凑三栏 / 933×696 完整三栏：SIDEBAR 不得在论坛顶栏额外渲染重复菜单钮
                layoutFlow.value = flatInfo
                listOf(DpSize(640.dp, 1024.dp), DpSize(749.dp, 559.dp), DpSize(933.dp, 696.dp)).forEach { wideSize ->
                    windowSize.value = wideSize
                    waitForIdle()
                    onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
                    val sidebarToggles = onAllNodes(hasTestTag(HiShellTestTags.SidebarToggleButton)).fetchSemanticsNodes()
                    val allExpandButtons = onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes()
                    assertEquals("$wideSize 下侧栏外不得多出论坛顶栏菜单按钮", 1, sidebarToggles.size)
                    if (wideSize.width < 840.dp) {
                        assertEquals("$wideSize 应仅有图标轨本身的展开侧栏按钮", 1, allExpandButtons.size)
                    } else {
                        assertEquals("$wideSize 完整三栏展开态不应出现展开侧栏按钮", 0, allExpandButtons.size)
                    }
                }
            }
        }

    // =========================================================================
    // 辅助函数与离线替身
    // =========================================================================

    private fun verticalScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher("hasVerticalScrollAxisRange") { SemanticsProperties.VerticalScrollAxisRange in it.config }

    private fun forumTabMatcher(): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            hasAnyAncestor(hasTestTag(HiShellTestTags.BottomPill)).not() and
            hasAnyAncestor(hasTestTag(HiShellTestTags.CompactPill)).not()

    private fun tabMatcher(label: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            SemanticsMatcher("text==$label") { node ->
                node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                    ?.joinToString("") { it.text } == label
            }

    private fun TouchInjectionScope.horizontalSwipe(
        startXFrac: Float,
        endXFrac: Float,
        touchSlop: Float,
    ) {
        val startX = width * startXFrac
        val endX = width * endXFrac
        val y = height * 0.55f
        val sign = if (endX < startX) -1f else 1f
        down(Offset(startX, y))
        moveBy(Offset(sign * (touchSlop + 4f), 0f), delayMillis = 16L)
        val steps = 8
        val dx = (endX - startX) / steps
        repeat(steps) { moveBy(Offset(dx, 0f), delayMillis = 24L) }
        advanceEventTime(60L)
        up()
    }

    private fun ComposeUiTest.pumpFrames() {
        ShadowLooper.idleMainLooper()
        waitForIdle()
        ShadowLooper.idleMainLooper()
        waitForIdle()
    }

    private fun syntheticRowHtml(fid: Int, tid: Int, title: String): String = """
        <tbody id="normalthread_$tid">
          <tr>
            <td class="folder"><img src="images/default/folder_new.gif" /></td>
            <td class="icon"></td>
            <th class="subject"><span><a href="viewthread.php?tid=$tid&amp;extra=page%3D1">$title</a></span></th>
            <td class="author"><cite><a href="space.php?uid=20001">Author$fid</a></cite><em>2026-11-25</em></td>
            <td class="nums"><strong>12</strong> / <em>345</em></td>
            <td class="lastpost"><em><a href="redirect.php?tid=$tid">2026-11-25 10:00</a></em><cite><a href="space.php?username=Author">Author</a></cite></td>
          </tr>
        </tbody>
    """.trimIndent()

    private fun syntheticForumHtml(fid: Int, rows: List<String>, currentPage: Int, lastPage: Int): String = """
        <!DOCTYPE html>
        <html>
        <head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head>
        <body>
          <div id="umenu">
            <cite><a href="space.php?uid=42" class="noborder">HiUser</a></cite>
            <a href="logging.php?action=logout&amp;formhash=fh_logout_1">退出</a>
          </div>
          <div class="pages_btns"><div class="pages">
            <strong>$currentPage</strong>
            <a href="forumdisplay.php?fid=$fid&amp;page=$lastPage" class="last">... $lastPage</a>
          </div></div>
          <table class="datatable">
            ${rows.joinToString("\n")}
          </table>
        </body>
        </html>
    """.trimIndent()

    private fun gbkHtmlResponse(html: String): MockResponse =
        MockResponse.Builder()
            .code(200)
            .addHeader("Content-Type", "text/html; charset=gbk")
            .body(Buffer().write(html.toByteArray(Charset.forName("GB18030"))))
            .build()

    private class StubBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) =
            BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), isEmptyConfirmed = true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
    }

    private object NoOpNotificationScheduler : NotificationScheduler {
        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
        override suspend fun syncFromSettings() = Unit
        override fun schedule() = Unit
        override fun cancel() = Unit
    }

    private object StubUserRepository : UserRepository {
        private val emptyMeta = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiUser"), "fh", null, PromptCounts())
        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult =
            UserProfileResult.Success(UserProfile(uid, "HiUser", false, null, "fh", "", emptyMeta))
        override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult =
            UserThreadsResult.Success(uid = uid, page = page, searchPage = SearchPage(null, 1, emptyList(), emptyMeta))
    }

    companion object {
        private const val TEST_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}

class ProbeRotationActivity : ComponentActivity() {
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = requireNotNull(activeHarness).vmFactory

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val harness = requireNotNull(activeHarness)
        setContent {
            val size = LocalWindowInfo.current.containerDpSize
            val layout = calculateShellPaneLayout(size.width.value, size.height.value)
            SideEffect { observedModes += layout.layoutMode }
            ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                NextAppRoot(
                    settingsFlow = harness.settingsRepo.settings,
                    currentAccountFlow = harness.authRepo.currentAccount,
                    smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                    notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                    imageLoader = OfflineTestImageLoader,
                )
            }
        }
    }

    companion object {
        internal var activeHarness: MultiPaneTestHarness? = null
        val observedModes = mutableListOf<ShellPaneLayoutMode>()
    }
}
