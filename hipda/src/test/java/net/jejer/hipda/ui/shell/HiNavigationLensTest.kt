package net.jejer.hipda.ui.shell

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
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
import net.jejer.hipda.feature.app.auditGlassModifiers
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
    private var compact = false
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
