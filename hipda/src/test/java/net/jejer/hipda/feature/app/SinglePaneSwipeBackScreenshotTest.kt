package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U29 单栏帖子详情跟手返回到进度 0.5 时的浅/深截图基线（2 张）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class SinglePaneSwipeBackScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun multipane_w411_h891_swipe_back_half_light() = captureHalfProgress(
        name = "multipane_w411_h891_swipe_back_half_light",
        themeMode = ThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun multipane_w411_h891_swipe_back_half_dark() = captureHalfProgress(
        name = "multipane_w411_h891_swipe_back_half_dark",
        themeMode = ThemeMode.DARK,
    )

    private fun captureHalfProgress(name: String, themeMode: ThemeMode) {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(themeMode = themeMode),
            richSampleContent = true,
        )
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot(glassEnvironment = GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("折腾折叠屏客户端：三栏阅读与实时液态玻璃深度体验").performClick()
        composeRule.waitForIdle()
        val backRest = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot

        composeRule.runOnIdle {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(400f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.waitForIdle()

        val backHalf = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
        assertEquals("进度 0.5 截图必须处于 0.95±0.01 缩放态", 0.95f, backHalf.width / backRest.width, 0.01f)
        composeRule.onNodeWithText("入手一台二手便携墨水屏做随身书单记录，聊聊一周感受").assertIsDisplayed()
        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        composeRule.onRoot().captureHiSnapshot(name)
    }
}
