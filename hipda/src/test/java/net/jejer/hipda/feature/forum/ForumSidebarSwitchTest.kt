package net.jejer.hipda.feature.forum

import android.app.Application
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.WindowLayoutInfo
import app.cash.turbine.test
import java.io.File
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.auth.ForumHttpClient
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.HttpClientModule
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.data.network.UserAgentProvider
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.DataStoreSettingsRepository
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.data.threadlist.DefaultThreadListRepository
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.app.MultiPaneResizableWindowHost
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.OfflineAuthRepository
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.OfflineThreadDetailRepository
import net.jejer.hipda.feature.app.RecordingSettingsRepository
import net.jejer.hipda.feature.app.verticalHingeLayoutInfo
import net.jejer.hipda.feature.app.withWindowLayoutFlow
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.HiSidebarState
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * U22 验收测试：窄屏版块切换（标签行 / 侧边栏）持久化、设置项、真实宿主动态切换、布局作用域、
 * 复用 240dp 侧栏浮层、目的地限定、展开/折叠状态迁移、焦点与 BackHandler LIFO、
 * U19 顶栏折叠状态保持、无标签收起态底线/焦点屏障，以及短页（14–15 条）自动续载请求上限。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ForumSidebarSwitchTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    // ---- 验收 1：持久化与设置切换 ----

    @Test
    fun dataStore_forumSwitchStyle_defaultTabs_roundTripRebuildAndCorruptFallback() = runTest {
        val file = File(tempFolder.newFolder(), "settings_u22.preferences_pb")
        fun newDataStore(scope: CoroutineScope) = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { file },
        )

        val scope1 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds1 = newDataStore(scope1)
            val repo1: SettingsRepository = DataStoreSettingsRepository(ds1)
            repo1.settings.test {
                assertEquals(ForumSwitchStyle.TABS, awaitItem().forumSwitchStyle)

                repo1.setForumSwitchStyle(ForumSwitchStyle.SIDEBAR)
                assertEquals(ForumSwitchStyle.SIDEBAR, awaitItem().forumSwitchStyle)

                repo1.setForumSwitchStyle(ForumSwitchStyle.TABS)
                assertEquals(ForumSwitchStyle.TABS, awaitItem().forumSwitchStyle)

                repo1.setForumSwitchStyle(ForumSwitchStyle.SIDEBAR)
                assertEquals(ForumSwitchStyle.SIDEBAR, awaitItem().forumSwitchStyle)

                cancelAndIgnoreRemainingEvents()
            }
        } finally {
            scope1.cancel()
        }

        // 重建实例读取同一磁盘文件：应保持 SIDEBAR
        val scope2 = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds2 = newDataStore(scope2)
            val repo2: SettingsRepository = DataStoreSettingsRepository(ds2)
            assertEquals("重建仓库后应持久化为 SIDEBAR", ForumSwitchStyle.SIDEBAR, repo2.settings.first().forumSwitchStyle)

            // 未知字符串回退 TABS
            ds2.edit { it[stringPreferencesKey("forum_switch_style")] = "UNKNOWN_MODE" }
            assertEquals("未知枚举名必须回退 TABS", ForumSwitchStyle.TABS, repo2.settings.first().forumSwitchStyle)

            // 错误类型（int 占同名键）回退 TABS
            ds2.edit { prefs ->
                prefs.remove(stringPreferencesKey("forum_switch_style"))
                prefs[intPreferencesKey("forum_switch_style")] = 99
            }
            assertEquals("错误类型偏好值必须回退 TABS", ForumSwitchStyle.TABS, repo2.settings.first().forumSwitchStyle)
        } finally {
            scope2.cancel()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun settingsScreen_forumAndPost_switchesForumSwitchStyleAndPersists() = withAnimatorDurationScale(0f) {
        val repo = FakeSettingsRepository()
        val vm = SettingsViewModel(
            settingsRepository = repo,
            notificationScheduler = object : NotificationScheduler {
                override fun syncSchedule(notificationsEnabled: Boolean) = Unit
                override suspend fun syncFromSettings() = Unit
                override fun schedule() = Unit
                override fun cancel() = Unit
            },
            cacheManager = object : SettingsCacheManager {
                override suspend fun getImageCacheSizeBytes(): Long = 0L
                override suspend fun clearImageCache(): Long = 0L
                override suspend fun clearWebCache(): Long = 0L
            },
            errorLogStore = SettingsErrorLogStore { "" },
        )

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                SettingsDetailPane(
                    group = SettingsGroup.ForumAndPost,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { false },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                )
            }
        }
        waitForIdle()

        val manageTop = onNodeWithText("管理版块").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val switchTitleTop = onNodeWithText("版块切换").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        val stickyTop = onNodeWithText("显示置顶帖").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertTrue("「版块切换」应位于「管理版块」之后、「显示置顶帖」之前", switchTitleTop > manageTop && switchTitleTop < stickyTop)

        onNodeWithText("标签行").assertIsDisplayed().assertIsSelected()
        onNodeWithText("侧边栏").assertIsDisplayed().assertIsNotSelected()

        onNodeWithText("侧边栏").performClick()
        waitForIdle()
        assertEquals(ForumSwitchStyle.SIDEBAR, repo.settings.value.forumSwitchStyle)
        onNodeWithText("侧边栏").assertIsSelected()
        onNodeWithText("标签行").assertIsNotSelected()

        onNodeWithText("标签行").performClick()
        waitForIdle()
        assertEquals(ForumSwitchStyle.TABS, repo.settings.value.forumSwitchStyle)
        onNodeWithText("标签行").assertIsSelected()
        onNodeWithText("侧边栏").assertIsNotSelected()
    }

    // ---- 验收 2：真实宿主 NextAppRoot 运行期切换与布局作用域 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun nextAppRoot_runtimeToggleTabsToSidebarAndBack_updatesTopBarAndOpensDrawer() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS))
        setContent { harness.RenderRoot() }
        waitForIdle()

        // 初始 TABS：显示标签行、无菜单按钮
        onNode(tabMatcher("今日新帖")).assertIsDisplayed()
        onNodeWithContentDescription("展开侧栏").assertDoesNotExist()
        assertGlassSurfaceCountAtMost(2)

        // 运行期同一组合树内切至 SIDEBAR：标签行立即隐藏、菜单按钮 ≥48×48dp 出现且可打开 240dp 浮层
        runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.SIDEBAR) }
        waitForIdle()

        onNode(tabMatcher("今日新帖")).assertDoesNotExist()
        val menuNode = onNodeWithContentDescription("展开侧栏").assertIsDisplayed().fetchSemanticsNode()
        assertTrue("菜单按钮触控宽应 ≥ 48dp", with(density) { menuNode.boundsInRoot.width.toDp().value } >= 47.5f)
        assertTrue("菜单按钮触控高应 ≥ 48dp", with(density) { menuNode.boundsInRoot.height.toDp().value } >= 47.5f)
        assertGlassSurfaceCountAtMost(2)

        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        val drawerBounds = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals("侧栏浮层宽应为 240dp", 240f, with(density) { drawerBounds.width.toDp().value }, 1.5f)

        // 运行期从打开态直接切回 TABS：浮层立即关闭、标签行恢复、菜单按钮消失
        runBlocking { harness.settingsRepo.setForumSwitchStyle(ForumSwitchStyle.TABS) }
        waitForIdle()

        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        onNodeWithContentDescription("展开侧栏").assertDoesNotExist()
        onNode(tabMatcher("今日新帖")).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrow411_sidebarMode_hidesTabsAndDisablesHorizontalSwipe() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        onNode(tabMatcher("今日新帖")).assertDoesNotExist()
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
        assertEquals(ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)

        onRoot().performTouchInput {
            down(Offset(width * 0.80f, height * 0.55f))
            moveBy(Offset(-touchSlop, 0f))
            moveBy(Offset(-width * 0.45f, 0f), delayMillis = 80L)
            up()
        }
        waitForIdle()
        assertEquals("411dp 侧边栏模式下列表区左滑不得切版块", ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun short891x411_sidebarMode_hidesTabsDisablesSwipeAndOpensDrawer() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        onNode(tabMatcher("今日新帖")).assertDoesNotExist()
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        onNodeWithTag(HiShellTestTags.SidebarModalScrim).performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        onRoot().performTouchInput {
            down(Offset(width * 0.80f, height * 0.55f))
            moveBy(Offset(-touchSlop, 0f))
            moveBy(Offset(-width * 0.45f, 0f), delayMillis = 80L)
            up()
        }
        waitForIdle()
        assertEquals("891×411 矮屏侧边栏模式下列表区左滑不得切版块", ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun hingeTwoPane749x559_sidebarMode_hidesTabsDisablesSwipeAndKeepsSolidTopBarGlassBudget() = withAnimatorDurationScale(0f) {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
            var touchSlop = 0f
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            waitForIdle()

            onNode(tabMatcher("今日新帖")).assertDoesNotExist()
            onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
            assertGlassSurfaceCountAtMost(3)

            // 铰链左栏列表区左滑不切版块
            onRoot().performTouchInput {
                down(Offset(width * 0.38f, height * 0.55f))
                moveBy(Offset(-touchSlop, 0f))
                moveBy(Offset(-width * 0.28f, 0f), delayMillis = 80L)
                up()
            }
            waitForIdle()
            assertEquals("铰链双栏侧边栏模式下列表区左滑不得切版块", ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)

            // 点开浮层并切换版块 + 今日新帖
            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            val drawerBounds = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals("铰链双栏下浮层宽度应为 240dp", 240f, with(density) { drawerBounds.width.toDp().value }, 1.5f)
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(6))).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)

            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals(ForumListSource.TodayNew, harness.hostViewModel.state.value.activeForumSource)
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun sidebarLayouts_640_749_933_unaffectedBySidebarSetting() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        val windowSize = mutableStateOf(DpSize(640.dp, 1024.dp))
        setContent {
            MultiPaneResizableWindowHost(windowSize.value) { harness.RenderRoot() }
        }
        waitForIdle()

        // 640×1024 图标轨单栏：仅左轨有 1 个 SidebarToggleButton（"展开侧栏"），论坛顶栏无重复按钮
        onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        assertEquals(
            "640dp 图标轨下全屏仅左轨应有 1 个「展开侧栏」按钮，论坛顶栏不得重复",
            1,
            onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size,
        )

        // 749×559 紧凑三栏（无铰链）：同样仅左轨 1 个按钮
        windowSize.value = DpSize(749.dp, 559.dp)
        waitForIdle()
        onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        assertEquals(
            "749dp 紧凑三栏下全屏仅左轨应有 1 个「展开侧栏」按钮，论坛顶栏不得重复",
            1,
            onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size,
        )

        // 933×696 完整三栏：常驻展开侧栏（仅有「收起侧栏」），0 个「展开侧栏」按钮
        windowSize.value = DpSize(933.dp, 696.dp)
        waitForIdle()
        onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        assertEquals(
            "933dp 完整三栏下论坛顶栏不得出现「展开侧栏」按钮",
            0,
            onAllNodesWithContentDescription("展开侧栏").fetchSemanticsNodes().size,
        )
    }

    // ---- 验收 3：浮层选版块、目的地限定、三栏展开迁移、管理版块、焦点/返回栈/玻璃预算 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrow411_modalDrawer_switchesForumAndTodayNew_andManageForumsAutoCloses() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        setContent { harness.RenderRoot() }
        waitForIdle()

        // 切至 Buy & Sell (fid=6)
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(6))).performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)

        // 切至 今日新帖
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertEquals(ForumListSource.TodayNew, harness.hostViewModel.state.value.activeForumSource)

        // 点击浮层「版块」分区头右侧 +（管理版块）：自动关闭浮层并进入设置「论坛与发帖」
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarManageForumsButton).performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(SettingsGroup.ForumAndPost, harness.hostViewModel.state.value.selectedSettingsGroup)
        assertTrue(harness.hostViewModel.state.value.isSettingsDetailOpen)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun modalDrawer_emptyFollowedForums_manageForumsButtonAutoClosesAndInvokesCallback() = withAnimatorDurationScale(0f) {
        var manageClicks = 0
        var openDrawer: (() -> Unit)? = null
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.TodayNew,
                        followedForumIds = emptyList(),
                    ),
                    allowNarrowModalSidebar = true,
                    onManageForumsClick = { manageClicks++ },
                ) { _, _ ->
                    openDrawer = onOpenSidebarDrawer
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        waitForIdle()

        runOnIdle { requireNotNull(openDrawer).invoke() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        onNodeWithText("管理版块").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertEquals("空关注态点击「管理版块」应触发回调", 1, manageClicks)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun modalDrawer_forumOnlyDestination_autoClosesOnSwitchOrSecondaryPage_andDisabledElsewhere() = withAnimatorDurationScale(0f) {
        var selected by mutableStateOf(ShellDestination.Forum)
        var hideBottomNav by mutableStateOf(false)
        val callbacksByDest = LinkedHashMap<ShellDestination, (() -> Unit)?>()

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = selected,
                    onSelect = { selected = it },
                    hideBottomNavigation = hideBottomNav,
                    allowNarrowModalSidebar = true,
                ) { dest, _ ->
                    callbacksByDest[dest] = onOpenSidebarDrawer
                    Box(Modifier.fillMaxSize()) { Text("page_${dest.name}") }
                }
            }
        }
        waitForIdle()

        // Forum 目的地可打开
        val forumOpen = requireNotNull(callbacksByDest[ShellDestination.Forum])
        runOnIdle { forumOpen() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        // 切往 Messages / Search / Mine：浮层立即自动关闭且非 Forum 目的地回调为 null
        listOf(ShellDestination.Messages, ShellDestination.Search, ShellDestination.Mine).forEach { target ->
            selected = target
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertNull("非 Forum 目的地 $target 不得暴露窄屏浮层打开回调", callbacksByDest[target])
        }

        // 回到 Forum 并打开浮层 → 进入单栏二级页（hideBottomNavigation = true）→ 浮层自动关闭且回调变 null
        selected = ShellDestination.Forum
        waitForIdle()
        runOnIdle { requireNotNull(callbacksByDest[ShellDestination.Forum]).invoke() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        hideBottomNav = true
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertNull("单栏进入二级页后不得暴露窄屏浮层打开回调", callbacksByDest[ShellDestination.Forum])
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun hingeTwoPane_modalDrawer_autoClosesWhenSwitchingAwayFromForumDestination() = withAnimatorDurationScale(0f) {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            var selected by mutableStateOf(ShellDestination.Forum)
            var latestOpenCallback: (() -> Unit)? = null
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    HiAdaptiveShell(
                        selected = selected,
                        onSelect = { selected = it },
                        hasDetailContent = true,
                        allowNarrowModalSidebar = true,
                    ) { dest, _ ->
                        if (dest == selected) latestOpenCallback = onOpenSidebarDrawer
                        Box(Modifier.fillMaxSize())
                    }
                }
            }
            waitForIdle()

            runOnIdle { requireNotNull(latestOpenCallback).invoke() }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

            // 铰链双栏（hasDetailPane=true）切至消息页：即使 bottomPillSuppressed 为 false，浮层也必须因 selected != Forum 自动关闭
            selected = ShellDestination.Messages
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertNull("铰链双栏非 Forum 目的地不得暴露窄屏浮层回调", latestOpenCallback)
        }
    }

    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun modalDrawer_expandToThreePane933_autoClosesUnlocksFocusPreservesScroll_andFoldBackClean() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
        var underlyingFocused by mutableStateOf(false)

        setContent {
            MultiPaneResizableWindowHost(windowSize.value) {
                Box(Modifier.fillMaxSize().onFocusChanged { if (it.hasFocus) underlyingFocused = true }) {
                    harness.RenderRoot()
                }
            }
        }
        waitForIdle()

        // 在窄屏 411dp 下切到 Forum(6) 并向下滚动，再轻微上滑露出顶栏菜单按钮（保持中段滚动位置）
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(6))).performClick()
        waitForIdle()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)

        scrollFirstListBy(600f)
        scrollFirstListBy(-120f)
        val scrollBeforeExpand = readVerticalScrollValue()
        assertTrue("展开前应已滚动离顶，实际=$scrollBeforeExpand", scrollBeforeExpand > 0f)

        // 打开 240dp 浮层（此时底层被 underlyingInteractionGuard 锁定）
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        assertTrue("打开浮层时底层列表应在无障碍树中隐藏", onAllNodesWithContentDescription("发新帖").fetchSemanticsNodes().isEmpty())

        // 直接展开至 933×696 完整三栏：浮层自动关闭、底层解锁、当前版块与滚动位保持不变
        windowSize.value = DpSize(933.dp, 696.dp)
        waitForIdle()

        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        onNodeWithContentDescription("发新帖").assertIsDisplayed()
        assertEquals("展开至 933dp 后版块必须保持 Forum(6)", ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        assertEquals("展开至 933dp 后列表滚动位必须保持不变", scrollBeforeExpand, readVerticalScrollValue(), 2f)

        underlyingFocused = false
        repeat(10) {
            onRoot().performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            if (underlyingFocused) return@repeat
        }
        assertTrue("展开至 933dp 后底层焦点锁必须已解除", underlyingFocused)

        // 折叠回 411×891 窄屏：浮层保持关闭（无残态），菜单按钮恢复且可再次打开
        windowSize.value = DpSize(411.dp, 891.dp)
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrow411_modalDrawer_noLeftEdgeSwipe_locksFocusAndA11y_closesOnScrimEscapeSwipeAndBack() = withAnimatorDurationScale(0f) {
        var underlyingFocused by mutableStateOf(false)
        var openDrawer: (() -> Unit)? = null
        var backDispatcher: OnBackPressedDispatcher? = null

        setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    allowNarrowModalSidebar = true,
                ) { _, _ ->
                    openDrawer = onOpenSidebarDrawer
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .size(120.dp)
                                .testTag("narrow_underlying_target")
                                .onFocusChanged { if (it.isFocused) underlyingFocused = true }
                                .focusable(),
                        ) { Text("底层内容") }
                    }
                }
            }
        }
        waitForIdle()

        // 1. 不响应屏幕左缘右滑打开浮层
        onRoot().performTouchInput {
            down(Offset(4f, center.y))
            moveBy(Offset(260f, 0f), delayMillis = 80L)
            up()
        }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        // 2. 打开浮层：锁定无障碍与键盘 Tab 焦点，点遮罩关闭
        runOnIdle { requireNotNull(openDrawer).invoke() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        onNodeWithTag("narrow_underlying_target").assertDoesNotExist()
        underlyingFocused = false
        repeat(20) {
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
        }
        assertFalse("浮层打开时连续按 Tab 不得逃逸到底层", underlyingFocused)

        onNodeWithTag(HiShellTestTags.SidebarModalScrim).performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        onNodeWithTag("narrow_underlying_target").assertIsDisplayed()

        // 3. Escape 关闭
        runOnIdle { requireNotNull(openDrawer).invoke() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        // 4. 内区左滑关闭
        runOnIdle { requireNotNull(openDrawer).invoke() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performTouchInput {
            down(Offset(width * 0.85f, center.y))
            moveBy(Offset(-30f, 0f), delayMillis = 16L)
            repeat(6) { moveBy(Offset(-width * 0.12f, 0f), delayMillis = 16L) }
            up()
        }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        // 5. 系统返回关闭
        runOnIdle { requireNotNull(openDrawer).invoke() }
        waitForIdle()
        runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
        waitForIdle()
        onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun hingeTwoPane_backHandlerLifo_closesDrawerBeforePoppingDetailPositionStack_andGlassBudgetAtMost3() = withAnimatorDurationScale(0f) {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
            var backDispatcher: OnBackPressedDispatcher? = null

            setContent {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                harness.RenderRoot()
            }
            waitForIdle()

            // 打开帖子 1001 并在右栏跳至最新回复，建立非空 PositionStack
            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
            waitForIdle()
            onNodeWithText("最新回复").performClick()
            waitForIdle()
            val detailVm = harness.createdDetailVms.single()
            assertEquals(3, detailVm.uiState.value.page)
            assertTrue(detailVm.uiState.value.canPopPositionStack)
            assertGlassSurfaceCountAtMost(3)

            // 点击左栏菜单按钮打开 240dp 浮层
            onNodeWithContentDescription("展开侧栏").performClick()
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            assertGlassSurfaceCountAtMost(3)

            // 第一次返回：LIFO 抢占先关闭浮层，右栏帖子与 PositionStack 不受影响
            runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
            waitForIdle()
            onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
            assertEquals("关闭浮层不得退出右栏帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
            assertEquals("关闭浮层不得弹出 PositionStack", 3, detailVm.uiState.value.page)
            assertTrue("关闭浮层后 PositionStack 仍应非空", detailVm.uiState.value.canPopPositionStack)

            // 第二次返回：此时才弹出 PositionStack 回到第 1 页
            runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
            waitForIdle()
            assertEquals(1, detailVm.uiState.value.page)
            assertFalse(detailVm.uiState.value.canPopPositionStack)
            assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        }
    }

    // ---- 验收 4：U19 顶栏折叠、各版块滚动记忆、无标签收起态底线/焦点与短页请求上限 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_preservesPerForumScroll_andKeepsTopBarCollapseStateAcrossSwitch() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
        val expandedFirstRowTop = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.top

        // 1. 在版块 A 下滑滚至中段并完全收起顶栏
        repeat(3) {
            onNode(verticalScrollMatcher()).performTouchInput {
                down(Offset(width * 0.5f, height * 0.80f))
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -(titleRowHeightPx + 180f)), delayMillis = 80L)
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()
        }
        val scrollOnA = readVerticalScrollValue()
        assertTrue("版块 A 应已滚离顶部，实际=$scrollOnA", scrollOnA > 200f)
        // 收起态下顶栏按钮已隐藏
        onNodeWithContentDescription("展开侧栏").assertDoesNotExist()

        // 2. 在收起态切至未访问版块 B（验证切版块不自动 expand 且 B 首帧贴顶无 48dp 空条）
        runOnIdle { harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Forum(6)) }
        waitForIdle()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        onNodeWithContentDescription("展开侧栏").assertDoesNotExist()
        val firstRowOnBCollapsedTop = onNodeWithText("测试帖子标题 6001").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        assertEquals(
            "收起态切入顶部版块 B 时顶栏应保持收起且首行紧贴可见顶边（无 48dp 空条）",
            expandedFirstRowTop - titleRowHeightPx,
            firstRowOnBCollapsedTop,
            3f,
        )

        // 3. 在 B 上轻微上滑（手指下拖）立即重新展开顶栏，菜单按钮恢复可见
        onNode(verticalScrollMatcher()).performTouchInput {
            down(center)
            moveBy(Offset(0f, touchSlop))
            moveBy(Offset(0f, titleRowHeightPx + 40f))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
        val firstRowOnBExpandedTop = onNodeWithText("测试帖子标题 6001").fetchSemanticsNode().boundsInRoot.top
        assertEquals("轻微上滑展开顶栏后 B 首行应回到展开位", expandedFirstRowTop, firstRowOnBExpandedTop, 3f)

        // 4. 在 B 下滚并展开菜单切回 A：A 必须恢复原滚动位且展开态保持不跳变
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        waitForIdle()
        assertEquals(ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)
        assertEquals("切回版块 A 必须保留其滚动位置", scrollOnA, readVerticalScrollValue(), 3f)
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_fullyCollapsed_dividerRemainsVisibleAboveZero_andHiddenUpperRowBlocksFocusAndA11y() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        var touchSlop = 0f
        var hostView: View? = null

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            hostView = LocalView.current
            Box(Modifier.fillMaxSize().testTag("sidebar_collapse_root")) {
                harness.RenderRoot()
            }
        }
        waitForIdle()

        // 注入 24dp 状态栏 inset（与真机一致，验证收起后底线位于状态栏底边而非被内层 clipToBounds 裁到 < 0）
        val statusPx = with(density) { 24.dp.roundToPx() }
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusPx, 0, 0))
            .build()
        runOnUiThread { ViewCompat.dispatchApplyWindowInsets(requireNotNull(hostView), insets) }
        waitForIdle()

        // 展开态：顶栏按钮可见
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
        onNodeWithContentDescription("发新帖").assertIsDisplayed()

        // 下滚使顶栏完全收起（collapseFraction == 1f）
        val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
        onNode(verticalScrollMatcher()).performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(titleRowHeightPx + 160f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()

        // 1. 滚动态 0.5dp 底线在状态栏底边 y = statusPx - 1 像素级可见（未被内层 clipToBounds 裁切消失）
        val bmp = onNodeWithTag("sidebar_collapse_root").captureToImage().asAndroidBitmap()
        val yDivider = (statusPx - 1).coerceAtLeast(0)
        val yAbove = (statusPx - 4).coerceAtLeast(0)
        val xProbe = bmp.width / 2
        val pDiv = bmp.getPixel(xProbe, yDivider)
        val pAbove = bmp.getPixel(xProbe, yAbove)
        val maxDelta = maxOf(
            abs(android.graphics.Color.red(pDiv) - android.graphics.Color.red(pAbove)),
            abs(android.graphics.Color.green(pDiv) - android.graphics.Color.green(pAbove)),
            abs(android.graphics.Color.blue(pDiv) - android.graphics.Color.blue(pAbove)),
        )
        assertTrue(
            "SIDEBAR 模式顶栏完全收起后，0.5dp 滚动态底线必须在状态栏底边可见（y=$yDivider, maxDelta=$maxDelta 应 >= 8）",
            maxDelta >= 8,
        )

        // 2. 隐藏的上行按钮已从无障碍树隐藏（merged tree 找不到任何上行按钮，且存在 HideFromAccessibility 语义节点）
        onNodeWithContentDescription("展开侧栏").assertDoesNotExist()
        onNodeWithContentDescription("发新帖").assertDoesNotExist()
        onNodeWithContentDescription("更多").assertDoesNotExist()
        val hiddenNodes = onAllNodes(
            SemanticsMatcher("HideFromAccessibility") { SemanticsProperties.HideFromAccessibility in it.config },
            useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("完全收起态上行应带有 HideFromAccessibility 语义", hiddenNodes.isNotEmpty())

        // 3. 键盘焦点遍历：连续按 Tab，绝不得聚焦到任何隐藏的顶栏按钮（unmerged 树中上行按钮均不得 isFocused）
        repeat(15) {
            onRoot().performKeyInput { pressKey(Key.Tab) }
            waitForIdle()
            listOf("展开侧栏", "发新帖", "更多").forEach { cd ->
                onAllNodesWithContentDescription(cd, useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
                    assertFalse(
                        "完全收起后隐藏的顶栏按钮「$cd」绝不得获得键盘焦点",
                        node.config.contains(SemanticsProperties.Focused) && node.config[SemanticsProperties.Focused],
                    )
                }
            }
        }

        // 4. 稍微上滑重新展开后，菜单按钮与发新帖按钮立即恢复可见
        onNode(verticalScrollMatcher()).performTouchInput {
            down(center)
            moveBy(Offset(0f, touchSlop))
            moveBy(Offset(0f, titleRowHeightPx + 40f))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        onNodeWithContentDescription("展开侧栏").assertIsDisplayed()
        onNodeWithContentDescription("发新帖").assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_fullyCollapsed_zeroStatusBarInset_dividerStaysAtTopEdgeAndNotClippedBelowZero() = withAnimatorDurationScale(0f) {
        var scrolled by mutableStateOf(true)
        var scrollStateRef: ForumTopBarScrollState? = null
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val state = rememberForumTopBarScrollState(collapsible = true)
                scrollStateRef = state
                Box(Modifier.fillMaxWidth().testTag("top_bar_zero_inset")) {
                    ForumTopBar(
                        title = "Discovery",
                        source = ForumListSource.Forum(2),
                        followedForums = listOf(2, 6, 7),
                        sortByPostTime = false,
                        showForumTabs = false,
                        glassState = null,
                        isScrolled = { scrolled },
                        scrollState = state,
                        onSelectSource = {},
                        onNewThreadClick = {},
                        onSelectSortByPostTime = {},
                        onManageForumsClick = {},
                        onOpenSidebar = {},
                    )
                }
            }
        }
        waitForIdle()

        val state = requireNotNull(scrollStateRef)
        val collapsePx = state.maxCollapseOffsetPx
        assertTrue(collapsePx > 0f)
        runOnIdle {
            state.nestedScrollConnection.onPostScroll(
                consumed = Offset(0f, -collapsePx),
                available = Offset.Zero,
                source = androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput,
            )
        }
        waitForIdle()
        assertEquals(1f, state.collapseFraction, 0.01f)

        val bmp = onNodeWithTag("top_bar_zero_inset").captureToImage().asAndroidBitmap()
        val pTop = bmp.getPixel(bmp.width / 2, 0)
        val pBelow = bmp.getPixel(bmp.width / 2, 4)
        val delta = maxOf(
            abs(android.graphics.Color.red(pTop) - android.graphics.Color.red(pBelow)),
            abs(android.graphics.Color.green(pTop) - android.graphics.Color.green(pBelow)),
            abs(android.graphics.Color.blue(pTop) - android.graphics.Color.blue(pBelow)),
        )
        assertTrue("零状态栏 inset 完全收起时，0.5dp 底线应停在 y=0 可见区（delta=$delta 应 >= 8）", delta >= 8)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_zebraAlternatingRowsRemainActiveInLightAndDark_andDisableOnPureBlack() {
        listOf(
            Triple("light", ThemeMode.LIGHT, false),
            Triple("dark", ThemeMode.DARK, false),
            Triple("pureBlack", ThemeMode.DARK, true),
        ).forEach { (label, themeMode, pureBlack) ->
            withAnimatorDurationScale(0f) {
                val harness = MultiPaneTestHarness(
                    initialSettings = AppSettings(
                        themeMode = themeMode,
                        pureBlack = pureBlack,
                        themeSeed = HiColorPresets.Brand.id,
                        forumSwitchStyle = ForumSwitchStyle.SIDEBAR,
                    ),
                )
                val scheme = hiColorSchemeFromSeed(
                    seedColor = HiColorPresets.Brand.color,
                    darkTheme = themeMode == ThemeMode.DARK,
                    pureBlack = pureBlack,
                )
                val bgArgb = scheme.background.toArgb()
                val scArgb = scheme.surfaceContainer.toArgb()

                setContent { harness.RenderRoot() }
                waitForIdle()

                onNode(tabMatcher("今日新帖")).assertDoesNotExist()
                onNodeWithContentDescription("展开侧栏").assertIsDisplayed()

                val bmp = onRoot().captureToImage().asAndroidBitmap()
                val d = density.density
                val leftX = (2 * d).roundToInt()
                val rightX = bmp.width - (2 * d).roundToInt()
                val row0 = onNodeWithText("测试帖子标题 1001").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row1 = onNodeWithText("测试帖子标题 1002").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row2 = onNodeWithText("测试帖子标题 1003").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row3 = onNodeWithText("测试帖子标题 1004").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

                val expectedOdd = if (pureBlack) bgArgb else scArgb
                listOf(row0 to bgArgb, row1 to expectedOdd, row2 to bgArgb, row3 to expectedOdd).forEachIndexed { idx, (bounds, expected) ->
                    val cy = bounds.center.y.roundToInt()
                    for ((edgeName, x) in listOf("左缘" to leftX, "右缘" to rightX)) {
                        val actual = bmp.getPixel(x, cy)
                        val delta = maxOf(
                            abs(android.graphics.Color.red(actual) - android.graphics.Color.red(expected)),
                            abs(android.graphics.Color.green(actual) - android.graphics.Color.green(expected)),
                            abs(android.graphics.Color.blue(actual) - android.graphics.Color.blue(expected)),
                        )
                        assertTrue(
                            "SIDEBAR 模式 $label 行 $idx $edgeName 满宽斑马底色偏差过大（actual=#${Integer.toHexString(actual)}, expected=#${Integer.toHexString(expected)}, delta=$delta）",
                            delta <= 3,
                        )
                    }
                }
            }
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_switchViaDrawer_shortPage14Items_onlyRequestsPage1() = withAnimatorDurationScale(0f) {
        runSidebarShortPageRequestCapProbe(forumBItemCount = 14, collapseTopBarFirst = false)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_switchViaDrawer_shortPage15Items_onlyRequestsPage1() = withAnimatorDurationScale(0f) {
        runSidebarShortPageRequestCapProbe(forumBItemCount = 15, collapseTopBarFirst = false)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun sidebarMode_collapsedSwitch_shortPage14Items_onlyRequestsPage1() = withAnimatorDurationScale(0f) {
        runSidebarShortPageRequestCapProbe(forumBItemCount = 14, collapseTopBarFirst = true)
    }

    private fun ComposeUiTest.runSidebarShortPageRequestCapProbe(
        forumBItemCount: Int,
        collapseTopBarFirst: Boolean,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(context)
        val database = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val server = MockWebServer()
        val requestedTargets = CopyOnWriteArrayList<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var clientToClose: OkHttpClient? = null

        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val target = request.target
                    requestedTargets += target
                    val fid = Regex("fid=(\\d+)").find(target)?.groupValues?.get(1)?.toIntOrNull() ?: 2
                    val page = Regex("page=(\\d+)").find(target)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    val count = if (fid == 6 && page == 1) forumBItemCount else 30
                    val base = fid * 10000 + page * 100
                    val rows = (1..count).map { idx ->
                        syntheticRowHtml(fid = fid, tid = base + idx, title = "U22短页_${fid}_p${page}_$idx")
                    }
                    return gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 3))
                }
            }
            server.start()

            val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
            val settingsRepo = RecordingSettingsRepository(
                AppSettings(forumServer = serverUrl, forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            )
            val authRepo = OfflineAuthRepository()
            val client = HttpClientModule.provideOkHttpClient(
                siteCookieStore = InMemorySiteCookieStore(clock = { 1_700_000_000_000L }),
                userAgentProvider = UserAgentProvider { TEST_UA },
                transportInterceptor = TransportInterceptor(delegateFactory = { null }, isMainThread = { false }),
            ).also { clientToClose = it }
            val gateway = SiteAccessGateway(
                client = client,
                detector = ChallengeDetector(),
                solver = ChallengeSolver { SolveResult.Cancelled },
                clock = { 1_700_000_000_000L },
                gatewayScope = scope,
                solveTimeout = 5.seconds,
            )
            val forumHttpClient = ForumHttpClient(gateway, settingsRepo, authRepo)
            val realRepo = DefaultThreadListRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = EmptyBlacklistRepository(),
                browseHistoryDao = database.browseHistoryDao(),
                notifyRepository = FakeNotifyRepository(),
            )
            val loadMoreFids = CopyOnWriteArrayList<Int>()
            val countingRepo = object : ThreadListRepository by realRepo {
                override suspend fun loadMore(
                    query: ThreadListQuery,
                    minVisibleItems: Int,
                    maxAutoBackfillPages: Int,
                    priority: AccessPriority,
                ): ThreadListLoadResult {
                    loadMoreFids += query.fid
                    return realRepo.loadMore(query, minVisibleItems, maxAutoBackfillPages, priority)
                }
            }
            val detailRepo = OfflineThreadDetailRepository()
            val hostVm = NextAppHostViewModel(settingsRepo, detailRepo)
            val forumVm = ForumViewModel(
                countingRepo,
                OfflineSearchRepository(),
                settingsRepo,
                authRepo,
                gateway,
                todayProvider = { LocalDate.of(2026, 11, 30) },
            )
            val vmFactory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                    modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                    modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                    else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
                }
            }
            val owner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                override val viewModelStore: ViewModelStore = ViewModelStore()
                override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
            }

            var touchSlop = 0f
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                        NextAppRoot(
                            settingsFlow = settingsRepo.settings,
                            currentAccountFlow = authRepo.currentAccount,
                            smsUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                            notifyUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                            imageLoader = OfflineTestImageLoader,
                            hostViewModel = hostVm,
                            forumViewModel = forumVm,
                        )
                    }
                }
            }
            waitUntil(timeoutMillis = 5_000L) {
                ShadowLooper.idleMainLooper()
                onAllNodesWithText("U22短页_2_p1_1").fetchSemanticsNodes().isNotEmpty()
            }
            waitForIdle()

            if (collapseTopBarFirst) {
                val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
                onNode(verticalScrollMatcher()).performTouchInput {
                    down(center)
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -(titleRowHeightPx + 140f)))
                    advanceEventTime(200L)
                    moveBy(Offset.Zero)
                    up()
                }
                waitForIdle()
                runOnIdle { hostVm.selectSidebarEntry(ShellSidebarEntry.Forum(6)) }
            } else {
                onNodeWithContentDescription("展开侧栏").performClick()
                waitForIdle()
                onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(6))).performClick()
            }

            waitUntil(timeoutMillis = 5_000L) {
                ShadowLooper.idleMainLooper()
                onAllNodesWithText("U22短页_6_p1_1").fetchSemanticsNodes().isNotEmpty()
            }
            waitForIdle()
            repeat(10) {
                mainClock.advanceTimeByFrame()
                ShadowLooper.idleMainLooper()
            }
            waitUntil(timeoutMillis = 5_000L) {
                ShadowLooper.idleMainLooper()
                val s = forumVm.uiState.value
                !s.isLoading && !s.isLoadingMore
            }
            waitForIdle()

            val fid6Requests = requestedTargets.filter { it.contains("fid=6") }
            assertEquals(
                "SIDEBAR 模式切入 $forumBItemCount 条短页版块 B（collapse=$collapseTopBarFirst）必须严格只发 1 批第 1 页请求，实际=$fid6Requests",
                listOf("/forum/forumdisplay.php?fid=6&page=1"),
                fid6Requests,
            )
            assertEquals("不得误触发 loadMore()", 0, loadMoreFids.count { it == 6 })
        } finally {
            scope.cancel()
            clientToClose?.let {
                it.dispatcher.cancelAll()
                it.dispatcher.executorService.shutdownNow()
                it.connectionPool.evictAll()
            }
            server.close()
            database.close()
        }
    }

    // ---- 辅助方法 ----

    private fun verticalScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher("hasVerticalScrollAxisRange") { SemanticsProperties.VerticalScrollAxisRange in it.config }

    private fun tabMatcher(label: String): SemanticsMatcher = SemanticsMatcher("Tab($label)") { node ->
        val roleMatch = node.config.contains(SemanticsProperties.Role) && node.config[SemanticsProperties.Role] == Role.Tab
        val textMatch = node.config.contains(SemanticsProperties.Text) &&
            node.config[SemanticsProperties.Text].any { it.text == label }
        roleMatch && textMatch
    }

    private fun ComposeUiTest.scrollFirstListBy(deltaY: Float) {
        onAllNodes(verticalScrollMatcher(), useUnmergedTree = true).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, deltaY) }
        waitForIdle()
    }

    private fun ComposeUiTest.readVerticalScrollValue(): Float =
        onAllNodes(verticalScrollMatcher(), useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private class EmptyBlacklistRepository : BlacklistRepository {
        private val blocked = MutableStateFlow<Set<String>>(emptySet())
        override val blockedUsernames: StateFlow<Set<String>> = blocked.asStateFlow()
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow<Long?>(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) =
            BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), isEmptyConfirmed = true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
    }

    private fun syntheticRowHtml(fid: Int, tid: Int, title: String): String = """
        <tbody id="normalthread_$tid">
          <tr>
            <td class="folder"><img src="images/default/folder_new.gif" /></td>
            <td class="icon"></td>
            <th class="subject"><span><a href="viewthread.php?tid=$tid&amp;extra=page%3D1">$title</a></span></th>
            <td class="author"><cite><a href="space.php?uid=${1000 + tid}">作者$fid</a></cite><em>2026-11-30</em></td>
            <td class="nums"><strong>12</strong> / <em>345</em></td>
            <td class="lastpost"><em><a href="redirect.php?tid=$tid">2026-11-30 12:00</a></em><cite><a href="space.php?username=replier">replier</a></cite></td>
          </tr>
        </tbody>
    """.trimIndent()

    private fun syntheticForumHtml(fid: Int, rows: List<String>, currentPage: Int, lastPage: Int): String = """
        <!DOCTYPE html>
        <html>
        <head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /><title>Forum $fid</title></head>
        <body>
          <div id="umenu">
            <cite><a href="space.php?uid=42" class="noborder">HiUser</a></cite>
            <a href="logging.php?action=logout&amp;formhash=deadbeef">退出</a>
          </div>
          <div class="pages_btns"><div class="pages">
            <strong>$currentPage</strong>
            <a href="forumdisplay.php?fid=$fid&amp;page=$lastPage" class="last">... $lastPage</a>
          </div></div>
          <table class="datatable">${rows.joinToString("\n")}</table>
        </body>
        </html>
    """.trimIndent()

    private fun gbkHtmlResponse(html: String): MockResponse {
        val bytes = html.toByteArray(Charset.forName("GB18030"))
        return MockResponse.Builder()
            .code(200)
            .addHeader("Content-Type", "text/html; charset=gbk")
            .body(Buffer().write(bytes))
            .build()
    }

    companion object {
        private const val TEST_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
