package net.jejer.hipda.feature.messages

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.app.DetailDrilldownEntry
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.NextAppState
import net.jejer.hipda.feature.app.NextAppStateSaver
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsMessageItem
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.user.UserProfile
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * M1 验收 4–5 端到端 UI 行为测试（全离线，经真实 `NextAppRoot` + `MessagesPaneRendererImpl` + `SettingsProfilePaneRendererImpl`）：
 * 4. 仅提醒未读时从其他目的地进入消息页直落「提醒」，其余组合维持默认标签且手动切换不受干预；
 * 5. 短消息会话列表（宽 40dp / 窄 20dp）与对话气泡（32dp）对方头像具 `≥ 48×48dp` 触控区、`Role.Button`
 *    与无障碍描述，点击直达资料页「TA 的帖子」并加载帖子列表，空 uid 不可点、不触发会话打开、不干扰长按复制；
 *    手动切至「资料」后配置变更与 `StateRestorationTester` 恢复均保「资料」，关闭再点同 uid 获新 `navId` 重落「TA 的帖子」。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = FeatureScreenshotQualifiers.PHONE_411_891,
)
class MessagesEntryAndAvatarNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    // -------------------------------------------------------------------------
    // 验收 4：仅提醒未读时进入消息页直落「提醒」
    // -------------------------------------------------------------------------

    @Test
    fun messagesEntry_notifyOnlyUnreadLandsOnNotifyTab_andOtherCasesKeepDefaultAndAllowManualSwitch() {
        val harness = MultiPaneTestHarness()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        // 构造离线提醒夹具（非空 notice.php 真实 DOM 尚无样本，按 NotifyParser 契约构造）
        val notifyEntry = NotifyEntry(
            key = "n1",
            item = NotifyItem(
                kind = NotifyKind.REPLY,
                title = "有人回复了你的帖子",
                info = "Alice 回复了您",
                author = "Alice",
                authorUid = "20001",
                avatarUrl = null,
                tid = "1001",
                pid = "10",
                time = "2026-11-30 10:00",
                isNew = true,
            ),
            isRead = false,
        )
        val smsRepo = FakeSmsRepository(
            initialConversations = listOf(
                SmsConversationItem("20001", "Alice", null, "2026-11-30 09:00", "短消息内容", isNew = false),
            ),
        )
        val notifyRepo = FakeNotifyRepository(initialEntries = listOf(notifyEntry), initialSmsUnread = 0)
        val authRepo = FakeAuthRepository(signedIn = true)
        val messagesRenderer = MessagesPaneRendererImpl(smsRepo, notifyRepo, authRepo, idleGateway(scope))

        harness.smsUnread.value = 0
        harness.notifyUnread.value = 2

        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread,
                        notifyUnreadCountFlow = harness.notifyUnread,
                        imageLoader = OfflineTestImageLoader,
                        messagesPaneRenderer = messagesRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            composeRule.waitForIdle()
            assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            // 1. smsUnread == 0 && notifyUnread > 0 -> 点击底部「消息」直落「提醒」标签并加载提醒
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
            composeRule.waitForIdle()
            assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)
            assertEquals(ShellSidebarEntry.Notify, harness.hostViewModel.state.value.activeMessageEntry)
            assertEquals(ShellSidebarEntry.Notify, harness.hostViewModel.state.value.selectedSidebarEntry)
            composeRule.onNodeWithText("提醒").assertIsSelected()
            composeRule.onNodeWithText("有人回复了你的帖子").assertIsDisplayed()

            // 2. 消息页内手动切回「短消息」正常生效，不受干预
            composeRule.onNodeWithText("短消息").performClick()
            composeRule.waitForIdle()
            assertEquals(ShellSidebarEntry.Sms, harness.hostViewModel.state.value.activeMessageEntry)
            composeRule.onNodeWithText("短消息").assertIsSelected()
            composeRule.onNodeWithText("Alice").assertIsDisplayed()

            // 3. 切回论坛，改为 smsUnread > 0 && notifyUnread > 0 -> 保持默认/原标签「短消息」
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
            composeRule.waitForIdle()
            harness.smsUnread.value = 1
            harness.notifyUnread.value = 2
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
            composeRule.waitForIdle()
            assertEquals(ShellSidebarEntry.Sms, harness.hostViewModel.state.value.activeMessageEntry)
            composeRule.onNodeWithText("短消息").assertIsSelected()

            // 4. 切回论坛，改为 0 / 0 -> 保持原标签「短消息」
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
            composeRule.waitForIdle()
            harness.smsUnread.value = 0
            harness.notifyUnread.value = 0
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
            composeRule.waitForIdle()
            assertEquals(ShellSidebarEntry.Sms, harness.hostViewModel.state.value.activeMessageEntry)
            composeRule.onNodeWithText("短消息").assertIsSelected()
        } finally {
            scope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // 验收 5a：会话列表头像（宽 40dp / 窄 20dp）触控区 ≥ 48dp、直达「TA 的帖子」、空 uid 不可点
    // -------------------------------------------------------------------------

    @Test
    fun smsListAvatar_wideAndCompact_has48dpTouchTarget_opensPeerThreadsTab_doesNotOpenConversation_andIgnoresBlankUid() {
        val harness = MultiPaneTestHarness()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val authRepo = FakeAuthRepository(signedIn = true)
        val userRepo = FakePeerUserRepository()
        val smsRepo = FakeSmsRepository(
            initialConversations = listOf(
                SmsConversationItem("20001", "Alice", null, "2026-11-30 09:05", "第一条摘要", isNew = true),
                SmsConversationItem("", "NoUidPeer", null, "2026-11-30 08:00", "无编号会话", isNew = false),
            ),
        )
        val messagesRenderer = MessagesPaneRendererImpl(smsRepo, FakeNotifyRepository(), authRepo, idleGateway(scope))
        val settingsProfileRenderer = createSettingsProfileRenderer(harness, authRepo, userRepo)
        harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Sms)
        var containerWidthDp by mutableStateOf(411.dp)

        try {
            composeRule.setContent {
                Box(Modifier.width(containerWidthDp).fillMaxSize()) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = authRepo.currentAccount,
                            smsUnreadCountFlow = harness.smsUnread,
                            notifyUnreadCountFlow = harness.notifyUnread,
                            imageLoader = OfflineTestImageLoader,
                            messagesPaneRenderer = messagesRenderer,
                            settingsProfilePaneRenderer = settingsProfileRenderer,
                            hostViewModel = harness.hostViewModel,
                            forumViewModel = harness.forumViewModel,
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 1. 411dp 宽：40dp 头像触控区 >= 48×48dp、Role.Button、空 uid 不可点
            val wideAvatarNode = composeRule.onNodeWithContentDescription("Alice 头像")
                .assertIsDisplayed()
                .assertHasClickAction()
                .fetchSemanticsNode()
            assertEquals(Role.Button, wideAvatarNode.config[SemanticsProperties.Role])
            assertEquals("TA 的帖子", wideAvatarNode.config[SemanticsActions.OnClick].label)
            val wideTouchW = with(composeRule.density) { wideAvatarNode.touchBoundsInRoot.width.toDp().value }
            val wideTouchH = with(composeRule.density) { wideAvatarNode.touchBoundsInRoot.height.toDp().value }
            assertTrue("宽屏 40dp 头像触控宽应 >= 48dp，实际=$wideTouchW", wideTouchW >= 47.5f)
            assertTrue("宽屏 40dp 头像触控高应 >= 48dp，实际=$wideTouchH", wideTouchH >= 47.5f)
            composeRule.onNodeWithContentDescription("NoUidPeer 头像").assertDoesNotExist()

            // 点击头像直达资料页「TA 的帖子」，不打开会话
            composeRule.onNodeWithContentDescription("Alice 头像").performClick()
            composeRule.waitForIdle()
            assertNull("点头像不得触发整行打开会话", harness.hostViewModel.state.value.selectedSmsConversation)
            val pushedWide = harness.hostViewModel.state.value.detailDrilldownStack.last() as DetailDrilldownEntry.UserProfile
            assertEquals("20001", pushedWide.uid)
            assertTrue("应带 openThreadsTab=true", pushedWide.openThreadsTab)
            composeRule.onNodeWithText("TA 的帖子").assertIsSelected()
            composeRule.onNodeWithText("Alice 的主题帖 1").assertIsDisplayed()
            assertTrue("应已加载用户帖子列表", userRepo.threadsCalls.get() >= 1)

            // 返回列表并切 274dp 窄中栏验证 20dp 内联头像同样 >= 48×48dp 且可直达「TA 的帖子」
            composeRule.runOnIdle { harness.hostViewModel.popDetailDrilldown() }
            containerWidthDp = 274.dp
            composeRule.waitForIdle()

            val compactAvatarNode = composeRule.onNodeWithContentDescription("Alice 头像")
                .assertIsDisplayed()
                .assertHasClickAction()
                .fetchSemanticsNode()
            assertEquals(Role.Button, compactAvatarNode.config[SemanticsProperties.Role])
            val compactTouchW = with(composeRule.density) { compactAvatarNode.touchBoundsInRoot.width.toDp().value }
            val compactTouchH = with(composeRule.density) { compactAvatarNode.touchBoundsInRoot.height.toDp().value }
            assertTrue("窄中栏 20dp 头像触控宽应 >= 48dp，实际=$compactTouchW", compactTouchW >= 47.5f)
            assertTrue("窄中栏 20dp 头像触控高应 >= 48dp，实际=$compactTouchH", compactTouchH >= 47.5f)

            composeRule.onNodeWithContentDescription("Alice 头像").performClick()
            composeRule.waitForIdle()
            assertNull(harness.hostViewModel.state.value.selectedSmsConversation)
            composeRule.onNodeWithText("TA 的帖子").assertIsSelected()
            composeRule.onNodeWithText("Alice 的主题帖 1").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // 验收 5b：短消息气泡头像触控区 ≥ 48dp、进「TA 的帖子」、顶栏标题保「资料」、长按复制不受干扰、空 uid 不可点
    // -------------------------------------------------------------------------

    @Test
    fun smsBubbleAvatar_has48dpTouchTarget_opensPeerThreadsTab_keepsTopBarInfoAndLongPressCopy_andIgnoresBlankUid() {
        val harness = MultiPaneTestHarness()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val authRepo = FakeAuthRepository(signedIn = true)
        val userRepo = FakePeerUserRepository()
        val smsRepo = FakeSmsRepository(
            initialMessages = listOf(
                SmsMessageItem(uid = "20001", author = "Alice", avatarUrl = null, time = "10:00", contentHtml = "你好呀对方气泡", isMine = false, isNew = false),
                SmsMessageItem(uid = "10000", author = "HiUser", avatarUrl = null, time = "10:01", contentHtml = "我自己的回复", isMine = true, isNew = false),
            ),
        )
        val messagesRenderer = MessagesPaneRendererImpl(smsRepo, FakeNotifyRepository(), authRepo, idleGateway(scope))
        val settingsProfileRenderer = createSettingsProfileRenderer(harness, authRepo, userRepo)
        harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Sms)
        harness.hostViewModel.openSmsConversation(SmsConversationArgs("20001", "Alice"))

        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread,
                        notifyUnreadCountFlow = harness.notifyUnread,
                        imageLoader = OfflineTestImageLoader,
                        messagesPaneRenderer = messagesRenderer,
                        settingsProfilePaneRenderer = settingsProfileRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. 对方 32dp 气泡头像触控区 >= 48×48dp、Role.Button；己方无头像
            val bubbleAvatar = composeRule.onNodeWithContentDescription("Alice 头像")
                .assertIsDisplayed()
                .assertHasClickAction()
                .fetchSemanticsNode()
            assertEquals(Role.Button, bubbleAvatar.config[SemanticsProperties.Role])
            val touchW = with(composeRule.density) { bubbleAvatar.touchBoundsInRoot.width.toDp().value }
            val touchH = with(composeRule.density) { bubbleAvatar.touchBoundsInRoot.height.toDp().value }
            assertTrue("气泡 32dp 头像触控宽应 >= 48dp，实际=$touchW", touchW >= 47.5f)
            assertTrue("气泡 32dp 头像触控高应 >= 48dp，实际=$touchH", touchH >= 47.5f)
            composeRule.onNodeWithContentDescription("HiUser 头像").assertDoesNotExist()

            // 2. 长按对方气泡仍正常弹出复制菜单
            composeRule.onNodeWithText("你好呀对方气泡").performTouchInput { longClick() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("复制").assertIsDisplayed().performClick()
            composeRule.waitForIdle()

            // 3. 点击对方气泡头像 -> 进入资料页「TA 的帖子」
            composeRule.onNodeWithContentDescription("Alice 头像").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("TA 的帖子").assertIsSelected()
            composeRule.onNodeWithText("Alice 的主题帖 1").assertIsDisplayed()

            // 4. 返回对话，点击顶栏标题「Alice」仍走默认「资料」标签
            composeRule.runOnIdle { harness.hostViewModel.popDetailDrilldown() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Alice").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("资料").assertIsSelected()

            // 5. 空 uid 会话的对方头像不可点击（直接验证含对方气泡时的空 uid 行为）
            composeRule.runOnIdle {
                harness.hostViewModel.openSmsConversation(SmsConversationArgs("", "UnknownPeer"))
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("UnknownPeer 头像").assertDoesNotExist()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun smsBubbleAvatar_blankPeerUidWithRenderedOpponentBubble_isNotClickable() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val smsRepo = FakeSmsRepository(
            initialMessages = listOf(
                SmsMessageItem(uid = "", author = "GhostPeer", avatarUrl = null, time = "10:00", contentHtml = "匿名对方消息", isMine = false, isNew = false),
            ),
        )
        val authRepo = FakeAuthRepository(signedIn = true)
        val vm = SmsConversationViewModel(smsRepo, authRepo, idleGateway(scope))
        val openedProfiles = mutableListOf<Triple<String, String, Boolean>>()

        try {
            composeRule.setContent {
                net.jejer.hipda.ui.designsystem.HiTheme {
                    SmsConversationScreen(
                        args = SmsConversationArgs("", "GhostPeer"),
                        showBack = true,
                        onBack = {},
                        onOpenUserProfile = { uid, name, threads -> openedProfiles += Triple(uid, name, threads) },
                        onOpenLogin = {},
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        viewModel = vm,
                    )
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("GhostPeer 头像").assertDoesNotExist()
            assertTrue(openedProfiles.isEmpty())
        } finally {
            scope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // 验收 5c：旋转与 StateRestorationTester 恢复保「资料」标签 + 关闭再点同 uid 获新 navId 落「TA 的帖子」
    // -------------------------------------------------------------------------

    @Test
    fun userProfileFromSmsAvatar_manualSwitchToInfoSurvivesConfigChangeAndStateRestoration_reopenLandsOnThreads() {
        val restorationTester = StateRestorationTester(composeRule)
        val harness = MultiPaneTestHarness()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val authRepo = FakeAuthRepository(signedIn = true)
        val userRepo = FakePeerUserRepository()
        val smsRepo = FakeSmsRepository(
            initialConversations = listOf(
                SmsConversationItem("20001", "Alice", null, "2026-11-30 09:05", "摘要", isNew = true),
            ),
        )
        val messagesRenderer = MessagesPaneRendererImpl(smsRepo, FakeNotifyRepository(), authRepo, idleGateway(scope))
        val settingsProfileRenderer = createSettingsProfileRenderer(harness, authRepo, userRepo)
        harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Sms)

        var activeOwner by mutableStateOf(harness.parentOwner)
        var activeHostVm by mutableStateOf(harness.hostViewModel)
        var configEpoch by mutableIntStateOf(0)

        try {
            restorationTester.setContent {
                androidx.compose.runtime.key(configEpoch) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides activeOwner) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = authRepo.currentAccount,
                            smsUnreadCountFlow = harness.smsUnread,
                            notifyUnreadCountFlow = harness.notifyUnread,
                            imageLoader = OfflineTestImageLoader,
                            messagesPaneRenderer = messagesRenderer,
                            settingsProfilePaneRenderer = settingsProfileRenderer,
                            hostViewModel = activeHostVm,
                            forumViewModel = harness.forumViewModel,
                        )
                    }
                }
            }
            composeRule.waitForIdle()

            // 1. 从短消息头像进入「TA 的帖子」
            composeRule.onNodeWithContentDescription("Alice 头像").performClick()
            composeRule.waitForIdle()
            val firstEntry = activeHostVm.state.value.detailDrilldownStack.last() as DetailDrilldownEntry.UserProfile
            assertTrue(firstEntry.openThreadsTab)
            composeRule.onNodeWithText("TA 的帖子").assertIsSelected()

            // 2. 手动切到「资料」
            composeRule.onNodeWithText("资料").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("资料").assertIsSelected()
            composeRule.onNodeWithText("个性签名: 资料页正文签名", substring = true).assertIsDisplayed()

            // 3. 模拟屏幕旋转 / 折叠展开重建（同 ViewModelStoreOwner、同 navId）-> 仍停留在「资料」
            configEpoch++
            composeRule.waitForIdle()
            composeRule.onNodeWithText("资料").assertIsSelected()
            composeRule.onNodeWithText("个性签名: 资料页正文签名", substring = true).assertIsDisplayed()
            assertEquals(firstEntry.navId, (activeHostVm.state.value.detailDrilldownStack.last() as DetailDrilldownEntry.UserProfile).navId)

            // 4. 模拟 StateRestorationTester 完整保存/重建恢复（含全新 ViewModelStoreOwner + NextAppHostViewModel）-> 仍停留在「资料」
            val freshStore = ViewModelStore()
            val freshHostVm = NextAppHostViewModel(harness.settingsRepo)
            val freshOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                override val viewModelStore: ViewModelStore = freshStore
                override val defaultViewModelProviderFactory: ViewModelProvider.Factory = harness.vmFactory
            }
            activeHostVm = freshHostVm
            activeOwner = freshOwner
            restorationTester.emulateSavedInstanceStateRestore()
            composeRule.waitForIdle()
            val restoredEntry = activeHostVm.state.value.detailDrilldownStack.last() as DetailDrilldownEntry.UserProfile
            assertEquals("20001", restoredEntry.uid)
            assertEquals(firstEntry.navId, restoredEntry.navId)
            composeRule.onNodeWithText("资料").assertIsSelected()
            composeRule.onNodeWithText("个性签名: 资料页正文签名", substring = true).assertIsDisplayed()

            // 5. 关闭资料页并再次从短消息头像点同一 uid -> 获得全新 navId 且重新落在「TA 的帖子」
            composeRule.runOnIdle { activeHostVm.popDetailDrilldown() }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Alice 头像").performClick()
            composeRule.waitForIdle()
            val reopenedEntry = activeHostVm.state.value.detailDrilldownStack.last() as DetailDrilldownEntry.UserProfile
            assertEquals("20001", reopenedEntry.uid)
            assertTrue(reopenedEntry.openThreadsTab)
            assertNotEquals("重新打开同 uid 必须分配全新 navId", firstEntry.navId, reopenedEntry.navId)
            composeRule.onNodeWithText("TA 的帖子").assertIsSelected()
            composeRule.onNodeWithText("Alice 的主题帖 1").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun nextAppStateSaver_roundTripsOpenThreadsTabAndNavIdWithoutEnumNamesIn20Slots() {
        val saverScope = SaverScope { true }
        val original = NextAppState(
            selectedDestination = ShellDestination.Messages,
            selectedSidebarEntry = ShellSidebarEntry.Sms,
            detailDrilldownStack = listOf(
                DetailDrilldownEntry.UserProfile("20001", "Alice", openThreadsTab = true, navId = 7L),
                DetailDrilldownEntry.UserProfile("20002", "Bob", openThreadsTab = false, navId = 3L),
                DetailDrilldownEntry.SmsConversation(SmsConversationArgs("20003", "Carol")),
            ),
        )
        val saved = requireNotNull(with(NextAppStateSaver) { saverScope.save(original) })
        val savedList = saved as List<*>
        assertEquals("保持 20 元槽位兼容", 20, savedList.size)
        @Suppress("UNCHECKED_CAST")
        val rawDrilldown = savedList[15] as List<String>
        assertFalse("序列化不得依赖 UserProfileTab 枚举名", rawDrilldown.any { it.contains("Threads") || it.contains("Info") })

        val restored = requireNotNull(NextAppStateSaver.restore(saved))
        assertEquals(
            listOf(
                DetailDrilldownEntry.UserProfile("20001", "Alice", openThreadsTab = true, navId = 7L),
                DetailDrilldownEntry.UserProfile("20002", "Bob", openThreadsTab = false, navId = 3L),
                DetailDrilldownEntry.SmsConversation(SmsConversationArgs("20003", "")),
            ),
            restored.detailDrilldownStack,
        )
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun createSettingsProfileRenderer(
        harness: MultiPaneTestHarness,
        authRepo: FakeAuthRepository,
        userRepo: UserRepository,
    ): SettingsProfilePaneRendererImpl {
        val appContext = ApplicationProvider.getApplicationContext<Application>()
        val noOpScheduler = object : NotificationScheduler {
            override fun syncSchedule(notificationsEnabled: Boolean) = Unit
            override suspend fun syncFromSettings() = Unit
            override fun schedule() = Unit
            override fun cancel() = Unit
        }
        val emptyBlacklist = object : BlacklistRepository {
            override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
            override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
            override fun isBlocked(username: String): Boolean = false
            override suspend fun syncBlacklist(priority: AccessPriority) = error("unused")
            override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
            override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
        }
        val noOpUpdateController = object : UpdateController {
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
        return SettingsProfilePaneRendererImpl(
            appContext = appContext,
            settingsRepository = harness.settingsRepo,
            notificationScheduler = noOpScheduler,
            imageLoader = OfflineTestImageLoader,
            authRepository = authRepo,
            blacklistRepository = emptyBlacklist,
            userRepository = userRepo,
            updateController = noOpUpdateController,
        )
    }

    private class FakePeerUserRepository : UserRepository {
        val profileCalls = AtomicInteger(0)
        val threadsCalls = AtomicInteger(0)

        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult {
            profileCalls.incrementAndGet()
            return UserProfileResult.Success(
                UserProfile(
                    uid = uid,
                    username = "Alice",
                    avatarUrl = null,
                    isOnline = true,
                    formhash = "fh_profile",
                    detail = "基本资料\n注册日期: 2020-01-01\n个性签名: 资料页正文签名\n发帖数: 42",
                    meta = fakePageMeta(),
                ),
            )
        }

        override suspend fun getUserThreads(
            uid: String,
            page: Int,
            searchId: String?,
            priority: AccessPriority,
        ): UserThreadsResult {
            threadsCalls.incrementAndGet()
            return UserThreadsResult.Success(
                uid = uid,
                page = page,
                searchPage = SearchPage(
                    searchId = "sid_20001",
                    maxPage = 1,
                    items = listOf(
                        SearchItem(
                            tid = "3474137",
                            pid = null,
                            title = "Alice 的主题帖 1",
                            snippet = null,
                            author = "Alice",
                            authorUid = uid,
                            avatarUrl = null,
                            time = "2026-11-30",
                            forumName = "Discovery",
                        ),
                    ),
                    meta = fakePageMeta(),
                ),
            )
        }
    }

    private fun idleGateway(scope: CoroutineScope): SiteAccessGateway =
        SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }, clock = System::currentTimeMillis, gatewayScope = scope)
}
