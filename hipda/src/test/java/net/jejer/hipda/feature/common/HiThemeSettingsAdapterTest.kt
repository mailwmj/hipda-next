package net.jejer.hipda.feature.common

import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.LightBackground
import net.jejer.hipda.data.settings.LineSpacing
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiLineHeightPreset
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.HiThemeSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HiThemeSettingsAdapterTest {

    @Test
    fun defaultAppSettings_mapsLosslesslyToDefaultHiThemeConfig() {
        val config = HiThemeSettingsAdapter.toThemeConfig(AppSettings())
        assertEquals(HiThemeMode.SYSTEM, config.themeMode)
        assertFalse(config.pureBlack)
        assertEquals(HiLightBackground.STANDARD, config.lightBackground)
        assertEquals(HiThemeSeed.Wallpaper, config.seed)
        assertEquals(HiFontSizeStep.STEP_3, config.fontSizeStep)
        assertEquals(HiLineHeightPreset.STANDARD, config.lineHeightPreset)
    }

    @Test
    fun lightBackground_mapsAllFourEnumVariantsLosslessly() {
        val expectedPairs = listOf(
            LightBackground.STANDARD to HiLightBackground.STANDARD,
            LightBackground.PURE_WHITE to HiLightBackground.PURE_WHITE,
            LightBackground.WARM_PAPER to HiLightBackground.WARM_PAPER,
            LightBackground.PALE_GREEN to HiLightBackground.PALE_GREEN,
        )
        assertEquals(LightBackground.entries.size, expectedPairs.size)
        assertEquals(HiLightBackground.entries.size, expectedPairs.size)
        expectedPairs.forEach { (setting, expected) ->
            val config = HiThemeSettingsAdapter.toThemeConfig(AppSettings(lightBackground = setting))
            assertEquals("Expected $setting -> $expected", expected, config.lightBackground)
        }
    }

    @Test
    fun themeModePureBlackAndLineSpacing_mapAllEnumVariants() {
        val darkCompact = HiThemeSettingsAdapter.toThemeConfig(
            AppSettings(
                themeMode = ThemeMode.DARK,
                pureBlack = true,
                lineSpacing = LineSpacing.COMPACT,
            ),
        )
        assertEquals(HiThemeMode.DARK, darkCompact.themeMode)
        assertTrue(darkCompact.pureBlack)
        assertEquals(HiLineHeightPreset.COMPACT, darkCompact.lineHeightPreset)

        val lightLoose = HiThemeSettingsAdapter.toThemeConfig(
            AppSettings(
                themeMode = ThemeMode.LIGHT,
                pureBlack = false,
                lineSpacing = LineSpacing.LOOSE,
            ),
        )
        assertEquals(HiThemeMode.LIGHT, lightLoose.themeMode)
        assertFalse(lightLoose.pureBlack)
        assertEquals(HiLineHeightPreset.RELAXED, lightLoose.lineHeightPreset)
    }

    @Test
    fun themeSeed_handlesWallpaperAllPresetsAndUnknownFallbackToBrand() {
        assertEquals(HiThemeSeed.Wallpaper, HiThemeSettingsAdapter.resolveThemeSeed(AppSettings.THEME_SEED_WALLPAPER))
        assertEquals(HiThemeSeed.Wallpaper, HiThemeSettingsAdapter.resolveThemeSeed("wallpaper"))

        for (preset in HiColorPresets.ALL) {
            assertEquals(preset.toSeed(), HiThemeSettingsAdapter.resolveThemeSeed(preset.id))
        }

        assertEquals(HiColorPresets.Brand.toSeed(), HiThemeSettingsAdapter.resolveThemeSeed("unknown_seed_id"))
        assertEquals(HiColorPresets.Brand.toSeed(), HiThemeSettingsAdapter.resolveThemeSeed(""))
    }

    @Test
    fun fontStep_mapsZeroIndexedStepsAndClampsOutOfRange() {
        assertEquals(HiFontSizeStep.STEP_1, HiThemeSettingsAdapter.resolveFontSizeStep(-2))
        val expected = listOf(
            HiFontSizeStep.STEP_1,
            HiFontSizeStep.STEP_2,
            HiFontSizeStep.STEP_3,
            HiFontSizeStep.STEP_4,
            HiFontSizeStep.STEP_5,
            HiFontSizeStep.STEP_6,
            HiFontSizeStep.STEP_7,
            HiFontSizeStep.STEP_8,
            HiFontSizeStep.STEP_9,
            HiFontSizeStep.STEP_10,
        )
        expected.forEachIndexed { index, step ->
            assertEquals("fontStep=$index 应映射到 $step", step, HiThemeSettingsAdapter.resolveFontSizeStep(index))
        }
        assertEquals(HiFontSizeStep.STEP_10, HiThemeSettingsAdapter.resolveFontSizeStep(10))
        assertEquals(HiFontSizeStep.STEP_10, HiThemeSettingsAdapter.resolveFontSizeStep(99))
    }
}
