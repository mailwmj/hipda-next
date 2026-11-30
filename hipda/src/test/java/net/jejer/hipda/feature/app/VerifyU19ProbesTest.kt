package net.jejer.hipda.feature.app

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.WindowLayoutInfo
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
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
import net.jejer.hipda.data.threadlist.DefaultThreadListRepository
import net.jejer.hipda.data.threadlist.ThreadListBackfillStopReason
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * 独立验证卡 V-U19 探针测试（全程挂真实 NextAppRoot 链路）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w1280dp-h1024dp-xhdpi")
class VerifyU19ProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Composable
    private fun ProbeWindowHost(windowSize: DpSize, content: @Composable () -> Unit) {
        val density = LocalDensity.current
        val base = LocalWindowInfo.current
        val fakeWindowInfo = object : WindowInfo {
            override val isWindowFocused: Boolean get() = base.isWindowFocused
            override val containerDpSize: DpSize get() = windowSize
            override val containerSize: IntSize
                get() = with(density) { IntSize(windowSize.width.toPx().roundToInt(), windowSize.height.toPx().roundToInt()) }
        }
        CompositionLocalProvider(LocalWindowInfo provides fakeWindowInfo) {
            Box(modifier = Modifier.size(windowSize)) {
                content()
            }
        }
    }

    private fun tabNode(label: String): SemanticsNodeInteraction = composeRule.onNode(
        hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
    )

    private fun newThreadButtonNode(): SemanticsNodeInteraction =
        composeRule.onNodeWithContentDescription("发新帖")

    private fun filterButtonNode(): SemanticsNodeInteraction =
        composeRule.onNodeWithContentDescription("分类")

    private fun verticalListMatcher(): SemanticsMatcher = SemanticsMatcher("hasVerticalScrollAxisRange") {
        SemanticsProperties.VerticalScrollAxisRange in it.config
    }

    private fun scrollFirstListBy(deltaY: Float) {
        composeRule.onAllNodes(verticalListMatcher(), useUnmergedTree = true).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, deltaY) }
        composeRule.waitForIdle()
    }

    private fun readFirstListScroll(): Float =
        composeRule.onAllNodes(verticalListMatcher(), useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun touchDragVerticalOnList(
        deltaY: Float,
        steps: Int = 10,
        startXFraction: Float = 0.35f,
        stopFling: Boolean = true,
    ) {
        val listNode = composeRule.onAllNodes(verticalListMatcher(), useUnmergedTree = true).onFirst()
        val bounds = listNode.fetchSemanticsNode().boundsInRoot
        val startX = bounds.left + bounds.width * startXFraction
        val startY = if (deltaY < 0f) {
            bounds.top + bounds.height * 0.72f
        } else {
            bounds.top + bounds.height * 0.35f
        }
        listNode.performTouchInput {
            down(Offset(startX - bounds.left, startY - bounds.top))
            val stepY = deltaY / steps
            repeat(steps) {
                advanceEventTime(16L)
                moveBy(Offset(0f, stepY))
            }
            if (stopFling) {
                advanceEventTime(200L)
                moveBy(Offset.Zero)
            } else {
                advanceEventTime(16L)
            }
            up()
        }
    }

    private fun swipeListHorizontally(startXFraction: Float, endXFraction: Float, yAboveBottomRatio: Float = 0.55f) {
        val rootNode = composeRule.onRoot().fetchSemanticsNode()
        val tabBottom = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.bottom
        val startX = rootNode.boundsInRoot.width * startXFraction
        val endX = rootNode.boundsInRoot.width * endXFraction
        val y = (tabBottom + (rootNode.boundsInRoot.height - tabBottom) * yAboveBottomRatio)
            .coerceAtLeast(tabBottom + 80f)
        composeRule.onRoot().performTouchInput {
            down(Offset(startX, y))
            val steps = 10
            val dx = (endX - startX) / steps
            repeat(steps) {
                advanceEventTime(16L)
                moveBy(Offset(dx, 0f))
            }
            advanceEventTime(16L)
            up()
        }
    }

    private fun findThreadRowTopOrNull(tid: String): Pair<Float, Boolean>? {
        val nodes = composeRule.onAllNodes(hasText("测试帖子标题 $tid", substring = true))
            .fetchSemanticsNodes(atLeastOneRootRequired = false)
        val node = nodes.firstOrNull() ?: return null
        val bounds = node.boundsInRoot
        val visibleInViewport = bounds.width > 0f && bounds.height > 0f
        return node.positionInRoot.y to visibleInViewport
    }

    private fun waitUntilIdleOrPump(frames: Int = 2) {
        repeat(frames) {
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
        }
    }

    // ---- 探针 1a：411x891 逐帧（autoAdvance=false），数据立即到达，标签行 top 恒定且首帧即对齐无空条 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1a_frameByFrame_collapsedSwitchToUnvisitedB_immediateData_tabTopConstantAndFirstFrameAligned() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent {
            ProbeWindowHost(DpSize(411.dp, 891.dp)) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val initialTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val initialRowTop = composeRule.onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.top
        val baselineRowGap = initialRowTop - initialTabBounds.bottom
        assertTrue("基线第一条帖子应位于标签行之下，baselineRowGap=$baselineRowGap", baselineRowGap in 0f..12f)

        // 1. A 下滑收起上行
        touchDragVerticalOnList(deltaY = -420f, steps = 12)
        composeRule.waitForIdle()

        val collapsedTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val collapseDelta = initialTabBounds.top - collapsedTabBounds.top
        assertTrue("下滑后标签行应上移约 48dp (96px)，实际 delta=$collapseDelta", collapseDelta >= 90f)
        assertTrue(
            "收起后发新帖上行按钮应被裁切隐藏，实际 bounds=${newThreadButtonNode().fetchSemanticsNode().boundsInRoot}",
            newThreadButtonNode().fetchSemanticsNode().boundsInRoot.height <= 2f,
        )

        // 2. 开启逐帧手动推进，左滑切到未访问的 B (Buy & Sell, fid=6)
        composeRule.mainClock.autoAdvance = false
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)

        var sawBNode = false
        var sawBVisibleInViewport = false
        var minBRowTop = Float.MAX_VALUE
        var maxBRowTop = Float.MIN_VALUE

        for (frame in 1..120) {
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()

            val curTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
            assertEquals(
                "第 $frame 帧标签行 top 不得跳动 (expected=${collapsedTabBounds.top}, actual=${curTabBounds.top})",
                collapsedTabBounds.top,
                curTabBounds.top,
                1f,
            )

            val bRow = findThreadRowTopOrNull("6001")
            if (bRow != null) {
                val (yPos, visibleInViewport) = bRow
                if (!sawBNode) {
                    sawBNode = true
                    val gapAtFirstLayout = yPos - curTabBounds.bottom
                    assertEquals(
                        "B 条目第一次布局的第 $frame 帧就必须对齐标签行底边，不能露空条 (gap=$gapAtFirstLayout, baseline=$baselineRowGap)",
                        baselineRowGap,
                        gapAtFirstLayout,
                        2f,
                    )
                }
                if (visibleInViewport) {
                    sawBVisibleInViewport = true
                    val visibleGap = composeRule.onAllNodesWithText("测试帖子标题 6001").onFirst()
                        .fetchSemanticsNode().boundsInRoot.top - curTabBounds.bottom
                    assertEquals(
                        "B 进入视口第 $frame 帧必须紧贴标签行，不得露空条 (gap=$visibleGap, baseline=$baselineRowGap)",
                        baselineRowGap,
                        visibleGap,
                        2f,
                    )
                    if (yPos < minBRowTop) minBRowTop = yPos
                    if (yPos > maxBRowTop) maxBRowTop = yPos
                }
            }
        }

        assertTrue("逐帧期间必须观察到 B 首条出现并进入视口 (sawBNode=$sawBNode, sawBVisible=$sawBVisibleInViewport)", sawBNode && sawBVisibleInViewport)
        assertTrue("入场动画各帧 B 首条纵坐标不得先错位再跳 (min=$minBRowTop, max=$maxBRowTop)", maxBRowTop - minBRowTop <= 2f)
        assertTrue("结束后当前选中标签应为 Buy & Sell", tabNode("Buy & Sell").fetchSemanticsNode().config[SemanticsProperties.Selected])
    }

    // ---- 探针 1b：411x891 逐帧，B 数据晚到（先骨架屏、几帧后才有条目）同样每帧稳且首帧对齐 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1b_frameByFrame_collapsedSwitchToUnvisitedB_delayedData_skeletonThenAligned() {
        val gateForB = CompletableDeferred<Unit>()
        val gatedRepo = GatedThreadListRepository(gatesByFid = mapOf(6 to gateForB))
        val harness = MultiPaneTestHarnessWithCustomRepo(gatedRepo)

        composeRule.setContent {
            ProbeWindowHost(DpSize(411.dp, 891.dp)) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val initialTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val baselineRowGap = composeRule.onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.top - initialTabBounds.bottom

        // A 下滑收起上行
        touchDragVerticalOnList(deltaY = -420f, steps = 12)
        composeRule.waitForIdle()
        val collapsedTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        assertTrue(initialTabBounds.top - collapsedTabBounds.top >= 90f)

        // 手动时钟逐帧左滑切到 B（数据被 gateForB 挂起）
        composeRule.mainClock.autoAdvance = false
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)

        var enteredB = false
        for (frame in 1..60) {
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            val curTab = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
            assertEquals("骨架屏阶段第 $frame 帧标签行 top 不得跳动", collapsedTabBounds.top, curTab.top, 1f)
            if (tabNode("Buy & Sell").fetchSemanticsNode().config[SemanticsProperties.Selected]) {
                enteredB = true
            }
            // 在 gate 未释放前，B 的帖子条目尚未到达
            assertEquals("数据未到前不应出现 B 的条目", 0, composeRule.onAllNodesWithText("测试帖子标题 6001").fetchSemanticsNodes().size)
        }
        assertTrue("应已切换到 B 并停留在骨架屏阶段", enteredB)

        // 再停留在骨架屏数帧，确认标签行仍纹丝不动
        repeat(8) { idx ->
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            assertEquals(
                "骨架屏停留额外第 ${idx + 1} 帧标签行 top 不得跳动",
                collapsedTabBounds.top,
                tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top,
                1f,
            )
        }

        // 释放 B 数据门闩
        gateForB.complete(Unit)

        var sawBVisible = false
        var minY = Float.MAX_VALUE
        var maxY = Float.MIN_VALUE
        for (frame in 1..40) {
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
            val curTab = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
            assertEquals("B 数据到达第 $frame 帧标签行 top 不得跳动", collapsedTabBounds.top, curTab.top, 1f)

            val bRow = findThreadRowTopOrNull("6001")
            if (bRow != null) {
                val (yPos, visibleInViewport) = bRow
                val gap = yPos - curTab.bottom
                assertEquals(
                    "B 骨架屏切真实列表第 $frame 帧就必须直接对齐标签行底边 (gap=$gap, baseline=$baselineRowGap)",
                    baselineRowGap,
                    gap,
                    2f,
                )
                if (visibleInViewport) sawBVisible = true
                if (yPos < minY) minY = yPos
                if (yPos > maxY) maxY = yPos
            }
        }
        assertTrue("释放门闩后 B 首条帖子应出现并可见", sawBVisible)
        assertTrue("B 从骨架屏切列表后不得先错位再跳 (min=$minY, max=$maxY)", maxY - minY <= 2f)
    }

    // ---- 探针 2：7 种窗口形态下「下滑后上行是否收起」逐项一致 ----

    @Test
    fun probe2_01_411x891_collapsible() {
        assertEquals(true, measureUpperRowCollapsedAfterScroll(DpSize(411.dp, 891.dp), hingeSeparating = false))
    }

    @Test
    fun probe2_02_340x800_collapsible() {
        assertEquals(true, measureUpperRowCollapsedAfterScroll(DpSize(340.dp, 800.dp), hingeSeparating = false))
    }

    @Test
    fun probe2_03_891x411_shortScreen_collapsible() {
        assertEquals(true, measureUpperRowCollapsedAfterScroll(DpSize(891.dp, 411.dp), hingeSeparating = false))
    }

    @Test
    fun probe2_04_559x749_collapsible() {
        assertEquals(true, measureUpperRowCollapsedAfterScroll(DpSize(559.dp, 749.dp), hingeSeparating = false))
    }

    @Test
    fun probe2_05_749x559_hingeTwoPaneLeft_collapsible() {
        assertEquals(true, measureUpperRowCollapsedAfterScroll(DpSize(749.dp, 559.dp), hingeSeparating = true))
    }

    @Test
    fun probe2_06_640x1024_sidebarSinglePane_notCollapsible() {
        assertEquals(false, measureUpperRowCollapsedAfterScroll(DpSize(640.dp, 1024.dp), hingeSeparating = false))
    }

    @Test
    fun probe2_07_1280x800_threePane_notCollapsible() {
        assertEquals(false, measureUpperRowCollapsedAfterScroll(DpSize(1280.dp, 800.dp), hingeSeparating = false))
    }

    private fun measureUpperRowCollapsedAfterScroll(size: DpSize, hingeSeparating: Boolean): Boolean {
        val harness = MultiPaneTestHarness()
        val windowFlow = MutableStateFlow(
            if (hingeSeparating) {
                verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = size.height.value, density = 2f, isSeparating = true)
            } else {
                WindowLayoutInfo(emptyList())
            },
        )
        var collapsed = false
        withWindowLayoutFlow(windowFlow) {
            composeRule.setContent {
                ProbeWindowHost(size) {
                    harness.RenderRoot()
                }
            }
            composeRule.waitForIdle()
            val beforeBounds = newThreadButtonNode().fetchSemanticsNode().boundsInRoot
            assertTrue("初始状态下发新帖按钮应完整可见 ($size)", beforeBounds.height >= 80f)

            val dragFractionX = if (hingeSeparating) 0.25f else 0.5f
            touchDragVerticalOnList(deltaY = -360f, steps = 12, startXFraction = dragFractionX)
            composeRule.waitForIdle()

            val afterBounds = newThreadButtonNode().fetchSemanticsNode().boundsInRoot
            collapsed = afterBounds.height <= 4f || afterBounds.bottom <= beforeBounds.top + 4f
            if (!collapsed) {
                assertEquals("不可收起形态下发新帖按钮 top 应保持不变 ($size)", beforeBounds.top, afterBounds.top, 2f)
                assertTrue("不可收起形态下发新帖按钮高度应完整保留 ($size)", afterBounds.height >= 80f)
            }
        }
        return collapsed
    }

    // ---- 探针 3：形态切换（411x891 -> 1280x800 -> 411x891）与收起时旋转 ----

    @Test
    fun probe3_resize411To1280To411AndRotationWhileCollapsed_noCrashNoGapReasonableTopBar() {
        // 3a: 411x891 (collapsed, on B aligned at (0, collapsePx)) -> 1280x800 -> 411x891
        val harness = MultiPaneTestHarness()
        val windowSizeState = mutableStateOf(DpSize(411.dp, 891.dp))
        composeRule.setContent {
            ProbeWindowHost(windowSizeState.value) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val initialTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val baselineGap = composeRule.onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.top - initialTabBounds.bottom

        // 收起上行并左滑到 B（让 B 处于 (0, collapsePx) 对齐位置）
        touchDragVerticalOnList(deltaY = -420f, steps = 12)
        composeRule.waitForIdle()
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)
        composeRule.waitForIdle()
        assertTrue(tabNode("Buy & Sell").fetchSemanticsNode().config[SemanticsProperties.Selected])

        // 切到 1280x800 三栏宽屏
        windowSizeState.value = DpSize(1280.dp, 800.dp)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        assertEquals(
            "宽屏应隐藏内容区横向版块标签行",
            0,
            composeRule.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
                    hasAnyAncestor(hasTestTag(HiShellTestTags.ContentContainer)),
            ).fetchSemanticsNodes().size,
        )
        val wideTopBtnBefore = newThreadButtonNode().fetchSemanticsNode().boundsInRoot
        assertTrue("宽屏上行应处于正常展开可见状态", wideTopBtnBefore.height >= 80f && wideTopBtnBefore.top >= 0f)
        // 宽屏无上行可收：继续下滑上行不收起
        touchDragVerticalOnList(deltaY = -360f, steps = 10, startXFraction = 0.30f)
        composeRule.waitForIdle()
        val wideTopBtnAfter = newThreadButtonNode().fetchSemanticsNode().boundsInRoot
        assertEquals("宽屏继续下滑时上行不可收起", wideTopBtnBefore.top, wideTopBtnAfter.top, 2f)

        // 切回 411x891 窄屏
        windowSizeState.value = DpSize(411.dp, 891.dp)
        composeRule.waitForIdle()

        val backTabBounds = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val backTopBtn = newThreadButtonNode().fetchSemanticsNode().boundsInRoot
        assertTrue("切回窄屏后上行应合理恢复展开且完整可见", backTopBtn.height >= 80f && backTopBtn.bottom <= backTabBounds.top + 2f)
        // 检查列表顶部第一条覆盖到标签行下缘的帖子，无空条（允许首项因滚过部分内容而顶边在 tabBottom 之上）
        val visibleB = composeRule.onAllNodes(hasText("测试帖子标题 60", substring = true))
            .fetchSemanticsNodes()
            .filter { it.boundsInRoot.height > 0f && it.boundsInRoot.bottom > backTabBounds.bottom + 8f }
        assertTrue("切回 411x891 后应有帖子可见", visibleB.isNotEmpty())
        val firstVisibleTop = visibleB.minOf { it.boundsInRoot.top }
        assertTrue(
            "切回 411x891 后标签行下方不得留空条 (firstTop=$firstVisibleTop, tabBottom=${backTabBounds.bottom})",
            firstVisibleTop - backTabBounds.bottom <= 16f,
        )

        // 切回 411x891 后仍可正常收起上行
        touchDragVerticalOnList(deltaY = -360f, steps = 10)
        composeRule.waitForIdle()
        assertTrue(newThreadButtonNode().fetchSemanticsNode().boundsInRoot.height <= 4f)
    }

    @Test
    fun probe3b_inPlaceRotationWhileCollapsed_noCrashNoGapReasonableTopBar() {
        val harness = MultiPaneTestHarness()
        val windowSizeState = mutableStateOf(DpSize(411.dp, 891.dp))
        composeRule.setContent {
            ProbeWindowHost(windowSizeState.value) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val initialTab = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val baselineGap = composeRule.onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.top - initialTab.bottom

        touchDragVerticalOnList(deltaY = -420f, steps = 12)
        composeRule.waitForIdle()
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)
        composeRule.waitForIdle()

        // 旋转至 891x411 矮屏
        windowSizeState.value = DpSize(891.dp, 411.dp)
        composeRule.waitForIdle()
        val rotTab = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        assertEquals("收起后旋转至 891x411 矮屏，标签行应保持在顶部吸顶", 0f, rotTab.top, 4f)
        val row6001Rot = composeRule.onNodeWithText("测试帖子标题 6001").fetchSemanticsNode().boundsInRoot
        assertEquals("旋转后 B 首条帖子仍紧贴标签行无空条", baselineGap, row6001Rot.top - rotTab.bottom, 4f)

        // 旋转至 749x559 展平紧凑三栏（宽屏有侧栏、无版块标签行）
        windowSizeState.value = DpSize(749.dp, 559.dp)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        assertTrue("三栏宽屏上行应展开不可收", newThreadButtonNode().fetchSemanticsNode().boundsInRoot.height >= 80f)
    }

    @Test
    fun probe3c_stateRestorationRotationWhileCollapsed_noCrashNoGapReasonableTopBar() {
        val restorationTester = StateRestorationTester(composeRule)
        val restoreHarness = MultiPaneTestHarness()
        val restoreSize = mutableStateOf(DpSize(411.dp, 891.dp))
        restorationTester.setContent {
            ProbeWindowHost(restoreSize.value) {
                restoreHarness.RenderRoot()
            }
        }
        composeRule.waitForIdle()
        touchDragVerticalOnList(deltaY = -420f, steps = 12)
        composeRule.waitForIdle()
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)
        composeRule.waitForIdle()

        restoreSize.value = DpSize(891.dp, 411.dp)
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        val restoredTab = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot
        val restoredBtn = newThreadButtonNode().fetchSemanticsNode().boundsInRoot
        assertTrue("Activity 重建后上行应合理恢复可见", restoredBtn.height >= 80f && restoredBtn.bottom <= restoredTab.top + 2f)
        val visibleAfterRestore = composeRule.onAllNodes(hasText("测试帖子标题 60", substring = true))
            .fetchSemanticsNodes()
            .filter { it.boundsInRoot.height > 0f && it.boundsInRoot.bottom > restoredTab.bottom + 8f }
        assertTrue("重建旋转后列表内容应正常渲染", visibleAfterRestore.isNotEmpty())
        val firstCoveringTop = visibleAfterRestore.minOf { it.boundsInRoot.top }
        assertTrue(
            "重建旋转后标签行下方不得出现空条 (firstCoveringTop=$firstCoveringTop, tabBottom=${restoredTab.bottom})",
            firstCoveringTop - restoredTab.bottom <= 16f,
        )
    }

    // ---- 探针 4：保持位置（打开帖子返回、切消息返回、下拉刷新、分类筛选、A 滚第10项->B->回A） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4a_sameForumActions_openThreadMessagesRefreshPreserve_categoryFilterResetsAndExpands() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent {
            ProbeWindowHost(DpSize(411.dp, 891.dp)) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val expandedTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top

        // 切到 Buy & Sell (fid=6)，使 (a)(b)(c)(d) 在同一版块验证
        tabNode("Buy & Sell").performClick()
        composeRule.waitForIdle()
        assertTrue(tabNode("Buy & Sell").fetchSemanticsNode().config[SemanticsProperties.Selected])

        // 滚到约第 10 项：先用 ScrollBy 滚到中段，再轻拖向上 84px（约 68px > topBar 48px 阈值收起上行，同时 < BottomPill 76px 阈值保留底部胶囊可点击）
        scrollFirstListBy(1100f)
        touchDragVerticalOnList(deltaY = -84f, steps = 6, stopFling = true)
        composeRule.waitForIdle()

        val collapsedTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top
        assertTrue("上行应已收起 (expanded=$expandedTabTop, collapsed=$collapsedTabTop)", expandedTabTop - collapsedTabTop >= 90f)
        val targetThreadTitle = composeRule.onAllNodes(hasText("测试帖子标题 60", substring = true))
            .fetchSemanticsNodes()
            .first { it.boundsInRoot.top >= collapsedTabTop + 120f && it.boundsInRoot.bottom <= 1500f && it.boundsInRoot.height > 20f }
            .config[SemanticsProperties.Text].first().text
        val scrollBeforeA = readFirstListScroll()
        val itemTopBeforeA = composeRule.onNodeWithText(targetThreadTitle).fetchSemanticsNode().boundsInRoot.top

        // (a) 打开帖子再返回：位置不变、上行状态不变
        composeRule.onNodeWithText(targetThreadTitle).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("(a) 返回后列表滚动位不变", scrollBeforeA, readFirstListScroll(), 2f)
        assertEquals("(a) 返回后目标帖子纵坐标不变", itemTopBeforeA, composeRule.onNodeWithText(targetThreadTitle).fetchSemanticsNode().boundsInRoot.top, 2f)
        assertEquals("(a) 返回后上行保持收起", collapsedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)

        // (b) 切到「消息」再切回：位置不变、上行状态不变
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("(b) 切消息切回后列表滚动位不变", scrollBeforeA, readFirstListScroll(), 2f)
        assertEquals("(b) 切消息切回后目标帖子纵坐标不变", itemTopBeforeA, composeRule.onNodeWithText(targetThreadTitle).fetchSemanticsNode().boundsInRoot.top, 2f)
        assertEquals("(b) 切消息切回后上行保持收起", collapsedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)

        // (c) 刷新（触发 refresh 回调）：位置不变、上行状态不变
        val refreshBefore = harness.threadListRepo.refreshCalls.get()
        composeRule.runOnIdle { harness.forumViewModel.refresh() }
        composeRule.waitForIdle()
        assertEquals("应实际触发 1 次刷新请求", refreshBefore + 1, harness.threadListRepo.refreshCalls.get())
        assertEquals("(c) 刷新后列表滚动位不变", scrollBeforeA, readFirstListScroll(), 2f)
        assertEquals("(c) 刷新后目标帖子纵坐标不变", itemTopBeforeA, composeRule.onNodeWithText(targetThreadTitle).fetchSemanticsNode().boundsInRoot.top, 2f)
        assertEquals("(c) 刷新后上行保持收起", collapsedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)

        // (d) 点分类筛选（先在收起态下直接验证，也验证略微上划露按钮后点击）：仍回顶并展开上行
        filterButtonNode().performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("手机").performClick()
        composeRule.waitForIdle()

        assertEquals("(d) 分类筛选后上行应展开", expandedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)
        assertTrue("(d) 分类筛选后列表应回到顶部 (scroll=${readFirstListScroll()})", readFirstListScroll() <= 2f)
        composeRule.onNodeWithText("测试帖子标题 6001").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4b_scrollAToItem10Collapsed_switchToB_switchBackToA_AStaysAtItem10AndCollapsed() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent {
            ProbeWindowHost(DpSize(411.dp, 891.dp)) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val expandedTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top

        // A 滚到第 10 项（约 1011 位于顶部）并使上行收起
        scrollFirstListBy(1200f)
        touchDragVerticalOnList(deltaY = -120f, steps = 8)
        composeRule.waitForIdle()

        val collapsedTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top
        assertTrue("A 滚到第 10 项后上行应已收起", expandedTabTop - collapsedTabTop >= 90f)
        val anchorThread = composeRule.onAllNodes(hasText("测试帖子标题 10", substring = true))
            .fetchSemanticsNodes()
            .first { it.boundsInRoot.top >= collapsedTabTop + 100f && it.boundsInRoot.height > 20f }
        val anchorTitle = anchorThread.config[SemanticsProperties.Text].first().text
        val scrollA = readFirstListScroll()
        val anchorTopA = anchorThread.boundsInRoot.top
        assertTrue("A 应确实滚到较深位置（至少第 8-12 项），实际 anchor=$anchorTitle, scroll=$scrollA", scrollA > 800f)

        // 左滑切到 B
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)
        composeRule.waitForIdle()
        assertTrue(tabNode("Buy & Sell").fetchSemanticsNode().config[SemanticsProperties.Selected])
        assertEquals("切到 B 后上行保持收起", collapsedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)
        composeRule.onNodeWithText("测试帖子标题 6001").assertIsDisplayed()

        // 右滑回 A
        swipeListHorizontally(startXFraction = 0.15f, endXFraction = 0.90f)
        composeRule.waitForIdle()
        assertTrue(tabNode("Discovery").fetchSemanticsNode().config[SemanticsProperties.Selected])
        assertEquals("回 A 后上行仍保持收起", collapsedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)
        assertEquals("回 A 后列表仍停在第 10 项滚动位", scrollA, readFirstListScroll(), 2f)
        assertEquals("回 A 后锚点帖子纵坐标不变", anchorTopA, composeRule.onNodeWithText(anchorTitle).fetchSemanticsNode().boundsInRoot.top, 2f)
    }

    // ---- 探针 5：MockWebServer 真实请求计数，A 滚接近底部 -> 切到 B，B 只请求第 1 页、对齐不触发自动续载 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5a_mockWebServer_nearBottomA_switchToB_onlyRequestsPage1ForB() {
        runMockServerRequestCapProbe(forumBItemCount = 30, collapseTopBarOnA = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5b_control_expandedTopBar_switchToBWith14Items_onlyRequestsPage1ForB() {
        runMockServerRequestCapProbe(forumBItemCount = 14, collapseTopBarOnA = false)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5b_mockWebServer_nearBottomA_switchToBWith14Items_onlyRequestsPage1ForB() {
        // 关键边界：14 条帖子刚好略超一屏（canScrollForward=true），且末条已落入预取阈值 (lastVisible >= 14 - 4 + 1 = 11)。
        // 展开态 (0, 0) 下有 pos==(0,0) 守卫不触发 loadMore；收起对齐到 (0, 96) 时也不能误触发第 2 页！
        runMockServerRequestCapProbe(forumBItemCount = 14, collapseTopBarOnA = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5c_control_expandedTopBar_switchToBWith15Items_onlyRequestsPage1ForB() {
        runMockServerRequestCapProbe(forumBItemCount = 15, collapseTopBarOnA = false)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5c_mockWebServer_nearBottomA_switchToBWith15Items_onlyRequestsPage1ForB() {
        runMockServerRequestCapProbe(forumBItemCount = 15, collapseTopBarOnA = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5d_afterCollapsedSwitchTo14ItemB_realUserDownwardDragPastUpperRow_triggersLoadMoreOnce() {
        runMockServerRequestCapProbe(forumBItemCount = 14, collapseTopBarOnA = true, dragDownBToTriggerLoadMore = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5e_autoLoadMorePaused_18ItemsCollapsedSwitch_staysPausedAtTopAndResumesOnceOnScrollPastAnchor() {
        runPausedAutoLoadMoreProbe(forumBItemCount = 18, collapseTopBarOnA = true, dragDeltaY = -2500f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5f_autoLoadMorePaused_14ItemsCollapsedSwitch_staysPausedAtAlignedTopAndResumesOnceOnDragPastUpperRow() {
        runPausedAutoLoadMoreProbe(forumBItemCount = 14, collapseTopBarOnA = true, dragDeltaY = -280f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5g_autoLoadMorePaused_18ItemsExpanded_staysPausedNearTopAndResumesOnceAtBottom() {
        runPausedAutoLoadMoreProbe(forumBItemCount = 18, collapseTopBarOnA = false, dragDeltaY = -2500f)
    }

    private fun runMockServerRequestCapProbe(
        forumBItemCount: Int,
        collapseTopBarOnA: Boolean,
        dragDownBToTriggerLoadMore: Boolean = false,
    ) {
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
                    val count = if (fid == 6 && page == 1) forumBItemCount else 30
                    val base = fid * 10000 + page * 100
                    val rows = (1..count).map { idx ->
                        val tid = base + idx
                        syntheticRowHtml(fid = fid, tid = tid, title = "MWS帖子_${fid}_p${page}_$idx")
                    }
                    return gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 3))
                }
            }
            server.start()

            val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
            val settingsRepo = RecordingSettingsRepository(AppSettings(forumServer = serverUrl))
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
            val realThreadListRepo = DefaultThreadListRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = ProbeBlacklistRepository(),
                browseHistoryDao = database.browseHistoryDao(),
            )
            val loadMoreFids = CopyOnWriteArrayList<Int>()
            val countingRepo = object : ThreadListRepository by realThreadListRepo {
                override suspend fun loadMore(
                    query: ThreadListQuery,
                    minVisibleItems: Int,
                    maxAutoBackfillPages: Int,
                    priority: AccessPriority,
                ): ThreadListLoadResult {
                    loadMoreFids += query.fid
                    return realThreadListRepo.loadMore(query, minVisibleItems, maxAutoBackfillPages, priority)
                }
            }
            val hostVm = NextAppHostViewModel(settingsRepo)
            val searchRepo = OfflineSearchRepository()
            val forumVm = ForumViewModel(
                countingRepo,
                searchRepo,
                settingsRepo,
                authRepo,
                gateway,
                todayProvider = { LocalDate.of(2026, 11, 25) },
            )
            val detailRepo = OfflineThreadDetailRepository()
            val vmFactory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                    modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                    modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                    else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
                }
            }
            val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                override val viewModelStore: ViewModelStore = ViewModelStore()
                override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
            }

            composeRule.setContent {
                ProbeWindowHost(DpSize(411.dp, 891.dp)) {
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
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                composeRule.onAllNodesWithText("MWS帖子_2_p1_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            val expandedTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top

            // 把 A 滚到接近底部；若对照组要求展开上行，再略微向下轻拖重新展开上行（仍在 A 下半段）
            touchDragVerticalOnList(deltaY = -420f, steps = 10)
            composeRule.waitForIdle()
            scrollFirstListBy(4500f)
            composeRule.waitForIdle()
            if (!collapseTopBarOnA) {
                touchDragVerticalOnList(deltaY = 140f, steps = 6, stopFling = true)
                composeRule.waitForIdle()
            }
            composeRule.mainClock.advanceTimeBy(500L)
            ShadowLooper.idleMainLooper()
            composeRule.waitForIdle()

            composeRule.waitUntil(timeoutMillis = 5_000L) {
                ShadowLooper.idleMainLooper()
                requestedTargets.any { it.contains("fid=2&page=2") }
            }
            composeRule.waitForIdle()

            val curTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top
            if (collapseTopBarOnA) {
                assertTrue("A 上行应已收起", expandedTabTop - curTabTop >= 90f)
            } else {
                assertEquals("对照组 A 上行应保持展开", expandedTabTop, curTabTop, 2f)
            }
            assertTrue(
                "A 滚到接近底部应已触发自身第 2 页加载，实际=$requestedTargets",
                requestedTargets.any { it.contains("fid=2&page=2") },
            )
            assertTrue(
                "切到 B 前还没有对 fid=6 发过请求，实际=$requestedTargets",
                requestedTargets.none { it.contains("fid=6") },
            )

            // 左滑切到未访问的 B (fid=6)
            swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                ShadowLooper.idleMainLooper()
                composeRule.onAllNodesWithText("MWS帖子_6_p1_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                ShadowLooper.idleMainLooper()
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) {
                ShadowLooper.idleMainLooper()
                val s = forumVm.uiState.value
                !s.isLoading && !s.isLoadingMore
            }
            composeRule.waitForIdle()

            val fid6LoadMoreCount = loadMoreFids.count { it == 6 }
            val fid6Requests = requestedTargets.filter { it.contains("fid=6") }
            assertEquals(
                "B (items=$forumBItemCount, collapse=$collapseTopBarOnA) 切入并完成首帧对齐后不得触发自动续载 (loadMoreCount=$fid6LoadMoreCount, requests=$fid6Requests)",
                listOf("/forum/forumdisplay.php?fid=6&page=1"),
                fid6Requests,
            )
            assertEquals("fid=6 不应触发任何 loadMore()", 0, fid6LoadMoreCount)

            if (dragDownBToTriggerLoadMore) {
                // 用户真实向下拖动（列表下滚超过上行高度 96px）→ 必须正常触发第 2 页且仅触发 1 次
                touchDragVerticalOnList(deltaY = -280f, steps = 10, stopFling = true)
                composeRule.waitForIdle()
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    requestedTargets.any { it.contains("fid=6&page=2") }
                }
                repeat(10) {
                    composeRule.mainClock.advanceTimeByFrame()
                    ShadowLooper.idleMainLooper()
                }
                composeRule.waitUntil(timeoutMillis = 5_000L) {
                    ShadowLooper.idleMainLooper()
                    val s = forumVm.uiState.value
                    !s.isLoading && !s.isLoadingMore
                }
                composeRule.waitForIdle()

                val afterDragLoadMoreCount = loadMoreFids.count { it == 6 }
                val afterDragRequests = requestedTargets.filter { it.contains("fid=6") }
                assertEquals(
                    "用户真实拖动超过上行高度后应正常续载第 2 页且仅续载 1 次 (loadMoreCount=$afterDragLoadMoreCount, requests=$afterDragRequests)",
                    listOf("/forum/forumdisplay.php?fid=6&page=1", "/forum/forumdisplay.php?fid=6&page=2"),
                    afterDragRequests,
                )
                assertEquals("用户拖过上行高度后 fid=6 应恰好触发 1 次 loadMore()", 1, afterDragLoadMoreCount)
                assertTrue(
                    "第 2 页帖子应合入列表",
                    forumVm.uiState.value.items.any { it.summary.title == "MWS帖子_6_p2_1" },
                )
            }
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

    private fun runPausedAutoLoadMoreProbe(
        forumBItemCount: Int,
        collapseTopBarOnA: Boolean,
        dragDeltaY: Float,
    ) {
        val pausedRepo = PausedBackfillThreadListRepository(forumBItemCount = forumBItemCount)
        val harness = MultiPaneTestHarnessWithCustomRepo(pausedRepo)

        composeRule.setContent {
            ProbeWindowHost(DpSize(411.dp, 891.dp)) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        val expandedTabTop = tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top
        if (collapseTopBarOnA) {
            touchDragVerticalOnList(deltaY = -420f, steps = 10)
            composeRule.waitForIdle()
            assertTrue("A 上行应已收起", expandedTabTop - tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top >= 90f)
        } else {
            assertEquals("A 上行应保持展开", expandedTabTop, tabNode("今日新帖").fetchSemanticsNode().boundsInRoot.top, 2f)
        }

        // 切到 B (fid=6)，首屏即命中 SAFETY_LIMIT_REACHED（autoLoadMorePaused = true）
        swipeListHorizontally(startXFraction = 0.85f, endXFraction = 0.10f)
        composeRule.waitForIdle()
        repeat(10) {
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
        }
        composeRule.waitForIdle()

        assertTrue(tabNode("Buy & Sell").fetchSemanticsNode().config[SemanticsProperties.Selected])
        assertTrue("B 应处于自动续载暂停态", harness.forumViewModel.uiState.value.autoLoadMorePaused)
        assertEquals(
            "autoLoadMorePaused=true 且停在初始顶部/对齐位时不得触发 fid=6 loadMore",
            0,
            pausedRepo.loadMoreFids.count { it == 6 },
        )

        // 用户在顶部附近（不超过上行高度）轻拖不应误触发续载，随后滚过锚点应触发恰好 1 次续载且不循环
        if (!collapseTopBarOnA && forumBItemCount >= 18) {
            touchDragVerticalOnList(deltaY = -80f, steps = 6, stopFling = true)
            composeRule.waitForIdle()
            assertEquals("展开态 18 条在顶部附近小幅下滚不应触发 loadMore", 0, pausedRepo.loadMoreFids.count { it == 6 })
        }

        if (abs(dragDeltaY) > 600f) {
            touchDragVerticalOnList(deltaY = -400f, steps = 10, stopFling = true)
            scrollFirstListBy(abs(dragDeltaY))
        } else {
            touchDragVerticalOnList(deltaY = dragDeltaY, steps = 10, stopFling = true)
        }
        composeRule.waitForIdle()
        repeat(10) {
            composeRule.mainClock.advanceTimeByFrame()
            ShadowLooper.idleMainLooper()
        }
        composeRule.waitForIdle()

        assertEquals(
            "用户滚过锚点与上行高度后应触发恰好 1 次续载且不得在暂停态下循环",
            1,
            pausedRepo.loadMoreFids.count { it == 6 },
        )
        assertTrue("第 2 批仍命中安全上限时应继续维持暂停态", harness.forumViewModel.uiState.value.autoLoadMorePaused)
        if (abs(dragDeltaY) > 600f) {
            composeRule.onNodeWithText("加载更多").assertIsDisplayed()
        }
    }

    private class PausedBackfillThreadListRepository(
        private val forumBItemCount: Int,
    ) : ThreadListRepository {
        val loadMoreFids = CopyOnWriteArrayList<Int>()
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()

        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

        override suspend fun loadPage(
            query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override suspend fun refresh(
            query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult {
            val count = if (query.fid == 6) forumBItemCount else 30
            val base = if (query.fid == 2) 1000 else query.fid * 1000
            val summaries = (1..count).map { i ->
                val tid = (base + i).toString()
                ThreadSummary(tid, "测试帖子标题 $tid", null, null, false, false, false, "作者$i", "$i", null, "2026-11-25", "刚刚", "回复者$i", "${i * 3}", "${i * 20}", false, 2)
            }
            val items = summaries.map { ThreadListItem(it, false) }
            val stopReason = if (query.fid == 6) ThreadListBackfillStopReason.SAFETY_LIMIT_REACHED else ThreadListBackfillStopReason.TARGET_REACHED
            stateFor(query).value = ThreadListLoadState(
                query = query,
                items = items,
                fetchedPage = 1,
                lastPage = 5,
                hasMore = true,
                pagesFetchedInBatch = if (query.fid == 6) 20 else 1,
                meta = offlinePageMeta(),
                isLoading = false,
                stopReason = stopReason,
            )
            return ThreadListBatchResult(query, query.sortByPostTime == true, summaries, items, 1, 5, true, if (query.fid == 6) 20 else 1, offlinePageMeta(), stopReason = stopReason)
        }

        override suspend fun loadMore(
            query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult {
            loadMoreFids += query.fid
            val cur = stateFor(query).value
            val nextPage = cur.fetchedPage + 1
            val stopReason = if (query.fid == 6) ThreadListBackfillStopReason.SAFETY_LIMIT_REACHED else ThreadListBackfillStopReason.TARGET_REACHED
            stateFor(query).value = cur.copy(
                fetchedPage = nextPage,
                hasMore = true,
                isLoadingMore = false,
                stopReason = stopReason,
            )
            return ThreadListBatchResult(query, query.sortByPostTime == true, emptyList(), emptyList(), nextPage, 5, true, 20, offlinePageMeta(), stopReason = stopReason)
        }

        override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
        override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>): Flow<List<ThreadListItem>> =
            rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
    }

    private class GatedThreadListRepository(
        private val gatesByFid: Map<Int, CompletableDeferred<Unit>>,
    ) : ThreadListRepository {
        val refreshCalls = AtomicInteger(0)
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()

        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

        override suspend fun loadPage(
            query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override suspend fun refresh(
            query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult {
            refreshCalls.incrementAndGet()
            stateFor(query).update { it.copy(isLoading = true) }
            gatesByFid[query.fid]?.await()
            val base = if (query.fid == 2) 1000 else query.fid * 1000
            val summaries = (1..30).map { i ->
                val tid = (base + i).toString()
                ThreadSummary(tid, "测试帖子标题 $tid", null, null, false, false, false, "作者$i", "$i", null, "2026-11-25", "刚刚", "回复者$i", "${i * 3}", "${i * 20}", false, 2)
            }
            val items = summaries.map { ThreadListItem(it, false) }
            stateFor(query).value = ThreadListLoadState(query, items, 1, 3, true, 1, offlinePageMeta(), isLoading = false)
            return ThreadListBatchResult(query, query.sortByPostTime == true, summaries, items, 1, 3, true, 1, offlinePageMeta())
        }

        override suspend fun loadMore(
            query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
        override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>): Flow<List<ThreadListItem>> =
            rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
    }

    private class MultiPaneTestHarnessWithCustomRepo(
        private val customRepo: ThreadListRepository,
    ) {
        val settingsRepo = RecordingSettingsRepository()
        val authRepo = OfflineAuthRepository()
        val smsUnread = MutableStateFlow(0)
        val notifyUnread = MutableStateFlow(0)
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val searchRepo = OfflineSearchRepository()
        val detailRepo = OfflineThreadDetailRepository()
        val hostViewModel = NextAppHostViewModel(settingsRepo)
        val forumViewModel = ForumViewModel(
            customRepo,
            searchRepo,
            settingsRepo,
            authRepo,
            gateway,
            todayProvider = { LocalDate.of(2026, 11, 25) },
        )

        val vmFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }

        val parentOwner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
        }

        @Composable
        fun RenderRoot() {
            ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                    NextAppRoot(
                        settingsFlow = settingsRepo.settings,
                        currentAccountFlow = authRepo.currentAccount,
                        smsUnreadCountFlow = smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = hostViewModel,
                        forumViewModel = forumViewModel,
                    )
                }
            }
        }
    }

    private class ProbeBlacklistRepository : BlacklistRepository {
        private val blocked = MutableStateFlow<Set<String>>(emptySet())
        override val blockedUsernames: StateFlow<Set<String>> = blocked.asStateFlow()
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow<Long?>(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) =
            BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), isEmptyConfirmed = true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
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

    companion object {
        private const val TEST_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
