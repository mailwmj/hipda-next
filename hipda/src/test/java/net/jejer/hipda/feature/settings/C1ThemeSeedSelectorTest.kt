package net.jejer.hipda.feature.settings

import android.Manifest
import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
import kotlin.math.roundToInt
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.LightBackground
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.HiThemeSettingsAdapter
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * C1 选色圆点外观、同心外环（无白勾）、壁纸半透态、Android 11 回退与全部 20 预设可点击语义测试。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class C1ThemeSeedSelectorTest {

    @Before
    fun grantNotificationPermission() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun selectedDot_usesGeneratedPrimaryWithConcentricRingAndNoWhiteCheckmark() = withAnimatorDurationScale(0f) {
        val repo = FakeSettingsRepository(
            AppSettings(
                themeMode = ThemeMode.LIGHT,
                lightBackground = LightBackground.WARM_PAPER,
                themeSeed = HiColorPresets.Brand.id,
            ),
        )
        val vm = buildVm(repo)
        var screenBg = Color.Unspecified

        setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
            HiTheme(
                themeMode = cfg.themeMode,
                pureBlack = cfg.pureBlack,
                seed = cfg.seed,
                fontSizeStep = cfg.fontSizeStep,
                lineHeightPreset = cfg.lineHeightPreset,
                lightBackground = cfg.lightBackground,
            ) {
                val bg = MaterialTheme.colorScheme.background
                SideEffect { screenBg = bg }
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { true },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()

        val expectedBrandPrimary = hiColorSchemeFromSeed(
            seedColor = HiColorPresets.Brand.color,
            darkTheme = false,
            lightBackground = HiLightBackground.WARM_PAPER,
        ).primary
        val expectedRedPrimary = hiColorSchemeFromSeed(
            seedColor = HiColorPresets.Red.color,
            darkTheme = false,
            lightBackground = HiLightBackground.WARM_PAPER,
        ).primary

        val brandNode = onNodeWithContentDescription(HiColorPresets.Brand.label).performScrollTo()
        brandNode.assertIsSelected()
        val brandBmp = brandNode.captureToImage().asAndroidBitmap()
        val cx = brandBmp.width / 2
        val cy = brandBmp.height / 2
        val pxPerDp = brandBmp.width / 48f

        // 中心像素应为生成的 primary（绝非白勾，也非原始种子色 #33B6EA）
        val centerPixel = brandBmp.getPixel(cx, cy)
        assertColorClose("选中圆点中心应为生成的 primary（无白勾）", expectedBrandPrimary, centerPixel)
        assertNotEquals("选中圆点中心不得显示白勾", Color.White.toArgb(), centerPixel)
        assertNotEquals("选中圆点不得直接使用原始种子色", HiColorPresets.Brand.color.toArgb(), centerPixel)

        // 2dp 留白间隙（半径 ~13dp 处）应透出背景色
        val gapPixel = brandBmp.getPixel(cx + (13f * pxPerDp).roundToInt(), cy)
        assertColorClose("选中圆点 2dp 留白间隙应为背景色", screenBg, gapPixel)

        // 同心外环（半径 ~15dp 处）应与内芯同色（生成的 primary）
        val ringPixel = brandBmp.getPixel(cx + (15f * pxPerDp).roundToInt(), cy)
        assertColorClose("选中圆点同心外环应与内芯同色", expectedBrandPrimary, ringPixel)

        // 未选圆点（Red）应为生成的 primary（非原始种子色 #D32F2F）且无外环
        val redNode = onNodeWithContentDescription(HiColorPresets.Red.label).performScrollTo()
        redNode.assertIsNotSelected()
        val redBmp = redNode.captureToImage().asAndroidBitmap()
        assertColorClose("未选圆点中心应为该预设在当前护眼背景下生成的 primary", expectedRedPrimary, redBmp.getPixel(cx, cy))
        assertColorClose("未选圆点外圈处应为背景色（无选中外环）", screenBg, redBmp.getPixel(cx + (15f * pxPerDp).roundToInt(), cy))
    }

    @Test
    fun wallpaperActiveOnApi34_dimsDotsTo055WithNoSelectionRingAndAll20DotsClickable() = withAnimatorDurationScale(0f) {
        val repo = FakeSettingsRepository(
            AppSettings(
                themeMode = ThemeMode.LIGHT,
                lightBackground = LightBackground.STANDARD,
                themeSeed = AppSettings.THEME_SEED_WALLPAPER,
            ),
        )
        val vm = buildVm(repo)
        var screenBg = Color.Unspecified

        setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
            HiTheme(
                themeMode = cfg.themeMode,
                pureBlack = cfg.pureBlack,
                seed = cfg.seed,
                fontSizeStep = cfg.fontSizeStep,
                lineHeightPreset = cfg.lineHeightPreset,
                lightBackground = cfg.lightBackground,
            ) {
                val bg = MaterialTheme.colorScheme.background
                SideEffect { screenBg = bg }
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { true },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()

        // 跟随壁纸生效时，20 个圆点均未选中且语义与触控区正确
        HiColorPresets.ALL.forEach { preset ->
            onNodeWithContentDescription(preset.label)
                .performScrollTo()
                .assertIsNotSelected()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertWidthIsAtLeast(44.dp)
                .assertHeightIsAtLeast(48.dp)
        }

        // 跟随壁纸生效时，圆点呈 alpha = 0.55f 且无外环
        val brandBmp = onNodeWithContentDescription(HiColorPresets.Brand.label)
            .performScrollTo()
            .captureToImage()
            .asAndroidBitmap()
        val cx = brandBmp.width / 2
        val cy = brandBmp.height / 2
        val pxPerDp = brandBmp.width / 48f
        val brandPrimary = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false).primary
        val expectedDimmed = brandPrimary.copy(alpha = 0.55f).compositeOver(screenBg)
        assertColorClose("跟随壁纸生效时圆点应按 alpha=0.55 混合底色", expectedDimmed, brandBmp.getPixel(cx, cy), tolerance = 6)
        assertColorClose("跟随壁纸生效时圆点外圈无选中环", screenBg, brandBmp.getPixel(cx + (15f * pxPerDp).roundToInt(), cy), tolerance = 6)

        // 20 个圆点均可点击切换并关闭跟随壁纸
        HiColorPresets.ALL.forEach { preset ->
            onNodeWithContentDescription(preset.label).performScrollTo().performClick()
            waitForIdle()
            assertEquals("点击 ${preset.id} 应持久化该预设", preset.id, repo.state.value.themeSeed)
            onNodeWithContentDescription(preset.label).assertIsSelected()
        }
    }

    @Test
    @Config(sdk = [30])
    fun android11WithSavedWallpaper_selectsBrandAtFullOpacityWithRing() = withAnimatorDurationScale(0f) {
        val repo = FakeSettingsRepository(
            AppSettings(
                themeMode = ThemeMode.LIGHT,
                lightBackground = LightBackground.STANDARD,
                themeSeed = AppSettings.THEME_SEED_WALLPAPER,
            ),
        )
        val vm = buildVm(repo)
        var screenBg = Color.Unspecified

        setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
            HiTheme(
                themeMode = cfg.themeMode,
                pureBlack = cfg.pureBlack,
                seed = cfg.seed,
                fontSizeStep = cfg.fontSizeStep,
                lineHeightPreset = cfg.lineHeightPreset,
                lightBackground = cfg.lightBackground,
            ) {
                val bg = MaterialTheme.colorScheme.background
                SideEffect { screenBg = bg }
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { true },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()

        onNodeWithText("跟随壁纸").assertDoesNotExist()
        val brandNode = onNodeWithContentDescription(HiColorPresets.Brand.label).performScrollTo()
        brandNode.assertIsSelected()
        onNodeWithContentDescription(HiColorPresets.Red.label).performScrollTo().assertIsNotSelected()

        val brandBmp = brandNode.captureToImage().asAndroidBitmap()
        val cx = brandBmp.width / 2
        val cy = brandBmp.height / 2
        val pxPerDp = brandBmp.width / 48f
        val expectedBrandPrimary = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false).primary

        // Android 11 不降透明度，且 Brand 显示同心选中环
        assertColorClose("Android 11 下 Brand 圆点应全不透明", expectedBrandPrimary, brandBmp.getPixel(cx, cy))
        assertColorClose("Android 11 下 Brand 2dp 留白间隙应为背景色", screenBg, brandBmp.getPixel(cx + (13f * pxPerDp).roundToInt(), cy))
        assertColorClose("Android 11 下 Brand 应显示同心选中外环", expectedBrandPrimary, brandBmp.getPixel(cx + (15f * pxPerDp).roundToInt(), cy))
    }

    @Test
    fun hiThemeState_exposesLightBackgroundInLightModeAndStandardInDarkMode() = withAnimatorDurationScale(0f) {
        val observed = mutableMapOf<String, HiLightBackground>()
        setContent {
            HiLightBackground.entries.forEach { bg ->
                HiTheme(themeMode = net.jejer.hipda.ui.designsystem.HiThemeMode.LIGHT, lightBackground = bg) {
                    observed["light/${bg.name}"] = HiTheme.state.lightBackground
                }
                HiTheme(themeMode = net.jejer.hipda.ui.designsystem.HiThemeMode.DARK, lightBackground = bg) {
                    observed["dark/${bg.name}"] = HiTheme.state.lightBackground
                }
            }
        }
        waitForIdle()
        HiLightBackground.entries.forEach { bg ->
            assertEquals("light/${bg.name}", bg, observed["light/${bg.name}"])
            assertEquals("dark/${bg.name} must resolve to STANDARD", HiLightBackground.STANDARD, observed["dark/${bg.name}"])
        }
    }

    private fun buildVm(repo: FakeSettingsRepository): SettingsViewModel = SettingsViewModel(
        settingsRepository = repo,
        notificationScheduler = object : NotificationScheduler {
            override fun syncSchedule(notificationsEnabled: Boolean) = Unit
            override suspend fun syncFromSettings() = Unit
            override fun schedule() = Unit
            override fun cancel() = Unit
        },
        cacheManager = object : SettingsCacheManager {
            override suspend fun getImageCacheSizeBytes(): Long = 0L
            override suspend fun clearImageCache(): Long = 0L
            override suspend fun clearWebCache(): Long = 0L
        },
        errorLogStore = SettingsErrorLogStore { "" },
    )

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
