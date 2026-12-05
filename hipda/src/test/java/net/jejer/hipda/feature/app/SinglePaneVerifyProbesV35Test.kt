package net.jejer.hipda.feature.app

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.WindowLayoutInfo
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.forum.ForumPane
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.messages.FakeSmsRepository
import net.jejer.hipda.feature.messages.MessagesPaneRendererImpl
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.threaddetail.ThreadDetailPane
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsMessageItem
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.parser.user.UserProfile
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassBlurActive
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.rememberShellBarState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * V-U35 独立探针套件：直接挂载真实 `NextAppRoot` + `HiAdaptiveShell` + `MultiPaneReadingContainer` +
 * 真实业务页面与 `GlassEnvironmentState.RefractionAndBlur`，在 `mainClock.autoAdvance = false` 下逐帧采样。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class SinglePaneVerifyProbesV35Test {

    private enum class BackMethod { SYSTEM_BACK, TOP_BAR_BACK, SWIPE_RIGHT }

    private data class LayerProbe(
        val translationX: Float,
        val isPlaced: Boolean,
        val layerBackdropCount: Int,
        val blurActiveValues: List<Boolean>,
        val modifierClassNames: List<String>,
        val semanticTexts: List<String>,
    ) {
        fun containsText(expected: String): Boolean = semanticTexts.any { it.contains(expected) }
    }

    private data class FrameProbe(
        val frameIndex: Int,
        val containerWidthPx: Float,
        val layers: List<LayerProbe>,
        val globalLayerBackdropCount: Int,
        val globalNestedBackdropCount: Int,
        val pillBlurActiveValues: List<Boolean>,
    )

    private data class ExitTransitionSummary(
        val lastTransitioningFrame: FrameProbe?,
        val firstIdleFrame: FrameProbe?,
        val secondIdleFrame: FrameProbe?,
    )

    private class RealChainHarness(
        initialSettings: AppSettings = AppSettings(),
        initialWindowSize: DpSize = DpSize(411.dp, 891.dp),
    ) {
        private val context = ApplicationProvider.getApplicationContext<Application>()
        private val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java).allowMainThreadQueries().build()
        val base = MultiPaneTestHarness(initialSettings = initialSettings, richSampleContent = false)
        val hostViewModel get() = base.hostViewModel
        val forumViewModel get() = base.forumViewModel
        var windowSize by mutableStateOf(initialWindowSize)
        var backDispatcher: OnBackPressedDispatcher? = null

        init {
            runBlocking {
                db.browseHistoryDao().upsert(
                    BrowseHistoryEntity(
                        tid = "1009",
                        title = "历史测试帖子 888",
                        fid = "2",
                        forumName = "Discovery",
                        author = "hist_author",
                        lastVisitedAt = 10_000L,
                    ),
                )
            }
        }

        private val smsRepo = FakeSmsRepository(
            initialConversations = listOf(
                SmsConversationItem("2001", "peer_alice", null, "2026-12-01 10:01", "短消息摘要内容 1", isNew = true),
                SmsConversationItem("2002", "peer_bob", null, "2026-12-01 09:50", "短消息摘要内容 2", isNew = false),
            ),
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
            initialSmsUnread = 1,
        )
        private val userRepo = object : UserRepository {
            override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult =
                UserProfileResult.Success(
                    UserProfile(
                        uid = uid,
                        username = "profile_user_$uid",
                        isOnline = true,
                        avatarUrl = null,
                        formhash = "fh_profile",
                        detail = "UID：$uid\n注册时间：2020-01-01\n发帖数：128",
                        meta = offlinePageMeta(),
                    ),
                )

            override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult =
                UserThreadsResult.Success(
                    uid = uid,
                    page = page,
                    searchPage = SearchPage(
                        searchId = "u_sid_$uid",
                        maxPage = 1,
                        items = listOf(
                            SearchItem("7001", null, "TA的测试主题 7001", null, "profile_user_$uid", uid, null, "今天", "Discovery"),
                        ),
                        meta = offlinePageMeta(),
                    ),
                )
        }
        private val messagesRenderer = MessagesPaneRendererImpl(smsRepo, notifyRepo, base.authRepo, base.gateway)
        private val searchMineRenderer = SearchMinePaneRendererImpl(
            searchRepository = base.searchRepo,
            favoriteRepository = ProbeFavoriteRepository,
            browseHistoryDao = db.browseHistoryDao(),
            authRepository = base.authRepo,
            settingsRepository = base.settingsRepo,
            siteAccessGateway = base.gateway,
        )
        private val settingsProfileRenderer = SettingsProfilePaneRendererImpl(
            appContext = context,
            settingsRepository = base.settingsRepo,
            notificationScheduler = ProbeNotificationScheduler,
            imageLoader = OfflineTestImageLoader,
            authRepository = base.authRepo,
            blacklistRepository = ProbeBlacklistRepository,
            userRepository = userRepo,
            updateController = ProbeUpdateController,
        )

        @Composable
        fun RenderRoot() {
            MultiPaneResizableWindowHost(windowSize) {
                Box(modifier = Modifier.size(windowSize)) {
                    ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides base.parentOwner) {
                            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                            NextAppRoot(
                                settingsFlow = base.settingsRepo.settings,
                                currentAccountFlow = base.authRepo.currentAccount,
                                smsUnreadCountFlow = base.smsUnread.asStateFlow(),
                                notifyUnreadCountFlow = base.notifyUnread.asStateFlow(),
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
            }
        }

        fun close() {
            base.parentOwner.viewModelStore.clear()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            db.close()
        }
    }

    // ---- Item 1: 5 routes x 3 back methods ----

    @Test
    fun probe1a_threadToForum_allThreeBackMethods_monotonicAndNoFlash() = runWithRealChain { harness ->
        for (method in BackMethod.entries) {
            navigateForumToThread(harness, tid = "1001")
            val summary = performBackAndSample(
                harness = harness,
                method = method,
                expectedLandingDepth = 0,
                exitingPagePredicate = { it.containsText("楼层作者1") },
                landingPagePredicate = { it.containsText("测试帖子标题 1002") },
                label = "ThreadToForum/$method",
            )
            assertExitClean(summary, "ThreadToForum/$method")
            assertEquals("ThreadToForum/$method 应清空 selectedThread", null, harness.hostViewModel.state.value.selectedThread)
        }
    }

    @Test
    fun probe1b_profileToThread_allThreeBackMethods_monotonicAndNoFlash() = runWithRealChain { harness ->
        for (method in BackMethod.entries) {
            navigateForumToThread(harness, tid = "1001")
            navigateThreadToProfile(harness, authorName = "楼层作者1")
            val summary = performBackAndSample(
                harness = harness,
                method = method,
                expectedLandingDepth = 1,
                exitingPagePredicate = { it.containsText("TA 的帖子") },
                landingPagePredicate = { it.containsText("楼层作者1") },
                label = "ProfileToThread/$method",
            )
            assertExitClean(summary, "ProfileToThread/$method")
            assertTrue("ProfileToThread/$method 应清空 detailDrilldownStack", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
            assertEquals("ProfileToThread/$method 应保留帖子 1001", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
            // 复位回到论坛列表以便下一种方式重入
            onNodeWithContentDescription("返回").performClick()
            settleIdle()
        }
    }

    @Test
    fun probe1c_smsToMessages_allThreeBackMethods_monotonicAndNoFlash() = runWithRealChain { harness ->
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
        settleIdle()
        onNodeWithText("peer_alice").assertIsDisplayed()

        for (method in BackMethod.entries) {
            onNodeWithText("peer_alice").performClick()
            settleIdle()
            onNodeWithText("你好，测试消息").assertIsDisplayed()

            val summary = performBackAndSample(
                harness = harness,
                method = method,
                expectedLandingDepth = 0,
                exitingPagePredicate = { it.containsText("你好，测试消息") },
                landingPagePredicate = { it.containsText("peer_alice") },
                label = "SmsToMessages/$method",
            )
            assertExitClean(summary, "SmsToMessages/$method")
            assertEquals("SmsToMessages/$method 应清空 selectedSmsConversation", null, harness.hostViewModel.state.value.selectedSmsConversation)
            assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)
        }
    }

    @Test
    fun probe1d_settingsSubToSettings_allThreeBackMethods_monotonicAndNoFlash() = runWithRealChain { harness ->
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
        settleIdle()
        onNodeWithText("设置").performClick()
        settleIdle()
        onNodeWithText("外观与阅读").assertIsDisplayed()

        for (method in BackMethod.entries) {
            onNodeWithText("外观与阅读").performClick()
            settleIdle()
            onNodeWithText("纯黑深色背景").assertIsDisplayed()

            val summary = performBackAndSample(
                harness = harness,
                method = method,
                expectedLandingDepth = 1,
                exitingPagePredicate = { it.containsText("纯黑深色背景") },
                landingPagePredicate = { it.containsText("网络与缓存") },
                label = "SettingsSubToSettings/$method",
            )
            assertExitClean(summary, "SettingsSubToSettings/$method")
            assertFalse("SettingsSubToSettings/$method 应关闭 isSettingsDetailOpen", harness.hostViewModel.state.value.isSettingsDetailOpen)
        }
    }

    @Test
    fun probe1e_mineSubToMine_allThreeBackMethods_monotonicAndNoFlash() = runWithRealChain { harness ->
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
        settleIdle()
        onNodeWithText("浏览历史").assertIsDisplayed()

        for (method in BackMethod.entries) {
            onNodeWithText("浏览历史").performClick()
            settleIdle()
            waitUntil(timeoutMillis = 3_000) {
                onAllNodesWithText("历史测试帖子 888").fetchSemanticsNodes().isNotEmpty()
            }
            onNodeWithText("历史测试帖子 888").assertIsDisplayed()

            val summary = performBackAndSample(
                harness = harness,
                method = method,
                expectedLandingDepth = 0,
                exitingPagePredicate = { it.containsText("历史测试帖子 888") },
                landingPagePredicate = { it.containsText("收藏与关注") },
                label = "MineSubToMine/$method",
            )
            assertExitClean(summary, "MineSubToMine/$method")
            assertEquals("MineSubToMine/$method 应清空 activeMineSubPage", null, harness.hostViewModel.state.value.activeMineSubPage)
        }
    }

    @Test
    fun fullWidthDragRelease_exactlyOne_doesNotBringOldPageBackOnScreen() = runWithRealChain { harness ->
        assertGestureReleaseClean(harness, travelFraction = 1.0f, moveIntervalMillis = 45, releaseDelayMillis = 140, label = "满幅1.0")
    }

    @Test
    fun fullWidthDragRelease_overshoot_doesNotBringOldPageBackOnScreen() = runWithRealChain { harness ->
        assertGestureReleaseClean(harness, travelFraction = 1.05f, moveIntervalMillis = 45, releaseDelayMillis = 140, label = "满幅1.05越界")
    }

    @Test
    fun fastFlingBelowHalfWidth_doesNotBringOldPageBackOnScreen() = runWithRealChain { harness ->
        assertGestureReleaseClean(harness, travelFraction = 0.45f, moveIntervalMillis = 6, releaseDelayMillis = 4, label = "快甩0.45")
    }

    private fun ComposeUiTest.assertGestureReleaseClean(
        harness: RealChainHarness,
        travelFraction: Float,
        moveIntervalMillis: Long,
        releaseDelayMillis: Long,
        label: String,
    ) {
        navigateForumToThread(harness, tid = "1001")
        val touchSurface = onNodeWithTag(HiShellTestTags.ContentContainer)
        val beforeDrag = captureFrameProbe(-2)
        val width = beforeDrag.containerWidthPx
        val start = Offset(width * 0.15f, touchSurface.fetchSemanticsNode().size.height * 0.5f)
        val fullDrag = travelFraction >= 1f
        val movesBeforePreview = if (fullDrag) 8 else 4
        mainClock.autoAdvance = false
        touchSurface.performTouchInput { down(start) }
        for (step in 1..movesBeforePreview) {
            touchSurface.performTouchInput {
                moveTo(start + Offset(width * travelFraction * step / 8f, 0f), delayMillis = moveIntervalMillis)
            }
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        val scrubbed = captureFrameProbe(-1)
        assertEquals("松手前必须处于跟手双层", 2, scrubbed.layers.size)
        val offsetAtRelease = scrubbed.layers[1].translationX
        if (fullDrag) {
            assertEquals("$label 慢拖松手前必须实际到达 1.0", width, offsetAtRelease, 0.5f)
        } else {
            assertTrue("快甩松手前必须低于距离阈值，实际 $offsetAtRelease/$width", offsetAtRelease in 1f..<width * 0.5f)
        }

        touchSurface.performTouchInput {
            // 将最后一段加速与松手注入同一批事件，采样时钟不会拉长末段输入间隔。
            for (step in (movesBeforePreview + 1)..8) {
                moveTo(start + Offset(width * travelFraction * step / 8f, 0f), delayMillis = moveIntervalMillis)
            }
            advanceEventTime(releaseDelayMillis)
            up()
        }
        Snapshot.sendApplyNotifications()
        val frames = mutableListOf(captureFrameProbe(0))
        assertEquals("松手必须提交返回（输入总距离为屏宽 $travelFraction）", 0, computeStateDepth(harness.hostViewModel.state.value))
        repeat(40) { index ->
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            frames += captureFrameProbe(index + 1)
        }

        var previousOldX = if (fullDrag) offsetAtRelease else width * travelFraction
        var oldPageLeftScreen = offsetAtRelease >= width - 0.5f
        var landingSettled = false
        for (frame in frames) {
            val oldPage = frame.layers.firstOrNull { it.containsText("楼层作者1") }
            val landingPage = frame.layers.firstOrNull { it.containsText("测试帖子标题 1002") }
            val trace = "帧 ${frame.frameIndex}，旧页 x=${oldPage?.translationX}，前帧 x=$previousOldX，屏宽=$width"
            assertNotNull("$trace 松手后始终保留论坛落地页", landingPage)
            if (oldPage != null) {
                assertFalse("$trace 落地后旧页重挂", landingSettled)
                assertTrue("$trace 旧页退场位移回退", oldPage.translationX >= previousOldX - 0.5f)
                if (oldPageLeftScreen) assertTrue("$trace 旧页回到屏内", oldPage.translationX >= width - 0.5f)
                previousOldX = oldPage.translationX
                oldPageLeftScreen = oldPageLeftScreen || previousOldX >= width - 0.5f
            } else {
                assertEquals("$trace 结束应只剩落地页", 1, frame.layers.size)
                assertEquals("$trace 落地页位移", 0f, checkNotNull(landingPage).translationX, 0.5f)
                landingSettled = true
            }
        }
        assertTrue("最后两帧必须保持落地页", frames.takeLast(2).all { it.layers.size == 1 && it.layers.single().containsText("测试帖子标题 1002") })
        assertEquals("退场恰好出栈一层", 0, computeStateDepth(harness.hostViewModel.state.value))
        println("$label 手势退场：屏宽=$width，松手位移=${width * travelFraction.coerceAtMost(1f)}，首个落位帧=${frames.indexOfFirst { it.layers.size == 1 }}")
    }

    @Test
    fun probe1f_a2DelayedAppState_systemBack_noOldFullScreenFrameAndMonotonic() = withAnimatorDurationScale(1f) {
        val harness = RealChainHarness()
        try {
            var backDispatcher: OnBackPressedDispatcher? = null
            var delayedAppState by mutableStateOf(harness.hostViewModel.state.value)
            var holdLagFrames = 0

            setContent {
                MultiPaneResizableWindowHost(DpSize(411.dp, 891.dp)) {
                    ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides harness.base.parentOwner) {
                            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                            val liveState by harness.hostViewModel.state.collectAsStateWithLifecycle()
                            LaunchedEffect(liveState) {
                                if (holdLagFrames > 0) {
                                    holdLagFrames -= 1
                                    androidx.compose.runtime.withFrameNanos { }
                                }
                                delayedAppState = liveState
                            }
                            val shellBarState = rememberShellBarState()
                            val slotHolder = rememberMultiPaneSlotHolder(harness.hostViewModel)
                            HiAdaptiveShell(
                                selected = delayedAppState.selectedDestination,
                                onSelect = { harness.hostViewModel.selectDestination(it) },
                                barState = shellBarState,
                                hideBottomNavigation = delayedAppState.isSinglePaneSecondary,
                                isSecondaryPage = delayedAppState.isSinglePaneSecondary,
                                managesGlassSource = { true },
                            ) { _, padding ->
                                MultiPaneReadingContainer(
                                    paneLayout = paneLayout,
                                    appState = delayedAppState,
                                    hostViewModel = harness.hostViewModel,
                                    contentPadding = padding,
                                    persistedPaneSplit = net.jejer.hipda.data.settings.PaneSplit.DEFAULT,
                                    persistedMiddleWidthDp = null,
                                    onPaneSplitChange = {},
                                    onMiddleWidthChange = {},
                                    forumSwitchStyle = net.jejer.hipda.data.settings.ForumSwitchStyle.TABS,
                                    onOpenSidebarDrawer = null,
                                    slotHolder = slotHolder,
                                    shellGlassState = shellGlassState,
                                    forumContent = { chromeSpec, p, listState ->
                                        ForumPane(
                                            source = delayedAppState.activeForumSource,
                                            chromeSpec = chromeSpec,
                                            selectedTid = delayedAppState.selectedThread?.tid,
                                            onSelectSource = harness.hostViewModel::selectForumSource,
                                            onOpenThread = harness.hostViewModel::openThread,
                                            onOpenLogin = {},
                                            listState = listState,
                                            contentPadding = p,
                                            shellContentScope = this,
                                            viewModel = harness.forumViewModel,
                                        )
                                    },
                                    detailContent = { args, chromeSpec, p, listState, onBack ->
                                        ThreadDetailPane(
                                            args = args,
                                            chromeSpec = chromeSpec,
                                            onBack = onBack,
                                            onOpenLogin = {},
                                            listState = listState,
                                            contentPadding = p,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
            waitForIdle()
            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            onNodeWithText("楼层作者1").assertIsDisplayed()

            // A. 系统返回 + appState 晚 1 帧落位：等待帧只能与「按下返回前那一帧」同画面，
            //    不得出现层数/位移跳变；落位后从 0 连续退场，结束后出栈恰好 1 层。
            mainClock.autoAdvance = false
            val preBack = captureFrameProbe(-1)
            assertEquals("按下返回前应为单层帖子", 1, preBack.layers.size)
            assertTrue("按下返回前应为帖子页", preBack.layers[0].containsText("楼层作者1"))
            assertEquals("按下返回前位移应为 0", 0f, preBack.layers[0].translationX, 0.5f)

            holdLagFrames = 1
            backDispatcher!!.onBackPressed()
            Snapshot.sendApplyNotifications()
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val systemBackFrames = mutableListOf(captureFrameProbe(0))
            for (i in 1..65) {
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
                systemBackFrames += captureFrameProbe(i)
                if (i > 12 && systemBackFrames.last().layers.size == 1 && systemBackFrames[systemBackFrames.lastIndex - 1].layers.size == 1) break
            }
            mainClock.autoAdvance = true
            assertDelayedLandingExitClean(
                frames = systemBackFrames,
                label = "A2/系统返回",
                releaseOffset = null,
            )
            assertEquals("A2/系统返回 出栈应恰好 1 层", 0, computeStateDepth(harness.hostViewModel.state.value))
            settleIdle()

            // B. 手势松手 + appState 晚 1 帧落位（真正的 A2 竞态）：松手那一刻的退场画面必须原地冻住，
            //    下一帧不得把退场页拉回 0 或从 0 重播。
            onNodeWithText("测试帖子标题 1001").performClick()
            settleIdle()
            onNodeWithText("楼层作者1").assertIsDisplayed()
            assertEquals("重新打开帖子后深度应为 1", 1, computeStateDepth(harness.hostViewModel.state.value))

            mainClock.autoAdvance = false
            val touchSurface = onNodeWithTag(HiShellTestTags.ContentContainer)
            val widthPx = touchSurface.fetchSemanticsNode().size.width.toFloat()
            val heightPx = touchSurface.fetchSemanticsNode().size.height.toFloat()
            val startX = widthPx * 0.2f
            val endX = widthPx * 0.75f
            val y = heightPx * 0.5f
            touchSurface.performTouchInput { down(Offset(startX, y)) }
            for (step in 1..8) {
                touchSurface.performTouchInput {
                    advanceEventTime(16L)
                    moveTo(Offset(startX + (endX - startX) * step / 8f, y))
                }
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
            }
            val scrubEnd = captureFrameProbe(-1)
            assertEquals("松手前应为双层跟手预览", 2, scrubEnd.layers.size)
            val releaseOffset = scrubEnd.layers[1].translationX
            assertTrue("松手前退场页应在途中: x=$releaseOffset", releaseOffset in 1f..<widthPx)

            holdLagFrames = 1
            touchSurface.performTouchInput { advanceEventTime(16L); up() }
            Snapshot.sendApplyNotifications()
            val gestureFrames = mutableListOf(captureFrameProbe(0))
            for (i in 1..65) {
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
                gestureFrames += captureFrameProbe(i)
                if (i > 12 && gestureFrames.last().layers.size == 1 && gestureFrames[gestureFrames.lastIndex - 1].layers.size == 1) break
            }
            mainClock.autoAdvance = true
            assertDelayedLandingExitClean(
                frames = gestureFrames,
                label = "A2/手势松手",
                releaseOffset = releaseOffset,
            )
            assertEquals("A2/手势松手 出栈应恰好 1 层", 0, computeStateDepth(harness.hostViewModel.state.value))
            settleIdle()
        } finally {
            harness.close()
        }
    }

    /**
     * appState 晚一帧落位时的退场帧检查：
     * - 退场页位移单调不减、落地页位移单调趋近 0；
     * - 过渡一旦出现双层帧，之后任何一帧都不得再出现「整屏旧页」；
     * - 过渡前的等待帧只能是旧页原样冻结（位移 0；手势路径则必须停在松手位移）；
     * - 必须落到单层落地页且位移 0。
     */
    private fun assertDelayedLandingExitClean(
        frames: List<FrameProbe>,
        label: String,
        releaseOffset: Float?,
    ) {
        val exitPredicate: (LayerProbe) -> Boolean = { it.containsText("楼层作者1") }
        val landingPredicate: (LayerProbe) -> Boolean = { it.containsText("测试帖子标题 1002") }
        var prevExitX = Float.NEGATIVE_INFINITY
        var prevLandX = Float.NEGATIVE_INFINITY
        var transitionStarted = false
        var waitingFrames = 0
        var landed = false
        for (f in frames) {
            when (f.layers.size) {
                2 -> {
                    transitionStarted = true
                    val land = f.layers[0]
                    val exit = f.layers[1]
                    assertTrue("$label 帧 ${f.frameIndex} 顶层应为退场帖页；texts=${exit.semanticTexts.take(8)}", exitPredicate(exit))
                    assertTrue("$label 帧 ${f.frameIndex} 底层应为落地论坛页；texts=${land.semanticTexts.take(8)}", landingPredicate(land))
                    if (prevExitX > Float.NEGATIVE_INFINITY) {
                        assertTrue("$label 帧 ${f.frameIndex} 退场页位移回跳：prev=$prevExitX cur=${exit.translationX}", exit.translationX >= prevExitX - 0.5f)
                    }
                    if (prevLandX > Float.NEGATIVE_INFINITY) {
                        assertTrue("$label 帧 ${f.frameIndex} 落地页位移回跳：prev=$prevLandX cur=${land.translationX}", land.translationX >= prevLandX - 0.5f)
                    }
                    prevExitX = exit.translationX
                    prevLandX = land.translationX
                }
                1 -> {
                    val solo = f.layers[0]
                    if (exitPredicate(solo) && !landingPredicate(solo)) {
                        waitingFrames += 1
                        assertFalse("$label 帧 ${f.frameIndex} 过渡开始后又出现整屏旧页（闪回）", transitionStarted)
                        if (releaseOffset == null) {
                            assertEquals("$label 帧 ${f.frameIndex} 系统返回等待帧必须与按下前同画面（位移 0）", 0f, solo.translationX, 0.5f)
                        } else {
                            assertTrue(
                                "$label 帧 ${f.frameIndex} 手势等待帧必须冻结在松手位移 $releaseOffset，实际 ${solo.translationX}",
                                abs(solo.translationX - releaseOffset) <= 0.5f,
                            )
                        }
                    } else {
                        assertTrue("$label 帧 ${f.frameIndex} 单层应为落地论坛页；texts=${solo.semanticTexts.take(8)}", landingPredicate(solo))
                        assertEquals("$label 帧 ${f.frameIndex} 落地单层位移必须为 0", 0f, solo.translationX, 0.5f)
                        landed = true
                    }
                }
                else -> fail("$label 帧 ${f.frameIndex} 异常层数 ${f.layers.size}")
            }
        }
        assertTrue("$label 必须出现双层退场帧", transitionStarted)
        assertTrue("$label 必须落回单层落地页", landed)
        println("$label：等待帧=$waitingFrames，总帧=${frames.size}，松手位移=${releaseOffset ?: 0f}")
    }

    // ---- Item 2: Entering transitions ----

    @Test
    fun probe2_enteringTransitions_forumToThread_and_threadToProfile_monotonicAndNoJumpBack() = runWithRealChain { harness ->
        // 1) 列表 -> 帖子
        onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
        mainClock.autoAdvance = false
        val enterThreadFrames = mutableListOf<FrameProbe>()
        onNodeWithText("测试帖子标题 1001").performClick()
        Snapshot.sendApplyNotifications()
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()
        enterThreadFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            enterThreadFrames += captureFrameProbe(i)
            if (i > 12 && enterThreadFrames.last().layers.size == 1 && enterThreadFrames[enterThreadFrames.lastIndex - 1].layers.size == 1) {
                break
            }
        }
        mainClock.autoAdvance = true
        assertEnterClean(
            frames = enterThreadFrames,
            enteringPredicate = { it.containsText("测试帖子标题 1001") },
            underlayPredicate = { it.containsText("测试帖子标题 1002") },
            label = "Enter(Forum->Thread)",
        )
        settleIdle()

        // 2) 帖子 -> 资料页
        onNodeWithText("楼层作者1").assertIsDisplayed()
        mainClock.autoAdvance = false
        val enterProfileFrames = mutableListOf<FrameProbe>()
        onNodeWithText("楼层作者1").performClick()
        Snapshot.sendApplyNotifications()
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()
        enterProfileFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            enterProfileFrames += captureFrameProbe(i)
            if (i > 12 && enterProfileFrames.last().layers.size == 1 && enterProfileFrames[enterProfileFrames.lastIndex - 1].layers.size == 1) {
                break
            }
        }
        mainClock.autoAdvance = true
        assertEnterClean(
            frames = enterProfileFrames,
            enteringPredicate = { it.containsText("TA 的帖子") },
            underlayPredicate = { it.containsText("楼层作者1") },
            label = "Enter(Thread->Profile)",
        )
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)
    }

    // ---- Item 3: Glass stability across end frame ----

    @Test
    fun probe3_endFrameGlassStability_blurActiveAndLayerBackdropUnchangedAndBudgetAtMost3() = runWithRealChain { harness ->
        // A. 帖子 -> 论坛（论坛先上滑滚出首项以触发列表已滚态，打开可视区中部的帖子 1006 再返回，验证透明顶栏与底部胶囊稳定）
        scrollUntilVisible(targetText = "测试帖子标题 1006", offscreenText = "测试帖子标题 1001")
        navigateForumToThread(harness, tid = "1006")
        val forumBack = performBackAndSample(
            harness = harness,
            method = BackMethod.SYSTEM_BACK,
            expectedLandingDepth = 0,
            exitingPagePredicate = { it.containsText("楼层作者1") },
            landingPagePredicate = { it.containsText("今日新帖") || it.containsText("Discovery") },
            label = "Glass(Thread->Forum)",
        )
        assertExitClean(forumBack, "Glass(Thread->Forum)")
        assertStayingGlassUnchangedAcrossEndFrame(forumBack, expectStayingBlurValues = listOf(true), expectStayingBackdropCount = 1, expectPillBlurValues = listOf(true), label = "Glass(Thread->Forum)")

        // B. 资料页 -> 帖子（留屏页面是帖子：ThreadDetailTopBar + ThreadBottomToolbar = [true, true], LayerBackdrop = 1）
        navigateForumToThread(harness, tid = "1006")
        navigateThreadToProfile(harness, authorName = "楼层作者1")
        val threadBack = performBackAndSample(
            harness = harness,
            method = BackMethod.TOP_BAR_BACK,
            expectedLandingDepth = 1,
            exitingPagePredicate = { it.containsText("TA 的帖子") },
            landingPagePredicate = { it.containsText("楼层作者1") },
            label = "Glass(Profile->Thread)",
        )
        assertExitClean(threadBack, "Glass(Profile->Thread)")
        assertStayingGlassUnchangedAcrossEndFrame(threadBack, expectStayingBlurValues = listOf(true, true), expectStayingBackdropCount = 1, expectPillBlurValues = emptyList(), label = "Glass(Profile->Thread)")
        onNodeWithContentDescription("返回").performClick()
        settleIdle()

        // C. 短消息对话 -> 消息根页（留屏页面为消息根页 + 底部胶囊：LayerBackdrop = 1, Pill HiGlassBlurActive = [true]）
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
        settleIdle()
        onNodeWithText("peer_alice").performClick()
        settleIdle()
        val smsBack = performBackAndSample(
            harness = harness,
            method = BackMethod.SWIPE_RIGHT,
            expectedLandingDepth = 0,
            exitingPagePredicate = { it.containsText("你好，测试消息") },
            landingPagePredicate = { it.containsText("peer_alice") },
            label = "Glass(Sms->Messages)",
        )
        assertExitClean(smsBack, "Glass(Sms->Messages)")
        assertStayingGlassUnchangedAcrossEndFrame(smsBack, expectStayingBlurValues = emptyList(), expectStayingBackdropCount = 1, expectPillBlurValues = listOf(true), label = "Glass(Sms->Messages)")

        // D. 打开帖子（进入结束帧前后一帧：留屏进入页是帖子，[true, true], LayerBackdrop = 1）
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        settleIdle()
        mainClock.autoAdvance = false
        val enterFrames = mutableListOf<FrameProbe>()
        onNodeWithText("测试帖子标题 1006").performClick()
        Snapshot.sendApplyNotifications()
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()
        enterFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            enterFrames += captureFrameProbe(i)
            if (i > 12 && enterFrames.last().layers.size == 1 && enterFrames[enterFrames.lastIndex - 1].layers.size == 1) break
        }
        mainClock.autoAdvance = true
        val lastTwoIdx = enterFrames.indexOfLast { it.layers.size == 2 }
        assertTrue("Entering 应观察到双层帧", lastTwoIdx >= 0)
        val lastTwo = enterFrames[lastTwoIdx]
        val firstIdle = enterFrames.getOrNull(lastTwoIdx + 1) ?: error("缺少 Entering 后 Idle 帧")
        val enteringLayerLast = lastTwo.layers[1]
        val stayingLayerIdle = firstIdle.layers[0]
        assertEquals("Entering 结束前后帖子 HiGlassBlurActive 不变", listOf(true, true), enteringLayerLast.blurActiveValues)
        assertEquals("Entering 后首帧帖子 HiGlassBlurActive 不变", enteringLayerLast.blurActiveValues, stayingLayerIdle.blurActiveValues)
        assertEquals("Entering 结束前后 LayerBackdrop 挂载不变", 1, enteringLayerLast.layerBackdropCount)
        assertEquals("Entering 后首帧 LayerBackdrop 挂载不变", enteringLayerLast.layerBackdropCount, stayingLayerIdle.layerBackdropCount)
        assertEquals("Entering 结束前后修饰符链结构不变", enteringLayerLast.modifierClassNames, stayingLayerIdle.modifierClassNames)
        settleIdle()
        onNodeWithContentDescription("返回").performClick()
        settleIdle()

        // E. 我的子页 -> 我的（留屏页面为我的根页 + 底部胶囊：LayerBackdrop = 1, Pill HiGlassBlurActive = [true]）
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
        settleIdle()
        onNodeWithText("浏览历史").performClick()
        settleIdle()
        waitUntil(timeoutMillis = 3_000) {
            onAllNodesWithText("历史测试帖子 888").fetchSemanticsNodes().isNotEmpty()
        }
        val mineBack = performBackAndSample(
            harness = harness,
            method = BackMethod.SYSTEM_BACK,
            expectedLandingDepth = 0,
            exitingPagePredicate = { it.containsText("历史测试帖子 888") },
            landingPagePredicate = { it.containsText("收藏与关注") },
            label = "Glass(MineSub->Mine)",
        )
        assertExitClean(mineBack, "Glass(MineSub->Mine)")
        assertStayingGlassUnchangedAcrossEndFrame(mineBack, expectStayingBlurValues = emptyList(), expectStayingBackdropCount = 1, expectPillBlurValues = listOf(true), label = "Glass(MineSub->Mine)")

        // F. 设置子页 -> 设置（纯色顶栏无胶囊：HiGlassBlurActive = [], LayerBackdrop = 0）
        onNodeWithText("设置").performClick()
        settleIdle()
        onNodeWithText("外观与阅读").performClick()
        settleIdle()
        val settingsBack = performBackAndSample(
            harness = harness,
            method = BackMethod.TOP_BAR_BACK,
            expectedLandingDepth = 1,
            exitingPagePredicate = { it.containsText("纯黑深色背景") },
            landingPagePredicate = { it.containsText("网络与缓存") },
            label = "Glass(SettingsSub->Settings)",
        )
        assertExitClean(settingsBack, "Glass(SettingsSub->Settings)")
        assertStayingGlassUnchangedAcrossEndFrame(settingsBack, expectStayingBlurValues = emptyList(), expectStayingBackdropCount = 0, expectPillBlurValues = emptyList(), label = "Glass(SettingsSub->Settings)")
    }

    // ---- Item 4: Consecutive transitions ----

    @Test
    fun probe4_consecutiveTransitions_noResidualProgressLeakAcrossBackAndReenter() = runWithRealChain { harness ->
        // 连续两次过渡全过程保持 autoAdvance = false，不插入 waitForIdle 间隔：
        // 返回（progress 停在 1f）-> 首帧 Idle 立即打开帖子 1002 -> 首帧 Idle 立即再返回
        navigateForumToThread(harness, tid = "1001")
        mainClock.autoAdvance = false

        // 1) 右滑返回到论坛，直到进入首帧 Idle
        val rootNode = onNodeWithTag(HiShellTestTags.ContentContainer)
        val widthPx = rootNode.fetchSemanticsNode().size.width.toFloat()
        val heightPx = rootNode.fetchSemanticsNode().size.height.toFloat()
        rootNode.performTouchInput { down(Offset(widthPx * 0.22f, heightPx * 0.5f)) }
        for (s in 1..8) {
            rootNode.performTouchInput {
                advanceEventTime(16L)
                moveTo(Offset(widthPx * (0.22f + 0.56f * s / 8f), heightPx * 0.5f))
            }
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        rootNode.performTouchInput { advanceEventTime(16L); up() }
        Snapshot.sendApplyNotifications()
        var firstBackIdle: FrameProbe? = null
        for (i in 0..70) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val p = captureFrameProbe(i)
            if (p.layers.size == 1 && p.layers[0].containsText("测试帖子标题 1002")) {
                firstBackIdle = p
                break
            }
        }
        assertNotNull("第一次返回应落入论坛 Idle 首帧", firstBackIdle)

        // 2) 在返回结束的首帧 Idle 立即打开帖子 1002：首帧必须从 ~widthPx 入场，不得继承 Committing 结束态 1f 或旧进度
        val secondEnterFrames = mutableListOf<FrameProbe>()
        onNodeWithText("测试帖子标题 1002").performClick()
        Snapshot.sendApplyNotifications()
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()
        secondEnterFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val p = captureFrameProbe(i)
            secondEnterFrames += p
            if (i > 6 && p.layers.size == 1 && p.layers[0].containsText("楼层作者1")) {
                break
            }
        }
        val firstEnterTwo = secondEnterFrames.firstOrNull { it.layers.size == 2 }
        assertNotNull("二次打开帖子必须存在双层入场帧", firstEnterTwo)
        val firstEnterX = firstEnterTwo!!.layers[1].translationX
        assertTrue(
            "二次打开帖子首帧位移应接近全宽而非继承残留 progress：x=$firstEnterX width=${firstEnterTwo.containerWidthPx}",
            firstEnterX >= firstEnterTwo.containerWidthPx * 0.85f,
        )
        assertEnterClean(
            frames = secondEnterFrames,
            enteringPredicate = { it.containsText("测试帖子标题 1002") },
            underlayPredicate = { it.containsText("测试帖子标题 1001") },
            label = "Consecutive/SecondEnter",
        )

        // 3) 在进入结束的首帧 Idle 立即再触发系统返回：首帧必须从 ~0f 退场，不得继承上次 Committing 的 1f
        val secondBackFrames = mutableListOf<FrameProbe>()
        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()
        secondBackFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val p = captureFrameProbe(i)
            secondBackFrames += p
            if (i > 6 && p.layers.size == 1 && p.layers[0].containsText("测试帖子标题 1001")) {
                if (secondBackFrames.count { it.layers.size == 1 } >= 3) break
            }
        }
        mainClock.autoAdvance = true
        settleIdle()

        val firstBackTwo = secondBackFrames.firstOrNull { it.layers.size == 2 }
        assertNotNull("二次返回必须存在双层退场帧", firstBackTwo)
        val firstBackExitX = firstBackTwo!!.layers[1].translationX
        assertTrue(
            "二次返回首帧退场页位移必须接近 0 而非继承残留 progress：x=$firstBackExitX",
            firstBackExitX <= firstBackTwo.containerWidthPx * 0.25f,
        )
        var prevExitX = -1f
        for (f in secondBackFrames) {
            when (f.layers.size) {
                2 -> {
                    val curX = f.layers[1].translationX
                    assertTrue("二次返回退场位移回跳：prev=$prevExitX cur=$curX", curX >= prevExitX - 0.5f)
                    prevExitX = curX
                }
                1 -> {
                    assertTrue("二次返回单层帧必须为论坛而非旧帖子", f.layers[0].containsText("测试帖子标题 1001") && !f.layers[0].containsText("楼层作者1"))
                    assertEquals(0f, f.layers[0].translationX, 0.5f)
                }
            }
        }
        assertEquals(null, harness.hostViewModel.state.value.selectedThread)
    }

    // ---- Item 5: Interruptions, Cancellations, Rotation, Switch to ThreePane ----

    @Test
    fun probe5a_interrupt_backDuringExit_backDuringEnter_and_tripleBack() = runWithRealChain { harness ->
        // A. 退场中按返回：Forum -> Thread 1001 -> UserProfile；先返回 1 次退场中，再按第 2 次返回
        navigateForumToThread(harness, tid = "1001")
        navigateThreadToProfile(harness, authorName = "楼层作者1")
        mainClock.autoAdvance = false
        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()
        repeat(3) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        val midExit = captureFrameProbe(3)
        assertEquals("退场第 3 帧应为双层过渡", 2, midExit.layers.size)
        // 退场途中再按返回
        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()
        val afterSecondBackFrames = mutableListOf<FrameProbe>()
        afterSecondBackFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            afterSecondBackFrames += captureFrameProbe(i)
            if (i > 12 && afterSecondBackFrames.last().layers.size == 1 && afterSecondBackFrames[afterSecondBackFrames.lastIndex - 1].layers.size == 1) break
        }
        mainClock.autoAdvance = true
        settleIdle()
        val finalAfterDoubleExit = captureFrameProbe(0)
        assertEquals(1, finalAfterDoubleExit.layers.size)
        assertEquals(0f, finalAfterDoubleExit.layers[0].translationX, 0.5f)
        assertEquals(null, harness.hostViewModel.state.value.selectedThread)
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())

        // B. 进入中按返回：点击打开帖子 1001，入场 3 帧后立即按返回，检验反方向位移连续性（不跳回 0 或 w）
        mainClock.autoAdvance = false
        onNodeWithText("测试帖子标题 1001").performClick()
        Snapshot.sendApplyNotifications()
        val enterThenBackFrames = mutableListOf<FrameProbe>()
        enterThenBackFrames += captureFrameProbe(0)
        for (i in 1..3) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            enterThenBackFrames += captureFrameProbe(i)
        }
        val midEnter = enterThenBackFrames.last()
        assertEquals("进入第 3 帧应处于双层过渡", 2, midEnter.layers.size)
        val midEnterX = midEnter.layers[1].translationX
        assertTrue("进入第 3 帧新页应仍在途中: x=$midEnterX", midEnterX > 10f && midEnterX < midEnter.containerWidthPx - 10f)

        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()
        val reversedFrames = mutableListOf<FrameProbe>()
        reversedFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            reversedFrames += captureFrameProbe(i)
            if (i > 12 && reversedFrames.last().layers.size == 1 && reversedFrames[reversedFrames.lastIndex - 1].layers.size == 1) break
        }
        mainClock.autoAdvance = true
        val revTwo = reversedFrames.filter { it.layers.size == 2 }
        assertTrue("进入被打断反转应至少有 2 个双层退场帧", revTwo.size >= 2)
        val revStartX = revTwo.first().layers[1].translationX
        assertTrue(
            "进入被打断后必须从当前位移 $midEnterX 连续反转，不能跳回 0 或全宽，实际首退帧=$revStartX",
            abs(revStartX - midEnterX) <= midEnter.containerWidthPx * 0.25f,
        )
        var prevRevX = revStartX
        for (f in revTwo) {
            val curX = f.layers[1].translationX
            assertTrue("被打断反转退场位移必须单调不减：prev=$prevRevX cur=$curX", curX >= prevRevX - 0.5f)
            prevRevX = curX
        }
        val revSolo = reversedFrames.dropWhile { it.layers.size == 2 }.first()
        assertEquals(0f, revSolo.layers[0].translationX, 0.5f)
        assertEquals(null, harness.hostViewModel.state.value.selectedThread)

        // C. 连按 3 次返回（从 2 层栈 Messages -> SmsConversation -> UserProfile 连按 3 次回默认论坛，不崩且无残留）
        onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
        settleIdle()
        onNodeWithText("peer_alice").performClick()
        settleIdle()
        onNodeWithText("peer_alice").performClick()
        settleIdle()
        onNodeWithText("TA 的帖子").assertIsDisplayed()

        mainClock.autoAdvance = false
        harness.backDispatcher!!.onBackPressed()
        harness.backDispatcher!!.onBackPressed()
        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()
        for (i in 1..50) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        mainClock.autoAdvance = true
        settleIdle()
        val tripleEnd = captureFrameProbe(0)
        assertEquals(1, tripleEnd.layers.size)
        assertEquals(0f, tripleEnd.layers[0].translationX, 0.5f)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(null, harness.hostViewModel.state.value.selectedThread)
        assertEquals(null, harness.hostViewModel.state.value.selectedSmsConversation)
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
    }

    @Test
    fun probe5d_doubleBackBeforeSettle_noRetiredPageComesBackOnScreen() = runWithRealChain { harness ->
        // 帖子 1001 -> 资料页，共 2 层。第一次返回的退场未落位时再按一次返回：
        // 允许跨两级硬切（直接落到论坛或只落一层到帖子），但任何一帧都不得出现已退场的旧页回到屏内。
        navigateForumToThread(harness, tid = "1001")
        navigateThreadToProfile(harness, authorName = "楼层作者1")
        assertEquals(2, computeStateDepth(harness.hostViewModel.state.value))

        mainClock.autoAdvance = false
        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()
        repeat(3) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        val beforeSecond = captureFrameProbe(-1)
        assertEquals("第一次返回第 3 帧应为资料页退场双层", 2, beforeSecond.layers.size)
        val profileXAtSecondBack = beforeSecond.layers[1].translationX
        assertTrue(
            "第一次返回第 3 帧资料页应仍在途中: x=$profileXAtSecondBack",
            profileXAtSecondBack in 1f..<beforeSecond.containerWidthPx,
        )

        // 落位（Idle）之前连按第二次返回
        harness.backDispatcher!!.onBackPressed()
        Snapshot.sendApplyNotifications()

        val frames = mutableListOf(captureFrameProbe(0))
        for (i in 1..70) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val probe = captureFrameProbe(i)
            frames += probe
            if (i > 12 && probe.layers.size == 1 && frames[frames.lastIndex - 1].layers.size == 1) break
        }
        mainClock.autoAdvance = true
        settleIdle()

        val width = frames.first().containerWidthPx
        val pages = mapOf<String, (LayerProbe) -> Boolean>(
            "资料页" to { it.containsText("TA 的帖子") },
            "帖子页" to { it.containsText("楼层作者1") },
            "论坛页" to { it.containsText("测试帖子标题 1002") },
        )
        var previousPresent = emptySet<String>()
        val retired = mutableSetOf<String>()
        for (f in frames) {
            val present = pages.filterValues { predicate -> f.layers.any(predicate) }.keys
            // 上一帧还在、这一帧消失 → 视为已退场
            retired += previousPresent - present
            // 位移到达容器宽度 → 视为已完全退场
            for ((kind, predicate) in pages) {
                val layer = f.layers.firstOrNull(predicate)
                if (layer != null && layer.translationX >= width - 0.5f) retired += kind
            }
            for ((kind, predicate) in pages) {
                val layer = f.layers.firstOrNull(predicate) ?: continue
                if (kind in retired && layer.translationX < width - 0.5f) {
                    fail(
                        "帧 ${f.frameIndex} 已退场的$kind 回到屏内：x=${layer.translationX}，屏宽=$width，" +
                            "层数=${f.layers.size}，已退场=$retired",
                    )
                }
                if (f.layers.size == 1 && layer.translationX < 0.5f && previousPresent.contains(kind) && retired.contains(kind)) {
                    fail("帧 ${f.frameIndex} 已退场的$kind 又以整屏位移 0 出现")
                }
            }
            previousPresent = present
        }

        val last = frames.last()
        assertEquals("连按两次返回后必须落定为单层", 1, last.layers.size)
        assertEquals("落定单层位移必须为 0", 0f, last.layers[0].translationX, 0.5f)
        assertTrue("落定页面必须是论坛页或帖子页：${last.layers[0].semanticTexts.take(8)}", pages["论坛页"]!!(last.layers[0]) || pages["帖子页"]!!(last.layers[0]))
        assertTrue(
            "连按两次返回最多跨两级，实际深度=${computeStateDepth(harness.hostViewModel.state.value)}",
            computeStateDepth(harness.hostViewModel.state.value) <= 1,
        )
        assertTrue("资料页应已退出", retired.contains("资料页"))
        println("连按两次返回：最终深度=${computeStateDepth(harness.hostViewModel.state.value)}，帧数=${frames.size}，已退场=$retired")
    }

    @Test
    @Config(qualifiers = "w640dp-h891dp-xhdpi")
    fun probe5e_iconRailSinglePane_reselectCurrentForum_fromDepth2_animatesExitWithoutOldPageJumpBack() {
        // 640dp：常驻图标轨 + 单栏内容。论坛→帖子 1001→资料页（深度 2），点已选中的当前版块
        // （走 handleForumReselect）一次降两级：必须有退场中间帧，且任何一帧都不得把旧页拉回屏内。
        runWithRealChain(initialWindowSize = DpSize(640.dp, 891.dp)) { harness ->
            val selectedEntry = harness.hostViewModel.state.value.selectedSidebarEntry
            onNodeWithTag(HiShellTestTags.NavigationSidebar).assertExists()
            navigateForumToThread(harness, tid = "1001")
            navigateThreadToProfile(harness, authorName = "楼层作者1")
            assertEquals("重入前应处于资料页（深度 2）", 2, computeStateDepth(harness.hostViewModel.state.value))

            mainClock.autoAdvance = false
            onNodeWithTag(HiShellTestTags.sidebarEntry(selectedEntry)).performClick()
            Snapshot.sendApplyNotifications()
            val frames = mutableListOf<FrameProbe>()
            frames += captureFrameProbe(0)
            for (i in 1..70) {
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
                frames += captureFrameProbe(i)
                if (i > 12 && frames.last().layers.size == 1 && frames[frames.lastIndex - 1].layers.size == 1) break
            }
            mainClock.autoAdvance = true
            settleIdle()

            assertEquals("点已选中版块应一次降两级", 0, computeStateDepth(harness.hostViewModel.state.value))
            assertEquals("落地页应为论坛列表", ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            val twoLayer = frames.filter { it.layers.size == 2 }
            assertTrue("一次降两级必须有退场中间帧（双层），实际 ${twoLayer.size}", twoLayer.size >= 3)
            var prevExitX = Float.NEGATIVE_INFINITY
            var prevLandX = Float.NEGATIVE_INFINITY
            var transitionStarted = false
            var landed = false
            var exitTravel = 0f
            var waitingFrames = 0
            for (f in frames) {
                when (f.layers.size) {
                    2 -> {
                        transitionStarted = true
                        val land = f.layers[0]
                        val exit = f.layers[1]
                        assertTrue("帧 ${f.frameIndex} 退场层应为资料页；texts=${exit.semanticTexts.take(8)}", exit.containsText("TA 的帖子"))
                        assertTrue("帧 ${f.frameIndex} 落地层应为论坛列表；texts=${land.semanticTexts.take(8)}", land.containsText("测试帖子标题 1002"))
                        if (prevExitX > Float.NEGATIVE_INFINITY) {
                            assertTrue("帧 ${f.frameIndex} 退场页位移回跳：prev=$prevExitX cur=${exit.translationX}", exit.translationX >= prevExitX - 0.5f)
                            exitTravel += (exit.translationX - prevExitX).coerceAtLeast(0f)
                        }
                        if (prevLandX > Float.NEGATIVE_INFINITY) {
                            assertTrue("帧 ${f.frameIndex} 落地页位移回跳：prev=$prevLandX cur=${land.translationX}", land.translationX >= prevLandX - 0.5f)
                        }
                        prevExitX = exit.translationX
                        prevLandX = land.translationX
                    }
                    1 -> {
                        val solo = f.layers[0]
                        val isOld = solo.containsText("TA 的帖子") || solo.containsText("楼层作者1")
                        if (isOld) {
                            // 点击后组合还没换帧的那一帧：与点击前同画面（旧页位移 0），不是回跳
                            waitingFrames += 1
                            assertFalse("帧 ${f.frameIndex} 过渡开始后又出现整屏旧页（回跳）：texts=${solo.semanticTexts.take(8)}", transitionStarted)
                            assertEquals("帧 ${f.frameIndex} 点击等待帧必须与点击前同画面（位移 0）", 0f, solo.translationX, 0.5f)
                        } else {
                            assertTrue("帧 ${f.frameIndex} 单层应为论坛列表；texts=${solo.semanticTexts.take(8)}", solo.containsText("测试帖子标题 1002"))
                            assertEquals("帧 ${f.frameIndex} 落地单层位移必须为 0", 0f, solo.translationX, 0.5f)
                            landed = true
                        }
                    }
                    else -> fail("帧 ${f.frameIndex} 异常层数 ${f.layers.size}")
                }
            }
            assertTrue("必须出现退场过渡", transitionStarted)
            assertTrue("必须落定为单层论坛页", landed)
            val width = frames.first().containerWidthPx
            assertTrue("退场中间帧应有实际位移（累计 $exitTravel / 屏宽 $width）", exitTravel > width * 0.5f)
            println("图标轨点已选中版块（2→0）：双层帧=${twoLayer.size}，等待帧=$waitingFrames，累计退场位移=$exitTravel，总帧=${frames.size}")
        }
    }

    @Test
    fun probe5b_interrupt_swipeCancel_preservesReadingPositionAndNoResidualOffset() = runWithRealChain { harness ->
        navigateForumToThread(harness, tid = "1001")
        // 向下滑动帖子使“楼层作者1”滑出首屏、“楼层作者10”进入可见区
        scrollUntilVisible(targetText = "楼层作者10", offscreenText = "楼层作者1")
        val readingAnchor = onNodeWithText("楼层作者10")
        val anchorY = readingAnchor.fetchSemanticsNode().positionInRoot.y

        mainClock.autoAdvance = false
        val rootNode = onNodeWithTag(HiShellTestTags.ContentContainer)
        val widthPx = rootNode.fetchSemanticsNode().size.width.toFloat()
        val heightPx = rootNode.fetchSemanticsNode().size.height.toFloat()
        val startX = widthPx * 0.25f
        val dragX = widthPx * 0.52f // 移动约 27% < 50% 阈值
        val y = heightPx * 0.5f

        rootNode.performTouchInput { down(Offset(startX, y)) }
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()
        val steps = 8
        for (s in 1..steps) {
            val x = startX + (dragX - startX) * (s / steps.toFloat())
            rootNode.performTouchInput {
                advanceEventTime(30L)
                moveTo(Offset(x, y))
            }
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        // 停留 120ms 清空向右甩动速度，确保松手走 Cancelling 弹回
        rootNode.performTouchInput {
            advanceEventTime(120L)
            moveTo(Offset(dragX, y))
        }
        mainClock.advanceTimeByFrame()
        Snapshot.sendApplyNotifications()

        val scrubEnd = captureFrameProbe(0)
        assertEquals("跟手取消前应处于双层预览态", 2, scrubEnd.layers.size)
        assertTrue("跟手时顶页应有正位移", scrubEnd.layers[1].translationX > 20f)

        rootNode.performTouchInput {
            advanceEventTime(16L)
            up()
        }
        Snapshot.sendApplyNotifications()
        val cancelFrames = mutableListOf<FrameProbe>()
        cancelFrames += captureFrameProbe(0)
        for (i in 1..65) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            cancelFrames += captureFrameProbe(i)
            if (i > 8 && cancelFrames.last().layers.size == 1 && cancelFrames[cancelFrames.lastIndex - 1].layers.size == 1) break
        }
        mainClock.autoAdvance = true
        settleIdle()

        val twoFrames = cancelFrames.filter { it.layers.size == 2 }
        var prevX = Float.POSITIVE_INFINITY
        for (f in twoFrames) {
            val curX = f.layers[1].translationX
            assertTrue("取消弹回时顶页位移应单调趋近 0：prev=$prevX cur=$curX", curX <= prevX + 0.5f)
            prevX = curX
        }
        val finalCancel = captureFrameProbe(0)
        assertEquals(1, finalCancel.layers.size)
        assertEquals(0f, finalCancel.layers[0].translationX, 0.5f)
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        readingAnchor.assertIsDisplayed()
        assertEquals("取消返回后阅读锚点偏移应保持", anchorY, readingAnchor.fetchSemanticsNode().positionInRoot.y, 0.5f)
        assertEquals(0, onAllNodesWithText("楼层作者1").fetchSemanticsNodes().size)
    }

    @Test
    @Config(qualifiers = "w891dp-h891dp-xhdpi")
    fun probe5c_interrupt_rotateAndSwitchThreePane_duringScrubAndCommit_preservesStateAndZeroResidualOffset() {
        // 1) 跟手中旋转（SinglePane 411x891 -> CompactSinglePane 891x411）
        runWithRealChain { harness ->
            scrollUntilVisible(targetText = "测试帖子标题 1008", offscreenText = "测试帖子标题 1001")
            onNodeWithText("测试帖子标题 1008").performClick()
            settleIdle()
            scrollUntilVisible(targetText = "楼层作者6", offscreenText = "楼层作者1")

            mainClock.autoAdvance = false
            val rootNode = onNodeWithTag(HiShellTestTags.ContentContainer)
            val widthPx = rootNode.fetchSemanticsNode().size.width.toFloat()
            val heightPx = rootNode.fetchSemanticsNode().size.height.toFloat()
            rootNode.performTouchInput { down(Offset(widthPx * 0.25f, heightPx * 0.5f)) }
            for (s in 1..6) {
                rootNode.performTouchInput {
                    advanceEventTime(20L)
                    moveTo(Offset(widthPx * (0.25f + 0.05f * s), heightPx * 0.5f))
                }
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
            }
            val scrubbed = captureFrameProbe(0)
            assertEquals(2, scrubbed.layers.size)
            assertTrue(scrubbed.layers[1].translationX > 20f)

            // 跟手途中旋转为矮屏横屏单栏
            harness.windowSize = DpSize(891.dp, 411.dp)
            Snapshot.sendApplyNotifications()
            mainClock.advanceTimeByFrame()
            rootNode.performTouchInput { advanceEventTime(16L); cancel() }
            mainClock.autoAdvance = true
            settleIdle()

            val afterRotate = captureFrameProbe(0)
            assertEquals(1, afterRotate.layers.size)
            assertEquals("旋转后不应残留位移", 0f, afterRotate.layers[0].translationX, 0.5f)
            assertEquals("1008", harness.hostViewModel.state.value.selectedThread?.tid)
            onNodeWithText("楼层作者6").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("楼层作者1").fetchSemanticsNodes().size)
        }

        // 2) 跟手中切三栏（SinglePane 411x891 -> CompactThreePane 749x559）
        runWithRealChain { harness ->
            scrollUntilVisible(targetText = "测试帖子标题 1008", offscreenText = "测试帖子标题 1001")
            onNodeWithText("测试帖子标题 1008").performClick()
            settleIdle()
            scrollUntilVisible(targetText = "楼层作者6", offscreenText = "楼层作者1")

            mainClock.autoAdvance = false
            val rootNode = onNodeWithTag(HiShellTestTags.ContentContainer)
            val widthPx = rootNode.fetchSemanticsNode().size.width.toFloat()
            val heightPx = rootNode.fetchSemanticsNode().size.height.toFloat()
            rootNode.performTouchInput { down(Offset(widthPx * 0.25f, heightPx * 0.5f)) }
            for (s in 1..6) {
                rootNode.performTouchInput {
                    advanceEventTime(20L)
                    moveTo(Offset(widthPx * (0.25f + 0.05f * s), heightPx * 0.5f))
                }
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
            }
            assertEquals(2, captureFrameProbe(0).layers.size)

            // 跟手途中展开为紧凑三栏
            harness.windowSize = DpSize(749.dp, 559.dp)
            Snapshot.sendApplyNotifications()
            mainClock.advanceTimeByFrame()
            mainClock.autoAdvance = true
            settleIdle()

            // 三栏中栏（列表）与右栏（帖子）均保留各自阅读位置且无任何单栏平移残余
            assertEquals(2, onAllNodesWithText("测试帖子标题 1008").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().size)
            onNodeWithText("楼层作者6").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("楼层作者1").fetchSemanticsNodes().size)
            val audit = auditGlassModifiers(onRoot().fetchSemanticsNode().layoutInfo)
            assertTrue(audit.nestedLayerBackdropCount == 0 && audit.layerBackdropCount <= 2)
            assertNull(
                findSinglePaneContainerOrNull(
                    onNodeWithTag(HiShellTestTags.ContentContainer).fetchSemanticsNode().layoutInfo,
                ),
            )
        }

        // 3) 退场中旋转 & 退场中切三栏
        runWithRealChain { harness ->
            scrollUntilVisible(targetText = "测试帖子标题 1008", offscreenText = "测试帖子标题 1001")
            onNodeWithText("测试帖子标题 1008").performClick()
            settleIdle()
            scrollUntilVisible(targetText = "楼层作者6", offscreenText = "楼层作者1")
            navigateThreadToProfile(harness, authorName = "楼层作者6")

            mainClock.autoAdvance = false
            harness.backDispatcher!!.onBackPressed()
            Snapshot.sendApplyNotifications()
            repeat(2) { mainClock.advanceTimeByFrame(); Snapshot.sendApplyNotifications() }
            assertEquals(2, captureFrameProbe(0).layers.size)

            // 资料页退场途中旋转到矮屏单栏：落地帖子 1008 必须保留楼层 6 且无残留位移
            harness.windowSize = DpSize(891.dp, 411.dp)
            Snapshot.sendApplyNotifications()
            mainClock.autoAdvance = true
            settleIdle()
            val afterCommitRotate = captureFrameProbe(0)
            assertEquals(1, afterCommitRotate.layers.size)
            assertEquals(0f, afterCommitRotate.layers[0].translationX, 0.5f)
            onNodeWithText("楼层作者6").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("楼层作者1").fetchSemanticsNodes().size)

            // 切回 411x891 单栏再重入资料页，在退场途中切三栏（749x559）
            harness.windowSize = DpSize(411.dp, 891.dp)
            settleIdle()
            onNodeWithText("楼层作者6").performClick()
            settleIdle()
            onNodeWithText("TA 的帖子").assertIsDisplayed()

            mainClock.autoAdvance = false
            harness.backDispatcher!!.onBackPressed()
            Snapshot.sendApplyNotifications()
            repeat(2) { mainClock.advanceTimeByFrame(); Snapshot.sendApplyNotifications() }
            assertEquals(2, captureFrameProbe(0).layers.size)

            harness.windowSize = DpSize(749.dp, 559.dp)
            Snapshot.sendApplyNotifications()
            mainClock.autoAdvance = true
            settleIdle()

            assertEquals(2, onAllNodesWithText("测试帖子标题 1008").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().size)
            onNodeWithText("楼层作者6").assertIsDisplayed()
            assertEquals(0, onAllNodesWithText("楼层作者1").fetchSemanticsNodes().size)
        }
    }

    // ---- Item 6: Counter-examples ----

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun probe6a_threePaneAndHingeTwoPane_sameLevelCrossFadeWithoutSlide() {
        val wideWindow = DpSize(749.dp, 559.dp)
        runWithRealChain(initialWindowSize = wideWindow) { harness ->
            assertSameLevelCrossFade(harness, "三栏")
        }

        withAnimatorDurationScale(1f) {
            val harness = RealChainHarness(initialWindowSize = wideWindow)
            try {
                val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))
                withWindowLayoutFlow(layoutFlow) {
                    setContent {
                        val density = LocalDensity.current.density
                        LaunchedEffect(density) {
                            layoutFlow.value = verticalHingeLayoutInfo(374f, 375f, 559f, density, isSeparating = true)
                        }
                        harness.RenderRoot()
                    }
                    settleIdle()
                    assertSameLevelCrossFade(harness, "铰链双栏", expectedPaneX = 375 * density.density)
                }
            } finally {
                harness.close()
            }
        }
    }

    private fun ComposeUiTest.assertSameLevelCrossFade(
        harness: RealChainHarness,
        label: String,
        expectedPaneX: Float? = null,
    ) {
        onNodeWithText("测试帖子标题 1001").performClick()
        settleIdle()
        val detail = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文")).onFirst()
        val paneX = detail.fetchSemanticsNode().positionInRoot.x
        if (expectedPaneX != null) assertEquals("$label 右栏必须贴合铰链右缘", expectedPaneX, paneX, 0.5f)
        val firstFloor = onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNode()
        val relativeOrigin = firstFloor.positionInRoot - detail.fetchSemanticsNode().positionInRoot
        val sampleWidth = firstFloor.size.width
        val sampleHeight = firstFloor.size.height

        // 只比对右栏首楼文字区域，避开列表选中态、顶栏标题和底部玻璃工具条。
        fun firstFloorPixels(): Bitmap = Bitmap.createBitmap(
            detail.captureToImage().asAndroidBitmap(),
            relativeOrigin.x.toInt(), relativeOrigin.y.toInt(), sampleWidth, sampleHeight,
        )

        val before = firstFloorPixels()
        val overlappingFrames = mutableListOf<Bitmap>()
        var peakGlassMarkers = glassMarkerCount()
        var peakLayerBackdrops = 0
        mainClock.autoAdvance = false
        onNodeWithText("测试帖子标题 1002").performClick()
        Snapshot.sendApplyNotifications()
        for (frame in 0..30) {
            val layout = detail.fetchSemanticsNode().layoutInfo
            val slots = layout.layoutChildren().flatMap { it.layoutChildren() }
            assertTrue("$label 帧 $frame 右栏应有内容", slots.isNotEmpty())
            for (slot in slots) {
                assertEquals("$label 帧 $frame 右栏槽位不得水平滑移", paneX, slot.coordinates.positionInRoot().x, 0.5f)
            }
            if (slots.size == 2 && frame in 2..12) overlappingFrames += firstFloorPixels()
            val audit = auditGlassModifiers(onRoot().fetchSemanticsNode().layoutInfo)
            assertEquals("$label 帧 $frame 嵌套采样源", 0, audit.nestedLayerBackdropCount)
            // 同级淡入淡出期间新旧右栏内容共存，采样源会短暂升到 3（BASE 2826d11 同样为 3，见 V-U35 报告），
            // 这里按观测上限断言，静止态仍按 E3 的 2 个采样源核对。
            assertTrue("$label 帧 $frame 采样源超出观测上限：count=${audit.layerBackdropCount}", audit.layerBackdropCount <= 3)
            peakLayerBackdrops = maxOf(peakLayerBackdrops, audit.layerBackdropCount)
            peakGlassMarkers = maxOf(peakGlassMarkers, glassMarkerCount())
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
        }
        val after = firstFloorPixels()
        assertFalse("$label 像素采样应能区分两篇帖子的首楼", before.sameAs(after))
        val blendedFrames = overlappingFrames.filter { !it.sameAs(before) && !it.sameAs(after) }
        val firstBlend = blendedFrames.firstOrNull()
        assertTrue("$label 必须观测到至少两张不同的中间混合帧", firstBlend != null && blendedFrames.any { !it.sameAs(firstBlend) })
        assertTrue("$label 静止态玻璃超限", glassMarkerCount() <= HiGlassTokens.MaxGlassSurfacesOnScreen)
        val settledAudit = auditGlassModifiers(onRoot().fetchSemanticsNode().layoutInfo)
        assertEquals("$label 落定后独立采样源应回到 2", 2, settledAudit.layerBackdropCount)
        assertEquals("$label 落定后不得有嵌套采样源", 0, settledAudit.nestedLayerBackdropCount)
        println("$label 同级切换：混合帧=${blendedFrames.size}，过渡标记峰值=$peakGlassMarkers，过渡采样源峰值=$peakLayerBackdrops")
        assertEquals("1002", harness.hostViewModel.state.value.selectedThread?.tid)
        onNodeWithText("帖子 1002 第 1 楼正文内容", substring = true).assertIsDisplayed()
        mainClock.autoAdvance = true
    }

    @Test
    fun probe6b_counterExample_reducedMotion_zeroIntermediateFrames() = withAnimatorDurationScale(0f) {
        val harness = RealChainHarness()
        try {
            setContent { harness.RenderRoot() }
            settleIdle()

            // 1) 打开帖子（进入）：1 帧到位、无双层过渡中间帧
            mainClock.autoAdvance = false
            onNodeWithText("测试帖子标题 1001").performClick()
            Snapshot.sendApplyNotifications()
            val enterImmediate = captureFrameProbe(0)
            assertEquals("减少动效进入立即只有 1 层", 1, enterImmediate.layers.size)
            assertEquals(0f, enterImmediate.layers[0].translationX, 0.5f)
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val enterNext = captureFrameProbe(1)
            assertEquals("减少动效进入后第 1 帧也只有 1 层", 1, enterNext.layers.size)
            assertEquals(0f, enterNext.layers[0].translationX, 0.5f)
            assertTrue("减少动效进入首帧即显示详情页顶栏", enterNext.layers[0].containsText("返回"))
            mainClock.autoAdvance = true
            onNodeWithText("楼层作者1").assertIsDisplayed()

            // 2) 系统返回（退场）：1 帧到位、无双层过渡中间帧
            mainClock.autoAdvance = false
            harness.backDispatcher!!.onBackPressed()
            Snapshot.sendApplyNotifications()
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val exitImmediate = captureFrameProbe(0)
            assertEquals("减少动效返回立即只有 1 层", 1, exitImmediate.layers.size)
            assertEquals(0f, exitImmediate.layers[0].translationX, 0.5f)
            assertTrue("减少动效返回首帧即显示论坛页", exitImmediate.layers[0].containsText("测试帖子标题 1002"))
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val exitNext = captureFrameProbe(1)
            assertEquals(1, exitNext.layers.size)
            assertEquals(0f, exitNext.layers[0].translationX, 0.5f)
            mainClock.autoAdvance = true
        } finally {
            harness.close()
        }
    }

    // ---- Harness & frame-sampling utilities ----

    private fun runWithRealChain(
        initialSettings: AppSettings = AppSettings(),
        initialWindowSize: DpSize = DpSize(411.dp, 891.dp),
        block: ComposeUiTest.(RealChainHarness) -> Unit,
    ) = withAnimatorDurationScale(1f) {
        val harness = RealChainHarness(initialSettings = initialSettings, initialWindowSize = initialWindowSize)
        try {
            setContent { harness.RenderRoot() }
            settleIdle()
            block(harness)
        } finally {
            harness.close()
        }
    }

    private fun ComposeUiTest.settleIdle() {
        waitForIdle()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        waitForIdle()
    }

    private fun ComposeUiTest.navigateForumToThread(harness: RealChainHarness, tid: String) {
        onNodeWithText("测试帖子标题 $tid").assertIsDisplayed()
        onNodeWithText("测试帖子标题 $tid").performClick()
        settleIdle()
        onNodeWithText("楼层作者1").assertIsDisplayed()
    }

    private fun ComposeUiTest.navigateThreadToProfile(harness: RealChainHarness, authorName: String) {
        onNodeWithText(authorName).performClick()
        settleIdle()
        onNodeWithText("TA 的帖子").assertIsDisplayed()
    }

    private fun ComposeUiTest.scrollUntilVisible(targetText: String, offscreenText: String) {
        val rootNode = onNodeWithTag(HiShellTestTags.ContentContainer)
        repeat(25) {
            if (onAllNodesWithText(targetText).fetchSemanticsNodes().isNotEmpty() &&
                onAllNodesWithText(offscreenText).fetchSemanticsNodes().isEmpty()
            ) {
                onNodeWithText(targetText).assertIsDisplayed()
                return
            }
            rootNode.performTouchInput {
                val startY = height * 0.65f
                val endY = height * 0.45f
                down(Offset(width * 0.5f, startY))
                for (s in 1..8) {
                    advanceEventTime(25L)
                    moveTo(Offset(width * 0.5f, startY + (endY - startY) * (s / 8f)))
                }
                // 停顿清空惯性速度，避免甩动跳过目标行
                advanceEventTime(150L)
                moveTo(Offset(width * 0.5f, endY))
                advanceEventTime(16L)
                up()
            }
            settleIdle()
        }
        onNodeWithText(targetText).assertIsDisplayed()
    }

    private fun ComposeUiTest.performBackAndSample(
        harness: RealChainHarness,
        method: BackMethod,
        expectedLandingDepth: Int,
        exitingPagePredicate: (LayerProbe) -> Boolean,
        landingPagePredicate: (LayerProbe) -> Boolean,
        label: String,
    ): ExitTransitionSummary {
        val beforeDepth = computeStateDepth(harness.hostViewModel.state.value)
        val frames = mutableListOf<FrameProbe>()
        mainClock.autoAdvance = false

        when (method) {
            BackMethod.SYSTEM_BACK -> {
                val dispatcher = checkNotNull(harness.backDispatcher) { "$label: backDispatcher null" }
                dispatcher.onBackPressed()
                Snapshot.sendApplyNotifications()
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
                frames += captureFrameProbe(0)
            }
            BackMethod.TOP_BAR_BACK -> {
                onAllNodesWithContentDescription("返回").onFirst().performClick()
                Snapshot.sendApplyNotifications()
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
                frames += captureFrameProbe(0)
            }
            BackMethod.SWIPE_RIGHT -> {
                val rootNode = onNodeWithTag(HiShellTestTags.ContentContainer)
                val widthPx = rootNode.fetchSemanticsNode().size.width.toFloat()
                val heightPx = rootNode.fetchSemanticsNode().size.height.toFloat()
                val startX = widthPx * 0.22f
                val endX = widthPx * 0.78f
                val y = heightPx * 0.5f
                val scrubFrames = mutableListOf<FrameProbe>()
                rootNode.performTouchInput { down(Offset(startX, y)) }
                val steps = 8
                for (s in 1..steps) {
                    val x = startX + (endX - startX) * (s / steps.toFloat())
                    rootNode.performTouchInput {
                        advanceEventTime(16L)
                        moveTo(Offset(x, y))
                    }
                    mainClock.advanceTimeByFrame()
                    Snapshot.sendApplyNotifications()
                    scrubFrames += captureFrameProbe(-s)
                }
                val scrubTwo = scrubFrames.filter { it.layers.size == 2 }
                assertTrue("$label 跟手过程应进入双层预览", scrubTwo.isNotEmpty())
                var prevScrubExitX = -1f
                for (sf in scrubTwo) {
                    val sx = sf.layers[1].translationX
                    assertTrue("$label 跟手右滑位移应单调不减：prev=$prevScrubExitX cur=$sx", sx >= prevScrubExitX - 0.5f)
                    prevScrubExitX = sx
                }
                rootNode.performTouchInput {
                    advanceEventTime(16L)
                    up()
                }
                Snapshot.sendApplyNotifications()
                mainClock.advanceTimeByFrame()
                Snapshot.sendApplyNotifications()
                val releaseFrame = captureFrameProbe(0)
                if (releaseFrame.layers.size == 2) {
                    assertTrue(
                        "$label 松手提交首帧不得回跳低于跟手末帧：lastScrub=$prevScrubExitX release=${releaseFrame.layers[1].translationX}",
                        releaseFrame.layers[1].translationX >= prevScrubExitX - 0.5f,
                    )
                }
                frames += releaseFrame
            }
        }

        var settledExtra = 0
        for (idx in 1..70) {
            mainClock.advanceTimeByFrame()
            Snapshot.sendApplyNotifications()
            val probe = captureFrameProbe(idx)
            frames += probe
            if (probe.layers.size == 1 && landingPagePredicate(probe.layers[0])) {
                settledExtra += 1
                if (settledExtra >= 4) break
            } else {
                settledExtra = 0
            }
        }

        mainClock.autoAdvance = true
        settleIdle()

        val afterDepth = computeStateDepth(harness.hostViewModel.state.value)
        assertEquals("$label 结束后出栈应恰好为 1 层 (before=$beforeDepth, after=$afterDepth)", beforeDepth - 1, afterDepth)
        assertEquals("$label 落地后深度应等于预期", expectedLandingDepth, afterDepth)

        // 校验每帧退场与落地语义及单调性
        var seenTransition = false
        var seenLandingIdle = false
        var prevExitX = -1f
        var prevLandX = Float.NEGATIVE_INFINITY

        for (f in frames) {
            assertEquals("$label 帧 ${f.frameIndex} 不得存在嵌套 LayerBackdrop", 0, f.globalNestedBackdropCount)
            assertTrue("$label 帧 ${f.frameIndex} LayerBackdrop 数 <= 2，实际 ${f.globalLayerBackdropCount}", f.globalLayerBackdropCount <= 2)

            when (f.layers.size) {
                2 -> {
                    seenTransition = true
                    assertFalse("$label 帧 ${f.frameIndex} 进入 Idle 落地后不得重新出现双层帧", seenLandingIdle)
                    val land = f.layers[0]
                    val exit = f.layers[1]
                    assertTrue("$label 帧 ${f.frameIndex} 落地层内容不匹配；texts=${land.semanticTexts.take(8)}", landingPagePredicate(land))
                    assertTrue(
                        "$label 帧 ${f.frameIndex} 退场层内容不匹配；exitTx=${exit.translationX} placed=${exit.isPlaced} texts=${exit.semanticTexts.take(8)}",
                        exitingPagePredicate(exit),
                    )
                    if (prevExitX >= 0f) {
                        assertTrue(
                            "$label 帧 ${f.frameIndex} 退场页位移回跳：prev=$prevExitX cur=${exit.translationX}",
                            exit.translationX >= prevExitX - 0.5f,
                        )
                    }
                    if (prevLandX > Float.NEGATIVE_INFINITY) {
                        assertTrue(
                            "$label 帧 ${f.frameIndex} 落地页位移回跳：prev=$prevLandX cur=${land.translationX}",
                            land.translationX >= prevLandX - 0.5f,
                        )
                    }
                    assertTrue("$label 帧 ${f.frameIndex} 退场页不得负向越界: ${exit.translationX}", exit.translationX >= -0.5f)
                    assertTrue("$label 帧 ${f.frameIndex} 落地页不得正向越界: ${land.translationX}", land.translationX <= 0.5f)
                    prevExitX = exit.translationX
                    prevLandX = land.translationX
                }
                1 -> {
                    val solo = f.layers[0]
                    val isOld = exitingPagePredicate(solo)
                    val isLanding = landingPagePredicate(solo)
                    if (isOld && !isLanding) {
                        fail("$label 帧 ${f.frameIndex} 出现「整屏旧页」回闪帧！translationX=${solo.translationX}")
                    }
                    assertTrue("$label 帧 ${f.frameIndex} 单层帧应为落地页；texts=${solo.semanticTexts.take(8)}", isLanding)
                    assertEquals("$label 帧 ${f.frameIndex} 落地页单层位移必须为 0", 0f, solo.translationX, 0.5f)
                    seenLandingIdle = true
                }
                else -> fail("$label 帧 ${f.frameIndex} 异常层数 ${f.layers.size}")
            }
        }

        val twoLayerFrames = frames.filter { it.layers.size == 2 }
        assertTrue("$label 必须采样到至少 2 个双层退场帧（实际 ${twoLayerFrames.size}）", twoLayerFrames.size >= 2)
        assertTrue("$label 必须看到过渡并完成落位（seenTransition=$seenTransition seenLandingIdle=$seenLandingIdle）", seenTransition && seenLandingIdle)

        val lastTwoIdx = frames.indexOfLast { it.layers.size == 2 }
        val lastTwo = frames.getOrNull(lastTwoIdx)
        val firstIdle = frames.getOrNull(lastTwoIdx + 1)
        val secondIdle = frames.getOrNull(lastTwoIdx + 2)
        return ExitTransitionSummary(
            lastTransitioningFrame = lastTwo,
            firstIdleFrame = firstIdle,
            secondIdleFrame = secondIdle,
        )
    }

    private fun assertExitClean(summary: ExitTransitionSummary, label: String) {
        val lastTrans = summary.lastTransitioningFrame ?: error("$label 缺少最后双层帧")
        val firstIdle = summary.firstIdleFrame ?: error("$label 缺少首个 Idle 帧")
        assertEquals("$label 结束前最后一帧落地页应已接近 0", 0f, lastTrans.layers[0].translationX, 3.0f)
        assertTrue(
            "$label 结束前最后一帧退场页应接近容器宽度: x=${lastTrans.layers[1].translationX} width=${lastTrans.containerWidthPx}",
            lastTrans.layers[1].translationX >= lastTrans.containerWidthPx * 0.95f,
        )
        assertEquals("$label 结束首帧 Idle 位移应为 0", 0f, firstIdle.layers[0].translationX, 0.5f)
        summary.secondIdleFrame?.let {
            assertEquals("$label 结束第 2 帧 Idle 位移应保持 0", 0f, it.layers[0].translationX, 0.5f)
        }
    }

    private fun assertEnterClean(
        frames: List<FrameProbe>,
        enteringPredicate: (LayerProbe) -> Boolean,
        underlayPredicate: (LayerProbe) -> Boolean,
        label: String,
    ) {
        val twoLayerFrames = frames.filter { it.layers.size == 2 }
        assertTrue("$label 必须采样到至少 3 个双层进入帧（实际 ${twoLayerFrames.size}）", twoLayerFrames.size >= 3)
        var prevEnterX = Float.POSITIVE_INFINITY
        var prevUnderlayX = Float.POSITIVE_INFINITY
        var seenLandingIdle = false
        for (f in frames) {
            assertEquals("$label 帧 ${f.frameIndex} 嵌套 LayerBackdrop", 0, f.globalNestedBackdropCount)
            when (f.layers.size) {
                2 -> {
                    assertFalse("$label 帧 ${f.frameIndex} Idle 后不得重回双层", seenLandingIdle)
                    val underlay = f.layers[0]
                    val entering = f.layers[1]
                    assertTrue("$label 帧 ${f.frameIndex} 底层应为旧页；texts=${underlay.semanticTexts.take(8)}", underlayPredicate(underlay))
                    assertTrue("$label 帧 ${f.frameIndex} 顶层应为新页；texts=${entering.semanticTexts.take(8)}", enteringPredicate(entering))
                    assertTrue("$label 帧 ${f.frameIndex} 新页进入位移不得回跳增大: prev=$prevEnterX cur=${entering.translationX}", entering.translationX <= prevEnterX + 0.5f)
                    assertTrue("$label 帧 ${f.frameIndex} 底层退让位移应向 -w/3 单调变化: prev=$prevUnderlayX cur=${underlay.translationX}", underlay.translationX <= prevUnderlayX + 0.5f)
                    prevEnterX = entering.translationX
                    prevUnderlayX = underlay.translationX
                }
                1 -> {
                    seenLandingIdle = true
                    assertTrue("$label 帧 ${f.frameIndex} Idle 单层应为新页；texts=${f.layers[0].semanticTexts.take(8)}", enteringPredicate(f.layers[0]))
                    assertEquals("$label 帧 ${f.frameIndex} Idle 单层无回跳位移", 0f, f.layers[0].translationX, 0.5f)
                }
                else -> fail("$label 异常层数 ${f.layers.size}")
            }
        }
        assertTrue("$label 必须落定到 Idle", seenLandingIdle)
        val lastTwo = twoLayerFrames.last()
        assertTrue(
            "$label 进入尾帧新页位移应趋近 0: x=${lastTwo.layers[1].translationX}",
            lastTwo.layers[1].translationX <= 3.0f,
        )
    }

    private fun assertStayingGlassUnchangedAcrossEndFrame(
        summary: ExitTransitionSummary,
        expectStayingBlurValues: List<Boolean>,
        expectStayingBackdropCount: Int,
        expectPillBlurValues: List<Boolean>,
        label: String,
    ) {
        val lastTrans = summary.lastTransitioningFrame ?: error("$label 缺少尾帧")
        val firstIdle = summary.firstIdleFrame ?: error("$label 缺少首 Idle 帧")
        val secondIdle = summary.secondIdleFrame ?: error("$label 缺少次 Idle 帧")

        val stayingTrans = lastTrans.layers[0]
        val stayingIdle1 = firstIdle.layers[0]
        val stayingIdle2 = secondIdle.layers[0]

        assertEquals("$label 尾帧留屏层 HiGlassBlurActive 不匹配", expectStayingBlurValues, stayingTrans.blurActiveValues)
        assertEquals("$label Idle 首帧留屏层 HiGlassBlurActive 发生翻转", stayingTrans.blurActiveValues, stayingIdle1.blurActiveValues)
        assertEquals("$label Idle 次帧留屏层 HiGlassBlurActive 发生翻转", stayingIdle1.blurActiveValues, stayingIdle2.blurActiveValues)

        assertEquals("$label 尾帧留屏层 LayerBackdrop 挂载不匹配", expectStayingBackdropCount, stayingTrans.layerBackdropCount)
        assertEquals("$label Idle 首帧留屏层 LayerBackdrop 挂载发生变化", stayingTrans.layerBackdropCount, stayingIdle1.layerBackdropCount)
        assertEquals("$label Idle 次帧留屏层 LayerBackdrop 挂载发生变化", stayingIdle1.layerBackdropCount, stayingIdle2.layerBackdropCount)

        assertEquals("$label 尾帧底部胶囊 HiGlassBlurActive 不匹配", expectPillBlurValues, lastTrans.pillBlurActiveValues)
        assertEquals("$label Idle 首帧底部胶囊 HiGlassBlurActive 发生变化", lastTrans.pillBlurActiveValues, firstIdle.pillBlurActiveValues)
        assertEquals("$label 尾帧->Idle 留屏层修饰符链拓扑发生变化", stayingTrans.modifierClassNames, stayingIdle1.modifierClassNames)
    }

    private fun ComposeUiTest.glassMarkerCount(): Int =
        onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun ComposeUiTest.captureFrameProbe(frameIndex: Int): FrameProbe {
        val rootSemantics = onRoot().fetchSemanticsNode()
        val rootLayout = rootSemantics.layoutInfo
        val audit = auditGlassModifiers(rootLayout)
        val glassMarkerCount = glassMarkerCount()
        assertTrue("帧 $frameIndex 玻璃块数 $glassMarkerCount 超限", glassMarkerCount <= HiGlassTokens.MaxGlassSurfacesOnScreen)
        val allBlurNodes = onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true).fetchSemanticsNodes()

        val allSemantics = onAllNodes(SemanticsMatcher("any") { true }, useUnmergedTree = true).fetchSemanticsNodes()
        val contentLayout = onNodeWithTag(HiShellTestTags.ContentContainer).fetchSemanticsNode().layoutInfo
        val container = findSinglePaneContainerOrNull(contentLayout)
            ?: error("帧 $frameIndex 未找到 MultiPaneReadingContainer 单栏容器")
        val containerLeft = container.coordinates.positionInRoot().x
        val containerWidth = container.width.toFloat()

        val layerProbes = container.layoutChildren().map { layerLayout ->
            val contentChild = layerLayout.layoutChildren().firstOrNull()
            val tx = (contentChild?.coordinates?.positionInRoot()?.x ?: layerLayout.coordinates.positionInRoot().x) - containerLeft
            val layerBlurs = allBlurNodes.filter { isDescendantOf(it.layoutInfo, layerLayout) }.map { it.config[HiGlassBlurActive] }
            val layerBackdrops = countLayerBackdrops(layerLayout)
            val mods = layerLayout.getModifierInfo().map { it.modifier.javaClass.name }
            val texts = allSemantics.filter { isDescendantOf(it.layoutInfo, layerLayout) }
                .flatMap { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                .distinct()
            LayerProbe(tx, layerLayout.isPlaced, layerBackdrops, layerBlurs, mods, texts)
        }
        val pillBlurs = allBlurNodes.filter { !isDescendantOf(it.layoutInfo, container) }.map { it.config[HiGlassBlurActive] }

        return FrameProbe(
            frameIndex = frameIndex,
            containerWidthPx = containerWidth,
            layers = layerProbes,
            globalLayerBackdropCount = audit.layerBackdropCount,
            globalNestedBackdropCount = audit.nestedLayerBackdropCount,
            pillBlurActiveValues = pillBlurs,
        )
    }

    private fun computeStateDepth(state: NextAppState): Int {
        var d = state.detailDrilldownStack.size
        if (state.selectedThread != null || state.selectedSmsConversation != null) d += 1
        if (state.selectedSidebarEntry == net.jejer.hipda.ui.shell.ShellSidebarEntry.Settings && state.isSettingsDetailOpen) d += 1
        if (state.selectedDestination == ShellDestination.Mine && state.activeMineSubPage != null) d += 1
        return d
    }

    private fun findSinglePaneContainerOrNull(contentRoot: LayoutInfo): LayoutInfo? {
        fun isSinglePaneLayerBox(node: LayoutInfo): Boolean {
            val modNames = node.getModifierInfo().map { it.modifier.javaClass.name }
            return modNames.any { it.contains("DrawWithCache") } &&
                modNames.any { it.contains("GraphicsLayer") } &&
                modNames.any { it.contains("Background") } &&
                modNames.any { it.contains("DrawWithContent") }
        }

        fun hasOnGloballyPositioned(node: LayoutInfo): Boolean =
            node.getModifierInfo().any { it.modifier.javaClass.name.contains("OnGloballyPositioned") }

        fun isFillChild(node: LayoutInfo): Boolean =
            node.getModifierInfo().any { it.modifier.javaClass.name.contains("FillElement") }

        fun walkTransition(node: LayoutInfo): LayoutInfo? {
            val kids = node.layoutChildren()
            if (kids.isNotEmpty() && kids.all(::isSinglePaneLayerBox)) {
                return node
            }
            for (child in kids) {
                val hit = walkTransition(child)
                if (hit != null) return hit
            }
            return null
        }

        fun walkBaseIdle(node: LayoutInfo): LayoutInfo? {
            val kids = node.layoutChildren()
            if (hasOnGloballyPositioned(node) &&
                isFillChild(node) &&
                node.width == contentRoot.width &&
                node.height == contentRoot.height &&
                kids.isNotEmpty() &&
                kids.all { isFillChild(it) && it.width == node.width && it.height == node.height }
            ) {
                return node
            }
            for (child in kids) {
                val hit = walkBaseIdle(child)
                if (hit != null) return hit
            }
            return null
        }

        return walkTransition(contentRoot) ?: walkBaseIdle(contentRoot)
    }

    private fun isDescendantOf(node: LayoutInfo, ancestor: LayoutInfo): Boolean {
        var cur: LayoutInfo? = node
        while (cur != null) {
            if (cur === ancestor) return true
            cur = cur.parentInfo
        }
        return false
    }

    private fun LayoutInfo.layoutChildren(): List<LayoutInfo> {
        val getter = javaClass.methods.firstOrNull {
            (it.name == "getChildren" || it.name.startsWith("getChildren$")) && it.parameterCount == 0
        }
        return (getter?.invoke(this) as? List<*>).orEmpty().filterIsInstance<LayoutInfo>()
    }

    private fun countLayerBackdrops(root: LayoutInfo): Int {
        var count = 0
        fun walk(node: LayoutInfo) {
            if (node.getModifierInfo().any { it.modifier.javaClass.name.contains("LayerBackdrop", ignoreCase = true) }) {
                count += 1
            }
            for (c in node.layoutChildren()) walk(c)
        }
        walk(root)
        return count
    }

    private object ProbeFavoriteRepository : FavoriteRepository {
        override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override fun isFavorite(tid: String) = false
        override fun isAttention(tid: String) = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult =
            FavoriteListResult.Success(
                kind = kind,
                page = page,
                listPage = FavoritesListPage(1, emptyList(), DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiUser"), "fh", null, PromptCounts())),
            )
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult = error("unused")
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
    }

    private object ProbeBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String) = false
        override suspend fun syncBlacklist(priority: AccessPriority) = BlacklistSyncResult.Success(BlacklistSnapshot(), true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) = BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) = BlacklistMutationResult.Success(username, emptySet())
    }

    private object ProbeNotificationScheduler : NotificationScheduler {
        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
        override suspend fun syncFromSettings() = Unit
        override fun schedule() = Unit
        override fun cancel() = Unit
    }

    private object ProbeUpdateController : UpdateController {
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
}
