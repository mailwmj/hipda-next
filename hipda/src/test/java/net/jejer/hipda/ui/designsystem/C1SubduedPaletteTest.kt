package net.jejer.hipda.ui.designsystem

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C1 降彩度配色、护眼调和与对比度门禁属性测试。
 */
class C1SubduedPaletteTest {

    private val chromaTolerance = 0.0025f
    private val achromaticMaxChroma = 0.001f

    @Test
    fun chromaCeilingsAndTones_holdAcrossAll20PresetsAnd250RandomSeeds() {
        val random = Random(20261201)
        val seeds = HiColorPresets.ALL.map { it.id to it.color } +
            (1..250).map { i ->
                "rand_$i" to Color(
                    red = random.nextInt(256),
                    green = random.nextInt(256),
                    blue = random.nextInt(256),
                )
            } +
            listOf(
                "achrom_white" to Color.White,
                "achrom_black" to Color.Black,
                "achrom_mid" to Color(0xFF808080),
                "achrom_near_zero" to Color(0xFF666869),
            )

        seeds.forEach { (name, seed) ->
            val (_, seedChroma, _) = seed.toTestOklch()
            val isAchromatic = seedChroma < 0.015f

            val cases = listOf(
                ModeCase("light/standard", dark = false, pureBlack = false, lightBg = HiLightBackground.STANDARD),
                ModeCase("light/pureWhite", dark = false, pureBlack = false, lightBg = HiLightBackground.PURE_WHITE),
                ModeCase("light/warmPaper", dark = false, pureBlack = false, lightBg = HiLightBackground.WARM_PAPER),
                ModeCase("light/paleGreen", dark = false, pureBlack = false, lightBg = HiLightBackground.PALE_GREEN),
                ModeCase("dark", dark = true, pureBlack = false, lightBg = HiLightBackground.STANDARD),
                ModeCase("pureBlack", dark = true, pureBlack = true, lightBg = HiLightBackground.STANDARD),
            )

            cases.forEach { c ->
                val scheme = hiColorSchemeFromSeed(
                    seedColor = seed,
                    darkTheme = c.dark,
                    pureBlack = c.pureBlack,
                    lightBackground = c.lightBg,
                )
                val tag = "$name/${c.label}"
                val isEyeCare = !c.dark && (c.lightBg == HiLightBackground.WARM_PAPER || c.lightBg == HiLightBackground.PALE_GREEN)

                if (isAchromatic) {
                    val accentRoles = listOf(
                        "primary" to scheme.primary,
                        "primaryContainer" to scheme.primaryContainer,
                        "onPrimaryContainer" to scheme.onPrimaryContainer,
                        "inversePrimary" to scheme.inversePrimary,
                        "secondary" to scheme.secondary,
                        "secondaryContainer" to scheme.secondaryContainer,
                        "onSecondaryContainer" to scheme.onSecondaryContainer,
                        "tertiary" to scheme.tertiary,
                        "tertiaryContainer" to scheme.tertiaryContainer,
                        "onTertiaryContainer" to scheme.onTertiaryContainer,
                        "surfaceTint" to scheme.surfaceTint,
                    )
                    accentRoles.forEach { (role, color) ->
                        val (_, chroma, _) = color.toTestOklch()
                        assertTrue("$tag achromatic $role chroma=$chroma must be <= $achromaticMaxChroma", chroma <= achromaticMaxChroma)
                    }
                    if (!isEyeCare) {
                        val neutralRoles = listOf(
                            "background" to scheme.background,
                            "onBackground" to scheme.onBackground,
                            "surface" to scheme.surface,
                            "onSurface" to scheme.onSurface,
                            "surfaceVariant" to scheme.surfaceVariant,
                            "onSurfaceVariant" to scheme.onSurfaceVariant,
                            "outline" to scheme.outline,
                            "outlineVariant" to scheme.outlineVariant,
                            "surfaceBright" to scheme.surfaceBright,
                            "surfaceDim" to scheme.surfaceDim,
                            "surfaceContainerLowest" to scheme.surfaceContainerLowest,
                            "surfaceContainerLow" to scheme.surfaceContainerLow,
                            "surfaceContainer" to scheme.surfaceContainer,
                            "surfaceContainerHigh" to scheme.surfaceContainerHigh,
                            "surfaceContainerHighest" to scheme.surfaceContainerHighest,
                        )
                        neutralRoles.forEach { (role, color) ->
                            val (_, chroma, _) = color.toTestOklch()
                            assertTrue("$tag achromatic neutral $role chroma=$chroma must be <= $achromaticMaxChroma", chroma <= achromaticMaxChroma)
                        }
                    }
                } else {
                    val primaryCap = when {
                        c.dark -> 0.072f
                        isEyeCare -> 0.090f * 0.92f
                        else -> 0.090f
                    }
                    val primaryContainerCap = when {
                        c.dark -> 0.030f
                        isEyeCare -> 0.034f * 0.80f
                        else -> 0.034f
                    }
                    val secondaryContainerCap = when {
                        c.dark -> 0.016f
                        isEyeCare -> 0.014f
                        else -> 0.020f
                    }
                    val (_, pC, _) = scheme.primary.toTestOklch()
                    val (_, pcC, _) = scheme.primaryContainer.toTestOklch()
                    val (_, scC, _) = scheme.secondaryContainer.toTestOklch()
                    assertTrue("$tag primary C=$pC > $primaryCap+$chromaTolerance", pC <= primaryCap + chromaTolerance)
                    assertTrue("$tag primaryContainer C=$pcC > $primaryContainerCap+$chromaTolerance", pcC <= primaryContainerCap + chromaTolerance)
                    assertTrue("$tag secondaryContainer C=$scC > $secondaryContainerCap+$chromaTolerance", scC <= secondaryContainerCap + chromaTolerance)

                    if (!isEyeCare && c.lightBg != HiLightBackground.PURE_WHITE && !c.pureBlack) {
                        val (_, bgC, _) = scheme.background.toTestOklch()
                        val (_, nvC, _) = scheme.onSurfaceVariant.toTestOklch()
                        assertTrue("$tag neutral background C=$bgC > 0.005+$chromaTolerance", bgC <= 0.005f + chromaTolerance)
                        assertTrue("$tag neutralVariant onSurfaceVariant C=$nvC > 0.011+$chromaTolerance", nvC <= 0.011f + chromaTolerance)
                    }
                }

                // Tones must land within ±1 L*
                val expectedPrimaryTone = if (c.dark) 80f else 40f
                val expectedPrimaryContainerTone = when {
                    c.dark -> 28f
                    isEyeCare -> 89f
                    else -> 90f
                }
                val expectedSecondaryContainerTone = when {
                    c.dark -> 25f
                    isEyeCare -> 87f
                    else -> 89f
                }
                assertEquals("$tag primary L*", expectedPrimaryTone, scheme.primary.cieLightness(), 1.0f)
                assertEquals("$tag primaryContainer L*", expectedPrimaryContainerTone, scheme.primaryContainer.cieLightness(), 1.0f)
                assertEquals("$tag secondaryContainer L*", expectedSecondaryContainerTone, scheme.secondaryContainer.cieLightness(), 1.0f)
            }
        }
    }

