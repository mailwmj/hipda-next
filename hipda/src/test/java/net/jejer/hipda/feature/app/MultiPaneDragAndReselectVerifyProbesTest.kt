package net.jejer.hipda.feature.app

import android.app.Application
import android.os.Looper
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.window.layout.WindowLayoutInfo
import java.io.Closeable
import java.io.File
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.auth.ForumHttpClient
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.message.MessageResult
import net.jejer.hipda.data.message.NotificationPollResult
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.message.NotifyFeed
import net.jejer.hipda.data.message.NotifyRepository
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.HttpClientModule
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.data.network.UserAgentProvider
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.MyRepliesResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.RemovedSearchHistoryEntry
import net.jejer.hipda.data.search.ResolvedForumLink
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.DataStoreSettingsRepository
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.threadlist.DefaultThreadListRepository
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP
import net.jejer.hipda.ui.shell.SHELL_RIGHT_PANE_MIN_WIDTH_DP
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.calculateShellPaneLayout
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w1280dp-h1024dp-xhdpi")
class MultiPaneDragAndReselectVerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private class ProbeRig(
        initialSettings: AppSettings = AppSettings(),
        richSampleContent: Boolean = false,
        customThreadListRepo: ThreadListRepository? = null,
        customGateway: SiteAccessGateway? = null,
        val settingsRepoOverride: SettingsRepository? = null,
        val clockMs: AtomicLong = AtomicLong(1_000L),
    ) {
        val recordingSettings = RecordingSettingsRepository(initialSettings)
        val effectiveSettingsRepo: SettingsRepository = settingsRepoOverride ?: recordingSettings
        val authRepo = OfflineAuthRepository()
        val smsUnread = MutableStateFlow(0)
        val notifyUnread = MutableStateFlow(0)
        val gateway = customGateway ?: SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val offlineThreadListRepo = ProbeLargeThreadListRepository(richSampleContent)
        val threadListRepo: ThreadListRepository = customThreadListRepo ?: offlineThreadListRepo
        val searchRepo = ProbeSinglePageSearchRepository()
        val threadDetailRepo = OfflineThreadDetailRepository(richSampleContent)
        val hostViewModel = NextAppHostViewModel(
            settingsRepository = effectiveSettingsRepo,
            threadDetailRepository = threadDetailRepo,
            notificationScheduler = null,
            releaseNotesPromptStore = null,
            currentVersionCode = 1,
            clockMs = { clockMs.get() },
        )
        val forumViewModel = ForumViewModel(
            threadListRepo,
            searchRepo,
            effectiveSettingsRepo,
            authRepo,
            gateway,
            todayProvider = { LocalDate.of(2026, 11, 25) },
        )

        val vmFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                    ThreadDetailViewModel(threadDetailRepo, gateway).also { it.addCloseable(Closeable { }) } as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }

        val owner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
        }

        @Composable
        fun RenderRoot(
            windowSize: DpSize,
            fontScaleOverride: Float? = null,
            onLayoutListWidthPx: ((Int) -> Unit)? = null,
            onCaptureBackDispatcher: ((OnBackPressedDispatcher?) -> Unit)? = null,
        ) {
            val baseDensity = LocalDensity.current
            val effectiveDensity = if (fontScaleOverride != null) {
                Density(density = baseDensity.density, fontScale = fontScaleOverride)
            } else {
                baseDensity
            }
            val backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            if (onCaptureBackDispatcher != null) {
                DisposableEffect(backDispatcher) {
                    onCaptureBackDispatcher(backDispatcher)
                    onDispose {}
                }
            }
            CompositionLocalProvider(LocalDensity provides effectiveDensity) {
                Box(modifier = Modifier.size(windowSize)) {
                    MultiPaneResizableWindowHost(windowSize) {
                        ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .let { m ->
                                            if (onLayoutListWidthPx == null) m
                                            else m // List width tracked via semantics helper below if needed
                                        },
                                ) {
                                    NextAppRoot(
                                        settingsFlow = effectiveSettingsRepo.settings,
                                        currentAccountFlow = authRepo.currentAccount,
                                        smsUnreadCountFlow = smsUnread.asStateFlow(),
                                        notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                                        imageLoader = OfflineTestImageLoader,
                                        hostViewModel = hostViewModel,
                                        forumViewModel = forumViewModel,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- Probe 1: 逐帧拖动、双硬底线、动画打断、同帧事件与交界透传 ----

    @Test
    fun probe1a_frameByFrameDrag_749x559_customClampDeadZoneCollapseAndEmptyFloor() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(749.dp, 559.dp))
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }

            // 打开帖子 -> hasDetailContent = true
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }
            composeRule.waitForIdle()

            // 749x559: L=64, S=685, default=274, balanced=325, range=220..325
            val initial = measurePaneWidthsDp(density)
            assertInRange("749x559 初始中栏应为 274dp", initial.middleDp, 273f..275f)
            assertTrue("749x559 初始右栏应 >= 360dp", initial.rightDp >= 359.5f)

            composeRule.mainClock.autoAdvance = false
            try {
                // 1) 慢拖到非档位自定义宽 305dp，逐帧校验不回跳且保持在 305±1dp
                val dragTo305 = dragDividerFrameByFrame(
                    density = density,
                    deltaDp = 31f,
                    steps = 8,
                    stepTimeMs = 16L,
                    pauseBeforeUpMs = 150L,
                    minValidMiddleDp = 220f,
                )
                assertTrue("慢拖向右必须记录多帧轨迹", dragTo305.size >= 8)
                advanceFrames(10)
                val settled305 = measurePaneWidthsDp(density)
                assertInRange("松手后应停在 305±1dp（不回弹默认/均衡）", settled305.middleDp, 304f..306f)
                assertTrue("右栏仍 >= 360dp", settled305.rightDp >= 359.5f)
                assertEquals(305, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

                // 2) 快速甩动向右拖出极限（+200dp）：每帧中栏 <= 325dp，右栏 >= 360dp
                val dragPastMax = dragDividerFrameByFrame(
                    density = density,
                    deltaDp = 200f,
                    steps = 6,
                    stepTimeMs = 12L,
                    pauseBeforeUpMs = 12L,
                    minValidMiddleDp = 220f,
                )
                dragPastMax.forEach { w ->
                    assertTrue("右推越界每帧中栏不得超 325dp，实际 ${w.middleDp}", w.middleDp <= 325.5f)
                    assertTrue("右推越界每帧右栏不得跌破 360dp，实际 ${w.rightDp}", w.rightDp >= 359.5f)
                }
                advanceFrames(12)
                val settledMax = measurePaneWidthsDp(density)
                assertInRange("右极限定位应为 325±1dp", settledMax.middleDp, 324f..326f)
                assertTrue("右极限右栏 >= 360dp", settledMax.rightDp >= 359.5f)

                // 3) 慢拖向左到自定义宽 235dp
                dragDividerFrameByFrame(
                    density = density,
                    deltaDp = -90f,
                    steps = 9,
                    stepTimeMs = 16L,
                    pauseBeforeUpMs = 150L,
                    minValidMiddleDp = 220f,
                )
                advanceFrames(8)
                val settled235 = measurePaneWidthsDp(density)
                assertInRange("应停在 235±1dp", settled235.middleDp, 234f..236f)
                assertEquals(235, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

                // 4) 慢拖入死区 [110, 220) 约 165dp 停顿松手 -> 逐帧弹回 220dp 并持久化 220
                val deadZoneFrames = dragDividerFrameByFrame(
                    density = density,
                    deltaDp = -70f,
                    steps = 7,
                    stepTimeMs = 16L,
                    pauseBeforeUpMs = 160L,
                    minValidMiddleDp = 0f,
                )
                deadZoneFrames.forEach { w ->
                    assertTrue("死区拖动期间右栏每帧 >= 360dp", w.rightDp >= 359.5f)
                }
                val reboundFrames = advanceFramesCollecting(35, density)
                reboundFrames.forEach { w ->
                    assertTrue("回弹动画每帧右栏 >= 360dp", w.rightDp >= 359.5f)
                }
                val settled220 = measurePaneWidthsDp(density)
                assertInRange("死区慢松手应弹回 220±1dp", settled220.middleDp, 219f..221f)
                assertEquals(220, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

                // 5) 快速向左甩动进 < 110dp -> 逐帧收起至 0dp，持久化 COLLAPSED 并清自定义宽
                dragDividerFrameByFrame(
                    density = density,
                    deltaDp = -170f,
                    steps = 5,
                    stepTimeMs = 12L,
                    pauseBeforeUpMs = 12L,
                    minValidMiddleDp = 0f,
                )
                val collapseFrames = advanceFramesCollecting(35, density)
                collapseFrames.forEach { w ->
                    assertTrue("收起动画每帧中栏 >= 0dp 且右栏 >= 360dp", w.middleDp >= -0.5f && w.rightDp >= 359.5f)
                }
                val collapsed = measurePaneWidthsDp(density)
                assertInRange("快速左甩应完全收起为 0dp", collapsed.middleDp, -0.5f..0.5f)
                assertInRange("收起后右栏占满 685dp", collapsed.rightDp, 684f..686f)
                assertEquals(PaneSplit.COLLAPSED, rig.recordingSettings.settings.value.paneSplitLandscape)
                assertNull(rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

                // 6) 从收起态 0dp 拖回展开到 255dp
                dragDividerFrameByFrame(
                    density = density,
                    deltaDp = 255f,
                    steps = 10,
                    stepTimeMs = 16L,
                    pauseBeforeUpMs = 150L,
                    minValidMiddleDp = 0f,
                )
                advanceFrames(10)
                val reopened = measurePaneWidthsDp(density)
                assertInRange("从 0dp 拖开应停在 255±1dp", reopened.middleDp, 254f..256f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }

            // 7) 清空右栏（hasDetailContent = false）：无障碍不含「收起列表」，且快速/慢速左拖每帧严格 >= 220dp
            composeRule.runOnUiThread { rig.hostViewModel.closeThread() }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("选一篇帖子开始阅读").fetchSemanticsNodes().isNotEmpty() }
            val dividerActions = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
                .fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
            assertFalse("空右栏严禁暴露「收起列表」", dividerActions.contains("收起列表"))
            assertTrue("空右栏应保留「默认宽度」", dividerActions.contains("默认宽度"))

            composeRule.mainClock.autoAdvance = false
            try {
                val emptyLeftFlick = dragDividerFrameByFrame(
                    density = density,
                    deltaDp = -200f,
                    steps = 6,
                    stepTimeMs = 12L,
                    pauseBeforeUpMs = 12L,
                    minValidMiddleDp = 220f,
                )
                emptyLeftFlick.forEach { w ->
                    assertTrue("空右栏快甩向左每帧中栏必须 >= 220dp，实际 ${w.middleDp}", w.middleDp >= 219.5f)
                    assertTrue("空右栏每帧右栏 >= 360dp，实际 ${w.rightDp}", w.rightDp >= 359.5f)
                }
                val emptySettle = advanceFramesCollecting(25, density)
                emptySettle.forEach { w ->
                    assertTrue("空右栏松手后每帧中栏必须 >= 220dp，实际 ${w.middleDp}", w.middleDp >= 219.5f)
                }
                assertInRange("空右栏左甩最终应停在 220±1dp", measurePaneWidthsDp(density).middleDp, 219f..221f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        }
    }

    @Test
    fun probe1b_frameByFrameDrag_933x696_and_1280x800_hardBounds() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }
            composeRule.waitForIdle()

            // 933x696: L=187, S=746, default=298, balanced=373, max=386
            assertInRange("933x696 默认中栏 298dp", measurePaneWidthsDp(density).middleDp, 297f..299f)
            composeRule.mainClock.autoAdvance = false
            try {
                // 拖至自定义 340dp
                dragDividerFrameByFrame(density, deltaDp = 42f, steps = 7, stepTimeMs = 16L, pauseBeforeUpMs = 150L, minValidMiddleDp = 220f)
                advanceFrames(10)
                assertInRange("933x696 停在 340±1dp", measurePaneWidthsDp(density).middleDp, 339f..341f)

                // 快速甩右超出 max(386dp)
                val flickRight = dragDividerFrameByFrame(density, deltaDp = 240f, steps = 6, stepTimeMs = 12L, pauseBeforeUpMs = 12L, minValidMiddleDp = 220f)
                flickRight.forEach { w ->
                    assertTrue("933x696 每帧中栏 <= 386dp", w.middleDp <= 386.5f)
                    assertTrue("933x696 每帧右栏 >= 360dp", w.rightDp >= 359.5f)
                }
                advanceFrames(10)
                assertInRange("933x696 右极限 386±1dp", measurePaneWidthsDp(density).middleDp, 385f..387f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }

            // 切至 1280x800: L=220, S=1060, default=380, balanced=480, max=700
            composeRule.runOnUiThread {
                windowSize.value = DpSize(1280.dp, 800.dp)
            }
            composeRule.waitForIdle()

            composeRule.mainClock.autoAdvance = false
            try {
                // 从 386dp 拖至自定义 550dp（高于 balanced 480）
                dragDividerFrameByFrame(density, deltaDp = 164f, steps = 10, stepTimeMs = 16L, pauseBeforeUpMs = 150L, minValidMiddleDp = 220f)
                advanceFrames(10)
                val at550 = measurePaneWidthsDp(density)
                assertInRange("1280x800 停在 550±1dp", at550.middleDp, 549f..551f)
                assertTrue("1280x800 右栏 >= 360dp", at550.rightDp >= 359.5f)

                // 右推超极限 -> clamp 到 700dp, 右栏 >= 360dp
                val maxFrames = dragDividerFrameByFrame(density, deltaDp = 280f, steps = 7, stepTimeMs = 12L, pauseBeforeUpMs = 12L, minValidMiddleDp = 220f)
                maxFrames.forEach { w ->
                    assertTrue("1280x800 每帧中栏 <= 700dp", w.middleDp <= 700.5f)
                    assertTrue("1280x800 每帧右栏 >= 360dp", w.rightDp >= 359.5f)
                }
                advanceFrames(10)
                assertInRange("1280x800 右极限 700±1dp", measurePaneWidthsDp(density).middleDp, 699f..701f)

                // 关帖后快甩左 -> 每帧仍 >= 220dp
                composeRule.mainClock.autoAdvance = true
                composeRule.runOnUiThread { rig.hostViewModel.closeThread() }
                composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("选一篇帖子开始阅读").fetchSemanticsNodes().isNotEmpty() }
                composeRule.mainClock.autoAdvance = false
                val emptyFrames = dragDividerFrameByFrame(density, deltaDp = -600f, steps = 8, stepTimeMs = 12L, pauseBeforeUpMs = 12L, minValidMiddleDp = 220f)
                emptyFrames.forEach { w ->
                    assertTrue("1280x800 空右栏每帧 >= 220dp", w.middleDp >= 219.5f)
                    assertTrue("1280x800 空右栏右栏 >= 360dp", w.rightDp >= 359.5f)
                }
                advanceFrames(15)
                assertInRange("1280x800 空右栏左极限 220±1dp", measurePaneWidthsDp(density).middleDp, 219f..221f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        }
    }

    @Test
    fun probe1c_midAnimationInterruption_and_sameFrameDownMoveUp() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(749.dp, 559.dp))
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }
            composeRule.waitForIdle()

            composeRule.mainClock.autoAdvance = false
            try {
                // A. 同帧 down -> move -> up（无帧间隔）：立即落至 274 + 40 = 314dp，不丢偏移、不回跳
                val startDividerX = currentDividerRootX(density)
                val centerY = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height * 0.5f
                composeRule.onRoot().performTouchInput {
                    down(Offset(startDividerX, centerY))
                    moveBy(Offset(40f * density, 0f))
                    up()
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.waitForIdle()
                val afterSameFrame = measurePaneWidthsDp(density)
                assertInRange("同帧 down->move->up 应立即到达 314±1dp", afterSameFrame.middleDp, 313f..315f)
                advanceFrames(10)
                assertInRange("同帧拖拽后不得弹回旧值", measurePaneWidthsDp(density).middleDp, 313f..315f)
                assertEquals(314, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

                // B. 松手动画中途再按下打断：先发起向左快甩触发收起动画，推进 2 帧后在动画途中重新按下右拖
                dragDividerFrameByFrame(
                    density = density,
                    deltaDp = -220f,
                    steps = 5,
                    stepTimeMs = 12L,
                    pauseBeforeUpMs = 12L,
                    minValidMiddleDp = 0f,
                )
                advanceFrames(2)
                val midFlight = measurePaneWidthsDp(density)
                assertTrue("动画中途应处于 (0, 220) 区间，实际 ${midFlight.middleDp}", midFlight.middleDp in 1f..219f)

                // 在当前实时的中栏右缘按下并立即横向越过 touchSlop 接管，再分帧右拖 +140dp
                val resumeX = currentDividerRootX(density)
                val firstStepDp = 20f
                val remainingSteps = 6
                val remainingStepDp = 120f / remainingSteps
                val interruptedFrames = mutableListOf<PaneWidths>()

                composeRule.onRoot().performTouchInput {
                    down(Offset(resumeX, centerY))
                    moveBy(Offset(firstStepDp * density, 0f), delayMillis = 1L)
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.waitForIdle()
                val firstInterrupted = measurePaneWidthsDp(density)
                interruptedFrames += firstInterrupted
                assertTrue("越过 touchSlop 接管帧不得闪回 0dp，实际 ${firstInterrupted.middleDp}（midFlight=${midFlight.middleDp}）", firstInterrupted.middleDp >= midFlight.middleDp - 4f)
                assertTrue("打断重拖右栏 >= 360dp，实际 ${firstInterrupted.rightDp}", firstInterrupted.rightDp >= 359.5f)

                repeat(remainingSteps) {
                    composeRule.onRoot().performTouchInput {
                        advanceEventTime(16L)
                        moveBy(Offset(remainingStepDp * density, 0f))
                    }
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.waitForIdle()
                    val w = measurePaneWidthsDp(density)
                    val prevW = interruptedFrames.last().middleDp
                    interruptedFrames += w
                    assertTrue("打断重拖必须连续向右跟手、不得回跳 0dp，prev=$prevW, cur=${w.middleDp}", w.middleDp >= prevW - 0.5f)
                    assertTrue("打断重拖右栏 >= 360dp，实际 ${w.rightDp}", w.rightDp >= 359.5f)
                }
                composeRule.onRoot().performTouchInput {
                    advanceEventTime(150L)
                    moveBy(Offset.Zero)
                    up()
                }
                advanceFrames(10)

                val expectedFinal = (midFlight.middleDp + 140f).coerceIn(220f, 325f)
                val finalWidths = measurePaneWidthsDp(density)
                assertInRange("打断后拖放应停在 ${expectedFinal}±3dp", finalWidths.middleDp, (expectedFinal - 3f)..(expectedFinal + 3f))
                assertFalse("被打断的收起动画不得写入 COLLAPSED", rig.recordingSettings.settings.value.paneSplitLandscape == PaneSplit.COLLAPSED)
                assertNotNull("被打断重拖放开后应写入自定义宽度", rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        }
    }

    @Test
    fun probe1d_dividerHitZonePassthrough_verticalScroll_moreMenu_and_drilldownBack() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(749.dp, 559.dp))
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }
            composeRule.waitForIdle()

            val dividerX = currentDividerRootX(density)
            val hitZoneLeft = dividerX - 24f * density
            val hitZoneRight = dividerX + 24f * density
            val beforeWidth = measurePaneWidthsDp(density).middleDp

            // 1. 确认「更多」按钮与 48dp 分隔线热区重叠，轻点照常弹出排序菜单且分栏宽不变
            val moreMatcher = hasContentDescription("更多") and hasAnyAncestor(hasPaneTitle("列表"))
            val moreBounds = composeRule.onNode(moreMatcher).fetchSemanticsNode().boundsInRoot
            assertTrue("「更多」按钮应落入分隔线 48dp 热区左侧重叠区", moreBounds.right >= hitZoneLeft)
            composeRule.onNode(moreMatcher).performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("按发帖排序").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("按发帖排序").assertIsDisplayed()
            assertInRange("轻点「更多」不得改动中栏宽", measurePaneWidthsDp(density).middleDp, beforeWidth - 0.5f..beforeWidth + 0.5f)
            // 关闭菜单
            composeRule.onNodeWithText("按回复排序").performClick()
            composeRule.waitForIdle()

            // 2. 在热区左侧（dividerX - 10dp）竖向滑动列表 -> 列表正常滚动，分栏宽不变
            val listBounds = composeRule.onNode(hasPaneTitle("列表")).fetchSemanticsNode().boundsInRoot
            val verticalX = dividerX - 10f * density
            assertTrue(verticalX in hitZoneLeft..hitZoneRight)
            val startY = listBounds.top + listBounds.height * 0.72f
            composeRule.onRoot().performTouchInput {
                down(Offset(verticalX, startY))
                repeat(8) {
                    advanceEventTime(16L)
                    moveBy(Offset(0f, -35f * density))
                }
                advanceEventTime(120L)
                moveBy(Offset.Zero)
                up()
            }
            composeRule.waitForIdle()
            val vRange = composeRule.onAllNodes(verticalScrollMatcher(), useUnmergedTree = true).onFirst()
                .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
            assertTrue("交界热区内竖滑必须滚动列表", vRange.value() > 0f)
            assertInRange("交界热区竖滑不得改动中栏宽", measurePaneWidthsDp(density).middleDp, beforeWidth - 0.5f..beforeWidth + 0.5f)

            // 3. 右栏压入下钻页使「返回」按钮贴在分隔线右侧热区内 -> 轻点「返回」正常返回且分栏宽不变
            composeRule.runOnUiThread {
                rig.hostViewModel.pushUserProfile("99", "ProbeUser")
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasContentDescription("返回")).fetchSemanticsNodes().isNotEmpty() }
            val backBounds = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
            assertTrue("下钻「返回」按钮应落入分隔线 48dp 热区右侧重叠区", backBounds.left <= hitZoneRight)
            composeRule.onNodeWithContentDescription("返回").performClick()
            composeRule.waitUntil(5_000) { rig.hostViewModel.state.value.detailDrilldownStack.isEmpty() }
            assertInRange("轻点「返回」不得改动中栏宽", measurePaneWidthsDp(density).middleDp, beforeWidth - 0.5f..beforeWidth + 0.5f)
        }
    }

    // ---- Probe 2: DataStore 冷流首帧零闪烁、旋转/折叠/窗口变化与无障碍/键盘切档 ----

    @Test
    fun probe2a_coldFlowDataStore_firstFrameZeroFlash_at300dp() {
        val file = File(tempFolder.newFolder(), "cold_flash.preferences_pb")
        val seedJob = SupervisorJob()
        val seedScope = CoroutineScope(seedJob)
        try {
            runBlocking {
                val ds = PreferenceDataStoreFactory.create(
                    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                    scope = seedScope,
                    produceFile = { file },
                )
                DataStoreSettingsRepository(ds).setPaneMiddleWidthLandscapeDp(300)
            }
        } finally {
            runBlocking { seedJob.cancelAndJoin() }
        }

        val coldJob = SupervisorJob()
        val coldScope = CoroutineScope(coldJob)
        val dsCold = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = coldScope,
            produceFile = { file },
        )
        val coldRepo = DataStoreSettingsRepository(dsCold)
        val rig = ProbeRig(settingsRepoOverride = coldRepo)
        val observedListWidthsDp = mutableListOf<Float>()
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        try {
            withWindowLayoutFlow(layoutFlow) {
                composeRule.mainClock.autoAdvance = false
                try {
                    composeRule.setContent {
                        density = LocalDensity.current.density
                        rig.RenderRoot(DpSize(933.dp, 696.dp))
                    }
                    // 在冷流到达及组合稳定前逐帧采集「列表」首次挂载起的实际布局宽度
                    repeat(30) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                        val listNodes = composeRule.onAllNodes(hasPaneTitle("列表")).fetchSemanticsNodes()
                        if (listNodes.isNotEmpty()) {
                            observedListWidthsDp += listNodes.first().boundsInRoot.width / density
                        }
                    }
                } finally {
                    composeRule.mainClock.autoAdvance = true
                }
                composeRule.waitUntil(5_000) { observedListWidthsDp.isNotEmpty() }
                assertTrue("冷流首帧及后续任意帧均不得出现默认宽 298dp 闪烁，实际轨迹=$observedListWidthsDp", observedListWidthsDp.none { abs(it - 298f) < 1.5f })
                assertTrue("首帧即应直接落位 300±1dp，实际=${observedListWidthsDp.first()}", observedListWidthsDp.first() in 299f..301f)
            }
        } finally {
            runBlocking { coldJob.cancelAndJoin() }
        }
    }

    @Test
    fun probe2b_drag300dp_rotation_foldUnfold_window933to1280_and_a11yBalancedClearsCustom() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }
            composeRule.waitForIdle()

            // 1. 在 933x696（横屏，默认 298dp）连续拖到 300dp? 稍等：拖 +42dp 到 340dp 或 +2dp?
            // 注意 298 -> 300 仅 2dp 小于 touchSlop，连续拖可先到 330 再回到 300，或直接一步拖到 +42dp 再回拉 -40dp 精准停在 300dp！
            dragDividerSlowly(density, deltaDp = 42f, steps = 8)
            dragDividerSlowly(density, deltaDp = -40f, steps = 8)
            composeRule.waitForIdle()
            assertInRange("933x696 拖后应停在 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)
            assertEquals(300, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

            // 2. 旋转到竖屏 696x933（L=64, S=632, default=256, max=272）
            composeRule.runOnUiThread { windowSize.value = DpSize(696.dp, 933.dp) }
            composeRule.waitForIdle()
            val portraitDefault = measurePaneWidthsDp(density)
            assertInRange("旋转竖屏应读竖屏设置（默认 256dp），不串用横屏 300dp", portraitDefault.middleDp, 255f..257f)
            assertTrue("竖屏右栏 >= 360dp", portraitDefault.rightDp >= 359.5f)

            // 竖屏拖到 238dp（256 - 18）
            dragDividerSlowly(density, deltaDp = -18f, steps = 6)
            composeRule.waitForIdle()
            assertInRange("竖屏自定义 238±1dp", measurePaneWidthsDp(density).middleDp, 237f..239f)
            assertEquals(238, rig.recordingSettings.settings.value.paneMiddleWidthPortraitDp)
            assertEquals(300, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

            // 3. 旋转回横屏 933x696 -> 恢复 300dp
            composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
            composeRule.waitForIdle()
            assertInRange("旋回横屏恢复 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)

            // 4. 半折铰链双栏 749x559（hinge 371..378）-> 展开回 749x559 与 933x696
            composeRule.runOnUiThread {
                windowSize.value = DpSize(749.dp, 559.dp)
                layoutFlow.value = verticalHingeLayoutInfo(371f, 378f, 559f, density, isSeparating = true)
            }
            composeRule.waitForIdle()
            val hingeWidths = measurePaneWidthsDp(density)
            assertInRange("铰链双栏左栏应紧贴铰链 371dp", hingeWidths.middleDp, 370f..372f)
            assertTrue("铰链双栏右栏 >= 360dp", hingeWidths.rightDp >= 359.5f)

            // 展开回到 749x559 紧凑三栏（L=64, S=685, max=325）-> 恢复横屏 300dp
            composeRule.runOnUiThread { layoutFlow.value = WindowLayoutInfo(emptyList()) }
            composeRule.waitForIdle()
            val unfold749 = measurePaneWidthsDp(density)
            assertInRange("铰链展开回 749x559 应恢复 300±1dp", unfold749.middleDp, 299f..301f)
            assertTrue("749x559 右栏 >= 360dp", unfold749.rightDp >= 359.5f)

            // 5. 折叠到单栏 411x891 再展开到竖屏 696x933 -> 恢复竖屏 238dp
            composeRule.runOnUiThread { windowSize.value = DpSize(411.dp, 891.dp) }
            composeRule.waitForIdle()
            composeRule.runOnUiThread { windowSize.value = DpSize(696.dp, 933.dp) }
            composeRule.waitForIdle()
            assertInRange("单栏展开回竖屏 696x933 恢复 238±1dp", measurePaneWidthsDp(density).middleDp, 237f..239f)

            // 6. 窗口 933x696 <-> 1280x800：恢复与钳制守双底线
            composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
            composeRule.waitForIdle()
            assertInRange("回到 933x696 恢复 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)

            composeRule.runOnUiThread { windowSize.value = DpSize(1280.dp, 800.dp) }
            composeRule.waitForIdle()
            val at1280From300 = measurePaneWidthsDp(density)
            assertInRange("933->1280 恢复 300±1dp", at1280From300.middleDp, 299f..301f)
            assertTrue("1280 下右栏 >= 360dp", at1280From300.rightDp >= 359.5f)

            // 在 1280x800 拖到 500dp，再缩窄回 933x696（max=386）-> 钳制至 386dp 守住右栏 >= 360dp，再扩回 1280x800 仍恢复 500dp
            dragDividerSlowly(density, deltaDp = 200f, steps = 10)
            composeRule.waitForIdle()
            assertInRange("1280x800 拖到 500±1dp", measurePaneWidthsDp(density).middleDp, 499f..501f)

            composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
            composeRule.waitForIdle()
            val clamped933 = measurePaneWidthsDp(density)
            assertInRange("1280(500dp)->933 缩窄应自动钳制至 386±1dp", clamped933.middleDp, 385f..387f)
            assertTrue("缩窄后右栏严守 >= 360dp", clamped933.rightDp >= 359.5f)

            composeRule.runOnUiThread { windowSize.value = DpSize(1280.dp, 800.dp) }
            composeRule.waitForIdle()
            assertInRange("再扩回 1280 仍恢复记住的 500±1dp", measurePaneWidthsDp(density).middleDp, 499f..501f)

            // 7. 回到 933x696 拖到自定义 350dp：方向左键就近切至「默认宽度」(298dp) 而非跳到「收起列表」
            composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
            composeRule.waitForIdle()
            // 先拖回 350dp（当前钳制在 386dp）
            dragDividerSlowly(density, deltaDp = -36f, steps = 6)
            composeRule.waitForIdle()
            assertInRange("应停在 350±1dp", measurePaneWidthsDp(density).middleDp, 349f..351f)
            val dividerStateDesc = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
                .fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
            assertTrue("自定义宽下 stateDescription 应体现自定义宽度，实际=$dividerStateDesc", dividerStateDesc.contains("350"))

            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).requestFocus()
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performKeyInput { pressKey(Key.DirectionLeft) }
            composeRule.waitForIdle()
            assertInRange("自定义 350dp 按左键应就近落到「默认宽度」298±1dp", measurePaneWidthsDp(density).middleDp, 297f..299f)
            assertNull("键盘切档后自定义宽度应被清除", rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

            // 8. 再次拖到自定义 300dp -> 无障碍触发「均衡」-> 切至 373dp 并清除自定义宽度（扩到 1280 变 480dp 佐证未残留 300dp）
            dragDividerSlowly(density, deltaDp = 42f, steps = 8)
            dragDividerSlowly(density, deltaDp = -40f, steps = 8)
            composeRule.waitForIdle()
            assertEquals(300, rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)

            val balancedAction = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
                .fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
                ?.firstOrNull { it.label == "均衡" }
            assertNotNull("应存在「均衡」无障碍动作", balancedAction)
            composeRule.runOnUiThread { assertTrue(balancedAction!!.action()) }
            composeRule.waitForIdle()
            assertInRange("「均衡」动作后 933x696 应到达 373±1dp", measurePaneWidthsDp(density).middleDp, 372f..374f)
            assertNull("无障碍「均衡」后自定义宽度必须清除为 null", rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)
            assertEquals(PaneSplit.BALANCED, rig.recordingSettings.settings.value.paneSplitLandscape)

            composeRule.runOnUiThread { windowSize.value = DpSize(1280.dp, 800.dp) }
            composeRule.waitForIdle()
            assertInRange("清除自定义宽后扩到 1280 应按 BALANCED 渲染 480±1dp", measurePaneWidthsDp(density).middleDp, 479f..481f)

            // 9. 自定义宽下点击「默认宽度」不被过滤吞掉
            dragDividerSlowly(density, deltaDp = -235f, steps = 10)
            composeRule.waitForIdle()
            assertInRange("应停在 245±2dp", measurePaneWidthsDp(density).middleDp, 243f..247f)
            val defaultAction = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
                .fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions)
                ?.firstOrNull { it.label == "默认宽度" }
            assertNotNull("应存在「默认宽度」无障碍动作", defaultAction)
            composeRule.runOnUiThread { assertTrue(defaultAction!!.action()) }
            composeRule.waitForIdle()
            assertInRange("「默认宽度」动作应复位到 380±1dp", measurePaneWidthsDp(density).middleDp, 379f..381f)
            assertNull("「默认宽度」复位后自定义宽应为 null", rig.recordingSettings.settings.value.paneMiddleWidthLandscapeDp)
        }
    }

    @Test
    fun probe2c_midAnimationLeaveThreePaneAndShrinkToSinglePane_consistentWithDataStoreAndFloors() {
        val file = File(tempFolder.newFolder(), "mid_anim_leave_shrink.preferences_pb")
        val dsJob = SupervisorJob()
        val dsScope = CoroutineScope(dsJob + Dispatchers.IO)
        val ds = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = dsScope,
            produceFile = { file },
        )
        val dsRepo = DataStoreSettingsRepository(ds)
        runBlocking { dsRepo.setPaneMiddleWidthLandscapeDp(300) }
        val rig = ProbeRig(settingsRepoOverride = dsRepo)
        val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        fun expectedLandscapeWidthDp(settings: AppSettings, hasDetail: Boolean): Float {
            val layout = calculateShellPaneLayout(933f, 696f, hasDetailContent = hasDetail)
            return resolveEffectiveMiddlePaneWidthDp(
                paneLayout = layout,
                hasDetailContent = hasDetail,
                persistedSplit = settings.paneSplitLandscape,
                persistedMiddleWidthDp = settings.paneMiddleWidthLandscapeDp,
            ).toFloat()
        }

        fun assertConsistentAndValid(contextLabel: String) {
            val persisted = runBlocking { dsRepo.settings.first() }
            val hasDetail = rig.hostViewModel.state.value.hasDetailContent
            val expectedDp = expectedLandscapeWidthDp(persisted, hasDetail)
            val actual = measurePaneWidthsDp(density)
            assertTrue(
                "$contextLabel：实测中栏宽(${actual.middleDp}dp)必须与 DataStore 一致（期望 ${expectedDp}dp，settings=$persisted）",
                abs(actual.middleDp - expectedDp) <= 1.5f,
            )
            assertTrue(
                "$contextLabel：中栏不得停在死区（>=220dp 或已折叠 0dp），实际=${actual.middleDp}",
                actual.middleDp <= 0.5f || actual.middleDp >= SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP - 0.5f,
            )
            assertTrue("$contextLabel：右栏必须 >= 360dp，实际=${actual.rightDp}", actual.rightDp >= SHELL_RIGHT_PANE_MIN_WIDTH_DP - 0.5f)
            assertNull("$contextLabel：横屏操作不得污染竖屏自定义宽", persisted.paneMiddleWidthPortraitDp)
            assertEquals("$contextLabel：横屏操作不得污染竖屏分栏档位", PaneSplit.DEFAULT, persisted.paneSplitPortrait)
        }

        try {
            withWindowLayoutFlow(layoutFlow) {
                composeRule.mainClock.autoAdvance = false
                try {
                    composeRule.setContent {
                        density = LocalDensity.current.density
                        rig.RenderRoot(windowSize.value)
                    }
                    repeat(15) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                        if (composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty()) return@repeat
                    }
                    composeRule.onNodeWithText("测试帖子标题 1001").performClick()
                    repeat(10) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertInRange("初始应渲染为 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)

                    // 1a. 死区回弹动画中途离开三栏版块（切往设置页并等待退场完成后返回论坛）
                    val midFlight1 = dragDividerFrameByFrame(density, deltaDp = -145f, steps = 6, stepTimeMs = 16L, pauseBeforeUpMs = 150L, minValidMiddleDp = 140f)
                    assertTrue("松手后动画应处于死区飞行态，轨迹=${midFlight1.map { it.middleDp }}", midFlight1.last().middleDp < 218f)
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.waitForIdle()

                    composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).performClick()
                    repeat(60) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertEquals(ShellDestination.Mine, rig.hostViewModel.state.value.selectedDestination)

                    composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
                    repeat(60) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertConsistentAndValid("离开三栏到设置页再回来")

                    // 1b. 重新打开帖子并重置 300dp，死区动画中途仅离开 3 帧（退场过渡中）立刻切回论坛
                    composeRule.onNodeWithText("测试帖子标题 1001").performClick()
                    runBlocking {
                        dsRepo.setPaneSplitLandscape(PaneSplit.DEFAULT)
                        dsRepo.setPaneMiddleWidthLandscapeDp(300)
                    }
                    repeat(10) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertInRange("1b 重置后应回到 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)
                    val midFlight1b = dragDividerFrameByFrame(density, deltaDp = -145f, steps = 6, stepTimeMs = 16L, pauseBeforeUpMs = 150L, minValidMiddleDp = 140f)
                    assertTrue("1b 松手后动画应处于死区飞行态，轨迹=${midFlight1b.map { it.middleDp }}", midFlight1b.last().middleDp < 218f)
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.waitForIdle()
                    composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).performClick()
                    repeat(3) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
                    repeat(70) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertConsistentAndValid("退场过渡中途闪离到设置再切回")

                    // 2. 重新打开帖子并重置 300dp，死区回弹动画中途短暂缩到单栏 411x891（3 帧）再扩回 933x696 并跑完 1s
                    composeRule.onNodeWithText("测试帖子标题 1001").performClick()
                    runBlocking {
                        dsRepo.setPaneSplitLandscape(PaneSplit.DEFAULT)
                        dsRepo.setPaneMiddleWidthLandscapeDp(300)
                    }
                    repeat(10) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertInRange("重置后应回到 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)

                    val midFlight2 = dragDividerFrameByFrame(density, deltaDp = -145f, steps = 6, stepTimeMs = 16L, pauseBeforeUpMs = 150L, minValidMiddleDp = 140f)
                    assertTrue("第二次松手后动画应处于死区飞行态，轨迹=${midFlight2.map { it.middleDp }}", midFlight2.last().middleDp < 218f)
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.waitForIdle()

                    composeRule.runOnUiThread { windowSize.value = DpSize(411.dp, 891.dp) }
                    repeat(3) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertTrue("单栏状态下不得渲染三栏分割线", composeRule.onAllNodes(hasTestTag(HiShellTestTags.PaneDivider)).fetchSemanticsNodes().isEmpty())

                    composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
                    repeat(70) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertConsistentAndValid("死区动画中途缩单栏再迅速回三栏")

                    // 3. 折叠动画（<110dp）中途缩到单栏并长驻跑完动画周期（1s），再扩回三栏 933x696
                    runBlocking {
                        dsRepo.setPaneSplitLandscape(PaneSplit.DEFAULT)
                        dsRepo.setPaneMiddleWidthLandscapeDp(300)
                    }
                    repeat(10) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertInRange("第三次重置应回到 300±1dp", measurePaneWidthsDp(density).middleDp, 299f..301f)

                    val midFlight3 = dragDividerFrameByFrame(density, deltaDp = -230f, steps = 8, stepTimeMs = 16L, pauseBeforeUpMs = 150L, minValidMiddleDp = 60f)
                    assertTrue("第三次松手后动画应处于折叠区飞行态，轨迹=${midFlight3.map { it.middleDp }}", midFlight3.last().middleDp < 110f)
                    composeRule.mainClock.advanceTimeByFrame()
                    composeRule.waitForIdle()

                    composeRule.runOnUiThread { windowSize.value = DpSize(411.dp, 891.dp) }
                    repeat(70) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
                    repeat(30) {
                        composeRule.mainClock.advanceTimeByFrame()
                        composeRule.waitForIdle()
                    }
                    assertConsistentAndValid("折叠动画中途缩单栏驻留再回三栏")
                } finally {
                    composeRule.mainClock.autoAdvance = true
                }
            }
        } finally {
            runBlocking { dsJob.cancelAndJoin() }
        }
    }

    // ---- Probe 3: 论坛重选全形态、MockWebServer 请求批上限、返回/旋转无重放 ----

    @Test
    fun probe3a_bottomPill_411x891_mockWebServer_reselectSemanticsAndNoReplay() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(context)
        val database = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val server = MockWebServer()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var clientToClose: OkHttpClient? = null
        val requestedTargets = CopyOnWriteArrayList<String>()
        val refreshCount = AtomicInteger(0)

        val pendingRefreshGate = AtomicReference<CountDownLatch?>(null)
        val refreshEnteredLatch = AtomicReference<CountDownLatch?>(null)

        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val target = request.target
                    requestedTargets += target
                    val seq = refreshCount.incrementAndGet()
                    if (seq > 1) {
                        refreshEnteredLatch.get()?.countDown()
                        pendingRefreshGate.get()?.await(5, TimeUnit.SECONDS)
                    }
                    val fid = Regex("fid=(\\d+)").find(target)?.groupValues?.get(1)?.toIntOrNull() ?: 2
                    val rows = (1..60).map { idx ->
                        val tid = 1000 + idx
                        syntheticRowHtml(fid = fid, tid = tid, title = "MWS帖子标题 $tid")
                    }
                    return gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = 1, lastPage = 3))
                }
            }
            server.start()

            val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
            val clockMs = AtomicLong(1_000L)
            val settingsRepo = RecordingSettingsRepository(AppSettings(forumServer = serverUrl))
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
            val realThreadListRepo = DefaultThreadListRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = ProbeBlacklistRepository(),
                browseHistoryDao = database.browseHistoryDao(),
                notifyRepository = ProbeNotifyRepository(),
            )
            val detailRepo = OfflineThreadDetailRepository()
            val hostVm = NextAppHostViewModel(settingsRepo, detailRepo, null, null, 1, clockMs = { clockMs.get() })
            val forumVm = ForumViewModel(realThreadListRepo, ProbeSinglePageSearchRepository(), settingsRepo, authRepo, gateway, todayProvider = { LocalDate.of(2026, 11, 25) })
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

            val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
            var backDispatcher: OnBackPressedDispatcher? = null
            val restorationTester = StateRestorationTester(composeRule)
            val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

            withWindowLayoutFlow(layoutFlow) {
                restorationTester.setContent {
                    val bd = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                    DisposableEffect(bd) {
                        backDispatcher = bd
                        onDispose {}
                    }
                    Box(Modifier.size(windowSize.value)) {
                        MultiPaneResizableWindowHost(windowSize.value) {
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
                    }
                }

                waitUntilLooped { composeRule.onAllNodesWithText("MWS帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
                val baseReqCount = server.requestCount
                assertEquals("首屏应精确发 1 次网络请求", 1, baseReqCount)

                // 1) 单击已选中的底栏「论坛」-> 回顶，0 请求
                scrollForumListToItem(15)
                assertTrue("滚动后应离开顶部", readFirstListScrollIndex() >= 10)
                clockMs.set(2_000L)
                tapBottomPillForum()
                waitUntilLooped { readFirstListScrollIndex() == 0 && !forumVm.uiState.value.isRefreshing }
                assertEquals("单击回顶网络增量必须为 0", baseReqCount, server.requestCount)

                // 2) 间隔 > 400ms 两次点击 -> 两次都仅回顶，0 请求
                scrollForumListToItem(15)
                clockMs.set(3_000L)
                tapBottomPillForum()
                waitUntilLooped { readFirstListScrollIndex() == 0 }
                scrollForumListToItem(12)
                clockMs.set(3_450L) // +450ms > 400ms
                tapBottomPillForum()
                waitUntilLooped { readFirstListScrollIndex() == 0 }
                assertEquals("间隔 > 400ms 两击网络增量必须为 0", baseReqCount, server.requestCount)

                // 3) <= 400ms 双击 -> 回顶并刷新，严格 <= 1 批请求
                scrollForumListToItem(15)
                val beforeDoubleTap = server.requestCount
                clockMs.set(5_000L)
                tapBottomPillForum()
                waitUntilLooped { readFirstListScrollIndex() == 0 }
                clockMs.set(5_320L) // +320ms <= 400ms
                tapBottomPillForum()
                try {
                    waitUntilLooped { server.requestCount >= beforeDoubleTap + 1 && !forumVm.uiState.value.isRefreshing }
                } catch (e: Throwable) {
                    throw AssertionError(
                        "probe3a step3 timeout: before=$beforeDoubleTap, now=${server.requestCount}, targets=$requestedTargets, uiState=${forumVm.uiState.value}, hostState=${hostVm.state.value}",
                        e,
                    )
                }
                assertEquals("双击只能发 1 批刷新请求，targets=$requestedTargets", beforeDoubleTap + 1, server.requestCount)

                // 4) 三连击（<= 400ms）-> 仍只发 1 批刷新请求
                scrollForumListToItem(15)
                val beforeTripleTap = server.requestCount
                clockMs.set(7_000L)
                tapBottomPillForum()
                clockMs.set(7_150L)
                tapBottomPillForum()
                clockMs.set(7_300L)
                tapBottomPillForum()
                waitUntilLooped { server.requestCount >= beforeTripleTap + 1 && !forumVm.uiState.value.isRefreshing }
                composeRule.waitForIdle()
                assertEquals("三连击不得发第 2 批刷新", beforeTripleTap + 1, server.requestCount)

                // 5) 刷新进行中再次双击 -> 不并发第 2 批请求
                scrollForumListToItem(15)
                val beforeInFlight = server.requestCount
                val gate = CountDownLatch(1)
                val entered = CountDownLatch(1)
                pendingRefreshGate.set(gate)
                refreshEnteredLatch.set(entered)
                clockMs.set(9_000L)
                tapBottomPillForum()
                clockMs.set(9_200L)
                tapBottomPillForum()
                waitUntilLooped { entered.count == 0L && forumVm.uiState.value.isRefreshing }
                // 刷新进行中再双击
                clockMs.set(9_300L)
                tapBottomPillForum()
                clockMs.set(9_450L)
                tapBottomPillForum()
                composeRule.waitForIdle()
                assertEquals("刷新进行中双击不得发第 2 批并发请求", beforeInFlight + 1, server.requestCount)
                gate.countDown()
                pendingRefreshGate.set(null)
                refreshEnteredLatch.set(null)
                waitUntilLooped { !forumVm.uiState.value.isRefreshing }
                composeRule.waitForIdle()
                assertEquals("放行后总请求仍严格为 +1", beforeInFlight + 1, server.requestCount)

                // 6) 底栏横向拖出到「消息」再拖回「论坛」取消 -> 不触发回顶也不刷新
                scrollForumListToItem(15)
                val beforeDragCancel = server.requestCount
                val scrollBeforeCancel = readFirstListScrollIndex()
                val pillForumBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).fetchSemanticsNode().boundsInRoot
                val pillMsgBounds = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).fetchSemanticsNode().boundsInRoot
                clockMs.set(11_000L)
                composeRule.onRoot().performTouchInput {
                    down(pillForumBounds.center)
                    moveTo(pillMsgBounds.center)
                    advanceEventTime(32L)
                    moveTo(pillForumBounds.center)
                    advanceEventTime(32L)
                    up()
                }
                composeRule.waitForIdle()
                assertTrue("底栏拖出再拖回取消不得触发回顶", readFirstListScrollIndex() >= scrollBeforeCancel - 1)
                assertEquals("底栏拖回取消网络增量为 0", beforeDragCancel, server.requestCount)

                // 7) 双击刷新后滚到第 15 条 -> 进帖再系统返回键 & 旋转重建 -> 停在第 15 条，不重放回顶或刷新
                val beforeBackAndRotate = server.requestCount
                val targetIndexBeforeEnter = readFirstListScrollIndex()
                assertTrue("应停在中段位置，实际 $targetIndexBeforeEnter", targetIndexBeforeEnter >= 10)
                composeRule.onNodeWithText("MWS帖子标题 1016").performClick()
                waitUntilLooped { composeRule.onAllNodesWithText("帖子 1016 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }

                composeRule.runOnUiThread { requireNotNull(backDispatcher).onBackPressed() }
                waitUntilLooped { composeRule.onAllNodesWithText("MWS帖子标题 1016").fetchSemanticsNodes().isNotEmpty() }
                composeRule.waitForIdle()
                assertTrue("返回键回列表后应保持中段滚动位（不重放回顶），实际=${readFirstListScrollIndex()}", readFirstListScrollIndex() >= 10)
                assertEquals("返回键后网络请求增量必须为 0", beforeBackAndRotate, server.requestCount)

                // 模拟配置变更旋转重建（状态恢复 + 窗口横竖切换）
                windowSize.value = DpSize(891.dp, 411.dp)
                composeRule.waitForIdle()
                windowSize.value = DpSize(411.dp, 891.dp)
                composeRule.waitForIdle()
                restorationTester.emulateSavedInstanceStateRestore()
                composeRule.waitForIdle()
                assertTrue("重建恢复后应保持中段滚动位（不重放回顶），实际=${readFirstListScrollIndex()}", readFirstListScrollIndex() >= 10)
                assertEquals("重建恢复后网络请求增量必须为 0", beforeBackAndRotate, server.requestCount)

                // 8) 单栏有帖态触发「论坛」重选 -> 先关详情回列表保滚动位、0 请求、清双击窗口
                composeRule.onNodeWithText("MWS帖子标题 1016").performClick()
                waitUntilLooped { hostVm.state.value.selectedThread?.tid == "1016" }
                clockMs.set(13_000L)
                composeRule.runOnUiThread { hostVm.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane) }
                waitUntilLooped { hostVm.state.value.selectedThread == null && composeRule.onAllNodesWithText("MWS帖子标题 1016").fetchSemanticsNodes().isNotEmpty() }
                assertTrue("单栏有帖重选回列表应保原滚动位，实际=${readFirstListScrollIndex()}", readFirstListScrollIndex() >= 10)
                assertEquals("单栏有帖重选关闭详情网络增量必须为 0", beforeBackAndRotate, server.requestCount)

                // 上一次关闭详情已清空双击窗口：<=400ms 内再次点击仅回顶不刷新
                clockMs.set(13_200L)
                tapBottomPillForum()
                waitUntilLooped { readFirstListScrollIndex() == 0 }
                assertEquals("关闭详情后的首击只回顶不刷新", beforeBackAndRotate, server.requestCount)
            }
        } finally {
            pendingRefreshGate.get()?.countDown()
            composeRule.runOnUiThread { shadowOf(Looper.getMainLooper()).idle() }
            scope.cancel()
            clientToClose?.dispatcher?.executorService?.shutdown()
            clientToClose?.connectionPool?.evictAll()
            server.close()
            database.close()
        }
    }

    @Test
    fun probe3b_sidebarSinglePane_640x1024_withThreadOpen_returnsToListPreservingScroll() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(640.dp, 1024.dp))
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            val initialCalls = rig.offlineThreadListRepo.refreshCalls.get()

            // 滚动到第 15 条并进帖（640dp 图标轨单栏：详情覆盖列表，左 64dp 图标轨常驻）
            scrollForumListToItem(15)
            val scrolledIdx = readFirstListScrollIndex()
            assertTrue(scrolledIdx >= 10)
            composeRule.onNodeWithText("测试帖子标题 1016").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1016 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }

            // 1. 直接点击 64dp 图标轨当前版块 -> 关闭详情回到列表原滚动位，0 请求
            rig.clockMs.set(2_000L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitUntil(5_000) { rig.hostViewModel.state.value.selectedThread == null && composeRule.onAllNodesWithText("测试帖子标题 1016").fetchSemanticsNodes().isNotEmpty() }
            assertEquals("640dp 图标轨重选关闭详情应保原滚动位", scrolledIdx, readFirstListScrollIndex())
            assertEquals("关闭详情网络增量应为 0", initialCalls, rig.offlineThreadListRepo.refreshCalls.get())

            // 2. 紧接 <= 400ms 再点一次：因上次关闭详情已清空时间戳，这次仅回顶（0 请求），再点一次才刷新（1 批）
            rig.clockMs.set(2_200L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitUntil(5_000) { readFirstListScrollIndex() == 0 }
            assertEquals("清窗后首击仅回顶 0 请求", initialCalls, rig.offlineThreadListRepo.refreshCalls.get())

            rig.clockMs.set(2_450L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitUntil(5_000) { rig.offlineThreadListRepo.refreshCalls.get() == initialCalls + 1 }

            // 3. 240dp 模态浮层抽屉内重选也生效：进帖 -> 展开 240dp 浮层 -> 点当前版块 -> 收起抽屉并关详情回原滚动位
            scrollForumListToItem(15)
            val idxBeforeModal = readFirstListScrollIndex()
            val afterFirstRefresh = rig.offlineThreadListRepo.refreshCalls.get()
            composeRule.onNodeWithText("测试帖子标题 1016").performClick()
            composeRule.waitUntil(5_000) { rig.hostViewModel.state.value.selectedThread?.tid == "1016" }

            composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag(HiShellTestTags.SidebarModalDrawer)).fetchSemanticsNodes().isNotEmpty() }
            rig.clockMs.set(5_000L)
            composeRule.onNode(
                hasTestTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))) and
                    hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer)),
            ).performClick()
            composeRule.waitUntil(5_000) {
                rig.hostViewModel.state.value.selectedThread == null &&
                    composeRule.onAllNodes(hasTestTag(HiShellTestTags.SidebarModalDrawer)).fetchSemanticsNodes().isEmpty()
            }
            assertEquals("240dp 浮层重选关闭详情应保原滚动位", idxBeforeModal, readFirstListScrollIndex())
            assertEquals("240dp 浮层关闭详情 0 请求", afterFirstRefresh, rig.offlineThreadListRepo.refreshCalls.get())
        }
    }

    @Test
    fun probe3c_hingeTwoPane_749x559_withThreadOpen_closesRightPanePreservingScroll() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(749.dp, 559.dp))
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                val d = LocalDensity.current.density
                layoutFlow.value = verticalHingeLayoutInfo(371f, 378f, 559f, d, isSeparating = true)
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag(HiShellTestTags.CompactPill).assertIsDisplayed()
            val baseCalls = rig.offlineThreadListRepo.refreshCalls.get()

            // 左栏滚至第 15 条并点击打开右栏帖子
            scrollForumListToItem(15)
            val savedScrollIdx = readFirstListScrollIndex()
            assertTrue(savedScrollIdx >= 10)
            composeRule.onNodeWithText("测试帖子标题 1016").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1016 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }

            // 1. 铰链双栏右栏有帖时点紧凑胶囊「论坛」-> 关闭右栏回到空占位，左栏保持原滚动位，0 请求
            rig.clockMs.set(2_000L)
            tapCompactPillForum()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("选一篇帖子开始阅读").fetchSemanticsNodes().isNotEmpty() }
            assertNull(rig.hostViewModel.state.value.selectedThread)
            assertEquals("铰链双栏关右栏时左栏列表滚动位不得重置", savedScrollIdx, readFirstListScrollIndex())
            assertEquals("铰链双栏关闭右栏 0 请求", baseCalls, rig.offlineThreadListRepo.refreshCalls.get())

            // 2. 紧接 <= 400ms 再点：清窗后首击仅回顶，0 请求
            rig.clockMs.set(2_200L)
            tapCompactPillForum()
            composeRule.waitUntil(5_000) { readFirstListScrollIndex() == 0 }
            assertEquals("清窗后首击回顶 0 请求", baseCalls, rig.offlineThreadListRepo.refreshCalls.get())

            // 3. <= 400ms 再点：回顶并刷新 1 批
            rig.clockMs.set(2_450L)
            tapCompactPillForum()
            composeRule.waitUntil(5_000) { rig.offlineThreadListRepo.refreshCalls.get() == baseCalls + 1 }

            // 4. 三连击不再发第 2 批
            rig.clockMs.set(2_600L)
            tapCompactPillForum()
            composeRule.waitForIdle()
            assertEquals("三连击不发第 2 批", baseCalls + 1, rig.offlineThreadListRepo.refreshCalls.get())
        }
    }

    @Test
    fun probe3d_threePaneSidebar_749x559_and_933x696_reselectKeepsRightPaneAndTodayNewAndClearsOnSwitch() {
        val rig = ProbeRig()
        val windowSize = mutableStateOf(DpSize(749.dp, 559.dp))
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                rig.RenderRoot(windowSize.value)
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("测试帖子标题 1001").fetchSemanticsNodes().isNotEmpty() }
            val baseForumCalls = rig.offlineThreadListRepo.refreshCalls.get()

            // 先滚动到第 15 条并打开帖子在右栏常驻
            scrollForumListToItem(15)
            composeRule.onNodeWithText("测试帖子标题 1016").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("帖子 1016 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNodes().isNotEmpty() }

            // 1. 749x559 折叠图标轨：单击当前版块 -> 回顶、右栏帖子常驻不被关闭、0 刷新
            rig.clockMs.set(2_000L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitUntil(5_000) { readFirstListScrollIndex() == 0 }
            assertEquals("三栏重选不得关闭右栏帖子", "1016", rig.hostViewModel.state.value.selectedThread?.tid)
            assertEquals("三栏单击 0 刷新", baseForumCalls, rig.offlineThreadListRepo.refreshCalls.get())

            // 双击刷新（<= 400ms）+ 三连击不重发，右栏帖子仍常驻
            scrollForumListToItem(15)
            rig.clockMs.set(4_000L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitUntil(5_000) { readFirstListScrollIndex() == 0 }
            rig.clockMs.set(4_250L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitUntil(5_000) { rig.offlineThreadListRepo.refreshCalls.get() == baseForumCalls + 1 }
            rig.clockMs.set(4_380L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
            composeRule.waitForIdle()
            assertEquals("三栏三连击只发 1 批刷新", baseForumCalls + 1, rig.offlineThreadListRepo.refreshCalls.get())
            assertEquals("三栏双击后右栏帖子依然保留", "1016", rig.hostViewModel.state.value.selectedThread?.tid)

            // 2. 切到 933x696 展开侧栏，校验「今日新帖」重选 & 跨目的地切换清空双击窗
            composeRule.runOnUiThread { windowSize.value = DpSize(933.dp, 696.dp) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("今日新帖测试标题 9001").fetchSemanticsNodes().isNotEmpty() }
            val baseTodayNewCalls = rig.searchRepo.newPostsCalls.get()

            // 今日新帖单击 0 刷新，双击 <= 400ms 发 1 批
            rig.clockMs.set(6_000L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            composeRule.waitForIdle()
            assertEquals("今日新帖单击 0 刷新", baseTodayNewCalls, rig.searchRepo.newPostsCalls.get())

            rig.clockMs.set(6_300L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            composeRule.waitUntil(5_000) { rig.searchRepo.newPostsCalls.get() == baseTodayNewCalls + 1 }

            // 切换目的地后 400ms 内切回再点 -> 不得误触发双击刷新
            val callsBeforeSwitch = rig.searchRepo.newPostsCalls.get()
            rig.clockMs.set(8_000L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            composeRule.waitForIdle()
            rig.clockMs.set(8_100L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms)).performClick()
            composeRule.waitForIdle()
            rig.clockMs.set(8_200L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            composeRule.waitForIdle()
            assertEquals("切往消息再切回（<= 400ms）不得刷新", callsBeforeSwitch, rig.searchRepo.newPostsCalls.get())
            rig.clockMs.set(8_300L)
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
            composeRule.waitForIdle()
            assertEquals("切回后首次重选只算第 1 击，不刷新", callsBeforeSwitch, rig.searchRepo.newPostsCalls.get())
        }
    }

    // ---- Probe 4: 220dp 中栏 × 30sp（STEP_10）× 系统字体 1.3f ----

    @Test
    fun probe4_middlePane220dp_30sp_fontScale1_3_noClipOrOverlap() {
        val rig = ProbeRig(
            initialSettings = AppSettings(
                fontStep = AppSettings.MAX_FONT_STEP, // STEP_10 = 30sp
                paneMiddleWidthLandscapeDp = 220,
            ),
            richSampleContent = true,
        )
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(DpSize(749.dp, 559.dp), fontScaleOverride = 1.3f)
            }
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("折腾折叠屏客户端：三栏阅读与实时液态玻璃深度体验").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // 1. 确认中栏实际宽为 220dp
            val listPaneBounds = composeRule.onNode(hasPaneTitle("列表")).fetchSemanticsNode().boundsInRoot
            val listWidthDp = listPaneBounds.width / density
            assertInRange("中栏必须严格渲染在 220±1dp", listWidthDp, 219f..221f)

            // 2. 检查顶栏（Discovery、发新帖、更多）不重叠、不超出中栏、不垂直裁切
            val listPaneMatcher = hasAnyAncestor(hasPaneTitle("列表"))
            val topBarTitleNode = composeRule.onNode(hasText("Discovery") and listPaneMatcher, useUnmergedTree = true).fetchSemanticsNode()
            val newThreadBounds = composeRule.onNode(hasContentDescription("发新帖") and listPaneMatcher).fetchSemanticsNode().boundsInRoot
            val moreBounds = composeRule.onNode(hasContentDescription("更多") and listPaneMatcher).fetchSemanticsNode().boundsInRoot

            assertTrue("顶栏标题必须在中栏左右边界内", topBarTitleNode.boundsInRoot.left >= listPaneBounds.left - 1f)
            assertTrue("顶栏标题不得与「发新帖」重叠", topBarTitleNode.boundsInRoot.right <= newThreadBounds.left + 1f)
            assertTrue("「发新帖」与「更多」不得重叠", newThreadBounds.right <= moreBounds.left + 1f)
            assertTrue("「更多」不得超出 220dp 中栏右界", moreBounds.right <= listPaneBounds.right + 1f)
            assertTrue("顶栏按钮高度 >= 48dp", newThreadBounds.height / density >= 47.5f && moreBounds.height / density >= 47.5f)
            assertNoTextVerticalClip(composeRule.onNode(hasText("Discovery") and listPaneMatcher, useUnmergedTree = true))

            // 3. 选中第 1 行并在未选中行 + 选中行共同验证：标题行、元信息行（作者、回复数、时间）不裁切不重叠
            composeRule.onNodeWithText("折腾折叠屏客户端：三栏阅读与实时液态玻璃深度体验").performClick()
            composeRule.waitUntil(5_000) { rig.hostViewModel.state.value.selectedThread?.tid == "1001" }
            composeRule.waitForIdle()

            // 第 1 行（已选中，含长标题/分类）
            verifyRowGeometry(
                listPaneBounds = listPaneBounds,
                density = density,
                titleText = "折腾折叠屏客户端：三栏阅读与实时液态玻璃深度体验",
                authorMetaText = "linus_hi · 技术",
                replyText = "68",
                timeText = "2 分钟前",
            )
            // 第 2 行（未选中）
            verifyRowGeometry(
                listPaneBounds = listPaneBounds,
                density = density,
                titleText = "入手一台二手便携墨水屏做随身书单记录，聊聊一周感受",
                authorMetaText = "eink_fan · 分享",
                replyText = "42",
                timeText = "12 分钟前",
            )
            // 滚动到第 6 行（未选中，含投票+分类），验证不重叠、不裁切
            scrollForumListToItem(5)
            verifyRowGeometry(
                listPaneBounds = listPaneBounds,
                density = density,
                titleText = "请教：Android 16 折叠屏半折铰链态窗口分栏的最佳实践",
                authorMetaText = "compose_dev · 投票 · 求助",
                replyText = "37",
                timeText = "5 小时前",
            )
        }
    }

    @Test
    fun probe4b_middlePane220dp_30sp_fontScale1_3_longStickyCrossYearStress() {
        val stressRepo = object : ThreadListRepository {
            private val state = MutableStateFlow(ThreadListLoadState(query = ThreadListQuery(2)))
            override suspend fun loadPage(
                query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
            ) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

            override suspend fun refresh(
                query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
            ): ThreadListLoadResult {
                val summary = ThreadSummary(
                    tid = "7701",
                    title = "超长置顶适老化标题测试：在极窄二二零像素宽度下验证三十字号与一点三倍系统缩放",
                    titleColor = null,
                    typeName = "讨论",
                    isSticky = true,
                    isNew = true,
                    isPoll = true,
                    author = "超长作者用户名测试",
                    authorId = "7701",
                    avatarUrl = null,
                    timeCreate = "2025-12-31",
                    timeUpdate = "2025-12-31",
                    lastPostAuthor = "last",
                    replyCountText = "999",
                    viewCountText = "12345",
                    withPic = false,
                    maxPage = 1,
                )
                val items = listOf(ThreadListItem(summary, isVisited = false))
                state.value = ThreadListLoadState(query, items, 1, 1, false, 1, offlinePageMeta(), isLoading = false)
                return ThreadListBatchResult(query, false, listOf(summary), items, 1, 1, false, 1, offlinePageMeta())
            }

            override suspend fun loadMore(
                query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
            ) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

            override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = state
            override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
        }
        val rig = ProbeRig(
            initialSettings = AppSettings(
                fontStep = AppSettings.MAX_FONT_STEP,
                paneMiddleWidthLandscapeDp = 220,
            ),
            customThreadListRepo = stressRepo,
        )
        var density = 2f
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        withWindowLayoutFlow(layoutFlow) {
            composeRule.setContent {
                density = LocalDensity.current.density
                rig.RenderRoot(DpSize(749.dp, 559.dp), fontScaleOverride = 1.3f)
            }
            waitUntilLooped {
                composeRule.onAllNodes(hasText("超长置顶适老化标题测试", substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            val listPaneBounds = composeRule.onNode(hasPaneTitle("列表")).fetchSemanticsNode().boundsInRoot
            assertInRange("中栏必须严格为 220±1dp", listPaneBounds.width / density, 219f..221f)
            verifyRowGeometry(
                listPaneBounds = listPaneBounds,
                density = density,
                titleText = "超长置顶适老化标题测试",
                authorMetaText = "超长作者用户名测试 · 投票 · 讨论",
                replyText = "999",
                timeText = "2025-12-31",
            )
        }
    }

    private fun verifyRowGeometry(
        listPaneBounds: Rect,
        density: Float,
        titleText: String,
        authorMetaText: String,
        replyText: String,
        timeText: String,
    ) {
        val listPaneMatcher = hasAnyAncestor(hasPaneTitle("列表"))
        val titleInteraction = composeRule.onNode(hasText(titleText, substring = true) and listPaneMatcher, useUnmergedTree = true)
        val authorInteraction = composeRule.onNode(hasText(authorMetaText) and listPaneMatcher, useUnmergedTree = true)
        val replyInteraction = composeRule.onNode(hasText(replyText) and listPaneMatcher, useUnmergedTree = true)
        val timeInteraction = composeRule.onNode(hasText(timeText) and listPaneMatcher, useUnmergedTree = true)

        val titleBounds = titleInteraction.fetchSemanticsNode().boundsInRoot
        val authorBounds = authorInteraction.fetchSemanticsNode().boundsInRoot
        val replyBounds = replyInteraction.fetchSemanticsNode().boundsInRoot
        val timeBounds = timeInteraction.fetchSemanticsNode().boundsInRoot

        assertTrue("标题不得超过中栏左界", titleBounds.left >= listPaneBounds.left - 1f)
        assertTrue("标题不得溢出中栏右界", titleBounds.right <= listPaneBounds.right + 1f)
        assertTrue("标题与元信息行不得纵向重叠（titleBottom=${titleBounds.bottom}, authorTop=${authorBounds.top}）", titleBounds.bottom <= authorBounds.top + 1f)

        val authorLayouts = mutableListOf<TextLayoutResult>()
        authorInteraction.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(authorLayouts) }
        val authorLayout = authorLayouts.firstOrNull()
        val visibleEnd = authorLayout?.getLineEnd(0, visibleEnd = true) ?: -1
        val lineEnd = authorLayout?.getLineEnd(0, visibleEnd = false) ?: -1
        val ellipsized = authorLayout?.isLineEllipsized(0) ?: false
        val firstCharBox = if (authorLayout != null && visibleEnd > 0) authorLayout.getBoundingBox(0) else null
        val visiblePrefix = if (authorLayout != null && visibleEnd > 0) {
            authorLayout.layoutInput.text.text.substring(0, visibleEnd.coerceAtMost(authorLayout.layoutInput.text.length))
        } else {
            ""
        }
        val firstGlyphVisible = firstCharBox != null && visiblePrefix.isNotEmpty()
        assertTrue(
            "作者名不得裁切消失（实际宽=${authorBounds.width / density}dp, visibleEnd=$visibleEnd, lineEnd=$lineEnd, ellipsized=$ellipsized, visiblePrefix='$visiblePrefix', firstBox=$firstCharBox）",
            authorBounds.width / density >= 12f && firstGlyphVisible,
        )
        assertTrue("作者名不得与回复数重叠（authorRight=${authorBounds.right}, replyLeft=${replyBounds.left}）", authorBounds.right <= replyBounds.left + 1f)
        assertTrue("回复数不得与时间重叠（replyRight=${replyBounds.right}, timeLeft=${timeBounds.left}）", replyBounds.right <= timeBounds.left + 1f)
        assertTrue("时间不得溢出中栏右界（timeRight=${timeBounds.right}, paneRight=${listPaneBounds.right}）", timeBounds.right <= listPaneBounds.right + 1f)

        assertNoTextVerticalClip(authorInteraction)
        assertNoTextVerticalClip(replyInteraction)
        assertNoTextVerticalClip(timeInteraction)
    }

    private fun assertNoTextVerticalClip(node: SemanticsNodeInteraction) {
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val bounds = node.fetchSemanticsNode().boundsInRoot
        val layout = results.firstOrNull() ?: return
        assertTrue(
            "文本纵向被裁切：nodeHeight=${bounds.height}, layoutHeight=${layout.size.height}",
            bounds.height + 2f >= layout.size.height.toFloat(),
        )
    }

    // ---- 通用布局与手势辅助 ----

    private data class PaneWidths(val middleDp: Float, val rightDp: Float)

    private fun hasPaneTitle(title: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    private fun verticalScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher("hasVerticalScrollAxisRange") { SemanticsProperties.VerticalScrollAxisRange in it.config }

    private fun measurePaneWidthsDp(density: Float): PaneWidths {
        val listNodes = composeRule.onAllNodes(hasPaneTitle("列表")).fetchSemanticsNodes()
        val detailNode = composeRule.onNode(hasPaneTitle("正文")).fetchSemanticsNode()
        val middleDp = listNodes.firstOrNull()?.boundsInRoot?.width?.div(density) ?: 0f
        val rightDp = detailNode.boundsInRoot.width / density
        return PaneWidths(middleDp, rightDp)
    }

    private fun currentDividerRootX(density: Float): Float {
        val listNodes = composeRule.onAllNodes(hasPaneTitle("列表")).fetchSemanticsNodes()
        return if (listNodes.isNotEmpty()) {
            listNodes.first().boundsInRoot.right
        } else {
            composeRule.onNode(hasPaneTitle("正文")).fetchSemanticsNode().boundsInRoot.left + 8f * density
        }
    }

    private fun dragDividerFrameByFrame(
        density: Float,
        deltaDp: Float,
        steps: Int,
        stepTimeMs: Long,
        pauseBeforeUpMs: Long,
        minValidMiddleDp: Float,
    ): List<PaneWidths> {
        val startX = currentDividerRootX(density)
        val rootHeight = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height
        val y = rootHeight * 0.5f
        val stepPx = (deltaDp * density) / steps
        val frames = mutableListOf<PaneWidths>()

        composeRule.onRoot().performTouchInput {
            down(Offset(startX, y))
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()

        repeat(steps) {
            composeRule.onRoot().performTouchInput {
                advanceEventTime(stepTimeMs)
                moveBy(Offset(stepPx, 0f))
            }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            val w = measurePaneWidthsDp(density)
            assertTrue("拖动每帧右栏必须 >= 360dp，实际 ${w.rightDp}", w.rightDp >= SHELL_RIGHT_PANE_MIN_WIDTH_DP - 0.5f)
            assertTrue("拖动每帧中栏不得低于 ${minValidMiddleDp}dp，实际 ${w.middleDp}", w.middleDp >= minValidMiddleDp - 0.5f)
            frames += w
        }
        composeRule.onRoot().performTouchInput {
            if (pauseBeforeUpMs > 20L) {
                advanceEventTime(pauseBeforeUpMs)
                moveBy(Offset.Zero)
            } else {
                advanceEventTime(pauseBeforeUpMs)
            }
            up()
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.waitForIdle()
        frames += measurePaneWidthsDp(density)
        return frames
    }

    private fun dragDividerSlowly(density: Float, deltaDp: Float, steps: Int) {
        val startX = currentDividerRootX(density)
        val y = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height * 0.5f
        val stepPx = (deltaDp * density) / steps
        composeRule.onRoot().performTouchInput {
            down(Offset(startX, y))
            repeat(steps) {
                advanceEventTime(16L)
                moveBy(Offset(stepPx, 0f))
            }
            advanceEventTime(150L)
            moveBy(Offset.Zero)
            up()
        }
    }

    private fun advanceFrames(count: Int) {
        repeat(count) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
        }
    }

    private fun advanceFramesCollecting(count: Int, density: Float): List<PaneWidths> {
        val out = ArrayList<PaneWidths>(count)
        repeat(count) {
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.waitForIdle()
            out += measurePaneWidthsDp(density)
        }
        return out
    }

    private fun forumListMatcher(): SemanticsMatcher {
        val hasListPane = composeRule.onAllNodes(hasPaneTitle("列表")).fetchSemanticsNodes().isNotEmpty()
        return if (hasListPane) {
            verticalScrollMatcher() and hasAnyAncestor(hasPaneTitle("列表"))
        } else {
            verticalScrollMatcher() and hasAnyAncestor(hasTestTag(HiShellTestTags.ContentContainer))
        }
    }

    private fun scrollForumListToItem(index: Int) {
        composeRule.onAllNodes(forumListMatcher(), useUnmergedTree = true).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollToIndex) { it(index) }
        composeRule.waitForIdle()
    }

    private fun readFirstListScrollIndex(): Int {
        val vRange = composeRule.onAllNodes(forumListMatcher(), useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        return vRange.value().toInt()
    }

    private fun waitUntilLooped(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        composeRule.waitUntil(timeoutMs) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }

    private fun tapBottomPillForum() {
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
    }

    private fun tapCompactPillForum() {
        composeRule.onNode(
            hasTestTag(HiShellTestTags.navItem(ShellDestination.Forum)) and
                hasAnyAncestor(hasTestTag(HiShellTestTags.CompactPill)),
        ).performClick()
    }

    private fun assertInRange(msg: String, value: Float, expected: ClosedFloatingPointRange<Float>) {
        assertTrue("$msg（实际=${value}，期望=${expected.start}..${expected.endInclusive}）", value in expected)
    }

    private class ProbeSinglePageSearchRepository : SearchRepository {
        val newPostsCalls = AtomicInteger(0)
        override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
        override suspend fun search(
            query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean,
        ): SearchResult = getNewPosts(page, searchId, priority)

        override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority): SearchResult {
            newPostsCalls.incrementAndGet()
            val items = (1..30).map { idx ->
                val tid = (9000 + idx).toString()
                SearchItem(tid, null, "今日新帖测试标题 $tid", null, "新帖作者$idx", idx.toString(), null, "刚刚", "Discovery")
            }
            return SearchResult.Success(page, false, SearchPage("sid-1", 1, items, offlinePageMeta()))
        }

        override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
        override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
        override suspend fun recordSearchHistory(query: String): List<String> = emptyList()
        override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
        override suspend fun restoreSearchHistory(query: String, index: Int): List<String> = emptyList()
        override suspend fun clearSearchHistory() = Unit
        override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
    }

    private class ProbeLargeThreadListRepository(private val richSampleContent: Boolean = false) : ThreadListRepository {
        val refreshCalls = AtomicInteger(0)
        private val delegate = OfflineThreadListRepository(richSampleContent)
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

        override suspend fun loadPage(
            query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override suspend fun refresh(
            query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult {
            if (richSampleContent) return delegate.refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            refreshCalls.incrementAndGet()
            val base = if (query.fid == 2) 1000 else query.fid * 1000
            val summaries = (1..60).map { i ->
                val tid = (base + i).toString()
                ThreadSummary(tid, "测试帖子标题 $tid", null, null, false, false, false, "作者$i", "$i", null, "2026-11-25", "刚刚", "回复者$i", "${i * 3}", "${i * 20}", false, 2)
            }
            val items = summaries.map { ThreadListItem(it, false) }
            stateFor(query).value = ThreadListLoadState(query, items, 1, 3, true, 1, offlinePageMeta(), isLoading = false)
            return ThreadListBatchResult(query, query.sortByPostTime == true, summaries, items, 1, 3, true, 1, offlinePageMeta())
        }

        override suspend fun loadMore(
            query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
        ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> =
            if (richSampleContent) delegate.observeThreadList(query) else stateFor(query)

        override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>): Flow<List<ThreadListItem>> =
            rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
    }

    private class ProbeBlacklistRepository : BlacklistRepository {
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

    private class ProbeNotifyRepository : NotifyRepository {
        private val _zero = MutableStateFlow(0)
        private val _entries = MutableStateFlow<List<NotifyEntry>>(emptyList())
        override val smsUnreadCount: StateFlow<Int> = _zero.asStateFlow()
        override val notifyUnreadCount: StateFlow<Int> = _zero.asStateFlow()
        override val notifications: StateFlow<List<NotifyEntry>> = _entries.asStateFlow()
        override suspend fun getNotifications(priority: AccessPriority): MessageResult<NotifyFeed> =
            MessageResult.Success(NotifyFeed(emptyList(), offlinePageMeta(), hasFeedContainer = true))
        override suspend fun markNotificationRead(key: String) = Unit
        override suspend fun markAllNotificationsRead() = Unit
        override suspend fun pollUnreadCounts(priority: AccessPriority): NotificationPollResult = NotificationPollResult.Failed("unused")
        override fun updateFromPageMeta(promptCounts: PromptCounts) = Unit
        override fun updateSmsUnreadState(unreadConversationUids: Set<String>, unreadCount: Int) = Unit
        override fun markSmsConversationRead(uid: String, hadUnreadMessages: Boolean) = Unit
    }

    private fun syntheticRowHtml(fid: Int, tid: Int, title: String): String = """
        <tbody id="normalthread_$tid">
          <tr>
            <td class="folder"><img src="images/default/folder_new.gif" /></td>
            <td class="icon"></td>
            <th class="subject"><span><a href="viewthread.php?tid=$tid&amp;extra=page%3D1">$title</a></span></th>
            <td class="author"><cite><a href="space.php?uid=20001">Author$fid</a></cite><em>2026-11-25</em></td>
            <td class="nums"><strong>12</strong> / <em>345</em></td>
            <td class="lastpost"><em><a href="redirect.php?tid=$tid">2026-11-25 10:00</a></em><cite><a href="space.php?username=Author">Author</a></cite></td>
          </tr>
        </tbody>
    """.trimIndent()

    private fun syntheticForumHtml(fid: Int, rows: List<String>, currentPage: Int, lastPage: Int): String = """
        <!DOCTYPE html>
        <html>
        <head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head>
        <body>
          <div id="umenu">
            <cite><a href="space.php?uid=42" class="noborder">HiUser</a></cite>
            <a href="logging.php?action=logout&amp;formhash=fh_logout_1">退出</a>
          </div>
          <div class="pages_btns"><div class="pages">
            <strong>$currentPage</strong>
            <a href="forumdisplay.php?fid=$fid&amp;page=$lastPage" class="last">... $lastPage</a>
          </div></div>
          <table class="datatable">
            ${rows.joinToString("\n")}
          </table>
        </body>
        </html>
    """.trimIndent()

    private fun gbkHtmlResponse(html: String): MockResponse =
        MockResponse.Builder()
            .code(200)
            .addHeader("Content-Type", "text/html; charset=gbk")
            .body(Buffer().write(html.toByteArray(Charset.forName("GB18030"))))
            .build()

    companion object {
        private const val TEST_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
