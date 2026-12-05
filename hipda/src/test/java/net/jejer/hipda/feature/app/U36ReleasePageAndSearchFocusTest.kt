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
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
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
