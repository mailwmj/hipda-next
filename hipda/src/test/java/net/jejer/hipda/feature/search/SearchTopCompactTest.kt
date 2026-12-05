package net.jejer.hipda.feature.search

import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.ForumLinkResolver
import net.jejer.hipda.data.search.MyRepliesResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.RemovedSearchHistoryEntry
import net.jejer.hipda.data.search.ResolvedForumLink
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U28 搜索页顶部紧凑化专项自动化测试：
 * - 验收 1：42dp 视觉高 + >=48dp 触控区、30sp 不撑高且字号恒定 15sp、深色/纯黑字色 onSurface 与光标 primary、长文本单行不撑高、w340+30sp+1.3 零溢出；
 * - 验收 2：顶部筛选芯片未选中透明底+1dp outlineVariant 描边、选中无描边+secondaryContainer 底、8dp 圆角、视觉高 >=32dp 与 48dp 触控区、展开面板胶囊像素不变；
 * - 验收 3：输入、清除、键盘搜索提交、返回、resolvedLink 与 TalkBack EditableText/SetText/占位提示语义回归。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class SearchTopCompactTest {

    private val editableFieldMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

    @Test
    fun searchInput_defaultFontStep_visualHeightIs42dp_touchHeightAtLeast48dp_andClearButtonDoesNotStretch() =
        withAnimatorDurationScale(0f) {
            var surfaceArgb = 0
            var containerHighArgb = 0
            var query by mutableStateOf("")

            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    val cs = MaterialTheme.colorScheme
                    surfaceArgb = cs.surface.toArgb()
                    containerHighArgb = cs.surfaceContainerHigh.toArgb()
                    SearchScreenContent(uiState = SearchUiState(query = query))
                }
            }
            waitForIdle()

            val inputNode = onNode(editableFieldMatcher)
            inputNode.assertIsDisplayed().assertHeightIsAtLeast(48.dp)

            val emptyVisualSpan = measureVerticalSpanOfColor(
                bmp = inputNode.captureToImage().asAndroidBitmap(),
                targetArgb = containerHighArgb,
                bgArgb = surfaceArgb,
            )
            assertNotNull("空态搜索框应绘制 surfaceContainerHigh 胶囊背景", emptyVisualSpan)
            val emptyVisualHeightDp = with(density) { (emptyVisualSpan!!.last - emptyVisualSpan.first + 1).toDp().value }
            assertEquals("默认字号下空态搜索框视觉高应为 42dp（±1）", 42f, emptyVisualHeightDp, 1f)

            // 胶囊圆角验证：42dp 视觉框最左上角像素必须是外底色 surface（证明全圆角胶囊）
            val bmp = inputNode.captureToImage().asAndroidBitmap()
            val topY = emptyVisualSpan!!.first
            assertTrue(
                "搜索框左上角外缘应为 surface（全圆角胶囊）",
                colorDist(bmp.getPixel(1, topY + 1), surfaceArgb) <= 18,
            )

            // 输入非空文本出现清除按钮后，视觉高仍保持 42dp 且清除按钮触控区 >= 48dp
            query = "折叠屏"
            waitForIdle()
            val clearBtn = onNodeWithContentDescription("清除").assertIsDisplayed()
            clearBtn.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            val nonEmptyVisualSpan = measureVerticalSpanOfColor(
                bmp = inputNode.captureToImage().asAndroidBitmap(),
                targetArgb = containerHighArgb,
                bgArgb = surfaceArgb,
            )
            assertNotNull("非空态搜索框应绘制 surfaceContainerHigh 胶囊背景", nonEmptyVisualSpan)
            val nonEmptyVisualHeightDp = with(density) { (nonEmptyVisualSpan!!.last - nonEmptyVisualSpan.first + 1).toDp().value }
            assertEquals("显示清除按钮后搜索框视觉高仍应为 42dp（±1）", 42f, nonEmptyVisualHeightDp, 1f)
        }

    @Test
    fun searchInput_at30spReadingStep_keepsSameHeightAndFixed15spForPlaceholderAndInput() =
        withAnimatorDurationScale(0f) {
            var fontStep by mutableStateOf(HiFontSizeStep.DEFAULT)
            var query by mutableStateOf("")
            var surfaceArgb = 0
            var containerHighArgb = 0

            setContent {
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    seed = HiColorPresets.Brand.toSeed(),
                    fontSizeStep = fontStep,
                ) {
                    val cs = MaterialTheme.colorScheme
                    surfaceArgb = cs.surface.toArgb()
                    containerHighArgb = cs.surfaceContainerHigh.toArgb()
                    SearchScreenContent(uiState = SearchUiState(query = query))
                }
            }
            waitForIdle()

            val defaultNode = onNode(editableFieldMatcher).fetchSemanticsNode()
            val defaultSpan = measureVerticalSpanOfColor(
                bmp = onNode(editableFieldMatcher).captureToImage().asAndroidBitmap(),
                targetArgb = containerHighArgb,
                bgArgb = surfaceArgb,
            )!!
            val defaultVisualPx = defaultSpan.last - defaultSpan.first + 1

            // 切至第 10 档 30sp：搜索框外高与视觉高均与默认完全相同，占位字仍为 15sp / 20sp
            fontStep = HiFontSizeStep.STEP_10
            waitForIdle()

            val step10Node = onNode(editableFieldMatcher).fetchSemanticsNode()
            val step10Span = measureVerticalSpanOfColor(
                bmp = onNode(editableFieldMatcher).captureToImage().asAndroidBitmap(),
                targetArgb = containerHighArgb,
                bgArgb = surfaceArgb,
            )!!
            val step10VisualPx = step10Span.last - step10Span.first + 1
            assertEquals("30sp 下搜索框外层高度应与默认相同", defaultNode.size.height, step10Node.size.height)
            assertEquals("30sp 下搜索框视觉高度应与默认相同", defaultVisualPx, step10VisualPx)

            val placeholderNode = onNodeWithText("搜索标题、正文或作者", useUnmergedTree = true).fetchSemanticsNode()
            val placeholderLayout = getTextLayoutResult(placeholderNode)
            assertEquals("30sp 下占位字号必须固定 15sp", 15.sp, placeholderLayout.layoutInput.style.fontSize)
            assertEquals("30sp 下占位行高必须固定 20sp", 20.sp, placeholderLayout.layoutInput.style.lineHeight)

            // 非空输入在 30sp 下字号同样固定 15sp / 20sp 且高度不变
            query = "30sp 字号稳定性验证"
            waitForIdle()
            val inputLayout = getTextLayoutResult(onNode(editableFieldMatcher).fetchSemanticsNode())
            assertEquals("30sp 下输入字号必须固定 15sp", 15.sp, inputLayout.layoutInput.style.fontSize)
            assertEquals("30sp 下输入行高必须固定 20sp", 20.sp, inputLayout.layoutInput.style.lineHeight)
            val nonEmptyStep10Span = measureVerticalSpanOfColor(
                bmp = onNode(editableFieldMatcher).captureToImage().asAndroidBitmap(),
                targetArgb = containerHighArgb,
                bgArgb = surfaceArgb,
            )!!
            assertEquals("30sp 非空输入视觉高应与默认相同", defaultVisualPx, nonEmptyStep10Span.last - nonEmptyStep10Span.first + 1)
        }

    @Test
    fun searchInput_darkAndPureBlack_nonEmptyTextColorIsOnSurfaceAndCursorIsPrimary() {
        assertDarkTextAndCursorColors(pureBlack = false)
        assertDarkTextAndCursorColors(pureBlack = true)
    }

    private fun assertDarkTextAndCursorColors(pureBlack: Boolean) = withAnimatorDurationScale(0f) {
        var onSurface = Color.Unspecified
        var primaryArgb = 0
        var containerHighArgb = 0
        var onSurfaceArgb = 0
        val label = if (pureBlack) "纯黑" else "深色"

        setContent {
            HiTheme(themeMode = HiThemeMode.DARK, pureBlack = pureBlack, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                onSurface = cs.onSurface
                primaryArgb = cs.primary.toArgb()
                containerHighArgb = cs.surfaceContainerHigh.toArgb()
                onSurfaceArgb = cs.onSurface.toArgb()
                SearchScreenContent(uiState = SearchUiState(query = "深色搜索词"))
            }
        }
        waitForIdle()

        val inputNode = onNode(editableFieldMatcher)
        val layout = getTextLayoutResult(inputNode.fetchSemanticsNode())
        assertEquals("${label}模式下输入文字颜色必须 == onSurface", onSurface, layout.layoutInput.style.color)

        // 聚焦输入框并在光标常亮首帧截屏，验证渲染出 primary 色光标像素
        mainClock.autoAdvance = false
        inputNode.requestFocus()
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        val bmp = inputNode.captureToImage().asAndroidBitmap()
        mainClock.autoAdvance = true

        var primaryCursorPixels = 0
        val pR = AndroidColor.red(primaryArgb)
        val pG = AndroidColor.green(primaryArgb)
        val pB = AndroidColor.blue(primaryArgb)
        for (y in 0 until bmp.height) {
            for (x in 0 until bmp.width) {
                val c = bmp.getPixel(x, y)
                if (abs(AndroidColor.red(c) - pR) <= 24 &&
                    abs(AndroidColor.green(c) - pG) <= 24 &&
                    abs(AndroidColor.blue(c) - pB) <= 24 &&
                    colorDist(c, containerHighArgb) > 40 &&
                    colorDist(c, onSurfaceArgb) > 40
                ) {
                    primaryCursorPixels++
                }
            }
        }
        assertTrue("${label}模式下聚焦输入框应绘制 primary 光标像素，实测=$primaryCursorPixels", primaryCursorPixels >= 12)
    }

    @Test
    fun searchInput_veryLongSingleLineText_neverWrapsOrExpandsHeight() = withAnimatorDurationScale(0f) {
        var surfaceArgb = 0
        var containerHighArgb = 0
        var query by mutableStateOf("")

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                surfaceArgb = cs.surface.toArgb()
                containerHighArgb = cs.surfaceContainerHigh.toArgb()
                SearchScreenContent(uiState = SearchUiState(query = query))
            }
        }
        waitForIdle()

        val emptyOuterHeight = onNode(editableFieldMatcher).fetchSemanticsNode().size.height
        val emptyVisualPx = measureVerticalSpanOfColor(
            onNode(editableFieldMatcher).captureToImage().asAndroidBitmap(),
            containerHighArgb,
            surfaceArgb,
        )!!.let { it.last - it.first + 1 }

        query = "这是一段超长单行搜索词用来验证即使超过屏幕宽度也绝不会换行撑高搜索框高度_LongSingleLineSearchQuery_0123456789".repeat(3)
        waitForIdle()

        val longNode = onNode(editableFieldMatcher).fetchSemanticsNode()
        val layout = getTextLayoutResult(longNode)
        assertEquals("长文本必须保持单行（lineCount == 1）", 1, layout.lineCount)
        assertEquals("长文本不得撑高搜索框外层高度", emptyOuterHeight, longNode.size.height)
        val longVisualPx = measureVerticalSpanOfColor(
            onNode(editableFieldMatcher).captureToImage().asAndroidBitmap(),
            containerHighArgb,
            surfaceArgb,
        )!!.let { it.last - it.first + 1 }
        assertEquals("长文本不得撑高搜索框视觉高度", emptyVisualPx, longVisualPx)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun narrow340_step10_fontScale130_placeholderAndThreeChipsStaySingleLineWithoutOverflow() =
        withAnimatorDurationScale(0f) {
            var surfaceArgb = 0
            var containerHighArgb = 0
            var showBack by mutableStateOf(false)

            setContent {
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    seed = HiColorPresets.Brand.toSeed(),
                    fontSizeStep = HiFontSizeStep.STEP_10,
                ) {
                    val cs = MaterialTheme.colorScheme
                    surfaceArgb = cs.surface.toArgb()
                    containerHighArgb = cs.surfaceContainerHigh.toArgb()
                    SearchScreenContent(
                        uiState = SearchUiState(),
                        showBack = showBack,
                        onBack = if (showBack) ({}) else null,
                    )
                }
            }
            waitForIdle()

            // 1. 占位文字在 w340 + 30sp + fontScale 1.3 下单行且不溢出 42dp 视觉高，且被 HiCappedFontScale 封顶在 1.25x
            val placeholderNode = onNodeWithText("搜索标题、正文或作者", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val placeholderLayout = getTextLayoutResult(placeholderNode)
            assertEquals("占位文字必须单行", 1, placeholderLayout.lineCount)
            assertFalse("w340 + 30sp + 1.3 下占位文字不得纵向溢出", placeholderLayout.didOverflowHeight)
            assertFalse("w340 + 30sp + 1.3 下占位文字不得省略裁切", placeholderLayout.isLineEllipsized(0))
            assertEquals(
                "w340 + 30sp + 1.3 下占位文字全部字符应完整可见",
                "搜索标题、正文或作者".length,
                placeholderLayout.getLineEnd(0, visibleEnd = true),
            )
            assertTrue(
                "w340 + 30sp + 1.3 下占位文字宽(${placeholderLayout.getLineRight(0)})不得超出可用宽度(${placeholderLayout.layoutInput.constraints.maxWidth})",
                placeholderLayout.getLineRight(0) <= placeholderLayout.layoutInput.constraints.maxWidth + 0.5f,
            )
            val inputSpan = measureVerticalSpanOfColor(
                onNode(editableFieldMatcher).captureToImage().asAndroidBitmap(),
                containerHighArgb,
                surfaceArgb,
            )!!
            val inputVisualPx = inputSpan.last - inputSpan.first + 1
            assertTrue(
                "占位文字高(${placeholderLayout.size.height}px) 不得溢出搜索框视觉高(${inputVisualPx}px)",
                placeholderLayout.size.height <= inputVisualPx,
            )
            assertEquals(
                "搜索框占位 fontScale 应受 HiCappedFontScale(1.25) 封顶",
                1.25f,
                placeholderLayout.layoutInput.density.fontScale,
                0.001f,
            )

            // 2. 三枚顶部芯片全部单行、无溢出、高度不超外框且均位于 340dp 屏幕内
            val screenWidthPx = with(density) { 340.dp.toPx() }
            listOf("版块", "标题", "作者").forEach { label ->
                val chipTouch = onNodeWithText(label).assertIsDisplayed().assertHeightIsAtLeast(48.dp).fetchSemanticsNode()
                val textNode = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
                val textLayout = getTextLayoutResult(textNode)
                assertEquals("芯片「$label」必须单行", 1, textLayout.lineCount)
                assertFalse("芯片「$label」在 w340+30sp+1.3 下不得纵向溢出", textLayout.didOverflowHeight)
                assertFalse("芯片「$label」在 w340+30sp+1.3 下不得省略裁切", textLayout.isLineEllipsized(0))
                assertEquals(
                    "芯片「$label」fontScale 应受 HiCappedFontScale(1.25) 封顶",
                    1.25f,
                    textLayout.layoutInput.density.fontScale,
                    0.001f,
                )
                assertTrue(
                    "芯片「$label」文字高(${textLayout.size.height}px)不得溢出外框(${chipTouch.size.height}px)",
                    textLayout.size.height <= chipTouch.size.height,
                )
                assertTrue(
                    "芯片「$label」右缘(${chipTouch.boundsInRoot.right}px)应留在 340dp 视口内($screenWidthPx px)",
                    chipTouch.boundsInRoot.right <= screenWidthPx + 1f,
                )
            }

            // 3. 带返回按钮时占位仍保持单行不溢出高度
            showBack = true
            waitForIdle()
            val backPlaceholder = getTextLayoutResult(
                onNodeWithText("搜索标题、正文或作者", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode(),
            )
            assertEquals("带返回按钮时占位文字仍必须单行", 1, backPlaceholder.lineCount)
            assertTrue("带返回按钮时占位文字不得溢出视觉高", backPlaceholder.size.height <= inputVisualPx)
        }

    @Test
    fun topFilterChips_unselectedOutlinedTransparent_selectedFilledNoBorder_andExpandedPanelCapsulesUnchanged() =
        withAnimatorDurationScale(0f) {
            var surfaceArgb = 0
            var surfaceContainerLowArgb = 0
            var surfaceContainerHighArgb = 0
            var secondaryContainerArgb = 0
            var outlineVariantArgb = 0
            var onSurfaceVariant = Color.Unspecified
            var onSecondaryContainer = Color.Unspecified

            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    val cs = MaterialTheme.colorScheme
                    surfaceArgb = cs.surface.toArgb()
                    surfaceContainerLowArgb = cs.surfaceContainerLow.toArgb()
                    surfaceContainerHighArgb = cs.surfaceContainerHigh.toArgb()
                    secondaryContainerArgb = cs.secondaryContainer.toArgb()
                    outlineVariantArgb = cs.outlineVariant.toArgb()
                    onSurfaceVariant = cs.onSurfaceVariant
                    onSecondaryContainer = cs.onSecondaryContainer
                    SearchScreenContent(
                        uiState = SearchUiState(
                            selectedForumId = 2,
                            expandedFilterSection = SearchFilterSection.Forum,
                        ),
                    )
                }
            }
            waitForIdle()

            val minVisual32Px = with(density) { 32.dp.toPx() } - 1f
            val borderThicknessPx = with(density) { 1.dp.roundToPx() }.coerceAtLeast(1)

            // 1. 顶部未选中芯片「标题」：透明底（surface）、1dp outlineVariant 描边、文字 onSurfaceVariant + labelLarge(14sp)、视觉高 >= 32dp、触控区 >= 48dp、8dp 圆角
            val unselectedChip = onNodeWithText("标题").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val unselTextLayout = getTextLayoutResult(onNodeWithText("标题", useUnmergedTree = true).fetchSemanticsNode())
            assertEquals("顶部未选中芯片字色应为 onSurfaceVariant", onSurfaceVariant, unselTextLayout.layoutInput.style.color)
            assertEquals("顶部未选中芯片字号应保持 labelLarge (14sp)", 14.sp, unselTextLayout.layoutInput.style.fontSize)
            val unselBmp = unselectedChip.captureToImage().asAndroidBitmap()
            val unselBorderSpan = measureVerticalSpanOfColor(unselBmp, outlineVariantArgb, surfaceArgb)
            assertNotNull("顶部未选中芯片必须绘制 outlineVariant 描边", unselBorderSpan)
            val unselVisualHeightPx = unselBorderSpan!!.last - unselBorderSpan.first + 1
            assertTrue(
                "顶部未选中芯片视觉高(${unselVisualHeightPx}px)必须 >= 32dp(${minVisual32Px}px)",
                unselVisualHeightPx >= minVisual32Px,
            )
            // 内部非文字区（左侧内边距处，距左缘 4dp、垂直居中）必须透出透明底 surface，绝非 surfaceContainerHigh
            val innerPadX = with(density) { 4.dp.roundToPx() }
            val midY = (unselBorderSpan.first + unselBorderSpan.last) / 2
            val unselInteriorPx = unselBmp.getPixel(innerPadX, midY)
            assertTrue(
                "顶部未选中芯片必须为透明底（surface），不得填充 surfaceContainerHigh",
                colorDist(unselInteriorPx, surfaceArgb) <= 12 && colorDist(unselInteriorPx, surfaceContainerHighArgb) > 10,
            )
            // 顶部水平边中点为 outlineVariant 描边，外角为 surface（8dp 圆角）
            val topBorderPx = unselBmp.getPixel(unselBmp.width / 2, unselBorderSpan.first)
            assertTrue("顶部未选中芯片上边缘应为 outlineVariant 描边", colorDist(topBorderPx, outlineVariantArgb) <= 24)
            assertTrue(
                "顶部未选中芯片外角应为圆角透明底",
                colorDist(unselBmp.getPixel(0, unselBorderSpan.first), surfaceArgb) <= 12,
            )

            // 2. 顶部选中芯片「版块 · Discovery」：secondaryContainer 实底、无 outlineVariant 描边、文字 onSecondaryContainer + labelLarge(14sp)、视觉高 >= 32dp、8dp 圆角
            val selectedChip = onNodeWithText("版块 · Discovery").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val selTextLayout = getTextLayoutResult(onNodeWithText("版块 · Discovery", useUnmergedTree = true).fetchSemanticsNode())
            assertEquals("顶部选中芯片字色应为 onSecondaryContainer", onSecondaryContainer, selTextLayout.layoutInput.style.color)
            assertEquals("顶部选中芯片字号应保持 labelLarge (14sp)", 14.sp, selTextLayout.layoutInput.style.fontSize)
            val selBmp = selectedChip.captureToImage().asAndroidBitmap()
            val selFillSpan = measureVerticalSpanOfColor(selBmp, secondaryContainerArgb, surfaceArgb)
            assertNotNull("顶部选中芯片必须填充 secondaryContainer 底色", selFillSpan)
            val selVisualHeightPx = selFillSpan!!.last - selFillSpan.first + 1
            assertTrue(
                "顶部选中芯片视觉高(${selVisualHeightPx}px)必须 >= 32dp(${minVisual32Px}px)",
                selVisualHeightPx >= minVisual32Px,
            )
            // 上边缘中点不得出现 outlineVariant 描边，必须直接是 secondaryContainer
            val selTopMidPx = selBmp.getPixel(selBmp.width / 2, selFillSpan.first + borderThicknessPx)
            assertTrue(
                "顶部选中芯片应为 secondaryContainer 无描边实底",
                colorDist(selTopMidPx, secondaryContainerArgb) <= 20,
            )
            val selOutlineCount = countBorderRowMatches(selBmp, selFillSpan.first, outlineVariantArgb, secondaryContainerArgb)
            assertEquals("顶部选中芯片上边线不得绘制 outlineVariant 描边", 0, selOutlineCount)
            // 圆角形态区分：8dp 圆角在 x = 8dp 处顶部已完全平直（y = first + 2px 为 secondaryContainer），而 16dp 全圆角在此仍为底色
            val xAt8dp = with(density) { 8.dp.roundToPx() }
            val cornerCheckPx = selBmp.getPixel(xAt8dp, selFillSpan.first + 2)
            assertTrue(
                "顶部选中芯片应为 8dp 小圆角（x=8dp 顶部已平直填满 secondaryContainer）",
                colorDist(cornerCheckPx, secondaryContainerArgb) <= 24,
            )

            // 3. 展开面板内未选中胶囊「全部」保持原有 SearchFilterCapsule 样式：surfaceContainerHigh 实底、34dp 高、全圆角、无描边
            val panelCapsule = onNodeWithText("全部").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val panelBmp = panelCapsule.captureToImage().asAndroidBitmap()
            val panelSpan = requireNotNull(measureVerticalSpanOfColor(panelBmp, surfaceContainerHighArgb, surfaceContainerLowArgb)) {
                "展开面板未选中胶囊仍应为 surfaceContainerHigh 实底"
            }
            val panelVisualHeightDp = with(density) { (panelSpan.last - panelSpan.first + 1).toDp().value }
            assertEquals("展开面板胶囊视觉高应保持 34dp（±1）", 34f, panelVisualHeightDp, 1f)
            // 全圆角验证：R=17dp，在 x=6dp 处圆弧距顶约 3.2dp，故 y = first + 1px 仍为面板背景 surfaceContainerLow（非 8dp 圆角）
            val xAt6dp = with(density) { 6.dp.roundToPx() }
            val panelCornerPx = panelBmp.getPixel(xAt6dp, panelSpan.first + 1)
            assertTrue(
                "展开面板胶囊仍应保持全圆角（HiShapeTokens.Full）",
                colorDist(panelCornerPx, surfaceContainerLowArgb) <= 24,
            )
        }

    @Test
    fun behaviorAndTalkBackSemantics_inputClearSubmitBackAndResolvedLinkWorkAsBefore() =
        withAnimatorDurationScale(0f) {
            var submittedQuery: String? = null
            var backClicked = false
            var openedTid: String? = null

            val repo = object : SearchRepository {
                override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
                override suspend fun search(
                    query: String,
                    author: String,
                    forumId: Int?,
                    fullText: Boolean,
                    page: Int,
                    searchId: String?,
                    priority: AccessPriority,
                    recordHistory: Boolean,
                ): SearchResult {
                    submittedQuery = query
                    return SearchResult.Success(1, fullText, SearchPage("sid-u28", 1, emptyList(), emptyMeta()))
                }
                override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority) =
                    SearchResult.Success(1, false, SearchPage("sid", 1, emptyList(), emptyMeta()))
                override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
                override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
                override suspend fun recordSearchHistory(query: String): List<String> = emptyList()
                override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
                override suspend fun restoreSearchHistory(query: String, index: Int): List<String> = emptyList()
                override suspend fun clearSearchHistory() = Unit
                override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = ForumLinkResolver.resolve(rawInput)
            }
            val account = SavedAccount("42", "HiPDA", "0".repeat(32), lastLoginAt = 1L)
            val authRepo = object : AuthRepository {
                override val currentAccount: StateFlow<SavedAccount?> = MutableStateFlow(account).asStateFlow()
                override val savedAccounts: StateFlow<List<SavedAccount>> = MutableStateFlow(listOf(account)).asStateFlow()
                override val authState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.SignedIn(account)).asStateFlow()
                override val sessionEpoch: Long = 1L
                override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) = LoginResult.Failure("offline")
                override suspend fun switchAccount(uid: String) = LoginResult.Failure("offline")
                override suspend fun logout() = Unit
                override suspend fun removeAccount(uid: String) = Unit
                override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.NotLoggedIn
            }
            val vm = SearchViewModel(
                searchRepository = repo,
                settingsRepository = FakeSettingsRepository(),
                authRepository = authRepo,
                siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            )

            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    SearchPane(
                        viewModel = vm,
                        showBack = true,
                        onBack = { backClicked = true },
                        onOpenThread = { openedTid = it.tid },
                        onOpenForum = {},
                        onOpenUserProfile = { _, _ -> },
                        onOpenLogin = {},
                        searchFocusRequestToken = 0L,
                        onConsumeSearchFocusRequest = { false },
                    )
                }
            }
            waitForIdle()

            // TalkBack 语义：EditableText + SetText + 合并占位提示文本
            val editableNode = onNode(editableFieldMatcher and hasSetTextAction()).assertIsDisplayed().fetchSemanticsNode()
            val mergedTexts = editableNode.config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
            assertTrue("空态编辑框应暴露占位提示给 TalkBack，实测=$mergedTexts", "搜索标题、正文或作者" in mergedTexts)
            assertTrue("编辑框应暴露 SetText 无障碍动作", SemanticsActions.SetText in editableNode.config)

            // 返回按钮
            onNodeWithContentDescription("返回").assertIsDisplayed().performClick()
            assertTrue("点击返回按钮应触发 onBack", backClicked)

            // 站内链接识别行 + 清除按钮
            onNodeWithText("搜索标题、正文或作者").performTextInput("https://www.4d4y.com/forum/viewthread.php?tid=3478055")
            waitForIdle()
            onNodeWithText("打开这个链接").assertIsDisplayed().performClick()
            assertEquals("3478055", openedTid)

            onNodeWithContentDescription("清除").assertIsDisplayed().performClick()
            waitForIdle()
            assertEquals("", vm.uiState.value.query)
            onNodeWithText("打开这个链接").assertDoesNotExist()
            onNodeWithText("搜索标题、正文或作者").assertIsDisplayed()

            // 键盘搜索动作提交
            onNode(editableFieldMatcher).performTextInput("机械键盘")
            waitForIdle()
            onNode(editableFieldMatcher).performImeAction()
            waitForIdle()
            assertEquals("机械键盘", submittedQuery)
        }

    private fun getTextLayoutResult(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult]
        assertTrue("节点应提供 GetTextLayoutResult", action.action?.invoke(results) == true && results.isNotEmpty())
        return results.first()
    }

    private fun measureVerticalSpanOfColor(
        bmp: android.graphics.Bitmap,
        targetArgb: Int,
        bgArgb: Int,
    ): IntRange? {
        val xStart = (bmp.width * 0.25f).toInt().coerceAtLeast(0)
        val xEnd = (bmp.width * 0.75f).toInt().coerceAtMost(bmp.width - 1)
        var minY = Int.MAX_VALUE
        var maxY = Int.MIN_VALUE
        for (y in 0 until bmp.height) {
            var hits = 0
            for (x in xStart..xEnd) {
                val px = bmp.getPixel(x, y)
                if (colorDist(px, targetArgb) <= 24 && colorDist(px, bgArgb) > 10) {
                    hits++
                }
            }
            if (hits >= ((xEnd - xStart + 1) * 0.35f).toInt().coerceAtLeast(4)) {
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        return if (minY <= maxY) minY..maxY else null
    }

    private fun countBorderRowMatches(
        bmp: android.graphics.Bitmap,
        y: Int,
        borderArgb: Int,
        fillArgb: Int,
    ): Int {
        val xStart = (bmp.width * 0.25f).toInt().coerceAtLeast(0)
        val xEnd = (bmp.width * 0.75f).toInt().coerceAtMost(bmp.width - 1)
        var count = 0
        for (x in xStart..xEnd) {
            val px = bmp.getPixel(x, y)
            if (colorDist(px, borderArgb) <= 20 && colorDist(px, fillArgb) > 20) {
                count++
            }
        }
        return count
    }

    private fun colorDist(c1: Int, c2: Int): Int =
        abs(AndroidColor.red(c1) - AndroidColor.red(c2)) +
            abs(AndroidColor.green(c1) - AndroidColor.green(c2)) +
            abs(AndroidColor.blue(c1) - AndroidColor.blue(c2))

    private fun emptyMeta() = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiPDA"), "fh", null, PromptCounts())
}
