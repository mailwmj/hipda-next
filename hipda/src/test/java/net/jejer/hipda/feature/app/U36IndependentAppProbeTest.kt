package net.jejer.hipda.feature.app

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.WindowLayoutInfo
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableStateFlow
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.feature.common.AppIntentConstants
import net.jejer.hipda.feature.common.MessagesPaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class U36IndependentAppProbeTest {
    @get:Rule
    val ui = createComposeRule()

    private val keyboard = KeyboardRecorder()
    private val harnesses = mutableListOf<MultiPaneTestHarness>()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private lateinit var backDispatcher: OnBackPressedDispatcher
    private var animatorScale = 1f

    @Before
    fun enableAnimatedTransitions() {
        animatorScale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @After
    fun clearViewModelsAndRestoreAnimatorScale() {
        ui.runOnUiThread { harnesses.forEach { it.parentOwner.viewModelStore.clear() } }
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, animatorScale)
    }

    @Test
    fun bottomPillSearchFocusesAndShowsExactlyOnce() {
        ui.setContent { Root() }
        tapBottom(ShellDestination.Search)
        assertSearchOpenedOnce()
    }

    @Test
    @Config(qualifiers = "w640dp-h891dp-xhdpi")
    fun iconRailSearchFocusesAndShowsExactlyOnce() {
        ui.setContent { Root() }
        ui.onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
        ui.onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
        tapSidebarSearch()
        assertSearchOpenedOnce()
    }

    @Test
    fun narrowModalSearchWaitsForTheDrawerAndShowsExactlyOnce() {
        val harness = harness(narrowDrawer = true)
        ui.setContent { Root(harness) }
        openDrawer(narrow = true)
        tapSidebarSearch()
        ui.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertSearchOpenedOnce()
    }

    @Test
    @Config(qualifiers = "w900dp-h891dp-xhdpi")
    fun expandedPermanentSidebarSearchFocusesAndShowsExactlyOnce() {
        ui.setContent { Root() }
        ui.onNodeWithTag(HiShellTestTags.BottomPill).assertDoesNotExist()
        ui.onNodeWithText("搜索").assertIsDisplayed()
        tapSidebarSearch()
        assertSearchOpenedOnce()
    }

    @Test
    @Config(qualifiers = "w749dp-h891dp-xhdpi")
    fun separatingHingePillSearchFocusesAndShowsExactlyOnce() {
        val layout = MutableStateFlow(hingeLayout(separating = true))
        withWindowLayoutFlow(layout) {
            ui.setContent { Root() }
            ui.onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
            ui.onNodeWithText("选一篇帖子开始阅读").assertIsDisplayed()
            tapBottom(ShellDestination.Search)
            assertSearchOpenedOnce()
        }
    }

    @Test
    fun systemBackFromARealSearchResultDoesNotFocusOrShowAgain() {
        val harness = harness()
        ui.setContent { Root(harness) }
        tapBottom(ShellDestination.Search)
        assertSearchOpenedOnce()
        editable().performTextInput("离线结果")
        editable().performImeAction()
        val result = ui.onNodeWithText("今日新帖测试标题 9001")
        result.assertIsDisplayed().performClick()
        ui.onNodeWithText("测试帖子标题 9001").assertIsDisplayed()
        ui.runOnIdle { backDispatcher.onBackPressed() }
        result.assertIsDisplayed()
        editable().assertTextEquals("离线结果").assertIsNotFocused()
        assertShows(1)
    }

    @Test
    @Config(qualifiers = "w900dp-h891dp-xhdpi")
    fun rotationDoesNotRefocusOrShowAgain() {
        val harness = harness()
        val window = mutableStateOf(DpSize(411.dp, 891.dp))
        val restoration = StateRestorationTester(ui)
        restoration.setContent {
            MultiPaneResizableWindowHost(window.value) { Root(harness) }
        }
        tapBottom(ShellDestination.Search)
        assertSearchOpenedOnce()
        ui.runOnIdle { window.value = DpSize(891.dp, 411.dp) }
        restoration.emulateSavedInstanceStateRestore()
        assertUnfocusedSearch(shows = 1)
    }

    @Test
    @Config(qualifiers = "w900dp-h891dp-xhdpi")
    fun foldingAndUnfoldingAcrossBreakpointsDoesNotShowAgain() {
        val layout = MutableStateFlow(WindowLayoutInfo(emptyList()))
        val window = mutableStateOf(DpSize(411.dp, 891.dp))
        val harness = harness()
        withWindowLayoutFlow(layout) {
            ui.setContent { MultiPaneResizableWindowHost(window.value) { Root(harness) } }
            tapBottom(ShellDestination.Search)
            assertSearchOpenedOnce()

            ui.runOnIdle {
                window.value = DpSize(749.dp, 891.dp)
                layout.value = hingeLayout(separating = true)
            }
            ui.onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
            ui.onNodeWithText("选一篇帖子开始阅读").assertIsDisplayed()
            editable().assertIsDisplayed()
            assertShows(1)

            ui.runOnIdle {
                window.value = DpSize(900.dp, 891.dp)
                layout.value = hingeLayout(separating = false)
            }
            ui.onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed()
            editable().assertIsDisplayed()
            assertShows(1)

            ui.runOnIdle {
                window.value = DpSize(411.dp, 891.dp)
                layout.value = WindowLayoutInfo(emptyList())
            }
            ui.onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed()
            editable().assertIsDisplayed()
            assertShows(1)
        }
    }

    @Test
    fun revisitingANonemptySearchAndClearingItDoNotShowAgain() {
        ui.setContent { Root() }
        tapBottom(ShellDestination.Search)
        assertSearchOpenedOnce()
        editable().performTextInput("未提交的查询")
        tapBottom(ShellDestination.Forum)
        editable().assertDoesNotExist()
        tapBottom(ShellDestination.Search)
        editable().assertTextEquals("未提交的查询").assertIsNotFocused()
        assertShows(1)
        ui.onNodeWithContentDescription("清除").performClick()
        assertUnfocusedSearch(shows = 1)
    }

    @Test
    fun restoredSearchWithNewViewModelsStaysQuietUntilTheNextExplicitEntry() {
        val initial = harness()
        val restarted = harness()
        var active = initial
        val restoration = StateRestorationTester(ui)
        restoration.setContent { Root(active) }
        tapBottom(ShellDestination.Search)
        assertSearchOpenedOnce()
        ui.runOnIdle { active = restarted }
        restoration.emulateSavedInstanceStateRestore()
        assertUnfocusedSearch(shows = 1)
        tapBottom(ShellDestination.Forum)
        editable().assertDoesNotExist()
        tapBottom(ShellDestination.Search)
        editable().assertIsFocused()
        assertShows(2)
    }

    @Test
    fun messagesMineAndForumNavigationNeverShowsSearchKeyboard() {
        ui.setContent { Root() }
        tapBottom(ShellDestination.Messages)
        tapBottom(ShellDestination.Mine)
        tapBottom(ShellDestination.Forum)
        tapBottom(ShellDestination.Mine)
        editable().assertDoesNotExist()
        assertShows(0)
    }

    @Test
    fun leavingDuringDrawerExitDoesNotStealFocusFromTheNextInput() {
        val harness = harness(narrowDrawer = true)
        ui.setContent { Root(harness, messages = MessagesWithInput) }
        beginSearchDuringDrawerExit(harness, narrow = true)

        // Deliver the next navigation while the drawer still intercepts touch input.
        ui.runOnUiThread { submit(harness, AppIntentConstants.INTENT_SMS) }
        ui.mainClock.advanceTimeUntil(timeoutMillis = 450) {
            ui.onAllNodes(hasTestTag(HiShellTestTags.SidebarModalDrawer)).fetchSemanticsNodes().isEmpty()
        }
        val destinationInput = ui.onNodeWithTag(MessageInputTag)
        destinationInput.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus)
        destinationInput.assertIsFocused()
        ui.mainClock.advanceTimeBy(550)
        destinationInput.assertIsFocused()
        ui.onNodeWithText("搜索标题、正文或作者").assertDoesNotExist()
        assertShows(0)
    }

    @Test
    @Config(qualifiers = "w749dp-h891dp-xhdpi")
    fun openingAThreadDuringDrawerExitDoesNotFocusTheSearchBesideIt() {
        val harness = harness()
        ui.setContent { Root(harness) }
        beginSearchDuringDrawerExit(harness)
        ui.runOnUiThread { harness.hostViewModel.openThread(ThreadNavArgs("1001", "测试帖子标题 1001")) }
        ui.mainClock.advanceTimeBy(550)
        ui.mainClock.autoAdvance = true
        ui.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
        val search = editable().assertIsDisplayed().fetchSemanticsNode()
        val focused = search.config.getOrNull(SemanticsProperties.Focused)
        val shows = ui.runOnIdle { keyboard.shows }
        assertEquals("Search focused and keyboard show calls after opening a thread", false to 0, focused to shows)
    }

    @Test
    fun doubleTappingSearchKeepsFocusAndShowsOncePerExplicitEntry() {
        ui.setContent { Root() }
        // 同一帧内连点两次：两个请求号都在首次组合前签发，界面只兑现最后一个，弹一次键盘
        ui.mainClock.autoAdvance = false
        tapBottom(ShellDestination.Search)
        tapBottom(ShellDestination.Search)
        ui.mainClock.advanceTimeBy(500)
        ui.mainClock.autoAdvance = true
        editable().assertIsDisplayed().assertIsFocused()
        assertShows(1)
        // 焦点稳定后再点一次：已消费的旧请求号不能挡住新请求，仍聚焦且再弹一次
        tapBottom(ShellDestination.Search)
        editable().assertIsFocused()
        assertShows(2)
    }

    @Test
    @Config(qualifiers = "w749dp-h891dp-xhdpi")
    fun switchingToMessagesDuringDrawerExitDoesNotFocusOrShowSearchKeyboard() {
        val harness = harness()
        ui.setContent { Root(harness, messages = MessagesWithInput) }
        beginSearchDuringDrawerExit(harness)

        ui.runOnUiThread { submit(harness, AppIntentConstants.INTENT_SMS) }
        ui.mainClock.advanceTimeUntil(timeoutMillis = 450) {
            ui.onAllNodes(hasTestTag(HiShellTestTags.SidebarModalDrawer)).fetchSemanticsNodes().isEmpty()
        }
        val destinationInput = ui.onNodeWithTag(MessageInputTag)
        destinationInput.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus)
        destinationInput.assertIsFocused()
        ui.mainClock.advanceTimeBy(550)
        destinationInput.assertIsFocused()
        ui.onNodeWithText("搜索标题、正文或作者").assertDoesNotExist()
        assertShows(0)
    }

    @Test
    fun coldSearchIntentFocusesAndShowsExactlyOnce() {
        val harness = harness()
        submit(harness, AppIntentConstants.INTENT_SEARCH)
        ui.setContent { Root(harness) }
        assertSearchOpenedOnce()
    }

    @Test
    fun warmSearchIntentFocusesAndShowsExactlyOnce() {
        val harness = harness()
        ui.setContent { Root(harness) }
        tapBottom(ShellDestination.Mine)
        editable().assertDoesNotExist()
        ui.runOnIdle { submit(harness, AppIntentConstants.INTENT_SEARCH) }
        assertSearchOpenedOnce()
    }

    @Test
    fun aboutReleaseRowForwardsTheUrlWithoutOpeningAThread() {
        val opens = mutableListOf<String>()
        val harness = harness()
        openAbout(harness, ExternalLinkOpener { url -> opens.add(url); true })
        ui.onNodeWithText("发布页").performClick()
        ui.runOnIdle {
            assertEquals(listOf(ReleaseUrl), opens)
            assertNull(harness.hostViewModel.state.value.selectedThread)
        }
        ui.onNodeWithText("发布页").assertIsDisplayed()
    }

    @Test
    fun aboutReleaseRowDisplaysTheNoBrowserSnackbarWhenOpeningFails() {
        val opens = mutableListOf<String>()
        openAbout(harness(), ExternalLinkOpener { url -> opens.add(url); false })
        ui.onNodeWithText("发布页").performClick()
        ui.onNodeWithText("未找到可用的浏览器").assertIsDisplayed()
        ui.runOnIdle { assertEquals(listOf(ReleaseUrl), opens) }
    }

    private fun harness(narrowDrawer: Boolean = false) =
        MultiPaneTestHarness(
            AppSettings(forumSwitchStyle = if (narrowDrawer) ForumSwitchStyle.SIDEBAR else ForumSwitchStyle.TABS),
        ).also(harnesses::add)

    @Composable
    private fun Root(
        appHarness: MultiPaneTestHarness? = null,
        opener: ExternalLinkOpener? = null,
        messages: MessagesPaneRenderer? = null,
    ) {
        val app = appHarness ?: remember { harness() }
        val search = remember(app) {
            SearchMinePaneRendererImpl(
                app.searchRepo, unused(), unused(), app.authRepo, app.settingsRepo, app.gateway,
            )
        }
        val settings = if (opener == null) null else remember(app) {
            SettingsProfilePaneRendererImpl(
                context, app.settingsRepo, unused(), OfflineTestImageLoader,
                app.authRepo, unused(), unused(), idleUpdateController(),
            )
        }
        backDispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
        ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides app.parentOwner,
                LocalSoftwareKeyboardController provides keyboard,
            ) {
                NextAppRoot(
                    settingsFlow = app.settingsRepo.settings,
                    currentAccountFlow = app.authRepo.currentAccount,
                    smsUnreadCountFlow = app.smsUnread,
                    notifyUnreadCountFlow = app.notifyUnread,
                    imageLoader = OfflineTestImageLoader,
                    messagesPaneRenderer = messages,
                    searchMinePaneRenderer = search,
                    settingsProfilePaneRenderer = settings,
                    externalLinkOpener = opener,
                    hostViewModel = app.hostViewModel,
                    forumViewModel = app.forumViewModel,
                )
            }
        }
    }

    private fun openAbout(harness: MultiPaneTestHarness, opener: ExternalLinkOpener) {
        ui.setContent { Root(harness, opener) }
        tapBottom(ShellDestination.Mine)
        ui.onNodeWithText("设置").performClick()
        ui.onNodeWithText("关于").performClick()
        ui.onNodeWithText("发布页").assertIsDisplayed()
    }

    private fun editable() = ui.onNode(hasSetTextAction())

    private fun assertSearchOpenedOnce() {
        editable().assertIsDisplayed().assertIsFocused()
        assertShows(1)
    }

    private fun assertUnfocusedSearch(shows: Int) {
        ui.onNode(hasSetTextAction() and hasText("搜索标题、正文或作者"))
            .assertIsDisplayed().assertIsNotFocused()
        assertShows(shows)
    }

    private fun assertShows(expected: Int) = ui.runOnIdle {
        assertEquals("SoftwareKeyboardController.show() calls", expected, keyboard.shows)
    }

    private fun tapBottom(destination: ShellDestination) =
        ui.onNodeWithTag(HiShellTestTags.navItem(destination)).performClick()

    private fun tapSidebarSearch() =
        ui.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search)).performClick()

    private fun openDrawer(narrow: Boolean) {
        val toggle = if (narrow) ui.onNodeWithContentDescription("展开侧栏", substring = true)
        else ui.onNodeWithTag(HiShellTestTags.SidebarToggleButton)
        toggle.performClick()
        ui.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
    }

    private fun beginSearchDuringDrawerExit(harness: MultiPaneTestHarness, narrow: Boolean = false) {
        openDrawer(narrow)
        ui.mainClock.autoAdvance = false
        tapSidebarSearch()
        repeat(2) { ui.mainClock.advanceTimeByFrame() }
        ui.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        ui.runOnIdle { assertEquals(ShellDestination.Search, harness.hostViewModel.state.value.selectedDestination) }
        assertShows(0)
    }

    private fun submit(harness: MultiPaneTestHarness, action: String) {
        harness.hostViewModel.submitIncomingIntent(MainActivity.sanitizeIncomingIntent(Intent(action)))
    }

    private fun hingeLayout(separating: Boolean) = verticalHingeLayoutInfo(
        leftDp = 371f, rightDp = 378f, heightDp = 891f, density = 2f, isSeparating = separating,
    )

    private class KeyboardRecorder : SoftwareKeyboardController {
        var shows = 0
            private set

        override fun show() { shows++ }
        override fun hide() = Unit
    }

    private companion object {
        const val ReleaseUrl = "https://github.com/mailwmj/hipda-next/releases/latest"
        const val MessageInputTag = "message-input-focus-witness"

        inline fun <reified T : Any> unused(): T {
            val type = T::class.java
            return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
                error("Unexpected call to offline dependency: ${type.simpleName}.${method.name}")
            } as T
        }

        fun idleUpdateController(): UpdateController {
            val unused = unused<UpdateController>()
            return object : UpdateController by unused {
                override val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
            }
        }

        val MessagesWithInput = object : MessagesPaneRenderer {
            @Composable
            override fun ListContent(
                entry: ShellSidebarEntry,
                isSidebar: Boolean,
                showBack: Boolean,
                onBack: (() -> Unit)?,
                selectedConversationUid: String?,
                onSelectMessageEntry: (ShellSidebarEntry) -> Unit,
                onOpenConversation: (SmsConversationArgs) -> Unit,
                onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenUserProfile: (String, String, Boolean) -> Unit,
                onOpenLogin: () -> Unit,
                contentPadding: PaddingValues,
                listState: LazyListState,
            ) {
                BasicTextField(
                    state = rememberTextFieldState(),
                    modifier = Modifier.padding(24.dp).width(160.dp).height(48.dp).testTag(MessageInputTag),
                )
            }

            @Composable
            override fun ConversationContent(
                args: SmsConversationArgs,
                showBack: Boolean,
                onBack: () -> Unit,
                onOpenUserProfile: (String, String, Boolean) -> Unit,
                onOpenLogin: () -> Unit,
                contentPadding: PaddingValues,
            ) = error("Probe exercises only the message list")
        }
    }
}
