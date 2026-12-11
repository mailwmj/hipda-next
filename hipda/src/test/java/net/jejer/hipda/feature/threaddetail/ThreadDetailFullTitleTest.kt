package net.jejer.hipda.feature.threaddetail

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.DetailChromeSpec
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class ThreadDetailFullTitleTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun longTitle_w411_displaysCompletelyWithoutOverflowAndHidesTopBarTitle() {
        assertTrue("长标题应不少于 80 个汉字", LONG_TITLE_88_CHARS.length >= 80)
        val repo = FullTitleTestRepository(title = LONG_TITLE_88_CHARS, totalPages = 2)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3801", title = LONG_TITLE_88_CHARS, fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        val titleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY }
        assertNotNull("第 1 页首条为 1 楼时必须在楼层前插入正文标题项", titleItem)
        assertEquals("正文标题项应位于列表索引 0", 0, titleItem!!.index)

        val titleNodes = composeRule.onAllNodesWithText(LONG_TITLE_88_CHARS).fetchSemanticsNodes()
        assertEquals("顶栏标题隐藏时语义树中只能有一个标题节点", 1, titleNodes.size)
        val bodyTitleNode = titleNodes.single()
        assertTrue("正文标题必须声明 heading 无障碍语义", SemanticsProperties.Heading in bodyTitleNode.config)

        val layouts = mutableListOf<TextLayoutResult>()
        val ok = bodyTitleNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true
        assertTrue("正文标题应提供 TextLayoutResult", ok && layouts.isNotEmpty())
        val layout = layouts.single()
        assertFalse("411dp 下长标题必须完整显示且无省略截断", layout.hasVisualOverflow)
        assertTrue("长标题应折行显示（lineCount >= 2，实际=${layout.lineCount}）", layout.lineCount >= 2)
        assertEquals(FontWeight.SemiBold, layout.layoutInput.style.fontWeight)

        val topBarAlpha = findTopBarTitleAlpha(LONG_TITLE_88_CHARS)
        assertEquals("正文标题完整可见时顶栏标题透明度必须为 0", 0f, topBarAlpha, 0.001f)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun longTitle_w340_step10_scale13_displaysCompletelyWithoutOverflowAndHidesTopBarTitle() {
        val repo = FullTitleTestRepository(title = LONG_TITLE_88_CHARS, totalPages = 2)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState
        var observedFontScale = 0f

        composeRule.setContent {
            observedFontScale = LocalDensity.current.fontScale
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = HiFontSizeStep.STEP_10,
            ) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3802", title = LONG_TITLE_88_CHARS, fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        assertEquals("测试环境 fontScale 必须为 1.3", 1.3f, observedFontScale, 0.01f)
        val titleNodes = composeRule.onAllNodesWithText(LONG_TITLE_88_CHARS).fetchSemanticsNodes()
        assertEquals("大字窄屏顶部状态语义树中只能有一个标题节点", 1, titleNodes.size)

        val layouts = mutableListOf<TextLayoutResult>()
        val ok = titleNodes.single().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true
        assertTrue("正文标题应提供 TextLayoutResult", ok && layouts.isNotEmpty())
        val layout = layouts.single()
        assertEquals("正文标题排版密度 fontScale 应为 1.3", 1.3f, layout.layoutInput.density.fontScale, 0.01f)
        assertEquals("正文标题字号应跟随 30sp 档位", 30.sp, layout.layoutInput.style.fontSize)
        assertEquals(FontWeight.SemiBold, layout.layoutInput.style.fontWeight)
        assertFalse("340dp + 30sp + 1.3x 下长标题必须完整显示、无省略截断", layout.hasVisualOverflow)
        assertTrue("长标题应折行显示（lineCount >= 2，实际=${layout.lineCount}）", layout.lineCount >= 2)

        val topBarAlpha = findTopBarTitleAlpha(LONG_TITLE_88_CHARS)
        assertEquals("大字窄屏顶部状态顶栏标题透明度必须为 0", 0f, topBarAlpha, 0.001f)
    }

    @Test
    fun topBarTitleVisibilityBoundaries_halfCovered_fullyCovered_andJumpToFirstFloor() {
        val repo = FullTitleTestRepository(title = LONG_TITLE_88_CHARS, totalPages = 3)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState
        val hasScrollToTopLabel = SemanticsMatcher("hasScrollToTopOnClickLabel") { node ->
            node.config.getOrNull(SemanticsActions.OnClick)?.label == "回到顶部"
        }

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3803", title = LONG_TITLE_88_CHARS, fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        val initialTitleItem = listState.layoutInfo.visibleItemsInfo.first { it.key == EXPECTED_TITLE_KEY }
        assertTrue("标题项高度应大于 20px 以测试半露边界", initialTitleItem.size > 20)
        assertEquals(0f, findTopBarTitleAlpha(LONG_TITLE_88_CHARS), 0.001f)
        assertEquals(1, composeRule.onAllNodesWithText(LONG_TITLE_88_CHARS).fetchSemanticsNodes().size)

        // ① 滚到标题半露（isScrolledState == true 且 offset + size > 0）：顶栏标题仍透明，点按顶栏标题区回 (0, 0)
        val halfOffset = initialTitleItem.size / 2
        composeRule.runOnIdle { listState.requestScrollToItem(index = 0, scrollOffset = halfOffset) }
        composeRule.waitForIdle()

        val halfTitleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY }
        assertNotNull("标题半露时标题项应在 visibleItemsInfo 中", halfTitleItem)
        assertTrue("标题半露时 offset + size 应 > 0（实际=${halfTitleItem!!.offset + halfTitleItem.size}）", halfTitleItem.offset + halfTitleItem.size > 0)
        assertEquals("标题半露时顶栏标题透明度仍必须为 0", 0f, findTopBarTitleAlpha(LONG_TITLE_88_CHARS), 0.001f)
        assertEquals("标题半露时语义树仍只能有 1 个标题节点", 1, composeRule.onAllNodesWithText(LONG_TITLE_88_CHARS).fetchSemanticsNodes().size)

        composeRule.onNode(hasScrollToTopLabel).performClick()
        composeRule.waitForIdle()
        assertEquals("半露态点按顶栏标题区应滚回 index=0", 0, listState.firstVisibleItemIndex)
        assertEquals("半露态点按顶栏标题区应滚回 offset=0", 0, listState.firstVisibleItemScrollOffset)

        // ② 滚到 index = 1, scrollOffset = 0（标题项仍在 visibleItemsInfo 但 offset + size <= 0）：顶栏标题透明度为 1
        composeRule.runOnIdle { listState.requestScrollToItem(index = 1, scrollOffset = 0) }
        composeRule.waitForIdle()

        val hiddenTitleItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY }
        assertNotNull("index=1, offset=0 时标题项应仍在 beforeContentPadding 的 visibleItemsInfo 中", hiddenTitleItem)
        assertTrue(
            "index=1, offset=0 时标题项 offset + size 应 <= 0（实际=${hiddenTitleItem!!.offset + hiddenTitleItem.size}）",
            hiddenTitleItem.offset + hiddenTitleItem.size <= 0,
        )
        assertEquals("标题完全被顶栏遮住后顶栏标题透明度必须为 1", 1f, findTopBarTitleAlpha(LONG_TITLE_88_CHARS), 0.001f)

        // ③ 从 index = 1（1 楼顶部，标题被遮）点底栏「顶楼」→ 落位 (0, 0)、标题完整可见、顶栏透明度为 0、「顶楼」禁用
        composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("顶楼").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals("点底栏「顶楼」必须落位 index=0 露出完整标题", 0, listState.firstVisibleItemIndex)
        assertEquals("点底栏「顶楼」必须落位 offset=0", 0, listState.firstVisibleItemScrollOffset)
        val restoredTitle = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY }
        assertNotNull("落回顶部后标题项必须可见", restoredTitle)
        assertEquals("标题项顶部应对齐内容区起点", 0, restoredTitle!!.offset)
        assertEquals("落回顶部后顶栏标题透明度必须回到 0", 0f, findTopBarTitleAlpha(LONG_TITLE_88_CHARS), 0.001f)
        assertEquals(1, composeRule.onAllNodesWithText(LONG_TITLE_88_CHARS).fetchSemanticsNodes().size)

        composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("顶楼").assertIsNotEnabled()
    }

    @Test
    fun floorIndicator_shows1AtTopWithTitleVisible_and5WhenFloor5AtTop() {
        val repo = FullTitleTestRepository(title = "楼层指示对齐测试标题", totalPages = 2)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3804", title = "楼层指示对齐测试标题", fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        assertNotNull(listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY })
        composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").assertIsDisplayed()

        // 第 5 楼位于 index = 1（标题项）+ 4 = 5
        composeRule.runOnIdle { listState.requestScrollToItem(index = 5, scrollOffset = 0) }
        composeRule.waitForIdle()
        val floor5Item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "floor:3804_p1_5" }
        assertNotNull("第 5 楼应位于视口顶部", floor5Item)
        assertEquals("第 5 楼顶部偏移应为 0", 0, floor5Item!!.offset)
        composeRule.onNodeWithContentDescription("第 5 楼，点按展开楼层跳转").assertIsDisplayed()
    }

    @Test
    fun upwardPrepend_fromPage3ToPage1_showsTitleWithoutAnchorShift() {
        val title = "从第 3 页向上加载到第 1 页的锚定标题测试"
        val repo = FullTitleTestRepository(
            title = title,
            totalPages = 3,
            savedPosition = ReadingPositionEntity(
                tid = "3805",
                page = 3,
                pid = "3805_p3_1",
                offsetPx = 0,
                filterMode = ReadingFilterMode.NONE,
                updatedAt = 1_000L,
            ),
        )
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3805", title = title, fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        // 第 3 页打开：无标题项，顶栏标题可见
        assertEquals(3, vm.uiState.value.firstLoadedPage)
        assertNull("第 3 页打开不应有正文标题项", listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY })
        assertEquals("无标题项时顶栏标题透明度必须为 1", 1f, findTopBarTitleAlpha(title), 0.001f)
        composeRule.onNodeWithText(title).assertIsDisplayed()

        // 先向上加载第 2 页
        composeRule.runOnIdle { vm.loadPreviousPage() }
        composeRule.waitForIdle()
        assertEquals(2, vm.uiState.value.firstLoadedPage)
        assertNull("加载到第 2 页仍不应有正文标题项", listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY })

        // 挂起第 1 页响应，再滚至第 2 页第 1 楼顶部触发向上加载第 1 页并记录插页前锚点
        val page1Gate = CompletableDeferred<Unit>()
        repo.gateForPage[1] = page1Gate
        composeRule.runOnIdle { listState.requestScrollToItem(index = 0, scrollOffset = 0) }
        composeRule.waitForIdle()
        if (!vm.uiState.value.isPrepending) {
            composeRule.runOnIdle { vm.loadPreviousPage() }
            composeRule.waitForIdle()
        }
        assertTrue(vm.uiState.value.isPrepending)

        val anchorBefore = listState.layoutInfo.visibleItemsInfo.first {
            it.offset + it.size > 0 && (it.key as? String)?.startsWith("floor:") == true
        }
        val anchorKey = anchorBefore.key as String
        val anchorOffsetBefore = anchorBefore.offset
        val anchorFloorText = "第 2 页第 1 楼正文"
        val anchorTopBefore = composeRule.onNodeWithText(anchorFloorText, substring = true)
            .fetchSemanticsNode()
            .boundsInRoot.top

        // 放行第 1 页合入：标题项插入第 0 位，锚点楼层 postId 与屏幕偏移变化 ≤ 1px
        page1Gate.complete(Unit)
        composeRule.waitForIdle()

        assertEquals(1, vm.uiState.value.firstLoadedPage)
        val anchorAfter = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            it.offset + it.size > 0 && (it.key as? String)?.startsWith("floor:") == true
        }
        assertNotNull("向上插页后首可见楼层不应为空", anchorAfter)
        assertEquals("插页前后第一个可见楼层 postId 必须不变", anchorKey, anchorAfter!!.key)
        assertTrue(
            "插页前后锚点列表偏移变化超过 1px（before=$anchorOffsetBefore, after=${anchorAfter.offset}）",
            abs(anchorAfter.offset - anchorOffsetBefore) <= 1,
        )
        val anchorTopAfter = composeRule.onNodeWithText(anchorFloorText, substring = true)
            .fetchSemanticsNode()
            .boundsInRoot.top
        assertTrue(
            "插页前后锚点屏幕纵坐标变化超过 1px（before=$anchorTopBefore, after=$anchorTopAfter）",
            abs(anchorTopAfter - anchorTopBefore) <= 1f,
        )
        assertEquals("停在第 2 页楼层时顶栏标题仍应保持可见", 1f, findTopBarTitleAlpha(title), 0.001f)

        // 滚到最顶确认标题项已出现且顶栏标题隐藏
        composeRule.runOnIdle { listState.requestScrollToItem(index = 0, scrollOffset = 0) }
        composeRule.waitForIdle()
        assertNotNull("滚回第 1 页顶部后应出现正文标题项", listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY })
        assertEquals("滚回顶部露出正文标题后顶栏标题透明度应为 0", 0f, findTopBarTitleAlpha(title), 0.001f)
    }

    @Test
    fun jumpToPage2AndBack_andReminderTargetFloor_andHighlightedFloor1() {
        val title = "跳楼位置栈与提醒定位测试标题"
        val repo = FullTitleTestRepository(title = title, totalPages = 3)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState
        var backDispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3806", title = title, fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        // 1. 从顶部 (0, 0) 跳到第 2 页某楼，再按返回 → 应回到 (0, 0) 露出完整标题
        composeRule.runOnIdle { vm.jumpToFloor("3806_p2_5") }
        composeRule.waitForIdle()
        assertEquals(2, vm.uiState.value.page)
        assertTrue(listState.layoutInfo.visibleItemsInfo.any { it.key == "floor:3806_p2_5" })

        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, vm.uiState.value.page)
        assertEquals("从 1 楼顶部跳转后按返回应回到 (0, 0) 露出完整标题", 0, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
        assertEquals(0f, findTopBarTitleAlpha(title), 0.001f)

        // 2. 滚到第 1 页第 4 楼（index = 4, offset = 32），跳到第 2 页第 6 楼再按返回 → 回到原楼 postId 与偏移
        composeRule.runOnIdle { listState.requestScrollToItem(index = 4, scrollOffset = 32) }
        composeRule.waitForIdle()
        val beforeJumpFloor = listState.layoutInfo.visibleItemsInfo.first {
            it.offset + it.size > 0 && (it.key as? String)?.startsWith("floor:") == true
        }
        assertEquals("floor:3806_p1_4", beforeJumpFloor.key)
        val beforeJumpOffset = beforeJumpFloor.offset

        composeRule.runOnIdle { vm.jumpToFloor("3806_p2_6") }
        composeRule.waitForIdle()
        assertEquals(2, vm.uiState.value.page)
        assertEquals("floor:3806_p2_6", listState.layoutInfo.visibleItemsInfo.first { it.offset + it.size > 0 }.key)

        composeRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, vm.uiState.value.page)
        val afterBackFloor = listState.layoutInfo.visibleItemsInfo.first {
            it.offset + it.size > 0 && (it.key as? String)?.startsWith("floor:") == true
        }
        assertEquals("按返回后首可见楼层 postId 必须还原为跳前楼层", "floor:3806_p1_4", afterBackFloor.key)
        assertTrue(
            "按返回后楼层偏移必须还原（before=$beforeJumpOffset, after=${afterBackFloor.offset}）",
            abs(afterBackFloor.offset - beforeJumpOffset) <= 1,
        )

        // 3. 带高亮跳 1 楼 → 应落 1 楼（index = 1），不落到 (0, 0)
        composeRule.runOnIdle { vm.jumpToFloor("3806_p1_1") }
        composeRule.waitForIdle()
        assertEquals("带高亮的跳 1 楼仍应落在 1 楼本身（index = 1）", 1, listState.firstVisibleItemIndex)
        assertEquals(0, listState.firstVisibleItemScrollOffset)
    }

    @Test
    fun reminderOpeningNonFirstFloorOnPage1_landsOnExactTargetFloor() {
        val title = "提醒定位第 6 楼测试标题"
        val repo = FullTitleTestRepository(title = title, totalPages = 2)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3807", title = title, fid = 2, targetPid = "3807_p1_6", navSeq = 1L),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        val landedFloor = listState.layoutInfo.visibleItemsInfo.first {
            it.offset + it.size > 0 && (it.key as? String)?.startsWith("floor:") == true
        }
        assertEquals("从提醒定位第 6 楼打开必须准确落到 3807_p1_6", "floor:3807_p1_6", landedFloor.key)
        assertEquals("提醒目标楼层应落在顶部偏移 0", 0, landedFloor.offset)
        assertEquals("定位到非 1 楼时顶栏标题应可见", 1f, findTopBarTitleAlpha(title), 0.001f)
    }

    @Test
    fun authorOnlyFilter_showsTitleWhenFirstIsFloor1_andHidesTitleWhenFirstIsNotFloor1() {
        val title = "只看楼主过滤标题显隐测试"
        val repo = FullTitleTestRepository(title = title, totalPages = 2)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                ThreadDetailPane(
                    args = ThreadNavArgs(tid = "3808", title = title, fid = 2),
                    chromeSpec = DetailChromeSpec(showBack = true),
                    onBack = {},
                    onOpenLogin = {},
                    listState = listState,
                    viewModel = vm,
                )
            }
        }
        composeRule.waitForIdle()

        // 1. 只看楼主首条仍是 1 楼：显示正文标题项，顶栏标题隐藏
        repo.authorOnlyStartsAtFloor = 1
        composeRule.runOnIdle { vm.toggleAuthorOnly() }
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.filter is ThreadDetailFilterUi.AuthorOnly)
        assertEquals(1, vm.uiState.value.floors.first().floor.floor)
        assertNotNull("只看楼主首条为 1 楼时必须显示正文标题项", listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY })
        assertEquals("只看楼主首条为 1 楼时顶栏标题透明度应为 0", 0f, findTopBarTitleAlpha(title), 0.001f)

        // 2. 退出后再以首条不是 1 楼的结果开启只看楼主：不显示正文标题项，顶栏照常显示标题
        composeRule.runOnIdle { vm.clearFilter() }
        composeRule.waitForIdle()
        repo.authorOnlyStartsAtFloor = 4
        composeRule.runOnIdle { vm.toggleAuthorOnly() }
        composeRule.waitForIdle()
        assertTrue(vm.uiState.value.filter is ThreadDetailFilterUi.AuthorOnly)
        assertEquals(4, vm.uiState.value.floors.first().floor.floor)
        assertNull("只看楼主首条不是 1 楼时不得显示正文标题项", listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == EXPECTED_TITLE_KEY })
        assertEquals("只看楼主首条不是 1 楼时顶栏标题透明度应为 1", 1f, findTopBarTitleAlpha(title), 0.001f)
        composeRule.onNodeWithText(title).assertIsDisplayed()
    }

    @Test
    fun shortPage1SlightlyOverViewport_noAutoLoadAtTop_andSingleManualSwipeFetchesAtMostOneBatch() {
        val title = "短页防自动续载测试标题：确保打开停在顶部不偷跑第 2 页"
        // 第 1 页 7 楼略超 891dp 单屏高度（canScrollForward == true），且 lastPage == 3（hasNextPage == true），
        // 顶部时最后可见楼层已落入距尾 5 楼内，验证不会因标题项插入而绕过首屏防续载守卫；第 2/3 页按常规 20 楼配置。
        val repo = FullTitleTestRepository(title = title, totalPages = 3, floorsPerPage = 20, page1FloorCount = 7)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        lateinit var listState: LazyListState

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                listState = rememberLazyListState()
                Box(Modifier.fillMaxSize()) {
                    ThreadDetailPane(
                        args = ThreadNavArgs(tid = "3809", title = title, fid = 2),
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = {},
                        onOpenLogin = {},
                        listState = listState,
                        viewModel = vm,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()

        assertTrue("前提：第 1 页应略超一屏（canScrollForward == true）", listState.canScrollForward)
        assertTrue("前提：应存在下一页（hasNextPage == true）", vm.uiState.value.hasNextPage)
        val lastVisibleFloorAtTop = listState.layoutInfo.visibleItemsInfo
            .lastOrNull { (it.key as? String)?.startsWith("floor:") == true }
            ?.let { it.index - 1 } ?: -1
        assertTrue(
            "前提：顶部时最后可见楼层($lastVisibleFloorAtTop)应已进入距尾 5 楼阈值内，真正检验首屏防续载守卫",
            lastVisibleFloorAtTop >= vm.uiState.value.floors.size - 1 - 5,
        )
        assertEquals("打开停在顶部期间页面请求总数必须严格为 1", listOf(1), repo.requestedPages.toList())

        // 手动滑近末尾（模拟真实异步网络在途期间完成整次滑动手势）：单次动作最多补发 1 批第 2 页请求
        val page2Gate = CompletableDeferred<Unit>()
        repo.gateForPage[2] = page2Gate
        composeRule.onNode(
            SemanticsMatcher("hasVerticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config },
        ).performTouchInput { swipeUp(startY = bottom * 0.72f, endY = bottom * 0.48f, durationMillis = 350L) }
        composeRule.waitForIdle()
        assertEquals("在途期间单次滑动只能发出 1 批第 2 页请求", listOf(1, 2), repo.requestedPages.toList())

        page2Gate.complete(Unit)
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()

        assertEquals("第 2 页落地静止后不得继续自动请求第 3 页", listOf(1, 2), repo.requestedPages.toList())
    }

    // region Helpers

    private fun findTopBarTitleAlpha(expectedTitle: String): Float {
        val rootLayout = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode().layoutInfo
        val topBarBottomPx = with(composeRule.density) { ThreadDetailTopBarHeight.toPx() } + 8f
        val matches = mutableListOf<Float>()

        fun walk(node: LayoutInfo) {
            val mods = node.getModifierInfo()
            // 跳过 LazyColumn 正文滚动列表子树，避免滚动后进入 beforeContentPadding 的正文标题项被误匹配为顶栏标题
            if (mods.any { it.modifier.javaClass.name.contains("LazyLayout", ignoreCase = true) }) return
            val hasTextWithTitle = mods.any { info ->
                val name = info.modifier.javaClass.name
                if (!name.contains("TextStringSimple") && !name.contains("TextAnnotatedString")) return@any false
                val text = readFieldOrGetter(info.modifier, "getText", "text")?.toString()
                text == expectedTitle
            }
            if (hasTextWithTitle) {
                val bounds = node.coordinates.takeIf { it.isAttached }?.let { coords ->
                    val topLeft = coords.localToRoot(androidx.compose.ui.geometry.Offset.Zero)
                    topLeft.y + coords.size.height
                }
                if (bounds != null && bounds <= topBarBottomPx) {
                    val scope = newGraphicsLayerScope(composeRule.density)
                    mods.forEach { modInfo ->
                        val mod = modInfo.modifier
                        if (mod.javaClass.name.contains("GraphicsLayer", ignoreCase = true)) {
                            @Suppress("UNCHECKED_CAST")
                            val block = (readFieldOrGetter(mod, "getLayerBlock", "layerBlock")
                                ?: readFieldOrGetter(mod, "getBlock", "block")) as? (GraphicsLayerScope.() -> Unit)
                            if (block != null) {
                                scope.block()
                            } else {
                                (readFieldOrGetter(mod, "getAlpha", "alpha") as? Float)?.let { scope.alpha = it }
                            }
                        }
                    }
                    matches += scope.alpha
                }
            }
            inspectChildren(node).forEach(::walk)
        }

        walk(rootLayout)
        assertEquals("顶栏内应恰好找到 1 个标题文本节点（title=$expectedTitle, matches=$matches）", 1, matches.size)
        return matches.single()
    }

    private fun inspectChildren(node: LayoutInfo): List<LayoutInfo> {
        val getter = node.javaClass.methods.firstOrNull {
            (it.name == "getChildren" || it.name.startsWith("getChildren$")) && it.parameterCount == 0
        }
        return (getter?.invoke(node) as? List<*>).orEmpty().filterIsInstance<LayoutInfo>()
    }

    private fun readFieldOrGetter(target: Any, getterName: String, fieldName: String): Any? {
        val getter = target.javaClass.methods.firstOrNull { it.name == getterName && it.parameterCount == 0 }
        if (getter != null) {
            getter.isAccessible = true
            return getter.invoke(target)
        }
        var cls: Class<*>? = target.javaClass
        while (cls != null) {
            val field = cls.declaredFields.firstOrNull { it.name == fieldName }
            if (field != null) {
                field.isAccessible = true
                return field.get(target)
            }
            cls = cls.superclass
        }
        return null
    }

    private fun newGraphicsLayerScope(density: Density): GraphicsLayerScope {
        val cls = Class.forName("androidx.compose.ui.graphics.ReusableGraphicsLayerScope")
        val ctor = cls.getDeclaredConstructor().apply { isAccessible = true }
        val instance = ctor.newInstance()
        val densityField = cls.declaredFields.firstOrNull { it.name.contains("Density", ignoreCase = true) }
        if (densityField != null) {
            densityField.isAccessible = true
            densityField.set(instance, density)
        }
        return instance as GraphicsLayerScope
    }

    private class FullTitleTestRepository(
        private val title: String,
        private val totalPages: Int,
        private val floorsPerPage: Int = 20,
        private val page1FloorCount: Int = floorsPerPage,
        private val savedPosition: ReadingPositionEntity? = null,
    ) : ThreadDetailRepository {
        val requestedPages = CopyOnWriteArrayList<Int>()
        val gateForPage = mutableMapOf<Int, CompletableDeferred<Unit>>()
        var authorOnlyStartsAtFloor: Int = 1

        override suspend fun loadPage(
            tid: String,
            page: Int,
            filter: ThreadDetailFilter,
            recordHistory: Boolean,
            forumName: String?,
            priority: AccessPriority,
        ): ThreadDetailLoadResult {
            val resolvedPage = page.coerceIn(1, totalPages)
            requestedPages += resolvedPage
            gateForPage[resolvedPage]?.await()
            val floors = when (filter) {
                is ThreadDetailFilter.AuthorOnly -> {
                    listOf(authorOnlyStartsAtFloor, authorOnlyStartsAtFloor + 3).map { floorNum ->
                        buildFloor(tid = tid, page = resolvedPage, idxInPage = floorNum, floorNum = floorNum, uid = "1001", author = "楼主")
                    }
                }
                else -> {
                    val count = if (resolvedPage == 1) page1FloorCount else floorsPerPage
                    val baseFloor = if (resolvedPage == 1) 0 else page1FloorCount + (resolvedPage - 2) * floorsPerPage
                    (1..count).map { idx ->
                        val floorNum = baseFloor + idx
                        buildFloor(
                            tid = tid,
                            page = resolvedPage,
                            idxInPage = idx,
                            floorNum = floorNum,
                            uid = if (floorNum == 1) "1001" else "${1000 + idx}",
                            author = if (floorNum == 1) "楼主" else "坛友$floorNum",
                        )
                    }
                }
            }
            return ThreadDetailLoadResult.Success(
                page = ThreadDetailPage(
                    tid = tid,
                    fid = 2,
                    title = title,
                    page = resolvedPage,
                    lastPage = if (filter is ThreadDetailFilter.All) totalPages else 1,
                    floors = floors,
                    postsPerPageEstimate = floorsPerPage,
                    meta = DiscuzPageMeta(
                        session = DiscuzSessionInfo(true, "1001", "楼主"),
                        formhash = "fh3838",
                        errorMessage = null,
                        promptCounts = PromptCounts(),
                    ),
                    hasPostList = true,
                ),
                filter = filter,
                threadAuthorId = "1001",
            )
        }

        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid, totalPages, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun loadByPostId(
            pid: String,
            tid: String?,
            recordHistory: Boolean,
            forumName: String?,
            priority: AccessPriority,
        ): ThreadDetailLoadResult {
            val resolvedTid = tid ?: pid.substringBefore("_p")
            val targetPage = Regex("_p(\\d+)_").find(pid)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val base = loadPage(resolvedTid, targetPage, ThreadDetailFilter.All, recordHistory, forumName, priority)
            return if (base is ThreadDetailLoadResult.Success) base.copy(targetPostId = pid) else base
        }

        override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? =
            savedPosition?.takeIf { it.tid == tid }

        override suspend fun saveReadingPosition(
            tid: String,
            page: Int,
            pid: String,
            offsetPx: Int,
            filterMode: ReadingFilterMode,
            filterUid: String?,
            filterUserName: String?,
        ) = Unit

        override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
            floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) } }

        override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)

        override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<ThreadDetailFloorItem> =
            floors.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) }

        override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<PostFloor> = floors

        override suspend fun submitPollVote(
            fid: Int,
            tid: String,
            formhash: String,
            optionIds: List<String>,
            maxChoices: Int?,
            priority: AccessPriority,
        ): PollVoteResult = throw UnsupportedOperationException()

        private fun buildFloor(
            tid: String,
            page: Int,
            idxInPage: Int,
            floorNum: Int,
            uid: String,
            author: String,
        ): PostFloor = PostFloor(
            postId = "${tid}_p${page}_$idxInPage",
            floor = floorNum,
            page = page,
            uid = uid,
            author = author,
            avatarUrl = null,
            timePost = "2026-12-11 10:${(floorNum % 60).toString().padStart(2, '0')}",
            isWarned = false,
            postStatus = null,
            signature = null,
            poll = null,
            blocks = listOf(
                ContentBlock.Text(
                    listOf(
                        InlineSpan.Plain(
                            "第 $page 页第 $idxInPage 楼正文内容（共第 $floorNum 楼）：用于验证帖子详情正文顶部完整标题显示、顶栏淡入淡出、楼层锚定与短页防自动续载。",
                        ),
                    ),
                ),
            ),
        )
    }

    companion object {
        private const val EXPECTED_TITLE_KEY = "thread_title_header"
        private const val LONG_TITLE_88_CHARS =
            "关于在移动端与折叠屏阅读器里完整展示超长帖子主题标题的实测记录与排版细节讨论：从常规单栏屏幕到极窄小窗与超大适老化阅读字号场景下的折行对齐、顶栏淡入淡出衔接及连续翻页楼层锚定体验总结报告"

        private fun createIdleGateway() = SiteAccessGateway(
            client = OkHttpClient(),
            detector = ChallengeDetector(),
            solver = ChallengeSolver { SolveResult.Cancelled },
        )
    }
}
