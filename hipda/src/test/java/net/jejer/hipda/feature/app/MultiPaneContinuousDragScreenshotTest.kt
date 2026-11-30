package net.jejer.hipda.feature.app

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * M2 三栏中右分隔线连续拖动新增 Roborazzi 截图基线（共 2 张）：
 * 1. `multipane_drag_min220_w749_light`：`749×559` 拖至 `220dp` 中栏下限 + 右栏 `465dp ≥ 360dp`；
 * 2. `multipane_drag_custom_w933_dark`：`933×696` 连续拖至自定义中间宽 `340dp`，深色模式。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class MultiPaneContinuousDragScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun paneMatcher(title: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun multipane_drag_min220_w749_light() {
        val harness = createHarness(ThemeMode.LIGHT)
        composeRule.setContent {
            harness.RenderRoot(glassEnvironment = GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        val density = composeRule.density
        // 749×559 默认中栏 274dp -> 向左连续拖动 54dp 落到 220dp 下限
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            moveBy(Offset(with(density) { -27.dp.toPx() }, 0f))
            advanceEventTime(16L)
            moveBy(Offset(with(density) { -27.dp.toPx() }, 0f))
            advanceEventTime(16L)
            up()
        }
        composeRule.waitForIdle()

        val listWidthDp = with(density) {
            composeRule.onNode(paneMatcher("列表")).fetchSemanticsNode().boundsInRoot.width.toDp().value
        }
        val detailWidthDp = with(density) {
            composeRule.onNode(paneMatcher("正文")).fetchSemanticsNode().boundsInRoot.width.toDp().value
        }
        assertEquals("749×559 连续拖至 220dp 下限应停留在 220dp", 220f, listWidthDp, 1f)
        assertTrue("右栏必须守住 ≥ 360dp 底线（预期 465dp），实际=$detailWidthDp", detailWidthDp >= 464f)
        assertEquals(220, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        composeRule.onRoot().captureHiSnapshot("multipane_drag_min220_w749_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun multipane_drag_custom_w933_dark() {
        val harness = createHarness(ThemeMode.DARK)
        composeRule.setContent {
            harness.RenderRoot(glassEnvironment = GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        val density = composeRule.density
        // 933×696 默认中栏 298dp -> 向右连续拖动 42dp 落到 340dp 自定义宽
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            moveBy(Offset(with(density) { 21.dp.toPx() }, 0f))
            advanceEventTime(16L)
            moveBy(Offset(with(density) { 21.dp.toPx() }, 0f))
            advanceEventTime(16L)
            up()
        }
        composeRule.waitForIdle()

        val listWidthDp = with(density) {
            composeRule.onNode(paneMatcher("列表")).fetchSemanticsNode().boundsInRoot.width.toDp().value
        }
        val detailWidthDp = with(density) {
            composeRule.onNode(paneMatcher("正文")).fetchSemanticsNode().boundsInRoot.width.toDp().value
        }
        assertEquals("933×696 连续拖至自定义宽应停留在 340dp", 340f, listWidthDp, 1f)
        assertTrue("右栏必须守住 ≥ 360dp 底线（预期 406dp），实际=$detailWidthDp", detailWidthDp >= 405f)
        assertEquals(340, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        composeRule.onRoot().captureHiSnapshot("multipane_drag_custom_w933_dark")
    }

    private fun createHarness(themeMode: ThemeMode): MultiPaneTestHarness = MultiPaneTestHarness(
        initialSettings = AppSettings(themeMode = themeMode),
        richSampleContent = true,
    ).apply {
        hostViewModel.openThread(
            ThreadNavArgs(
                tid = "1001",
                title = "折腾折叠屏客户端：三栏阅读与实时液态玻璃深度体验",
                fid = 2,
                forumName = "Discovery",
                author = "linus_hi",
            ),
        )
    }
}
