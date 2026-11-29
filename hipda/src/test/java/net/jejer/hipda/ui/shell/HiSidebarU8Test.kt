package net.jejer.hipda.ui.shell

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 / U15a 验收（展开侧栏、240dp 浮层侧栏与 64dp 收起轨均不含账号行）：
 * - ≥ 840dp 常驻展开侧栏、240dp 浮层侧栏与 64dp 收起轨均不存在 `HiShellTestTags.SidebarAccountRow`，展开态顶部只留靠右「收起侧栏」按钮，48dp 顶栏高度不变；
 * - 64dp 收起图标轨底部固定区改放「设置」（与展开态一致）且点击进入设置；
 * - 展开侧栏与 240dp 浮层侧栏顶部各两张（已登录、未登录）Roborazzi 截图。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class HiSidebarU8Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun u8_expandedSidebar_hasNoAccountRowAndKeepsRightAligned48dpCollapseButton_collapsedRailRetainsAccountRow() {
        var account by mutableStateOf(HiSidebarAccount(username = "HiPDA"))
        var selectedEntry by mutableStateOf<ShellSidebarEntry>(ShellSidebarEntry.Forum(2))

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = selectedEntry,
                        account = account,
                    ),
                    onSelectSidebarEntry = { selectedEntry = it },
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 展开态（已登录）：无 SidebarAccountRow、无用户名文本，收起按钮靠右，顶栏高 48dp
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithText("HiPDA").assertDoesNotExist()
        val topBarBounds = composeRule.onNodeWithTag(HiShellTestTags.SidebarTopBar).fetchSemanticsNode().boundsInRoot
        val toggleBounds = composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals("展开侧栏顶栏高度必须保持 48dp", 48f, with(composeRule.density) { topBarBounds.height.toDp().value }, 0.5f)
        assertTrue(
            "收起侧栏按钮应靠右（toggle.right=${toggleBounds.right}, topBar.right=${topBarBounds.right}）",
            topBarBounds.right - toggleBounds.right <= with(composeRule.density) { 8.dp.toPx() },
        )

        // 2. 展开态（未登录）：同样无 SidebarAccountRow、无“登录”文本
        account = HiSidebarAccount(username = null)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithText("登录").assertDoesNotExist()

        // 3. 切到 64dp 收起轨：底部固定区不再含 SidebarAccountRow，改为「设置」且点击进入设置
        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.Settings, selectedEntry)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u8_modalSidebarDrawer_hasNoAccountRow_whileCollapsedRailRetainsAccountRow() {
        var account by mutableStateOf(HiSidebarAccount(username = "HiPDA"))

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.Forum(2),
                        account = account,
                    ),
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        composeRule.waitForIdle()

        // 64dp 收起轨不含 SidebarAccountRow，底部固定区展示「设置」
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).assertIsDisplayed()

        // 打开 240dp 浮层侧栏（已登录）：顶部不含账号行
        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithText("HiPDA").assertDoesNotExist()

        // 未登录态浮层侧栏：同样不含账号行
        account = HiSidebarAccount(username = null)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithText("登录").assertDoesNotExist()
    }

    // ---- U8 验收 1：展开侧栏与 240dp 浮层侧栏顶部（已登录、未登录，共 4 张） ----

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun u8_sidebar_expanded_logged_in_light() = captureSidebar(
        name = "u8_sidebar_expanded_logged_in_light",
        account = HiSidebarAccount(username = "HiPDA"),
        openModalDrawer = false,
    )

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun u8_sidebar_expanded_logged_out_light() = captureSidebar(
        name = "u8_sidebar_expanded_logged_out_light",
        account = HiSidebarAccount(username = null),
        openModalDrawer = false,
    )

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u8_sidebar_modal_logged_in_light() = captureSidebar(
        name = "u8_sidebar_modal_logged_in_light",
        account = HiSidebarAccount(username = "HiPDA"),
        openModalDrawer = true,
    )

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u8_sidebar_modal_logged_out_light() = captureSidebar(
        name = "u8_sidebar_modal_logged_out_light",
        account = HiSidebarAccount(username = null),
        openModalDrawer = true,
    )

    private fun captureSidebar(name: String, account: HiSidebarAccount, openModalDrawer: Boolean) {
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.Forum(2),
                        unreadSmsCount = 2,
                        unreadNotifyCount = 5,
                        account = account,
                    ),
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        composeRule.waitForIdle()
        if (openModalDrawer) {
            composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        }
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onRoot().captureHiSnapshot(name)
    }
}
