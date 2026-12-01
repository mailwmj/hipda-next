package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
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
 * U27 新增 Roborazzi 截图基线（共 2 张）：
 * 1. `forum_topbar_bs_w160_16sp_light`：160dp 中栏 Buy & Sell 顶栏，浅色 16sp（STEP_3）；
 * 2. `forum_topbar_bs_w160_30sp_light`：160dp 中栏 Buy & Sell 顶栏，浅色 30sp（STEP_10）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ForumTopBarNarrowScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w160dp-h48dp-xhdpi")
    fun forum_topbar_bs_w160_16sp_light() = captureBuyAndSellTopBar160(
        name = "forum_topbar_bs_w160_16sp_light",
        fontSizeStep = HiFontSizeStep.STEP_3,
    )

    @Test
    @Config(qualifiers = "w160dp-h48dp-xhdpi")
    fun forum_topbar_bs_w160_30sp_light() = captureBuyAndSellTopBar160(
        name = "forum_topbar_bs_w160_30sp_light",
        fontSizeStep = HiFontSizeStep.STEP_10,
    )

    private fun captureBuyAndSellTopBar160(name: String, fontSizeStep: HiFontSizeStep) {
        composeRule.setContent {
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = fontSizeStep,
            ) {
                val scrollState = rememberForumTopBarScrollState(collapsible = false)
                Box(Modifier.width(160.dp).background(MaterialTheme.colorScheme.surface)) {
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
                        onOpenSidebar = null,
                        selectedTypeId = "1",
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("分类").assertDoesNotExist()
        val editBounds = composeRule.onNodeWithContentDescription("发新帖").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val moreBounds = composeRule.onNodeWithContentDescription("更多").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("发新帖与更多按钮不得重叠", editBounds.right <= moreBounds.left + 0.5f)
        composeRule.onRoot().captureHiSnapshot(name)
    }
}
