package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import java.time.LocalDate
import kotlin.math.abs
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 验收 1 & 2（帖子行头像垂直居中）：
 * - 非紧凑行（≥ 300dp）1 行与 2 行标题下，40dp 头像中心 y 与右侧文字列中心 y 差 ≤ 1dp；
 * - 1 行 / 2 行标题在非紧凑（411dp）与紧凑（274dp）下的专项 Roborazzi 截图。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ThreadListRowU8Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val refDate = LocalDate.of(2026, 11, 29)

    private val oneLineItem = ThreadListItem(
        summary = ThreadSummary(
            tid = "u8_1",
            title = "单行短标题头像居中校验",
            titleColor = null,
            typeName = "数码",
            isSticky = false,
            isNew = false,
            isPoll = false,
            author = "alpha_user",
            authorId = "1",
            avatarUrl = null,
            timeCreate = "2026-11-29 09:30",
            timeUpdate = "2026-11-29 09:30",
            lastPostAuthor = "alpha_user",
            replyCountText = "18",
            viewCountText = "420",
            withPic = false,
            maxPage = 1,
        ),
        isVisited = false,
    )

    private val twoLineItem = ThreadListItem(
        summary = ThreadSummary(
            tid = "u8_2",
            title = "双行较长帖子标题：验证左侧 40dp 头像相对右侧两行标题与元信息整块严格垂直居中对齐",
            titleColor = null,
            typeName = "讨论",
            isSticky = false,
            isNew = false,
            isPoll = false,
            author = "beta_reader",
            authorId = "2",
            avatarUrl = null,
            timeCreate = "2026-11-28 21:15",
            timeUpdate = "2026-11-28 21:15",
            lastPostAuthor = "beta_reader",
            replyCountText = "64",
            viewCountText = "2180",
            withPic = false,
            maxPage = 3,
        ),
        isVisited = false,
    )

    private val selectedTwoLineItem = ThreadListItem(
        summary = twoLineItem.summary.copy(
            tid = "u8_3",
            title = "选中态双行帖子标题：保持内缩圆角选中底与 40dp 头像垂直居中效果不变",
            author = "gamma_fold",
            timeUpdate = "2026-11-26 18:00",
            replyCountText = "31",
            viewCountText = "940",
        ),
        isVisited = true,
    )

    @Test
    @Config(qualifiers = "w411dp-h600dp-xhdpi")
    fun u8_nonCompactRow_avatarCenterAlignsWithTextColumnWithin1dp_forOneAndTwoLineTitles() {
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        try {
            composeRule.setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                            Box(Modifier.width(380.dp).testTag("row_host_380_1")) {
                                ThreadListRow(oneLineItem, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                            }
                            Box(Modifier.width(380.dp).testTag("row_host_380_2")) {
                                ThreadListRow(twoLineItem, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                            }
                            Box(Modifier.width(274.dp).testTag("row_host_274_1")) {
                                ThreadListRow(
                                    oneLineItem.copy(summary = oneLineItem.summary.copy(tid = "u8_1c", title = "紧凑单行标题对齐校验", author = "charlie_c")),
                                    selected = false,
                                    compactLayout = true,
                                    onClick = {},
                                    referenceDate = refDate,
                                )
                            }
                            Box(Modifier.width(274.dp).testTag("row_host_274_2")) {
                                ThreadListRow(
                                    twoLineItem.copy(summary = twoLineItem.summary.copy(tid = "u8_2c", title = "紧凑双行较长帖子标题：验证所有宽度均在元信息行首放 18dp 头像", author = "delta_d")),
                                    selected = false,
                                    compactLayout = true,
                                    onClick = {},
                                    referenceDate = refDate,
                                )
                            }
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            assertInlineAvatarGeometry("row_host_380_1", "A", "单行短标题", "alpha_user · 数码", "380dp 1 行标题")
            assertInlineAvatarGeometry("row_host_380_2", "B", "双行较长帖子标题", "beta_reader · 讨论", "380dp 2 行标题")
            assertInlineAvatarGeometry("row_host_274_1", "C", "紧凑单行标题对齐校验", "charlie_c · 数码", "274dp 1 行标题")
            assertInlineAvatarGeometry("row_host_274_2", "D", "紧凑双行较长帖子标题", "delta_d · 讨论", "274dp 2 行标题")
        } finally {
            offlineLoader.shutdown()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h400dp-xhdpi")
    fun u16_fontScale130_18dpAvatarInitialInsideCircle_andExcludedFromRowMergedSemantics() {
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        try {
            composeRule.setContent {
                CompositionLocalProvider(
                    LocalDensity provides Density(density = 2f, fontScale = 1.3f),
                    LocalHiImageLoader provides offlineLoader,
                ) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.width(380.dp).background(MaterialTheme.colorScheme.surface)) {
                            ThreadListRow(oneLineItem, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            val initialNode = composeRule.onNodeWithText("A", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val avatarNode = initialNode.parent
            assertNotNull("18dp 头像容器应为首字母的直接语义父节点（clearAndSetSemantics）", avatarNode)
            val avatarBounds = requireNotNull(avatarNode).boundsInRoot
            val initialBounds = initialNode.boundsInRoot
            val avatarWidthDp = with(composeRule.density) { avatarBounds.width.toDp().value }
            val avatarHeightDp = with(composeRule.density) { avatarBounds.height.toDp().value }
            assertEquals("fontScale=1.3 下头像宽度应为 18dp", 18f, avatarWidthDp, 0.5f)
            assertEquals("fontScale=1.3 下头像高度应为 18dp", 18f, avatarHeightDp, 0.5f)
            assertTrue(
                "fontScale=1.3 下首字母 bounds($initialBounds) 必须落在 18dp 头像 bounds($avatarBounds) 内",
                initialBounds.left >= avatarBounds.left - 0.5f &&
                    initialBounds.top >= avatarBounds.top - 0.5f &&
                    initialBounds.right <= avatarBounds.right + 0.5f &&
                    initialBounds.bottom <= avatarBounds.bottom + 0.5f,
            )

            // 合并语义树（TalkBack）不得再出现单独的首字母文本
            composeRule.onNodeWithText("A", useUnmergedTree = false).assertDoesNotExist()
            val mergedRowNode = composeRule.onNodeWithText("单行短标题", substring = true, useUnmergedTree = false).fetchSemanticsNode()
            val mergedTexts = mergedRowNode.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            assertFalse("整行合并语义树不得包含单独的首字母文本「A」，实际=$mergedTexts", "A" in mergedTexts)
        } finally {
            offlineLoader.shutdown()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h320dp-xhdpi")
    fun u8_thread_row_standard_w411_light() = captureRows(
        name = "u8_thread_row_standard_w411_light",
        width = 411.dp,
        compactLayout = false,
    )

    @Test
    @Config(qualifiers = "w274dp-h320dp-xhdpi")
    fun u8_thread_row_compact_w274_light() = captureRows(
        name = "u8_thread_row_compact_w274_light",
        width = 274.dp,
        compactLayout = true,
    )

    private fun assertInlineAvatarGeometry(
        hostTag: String,
        avatarInitial: String,
        titlePrefix: String,
        authorMeta: String,
        label: String,
    ) {
        val density = composeRule.density
        val hostMatcher = hasAnyAncestor(hasTestTag(hostTag))
        val hostBounds = composeRule.onNodeWithTag(hostTag).fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNode(hasText(titlePrefix, substring = true) and hostMatcher, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val authorBounds = composeRule.onNode(hasText(authorMeta) and hostMatcher, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val initialNode = composeRule.onNode(hasText(avatarInitial) and hostMatcher, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val avatarNode = initialNode.parent
        assertNotNull("$label：头像容器应存在独立语义边界", avatarNode)
        val avatarBounds = requireNotNull(avatarNode).boundsInRoot

        val titleLeftOffsetDp = with(density) { (titleBounds.left - hostBounds.left).toDp().value }
        val avatarLeftOffsetDp = with(density) { (avatarBounds.left - hostBounds.left).toDp().value }
        val avatarWidthDp = with(density) { avatarBounds.width.toDp().value }
        val avatarHeightDp = with(density) { avatarBounds.height.toDp().value }
        val centerYDiffDp = with(density) { abs(avatarBounds.center.y - authorBounds.center.y).toDp().value }
        val avatarToAuthorGapDp = with(density) { (authorBounds.left - avatarBounds.right).toDp().value }

        assertEquals("$label：标题左缘应等于行容器左缘 + 16dp", 16f, titleLeftOffsetDp, 0.5f)
        assertEquals("$label：头像左缘应等于标题左缘 16dp", titleLeftOffsetDp, avatarLeftOffsetDp, 0.5f)
        assertEquals("$label：头像宽度应为 18dp", 18f, avatarWidthDp, 0.5f)
        assertEquals("$label：头像高度应为 18dp", 18f, avatarHeightDp, 0.5f)
        assertTrue(
            "$label：头像中心 y(${avatarBounds.center.y}) 与作者文字中心 y(${authorBounds.center.y}) 差 ${centerYDiffDp}dp 超过 1dp",
            centerYDiffDp <= 1.0f,
        )
        assertEquals("$label：头像右缘到作者文字左缘间距应为 6dp", 6f, avatarToAuthorGapDp, 0.5f)
    }

    private fun captureRows(name: String, width: Dp, compactLayout: Boolean) {
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        try {
            composeRule.setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        val cs = MaterialTheme.colorScheme
                        val dividerStart = 16.dp
                        Column(Modifier.width(width).background(cs.surface).padding(vertical = 4.dp)) {
                            ThreadListRow(oneLineItem, selected = false, compactLayout = compactLayout, onClick = {}, referenceDate = refDate)
                            HorizontalDivider(Modifier.fillMaxWidth().padding(start = dividerStart), thickness = 0.5.dp, color = cs.outlineVariant.copy(alpha = 0.6f))
                            ThreadListRow(twoLineItem, selected = false, compactLayout = compactLayout, onClick = {}, referenceDate = refDate)
                            ThreadListRow(selectedTwoLineItem, selected = true, compactLayout = compactLayout, onClick = {}, referenceDate = refDate)
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onRoot().captureHiSnapshot(name)
        } finally {
            offlineLoader.shutdown()
        }
    }
}
