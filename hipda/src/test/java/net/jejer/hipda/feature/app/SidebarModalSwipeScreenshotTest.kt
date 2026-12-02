package net.jejer.hipda.feature.app

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.SHELL_SIDEBAR_MODAL_WIDTH_DP
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U30 侧栏浮层右滑跟手拉出一半（50% = 120dp）时的浅/深 Roborazzi 截图基线（2 张）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class SidebarModalSwipeScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u30_sidebar_swipe_half_w411_light() = captureHalfOpen(
        name = "u30_sidebar_swipe_half_w411_light",
        themeMode = ThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u30_sidebar_swipe_half_w411_dark() = captureHalfOpen(
        name = "u30_sidebar_swipe_half_w411_dark",
        themeMode = ThemeMode.DARK,
    )

    private fun captureHalfOpen(name: String, themeMode: ThemeMode) {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(
                themeMode = themeMode,
                forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
            ),
            richSampleContent = true,
        )

        composeRule.setContent {
            harness.RenderRoot(glassEnvironment = GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        // 屏幕内部平滑右滑 120dp（240dp 浮层的一半）且保持按下态，避免列表项触发按压水波纹
        val halfDrawerPx = with(composeRule.density) { (SHELL_SIDEBAR_MODAL_WIDTH_DP / 2f).dp.toPx() }
        composeRule.onRoot().performTouchInput {
            down(Offset(width * 0.35f, height * 0.55f))
            repeat(6) { moveBy(Offset(halfDrawerPx / 6f, 0f), delayMillis = 16L) }
        }
        composeRule.waitForIdle()

        val drawerBounds = composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer)
            .assertIsDisplayed()
            .fetchSemanticsNode()
            .boundsInRoot
        assertEquals(
            "拉出一半截图浮层可见右缘应为 120dp（±1dp）",
            halfDrawerPx,
            drawerBounds.right,
            with(composeRule.density) { 1.dp.toPx() },
        )
        assertEquals(
            "拉出一半截图浮层左缘应为 -120dp（±1dp）",
            -halfDrawerPx,
            drawerBounds.left,
            with(composeRule.density) { 1.dp.toPx() },
        )
        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        composeRule.onRoot().captureHiSnapshot(name)
    }
}
