package net.jejer.hipda.ui.designsystem

import android.app.Application
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class HiThemeTokensTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun fontSizeSteps_match14To30SpWithDefault16SpAndCappedMaterialTypography() {
        val expectedSp = listOf(14f, 15f, 16f, 17f, 18f, 20f, 22f, 24f, 27f, 30f)
        assertEquals(expectedSp, HiFontSizeStep.entries.map { it.baseSp })
        assertEquals(HiFontSizeStep.STEP_3, HiFontSizeStep.DEFAULT)
        assertEquals(16f, HiFontSizeStep.DEFAULT.baseSp, 0.001f)
        HiFontSizeStep.entries.forEachIndexed { idx, step ->
            assertEquals(idx + 1, step.level)
            assertEquals(step, HiFontSizeStep.fromLevel(idx + 1))
        }
        assertEquals(HiFontSizeStep.DEFAULT, HiFontSizeStep.fromLevel(0))
        assertEquals(HiFontSizeStep.DEFAULT, HiFontSizeStep.fromLevel(11))
        assertEquals(HiFontSizeStep.DEFAULT, HiFontSizeStep.fromLevel(99))

        HiFontSizeStep.entries.forEach { step ->
            val chromeDelta = step.deltaSp.coerceIn(-2f, 2f)
            val cappedBase = 16f + chromeDelta
            HiLineHeightPreset.entries.forEach { preset ->
                val tokens = hiTypographyTokens(fontSizeStep = step, lineHeightPreset = preset)
                val mt = tokens.materialTypography

                // 正文与列表标题随全部 10 档（14–30sp）线性生效
                assertEquals(step.baseSp.sp, tokens.postBody.fontSize)
                assertEquals(step.baseSp * preset.multiplier, tokens.postBody.lineHeight.value, 0.01f)
                assertEquals(step.baseSp.sp, tokens.threadTitle.fontSize)
                assertEquals(step.baseSp * HI_LIST_TITLE_LINE_HEIGHT_MULTIPLIER, tokens.threadTitle.lineHeight.value, 0.01f)
                assertEquals(step.baseSp.sp, tokens.threadTitleRead.fontSize)
                assertEquals(step.baseSp * HI_LIST_TITLE_LINE_HEIGHT_MULTIPLIER, tokens.threadTitleRead.lineHeight.value, 0.01f)
                assertEquals(FontFamily.Default, tokens.postBody.fontFamily)
                assertEquals(FontFamily.Default, tokens.threadTitle.fontFamily)

                // MaterialTheme.typography 全系增量严格封顶 ±2sp（0..4 档逐值兼容，5..9 档不再膨胀）
                assertEquals((24f + chromeDelta).sp, mt.headlineMedium.fontSize)
                assertEquals((24f + chromeDelta) * 1.3f, mt.headlineMedium.lineHeight.value, 0.01f)
                assertEquals((20f + chromeDelta).sp, mt.headlineSmall.fontSize)
                assertEquals((20f + chromeDelta) * 1.35f, mt.headlineSmall.lineHeight.value, 0.01f)
                assertEquals((18f + chromeDelta).sp, mt.titleLarge.fontSize)
                assertEquals((18f + chromeDelta) * 1.35f, mt.titleLarge.lineHeight.value, 0.01f)
                assertEquals(cappedBase.sp, mt.titleMedium.fontSize)
                assertEquals(cappedBase * HI_LIST_TITLE_LINE_HEIGHT_MULTIPLIER, mt.titleMedium.lineHeight.value, 0.01f)
                assertEquals((14f + chromeDelta).sp, mt.titleSmall.fontSize)
                assertEquals((14f + chromeDelta) * 1.4f, mt.titleSmall.lineHeight.value, 0.01f)
                assertEquals(cappedBase.sp, mt.bodyLarge.fontSize)
                assertEquals(cappedBase * preset.multiplier, mt.bodyLarge.lineHeight.value, 0.01f)
                assertEquals((14f + chromeDelta).sp, mt.bodyMedium.fontSize)
                assertEquals((14f + chromeDelta) * 1.5f, mt.bodyMedium.lineHeight.value, 0.01f)
                assertEquals((12f + chromeDelta * 0.5f).sp, mt.bodySmall.fontSize)
                assertEquals((12f + chromeDelta * 0.5f) * 1.4f, mt.bodySmall.lineHeight.value, 0.01f)
                assertEquals(14.sp, mt.labelLarge.fontSize)
                assertEquals(12.sp, mt.labelMedium.fontSize)
                assertEquals(11.sp, mt.labelSmall.fontSize)

                if (step.ordinal <= 4) {
                    assertEquals(tokens.postBody, mt.bodyLarge)
                    assertEquals(tokens.threadTitle, mt.titleMedium)
                } else {
                    assertEquals(18.sp, mt.bodyLarge.fontSize)
                    assertEquals(18.sp, mt.titleMedium.fontSize)
                    assertEquals(20.sp, mt.titleLarge.fontSize)
                    assertEquals(16.sp, mt.titleSmall.fontSize)
                    assertEquals(16.sp, mt.bodyMedium.fontSize)
                    assertEquals(13.sp, mt.bodySmall.fontSize)
                }
            }
        }
    }

    @Test
    fun lineHeightPresets_matchPostBodyAndListTitleSpec() {
        assertEquals(HiLineHeightPreset.STANDARD, HiLineHeightPreset.DEFAULT)
        assertEquals(1.5f, HiLineHeightPreset.COMPACT.multiplier, 0.001f)
        assertEquals(1.65f, HiLineHeightPreset.STANDARD.multiplier, 0.001f)
        assertEquals(1.8f, HiLineHeightPreset.RELAXED.multiplier, 0.001f)

        HiLineHeightPreset.entries.forEach { preset ->
            val tokens = hiTypographyTokens(
                fontSizeStep = HiFontSizeStep.STEP_3,
                lineHeightPreset = preset,
            )
            assertEquals(16f * preset.multiplier, tokens.postBody.lineHeight.value, 0.01f)
            assertEquals(16f * 1.4f, tokens.threadTitle.lineHeight.value, 0.01f)
            assertEquals(FontWeight.Medium, tokens.threadTitle.fontWeight)
            assertEquals(FontWeight.Normal, tokens.threadTitleRead.fontWeight)
        }
    }

    @Test
    fun hiCappedFontScale_preservesScaleUpTo125PercentAndClampsAbove() {
        var scaleAt100 = 0f
        var scaleAt125 = 0f
        var scaleAt150 = 0f
        var fontSizePxAt100 = 0f
        var lineHeightPxAt100 = 0f
        var fontSizePxAt125 = 0f
        var lineHeightPxAt125 = 0f
        var fontSizePxAt150 = 0f
        var lineHeightPxAt150 = 0f

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.0f)) {
                HiCappedFontScale {
                    val d = LocalDensity.current
                    scaleAt100 = d.fontScale
                    fontSizePxAt100 = with(d) { 12.sp.toPx() }
                    lineHeightPxAt100 = with(d) { 16.sp.toPx() }
                }
            }
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.25f)) {
                HiCappedFontScale {
                    val d = LocalDensity.current
                    scaleAt125 = d.fontScale
                    fontSizePxAt125 = with(d) { 12.sp.toPx() }
                    lineHeightPxAt125 = with(d) { 16.sp.toPx() }
                }
            }
            CompositionLocalProvider(LocalDensity provides Density(density = 1f, fontScale = 1.5f)) {
                HiCappedFontScale {
                    val d = LocalDensity.current
                    scaleAt150 = d.fontScale
                    fontSizePxAt150 = with(d) { 12.sp.toPx() }
                    lineHeightPxAt150 = with(d) { 16.sp.toPx() }
                }
            }
        }

        assertEquals(1.0f, scaleAt100, 0.001f)
        assertEquals(12f, fontSizePxAt100, 0.01f)
        assertEquals(16f, lineHeightPxAt100, 0.01f)

        assertEquals(1.25f, scaleAt125, 0.001f)
        assertTrue(fontSizePxAt125 > fontSizePxAt100)
        assertTrue(lineHeightPxAt125 > lineHeightPxAt100)

        assertEquals(HI_CHROME_MAX_FONT_SCALE, scaleAt150, 0.001f)
        assertEquals(fontSizePxAt125, fontSizePxAt150, 0.01f)
        assertEquals(lineHeightPxAt125, lineHeightPxAt150, 0.01f)
    }

    @Test
    fun labelSlots_differFromMaterial3DefaultsAndAreRetainedForPixelStability() {
        val m3Defaults = Typography()
        val hiTypography = hiTypographyTokens().materialTypography

        // Material 3 默认 label* 使用 FontFamily.SansSerif、非零 letterSpacing（0.1sp/0.5sp）与自定义
        // LineHeightStyle/PlatformTextStyle，与 HiTypography 的 FontFamily.Default + 未设字距并不等价。
        assertNotEquals(m3Defaults.labelLarge, hiTypography.labelLarge)
        assertNotEquals(m3Defaults.labelMedium, hiTypography.labelMedium)
        assertNotEquals(m3Defaults.labelSmall, hiTypography.labelSmall)
        assertEquals(FontFamily.Default, hiTypography.labelLarge.fontFamily)
        assertEquals(FontFamily.Default, hiTypography.labelMedium.fontFamily)
        assertEquals(FontFamily.Default, hiTypography.labelSmall.fontFamily)
    }

    @Test
    fun hiCappedFontScale_clampsLocalDensityInCompose() {
        var observedHigh = 0f
        var observedNormal = 0f
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.6f)) {
                HiCappedFontScale {
                    observedHigh = LocalDensity.current.fontScale
                }
            }
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.1f)) {
                HiCappedFontScale {
                    observedNormal = LocalDensity.current.fontScale
                }
            }
        }
        assertEquals(HI_CHROME_MAX_FONT_SCALE, observedHigh, 0.001f)
        assertEquals(1.1f, observedNormal, 0.001f)
    }

    @Test
    fun pureBlack_setsBlackBackgroundAndDarkensContainersInDarkModeOnly() {
        val standardDark = hiColorSchemeFromSeed(
            seedColor = HiColorPresets.Brand.color,
            darkTheme = true,
            pureBlack = false,
        )
        val pureBlackDark = hiColorSchemeFromSeed(
            seedColor = HiColorPresets.Brand.color,
            darkTheme = true,
            pureBlack = true,
        )
        val lightWithPureBlackFlag = hiColorSchemeFromSeed(
            seedColor = HiColorPresets.Brand.color,
            darkTheme = false,
            pureBlack = true,
        )

        assertEquals(Color.Black, pureBlackDark.background)
        assertEquals(Color.Black, pureBlackDark.surface)
        assertEquals(Color.Black, pureBlackDark.surfaceContainerLowest)
        assertNotEquals(Color.Black, standardDark.background)
        assertNotEquals(Color.Black, lightWithPureBlackFlag.background)

        assertTrue(pureBlackDark.surfaceContainerLow.luminance() < standardDark.surfaceContainerLow.luminance())
        assertTrue(pureBlackDark.surfaceContainer.luminance() < standardDark.surfaceContainer.luminance())
        assertTrue(pureBlackDark.surfaceContainerHigh.luminance() < standardDark.surfaceContainerHigh.luminance())
        assertTrue(pureBlackDark.surfaceContainerHighest.luminance() < standardDark.surfaceContainerHighest.luminance())

        assertTrue(pureBlackDark.surfaceContainerLow.luminance() < pureBlackDark.surfaceContainer.luminance())
        assertTrue(pureBlackDark.surfaceContainer.luminance() < pureBlackDark.surfaceContainerHigh.luminance())
        assertTrue(pureBlackDark.surfaceContainerHigh.luminance() < pureBlackDark.surfaceContainerHighest.luminance())
    }

    @Test
    fun differentSeeds_produceDistinctPrimaryColors() {
        val brandLight = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        val redLight = hiColorSchemeFromSeed(HiColorPresets.Red.color, darkTheme = false)
        val greenLight = hiColorSchemeFromSeed(HiColorPresets.Green.color, darkTheme = false)
        val purpleDark = hiColorSchemeFromSeed(HiColorPresets.Purple.color, darkTheme = true)
        val orangeDark = hiColorSchemeFromSeed(HiColorPresets.Orange.color, darkTheme = true)

        assertNotEquals(brandLight.primary, redLight.primary)
        assertNotEquals(brandLight.primary, greenLight.primary)
        assertNotEquals(redLight.primary, greenLight.primary)
        assertNotEquals(purpleDark.primary, orangeDark.primary)
    }

    @Test
    fun allPresets_haveLegacyProvenanceAndMeetWcagContrast() {
        assertEquals(Color(0xFF33B6EA), HiColorPresets.Brand.color)
        assertTrue(HiColorPresets.ALL.size >= 18)

        HiColorPresets.ALL.forEach { preset ->
            assertTrue("Missing legacy source for ${preset.id}", preset.legacySource.isNotBlank())
            listOf(
                "light/standard" to hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = HiLightBackground.STANDARD),
                "light/pureWhite" to hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = HiLightBackground.PURE_WHITE),
                "light/warmPaper" to hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = HiLightBackground.WARM_PAPER),
                "light/paleGreen" to hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = HiLightBackground.PALE_GREEN),
                "dark" to hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false),
                "pureBlack" to hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true),
            ).forEach { (mode, scheme) ->
                assertContrastAtLeast(4.5f, scheme.primary, scheme.onPrimary, "${preset.id}/$mode: primary/onPrimary")
                assertContrastAtLeast(4.5f, scheme.primaryContainer, scheme.onPrimaryContainer, "${preset.id}/$mode: primaryContainer")
                assertContrastAtLeast(4.5f, scheme.surface, scheme.onSurface, "${preset.id}/$mode: surface/onSurface")
                assertContrastAtLeast(4.5f, scheme.surfaceContainerHighest, scheme.onSurface, "${preset.id}/$mode: surfaceHighest/onSurface")
                assertContrastAtLeast(4.5f, scheme.surfaceContainer, scheme.onSurfaceVariant, "${preset.id}/$mode: surfaceContainer/onSurfaceVariant")
            }
        }
    }

    @Test
    fun shapes_matchFourTierCornerSpec() {
        assertEquals(RoundedCornerShape(8.dp), HiShapeTokens.Small)
        assertEquals(RoundedCornerShape(12.dp), HiShapeTokens.Medium)
        assertEquals(RoundedCornerShape(20.dp), HiShapeTokens.Large)
        assertEquals(CircleShape, HiShapeTokens.Full)
        assertEquals(HiShapeTokens.Small, HiShapes.small)
        assertEquals(HiShapeTokens.Medium, HiShapes.medium)
        assertEquals(HiShapeTokens.Large, HiShapes.large)
        assertEquals(HiShapeTokens.Large, HiShapes.extraLarge)
    }

    @Test
    fun hiTheme_appliesPureBlackSeedAndDynamicColorPaths() {
        var pureBlackScheme: ColorScheme? = null
        var redScheme: ColorScheme? = null
        var tealScheme: ColorScheme? = null
        var wallpaperScheme: ColorScheme? = null

        composeRule.setContent {
            HiTheme(
                themeMode = HiThemeMode.DARK,
                pureBlack = true,
                seed = HiColorPresets.Brand.toSeed(),
            ) {
                pureBlackScheme = MaterialTheme.colorScheme
            }
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                pureBlack = false,
                seed = HiColorPresets.Red.toSeed(),
            ) {
                redScheme = MaterialTheme.colorScheme
            }
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                pureBlack = false,
                seed = HiColorPresets.Teal.toSeed(),
            ) {
                tealScheme = MaterialTheme.colorScheme
            }
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                pureBlack = false,
                seed = HiThemeSeed.Wallpaper,
            ) {
                wallpaperScheme = MaterialTheme.colorScheme
            }
        }

        val pureBlack = requireNotNull(pureBlackScheme)
        val red = requireNotNull(redScheme)
        val teal = requireNotNull(tealScheme)
        val wallpaper = requireNotNull(wallpaperScheme)
        assertEquals(Color.Black, pureBlack.background)
        assertEquals(Color.Black, pureBlack.surface)
        assertNotEquals(red.primary, teal.primary)
        assertNotEquals(Color.Unspecified, wallpaper.primary)
    }

    @Test
    @Config(sdk = [30])
    fun hiTheme_wallpaperFallbackUsesBrandColorPreAndroid12() {
        var wallpaperScheme: ColorScheme? = null
        val expectedBrand = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)

        composeRule.setContent {
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                pureBlack = false,
                seed = HiThemeSeed.Wallpaper,
            ) {
                wallpaperScheme = MaterialTheme.colorScheme
            }
        }

        val resolved = requireNotNull(wallpaperScheme)
        assertEquals(expectedBrand.primary, resolved.primary)
        assertEquals(expectedBrand.surface, resolved.surface)
    }

    @Test
    fun lightBackground_doesNotAffectDarkOrPureBlackAcrossAllPresets() {
        HiColorPresets.ALL.forEach { preset ->
            val standardDark = hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false, lightBackground = HiLightBackground.STANDARD)
            val standardPureBlack = hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true, lightBackground = HiLightBackground.STANDARD)
            HiLightBackground.entries.forEach { bg ->
                assertColorSchemeEquals(
                    "${preset.id} dark scheme must ignore $bg",
                    standardDark,
                    hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false, lightBackground = bg),
                )
                assertColorSchemeEquals(
                    "${preset.id} pureBlack scheme must ignore $bg",
                    standardPureBlack,
                    hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true, lightBackground = bg),
                )
            }
        }
    }

    @Test
    fun lightBackground_preservesNonSurfaceRolesAndMatchesSurfaceSpecs() {
        val beanPasteGreen = Color(0xFFC7EDCC)
        HiColorPresets.ALL.forEach { preset ->
            val standard = hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.STANDARD)
            val pureWhite = hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.PURE_WHITE)
            val warmPaper = hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.WARM_PAPER)
            val paleGreen = hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.PALE_GREEN)

            assertEquals(standard, standard.toLightBackground(HiLightBackground.STANDARD))

            // 1) PURE_WHITE 不做色相调和，全部强调色与前景角色与 STANDARD 完全一致
            assertEquals("${preset.id} PURE_WHITE primary", standard.primary, pureWhite.primary)
            assertEquals("${preset.id} PURE_WHITE onPrimary", standard.onPrimary, pureWhite.onPrimary)
            assertEquals("${preset.id} PURE_WHITE primaryContainer", standard.primaryContainer, pureWhite.primaryContainer)
            assertEquals("${preset.id} PURE_WHITE onPrimaryContainer", standard.onPrimaryContainer, pureWhite.onPrimaryContainer)
            assertEquals("${preset.id} PURE_WHITE inversePrimary", standard.inversePrimary, pureWhite.inversePrimary)
            assertEquals("${preset.id} PURE_WHITE secondary", standard.secondary, pureWhite.secondary)
            assertEquals("${preset.id} PURE_WHITE onSecondary", standard.onSecondary, pureWhite.onSecondary)
            assertEquals("${preset.id} PURE_WHITE secondaryContainer", standard.secondaryContainer, pureWhite.secondaryContainer)
            assertEquals("${preset.id} PURE_WHITE onSecondaryContainer", standard.onSecondaryContainer, pureWhite.onSecondaryContainer)
            assertEquals("${preset.id} PURE_WHITE tertiary", standard.tertiary, pureWhite.tertiary)
            assertEquals("${preset.id} PURE_WHITE onTertiary", standard.onTertiary, pureWhite.onTertiary)
            assertEquals("${preset.id} PURE_WHITE tertiaryContainer", standard.tertiaryContainer, pureWhite.tertiaryContainer)
            assertEquals("${preset.id} PURE_WHITE onTertiaryContainer", standard.onTertiaryContainer, pureWhite.onTertiaryContainer)
            assertEquals("${preset.id} PURE_WHITE onBackground", standard.onBackground, pureWhite.onBackground)
            assertEquals("${preset.id} PURE_WHITE onSurface", standard.onSurface, pureWhite.onSurface)
            assertEquals("${preset.id} PURE_WHITE onSurfaceVariant", standard.onSurfaceVariant, pureWhite.onSurfaceVariant)
            assertEquals("${preset.id} PURE_WHITE surfaceTint", standard.surfaceTint, pureWhite.surfaceTint)
            assertEquals("${preset.id} PURE_WHITE inverseSurface", standard.inverseSurface, pureWhite.inverseSurface)
            assertEquals("${preset.id} PURE_WHITE inverseOnSurface", standard.inverseOnSurface, pureWhite.inverseOnSurface)
            assertEquals("${preset.id} PURE_WHITE error", standard.error, pureWhite.error)
            assertEquals("${preset.id} PURE_WHITE onError", standard.onError, pureWhite.onError)
            assertEquals("${preset.id} PURE_WHITE errorContainer", standard.errorContainer, pureWhite.errorContainer)
            assertEquals("${preset.id} PURE_WHITE onErrorContainer", standard.onErrorContainer, pureWhite.onErrorContainer)
            assertEquals("${preset.id} PURE_WHITE outline", standard.outline, pureWhite.outline)
            assertEquals("${preset.id} PURE_WHITE scrim", standard.scrim, pureWhite.scrim)

            // 1b) WARM_PAPER / PALE_GREEN 保持错误色/反色/纯白前景不变，强调色向纸面色相限幅调和并保持明度阶梯，中性前景改用纸面色相
            val (_, seedChroma, _) = preset.color.toTestOklch()
            val (_, _, stdPrimaryHue) = standard.primary.toTestOklch()
            listOf(
                Triple("WARM_PAPER", warmPaper, 85f to (45f..105f)),
                Triple("PALE_GREEN", paleGreen, 145f to (115f..175f)),
            ).forEach { (name, scheme, hueSpec) ->
                val (paperHue, hueRange) = hueSpec
                assertEquals("${preset.id}/$name onPrimary", standard.onPrimary, scheme.onPrimary)
                assertEquals("${preset.id}/$name onSecondary", standard.onSecondary, scheme.onSecondary)
                assertEquals("${preset.id}/$name onTertiary", standard.onTertiary, scheme.onTertiary)
                assertEquals("${preset.id}/$name surfaceTint == primary", scheme.primary, scheme.surfaceTint)
                assertEquals("${preset.id}/$name inverseSurface", standard.inverseSurface, scheme.inverseSurface)
                assertEquals("${preset.id}/$name inverseOnSurface", standard.inverseOnSurface, scheme.inverseOnSurface)
                assertEquals("${preset.id}/$name error", standard.error, scheme.error)
                assertEquals("${preset.id}/$name onError", standard.onError, scheme.onError)
                assertEquals("${preset.id}/$name errorContainer", standard.errorContainer, scheme.errorContainer)
                assertEquals("${preset.id}/$name onErrorContainer", standard.onErrorContainer, scheme.onErrorContainer)
                assertEquals("${preset.id}/$name scrim", standard.scrim, scheme.scrim)
                assertEquals("${preset.id}/$name primary L*40", 40f, scheme.primary.cieLightness(), 1.0f)
                assertEquals("${preset.id}/$name primaryContainer L*89", 89f, scheme.primaryContainer.cieLightness(), 1.0f)
                assertEquals("${preset.id}/$name secondaryContainer L*87", 87f, scheme.secondaryContainer.cieLightness(), 1.0f)

                val (_, pC, pH) = scheme.primary.toTestOklch()
                val (_, scC, _) = scheme.secondaryContainer.toTestOklch()
                if (seedChroma < 0.015f) {
                    assertTrue("${preset.id}/$name achromatic primary C=$pC", pC <= 0.001f)
                    assertTrue("${preset.id}/$name achromatic secondaryContainer C=$scC", scC <= 0.001f)
                } else {
                    assertTrue("${preset.id}/$name secondaryContainer C=$scC <= 0.0165", scC <= 0.014f + 0.0025f)
                    val initDiff = ((paperHue - stdPrimaryHue) % 360f + 540f) % 360f - 180f
                    if (abs(initDiff) >= 10f) {
                        val rot = ((pH - stdPrimaryHue) % 360f + 540f) % 360f - 180f
                        assertTrue("${preset.id}/$name primary rot=$rot <= 17°", abs(rot) <= 17f)
                        if (abs(initDiff) < 175f) {
                            assertTrue("${preset.id}/$name primary rotates toward $paperHue° (init=$initDiff rot=$rot)", rot * initDiff > 0f)
                        }
                    }
                }
                listOf(
                    "onBackground" to scheme.onBackground,
                    "onSurface" to scheme.onSurface,
                    "onSurfaceVariant" to scheme.onSurfaceVariant,
                    "outline" to scheme.outline,
                ).forEach { (role, color) ->
                    val (_, c, h) = color.toTestOklch()
                    assertTrue("${preset.id}/$name $role chroma=$c > 0.005", c > 0.005f)
                    assertTrue("${preset.id}/$name $role hue=$h in $hueRange", h in hueRange)
                }
            }

            // 2) 四档 background 两两互不相等；surfaceContainerLowest 在 标准/纯白(Color.White)、暖纸、淡绿三者间两两互不相等
            assertEquals(
                "${preset.id} four light backgrounds must have pairwise distinct background colors",
                4,
                setOf(standard.background, pureWhite.background, warmPaper.background, paleGreen.background).size,
            )
            assertEquals(
                "${preset.id} surfaceContainerLowest must distinguish Color.White, WARM_PAPER, and PALE_GREEN",
                3,
                setOf(Color.White, warmPaper.surfaceContainerLowest, paleGreen.surfaceContainerLowest).size,
            )

            // 3) 纯白：主面 #FFFFFF，中性容器零彩度且明度保持标准浅色阶差、surfaceDim >= L*87
            assertEquals(Color.White, pureWhite.background)
            assertEquals(Color.White, pureWhite.surface)
            assertEquals(Color.White, pureWhite.surfaceBright)
            assertEquals(Color.White, pureWhite.surfaceContainerLowest)
            listOf(
                "surfaceContainerLow" to (pureWhite.surfaceContainerLow to 96f),
                "surfaceContainer" to (pureWhite.surfaceContainer to 94f),
                "surfaceContainerHigh" to (pureWhite.surfaceContainerHigh to 92f),
                "surfaceContainerHighest" to (pureWhite.surfaceContainerHighest to 90f),
                "surfaceVariant" to (pureWhite.surfaceVariant to 90f),
                "surfaceDim" to (pureWhite.surfaceDim to 87f),
                "outlineVariant" to (pureWhite.outlineVariant to 80f),
            ).forEach { (role, pair) ->
                val (color, expectedTone) = pair
                val (_, chroma, _) = color.toTestOklch()
                assertTrue("${preset.id} PURE_WHITE $role chroma=$chroma must be achromatic (0)", chroma <= 0.0005f)
                assertEquals("${preset.id} PURE_WHITE $role CIE L*", expectedTone, color.cieLightness(), 0.4f)
            }
            assertTrue("PURE_WHITE surfaceDim must be >= L*87", pureWhite.surfaceDim.cieLightness() >= 86.8f)

            // 4) 暖纸与淡绿：L* 阶梯、非 #C7EDCC、色相区间与彩度下限 > 0.005f
            listOf(
                Triple("WARM_PAPER", warmPaper, 45f..105f),
                Triple("PALE_GREEN", paleGreen, 115f..175f),
            ).forEach { (name, scheme, hueRange) ->
                assertEquals("$name background == surface", scheme.background, scheme.surface)
                assertEquals("$name background == surfaceBright", scheme.background, scheme.surfaceBright)
                assertNotEquals("$name background must differ from surfaceContainerLowest", scheme.background, scheme.surfaceContainerLowest)
                assertNotEquals("$name background must not use classic bean-paste green #C7EDCC", beanPasteGreen, scheme.background)
                assertNotEquals("$name surfaceContainerLowest must not be Color.White", Color.White, scheme.surfaceContainerLowest)
                assertEquals("$name background CIE L* ≈ 95", 95f, scheme.background.cieLightness(), 0.5f)
                assertEquals("$name surfaceContainerLowest CIE L* ≈ 97", 97f, scheme.surfaceContainerLowest.cieLightness(), 0.5f)
                assertTrue("$name surfaceDim CIE L* >= 87", scheme.surfaceDim.cieLightness() >= 86.8f)
                assertTrue(
                    "$name container luminance hierarchy must decrease monotonically",
                    scheme.surfaceContainerLowest.luminance() > scheme.background.luminance() &&
                        scheme.background.luminance() > scheme.surfaceContainerLow.luminance() &&
                        scheme.surfaceContainerLow.luminance() > scheme.surfaceContainer.luminance() &&
                        scheme.surfaceContainer.luminance() > scheme.surfaceContainerHigh.luminance() &&
                        scheme.surfaceContainerHigh.luminance() > scheme.surfaceContainerHighest.luminance(),
                )

                val (_, bgChroma, bgHue) = scheme.background.toTestOklch()
                assertTrue("$name background OKLCH chroma=$bgChroma must be > 0.005f", bgChroma > 0.005f)
                assertTrue("$name background OKLCH hue=$bgHue° must fall in $hueRange", bgHue in hueRange)

                val (_, lowestChroma, lowestHue) = scheme.surfaceContainerLowest.toTestOklch()
                assertTrue("$name surfaceContainerLowest OKLCH chroma=$lowestChroma must be > 0.005f", lowestChroma > 0.005f)
                assertTrue("$name surfaceContainerLowest OKLCH hue=$lowestHue° must fall in $hueRange", lowestHue in hueRange)
            }
        }
    }

    @Test
    fun hiTheme_appliesLightBackgroundOnWallpaperAndPresetPathsOnlyInLightMode() {
        val wallpaperLight = mutableMapOf<HiLightBackground, ColorScheme>()
        val presetLight = mutableMapOf<HiLightBackground, ColorScheme>()
        val wallpaperDark = mutableMapOf<HiLightBackground, ColorScheme>()
        val wallpaperPureBlack = mutableMapOf<HiLightBackground, ColorScheme>()

        composeRule.setContent {
            HiLightBackground.entries.forEach { bg ->
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    pureBlack = false,
                    seed = HiThemeSeed.Wallpaper,
                    lightBackground = bg,
                ) {
                    wallpaperLight[bg] = MaterialTheme.colorScheme
                }
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    pureBlack = false,
                    seed = HiColorPresets.Red.toSeed(),
                    lightBackground = bg,
                ) {
                    presetLight[bg] = MaterialTheme.colorScheme
                }
                HiTheme(
                    themeMode = HiThemeMode.DARK,
                    pureBlack = false,
                    seed = HiThemeSeed.Wallpaper,
                    lightBackground = bg,
                ) {
                    wallpaperDark[bg] = MaterialTheme.colorScheme
                }
                HiTheme(
                    themeMode = HiThemeMode.DARK,
                    pureBlack = true,
                    seed = HiThemeSeed.Wallpaper,
                    lightBackground = bg,
                ) {
                    wallpaperPureBlack[bg] = MaterialTheme.colorScheme
                }
            }
        }

        val baseWallpaperLight = requireNotNull(wallpaperLight[HiLightBackground.STANDARD])
        val basePresetLight = requireNotNull(presetLight[HiLightBackground.STANDARD])
        val baseWallpaperDark = requireNotNull(wallpaperDark[HiLightBackground.STANDARD])
        val baseWallpaperPureBlack = requireNotNull(wallpaperPureBlack[HiLightBackground.STANDARD])

        HiLightBackground.entries.forEach { bg ->
            val wLight = requireNotNull(wallpaperLight[bg])
            val pLight = requireNotNull(presetLight[bg])
            // 浅色双路径均精确应用一次 toLightBackground 映射；STANDARD/PURE_WHITE 保持 primary 原样，护眼档保持 L* 并做限幅调和
            assertColorSchemeEquals("Wallpaper light path $bg", baseWallpaperLight.toLightBackground(bg), wLight)
            if (bg == HiLightBackground.STANDARD || bg == HiLightBackground.PURE_WHITE) {
                assertEquals("Wallpaper light primary $bg", baseWallpaperLight.primary, wLight.primary)
            } else {
                assertEquals("Wallpaper light primary L* $bg", baseWallpaperLight.primary.cieLightness(), wLight.primary.cieLightness(), 1.0f)
            }
            assertColorSchemeEquals("Preset light path $bg", basePresetLight.toLightBackground(bg), pLight)
            if (bg == HiLightBackground.STANDARD || bg == HiLightBackground.PURE_WHITE) {
                assertEquals("Preset light primary $bg", basePresetLight.primary, pLight.primary)
            } else {
                assertEquals("Preset light primary L* $bg", basePresetLight.primary.cieLightness(), pLight.primary.cieLightness(), 1.0f)
                assertNotEquals("Preset light chromatic primary $bg must harmonize toward paper hue", basePresetLight.primary, pLight.primary)
            }
            // 深色与纯黑路径均不触发浅色背景映射
            assertColorSchemeEquals("Wallpaper dark path must ignore $bg", baseWallpaperDark, requireNotNull(wallpaperDark[bg]))
            assertColorSchemeEquals("Wallpaper pureBlack path must ignore $bg", baseWallpaperPureBlack, requireNotNull(wallpaperPureBlack[bg]))
        }
        assertEquals(4, wallpaperLight.values.map { it.background }.toSet().size)
        assertEquals(4, presetLight.values.map { it.background }.toSet().size)
    }

    private fun Color.cieLightness(): Float {
        val y = luminance()
        return if (y <= 0.008856f) y * 903.2963f else 116f * cbrt(y.toDouble()).toFloat() - 16f
    }

    private fun Color.toTestOklch(): Triple<Float, Float, Float> {
        fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        val r = lin(red)
        val g = lin(green)
        val b = lin(blue)
        val l = cbrt((0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b).toDouble()).toFloat()
        val m = cbrt((0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b).toDouble()).toFloat()
        val s = cbrt((0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b).toDouble()).toFloat()
        val okL = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
        val okA = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
        val okB = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
        val c = hypot(okA, okB)
        val h = ((Math.toDegrees(atan2(okB.toDouble(), okA.toDouble())).toFloat()) + 360f) % 360f
        return Triple(okL, c, h)
    }

    private fun assertContrastAtLeast(minRatio: Float, background: Color, foreground: Color, label: String) {
        val l1 = background.luminance()
        val l2 = foreground.luminance()
        val ratio = (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
        assertTrue("$label contrast was $ratio (< $minRatio)", ratio >= minRatio)
    }
}

