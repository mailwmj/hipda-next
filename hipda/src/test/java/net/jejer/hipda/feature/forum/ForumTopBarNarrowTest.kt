package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U27 验收 4：论坛顶栏窄宽度布局与 Buy & Sell「分类」自动收纳进「更多」菜单行为测试。
 *
 * 覆盖：
 * - 160dp / 200dp / 240dp × 普通版块（Discovery）/ Buy & Sell × 16sp / 30sp × 有无左侧菜单按钮；
 * - 按钮节点互不重叠、全部在顶栏边界内、均保持 ≥ 48×48dp 触控热区、标题不与按钮重叠；
 * - 放不下时「分类」不在顶栏而在「更多」菜单首项（未筛选显示「分类」绝非「全部」，已筛选显示「分类 · 手机」），
 *   点它后关闭「更多」并打开原分类面板，选「手机」回调 `onSelectTypeId("1")` 并关闭面板，选「全部」回调 `null`；
 * - 宽度足够时「分类」只在顶栏、不出现在「更多」菜单里，且精确校验测量阈值边界。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ForumTopBarNarrowTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun matrix_160_200_240dp_normalAndBuyAndSell_16spAnd30sp_withAndWithoutSidebar_noOverlapOrClipAndCorrectFolding() {
        var widthDp by mutableStateOf(160.dp)
        var source by mutableStateOf<ForumListSource>(ForumListSource.Forum(2))
        var title by mutableStateOf("Discovery")
        var fontStep by mutableStateOf(HiFontSizeStep.STEP_3)
        var hasSidebar by mutableStateOf(false)
        var selectedTypeId by mutableStateOf<String?>(null)

        composeRule.setContent {
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = fontStep,
            ) {
                val scrollState = rememberForumTopBarScrollState(collapsible = false)
                Box(
                    Modifier
                        .width(widthDp)
                        .background(MaterialTheme.colorScheme.surface)
                        .testTag("narrow_topbar_host"),
                ) {
                    ForumTopBar(
                        title = title,
                        source = source,
                        followedForums = listOf(2, 6, 7),
                        sortByPostTime = false,
                        showForumTabs = false,
                        glassState = null,
                        isScrolled = { false },
                        scrollState = scrollState,
                        onSelectSource = {},
                        onNewThreadClick = {},
                        onSelectSortByPostTime = {},
                        onManageForumsClick = {},
                        onOpenSidebar = if (hasSidebar) ({}) else null,
                        selectedTypeId = selectedTypeId,
                        onSelectTypeId = { selectedTypeId = it },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val density = composeRule.density
        val minHitPx = with(density) { 48.dp.toPx() }
        val widths = listOf(160.dp, 200.dp, 240.dp)
        val forums = listOf(
            ForumListSource.Forum(2) to "Discovery",
            ForumListSource.Forum(BUY_AND_SELL_FID) to "Buy & Sell",
        )
        val fontSteps = listOf(HiFontSizeStep.STEP_3, HiFontSizeStep.STEP_10)
        val sidebarOptions = listOf(false, true)

        for (w in widths) {
            for ((src, forumTitle) in forums) {
                val isBs = src == ForumListSource.Forum(BUY_AND_SELL_FID)
                for (step in fontSteps) {
                    for (withSidebar in sidebarOptions) {
                        val caseLabel = "w=${w.value.toInt()}dp, forum=$forumTitle, font=${step.baseSp.toInt()}sp, sidebar=$withSidebar"
                        composeRule.runOnIdle {
                            widthDp = w
                            source = src
                            title = forumTitle
                            fontStep = step
                            hasSidebar = withSidebar
                            selectedTypeId = null
                        }
                        composeRule.waitForIdle()

                        val hostBounds = composeRule.onNodeWithTag("narrow_topbar_host").fetchSemanticsNode().boundsInRoot
                        val expectedFold = isBs && w < requiredWidthForAllActions(withSidebar)

                        // 1. 核对顶栏按钮存在性
                        val expectedButtonDescs = buildList {
                            if (withSidebar) add("展开侧栏")
                            if (isBs && !expectedFold) add("分类")
                            add("发新帖")
                            add("更多")
                        }
                        if (!isBs || expectedFold) {
                            assertEquals(
                                "$caseLabel：分类按钮不应出现在顶栏",
                                0,
                                composeRule.onAllNodesWithContentDescription("分类").fetchSemanticsNodes().size,
                            )
                        }

                        // 2. 所有可见按钮均满足 ≥ 48×48dp、在顶栏边界内、且按左到右互不重叠
                        val buttonBounds = expectedButtonDescs.map { desc ->
                            val node = composeRule.onNodeWithContentDescription(desc).assertIsDisplayed().fetchSemanticsNode()
                            val b = node.boundsInRoot
                            assertTrue("$caseLabel：[$desc] 宽 ${b.width}px 应 ≥ 48dp", b.width >= minHitPx - 1f)
                            assertTrue("$caseLabel：[$desc] 高 ${b.height}px 应 ≥ 48dp", b.height >= minHitPx - 1f)
                            assertTrue(
                                "$caseLabel：[$desc] 不得超出顶栏边界（btn=$b, host=$hostBounds）",
                                b.left >= hostBounds.left - 0.5f &&
                                    b.right <= hostBounds.right + 0.5f &&
                                    b.top >= hostBounds.top - 0.5f &&
                                    b.bottom <= hostBounds.bottom + 0.5f,
                            )
                            desc to b
                        }
                        for (i in 0 until buttonBounds.lastIndex) {
                            val (leftDesc, leftRect) = buttonBounds[i]
                            val (rightDesc, rightRect) = buttonBounds[i + 1]
                            assertTrue(
                                "$caseLabel：[$leftDesc](right=${leftRect.right}) 与 [$rightDesc](left=${rightRect.left}) 不得重叠",
                                leftRect.right <= rightRect.left + 0.5f,
                            )
                        }

                        // 3. 标题留在边界内且不与左侧菜单或右侧首枚动作按钮重叠
                        val titleBounds = composeRule.onNodeWithText(forumTitle, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                        assertTrue(
                            "$caseLabel：标题不得超出顶栏左右边界（title=$titleBounds, host=$hostBounds）",
                            titleBounds.left >= hostBounds.left - 0.5f && titleBounds.right <= hostBounds.right + 0.5f,
                        )
                        if (withSidebar) {
                            val menuRect = buttonBounds.first().second
                            assertTrue(
                                "$caseLabel：标题左缘不得压到左侧菜单按钮",
                                titleBounds.left >= menuRect.right - 0.5f,
                            )
                        }
                        val firstRightBtn = buttonBounds.first { it.first != "展开侧栏" }.second
                        assertTrue(
                            "$caseLabel：标题右缘不得压到右侧首个按钮（titleRight=${titleBounds.right}, btnLeft=${firstRightBtn.left}）",
                            titleBounds.right <= firstRightBtn.left + 0.5f,
                        )
                    }
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun buyAndSell_foldedIntoMoreMenu_labelsOrderingOpenCategoryPanelAndSelectPhone() {
        var widthDp by mutableStateOf(160.dp)
        var hasSidebar by mutableStateOf(false)
        var selectedTypeId by mutableStateOf<String?>(null)
        val receivedTypeIds = mutableListOf<String?>()

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val scrollState = rememberForumTopBarScrollState(collapsible = false)
                Box(Modifier.width(widthDp).background(MaterialTheme.colorScheme.surface)) {
                    ForumTopBar(
                        title = "Buy & Sell",
                        source = ForumListSource.Forum(BUY_AND_SELL_FID),
                        followedForums = listOf(2, 6, 7),
                        sortByPostTime = false,
                        showForumTabs = false,
                        glassState = null,
                        isScrolled = { false },
                        scrollState = scrollState,
                        onSelectSource = {},
                        onNewThreadClick = {},
                        onSelectSortByPostTime = {},
                        onManageForumsClick = {},
                        onOpenSidebar = if (hasSidebar) ({}) else null,
                        selectedTypeId = selectedTypeId,
                        onSelectTypeId = {
                            receivedTypeIds += it
                            selectedTypeId = it
                        },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 160dp 无侧栏菜单：顶栏无「分类」按钮，「更多」未筛选时无 stateDescription，菜单首项为「分类」（不得显示「全部」或「分类 · 全部」）
        composeRule.onNodeWithContentDescription("分类").assertDoesNotExist()
        assertNull(
            "未筛选时「更多」按钮不应设置 stateDescription",
            composeRule.onNodeWithContentDescription("更多").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
        )
        composeRule.onNodeWithContentDescription("更多").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        val filterItemBounds = composeRule.onNodeWithText("分类").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val sortReplyBounds = composeRule.onNodeWithText("按回复排序").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "「分类」必须是「更多」菜单第一项（filterTop=${filterItemBounds.top}, sortTop=${sortReplyBounds.top}）",
            filterItemBounds.top < sortReplyBounds.top,
        )
        assertEquals("未筛选时菜单不得出现「全部」", 0, composeRule.onAllNodesWithText("全部").fetchSemanticsNodes().size)
        assertEquals("未筛选时菜单不得出现「分类 · 全部」", 0, composeRule.onAllNodesWithText("分类 · 全部").fetchSemanticsNodes().size)

        // 2. 点「分类」：先关闭「更多」菜单，再打开与原按钮相同的分类面板（9 项）
        composeRule.onNodeWithText("分类").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("按回复排序").assertDoesNotExist()
        composeRule.onNodeWithText("按发帖排序").assertDoesNotExist()
        listOf("全部", "手机", "掌上电脑", "笔记本电脑", "无线产品", "数码相机、摄像机", "MP3随身听", "各类配件", "其他好玩的").forEach { label ->
            composeRule.onNodeWithText(label).assertIsDisplayed()
        }

        // 3. 点「手机」：触发 onSelectTypeId("1") 并关闭分类面板
        composeRule.onNodeWithText("手机").performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("1"), receivedTypeIds)
        assertEquals("1", selectedTypeId)
        composeRule.onNodeWithText("掌上电脑").assertDoesNotExist()

        // 4. 已筛选「手机」后：「更多」按钮补充 stateDescription="手机"，点开首项显示「分类 · 手机」
        assertEquals(
            "分类折入「更多」且已筛选时，「更多」按钮应通过 stateDescription 透出当前分类名",
            "手机",
            composeRule.onNodeWithContentDescription("更多").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
        )
        composeRule.onNodeWithContentDescription("更多").performClick()
        composeRule.waitForIdle()

        val filteredItemBounds = composeRule.onNodeWithText("分类 · 手机").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val sortReplyBounds2 = composeRule.onNodeWithText("按回复排序").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("已筛选时「分类 · 手机」必须是首项", filteredItemBounds.top < sortReplyBounds2.top)

        // 5. 再点「分类 · 手机」-> 选「全部」恢复 null -> 「更多」里恢复显示「分类」
        composeRule.onNodeWithText("分类 · 手机").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("按回复排序").assertDoesNotExist()
        composeRule.onNodeWithText("全部").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf("1", null), receivedTypeIds)
        assertEquals(null, selectedTypeId)

        // 6. 未知 typeId 也回落为未筛选，绝不显示「分类 · 全部」
        composeRule.runOnIdle { selectedTypeId = "999" }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("更多").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("分类").assertIsDisplayed()
        composeRule.onNodeWithText("分类 · 全部").assertDoesNotExist()
        composeRule.onNodeWithText("按回复排序").performClick()
        composeRule.waitForIdle()

        // 7. 宽度足够（240dp 无侧栏菜单）：「分类」回到顶栏，「更多」不再带 stateDescription 且不再出现「分类」
        composeRule.runOnIdle {
            widthDp = 240.dp
            selectedTypeId = "1"
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("分类").assertIsDisplayed()
        assertNull(
            "宽度足够「分类」留在顶栏时，「更多」按钮不应附带分类 stateDescription",
            composeRule.onNodeWithContentDescription("更多").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
        )
        composeRule.onNodeWithContentDescription("更多").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("按回复排序").assertIsDisplayed()
        composeRule.onNodeWithText("分类").assertDoesNotExist()
        composeRule.onNodeWithText("分类 · 手机").assertDoesNotExist()
        composeRule.onNodeWithText("按回复排序").performClick()
        composeRule.waitForIdle()

        // 8. 含左侧菜单按钮时，240dp 不足以放下 4 个按钮 + 48dp 标题（需 248dp），因此「分类」折叠进「更多」；248dp 则留在顶栏
        composeRule.runOnIdle { hasSidebar = true }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("分类").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("更多").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("分类 · 手机").assertIsDisplayed()
        composeRule.onNodeWithText("按回复排序").performClick()
        composeRule.waitForIdle()

        composeRule.runOnIdle { widthDp = 248.dp }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("分类").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("更多").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("分类 · 手机").assertDoesNotExist()
        composeRule.onNodeWithText("分类").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun exactThresholdBoundary_withAndWithoutSidebar() {
        var widthDp by mutableStateOf(211.dp)
        var hasSidebar by mutableStateOf(false)

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val scrollState = rememberForumTopBarScrollState(collapsible = false)
                Box(Modifier.width(widthDp).background(MaterialTheme.colorScheme.surface)) {
                    ForumTopBar(
                        title = "Buy & Sell",
                        source = ForumListSource.Forum(BUY_AND_SELL_FID),
                        followedForums = listOf(2, 6, 7),
                        sortByPostTime = false,
                        showForumTabs = false,
                        glassState = null,
                        isScrolled = { false },
                        scrollState = scrollState,
                        onSelectSource = {},
                        onNewThreadClick = {},
                        onSelectSortByPostTime = {},
                        onManageForumsClick = {},
                        onOpenSidebar = if (hasSidebar) ({}) else null,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 无侧栏按钮：16 + 4 + 3*48 + 48 = 212dp
        composeRule.onNodeWithContentDescription("分类").assertDoesNotExist()
        composeRule.runOnIdle { widthDp = 212.dp }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("分类").assertIsDisplayed()

        // 有侧栏按钮：4 + 4 + 4*48 + 48 = 248dp
        composeRule.runOnIdle {
            hasSidebar = true
            widthDp = 247.dp
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("分类").assertDoesNotExist()
        composeRule.runOnIdle { widthDp = 248.dp }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("分类").assertIsDisplayed()
    }

    private fun requiredWidthForAllActions(hasSidebar: Boolean): Dp {
        val padding = if (hasSidebar) 8.dp else 20.dp
        val buttons = if (hasSidebar) 4 else 3
        return padding + 48.dp * buttons + 48.dp
    }
}