    @Test
    fun harmonizeHueDegrees_exactAngleCapsAndShortestArcDirection() {
        val paperHues = listOf(85f, 145f)
        val testHues = (0 until 360 step 5).map { it.toFloat() } + listOf(0.5f, 84.9f, 85f, 145f, 265f, 359.5f)
        paperHues.forEach { target ->
            testHues.forEach { hue ->
                val initDiff = signedAngleDiff(hue, target)
                val pHue = harmonizeHueDegrees(hue, target, ratio = 0.15f, maxDegrees = 15f)
                val sHue = harmonizeHueDegrees(hue, target, ratio = 0.20f, maxDegrees = 18f)
                val pRot = signedAngleDiff(hue, pHue)
                val sRot = signedAngleDiff(hue, sHue)

                assertEquals("primary exact rot for $hue->$target", (initDiff * 0.15f).coerceIn(-15f, 15f), pRot, 0.001f)
                assertEquals("secondary exact rot for $hue->$target", (initDiff * 0.20f).coerceIn(-18f, 18f), sRot, 0.001f)
                assertTrue("primary |rot|=$pRot <= 15°", abs(pRot) <= 15.001f)
                assertTrue("secondary |rot|=$sRot <= 18°", abs(sRot) <= 18.001f)
                if (abs(initDiff) > 0.01f && abs(initDiff) < 179.99f) {
                    assertTrue("primary direction $hue->$target (init=$initDiff, rot=$pRot)", pRot * initDiff > 0f)
                    assertTrue("secondary direction $hue->$target (init=$initDiff, rot=$sRot)", sRot * initDiff > 0f)
                }
            }
        }
        // Wraparound across 0°/360°
        assertEquals(4.25f, harmonizeHueDegrees(350f, 85f, ratio = 0.15f, maxDegrees = 15f), 0.001f)
        assertEquals(359.6f, harmonizeHueDegrees(2f, 350f, ratio = 0.20f, maxDegrees = 18f), 0.001f)
        assertEquals(6f, harmonizeHueDegrees(10f, 350f, ratio = 0.20f, maxDegrees = 18f), 0.001f)
    }

