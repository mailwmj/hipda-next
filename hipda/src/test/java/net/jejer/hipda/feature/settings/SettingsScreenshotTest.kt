package net.jejer.hipda.feature.settings

import android.Manifest
import android.app.Application
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.settings.*
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 设置目录与详情、黑名单及账号浮层的截图基线。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class SettingsScreenshotTest {

    @Before
    fun grantNotificationPermission() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private val sampleAccounts = listOf(
        SavedAccount("1001", "hipda_veteran", "0123456789abcdef0123456789abcdef", lastLoginAt = 2_000L),
        SavedAccount("1002", "geek_alt", "fedcba9876543210fedcba9876543210", lastLoginAt = 1_000L),
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_w411_light() = captureScreen("settings_w411_light", HiThemeMode.LIGHT) {
        SettingsGroupsPane(
            selectedGroup = SettingsGroup.Appearance,
            isSidebar = false,
            showBack = true,
            onBack = {},
            onSelectGroup = {},
            contentPadding = PaddingValues(0.dp),
            listState = LazyListState(),
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_w411_dark() = captureAppearance("settings_w411_dark", HiThemeMode.DARK, seed = HiColorPresets.Brand.id)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_appearance_w411_light() = captureAppearance("settings_appearance_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_appearance_w411_oled_pure_black() =
        captureAppearance("settings_appearance_w411_oled_pure_black", HiThemeMode.DARK, pureBlack = true)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800)
    fun settings_appearance_w340_step5_scale125_light() = withAnimatorDurationScale(0f) {
        setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(baseDensity.density, 1.25f)) {
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    seed = HiColorPresets.Brand.toSeed(),
                    fontSizeStep = HiFontSizeStep.STEP_5,
                ) {
                    PreviewSettingsDetail(
                        SettingsGroup.Appearance,
                        AppSettings(
                            themeMode = ThemeMode.LIGHT,
                            themeSeed = AppSettings.THEME_SEED_WALLPAPER,
                            fontStep = HiFontSizeStep.STEP_5.ordinal,
                        ),
                    )
                }
            }
        }
        waitForIdle()
        onNodeWithText("护眼背景").assertIsDisplayed()
        val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
        val labels = listOf("标准", "纯白", "暖纸", "淡绿")
        val segmentBounds = labels.map { label ->
            val interaction = if (label == "标准") onAllNodesWithText(label).onFirst() else onNodeWithText(label)
            interaction.assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals("340dp+step5+1.25× 下「$label」必须保持单行", 1, layout.lineCount)
            assertFalse("340dp+step5+1.25× 下「$label」不得高度溢出", layout.didOverflowHeight)
            assertFalse("340dp+step5+1.25× 下「$label」不得出现省略号", layout.isLineEllipsized(0))
            assertEquals("340dp+step5+1.25× 下「$label」必须完整显示全部字符", label.length, layout.getLineEnd(0, visibleEnd = true))
            val bounds = interaction.fetchSemanticsNode().boundsInRoot
            val textWidthPx = layout.getLineRight(0) - layout.getLineLeft(0)
            val innerSegmentWidthPx = bounds.width - with(density) { 8.dp.toPx() }
            assertTrue(
                "340dp+step5+1.25× 下「$label」字宽 $textWidthPx 必须落在分段净宽 $innerSegmentWidthPx 内",
                textWidthPx <= innerSegmentWidthPx + 0.5f,
            )
            assertTrue("「$label」必须完整落在 340dp 根宽度内：$bounds vs $rootBounds", bounds.left >= rootBounds.left && bounds.right <= rootBounds.right)
            bounds
        }
        segmentBounds.zipWithNext().forEachIndexed { idx, (left, right) ->
            assertTrue("相邻段「${labels[idx]}」与「${labels[idx + 1]}」不得重叠：$left vs $right", left.right <= right.left + 0.5f)
        }
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("settings_appearance_w340_step5_scale125_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_permission_denied_w411_light() = withAnimatorDurationScale(0f) {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val permissionOwner = NotificationPermissionMatrixTest.ControlledPermissionRegistryOwner(nextGrantResult = false)
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides permissionOwner) {
                    PreviewSettingsDetail(SettingsGroup.Notification, AppSettings(notificationsEnabled = false))
                }
            }
        }
        onNodeWithText("接收提醒通知").performClick()
        onNodeWithText("未开启通知权限").assertIsDisplayed()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("settings_permission_denied_w411_light")
    }

    private fun captureAppearance(
        name: String,
        themeMode: HiThemeMode,
        pureBlack: Boolean = false,
        seed: String = AppSettings.THEME_SEED_WALLPAPER,
    ) =
        captureScreen(name, themeMode, pureBlack) {
            PreviewSettingsDetail(
                SettingsGroup.Appearance,
                AppSettings(
                    themeMode = if (themeMode == HiThemeMode.DARK) ThemeMode.DARK else ThemeMode.LIGHT,
                    pureBlack = pureBlack,
                    themeSeed = seed,
                ),
            )
        }

    @Composable
    private fun PreviewSettingsDetail(group: SettingsGroup, settings: AppSettings) {
        val vm = remember { previewVm(settings) }
        SettingsDetailPane(
            group = group,
            viewModel = vm,
            onOpenSystemNotificationSettings = { false },
            showBack = true,
            onBack = {},
            onOpenThread = {},
            blacklistContent = { _, _ -> },
            contentPadding = PaddingValues(0.dp),
            externalLinkOpener = { false },
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_server_input_w411_light() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val vm = remember { previewVm(AppSettings()) }
                SettingsDetailPane(
                    group = SettingsGroup.NetworkAndCache, viewModel = vm,
                    onOpenSystemNotificationSettings = { false }, showBack = true, onBack = {},
                    onOpenThread = {}, blacklistContent = { _, _ -> }, contentPadding = PaddingValues(0.dp),
                    externalLinkOpener = { false },
                )
            }
        }
        onNodeWithText("论坛服务器").performClick()
        val field = onNode(hasSetTextAction())
        field.performTextReplacement("example.invalid")
        onNodeWithText("确定").performClick()
        waitForIdle()
        val error = onNodeWithText("请输入以 http:// 或 https:// 开头的有效网址")
        error.assertIsDisplayed()
        onNode(isDialog()).captureHiSnapshot("settings_server_input_w411_light")
        field.performTextReplacement("https://example.invalid")
        waitForIdle()
        error.assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun settings_w749_light() = captureTwoPane(
        name = "settings_w749_light",
        themeMode = HiThemeMode.LIGHT,
        listWidth = 260.dp,
        group = SettingsGroup.Appearance,
        settings = AppSettings(themeMode = ThemeMode.LIGHT, themeSeed = AppSettings.THEME_SEED_WALLPAPER),
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun settings_w749_dark() = captureTwoPane(
        name = "settings_w749_dark",
        themeMode = HiThemeMode.DARK,
        listWidth = 260.dp,
        group = SettingsGroup.ForumAndPost,
        settings = AppSettings(tailEnabled = true, tailText = "来自 HiPDA Next", tailUrl = "https://www.4d4y.com"),
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.TABLET_1280_800)
    fun settings_w1280_light() = captureTwoPane(
        name = "settings_w1280_light",
        themeMode = HiThemeMode.LIGHT,
        listWidth = 340.dp,
        group = SettingsGroup.NetworkAndCache,
        settings = AppSettings(),
        imageCacheBytes = 128L * 1024L * 1024L,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.TABLET_1280_800)
    fun settings_w1280_dark() = captureTwoPane(
        name = "settings_w1280_dark",
        themeMode = HiThemeMode.DARK,
        listWidth = 340.dp,
        group = SettingsGroup.Notification,
        settings = AppSettings(notificationsEnabled = true, silentModeEnabled = true),
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_blacklist_w411_light() = captureScreen("settings_blacklist_w411_light", HiThemeMode.LIGHT) {
        BlacklistScreenContent(
            uiState = BlacklistUiState(
                isLoggedIn = true,
                hasSynced = true,
                orderedUsernames = listOf("noisy_bot", "spam_account", "offtopic_user"),
                activeBlockedSet = setOf("noisy_bot", "spam_account", "offtopic_user"),
            ),
            onBack = {},
            onOpenLogin = {},
            onRetry = {},
            onRemoveUser = {},
            contentPadding = PaddingValues(0.dp),
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_about_w411_light() = captureAbout("settings_about_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_about_w411_dark() = captureAbout("settings_about_w411_dark", HiThemeMode.DARK)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun account_w411_light() = captureAccount("account_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun account_w411_dark() = captureAccount("account_w411_dark", HiThemeMode.DARK)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun account_w749_light_modal() = captureAccount("account_w749_light_modal", HiThemeMode.LIGHT)

    private fun captureAbout(name: String, themeMode: HiThemeMode) = captureScreen(name, themeMode) {
        val vm = remember { previewVm(AppSettings()) }
        SettingsDetailPane(
            group = SettingsGroup.About,
            viewModel = vm,
            onOpenSystemNotificationSettings = { false },
            showBack = true,
            onBack = {},
            onOpenThread = {},
            blacklistContent = { _, _ -> },
            contentPadding = PaddingValues(0.dp),
            appVersionName = "5.0.05",
            externalLinkOpener = { false },
        )
    }

    private fun captureAccount(name: String, themeMode: HiThemeMode) = captureScreen(name, themeMode) {
        AccountManagementContent(
            uiState = AccountManagementUiState(currentAccount = sampleAccounts.first(), savedAccounts = sampleAccounts),
            onSwitchAccount = {},
            onAddAccount = {},
            onLogout = {},
            onClearCredentials = {},
            onDismiss = {},
        )
    }

    private fun captureTwoPane(
        name: String,
        themeMode: HiThemeMode,
        listWidth: Dp,
        group: SettingsGroup,
        settings: AppSettings,
        imageCacheBytes: Long = 0L,
    ) = captureScreen(name, themeMode) {
        val vm = remember { previewVm(settings, imageCacheBytes) }
        Row(Modifier.fillMaxSize()) {
            SettingsGroupsPane(
                selectedGroup = group,
                isSidebar = true,
                showBack = false,
                onBack = null,
                onSelectGroup = {},
                contentPadding = PaddingValues(0.dp),
                listState = LazyListState(),
                modifier = Modifier.width(listWidth).fillMaxHeight(),
            )
            Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            SettingsDetailPane(
                group = group,
                viewModel = vm,
                onOpenSystemNotificationSettings = { false },
                showBack = false,
                onBack = null,
                onOpenThread = {},
                blacklistContent = { _, _ -> },
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.weight(1f).fillMaxHeight(),
                externalLinkOpener = { false },
            )
        }
    }

    private fun captureScreen(name: String, themeMode: HiThemeMode, pureBlack: Boolean = false, content: @Composable () -> Unit) =
        withAnimatorDurationScale(0f) {
            setContent { HiTheme(themeMode = themeMode, pureBlack = pureBlack, seed = HiColorPresets.Brand.toSeed()) { content() } }
            waitForIdle()
            assertGlassSurfaceCountAtMost(0)
            onRoot().captureHiSnapshot(name)
        }

    private fun previewVm(settings: AppSettings, imageCacheBytes: Long = 0L): SettingsViewModel = SettingsViewModel(
        settingsRepository = FakeSettingsRepository(settings),
        notificationScheduler = object : NotificationScheduler {
            override fun syncSchedule(notificationsEnabled: Boolean) = Unit
            override suspend fun syncFromSettings() = Unit
            override fun schedule() = Unit
            override fun cancel() = Unit
        },
        cacheManager = object : SettingsCacheManager {
            override suspend fun getImageCacheSizeBytes(): Long = imageCacheBytes
            override suspend fun clearImageCache(): Long = 0L
            override suspend fun clearWebCache(): Long = 0L
        },
        errorLogStore = SettingsErrorLogStore { "" },
    )
}
