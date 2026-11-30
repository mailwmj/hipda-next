package net.jejer.hipda.ui.shell

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U20 底部导航胶囊尺寸缩小专项验收测试（覆盖规格 1–4 与验收 1–5）：
 * - `411×891` 标准胶囊（`BottomPill`）：高 56dp、选中块 48dp、图标 22dp、文字 11sp / 行高 14sp；
 * - `891×411` 紧凑胶囊（`CompactPill`）：高 48dp、图标 24dp、文字 `labelMedium`（12sp / 16sp）保持不变；
 * - `411×891` 与 `340×800` 最窄窗口每项触控区 ≥ 48×48dp；
 * - `step5` + `fontScale=1.3` 大字号下 4 个标签全文可见、无省略号、无裁切且胶囊高 ≥ 56dp；
 * - 「消息」未读角标（1 位数与 `99+`）贴在图标右上角、完整可见、不被胶囊裁切；
 * - 列表滚到底最后一项完整位于 56dp 胶囊上方。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class HiNavigationPillSizeTest {

    private val destinationLabels = mapOf(
        ShellDestination.Forum to "论坛",
        ShellDestination.Messages to "消息",
        ShellDestination.Search to "搜索",
        ShellDestination.Mine to "我的",
    )

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun bottomPill_w411_h891_height56dp_indicator48dp_icon22dp_label11sp() = withAnimatorDurationScale(0f) {
        var labelMediumStyle: TextStyle? = null
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                labelMediumStyle = MaterialTheme.typography.labelMedium
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                ) { _, _ ->
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        waitForIdle()

        assertEquals("HiNavigationPillMinHeight 应为 56dp", 56.dp, HiNavigationPillMinHeight)
        val pillBounds = onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val indicatorBounds = onNodeWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val pillHeightDp = with(density) { pillBounds.height.toDp().value }
        val indicatorHeightDp = with(density) { indicatorBounds.height.toDp().value }
        assertEquals("411×891 下 BottomPill 高度应为 56dp（误差 ≤ 0.5dp）", 56f, pillHeightDp, 0.5f)
        assertEquals("411×891 下 BottomPill 选中块高度应为 48dp（误差 ≤ 0.5dp）", 48f, indicatorHeightDp, 0.5f)

        val baseLabelStyle = requireNotNull(labelMediumStyle)
        ShellDestination.entries.forEach { dest ->
            val iconBounds = navItemIconBounds(dest)
            val iconWidthDp = with(density) { iconBounds.width.toDp().value }
            val iconHeightDp = with(density) { iconBounds.height.toDp().value }
            assertEquals("BottomPill ${dest.name} 图标宽应为 22dp", 22f, iconWidthDp, 0.5f)
            assertEquals("BottomPill ${dest.name} 图标高应为 22dp", 22f, iconHeightDp, 0.5f)

            val label = destinationLabels.getValue(dest)
            val textLayout = labelTextLayoutResult(label)
            assertEquals("BottomPill ${dest.name} 标签字号应为 11sp", 11.sp, textLayout.layoutInput.style.fontSize)
            assertEquals("BottomPill ${dest.name} 标签行高应为 14sp", 14.sp, textLayout.layoutInput.style.lineHeight)
            assertEquals(
                "BottomPill ${dest.name} 标签字重应继承 labelMedium",
                baseLabelStyle.fontWeight,
                textLayout.layoutInput.style.fontWeight,
            )
            assertEquals("BottomPill ${dest.name} 标签应单行完整显示", 1, textLayout.lineCount)
            assertFalse("BottomPill ${dest.name} 标签不得省略成「…」", textLayout.isLineEllipsized(0))
            assertEquals(
                "BottomPill ${dest.name} 标签应全文可见",
                label.length,
                textLayout.getLineEnd(0, visibleEnd = true),
            )
            assertTrue(
                "BottomPill ${dest.name} 标签行宽不得超出控件宽",
                textLayout.getLineRight(0) - textLayout.getLineLeft(0) <= textLayout.size.width + 0.5f,
            )
            assertFalse("BottomPill ${dest.name} 标签不得纵向溢出", textLayout.didOverflowHeight)
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun compactPill_w891_h411_keeps48dpHeight_24dpIcon_andLabelMedium() = withAnimatorDurationScale(0f) {
        var labelMediumStyle: TextStyle? = null
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                labelMediumStyle = MaterialTheme.typography.labelMedium
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                ) { _, _ ->
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        waitForIdle()

        assertEquals("HiNavigationPillCompactMinHeight 应保持 48dp", 48.dp, HiNavigationPillCompactMinHeight)
        val pillBounds = onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val indicatorBounds = onNodeWithTag(HiShellTestTags.SelectionIndicator, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val pillHeightDp = with(density) { pillBounds.height.toDp().value }
        val indicatorHeightDp = with(density) { indicatorBounds.height.toDp().value }
        assertEquals("891×411 下 CompactPill 高度应保持 48dp", 48f, pillHeightDp, 0.5f)
        assertEquals("891×411 下 CompactPill 选中块高度应保持 40dp", 40f, indicatorHeightDp, 0.5f)

        ShellDestination.entries.forEach { dest ->
            val iconBounds = navItemIconBounds(dest)
            val iconWidthDp = with(density) { iconBounds.width.toDp().value }
            val iconHeightDp = with(density) { iconBounds.height.toDp().value }
            assertEquals("CompactPill ${dest.name} 图标宽应保持 24dp", 24f, iconWidthDp, 0.5f)
            assertEquals("CompactPill ${dest.name} 图标高应保持 24dp", 24f, iconHeightDp, 0.5f)
        }

        val baseLabelStyle = requireNotNull(labelMediumStyle)
        val selectedLabelLayout = labelTextLayoutResult("论坛")
        assertEquals(
            "CompactPill 选中项字号应保持 labelMedium（12sp）",
            baseLabelStyle.fontSize,
            selectedLabelLayout.layoutInput.style.fontSize,
        )
        assertEquals(
            "CompactPill 选中项行高应保持 labelMedium（16sp）",
            baseLabelStyle.lineHeight,
            selectedLabelLayout.layoutInput.style.lineHeight,
        )
        assertEquals(
            "CompactPill 选中项字重应保持 labelMedium",
            baseLabelStyle.fontWeight,
            selectedLabelLayout.layoutInput.style.fontWeight,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun touchTargets_w411_h891_allFourItemsAtLeast48x48dp() = assertBottomPillTouchTargets()

    @Test
    @Config(qualifiers = "w340dp-h800dp-xhdpi")
    fun touchTargets_w340_h800_allFourItemsAtLeast48x48dp() = assertBottomPillTouchTargets()

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.3f)
    fun largeFont_step5_font130_w411_allFourLabelsUnclippedNoEllipsis_andPillAtLeast56dp() =
        assertLargeFontBottomPillUnclipped(HiFontSizeStep.STEP_5)

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.3f)
    fun largeFont_step10_font130_w411_allFourLabelsUnclippedNoEllipsis_andPillAtLeast56dp() =
        assertLargeFontBottomPillUnclipped(HiFontSizeStep.STEP_10)

    private fun assertLargeFontBottomPillUnclipped(fontSizeStep: HiFontSizeStep) =
        withAnimatorDurationScale(0f) {
            var observedOuterFontScale = 0f
            setContent {
                observedOuterFontScale = LocalDensity.current.fontScale
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    seed = HiColorPresets.Brand.toSeed(),
                    fontSizeStep = fontSizeStep,
                ) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                    ) { _, _ ->
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
            waitForIdle()

            assertEquals("系统字号缩放应注入为 1.3", 1.3f, observedOuterFontScale, 0.01f)
            val pillBounds = onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val pillHeightDp = with(density) { pillBounds.height.toDp() }
            assertTrue("最大字号档($fontSizeStep)下胶囊高度应 ≥ 56dp，实际 $pillHeightDp", pillHeightDp >= 56.dp)

            ShellDestination.entries.forEach { dest ->
                val label = destinationLabels.getValue(dest)
                val itemBounds = onNodeWithTag(HiShellTestTags.navItem(dest)).fetchSemanticsNode().boundsInRoot
                val itemWidthDp = with(density) { itemBounds.width.toDp() }
                val itemHeightDp = with(density) { itemBounds.height.toDp() }
                assertTrue("大字号下 ${dest.name} 触控宽应 ≥ 48dp，实际 $itemWidthDp", itemWidthDp >= 48.dp)
                assertTrue("大字号下 ${dest.name} 触控高应 ≥ 48dp，实际 $itemHeightDp", itemHeightDp >= 48.dp)

                val textNode = onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                val textBounds = textNode.boundsInRoot
                val layout = textLayoutResult(textNode)
                val renderedLineWidth = layout.getLineRight(0) - layout.getLineLeft(0)
                val renderedLineHeight = layout.getLineBottom(0) - layout.getLineTop(0)
                assertEquals("大字号下 $label 应单行显示", 1, layout.lineCount)
                assertFalse("大字号下 $label 不得省略成「…」", layout.isLineEllipsized(0))
                assertEquals("大字号下 $label 应全文显示无截断", label.length, layout.getLineEnd(0, visibleEnd = true))
                assertTrue(
                    "大字号下 $label 行宽 ($renderedLineWidth) 不得超出控件宽 (${layout.size.width})",
                    renderedLineWidth <= layout.size.width + 0.5f,
                )
                assertFalse(
                    "大字号下 $label 不得纵向溢出 (size=${layout.size}, mpH=${layout.multiParagraph.height}, lineH=$renderedLineHeight)",
                    layout.didOverflowHeight,
                )
                assertTrue(
                    "大字号下 $label 实际绘制区高度 (${textBounds.height}) 应容纳整行 ($renderedLineHeight)",
                    textBounds.height >= renderedLineHeight - 0.5f,
                )
                assertTrue(
                    "大字号下 $label 应完整位于导航项内：text=$textBounds, item=$itemBounds",
                    textBounds.left >= itemBounds.left - 0.5f &&
                        textBounds.right <= itemBounds.right + 0.5f &&
                        textBounds.top >= itemBounds.top - 0.5f &&
                        textBounds.bottom <= itemBounds.bottom + 0.5f,
                )
                assertTrue(
                    "大字号下 $label 应完整位于胶囊内：text=$textBounds, pill=$pillBounds",
                    textBounds.left >= pillBounds.left - 0.5f &&
                        textBounds.right <= pillBounds.right + 0.5f &&
                        textBounds.top >= pillBounds.top - 0.5f &&
                        textBounds.bottom <= pillBounds.bottom + 0.5f,
                )
                val iconBounds = navItemIconBounds(dest)
                assertTrue(
                    "大字号下 ${dest.name} 图标与文字不得重叠：iconBottom=${iconBounds.bottom}, textTop=${textBounds.top}",
                    iconBounds.bottom <= textBounds.top + 0.5f,
                )
            }
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun unreadBadge_singleDigitAnd99Plus_fullyVisibleAndUnclippedAtIconTopEnd() = withAnimatorDurationScale(0f) {
        var unreadCount by mutableIntStateOf(7)
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    messagesUnreadCount = unreadCount,
                ) { _, _ ->
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        waitForIdle()

        assertUnreadBadgeUnclipped(expectedText = "7", expectedDesc = "消息，7 条未读")

        unreadCount = 128
        waitForIdle()
        assertUnreadBadgeUnclipped(expectedText = "99+", expectedDesc = "消息，128 条未读")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.3f)
    fun unreadBadge_largeFontStep5_99Plus_fullyVisibleAndUnclipped() =
        assertLargeFontUnreadBadgeUnclipped(HiFontSizeStep.STEP_5)

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.3f)
    fun unreadBadge_largeFontStep10_99Plus_fullyVisibleAndUnclipped() =
        assertLargeFontUnreadBadgeUnclipped(HiFontSizeStep.STEP_10)

    private fun assertLargeFontUnreadBadgeUnclipped(fontSizeStep: HiFontSizeStep) = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = fontSizeStep,
            ) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    messagesUnreadCount = 128,
                ) { _, _ ->
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        waitForIdle()

        assertUnreadBadgeUnclipped(expectedText = "99+", expectedDesc = "消息，128 条未读")
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun contentClearance_w411_h891_lastItemVisibleAbove56dpPill() = withAnimatorDurationScale(0f) {
        var listState: LazyListState? = null
        var scope: CoroutineScope? = null
        var observedBottomPaddingDp = 0f
        setContent {
            scope = rememberCoroutineScope()
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                ) { _, contentPadding ->
                    observedBottomPaddingDp = contentPadding.calculateBottomPadding().value
                    val state = rememberLazyListState()
                    listState = state
                    LazyColumn(
                        state = state,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = contentPadding,
                    ) {
                        items(60) { idx ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(72.dp)
                                    .testTag("clearance_item_$idx"),
                            ) {
                                Text("条目 #$idx")
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()

        assertEquals(
            "无系统栏 inset 时内容底部避让应为 56dp + 8dp = 64dp",
            64f,
            observedBottomPaddingDp,
            0.5f,
        )

        requireNotNull(scope).launch {
            requireNotNull(listState).scrollToItem(59)
        }
        waitForIdle()

        val pillBounds = onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val lastBounds = onNodeWithTag("clearance_item_59").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "滚到底后最后一项底边 (${lastBounds.bottom}) 应 <= 56dp 胶囊顶边 (${pillBounds.top})",
            lastBounds.bottom <= pillBounds.top + 1f,
        )
    }

    private fun assertBottomPillTouchTargets() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                ) { _, _ ->
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        waitForIdle()

        val pillBounds = onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val boundsList = ShellDestination.entries.map { dest ->
            dest to onNodeWithTag(HiShellTestTags.navItem(dest)).fetchSemanticsNode().boundsInRoot
        }
        boundsList.forEach { (dest, bounds) ->
            val widthDp = with(density) { bounds.width.toDp() }
            val heightDp = with(density) { bounds.height.toDp() }
            assertTrue("${dest.name} 触控宽应 ≥ 48dp，实际 $widthDp", widthDp >= 48.dp)
            assertTrue("${dest.name} 触控高应 ≥ 48dp，实际 $heightDp", heightDp >= 48.dp)
            assertTrue(
                "${dest.name} 应完整位于胶囊内：item=$bounds, pill=$pillBounds",
                bounds.left >= pillBounds.left - 0.5f &&
                    bounds.right <= pillBounds.right + 0.5f &&
                    bounds.top >= pillBounds.top - 0.5f &&
                    bounds.bottom <= pillBounds.bottom + 0.5f,
            )
        }
        for (i in 0 until boundsList.lastIndex) {
            val (aDest, a) = boundsList[i]
            val (bDest, b) = boundsList[i + 1]
            assertTrue("${aDest.name}/${bDest.name} 不得横向重叠", a.right <= b.left + 0.5f)
        }
    }

    private fun ComposeUiTest.assertUnreadBadgeUnclipped(
        expectedText: String,
        expectedDesc: String,
    ) {
        val pillBounds = onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val messagesNode = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).fetchSemanticsNode()
        val itemBounds = messagesNode.boundsInRoot
        val iconBounds = navItemIconBounds(ShellDestination.Messages)

        val badgeTextNode = onAllNodesWithText(expectedText, useUnmergedTree = true).onFirst()
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val badgeTextBounds = badgeTextNode.boundsInRoot
        val badgeContainerBounds = messagesNode.layoutInfo.descendants()
            .firstNotNullOf { node ->
                node.getModifierInfo()
                    .firstOrNull { it.modifier.javaClass.simpleName.contains("BackgroundElement") }
                    ?.coordinates
            }
            .let { coords ->
                Rect(
                    coords.localToRoot(Offset.Zero),
                    coords.localToRoot(Offset(coords.size.width.toFloat(), coords.size.height.toFloat())),
                )
            }

        val badgeWidthDp = with(density) { badgeContainerBounds.width.toDp() }
        val badgeHeightDp = with(density) { badgeContainerBounds.height.toDp() }
        assertTrue("角标「$expectedText」宽应 ≥ 16dp，实际 $badgeWidthDp", badgeWidthDp >= 15.5.dp)
        assertTrue("角标「$expectedText」高应 ≥ 16dp，实际 $badgeHeightDp", badgeHeightDp >= 15.5.dp)

        assertTrue(
            "角标「$expectedText」容器不得被胶囊裁切：badge=$badgeContainerBounds, pill=$pillBounds",
            badgeContainerBounds.left >= pillBounds.left - 0.5f &&
                badgeContainerBounds.right <= pillBounds.right + 0.5f &&
                badgeContainerBounds.top >= pillBounds.top - 0.5f &&
                badgeContainerBounds.bottom <= pillBounds.bottom + 0.5f,
        )
        assertTrue(
            "角标「$expectedText」容器不得被导航项裁切：badge=$badgeContainerBounds, item=$itemBounds",
            badgeContainerBounds.left >= itemBounds.left - 0.5f &&
                badgeContainerBounds.right <= itemBounds.right + 0.5f &&
                badgeContainerBounds.top >= itemBounds.top - 0.5f &&
                badgeContainerBounds.bottom <= itemBounds.bottom + 0.5f,
        )
        assertTrue(
            "角标「$expectedText」文字应完整位于角标容器内：text=$badgeTextBounds, badge=$badgeContainerBounds",
            badgeTextBounds.left >= badgeContainerBounds.left - 0.5f &&
                badgeTextBounds.right <= badgeContainerBounds.right + 0.5f &&
                badgeTextBounds.top >= badgeContainerBounds.top - 0.5f &&
                badgeTextBounds.bottom <= badgeContainerBounds.bottom + 0.5f,
        )
        assertTrue(
            "角标「$expectedText」应贴在图标右上角：badge=$badgeContainerBounds, icon=$iconBounds",
            badgeContainerBounds.center.x > iconBounds.center.x &&
                badgeContainerBounds.top <= iconBounds.top + 0.5f &&
                badgeContainerBounds.right >= iconBounds.right - 0.5f,
        )

        val desc = messagesNode.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertTrue("消息项无障碍描述应包含「$expectedDesc」，实际 $desc", expectedDesc in desc)
    }

    private fun ComposeUiTest.navItemIconBounds(destination: ShellDestination): Rect {
        val navNode = onNodeWithTag(HiShellTestTags.navItem(destination)).fetchSemanticsNode()
        val iconNode = navNode.layoutInfo.descendants().first { it.hasModifier("PainterElement") }
        return iconNode.unclippedBounds()
    }

    private fun ComposeUiTest.labelTextLayoutResult(label: String): TextLayoutResult =
        textLayoutResult(onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode())

    private fun textLayoutResult(node: androidx.compose.ui.semantics.SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.first()
    }

    private fun LayoutInfo.children(): List<LayoutInfo> {
        val getter = javaClass.methods.first {
            it.name.startsWith("getChildren") && it.parameterCount == 0
        }
        return (getter.invoke(this) as List<*>).filterIsInstance<LayoutInfo>()
    }

    private fun LayoutInfo.descendants(): Sequence<LayoutInfo> =
        sequenceOf(this) + children().asSequence().flatMap { it.descendants() }

    private fun LayoutInfo.hasModifier(name: String): Boolean =
        getModifierInfo().any { it.modifier.javaClass.simpleName.contains(name) }

    private fun LayoutInfo.unclippedBounds(): Rect {
        val coords = coordinates
        return Rect(
            coords.localToRoot(Offset.Zero),
            coords.localToRoot(Offset(coords.size.width.toFloat(), coords.size.height.toFloat())),
        )
    }
}
