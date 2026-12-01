package net.jejer.hipda.feature.app

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.window.layout.WindowLayoutInfo
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.jejer.hipda.R
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.DataStoreSettingsRepository
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.data.settings.SettingsPreferenceKeys
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP
import net.jejer.hipda.ui.shell.SHELL_RIGHT_PANE_MIN_WIDTH_DP
import net.jejer.hipda.ui.shell.ShellNavigationMode
import net.jejer.hipda.ui.shell.ShellPaneLayout
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import okhttp3.OkHttpClient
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
import org.robolectric.shadows.ShadowLooper

/**
 * U27 独立验证探针（中栏 160dp 下限、旋转/折叠/窗口缩扩恢复与分存、死区边界与动画反向打断、
 * 空右栏/开帖/全屏切换、520–540dp 右栏 360dp 硬底线、无障碍动作与键盘档位）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class U27PaneMin160VerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun waitUntilDrainingLooper(
        timeoutMs: Long = 8_000L,
        onTimeoutMessage: (() -> String)? = null,
        condition: () -> Boolean,
    ) {
        try {
            composeRule.waitUntil(timeoutMs) {
                ShadowLooper.idleMainLooper()
                condition()
            }
        } catch (t: AssertionError) {
            val extra = onTimeoutMessage?.invoke()
            if (extra != null) throw AssertionError(extra, t) else throw t
        }
    }

    private fun paneMatcher(title: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    private fun listPaneNodes() = composeRule.onAllNodes(paneMatcher("列表"), useUnmergedTree = true)
    private fun detailPaneNodes() = composeRule.onAllNodes(paneMatcher("正文"), useUnmergedTree = true)

    private fun currentMiddlePaneWidthDp(): Float {
        val nodes = listPaneNodes().fetchSemanticsNodes()
        if (nodes.isEmpty()) return 0f
        return with(composeRule.density) { nodes.single().boundsInRoot.width.toDp().value }
    }

    private fun currentRightPaneWidthDp(): Float {
        val nodes = detailPaneNodes().fetchSemanticsNodes()
        if (nodes.isEmpty()) return 0f
        return with(composeRule.density) { nodes.single().boundsInRoot.width.toDp().value }
    }

    private fun dividerNode(): SemanticsNodeInteraction =
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider, useUnmergedTree = true)

    private fun dividerNodes() =
        composeRule.onAllNodesWithTag(HiShellTestTags.PaneDivider, useUnmergedTree = true)

    private fun triggerDividerCustomAction(label: String) {
        val action = dividerNode().fetchSemanticsNode()
            .config[SemanticsActions.CustomActions]
            .first { it.label == label }
            .action
        composeRule.runOnUiThread {
            assertTrue("无障碍动作 $label 应返回 true", action())
        }
    }

    private fun contentNode(): SemanticsNodeInteraction =
        composeRule.onNodeWithTag(HiShellTestTags.ContentContainer, useUnmergedTree = true)

    private fun assertApproxDp(label: String, expectedDp: Float, actualDp: Float, toleranceDp: Float = 1.5f) {
        assertTrue(
            "$label 期望=${expectedDp}dp 实际=${actualDp}dp（容差 ±${toleranceDp}dp）",
            abs(actualDp - expectedDp) <= toleranceDp,
        )
    }

    /** 返回中栏左缘相对 ContentContainer 的 x 像素（含左侧栏偏移）。 */
    private fun paneOriginXInContent(): Float {
        val contentBounds = contentNode().fetchSemanticsNode().boundsInRoot
        val listNodes = listPaneNodes().fetchSemanticsNodes()
        if (listNodes.isNotEmpty()) {
            return listNodes.single().boundsInRoot.left - contentBounds.left
        }
        val detailNodes = detailPaneNodes().fetchSemanticsNodes()
        if (detailNodes.isNotEmpty()) {
            return detailNodes.single().boundsInRoot.left - contentBounds.left
        }
        return 0f
    }

    /** 慢速拖拽分隔线至目标中栏宽度（释放前保持静止 >= 400ms 确保 velocityX == 0）。 */
    private fun dragDividerSlowToDp(targetMiddleDp: Float, verifyBeforeRelease: Boolean = true) {
        val pxPerDp = composeRule.density.density
        val contentBounds = contentNode().fetchSemanticsNode().boundsInRoot
        val originX = paneOriginXInContent()
        val listNodes = listPaneNodes().fetchSemanticsNodes()
        val startX = if (listNodes.isNotEmpty()) {
            listNodes.single().boundsInRoot.right - contentBounds.left
        } else {
            originX + 2f * pxPerDp
        }
        val y = contentBounds.height / 2f
        val targetX = originX + targetMiddleDp * pxPerDp
        val pastSlopX = if (targetX >= startX) {
            (startX + 16f * pxPerDp).coerceAtMost(targetX.coerceAtLeast(startX + 16f * pxPerDp))
        } else {
            (startX - 16f * pxPerDp).coerceAtLeast(targetX.coerceAtMost(startX - 16f * pxPerDp))
        }
        contentNode().performTouchInput {
            down(Offset(startX, y))
            advanceEventTime(16L)
            moveTo(Offset(pastSlopX, y))
            advanceEventTime(16L)
            moveTo(Offset(targetX, y))
            advanceEventTime(200L)
            moveTo(Offset(targetX, y))
            advanceEventTime(200L)
        }
        if (verifyBeforeRelease) {
            val expectedClamped = targetMiddleDp.coerceAtLeast(0f)
            assertApproxDp("松手前实时中栏宽度", expectedClamped, currentMiddlePaneWidthDp(), toleranceDp = 1.5f)
        }
        contentNode().performTouchInput {
            up()
        }
    }

    /** 快速向左甩动分隔线（单步大位移 + 短时间窗保证向左速度远超 125dp/s）。 */
    private fun flingDividerLeftToDp(targetMiddleDp: Float) {
        val pxPerDp = composeRule.density.density
        val contentBounds = contentNode().fetchSemanticsNode().boundsInRoot
        val originX = paneOriginXInContent()
        val startX = listPaneNodes().fetchSemanticsNodes().single().boundsInRoot.right - contentBounds.left
        val y = contentBounds.height / 2f
        val targetX = originX + targetMiddleDp * pxPerDp
        val midX = ((startX + targetX) * 0.5f).coerceAtMost(startX - 24f * pxPerDp)
        contentNode().performTouchInput {
            down(Offset(startX, y))
            advanceEventTime(10L)
            moveTo(Offset(midX, y))
            advanceEventTime(10L)
            moveTo(Offset(targetX, y))
            advanceEventTime(10L)
            up()
        }
    }

    private fun interruptAndDragSlowToDp(targetMiddleDp: Float) {
        val pxPerDp = composeRule.density.density
        val contentBounds = contentNode().fetchSemanticsNode().boundsInRoot
        val originX = paneOriginXInContent()
        val listNodes = listPaneNodes().fetchSemanticsNodes()
        val startWidthDp = if (listNodes.isNotEmpty()) {
            with(composeRule.density) { listNodes.single().boundsInRoot.width.toDp().value }
        } else {
            0f
        }
        val startX = originX + startWidthDp * pxPerDp
        val y = contentBounds.height / 2f
        val targetX = originX + targetMiddleDp * pxPerDp
        val pastSlopX = if (targetX >= startX) {
            startX + 16f * pxPerDp
        } else {
            startX - 16f * pxPerDp
        }
        contentNode().performTouchInput {
            down(Offset(startX, y))
            advanceEventTime(2L)
            moveTo(Offset(pastSlopX, y))
        }
        composeRule.mainClock.advanceTimeByFrame()
        val afterGrabWidth = currentMiddlePaneWidthDp()
        // 直接根据抓停后的实时宽度算剩余位移
        val remainingDx = (targetMiddleDp - afterGrabWidth) * pxPerDp
        contentNode().performTouchInput {
            advanceEventTime(16L)
            moveTo(Offset(pastSlopX + remainingDx, y))
            advanceEventTime(200L)
            moveTo(Offset(pastSlopX + remainingDx, y))
            advanceEventTime(200L)
            up()
        }
    }

    private fun createDataStoreBackedRepo(file: File, scope: CoroutineScope): DataStoreSettingsRepository {
        val ds = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { file },
        )
        return DataStoreSettingsRepository(ds)
    }

    /**
     * 探针 1a（真实 DataStore + NextAppRoot）：
     * 933×696 横屏拖到 160dp 持久化 → 旋转 696×933 竖屏保持默认 256dp 且可独立保存 200dp →
     * 半折铰链双栏(749×559) → 半折退单栏(701×841) → 展开回 749×559(160dp) →
     * 缩到单栏(411×891 / 580×400 横屏矮窗 / 640×800 图标轨)再回 933×696(160dp) 与 696×933(200dp)，
     * 验证横竖持久化互不串写。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe1a_dragTo160_persistsLandscapeAndIsolatesPortraitAcrossRotateFoldAndShrink() {
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder(), "probe1a.preferences_pb")
        val settingsRepo = createDataStoreBackedRepo(dsFile, dsScope)
        val latestSettings = AtomicReference<AppSettings?>(null)
        dsScope.launch {
            settingsRepo.settings.collect { latestSettings.set(it) }
        }
        val authRepo = OfflineAuthRepository()
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val threadListRepo = OfflineThreadListRepository()
        val searchRepo = OfflineSearchRepository()
        val detailRepo = OfflineThreadDetailRepository()
        val hostVm = NextAppHostViewModel(settingsRepo, detailRepo)
        val forumVm = ForumViewModel(threadListRepo, searchRepo, settingsRepo, authRepo, gateway)
        val smsUnread = MutableStateFlow(0)
        val notifyUnread = MutableStateFlow(0)

        val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
            }
        }
        val parentOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
        }

        val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))
        val layoutFlow = MutableStateFlow(WindowLayoutInfo(emptyList()))

        try {
            withWindowLayoutFlow(layoutFlow) {
                composeRule.setContent {
                    Box(Modifier.size(windowSize.value)) {
                        MultiPaneResizableWindowHost(windowSize.value) {
                            ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                                CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                                    NextAppRoot(
                                        settingsFlow = settingsRepo.settings,
                                        currentAccountFlow = authRepo.currentAccount,
                                        smsUnreadCountFlow = smsUnread.asStateFlow(),
                                        notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                                        imageLoader = OfflineTestImageLoader,
                                        hostViewModel = hostVm,
                                        forumViewModel = forumVm,
                                    )
                                }
                            }
                        }
                    }
                }
                composeRule.waitForIdle()
                waitUntilDrainingLooper(onTimeoutMessage = { "initial DataStore emission missing: latest=${latestSettings.get()}" }) {
                    latestSettings.get() != null
                }
                waitUntilDrainingLooper { listPaneNodes().fetchSemanticsNodes().isNotEmpty() }
                composeRule.waitForIdle()

                // 默认 933×696：L=187, S=746, M=298
                assertApproxDp("933x696 初始默认中栏", 298f, currentMiddlePaneWidthDp())

                // 拖到 160dp 并松手
                dragDividerSlowToDp(160f)
                composeRule.waitForIdle()
                assertApproxDp("933x696 拖到 160dp 后不回弹", 160f, currentMiddlePaneWidthDp())

                waitUntilDrainingLooper(onTimeoutMessage = { "landscape=160 未写入: latest=${latestSettings.get()}, width=${currentMiddlePaneWidthDp()}" }) {
                    latestSettings.get()?.paneMiddleWidthLandscapeDp == 160
                }
                val afterLandscapeDrag = requireNotNull(latestSettings.get())
                assertEquals(160, afterLandscapeDrag.paneMiddleWidthLandscapeDp)
                assertNull("横屏拖动绝不能串写竖屏自定义宽", afterLandscapeDrag.paneMiddleWidthPortraitDp)

                // 旋转至 696×933（竖屏 CompactThreePane：L=64, S=632, 默认 256）
                windowSize.value = DpSize(696.dp, 933.dp)
                composeRule.waitForIdle()
                assertApproxDp("旋转到竖屏 696x933 应使用竖屏默认 256dp 而非横屏 160dp", 256f, currentMiddlePaneWidthDp())

                val afterRotate = requireNotNull(latestSettings.get())
                assertEquals(160, afterRotate.paneMiddleWidthLandscapeDp)
                assertNull(afterRotate.paneMiddleWidthPortraitDp)

                // 在竖屏下独立拖至 200dp（同为 < 220dp 新区间）
                dragDividerSlowToDp(200f)
                composeRule.waitForIdle()
                assertApproxDp("竖屏 696x933 拖至 200dp", 200f, currentMiddlePaneWidthDp())
                waitUntilDrainingLooper(onTimeoutMessage = { "portrait=200 未写入: latest=${latestSettings.get()}, width=${currentMiddlePaneWidthDp()}" }) {
                    latestSettings.get()?.paneMiddleWidthPortraitDp == 200
                }
                val afterPortraitDrag = requireNotNull(latestSettings.get())
                assertEquals("竖屏拖动绝不能覆盖横屏 160dp", 160, afterPortraitDrag.paneMiddleWidthLandscapeDp)

                // 折叠进入物理铰链双栏（749×559 半折）
                val density = composeRule.density.density
                windowSize.value = DpSize(749.dp, 559.dp)
                layoutFlow.value = verticalHingeLayoutInfo(
                    leftDp = 374f,
                    rightDp = 375f,
                    heightDp = 559f,
                    density = density,
                    isSeparating = true,
                )
                composeRule.waitForIdle()
                assertApproxDp("铰链双栏左栏应为 374dp", 374f, currentMiddlePaneWidthDp())
                assertTrue("铰链双栏右栏必须 >= 360dp", currentRightPaneWidthDp() >= 359f)

                // 窄铰链退化单栏（701×841 半折，单侧 350dp < 360dp）
                windowSize.value = DpSize(701.dp, 841.dp)
                layoutFlow.value = verticalHingeLayoutInfo(
                    leftDp = 350f,
                    rightDp = 351f,
                    heightDp = 841f,
                    density = density,
                    isSeparating = true,
                )
                composeRule.waitForIdle()
                assertEquals(0, detailPaneNodes().fetchSemanticsNodes().size)

                // 展开回 749×559（横屏 CompactThreePane）→ 必须恢复横屏 160dp
                layoutFlow.value = WindowLayoutInfo(emptyList())
                windowSize.value = DpSize(749.dp, 559.dp)
                composeRule.waitForIdle()
                assertApproxDp("铰链展开回 749x559 应恢复 160dp", 160f, currentMiddlePaneWidthDp())
                assertTrue("749x559 右栏应为 525dp >= 360dp", currentRightPaneWidthDp() >= 360f)

                // 缩到单栏 411×891 → 横屏矮窗单栏 580×400（isLandscape=true 但非三栏）→ 图标轨单栏 640×800 → 回 933×696
                listOf(
                    DpSize(411.dp, 891.dp),
                    DpSize(580.dp, 400.dp),
                    DpSize(640.dp, 800.dp),
                ).forEach { narrow ->
                    windowSize.value = narrow
                    composeRule.waitForIdle()
                    assertEquals("单栏态 $narrow 不得残留分隔线", 0, dividerNodes().fetchSemanticsNodes().size)
                }
                windowSize.value = DpSize(933.dp, 696.dp)
                composeRule.waitForIdle()
                assertApproxDp("缩到单栏再回 933x696 必须恢复 160dp", 160f, currentMiddlePaneWidthDp())

                // 最后再切回竖屏 696×933，仍保持独立的 200dp
                windowSize.value = DpSize(696.dp, 933.dp)
                composeRule.waitForIdle()
                assertApproxDp("切回竖屏 696x933 必须保持 200dp", 200f, currentMiddlePaneWidthDp())

                composeRule.waitForIdle()
                val finalSettings = requireNotNull(latestSettings.get())
                assertEquals(160, finalSettings.paneMiddleWidthLandscapeDp)
                assertEquals(200, finalSettings.paneMiddleWidthPortraitDp)
            }
        } finally {
            parentOwner.viewModelStore.clear()
            dsScope.cancel()
        }
    }

    /**
     * 探针 1b：
     * 1) DataStore 中 159 被视为脏值回退 null，160 正常保留；
     * 2) 冷启动异步发射持久化 160 时，在 `autoAdvance = false` 下逐帧采样：
     *    配置就绪前不渲染默认三栏，配置到达后中栏呈现的第一帧即为 160dp，绝不出现 298dp/274dp 首帧闪烁。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe1b_coldStartWithPersisted160_zeroFirstFrameFlicker_and159RejectedAsDirty() {
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dsFile = File(tempFolder.newFolder(), "probe1b.preferences_pb")
        val ds = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = dsScope,
            produceFile = { dsFile },
        )
        val repo1 = DataStoreSettingsRepository(ds)
        try {
            runBlocking {
                // 直接写入脏值 159（模拟旧值或外部篡改）与合法值 160 校验
                ds.edit { prefs ->
                    prefs[SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_LANDSCAPE_DP] = 159
                    prefs[SettingsPreferenceKeys.PANE_MIDDLE_WIDTH_PORTRAIT_DP] = 159
                }
                val dirtyRead = repo1.settings.first()
                assertNull("持久化 159 必须视为脏值回退 null（横屏）", dirtyRead.paneMiddleWidthLandscapeDp)
                assertNull("持久化 159 必须视为脏值回退 null（竖屏）", dirtyRead.paneMiddleWidthPortraitDp)

                repo1.setPaneMiddleWidthLandscapeDp(159)
                assertNull("写入 159 不得落盘有效自定义宽", repo1.settings.first().paneMiddleWidthLandscapeDp)

                repo1.setPaneMiddleWidthLandscapeDp(160)
                assertEquals(160, repo1.settings.first().paneMiddleWidthLandscapeDp)
            }
        } finally {
            dsScope.cancel()
        }

        // 用新 DataStore 实例从磁盘冷读校验持久化 160，再经冷流延迟发射验证首帧无闪烁
        val gate = CompletableDeferred<Unit>()
        val coldScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo2 = createDataStoreBackedRepo(dsFile, coldScope)
        val coldLoadedFromDisk = runBlocking {
            withTimeout(5_000L) { repo2.settings.first() }
        }
        assertEquals(160, coldLoadedFromDisk.paneMiddleWidthLandscapeDp)
        val delayedColdSettings: Flow<AppSettings> = flow {
            gate.await()
            emit(coldLoadedFromDisk)
        }
        val authRepo = OfflineAuthRepository()
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val threadListRepo = OfflineThreadListRepository()
        val searchRepo = OfflineSearchRepository()
        val detailRepo = OfflineThreadDetailRepository()
        val fakeSettingsForVm = RecordingSettingsRepository(AppSettings(paneMiddleWidthLandscapeDp = 160))
        val hostVm = NextAppHostViewModel(fakeSettingsForVm, detailRepo)
        val forumVm = ForumViewModel(threadListRepo, searchRepo, fakeSettingsForVm, authRepo, gateway)
        val smsUnread = MutableStateFlow(0)
        val notifyUnread = MutableStateFlow(0)
        val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumVm as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(detailRepo, gateway) as T
                else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
            }
        }
        val parentOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
        }

        val observedMiddleWidths = mutableListOf<Float>()
        try {
            composeRule.mainClock.autoAdvance = false
            composeRule.setContent {
                Box(Modifier.size(DpSize(933.dp, 696.dp))) {
                    MultiPaneResizableWindowHost(DpSize(933.dp, 696.dp)) {
                        ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                            CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                                NextAppRoot(
                                    settingsFlow = delayedColdSettings,
                                    currentAccountFlow = authRepo.currentAccount,
                                    smsUnreadCountFlow = smsUnread.asStateFlow(),
                                    notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                                    imageLoader = OfflineTestImageLoader,
                                    hostViewModel = hostVm,
                                    forumViewModel = forumVm,
                                )
                            }
                        }
                    }
                }
            }

            // 首帧等待磁盘配置期间：推进 5 帧，绝不可渲染默认三栏（298dp）或分隔线
            repeat(5) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                assertEquals("冷启动配置未到达前第 $frame 帧不得渲染中栏", 0, listPaneNodes().fetchSemanticsNodes().size)
                assertEquals("冷启动配置未到达前第 $frame 帧不得渲染分隔线", 0, dividerNodes().fetchSemanticsNodes().size)
            }

            // 放行 DataStore 冷读结果（paneMiddleWidthLandscapeDp = 160）
            gate.complete(Unit)
            var appeared = false
            for (frame in 0 until 40) {
                composeRule.mainClock.advanceTimeByFrame()
                if (listPaneNodes().fetchSemanticsNodes().isNotEmpty()) {
                    appeared = true
                    val w = currentMiddlePaneWidthDp()
                    observedMiddleWidths += w
                    assertApproxDp("冷启动渲染第 $frame 帧中栏必须直接为 160dp（禁止闪出 298dp）", 160f, w)
                }
            }
            assertTrue("放行冷流后应渲染出三栏中栏", appeared)
            assertTrue("出现后每一帧宽度都必须为 160dp，实际=$observedMiddleWidths", observedMiddleWidths.all { abs(it - 160f) <= 1.5f })
        } finally {
            composeRule.mainClock.autoAdvance = true
            parentOwner.viewModelStore.clear()
            coldScope.cancel()
        }
    }

    /**
     * 探针 2a：死区精确边界 79 / 80 / 81 dp（有详情内容，零初速松手）：
     * - 79dp (< 80)：触发收起动画并落定 0dp + COLLAPSED；
     * - 80dp (== 80)：不收起，弹回 160dp + 持久化 160；
     * - 81dp (> 80)：弹回 160dp + 持久化 160。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe2a_deadZoneBoundaries_79Collapses_80And81BounceTo160() {
        val harness = MultiPaneTestHarness()
        harness.hostViewModel.openThread(ThreadNavArgs("1001", "死区边界探针", 2))

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                Box(Modifier.size(DpSize(749.dp, 559.dp))) {
                    MultiPaneResizableWindowHost(DpSize(749.dp, 559.dp)) { harness.RenderRoot() }
                }
            }
            repeat(15) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("749x559 初始中栏", 274f, currentMiddlePaneWidthDp())

            // 1. 79dp 慢速松手 -> 动画收起至 0dp + COLLAPSED
            dragDividerSlowToDp(79f)
            val trace79 = mutableListOf<Float>()
            repeat(60) {
                composeRule.mainClock.advanceTimeByFrame()
                trace79 += currentMiddlePaneWidthDp()
            }
            assertTrue("79dp 松手后必须经过中间动画帧而非单帧瞬跳，实际=${trace79.take(12)}", trace79.any { it in 5f..74f })
            assertApproxDp("79dp 松手最终必须收起至 0dp", 0f, currentMiddlePaneWidthDp(), toleranceDp = 0.5f)
            assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
            assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 通过无障碍动作恢复默认宽度 274dp
            triggerDividerCustomAction("默认宽度")
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("恢复默认宽度", 274f, currentMiddlePaneWidthDp())

            // 2. 80dp 慢速松手 -> 恰好在 80dp 中点，必须弹回 160dp 并持久化 160
            dragDividerSlowToDp(80f)
            val trace80 = mutableListOf<Float>()
            repeat(60) {
                composeRule.mainClock.advanceTimeByFrame()
                trace80 += currentMiddlePaneWidthDp()
            }
            assertTrue("80dp 弹回过程中绝不能跌破 79dp 或收起到 0，实际=${trace80.take(15)}", trace80.all { it >= 79f })
            assertTrue("80dp 弹回必须经过中间递增帧，实际=${trace80.take(15)}", trace80.any { it in 85f..155f })
            assertApproxDp("80dp 松手最终必须停在 160dp", 160f, currentMiddlePaneWidthDp())
            assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 恢复默认宽度后再测 81dp
            triggerDividerCustomAction("默认宽度")
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }

            // 3. 81dp 慢速松手 -> 弹回 160dp 并持久化 160
            dragDividerSlowToDp(81f)
            val trace81 = mutableListOf<Float>()
            repeat(60) {
                composeRule.mainClock.advanceTimeByFrame()
                trace81 += currentMiddlePaneWidthDp()
            }
            assertTrue("81dp 弹回过程中不得跌破 80dp，实际=${trace81.take(15)}", trace81.all { it >= 80f })
            assertApproxDp("81dp 松手最终必须停在 160dp", 160f, currentMiddlePaneWidthDp())
            assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    /**
     * 探针 2b：快速甩动越过 160 到 0：
     * - 从 298dp 向左快速甩入 [80, 160) 区间（如 125dp 松手）：速度触发收起至 0dp；
     * - 从 298dp 一口气快速甩穿 160 直达 0dp：不报错、不弹回，收起至 0dp；
     * - 从 298dp 快速向左甩但在 170dp（>= 160dp）松手：原地停留 170dp，不误触发收起。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe2b_fastFlingPast160ToZero_andAbove160StaysPut() {
        val harness = MultiPaneTestHarness()
        harness.hostViewModel.openThread(ThreadNavArgs("1001", "甩动探针", 2))

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                Box(Modifier.size(DpSize(933.dp, 696.dp))) {
                    MultiPaneResizableWindowHost(DpSize(933.dp, 696.dp)) { harness.RenderRoot() }
                }
            }
            repeat(15) { composeRule.mainClock.advanceTimeByFrame() }

            // 1. 甩到 170dp (>= 160dp) 松手：不得误收起
            flingDividerLeftToDp(170f)
            repeat(30) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("170dp (>=160) 快速松手应停留在 170dp", 170f, currentMiddlePaneWidthDp())
            assertEquals(170, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 恢复默认 298dp
            triggerDividerCustomAction("默认宽度")
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }

            // 2. 从 298dp 快速向左甩越过 160 在 125dp（>80 但 <160）松手：初速应触发收起到 0dp
            flingDividerLeftToDp(125f)
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("越过 160dp 后在 125dp 快速甩动松手必须收起到 0dp", 0f, currentMiddlePaneWidthDp(), toleranceDp = 0.5f)
            assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

            // 恢复默认 298dp
            triggerDividerCustomAction("默认宽度")
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }

            // 3. 从 298dp 快速甩穿 160 直达 0dp（越界拖至 -40dp 钳位在 0）
            flingDividerLeftToDp(-40f)
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("快速甩动直达 0dp 必须稳停在 0dp", 0f, currentMiddlePaneWidthDp(), toleranceDp = 0.5f)
            assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    /**
     * 探针 2c：动画中途反向拖 + 动画中途旋转/缩到竖屏竞态：
     * 1) 拖到 60dp 松手开始收起动画 → 2 帧后中途按下并向右反拖到 210dp → 打断收起且无回跳，持久化 210dp；
     * 2) 拖到 100dp 松手开始弹回 160 动画 → 2 帧后中途按下并向左反拖到 40dp → 打断弹回并收起 0dp；
     * 3) 933×696（竖屏已存 240dp，横屏已存 290dp）拖到 100dp 松手弹回动画中途旋转至 696×933 →
     *    竖屏显示 240dp、横竖持久化值均不被动画尾调串写；
     * 4) 933×696 拖到 60dp 松手收起动画中途窗口缩到单栏 411×891 再回 933×696 →
     *    被取消的收起动画不得在切回后把横屏写坏成 COLLAPSED。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe2c_midAnimationReverseDrag_andOrientationShrinkRace() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(
                paneMiddleWidthPortraitDp = 240,
                paneMiddleWidthLandscapeDp = 290,
            ),
        )
        harness.hostViewModel.openThread(ThreadNavArgs("1001", "反向拖与竞态探针", 2))
        val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                Box(Modifier.size(windowSize.value)) {
                    MultiPaneResizableWindowHost(windowSize.value) { harness.RenderRoot() }
                }
            }
            repeat(15) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("初始横屏 290dp", 290f, currentMiddlePaneWidthDp())

            // Part 1: 拖到 60dp 松手收起动画中途反向向右拖至 210dp
            dragDividerSlowToDp(60f)
            var midCollapseWidth = currentMiddlePaneWidthDp()
            for (f in 0 until 15) {
                composeRule.mainClock.advanceTimeByFrame()
                midCollapseWidth = currentMiddlePaneWidthDp()
                if (midCollapseWidth < 55f) break
            }
            assertTrue("收起动画应处于 (5, 59.5) 中间态，实际=$midCollapseWidth", midCollapseWidth in 5f..59.5f)
            interruptAndDragSlowToDp(210f)
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            val settledAfterReverse = currentMiddlePaneWidthDp()
            assertApproxDp("收起中途向右反拖到 210dp 必须稳停 210dp", 210f, settledAfterReverse)
            assertEquals(settledAfterReverse.roundToInt(), harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
            assertEquals(PaneSplit.DEFAULT, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

            // Part 2: 拖到 100dp 松手弹回 160 动画中途反向向左拖至 40dp
            dragDividerSlowToDp(100f)
            var midBounceWidth = currentMiddlePaneWidthDp()
            for (f in 0 until 15) {
                composeRule.mainClock.advanceTimeByFrame()
                midBounceWidth = currentMiddlePaneWidthDp()
                if (midBounceWidth > 105f) break
            }
            assertTrue("弹回动画应处于 (100.5, 155) 中间态，实际=$midBounceWidth", midBounceWidth in 100.5f..155f)
            interruptAndDragSlowToDp(40f)
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("弹回中途向左反拖到 40dp 必须收起到 0dp", 0f, currentMiddlePaneWidthDp(), toleranceDp = 0.5f)
            assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

            // 恢复到 290dp 准备竞态探测
            harness.settingsRepo.updateSettings { it.copy(paneSplitLandscape = PaneSplit.DEFAULT, paneMiddleWidthLandscapeDp = 290) }
            Snapshot.sendApplyNotifications()
            repeat(15) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("重置横屏 290dp", 290f, currentMiddlePaneWidthDp())

            // Part 3: 拖到 100dp 松手弹回 160 动画中途，处于中间帧时立刻旋转到竖屏 696×933
            dragDividerSlowToDp(100f)
            var midBeforeRotate = currentMiddlePaneWidthDp()
            for (f in 0 until 15) {
                composeRule.mainClock.advanceTimeByFrame()
                midBeforeRotate = currentMiddlePaneWidthDp()
                if (midBeforeRotate > 105f) break
            }
            assertTrue("旋转前弹回动画必须处于中间态，实际=$midBeforeRotate", midBeforeRotate in 100.5f..155f)
            windowSize.value = DpSize(696.dp, 933.dp)
            Snapshot.sendApplyNotifications()
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("动画中途旋转至竖屏 696x933 必须恢复竖屏独立值 240dp", 240f, currentMiddlePaneWidthDp())
            assertEquals("横屏动画绝对不可串写竖屏持久化", 240, harness.settingsRepo.settingsFlow.value.paneMiddleWidthPortraitDp)
            assertEquals("被打断的横屏动画不可落盘过期 160dp", 290, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 切回横屏 933×696，仍恢复 290dp
            windowSize.value = DpSize(933.dp, 696.dp)
            Snapshot.sendApplyNotifications()
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("切回横屏恢复 290dp", 290f, currentMiddlePaneWidthDp())

            // Part 4: 拖到 60dp 松手收起动画中途，处于中间帧时缩至单栏 411×891
            dragDividerSlowToDp(60f)
            var midBeforeShrink = currentMiddlePaneWidthDp()
            for (f in 0 until 15) {
                composeRule.mainClock.advanceTimeByFrame()
                midBeforeShrink = currentMiddlePaneWidthDp()
                if (midBeforeShrink < 55f) break
            }
            assertTrue("缩窗前收起动画必须处于中间态，实际=$midBeforeShrink", midBeforeShrink in 5f..59.5f)
            windowSize.value = DpSize(411.dp, 891.dp)
            Snapshot.sendApplyNotifications()
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertEquals(240, harness.settingsRepo.settingsFlow.value.paneMiddleWidthPortraitDp)
            assertEquals("离开三栏打断的收起动画不得落盘覆盖 290dp", 290, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
            assertEquals(PaneSplit.DEFAULT, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

            windowSize.value = DpSize(933.dp, 696.dp)
            Snapshot.sendApplyNotifications()
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("从单栏返回横屏 933x696 仍恢复 290dp", 290f, currentMiddlePaneWidthDp())
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    /**
     * 探针 3a：160dp 中栏 + 空右栏 → 打开帖子 → 全屏阅读切换（退出恢复 160dp）：
     * - 空右栏拖动左拉越过 160dp 时每帧严格 >= 160dp、绝不出现 0dp；
     * - 160dp 下点击帖子打开详情后中栏仍保持 160dp；
     * - 全屏阅读隐藏中栏（0dp）后点「显示列表」必须恢复 160dp（不回跳 274dp）。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe3a_160dpEmptyRight_openThread_andFullscreenToggleRestores160() {
        val harness = MultiPaneTestHarness()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                Box(Modifier.size(DpSize(749.dp, 559.dp))) {
                    MultiPaneResizableWindowHost(DpSize(749.dp, 559.dp)) { harness.RenderRoot() }
                }
            }
            repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("749x559 空右栏初始中栏", 274f, currentMiddlePaneWidthDp())

            // 拖至 160dp（空右栏）
            dragDividerSlowToDp(160f)
            repeat(15) { composeRule.mainClock.advanceTimeByFrame() }
            assertApproxDp("空右栏停在 160dp", 160f, currentMiddlePaneWidthDp())
            assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 空右栏继续向左死拖/甩动到 20dp：拖拽途中每帧 + 松手后均不得 < 160dp
            val pxPerDp = composeRule.density.density
            val contentBounds = contentNode().fetchSemanticsNode().boundsInRoot
            val startX = listPaneNodes().fetchSemanticsNodes().single().boundsInRoot.right - contentBounds.left
            val y = contentBounds.height / 2f
            contentNode().performTouchInput {
                down(Offset(startX, y))
                advanceEventTime(16L)
                moveTo(Offset(startX - 20f * pxPerDp, y))
                advanceEventTime(16L)
                moveTo(Offset(20f * pxPerDp, y))
                advanceEventTime(16L)
            }
            composeRule.mainClock.advanceTimeByFrame()
            assertTrue("空右栏拖动中途每帧必须 >= 160dp，实际=${currentMiddlePaneWidthDp()}", currentMiddlePaneWidthDp() >= 159f)
            contentNode().performTouchInput { up() }
            repeat(30) {
                composeRule.mainClock.advanceTimeByFrame()
                assertTrue("空右栏松手后每帧必须 >= 160dp，实际=${currentMiddlePaneWidthDp()}", currentMiddlePaneWidthDp() >= 159f)
            }
            assertApproxDp("空右栏最终仍停在 160dp", 160f, currentMiddlePaneWidthDp())

            // 在 160dp 窄中栏下点开帖子
            composeRule.mainClock.autoAdvance = true
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertApproxDp("160dp 中栏打开帖子后不得跳回 274dp", 160f, currentMiddlePaneWidthDp())
            assertTrue("右栏应大于等于 360dp", currentRightPaneWidthDp() >= 360f)

            // 切换全屏阅读
            composeRule.onNodeWithContentDescription("全屏阅读").performClick()
            composeRule.waitForIdle()
            assertEquals("全屏阅读期间中栏应隐藏", 0, listPaneNodes().fetchSemanticsNodes().size)
            assertApproxDp("全屏阅读右栏应占满 749dp", 749f, currentRightPaneWidthDp())

            // 点击「显示列表」退出全屏 → 必须恢复 160dp
            composeRule.onNodeWithContentDescription("显示列表").performClick()
            composeRule.waitForIdle()
            assertApproxDp("退出全屏阅读后中栏必须恢复 160dp", 160f, currentMiddlePaneWidthDp())
            assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 再进全屏并按系统返回退出 → 同样恢复 160dp
            composeRule.onNodeWithContentDescription("全屏阅读").performClick()
            composeRule.waitForIdle()
            assertEquals(0, listPaneNodes().fetchSemanticsNodes().size)
            harness.hostViewModel.handleBack(ShellPaneLayoutMode.CompactThreePane)
            composeRule.waitForIdle()
            assertApproxDp("返回键退出全屏后中栏必须恢复 160dp", 160f, currentMiddlePaneWidthDp())
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    /**
     * 探针 3b：右栏 ≥ 360dp 硬底线在 520–540dp 内容宽边界，以及真实 679/680dp 窗口断点。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe3b_rightPaneMin360Boundary_contentWidth520To540_andReal680Breakpoint() {
        assertEquals(160, SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP)
        assertEquals(360, SHELL_RIGHT_PANE_MIN_WIDTH_DP)

        fun fakeThreePaneLayout(contentW: Int): ShellPaneLayout {
            val sidebar = 64
            val windowW = sidebar + contentW
            val defaultM = (0.40f * contentW).roundToInt().coerceIn(256, 380)
            return ShellPaneLayout(
                layoutMode = ShellPaneLayoutMode.CompactThreePane,
                navigationMode = ShellNavigationMode.SidebarCollapsed,
                windowWidthDp = windowW,
                sidebarWidthDp = sidebar,
                isSidebarExpanded = false,
                canToggleSidebarPermanent = false,
                middlePaneWidthDp = defaultM,
                rightPaneWidthDp = (contentW - defaultM).coerceAtLeast(0),
            )
        }

        // 纯函数边界验证：510 / 519 / 520 / 521 / 530 / 540
        assertEquals(160..160, resolveMiddlePaneDragRangeDp(fakeThreePaneLayout(510)))
        assertEquals(160..160, resolveMiddlePaneDragRangeDp(fakeThreePaneLayout(519)))
        assertEquals(160..160, resolveMiddlePaneDragRangeDp(fakeThreePaneLayout(520)))
        assertEquals(160..161, resolveMiddlePaneDragRangeDp(fakeThreePaneLayout(521)))
        assertEquals(160..170, resolveMiddlePaneDragRangeDp(fakeThreePaneLayout(530)))
        assertEquals(160..180, resolveMiddlePaneDragRangeDp(fakeThreePaneLayout(540)))

        assertEquals(160, resolveEffectiveMiddlePaneWidthDp(fakeThreePaneLayout(520), true, PaneSplit.DEFAULT, 250))
        assertEquals(161, resolveEffectiveMiddlePaneWidthDp(fakeThreePaneLayout(521), true, PaneSplit.DEFAULT, 250))
        assertEquals(180, resolveEffectiveMiddlePaneWidthDp(fakeThreePaneLayout(540), true, PaneSplit.DEFAULT, 250))

        // 在 MultiPaneReadingContainer 真实挂载中验证 contentWidth = 520dp / 530dp / 540dp 的渲染与拖动右边界
        val contentWidthState = mutableStateOf(520)
        val persistedMiddleState = mutableStateOf<Int?>(250)
        val hostVm = NextAppHostViewModel()
        composeRule.setContent {
            val cw = contentWidthState.value
            val layout = fakeThreePaneLayout(cw)
            HiTheme {
                Box(Modifier.size(cw.dp, 600.dp)) {
                    MultiPaneReadingContainer(
                        paneLayout = layout,
                        appState = NextAppState(selectedThread = ThreadNavArgs("1001", "边界", 2)),
                        hostViewModel = hostVm,
                        contentPadding = PaddingValues(0.dp),
                        persistedPaneSplit = PaneSplit.DEFAULT,
                        persistedMiddleWidthDp = persistedMiddleState.value,
                        onPaneSplitChange = {},
                        onMiddleWidthChange = { persistedMiddleState.value = it },
                        forumSwitchStyle = ForumSwitchStyle.TABS,
                        onOpenSidebarDrawer = null,
                        modifier = Modifier.fillMaxSize().testTag("probe3b_container"),
                        forumContent = { _, _, _ -> Box(Modifier.fillMaxSize()) },
                        detailContent = { _, _, _, _, _ -> Box(Modifier.fillMaxSize()) },
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 520dp 内容宽：250dp 钳制至 160dp，右栏 = 360dp
        assertApproxDp("520dp 内容宽中栏钳制为 160dp", 160f, currentMiddlePaneWidthDp())
        assertApproxDp("520dp 内容宽右栏恰好 360dp", 360f, currentRightPaneWidthDp())

        // 540dp 内容宽：区间 [160, 180]，尝试向右拖到 260dp 必须钳制在 180dp（右栏 360dp）
        contentWidthState.value = 540
        persistedMiddleState.value = 160
        composeRule.waitForIdle()
        assertApproxDp("540dp 内容宽初始 160dp", 160f, currentMiddlePaneWidthDp())
        assertApproxDp("540dp 内容宽右栏 380dp", 380f, currentRightPaneWidthDp())

        val pxPerDp = composeRule.density.density
        val startX = listPaneNodes().fetchSemanticsNodes().single().boundsInRoot.right
        val rootBounds = listPaneNodes().fetchSemanticsNodes().single().boundsInRoot
        val y = rootBounds.height / 2f
        val containerRight = with(composeRule.density) { 540.dp.toPx() }
        composeRule.onNodeWithTag("probe3b_container", useUnmergedTree = true).performTouchInput {
            down(Offset(startX, y))
            advanceEventTime(16L)
            moveTo(Offset(startX + 16f * pxPerDp, y))
            advanceEventTime(16L)
            moveTo(Offset((260f * pxPerDp).coerceAtMost(containerRight - 2f), y))
            advanceEventTime(200L)
            up()
        }
        composeRule.waitForIdle()
        assertApproxDp("540dp 内容宽右拖上限必须钳制在 180dp", 180f, currentMiddlePaneWidthDp())
        assertApproxDp("540dp 内容宽拖到上限后右栏必须 >= 360dp", 360f, currentRightPaneWidthDp())

        // 519dp 内容宽（< 160 + 360）：右拖/持久化也不可大于 160dp
        contentWidthState.value = 519
        persistedMiddleState.value = 250
        composeRule.waitForIdle()
        assertApproxDp("519dp 内容宽中栏钳制在 160dp（不可出现更大可拖宽度）", 160f, currentMiddlePaneWidthDp())
    }

    /**
     * 探针 5：160dp 自定义宽度下的无障碍动作与键盘档位：
     * - 空右栏：状态描述为「自定义宽度 160 dp」，仅暴露「默认宽度」「均衡」（不含「收起列表」）；左方向键不收起，右方向键/Enter/Space 跳到「默认宽度」并清除自定义宽；
     * - 有详情：暴露「收起列表」「默认宽度」「均衡」；左方向键从 160dp 收起至 0dp，右方向键跳到「默认宽度」，A11y「均衡」跳到均衡档并清除自定义宽；
     * - 160dp 自定义宽下中栏顶栏「更多」仍可点击、不与分隔线 48dp 热区冲突。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe5_a11yActionsAndKeyboardPresets_workAt160CustomWidth_andTopBarClicksPassThrough() {
        val harness = MultiPaneTestHarness()
        val res = androidx.test.core.app.ApplicationProvider.getApplicationContext<Application>().resources
        val labelDefault = res.getString(R.string.shell_pane_action_default_width)
        val labelBalanced = res.getString(R.string.shell_pane_action_balanced)
        val labelCollapse = res.getString(R.string.shell_pane_action_collapse_list)
        val expectedCustomState = res.getString(R.string.shell_pane_state_custom_width, 160)

        composeRule.setContent {
            Box(Modifier.size(DpSize(933.dp, 696.dp))) {
                MultiPaneResizableWindowHost(DpSize(933.dp, 696.dp)) { harness.RenderRoot() }
            }
        }
        composeRule.waitForIdle()

        // 1. 拖到 160dp（空右栏）
        dragDividerSlowToDp(160f)
        composeRule.waitForIdle()
        assertApproxDp("933x696 拖至 160dp", 160f, currentMiddlePaneWidthDp())

        val dividerEmpty = dividerNode().fetchSemanticsNode()
        assertEquals(expectedCustomState, dividerEmpty.config[SemanticsProperties.StateDescription])
        val emptyActionLabels = dividerEmpty.config[SemanticsActions.CustomActions].map { it.label }
        assertTrue("空右栏必须保留默认宽度动作", labelDefault in emptyActionLabels)
        assertTrue("空右栏必须保留均衡动作", labelBalanced in emptyActionLabels)
        assertFalse("空右栏不得暴露收起列表动作", labelCollapse in emptyActionLabels)

        // 空右栏 160dp 按左方向键不得收起
        dividerNode().requestFocus()
        dividerNode().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        assertApproxDp("空右栏 160dp 左方向键仍保持 160dp", 160f, currentMiddlePaneWidthDp())
        assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 空右栏 160dp 按右方向键切回默认宽度 298dp 并清除自定义宽度
        dividerNode().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        assertApproxDp("空右栏 160dp 右方向键切回 298dp", 298f, currentMiddlePaneWidthDp())
        assertNull("切回预设档位后必须清除自定义宽度", harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
        assertEquals(PaneSplit.DEFAULT, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

        // 再次拖到 160dp 并打开帖子（有详情内容）
        dragDividerSlowToDp(160f)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        assertApproxDp("打开帖子后保持 160dp", 160f, currentMiddlePaneWidthDp())

        // 160dp 下点击中栏顶栏「更多」必须正常弹出排序菜单（不被 48dp 分隔线热区拦截）
        composeRule.onNode(
            hasContentDescription(res.getString(R.string.forum_action_more)) and hasAnyAncestor(paneMatcher("列表")),
            useUnmergedTree = true,
        ).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(res.getString(R.string.forum_sort_by_reply)).assertIsDisplayed()
        composeRule.onNodeWithText(res.getString(R.string.forum_sort_by_reply)).performClick()
        composeRule.waitForIdle()

        // 验证有详情时无障碍动作含「收起列表」「默认宽度」「均衡」
        val dividerWithDetail = dividerNode().fetchSemanticsNode()
        assertEquals(expectedCustomState, dividerWithDetail.config[SemanticsProperties.StateDescription])
        val detailActionLabels = dividerWithDetail.config[SemanticsActions.CustomActions].map { it.label }
        assertTrue(labelCollapse in detailActionLabels)
        assertTrue(labelDefault in detailActionLabels)
        assertTrue(labelBalanced in detailActionLabels)

        // 160dp 有详情下按左方向键 → 收起为 0dp
        dividerNode().requestFocus()
        dividerNode().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        assertApproxDp("160dp 左方向键收起至 0dp", 0f, currentMiddlePaneWidthDp(), toleranceDp = 0.5f)
        assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 按 Enter 恢复至默认宽度 298dp
        dividerNode().requestFocus()
        dividerNode().performKeyInput { pressKey(Key.Enter) }
        composeRule.waitForIdle()
        assertApproxDp("Enter 恢复默认 298dp", 298f, currentMiddlePaneWidthDp())

        // 再拖到 160dp，用 A11y 动作「均衡」切到 373dp，用「收起列表」切到 0dp，用「默认宽度」切回 298dp
        dragDividerSlowToDp(160f)
        composeRule.waitForIdle()
        assertApproxDp("复拖 160dp", 160f, currentMiddlePaneWidthDp())

        triggerDividerCustomAction(labelBalanced)
        composeRule.waitForIdle()
        assertApproxDp("A11y 均衡切到 373dp", 373f, currentMiddlePaneWidthDp())
        assertEquals(PaneSplit.BALANCED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        dragDividerSlowToDp(160f)
        composeRule.waitForIdle()
        triggerDividerCustomAction(labelCollapse)
        composeRule.waitForIdle()
        assertApproxDp("A11y 收起列表切到 0dp", 0f, currentMiddlePaneWidthDp(), toleranceDp = 0.5f)
        assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

        triggerDividerCustomAction(labelDefault)
        composeRule.waitForIdle()
        assertApproxDp("A11y 默认宽度恢复 298dp", 298f, currentMiddlePaneWidthDp())
        assertEquals(PaneSplit.DEFAULT, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
    }
}
