package net.jejer.hipda.feature.app

import android.app.Application
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import java.io.Closeable
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.post.PostSubmitResult
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailError
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.LocalPaneSnackbarController
import net.jejer.hipda.feature.common.MessagesPaneRenderer
import net.jejer.hipda.feature.common.PaneSnackbarController
import net.jejer.hipda.feature.common.PaneSnackbarTarget
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.feature.compose.FakeImageUploadRepository
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.routing.DeepLinkTarget
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassBlurActive
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U37 真实 `NextAppRoot` 端到端验收测试（覆盖验收 2、3、4 同帖、5 上限、6 替换与同帖提升、7 进程回收、8 消费点、9 单栏过渡）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ThreadDrilldownNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun paneMatcher(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    private fun extractFirstVisiblePostId(tid: String): String {
        val pattern = Regex("pid=(${Regex.escape(tid)}_[a-zA-Z0-9_]+)")
        val candidates = composeRule.onAllNodes(
            SemanticsMatcher("hasPidText_$tid") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { pattern.containsMatchIn(it.text) } == true
            },
        ).fetchSemanticsNodes().filter { it.boundsInRoot.height > 0f && it.boundsInRoot.bottom > 0f }
        val topNode = candidates.minByOrNull { it.boundsInRoot.top }
            ?: throw AssertionError("未找到 tid=$tid 的可见楼层 postId 节点")
        val text = topNode.config[SemanticsProperties.Text].joinToString(" ") { it.text }
        return requireNotNull(pattern.find(text)).groupValues[1]
    }

    private fun createDrilldownEnv(
        detailRepo: ThreadDetailRepository = DrilldownThreadDetailRepository(),
        fakePostRepo: FakePostRepository? = null,
        fullEditorVm: FullEditorViewModel? = null,
    ): DrilldownEnv {
        val harness = MultiPaneTestHarness()
        val hostVm = NextAppHostViewModel(harness.settingsRepo, detailRepo)
        val createdVms = mutableListOf<ThreadDetailViewModel>()
        val clearedVms = mutableListOf<ThreadDetailViewModel>()
        val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                    ThreadDetailViewModel(detailRepo, harness.gateway).also { vm ->
                        createdVms += vm
                        vm.addCloseable(Closeable { clearedVms += vm })
                    } as T
                fakePostRepo != null && modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                    QuickReplyViewModel(fakePostRepo, harness.authRepo) as T
                fullEditorVm != null && modelClass.isAssignableFrom(FullEditorViewModel::class.java) ->
                    fullEditorVm as T
                else -> harness.vmFactory.create(modelClass)
            }
        }
        val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory = vmFactory
        }
        return DrilldownEnv(harness, hostVm, vmFactory, owner, createdVms, clearedVms)
    }

    private data class DrilldownEnv(
        val harness: MultiPaneTestHarness,
        val hostVm: NextAppHostViewModel,
        val vmFactory: ViewModelProvider.Factory,
        val owner: ViewModelStoreOwner,
        val createdVms: MutableList<ThreadDetailViewModel>,
        val clearedVms: MutableList<ThreadDetailViewModel>,
    )

    private fun createProfileRenderer(
        threadBArgs: ThreadNavArgs = ThreadNavArgs("1002", "测试帖子标题 1002", 2),
        onSnackbarControllerCaptured: ((PaneSnackbarController) -> Unit)? = null,
    ): SettingsProfilePaneRenderer = object : SettingsProfilePaneRenderer {
        @Composable
        override fun SettingsGroupsContent(
            selectedGroup: SettingsGroup, isSidebar: Boolean, showBack: Boolean, onBack: (() -> Unit)?,
            onSelectGroup: (SettingsGroup) -> Unit, contentPadding: PaddingValues, listState: LazyListState,
        ) = Unit

        @Composable
        override fun SettingsDetailContent(
            group: SettingsGroup, showBack: Boolean, onBack: (() -> Unit)?,
            externalLinkOpener: ExternalLinkOpener, onOpenLogin: () -> Unit, contentPadding: PaddingValues,
        ) = Unit

        @Composable
        override fun UserProfileContent(
            uid: String, username: String, openThreadsTab: Boolean, navId: Long, showBack: Boolean,
            onBack: () -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
            onOpenSmsConversation: (SmsConversationArgs) -> Unit, onOpenLogin: () -> Unit, contentPadding: PaddingValues,
        ) {
            val controller = LocalPaneSnackbarController.current
            SideEffect { onSnackbarControllerCaptured?.invoke(controller) }
            Column(Modifier.fillMaxSize().padding(contentPadding)) {
                Text("资料页:$username")
                Button(onClick = { onOpenThread(threadBArgs) }) { Text("TA的帖子${threadBArgs.tid}") }
                Button(onClick = onBack) { Text("关闭资料") }
            }
        }
    }

    private fun createMessagesRenderer(): MessagesPaneRenderer = object : MessagesPaneRenderer {
        @Composable
        override fun ListContent(
            entry: ShellSidebarEntry, isSidebar: Boolean, showBack: Boolean, onBack: (() -> Unit)?,
            selectedConversationUid: String?, onSelectMessageEntry: (ShellSidebarEntry) -> Unit,
            onOpenConversation: (SmsConversationArgs) -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
            onOpenUserProfile: (uid: String, username: String, openThreadsTab: Boolean) -> Unit,
            onOpenLogin: () -> Unit, contentPadding: PaddingValues, listState: LazyListState,
        ) = Unit

        @Composable
        override fun ConversationContent(
            args: SmsConversationArgs, showBack: Boolean, onBack: () -> Unit,
            onOpenUserProfile: (uid: String, username: String, openThreadsTab: Boolean) -> Unit,
            onOpenLogin: () -> Unit, contentPadding: PaddingValues,
        ) {
            Column(Modifier.fillMaxSize().padding(contentPadding)) {
                Text("短消息对话:${args.uid}")
                Button(onClick = onBack) { Text("关闭短消息") }
            }
        }
    }

    // ============================================================================================
    // 验收 2：单栏 411dp，列表→A（滚离顶部）→帖内链接到 B→三种返回各一遍→回到 A 原楼层（按 postId）→再返回→列表
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2_singlePane411_inPostLinkToB_allThreeBackWaysReturnToASamePostIdThenToList() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 列表 -> A(1001)，向下滚动使 1 楼离开视口，记录 A 首个可见楼层 postId
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)
        composeRule.onAllNodes(scrollable)[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 950f) }
        composeRule.waitForIdle()
        val postIdBeforeLeave = extractFirstVisiblePostId("1001")
        assertNotEquals("离开 A 前应已滚动离开 1 楼", "1001_1", postIdBeforeLeave)

        fun openBFromVisibleLink() {
            // 避开半透明顶栏与底部工具条覆盖区，点击阅读视口中段可见的帖内链接
            val linkNode = composeRule.onAllNodesWithText("前往关联帖子1002").fetchSemanticsNodes()
                .first { it.boundsInRoot.top > 240f && it.boundsInRoot.bottom < 1200f }
            composeRule.onRoot().performTouchInput {
                click(Offset(linkNode.boundsInRoot.left + 12f, linkNode.boundsInRoot.center.y))
            }
            composeRule.waitForIdle()
            assertEquals("根帖子必须保持 1001", "1001", env.hostVm.state.value.selectedThread?.tid)
            assertEquals("当前可见帖子应为 1002", "1002", env.hostVm.state.value.visibleThread?.tid)
            assertEquals("1002 应压入下钻栈", 1, env.hostVm.state.value.detailDrilldownStack.size)
            composeRule.onNodeWithText("pid=1002_1", substring = true).assertIsDisplayed()
        }

        fun assertReturnedToAAtOriginalFloor(way: String) {
            assertEquals("$way 返回后根帖应仍为 1001", "1001", env.hostVm.state.value.selectedThread?.tid)
            assertTrue("$way 返回后下钻栈应清空", env.hostVm.state.value.detailDrilldownStack.isEmpty())
            assertEquals("$way 返回后 visibleThread 应为 1001", "1001", env.hostVm.state.value.visibleThread?.tid)
            assertEquals("$way 返回后 A 的首个可见楼层 postId 必须与离开前一致", postIdBeforeLeave, extractFirstVisiblePostId("1001"))
        }

        // 2a. 系统返回键
        openBFromVisibleLink()
        composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertReturnedToAAtOriginalFloor("系统返回键")

        // 2b. 顶栏返回按钮
        openBFromVisibleLink()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        assertReturnedToAAtOriginalFloor("顶栏返回按钮")

        // 2c. 右滑过阈值
        openBFromVisibleLink()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.92f, durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertReturnedToAAtOriginalFloor("右滑返回")

        // 3. 再返回 -> 回到论坛列表
        composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertNull("再次返回应关闭根帖回到列表", env.hostVm.state.value.selectedThread)
        assertTrue(env.hostVm.state.value.detailDrilldownStack.isEmpty())
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    // ============================================================================================
    // 验收 3：列表→A→作者资料→TA 的帖子→B→返回→资料页→返回→A→返回→列表/占位（单栏 / 三栏 933dp / 铰链双栏）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance3_singlePane411_listToAProfileToB_popsStepByStepToList() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val back = requireNotNull(dispatcher)

        // 列表 -> A(1001) -> 作者资料 -> TA的帖子 B(1002)
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { env.hostVm.pushUserProfile("1", "楼层作者1") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("资料页:楼层作者1").assertIsDisplayed()
        composeRule.onNodeWithText("TA的帖子1002").performClick()
        composeRule.waitForIdle()

        assertEquals("1001", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("1002", env.hostVm.state.value.visibleThread?.tid)
        assertEquals(2, env.hostVm.state.value.detailDrilldownStack.size)
        composeRule.onNodeWithText("pid=1002_1", substring = true).assertIsDisplayed()

        // 返回 -> 资料页
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, env.hostVm.state.value.detailDrilldownStack.size)
        assertNull(env.hostVm.state.value.visibleThread)
        composeRule.onNodeWithText("资料页:楼层作者1").assertIsDisplayed()

        // 返回 -> A(1001)
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertTrue(env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1001", env.hostVm.state.value.visibleThread?.tid)
        composeRule.onNodeWithText("pid=1001_1", substring = true).assertIsDisplayed()

        // 返回 -> 列表
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertNull(env.hostVm.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun acceptance3_threePane933_listToAProfileToB_popsStepByStepAndMiddlePaneUnchanged() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val back = requireNotNull(dispatcher)

        // 中栏点 1001 -> 推资料 -> 点 TA 的帖子 1002
        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { env.hostVm.pushUserProfile("1", "楼层作者1") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TA的帖子1002").performClick()
        composeRule.waitForIdle()

        // 右栏显示 B(1002) 且有返回箭头；中栏列表与选中高亮(selectedThread=1001)不变
        composeRule.onNode(hasText("pid=1002_1", substring = true) and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("返回").assertIsDisplayed()
        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).assertIsDisplayed()
        assertEquals("三栏下钻 B 时中栏选中高亮必须保持根帖 1001", "1001", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("1002", env.hostVm.state.value.visibleThread?.tid)

        // 返回 -> 资料页（中栏仍为 1001）
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNode(hasText("资料页:楼层作者1") and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()
        assertEquals("1001", env.hostVm.state.value.selectedThread?.tid)

        // 返回 -> A(1001)
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNode(hasText("pid=1001_1", substring = true) and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()
        assertEquals("1001", env.hostVm.state.value.selectedThread?.tid)

        // 再返回 -> 右栏回安静占位
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertNull(env.hostVm.state.value.selectedThread)
        composeRule.onNodeWithText("选一篇帖子开始阅读").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun acceptance3_hingeTwoPane_listToAProfileToB_popsStepByStepInRightPane() {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            val env = createDrilldownEnv()
            var dispatcher: OnBackPressedDispatcher? = null
            composeRule.setContent {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                        NextAppRoot(
                            settingsFlow = env.harness.settingsRepo.settings,
                            currentAccountFlow = env.harness.authRepo.currentAccount,
                            smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                            notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                            imageLoader = OfflineTestImageLoader,
                            settingsProfilePaneRenderer = createProfileRenderer(),
                            hostViewModel = env.hostVm,
                            forumViewModel = env.harness.forumViewModel,
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            val back = requireNotNull(dispatcher)

            composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
            composeRule.waitForIdle()
            composeRule.runOnIdle { env.hostVm.pushUserProfile("1", "楼层作者1") }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("TA的帖子1002").performClick()
            composeRule.waitForIdle()

            composeRule.onNode(hasText("pid=1002_1", substring = true) and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()
            assertEquals("1001", env.hostVm.state.value.selectedThread?.tid)
            assertEquals(2, env.hostVm.state.value.detailDrilldownStack.size)

            composeRule.runOnIdle { back.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNode(hasText("资料页:楼层作者1") and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()

            composeRule.runOnIdle { back.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNode(hasText("pid=1001_1", substring = true) and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()

            composeRule.runOnIdle { back.onBackPressed() }
            composeRule.waitForIdle()
            assertNull(env.hostVm.state.value.selectedThread)
            composeRule.onNodeWithText("选一篇帖子开始阅读").assertIsDisplayed()
        }
    }

    // ============================================================================================
    // 验收 4（同帖）：A→链接到 A 第 3 页某楼（不新增层、定位到该楼、保留元数据、navSeq 递增）；A→B→链接回 A→截栈，一次返回回列表
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance4_sameThreadPage3Jump_andAToBLinkBackToA_truncatesStackAndSingleBackToList() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val back = requireNotNull(dispatcher)

        // 1. 打开 A(1001)
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val vmA = env.createdVms.single()
        val seq0 = requireNotNull(env.hostVm.state.value.selectedThread).navSeq

        // 2. 点击 A 正文内跳转到 A 第 3 页某楼的链接 -> 不新增层、定位到该楼、保留标题与 fid、VM 不重建
        composeRule.onNodeWithText("跳到本帖第3页18楼").assertIsDisplayed().performTouchInput { click(Offset(12f, centerY)) }
        composeRule.waitForIdle()
        assertTrue("同帖跳楼不得新增下钻层", env.hostVm.state.value.detailDrilldownStack.isEmpty())
        val afterJump = requireNotNull(env.hostVm.state.value.selectedThread)
        assertEquals("1001", afterJump.tid)
        assertEquals("测试帖子标题 1001", afterJump.title)
        assertEquals(2, afterJump.fid)
        assertTrue("navSeq 必须递增", afterJump.navSeq > seq0)
        assertEquals("3018", afterJump.targetPid)
        assertEquals(3, vmA.uiState.value.page)
        assertTrue(vmA.uiState.value.canPopPositionStack)
        assertEquals("同帖跳楼不得重建 ThreadDetailViewModel", 1, env.createdVms.size)
        composeRule.onNodeWithText("pid=3018", substring = true).assertIsDisplayed()

        // 返回弹出位置栈回第 1 页
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(1, vmA.uiState.value.page)
        assertFalse(vmA.uiState.value.canPopPositionStack)

        // 3. A -> 链接到 B(1002) -> B 内链接回 A(1001) -> 栈截回 A，再按一次返回直接回列表
        composeRule.onAllNodesWithText("前往关联帖子1002").onFirst().performTouchInput { click(Offset(12f, centerY)) }
        composeRule.waitForIdle()
        assertEquals(1, env.hostVm.state.value.detailDrilldownStack.size)
        assertEquals("1002", env.hostVm.state.value.visibleThread?.tid)

        val seqBeforeBackToA = env.hostVm.state.value.selectedThread!!.navSeq
        composeRule.onNodeWithText("回到原帖1001").assertIsDisplayed().performTouchInput { click(Offset(12f, centerY)) }
        composeRule.waitForIdle()
        assertTrue("链接回根帖 A 后下钻栈必须清空（截回根帖）", env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1001", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("截回根帖 A 必须保留原非空标题", "测试帖子标题 1001", env.hostVm.state.value.selectedThread?.title)
        assertTrue("截回根帖 A 必须刷新 navSeq", env.hostVm.state.value.selectedThread!!.navSeq > seqBeforeBackToA)

        // 一次返回即回列表
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertNull("截回根帖 A 后一次返回即应回到列表", env.hostVm.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    // ============================================================================================
    // 验收 5：上限 10 —— 从根帖 A 连续详情内打开 B1..B12 → 栈长 10，最早两篇 store 释放，其余 VM 实例不重建
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance5_depthCap10_12DrilldownThreads_releasesEarliestTwoAndKeepsRemainingVms() {
        val env = createDrilldownEnv()
        composeRule.setContent {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val vmByTid = LinkedHashMap<String, ThreadDetailViewModel>()

        // 打开根帖 A("1000")
        composeRule.runOnIdle { env.hostVm.openThread(ThreadNavArgs("1000", "根帖1000", 2)) }
        composeRule.waitForIdle()
        vmByTid["1000"] = env.createdVms.last()

        // 连续详情内打开 12 篇不同帖子 B1..B12 ("2001".."2012")
        for (i in 1..12) {
            val tid = (2000 + i).toString()
            composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs(tid, "下钻帖$tid", 2)) }
            composeRule.waitForIdle()
            vmByTid[tid] = env.createdVms.last()
        }

        val stackTids = env.hostVm.state.value.detailDrilldownStack.map { (it as DetailDrilldownEntry.Thread).args.tid }
        assertEquals("下钻栈长度上限必须为 10", 10, stackTids.size)
        assertEquals((2003..2012).map { it.toString() }, stackTids)

        // 最早两篇 2001、2002 的 store 已释放
        assertTrue("2001 的 VM 必须已 clear()", vmByTid["2001"] in env.clearedVms)
        assertTrue("2002 的 VM 必须已 clear()", vmByTid["2002"] in env.clearedVms)
        // 其余（根帖 1000 与 2003..2012）未被 clear
        assertFalse("根帖 1000 不得被释放", vmByTid["1000"] in env.clearedVms)
        for (i in 3..12) {
            val tid = (2000 + i).toString()
            assertFalse("栈内活跃 tid=$tid 不得被释放", vmByTid[tid] in env.clearedVms)
        }

        // 逐级退回 2012 -> 2003 -> 1000：其余 tid 的 VM 实例均未被重建
        val createdCountBeforeUnwind = env.createdVms.size
        for (i in 11 downTo 3) {
            val expectedTid = (2000 + i).toString()
            composeRule.runOnIdle { env.hostVm.popDetailDrilldown() }
            composeRule.waitForIdle()
            assertEquals(expectedTid, env.hostVm.state.value.visibleThread?.tid)
            val currentVm = ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread(expectedTid, env.vmFactory))["thread:$expectedTid", ThreadDetailViewModel::class.java]
            assertSame("退回 tid=$expectedTid 必须复用原 VM 实例", vmByTid[expectedTid], currentVm)
        }
        composeRule.runOnIdle { env.hostVm.popDetailDrilldown() }
        composeRule.waitForIdle()
        assertEquals("1000", env.hostVm.state.value.visibleThread?.tid)
        val rootVmAfterUnwind = ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread("1000", env.vmFactory))["thread:1000", ThreadDetailViewModel::class.java]
        assertSame("退回根帖 1000 必须复用原 VM 实例", vmByTid["1000"], rootVmAfterUnwind)
        assertEquals("退回途中不得重建任何已有 VM", createdCountBeforeUnwind, env.createdVms.size)

        // 验证 2001、2002 确实已从 threadStores 移除（重新查询必须得到全新 VM）
        val fresh2001 = ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread("2001", env.vmFactory))["thread:2001", ThreadDetailViewModel::class.java]
        assertNotSame("已裁底的 2001 不得留在 threadStores 中", vmByTid["2001"], fresh2001)
        env.hostVm.releaseThreadStore("2001")
    }

    // ============================================================================================
    // 验收 6：替换语义不变 + 同帖提升不崩溃（三栏 933dp 中栏点 B & 单栏 411dp 深链 B）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun acceptance6_threePane933_middlePaneReplaceExternalDeepLinkAndSameTidPromotion() {
        val env = createDrilldownEnv()
        composeRule.setContent {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 栈里有 [资料, B(1002)] 时在三栏中栏点 C(1003) -> 栈清空、根为 C
        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            env.hostVm.pushUserProfile("1", "作者1")
            env.hostVm.openThreadInDetail(ThreadNavArgs("1002", "测试帖子标题 1002", 2))
        }
        composeRule.waitForIdle()
        assertEquals(2, env.hostVm.state.value.detailDrilldownStack.size)

        composeRule.onNode(hasText("测试帖子标题 1003") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        assertTrue("中栏点 C 必须清空下钻栈", env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1003", env.hostVm.state.value.selectedThread?.tid)

        // 2. 外部深链 applyDeepLink(Thread(1004)) -> 替换语义
        composeRule.runOnIdle {
            env.hostVm.pushUserProfile("1", "作者1")
            env.hostVm.openThreadInDetail(ThreadNavArgs("1002", "测试帖子标题 1002", 2))
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { env.hostVm.applyDeepLink(DeepLinkTarget.Thread("1004")) }
        composeRule.waitForIdle()
        assertTrue("外部深链必须清空下钻栈", env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1004", env.hostVm.state.value.selectedThread?.tid)

        // 3. 同帖提升不崩溃：A(1001) -> 下钻 B(1002) -> 在中栏点 B(1002)，逐帧推进 AnimatedContent 不崩溃、根为 B、栈清空、B 的 VM 未重建
        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("1002", "测试帖子标题 1002", 2)) }
        composeRule.waitForIdle()
        val vmB = ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread("1002", env.vmFactory))["thread:1002", ThreadDetailViewModel::class.java]
        val createdBeforePromote = env.createdVms.size

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNode(hasText("测试帖子标题 1002") and hasAnyAncestor(paneMatcher("列表"))).performClick()
            repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("同帖提升后下钻栈必须清空", env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("同帖提升后根帖必须为 1002", "1002", env.hostVm.state.value.selectedThread?.tid)
        assertFalse("B 的 VM 不得被释放", vmB in env.clearedVms)
        assertEquals("同帖提升不得重建 B 的 VM", createdBeforePromote, env.createdVms.size)
        val vmBAfter = ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread("1002", env.vmFactory))["thread:1002", ThreadDetailViewModel::class.java]
        assertSame("同帖提升后必须保持同一 B VM 实例", vmB, vmBAfter)
        composeRule.onNode(hasText("pid=1002_1", substring = true) and hasAnyAncestor(paneMatcher("正文"))).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance6_singlePane411_sameTidExternalDeepLinkPromotion_noCrashAndClearsStack() {
        val env = createDrilldownEnv()
        composeRule.setContent {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("1002", "测试帖子标题 1002", 2)) }
        composeRule.waitForIdle()
        val vmB = ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread("1002", env.vmFactory))["thread:1002", ThreadDetailViewModel::class.java]
        val createdBefore = env.createdVms.size

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { env.hostVm.applyDeepLink(DeepLinkTarget.Thread("1002")) }
            repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("单栏同帖外部深链提升后下钻栈必须清空", env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("单栏同帖提升后根帖必须为 1002", "1002", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("单栏同帖提升不得重建 B 的 VM", createdBefore, env.createdVms.size)
        assertSame(vmB, ViewModelProvider(env.hostVm.viewModelStoreOwnerForThread("1002", env.vmFactory))["thread:1002", ThreadDetailViewModel::class.java])
        composeRule.onNodeWithText("pid=1002_1", substring = true).assertIsDisplayed()
    }

    // ============================================================================================
    // 验收 7：进程回收 —— 栈 [资料, B] 经 StateRestorationTester 恢复后结构一致，返回逐级正确
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance7_stateRestorationTester_restoresProfileAndThreadStackAndPopsStepByStep() {
        val restorationTester = StateRestorationTester(composeRule)
        val settingsRepo = RecordingSettingsRepository()
        val authRepo = OfflineAuthRepository()
        val smsFlow = MutableStateFlow(0)
        val notifyFlow = MutableStateFlow(0)
        val listRepo = OfflineThreadListRepository()
        val searchRepo = OfflineSearchRepository()
        val detailRepo = DrilldownThreadDetailRepository()
        val gateway = MultiPaneTestHarness().gateway
        val createdHostVms = mutableListOf<NextAppHostViewModel>()
        var dispatcher: OnBackPressedDispatcher? = null

        restorationTester.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val hostVm = remember { NextAppHostViewModel(settingsRepo, detailRepo).also(createdHostVms::add) }
            val forumVm = remember { ForumViewModel(listRepo, searchRepo, settingsRepo, authRepo, gateway) }
            val factory = remember(hostVm, forumVm) {
                object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                        modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                        modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                        modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                        else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
                    }
                }
            }
            val owner = remember(factory) {
                object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                    override val viewModelStore = ViewModelStore()
                    override val defaultViewModelProviderFactory = factory
                }
            }
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    NextAppRoot(
                        settingsFlow = settingsRepo.settings,
                        currentAccountFlow = authRepo.currentAccount,
                        smsUnreadCountFlow = smsFlow,
                        notifyUnreadCountFlow = notifyFlow,
                        imageLoader = OfflineTestImageLoader,
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = hostVm,
                        forumViewModel = forumVm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 建立 A(1001) -> 资料(42, alice) -> B(1002)
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { createdHostVms.last().pushUserProfile("42", "alice") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TA的帖子1002").performClick()
        composeRule.waitForIdle()
        assertEquals(1, createdHostVms.size)

        // 模拟进程回收与重建
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()

        assertEquals(2, createdHostVms.size)
        val restoredVm = createdHostVms[1]
        assertNotSame(createdHostVms[0], restoredVm)
        val restored = restoredVm.state.value
        assertEquals("1001", restored.selectedThread?.tid)
        assertEquals(
            listOf(
                DetailDrilldownEntry.UserProfile("42", "alice", navId = 0L),
                DetailDrilldownEntry.Thread(ThreadNavArgs("1002", "测试帖子标题 1002")),
            ),
            restored.detailDrilldownStack,
        )
        assertEquals("1002", restored.visibleThread?.tid)
        composeRule.onNodeWithText("pid=1002_1", substring = true).assertIsDisplayed()

        // 逐级返回：B -> 资料页 -> A -> 列表
        val back = requireNotNull(dispatcher)
        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("资料页:alice").assertIsDisplayed()
        assertEquals(1, restoredVm.state.value.detailDrilldownStack.size)

        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("pid=1001_1", substring = true).assertIsDisplayed()
        assertTrue(restoredVm.state.value.detailDrilldownStack.isEmpty())

        composeRule.runOnIdle { back.onBackPressed() }
        composeRule.waitForIdle()
        assertNull(restoredVm.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    // ============================================================================================
    // 验收 8：下钻帖子 B 上的三个消费点（快速回复抑制右滑、底部工具条留白与滚藏回落、完整编辑器回复送达 B）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance8_drilldownThreadB_quickReplySuppressesSwipe_toolbarClearanceTracksScroll_fullEditorDeliversToB() =
        withAnimatorDurationScale(1f) {
            val fakePostRepo = FakePostRepository().apply {
                submitHandler = { req ->
                    val newFloor = PostFloor(
                        postId = "1002_reply_99",
                        floor = 26,
                        page = 1,
                        uid = "42",
                        author = "HiUser",
                        avatarUrl = null,
                        timePost = "刚刚",
                        isWarned = false,
                        postStatus = null,
                        signature = null,
                        poll = null,
                        blocks = listOf(ContentBlock.Text(listOf(InlineSpan.Plain("B的新回复内容_U37")))),
                    )
                    val baseFloors = (1..25).map { i ->
                        PostFloor(
                            postId = "1002_$i", floor = i, page = 1, uid = "$i", author = "楼层作者$i", avatarUrl = null,
                            timePost = "2026-11-25 10:${i.toString().padStart(2, '0')}", isWarned = false,
                            postStatus = null, signature = null, poll = null,
                            blocks = listOf(ContentBlock.Text(listOf(InlineSpan.Plain("帖子 1002 第 $i 楼 [pid=1002_$i]")))),
                        )
                    }
                    PostSubmitResult.Success(
                        tid = "1002",
                        redirectedPage = ThreadDetailPage("1002", 2, "测试帖子标题 1002", 1, 1, baseFloors + newFloor, 50, offlinePageMeta(), true),
                    )
                }
            }
            val fakeUploadRepo = FakeImageUploadRepository()
            val baseHarness = MultiPaneTestHarness()
            val editorVm = FullEditorViewModel(fakePostRepo, fakeUploadRepo, baseHarness.authRepo, baseHarness.settingsRepo) { 10_000L }
            val detailRepo = DrilldownThreadDetailRepository(singlePageTids = setOf("1002"))
            val hostVm = NextAppHostViewModel(baseHarness.settingsRepo, detailRepo)
            val createdVms = mutableListOf<ThreadDetailViewModel>()
            val vmFactory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                    modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                    modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                        ThreadDetailViewModel(detailRepo, baseHarness.gateway).also(createdVms::add) as T
                    modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                        QuickReplyViewModel(fakePostRepo, baseHarness.authRepo) as T
                    modelClass.isAssignableFrom(FullEditorViewModel::class.java) -> editorVm as T
                    else -> baseHarness.vmFactory.create(modelClass)
                }
            }
            val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                override val viewModelStore = ViewModelStore()
                override val defaultViewModelProviderFactory = vmFactory
            }

            var capturedSnackbar: PaneSnackbarController? = null
            var hostView: View? = null
            var touchSlop = 0f
            var spyActive by mutableStateOf(false)
            var backStartedCalls = 0
            var backPressedCalls = 0
            lateinit var scope: CoroutineScope

            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                hostView = LocalView.current
                scope = rememberCoroutineScope()
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                        NextAppRoot(
                            settingsFlow = baseHarness.settingsRepo.settings,
                            currentAccountFlow = baseHarness.authRepo.currentAccount,
                            smsUnreadCountFlow = baseHarness.smsUnread.asStateFlow(),
                            notifyUnreadCountFlow = baseHarness.notifyUnread.asStateFlow(),
                            imageLoader = OfflineTestImageLoader,
                            settingsProfilePaneRenderer = createProfileRenderer(onSnackbarControllerCaptured = { capturedSnackbar = it }),
                            hostViewModel = hostVm,
                            forumViewModel = baseHarness.forumViewModel,
                            fullEditorViewModel = editorVm,
                        )
                    }
                }
                androidx.activity.compose.PredictiveBackHandler(enabled = spyActive) { progress ->
                    progress.collect { backStartedCalls++ }
                    backPressedCalls++
                }
            }
            waitForIdle()

            // 先进入 A(1001) -> 资料页抓取 SnackbarController -> 进入 B(1002)
            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            val vmA = createdVms.single()
            runOnIdle { hostVm.pushUserProfile("1", "作者1") }
            waitForIdle()
            val snackbarController = requireNotNull(capturedSnackbar as? MultiPaneSnackbarController)
            onNodeWithText("TA的帖子1002").performClick()
            waitForIdle()
            assertEquals("1001", hostVm.state.value.selectedThread?.tid)
            assertEquals("1002", hostVm.state.value.visibleThread?.tid)
            val vmB = ViewModelProvider(hostVm.viewModelStoreOwnerForThread("1002", vmFactory))["thread:1002", ThreadDetailViewModel::class.java]

            // 1. 下钻帖子 B 上打开快速回复浮层 -> 右滑返回被抑制（:421/:470）
            onNodeWithText("回复").performClick()
            waitForIdle()
            onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
            val sendBounds = onNodeWithText("发送").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            spyActive = true
            waitForIdle()
            onRoot().performTouchInput {
                val y = sendBounds.top - 24.dp.toPx()
                swipe(start = Offset(width * 0.20f, y), end = Offset(width * 0.85f, y), durationMillis = 250L)
            }
            waitForIdle()
            assertEquals("下钻帖快速回复展开时右滑不得触发 backStarted", 0, backStartedCalls)
            assertEquals("下钻帖快速回复展开时右滑不得触发 onBackPressed", 0, backPressedCalls)
            assertEquals("快速回复展开时右滑不得退出下钻帖子 B", "1002", hostVm.state.value.visibleThread?.tid)
            assertEquals(2, hostVm.state.value.detailDrilldownStack.size)
            onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
            spyActive = false
            waitForIdle()

            // 2. 完整编辑器在 B 上回复成功 -> FullEditorReplySubmitted 送达 B（而不是根帖子 A）
            onNodeWithContentDescription("展开全屏").performClick()
            waitForIdle()
            onAllNodes(hasSetTextAction()).onFirst().performTextInput("在B下钻帖提交测试回复")
            waitForIdle()
            onNodeWithContentDescription("发送").performClick()
            waitForIdle()
            assertTrue(
                "完整编辑器回复结果必须送达 B 的 ThreadDetailViewModel",
                vmB.uiState.value.floors.any { it.floor.postId == "1002_reply_99" },
            )
            assertFalse(
                "完整编辑器回复结果不得送达根帖子 A",
                vmA.uiState.value.floors.any { it.floor.postId == "1002_reply_99" },
            )
            assertTrue("完整编辑器回复直接送达 B 时不应回退显示「查看」Snackbar", onAllNodesWithText("查看").fetchSemanticsNodes().isEmpty())

            // 3. B 的底部工具条留白生效（Snackbar 落在工具条之上 8dp±1.5），滚藏工具条后回落到安全区上方 8dp±1.5
            // 先回到顶部确保工具条可见并重新进入干净的 B 视图（刚才回复已滚到底部）
            runOnIdle { hostVm.openThreadInDetail(ThreadNavArgs("1003", "测试帖子标题 1003", 2)) }
            waitForIdle()
            assertEquals("1003", hostVm.state.value.visibleThread?.tid)

            val navBarDp = 24f
            val navBarPx = with(density) { navBarDp.dp.roundToPx() }
            runOnUiThread {
                ViewCompat.dispatchApplyWindowInsets(
                    requireNotNull(hostView),
                    WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                        .build(),
                )
            }
            waitForIdle()
            val rootBottomDp = with(density) { onRoot().fetchSemanticsNode().boundsInRoot.bottom.toDp().value }

            fun findToolbarGlassNode(): SemanticsNode =
                onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true).fetchSemanticsNodes().last()

            fun findSnackbarNode(): SemanticsNode =
                onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion), useUnmergedTree = true).fetchSemanticsNode()

            runOnIdle {
                snackbarController.hostState.currentSnackbarData?.dismiss()
                scope.launch { snackbarController.show("下钻帖工具条可见提示", PaneSnackbarTarget.DetailPane) }
            }
            waitForIdle()
            onNodeWithText("下钻帖工具条可见提示").assertIsDisplayed()
            val toolbarTopDp = with(density) { findToolbarGlassNode().positionInRoot.y.toDp().value }
            val snackBottomVisibleDp = with(density) { findSnackbarNode().boundsInRoot.bottom.toDp().value }
            val gapAboveToolbar = toolbarTopDp - snackBottomVisibleDp
            assertTrue(
                "下钻帖工具条可见时 Snackbar 应位于工具条顶边上方 8dp±1.5，实际 gap=$gapAboveToolbar",
                abs(gapAboveToolbar - 8f) <= 1.5f,
            )

            // 在下钻帖上下滚使工具条隐藏 -> Snackbar 回落到安全区上方 8dp±1.5
            val dragStartX = findToolbarGlassNode().boundsInRoot.center.x
            val dragPx = with(density) { 260.dp.toPx() }
            onRoot().performTouchInput {
                down(Offset(dragStartX, center.y))
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -dragPx))
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()
            runOnIdle {
                snackbarController.hostState.currentSnackbarData?.dismiss()
                scope.launch { snackbarController.show("下钻帖工具条隐藏提示", PaneSnackbarTarget.DetailPane) }
            }
            waitForIdle()
            onNodeWithText("下钻帖工具条隐藏提示").assertIsDisplayed()
            val snackBottomHiddenDp = with(density) { findSnackbarNode().boundsInRoot.bottom.toDp().value }
            val gapAboveSafeArea = (rootBottomDp - navBarDp) - snackBottomHiddenDp
            assertTrue(
                "下钻帖工具条隐藏后 Snackbar 应回落至底部安全区上方 8dp±1.5，实际 gap=$gapAboveSafeArea (rootBottom=$rootBottomDp, navBar=$navBarDp, snackBottom=$snackBottomHiddenDp)",
                abs(gapAboveSafeArea - 8f) <= 1.5f,
            )
        }

    // ============================================================================================
    // 验收 9：单栏过渡 —— A→B 走 Entering、B→A 走 Committing，逐帧位移单调，无整屏回跳帧
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance9_singlePane411_threadAToBEnterAndBToAExit_monotonicFrameTranslationNoSnapBack() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        // 进入 A(1001) 并静止
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val aRestLeft = composeRule.onNodeWithText("pid=1001_1", substring = true).fetchSemanticsNode().boundsInRoot.left

        fun assertGlassBudget(label: String) {
            composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            val audit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("$label: 不得出现嵌套 LayerBackdrop", 0, audit.nestedLayerBackdropCount)
            assertTrue("$label: LayerBackdrop 数量不得超 2（实际=${audit.layerBackdropCount}）", audit.layerBackdropCount <= 2)
        }

        // 1. A -> B 进入走 Entering：B 从右侧逐帧单调向左滑入，下层 A 向左视差移动
        val enterBLefts = mutableListOf<Float>()
        val enterADeltas = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onAllNodesWithText("前往关联帖子1002").onFirst().performTouchInput { click(Offset(12f, centerY)) }
            repeat(30) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodesWithText("pid=1002_1", substring = true).fetchSemanticsNodes().firstOrNull()?.let { node ->
                    if (node.boundsInRoot.width > 0f) enterBLefts += node.boundsInRoot.left
                }
                composeRule.onAllNodesWithText("pid=1001_1", substring = true).fetchSemanticsNodes().firstOrNull()?.let { node ->
                    enterADeltas += node.boundsInRoot.left - aRestLeft
                }
                assertGlassBudget("A->B Entering 第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        val bRestLeft = composeRule.onNodeWithText("pid=1002_1", substring = true).fetchSemanticsNode().boundsInRoot.left
        val enterBDeltas = enterBLefts.map { it - bRestLeft }
        assertTrue("A->B 进入首帧 B 应位于右侧而非硬切到 0（deltas=$enterBDeltas）", enterBDeltas.first() > rootWidth * 0.4f)
        assertTrue("A->B 进入应存在平滑中间帧（deltas=$enterBDeltas）", enterBDeltas.any { it > 10f && it < rootWidth - 10f })
        for (i in 1 until enterBDeltas.size) {
            assertTrue(
                "A->B 进入位移必须单调递减（不回跳）：${enterBDeltas[i - 1]} -> ${enterBDeltas[i]}，全部=$enterBDeltas",
                enterBDeltas[i] <= enterBDeltas[i - 1] + 0.5f,
            )
        }
        assertTrue("A->B 进入期间下层 A 应向左视差移动（underlay=$enterADeltas）", enterADeltas.any { it < -5f && it > -rootWidth / 3f - 2f })

        // 2. B -> A 返回走 Committing：B 逐帧单调向右退出，无整屏回跳帧
        val exitBDeltas = mutableListOf<Float>()
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val bNodes = composeRule.onAllNodesWithText("pid=1002_1", substring = true).fetchSemanticsNodes()
                if (bNodes.isEmpty()) {
                    idleFrame = frame
                    break
                }
                val bNode = bNodes.first()
                if (bNode.boundsInRoot.width > 0f) {
                    exitBDeltas += bNode.boundsInRoot.left - bRestLeft
                }
                assertGlassBudget("B->A Committing 第 $frame 帧")
            }
            composeRule.mainClock.advanceTimeByFrame()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("B->A 退场必须在 40 帧内结束（sampled=${exitBDeltas.size}）", idleFrame > 0)
        assertTrue("B->A 退场应存在平滑中间帧（deltas=$exitBDeltas）", exitBDeltas.any { it > 10f && it < rootWidth - 10f })
        assertTrue("B->A 退场末帧应推进接近整屏宽（rootWidth=$rootWidth, deltas=$exitBDeltas）", exitBDeltas.last() > rootWidth * 0.85f)
        for (i in 1 until exitBDeltas.size) {
            assertTrue(
                "B->A 退场位移必须单调不减：${exitBDeltas[i - 1]} -> ${exitBDeltas[i]}，全部=$exitBDeltas",
                exitBDeltas[i] >= exitBDeltas[i - 1] - 0.5f,
            )
        }
        val firstAdvanced = exitBDeltas.indexOfFirst { it > 0.2f * (exitBDeltas.maxOrNull() ?: 0f) }
        assertTrue(
            "B->A 退场推进后绝不得出现整屏回跳帧（deltas=$exitBDeltas）",
            firstAdvanced < 0 || exitBDeltas.drop(firstAdvanced).none { it <= 1f },
        )
        assertTrue(env.hostVm.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1001", env.hostVm.state.value.selectedThread?.tid)
        val aFinalLeft = composeRule.onNodeWithText("pid=1001_1", substring = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals("B->A 结束后 A 必须精确归零", aRestLeft, aFinalLeft, 0.5f)
    }

    // ============================================================================================
    // R-U37 B1：单栏 411dp 满栈(10)推资料页/推短消息/详情内开新帖均走 Entering 单调位移，同帖重定位不滑动，返回一级走 Committing
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun reviewB1_singlePane411_cappedFullStack10_pushProfileSmsAndThreadAnimateEntering_andBackCommits() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        messagesPaneRenderer = createMessagesRenderer(),
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        fun assertGlassBudget(label: String) {
            composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            val audit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("$label: 不得出现嵌套 LayerBackdrop", 0, audit.nestedLayerBackdropCount)
            assertTrue("$label: LayerBackdrop 数量不得超 2（实际=${audit.layerBackdropCount}）", audit.layerBackdropCount <= 2)
        }

        fun assertCappedPushAnimatesEntering(
            label: String,
            targetText: String,
            substring: Boolean = false,
            trigger: () -> Unit,
        ): Float {
            val sampledLefts = mutableListOf<Float>()
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnIdle { trigger() }
                repeat(30) { frame ->
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.onAllNodesWithText(targetText, substring = substring).fetchSemanticsNodes().firstOrNull()?.let { node ->
                        if (node.boundsInRoot.width > 0f) sampledLefts += node.boundsInRoot.left
                    }
                    assertGlassBudget("$label 第 $frame 帧")
                }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            val restLeft = composeRule.onNodeWithText(targetText, substring = substring).fetchSemanticsNode().boundsInRoot.left
            val deltas = sampledLefts.map { it - restLeft }
            assertTrue("$label: 应采样到有效帧（deltas=$deltas）", deltas.isNotEmpty())
            assertTrue("$label: 满栈推入首帧必须位于右侧而非硬切到 0（deltas=$deltas）", deltas.first() > rootWidth * 0.4f)
            assertTrue("$label: 满栈推入应存在平滑中间帧（deltas=$deltas）", deltas.any { it > 10f && it < rootWidth - 10f })
            for (i in 1 until deltas.size) {
                assertTrue(
                    "$label: 进入位移必须单调递减（不回跳）：${deltas[i - 1]} -> ${deltas[i]}，全部=$deltas",
                    deltas[i] <= deltas[i - 1] + 0.5f,
                )
            }
            return restLeft
        }

        // 建立根帖 1000 + 满栈 10 篇详情内帖子 [2001..2010]
        composeRule.runOnIdle {
            env.hostVm.openThread(ThreadNavArgs("1000", "根帖1000", 2))
            for (i in 1..MAX_DETAIL_DRILLDOWN_DEPTH) {
                val tid = (2000 + i).toString()
                env.hostVm.openThreadInDetail(ThreadNavArgs(tid, "测试帖子标题 $tid", 2))
            }
        }
        composeRule.waitForIdle()
        assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
        assertEquals("2001", (env.hostVm.state.value.detailDrilldownStack.first() as DetailDrilldownEntry.Thread).args.tid)
        assertEquals("2010", env.hostVm.state.value.visibleThread?.tid)

        // 1. 满栈推资料页 (10→10)：裁底 2001，走 Entering 单调滑入
        assertCappedPushAnimatesEntering(
            label = "满栈推资料页",
            targetText = "资料页:楼层作者42",
        ) {
            env.hostVm.pushUserProfile("42", "楼层作者42")
        }
        assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
        assertEquals("1000", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("2002", (env.hostVm.state.value.detailDrilldownStack.first() as DetailDrilldownEntry.Thread).args.tid)
        assertTrue(env.hostVm.state.value.detailDrilldownStack.last() is DetailDrilldownEntry.UserProfile)

        // 2. 满栈推短消息 (10→10)：裁底 2002，走 Entering 单调滑入
        val smsRestLeft = assertCappedPushAnimatesEntering(
            label = "满栈推短消息",
            targetText = "短消息对话:77",
        ) {
            env.hostVm.pushSmsConversation(SmsConversationArgs("77", "好友77"))
        }
        assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
        assertEquals("1000", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("2003", (env.hostVm.state.value.detailDrilldownStack.first() as DetailDrilldownEntry.Thread).args.tid)
        assertTrue(env.hostVm.state.value.detailDrilldownStack.last() is DetailDrilldownEntry.SmsConversation)

        // 3. 满栈详情内开新帖 2011 (10→10)：裁底 2003，走 Entering 单调滑入
        val thread2011RestLeft = assertCappedPushAnimatesEntering(
            label = "满栈详情内开新帖",
            targetText = "pid=2011_1",
            substring = true,
        ) {
            env.hostVm.openThreadInDetail(ThreadNavArgs("2011", "测试帖子标题 2011", 2))
        }
        assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
        assertEquals("1000", env.hostVm.state.value.selectedThread?.tid)
        assertEquals("2004", (env.hostVm.state.value.detailDrilldownStack.first() as DetailDrilldownEntry.Thread).args.tid)
        assertEquals("2011", env.hostVm.state.value.visibleThread?.tid)

        // 4. 满栈栈顶同帖重定位 (10→10)：不得误判为前进滑入
        val seqBeforeRelocate = requireNotNull(env.hostVm.state.value.visibleThread).navSeq
        val sameTidDeltas = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                env.hostVm.openThreadInDetail(ThreadNavArgs("2011", targetPid = "2011_1"))
            }
            repeat(15) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodesWithText("pid=2011_1", substring = true).fetchSemanticsNodes().firstOrNull()?.let { node ->
                    sameTidDeltas += abs(node.boundsInRoot.left - thread2011RestLeft)
                }
                assertGlassBudget("满栈同帖重定位 第 $frame 帧")
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
        assertTrue("同帖重定位 navSeq 必须递增", requireNotNull(env.hostVm.state.value.visibleThread).navSeq > seqBeforeRelocate)
        assertTrue(
            "满栈同帖重定位不得触发横向滑动（deltas=$sameTidDeltas）",
            sameTidDeltas.isNotEmpty() && sameTidDeltas.all { it <= 1f },
        )

        // 5. 满栈后返回一级 (10→9)：2011 -> 短消息对话:77 走 Committing 单调向右退出
        val exitDeltas = mutableListOf<Float>()
        var idleFrame = -1
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            var frame = 0
            while (idleFrame < 0 && frame < 40) {
                composeRule.mainClock.advanceTimeByFrame()
                frame++
                val nodes = composeRule.onAllNodesWithText("pid=2011_1", substring = true).fetchSemanticsNodes()
                if (nodes.isEmpty()) {
                    idleFrame = frame
                    break
                }
                val node = nodes.first()
                if (node.boundsInRoot.width > 0f) {
                    exitDeltas += node.boundsInRoot.left - thread2011RestLeft
                }
                assertGlassBudget("满栈返回一级 Committing 第 $frame 帧")
            }
            composeRule.mainClock.advanceTimeByFrame()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("满栈返回一级退场必须在 40 帧内结束（sampled=${exitDeltas.size}）", idleFrame > 0)
        assertTrue("满栈返回一级退场应存在平滑中间帧（deltas=$exitDeltas）", exitDeltas.any { it > 10f && it < rootWidth - 10f })
        assertTrue("满栈返回一级退场末帧应推进接近整屏宽（rootWidth=$rootWidth, deltas=$exitDeltas）", exitDeltas.last() > rootWidth * 0.85f)
        for (i in 1 until exitDeltas.size) {
            assertTrue(
                "满栈返回一级退场位移必须单调不减：${exitDeltas[i - 1]} -> ${exitDeltas[i]}，全部=$exitDeltas",
                exitDeltas[i] >= exitDeltas[i - 1] - 0.5f,
            )
        }
        val firstAdvanced = exitDeltas.indexOfFirst { it > 0.2f * (exitDeltas.maxOrNull() ?: 0f) }
        assertTrue(
            "满栈返回一级退场不得出现整屏回跳帧（deltas=$exitDeltas）",
            firstAdvanced < 0 || exitDeltas.drop(firstAdvanced).none { it <= 1f },
        )
        assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH - 1, env.hostVm.state.value.detailDrilldownStack.size)
        assertTrue(env.hostVm.state.value.detailDrilldownStack.last() is DetailDrilldownEntry.SmsConversation)
        val smsFinalLeft = composeRule.onNodeWithText("短消息对话:77").fetchSemanticsNode().boundsInRoot.left
        assertEquals("满栈返回一级结束后下层短消息必须精确归零", smsRestLeft, smsFinalLeft, 0.5f)
    }

    // ============================================================================================
    // R-U37 B3：单栏 411dp 满栈(10→10)进入中途被打断（返回键 / 顶栏返回 / 右滑起手），顶页必须从当前位置连续退场不跳回 0
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun reviewB3_singlePane411_interruptCappedEnteringWithBackKey_profileSmsAndThreadKeepContinuousExit() {
        val env = createDrilldownEnv()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        messagesPaneRenderer = createMessagesRenderer(),
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val back = requireNotNull(dispatcher)

        fun assertGlassBudget(label: String) {
            composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            val audit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("$label: 不得出现嵌套 LayerBackdrop", 0, audit.nestedLayerBackdropCount)
            assertTrue("$label: LayerBackdrop 数量不得超 2（实际=${audit.layerBackdropCount}）", audit.layerBackdropCount <= 2)
        }

        fun assertCappedEnterInterruptContinuous(
            label: String,
            enteringText: String,
            enteringSubstring: Boolean,
            restLeft: Float,
            expectedUnderlayTid: String,
            triggerCappedPush: () -> Unit,
        ) {
            assertEquals("$label: 触发前必须处于满栈 10 层", MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
            val enterDeltas = mutableListOf<Float>()
            val afterDeltas = mutableListOf<Float>()
            var idleFrame = -1
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnIdle { triggerCappedPush() }
                repeat(5) { frame ->
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.onAllNodesWithText(enteringText, substring = enteringSubstring).fetchSemanticsNodes().firstOrNull()?.let { node ->
                        if (node.boundsInRoot.width > 0f) enterDeltas += node.boundsInRoot.left - restLeft
                    }
                    assertGlassBudget("$label 进入第 $frame 帧")
                }
                assertTrue("$label: 进入 5 帧应采样到横向位移（enterDeltas=$enterDeltas）", enterDeltas.size >= 2)
                val beforeDelta = enterDeltas.last()
                val enteringStep = abs(enterDeltas[enterDeltas.lastIndex - 1] - beforeDelta)
                assertTrue(
                    "$label: 打断前顶页应位于进入中途 (0.15w, 0.85w)（before=$beforeDelta, w=$rootWidth, enterDeltas=$enterDeltas）",
                    beforeDelta > rootWidth * 0.15f && beforeDelta < rootWidth * 0.85f,
                )

                // 第 5 帧按系统返回键打断满栈进入
                composeRule.runOnIdle { back.onBackPressed() }
                var frame = 0
                while (idleFrame < 0 && frame < 40) {
                    composeRule.mainClock.advanceTimeByFrame()
                    frame++
                    val nodes = composeRule.onAllNodesWithText(enteringText, substring = enteringSubstring).fetchSemanticsNodes()
                    if (nodes.isEmpty()) {
                        idleFrame = frame
                        break
                    }
                    val node = nodes.first()
                    if (node.boundsInRoot.width > 0f) {
                        afterDeltas += node.boundsInRoot.left - restLeft
                    }
                    assertGlassBudget("$label 打断退场第 $frame 帧")
                }
                composeRule.mainClock.advanceTimeByFrame()

                assertTrue("$label: 打断退场必须在 40 帧内结束（afterDeltas=$afterDeltas）", idleFrame > 0)
                assertTrue("$label: 打断退场必须采样到连续退出帧（before=$beforeDelta, after=$afterDeltas）", afterDeltas.isNotEmpty())
                val firstAfter = afterDeltas.first()
                assertTrue(
                    "$label: 打断满栈进入首帧不得跳回 0（before=$beforeDelta, after=$afterDeltas）",
                    firstAfter >= beforeDelta - 1f,
                )
                val maxStep = maxOf(enteringStep * 1.5f, rootWidth * 0.25f)
                assertTrue(
                    "$label: 打断后首帧步进不得异常跳变（before=$beforeDelta, firstAfter=$firstAfter, maxStep=$maxStep, after=$afterDeltas）",
                    firstAfter - beforeDelta <= maxStep,
                )
                for (i in 1 until afterDeltas.size) {
                    assertTrue(
                        "$label: 打断退场位移必须单调不减：${afterDeltas[i - 1]} -> ${afterDeltas[i]}，全部=$afterDeltas",
                        afterDeltas[i] >= afterDeltas[i - 1] - 0.5f,
                    )
                }
                assertTrue(
                    "$label: 打断退场不得出现回跳至打断位置之前的帧（before=$beforeDelta, after=$afterDeltas）",
                    afterDeltas.none { it < beforeDelta - 1f },
                )
                assertTrue(
                    "$label: 打断退场末帧应推进接近整屏宽（rootWidth=$rootWidth, after=$afterDeltas）",
                    afterDeltas.last() > rootWidth * 0.85f,
                )
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            assertEquals("$label: 打断后栈长应退为 9", MAX_DETAIL_DRILLDOWN_DEPTH - 1, env.hostVm.state.value.detailDrilldownStack.size)
            assertEquals("$label: 打断后应回到进入前旧帖 $expectedUnderlayTid", expectedUnderlayTid, env.hostVm.state.value.visibleThread?.tid)
            composeRule.onNodeWithText("pid=${expectedUnderlayTid}_1", substring = true).assertIsDisplayed()
        }

        // 建立根帖 1000 + 满栈 10 篇详情内帖子 [2001..2010]
        composeRule.runOnIdle {
            env.hostVm.openThread(ThreadNavArgs("1000", "根帖1000", 2))
            for (i in 1..MAX_DETAIL_DRILLDOWN_DEPTH) {
                val tid = (2000 + i).toString()
                env.hostVm.openThreadInDetail(ThreadNavArgs(tid, "测试帖子标题 $tid", 2))
            }
        }
        composeRule.waitForIdle()
        val threadRestLeft = composeRule.onNodeWithText("pid=2010_1", substring = true).fetchSemanticsNode().boundsInRoot.left

        // 1. 满栈推资料页 (10→10) 中途按系统返回键打断
        assertCappedEnterInterruptContinuous(
            label = "返回键打断满栈推资料页",
            enteringText = "资料页:楼层作者42",
            enteringSubstring = false,
            restLeft = 0f,
            expectedUnderlayTid = "2010",
        ) {
            env.hostVm.pushUserProfile("42", "楼层作者42")
        }

        // 补回满栈 10 层：[2002..2010, 2011]
        composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("2011", "测试帖子标题 2011", 2)) }
        composeRule.waitForIdle()

        // 2. 满栈推短消息 (10→10) 中途按系统返回键打断
        assertCappedEnterInterruptContinuous(
            label = "返回键打断满栈推短消息",
            enteringText = "短消息对话:77",
            enteringSubstring = false,
            restLeft = 0f,
            expectedUnderlayTid = "2011",
        ) {
            env.hostVm.pushSmsConversation(SmsConversationArgs("77", "好友77"))
        }

        // 补回满栈 10 层：[2003..2011, 2012]
        composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("2012", "测试帖子标题 2012", 2)) }
        composeRule.waitForIdle()

        // 3. 满栈详情内开新帖 2013 (10→10) 中途按系统返回键打断
        assertCappedEnterInterruptContinuous(
            label = "返回键打断满栈开新帖",
            enteringText = "pid=2013_1",
            enteringSubstring = true,
            restLeft = threadRestLeft,
            expectedUnderlayTid = "2012",
        ) {
            env.hostVm.openThreadInDetail(ThreadNavArgs("2013", "测试帖子标题 2013", 2))
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun reviewB3_singlePane411_interruptCappedEnteringWithTopBarBackAndRightSwipe_keepsContinuousExit() {
        val env = createDrilldownEnv()
        var touchSlop = 0f
        composeRule.setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides env.owner) {
                    NextAppRoot(
                        settingsFlow = env.harness.settingsRepo.settings,
                        currentAccountFlow = env.harness.authRepo.currentAccount,
                        smsUnreadCountFlow = env.harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = env.harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        messagesPaneRenderer = createMessagesRenderer(),
                        settingsProfilePaneRenderer = createProfileRenderer(),
                        hostViewModel = env.hostVm,
                        forumViewModel = env.harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        // 建立根帖 1000 + 满栈 10 篇详情内帖子 [2001..2010]
        composeRule.runOnIdle {
            env.hostVm.openThread(ThreadNavArgs("1000", "根帖1000", 2))
            for (i in 1..MAX_DETAIL_DRILLDOWN_DEPTH) {
                val tid = (2000 + i).toString()
                env.hostVm.openThreadInDetail(ThreadNavArgs(tid, "测试帖子标题 $tid", 2))
            }
        }
        composeRule.waitForIdle()
        val threadRestLeft = composeRule.onNodeWithText("pid=2010_1", substring = true).fetchSemanticsNode().boundsInRoot.left

        // 1. 顶栏返回按钮打断满栈开新帖 2011 进入
        run {
            val enterDeltas = mutableListOf<Float>()
            val afterDeltas = mutableListOf<Float>()
            var idleFrame = -1
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("2011", "测试帖子标题 2011", 2)) }
                repeat(5) {
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.onAllNodesWithText("pid=2011_1", substring = true).fetchSemanticsNodes().firstOrNull()?.let { node ->
                        if (node.boundsInRoot.width > 0f) enterDeltas += node.boundsInRoot.left - threadRestLeft
                    }
                }
                val beforeDelta = enterDeltas.last()
                val enteringStep = abs(enterDeltas[enterDeltas.lastIndex - 1] - beforeDelta)
                assertTrue("顶栏打断前应处于进入中途（before=$beforeDelta）", beforeDelta > rootWidth * 0.15f && beforeDelta < rootWidth * 0.85f)

                val backMatcher = SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回"))
                val backNodes = composeRule.onAllNodes(backMatcher).fetchSemanticsNodes()
                val topBackIdx = backNodes.indices.maxBy { backNodes[it].boundsInRoot.left }
                composeRule.onAllNodes(backMatcher)[topBackIdx].performSemanticsAction(SemanticsActions.OnClick)

                var frame = 0
                while (idleFrame < 0 && frame < 40) {
                    composeRule.mainClock.advanceTimeByFrame()
                    frame++
                    val nodes = composeRule.onAllNodesWithText("pid=2011_1", substring = true).fetchSemanticsNodes()
                    if (nodes.isEmpty()) {
                        idleFrame = frame
                        break
                    }
                    val node = nodes.first()
                    if (node.boundsInRoot.width > 0f) afterDeltas += node.boundsInRoot.left - threadRestLeft
                }
                composeRule.mainClock.advanceTimeByFrame()

                assertTrue("顶栏返回打断应在 40 帧内完成退场", idleFrame > 0)
                assertTrue("顶栏返回打断首帧不得跳回 0（before=$beforeDelta, after=$afterDeltas）", afterDeltas.first() >= beforeDelta - 1f)
                assertTrue(
                    "顶栏返回打断首帧步进应平滑（before=$beforeDelta, after=$afterDeltas）",
                    afterDeltas.first() - beforeDelta <= maxOf(enteringStep * 1.5f, rootWidth * 0.25f),
                )
                for (i in 1 until afterDeltas.size) {
                    assertTrue("顶栏返回打断退场必须单调不减（after=$afterDeltas）", afterDeltas[i] >= afterDeltas[i - 1] - 0.5f)
                }
                assertTrue("顶栏返回打断末帧应推进接近屏宽（after=$afterDeltas）", afterDeltas.last() > rootWidth * 0.85f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH - 1, env.hostVm.state.value.detailDrilldownStack.size)
            assertEquals("2010", env.hostVm.state.value.visibleThread?.tid)
        }

        // 2. 右滑起手打断满栈推资料页进入（并验证短消息满栈右滑起手同样连续）
        fun assertRightSwipeInterruptsCappedEnterContinuously(
            label: String,
            enteringText: String,
            expectedUnderlayTid: String,
            triggerCappedPush: () -> Unit,
        ) {
            assertEquals(MAX_DETAIL_DRILLDOWN_DEPTH, env.hostVm.state.value.detailDrilldownStack.size)
            val enterDeltas = mutableListOf<Float>()
            val afterDeltas = mutableListOf<Float>()
            var idleFrame = -1
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnIdle { triggerCappedPush() }
                repeat(5) {
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.onAllNodesWithText(enteringText).fetchSemanticsNodes().firstOrNull()?.let { node ->
                        if (node.boundsInRoot.width > 0f) enterDeltas += node.boundsInRoot.left
                    }
                }
                val beforeDelta = enterDeltas.last()
                assertTrue("$label: 打断前应处于进入中途（before=$beforeDelta）", beforeDelta > rootWidth * 0.15f && beforeDelta < rootWidth * 0.85f)

                // 在进入中的顶页表面右滑起手越过 touchSlop -> 跟手继续右滑 -> 快甩松手提交
                composeRule.onRoot().performTouchInput {
                    down(Offset(beforeDelta + 20f, height * 0.50f))
                    moveBy(Offset(touchSlop + 20f, 0f), delayMillis = 1L)
                }
                composeRule.mainClock.advanceTimeByFrame()
                val scrubStartDelta = composeRule.onNodeWithText(enteringText).fetchSemanticsNode().boundsInRoot.left
                afterDeltas += scrubStartDelta
                assertTrue(
                    "$label: 右滑起手首帧不得跳回 0（before=$beforeDelta, scrubStart=$scrubStartDelta）",
                    scrubStartDelta >= beforeDelta - 1f,
                )
                assertTrue(
                    "$label: 右滑起手首帧位移增量应与手指拖拽匹配（before=$beforeDelta, scrubStart=$scrubStartDelta）",
                    scrubStartDelta - beforeDelta <= rootWidth * 0.25f,
                )

                composeRule.onRoot().performTouchInput {
                    moveBy(Offset(width * 0.14f, 0f), delayMillis = 16L)
                }
                composeRule.mainClock.advanceTimeByFrame()
                val scrubMidDelta = composeRule.onNodeWithText(enteringText).fetchSemanticsNode().boundsInRoot.left
                afterDeltas += scrubMidDelta
                assertTrue("$label: 右滑跟手应单调向右（start=$scrubStartDelta, mid=$scrubMidDelta）", scrubMidDelta >= scrubStartDelta - 0.5f)

                composeRule.onRoot().performTouchInput {
                    moveBy(Offset(width * 0.15f, 0f), delayMillis = 16L)
                    up()
                }
                var frame = 0
                while (idleFrame < 0 && frame < 40) {
                    composeRule.mainClock.advanceTimeByFrame()
                    frame++
                    val nodes = composeRule.onAllNodesWithText(enteringText).fetchSemanticsNodes()
                    if (nodes.isEmpty()) {
                        idleFrame = frame
                        break
                    }
                    val node = nodes.first()
                    if (node.boundsInRoot.width > 0f) afterDeltas += node.boundsInRoot.left
                }
                composeRule.mainClock.advanceTimeByFrame()

                assertTrue("$label: 右滑提交后应在 40 帧内完成退场（after=$afterDeltas）", idleFrame > 0)
                for (i in 1 until afterDeltas.size) {
                    assertTrue(
                        "$label: 右滑起手至退场全程位移必须单调不减（${afterDeltas[i - 1]} -> ${afterDeltas[i]}，全部=$afterDeltas）",
                        afterDeltas[i] >= afterDeltas[i - 1] - 0.5f,
                    )
                }
                assertTrue("$label: 全程不得回跳至打断前位置左侧（before=$beforeDelta, after=$afterDeltas）", afterDeltas.none { it < beforeDelta - 1f })
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            assertEquals("$label: 退场后栈长应为 9", MAX_DETAIL_DRILLDOWN_DEPTH - 1, env.hostVm.state.value.detailDrilldownStack.size)
            assertEquals("$label: 退场后应回到旧帖 $expectedUnderlayTid", expectedUnderlayTid, env.hostVm.state.value.visibleThread?.tid)
        }

        // 补回满栈 10 层：[2002..2010, 2012]
        composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("2012", "测试帖子标题 2012", 2)) }
        composeRule.waitForIdle()
        assertRightSwipeInterruptsCappedEnterContinuously(
            label = "右滑起手打断满栈推资料页",
            enteringText = "资料页:楼层作者42",
            expectedUnderlayTid = "2012",
        ) {
            env.hostVm.pushUserProfile("42", "楼层作者42")
        }

        // 补回满栈 10 层：[2003..2010, 2012, 2013]
        composeRule.runOnIdle { env.hostVm.openThreadInDetail(ThreadNavArgs("2013", "测试帖子标题 2013", 2)) }
        composeRule.waitForIdle()
        assertRightSwipeInterruptsCappedEnterContinuously(
            label = "右滑起手打断满栈推短消息",
            enteringText = "短消息对话:77",
            expectedUnderlayTid = "2013",
        ) {
            env.hostVm.pushSmsConversation(SmsConversationArgs("77", "好友77"))
        }
    }

    private class DrilldownThreadDetailRepository(
        private val singlePageTids: Set<String> = emptySet(),
    ) : ThreadDetailRepository {
        override suspend fun loadPage(
            tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority,
        ): ThreadDetailLoadResult {
            val isShortSinglePage = tid in singlePageTids
            val floorCount = if (isShortSinglePage) 2 else 25
            val lastPage = if (isShortSinglePage) 1 else 3
            val floors = (1..floorCount).map { i ->
                val pid = if (page == 3 && tid == "1001") (3000 + i).toString() else if (page == 1) "${tid}_$i" else "${tid}_p${page}_$i"
                val blocks = when {
                    tid == "1001" && page == 1 && i == 1 -> listOf(
                        ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $i 楼 [pid=$pid]"))),
                        ContentBlock.Text(listOf(InlineSpan.Link("前往关联帖子1002", "https://www.4d4y.com/forum/viewthread.php?tid=1002"))),
                        ContentBlock.Text(listOf(InlineSpan.Link("跳到本帖第3页18楼", "https://www.4d4y.com/forum/redirect.php?goto=findpost&ptid=1001&pid=3018"))),
                    )
                    tid == "1001" && page == 1 -> listOf(
                        ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $i 楼 [pid=$pid]\n补充内容行 1\n补充内容行 2"))),
                        ContentBlock.Text(listOf(InlineSpan.Link("前往关联帖子1002", "https://www.4d4y.com/forum/viewthread.php?tid=1002"))),
                    )
                    tid == "1002" && page == 1 && i == 1 -> listOf(
                        ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $i 楼 [pid=$pid]"))),
                        ContentBlock.Text(listOf(InlineSpan.Link("回到原帖1001", "https://www.4d4y.com/forum/viewthread.php?tid=1001"))),
                    )
                    else -> listOf(
                        ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $page 页第 $i 楼 [pid=$pid]\n内容行 1\n内容行 2"))),
                    )
                }
                PostFloor(
                    postId = pid, floor = (page - 1) * 25 + i, page = page, uid = "$i", author = "楼层作者$i", avatarUrl = null,
                    timePost = "2026-11-25 10:${i.toString().padStart(2, '0')}", isWarned = false,
                    postStatus = null, signature = null, poll = null, blocks = blocks,
                )
            }
            return ThreadDetailLoadResult.Success(
                page = ThreadDetailPage(tid, 2, "测试帖子标题 $tid", page, lastPage, floors, 25, offlinePageMeta(), true),
                filter = filter,
                forumName = forumName ?: "Discovery",
                threadAuthorId = "1",
            )
        }

        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid, 3, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult {
            val resolvedTid = tid ?: pid.substringBefore('_').ifBlank { "1001" }
            val page = when {
                pid.startsWith("30") || pid.contains("_p3_") -> 3
                pid.contains("_p2_") -> 2
                else -> 1
            }
            val result = loadPage(resolvedTid, page, ThreadDetailFilter.All, recordHistory, forumName, priority)
            return if (result is ThreadDetailLoadResult.Success) result.copy(targetPostId = pid) else result
        }

        override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
        override suspend fun saveReadingPosition(tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?) = Unit
        override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
            floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, false) } }
        override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)
        override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors.map { ThreadDetailFloorItem(it, false) }
        override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors
        override suspend fun submitPollVote(fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority): PollVoteResult =
            ThreadDetailError.InvalidInput("unused")
    }
}
