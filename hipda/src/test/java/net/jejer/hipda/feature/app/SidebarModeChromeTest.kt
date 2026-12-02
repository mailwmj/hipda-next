package net.jejer.hipda.feature.app

import android.app.Application
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.forum.FORUM_TOP_BAR_TITLE_ROW_HEIGHT
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.messages.FakeSmsRepository
import net.jejer.hipda.feature.messages.MessagesPaneRendererImpl
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsMessageItem
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U31 验收测试：
 * 1. 胶囊显隐矩阵：侧边栏模式 × {窄屏单栏, 矮屏, 铰链回退单栏} 不渲染胶囊且底部内边距仅保留系统导航栏 inset；
 *    标签行模式、铰链双栏与 ≥ 600dp 形态与现状一致。
 * 2. 侧栏入口：侧边栏模式窄屏/矮屏/铰链回退单栏下，论坛、消息、搜索、我的四个根页面顶栏左上角均有 48×48dp 菜单按钮，
 *    点击可打开 240dp 侧栏浮层并跳转任一其他入口；二级页面只有返回按钮，无菜单按钮。
 * 3. 未读角标与语义：未读 0 无角标（`展开侧栏`）、未读 5 显示 `5`（`展开侧栏，5 条未读`）、未读 120 显示 `99+`（`展开侧栏，120 条未读`）；
 *    标签行模式下胶囊角标照旧。
 * 4. 顶栏固定：侧边栏模式下向下滚动论坛 2 屏后顶栏高度与位移不变、菜单按钮仍可点、底部滚动分隔线照常出现；
 *    标签行模式下保持现有收起行为。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SidebarModeChromeTest {

    // ---- 验收 1：胶囊显隐矩阵 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun pillVisibility_singlePane411_sidebarHidesPillAndKeepsNavBarInset_tabsShowsPill() =
        verifySinglePanePillBehavior(expectedMode = ShellPaneLayoutMode.SinglePane, expectedTabsPillTag = HiShellTestTags.BottomPill)

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun pillVisibility_compactSinglePane891x411_sidebarHidesPillAndKeepsNavBarInset_tabsShowsPill() =
        verifySinglePanePillBehavior(expectedMode = ShellPaneLayoutMode.CompactSinglePane, expectedTabsPillTag = HiShellTestTags.CompactPill)

    @Test
    @Config(qualifiers = "w560dp-h800dp-xhdpi")
    fun pillVisibility_hingeFallbackSinglePane_sidebarHidesPillAndKeepsNavBarInset_tabsShowsPill() {
        // 左 276dp < 280dp 且右 276dp < 360dp -> HingeFallbackSinglePane
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 276f, rightDp = 284f, heightDp = 800f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            verifySinglePanePillBehavior(
                expectedMode = ShellPaneLayoutMode.HingeFallbackSinglePane,
                expectedTabsPillTag = HiShellTestTags.CompactPill,
            )
        }
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun pillVisibility_hingeTwoPane_keepsCompactPillInBothModes() = withAnimatorDurationScale(0f) {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            var allowSidebar by mutableStateOf(true)
            var observedMode: ShellPaneLayoutMode? = null
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                        allowNarrowModalSidebar = allowSidebar,
                    ) { _, _ ->
                        observedMode = paneLayout.layoutMode
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
            waitForIdle()
            assertEquals(ShellPaneLayoutMode.HingeTwoPane, observedMode)
            onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()

            allowSidebar = false
            waitForIdle()
            onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun pillVisibility_wide600Plus_keepsNavigationSidebarUnchangedInBothModes() = withAnimatorDurationScale(0f) {
        var windowSize by mutableStateOf(DpSize(640.dp, 1024.dp))
        var allowSidebar by mutableStateOf(true)
        var observedMode: ShellPaneLayoutMode? = null
        var observedOpenDrawer: (() -> Unit)? = null

        setContent {
            MultiPaneResizableWindowHost(windowSize) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                        allowNarrowModalSidebar = allowSidebar,
                    ) { _, _ ->
                        observedMode = paneLayout.layoutMode
                        observedOpenDrawer = onOpenSidebarDrawer
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
        }
        waitForIdle()

        val wideCases = listOf(
            DpSize(640.dp, 1024.dp) to ShellPaneLayoutMode.SidebarSinglePane,
            DpSize(749.dp, 559.dp) to ShellPaneLayoutMode.CompactThreePane,
            DpSize(933.dp, 696.dp) to ShellPaneLayoutMode.ExpandedThreePane,
        )
        for ((size, expected) in wideCases) {
            for (sidebarFlag in listOf(true, false)) {
                windowSize = size
                allowSidebar = sidebarFlag
                waitForIdle()
                assertEquals(expected, observedMode)
                onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
                onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
                onNodeWithTag(HiShellTestTags.CompactPill).assertDoesNotExist()
                assertNull("≥ 600dp 形态不得通过 onOpenSidebarDrawer 在顶栏暴露重复菜单", observedOpenDrawer)
            }
        }
    }

    // ---- 验收 2：四个根页面均可打开侧栏浮层与跨入口跳转，二级页面无菜单按钮 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrow411_sidebarMode_allFourRootsOpenDrawerAndNavigate_secondaryPagesHaveNoMenuButton() = withAnimatorDurationScale(0f) {
        withFullAppHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            smsUnread = 0,
            notifyUnread = 0,
        ) { harness ->
            setContent { harness.RenderRoot() }
            waitForIdle()

            // 1. 论坛根页：无胶囊、菜单按钮 ≥ 48×48dp、可开侧栏并跳消息
            assertNoBottomPill()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms)).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)

            // 2. 消息根页（短消息 & 提醒两个标签）：无胶囊、菜单按钮 ≥ 48×48dp、可开侧栏并跳搜索
            assertNoBottomPill()
            onNodeWithText("提醒").performClick()
            waitForIdle()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination)

            // 3. 搜索根页：无胶囊、菜单按钮 ≥ 48×48dp、可开侧栏并跳「收藏与关注」（二级页）
            assertNoBottomPill()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.FavoritesAndAttention)).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
            assertEquals(ShellSidebarEntry.FavoritesAndAttention, harness.hostViewModel.state.value.activeMineSubPage)

            // 二级页（收藏与关注）：显示返回按钮，不显示菜单按钮、无胶囊
            assertNoBottomPill()
            onNodeWithContentDescription("返回").assertIsDisplayed()
            onNodeWithContentDescription("展开侧栏").assertDoesNotExist()

            // 返回到「我的」根页（MineMenuScreen）
            onNodeWithContentDescription("返回").performClick()
            waitForIdle()
            assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
            assertNull(harness.hostViewModel.state.value.activeMineSubPage)

            // 4. 我的根页：无胶囊、菜单按钮 ≥ 48×48dp、可开侧栏并跳回论坛 Discovery
            assertNoBottomPill()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            // 5. 帖子详情二级页：只有返回按钮，无菜单按钮、无胶囊
            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            assertNoBottomPill()
            onNodeWithContentDescription("返回").assertIsDisplayed()
            onNodeWithContentDescription("展开侧栏").assertDoesNotExist()

            // 返回论坛根页：菜单按钮恢复
            onNodeWithContentDescription("返回").performClick()
            waitForIdle()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()

            // 6. 短消息对话二级页：只有返回按钮，无菜单按钮
            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms)).performClick()
            waitForIdle()
            onNodeWithText("peer_alice").performClick()
            waitForIdle()
            assertNoBottomPill()
            onNodeWithContentDescription("返回").assertIsDisplayed()
            onNodeWithContentDescription("展开侧栏").assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun compactSinglePane891x411_sidebarMode_allFourRootsHaveMenuButtonAndNoPill() = withAnimatorDurationScale(0f) {
        withFullAppHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            smsUnread = 0,
            notifyUnread = 0,
        ) { harness ->
            setContent { harness.RenderRoot() }
            waitForIdle()

            assertNoBottomPill()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms)).performClick()
            waitForIdle()
            assertNoBottomPill()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
            waitForIdle()
            assertNoBottomPill()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Mine, ShellPaneLayoutMode.CompactSinglePane) }
            waitForIdle()
            assertNoBottomPill()
            assertMenuButton48dpAndClick("展开侧栏")
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        }
    }

    // ---- 验收 3：未读角标（0 / 5 / 120）与无障碍语义 + 标签行模式不变 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun unreadBadge_sidebarMode_0_5_120_andSemanticsAcrossRoots_andTabsModeUnchanged() = withAnimatorDurationScale(0f) {
        withFullAppHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            smsUnread = 0,
            notifyUnread = 0,
        ) { harness ->
            setContent { harness.RenderRoot() }
            waitForIdle()

            // 未读 0：无角标，描述为「展开侧栏」
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            assertTrue("未读 0 不得渲染 99+ 或数字角标", onAllNodesWithText("99+", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
            assertTrue("未读 0 不得显示 0 角标", onAllNodesWithText("0", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())

            // 未读 5（2 + 3）：显示「5」、语义「展开侧栏，5 条未读」，且角标在 48×48dp 菜单按钮内不被裁切
            harness.smsUnread.value = 2
            harness.notifyUnread.value = 3
            waitForIdle()
            assertMenuUnreadBadge(expectedDesc = "展开侧栏，5 条未读", expectedBadgeText = "5")

            // 切到消息、搜索、我的根页：全部显示相同的「5」角标与「展开侧栏，5 条未读」语义
            onNodeWithContentDescription("展开侧栏，5 条未读").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms)).performClick()
            waitForIdle()
            assertMenuUnreadBadge(expectedDesc = "展开侧栏，5 条未读", expectedBadgeText = "5")

            onNodeWithContentDescription("展开侧栏，5 条未读").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
            waitForIdle()
            assertMenuUnreadBadge(expectedDesc = "展开侧栏，5 条未读", expectedBadgeText = "5")

            runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Mine, ShellPaneLayoutMode.SinglePane) }
            waitForIdle()
            assertMenuUnreadBadge(expectedDesc = "展开侧栏，5 条未读", expectedBadgeText = "5")

            // 未读 120（50 + 70）：显示「99+」、语义「展开侧栏，120 条未读」
            harness.smsUnread.value = 50
            harness.notifyUnread.value = 70
            waitForIdle()
            assertMenuUnreadBadge(expectedDesc = "展开侧栏，120 条未读", expectedBadgeText = "99+")

            // 回到 0：角标消失、语义恢复「展开侧栏」
            harness.smsUnread.value = 0
            harness.notifyUnread.value = 0
            waitForIdle()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            assertTrue("未读归零后不得残留 99+", onAllNodesWithText("99+", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())

            // 切回标签行模式：胶囊照旧显示未读角标「5」和「99+」，顶栏无菜单按钮
            runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.TABS) }
            harness.smsUnread.value = 2
            harness.notifyUnread.value = 3
            waitForIdle()
            onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed()
            onNodeWithContentDescription("展开侧栏").assertDoesNotExist()
            val msgDesc5 = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages))
                .fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            assertTrue("标签行模式胶囊消息项应含「消息，5 条未读」，实际=$msgDesc5", "消息，5 条未读" in msgDesc5)
            onAllNodesWithText("5", useUnmergedTree = true).onFirst().assertIsDisplayed()

            harness.smsUnread.value = 50
            harness.notifyUnread.value = 70
            waitForIdle()
            val msgDesc120 = onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages))
                .fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            assertTrue("标签行模式胶囊消息项应含「消息，120 条未读」，实际=$msgDesc120", "消息，120 条未读" in msgDesc120)
            onAllNodesWithText("99+", useUnmergedTree = true).onFirst().assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi", fontScale = 1.3f)
    fun unreadBadge_sidebarMode_99PlusAtFontScale130_fullyContainedInMenuButton() = withAnimatorDurationScale(0f) {
        withFullAppHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            smsUnread = 50,
            notifyUnread = 70,
        ) { harness ->
            setContent { harness.RenderRoot() }
            waitForIdle()
            assertMenuUnreadBadge(expectedDesc = "展开侧栏，120 条未读", expectedBadgeText = "99+")
        }
    }

    // ---- 验收 4：侧边栏模式顶栏不随滚动收起、滚动分隔线照常出现；标签行模式仍收起 ----

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun topBar_sidebarMode_doesNotCollapseAfter2ScreensScroll_dividerAppearsAndMenuClickable() = withAnimatorDurationScale(0f) {
        withFullAppHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            smsUnread = 2,
            notifyUnread = 3,
        ) { harness ->
            var touchSlop = 0f
            var hostView: View? = null
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                hostView = LocalView.current
                Box(Modifier.fillMaxSize().testTag("u31_scroll_root")) {
                    harness.RenderRoot()
                }
            }
            waitForIdle()

            val statusPx = with(density) { 24.dp.roundToPx() }
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
                .build()
            runOnUiThread { ViewCompat.dispatchApplyWindowInsets(requireNotNull(hostView), insets) }
            waitForIdle()

            val menuDesc = "展开侧栏，5 条未读"
            val initialMenuBounds = onNodeWithContentDescription(menuDesc).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val initialNewThreadBounds = onNodeWithContentDescription("发新帖").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
            assertEquals("侧栏模式顶栏按钮高度应为 48dp", titleRowHeightPx, initialMenuBounds.height, 1.5f)

            // 向下滚动超过 2 屏（~2000dp）
            repeat(6) {
                onNode(verticalScrollMatcher()).performTouchInput {
                    down(Offset(width * 0.5f, height * 0.82f))
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -(height * 0.55f)), delayMillis = 80L)
                    advanceEventTime(200L)
                    moveBy(Offset.Zero)
                    up()
                }
                waitForIdle()
            }
            val scrolledPx = readVerticalScrollValue()
            assertTrue("列表应已向下滚动超过 2 屏，实际 scrollValue=$scrolledPx", scrolledPx > 1000f)

            // 顶栏高度与位移严格不变
            val afterMenuBounds = onNodeWithContentDescription(menuDesc).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val afterNewThreadBounds = onNodeWithContentDescription("发新帖").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals("滚 2 屏后菜单按钮 top 不得位移", initialMenuBounds.top, afterMenuBounds.top, 0.5f)
            assertEquals("滚 2 屏后菜单按钮 bottom 不得位移", initialMenuBounds.bottom, afterMenuBounds.bottom, 0.5f)
            assertEquals("滚 2 屏后菜单按钮高度不得变化", initialMenuBounds.height, afterMenuBounds.height, 0.5f)
            assertEquals("滚 2 屏后发新帖按钮 top 不得位移", initialNewThreadBounds.top, afterNewThreadBounds.top, 0.5f)

            // 底部 0.5dp 滚动分隔线照常出现在顶栏底边
            val bmp = onNodeWithTag("u31_scroll_root").captureToImage().asAndroidBitmap()
            val topBarBottomY = afterMenuBounds.bottom.toInt().coerceIn(4, bmp.height - 1)
            val xProbe = bmp.width / 2
            val maxDividerDelta = ((topBarBottomY - 2)..(topBarBottomY + 1).coerceAtMost(bmp.height - 1)).maxOf { y ->
                val p = bmp.getPixel(xProbe, y)
                val pAbove = bmp.getPixel(xProbe, (topBarBottomY - 6).coerceAtLeast(0))
                maxOf(
                    abs(android.graphics.Color.red(p) - android.graphics.Color.red(pAbove)),
                    abs(android.graphics.Color.green(p) - android.graphics.Color.green(pAbove)),
                    abs(android.graphics.Color.blue(p) - android.graphics.Color.blue(pAbove)),
                )
            }
            assertTrue("侧边栏模式滚动后顶栏底部分隔线必须照常出现（maxDividerDelta=$maxDividerDelta）", maxDividerDelta >= 8)

            // 菜单按钮仍可直接点击打开侧栏浮层
            onNodeWithContentDescription(menuDesc).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput {
                click(Offset(width * 0.85f, centerY))
            }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun topBar_tabsMode_stillCollapsesUpperRowOnScrollDown() = withAnimatorDurationScale(0f) {
        withFullAppHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS),
            smsUnread = 0,
            notifyUnread = 0,
        ) { harness ->
            var touchSlop = 0f
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            waitForIdle()

            val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
            val initialTabTop = onNodeWithText("今日新帖").fetchSemanticsNode().boundsInRoot.top

            onNode(verticalScrollMatcher()).performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -(titleRowHeightPx + 140f)), delayMillis = 80L)
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()

            val collapsedTabTop = onNodeWithText("今日新帖").fetchSemanticsNode().boundsInRoot.top
            assertEquals("标签行模式下向下滚动仍应收起顶栏上行", initialTabTop - titleRowHeightPx, collapsedTabTop, 2f)
        }
    }

    // ---- 辅助验证与测试桩 ----

    private fun verifySinglePanePillBehavior(
        expectedMode: ShellPaneLayoutMode,
        expectedTabsPillTag: String,
    ) = withAnimatorDurationScale(0f) {
        var allowSidebar by mutableStateOf(true)
        var selected by mutableStateOf(ShellDestination.Forum)
        var observedMode: ShellPaneLayoutMode? = null
        var observedBottomPaddingDp = -1f
        var observedOpenDrawer: (() -> Unit)? = null
        var hostView: View? = null

        setContent {
            hostView = LocalView.current
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = selected,
                    onSelect = { selected = it },
                    allowNarrowModalSidebar = allowSidebar,
                ) { dest, padding ->
                    if (dest == selected) {
                        observedMode = paneLayout.layoutMode
                        observedBottomPaddingDp = padding.calculateBottomPadding().value
                        observedOpenDrawer = onOpenSidebarDrawer
                    }
                    Box(Modifier.fillMaxSize()) { Text("dest_${dest.name}") }
                }
            }
        }
        waitForIdle()

        val navBarInsetDp = 48f
        val navBarInsetPx = with(density) { navBarInsetDp.dp.roundToPx() }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarInsetPx))
            .build()
        runOnUiThread { ViewCompat.dispatchApplyWindowInsets(requireNotNull(hostView), insets) }
        waitForIdle()

        assertEquals(expectedMode, observedMode)

        // 1. 侧边栏模式：四个根目的地均不渲染胶囊、底部内边距严格等于系统导航栏 inset、均暴露打开侧栏回调
        ShellDestination.entries.forEach { dest ->
            selected = dest
            waitForIdle()
            onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
            onNodeWithTag(HiShellTestTags.CompactPill).assertDoesNotExist()
            assertEquals(
                "$expectedMode / $dest 侧边栏模式内容底部内边距应去掉胶囊高度并保留系统导航栏 inset",
                navBarInsetDp,
                observedBottomPaddingDp,
                1f,
            )
            assertNotNull("$expectedMode / $dest 侧边栏模式必须允许打开侧栏浮层", observedOpenDrawer)
        }

        // 2. 切回标签行模式：胶囊照常渲染、底部内边距恢复包含胶囊高度 + 间距 + 系统导航栏 inset
        allowSidebar = false
        selected = ShellDestination.Forum
        waitForIdle()
        onNodeWithTag(expectedTabsPillTag).assertIsDisplayed()
        assertTrue(
            "$expectedMode 标签行模式内容底部内边距应含胶囊高度与导航栏 inset，实际=$observedBottomPaddingDp",
            observedBottomPaddingDp >= navBarInsetDp + 56f - 1f,
        )
        assertNull("标签行模式不得暴露窄屏侧栏打开回调", observedOpenDrawer)
    }

    private fun ComposeUiTest.assertNoBottomPill() {
        onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
        onNodeWithTag(HiShellTestTags.CompactPill).assertDoesNotExist()
    }

    private fun ComposeUiTest.assertMenuButton48dpAndClick(contentDescription: String) {
        val node = onNodeWithContentDescription(contentDescription).assertIsDisplayed().fetchSemanticsNode()
        val widthDp = with(density) { node.boundsInRoot.width.toDp().value }
        val heightDp = with(density) { node.boundsInRoot.height.toDp().value }
        assertTrue("菜单按钮宽应 ≥ 48dp，实际=$widthDp", widthDp >= 47.5f)
        assertTrue("菜单按钮高应 ≥ 48dp，实际=$heightDp", heightDp >= 47.5f)
        onNodeWithContentDescription(contentDescription).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.assertMenuUnreadBadge(expectedDesc: String, expectedBadgeText: String) {
        val menuNode = onNodeWithContentDescription(expectedDesc).assertIsDisplayed().fetchSemanticsNode()
        val menuBounds = menuNode.boundsInRoot
        val badgeNode = onAllNodesWithText(expectedBadgeText, useUnmergedTree = true).onFirst().assertIsDisplayed().fetchSemanticsNode()
        val badgeBounds = badgeNode.boundsInRoot
        assertTrue(
            "未读角标「$expectedBadgeText」应位于菜单按钮右上象限且不被裁切（badge=$badgeBounds, menu=$menuBounds）",
            badgeBounds.left >= menuBounds.left - 0.5f &&
                badgeBounds.right <= menuBounds.right + 0.5f &&
                badgeBounds.top >= menuBounds.top - 0.5f &&
                badgeBounds.bottom <= menuBounds.bottom + 0.5f &&
                badgeBounds.center.x > menuBounds.center.x &&
                badgeBounds.center.y < menuBounds.center.y,
        )
    }

    private fun verticalScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher("hasVerticalScrollAxisRange") { SemanticsProperties.VerticalScrollAxisRange in it.config }

    private fun ComposeUiTest.readVerticalScrollValue(): Float =
        onAllNodes(verticalScrollMatcher(), useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private class FullAppSidebarHarness(
        initialSettings: AppSettings,
        smsUnreadCount: Int,
        notifyUnreadCount: Int,
    ) {
        private val context = ApplicationProvider.getApplicationContext<Application>()
        private val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java).allowMainThreadQueries().build()
        private val base = MultiPaneTestHarness(initialSettings = initialSettings)
        val settingsRepo get() = base.settingsRepo
        val hostViewModel get() = base.hostViewModel
        val smsUnread = MutableStateFlow(smsUnreadCount)
        val notifyUnread = MutableStateFlow(notifyUnreadCount)

        private val smsRepo = FakeSmsRepository(
            initialConversations = (1..25).map { idx ->
                SmsConversationItem(
                    uid = "${2000 + idx}",
                    author = if (idx == 1) "peer_alice" else "peer_user_$idx",
                    avatarUrl = null,
                    time = "2026-12-01 10:${idx.toString().padStart(2, '0')}",
                    summary = "短消息摘要内容 $idx",
                    isNew = idx <= 2,
                )
            },
            initialMessages = listOf(
                SmsMessageItem("2001", "peer_alice", null, "10:01", "你好，测试消息", isNew = false, isMine = false),
            ),
        )
        private val notifyRepo = FakeNotifyRepository(
            initialEntries = listOf(
                NotifyEntry(
                    key = "n1",
                    item = NotifyItem(NotifyKind.REPLY, "回复提醒测试标题", "回复了您", "bob", "3001", null, "1001", "11", "2026-12-01 10:00", true),
                    isRead = false,
                ),
            ),
            initialSmsUnread = smsUnreadCount,
        )
        private val messagesRenderer = MessagesPaneRendererImpl(smsRepo, notifyRepo, base.authRepo, base.gateway)
        private val searchMineRenderer = SearchMinePaneRendererImpl(
            searchRepository = base.searchRepo,
            favoriteRepository = EmptyFavoriteRepository,
            browseHistoryDao = db.browseHistoryDao(),
            authRepository = base.authRepo,
            settingsRepository = base.settingsRepo,
            siteAccessGateway = base.gateway,
        )
        private val settingsProfileRenderer = SettingsProfilePaneRendererImpl(
            appContext = context,
            settingsRepository = base.settingsRepo,
            notificationScheduler = object : NotificationScheduler {
                override fun syncSchedule(notificationsEnabled: Boolean) = Unit
                override suspend fun syncFromSettings() = Unit
                override fun schedule() = Unit
                override fun cancel() = Unit
            },
            imageLoader = OfflineTestImageLoader,
            authRepository = base.authRepo,
            blacklistRepository = EmptyBlacklistRepository,
            userRepository = StubUserRepository,
            updateController = object : UpdateController {
                override val state: StateFlow<UpdateState> = MutableStateFlow(UpdateState.Idle)
                override fun autoCheckOnLaunch() = Unit
                override fun checkNow() = Unit
                override fun startUpdate() = Unit
                override fun onInstallPermissionResult() = Unit
                override fun onConfirmIntentLaunched() = Unit
                override fun onConfirmIntentLaunchFailed() = Unit
                override fun cancel() = Unit
                override fun ignoreCurrent() = Unit
                override fun dismiss() = Unit
            },
        )

        @androidx.compose.runtime.Composable
        fun RenderRoot() {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides base.parentOwner) {
                    NextAppRoot(
                        settingsFlow = base.settingsRepo.settings,
                        currentAccountFlow = base.authRepo.currentAccount,
                        smsUnreadCountFlow = smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        messagesPaneRenderer = messagesRenderer,
                        searchMinePaneRenderer = searchMineRenderer,
                        settingsProfilePaneRenderer = settingsProfileRenderer,
                        hostViewModel = base.hostViewModel,
                        forumViewModel = base.forumViewModel,
                    )
                }
            }
        }

        fun close() {
            db.close()
        }
    }

    private fun withFullAppHarness(
        initialSettings: AppSettings,
        smsUnread: Int,
        notifyUnread: Int,
        block: (FullAppSidebarHarness) -> Unit,
    ) {
        val harness = FullAppSidebarHarness(initialSettings, smsUnread, notifyUnread)
        try {
            block(harness)
        } finally {
            harness.close()
        }
    }

    private object EmptyFavoriteRepository : FavoriteRepository {
        override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override fun isFavorite(tid: String) = false
        override fun isAttention(tid: String) = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult =
            FavoriteListResult.Success(
                kind = kind,
                page = page,
                listPage = FavoritesListPage(
                    maxPage = 1,
                    items = emptyList(),
                    meta = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiUser"), "fh", null, PromptCounts()),
                ),
            )
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult = error("unused")
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
    }

    private object EmptyBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) =
            BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), isEmptyConfirmed = true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
    }

    private object StubUserRepository : UserRepository {
        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult = error("unused")
        override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult = error("unused")
    }
}
