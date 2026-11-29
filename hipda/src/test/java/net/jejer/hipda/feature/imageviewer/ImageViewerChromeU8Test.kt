package net.jejer.hipda.feature.imageviewer

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 验收 1 & 2（看图顶栏与底栏精修）：
 * - 底栏三态（未加载原图 / 加载中 40% / 原图已加载）× 浅色图与深色图背景（6 张）+ 顶栏（1 张）；
 * - 排布左「分享」/ 中「查看原图」/ 右「保存」（最大宽 560dp 居中），原图完成后「查看原图」节点消失且两侧位置不跳；
 * - 加载中点按触发取消回调；保存/分享具备正确 `contentDescription` 且触控区 ≥ 48dp。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ImageViewerChromeU8Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u8_bottomBar_semanticsLayoutTouchTargets_cancelAndFadeOutWithoutSideShift() {
        var downloadState by mutableStateOf<OriginalDownloadState>(OriginalDownloadState.Idle)
        var originalClicks = 0
        var saveClicks = 0
        var shareClicks = 0

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    ImageViewerBottomBar(
                        downloadState = downloadState,
                        actionsEnabled = true,
                        isSaving = false,
                        isSharing = false,
                        onOriginalClick = { originalClicks++ },
                        onSaveClick = { saveClicks++ },
                        onShareClick = { shareClicks++ },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 初始态：左分享、中查看原图、右保存，触控区 ≥ 48dp，纯图标按钮无文字节点
        composeRule.onNodeWithText("保存图片").assertDoesNotExist()
        composeRule.onNodeWithText("分享").assertDoesNotExist()
        val shareNode = composeRule.onNodeWithContentDescription("分享")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        val saveNode = composeRule.onNodeWithContentDescription("保存图片")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        val originalNode = composeRule.onNodeWithText("查看原图")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        val shareIdleBounds = shareNode.fetchSemanticsNode().boundsInRoot
        val originalIdleBounds = originalNode.fetchSemanticsNode().boundsInRoot
        val saveIdleBounds = saveNode.fetchSemanticsNode().boundsInRoot
        assertTrue(
            "排布顺序必须为 左分享(${shareIdleBounds.center.x}) < 中查看原图(${originalIdleBounds.center.x}) < 右保存(${saveIdleBounds.center.x})",
            shareIdleBounds.center.x < originalIdleBounds.center.x && originalIdleBounds.center.x < saveIdleBounds.center.x,
        )

        shareNode.performClick()
        saveNode.performClick()
        assertEquals(1, shareClicks)
        assertEquals(1, saveClicks)

        // 2. 加载中 40%：显示百分比并具备取消描述，点击仍触发取消回调
        downloadState = OriginalDownloadState.Downloading(bytesRead = 400_000L, totalBytes = 1_000_000L, progress = 0.40f)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("40%").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("正在加载图片，点击取消").assertIsDisplayed().performClick()
        assertEquals("加载中点按必须触发取消回调", 1, originalClicks)

        // 3. 原图已加载：胶囊以 HiMotion 淡出消失，节点不存在且左右图标水平位置不跳
        downloadState = OriginalDownloadState.Completed(file = File("/tmp/u8_orig.png"), mimeType = "image/png")
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("查看原图").assertDoesNotExist()
        composeRule.onNodeWithText("已加载原图").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("正在加载图片，点击取消").assertDoesNotExist()

        val shareCompletedBounds = composeRule.onNodeWithContentDescription("分享").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val saveCompletedBounds = composeRule.onNodeWithContentDescription("保存图片").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val tolPx = with(composeRule.density) { 1.dp.toPx() }
        assertTrue(
            "原图消失后左侧分享按钮不得水平跳动：idle=$shareIdleBounds, completed=$shareCompletedBounds",
            abs(shareCompletedBounds.left - shareIdleBounds.left) <= tolPx &&
                abs(shareCompletedBounds.center.y - shareIdleBounds.center.y) <= tolPx,
        )
        assertTrue(
            "原图消失后右侧保存按钮不得水平跳动：idle=$saveIdleBounds, completed=$saveCompletedBounds",
            abs(saveCompletedBounds.right - saveIdleBounds.right) <= tolPx &&
                abs(saveCompletedBounds.center.y - saveIdleBounds.center.y) <= tolPx,
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.TABLET_1280_800)
    fun u8_bottomBar_wideScreenCapsWidthAt560dpCentered() {
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    ImageViewerBottomBar(
                        downloadState = OriginalDownloadState.Idle,
                        actionsEnabled = true,
                        isSaving = false,
                        isSharing = false,
                        onOriginalClick = {},
                        onSaveClick = {},
                        onShareClick = {},
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val shareBounds = composeRule.onNodeWithContentDescription("分享").fetchSemanticsNode().boundsInRoot
        val saveBounds = composeRule.onNodeWithContentDescription("保存图片").fetchSemanticsNode().boundsInRoot
        val spanDp = with(composeRule.density) { (saveBounds.right - shareBounds.left).toDp().value }
        assertTrue("宽屏底栏按钮区跨度应受 560dp 最大宽约束，实际=${spanDp}dp", spanDp <= 560f)
        val midpoint = (shareBounds.left + saveBounds.right) / 2f
        assertEquals("底栏按钮区应在宽屏水平居中", rootBounds.center.x, midpoint, with(composeRule.density) { 1.dp.toPx() })
    }

    // ---- U8 验收 1：底栏三态 × 浅色图 / 深色图背景（6 张） + 顶栏（1 张） ----

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_bottom_idle_light_bg() = captureBottomBar(
        name = "u8_image_viewer_bottom_idle_light_bg",
        downloadState = OriginalDownloadState.Idle,
        lightBackdrop = true,
    )

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_bottom_downloading40_light_bg() = captureBottomBar(
        name = "u8_image_viewer_bottom_downloading40_light_bg",
        downloadState = OriginalDownloadState.Downloading(bytesRead = 400_000L, totalBytes = 1_000_000L, progress = 0.40f),
        lightBackdrop = true,
    )

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_bottom_completed_light_bg() = captureBottomBar(
        name = "u8_image_viewer_bottom_completed_light_bg",
        downloadState = OriginalDownloadState.Completed(file = File("/tmp/u8_light.png"), mimeType = "image/png"),
        lightBackdrop = true,
    )

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_bottom_idle_dark_bg() = captureBottomBar(
        name = "u8_image_viewer_bottom_idle_dark_bg",
        downloadState = OriginalDownloadState.Idle,
        lightBackdrop = false,
    )

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_bottom_downloading40_dark_bg() = captureBottomBar(
        name = "u8_image_viewer_bottom_downloading40_dark_bg",
        downloadState = OriginalDownloadState.Downloading(bytesRead = 400_000L, totalBytes = 1_000_000L, progress = 0.40f),
        lightBackdrop = false,
    )

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_bottom_completed_dark_bg() = captureBottomBar(
        name = "u8_image_viewer_bottom_completed_dark_bg",
        downloadState = OriginalDownloadState.Completed(file = File("/tmp/u8_dark.png"), mimeType = "image/png"),
        lightBackdrop = false,
    )

    @Test
    @Config(qualifiers = "w411dp-h160dp-xhdpi")
    fun u8_image_viewer_top_bar() {
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                PhotoCanvasBackdrop(lightBackdrop = true) {
                    ImageViewerTopBar(
                        title = "第 3 楼 · linus_hi",
                        currentPage = 1,
                        totalPages = 5,
                        onClose = {},
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.assertGlassSurfaceCountAtMost(0)
        composeRule.onRoot().captureHiSnapshot("u8_image_viewer_top_bar")
    }

    private fun captureBottomBar(name: String, downloadState: OriginalDownloadState, lightBackdrop: Boolean) {
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                PhotoCanvasBackdrop(lightBackdrop = lightBackdrop) {
                    ImageViewerBottomBar(
                        downloadState = downloadState,
                        actionsEnabled = true,
                        isSaving = false,
                        isSharing = false,
                        onOriginalClick = {},
                        onSaveClick = {},
                        onShareClick = {},
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.assertGlassSurfaceCountAtMost(0)
        composeRule.onRoot().captureHiSnapshot(name)
    }

    @Composable
    private fun PhotoCanvasBackdrop(lightBackdrop: Boolean, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
        val brush = if (lightBackdrop) {
            Brush.linearGradient(listOf(Color(0xFFF7F9FC), Color(0xFFE7EEF6), Color(0xFFFDFBF5)))
        } else {
            Brush.linearGradient(listOf(Color(0xFF10151C), Color(0xFF1A222D), Color(0xFF0C1016)))
        }
        Box(Modifier.fillMaxWidth().height(160.dp).background(brush), content = content)
    }
}
