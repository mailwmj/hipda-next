package net.jejer.hipda.feature.update

import android.Manifest
import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateFailure
import net.jejer.hipda.data.update.UpdateManifest
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsViewModel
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

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class UpdateScreenshotTest {

    @Before
    fun grantNotificationPermission() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private val sampleManifest = UpdateManifest(
        versionCode = 600,
        versionName = "0.6.0",
        apkUrl = "https://github.com/mailwmj/hipda-next/releases/download/v0.6.0/hipda-next-v0.6.0.apk",
        sha256 = "a".repeat(64),
        size = 4_864_000L,
        notes = listOf(
            "1. 新增应用内检查更新，启动时自动检查（24 小时最多一次），设置 → 关于支持手动检查",
            "2. 发现新版本后展示完整更新说明，提供更新、稍后与忽略此版本三个选项",
            "3. 下载完成后校验文件大小、SHA-256、包名、版本号与签名证书",
            "4. 支持通过系统安装器完成自更新，未授权时引导跳转系统设置并返回续接",
            "5. 下载、校验或安装失败时提供重试与前往 GitHub 下载入口",
            "6. 三栏中右分隔线支持连续拖动并按横竖屏记住中栏宽度",
            "7. 已选中「论坛」支持单击回顶、双击回顶并刷新列表",
            "8. 修复窄屏与大字号下部分对话框按钮拥挤的问题",
        ).joinToString("\n"),
    )

    // -------------------------------------------------------------------------
    // Available（6 行以上更新说明）
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_available_w411_light() = captureUpdateDialog(
        name = "update_dialog_available_w411_light",
        state = UpdateState.Available(sampleManifest),
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_available_w411_dark() = captureUpdateDialog(
        name = "update_dialog_available_w411_dark",
        state = UpdateState.Available(sampleManifest),
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun update_dialog_available_w340_30sp_scale130_light() = captureUpdateDialog(
        name = "update_dialog_available_w340_30sp_scale130_light",
        state = UpdateState.Available(sampleManifest),
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
        assertButtons = listOf("忽略此版本", "稍后", "更新"),
    )

    // -------------------------------------------------------------------------
    // Downloading（进度 40%）
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_downloading_w411_light() = captureUpdateDialog(
        name = "update_dialog_downloading_w411_light",
        state = UpdateState.Downloading(sampleManifest, downloadedBytes = 1_945_600L, totalBytes = 4_864_000L),
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_downloading_w411_dark() = captureUpdateDialog(
        name = "update_dialog_downloading_w411_dark",
        state = UpdateState.Downloading(sampleManifest, downloadedBytes = 1_945_600L, totalBytes = 4_864_000L),
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun update_dialog_downloading_w340_30sp_scale130_light() = captureUpdateDialog(
        name = "update_dialog_downloading_w340_30sp_scale130_light",
        state = UpdateState.Downloading(sampleManifest, downloadedBytes = 1_945_600L, totalBytes = 4_864_000L),
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
        assertButtons = listOf("取消"),
    )

    // -------------------------------------------------------------------------
    // NeedsInstallPermission
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_permission_w411_light() = captureUpdateDialog(
        name = "update_dialog_permission_w411_light",
        state = UpdateState.NeedsInstallPermission(sampleManifest),
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_permission_w411_dark() = captureUpdateDialog(
        name = "update_dialog_permission_w411_dark",
        state = UpdateState.NeedsInstallPermission(sampleManifest),
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun update_dialog_permission_w340_30sp_scale130_light() = captureUpdateDialog(
        name = "update_dialog_permission_w340_30sp_scale130_light",
        state = UpdateState.NeedsInstallPermission(sampleManifest),
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
        assertButtons = listOf("取消", "打开系统设置"),
    )

    // -------------------------------------------------------------------------
    // Failed(Verification)
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_failed_verification_w411_light() = captureUpdateDialog(
        name = "update_dialog_failed_verification_w411_light",
        state = UpdateState.Failed(sampleManifest, UpdateFailure.Verification),
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun update_dialog_failed_verification_w411_dark() = captureUpdateDialog(
        name = "update_dialog_failed_verification_w411_dark",
        state = UpdateState.Failed(sampleManifest, UpdateFailure.Verification),
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun update_dialog_failed_verification_w340_30sp_scale130_light() = captureUpdateDialog(
        name = "update_dialog_failed_verification_w340_30sp_scale130_light",
        state = UpdateState.Failed(sampleManifest, UpdateFailure.Verification),
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
        assertButtons = listOf("关闭", "前往 GitHub 下载", "重试"),
    )

    // -------------------------------------------------------------------------
    // 设置「关于」分组：检查更新行 Checking / Available 两态
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_about_update_checking_w411_light() = captureAboutUpdateState(
        name = "settings_about_update_checking_w411_light",
        updateState = UpdateState.Checking,
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_about_update_checking_w411_dark() = captureAboutUpdateState(
        name = "settings_about_update_checking_w411_dark",
        updateState = UpdateState.Checking,
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun settings_about_update_checking_w340_30sp_scale130_light() = captureAboutUpdateState(
        name = "settings_about_update_checking_w340_30sp_scale130_light",
        updateState = UpdateState.Checking,
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
        assertFullTexts = listOf("检查更新", "正在检查…"),
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_about_update_available_w411_light() = captureAboutUpdateState(
        name = "settings_about_update_available_w411_light",
        updateState = UpdateState.Available(sampleManifest),
        themeMode = HiThemeMode.LIGHT,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun settings_about_update_available_w411_dark() = captureAboutUpdateState(
        name = "settings_about_update_available_w411_dark",
        updateState = UpdateState.Available(sampleManifest),
        themeMode = HiThemeMode.DARK,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun settings_about_update_available_w340_30sp_scale130_light() = captureAboutUpdateState(
        name = "settings_about_update_available_w340_30sp_scale130_light",
        updateState = UpdateState.Available(sampleManifest),
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
        assertFullTexts = listOf("检查更新", "发现新版本 0.6.0"),
    )

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun captureUpdateDialog(
        name: String,
        state: UpdateState,
        themeMode: HiThemeMode,
        fontSizeStep: HiFontSizeStep = HiFontSizeStep.DEFAULT,
        expectedFontScale: Float = 1f,
        assertButtons: List<String> = emptyList(),
    ) = withAnimatorDurationScale(0f) {
        val controller = StaticUpdateController(state)
        setContent {
            HiTheme(
                themeMode = themeMode,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = fontSizeStep,
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    UpdateDialogHost(
                        controller = controller,
                        externalLinkOpener = ExternalLinkOpener { true },
                    )
                }
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        val dialogNode = onNode(isDialog()).fetchSemanticsNode()
        assertEquals(
            "弹窗窗口内 LocalDensity.fontScale 必须等于预期值",
            expectedFontScale,
            dialogNode.layoutInfo.density.fontScale,
            0.01f,
        )
        if (assertButtons.isNotEmpty()) {
            val dialogBounds = dialogNode.boundsInRoot
            val buttonBounds = assertButtons.map { label ->
                label to assertTextCompletelyDisplayed(label, containerBounds = dialogBounds, expectedFontScale = expectedFontScale)
            }
            for (i in buttonBounds.indices) {
                for (j in i + 1 until buttonBounds.size) {
                    val (nameA, rectA) = buttonBounds[i]
                    val (nameB, rectB) = buttonBounds[j]
                    val overlaps = rectA.left < rectB.right - 0.5f &&
                        rectB.left < rectA.right - 0.5f &&
                        rectA.top < rectB.bottom - 0.5f &&
                        rectB.top < rectA.bottom - 0.5f
                    assertFalse("按钮「$nameA」与「$nameB」不得重叠：$rectA vs $rectB", overlaps)
                }
            }
        }
        onNode(isDialog()).captureHiSnapshot(name)
    }

    private fun captureAboutUpdateState(
        name: String,
        updateState: UpdateState,
        themeMode: HiThemeMode,
        fontSizeStep: HiFontSizeStep = HiFontSizeStep.DEFAULT,
        expectedFontScale: Float = 1f,
        assertFullTexts: List<String> = emptyList(),
    ) = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(
                themeMode = themeMode,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = fontSizeStep,
            ) {
                val vm = remember {
                    SettingsViewModel(
                        settingsRepository = FakeSettingsRepository(AppSettings()),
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
                }
                SettingsDetailPane(
                    group = SettingsGroup.About,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { false },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    appVersionName = "0.5.3",
                    updateState = updateState,
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        if (assertFullTexts.isNotEmpty()) {
            val rootNode = onRoot().fetchSemanticsNode()
            assertEquals(expectedFontScale, rootNode.layoutInfo.density.fontScale, 0.01f)
            val rootBounds = rootNode.boundsInRoot
            assertFullTexts.forEach { text ->
                assertTextCompletelyDisplayed(text, containerBounds = rootBounds, expectedFontScale = expectedFontScale)
            }
        }
        onRoot().captureHiSnapshot(name)
    }

    private fun ComposeUiTest.assertTextCompletelyDisplayed(
        label: String,
        containerBounds: Rect,
        expectedFontScale: Float,
    ): Rect {
        val interaction = onNodeWithText(label, useUnmergedTree = true)
        interaction.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        interaction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals("「$label」语义布局文本必须匹配", label, layout.layoutInput.text.text)
        assertEquals("「$label」文本排版 fontScale 必须等于预期值", expectedFontScale, layout.layoutInput.density.fontScale, 0.01f)
        assertFalse("「$label」不得高度溢出", layout.didOverflowHeight)
        val bounds = interaction.fetchSemanticsNode().boundsInRoot
        for (line in 0 until layout.lineCount) {
            assertFalse("「$label」第 $line 行不得出现省略号", layout.isLineEllipsized(line))
            val lineWidthPx = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue(
                "「$label」第 $line 行字宽 $lineWidthPx 必须落在节点宽度 ${bounds.width} 内",
                lineWidthPx <= bounds.width + 1.0f,
            )
        }
        assertEquals(
            "「$label」必须完整显示全部字符",
            label.length,
            layout.getLineEnd(layout.lineCount - 1, visibleEnd = true),
        )
        assertTrue(
            "「$label」必须完整落在容器边界内：$bounds vs $containerBounds",
            bounds.left >= containerBounds.left - 0.5f &&
                bounds.right <= containerBounds.right + 0.5f &&
                bounds.top >= containerBounds.top - 0.5f &&
                bounds.bottom <= containerBounds.bottom + 0.5f,
        )
        return bounds
    }

    private class StaticUpdateController(initial: UpdateState) : UpdateController {
        override val state: StateFlow<UpdateState> = MutableStateFlow(initial)
        override fun autoCheckOnLaunch() = Unit
        override fun checkNow() = Unit
        override fun startUpdate() = Unit
        override fun onInstallPermissionResult() = Unit
        override fun onConfirmIntentLaunched() = Unit
        override fun onConfirmIntentLaunchFailed() = Unit
        override fun cancel() = Unit
        override fun ignoreCurrent() = Unit
        override fun dismiss() = Unit
    }
}
