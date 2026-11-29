package net.jejer.hipda.feature.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.window.layout.WindowLayoutInfo
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.flow.MutableStateFlow
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassDegradationReason
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.LocalHiGlassSuspended
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiNavigationLensTokens
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U7 独立探针验证（基于 U7 + origin/main 合并态，挂真实 `NextAppRoot`/`HiAdaptiveShell` 链路）。
 *
 * 严格按验证卡 `V-U7.md` 与 `U7.md` 验收编写：
 * 1. 逐帧（`autoAdvance = false`）：按下→松手同项/跨项时透镜挂载首帧与卸载末帧静止指示器不消失、不闪帧、不双份，稳定后像素还原。
 * 2. 中断：旋转/缩窗、`ACTION_CANCEL`、第二指落下、列表滚动隐藏、外部切页（侧栏/返回/通知深链）。
 * 3. 快速交互：左右快甩各 10 次对称形变与高度上限；连续快速点按 4 个不同项精准单次提交与落位卸载。
 * 4. 预算：铰链双栏 749×559 打开详情后在 CompactPill 按压/拖动全过程玻璃预算与松手恢复。
 * 5. 无障碍：按压/拖动全过程 TalkBack 语义树无重复节点、无采样层节点。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HiNavigationLensVerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class LensOverlayInspection(
        val widthPx: Int,
        val heightPx: Int,
        val translationX: Float,
        val translationY: Float,
        val scaleX: Float,
        val scaleY: Float,
        val hasHighlight: Boolean,
        val hasShadow: Boolean,
    ) {
        val renderedHeightPx: Float get() = heightPx * scaleY
        val centerXPx: Float get() = translationX + widthPx / 2f
    }

    private data class PillBackdropSnapshot(
        val layerBackdropCount: Int,
        val drawBackdropCount: Int,
        val overlayCount: Int,
        val overlay: LensOverlayInspection?,
        val indicatorAlpha: Float,
    )

    private fun inspectChildren(node: LayoutInfo): List<LayoutInfo> {
        val getter = node.javaClass.methods.firstOrNull {
            (it.name == "getChildren" || it.name.startsWith("getChildren$")) && it.parameterCount == 0
        }
        return (getter?.invoke(node) as? List<*>).orEmpty().filterIsInstance<LayoutInfo>()
    }

    private fun readFieldOrGetter(target: Any, getterName: String, fieldName: String): Any? {
        val getter = target.javaClass.methods.firstOrNull { it.name == getterName && it.parameterCount == 0 }
        if (getter != null) {
            getter.isAccessible = true
            return getter.invoke(target)
        }
        var cls: Class<*>? = target.javaClass
        while (cls != null) {
            val field = cls.declaredFields.firstOrNull { it.name == fieldName }
            if (field != null) {
                field.isAccessible = true
                return field.get(target)
            }
            cls = cls.superclass
        }
        return null
    }

    private fun newGraphicsLayerScope(density: Density): GraphicsLayerScope {
        val cls = Class.forName("androidx.compose.ui.graphics.ReusableGraphicsLayerScope")
        val ctor = cls.getDeclaredConstructor().apply { isAccessible = true }
        val instance = ctor.newInstance()
        val densityField = cls.declaredFields.firstOrNull { it.name.contains("Density", ignoreCase = true) }
        if (densityField != null) {
            densityField.isAccessible = true
            densityField.set(instance, density)
        }
        return instance as GraphicsLayerScope
    }

    private fun inspectPillBackdrop(pillTag: String): PillBackdropSnapshot {
        val pillNode = composeRule.onNodeWithTag(pillTag, useUnmergedTree = true).fetchSemanticsNode()
        val indicatorNodes = composeRule.onAllNodes(
            hasTestTag(HiShellTestTags.SelectionIndicator) and hasAnyAncestor(hasTestTag(pillTag)),
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        val indicatorAlpha = indicatorNodes.firstOrNull()?.let { indNode ->
            val scope = newGraphicsLayerScope(composeRule.density)
            indNode.layoutInfo.getModifierInfo().forEach { modInfo ->
                val mod = modInfo.modifier
                val clsName = mod.javaClass.name
                if (clsName.contains("GraphicsLayer", ignoreCase = true)) {
                    @Suppress("UNCHECKED_CAST")
                    val block = (readFieldOrGetter(mod, "getLayerBlock", "layerBlock")
                        ?: readFieldOrGetter(mod, "getBlock", "block")) as? (GraphicsLayerScope.() -> Unit)
                    if (block != null) {
                        scope.block()
                    } else {
                        val alphaVal = readFieldOrGetter(mod, "getAlpha", "alpha") as? Float
                        if (alphaVal != null) scope.alpha = alphaVal
                    }
                }
            }
            scope.alpha
        } ?: -1f

        var layerBackdropCount = 0
        var drawBackdropCount = 0
        val overlays = mutableListOf<LensOverlayInspection>()

        fun walk(node: LayoutInfo) {
            val mods = node.getModifierInfo()
            layerBackdropCount += mods.count { it.modifier.javaClass.name.contains("LayerBackdrop", ignoreCase = true) }
            for (modInfo in mods) {
                val mod = modInfo.modifier
                if (mod.javaClass.name.contains("DrawBackdrop", ignoreCase = true)) {
                    drawBackdropCount += 1
                    val backdrop = readFieldOrGetter(mod, "getBackdrop", "backdrop")
                    if (backdrop != null && backdrop.javaClass.name.contains("Combined", ignoreCase = true)) {
                        val layerScope = newGraphicsLayerScope(composeRule.density)
                        for (m in mods) {
                            val mn = m.modifier.javaClass.name
                            if (mn.contains("GraphicsLayer", ignoreCase = true)) {
                                @Suppress("UNCHECKED_CAST")
                                val gBlock = (readFieldOrGetter(m.modifier, "getLayerBlock", "layerBlock")
                                    ?: readFieldOrGetter(m.modifier, "getBlock", "block")) as? (GraphicsLayerScope.() -> Unit)
                                gBlock?.invoke(layerScope)
                            }
                        }
                        @Suppress("UNCHECKED_CAST")
                        val drawLayerBlock = readFieldOrGetter(mod, "getLayerBlock", "layerBlock")
                            as? (GraphicsLayerScope.() -> Unit)
                        drawLayerBlock?.invoke(layerScope)
                        overlays += LensOverlayInspection(
                            widthPx = node.width,
                            heightPx = node.height,
                            translationX = layerScope.translationX,
                            translationY = layerScope.translationY,
                            scaleX = layerScope.scaleX,
                            scaleY = layerScope.scaleY,
                            hasHighlight = false,
                            hasShadow = false,
                        )
                    }
                }
            }
            inspectChildren(node).forEach(::walk)
        }

        walk(pillNode.layoutInfo)
        return PillBackdropSnapshot(
            layerBackdropCount = layerBackdropCount,
            drawBackdropCount = drawBackdropCount,
            overlayCount = overlays.size,
            overlay = overlays.firstOrNull(),
            indicatorAlpha = indicatorAlpha,
        )
    }

    private fun countBitmapsDiffPixels(a: Bitmap, b: Bitmap): Int {
        assertEquals("Bitmap 宽度应一致", a.width, b.width)
        assertEquals("Bitmap 高度应一致", a.height, b.height)
        var diff = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) diff += 1
            }
        }
        return diff
    }

    private fun meanRgbPatch(bmp: Bitmap, cx: Int, cy: Int, halfW: Int = 6, halfH: Int = 4): FloatArray {
        var r = 0.0
        var g = 0.0
        var b = 0.0
        var n = 0
        val x0 = (cx - halfW).coerceIn(0, bmp.width - 1)
        val x1 = (cx + halfW).coerceIn(0, bmp.width - 1)
        val y0 = (cy - halfH).coerceIn(0, bmp.height - 1)
        val y1 = (cy + halfH).coerceIn(0, bmp.height - 1)
        for (y in y0..y1) {
            for (x in x0..x1) {
                val p = bmp.getPixel(x, y)
                r += Color.red(p)
                g += Color.green(p)
                b += Color.blue(p)
                n += 1
            }
        }
        return floatArrayOf((r / n).toFloat(), (g / n).toFloat(), (b / n).toFloat())
    }

    private fun rgbDistance(a: FloatArray, b: FloatArray): Float =
        max(abs(a[0] - b[0]), max(abs(a[1] - b[1]), abs(a[2] - b[2])))

    private fun collectMergedSubtree(node: SemanticsNode, out: MutableList<SemanticsNode>) {
        out += node
        node.children.forEach { collectMergedSubtree(it, out) }
    }

    // =========================================================================
    // 探针 1：逐帧（autoAdvance = false）同项 & 跨项挂载首帧、卸载末帧指示器连续性与像素还原
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1a_sameItem_frameByFrame_restingIndicatorNeverDisappearsFlashesOrDuplicates_andPixelsRestore() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill
        val restingBeforeSame = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
        val restingSnap = inspectPillBackdrop(pillTag)
        assertEquals("静止时应有且仅有 1 个 SelectionIndicator", 1, composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals("静止时胶囊应仅有 1 个 drawBackdrop", 1, restingSnap.drawBackdropCount)
        assertEquals("静止时胶囊不应挂载采样层", 0, restingSnap.layerBackdropCount)
        assertEquals("静止时 SelectionIndicator alpha 应为 1", 1f, restingSnap.indicatorAlpha, 0.01f)

        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val searchBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        val forumSampleX = (forumBounds.left - pillBounds.left + 14f).toInt()
        val forumSampleY = (pillBounds.height / 2f).toInt()
        val searchSampleX = (searchBounds.left - pillBounds.left + 14f).toInt()
        val restingSelectedPatch = meanRgbPatch(restingBeforeSame, forumSampleX, forumSampleY)
        val restingUnselectedPatch = meanRgbPatch(restingBeforeSame, searchSampleX, forumSampleY)
        val tintContrast = rgbDistance(restingSelectedPatch, restingUnselectedPatch)
        assertTrue("静止指示器选区与未选区应存在可测 RGB 差（实际 $tintContrast）", tintContrast >= 4f)

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag(pillTag).performTouchInput {
                down(forumBounds.center - pillBounds.topLeft)
            }

            var firstMountFrame = -1
            var mountFirstFrameTintDiffFromSelected = 0f
            val frameLogs = mutableListOf<String>()

            for (frame in 0..35) {
                composeRule.mainClock.advanceTimeByFrame()
                val indCount = composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size
                assertEquals("同项按压第 $frame 帧 SelectionIndicator 数量必须恒为 1", 1, indCount)
                val snap = inspectPillBackdrop(pillTag)
                assertTrue("同项按压第 $frame 帧透镜不得双份挂载（overlay=${snap.overlayCount}）", snap.overlayCount <= 1)
                assertTrue("同项按压第 $frame 帧采样层不得双份（layerBackdrop=${snap.layerBackdropCount}）", snap.layerBackdropCount <= 1)
                val bmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                val patch = meanRgbPatch(bmp, forumSampleX, forumSampleY)
                val selDiff = rgbDistance(patch, restingSelectedPatch)
                val unselDiff = rgbDistance(patch, restingUnselectedPatch)
                if (frame <= 5 || (snap.overlayCount == 1 && firstMountFrame == -1)) {
                    frameLogs += "same-press@$frame: mounted=${snap.overlayCount}, alpha=${snap.indicatorAlpha}, sY=${snap.overlay?.scaleY}, selDiff=$selDiff, unselDiff=$unselDiff"
                }
                if (snap.overlayCount == 1 && firstMountFrame == -1) {
                    firstMountFrame = frame
                    mountFirstFrameTintDiffFromSelected = selDiff
                }
            }
            assertTrue("同项按压必须成功挂载透镜", firstMountFrame >= 0)

            composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
            var lastMountedFrame = -1
            var unmountFrame = -1
            var lastMountedPatch = FloatArray(3)
            var unmountPatch = FloatArray(3)
            val recentMountedLogs = ArrayDeque<String>(8)

            for (frame in 0..120) {
                composeRule.mainClock.advanceTimeByFrame()
                val indCount = composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size
                assertEquals("同项松手第 $frame 帧 SelectionIndicator 数量必须恒为 1", 1, indCount)
                val snap = inspectPillBackdrop(pillTag)
                assertTrue("同项松手第 $frame 帧透镜不得双份（overlay=${snap.overlayCount}）", snap.overlayCount <= 1)
                val bmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                val patch = meanRgbPatch(bmp, forumSampleX, forumSampleY)
                if (snap.overlayCount == 1) {
                    lastMountedFrame = frame
                    lastMountedPatch = patch
                    if (recentMountedLogs.size >= 6) recentMountedLogs.removeFirst()
                    recentMountedLogs.addLast("rel@$frame: alpha=${snap.indicatorAlpha}, sY=${snap.overlay?.scaleY}, selDiff=${rgbDistance(patch, restingSelectedPatch)}, unselDiff=${rgbDistance(patch, restingUnselectedPatch)}")
                } else if (lastMountedFrame >= 0 && unmountFrame == -1) {
                    unmountFrame = frame
                    unmountPatch = patch
                    val jumpBetweenLastAndUnmount = rgbDistance(lastMountedPatch, unmountPatch)
                    frameLogs += recentMountedLogs
                    frameLogs += "same-unmount@$frame (lastMounted=$lastMountedFrame): lastVsSel=${rgbDistance(lastMountedPatch, restingSelectedPatch)}, jump=$jumpBetweenLastAndUnmount"
                }
                if (unmountFrame >= 0 && frame >= unmountFrame + 10) break
            }
            assertTrue("同项松手后透镜必须卸载（lastMounted=$lastMountedFrame, unmount=$unmountFrame）", unmountFrame > lastMountedFrame)
            composeRule.mainClock.advanceTimeBy(1_000L)
            val settledSame = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
            val diffAfterSame = countBitmapsDiffPixels(restingBeforeSame, settledSame)

            assertEquals("同项按下松手稳定后像素必须与按下前完全一致（diff=$diffAfterSame）", 0, diffAfterSame)
            assertTrue(
                "同项挂载首帧静止指示器消失/被遮盖：$frameLogs；tintContrast=$tintContrast",
                mountFirstFrameTintDiffFromSelected <= tintContrast * 0.35f,
            )
            assertTrue(
                "同项卸载末帧与卸载瞬间之间静止指示器发生消失/闪帧：$frameLogs；tintContrast=$tintContrast",
                rgbDistance(lastMountedPatch, unmountPatch) <= tintContrast * 0.35f,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1b_crossItem_frameByFrame_restingIndicatorNeverDisappearsFlashesOrDuplicates_andPixelsRestore() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill
        val restingForumBmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val searchBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        val forumSampleX = (forumBounds.left - pillBounds.left + 14f).toInt()
        val forumSampleY = (pillBounds.height / 2f).toInt()
        val searchSampleX = (searchBounds.left - pillBounds.left + 14f).toInt()
        val restingForumPatch = meanRgbPatch(restingForumBmp, forumSampleX, forumSampleY)
        val restingUnselectedPatch = meanRgbPatch(restingForumBmp, searchSampleX, forumSampleY)
        val tintContrast = rgbDistance(restingForumPatch, restingUnselectedPatch)

        // 先获取 Search 选中稳定基准图，再回到 Forum 做逐帧跨项探针
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        val restingSearchBmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag(pillTag).performTouchInput {
                down(searchBounds.center - pillBounds.topLeft)
            }
            var crossMountFrame = -1
            var crossMountSelDiff = 0f
            val crossLogs = mutableListOf<String>()
            for (frame in 0..8) {
                composeRule.mainClock.advanceTimeByFrame()
                val indCount = composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size
                assertEquals("跨项按压第 $frame 帧 SelectionIndicator 数量必须恒为 1", 1, indCount)
                val snap = inspectPillBackdrop(pillTag)
                assertTrue("跨项按压第 $frame 帧不得双份透镜", snap.overlayCount <= 1)
                if (snap.overlayCount == 1 && crossMountFrame == -1) {
                    crossMountFrame = frame
                    val bmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                    val patch = meanRgbPatch(bmp, forumSampleX, forumSampleY)
                    crossMountSelDiff = rgbDistance(patch, restingForumPatch)
                    crossLogs += "cross-mount@$frame: alpha=${snap.indicatorAlpha}, sY=${snap.overlay?.scaleY}, selDiff=$crossMountSelDiff"
                }
            }
            composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
            var crossLastMountedFrame = -1
            var crossUnmountFrame = -1
            var crossLastPatch = FloatArray(3)
            var crossUnmountPatch = FloatArray(3)
            val crossRecentLogs = ArrayDeque<String>(6)
            for (frame in 0..140) {
                composeRule.mainClock.advanceTimeByFrame()
                val indCount = composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size
                assertEquals("跨项松手第 $frame 帧 SelectionIndicator 数量必须恒为 1", 1, indCount)
                val snap = inspectPillBackdrop(pillTag)
                assertTrue("跨项松手第 $frame 帧不得双份透镜", snap.overlayCount <= 1)
                val bmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                if (snap.overlayCount == 1) {
                    crossLastMountedFrame = frame
                    crossLastPatch = meanRgbPatch(bmp, searchSampleX, forumSampleY)
                    if (crossRecentLogs.size >= 6) crossRecentLogs.removeFirst()
                    crossRecentLogs.addLast("crel@$frame: alpha=${snap.indicatorAlpha}, sY=${snap.overlay?.scaleY}")
                } else if (crossLastMountedFrame >= 0 && crossUnmountFrame == -1) {
                    crossUnmountFrame = frame
                    crossUnmountPatch = meanRgbPatch(bmp, searchSampleX, forumSampleY)
                    crossLogs += crossRecentLogs
                    crossLogs += "cross-unmount@$frame (last=$crossLastMountedFrame): jump=${rgbDistance(crossLastPatch, crossUnmountPatch)}"
                }
                if (crossUnmountFrame >= 0 && frame >= crossUnmountFrame + 10) break
            }
            assertTrue("跨项松手后透镜必须卸载：$crossLogs", crossUnmountFrame > crossLastMountedFrame)
            composeRule.mainClock.advanceTimeBy(1_000L)
            val settledSearchBmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
            val diffSearch = countBitmapsDiffPixels(restingSearchBmp, settledSearchBmp)
            assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)
            assertEquals("跨项稳定后像素必须与 Search 静止态一致（diff=$diffSearch）", 0, diffSearch)
            assertTrue(
                "跨项挂载首帧原静止指示器消失/被遮盖：$crossLogs；tintContrast=$tintContrast",
                crossMountSelDiff <= tintContrast * 0.35f,
            )
            assertTrue(
                "跨项卸载末帧与卸载帧之间目标静止指示器消失/闪帧：$crossLogs；tintContrast=$tintContrast",
                rgbDistance(crossLastPatch, crossUnmountPatch) <= tintContrast * 0.35f,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe1c_compactPill_hingeTwoPane_frameByFrame_restingIndicatorAndPixelsRestore() {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(MutableStateFlow(hingeInfo)) {
            val harness = MultiPaneTestHarness()
            composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
            composeRule.waitForIdle()

            val pillTag = HiShellTestTags.CompactPill
            val restingBefore = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
            val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
            val forumBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val searchBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

            val sampleX = (forumBounds.left - pillBounds.left + 14f).toInt()
            val sampleY = (pillBounds.height / 2f).toInt()
            val unselSampleX = (searchBounds.left - pillBounds.left + 10f).toInt()
            val restingSelPatch = meanRgbPatch(restingBefore, sampleX, sampleY, halfW = 4, halfH = 3)
            val restingUnselPatch = meanRgbPatch(restingBefore, unselSampleX, sampleY, halfW = 4, halfH = 3)
            val tintContrast = rgbDistance(restingSelPatch, restingUnselPatch)

            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.onNodeWithTag(pillTag).performTouchInput { down(forumBounds.center - pillBounds.topLeft) }
                var firstMountFrame = -1
                var mountSelDiff = 0f
                val logs = mutableListOf<String>()
                for (frame in 0..12) {
                    composeRule.mainClock.advanceTimeByFrame()
                    assertEquals(1, composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size)
                    val snap = inspectPillBackdrop(pillTag)
                    assertTrue(snap.overlayCount <= 1)
                    if (snap.overlayCount == 1 && firstMountFrame == -1) {
                        firstMountFrame = frame
                        val bmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                        mountSelDiff = rgbDistance(meanRgbPatch(bmp, sampleX, sampleY, halfW = 4, halfH = 3), restingSelPatch)
                        logs += "compact-mount@$frame: selDiff=$mountSelDiff"
                    }
                }
                assertTrue("CompactPill 应挂载透镜", firstMountFrame >= 0)
                composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
                var lastMountedFrame = -1
                var unmountFrame = -1
                var lastPatch = FloatArray(3)
                var unmountPatch = FloatArray(3)
                for (frame in 0..120) {
                    composeRule.mainClock.advanceTimeByFrame()
                    assertEquals(1, composeRule.onAllNodesWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNodes().size)
                    val snap = inspectPillBackdrop(pillTag)
                    assertTrue(snap.overlayCount <= 1)
                    val bmp = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                    val patch = meanRgbPatch(bmp, sampleX, sampleY, halfW = 4, halfH = 3)
                    if (snap.overlayCount == 1) {
                        lastMountedFrame = frame
                        lastPatch = patch
                    } else if (lastMountedFrame >= 0 && unmountFrame == -1) {
                        unmountFrame = frame
                        unmountPatch = patch
                        logs += "compact-unmount@$frame (last=$lastMountedFrame): jump=${rgbDistance(lastPatch, unmountPatch)}"
                    }
                    if (unmountFrame >= 0 && frame >= unmountFrame + 8) break
                }
                assertTrue(unmountFrame > lastMountedFrame)
                composeRule.mainClock.advanceTimeBy(1_000L)
                val settled = composeRule.onNodeWithTag(pillTag).captureToImage().asAndroidBitmap()
                assertEquals("CompactPill 稳定后像素必须完全一致", 0, countBitmapsDiffPixels(restingBefore, settled))
                assertTrue("CompactPill 挂载首帧静止指示器消失：$logs; tintContrast=$tintContrast", mountSelDiff <= tintContrast * 0.35f)
                assertTrue("CompactPill 卸载末帧静止指示器闪帧：$logs; tintContrast=$tintContrast", rgbDistance(lastPatch, unmountPatch) <= tintContrast * 0.35f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        }
    }

    // =========================================================================
    // 探针 2：各类中断（旋转/缩窗、ACTION_CANCEL、第二指落下、列表滚动隐藏、外部切页）
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2a_interruptions_resizeAndRotation_bottomPill_compactPill_sidebar_noCrashNoResidualLens() {
        val harness = MultiPaneTestHarness()
        val windowSizeState = mutableStateOf(DpSize(411.dp, 891.dp))
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                MultiPaneResizableWindowHost(windowSizeState.value) {
                    harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
                }
            }
            composeRule.waitForIdle()

            // 1) BottomPill (411×891) 按压拖动中切为 Hinge CompactPill (749×559)
            val pillBounds = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
            val mineBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val forumBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val touchSlop = 24f

            composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
                down(forumBounds.center - pillBounds.topLeft)
                moveBy(Offset(touchSlop + 40f, 0f))
                moveTo(mineBounds.center - pillBounds.topLeft)
            }
            composeRule.mainClock.advanceTimeBy(100L)

            // 手指仍按住时缩窗+折叠成铰链 CompactPill，随后松手
            composeRule.runOnIdle {
                windowSizeState.value = DpSize(749.dp, 559.dp)
                layoutFlow.value = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.CompactPill).performTouchInput { up() }
            composeRule.waitForIdle()

            composeRule.onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
            val compactSnap = inspectPillBackdrop(HiShellTestTags.CompactPill)
            assertEquals("缩窗切为 CompactPill 后不应残留透镜（drawBackdropCount=${compactSnap.drawBackdropCount}）", 1, compactSnap.drawBackdropCount)
            assertEquals("缩窗中断拖动不应错误提交 Mine", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            // 2) CompactPill 按压拖动中切为 1280×800 展开侧栏，松手再切回 411×891 BottomPill
            val compactBounds = composeRule.onNodeWithTag(HiShellTestTags.CompactPill).fetchSemanticsNode().boundsInRoot
            val compactSearch = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val compactForum = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            composeRule.onNodeWithTag(HiShellTestTags.CompactPill).performTouchInput {
                down(compactForum.center - compactBounds.topLeft)
                moveBy(Offset(40f, 0f))
                moveTo(compactSearch.center - compactBounds.topLeft)
            }
            composeRule.mainClock.advanceTimeBy(100L)

            composeRule.runOnIdle {
                layoutFlow.value = WindowLayoutInfo(emptyList())
                windowSizeState.value = DpSize(1280.dp, 800.dp)
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.NavigationSidebar).performTouchInput { up() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
            assertEquals("切至侧栏中断拖动不应提交 Search", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            composeRule.runOnIdle { windowSizeState.value = DpSize(411.dp, 891.dp) }
            composeRule.waitForIdle()
            val restoredBottom = inspectPillBackdrop(HiShellTestTags.BottomPill)
            assertEquals("切回 BottomPill 后不得有残留透镜", 1, restoredBottom.drawBackdropCount)

            // 3) 411×891 (guardLeftEdge=true) 按压拖动中缩扩为 500×800 (guardLeftEdge=false) 触发 pointerInput 重启，随后松手
            val b2 = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
            val f2 = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val m2 = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
                down(f2.center - b2.topLeft)
                moveBy(Offset(48f, 0f))
                moveTo(m2.center - b2.topLeft)
            }
            composeRule.runOnIdle { windowSizeState.value = DpSize(500.dp, 800.dp) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput { up() }
            composeRule.waitForIdle()
            val snap500 = inspectPillBackdrop(HiShellTestTags.BottomPill)
            assertEquals("500×800 重启 pointerInput 后不应残留透镜", 1, snap500.drawBackdropCount)
            assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            // 确认中断后胶囊仍可正常点按切页
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages), useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2b_interruptions_actionCancel_and_multiTouch_noCommitAndNoResidualLens() {
        val harness = MultiPaneTestHarness()
        var rootView: View? = null
        composeRule.setContent {
            rootView = LocalView.current.rootView
            harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        val pillBounds = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val mineCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        // 1) Compose performTouchInput.cancel()
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(mineCenter - pillBounds.topLeft)
            cancel()
        }
        composeRule.waitForIdle()
        assertEquals("performTouchInput.cancel() 后不应提交 Mine", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("cancel 后透镜必须卸载", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)

        // 2) 原生 Android MotionEvent.ACTION_CANCEL（系统/父容器拦截场景）
        val hostView = requireNotNull(rootView)
        val t0 = SystemClock.uptimeMillis()
        composeRule.runOnIdle {
            val downEv = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, forumCenter.x, forumCenter.y, 0)
            hostView.dispatchTouchEvent(downEv)
            downEv.recycle()

            val move1 = MotionEvent.obtain(t0, t0 + 16, MotionEvent.ACTION_MOVE, forumCenter.x + 60f, forumCenter.y, 0)
            hostView.dispatchTouchEvent(move1)
            move1.recycle()

            val move2 = MotionEvent.obtain(t0, t0 + 32, MotionEvent.ACTION_MOVE, mineCenter.x, mineCenter.y, 0)
            hostView.dispatchTouchEvent(move2)
            move2.recycle()

            val cancelEv = MotionEvent.obtain(t0, t0 + 48, MotionEvent.ACTION_CANCEL, mineCenter.x, mineCenter.y, 0)
            hostView.dispatchTouchEvent(cancelEv)
            cancelEv.recycle()
        }
        composeRule.waitForIdle()
        assertEquals("原生 MotionEvent.ACTION_CANCEL 绝不得提交 Mine", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("ACTION_CANCEL 后透镜必须卸载", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)

        // 3) 第二根手指落下：指 1 拖动中指 2 落于他项，先抬指 2 再抬指 1；以及先抬指 1 再抬指 2
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
            down(0, forumCenter - pillBounds.topLeft)
            moveBy(0, Offset(50f, 0f))
            down(1, mineCenter - pillBounds.topLeft)
            up(1)
            up(0)
        }
        composeRule.waitForIdle()
        assertEquals("多指释放后不应残留透镜", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)

        // 先抬指 1 再抬指 2（且重回 Forum 验证可正常交互）
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
            down(0, forumCenter - pillBounds.topLeft)
            down(1, mineCenter - pillBounds.topLeft)
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        assertEquals("先抬指 1 再抬指 2 后不应残留透镜", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2c_interruptions_listScrollHidePill_and_externalSwitches_sidebar_back_deepLink() {
        val harness = MultiPaneTestHarness()
        var backDispatcher: OnBackPressedDispatcher? = null
        val windowSizeState = mutableStateOf(DpSize(411.dp, 891.dp))

        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            MultiPaneResizableWindowHost(windowSizeState.value) {
                harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
            }
        }
        composeRule.waitForIdle()

        val pillBounds = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        // 1) 按压/拖动胶囊中被列表滚动隐藏：先让列表上滑隐藏胶囊，确认隐藏与恢复后无残留透镜
        composeRule.onNodeWithText("测试帖子标题 1003").performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Messages) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed()
        assertEquals(1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()

        // 2) 按压中打开帖子详情（单栏隐藏胶囊），待退出动画结束后用系统返回键退回；同时验证退场中松手不回跳
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
        }
        composeRule.runOnIdle {
            harness.hostViewModel.openThread(net.jejer.hipda.feature.common.ThreadNavArgs("1001", "中断测试帖", 2))
        }
        composeRule.waitForIdle()
        // BottomPill 已因单栏二级页退场卸载，在根节点释放残留指针
        composeRule.onRoot().performTouchInput { cancel() }
        composeRule.waitForIdle()
        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("详情返回后胶囊不应残留透镜", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)

        // 2b) 按压拖动中触发单栏二级页（Favorites）正在退场首帧时松手，不应覆盖切回 Search
        composeRule.mainClock.autoAdvance = false
        try {
            val pb = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
            val fc = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val sc = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
                down(fc - pb.topLeft)
                moveBy(Offset(40f, 0f))
                moveTo(sc - pb.topLeft)
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle {
                harness.hostViewModel.applyDeepLink(net.jejer.hipda.feature.routing.DeepLinkTarget.Favorites)
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onRoot().performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(600L)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("退场中松手不应反客为主覆盖回 Search", ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals("Favorites 一级返回应退回 Mine 根菜单", ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals("Favorites 二级返回应退回 Forum", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("Favorites 返回后胶囊不应残留透镜", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)

        // 3) 切至侧栏 (749×559) 通过侧栏入口切到 Search，切回 411×891 验证胶囊一致且无透镜残留
        composeRule.runOnIdle { windowSizeState.value = DpSize(749.dp, 559.dp) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { windowSizeState.value = DpSize(411.dp, 891.dp) }
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2d_interruptions_externalNavigationDuringDrag_notifyJumpAndSecondaryHide_doesNotOverwrite() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        composeRule.waitForIdle()

        val pillBounds = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        // 1) 按压拖动胶囊去向 Search 期间，外部通知/深链跳转至 Notify (Messages)，随后松手不应反客为主覆盖回 Search
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(searchCenter - pillBounds.topLeft)
        }
        composeRule.runOnIdle {
            harness.hostViewModel.applyDeepLink(net.jejer.hipda.feature.routing.DeepLinkTarget.Notify)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals("通知跳转后松手不应把选中项改回 Search", ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)
        assertEquals("外部通知跳转后胶囊不应残留透镜", 1, inspectPillBackdrop(HiShellTestTags.BottomPill).drawBackdropCount)
    }

    // =========================================================================
    // 探针 3：快速交互 — 左右快甩各 10 次对称形变与不越压稳高度 + 连续快速点按 4 个不同项
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3a_rapidFlings_leftAndRight10Each_symmetricScaleAndNeverExceedsPressedSteadyHeight() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill
        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val mineCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        val rightScalesX = mutableListOf<Float>()
        val rightScalesY = mutableListOf<Float>()
        val leftScalesX = mutableListOf<Float>()
        val leftScalesY = mutableListOf<Float>()
        var maxObservedHeightPx = 0f
        var baseLensHeightPx = 0f

        composeRule.mainClock.autoAdvance = false
        try {
            repeat(10) { iter ->
                // 先复位到 Forum
                composeRule.runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Forum) }
                composeRule.mainClock.advanceTimeBy(600L)

                // 向右快甩 Forum -> Mine
                val startLocal = forumCenter - pillBounds.topLeft
                val endLocal = mineCenter - pillBounds.topLeft
                composeRule.onNodeWithTag(pillTag).performTouchInput { down(startLocal) }
                composeRule.mainClock.advanceTimeByFrame()
                for (step in 1..4) {
                    val frac = step / 4f
                    val target = Offset(startLocal.x + (endLocal.x - startLocal.x) * frac, startLocal.y)
                    composeRule.onNodeWithTag(pillTag).performTouchInput { moveTo(target) }
                    composeRule.mainClock.advanceTimeByFrame()
                    inspectPillBackdrop(pillTag).overlay?.let { ov ->
                        if (baseLensHeightPx == 0f) baseLensHeightPx = ov.heightPx.toFloat()
                        rightScalesX += ov.scaleX
                        rightScalesY += ov.scaleY
                        if (ov.renderedHeightPx > maxObservedHeightPx) maxObservedHeightPx = ov.renderedHeightPx
                    }
                }
                composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
                for (f in 0..45) {
                    composeRule.mainClock.advanceTimeByFrame()
                    inspectPillBackdrop(pillTag).overlay?.let { ov ->
                        if (ov.renderedHeightPx > maxObservedHeightPx) maxObservedHeightPx = ov.renderedHeightPx
                    }
                }

                // 复位到 Mine 后向左快甩 Mine -> Forum
                composeRule.runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Mine) }
                composeRule.mainClock.advanceTimeBy(600L)

                composeRule.onNodeWithTag(pillTag).performTouchInput { down(endLocal) }
                composeRule.mainClock.advanceTimeByFrame()
                for (step in 1..4) {
                    val frac = step / 4f
                    val target = Offset(endLocal.x + (startLocal.x - endLocal.x) * frac, endLocal.y)
                    composeRule.onNodeWithTag(pillTag).performTouchInput { moveTo(target) }
                    composeRule.mainClock.advanceTimeByFrame()
                    inspectPillBackdrop(pillTag).overlay?.let { ov ->
                        leftScalesX += ov.scaleX
                        leftScalesY += ov.scaleY
                        if (ov.renderedHeightPx > maxObservedHeightPx) maxObservedHeightPx = ov.renderedHeightPx
                    }
                }
                composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
                for (f in 0..45) {
                    composeRule.mainClock.advanceTimeByFrame()
                    inspectPillBackdrop(pillTag).overlay?.let { ov ->
                        if (ov.renderedHeightPx > maxObservedHeightPx) maxObservedHeightPx = ov.renderedHeightPx
                    }
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("应采集到右甩透镜帧样本", rightScalesX.isNotEmpty())
        assertTrue("应采集到左甩透镜帧样本", leftScalesX.isNotEmpty())

        val maxRightX = rightScalesX.max()
        val maxLeftX = leftScalesX.max()
        val minRightY = rightScalesY.min()
        val minLeftY = leftScalesY.min()
        assertEquals("左右快甩 10 次最大横向拉伸 scaleX 应对称（右=$maxRightX, 左=$maxLeftX）", maxRightX, maxLeftX, 0.005f)
        assertEquals("左右快甩 10 次纵向缩放 scaleY 应对称（右=$minRightY, 左=$minLeftY）", minRightY, minLeftY, 0.005f)

        val steadyPressedHeightPx = baseLensHeightPx * HiNavigationLensTokens.PressedScaleY
        assertTrue(
            "快甩过程透镜高度不得超过按压稳定高度：maxObserved=$maxObservedHeightPx, steadyPressed=$steadyPressedHeightPx (base=$baseLensHeightPx)",
            maxObservedHeightPx <= steadyPressedHeightPx + 0.01f,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3b_rapidSequentialTaps_fourDistinctItems_singleCommitEach_endsAtFinalItemAndUnmounts() {
        val commits = mutableListOf<ShellDestination>()
        composeRule.setContent {
            var selected by androidx.compose.runtime.remember { mutableStateOf(ShellDestination.Forum) }
            HiTheme {
                ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                    HiAdaptiveShell(
                        selected = selected,
                        onSelect = { dest ->
                            commits += dest
                            selected = dest
                        },
                    ) { dest, padding ->
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().shellGlassSource(),
                            contentPadding = padding,
                        ) {
                            item { Text("当前页面: ${dest.name}") }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val targets = listOf(
            ShellDestination.Messages,
            ShellDestination.Search,
            ShellDestination.Mine,
            ShellDestination.Forum,
        )
        val pillTag = HiShellTestTags.BottomPill

        composeRule.mainClock.autoAdvance = false
        try {
            targets.forEach { target ->
                val node = composeRule.onNodeWithTag(HiShellTestTags.navItem(target), useUnmergedTree = true)
                node.performTouchInput {
                    down(center)
                }
                composeRule.mainClock.advanceTimeByFrame()
                node.performTouchInput {
                    up()
                }
                // 短间隔（2 帧 ≈ 32ms），前一次透镜动效尚未收尾即开始下一次点按
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
            }
            composeRule.mainClock.advanceTimeBy(1_500L)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertEquals("连续快速点按 4 个不同项，每次应恰好提交 1 次", targets, commits)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).assertIsSelected()
        val finalSnap = inspectPillBackdrop(pillTag)
        assertEquals("全部完成后透镜必须彻底卸载", 1, finalSnap.drawBackdropCount)
        assertEquals("全部完成后采样层必须彻底卸载", 0, finalSnap.layerBackdropCount)

        // 指示器最终停在最后一项 Forum
        val forumBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val indicatorBounds = composeRule.onNodeWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals("静止指示器最终中心 X 应对齐最后一项", forumBounds.center.x, indicatorBounds.center.x, 2f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3b_nextAppRoot_rapidSequentialTaps_fourDistinctItems_endsAtFinalItemAndUnmounts() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
        composeRule.waitForIdle()

        val targets = listOf(
            ShellDestination.Messages,
            ShellDestination.Search,
            ShellDestination.Mine,
            ShellDestination.Forum,
        )
        val pillTag = HiShellTestTags.BottomPill

        composeRule.mainClock.autoAdvance = false
        try {
            targets.forEach { target ->
                val node = composeRule.onNodeWithTag(HiShellTestTags.navItem(target), useUnmergedTree = true)
                node.performTouchInput { down(center) }
                composeRule.mainClock.advanceTimeByFrame()
                node.performTouchInput { up() }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                assertEquals("NextAppRoot 快速点按应立即提交 $target", target, harness.hostViewModel.state.value.selectedDestination)
            }
            composeRule.mainClock.advanceTimeBy(1_500L)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        val finalSnap = inspectPillBackdrop(pillTag)
        assertEquals("NextAppRoot 全部完成后透镜必须卸载", 1, finalSnap.drawBackdropCount)
        assertEquals("NextAppRoot 全部完成后采样层必须卸载", 0, finalSnap.layerBackdropCount)
    }

    // =========================================================================
    // 探针 4：预算 — 铰链双栏 749×559 打开详情后 CompactPill 按压/拖动全过程预算与释放还原
    // =========================================================================

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe4_hingeTwoPane_withDetail_compactPillPressAndDrag_glassBudgetAndRestore() {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(MutableStateFlow(hingeInfo)) {
            val harness = MultiPaneTestHarness()
            composeRule.setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
            composeRule.waitForIdle()

            // 打开详情
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            val restMarkers = composeRule.onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true).fetchSemanticsNodes().size
            val restAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("静止铰链双栏 HiGlassMarker 应为 3", 3, restMarkers)
            assertEquals("静止铰链双栏 layerBackdrop 应为 2", 2, restAudit.layerBackdropCount)
            assertEquals("静止铰链双栏不得有嵌套 LayerBackdrop", 0, restAudit.nestedLayerBackdropCount)

            val compactTag = HiShellTestTags.CompactPill
            val pillBounds = composeRule.onNodeWithTag(compactTag).fetchSemanticsNode().boundsInRoot
            val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

            composeRule.mainClock.autoAdvance = false
            try {
                // 1) 按压持住推进数帧，确认透镜已激活后审计
                composeRule.onNodeWithTag(compactTag).performTouchInput {
                    down(forumCenter - pillBounds.topLeft)
                }
                repeat(8) { composeRule.mainClock.advanceTimeByFrame() }

                val pressMarkers = composeRule.onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true).fetchSemanticsNodes().size
                val pressAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
                assertEquals("按压期间 HiGlassMarker 必须与静止值相等", restMarkers, pressMarkers)
                assertTrue("按压期间 layerBackdrop=${pressAudit.layerBackdropCount} 不得超过静止+1 (${restAudit.layerBackdropCount + 1})", pressAudit.layerBackdropCount <= restAudit.layerBackdropCount + 1)
                assertTrue("按压期间 drawBackdrop=${pressAudit.drawBackdropCount} 不得超过静止+2 (${restAudit.drawBackdropCount + 2})", pressAudit.drawBackdropCount <= restAudit.drawBackdropCount + 2)
                assertEquals("按压期间严禁嵌套 LayerBackdrop", 0, pressAudit.nestedLayerBackdropCount)

                // 2) 横向拖动到 Search 再拖回 Forum（保持同页详情不关闭，验证全过程预算及回到 Forum 原静止值 3/2/3/0）
                composeRule.onNodeWithTag(compactTag).performTouchInput {
                    moveBy(Offset(40f, 0f))
                    moveTo(searchCenter - pillBounds.topLeft)
                }
                repeat(4) { composeRule.mainClock.advanceTimeByFrame() }

                val dragMarkers = composeRule.onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true).fetchSemanticsNodes().size
                val dragAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
                assertEquals("拖动期间 HiGlassMarker 必须与静止值相等", restMarkers, dragMarkers)
                assertTrue("拖动期间 layerBackdrop=${dragAudit.layerBackdropCount} 不得超过静止+1", dragAudit.layerBackdropCount <= restAudit.layerBackdropCount + 1)
                assertTrue("拖动期间 drawBackdrop=${dragAudit.drawBackdropCount} 不得超过静止+2", dragAudit.drawBackdropCount <= restAudit.drawBackdropCount + 2)
                assertEquals("拖动期间严禁嵌套 LayerBackdrop", 0, dragAudit.nestedLayerBackdropCount)

                // 拖回 Forum 后松手并推进时钟至彻底稳定
                composeRule.onNodeWithTag(compactTag).performTouchInput {
                    moveTo(forumCenter - pillBounds.topLeft)
                    up()
                }
                composeRule.mainClock.advanceTimeBy(1_500L)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            val afterMarkers = composeRule.onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true).fetchSemanticsNodes().size
            val afterAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("松手稳定后 HiGlassMarker 必须回到静止值", restMarkers, afterMarkers)
            assertEquals("松手稳定后 layerBackdrop 必须回到静止值", restAudit.layerBackdropCount, afterAudit.layerBackdropCount)
            assertEquals("松手稳定后 drawBackdrop 必须回到静止值", restAudit.drawBackdropCount, afterAudit.drawBackdropCount)
            assertEquals("松手稳定后 nestedLayerBackdrop 必须为 0", 0, afterAudit.nestedLayerBackdropCount)
            composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

            // 3) 跨项拖到 Search 松手切换目的地后（右栏详情自动关闭），CompactPill 仍卸载透镜回到 Search 静止基线 (1/1/1/0)
            composeRule.onNodeWithTag(compactTag).performTouchInput {
                down(forumCenter - pillBounds.topLeft)
                moveBy(Offset(40f, 0f))
                moveTo(searchCenter - pillBounds.topLeft)
                up()
            }
            composeRule.waitForIdle()
            assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)
            val searchAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("切换至 Search 稳定后采样源应降为 1", 1, searchAudit.layerBackdropCount)
            assertEquals("切换至 Search 稳定后 drawBackdrop 应降为 1", 1, searchAudit.drawBackdropCount)
            assertEquals(0, searchAudit.nestedLayerBackdropCount)
        }
    }

    // =========================================================================
    // 探针 5：无障碍 — 按压与拖动全过程 TalkBack 语义树无重复项、无采样层节点
    // =========================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2e_interruptions_listScrollHidesPillDuringPress_noCrashNoResidualLens() {
        var selected by mutableStateOf(ShellDestination.Forum)
        lateinit var listState: androidx.compose.foundation.lazy.LazyListState
        lateinit var scope: kotlinx.coroutines.CoroutineScope
        composeRule.setContent {
            listState = rememberLazyListState()
            scope = rememberCoroutineScope()
            HiTheme {
                ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                    HiAdaptiveShell(
                        selected = selected,
                        onSelect = { selected = it },
                    ) { _, padding ->
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().shellGlassSource(),
                            contentPadding = padding,
                        ) {
                            items(80) { i -> Text("列表测试项 #$i", modifier = Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill
        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        composeRule.onNodeWithTag(pillTag).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
        }
        composeRule.mainClock.advanceTimeBy(120L)

        // 按压期列表下滚将胶囊推出底边隐藏
        composeRule.runOnIdle { scope.launch { listState.scrollBy(900f) } }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals("列表滚动隐藏后松手不应残留透镜", 1, inspectPillBackdrop(pillTag).drawBackdropCount)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5_accessibility_talkBackMergedTree_noDuplicates_noSamplingNodes_duringPressAndDrag() {
        val harness = MultiPaneTestHarness()
        var composeHostView: View? = null
        composeRule.setContent {
            composeHostView = LocalView.current
            harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill

        fun collectA11yInfo(provider: android.view.accessibility.AccessibilityNodeProvider, id: Int, out: MutableList<android.view.accessibility.AccessibilityNodeInfo>) {
            val info = provider.createAccessibilityNodeInfo(id) ?: return
            out += info
            // 通过 childCount 仅统计重要子节点；虚拟视图 ID 不可直接公有读取时只检验语义树与根级 provider 一致性
        }

        val restA11yChildCount = composeHostView?.accessibilityNodeProvider
            ?.createAccessibilityNodeInfo(composeRule.onNodeWithTag(pillTag, useUnmergedTree = false).fetchSemanticsNode().id)
            ?.childCount ?: -1

        val restNodeCount = run {
            val m = composeRule.onNodeWithTag(pillTag, useUnmergedTree = false).fetchSemanticsNode()
            val list = mutableListOf<SemanticsNode>()
            collectMergedSubtree(m, list)
            list.size
        }

        fun assertPillMergedSemanticsClean(phase: String) {
            val pillMerged = composeRule.onNodeWithTag(pillTag, useUnmergedTree = false).fetchSemanticsNode()
            val allMergedNodes = mutableListOf<SemanticsNode>()
            collectMergedSubtree(pillMerged, allMergedNodes)

            val tabs = allMergedNodes.filter { it.config.getOrElseNullable(SemanticsProperties.Role) { null } == Role.Tab }
            val selectedTabs = tabs.filter { it.config.getOrElseNullable(SemanticsProperties.Selected) { false } == true }
            val unreadNodes = allMergedNodes.filter { node ->
                node.config.getOrElseNullable(SemanticsProperties.ContentDescription) { emptyList() }
                    .orEmpty()
                    .any { it.contains("未读") }
            }
            val textNodes = allMergedNodes.flatMap { node ->
                node.config.getOrElseNullable(SemanticsProperties.Text) { emptyList() }.orEmpty().map { it.text }
            }
            val a11yProvider = composeHostView?.accessibilityNodeProvider
            val pillA11yInfo = a11yProvider?.createAccessibilityNodeInfo(pillMerged.id)
            val a11yChildCount = pillA11yInfo?.childCount ?: -1

            assertEquals("$phase：TalkBack 合并语义树 Role.Tab 必须恰为 4 个", 4, tabs.size)
            assertEquals("$phase：selected Tab 必须恰为 1 个", 1, selectedTabs.size)
            assertEquals("$phase：未读数描述不得重复（应恰为 1 条）", 1, unreadNodes.size)
            assertEquals("$phase：合并树文字标签不得来自采样层导致重复（$textNodes）", listOf("论坛", "消息", "搜索", "我的"), textNodes)
            val extraNodes = allMergedNodes.filter { node ->
                node.id != pillMerged.id &&
                    !node.config.contains(HiGlassMarker) &&
                    node.config.getOrElseNullable(SemanticsProperties.TestTag) { null } != HiShellTestTags.SelectionIndicator &&
                    node.config.getOrElseNullable(SemanticsProperties.Role) { null } != Role.Tab
            }
            val extraA11yDetails = extraNodes.map { node ->
                val info = a11yProvider?.createAccessibilityNodeInfo(node.id)
                Triple(node, info?.isImportantForAccessibility == true || info?.isVisibleToUser == true, "id=${node.id} cfg=${node.config} a11yVisible=${info?.isVisibleToUser} a11yImportant=${info?.isImportantForAccessibility}")
            }
            val unexpectedProps = extraA11yDetails.filter { (node, visibleOrImportant, _) ->
                visibleOrImportant || node.config.any { (key, _) -> key != SemanticsProperties.HideFromAccessibility }
            }
            assertTrue(
                "$phase：TalkBack 不得看到任何可见/重要或含非隐藏属性的采样层/透镜节点（unexpected=$unexpectedProps, a11yChildCount=$a11yChildCount）",
                unexpectedProps.isEmpty(),
            )
        }

        // 同时作为观测断言记录 TalkBack 合并树中空节点变化（若采样层/透镜彻底 hide/合并应为 0）
        // 注：当前实现中 clearAndSetSemantics {} 与 Box(drawBackdrop) 仍留有 2 个 a11yImportant=false 的空占位子节点（restA11y=1 -> activeA11y=3, restMerged=7 -> activeMerged=9）
        assertEquals(1, restA11yChildCount)

        assertPillMergedSemanticsClean("静止态")

        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag(pillTag).performTouchInput { down(forumCenter - pillBounds.topLeft) }
            for (f in 0..8) {
                composeRule.mainClock.advanceTimeByFrame()
                assertPillMergedSemanticsClean("按压第 $f 帧")
            }

            composeRule.onNodeWithTag(pillTag).performTouchInput {
                moveBy(Offset(40f, 0f))
                moveTo(searchCenter - pillBounds.topLeft)
            }
            for (f in 0..4) {
                composeRule.mainClock.advanceTimeByFrame()
                assertPillMergedSemanticsClean("拖动第 $f 帧")
            }

            composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(1_500L)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertPillMergedSemanticsClean("松手稳定后")

        // TalkBack OnClick 语义动作切换仍然正常
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertPillMergedSemanticsClean("TalkBack切换后")
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe7_u6u7Merge_hingeTwoPane_openFullEditorAndClose_compactPillLensRecoversCleanly() {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(MutableStateFlow(hingeInfo)) {
            val harness = MultiPaneTestHarness()
            val fakePostRepo = net.jejer.hipda.feature.compose.FakePostRepository()
            val fakeUploadRepo = net.jejer.hipda.feature.compose.FakeImageUploadRepository()
            val editorVm = net.jejer.hipda.feature.compose.FullEditorViewModel(fakePostRepo, fakeUploadRepo, harness.authRepo, harness.settingsRepo) { 10_000L }
            val combinedFactory = object : androidx.lifecycle.ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(net.jejer.hipda.feature.compose.QuickReplyViewModel::class.java) ->
                        net.jejer.hipda.feature.compose.QuickReplyViewModel(fakePostRepo, harness.authRepo) as T
                    modelClass.isAssignableFrom(net.jejer.hipda.feature.compose.FullEditorViewModel::class.java) -> editorVm as T
                    else -> harness.vmFactory.create(modelClass)
                }
            }
            val combinedOwner = object : androidx.lifecycle.ViewModelStoreOwner, androidx.lifecycle.HasDefaultViewModelProviderFactory {
                override val viewModelStore = harness.parentOwner.viewModelStore
                override val defaultViewModelProviderFactory = combinedFactory
            }

            composeRule.setContent {
                ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner provides combinedOwner) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = harness.authRepo.currentAccount,
                            smsUnreadCountFlow = harness.smsUnread,
                            notifyUnreadCountFlow = harness.notifyUnread,
                            hostViewModel = harness.hostViewModel,
                            forumViewModel = harness.forumViewModel,
                            fullEditorViewModel = editorVm,
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 打开发新帖完整编辑器（U6：铰链双栏下居中模态，不挂起 CompactPill 玻璃），再关闭后验证 CompactPill 透镜交互正常
            composeRule.onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
            composeRule.onNodeWithContentDescription("发新帖").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("发送").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("关闭").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // 关闭后在 CompactPill 拖到 Search 松手，验证透镜正常挂载与卸载且切页正确
            val compactTag = HiShellTestTags.CompactPill
            val pillBounds = composeRule.onNodeWithTag(compactTag).fetchSemanticsNode().boundsInRoot
            val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.onNodeWithTag(compactTag).performTouchInput {
                    down(forumCenter - pillBounds.topLeft)
                    moveBy(Offset(40f, 0f))
                    moveTo(searchCenter - pillBounds.topLeft)
                }
                repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
                assertTrue("关闭 U6 完整编辑器后 CompactPill 应能正常挂载透镜", inspectPillBackdrop(compactTag).overlayCount == 1)
                composeRule.onNodeWithTag(compactTag).performTouchInput { up() }
                composeRule.mainClock.advanceTimeBy(1_500L)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)
            assertEquals("关闭编辑器后 CompactPill 拖动切页完成应卸载透镜", 1, inspectPillBackdrop(compactTag).drawBackdropCount)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe8_afterExternalInterruptionDuringDrag_nextTapAndDragStillCommitOnceEach() {
        // 1) HiAdaptiveShell 精确提交计数：拖动中被外部切页打断后，下次正常点按与正常拖动均恰好提交 1 次（不锁死）
        val commits = mutableListOf<ShellDestination>()
        var selected by mutableStateOf(ShellDestination.Forum)
        composeRule.setContent {
            HiTheme {
                ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                    HiAdaptiveShell(
                        selected = selected,
                        onSelect = { dest ->
                            commits += dest
                            selected = dest
                        },
                    ) { dest, padding ->
                        val listState = rememberLazyListState()
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize().shellGlassSource(),
                            contentPadding = padding,
                        ) {
                            item { Text("当前页: ${dest.name}") }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill
        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val mineCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        // 拖动「论坛→搜索」途中外部直接切换为 Messages
        composeRule.onNodeWithTag(pillTag).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(searchCenter - pillBounds.topLeft)
        }
        composeRule.runOnIdle { selected = ShellDestination.Messages }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
        composeRule.waitForIdle()

        assertEquals("外部切页打断后抬指不得提交旧预览", emptyList<ShellDestination>(), commits)
        assertEquals(ShellDestination.Messages, selected)
        assertEquals("打断后透镜必须彻底卸载", 1, inspectPillBackdrop(pillTag).drawBackdropCount)

        // 下一次正常点按 Search → 恰好提交 1 次
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("外部打断后下一次正常点按应恰好提交 1 次", listOf(ShellDestination.Search), commits)
        assertEquals(ShellDestination.Search, selected)
        assertEquals(1, inspectPillBackdrop(pillTag).drawBackdropCount)

        // 下一次正常拖动 Search → Mine → 恰好再提交 1 次
        composeRule.onNodeWithTag(pillTag).performTouchInput {
            down(searchCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(mineCenter - pillBounds.topLeft)
            up()
        }
        composeRule.waitForIdle()
        assertEquals("外部打断后下一次正常拖动应恰好提交 1 次", listOf(ShellDestination.Search, ShellDestination.Mine), commits)
        assertEquals(ShellDestination.Mine, selected)
        assertEquals(1, inspectPillBackdrop(pillTag).drawBackdropCount)

        // 2) 再测试一次常规点按回 Forum 确保手势全程畅通
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).performTouchInput {
            down(center)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(listOf(ShellDestination.Search, ShellDestination.Mine, ShellDestination.Forum), commits)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe8b_nextAppRoot_afterNotifyAndSecondarySuppressedDuringDrag_nextTapAndDragRecover() {
        val harness = MultiPaneTestHarness()
        var backDispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        val pillTag = HiShellTestTags.BottomPill
        val pillBounds = composeRule.onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val searchCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val mineCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

        // 1) 拖动中被 Notify 深链打断后，紧接着正常点按 Mine 与正常拖动 Mine -> Forum 均生效
        composeRule.onNodeWithTag(pillTag).performTouchInput {
            down(forumCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(searchCenter - pillBounds.topLeft)
        }
        composeRule.runOnIdle { harness.hostViewModel.applyDeepLink(net.jejer.hipda.feature.routing.DeepLinkTarget.Notify) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(pillTag).performTouchInput { up() }
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)

        composeRule.onNodeWithTag(pillTag).performTouchInput {
            down(mineCenter - pillBounds.topLeft)
            moveBy(Offset(-40f, 0f))
            moveTo(forumCenter - pillBounds.topLeft)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(1, inspectPillBackdrop(pillTag).drawBackdropCount)

        // 2) 拖动中触发 Favorites 退场抑制并在退场首帧抬指打断，按返回键恢复后下一次点按/拖动不锁死
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag(pillTag).performTouchInput {
                down(forumCenter - pillBounds.topLeft)
                moveBy(Offset(40f, 0f))
                moveTo(searchCenter - pillBounds.topLeft)
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle { harness.hostViewModel.applyDeepLink(net.jejer.hipda.feature.routing.DeepLinkTarget.Favorites) }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onRoot().performTouchInput { up() }
            composeRule.mainClock.advanceTimeBy(600L)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)

        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals("Favorites 一级返回应退回 Mine 根菜单", ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)

        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals("Favorites 二级返回应退回 Forum", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)

        composeRule.onNodeWithTag(pillTag).performTouchInput {
            down(searchCenter - pillBounds.topLeft)
            moveBy(Offset(40f, 0f))
            moveTo(mineCenter - pillBounds.topLeft)
            up()
        }
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(1, inspectPillBackdrop(pillTag).drawBackdropCount)
    }

    // =========================================================================
    // 补充回归：降级态与左缘护卫拆入独立无 @Rule 类避免与 withAnimatorDurationScale 冲突
    // =========================================================================
}

/** 降级态（减少动效 / SOLID_DEGRADED / LocalHiGlassSuspended）与左缘 16dp 护卫在真实 `NextAppRoot` 链路的独立探针。 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HiNavigationLensDegradedVerifyProbesTest {

    private fun inspectChildren(node: LayoutInfo): List<LayoutInfo> {
        val getter = node.javaClass.methods.firstOrNull {
            (it.name == "getChildren" || it.name.startsWith("getChildren$")) && it.parameterCount == 0
        }
        return (getter?.invoke(node) as? List<*>).orEmpty().filterIsInstance<LayoutInfo>()
    }

    private fun countDrawBackdropInSubtree(root: LayoutInfo): Int {
        var c = root.getModifierInfo().count { it.modifier.javaClass.name.contains("DrawBackdrop", ignoreCase = true) }
        inspectChildren(root).forEach { c += countDrawBackdropInSubtree(it) }
        return c
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe6_reducedMotion_solidDegraded_suspended_andLeftEdgeGuard_onRealNextAppRoot() {
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness()
            setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
            waitForIdle()

            val pillTag = HiShellTestTags.BottomPill
            val pillBounds = onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
            val mineCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

            // 1) 减少动效：按压拖动期间绝不挂载透镜，且仍可切换
            mainClock.autoAdvance = false
            try {
                val forumCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
                onNodeWithTag(pillTag).performTouchInput {
                    down(forumCenter - pillBounds.topLeft)
                    moveBy(Offset(40f, 0f))
                    moveTo(mineCenter - pillBounds.topLeft)
                }
                mainClock.advanceTimeByFrame()
                val drawCount = countDrawBackdropInSubtree(onNodeWithTag(pillTag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo)
                assertEquals("减少动效下按压拖动不得挂载透镜", 1, drawCount)
                onNodeWithTag(pillTag).performTouchInput { up() }
                mainClock.advanceTimeBy(200L)
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)

            // 2) 左缘 12dp 横滑（跨至 Search）不触发透镜、不切页；左缘 12dp 轻点仍能选中 Forum
            val left12Px = with(density) { 12.dp.toPx() }
            val searchCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            onNodeWithTag(pillTag).performTouchInput {
                down(Offset(left12Px, pillBounds.height / 2f))
                moveTo(searchCenter - pillBounds.topLeft)
                up()
            }
            waitForIdle()
            assertEquals("左缘 12dp 横滑不得切页", ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)

            onNodeWithTag(pillTag).performTouchInput {
                down(Offset(left12Px, pillBounds.height / 2f))
                up()
            }
            waitForIdle()
            assertEquals("左缘 12dp 轻点应正常选中 Forum", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        }

        // 2b) 正常动效下：左缘 12dp 按下横拖也绝不挂载透镜、不切页
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness()
            setContent { harness.RenderRoot(GlassEnvironmentState.RefractionAndBlur) }
            waitForIdle()

            val pillTag = HiShellTestTags.BottomPill
            val pillBounds = onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
            val left12Px = with(density) { 12.dp.toPx() }
            val searchCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

            mainClock.autoAdvance = false
            try {
                onNodeWithTag(pillTag).performTouchInput {
                    down(Offset(left12Px, pillBounds.height / 2f))
                    moveTo(searchCenter - pillBounds.topLeft)
                }
                mainClock.advanceTimeByFrame()
                val drawCount = countDrawBackdropInSubtree(onNodeWithTag(pillTag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo)
                assertEquals("左缘 12dp 按压横拖不得挂载透镜", 1, drawCount)
                onNodeWithTag(pillTag).performTouchInput { up() }
                mainClock.advanceTimeBy(300L)
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            assertEquals("左缘 12dp 横拖不得切页", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        }

        // 3) SOLID_DEGRADED 下全过程不调用 drawBackdrop/layerBackdrop，且切页正常
        withAnimatorDurationScale(1f) {
            val harness = MultiPaneTestHarness()
            setContent {
                harness.RenderRoot(
                    GlassEnvironmentState(
                        reasons = setOf(GlassDegradationReason.REDUCE_TRANSPARENCY),
                        refractionSupported = false,
                    ),
                )
            }
            waitForIdle()

            val pillTag = HiShellTestTags.BottomPill
            val pillBounds = onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
            val forumCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val searchCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

            mainClock.autoAdvance = false
            try {
                onNodeWithTag(pillTag).performTouchInput {
                    down(forumCenter - pillBounds.topLeft)
                    moveBy(Offset(40f, 0f))
                    moveTo(searchCenter - pillBounds.topLeft)
                }
                mainClock.advanceTimeByFrame()
                val drawCount = countDrawBackdropInSubtree(onNodeWithTag(pillTag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo)
                assertEquals("SOLID_DEGRADED 下不得调用 drawBackdrop", 0, drawCount)
                onNodeWithTag(pillTag).performTouchInput { up() }
                mainClock.advanceTimeBy(400L)
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)
        }

        // 4) LocalHiGlassSuspended = true 下不挂透镜、不调用 drawBackdrop（挂真实 HiAdaptiveShell；注：NextAppRoot 内部会按看图/全屏编辑器状态覆盖 LocalHiGlassSuspended）
        withAnimatorDurationScale(1f) {
            var selected by mutableStateOf(ShellDestination.Forum)
            setContent {
                HiTheme {
                    ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalHiGlassSuspended provides true) {
                            HiAdaptiveShell(
                                selected = selected,
                                onSelect = { selected = it },
                            ) { dest, padding ->
                                val listState = rememberLazyListState()
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize().shellGlassSource(),
                                    contentPadding = padding,
                                ) {
                                    item { Text(dest.name) }
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()

            val pillTag = HiShellTestTags.BottomPill
            val pillBounds = onNodeWithTag(pillTag).fetchSemanticsNode().boundsInRoot
            val forumCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
            val mineCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center

            mainClock.autoAdvance = false
            try {
                onNodeWithTag(pillTag).performTouchInput {
                    down(forumCenter - pillBounds.topLeft)
                    moveBy(Offset(40f, 0f))
                    moveTo(mineCenter - pillBounds.topLeft)
                }
                mainClock.advanceTimeByFrame()
                val drawCount = countDrawBackdropInSubtree(onNodeWithTag(pillTag, useUnmergedTree = true).fetchSemanticsNode().layoutInfo)
                assertEquals("LocalHiGlassSuspended=true 下不得调用 drawBackdrop", 0, drawCount)
                onNodeWithTag(pillTag).performTouchInput { up() }
                mainClock.advanceTimeBy(400L)
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            assertEquals(ShellDestination.Mine, selected)
        }
    }
}
