package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.BrowseHistoryDao
import net.jejer.hipda.data.local.BrowseHistoryEntity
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
import net.jejer.hipda.feature.common.SearchMinePaneRenderer
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.routing.DeepLinkTarget
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.update.GITHUB_RELEASES_LATEST_URL
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U36 验收 1b（关于页「发布页」经生产链路打开 GitHub Releases）与验收 2（主动进入搜索自动聚焦并弹键盘）全链路测试。
 *
 * 全部经真实 `NextAppRoot` + 真实 `SearchMinePaneRendererImpl` / `SettingsProfilePaneRendererImpl`，键盘用录制替身。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class U36ReleasePageAndSearchFocusTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class RecordingKeyboardController : SoftwareKeyboardController {
        val showCalls = AtomicInteger(0)
        val hideCalls = AtomicInteger(0)
        override fun show() {
            showCalls.incrementAndGet()
        }

        override fun hide() {
            hideCalls.incrementAndGet()
        }
    }

    private class RecordingExternalLinkOpener : ExternalLinkOpener {
        val openedUrls = mutableListOf<String>()
        var resolves = true
        override fun open(rawUrl: String): Boolean {
            openedUrls += rawUrl
            return resolves
        }
    }

    // ---------------- 夹具 ----------------

    @androidx.compose.runtime.Composable
    private fun Root(
        harness: MultiPaneTestHarness,
        keyboard: RecordingKeyboardController,
        opener: RecordingExternalLinkOpener = RecordingExternalLinkOpener(),
        searchRenderer: SearchMinePaneRenderer? = searchRenderer(harness),
        settingsRenderer: SettingsProfilePaneRenderer? = settingsRenderer(harness),
        onBackDispatcher: (OnBackPressedDispatcher) -> Unit = {},
    ) {
        onBackDispatcher(checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher)
        ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides harness.parentOwner,
                LocalSoftwareKeyboardController provides keyboard,
            ) {
                NextAppRoot(
                    settingsFlow = harness.settingsRepo.settings,
                    currentAccountFlow = harness.authRepo.currentAccount,
                    smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                    notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                    imageLoader = OfflineTestImageLoader,
                    searchMinePaneRenderer = searchRenderer,
                    settingsProfilePaneRenderer = settingsRenderer,
                    externalLinkOpener = opener,
                    hostViewModel = harness.hostViewModel,
                    forumViewModel = harness.forumViewModel,
                )
            }
        }
    }

    private fun searchRenderer(harness: MultiPaneTestHarness): SearchMinePaneRenderer = SearchMinePaneRendererImpl(
        searchRepository = harness.searchRepo,
        favoriteRepository = EmptyFavoriteRepository,
        browseHistoryDao = EmptyBrowseHistoryDao,
        authRepository = harness.authRepo,
        settingsRepository = harness.settingsRepo,
        siteAccessGateway = harness.gateway,
    )

    private fun settingsRenderer(harness: MultiPaneTestHarness): SettingsProfilePaneRenderer = SettingsProfilePaneRendererImpl(
        appContext = ApplicationProvider.getApplicationContext(),
        settingsRepository = harness.settingsRepo,
        notificationScheduler = NoOpNotificationScheduler,
        imageLoader = OfflineTestImageLoader,
        authRepository = harness.authRepo,
        blacklistRepository = EmptyBlacklistRepository,
        userRepository = StubUserRepository,
        updateController = IdleUpdateController,
    )

    private fun searchInput() = composeRule.onNode(hasSetTextAction())

    // ---------------- 验收 1b：发布页 ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance1b_aboutReleasePage_viaProductionChain_opensGithubReleasesUrl() {
        val harness = MultiPaneTestHarness()
        val opener = RecordingExternalLinkOpener()
        composeRule.setContent { Root(harness, RecordingKeyboardController(), opener = opener) }
        composeRule.waitForIdle()

        composeRule.runOnIdle { harness.hostViewModel.openSettingsGroup(SettingsGroup.About, openDetailInSinglePane = true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发布页").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(GITHUB_RELEASES_LATEST_URL), opener.openedUrls)
        assertNull("发布页不得再打开旧版论坛帖", harness.hostViewModel.state.value.selectedThread)
    }

    // ---------------- 验收 2a ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2a_bottomPillSearch_focusesInputAndShowsKeyboardOnce() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()
        assertEquals("进入应用不得自动弹键盘", 0, keyboard.showCalls.get())

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithText("版块").assertIsDisplayed()
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())
        assertEquals("主动进入搜索不得隐藏键盘", 0, keyboard.hideCalls.get())
    }

    // ---------------- 验收 2b ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2b_searchThenOpenThreadAndBack_doesNotRefocus() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent { Root(harness, keyboard, onBackDispatcher = { dispatcher = it }) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().performTextInput("折叠屏")
        composeRule.waitForIdle()
        searchInput().performImeAction()
        composeRule.waitForIdle()
        val showsBeforeOpeningThread = keyboard.showCalls.get()

        composeRule.onNodeWithText("今日新帖测试标题 9001").performClick()
        composeRule.waitForIdle()
        assertEquals("9001", harness.hostViewModel.state.value.selectedThread?.tid)

        composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("版块").assertIsDisplayed()
        searchInput().assertIsNotFocused()
        assertEquals("从帖子返回搜索页不得重新弹键盘", showsBeforeOpeningThread, keyboard.showCalls.get())
    }

    // ---------------- 验收 2c ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2c_nonEmptyQueryDoesNotFocus_andClearingDoesNotFocus() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().performTextInput("墨水屏")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        val showsBeforeReentry = keyboard.showCalls.get()

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsNotFocused()
        assertEquals("搜索框已有内容时不得弹键盘", showsBeforeReentry, keyboard.showCalls.get())

        composeRule.onNodeWithContentDescription("清除").performClick()
        composeRule.waitForIdle()
        searchInput().assertIsNotFocused()
        assertEquals("点 × 清空后不得自己弹键盘", showsBeforeReentry, keyboard.showCalls.get())
    }

    // ---------------- 验收 2d ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2d_rotationWithSameViewModel_doesNotRefocus() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        val tester = StateRestorationTester(composeRule)
        tester.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())

        tester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        searchInput().assertIsNotFocused()
        assertEquals("旋转重建（同一 VM）不得重新弹键盘", 1, keyboard.showCalls.get())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2d_coldRestoredSearchPage_doesNotRefocus_untilSearchTappedAgain() {
        val firstRun = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        var harness by mutableStateOf(firstRun)
        var renderer by mutableStateOf(searchRenderer(firstRun))
        val tester = StateRestorationTester(composeRule)
        tester.setContent { Root(harness, keyboard, searchRenderer = renderer) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())

        // 进程回收：换一份全新的 VM / 仓库，只靠保存状态恢复到搜索页
        val secondRun = MultiPaneTestHarness()
        harness = secondRun
        renderer = searchRenderer(secondRun)
        tester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertEquals(ShellDestination.Search, secondRun.hostViewModel.state.value.selectedDestination)
        searchInput().assertIsNotFocused()
        assertEquals("冷启恢复到搜索页不得弹键盘", 1, keyboard.showCalls.get())

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsFocused()
        assertEquals("冷启后再点搜索要正常聚焦", 2, keyboard.showCalls.get())
    }

    // ---------------- 验收 2e ----------------

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun acceptance2e_expandedThreePaneSidebarSearch_focuses() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
        composeRule.waitForIdle()

        searchInput().assertIsDisplayed().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2e_narrowModalSidebarDrawerSearch_focusesAfterDrawerCloses() {
        val harness = MultiPaneTestHarness(AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("展开侧栏", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        searchInput().assertIsDisplayed().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())
    }

    // ---------------- 验收 2f ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2f_searchDeepLink_focuses() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.runOnIdle { harness.hostViewModel.applyDeepLink(DeepLinkTarget.Search) }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("版块").assertIsDisplayed()
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())
    }

    // ---------------- 修改轮 B1：未消费请求在离开搜索页时作废 ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun b1_unconsumedRequest_isInvalidatedWhenThreadOpensBeforeSearchRenders() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent { Root(harness, keyboard, onBackDispatcher = { dispatcher = it }) }
        composeRule.waitForIdle()

        // 同一批次内先切搜索再开帖：搜索页从未带着请求渲染过，请求必须作废
        composeRule.runOnIdle {
            val vm = harness.hostViewModel
            vm.applyDeepLink(DeepLinkTarget.Search)
            val token = vm.pendingSearchFocusRequest.value
            vm.openThread(ThreadNavArgs("1001", "测试帖子标题 1001", 2))
            assertFalse("同一批开帖后旧请求必须认领失败", vm.consumeSearchFocusRequest(token))
        }
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals("开帖后未消费请求必须作废", 0L, harness.hostViewModel.pendingSearchFocusRequest.value)

        composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        composeRule.waitForIdle()

        searchInput().assertIsDisplayed().assertIsNotFocused()
        assertEquals("返回搜索页不得补弹键盘", 0, keyboard.showCalls.get())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun b1_unconsumedRequest_isInvalidatedBySmsConversationDeepLink() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            harness.hostViewModel.applyDeepLink(DeepLinkTarget.Search)
            harness.hostViewModel.applyDeepLink(DeepLinkTarget.SmsConversation("2001"))
        }
        composeRule.waitForIdle()
        assertEquals(0L, harness.hostViewModel.pendingSearchFocusRequest.value)

        composeRule.runOnIdle { harness.hostViewModel.applyDeepLink(DeepLinkTarget.Search) }
        composeRule.waitForIdle()
        // 这一条是新签发的请求：会聚焦一次；旧请求不得让它额外多弹一次
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun b1_unconsumedRequest_isInvalidatedByBackToForum() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            harness.hostViewModel.applyDeepLink(DeepLinkTarget.Search)
            harness.hostViewModel.handleBack(ShellPaneLayoutMode.SinglePane)
        }
        composeRule.waitForIdle()
        assertEquals("返回论坛后未消费请求必须作废", 0L, harness.hostViewModel.pendingSearchFocusRequest.value)
        assertEquals(0, keyboard.showCalls.get())

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())
    }

    // ---------------- 修改轮 B2：单调递增请求号 ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun b2_rapidDoubleRequest_getsDistinctNumbers_andOldTokenCannotClaimNewRequest() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.runOnIdle {
            val vm = harness.hostViewModel
            vm.applyDeepLink(DeepLinkTarget.Search)
            val first = vm.pendingSearchFocusRequest.value
            vm.selectSidebarEntry(ShellSidebarEntry.Search)
            val second = vm.pendingSearchFocusRequest.value
            assertTrue("两次请求必须拿到不同请求号：$first / $second", second > first)
            assertFalse("旧请求号不得认领新请求", vm.consumeSearchFocusRequest(first))
            assertEquals("旧持有者不得清掉新请求", second, vm.pendingSearchFocusRequest.value)
        }
        composeRule.waitForIdle()

        searchInput().assertIsFocused()
        assertEquals("新请求仍要聚焦一次", 1, keyboard.showCalls.get())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun b2_secondSearchTapOnSamePage_focusesAgainAfterConsume() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsFocused()
        assertEquals(1, keyboard.showCalls.get())

        // 消费后同一页再点搜索：请求号已递增，不能与上一次撞号而漏掉
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.waitForIdle()
        searchInput().assertIsFocused()
        assertEquals("同一页再次点搜索要再聚焦一次", 2, keyboard.showCalls.get())
    }

    // ---------------- 修改轮 3 B3：首次组合就要把焦点/键盘交到输入框 ----------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun r3_firstSearchCompositionWithPendingRequest_stillFocusesAndShowsKeyboardUnderFrameControl() {
        val harness = MultiPaneTestHarness()
        val keyboard = RecordingKeyboardController()
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent { Root(harness, keyboard) }
        // 手动推进首帧：组合 + 布局 + effect 派发都在这里发生，等价于「effect 早于输入框首次测量」的压力构造
        repeat(2) { composeRule.mainClock.advanceTimeByFrame() }

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Search)).performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()

        assertEquals("首次组合的搜索页必须弹出一次键盘", 1, keyboard.showCalls.get())
        searchInput().assertIsFocused()
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("后续帧不得再补弹", 1, keyboard.showCalls.get())
    }

    // ---------------- 修改轮 B3：抽屉退场期间开帖不得抢焦点（V-U36 探针场景） ----------------

    @Test
    @Config(qualifiers = "w749dp-h891dp-xhdpi")
    fun b3_threadOpenedWhileModalDrawerExits_doesNotFocusTheSearchBesideIt() {
        val harness = MultiPaneTestHarness(AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        val keyboard = RecordingKeyboardController()
        composeRule.setContent { Root(harness, keyboard) }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("展开侧栏", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        // 冻结帧推进：点侧栏「搜索」后只前进两帧，抽屉仍在退场
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeByFrame()
        assertEquals("抽屉还在退场时不得先弹键盘", 0, keyboard.showCalls.get())
        assertTrue(
            "焦点还没拿到时不得提前认领请求（认领即丢失，键盘就不会再弹）",
            harness.hostViewModel.pendingSearchFocusRequest.value > 0L,
        )

        composeRule.runOnIdle { harness.hostViewModel.openThread(ThreadNavArgs("1005", "抽屉退场开帖", 2)) }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1005").assertIsDisplayed()
        searchInput().assertIsNotFocused()
        assertEquals("抽屉退场期间开帖后不得再补弹键盘", 0, keyboard.showCalls.get())
    }
}

// ---------------- 离线替身 ----------------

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

private object EmptyBrowseHistoryDao : BrowseHistoryDao {
    override fun observeRecent(limit: Int) = MutableStateFlow<List<BrowseHistoryEntity>>(emptyList())
    override fun observeVisitedTids() = emptyFlow<List<String>>()
    override suspend fun upsert(entity: BrowseHistoryEntity) = Unit
    override suspend fun delete(tid: String) = Unit
    override suspend fun restore(entity: BrowseHistoryEntity) = Unit
    override suspend fun trimTo(max: Int) = Unit
}

private object NoOpNotificationScheduler : NotificationScheduler {
    override fun syncSchedule(notificationsEnabled: Boolean) = Unit
    override suspend fun syncFromSettings() = Unit
    override fun schedule() = Unit
    override fun cancel() = Unit
}

private object EmptyBlacklistRepository : BlacklistRepository {
    override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
    override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
    override fun isBlocked(username: String): Boolean = false
    override suspend fun syncBlacklist(priority: AccessPriority): BlacklistSyncResult =
        BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), isEmptyConfirmed = true)
    override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult =
        BlacklistMutationResult.Success(username, emptySet())
    override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult =
        BlacklistMutationResult.Success(username, emptySet())
}

private object StubUserRepository : UserRepository {
    override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult = error("unused")
    override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult = error("unused")
}

private object IdleUpdateController : UpdateController {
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
}
