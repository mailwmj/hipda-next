package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import coil3.ColorImage
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.ImageViewerLaunchArgs
import net.jejer.hipda.feature.common.ImageViewerRenderer
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.LoginOverlayRenderer
import net.jejer.hipda.feature.compose.FakeComposeSettingsRepository
import net.jejer.hipda.feature.compose.FakeImageUploadRepository
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.FakeQuickReplyAuthRepository
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.imageviewer.ImageViewerMediaActions
import net.jejer.hipda.feature.imageviewer.ImageViewerOverlay
import net.jejer.hipda.feature.imageviewer.OriginalImageDownloader
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U30 真实宿主（NextAppRoot）集成验收测试：
 * - 侧边栏模式窄屏四个根页右滑拉出 240dp 浮层 + 展开后返回键/Escape/左滑收回；
 * - 600–679dp 图标轨根页右滑拉出，二级页帖子详情右滑走 U29 返回且不拉出侧栏；
 * - 680–839dp 紧凑三栏根页右滑拉出，中右分隔线拖动优先消费不拉出侧栏；
 * - ≥ 840dp 常驻侧栏（含主动收起态）不拉出浮层；
 * - 标签行模式根列表右滑仍切版块且不拉出侧栏；
 * - 窄屏侧边栏模式帖子详情右滑走 U29 返回且不拉出侧栏；
 * - 编辑器、看图、登录浮层打开时右滑不拉出侧栏。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SidebarModalSwipeOpenIntegrationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrowSidebarMode_allFourRootDestinations_swipeRightOpensDrawerAndDismissesConsistently() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
        )
        var backDispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        // 四个一级根目的地逐一验证中部右滑 60%（144dp）展开
        val destinations = listOf(
            ShellDestination.Forum,
            ShellDestination.Messages,
            ShellDestination.Search,
            ShellDestination.Mine,
        )
        destinations.forEachIndexed { idx, dest ->
            composeRule.runOnIdle {
                harness.hostViewModel.selectDestination(dest, ShellPaneLayoutMode.SinglePane)
            }
            composeRule.waitForIdle()

            composeRule.onRoot().performTouchInput {
                val startX = width * 0.25f
                val dragPx = 150.dp.toPx()
                down(Offset(startX, height * 0.55f))
                repeat(6) { moveBy(Offset(dragPx / 6f, 0f), delayMillis = 30L) }
                up()
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
            assertEquals(
                "$dest 根页右滑展开后浮层左缘应对齐 0",
                0f,
                composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNode().boundsInRoot.left,
                1.5f,
            )

            // 展开后分别验证返回键 / Escape / 左滑 / 点遮罩收回与点按钮打开完全一致
            when (idx) {
                0 -> composeRule.runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
                1 -> composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performKeyInput { pressKey(Key.Escape) }
                2 -> composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).performTouchInput {
                    down(Offset(width * 0.85f, centerY))
                    repeat(6) { moveBy(Offset(-24.dp.toPx(), 0f), delayMillis = 16L) }
                    up()
                }
                else -> composeRule.onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput {
                    click(Offset(width * 0.85f, centerY))
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrowSidebarMode_threadDetailSwipeRight_triggersU29BackWithoutOpeningSidebar() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR, swipeBackEnabled = true),
        )
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.90f, durationMillis = 350L)
        }
        composeRule.waitForIdle()

        assertNull("帖子详情右滑必须走 U29 返回关闭帖子", harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun narrowTabsMode_rootForumSwipeRight_switchesForumTabWithoutOpeningSidebar() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS),
        )
        harness.hostViewModel.selectForumSource(ForumListSource.Forum(7))
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.90f, durationMillis = 250L)
        }
        composeRule.waitForIdle()

        assertEquals(
            "标签行模式根列表右滑必须切回上一版块 Buy & Sell（fid=6）",
            ForumListSource.Forum(6),
            harness.hostViewModel.state.value.activeForumSource,
        )
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w640dp-h1024dp-xhdpi")
    fun iconRailSinglePane_rootOpensSidebar_secondaryThreadTriggersU29BackOnly() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS, swipeBackEnabled = true),
        )
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 1. 600–679dp 图标轨根页（论坛）右滑拉出 240dp 浮层
        composeRule.onRoot().performTouchInput {
            val dragPx = 150.dp.toPx()
            down(Offset(width * 0.35f, height * 0.55f))
            repeat(6) { moveBy(Offset(dragPx / 6f, 0f), delayMillis = 30L) }
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        // 点遮罩关闭浮层
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput {
            click(Offset(width * 0.85f, centerY))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        // 2. 600–679dp 图标轨“浏览历史”等无 MineMenu 的根页也允许右滑拉出
        composeRule.runOnIdle {
            harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.History, ShellPaneLayoutMode.SidebarSinglePane)
        }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            val dragPx = 150.dp.toPx()
            down(Offset(width * 0.35f, height * 0.55f))
            repeat(6) { moveBy(Offset(dragPx / 6f, 0f), delayMillis = 30L) }
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalScrim).performTouchInput {
            click(Offset(width * 0.85f, centerY))
        }
        composeRule.waitForIdle()

        // 3. 进入二级页帖子详情后右滑：走 U29 返回，不拉出侧栏
        composeRule.runOnIdle {
            harness.hostViewModel.selectForumSource(ForumListSource.Forum(2))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.90f, durationMillis = 350L)
        }
        composeRule.waitForIdle()
        assertNull("640dp 图标轨二级页帖子详情右滑必须走 U29 返回", harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun compactThreePane_rootSwipeOpensSidebar_andDividerDragTakesPriority() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS),
        )
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 1. 中右分隔线热区右拖：由子元素分隔线优先消费并调宽中栏，不得拉出侧栏浮层
        val dividerCenter = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).fetchSemanticsNode().boundsInRoot.center
        composeRule.onRoot().performTouchInput {
            val dragPx = 40.dp.toPx()
            down(dividerCenter)
            repeat(4) { moveBy(Offset(dragPx / 4f, 0f), delayMillis = 20L) }
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
        assertTrue(
            "中右分隔线拖动应写入新的自定义中栏宽度",
            harness.settingsRepo.landscapeMiddleWidthWrites.isNotEmpty(),
        )

        // 2. 避开分隔线热区，在中栏列表中部右滑 60% -> 拉出 240dp 侧栏浮层
        composeRule.onRoot().performTouchInput {
            val startX = 120.dp.toPx()
            val dragPx = 150.dp.toPx()
            down(Offset(startX, height * 0.55f))
            repeat(6) { moveBy(Offset(dragPx / 6f, 0f), delayMillis = 30L) }
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun expandedThreePane_permanentSidebarExpandedOrCollapsed_neverOpensModalDrawerOnSwipe() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(sidebarCollapsedLandscape = false),
        )
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 常驻展开态右滑不出现模态抽屉
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.70f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        // 主动收起为 64dp 轨后右滑也不出现模态抽屉（≥ 840dp 为常驻伸缩，不加浮层右滑）
        composeRule.runOnIdle {
            harness.settingsRepo.updateSettings { it.copy(sidebarCollapsedLandscape = true) }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.70f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun overlaysOpen_fullEditorAndLoginOverlay_suppressSidebarSwipeOpen() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
        )
        val editorVm = FullEditorViewModel(
            FakePostRepository(),
            FakeImageUploadRepository(),
            FakeQuickReplyAuthRepository(),
            FakeComposeSettingsRepository(),
        ) { 10_000L }
        val loginRenderer = object : LoginOverlayRenderer {
            @Composable
            override fun Content(
                mode: LoginOverlayMode,
                onDismiss: () -> Unit,
                onLoginSuccess: () -> Unit,
            ) {
                Box(Modifier.fillMaxSize().testTag("test_login_overlay")) {
                    Text("登录浮层测试")
                }
            }
        }

        composeRule.setContent {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        loginOverlayRenderer = loginRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                        fullEditorViewModel = editorVm,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 完整编辑器打开时右滑不得拉出侧栏
        composeRule.onNodeWithContentDescription("发新帖").performClick()
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            val dragPx = 150.dp.toPx()
            down(Offset(width * 0.25f, height * 0.55f))
            repeat(6) { moveBy(Offset(dragPx / 6f, 0f), delayMillis = 30L) }
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()

        // 退出编辑器
        composeRule.runOnIdle { editorVm.requestClose(emitSavedSnackbar = false) }
        composeRule.waitForIdle()

        // 2. 登录浮层打开时右滑不得拉出侧栏
        composeRule.runOnIdle { harness.hostViewModel.openLoginOverlay(LoginOverlayMode.Login) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("test_login_overlay").assertIsDisplayed()
        composeRule.onRoot().performTouchInput {
            val dragPx = 150.dp.toPx()
            down(Offset(width * 0.25f, height * 0.55f))
            repeat(6) { moveBy(Offset(dragPx / 6f, 0f), delayMillis = 30L) }
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun compactThreePane_imageViewerOpen_suppressesSidebarSwipeOpen() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.TABS),
        )
        val offlineColorLoader = object : ImageLoader {
            override val defaults: ImageRequest.Defaults = ImageRequest.Defaults.DEFAULT
            override val components: ComponentRegistry = ComponentRegistry()
            override val memoryCache: MemoryCache? = null
            override val diskCache: DiskCache? = null
            private fun success(request: ImageRequest): ImageResult =
                SuccessResult(ColorImage(android.graphics.Color.LTGRAY, width = 200, height = 120), request, DataSource.MEMORY)
            override fun enqueue(request: ImageRequest): Disposable {
                val deferred = CompletableDeferred(success(request))
                return object : Disposable {
                    override val job: Deferred<ImageResult> = deferred
                    override val isDisposed: Boolean get() = deferred.isCancelled
                    override fun dispose() { deferred.cancel() }
                }
            }
            override suspend fun execute(request: ImageRequest): ImageResult = success(request)
            override fun shutdown() = Unit
            override fun newBuilder(): ImageLoader.Builder = throw UnsupportedOperationException()
        }
        val imageDetailRepo = object : ThreadDetailRepository {
            override suspend fun loadPage(
                tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority,
            ): ThreadDetailLoadResult {
                val floors = listOf(
                    PostFloor(
                        postId = "${tid}_1", floor = 1, page = page, uid = "1", author = "贴图作者", avatarUrl = null,
                        timePost = "2026-11-25 10:01", isWarned = false, postStatus = null, signature = null, poll = null,
                        blocks = listOf(
                            ContentBlock.Text(listOf(InlineSpan.Plain("看图测试正文"))),
                            ContentBlock.Image("https://example.com/1.jpg", "https://example.com/1.jpg", 1024L),
                            ContentBlock.Image("https://example.com/2.jpg", "https://example.com/2.jpg", 1024L),
                        ),
                    ),
                )
                return ThreadDetailLoadResult.Success(
                    page = ThreadDetailPage(tid, 2, "测试帖子标题 $tid", page, 1, floors, 1, offlinePageMeta(), true),
                    filter = filter,
                    forumName = forumName,
                    threadAuthorId = "1",
                )
            }
            override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
                loadPage(tid, 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
            override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
                loadPage(tid ?: "1001", 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
            override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
            override suspend fun saveReadingPosition(tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?) = Unit
            override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
                floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, false) } }
            override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)
            override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors.map { ThreadDetailFloorItem(it, false) }
            override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors
            override suspend fun submitPollVote(fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority): PollVoteResult =
                throw UnsupportedOperationException()
        }
        val imageVmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(imageDetailRepo, harness.gateway) as T
                else -> harness.vmFactory.create(modelClass)
            }
        }
        val imageOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory = imageVmFactory
        }
        val imageViewerRenderer = object : ImageViewerRenderer {
            @Composable
            override fun Overlay(args: ImageViewerLaunchArgs, onDismiss: () -> Unit) {
                Overlay(args, onDismiss) { null }
            }
            @Composable
            override fun Overlay(args: ImageViewerLaunchArgs, onDismiss: () -> Unit, resolveBoundsForIndex: (Int) -> Rect?) {
                ImageViewerOverlay(
                    args = args,
                    onDismiss = onDismiss,
                    originalDownloader = object : OriginalImageDownloader {
                        override fun download(url: String) = emptyFlow<net.jejer.hipda.feature.imageviewer.OriginalDownloadState>()
                    },
                    mediaActions = object : ImageViewerMediaActions {
                        override suspend fun saveImage(url: String, cachedFile: File?) = false
                        override suspend fun shareImage(url: String, cachedFile: File?) = false
                    },
                    resolveBoundsForIndex = resolveBoundsForIndex,
                )
            }
        }

        composeRule.setContent {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides imageOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        imageLoader = offlineColorLoader,
                        imageViewerRenderer = imageViewerRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 在 749×559 紧凑三栏下打开帖子并点第 2 张图打开看图浮层
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image))[1]
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 / 2").assertIsDisplayed()

        // 看图打开时右滑应切回第 1 张图，绝不拉出侧栏浮层
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.85f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertDoesNotExist()
    }
}
