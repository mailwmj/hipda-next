package net.jejer.hipda.feature.forum

import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.GlassRenderTier
import net.jejer.hipda.ui.designsystem.glass.HiGlassStyle
import net.jejer.hipda.ui.designsystem.glass.resolveHiGlassStyleSpec
import net.jejer.hipda.ui.designsystem.glass.wcagContrastRatio
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.shell.PillRestingIndicatorAlpha
import net.jejer.hipda.ui.shell.pillIndicatorColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * C1 第二阶段小调整回归测试：
 * - 2b：底部导航胶囊静止选中块 `onSurface @ 0.09` 在全 20 预设 × 6 档 × 4 标准背景下对比度 ≥ 4.5:1；
 * - 2c：帖子列表首字母占位头像（18dp 与 36dp）`primary @ α over 行底色`（浅 0.16、深与纯黑 0.22），
 *   在全 20 预设 × 6 档 × 3 行底色下 OKLCH |ΔL| ≥ 0.05 且首字母对比度 ≥ 4.5:1，并做实际像素核对。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class C1Stage2AdjustmentsTest {

    @Test
    fun avatarPlaceholder_all20PresetsSixModesThreeRowBgs_meetOklchDeltaL005AndWcag45() {
        assertEquals(20, HiColorPresets.ALL.size)
        assertEquals(0.16f, THREAD_AVATAR_PLACEHOLDER_LIGHT_ALPHA, 0.0001f)
        assertEquals(0.22f, THREAD_AVATAR_PLACEHOLDER_DARK_ALPHA, 0.0001f)

        var checked = 0
        var minDeltaL = Float.MAX_VALUE
        var minContrast = Float.MAX_VALUE

        HiColorPresets.ALL.forEach { preset ->
            val sixModes = HiLightBackground.entries.map { lb ->
                Triple("light/${lb.name}", hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = lb), false)
            } + listOf(
                Triple("dark", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false), true),
                Triple("pureBlack", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true), true),
            )

            sixModes.forEach { (mode, scheme, isDark) ->
                val rowBgs = listOf(
                    "even" to scheme.background,
                    "odd" to scheme.surfaceContainer,
                    "selected" to resolveThreadRowSelectedBackground(scheme, isDark),
                )
                val fg = resolveThreadAvatarPlaceholderForeground(scheme)
                rowBgs.forEach { (bgName, rowBg) ->
                    checked += 1
                    val placeholderBg = resolveThreadAvatarPlaceholderBackground(scheme, rowBg, isDark)
                    assertTrue("${preset.id}/$mode/$bgName 占位底必须不透明", placeholderBg.alpha >= 0.999f)
                    val deltaL = abs(oklchL(placeholderBg) - oklchL(rowBg))
                    val ratio = wcagContrastRatio(fg, placeholderBg)
                    assertTrue(
                        "${preset.id}/$mode/$bgName 占位底与行底 OKLCH |ΔL|=$deltaL (< 0.05)",
                        deltaL >= 0.05f,
                    )
                    assertTrue(
                        "${preset.id}/$mode/$bgName 首字母对比度=$ratio (< 4.5)",
                        ratio >= 4.5f,
                    )
                    minDeltaL = minOf(minDeltaL, deltaL)
                    minContrast = minOf(minContrast, ratio)
                }
            }
        }
        assertEquals(20 * 6 * 3, checked)
        println("C1_AVATAR_PLACEHOLDER checked=$checked minDeltaL=%.4f minContrast=%.2f".format(minDeltaL, minContrast))
    }

    @Test
    fun avatarPlaceholder_18dpAnd36dpRenderCompositedPrimaryTintOverRowBackground() {
        listOf(
            Triple("warmPaper", HiThemeMode.LIGHT, HiLightBackground.WARM_PAPER),
            Triple("dark", HiThemeMode.DARK, HiLightBackground.STANDARD),
        ).forEach { (label, mode, lightBg) ->
            withAnimatorDurationScale(0f) {
                var expectedBg = Color.Unspecified
                var oldSecondaryContainer = Color.Unspecified
                var rowBg = Color.Unspecified
                setContent {
                    HiTheme(
                        themeMode = mode,
                        seed = HiColorPresets.Brand.toSeed(),
                        lightBackground = lightBg,
                    ) {
                        val cs = MaterialTheme.colorScheme
                        rowBg = cs.background
                        oldSecondaryContainer = cs.secondaryContainer
                        expectedBg = resolveThreadAvatarPlaceholderBackground(cs, rowBg, mode == HiThemeMode.DARK)
                        CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                            Row(Modifier.background(rowBg).padding(8.dp)) {
                                Box(Modifier.testTag("avatar_18")) {
                                    ThreadAuthorAvatar(avatarUrl = null, author = "I", size = THREAD_ROW_AVATAR_SIZE, rowBackground = rowBg)
                                }
                                Box(Modifier.testTag("avatar_36")) {
                                    ThreadAuthorAvatar(avatarUrl = null, author = "I", size = THREAD_ROW_LARGE_AVATAR_SIZE, rowBackground = rowBg)
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                assertNotEquals("$label 新占位底应与旧 secondaryContainer 区分", oldSecondaryContainer, expectedBg)
                listOf("avatar_18", "avatar_36").forEach { tag ->
                    val bmp = onNodeWithTag(tag).captureToImage().asAndroidBitmap()
                    // 采样圆内偏左中点（避开居中字母 "I" 的竖笔画，落在实底圆环内）
                    val sampleX = (bmp.width * 0.25f).toInt()
                    val sampleY = bmp.height / 2
                    assertColorClose("$label/$tag 头像圆内底色应为 primary@α over rowBg", expectedBg, bmp.getPixel(sampleX, sampleY))
                }
            }
        }
    }

    @Test
    fun bottomPillRestingIndicator_onSurface009_meetsWcag45AcrossAll20PresetsAnd6Modes() {
        assertEquals(0.09f, PillRestingIndicatorAlpha, 0.0001f)
        HiColorPresets.ALL.forEach { preset ->
            val sixModes = HiLightBackground.entries.map { lb ->
                Triple("light/${lb.name}", hiColorSchemeFromSeed(preset.color, darkTheme = false, lightBackground = lb), false)
            } + listOf(
                Triple("dark", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false), true),
                Triple("pureBlack", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true), true),
            )
            sixModes.forEach { (mode, scheme, isDark) ->
                val indicator = pillIndicatorColor(scheme)
                assertEquals(scheme.onSurface.copy(alpha = 0.09f), indicator)
                val spec = resolveHiGlassStyleSpec(
                    colorScheme = scheme,
                    darkTheme = isDark,
                    renderTier = GlassRenderTier.REFRACTION_AND_BLUR,
                    style = HiGlassStyle.BottomPill,
                )
                listOf(
                    "background" to scheme.background,
                    "surface" to scheme.surface,
                    "surfaceContainerLow" to scheme.surfaceContainerLow,
                    "surfaceContainer" to scheme.surfaceContainer,
                ).forEach { (bgName, backdrop) ->
                    val surface = indicator.compositeOver(spec.activeTintColor.compositeOver(backdrop))
                    listOf(
                        "primary" to scheme.primary,
                        "onSurface" to scheme.onSurface,
                        "onSurfaceVariant" to scheme.onSurfaceVariant,
                    ).forEach { (fgName, fg) ->
                        val ratio = wcagContrastRatio(fg, surface)
                        assertTrue("${preset.id}/$mode/$bgName BottomPill+onSurface@0.09 $fgName=$ratio (< 4.5)", ratio >= 4.5f)
                    }
                }
            }
        }
    }

    private fun oklchL(color: Color): Float {
        fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        val r = lin(color.red)
        val g = lin(color.green)
        val b = lin(color.blue)
        val l = cbrt((0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b).toDouble()).toFloat()
        val m = cbrt((0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b).toDouble()).toFloat()
        val s = cbrt((0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b).toDouble()).toFloat()
        return 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
    }

    private fun assertColorClose(label: String, expected: Color, actualArgb: Int, tolerance: Int = 4) {
        val expArgb = expected.toArgb()
        val dr = abs(AndroidColor.red(actualArgb) - AndroidColor.red(expArgb))
        val dg = abs(AndroidColor.green(actualArgb) - AndroidColor.green(expArgb))
        val db = abs(AndroidColor.blue(actualArgb) - AndroidColor.blue(expArgb))
        assertTrue(
            "$label expected=#${Integer.toHexString(expArgb)} actual=#${Integer.toHexString(actualArgb)} (dr=$dr dg=$dg db=$db)",
            dr <= tolerance && dg <= tolerance && db <= tolerance,
        )
    }
}