    @Test
    fun toSubduedDynamic_capsChromaPreservesToneAndHueAndChainsWithEyeCare() {
        val neonLight = lightColorScheme(
            primary = Color(0xFF0077CC),
            primaryContainer = Color(0xFF66EEFF),
            secondaryContainer = Color(0xFF88DDFF),
            surfaceTint = Color(0xFF0077CC),
        )
        val subduedLight = neonLight.toSubduedDynamic(darkTheme = false)
        listOf(
            Triple("light primary", neonLight.primary to subduedLight.primary, 0.090f),
            Triple("light primaryContainer", neonLight.primaryContainer to subduedLight.primaryContainer, 0.034f),
            Triple("light secondaryContainer", neonLight.secondaryContainer to subduedLight.secondaryContainer, 0.020f),
        ).forEach { (label, pair, cap) ->
            val (orig, capped) = pair
            val (_, origC, origH) = orig.toTestOklch()
            val (_, newC, newH) = capped.toTestOklch()
            val hueTolerance = if (cap <= 0.020f) 6f else 4f
            assertTrue("$label origC=$origC should exceed cap=$cap to exercise clamping", origC > cap)
            assertTrue("$label newC=$newC <= $cap+$chromaTolerance", newC <= cap + chromaTolerance)
            assertEquals("$label CIE L* preserved", orig.cieLightness(), capped.cieLightness(), 1.0f)
            assertTrue("$label hue preserved (orig=$origH new=$newH)", abs(signedAngleDiff(origH, newH)) <= hueTolerance)
        }
        assertEquals("light surfaceTint tracks capped primary", subduedLight.primary, subduedLight.surfaceTint)
        // Idempotent when already under ceiling
        assertEquals("already subdued light primary unchanged", subduedLight.primary, subduedLight.toSubduedDynamic(darkTheme = false).primary)

        // Chaining with WARM_PAPER further harmonizes and tightens container chroma
        val warmLight = subduedLight.toLightBackground(HiLightBackground.WARM_PAPER)
        val (_, warmScC, _) = warmLight.secondaryContainer.toTestOklch()
        assertTrue("dynamic+WARM_PAPER secondaryContainer C=$warmScC <= 0.014+$chromaTolerance", warmScC <= 0.014f + chromaTolerance)

        val neonDark = darkColorScheme(
            primary = Color(0xFF40D8FF),
            primaryContainer = Color(0xFF005B80),
            secondaryContainer = Color(0xFF155873),
            surfaceTint = Color(0xFF40D8FF),
        )
        val subduedDark = neonDark.toSubduedDynamic(darkTheme = true)
        listOf(
            Triple("dark primary", neonDark.primary to subduedDark.primary, 0.072f),
            Triple("dark primaryContainer", neonDark.primaryContainer to subduedDark.primaryContainer, 0.030f),
            Triple("dark secondaryContainer", neonDark.secondaryContainer to subduedDark.secondaryContainer, 0.016f),
        ).forEach { (label, pair, cap) ->
            val (orig, capped) = pair
            val (_, origC, origH) = orig.toTestOklch()
            val (_, newC, newH) = capped.toTestOklch()
            val hueTolerance = if (cap <= 0.020f) 8f else 4f
            assertTrue("$label origC=$origC should exceed cap=$cap", origC > cap)
            assertTrue("$label newC=$newC <= $cap+$chromaTolerance", newC <= cap + chromaTolerance)
            assertEquals("$label CIE L* preserved", orig.cieLightness(), capped.cieLightness(), 1.0f)
            assertTrue("$label hue preserved (orig=$origH new=$newH)", abs(signedAngleDiff(origH, newH)) <= hueTolerance)
        }
        assertEquals("dark surfaceTint tracks capped primary", subduedDark.primary, subduedDark.surfaceTint)
    }