/** Structural equality check for Material 3 [ColorScheme] (which does not override [Any.equals]). */
internal fun assertColorSchemeEquals(label: String, expected: ColorScheme, actual: ColorScheme) {
    val roles: List<Pair<String, (ColorScheme) -> Color>> = listOf(
        "primary" to { it.primary },
        "onPrimary" to { it.onPrimary },
        "primaryContainer" to { it.primaryContainer },
        "onPrimaryContainer" to { it.onPrimaryContainer },
        "inversePrimary" to { it.inversePrimary },
        "secondary" to { it.secondary },
        "onSecondary" to { it.onSecondary },
        "secondaryContainer" to { it.secondaryContainer },
        "onSecondaryContainer" to { it.onSecondaryContainer },
        "tertiary" to { it.tertiary },
        "onTertiary" to { it.onTertiary },
        "tertiaryContainer" to { it.tertiaryContainer },
        "onTertiaryContainer" to { it.onTertiaryContainer },
        "background" to { it.background },
        "onBackground" to { it.onBackground },
        "surface" to { it.surface },
        "onSurface" to { it.onSurface },
        "surfaceVariant" to { it.surfaceVariant },
        "onSurfaceVariant" to { it.onSurfaceVariant },
        "surfaceTint" to { it.surfaceTint },
        "inverseSurface" to { it.inverseSurface },
        "inverseOnSurface" to { it.inverseOnSurface },
        "error" to { it.error },
        "onError" to { it.onError },
        "errorContainer" to { it.errorContainer },
        "onErrorContainer" to { it.onErrorContainer },
        "outline" to { it.outline },
        "outlineVariant" to { it.outlineVariant },
        "scrim" to { it.scrim },
        "surfaceBright" to { it.surfaceBright },
        "surfaceDim" to { it.surfaceDim },
        "surfaceContainer" to { it.surfaceContainer },
        "surfaceContainerHigh" to { it.surfaceContainerHigh },
        "surfaceContainerHighest" to { it.surfaceContainerHighest },
        "surfaceContainerLow" to { it.surfaceContainerLow },
        "surfaceContainerLowest" to { it.surfaceContainerLowest },
        "primaryFixed" to { it.primaryFixed },
        "primaryFixedDim" to { it.primaryFixedDim },
        "onPrimaryFixed" to { it.onPrimaryFixed },
        "onPrimaryFixedVariant" to { it.onPrimaryFixedVariant },
        "secondaryFixed" to { it.secondaryFixed },
        "secondaryFixedDim" to { it.secondaryFixedDim },
        "onSecondaryFixed" to { it.onSecondaryFixed },
        "onSecondaryFixedVariant" to { it.onSecondaryFixedVariant },
        "tertiaryFixed" to { it.tertiaryFixed },
        "tertiaryFixedDim" to { it.tertiaryFixedDim },
        "onTertiaryFixed" to { it.onTertiaryFixed },
        "onTertiaryFixedVariant" to { it.onTertiaryFixedVariant },
    )
    roles.forEach { (role, getter) ->
        assertEquals("$label [$role]", getter(expected), getter(actual))
    }
}
