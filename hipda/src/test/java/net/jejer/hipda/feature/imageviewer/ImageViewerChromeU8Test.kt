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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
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

    @Test
    @Config(qualifiers = "w411dp-h280dp-xhdpi")
    fun u8_b1_pureWhiteBackground_renderedIconAndPillContrastMeetsWcagThresholds() {
        var downloadState by mutableStateOf<OriginalDownloadState>(OriginalDownloadState.Idle)
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxWidth().height(280.dp).background(Color.White)) {
                    ImageViewerTopBar(
                        title = "第 3 楼 · linus_hi",
                        currentPage = 1,
                        totalPages = 5,
                        onClose = {},
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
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
        val d = composeRule.density.density
        val idlePixels = composeRule.onRoot().captureToImage().toPixelMap()
        val fg = ImageViewerPalette.ForegroundPrimary

        fun sampleCircleBg(contentDesc: String): Color {
            val b = composeRule.onNodeWithContentDescription(contentDesc).fetchSemanticsNode().boundsInRoot
            // 40dp 圆形底半径 20dp，中心 24dp 图标半径 12dp；取圆内距中心上方 16dp 处避开图标笔画，实测圆底与渐隐合成像素
            val sx = b.center.x.toInt().coerceIn(0, idlePixels.width - 1)
            val sy = (b.center.y - 16f * d).toInt().coerceIn(0, idlePixels.height - 1)
            return idlePixels[sx, sy]
        }

        val closeContrast = wcagContrast(fg, sampleCircleBg("关闭"))
        val shareContrast = wcagContrast(fg, sampleCircleBg("分享"))
        val saveContrast = wcagContrast(fg, sampleCircleBg("保存图片"))
        assertTrue("纯白图上关闭图标圆底对比度须 ≥ 3.0:1，实际=${"%.2f".format(closeContrast)}:1", closeContrast >= 3.0f)
        assertTrue("纯白图上分享图标圆底对比度须 ≥ 3.0:1，实际=${"%.2f".format(shareContrast)}:1", shareContrast >= 3.0f)
        assertTrue("纯白图上保存图标圆底对比度须 ≥ 3.0:1，实际=${"%.2f".format(saveContrast)}:1", saveContrast >= 3.0f)

        val pageBounds = composeRule.onNodeWithText("2 / 5").fetchSemanticsNode().boundsInRoot
        val pagePillBg = idlePixels[(pageBounds.left - 5f * d).toInt(), pageBounds.center.y.toInt()]
        val pageContrast = wcagContrast(fg, pagePillBg)
        assertTrue("纯白图上页码胶囊文字对比度须 ≥ 4.5:1，实际=${"%.2f".format(pageContrast)}:1", pageContrast >= 4.5f)

        val origPillBounds = composeRule.onNodeWithText("查看原图").fetchSemanticsNode().boundsInRoot
        val origPillBg = idlePixels[(origPillBounds.left + 8f * d).toInt(), origPillBounds.center.y.toInt()]
        val origContrast = wcagContrast(fg, origPillBg)
        assertTrue("纯白图上「查看原图」胶囊文字对比度须 ≥ 4.5:1，实际=${"%.2f".format(origContrast)}:1", origContrast >= 4.5f)

        // 切至 40% 加载态，同样验证百分比文字对比度 ≥ 4.5:1
        downloadState = OriginalDownloadState.Downloading(bytesRead = 400_000L, totalBytes = 1_000_000L, progress = 0.40f)
        composeRule.waitForIdle()
        val loadingPixels = composeRule.onRoot().captureToImage().toPixelMap()
        val pctPillBounds = composeRule.onNodeWithText("40%").fetchSemanticsNode().boundsInRoot
        val pctPillBg = loadingPixels[(pctPillBounds.right - 8f * d).toInt(), pctPillBounds.center.y.toInt()]
        val pctContrast = wcagContrast(fg, pctPillBg)
        assertTrue("纯白图上「40%」胶囊文字对比度须 ≥ 4.5:1，实际=${"%.2f".format(pctContrast)}:1", pctContrast >= 4.5f)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u8_b5_noOriginalAvailable_hidesCenterPillWithoutShiftingSideButtons() {
        var actionsEnabled by mutableStateOf(true)
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    ImageViewerBottomBar(
                        downloadState = OriginalDownloadState.Idle,
                        actionsEnabled = actionsEnabled,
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
        composeRule.onNodeWithText("查看原图").assertIsDisplayed()
        val shareBefore = composeRule.onNodeWithContentDescription("分享").fetchSemanticsNode().boundsInRoot
        val saveBefore = composeRule.onNodeWithContentDescription("保存图片").fetchSemanticsNode().boundsInRoot

        // 无原图可看（actionsEnabled = false）：中间不得渲染任何胶囊，且分享/保存位置不跳
        actionsEnabled = false
        composeRule.waitForIdle()
        composeRule.onNodeWithText("查看原图").assertDoesNotExist()
        assertTrue(composeRule.onAllNodesWithContentDescription("正在加载图片，点击取消").fetchSemanticsNodes().isEmpty())
        val shareAfter = composeRule.onNodeWithContentDescription("分享").fetchSemanticsNode().boundsInRoot
        val saveAfter = composeRule.onNodeWithContentDescription("保存图片").fetchSemanticsNode().boundsInRoot
        val tolPx = with(composeRule.density) { 0.5.dp.toPx() }
        assertTrue("无原图时分享位置不得跳动：before=$shareBefore, after=$shareAfter", abs(shareAfter.left - shareBefore.left) <= tolPx && abs(shareAfter.center.y - shareBefore.center.y) <= tolPx)
        assertTrue("无原图时保存位置不得跳动：before=$saveBefore, after=$saveAfter", abs(saveAfter.left - saveBefore.left) <= tolPx && abs(saveAfter.center.y - saveBefore.center.y) <= tolPx)
    }

    @Test
    @Config(qualifiers = "w411dp-h280dp-xhdpi")
    fun u8_image_viewer_pure_white_bg() = capturePureBg("u8_image_viewer_pure_white_bg", Color.White)

    @Test
    @Config(qualifiers = "w411dp-h280dp-xhdpi")
    fun u8_image_viewer_pure_black_bg() = capturePureBg("u8_image_viewer_pure_black_bg", Color.Black)

    private fun capturePureBg(name: String, bgColor: Color) {
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxWidth().height(280.dp).background(bgColor)) {
                    ImageViewerTopBar(
                        title = "第 3 楼 · linus_hi",
                        currentPage = 1,
                        totalPages = 5,
                        onClose = {},
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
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
        composeRule.assertGlassSurfaceCountAtMost(0)
        composeRule.onRoot().captureHiSnapshot(name)
    }

    private fun wcagContrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (max(la, lb) + 0.05f) / (min(la, lb) + 0.05f)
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