    @Test
    fun greyPreset_allSixModes_accentsRemainAchromatic() {
        val modes = listOf(
            "light/standard" to hiColorSchemeFromSeed(HiColorPresets.Grey.color, darkTheme = false, lightBackground = HiLightBackground.STANDARD),
            "light/pureWhite" to hiColorSchemeFromSeed(HiColorPresets.Grey.color, darkTheme = false, lightBackground = HiLightBackground.PURE_WHITE),
            "light/warmPaper" to hiColorSchemeFromSeed(HiColorPresets.Grey.color, darkTheme = false, lightBackground = HiLightBackground.WARM_PAPER),
            "light/paleGreen" to hiColorSchemeFromSeed(HiColorPresets.Grey.color, darkTheme = false, lightBackground = HiLightBackground.PALE_GREEN),
            "dark" to hiColorSchemeFromSeed(HiColorPresets.Grey.color, darkTheme = true, pureBlack = false),
            "pureBlack" to hiColorSchemeFromSeed(HiColorPresets.Grey.color, darkTheme = true, pureBlack = true),
        )
        modes.forEach { (mode, scheme) ->
            listOf(
                "primary" to scheme.primary,
                "primaryContainer" to scheme.primaryContainer,
                "secondary" to scheme.secondary,
                "secondaryContainer" to scheme.secondaryContainer,
                "tertiary" to scheme.tertiary,
                "tertiaryContainer" to scheme.tertiaryContainer,
            ).forEach { (role, color) ->
                val (_, c, _) = color.toTestOklch()
                assertTrue("grey/$mode $role C=$c must be <= $achromaticMaxChroma", c <= achromaticMaxChroma)
            }
        }
    }

    @Test
    fun eyeCareHarmonization_rotatesChromaticPrimaryTowardPaperHueAndPreservesStandardAndPureWhite() {
        val random = Random(991122)
        val seeds = HiColorPresets.ALL.map { it.id to it.color } +
            (1..120).map { i ->
                "rand_$i" to Color(random.nextInt(256), random.nextInt(256), random.nextInt(256))
            }

        seeds.forEach { (name, seed) ->
            val (_, seedChroma, _) = seed.toTestOklch()
            val standard = hiColorSchemeFromSeed(seed, darkTheme = false, lightBackground = HiLightBackground.STANDARD)
            val pureWhite = hiColorSchemeFromSeed(seed, darkTheme = false, lightBackground = HiLightBackground.PURE_WHITE)

            // 标准与纯白不做色相调和
            assertEquals("$name PURE_WHITE primary unchanged", standard.primary, pureWhite.primary)
            assertEquals("$name PURE_WHITE primaryContainer unchanged", standard.primaryContainer, pureWhite.primaryContainer)
            assertEquals("$name PURE_WHITE secondaryContainer unchanged", standard.secondaryContainer, pureWhite.secondaryContainer)
            assertEquals("$name PURE_WHITE onSurfaceVariant unchanged", standard.onSurfaceVariant, pureWhite.onSurfaceVariant)

            val (_, _, stdPrimaryHue) = standard.primary.toTestOklch()

            listOf(
                Triple(HiLightBackground.WARM_PAPER, 85f, 45f..105f),
                Triple(HiLightBackground.PALE_GREEN, 145f, 115f..175f),
            ).forEach { (bg, paperHue, paperHueRange) ->
                val harmonized = hiColorSchemeFromSeed(seed, darkTheme = false, lightBackground = bg)
                val (_, hPrimaryC, hPrimaryH) = harmonized.primary.toTestOklch()

                if (seedChroma < 0.015f) {
                    assertTrue("$name/$bg achromatic primary C=$hPrimaryC", hPrimaryC <= achromaticMaxChroma)
                } else {
                    val initDiff = signedAngleDiff(stdPrimaryHue, paperHue)
                    if (abs(initDiff) >= 10f) {
                        val actualRotation = signedAngleDiff(stdPrimaryHue, hPrimaryH)
                        assertTrue(
                            "$name/$bg primary rotation=${actualRotation}° must be <= 17°",
                            abs(actualRotation) <= 17f,
                        )
                        if (abs(initDiff) < 175f) {
                            assertTrue(
                                "$name/$bg primary must rotate toward paperHue $paperHue° (initDiff=$initDiff, rot=$actualRotation)",
                                actualRotation * initDiff > 0f,
                            )
                        }
                    }
                }

                // onBackground, onSurface, onSurfaceVariant, outline adopt paper hue
                listOf(
                    "onBackground" to harmonized.onBackground,
                    "onSurface" to harmonized.onSurface,
                    "onSurfaceVariant" to harmonized.onSurfaceVariant,
                    "outline" to harmonized.outline,
                ).forEach { (role, color) ->
                    val (_, c, h) = color.toTestOklch()
                    assertTrue("$name/$bg $role chroma=$c must carry paper tint (> 0.005)", c > 0.005f)
                    assertTrue("$name/$bg $role hue=$h° must fall in $paperHueRange", h in paperHueRange)
                }
            }
        }
    }

