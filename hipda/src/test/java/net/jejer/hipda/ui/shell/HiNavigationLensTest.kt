package net.jejer.hipda.ui.shell

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.auditGlassModifiers
import net.jejer.hipda.feature.app.verticalHingeLayoutInfo
import net.jejer.hipda.feature.app.withWindowLayoutFlow
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.routing.DeepLinkTarget
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.GlassDegradationReason
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.LocalHiGlassSuspended
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.hiGlassSource
import net.jejer.hipda.ui.designsystem.glass.rememberHiGlassState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HiNavigationLensTest {
    private var selected by mutableStateOf(ShellDestination.Forum)
    private val selections = mutableListOf<ShellDestination>()
    private var compact by mutableStateOf(false)
    private var observedPrimary = Color.Unspecified
    private val pillTag get() = if (compact) HiShellTestTags.CompactPill else HiShellTestTags.BottomPill

    @Test
    fun bottomPill_expandsBeyondBothEdges_andReturnsToIdenticalPixels() =
        withAnimatorDurationScale(1f) { verifyExpansion() }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun compactPill_expandsBeyondBothEdges_andReturnsToIdenticalPixels() =
        withAnimatorDurationScale(1f) {
            compact = true
            verifyExpansion()
        }

    @Test
    fun tapOnSearch_movesMonotonically_andCommitsExactlyOnce() = withAnimatorDurationScale(1f) {
        showPill()
        assertNull(lensBounds())
        val search = tabBounds(ShellDestination.Search).center.x
        val forum = tabBounds(ShellDestination.Forum).center.x
        val press = localTabCenter(ShellDestination.Search)
        mainClock.autoAdvance = false
        pill().performTouchInput { down(press) }
        val centers = buildList {
            repeat(18) {
                mainClock.advanceTimeByFrame()
                lensBounds()?.let { add(it.center.x) }
            }
        }
        assertTrue("按住搜索时必须经过多个透镜位置，实际 $centers", centers.distinct().size >= 4)
        assertTrue(centers.first() in forum..search && centers.first() < search - 5f)
        assertTrue(centers.zipWithNext().all { (a, b) -> b >= a - 0.5f && b <= search + 0.5f })
        assertEquals(search, centers.last(), 1f)
        assertEquals(emptyList<ShellDestination>(), selections)
        pill().performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(listOf(ShellDestination.Search), selections)
        assertNull(lensBounds())
        assertEquals(search, onNodeWithTag(HiShellTestTags.SelectionIndicator).fetchSemanticsNode().boundsInRoot.center.x, 1f)
    }

    @Test
    fun bottomPill_dragCommitsAndVerticalEscapeCancels() =
        withAnimatorDurationScale(1f) { verifyDragAndCancel() }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun compactPill_dragAndSamplingUseUnequalCellGeometry() = withAnimatorDurationScale(1f) {
        compact = true
        verifyDragAndCancel()
    }

    @Test
    fun speedDeformation_isSymmetric_andNeverTallerThanHeldLens() = withAnimatorDurationScale(1f) {
        showPill()
        val center = localTabCenter(ShellDestination.Messages)
        val step = with(density) { 12.dp.toPx() }
        val held = mutableListOf<Rect>()
        val moving = mutableListOf<Rect>()
        for (direction in listOf(1, -1)) {
            val start = center - Offset(direction * step * 4, 0f)
            pill().performTouchInput { down(start) }
            waitForIdle()
            held += requireLens()
            mainClock.autoAdvance = false
            pill().performTouchInput {
                repeat(4) { moveBy(Offset(direction * step, 0f), delayMillis = 12) }
            }
            repeat(4) { mainClock.advanceTimeByFrame() }
            moving += requireLens()
            pill().performTouchInput { cancel() }
            mainClock.autoAdvance = true
            waitForIdle()
        }
        assertTrue("拖动必须使透镜横向变宽", moving[0].width > held[0].width)
        for (i in moving.indices) assertTrue(moving[i].height <= held[i].height + 0.1f)
        assertEquals(moving[0].width / held[0].width, moving[1].width / held[1].width, 0.001f)
        assertEquals(moving[0].height / held[0].height, moving[1].height / held[1].height, 0.001f)
    }

    @Test
    fun pressedAndDragging_preserveTabsUnreadSemanticsAndClick() = withAnimatorDurationScale(1f) {
        showPill()
        val start = localTabCenter(ShellDestination.Forum)
        val messages = localTabCenter(ShellDestination.Messages)
        val restMarkers = markerCount()
        mainClock.autoAdvance = false
        pill().performTouchInput { down(start) }
        repeat(10) {
            mainClock.advanceTimeByFrame()
            verifySemantics(restMarkers)
        }
        requireLens()
        pill().performTouchInput { moveTo(messages) }
        repeat(6) {
            mainClock.advanceTimeByFrame()
            verifySemantics(restMarkers)
        }
        pill().performTouchInput { cancel() }
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        assertEquals(listOf(ShellDestination.Search), selections)
    }

    @Test
    fun activeLens_addsOneCaptureAndAtMostTwoDraws_thenDropsThem() = withAnimatorDurationScale(1f) {
        showPill()
        val rest = audit()
        assertEquals(1, rest.layerBackdropCount)
        assertEquals(1, rest.drawBackdropCount)
        pill().performTouchInput { down(center) }
        waitForIdle()
        requireLens()
        val pressed = audit()
        assertEquals(rest.layerBackdropCount + 1, pressed.layerBackdropCount)
        assertTrue(pressed.drawBackdropCount in (rest.drawBackdropCount + 1)..(rest.drawBackdropCount + 2))
        assertEquals(0, pressed.nestedLayerBackdropCount)
        pill().performTouchInput { up() }
        waitForIdle()
        assertEquals(rest.layerBackdropCount, audit().layerBackdropCount)
        assertEquals(rest.drawBackdropCount, audit().drawBackdropCount)
    }

    @Test
    @Config(sdk = [31])
    fun blurOnlyApi31_mountsLensWithoutRefractionAndRestoresBudget() = withAnimatorDurationScale(1f) {
        showPill(environment = GlassEnvironmentState.BlurOnly)
        val rest = audit()
        val bounds = pill().fetchSemanticsNode().boundsInRoot
        pill().performTouchInput { down(localTabCenter(ShellDestination.Forum)) }
        waitForIdle()
        val expanded = requireLens()
        assertTrue("API 31–32 仅模糊档按压透镜仍应高出胶囊上下缘", expanded.top < bounds.top && expanded.bottom > bounds.bottom)
        val pressed = audit()
        assertEquals(rest.layerBackdropCount + 1, pressed.layerBackdropCount)
        assertTrue(pressed.drawBackdropCount in (rest.drawBackdropCount + 1)..(rest.drawBackdropCount + 2))
        pill().performTouchInput { up() }
        waitForIdle()
        assertNull(lensBounds())
        assertEquals(rest.layerBackdropCount, audit().layerBackdropCount)
        assertEquals(rest.drawBackdropCount, audit().drawBackdropCount)
    }

    @Test
    fun reducedMotion_usesExistingDragWithoutLens() =
        withAnimatorDurationScale(0f) { verifyFallback() }

    @Test
    fun solidDegraded_usesExistingDragWithoutLens() = withAnimatorDurationScale(1f) {
        verifyFallback(environment = GlassEnvironmentState(reasons = setOf(GlassDegradationReason.POWER_SAVE_MODE)))
    }

    @Test
    fun glassSuspended_usesExistingDragWithoutLens() = withAnimatorDurationScale(1f) {
        verifyFallback(suspended = true)
    }

    @Test
    fun narrowPillLeftEdge_ignoresDragLensButAllowsTap() = withAnimatorDurationScale(1f) {
        selected = ShellDestination.Messages
        showPill()
        val edge = Offset(with(density) { 12.dp.toPx() }, localTabCenter(ShellDestination.Forum).y)
        val search = localTabCenter(ShellDestination.Search)
        pill().performTouchInput { down(edge) }
        waitForIdle()
        assertNull(lensBounds())
        pill().performTouchInput { moveTo(search) }
        waitForIdle()
        assertNull(lensBounds())
        pill().performTouchInput { up() }
        assertTrue(selections.isEmpty())
        pill().performTouchInput {
            down(edge)
            up()
        }
        assertEquals(listOf(ShellDestination.Forum), selections)
    }

    @Test
    fun nextAppRoot_bottomPill_sameItem_frameByFrameColorStaysContinuousWithoutJump() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness()
        setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        waitForIdle()
        verifyNextAppRootSameItemFrameContinuity(HiShellTestTags.BottomPill, halfW = 5, halfH = 4)
    }

    @Test
    fun nextAppRoot_bottomPill_crossItem_frameByFrameColorStaysContinuousWithoutJump() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness()
        setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        waitForIdle()

        val tag = HiShellTestTags.BottomPill
        runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Search) }
        waitForIdle()
        val restingSearchBmp = onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Forum) }
        waitForIdle()
        val restingForumBmp = onNodeWithTag(tag).captureToImage().asAndroidBitmap()

        val pillBounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val forumBounds = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val searchBounds = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val forumX = (forumBounds.left - pillBounds.left + 14f).toInt()
        val searchX = (searchBounds.left - pillBounds.left + 14f).toInt()
        val midY = (pillBounds.height / 2f).toInt()

        val restingForumPatch = sampleRgbPatch(restingForumBmp, forumX, midY, 5, 4)
        val restingSearchPatch = sampleRgbPatch(restingSearchBmp, searchX, midY, 5, 4)
        val unselectedPatch = sampleRgbPatch(restingForumBmp, searchX, midY, 5, 4)
        val contrast = maxChannelDiff(restingForumPatch, unselectedPatch)
        assertTrue("静止指示器对比度过低：$contrast", contrast >= 4f)

        mainClock.autoAdvance = false
        try {
            onNodeWithTag(tag).performTouchInput { down(searchBounds.center - pillBounds.topLeft) }
            var mountDiff = Float.NaN
            for (frame in 0..8) {
                mainClock.advanceTimeByFrame()
                if (pillDrawBackdropCount(tag) > 1 && mountDiff.isNaN()) {
                    val bmp = onNodeWithTag(tag).captureToImage().asAndroidBitmap()
                    mountDiff = maxChannelDiff(sampleRgbPatch(bmp, forumX, midY, 5, 4), restingForumPatch)
                }
            }
            assertTrue("跨项按压应挂载透镜", !mountDiff.isNaN())

            onNodeWithTag(tag).performTouchInput { up() }
            var lastMountedPatch: FloatArray? = null
            var unmountPatch: FloatArray? = null
            for (frame in 0..140) {
                mainClock.advanceTimeByFrame()
                val bmp = onNodeWithTag(tag).captureToImage().asAndroidBitmap()
                val patch = sampleRgbPatch(bmp, searchX, midY, 5, 4)
                if (pillDrawBackdropCount(tag) > 1) {
                    lastMountedPatch = patch
                } else if (lastMountedPatch != null && unmountPatch == null) {
                    unmountPatch = patch
                    break
                }
            }
            val lastPatch = requireNotNull(lastMountedPatch) { "跨项松手前应处于挂载态" }
            val afterPatch = requireNotNull(unmountPatch) { "跨项松手后透镜应卸载" }
            mainClock.advanceTimeBy(1_000L)
            val settled = onNodeWithTag(tag).captureToImage().asAndroidBitmap()
            assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)
            assertEquals("跨项稳定后像素应与 Search 静止态逐像素一致", 0, countBitmapDiffPixels(restingSearchBmp, settled))
            assertTrue("跨项挂载首帧原静止底色丢失：mountDiff=$mountDiff, contrast=$contrast", mountDiff <= contrast * 0.25f)
            val lastVsRest = maxChannelDiff(lastPatch, restingSearchPatch)
            val unmountJump = maxChannelDiff(lastPatch, afterPatch)
            assertTrue("跨项卸载末帧底色缺色或跳变：lastVsRest=$lastVsRest, jump=$unmountJump, contrast=$contrast",
                lastVsRest <= contrast * 0.25f && unmountJump <= contrast * 0.25f)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun nextAppRoot_compactPill_hingeTwoPane_sameItem_frameByFrameColorStaysContinuousWithoutJump() = withAnimatorDurationScale(1f) {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(MutableStateFlow(hingeInfo)) {
            val harness = MultiPaneTestHarness()
            setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
            waitForIdle()
            verifyNextAppRootSameItemFrameContinuity(HiShellTestTags.CompactPill, halfW = 4, halfH = 3)
        }
    }

    @Test
    fun nextAppRoot_externalNotifyDeepLinkDuringDragOrHold_doesNotOverwriteSelection() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness()
        setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        waitForIdle()

        val tag = HiShellTestTags.BottomPill
        val pillBounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val forumCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val searchCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        // 1) 从「论坛」横拖到「搜索」不松手 -> 外部通知深链切到「消息」 -> 抬指不得改回「搜索」
        onNodeWithTag(tag).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(searchCenter - pillBounds.topLeft)
        }
        runOnIdle { harness.hostViewModel.applyDeepLink(DeepLinkTarget.Notify) }
        waitForIdle()
        onNodeWithTag(tag).performTouchInput { up() }
        waitForIdle()
        assertEquals("拖动中途外部通知跳转后，抬指不得覆盖回搜索", ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("外部跳转取消手势后透镜应卸载", 1, pillDrawBackdropCount(tag))

        // 2) 按住「搜索」（未越 touchSlop）期间外部切页回「论坛」 -> 抬指不得触发 Search selectable 覆盖
        onNodeWithTag(tag).performTouchInput { down(searchCenter - pillBounds.topLeft) }
        runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Forum) }
        waitForIdle()
        onNodeWithTag(tag).performTouchInput { up() }
        waitForIdle()
        assertEquals("按住中途外部切页后，抬指不得触发旧项点击覆盖", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("按住取消后透镜应卸载", 1, pillDrawBackdropCount(tag))
    }

    @Test
    fun nextAppRoot_secondaryPageHideDuringDrag_doesNotOverwriteSelection() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness()
        var backDispatcher: OnBackPressedDispatcher? = null
        setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
        }
        waitForIdle()

        val tag = HiShellTestTags.BottomPill
        // 1) 拖动「论坛」->「搜索」期间触发 Favorites 进入二级页并退场，退场首帧抬指不得拉回「搜索」
        mainClock.autoAdvance = false
        try {
            val pb = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val fc = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val sc = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            onNodeWithTag(tag).performTouchInput {
                down(fc - pb.topLeft)
                moveBy(Offset(40f, 0f))
                moveTo(sc - pb.topLeft)
            }
            mainClock.advanceTimeByFrame()
            runOnIdle { harness.hostViewModel.applyDeepLink(DeepLinkTarget.Favorites) }
            mainClock.advanceTimeByFrame()
            onRoot().performTouchInput { up() }
            mainClock.advanceTimeBy(600L)
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()
        assertEquals("Favorites 退场首帧抬指不得把页面拉回搜索", ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(ShellSidebarEntry.FavoritesAndAttention, harness.hostViewModel.state.value.selectedSidebarEntry)

        runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        waitForIdle()
        assertEquals("从 Favorites 返回应回到 Mine 一级页", ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("返回一级页后胶囊不得残留透镜", 1, pillDrawBackdropCount(tag))
        runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Forum) }
        waitForIdle()

        // 2) 拖动「论坛」->「搜索」期间 openThread（selectedDestination 仍为 Forum，胶囊开始抑制退场），退场首帧抬指不得切走
        mainClock.autoAdvance = false
        try {
            val pb = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val fc = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val sc = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            onNodeWithTag(tag).performTouchInput {
                down(fc - pb.topLeft)
                moveBy(Offset(40f, 0f))
                moveTo(sc - pb.topLeft)
            }
            mainClock.advanceTimeByFrame()
            runOnIdle { harness.hostViewModel.openThread(ThreadNavArgs("1001", "退场拦截测试帖", 2)) }
            mainClock.advanceTimeByFrame()
            onRoot().performTouchInput { up() }
            mainClock.advanceTimeBy(600L)
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()
        assertEquals("开帖退场首帧抬指不得切回搜索", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("开帖退场首帧抬指应保持在帖子详情", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    @Test
    fun accessibility_samplingAndLensLayersHiddenFromAccessibilityProvider() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness()
        var hostView: View? = null
        setContent {
            hostView = LocalView.current
            harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
        }
        waitForIdle()

        val tag = HiShellTestTags.BottomPill
        val pillBounds = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val forumCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val restChildCount = hostView?.accessibilityNodeProvider
            ?.createAccessibilityNodeInfo(onNodeWithTag(tag).fetchSemanticsNode().id)?.childCount ?: -1
        assertEquals("静止态胶囊无障碍子节点数应为 1", 1, restChildCount)

        mainClock.autoAdvance = false
        try {
            onNodeWithTag(tag).performTouchInput { down(forumCenter - pillBounds.topLeft) }
            repeat(6) { mainClock.advanceTimeByFrame() }
            assertTrue("按压期应已挂载透镜", pillDrawBackdropCount(tag) > 1)
            val pillNode = onNodeWithTag(tag).fetchSemanticsNode()
            val provider = requireNotNull(hostView?.accessibilityNodeProvider)
            val allNodes = buildList {
                fun walk(n: SemanticsNode) { add(n); n.children.forEach(::walk) }
                walk(pillNode)
            }
            val extraNodes = allNodes.filter { n ->
                n.id != pillNode.id &&
                    !n.config.contains(HiGlassMarker) &&
                    n.config.getOrNull(SemanticsProperties.TestTag) != HiShellTestTags.SelectionIndicator &&
                    n.config.getOrNull(SemanticsProperties.Role) != Role.Tab
            }
            assertEquals("按压期采样层与透镜层占位节点应为 2 个", 2, extraNodes.size)
            assertTrue(
                "采样层与透镜层占位节点均应标记 hideFromAccessibility，且在无障碍树中既不重要也对用户不可见（extras=${extraNodes.map { n -> val i = provider.createAccessibilityNodeInfo(n.id); "${n.config} imp=${i?.isImportantForAccessibility} vis=${i?.isVisibleToUser}" }}）",
                extraNodes.all { n ->
                    val info = provider.createAccessibilityNodeInfo(n.id)
                    n.config.contains(SemanticsProperties.HideFromAccessibility) &&
                        info?.isImportantForAccessibility != true &&
                        info?.isVisibleToUser != true
                },
            )
            onNodeWithTag(tag).performTouchInput { cancel() }
            mainClock.advanceTimeBy(600L)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    @Test
    fun pillDampedDragState_cancelStopsActiveCoroutines_andModeSwitchCleansUp() = runTest {
        val job = SupervisorJob()
        val pendingClock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = suspendCancellableCoroutine {}
        }
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + job + pendingClock)
        try {
            val state = PillDampedDragState(scope, 0f, 0f..3f)
            state.press(fromIndex = 0f, toIndex = 2f)
            state.updateDragValue(target = 1.5f, uptimeMillis = 16L)
            state.updateDragValue(target = 2.5f, uptimeMillis = 32L)
            assertTrue("按压与拖动后应存在活跃动效协程", job.children.any { it.isActive })
            state.cancel()
            assertEquals(false, state.isPressed)
            assertEquals(false, state.isLensMounted)
            assertTrue("cancel() 必须立即取消全部位置/速度/形变协程", job.children.none { it.isActive })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun modeSwitchDuringPress_discardsOldLensStateWithoutResidualLens() = withAnimatorDurationScale(1f) {
        showPill()
        val start = localTabCenter(ShellDestination.Forum)
        val mine = localTabCenter(ShellDestination.Mine)
        pill().performTouchInput {
            down(start)
            moveTo(mine)
        }
        waitForIdle()
        requireLens()
        runOnIdle { compact = true }
        waitForIdle()
        assertNull("BottomPill 切 CompactPill 后旧透镜不得残留", lensBounds())
        assertEquals(1, pillDrawBackdropCount(HiShellTestTags.CompactPill))
    }

    private fun ComposeUiTest.verifyNextAppRootSameItemFrameContinuity(pillTag: String, halfW: Int, halfH: Int) {
        val restingBmp = onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
        val pillBounds = onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumBounds = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val searchBounds = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        val selX = (forumBounds.left - pillBounds.left + 14f).toInt()
        val unselX = (searchBounds.left - pillBounds.left + 10f).toInt()
        val midY = (pillBounds.height / 2f).toInt()
        val restingSelPatch = sampleRgbPatch(restingBmp, selX, midY, halfW, halfH)
        val restingUnselPatch = sampleRgbPatch(restingBmp, unselX, midY, halfW, halfH)
        val contrast = maxChannelDiff(restingSelPatch, restingUnselPatch)
        assertTrue("静止选区与未选区应存在可测色差：$contrast", contrast >= 4f)

        mainClock.autoAdvance = false
        try {
            onNodeWithTag(pillTag).performTouchInput { down(forumBounds.center - pillBounds.topLeft) }
            var mountDiff = Float.NaN
            var prevPatch = restingSelPatch
            var maxPressStep = 0f
            for (frame in 0..30) {
                mainClock.advanceTimeByFrame()
                val bmp = onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                val patch = sampleRgbPatch(bmp, selX, midY, halfW, halfH)
                val step = maxChannelDiff(patch, prevPatch)
                if (step > maxPressStep) maxPressStep = step
                prevPatch = patch
                if (pillDrawBackdropCount(pillTag) > 1 && mountDiff.isNaN()) {
                    mountDiff = maxChannelDiff(patch, restingSelPatch)
                }
            }
            assertTrue("同项按压应挂载透镜", !mountDiff.isNaN())

            onNodeWithTag(pillTag).performTouchInput { up() }
            var lastMountedPatch: FloatArray? = null
            var unmountPatch: FloatArray? = null
            var maxReleaseStep = 0f
            for (frame in 0..120) {
                mainClock.advanceTimeByFrame()
                val bmp = onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                val patch = sampleRgbPatch(bmp, selX, midY, halfW, halfH)
                val step = maxChannelDiff(patch, prevPatch)
                if (step > maxReleaseStep) maxReleaseStep = step
                prevPatch = patch
                if (pillDrawBackdropCount(pillTag) > 1) {
                    lastMountedPatch = patch
                } else if (lastMountedPatch != null && unmountPatch == null) {
                    unmountPatch = patch
                    break
                }
            }
            val lastPatch = requireNotNull(lastMountedPatch) { "同项松手前应处于挂载态" }
            val afterPatch = requireNotNull(unmountPatch) { "同项松手后透镜应卸载" }
            mainClock.advanceTimeBy(1_000L)
            val settled = onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
            assertEquals("同项稳定后像素应与按下前完全一致", 0, countBitmapDiffPixels(restingBmp, settled))
            assertTrue("挂载首帧静止底色丢失或单帧跳变：mountDiff=$mountDiff, maxPressStep=$maxPressStep, contrast=$contrast",
                mountDiff <= contrast * 0.25f && maxPressStep <= contrast * 0.35f)
            val lastVsRest = maxChannelDiff(lastPatch, restingSelPatch)
            val unmountJump = maxChannelDiff(lastPatch, afterPatch)
            assertTrue("卸载末帧底色缺色或跳变：lastVsRest=$lastVsRest, unmountJump=$unmountJump, maxReleaseStep=$maxReleaseStep, contrast=$contrast",
                lastVsRest <= contrast * 0.25f && unmountJump <= contrast * 0.25f && maxReleaseStep <= contrast * 0.35f)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    private fun ComposeUiTest.pillDrawBackdropCount(tag: String): Int =
        onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo
            .descendants().count { it.hasModifier("DrawBackdrop") }

    private fun sampleRgbPatch(bmp: Bitmap, cx: Int, cy: Int, halfW: Int, halfH: Int): FloatArray {
        var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
        val x0 = (cx - halfW).coerceIn(0, bmp.width - 1)
        val x1 = (cx + halfW).coerceIn(x0, bmp.width - 1)
        val y0 = (cy - halfH).coerceIn(0, bmp.height - 1)
        val y1 = (cy + halfH).coerceIn(y0, bmp.height - 1)
        for (y in y0..y1) {
            for (x in x0..x1) {
                val p = bmp.getPixel(x, y)
                r += AndroidColor.red(p); g += AndroidColor.green(p); b += AndroidColor.blue(p); n++
            }
        }
        return floatArrayOf((r / n).toFloat(), (g / n).toFloat(), (b / n).toFloat())
    }

    private fun maxChannelDiff(a: FloatArray, b: FloatArray): Float =
        max(abs(a[0] - b[0]), max(abs(a[1] - b[1]), abs(a[2] - b[2])))

    private fun countBitmapDiffPixels(a: Bitmap, b: Bitmap): Int {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var diff = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff++
            }
        }
        return diff
    }

    private fun ComposeUiTest.verifyExpansion() {
        showPill()
        val before = onRoot().captureToImage().toPixelMap().buffer.copyOf()
        val bounds = pill().fetchSemanticsNode().boundsInRoot
        val forum = localTabCenter(ShellDestination.Forum)
        pill().performTouchInput { down(forum) }
        waitForIdle()
        val expanded = requireLens()
        assertTrue("透镜应高出胶囊上下缘，pill=$bounds lens=$expanded",
            expanded.top < bounds.top && expanded.bottom > bounds.bottom)
        assertEquals(tabBounds(ShellDestination.Forum).center.x, expanded.center.x, 1f)
        val labelNode = onNodeWithText("论坛", useUnmergedTree = true).fetchSemanticsNode()
        val textLayouts = mutableListOf<TextLayoutResult>()
        labelNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(textLayouts)
        assertEquals("按压时选中项文字颜色应为 primary", observedPrimary, textLayouts.first().layoutInput.style.color)
        assertHasPrimaryPixelsInside(expanded)
        pill().performTouchInput { up() }
        waitForIdle()
        assertNull(lensBounds())
        val afterMap = onRoot().captureToImage().toPixelMap()
        val after = afterMap.buffer
        var diffCount = 0
        var minX = Int.MAX_VALUE; var maxX = Int.MIN_VALUE; var minY = Int.MAX_VALUE; var maxY = Int.MIN_VALUE
        var firstDiff = ""
        for (i in before.indices) {
            if (before[i] != after[i]) {
                val x = i % afterMap.width
                val y = i / afterMap.width
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (diffCount == 0) {
                    firstDiff = "first@($x,$y) before=0x${before[i].toUInt().toString(16)} after=0x${after[i].toUInt().toString(16)}"
                }
                diffCount++
            }
        }
        val ind = onNodeWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val forumTab = tabBounds(ShellDestination.Forum)
        assertEquals("松手稳定后像素应与按下前逐像素一致 ($firstDiff, diffBox=[$minX..$maxX,$minY..$maxY], ind=$ind, forum=$forumTab, pill=$bounds)", 0, diffCount)
    }

    private fun ComposeUiTest.assertHasPrimaryPixelsInside(region: Rect) {
        val pixels = onRoot().captureToImage().toPixelMap()
        val x0 = region.left.toInt().coerceIn(0, pixels.width - 1)
        val x1 = region.right.toInt().coerceIn(x0, pixels.width - 1)
        val y0 = region.top.toInt().coerceIn(0, pixels.height - 1)
        val y1 = region.bottom.toInt().coerceIn(y0, pixels.height - 1)
        var matched = 0
        for (y in y0..y1) {
            for (x in x0..x1) {
                val c = pixels[x, y]
                if (abs(c.red - observedPrimary.red) < 0.12f &&
                    abs(c.green - observedPrimary.green) < 0.12f &&
                    abs(c.blue - observedPrimary.blue) < 0.12f
                ) {
                    matched++
                }
            }
        }
        assertTrue("透镜区域内应渲染出 primary 色的图标/文字像素，实际匹配=$matched", matched >= 20)
    }

    private fun ComposeUiTest.verifyDragAndCancel() {
        showPill()
        val forum = localTabCenter(ShellDestination.Forum)
        val mine = localTabCenter(ShellDestination.Mine)
        pill().performTouchInput {
            down(forum)
            moveTo(mine)
        }
        waitForIdle()
        assertEquals(tabBounds(ShellDestination.Mine).center.x, requireLens().center.x, 1f)
        val cells = rootLayout().descendants().filter { it.hasModifier("LayerBackdrop") }.last()
            .descendants().filter { it.children().size == 1 }.map { it.unclippedBounds() }.toList()
        val tabs = ShellDestination.entries.map { tabBounds(it) }
        for (tab in tabs) {
            assertTrue("采样层应含与可见项等宽且对齐的格位 $tab，实际 $cells",
                cells.any { kotlin.math.abs(it.left - tab.left) <= 1f && kotlin.math.abs(it.right - tab.right) <= 1f })
        }
        if (compact) assertTrue(tabs.map { it.width }.distinct().size > 1)
        assertTrue(selections.isEmpty())
        pill().performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf(ShellDestination.Mine), selections)
        assertNull(lensBounds())

        runOnIdle { selected = ShellDestination.Forum }
        waitForIdle()
        val messages = localTabCenter(ShellDestination.Messages)
        val cancelY = -with(density) { 56.dp.toPx() }
        pill().performTouchInput {
            down(localTabCenter(ShellDestination.Forum))
            moveTo(messages)
            moveTo(Offset(messages.x, cancelY))
            up()
        }
        waitForIdle()
        assertEquals(listOf(ShellDestination.Mine), selections)
        assertEquals(ShellDestination.Forum, selected)
        assertNull(lensBounds())
        assertEquals(tabBounds(ShellDestination.Forum).center.x,
            onNodeWithTag(HiShellTestTags.SelectionIndicator).fetchSemanticsNode().boundsInRoot.center.x, 1f)
    }

    private fun ComposeUiTest.verifyFallback(
        environment: GlassEnvironmentState = GlassEnvironmentState.RefractionAndBlur,
        suspended: Boolean = false,
    ) {
        showPill(environment, suspended)
        val rest = audit()
        val start = localTabCenter(ShellDestination.Forum)
        val search = localTabCenter(ShellDestination.Search)
        mainClock.autoAdvance = false
        pill().performTouchInput { down(start) }
        repeat(8) {
            mainClock.advanceTimeByFrame()
            assertNull(lensBounds())
            assertEquals(rest.layerBackdropCount, audit().layerBackdropCount)
            assertEquals(rest.drawBackdropCount, audit().drawBackdropCount)
        }
        pill().performTouchInput { moveTo(search) }
        repeat(8) {
            mainClock.advanceTimeByFrame()
            assertNull(lensBounds())
            assertEquals(rest.layerBackdropCount, audit().layerBackdropCount)
            assertEquals(rest.drawBackdropCount, audit().drawBackdropCount)
        }
        pill().performTouchInput { up() }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(listOf(ShellDestination.Search), selections)
        assertNull(lensBounds())
    }

    private fun ComposeUiTest.showPill(
        environment: GlassEnvironmentState = GlassEnvironmentState.RefractionAndBlur,
        suspended: Boolean = false,
    ) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                observedPrimary = MaterialTheme.colorScheme.primary
                ProvideGlassEnvironment(state = environment) {
                    CompositionLocalProvider(LocalHiGlassSuspended provides suspended) {
                        val glass = rememberHiGlassState()
                        Box(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().hiGlassSource(glass).background(MaterialTheme.colorScheme.surface))
                            HiNavigationPill(
                                selected = selected,
                                onSelect = {
                                    selections += it
                                    selected = it
                                },
                                glassState = glass,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .padding(horizontal = 16.dp, vertical = 40.dp),
                                compact = compact,
                                unreadMessagesCount = 3,
                            )
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.verifySemantics(markers: Int) {
        val tabs = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .fetchSemanticsNodes()
        assertEquals(4, tabs.size)
        assertEquals(1, tabs.count { it.config.getOrNull(SemanticsProperties.Selected) == true })
        val descriptions = tabs.flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        val unread = descriptions.single { '3' in it }
        assertEquals(1, onAllNodes(SemanticsMatcher.expectValue(
            SemanticsProperties.ContentDescription, listOf(unread),
        )).fetchSemanticsNodes().size)
        assertEquals(1, onAllNodesWithText("论坛").fetchSemanticsNodes().size)
        assertEquals(markers, markerCount())
    }

    private fun ComposeUiTest.markerCount() =
        onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true)
            .fetchSemanticsNodes().size

    private fun ComposeUiTest.pill() = onNodeWithTag(pillTag)

    private fun ComposeUiTest.tabBounds(destination: ShellDestination): Rect =
        onNodeWithTag(HiShellTestTags.navItem(destination)).fetchSemanticsNode().boundsInRoot

    private fun ComposeUiTest.localTabCenter(destination: ShellDestination): Offset =
        tabBounds(destination).center - pill().fetchSemanticsNode().boundsInRoot.topLeft

    private fun ComposeUiTest.rootLayout() = onRoot().fetchSemanticsNode().layoutInfo

    private fun ComposeUiTest.audit() = auditGlassModifiers(rootLayout())

    private fun ComposeUiTest.requireLens(): Rect {
        val bounds = lensBounds()
        assertNotNull("按压期间应挂载折射透镜", bounds)
        return requireNotNull(bounds)
    }

    private fun ComposeUiTest.lensBounds(): Rect? {
        val maxLensWidth = pill().fetchSemanticsNode().boundsInRoot.width / 2f
        return rootLayout().descendants().filter { it.hasModifier("DrawBackdrop") }
            .map { it.unclippedBounds() }.singleOrNull { it.width < maxLensWidth }
    }

    private fun LayoutInfo.children(): List<LayoutInfo> {
        val getter = javaClass.methods.first {
            it.name.startsWith("getChildren") && it.parameterCount == 0
        }
        return (getter.invoke(this) as List<*>).filterIsInstance<LayoutInfo>()
    }

    private fun LayoutInfo.descendants(): Sequence<LayoutInfo> =
        sequenceOf(this) + children().asSequence().flatMap { it.descendants() }

    private fun LayoutInfo.hasModifier(name: String): Boolean =
        getModifierInfo().any { it.modifier.javaClass.simpleName.contains(name) }

    private fun LayoutInfo.unclippedBounds(): Rect {
        val coordinates = coordinates
        return Rect(
            coordinates.localToRoot(Offset.Zero),
            coordinates.localToRoot(Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat())),
        )
    }
}
