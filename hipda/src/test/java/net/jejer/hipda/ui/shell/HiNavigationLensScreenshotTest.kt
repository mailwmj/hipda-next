package net.jejer.hipda.ui.shell

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiShapeTokens
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val QUALIFIER_PHONE_411_891 = "w411dp-h891dp-xhdpi"

/**
 * 底部导航胶囊按压态液态透镜的 2 张冻结时钟 Roborazzi 截图基线（BottomPill 浅色、深色）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = QUALIFIER_PHONE_411_891)
class HiNavigationLensScreenshotTest {

    @Test
    fun shell_pill_lens_pressed_w411_h891_light() = capturePressedLens(
        name = "shell_pill_lens_pressed_w411_h891_light",
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    fun shell_pill_lens_pressed_w411_h891_dark() = capturePressedLens(
        name = "shell_pill_lens_pressed_w411_h891_dark",
        themeMode = HiThemeMode.DARK,
    )

    private fun capturePressedLens(
        name: String,
        themeMode: HiThemeMode,
    ) = withAnimatorDurationScale(1f) {
        setContent {
            HiTheme(themeMode = themeMode, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                        messagesUnreadCount = 3,
                    ) { _, _ ->
                        val cs = MaterialTheme.colorScheme
                        val stripes = listOf(
                            Color(0xFF2E7D32),
                            Color(0xFF1565C0),
                            Color(0xFFC62828),
                            Color(0xFFEF6C00),
                            Color(0xFF6A1B9A),
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(14) { index ->
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(HiShapeTokens.Medium)
                                        .background(cs.surfaceContainerLow)
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(HiShapeTokens.Full)
                                                .background(stripes[index % stripes.size]),
                                        )
                                        Text(
                                            text = "底部导航液态透镜采样背景卡片 #${index + 1}",
                                            style = HiTheme.typography.threadTitle,
                                            color = cs.onSurface,
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(28.dp)
                                            .clip(HiShapeTokens.Small)
                                            .background(stripes[(index + 2) % stripes.size].copy(alpha = 0.7f)),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()

        val pillBounds = onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val searchCenter = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).fetchSemanticsNode().boundsInRoot.center
        val localPress = searchCenter - pillBounds.topLeft

        mainClock.autoAdvance = false
        try {
            onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput { down(localPress) }
            repeat(30) { mainClock.advanceTimeByFrame() }
            val glassCount = onAllNodes(
                matcher = SemanticsMatcher.expectValue(HiGlassMarker, true),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().size
            assertEquals("按压透镜期间 HiGlassMarker 必须仍为 1", 1, glassCount)
            onRoot().captureHiSnapshot(name)
        } finally {
            mainClock.autoAdvance = true
        }
    }
}
