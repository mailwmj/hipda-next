package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassBlurActive
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.currentShellPaneLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U35 验收：单栏返回/进入动画的结束帧连续性（0.6.3「滑动返回时屏幕闪一下」）。
 *
 * 与 `SinglePaneWeChatTransitionTest` / `SinglePaneSwipeBackTest` 的几何断言分开建类：这里断言的是
 * **逐帧连续性**——退场页位移单调不减、提交等待帧不闪回旧页、可交互层玻璃不翻转、根玻璃源与
 * 修饰符链拓扑在过渡与静止之间不变，以及每帧的玻璃预算。
 *
 * 探针全部读取现成语义树（`HiGlassBlurActive` / `HiGlassMarker`）、`auditGlassModifiers` 与
 * `LayoutInfo.getModifierInfo()`，生产代码不为测试留钩子。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SinglePaneTransitionContinuityTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ============================================================================================
    // 探针
    // ============================================================================================

    /** 可见的退场顶页返回按钮：页面被容器裁到 0 宽后仍留在语义树里，必须按 bounds 过滤。 */
    private fun backButtonNodes(): List<SemanticsNode> = composeRule.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
    ).fetchSemanticsNodes().filter { it.boundsInRoot.width > 0f }

    /** 退场顶页是否仍挂载：帖子详情顶栏标题与论坛列表项同名，过渡期间该文案会出现两份。 */
    private fun exitingThreadPageMounted(): Boolean =
        composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().size > 1

    private fun glassNodes(): List<SemanticsNode> = composeRule.onAllNodes(
        SemanticsMatcher.keyIsDefined(HiGlassBlurActive),
        useUnmergedTree = true,
    ).fetchSemanticsNodes()

    private fun detailTopBarGlassNodes(): List<SemanticsNode> = composeRule.onAllNodes(
        SemanticsMatcher.keyIsDefined(HiGlassBlurActive) and hasAnyDescendant(hasContentDescription("返回")),
        useUnmergedTree = true,
    ).fetchSemanticsNodes()

    /**
     * 顶栏玻璃节点：静止态屏幕顶部只有一块玻璃。论坛顶栏（标题行 + 标签行）比帖子/短消息顶栏高，
     * 过渡期间两块顶栏玻璃的 y 都是 0，按静止态量到的高度区分（容器裁剪只影响宽度，不影响高度）。
     */
    private fun topGlassNodesAtHeight(height: Float): List<SemanticsNode> =
        glassNodes().filter { it.boundsInRoot.top == 0f && kotlin.math.abs(it.boundsInRoot.height - height) < 0.5f }

    private fun singleTopGlassHeight(): Float {
        val nodes = glassNodes().filter { it.boundsInRoot.top == 0f }
        assertEquals("静止态屏幕顶部应恰好只有一块玻璃，实际 ${nodes.map { it.boundsInRoot }}", 1, nodes.size)
        return nodes.single().boundsInRoot.height
    }

    private fun glassAudit(): GlassModifierAudit =
        auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)

    /** 验收 1f：每帧玻璃块数 ≤ 3、无嵌套 LayerBackdrop、LayerBackdrop ≤ 2。 */
    private fun assertFrameGlassBudget(frameLabel: String) {
        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        val audit = glassAudit()
        assertEquals(
            "$frameLabel: 过渡期间不得出现嵌套 LayerBackdrop（nested=${audit.nestedLayerBackdropCount}）",
            0,
            audit.nestedLayerBackdropCount,
        )
        assertTrue("$frameLabel: LayerBackdrop 挂载数不得超过 2（实际 ${audit.layerBackdropCount}）", audit.layerBackdropCount <= 2)
    }

    /** 从页面内容节点向上逐级记录 LayoutInfo 的修饰符链长度，用于判定结束帧前后图层拓扑是否变化。 */
    private fun ancestorModifierChain(node: SemanticsNode): List<Int> {
        val chain = mutableListOf<Int>()
        var info: LayoutInfo? = node.layoutInfo
        while (info != null) {
            chain += info.getModifierInfo().size
            info = info.parentInfo
        }
        return chain
    }

    private fun assertExitTranslationMonotonic(deltas: List<Float>, label: String) {
        for (index in 1 until deltas.size) {
            assertTrue(
                "$label：第 $index 帧退场页位移不得回退（${deltas[index - 1]} → ${deltas[index]}），逐帧位移=$deltas",
                deltas[index] >= deltas[index - 1] - 0.5f,
            )
        }
        val firstAdvanced = deltas.indexOfFirst { it > 0.2f * (deltas.maxOrNull() ?: 0f) }
        assertTrue(
            "$label：退场页一旦推进过就不许整屏闪回起点（出现回退帧即 0.6.3 的「闪一下」），逐帧位移=$deltas",
            firstAdvanced < 0 || deltas.drop(firstAdvanced).none { it <= 1f },
        )
    }

    // ============================================================================================
    // 裸容器夹具：组合读 composedAppState，宿主状态先落位、组合可晚一帧落位（复现 NextAppRoot 里 StateFlow 的一跳）
    // ============================================================================================

    private class BareContainerFixture(val harness: MultiPaneTestHarness) {
        val composedAppState = mutableStateOf(harness.hostViewModel.state.value)
        var dispatcher: OnBackPressedDispatcher? = null
    }

    private fun setBareContainer(fixture: BareContainerFixture) {
        composeRule.setContent {
            fixture.dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            HiTheme {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides fixture.harness.parentOwner) {
                        val appState = fixture.composedAppState.value
                        MultiPaneReadingContainer(
                            paneLayout = currentShellPaneLayout(leftCollapsedPref = false, hasDetailContent = appState.hasDetailContent),
                            appState = appState,
                            hostViewModel = fixture.harness.hostViewModel,
                            contentPadding = PaddingValues(),
                            persistedPaneSplit = PaneSplit.DEFAULT,
                            persistedMiddleWidthDp = null,
                            onPaneSplitChange = {},
                            onMiddleWidthChange = {},
                            forumSwitchStyle = ForumSwitchStyle.TABS,
                            onOpenSidebarDrawer = null,
                            slotHolder = rememberMultiPaneSlotHolder(fixture.harness.hostViewModel),
                            forumContent = { _, _, _ -> Box(Modifier.fillMaxSize()) { Text("落地页论坛列表") } },
                            detailContent = { args, _, _, _, _ -> Box(Modifier.fillMaxSize()) { Text("退场页帖子${args.tid}") } },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    /** 打开帖子并让组合追上宿主状态，停在二级页静止态。 */
    private fun BareContainerFixture.openThreadAndSync() {
        composeRule.runOnIdle { harness.hostViewModel.openThread(ThreadNavArgs("1001", "标题", 2)) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { composedAppState.value = harness.hostViewModel.state.value }
        composeRule.waitForIdle()
    }

    /** 跟手到 [progress]（与系统预测性返回手势同一条通道；松手初速度由 `SinglePaneWeChatTransitionTest` 的控制器用例覆盖）。 */
    private fun scrubTo(fixture: BareContainerFixture, progress: Float, rootWidth: Float) {
        val dispatcher = requireNotNull(fixture.dispatcher)
        dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
        dispatcher.dispatchOnBackProgressed(BackEventCompat(progress * rootWidth, 300f, progress, BackEventCompat.EDGE_LEFT))
    }

    private data class ExitTrace(
        val rootWidth: Float,
        val exitXs: List<Float>,
        val underlayPerFrame: List<Int>,
        val idleFrame: Int,
    )

    /**
     * 逐帧推进一次退场并采样：退场页可见位移（restX 归零后）、落地页层数、结束帧。
     *
     * [scrubProgress] 非空时先跟手到该进度并**推进一帧**（真机手势必然逐帧渲染；不推进的话组合相位根本没变，
     * 采样只会看到跟手前的静止画面），随后松手提交。
     * [landAppStateAfterFrame] 非空时在该帧之后才让组合落位 appState（A2 晚一帧）。
     */
    private fun collectExitFrames(
        fixture: BareContainerFixture,
        landAppStateAfterFrame: Int?,
        scrubProgress: Float? = null,
        release: () -> Unit,
    ): ExitTrace {
        val restX = composeRule.onNodeWithText("退场页帖子1001").fetchSemanticsNode().boundsInRoot.left
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val exitXs = mutableListOf<Float>()
        val underlayPerFrame = mutableListOf<Int>()
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            if (scrubProgress != null) {
                composeRule.runOnIdle { scrubTo(fixture, scrubProgress, rootWidth) }
                composeRule.mainClock.advanceTimeByFrame()
            }
            composeRule.runOnIdle { release() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                if (landAppStateAfterFrame != null && frame == landAppStateAfterFrame) {
                    composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
                }
                val exitNodes = composeRule.onAllNodesWithText("退场页帖子1001").fetchSemanticsNodes()
                if (exitNodes.isEmpty()) {
                    idleFrame = frame
                    assertTrue(
                        "退场结束帧必须已挂载落地页",
                        composeRule.onAllNodesWithText("落地页论坛列表").fetchSemanticsNodes().isNotEmpty(),
                    )
                    break
                }
                exitNodes.singleOrNull()?.takeIf { it.boundsInRoot.width > 0f }?.let { exitXs += it.boundsInRoot.left - restX }
                underlayPerFrame += composeRule.onAllNodesWithText("落地页论坛列表").fetchSemanticsNodes().size
                assertFrameGlassBudget("提交第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        return ExitTrace(rootWidth, exitXs, underlayPerFrame, idleFrame)
    }

    // ============================================================================================
    // 验收 1a（主路径）：系统返回键退场，退场页位移逐帧单调不减，不闪回旧页，出栈恰好 1 层
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun systemBackKey_exitTranslationNeverFallsBackAndPopsExactlyOneLayer() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val restX = backButtonNodes().single().boundsInRoot.left
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        val deltas = mutableListOf<Float>()
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                if (!exitingThreadPageMounted()) {
                    idleFrame = frame
                    break
                }
                val exiting = backButtonNodes()
                if (exiting.isNotEmpty()) deltas += exiting.single().boundsInRoot.left - restX
            }
            composeRule.mainClock.advanceTimeByFrame()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("退场必须在 40 帧内结束（已采样 ${deltas.size} 帧）", idleFrame > 0)
        assertTrue("退场末帧应推进到接近整屏宽（rootWidth=$rootWidth, 逐帧位移=$deltas）", deltas.last() > rootWidth * 0.9f)
        assertExitTranslationMonotonic(deltas, "系统返回键退场")
        assertTrue("退场结束后退场页不得重新挂载/重新出现", !exitingThreadPageMounted() && backButtonNodes().isEmpty())
        assertNull("退场结束应恰好出栈 1 层（关闭帖子回到论坛）", harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode()
    }

    // ============================================================================================
    // 验收 1a（A2 竞态）：appState 晚一帧落位时，提交帧不得闪回旧页、不得重新从 0 播放
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun committingFrame_appStateLandsOneFrameLate_keepsExitFrameAndNeverFlashesBack() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        val trace = collectExitFrames(fixture, landAppStateAfterFrame = 1, release = { requireNotNull(fixture.dispatcher).onBackPressed() })

        assertTrue("退场必须在 40 帧内结束（已采样 ${trace.exitXs.size} 帧）", trace.idleFrame > 0)
        assertTrue(
            "等待帧与整个退场期间必须同时挂载落地页（出现只有一层的帧即整屏闪回旧页），逐帧落地页层数=${trace.underlayPerFrame}",
            trace.underlayPerFrame.isNotEmpty() && trace.underlayPerFrame.all { it == 1 },
        )
        assertExitTranslationMonotonic(trace.exitXs, "appState 晚一帧落位的退场")
        assertTrue("退场必须推进到接近整屏宽（rootWidth=${trace.rootWidth}, 逐帧位移=${trace.exitXs}）", trace.exitXs.last() > trace.rootWidth * 0.9f)
        assertNull("退场结束应恰好出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, fixture.harness.hostViewModel.state.value.selectedDestination)
    }

    // ============================================================================================
    // 修改轮 B2-1：跟手半程（0.5）松手 + appState 晚一帧 —— 起始进度保留，不得从 0 重播
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun scrubReleaseAtHalf_withLaggedAppState_keepsReleasedProgressAndNeverReplays() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        val trace = collectExitFrames(
            fixture,
            landAppStateAfterFrame = 2,
            scrubProgress = 0.5f,
            release = { requireNotNull(fixture.dispatcher).onBackPressed() },
        )
        val rootWidth = trace.rootWidth

        assertTrue("退场必须在 40 帧内结束（已采样 ${trace.exitXs.size} 帧）", trace.idleFrame > 0)
        assertTrue("跟手半程松手后必须有可见的退场帧（采样=${trace.exitXs}）", trace.exitXs.isNotEmpty())
        assertTrue(
            "首帧位移必须不小于松手时的 0.5 屏宽（掉回 0 即 resetImmediate/从 0 重播），采样=${trace.exitXs}",
            trace.exitXs.first() >= rootWidth * 0.5f - 2f,
        )
        assertExitTranslationMonotonic(trace.exitXs, "跟手半程松手")
        assertTrue(
            "等待帧与整个退场期间必须同时挂载落地页，逐帧落地页层数=${trace.underlayPerFrame}",
            trace.underlayPerFrame.isNotEmpty() && trace.underlayPerFrame.all { it == 1 },
        )
        assertTrue("退场必须推进到接近整屏宽（逐帧位移=${trace.exitXs}）", trace.exitXs.last() > rootWidth * 0.9f)
        assertNull("退场结束应恰好出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)
    }

    // ============================================================================================
    // 修改轮 B1：跟手拖满 1.0 再松手，退场页已在屏外，绝不能被 pendingTransition 拉回屏内重播
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun scrubReleaseAtFullProgress_withSyncedAppState_neverPullsExitingPageBackOnScreen() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val restX = backButtonNodes().single().boundsInRoot.left
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        val visibleExitXs = mutableListOf<Float>()
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                val d = requireNotNull(dispatcher)
                d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(rootWidth, 300f, 1f, BackEventCompat.EDGE_LEFT))
            }
            // 跟手相位先真正渲染一帧（真机手势必然逐帧），再松手
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                if (!exitingThreadPageMounted()) {
                    idleFrame = frame
                    break
                }
                backButtonNodes().firstOrNull()?.let { visibleExitXs += it.boundsInRoot.left - restX }
                assertFrameGlassBudget("拖满松手第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("退场必须在 40 帧内结束（帧=$idleFrame）", idleFrame > 0)
        assertTrue(
            "拖满 1.0 松手后退场页必须一直留在屏外，任何可见帧都说明被从 0 拉回重播（采样=$visibleExitXs, rootWidth=$rootWidth）",
            visibleExitXs.none { it < rootWidth * 0.9f },
        )
        assertNull("退场结束应恰好出栈 1 层", harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun scrubReleaseAtFullProgress_withLaggedAppState_neverPullsExitingPageBackOnScreen() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        val trace = collectExitFrames(
            fixture,
            landAppStateAfterFrame = 2,
            scrubProgress = 1f,
            release = { requireNotNull(fixture.dispatcher).onBackPressed() },
        )
        val rootWidth = trace.rootWidth

        assertTrue("退场必须在 40 帧内结束（帧=${trace.idleFrame}）", trace.idleFrame > 0)
        assertTrue(
            "拖满 1.0 松手后（appState 晚一帧）退场页必须一直留在屏外，任何可见帧都说明被从 0 拉回重播" +
                "（采样=${trace.exitXs}, rootWidth=${trace.rootWidth}）",
            trace.exitXs.none { it < trace.rootWidth * 0.9f },
        )
        assertTrue(
            "落地页必须全程挂载，逐帧层数=${trace.underlayPerFrame}",
            trace.underlayPerFrame.isNotEmpty() && trace.underlayPerFrame.all { it == 1 },
        )
        assertNull("退场结束应恰好出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)
    }

    // ============================================================================================
    // 验收 1b：帖子 → 论坛（系统返回键），论坛顶栏玻璃从第 1 帧到结束后第一个 Idle 帧全程实时模糊
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun backToForum_forumTopBarGlassStaysLiveFromFirstFrameToIdle() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        val forumTopBarHeight = singleTopGlassHeight()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        val frames = mutableListOf<String>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val forumTopBar = topGlassNodesAtHeight(forumTopBarHeight)
                assertTrue("第 $frame 帧应挂载论坛顶栏玻璃", forumTopBar.isNotEmpty())
                frames += "$frame:${forumTopBar.map { it.config[HiGlassBlurActive] }}"
                assertTrue("第 $frame 帧论坛顶栏玻璃必须实时模糊（逐帧=$frames）", forumTopBar.all { it.config[HiGlassBlurActive] })
                assertFrameGlassBudget("返回论坛第 $frame 帧")
                if (!exitingThreadPageMounted()) break
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertEquals(
            "结束后 Idle 帧论坛顶栏必须仍为实时模糊",
            true,
            topGlassNodesAtHeight(forumTopBarHeight).single().config[HiGlassBlurActive],
        )
    }

    // ============================================================================================
    // 验收 1c：短消息对话 → 消息根页，根页 LayerBackdrop 从提交第 1 帧到 Idle 全程挂载不变
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun backToMessagesRoot_rootLayerBackdropStaysMountedFromFirstFrame() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Messages) }
        composeRule.waitForIdle()
        val rootIdleBackdrops = glassAudit().layerBackdropCount
        assertTrue("消息根页静止态应挂载 ≥1 个 LayerBackdrop（实际 $rootIdleBackdrops）", rootIdleBackdrops >= 1)
        composeRule.runOnIdle { harness.hostViewModel.openSmsConversation(SmsConversationArgs(uid = "88", username = "老友")) }
        composeRule.waitForIdle()

        val perFrame = mutableListOf<Int>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            repeat(24) { index ->
                composeRule.mainClock.advanceTimeByFrame()
                perFrame += glassAudit().layerBackdropCount
                assertFrameGlassBudget("返回消息根页第 ${index + 1} 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("结束后 Idle 帧根页 LayerBackdrop 应与静止态一致", rootIdleBackdrops, glassAudit().layerBackdropCount)
        // 第 1 帧允许尚未挂载：壳层胶囊在同一帧才首次 acquireSourceDemand；从第 2 帧起必须与静止态完全一致
        assertTrue(
            "消息根页 LayerBackdrop 从提交第 2 帧到 Idle 必须全程挂载不变（逐帧=$perFrame）",
            perFrame.size > 2 && perFrame.drop(1).all { it == rootIdleBackdrops },
        )
        assertNull("退场结束应回到消息根页", harness.hostViewModel.state.value.selectedSmsConversation)
    }

    // ============================================================================================
    // 验收 1d（防回归）：打开帖子（Entering）时新页玻璃全程不翻转
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun openThread_enteringDetailGlassNeverFlips() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        val frames = mutableListOf<String>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            var frame = 0
            while (frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val detailTopBar = detailTopBarGlassNodes()
                assertTrue("进入第 $frame 帧应挂载新页顶栏玻璃", detailTopBar.isNotEmpty())
                frames += "$frame:${detailTopBar.map { it.config[HiGlassBlurActive] }}"
                assertTrue("进入第 $frame 帧新页顶栏玻璃必须保持实时模糊（逐帧=$frames）", detailTopBar.all { it.config[HiGlassBlurActive] })
                assertFrameGlassBudget("进入帖子第 $frame 帧")
                if (frame >= 20) break
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue("落地后新页顶栏玻璃仍实时模糊", detailTopBarGlassNodes().single().config[HiGlassBlurActive])
    }

    // ============================================================================================
    // 验收 1e（Committing）：退场最后一帧与第一个 Idle 帧之间页面祖先修饰符链结构不变
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun committingLastFrame_andFirstIdleFrame_keepSameLayerModifierChain() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        val chains = mutableListOf<List<Int>>()
        val midTransitionChain: List<Int>
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val listItem = composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes()
                assertTrue("论坛列表必须全程挂载（第 $frame 帧）", listItem.isNotEmpty())
                chains += ancestorModifierChain(listItem.single())
                if (!exitingThreadPageMounted()) break
            }
            midTransitionChain = chains[chains.size / 2]
            composeRule.mainClock.advanceTimeByFrame()
            chains += ancestorModifierChain(composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().single())
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        val firstIdle = chains.size - 2
        val lastTransition = chains.size - 3
        assertTrue("应采样到至少 3 帧（实际 ${chains.size}）", firstIdle >= 1)
        assertEquals(
            "退场最后一帧与第一个 Idle 帧的图层修饰符链必须一致（否则结束帧 RenderNode 拓扑跳变）：" +
                "最后一帧=${chains[lastTransition]}，Idle帧=${chains[firstIdle]}",
            chains[firstIdle],
            chains[lastTransition],
        )
        assertEquals(
            "退场中途帧与 Idle 帧的图层修饰符链也应一致（静止时挂同一组节点、取值为恒等）：" +
                "中途帧=$midTransitionChain，Idle帧=${chains[firstIdle]}",
            chains[firstIdle],
            midTransitionChain,
        )
        assertEquals(
            "相邻 Idle 帧自身的修饰符链必须稳定（探针自检）：${chains[firstIdle]} vs ${chains[firstIdle + 1]}",
            chains[firstIdle],
            chains[firstIdle + 1],
        )
    }

    // ============================================================================================
    // 验收 1e（Entering）：进入过渡帧与静止帧的修饰符链结构不变（新页由顶页变下层页也不换链）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun enteringTransitionFrame_andIdleFrame_keepSameLayerModifierChain() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        lateinit var transitionChain: List<Int>
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            repeat(6) { composeRule.mainClock.advanceTimeByFrame() }
            val backNode = backButtonNodes().single()
            assertTrue("采样帧必须仍在进入过程中（新页 x=${backNode.boundsInRoot.left}）", backNode.boundsInRoot.left > 20f)
            transitionChain = ancestorModifierChain(backNode)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        val idleChain = ancestorModifierChain(backButtonNodes().single())
        assertEquals(
            "进入过渡帧与静止帧的图层修饰符链必须一致：过渡=$transitionChain，静止=$idleChain",
            idleChain,
            transitionChain,
        )
    }
}
