package net.jejer.hipda.feature.app

import android.app.Application
import android.os.Build
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import java.util.Optional
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.HiDatabase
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
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.compose.FakeImageUploadRepository
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.imageviewer.FakeImageViewerMediaActions
import net.jejer.hipda.feature.imageviewer.FakeOriginalImageDownloader
import net.jejer.hipda.feature.imageviewer.ImageViewerRendererImpl
import net.jejer.hipda.feature.login.LoginOverlayRendererImpl
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.messages.FakeSmsRepository
import net.jejer.hipda.feature.messages.MessagesPaneRendererImpl
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsMessageItem
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.parser.user.UserProfile
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * V-U29 独立探针验证：在真实全链路（`NextAppRoot` + `HiAdaptiveShell` + `MultiPaneReadingContainer` + 真实业务页）上，
 * 独立检验整屏右滑返回、系统预测性返回跟手动画、反例与防误触隔离、旋转/展开三栏状态保持、玻璃预算与底层隔离、以及设置开关行为。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SinglePaneSwipeBackVerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

    // =========================================================================
    // 真实离线全链路测试底座（不改生产代码与原实现单测）
    // =========================================================================

    private class RealChainProbeEnv(
        initialSettings: AppSettings = AppSettings(),
        private val galleryImages: List<String> = listOf(
            "https://img.example.invalid/probe_1.jpg",
            "https://img.example.invalid/probe_2.jpg",
        ),
    ) : AutoCloseable {
        val context: Application = ApplicationProvider.getApplicationContext()
        val harness = MultiPaneTestHarness(initialSettings = initialSettings)
        val db: HiDatabase = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val imageLoader: ImageLoader = createReadyImageLoader()
        val postRepo = FakePostRepository()
        val uploadRepo = FakeImageUploadRepository()
        val detailRepo = ProbeThreadDetailRepository(galleryImages)
        val smsRepo = FakeSmsRepository(
            initialConversations = listOf(
                SmsConversationItem("2001", "对话好友甲", null, "10:00", "你好，最近怎么样", isNew = false),
            ),
            initialMessages = listOf(
                SmsMessageItem("2001", "对话好友甲", null, "10:00", "你好，最近怎么样", isNew = false, isMine = false),
            ),
        )
        val notifyRepo = FakeNotifyRepository()
        val favRepo = ProbeFavoriteRepository()
        val userRepo = ProbeUserRepository()
        val blacklistRepo = ProbeBlacklistRepository()
        val updateController = NoOpUpdateController()
        val fullEditorViewModel = FullEditorViewModel(postRepo, uploadRepo, harness.authRepo, harness.settingsRepo)

        val vmFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                    ThreadDetailViewModel(detailRepo, harness.gateway) as T
                modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                    QuickReplyViewModel(postRepo, harness.authRepo, System::currentTimeMillis) as T
                else -> harness.vmFactory.create(modelClass)
            }
        }

        val owner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
        }

        val loginRenderer = LoginOverlayRendererImpl(harness.authRepo, harness.gateway)
        val messagesRenderer = MessagesPaneRendererImpl(smsRepo, notifyRepo, harness.authRepo, harness.gateway)
        val searchMineRenderer = SearchMinePaneRendererImpl(
            searchRepository = harness.searchRepo,
            favoriteRepository = favRepo,
            browseHistoryDao = db.browseHistoryDao(),
            authRepository = harness.authRepo,
            settingsRepository = harness.settingsRepo,
            siteAccessGateway = harness.gateway,
        )
        val settingsProfileRenderer = SettingsProfilePaneRendererImpl(
            appContext = context,
            settingsRepository = harness.settingsRepo,
            notificationScheduler = NoOpScheduler,
            imageLoader = imageLoader,
            authRepository = harness.authRepo,
            blacklistRepository = blacklistRepo,
            userRepository = userRepo,
            updateController = updateController,
        )
        val imageViewerRenderer = ImageViewerRendererImpl(
            FakeOriginalImageDownloader(),
            FakeImageViewerMediaActions(),
        )

        var backDispatcher: OnBackPressedDispatcher? = null

        @androidx.compose.runtime.Composable
        fun Render(
            windowSize: DpSize? = null,
            glassEnv: GlassEnvironmentState = GlassEnvironmentState.RefractionAndBlur,
        ) {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            val rootContent: @androidx.compose.runtime.Composable () -> Unit = {
                ProvideGlassEnvironment(state = glassEnv) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = harness.authRepo.currentAccount,
                            smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                            notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                            imageLoader = imageLoader,
                            loginOverlayRenderer = loginRenderer,
                            messagesPaneRenderer = messagesRenderer,
                            searchMinePaneRenderer = searchMineRenderer,
                            settingsProfilePaneRenderer = settingsProfileRenderer,
                            imageViewerRenderer = imageViewerRenderer,
                            hostViewModel = harness.hostViewModel,
                            forumViewModel = harness.forumViewModel,
                            fullEditorViewModel = fullEditorViewModel,
                        )
                    }
                }
            }
            if (windowSize != null) {
                MultiPaneResizableWindowHost(windowSize) { rootContent() }
            } else {
                rootContent()
            }
        }

        override fun close() {
            owner.viewModelStore.clear()
            db.close()
        }
    }

    // =========================================================================
    // 1. 重点一：单栏 5 类二级页整屏右滑（过半返回 1 级 / 30% 慢松复原 / 快甩 / 连滑不跳级）
    // =========================================================================

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe1a_allFiveSinglePaneSecondaryPages_midScreenSwipeOverHalf_returnsExactlyOneLevel() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            // (1) 帖子详情 -> 过半右滑返回论坛列表
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertNull("帖子详情过半右滑应返回论坛列表", env.harness.hostViewModel.state.value.selectedThread)
            composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()

            // (2) 资料页（从帖子作者进入）-> 过半右滑恰好返回 1 级（保留帖子详情）
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasText("linus_hi") and hasClickAction()).performClick()
            composeRule.waitForIdle()
            assertEquals(1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)
            composeRule.onNodeWithText("TA 的帖子").assertIsDisplayed()

            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertTrue(
                "资料页右滑应仅弹出 1 级下钻",
                env.harness.hostViewModel.state.value.detailDrilldownStack.isEmpty(),
            )
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 资料页 -> 发短消息下钻 -> 过半右滑仅弹出短消息对话，留在资料页
            composeRule.onNode(hasText("linus_hi") and hasClickAction()).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("发短消息").performClick()
            composeRule.waitForIdle()
            assertEquals(2, env.harness.hostViewModel.state.value.detailDrilldownStack.size)

            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertEquals(1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)
            assertTrue(
                env.harness.hostViewModel.state.value.detailDrilldownStack.single() is DetailDrilldownEntry.UserProfile,
            )

            // 清回列表
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertNull(env.harness.hostViewModel.state.value.selectedThread)

            // (3) 短消息对话（从消息列表进入）-> 过半右滑返回消息列表
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("对话好友甲").performClick()
            composeRule.waitForIdle()
            assertNotNull(env.harness.hostViewModel.state.value.selectedSmsConversation)

            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertNull(
                "短消息对话右滑应返回消息列表",
                env.harness.hostViewModel.state.value.selectedSmsConversation,
            )
            composeRule.onNodeWithText("对话好友甲").assertIsDisplayed()

            // (4) 我的子页（收藏与关注）& (5) 设置子页（分组详情 + 管理版块子子页）
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("收藏与关注").performClick()
            composeRule.waitForIdle()
            assertEquals(
                ShellSidebarEntry.FavoritesAndAttention,
                env.harness.hostViewModel.state.value.activeMineSubPage,
            )

            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertNull(
                "收藏与关注右滑应回到我的菜单",
                env.harness.hostViewModel.state.value.activeMineSubPage,
            )

            // 我的 -> 设置（分组列表）-> 论坛与发帖 -> 管理版块
            composeRule.onNodeWithText("设置").performClick()
            composeRule.waitForIdle()
            assertEquals(ShellSidebarEntry.Settings, env.harness.hostViewModel.state.value.activeMineSubPage)
            assertFalse(env.harness.hostViewModel.state.value.isSettingsDetailOpen)

            composeRule.onNodeWithText("论坛与发帖").performClick()
            composeRule.waitForIdle()
            assertTrue(env.harness.hostViewModel.state.value.isSettingsDetailOpen)

            composeRule.onNodeWithText("管理版块").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("已关注").assertIsDisplayed()

            // 右滑 1 次：管理版块 -> 论坛与发帖详情（不跳级）
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("已关注").assertDoesNotExist()
            composeRule.onNodeWithText("论坛与发帖").assertIsDisplayed()
            assertTrue(env.harness.hostViewModel.state.value.isSettingsDetailOpen)

            // 右滑 2 次：论坛与发帖详情 -> 设置分组列表
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertFalse(env.harness.hostViewModel.state.value.isSettingsDetailOpen)
            assertEquals(ShellSidebarEntry.Settings, env.harness.hostViewModel.state.value.activeMineSubPage)

            // 右滑 3 次：设置分组列表 -> 我的菜单
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertNull(env.harness.hostViewModel.state.value.activeMineSubPage)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe1b_thirtyPercentSlowRelease_cancelsWithZeroResidualTransform() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            val density = composeRule.density
            val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
            val rootHeight = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height
            val dragDelta = rootWidth * 0.30f

            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.onRoot().performTouchInput {
                    down(Offset(rootWidth * 0.35f, rootHeight * 0.5f))
                    val steps = 12
                    repeat(steps) {
                        moveBy(Offset(dragDelta / steps, 0f))
                        advanceEventTime(50L)
                    }
                }
                composeRule.mainClock.advanceTimeByFrame()

                val midTransform = inspectLayerTransformForText("回复", density)
                assertNotNull("30% 跟手期间顶层应挂有图形变换", midTransform)
                assertTrue("30% 拖拽缩放应位于 (0.95, 1.0)，实际=${midTransform!!.scaleX}", midTransform.scaleX in 0.96f..0.98f)
                assertTrue("30% 拖拽位移应 > 0，实际=${midTransform.translationX}", midTransform.translationX > 0f)

                composeRule.onRoot().performTouchInput { up() }
                repeat(40) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertEquals("30% 慢松不应关闭帖子", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            val settledTransform = inspectLayerTransformForText("回复", density)
            if (settledTransform != null) {
                assertEquals("取消后 scaleX 必须回到 1.0", 1f, settledTransform.scaleX, 0.001f)
                assertEquals("取消后 scaleY 必须回到 1.0", 1f, settledTransform.scaleY, 0.001f)
                assertEquals("取消后 translationX 必须回到 0.0", 0f, settledTransform.translationX, 0.5f)
            }
            val detailSurfaceBounds = findTopContainerSurfaceBounds("回复")
            assertEquals("取消后页面左缘必须完全复原到 0", 0f, detailSurfaceBounds.left, 0.5f)
            assertEquals("取消后页面宽必须复原到全屏宽", rootWidth, detailSurfaceBounds.width, 0.5f)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe1c_fastShortFling_commitsBackEvenBelowHalfDistance() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 仅滑动 22% 宽度（< 50%），但 30ms 完成（约 3000dp/s >> 600dp/s）
            swipeMidScreenRightFling(fraction = 0.22f, durationMs = 30L)
            composeRule.waitForIdle()

            assertNull("短距离快甩应触发返回关闭帖子", env.harness.hostViewModel.state.value.selectedThread)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe1d_twoConsecutiveFastRightSwipes_neverSkipLevelsAndStopAtRoot() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            // (A) 3 级栈：Forum -> Thread(1001) -> UserProfile -> SmsConversation
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasText("linus_hi") and hasClickAction()).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("发短消息").performClick()
            composeRule.waitForIdle()
            assertEquals(2, env.harness.hostViewModel.state.value.detailDrilldownStack.size)

            // 第 1 次快甩还在退场动画途中（仅推进 2 帧）立刻发起第 2 次快甩
            composeRule.mainClock.autoAdvance = false
            try {
                swipeMidScreenRightFling(fraction = 0.35f, durationMs = 36L)
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()

                assertEquals(
                    "第 1 次快甩只能弹 1 级（剩余 UserProfile）",
                    1,
                    env.harness.hostViewModel.state.value.detailDrilldownStack.size,
                )

                swipeMidScreenRightFling(fraction = 0.35f, durationMs = 36L)
                repeat(45) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertTrue(
                "连续两次快甩应恰好依次弹出 SmsConversation 和 UserProfile，且不得跳过 Thread(1001) 直接回列表",
                env.harness.hostViewModel.state.value.detailDrilldownStack.isEmpty(),
            )
            assertEquals(
                "连续两次快甩不得跳级关闭底层帖子",
                "1001",
                env.harness.hostViewModel.state.value.selectedThread?.tid,
            )

            // (B) 只剩 1 级（Thread -> Forum）时连续两次快甩：第 1 次返回列表，第 2 次在根列表不再继续退层或崩溃
            composeRule.mainClock.autoAdvance = false
            try {
                swipeMidScreenRightFling(fraction = 0.35f, durationMs = 36L)
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                swipeMidScreenRightFling(fraction = 0.35f, durationMs = 36L)
                repeat(45) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertNull(env.harness.hostViewModel.state.value.selectedThread)
            assertEquals(ShellDestination.Forum, env.harness.hostViewModel.state.value.selectedDestination)
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h900dp-xhdpi")
    fun probe1e_sidebarSinglePane640dp_midScreenSwipeReturnsOneLevel() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L, startXFraction = 0.35f)
            composeRule.waitForIdle()

            assertNull("640dp 图标轨单栏右滑应返回列表", env.harness.hostViewModel.state.value.selectedThread)
        }
    }

    // =========================================================================
    // 2. 重点二：反例（根列表切版块、看图切图、跳楼位置栈、三栏/铰链、浮层、竖/斜拖动）
    // =========================================================================

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe2a_forumRootListRightSwipe_switchesForumTabAndDoesNotInvokeBack() {
        RealChainProbeEnv(
            initialSettings = AppSettings(followedForums = listOf(2, 6, 7)),
        ).use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            // 切到第 3 个关注版块 fid=7（此时 ReturnToDefaultForum 若被误触发会直接跳回 fid=2，而横滑切版块只回退一格到 fid=6）
            composeRule.runOnIdle {
                env.harness.hostViewModel.selectForumSource(ForumListSource.Forum(7))
            }
            composeRule.waitForIdle()
            assertEquals(ForumListSource.Forum(7), env.harness.hostViewModel.state.value.activeForumSource)

            swipeMidScreenRightSlow(fraction = 0.55f, durationMs = 350L)
            composeRule.waitForIdle()

            assertEquals(
                "论坛列表右滑应切到相邻上一个版块 fid=6，绝不能走 ReturnToDefaultForum 直接跳回 fid=2",
                ForumListSource.Forum(6),
                env.harness.hostViewModel.state.value.activeForumSource,
            )
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe2b_imageViewerRightSwipe_switchesImagePageAndNeverClosesViewerOrThread() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            // 点第 1 张图打开看图（共 2 张）
            val thumbMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image) and
                hasClickAction()
            composeRule.onAllNodes(thumbMatcher, useUnmergedTree = true).onFirst().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("1 / 2").assertIsDisplayed()

            // 左滑到 2 / 2
            swipeHorizontally(startFrac = 0.85f, endFrac = 0.15f)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("2 / 2").assertIsDisplayed()

            // 屏幕中部右滑过半：应切回 1 / 2，不得关闭看图或帖子
            swipeMidScreenRightSlow(fraction = 0.65f, durationMs = 300L, startXFraction = 0.2f)
            composeRule.waitForIdle()

            composeRule.onNodeWithText("1 / 2").assertIsDisplayed()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe2c_threadWithPositionStack_firstSwipePopsPositionAndSecondClosesThread() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("帖子 1001 第 1 楼正文。").assertIsDisplayed()

            // 通过底栏 {N}楼 -> 最新回复 压入跳楼位置栈
            composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("最新回复").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("帖子 1001 第 75 楼正文。").assertIsDisplayed()

            // 第 1 次右滑：只退回跳楼前位置（第 1 页第 1 楼），帖子不关闭
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNodeWithText("帖子 1001 第 1 楼正文。").assertIsDisplayed()

            // 第 2 次右滑：位置栈已空，关闭帖子返回论坛列表
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 450L)
            composeRule.waitForIdle()
            assertNull(env.harness.hostViewModel.state.value.selectedThread)
        }
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe2d_threePane_swipeRightInRightPaneDoesNotNavigateBack() {
        // (1) 三栏（749x559）：右栏帖子详情 + 下钻资料页均不响应整屏右滑返回
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasText("linus_hi") and hasClickAction()).performClick()
            composeRule.waitForIdle()
            assertEquals(1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)

            val detailBounds = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文"))
                .fetchSemanticsNode().boundsInRoot
            swipeWithinBoundsRightSlow(detailBounds, fraction = 0.65f)
            composeRule.waitForIdle()

            assertEquals("三栏下在右栏右滑不得弹出下钻", 1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
        }
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe2d_hingeTwoPane_swipeRightInRightPaneDoesNotNavigateBack() {
        // (2) 铰链双栏（749x559 + 竖向分隔铰链）：右栏右滑不触发返回
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            RealChainProbeEnv().use { env ->
                composeRule.setContent { env.Render() }
                composeRule.waitForIdle()

                composeRule.onNodeWithText("测试帖子标题 1001").performClick()
                composeRule.waitForIdle()
                composeRule.onNode(hasText("linus_hi") and hasClickAction()).performClick()
                composeRule.waitForIdle()
                assertEquals(1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)

                val detailBounds = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文"))
                    .fetchSemanticsNode().boundsInRoot
                swipeWithinBoundsRightSlow(detailBounds, fraction = 0.65f)
                composeRule.waitForIdle()

                assertEquals("铰链双栏下在右栏右滑不得弹出下钻", 1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)
                assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            }
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe2e_overlaysOpen_quickReplyFullEditorJumpBarFloorMenuLogin_blockSwipeBack() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            // 1. 快速回复打开时：在面板区域（y=0.88h）与上半区均不得触发整屏右滑返回
            composeRule.onNodeWithText("回复").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("展开全屏").assertIsDisplayed()
            swipeMidScreenRightSlow(fraction = 0.6f, durationMs = 400L, yFraction = 0.88f)
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNodeWithContentDescription("展开全屏").assertIsDisplayed()

            // 2. 展开完整编辑器时：右滑无效
            composeRule.onNodeWithContentDescription("展开全屏").performClick()
            composeRule.waitForIdle()
            assertTrue(env.fullEditorViewModel.uiState.value.isOpen)
            swipeMidScreenRightSlow(fraction = 0.6f, durationMs = 400L, yFraction = 0.5f)
            composeRule.waitForIdle()
            assertTrue("完整编辑器打开时右滑不得关闭编辑器", env.fullEditorViewModel.uiState.value.isOpen)
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 关掉编辑器 -> 回帖子详情
            composeRule.runOnIdle { env.backDispatcher?.onBackPressed() }
            composeRule.waitForIdle()
            assertFalse(env.fullEditorViewModel.uiState.value.isOpen)

            // 3. 内联跳页条展开时：在跳页条区域右滑无效
            composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("顶楼").assertIsDisplayed()
            val rootWidthPx = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
            val jumpBounds = composeRule.onNodeWithText("顶楼").fetchSemanticsNode().boundsInRoot
            val jumpStartX = jumpBounds.center.x
            val jumpDx = (rootWidthPx - jumpStartX - 8f).coerceAtLeast(rootWidthPx * 0.55f)
            composeRule.onRoot().performTouchInput {
                down(Offset(jumpStartX, jumpBounds.center.y))
                repeat(12) {
                    moveBy(Offset(jumpDx / 12f, 0f))
                    advanceEventTime(33L)
                }
                up()
            }
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNodeWithText("顶楼").assertIsDisplayed()
            composeRule.runOnIdle { env.backDispatcher?.onBackPressed() }
            composeRule.waitForIdle()

            // 4. 楼层长按菜单打开时：在菜单区域右滑无效
            composeRule.onNodeWithText("帖子 1001 第 1 楼正文。").performTouchInput { longClick() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("引用回复").assertIsDisplayed()
            val menuBounds = composeRule.onNodeWithText("引用回复").fetchSemanticsNode().boundsInRoot
            val menuStartX = menuBounds.left + (menuBounds.width * 0.15f)
            val menuDx = (rootWidthPx - menuStartX - 8f).coerceAtLeast(rootWidthPx * 0.5f)
            val exitRowDy = (menuBounds.height + 24f).coerceAtMost(menuDx * 0.35f)
            composeRule.onRoot().performTouchInput {
                down(Offset(menuStartX, menuBounds.center.y))
                repeat(12) {
                    moveBy(Offset(menuDx / 12f, exitRowDy / 12f))
                    advanceEventTime(33L)
                }
                up()
            }
            composeRule.waitForIdle()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNodeWithText("引用回复").assertIsDisplayed()
            composeRule.runOnIdle { env.backDispatcher?.onBackPressed() }
            composeRule.waitForIdle()

            // 5. 登录浮层打开时：右滑无效
            composeRule.runOnIdle { env.harness.hostViewModel.openLoginOverlay(LoginOverlayMode.Login) }
            composeRule.waitForIdle()
            assertEquals(LoginOverlayMode.Login, env.harness.hostViewModel.state.value.loginOverlayMode)
            swipeMidScreenRightSlow(fraction = 0.6f, durationMs = 400L, yFraction = 0.5f)
            composeRule.waitForIdle()
            assertEquals(LoginOverlayMode.Login, env.harness.hostViewModel.state.value.loginOverlayMode)
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h900dp-xhdpi")
    fun probe2e_sidebarModalOverlayOpenIn640dp_blocksSwipeBack() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

            // 在抽屉右侧区域向右滑动 -> 不触发底层帖子右滑返回
            swipeMidScreenRightSlow(fraction = 0.45f, durationMs = 350L, startXFraction = 0.45f)
            composeRule.waitForIdle()

            assertEquals("240dp 侧栏浮层打开时右滑不得返回关闭帖子", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe2f_verticalDiagonalLeftSwipesAndSettingsSlider_onlyScrollOrSlideNeverBack() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            val listScrollMatcher = SemanticsMatcher("verticalScroll") {
                SemanticsProperties.VerticalScrollAxisRange in it.config
            }
            val scrollBefore = composeRule.onAllNodes(listScrollMatcher, useUnmergedTree = true).onFirst()
                .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

            val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
            val w = rootBounds.width
            val h = rootBounds.height

            // 1. 竖向拖动 -> 列表滚动，不返回
            composeRule.onRoot().performTouchInput {
                down(Offset(w * 0.5f, h * 0.65f))
                repeat(8) {
                    moveBy(Offset(0f, -h * 0.04f))
                    advanceEventTime(20L)
                }
                up()
            }
            composeRule.waitForIdle()
            val scrollAfterVertical = composeRule.onAllNodes(listScrollMatcher, useUnmergedTree = true).onFirst()
                .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue("竖滑应正常滚动正文", scrollAfterVertical > scrollBefore)
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 2. 斜向拖动（dx > 0 但 |dx| <= 2|dy|，如 dx=120dp, dy=-100dp）-> 只滚动，不触发右滑返回
            val density = composeRule.density
            val dxStep = with(density) { 15.dp.toPx() }
            val dyStep = with(density) { -12.dp.toPx() } // |dx|=120dp <= 2*96dp=192dp
            composeRule.onRoot().performTouchInput {
                down(Offset(w * 0.25f, h * 0.6f))
                repeat(8) {
                    moveBy(Offset(dxStep, dyStep))
                    advanceEventTime(20L)
                }
                up()
            }
            composeRule.waitForIdle()
            assertEquals("斜向拖动（|dx|<=2|dy|）不得触发返回", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 3. 向左快速滑动 -> 无反应
            swipeHorizontally(startFrac = 0.75f, endFrac = 0.15f)
            composeRule.waitForIdle()
            assertEquals("左滑不得触发返回", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 4. 子横向控件优先：在 设置 -> 外观与阅读 拖动字号 Slider -> 改变字号且不触发返回
            composeRule.runOnIdle {
                env.harness.hostViewModel.closeThread()
                env.harness.hostViewModel.openSettingsGroup(SettingsGroup.Appearance, openDetailInSinglePane = true)
            }
            composeRule.waitForIdle()
            val listMatcher = hasScrollToNodeAction()
            composeRule.onNode(listMatcher).performScrollToNode(hasText("字号"))
            composeRule.waitForIdle()
            val initialStep = env.harness.settingsRepo.settingsFlow.value.fontStep
            val sliderNode = composeRule.onNode(
                SemanticsMatcher("hasSetProgress") { androidx.compose.ui.semantics.SemanticsActions.SetProgress in it.config },
            )
            sliderNode.assertIsDisplayed()
            val sliderBounds = sliderNode.fetchSemanticsNode().boundsInRoot
            composeRule.onRoot().performTouchInput {
                down(Offset(sliderBounds.left + sliderBounds.width * 0.25f, sliderBounds.center.y))
                repeat(8) {
                    moveBy(Offset(sliderBounds.width * 0.08f, 0f))
                    advanceEventTime(25L)
                }
                up()
            }
            composeRule.waitForIdle()
            assertTrue("拖动设置字号滑块应修改 fontStep", env.harness.settingsRepo.settingsFlow.value.fontStep != initialStep)
            assertTrue("拖动子 Slider 时不得触发页面右滑返回", env.harness.hostViewModel.state.value.isSettingsDetailOpen)
        }
    }

    // =========================================================================
    // 3. 重点三：系统预测性返回（BackEventCompat 序列、跟手/取消复原、减动效、中途旋转或切三栏）
    // =========================================================================

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe3a_systemPredictiveBackSequence_scalesAtHalf_showsUnderlay_andRestoresOrCommitsCleanly() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            val dispatcher = requireNotNull(env.backDispatcher)
            val density = composeRule.density
            val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

            // (1) 进度 0.5 预览 -> 取消复原
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnUiThread {
                    dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                }
                composeRule.mainClock.advanceTimeByFrame()

                val tHalf = inspectLayerTransformForText("回复", density)
                assertNotNull("系统预测性返回进度 0.5 应挂有图形变换", tHalf)
                assertEquals("进度 0.5 时当前页缩放必须为 0.95±0.01", 0.95f, tHalf!!.scaleX, 0.01f)
                assertEquals("进度 0.5 时 scaleY 必须为 0.95±0.01", 0.95f, tHalf.scaleY, 0.01f)
                assertTrue("进度 0.5 时当前页应向右平移", tHalf.translationX > 0f)
                // 上一层论坛列表应已在下方挂载可见
                assertTrue(
                    "进度 0.5 时底层论坛列表必须已可见",
                    composeRule.onAllNodesWithText("测试帖子标题 1002", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
                )

                // 取消预测性返回 -> 完全复原
                composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
                repeat(45) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertEquals("取消预测性返回后帖子应保留", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            val restoredBounds = findTopContainerSurfaceBounds("回复")
            assertEquals("取消后页面左缘必须完全复原到 0", 0f, restoredBounds.left, 0.5f)
            assertEquals("取消后页面宽必须复原到全屏宽", rootWidth, restoredBounds.width, 0.5f)

            // (2) 进度 0.5 提交 -> 退出回到列表
            composeRule.runOnUiThread {
                dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                dispatcher.onBackPressed()
            }
            composeRule.waitForIdle()
            assertNull("提交预测性返回后应关闭帖子", env.harness.hostViewModel.state.value.selectedThread)
        }
    }

    @Test
    @Config(qualifiers = "w933dp-h900dp-xhdpi")
    fun probe3b_midScrubRotateOrExpandToThreePane_doesNotCrashAndPreservesReadingPosition() {
        RealChainProbeEnv().use { env ->
            val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
            composeRule.setContent { env.Render(windowSize = windowSize.value) }
            composeRule.waitForIdle()

            // 打开 25 楼长帖并滚动到第 8 楼附近
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("帖子 1001 第 10 楼正文。"))
            composeRule.waitForIdle()

            val detailScrollBefore = readDetailScrollPosition("帖子 1001 第 10 楼正文。")
            assertTrue("滚到第 10 楼后 firstVisibleItemIndex 应 > 0", detailScrollBefore > 0f)

            val dispatcher = requireNotNull(env.backDispatcher)

            // 1. 跟手到 0.5 中途：先切到 559x411（单栏旋转横屏矮屏），再切回 411x891
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnUiThread {
                    dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                }
                composeRule.mainClock.advanceTimeByFrame()

                windowSize.value = DpSize(559.dp, 411.dp)
                repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertEquals("跟手中途旋转不丢当前帖子", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNodeWithText("帖子 1001 第 10 楼正文。").assertIsDisplayed()

            // 2. 再次在 411x891 跟手到 0.5 中途，直接展开为 933x696 完整三栏！
            windowSize.value = DpSize(411.dp, 891.dp)
            composeRule.waitForIdle()
            composeRule.onNodeWithText("帖子 1001 第 10 楼正文。").assertIsDisplayed()

            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnUiThread {
                    dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                }
                composeRule.mainClock.advanceTimeByFrame()

                // 未取消也未提交，直接展开到三栏！
                windowSize.value = DpSize(933.dp, 696.dp)
                repeat(6) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "列表")).assertIsDisplayed()
            composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文")).assertIsDisplayed()
            composeRule.onNodeWithText("帖子 1001 第 10 楼正文。").assertIsDisplayed()
            val listNode = composeRule.onAllNodes(
                SemanticsMatcher("verticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config } and
                    hasScrollToNodeAction() and
                    hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文")),
                useUnmergedTree = true,
            ).fetchSemanticsNodes()
            val detailScrollThreePane = listNode.single().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue(
                "跟手中途展开到三栏不得丢失阅读滚动位置（before=$detailScrollBefore, after=$detailScrollThreePane）",
                detailScrollThreePane > 0f,
            )
            val detailPaneBounds = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文"))
                .fetchSemanticsNode().boundsInRoot
            assertTrue("展开三栏后右栏无残留缩放（scale=1.0）", detailPaneBounds.width >= 360f)
            assertNull("展开三栏后不得残留单栏跟手变换", inspectLayerTransformForText("回复", composeRule.density))
        }
    }

    // =========================================================================
    // 4. 重点四：跟手与退场期间同屏玻璃区域 ≤ 3、底层页不重复响应返回键
    // =========================================================================

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe4a_scrubAndCommitExit_glassBudgetNeverExceedsThree_andZeroNestedSources() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()

            val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
            val w = rootBounds.width
            val h = rootBounds.height

            fun verifyScrubAndCommitGlassBudget(scenario: String) {
                composeRule.mainClock.autoAdvance = false
                try {
                    composeRule.onRoot().performTouchInput {
                        down(Offset(w * 0.25f, h * 0.5f))
                        repeat(8) {
                            moveBy(Offset(w * 0.07f, 0f))
                            advanceEventTime(30L)
                        }
                    }
                    composeRule.mainClock.advanceTimeByFrame()

                    val scrubMarkers = composeRule.onAllNodes(
                        SemanticsMatcher.expectValue(HiGlassMarker, true),
                        useUnmergedTree = true,
                    ).fetchSemanticsNodes().size
                    assertTrue(
                        "$scenario 跟手预览期间同屏玻璃区域必须 ≤ 3，实际=$scrubMarkers",
                        scrubMarkers <= HiGlassTokens.MaxGlassSurfacesOnScreen,
                    )
                    composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

                    val scrubAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
                    assertEquals("$scenario 跟手预览期间严禁父子嵌套 LayerBackdrop", 0, scrubAudit.nestedLayerBackdropCount)
                    assertTrue(
                        "$scenario 跟手预览期间独立 LayerBackdrop ≤ 2，实际=${scrubAudit.layerBackdropCount}",
                        scrubAudit.layerBackdropCount <= 2,
                    )
                    assertTrue(
                        "$scenario 跟手预览期间 drawBackdrop ≤ 5，实际=${scrubAudit.drawBackdropCount}",
                        scrubAudit.drawBackdropCount <= 5,
                    )

                    composeRule.onRoot().performTouchInput { up() }
                    repeat(4) { frame ->
                        composeRule.mainClock.advanceTimeByFrame()
                        val exitMarkers = composeRule.onAllNodes(
                            SemanticsMatcher.expectValue(HiGlassMarker, true),
                            useUnmergedTree = true,
                        ).fetchSemanticsNodes().size
                        assertTrue(
                            "$scenario 退场第 $frame 帧同屏玻璃区域必须 ≤ 3，实际=$exitMarkers",
                            exitMarkers <= HiGlassTokens.MaxGlassSurfacesOnScreen,
                        )
                        val exitAudit = auditGlassModifiers(composeRule.onRoot().fetchSemanticsNode().layoutInfo)
                        assertEquals("$scenario 退场第 $frame 帧严禁嵌套 LayerBackdrop", 0, exitAudit.nestedLayerBackdropCount)
                        assertTrue(
                            "$scenario 退场第 $frame 帧独立 LayerBackdrop ≤ 2，实际=${exitAudit.layerBackdropCount}",
                            exitAudit.layerBackdropCount <= 2,
                        )
                    }
                    repeat(40) { composeRule.mainClock.advanceTimeByFrame() }
                } finally {
                    composeRule.mainClock.autoAdvance = true
                }
                composeRule.waitForIdle()
            }

            // 1. Forum 底层 + Thread 顶层（1顶栏 + 2工具栏 = 3）
            verifyScrubAndCommitGlassBudget("ThreadOverForum")
            assertNull(env.harness.hostViewModel.state.value.selectedThread)

            // 2. MineSubPage(收藏与关注) 底层 + Thread 顶层
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("收藏与关注").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("收藏测试帖 1001").performClick()
            composeRule.waitForIdle()
            verifyScrubAndCommitGlassBudget("ThreadOverMineSubPage")
            assertNull(env.harness.hostViewModel.state.value.selectedThread)
            assertEquals(ShellSidebarEntry.FavoritesAndAttention, env.harness.hostViewModel.state.value.activeMineSubPage)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe4b_underlayWithPositionStack_doesNotHijackBackPressDuringScrubOrCommit() {
        RealChainProbeEnv().use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            // 1. 打开帖子 -> 跳至末页（压入 PositionStack）-> 点作者进资料页
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("最新回复").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("帖子 1001 第 75 楼正文。").assertIsDisplayed()

            composeRule.onNode(hasText("geek_reader_25") and hasClickAction()).performClick()
            composeRule.waitForIdle()
            assertEquals(1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)

            // 2. 在资料页用系统预测性返回拖到 50%（此时底层 Thread 已挂载在 Underlay 且 Thread 持有非空 PositionStack!），
            // 然后提交返回 -> 必须只弹出资料页，底层 Thread 的 PositionStack 不得被消费！
            val dispatcher = requireNotNull(env.backDispatcher)
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnUiThread {
                    dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                }
                composeRule.mainClock.advanceTimeByFrame()
                assertTrue(
                    "资料页跟手时底层帖子第 75 楼应在 Underlay 挂载",
                    composeRule.onAllNodesWithText("帖子 1001 第 75 楼正文。", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
                )
                // 即使在跟手期间直接触发返回，也必须弹出资料页而非被底层 Thread 的 PositionStack 抢走
                composeRule.runOnUiThread { dispatcher.onBackPressed() }
                repeat(45) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()

            assertTrue("资料页必须已弹出", env.harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
            composeRule.onNodeWithText("帖子 1001 第 75 楼正文。").assertIsDisplayed()

            // 3. 现在回到帖子详情（ActiveIdle），再按返回 -> 此时 PositionStack 才响应并回到第 1 楼！
            composeRule.runOnUiThread { dispatcher.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("帖子 1001 第 1 楼正文。").assertIsDisplayed()
            assertEquals("1001", env.harness.hostViewModel.state.value.selectedThread?.tid)
        }
    }

    // =========================================================================
    // 5. 重点五：设置开关关闭后整屏右滑全部停用，系统预测性返回仍跟手
    // =========================================================================

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe5a_toggleOffInRealSettings_disablesAllSwipeBackWhileSystemPredictiveBackRemainsActive() {
        RealChainProbeEnv(galleryImages = emptyList()).use { env ->
            composeRule.setContent { env.Render() }
            composeRule.waitForIdle()

            // 1. 经真实 UI 进入 我的 -> 设置 -> 外观与阅读 -> 关闭「整屏右滑返回」
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("设置").performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("外观与阅读").performClick()
            composeRule.waitForIdle()

            composeRule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("整屏右滑返回"))
            composeRule.waitForIdle()
            val toggleNode = composeRule.onNode(
                hasText("整屏右滑返回") and SemanticsMatcher("isSwitch") {
                    SemanticsProperties.Role in it.config && it.config[SemanticsProperties.Role] == Role.Switch
                },
            )
            toggleNode.assertIsOn()
            toggleNode.performClick()
            composeRule.waitForIdle()
            toggleNode.assertIsOff()
            assertFalse("点击后应持久化 swipeBackEnabled = false", env.harness.settingsRepo.settingsFlow.value.swipeBackEnabled)

            // 2. 开关关闭后：设置子页内右滑过半与快甩均无效
            swipeMidScreenRightSlow(fraction = 0.6f, durationMs = 400L)
            composeRule.waitForIdle()
            assertTrue("关闭开关后设置子页右滑不得返回", env.harness.hostViewModel.state.value.isSettingsDetailOpen)

            // 通过系统返回回到我的 -> 收藏与关注：右滑无效
            val dispatcher = requireNotNull(env.backDispatcher)
            composeRule.runOnUiThread { dispatcher.onBackPressed() } // 关闭设置详情
            composeRule.waitForIdle()
            composeRule.runOnUiThread { dispatcher.onBackPressed() } // 关闭设置分组列表
            composeRule.waitForIdle()
            composeRule.onNodeWithText("收藏与关注").performClick()
            composeRule.waitForIdle()
            swipeMidScreenRightFling(fraction = 0.4f, durationMs = 35L)
            composeRule.waitForIdle()
            assertEquals(ShellSidebarEntry.FavoritesAndAttention, env.harness.hostViewModel.state.value.activeMineSubPage)

            // 3. 短消息对话：右滑无效
            composeRule.runOnUiThread { dispatcher.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("对话好友甲").performClick()
            composeRule.waitForIdle()
            swipeMidScreenRightSlow(fraction = 0.6f, durationMs = 400L)
            composeRule.waitForIdle()
            assertNotNull(env.harness.hostViewModel.state.value.selectedSmsConversation)

            // 4. 帖子详情 & 用户资料：右滑均无效
            composeRule.runOnUiThread { dispatcher.onBackPressed() }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            composeRule.onNode(hasText("linus_hi") and hasClickAction()).performClick()
            composeRule.waitForIdle()

            swipeMidScreenRightSlow(fraction = 0.6f, durationMs = 400L)
            composeRule.waitForIdle()
            assertEquals("关闭开关后资料页右滑不得返回", 1, env.harness.hostViewModel.state.value.detailDrilldownStack.size)

            composeRule.runOnUiThread { dispatcher.onBackPressed() }
            composeRule.waitForIdle()
            val rootHeightPx = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height
            val floorBodyYFraction = composeRule.onNodeWithText("帖子 1001 第 1 楼正文。")
                .fetchSemanticsNode().boundsInRoot.center.y / rootHeightPx
            swipeMidScreenRightSlow(fraction = 0.56f, durationMs = 400L, startXFraction = 0.25f, yFraction = floorBodyYFraction)
            composeRule.waitForIdle()
            swipeMidScreenRightFling(fraction = 0.40f, durationMs = 35L, startXFraction = 0.25f, yFraction = floorBodyYFraction)
            composeRule.waitForIdle()
            assertTrue("关闭开关后帖子详情右滑不得误入下钻", env.harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
            assertEquals("关闭开关后帖子详情右滑不得返回", "1001", env.harness.hostViewModel.state.value.selectedThread?.tid)

            // 5. 但系统预测性返回（BackEventCompat）仍照常跟手缩放并在提交后关闭帖子
            val density = composeRule.density
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.runOnUiThread {
                    dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                }
                composeRule.mainClock.advanceTimeByFrame()
                val t = inspectLayerTransformForText("回复", density)
                assertNotNull("开关关闭时系统预测性返回仍应跟手", t)
                assertEquals("开关关闭时系统预测性返回 0.5 仍应缩至 0.95", 0.95f, t!!.scaleX, 0.01f)
                assertTrue(
                    "开关关闭时系统预测性返回仍应显示底层页面",
                    composeRule.onAllNodesWithText("测试帖子标题 1002", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
                )

                composeRule.runOnUiThread { dispatcher.onBackPressed() }
                repeat(45) { composeRule.mainClock.advanceTimeByFrame() }
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
            composeRule.waitForIdle()
            assertNull("开关关闭后系统预测性返回仍正常退场", env.harness.hostViewModel.state.value.selectedThread)
        }
    }

    // =========================================================================
    // 辅助手势与 LayoutInfo 反射检查
    // =========================================================================

    private fun swipeMidScreenRightSlow(
        fraction: Float,
        durationMs: Long,
        startXFraction: Float = 0.25f,
        yFraction: Float = 0.5f,
    ) {
        val bounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        swipeWithinBoundsRightSlow(bounds, fraction, durationMs, startXFraction, yFraction)
    }

    private fun swipeWithinBoundsRightSlow(
        bounds: androidx.compose.ui.geometry.Rect,
        fraction: Float,
        durationMs: Long = 450L,
        startXFraction: Float = 0.25f,
        yFraction: Float = 0.5f,
    ) {
        val start = Offset(bounds.left + bounds.width * startXFraction, bounds.top + bounds.height * yFraction)
        val totalDx = bounds.width * fraction
        val steps = 12
        val stepDelay = (durationMs / steps).coerceAtLeast(16L)
        composeRule.onRoot().performTouchInput {
            down(start)
            repeat(steps) {
                moveBy(Offset(totalDx / steps, 0f))
                advanceEventTime(stepDelay)
            }
            up()
        }
    }

    private fun swipeMidScreenRightFling(
        fraction: Float,
        durationMs: Long,
        startXFraction: Float = 0.30f,
        yFraction: Float = 0.5f,
    ) {
        val bounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val start = Offset(bounds.width * startXFraction, bounds.height * yFraction)
        val totalDx = bounds.width * fraction
        val steps = 4
        val stepDelay = (durationMs / steps).coerceAtLeast(5L)
        composeRule.onRoot().performTouchInput {
            down(start)
            repeat(steps) {
                moveBy(Offset(totalDx / steps, 0f))
                advanceEventTime(stepDelay)
            }
            up()
        }
    }

    private fun swipeHorizontally(startFrac: Float, endFrac: Float, durationMs: Long = 240L) {
        val bounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val startX = bounds.width * startFrac
        val endX = bounds.width * endFrac
        val y = bounds.height * 0.5f
        val steps = 10
        val stepDx = (endX - startX) / steps
        composeRule.onRoot().performTouchInput {
            down(Offset(startX, y))
            repeat(steps) {
                moveBy(Offset(stepDx, 0f))
                advanceEventTime(durationMs / steps)
            }
            up()
        }
    }

    private fun inspectLayerTransformForText(text: String, density: Density): LayerTransformSnapshot? {
        val node = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().lastOrNull()
            ?: return null
        return inspectLayerTransformForNode(node, density)
    }

    private fun findTopContainerSurfaceBounds(anchorText: String): androidx.compose.ui.geometry.Rect {
        val node = composeRule.onAllNodesWithText(anchorText, useUnmergedTree = true).fetchSemanticsNodes().last()
        return findContainerSurfaceBoundsForNode(node)
    }

    private fun readDetailScrollPosition(anchorFloorText: String): Float {
        val listNode = composeRule.onAllNodes(
            SemanticsMatcher("verticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config } and
                hasScrollToNodeAction(),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().last()
        return listNode.config[SemanticsProperties.VerticalScrollAxisRange].value()
    }

    // =========================================================================
    // 离线测试替身
    // =========================================================================

    private class ProbeThreadDetailRepository(
        private val galleryImages: List<String>,
    ) : ThreadDetailRepository {
        override suspend fun loadPage(
            tid: String,
            page: Int,
            filter: ThreadDetailFilter,
            recordHistory: Boolean,
            forumName: String?,
            priority: AccessPriority,
        ): ThreadDetailLoadResult {
            val safePage = page.coerceIn(1, 3)
            val floors = (1..25).map { idx ->
                val floorNum = (safePage - 1) * 25 + idx
                val uid = if (floorNum == 1) "1001" else "200$idx"
                val author = if (floorNum == 1) "linus_hi" else "geek_reader_$idx"
                val blocks = if (floorNum == 1) {
                    listOf(
                        ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $floorNum 楼正文。"))),
                    ) + galleryImages.map { url ->
                        ContentBlock.Image(fullUrl = url, thumbUrl = url, fileSizeBytes = 1024L)
                    }
                } else {
                    listOf(ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $floorNum 楼正文。"))))
                }
                PostFloor(
                    postId = "${tid}_$floorNum",
                    floor = floorNum,
                    page = safePage,
                    uid = uid,
                    author = author,
                    avatarUrl = null,
                    timePost = "2026-11-25 10:${idx.toString().padStart(2, '0')}",
                    isWarned = false,
                    postStatus = null,
                    signature = null,
                    poll = null,
                    blocks = blocks,
                )
            }
            return ThreadDetailLoadResult.Success(
                page = ThreadDetailPage(tid, 2, "测试帖子标题 $tid", safePage, 3, floors, 75, offlinePageMeta(), true),
                filter = filter,
                forumName = forumName,
                threadAuthorId = "1001",
            )
        }

        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid, 3, ThreadDetailFilter.All, recordHistory, forumName, priority)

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

    private class ProbeFavoriteRepository : FavoriteRepository {
        override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(setOf("1001"))
        override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override fun isFavorite(tid: String): Boolean = tid in favoriteTids.value
        override fun isAttention(tid: String): Boolean = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult =
            FavoriteListResult.Success(
                kind = kind,
                page = page,
                listPage = FavoritesListPage(
                    maxPage = 1,
                    items = listOf(FavoriteThreadItem("1001", "收藏测试帖 1001", "2026-11-25", "Discovery")),
                    meta = offlinePageMeta(),
                ),
            )
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult =
            FavoriteSyncResult.Success(kind, favoriteTids.value, 1, 1, 1L)
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult =
            FavoriteMutationResult.Success(kind, tid, "ok")
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult =
            FavoriteMutationResult.Success(kind, tid, "ok")
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult =
            FavoriteMutationResult.Success(kind, tid, "ok")
    }

    private class ProbeUserRepository : UserRepository {
        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult =
            UserProfileResult.Success(
                UserProfile(
                    uid = uid,
                    username = "linus_hi",
                    isOnline = true,
                    avatarUrl = null,
                    formhash = "fh",
                    detail = "UID: $uid\n注册时间: 2020-01-01",
                    meta = offlinePageMeta(),
                ),
            )

        override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult =
            UserThreadsResult.Success(
                uid = uid,
                page = page,
                searchPage = SearchPage(
                    searchId = "u_$uid",
                    maxPage = 1,
                    items = listOf(SearchItem("1001", null, "TA 的测试帖 1001", null, "linus_hi", uid, null, "今天", "Discovery")),
                    meta = offlinePageMeta(),
                ),
            )
    }

    private class ProbeBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority): BlacklistSyncResult =
            BlacklistSyncResult.Success(BlacklistSnapshot("42", emptySet(), 1L), isEmptyConfirmed = true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult =
            BlacklistMutationResult.Success(username, emptySet())
    }

    private object NoOpScheduler : NotificationScheduler {
        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
        override suspend fun syncFromSettings() = Unit
        override fun schedule() = Unit
        override fun cancel() = Unit
    }

    private class NoOpUpdateController : UpdateController {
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

    companion object {
        internal data class LayerTransformSnapshot(
            val scaleX: Float,
            val scaleY: Float,
            val translationX: Float,
            val alpha: Float,
        )

        internal fun inspectLayerTransformForNode(
            node: androidx.compose.ui.semantics.SemanticsNode,
            density: Density,
        ): LayerTransformSnapshot? {
            var cur: LayoutInfo? = node.layoutInfo
            while (cur != null) {
                val mods = cur.getModifierInfo()
                for (modInfo in mods) {
                    val mod = modInfo.modifier
                    if (mod.javaClass.name.contains("GraphicsLayer", ignoreCase = true)) {
                        val scope = newGraphicsLayerScope(density)
                        @Suppress("UNCHECKED_CAST")
                        val block = (readFieldOrGetter(mod, "getLayerBlock", "layerBlock")
                            ?: readFieldOrGetter(mod, "getBlock", "block")) as? (GraphicsLayerScope.() -> Unit)
                        if (block != null) {
                            scope.block()
                            if (scope.scaleX != 1f || scope.scaleY != 1f || scope.translationX != 0f || scope.alpha != 1f) {
                                return LayerTransformSnapshot(scope.scaleX, scope.scaleY, scope.translationX, scope.alpha)
                            }
                        }
                    }
                }
                cur = cur.parentInfo
            }
            return null
        }

        internal fun findContainerSurfaceBoundsForNode(
            node: androidx.compose.ui.semantics.SemanticsNode,
        ): androidx.compose.ui.geometry.Rect {
            var cur: LayoutInfo? = node.layoutInfo
            while (cur?.parentInfo != null) {
                val parentMods = cur.parentInfo?.getModifierInfo().orEmpty()
                if (parentMods.any { it.modifier.javaClass.name.contains("OnGloballyPositioned") }) {
                    return cur.coordinates.boundsInRoot()
                }
                cur = cur.parentInfo
            }
            return node.boundsInRoot
        }

        private fun newGraphicsLayerScope(density: Density): GraphicsLayerScope {
            val cls = Class.forName("androidx.compose.ui.graphics.ReusableGraphicsLayerScope")
            val ctor = cls.getDeclaredConstructor().apply { isAccessible = true }
            val instance = ctor.newInstance()
            val densityField = cls.declaredFields.firstOrNull { it.name.contains("Density", ignoreCase = true) }
            if (densityField != null) {
                densityField.isAccessible = true
                densityField.set(instance, density)
            }
            return instance as GraphicsLayerScope
        }

        private fun readFieldOrGetter(target: Any, getterName: String, fieldName: String): Any? {
            val getter = target.javaClass.methods.firstOrNull { it.name == getterName && it.parameterCount == 0 }
            if (getter != null) {
                getter.isAccessible = true
                return getter.invoke(target)
            }
            var cls: Class<*>? = target.javaClass
            while (cls != null) {
                val field = cls.declaredFields.firstOrNull { it.name == fieldName }
                if (field != null) {
                    field.isAccessible = true
                    return field.get(target)
                }
                cls = cls.superclass
            }
            return null
        }

        private fun createReadyImageLoader(): ImageLoader = object : ImageLoader {
            override val defaults: ImageRequest.Defaults = ImageRequest.Defaults.DEFAULT
            override val components: ComponentRegistry = ComponentRegistry()
            override val memoryCache: MemoryCache? = null
            override val diskCache: DiskCache? = null
            override fun enqueue(request: ImageRequest): Disposable {
                val res = SuccessResult(ColorImage(0xFF4488CC.toInt(), width = 200, height = 150), request, DataSource.MEMORY)
                request.target?.onSuccess(res.image)
                return object : Disposable {
                    override val job: Deferred<ImageResult> = CompletableDeferred(res)
                    override val isDisposed: Boolean = true
                    override fun dispose() = Unit
                }
            }
            override suspend fun execute(request: ImageRequest): ImageResult =
                SuccessResult(ColorImage(0xFF4488CC.toInt(), width = 200, height = 150), request, DataSource.MEMORY)
            override fun newBuilder(): ImageLoader.Builder = error("unused")
            override fun shutdown() = Unit
        }
    }
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SinglePaneSwipeBackReducedMotionVerifyProbesTest {
    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun probe3a_reducedMotion_doesNotScrubPreviewAndSwitchesCleanlyOnBack() {
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness()
            var backDispatcher: OnBackPressedDispatcher? = null
            setContent {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                harness.RenderRoot()
            }
            waitForIdle()

            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            val dispatcher = requireNotNull(backDispatcher)

            mainClock.autoAdvance = false
            try {
                runOnUiThread {
                    dispatcher.dispatchOnBackStarted(BackEventCompat(8f, 400f, 0f, BackEventCompat.EDGE_LEFT))
                    dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 400f, 0.5f, BackEventCompat.EDGE_LEFT))
                }
                mainClock.advanceTimeByFrame()

                val rootWidth = onRoot().fetchSemanticsNode().boundsInRoot.width
                val replyNode = onAllNodesWithText("回复", useUnmergedTree = true).fetchSemanticsNodes().last()
                assertNull(
                    "减动效时不应对当前页做缩放或位移跟手",
                    SinglePaneSwipeBackVerifyProbesTest.inspectLayerTransformForNode(replyNode, density),
                )
                val containerBounds = SinglePaneSwipeBackVerifyProbesTest.findContainerSurfaceBoundsForNode(replyNode)
                assertEquals("减动效时容器左缘应保持 0", 0f, containerBounds.left, 0.5f)
                assertEquals("减动效时容器宽度应保持全屏", rootWidth, containerBounds.width, 0.5f)
                assertTrue(
                    "减动效时不跟手预览底层列表",
                    onAllNodesWithText("测试帖子标题 1002", useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
                )

                runOnUiThread { dispatcher.onBackPressed() }
                mainClock.advanceTimeByFrame()
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            assertNull("减动效松手应直接关闭帖子", harness.hostViewModel.state.value.selectedThread)
        }
    }
}
