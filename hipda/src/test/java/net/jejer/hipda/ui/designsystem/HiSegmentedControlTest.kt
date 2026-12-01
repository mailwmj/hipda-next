package net.jejer.hipda.ui.designsystem

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class HiSegmentedControlTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun selectionChangesSemanticsAndMovesIndicatorOnSubsequentFrames() = checkSelection(scale = 1f, themeMode = HiThemeMode.LIGHT)

    @Test
    fun reducedMotionDrawsIndicatorAtNewSelectionOnFirstFrame() = checkSelection(scale = 0f, themeMode = HiThemeMode.LIGHT)

    @Test
    fun darkModeUsesSurfaceContainerHighestThumbOnSurfaceContainerTrack() =
        checkSelection(scale = 0f, themeMode = HiThemeMode.DARK, pureBlack = false)

    @Test
    fun pureBlackModeUsesSurfaceContainerHighestThumbOnSurfaceContainerTrack() =
        checkSelection(scale = 0f, themeMode = HiThemeMode.DARK, pureBlack = true)

    @Test
    fun emptyLabelsAndOutOfRangeSelectionDoNotCrash() {
        with(composeRule) {
            setContent {
                HiTheme {
                    HiSegmentedControl(emptyList(), selectedIndex = 0) {}
                    HiSegmentedControl(listOf("浅色", "深色"), selectedIndex = -1) {}
                }
            }
            onNodeWithText("浅色").assertIsSelected()
            onNodeWithText("深色").assertIsNotSelected()
        }
    }

    @Test
    fun largeSystemFontScale160IsCappedTo125InsideSegmentedControl() {
        composeRule.setContent {
            val baseDensity = LocalDensity.current.density
            HiTheme {
                Column {
                    CompositionLocalProvider(LocalDensity provides Density(density = baseDensity, fontScale = 1.6f)) {
                        HiSegmentedControl(listOf("跟随系统", "浅色", "深色"), selectedIndex = 0) {}
                        HiCappedFontScale {
                            HiSegmentedControl(listOf("嵌套幂等", "二", "三"), selectedIndex = 0) {}
                        }
                    }
                    CompositionLocalProvider(LocalDensity provides Density(density = baseDensity, fontScale = HI_CHROME_MAX_FONT_SCALE)) {
                        HiSegmentedControl(listOf("对照基线", "浅色", "深色"), selectedIndex = 0) {}
                    }
                }
            }
        }
        val layout160 = textLayoutFor("跟随系统")
        val layoutNested = textLayoutFor("嵌套幂等")
        val layout125 = textLayoutFor("对照基线")
        assertEquals(HI_CHROME_MAX_FONT_SCALE, layout160.layoutInput.density.fontScale, 0.001f)
        assertEquals(HI_CHROME_MAX_FONT_SCALE, layoutNested.layoutInput.density.fontScale, 0.001f)
        assertEquals(layout125.size.height, layout160.size.height)
        assertFalse(
            "1.6x 封顶到 1.25x 后标签不得被省略号截断（wOverflow=${layout160.didOverflowWidth}, hOverflow=${layout160.didOverflowHeight}, size=${layout160.size}）",
            layout160.isLineEllipsized(0),
        )
    }

    private fun textLayoutFor(label: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node = composeRule.onNodeWithText(label).fetchSemanticsNode()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("分段标签 $label 应暴露文本布局结果", action?.invoke(results) == true && results.isNotEmpty())
        return results.first()
    }

    private fun checkSelection(
        scale: Float,
        themeMode: HiThemeMode = HiThemeMode.LIGHT,
        pureBlack: Boolean = false,
    ) = with(composeRule) {
        val selected = mutableIntStateOf(0)
        val labels = listOf("12", "13", "14", "16", "18")
        var indicatorColor = 0
        var trackColor = 0
        setContent {
            HiTheme(
                themeMode = themeMode,
                pureBlack = pureBlack,
                motionDurationScale = object : MotionDurationScale {
                    override val scaleFactor = scale
                },
            ) {
                indicatorColor = if (HiTheme.state.darkTheme) {
                    MaterialTheme.colorScheme.surfaceContainerHighest.toArgb()
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest.toArgb()
                }
                trackColor = MaterialTheme.colorScheme.surfaceContainer.toArgb()
                HiSegmentedControl(labels, selected.intValue, Modifier.testTag("segments")) { selected.intValue = it }
            }
        }
        val first = onNodeWithText(labels.first()).assertIsSelected()
        val last = onNodeWithText(labels.last()).assertIsNotSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        assertEquals(indicatorColor to trackColor, indicatorEndColors())

        mainClock.autoAdvance = false
        try {
            last.performClick()
            mainClock.advanceTimeByFrame()
            first.assertIsNotSelected()
            last.assertIsSelected()
            if (scale == 0f) {
                assertEquals(trackColor to indicatorColor, indicatorEndColors())
            } else {
                assertEquals(indicatorColor to trackColor, indicatorEndColors())
            }
        } finally {
            mainClock.autoAdvance = true
        }
        assertEquals(trackColor to indicatorColor, indicatorEndColors())
    }

    private fun indicatorEndColors(): Pair<Int, Int> {
        val pixels = composeRule.onNodeWithTag("segments").captureToImage().toPixelMap()
        val y = pixels.height / 4
        return pixels[pixels.width / 10, y].toArgb() to pixels[pixels.width * 9 / 10, y].toArgb()
    }
}