    @Test
    fun segmentedControlAndSidebar_contrastGatesHoldAcrossAll20PresetsAnd6States() {
        assertEquals(20, HiColorPresets.ALL.size)
        HiColorPresets.ALL.forEach { preset ->
            listOf(
                Triple("light/standard", false, hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.STANDARD)),
                Triple("light/pureWhite", false, hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.PURE_WHITE)),
                Triple("light/warmPaper", false, hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.WARM_PAPER)),
                Triple("light/paleGreen", false, hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = HiLightBackground.PALE_GREEN)),
                Triple("dark", true, hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false)),
                Triple("pureBlack", true, hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true)),
            ).forEach { (mode, darkTheme, scheme) ->
                val track = scheme.surfaceContainer
                val thumb = if (darkTheme) scheme.surfaceContainerHighest else scheme.surfaceContainerLowest
                val textOnThumb = wcagContrastRatio(thumb, scheme.primary)
                val unselectedOnTrack = wcagContrastRatio(track, scheme.onSurfaceVariant)
                val thumbVsTrack = wcagContrastRatio(thumb, track)
                val sidebarPillVsRail = wcagContrastRatio(scheme.secondaryContainer, scheme.surfaceContainerLow)
                val sidebarTextOnPill = wcagContrastRatio(scheme.secondaryContainer, scheme.onSecondaryContainer)

                assertTrue("${preset.id}/$mode segmented selected text vs thumb = $textOnThumb (< 4.5)", textOnThumb >= 4.5f)
                assertTrue("${preset.id}/$mode segmented unselected text vs track = $unselectedOnTrack (< 4.5)", unselectedOnTrack >= 4.5f)
                assertTrue("${preset.id}/$mode segmented thumb vs track = $thumbVsTrack (< 1.15)", thumbVsTrack >= 1.15f)
                assertTrue("${preset.id}/$mode sidebar secondaryContainer vs surfaceContainerLow = $sidebarPillVsRail (<= 1.0)", sidebarPillVsRail > 1.0f)
                assertTrue("${preset.id}/$mode sidebar onSecondaryContainer vs secondaryContainer = $sidebarTextOnPill (< 4.5)", sidebarTextOnPill >= 4.5f)
            }
        }
    }

    private data class ModeCase(
        val label: String,
        val dark: Boolean,
        val pureBlack: Boolean,
        val lightBg: HiLightBackground,
    )

    private fun signedAngleDiff(fromDeg: Float, toDeg: Float): Float =
        ((toDeg - fromDeg) % 360f + 540f) % 360f - 180f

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

    private fun wcagContrastRatio(a: Color, b: Color): Float {
        val l1 = a.luminance()
        val l2 = b.luminance()
        return (max(l1, l2) + 0.05f) / (min(l1, l2) + 0.05f)
    }
}
