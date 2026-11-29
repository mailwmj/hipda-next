package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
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
    @Config(qualifiers = "w411dp-h400dp-xhdpi")
    fun u8_nonCompactRow_avatarCenterAlignsWithTextColumnWithin1dp_forOneAndTwoLineTitles() {
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        try {
            composeRule.setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        Column(Modifier.width(411.dp).background(MaterialTheme.colorScheme.surface)) {
                            ThreadListRow(oneLineItem, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                            ThreadListRow(twoLineItem, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                        }
                    }
                }
            }
            composeRule.waitForIdle()

            assertAvatarCentered(avatarInitial = "A", titlePrefix = "单行短标题", authorMeta = "数码 · alpha_user", timeText = "09:30", label = "1 行标题")
            assertAvatarCentered(avatarInitial = "B", titlePrefix = "双行较长帖子标题", authorMeta = "讨论 · beta_reader", timeText = "昨天", label = "2 行标题")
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

    private fun assertAvatarCentered(avatarInitial: String, titlePrefix: String, authorMeta: String, timeText: String, label: String) {
        val avatarBounds = composeRule.onNodeWithText(avatarInitial, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val titleBounds = composeRule.onNodeWithText(titlePrefix, substring = true, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val authorBounds = composeRule.onNodeWithText(authorMeta, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val timeBounds = composeRule.onNodeWithText(timeText, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val textColumnCenterY = (titleBounds.top + maxOf(authorBounds.bottom, timeBounds.bottom)) / 2f
        val diffDp = with(composeRule.density) { abs(avatarBounds.center.y - textColumnCenterY).toDp().value }
        assertTrue(
            "$label：非紧凑行头像中心 y(${avatarBounds.center.y}) 与文字列中心 y($textColumnCenterY) 差 ${diffDp}dp 超过 1dp",
            diffDp <= 1.0f,
        )
    }

    private fun captureRows(name: String, width: Dp, compactLayout: Boolean) {
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        try {
            composeRule.setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        val cs = MaterialTheme.colorScheme
                        val dividerStart = if (compactLayout) 12.dp else 68.dp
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
