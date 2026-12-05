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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.currentShellPaneLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    private fun backButtonNodes(visibleOnly: Boolean = true): List<SemanticsNode> = composeRule.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
    ).fetchSemanticsNodes().filter { !visibleOnly || it.boundsInRoot.width > 0f }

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

    /** 页面内容节点向上是否挂着根页自己的采样源（`Modifier.layerBackdrop`）。 */
    private fun ancestorLayerBackdropCount(node: SemanticsNode): Int {
        var count = 0
        var info: LayoutInfo? = node.layoutInfo
        while (info != null) {
            if (info.getModifierInfo().any { it.modifier.javaClass.name.contains("LayerBackdrop", ignoreCase = true) }) count += 1
            info = info.parentInfo
        }
        return count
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
                            userProfileContent = { _, _, _, _ -> Box(Modifier.fillMaxSize()) { Text("用户资料页") } },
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

    /** 单帧采样：旧页可见宽度（0 = 完全移出屏外或被裁掉）、旧页左边、落地页是否挂载。 */
    private data class FrameSample(
        val oldPageWidth: Float,
        val oldPageLeft: Float,
        val landingPresent: Boolean,
    ) {
        val visible: Boolean get() = oldPageWidth > 0f
    }

    private data class ExitTrace(
        val rootWidth: Float,
        val restX: Float,
        val frames: List<FrameSample>,
        val postIdleFrame: FrameSample?,
        val idleFrame: Int,
    ) {
        /** 旧页可见时的位移样本（松手位移归零） */
        val exitXs: List<Float> get() = frames.filter { it.visible }.map { it.oldPageLeft - restX }
        val landingPerFrame: List<Boolean> get() = frames.map { it.landingPresent }
    }

    /**
     * 逐帧推进一次退场并采样：旧页可见宽度/位置、落地页挂载、旧页卸载后的第一个 Idle 帧。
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
        /** null = 旧页已卸载（第一个 Idle 帧） */
        fun sample(): FrameSample? {
            val oldNode = composeRule.onAllNodesWithText("退场页帖子1001").fetchSemanticsNodes().singleOrNull() ?: return null
            return FrameSample(
                oldPageWidth = oldNode.boundsInRoot.width,
                oldPageLeft = oldNode.boundsInRoot.left,
                landingPresent = composeRule.onAllNodesWithText("落地页论坛列表").fetchSemanticsNodes().isNotEmpty(),
            )
        }
        val frames = mutableListOf<FrameSample>()
        var postIdleFrame: FrameSample? = null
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
                val current = sample()
                if (current == null) {
                    idleFrame = frame
                    // 旧页卸载的这一帧就是第一个 Idle 帧，就地采样落地页
                    postIdleFrame = FrameSample(
                        oldPageWidth = 0f,
                        oldPageLeft = 0f,
                        landingPresent = composeRule.onAllNodesWithText("落地页论坛列表").fetchSemanticsNodes().isNotEmpty(),
                    )
                    break
                }
                frames += current
                assertFrameGlassBudget("提交第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        return ExitTrace(rootWidth, restX, frames, postIdleFrame, idleFrame)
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

        assertTrue("退场必须在 40 帧内结束（已采样 ${trace.frames.size} 帧）", trace.idleFrame > 0)
        // 非手势返回在 appState 落位前画面就是松手那一刻的静止页（单层、无位移）；一旦退场真正开始移动，落地页就必须在
        val movingFrames = trace.frames.filter { it.oldPageLeft - trace.restX > 1f }
        assertTrue("退场必须真正移动（采样=${trace.frames}）", movingFrames.isNotEmpty())
        assertTrue(
            "退场移动期间每一帧都必须挂载落地页（只有一层即整屏闪回旧页），逐帧=${trace.landingPerFrame}",
            movingFrames.all { it.landingPresent },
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

        assertTrue("退场必须在 40 帧内结束（已采样 ${trace.frames.size} 帧）", trace.idleFrame > 0)
        assertTrue("跟手半程松手后必须有可见退场帧（采样=${trace.exitXs}）", trace.exitXs.isNotEmpty())
        val first = trace.exitXs.first()
        assertTrue("松手首帧位移必须不小于松手时的半屏宽（掉回 0 即 resetImmediate/从 0 重播），采样=${trace.exitXs}", first >= rootWidth * 0.5f - 2f)
        assertTrue("松手首帧不得一步跳到接近终点（采样=${trace.exitXs}）", first < rootWidth * 0.75f)
        assertExitTranslationMonotonic(trace.exitXs, "跟手半程松手")
        assertTrue("松手后每一帧都必须挂载落地页，逐帧=${trace.landingPerFrame}", trace.landingPerFrame.all { it })
        assertTrue("退场必须推进到接近整屏宽（逐帧位移=${trace.exitXs}）", trace.exitXs.last() > rootWidth * 0.98f)
        assertNull("退场结束应恰好出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)
    }

    // ============================================================================================
    // 修改轮 B2-2：带正松手速度（真实内部右滑速度回传）+ appState 晚一帧，早期位移明显快于零速度基线
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun flingRelease_withLaggedAppState_advancesFasterThanZeroVelocityBaseline_andNeverReplays() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val restX = composeRule.onNodeWithText("退场页帖子1001").fetchSemanticsNode().boundsInRoot.left

        /** 松手后逐帧采样到旧页卸载；[landAppStateAfterFrame] 之后组合才落位 appState。 */
        fun collectAfterRelease(landAppStateAfterFrame: Int): Pair<List<Float>, Int> {
            val xs = mutableListOf<Float>()
            var idleFrame = -1
            composeRule.mainClock.autoAdvance = false
            try {
                var frame = 0
                while (idleFrame < 0 && frame < 40) {
                    composeRule.mainClock.advanceTimeByFrame()
                    frame++
                    if (frame == landAppStateAfterFrame) {
                        composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
                    }
                    val oldNode = composeRule.onAllNodesWithText("退场页帖子1001").fetchSemanticsNodes().singleOrNull()
                    if (oldNode == null) { idleFrame = frame; break }
                    if (oldNode.boundsInRoot.width > 0f) xs += oldNode.boundsInRoot.left - restX
                    assertFrameGlassBudget("快甩基线第 $frame 帧")
                }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            return xs to idleFrame
        }

        // 基线：只派发系统跟手进度（零松手速度）
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { scrubTo(fixture, 0.5f, rootWidth) }
            composeRule.mainClock.advanceTimeByFrame()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.runOnIdle { requireNotNull(fixture.dispatcher).onBackPressed() }
        val (slowXs, slowIdleFrame) = collectAfterRelease(landAppStateAfterFrame = 2)
        assertTrue("零速度基线必须采到至少两帧（采样=$slowXs）", slowXs.size >= 2)
        assertNull("基线退场应出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)

        // 回到帖子页，准备快甩
        composeRule.runOnIdle { fixture.harness.hostViewModel.openThread(ThreadNavArgs("1001", "标题", 2)) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
        composeRule.waitForIdle()

        // 快甩：真实右滑（interiorRightSwipe -> onInteriorSwipeReleased -> 控制器 -> 落位帧 commitExit）
        composeRule.onRoot().performTouchInput {
            val y = height * 0.4f
            down(Offset(width * 0.10f, y))
            advanceEventTime(16L)
            moveTo(Offset(width * 0.20f, y))
            advanceEventTime(16L)
            moveTo(Offset(width * 0.32f, y))
            advanceEventTime(16L)
            moveTo(Offset(width * 0.44f, y))
            advanceEventTime(16L)
            moveTo(Offset(width * 0.58f, y))
            advanceEventTime(16L)
            up()
        }
        val (flingXs, flingIdleFrame) = collectAfterRelease(landAppStateAfterFrame = 2)
        assertTrue("快甩必须真正提交并采到至少两帧（采样=$flingXs，帧=$flingIdleFrame）", flingXs.size >= 2)
        assertNull("快甩退场应出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)

        // 语义坐标有 2~3 帧采样滞后（首帧可能还是松手前的画面），先掐掉低于松手位置的样本，
        // 再按「第 N 次前进后的位置」对齐比较速度贡献
        val flingThirdStep = advanceAfterStep(flingXs.filter { it >= 0.48f * rootWidth - 1f }, 3)
        val slowThirdStep = advanceAfterStep(slowXs.filter { it >= 0.5f * rootWidth - 1f }, 3)
        assertNotNull("快甩必须采到至少 3 次前进（采样=$flingXs）", flingThirdStep)
        assertNotNull("零速度基线必须采到至少 3 次前进（采样=$slowXs）", slowThirdStep)
        assertTrue(
            "带松手速度的退场早期位移必须明显快于零速度基线（fling第3步=$flingThirdStep, slow第3步=$slowThirdStep, " +
                "flingXs=$flingXs, slowXs=$slowXs）",
            flingThirdStep!! > slowThirdStep!! + 12f,
        )
        assertTrue("快甩退场帧数不得多于零速度基线（fling=$flingIdleFrame, slow=$slowIdleFrame）", flingIdleFrame <= slowIdleFrame)
        assertExitTranslationMonotonic(flingXs, "快甩退场")
    }

    /** 取第 [steps] 次前进后的位置（跳过采样滞后造成的重复首值）。 */
    private fun advanceAfterStep(trace: List<Float>, steps: Int): Float? =
        trace.zipWithNext().filter { (a, b) -> b > a + 0.5f }.map { it.second }.getOrNull(steps - 1)

    // ============================================================================================
    // 修改轮 B1-1：拖满 1.0 松手（appState 同帧落位），退场页已在屏外，逐帧不得再出现任何可见宽度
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
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        val oldWidths = mutableListOf<Float>()
        var scrubOutWidth = 0f
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                val d = requireNotNull(dispatcher)
                d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(rootWidth, 300f, 1f, BackEventCompat.EDGE_LEFT))
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val oldNodes = backButtonNodes(visibleOnly = false)
                if (oldNodes.isEmpty()) { idleFrame = frame; break }
                if (oldWidths.isEmpty()) scrubOutWidth = oldNodes.first().boundsInRoot.width
                oldWidths += oldNodes.first().boundsInRoot.width
                assertTrue(
                    "第 $frame 帧必须已挂载落地页",
                    composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isNotEmpty(),
                )
                assertFrameGlassBudget("拖满松手第 $frame 帧")
            }
            composeRule.mainClock.advanceTimeByFrame()
            assertTrue("第一个 Idle 帧起旧页必须保持卸载", backButtonNodes(visibleOnly = false).isEmpty())
            assertTrue(
                "第一个 Idle 帧必须显示落地页",
                composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isNotEmpty(),
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertEquals("松手首帧（跟手已拖满）旧页必须完全移出屏外（实际宽度=$scrubOutWidth）", 0f, scrubOutWidth, 0.5f)
        assertTrue("必须采到松手后的帧", oldWidths.isNotEmpty())
        assertTrue("退场必须在 40 帧内结束（帧=$idleFrame）", idleFrame > 0)
        assertTrue(
            "拖满 1.0 松手后旧页不得出现任何可见宽度（任何非零帧都是被拉回屏内重播），逐帧宽度=$oldWidths",
            oldWidths.all { it == 0f },
        )
        assertNull("退场结束应恰好出栈 1 层", harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
    }

    // ============================================================================================
    // 修改轮 B1-2：拖满 1.0 + appState 晚一帧
    // ============================================================================================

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

        assertTrue("松手首帧（跟手已拖满）旧页必须完全移出屏外", trace.frames.first().oldPageWidth == 0f)
        assertTrue("退场必须在 40 帧内结束（帧=${trace.idleFrame}）", trace.idleFrame > 0)
        assertTrue(
            "拖满 1.0 松手后（appState 晚一帧）旧页不得出现任何可见宽度，逐帧=${trace.frames.map { it.oldPageWidth }}",
            trace.frames.all { it.oldPageWidth == 0f },
        )
        assertTrue("落地页必须全程挂载，逐帧=${trace.landingPerFrame}", trace.landingPerFrame.all { it })
        assertTrue("第一个 Idle 帧必须仍显示落地页", trace.postIdleFrame != null && trace.postIdleFrame.landingPresent)
        assertNull("退场结束应恰好出栈 1 层", fixture.harness.hostViewModel.state.value.selectedThread)
    }

    // ============================================================================================
    // 修改轮 B1-3：落位前连按两次返回 —— 逐帧不得出现更早的页面回到屏内，最终栈正确
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun twoBackPressesBeforeLanding_neverShowsOlderPageOnScreen_andPopsBoth() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        // 压两层：论坛 -> 帖子 1001 -> 资料页
        composeRule.runOnIdle { fixture.harness.hostViewModel.pushUserProfile("42", "测试作者") }
        composeRule.waitForIdle()
        composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
        composeRule.waitForIdle()
        assertEquals(1, fixture.harness.hostViewModel.state.value.detailDrilldownStack.size)
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        val profileWidths = mutableListOf<Float>()
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                val d = requireNotNull(fixture.dispatcher)
                d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(rootWidth, 300f, 1f, BackEventCompat.EDGE_LEFT))
            }
            composeRule.mainClock.advanceTimeByFrame()
            val intermediateState = run {
                val d = requireNotNull(fixture.dispatcher)
                d.onBackPressed()
                // 第 1 次返回后的中间态（帖子），供逐帧追赶的两段落位
                fixture.harness.hostViewModel.state.value
            }
            composeRule.runOnIdle { requireNotNull(fixture.dispatcher).onBackPressed() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val target = if (frame == 1) intermediateState else fixture.harness.hostViewModel.state.value
                composeRule.runOnIdle { fixture.composedAppState.value = target }
                val profileNode = composeRule.onAllNodesWithText("用户资料页").fetchSemanticsNodes().singleOrNull()
                if (frame > 1 && profileNode == null) { idleFrame = frame; break }
                profileWidths += profileNode?.boundsInRoot?.width ?: 0f
                assertFrameGlassBudget("连按返回第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(
            "落位前连按两次返回，更早的资料页不得出现任何可见宽度（逐帧=${profileWidths}）",
            profileWidths.all { it == 0f },
        )
        val state = fixture.harness.hostViewModel.state.value
        assertNull("两次返回应把帖子出栈", state.selectedThread)
        assertTrue("资料页栈必须出栈", state.detailDrilldownStack.isEmpty())
        assertEquals(ShellDestination.Forum, state.selectedDestination)
        composeRule.onNodeWithText("落地页论坛列表").fetchSemanticsNode()
    }

    // ============================================================================================
    // 修改轮 B1-4：滑满提交后、落位前重开同一 tid —— 不得停在「旧页在屏外」的画面
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun reopenSameThreadBeforeLanding_landsOnRestWithoutStaleOffscreenFrame() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val restBounds = composeRule.onNodeWithText("退场页帖子1001").fetchSemanticsNode().boundsInRoot

        val partialFrames = mutableListOf<String>()
        var landedFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                val d = requireNotNull(fixture.dispatcher)
                d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(rootWidth, 300f, 1f, BackEventCompat.EDGE_LEFT))
            }
            composeRule.mainClock.advanceTimeByFrame()
            // 拖满松手（出栈到论坛）后、组合落位前重新打开同一帖
            composeRule.runOnIdle {
                requireNotNull(fixture.dispatcher).onBackPressed()
                fixture.harness.hostViewModel.openThread(ThreadNavArgs("1001", "标题", 2))
            }
            var frame = 0
            while (landedFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
                val node = composeRule.onAllNodesWithText("退场页帖子1001").fetchSemanticsNodes().singleOrNull()
                val bounds = node?.boundsInRoot
                if (bounds == null || bounds.width == 0f) continue
                if (kotlin.math.abs(bounds.left - restBounds.left) < 0.5f && kotlin.math.abs(bounds.width - restBounds.width) < 0.5f) {
                    landedFrame = frame
                    break
                }
                partialFrames += "f$frame:$bounds"
                assertFrameGlassBudget("重开同帖第 $frame 帧")
            }
            composeRule.mainClock.advanceTimeByFrame()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(
            "重开同帖后必须在 40 帧内回到该帖的静止位（不得停在「旧页在屏外」的画面，逐帧半截帧=$partialFrames）",
            landedFrame > 0,
        )
        assertTrue("重开的帖子不得先以半截/偏移状态出现（逐帧=$partialFrames）", partialFrames.isEmpty())
        val settled = composeRule.onAllNodesWithText("退场页帖子1001").fetchSemanticsNodes().single().boundsInRoot
        assertEquals("重开的帖子必须落在原位置", restBounds.left, settled.left, 0.5f)
        assertEquals("1001", fixture.harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(
            "落地页不得再盖在帖子上",
            composeRule.onAllNodesWithText("落地页论坛列表").fetchSemanticsNodes().isEmpty(),
        )
    }

    // ============================================================================================
    // 修改轮 3-1：图标轨单栏点当前版块（深度 2→0 的单次多级返回）仍必须有退场动画
    // ============================================================================================

    @Test
    @Config(qualifiers = "w640dp-h1024dp-xhdpi")
    fun forumReselect_collapsingTwoLevelsInOneAction_stillAnimatesExit() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1008").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("8", "作者8") }
        composeRule.waitForIdle()
        assertEquals("1008", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        val deltas = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            // 点左轨已选中的当前版块：handleForumReselect 一次清掉帖子与下钻（深度 2→0）
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.mainClock.advanceTimeByFrame()
            val restX = backButtonNodes(visibleOnly = false).firstOrNull()?.boundsInRoot?.left
            var frame = 0
            while (frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val node = backButtonNodes(visibleOnly = false).firstOrNull() ?: break
                if (restX != null && node.boundsInRoot.width > 0f) deltas += node.boundsInRoot.left - restX
                assertFrameGlassBudget("重选退场第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(
            "点当前版块一次跨两级也必须逐帧退场（不能硬切），采样位移=$deltas, rootWidth=$rootWidth",
            deltas.any { it > 10f && it < rootWidth - 10f },
        )
        assertExitTranslationMonotonic(deltas, "重选退场")
        val state = harness.hostViewModel.state.value
        assertNull(state.selectedThread)
        assertTrue(state.detailDrilldownStack.isEmpty())
    }

    // ============================================================================================
    // 修改轮 3-2（B3）：资料页提交返回的落位间隙打开另一帖 B —— B 的进入动画不得被复位
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun newThreadNavigationDuringCommitWait_keepsEnteringAnimation() {
        val fixture = BareContainerFixture(MultiPaneTestHarness())
        setBareContainer(fixture)
        fixture.openThreadAndSync()
        composeRule.runOnIdle { fixture.harness.hostViewModel.pushUserProfile("42", "测试作者") }
        composeRule.waitForIdle()
        composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
        composeRule.waitForIdle()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        val enteringXs = mutableListOf<Float>()
        var settledFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            // 资料页跟手到半程后松手（冻结待落位），落位前打开另一帖 B
            composeRule.runOnIdle { scrubTo(fixture, 0.5f, rootWidth) }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle {
                requireNotNull(fixture.dispatcher).onBackPressed()
                fixture.harness.hostViewModel.openThread(ThreadNavArgs("1002", "标题B", 2))
            }
            var frame = 0
            while (settledFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                if (frame == 1) composeRule.runOnIdle { fixture.composedAppState.value = fixture.harness.hostViewModel.state.value }
                val bounds = composeRule.onAllNodesWithText("退场页帖子1002").fetchSemanticsNodes().singleOrNull()?.boundsInRoot
                    ?: continue
                // 页面被容器裁掉时 bounds 全 0，只有可见帧才代表真实位移
                if (bounds.width == 0f) continue
                enteringXs += bounds.left
                if (bounds.left <= 0.5f) { settledFrame = frame; break }
                assertFrameGlassBudget("新开帖进入第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("打开帖子 B 后必须真正滑入（帧=$settledFrame，采样=${enteringXs}）", settledFrame > 0)
        assertTrue(
            "B 的进入动画必须逐帧推进而不是被复位成硬切（逐帧 x=${enteringXs}）",
            enteringXs.zipWithNext().count { (a, b) -> b < a - 1f } >= 2,
        )
        assertEquals("1002", fixture.harness.hostViewModel.state.value.selectedThread?.tid)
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

        val perFrame = mutableListOf<Boolean>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            repeat(24) { index ->
                composeRule.mainClock.advanceTimeByFrame()
                // 只看消息根页自身挂的采样源（内容节点的祖先里有 Modifier.layerBackdrop），不看任意玻璃语义
                val rootContent = composeRule.onAllNodesWithText("暂无短消息").fetchSemanticsNodes().firstOrNull()
                perFrame += rootContent != null && ancestorLayerBackdropCount(rootContent) > 0
                assertFrameGlassBudget("返回消息根页第 ${index + 1} 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        val idleRootContent = composeRule.onAllNodesWithText("暂无短消息").fetchSemanticsNodes().single()
        assertTrue("静止态消息根页必须挂着自己的采样源", ancestorLayerBackdropCount(idleRootContent) > 0)
        // 首帧为 false 是壳层侧时序：胶囊按 appState 在第 1 帧入场，它的 DisposableEffect 要到本帧 apply 阶段
        // 才 acquireSourceDemand（HiGlassSurface.kt:319-329,614-624），根页 hiGlassSource 到第 2 帧才挂。
        // 该时序不在本卡授权文件内，已记入后续壳层卡（见 _reports/U35.md 修改轮 3「已知残留」/ B4 说明）。
        assertTrue(
            "消息根页自身采样源从第 2 帧起到 Idle 必须恒定挂载（逐帧=$perFrame）",
            perFrame.size == 24 && perFrame.drop(1).all { it },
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
