package net.jejer.hipda.feature.app

import android.app.Application
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.cash.turbine.test
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.DataStoreSettingsRepository
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.ForumReselectCommand
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.forum.ThreadListRow
import net.jejer.hipda.feature.routing.DeepLinkTarget
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.calculateShellPaneLayout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * M2 / U27 验收测试套件：
 * 1. DataStore 自定义中栏宽持久化、重建恢复、越界/损坏回退与 `PaneSplit` 原子互斥（含 `FakeSettingsRepository` 一致性）；
 * 2. 三栏连续拖动停留无回弹、`160dp` 中栏下限与 `360dp` 右栏硬底线、死区收起/回弹（中点 `80dp`）、空右栏每帧 `≥ 160dp`；
 * 3. 同帧 `down→move→up` 与动画打断竞态（`lesson.md` L45）、冷流首帧恢复无闪烁、`220dp × 30sp × 1.3` 跨卡排版校验；
 * 4. 自定义宽度下的无障碍「默认宽度」复位、方向键就近切档与 `stateDescription`；
 * 5. 「论坛」重选全形态语义（单栏 / `640dp` 图标轨 / 铰链双栏有帖先回列表保滚动位 `0` 请求；列表态与三栏态 `400ms` 单击回顶 / 双击刷新 `≤ 1` 批 / 三连击不重复 / 刷新中不并发 / 切换清空窗口 / 一次性无重放 / 胶囊拖拽取消不误触）。
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class MultiPaneContinuousDragAndReselectTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private fun paneMatcher(title: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    private fun createDataStore(file: File, scope: CoroutineScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { file },
        )

    // ---- 1. DataStore & FakeSettingsRepository 连续宽度持久化、原子互斥与边界校验 ----

    @Test
    fun dataStoreAndFakeRepo_paneMiddleWidth_persistsMutuallyExclusiveWithSplit_andSanitizesCorruptedValues() = runTest {
        val file = File(tempFolder.newFolder(), "m2_settings.preferences_pb")
        val scope1 = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        try {
            val ds1 = createDataStore(file, scope1)
            val repo1: SettingsRepository = DataStoreSettingsRepository(ds1)
            val initial = repo1.settings.first()
            assertNull(initial.paneMiddleWidthPortraitDp)
            assertNull(initial.paneMiddleWidthLandscapeDp)

            // 写入均衡档后再写自定义宽：同事务内 paneSplit 归 DEFAULT，互不干扰另一方向
            repo1.setPaneSplitLandscape(PaneSplit.BALANCED)
            repo1.setPaneSplitPortrait(PaneSplit.COLLAPSED)
            repo1.setPaneMiddleWidthLandscapeDp(340)
            val afterLand = repo1.settings.first()
            assertEquals(340, afterLand.paneMiddleWidthLandscapeDp)
            assertEquals(PaneSplit.DEFAULT, afterLand.paneSplitLandscape)
            assertEquals(PaneSplit.COLLAPSED, afterLand.paneSplitPortrait)
            assertNull(afterLand.paneMiddleWidthPortraitDp)

            repo1.setPaneMiddleWidthPortraitDp(235)
            val afterPort = repo1.settings.first()
            assertEquals(235, afterPort.paneMiddleWidthPortraitDp)
            assertEquals(PaneSplit.DEFAULT, afterPort.paneSplitPortrait)
            assertEquals(340, afterPort.paneMiddleWidthLandscapeDp)

            // 切回预设档：同事务移除对应自定义宽
            repo1.setPaneSplitLandscape(PaneSplit.BALANCED)
            val afterSplitReset = repo1.settings.first()
            assertEquals(PaneSplit.BALANCED, afterSplitReset.paneSplitLandscape)
            assertNull(afterSplitReset.paneMiddleWidthLandscapeDp)
            assertEquals(235, afterSplitReset.paneMiddleWidthPortraitDp)

            // 再次写入横屏合法宽后验证跨仓库重建持久化
            repo1.setPaneMiddleWidthLandscapeDp(312)
        } finally {
            scope1.cancel()
            advanceUntilIdle()
            scope1.coroutineContext[Job]?.join()
        }

        val scope2 = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        try {
            val ds2 = createDataStore(file, scope2)
            val repo2: SettingsRepository = DataStoreSettingsRepository(ds2)
            val restored = repo2.settings.first()
            assertEquals(235, restored.paneMiddleWidthPortraitDp)
            assertEquals(312, restored.paneMiddleWidthLandscapeDp)
            assertEquals(PaneSplit.DEFAULT, restored.paneSplitPortrait)
            assertEquals(PaneSplit.DEFAULT, restored.paneSplitLandscape)

            // 写入下限 160 可正常持久化，写入 < 160（159）或 null 移除键
            repo2.setPaneMiddleWidthPortraitDp(160)
            assertEquals(160, repo2.settings.first().paneMiddleWidthPortraitDp)
            repo2.setPaneMiddleWidthPortraitDp(159)
            repo2.setPaneMiddleWidthLandscapeDp(null)
            val afterInvalidWrite = repo2.settings.first()
            assertNull(afterInvalidWrite.paneMiddleWidthPortraitDp)
            assertNull(afterInvalidWrite.paneMiddleWidthLandscapeDp)

            // 磁盘损坏 / 越界值（159）安全回退 null
            ds2.edit { prefs ->
                prefs[intPreferencesKey("pane_middle_width_portrait_dp")] = 159
                prefs[stringPreferencesKey("pane_middle_width_landscape_dp")] = "bad_value"
            }
            val afterCorrupt = repo2.settings.first()
            assertNull("小于 160dp 的脏值（159）必须回退 null", afterCorrupt.paneMiddleWidthPortraitDp)
            assertNull("类型损坏值必须回退 null", afterCorrupt.paneMiddleWidthLandscapeDp)
        } finally {
            scope2.cancel()
            advanceUntilIdle()
            scope2.coroutineContext[Job]?.join()
        }

        // FakeSettingsRepository 与真实 DataStore 严格保持相同语义
        val fake = FakeSettingsRepository()
        fake.setPaneSplitLandscape(PaneSplit.BALANCED)
        fake.setPaneMiddleWidthLandscapeDp(340)
        assertEquals(340, fake.settings.value.paneMiddleWidthLandscapeDp)
        assertEquals(PaneSplit.DEFAULT, fake.settings.value.paneSplitLandscape)

        fake.setPaneSplitLandscape(PaneSplit.COLLAPSED)
        assertNull(fake.settings.value.paneMiddleWidthLandscapeDp)
        assertEquals(PaneSplit.COLLAPSED, fake.settings.value.paneSplitLandscape)

        fake.setPaneMiddleWidthPortraitDp(159)
        assertNull(fake.settings.value.paneMiddleWidthPortraitDp)
        fake.setPaneMiddleWidthPortraitDp(SHELL_MIDDLE_PANE_DRAG_MIN_WIDTH_DP)
        assertEquals(160, fake.settings.value.paneMiddleWidthPortraitDp)
        assertEquals(PaneSplit.DEFAULT, fake.settings.value.paneSplitPortrait)
    }

    // ---- 2. 连续拖动无回弹、160dp 与 360dp 双硬底线、死区规则 ----

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun continuousDrag_w749AndW933_stopsAtCustomWidthWithoutRebound_andGuards160And360HardFloors() {
        val harness = MultiPaneTestHarness()
        val windowSize = mutableStateOf(DpSize(749.dp, 559.dp))
        composeRule.setContent {
            Box(Modifier.size(windowSize.value)) {
                MultiPaneResizableWindowHost(windowSize.value) { harness.RenderRoot() }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        val density = composeRule.density
        assertEquals(274f, readPaneWidthDp("列表"), 1f)

        // 749×559：向左拖 39dp -> 235dp，松手停在 235dp 不弹回 274dp
        dragDividerByDp(-39f, steps = 3)
        composeRule.waitForIdle()
        assertEquals("749×559 应停留在自定义 235dp 不回弹", 235f, readPaneWidthDp("列表"), 1f)
        assertEquals(235, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
        assertEquals(PaneSplit.DEFAULT, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)

        // 继续向左拖 75dp -> 160dp 精确到达连续下限（单步越过 touchSlop）
        val densityPx = composeRule.density
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            moveBy(Offset(with(densityPx) { -95.dp.toPx() }, 0f))
            advanceEventTime(16L)
            moveBy(Offset(with(densityPx) { 20.dp.toPx() }, 0f))
            advanceEventTime(16L)
            up()
        }
        composeRule.waitForIdle()
        assertEquals("连续拖动下限必须可达 160dp", 160f, readPaneWidthDp("列表"), 1f)
        assertEquals("右栏宽应为 525dp ≥ 360dp", 525f, readPaneWidthDp("正文"), 1f)
        assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 向右大幅拖动：每帧右栏必须 ≥ 360dp（749 - 64 - 360 = 325dp）
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                down(center)
                repeat(8) {
                    moveBy(Offset(with(density) { 40.dp.toPx() }, 0f))
                    advanceEventTime(16L)
                }
            }
            composeRule.mainClock.advanceTimeByFrame()
            assertTrue("拖动中右栏每帧必须 ≥ 360dp", readPaneWidthDp("正文") >= 359.5f)
            assertTrue("拖动中中栏每帧必须 ≤ 325dp", readPaneWidthDp("列表") <= 325.5f)
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput { up() }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(325f, readPaneWidthDp("列表"), 1f)
        assertEquals(360f, readPaneWidthDp("正文"), 1f)

        // 切到 933×696：先向左拖到 160dp 停住不回弹并持久化 160
        harness.settingsRepo.updateSettings { it.copy(paneMiddleWidthLandscapeDp = null, paneSplitLandscape = PaneSplit.DEFAULT) }
        windowSize.value = DpSize(933.dp, 696.dp)
        composeRule.waitForIdle()
        assertEquals(298f, readPaneWidthDp("列表"), 1f)

        dragDividerByDp(-138f, steps = 3)
        composeRule.waitForIdle()
        assertEquals("933×696 连续拖动下限必须停留在 160dp 不回弹", 160f, readPaneWidthDp("列表"), 1f)
        assertEquals("933×696 拖到 160dp 后右栏应为 586dp ≥ 360dp", 586f, readPaneWidthDp("正文"), 1f)
        assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 回到默认 298dp 再拖至 340dp 自定义宽（非 298 默认、非 373 均衡）
        invokeDividerAction("默认宽度")
        composeRule.waitForIdle()
        assertEquals(298f, readPaneWidthDp("列表"), 1f)

        dragDividerByDp(42f, steps = 3)
        composeRule.waitForIdle()
        assertEquals("933×696 应停留在自定义 340dp 不回弹", 340f, readPaneWidthDp("列表"), 1f)
        assertEquals(406f, readPaneWidthDp("正文"), 1f)
        assertEquals(340, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 拖到 933 最大值 386dp，再缩窄窗口到 749×559：自动钳制至 325dp 守住右栏 ≥ 360dp
        dragDividerByDp(120f, steps = 4)
        composeRule.waitForIdle()
        assertEquals(386f, readPaneWidthDp("列表"), 1f)
        assertEquals(360f, readPaneWidthDp("正文"), 1f)

        windowSize.value = DpSize(749.dp, 559.dp)
        composeRule.waitForIdle()
        assertEquals("窗口缩窄时自定义宽必须自动钳制守住右栏 ≥ 360dp", 325f, readPaneWidthDp("列表"), 1f)
        assertTrue(readPaneWidthDp("正文") >= 359.5f)
    }

    @Test
    fun rightPaneHardFloor_contentWidthBelow160Plus360_hasNoDraggableRange_andPreservesSidebarAndDefaultConstants() {
        fun threePaneLayout(contentWidthDp: Int, sidebarWidthDp: Int = 64) = net.jejer.hipda.ui.shell.ShellPaneLayout(
            layoutMode = ShellPaneLayoutMode.CompactThreePane,
            navigationMode = net.jejer.hipda.ui.shell.ShellNavigationMode.SidebarCollapsed,
            windowWidthDp = contentWidthDp + sidebarWidthDp,
            sidebarWidthDp = sidebarWidthDp,
            isSidebarExpanded = false,
            canToggleSidebarPermanent = false,
            middlePaneWidthDp = 256,
            rightPaneWidthDp = (contentWidthDp - 256).coerceAtLeast(0),
        )

        // 内容宽不足 160 + 360 = 520 时不出现可拖区间（退化为单点 160..160）
        for (contentW in listOf(480, 500, 519, 520)) {
            val range = resolveMiddlePaneDragRangeDp(threePaneLayout(contentW))
            assertEquals("contentWidthDp=$contentW 应退化为单点 160..160 无可拖区间", 160..160, range)
        }
        // 内容宽超过 160 + 360 时才出现可拖区间，且右栏始终 ≥ 360dp
        assertEquals(160..161, resolveMiddlePaneDragRangeDp(threePaneLayout(521)))
        assertEquals(160..325, resolveMiddlePaneDragRangeDp(calculateShellPaneLayout(749f, 559f, hasDetailContent = true)))
        assertEquals(160..386, resolveMiddlePaneDragRangeDp(calculateShellPaneLayout(933f, 696f, hasDetailContent = true)))

        // 窄窗（< 680dp）不进入三栏、无分隔线锚点
        val narrow679 = calculateShellPaneLayout(679f, 700f, hasDetailContent = true)
        assertFalse(narrow679.isThreePane)
        assertTrue(resolvePaneSplitAnchors(narrow679, hasDetailContent = true).isEmpty())

        // 确认左栏展开上限（220）与默认中栏下限（256）未被误改
        assertEquals(220, net.jejer.hipda.ui.shell.SHELL_SIDEBAR_EXPANDED_MAX_WIDTH_DP)
        assertEquals(256, net.jejer.hipda.ui.shell.SHELL_MIDDLE_PANE_MIN_WIDTH_DP)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun continuousDrag_deadZoneBelow80Collapses_between80And160ReboundsTo160_andLeftFlingCollapses() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        val density = composeRule.density
        // 1. 慢拖至 90dp（位于 [80dp, 160dp) 且松手前停顿归零速度）-> 弹回 160dp 并持久化 160
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            repeat(4) {
                moveBy(Offset(with(density) { -46.dp.toPx() }, 0f))
                advanceEventTime(60L)
            }
            advanceEventTime(220L)
            up()
        }
        composeRule.waitForIdle()
        assertEquals("停在 [80dp, 160dp)（90dp）且无向左甩手应弹回 160dp", 160f, readPaneWidthDp("列表"), 1f)
        assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 2. 慢拖至 60dp（< 80dp，授权将原 80dp 死区用例改为 60dp）-> 吸附 0dp 收起并持久化 COLLAPSED（同步清除自定义宽）
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            repeat(5) {
                moveBy(Offset(with(density) { -20.dp.toPx() }, 0f))
                advanceEventTime(60L)
            }
            advanceEventTime(220L)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNode(paneMatcher("列表")).assertDoesNotExist()
        assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 2b. 恢复默认后慢拖至 70dp（< 80dp 新中点）-> 吸附 0dp 收起并持久化 COLLAPSED
        invokeDividerAction("默认宽度")
        composeRule.waitForIdle()
        assertEquals(274f, readPaneWidthDp("列表"), 1f)
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            repeat(6) {
                moveBy(Offset(with(density) { -34.dp.toPx() }, 0f))
                advanceEventTime(60L)
            }
            advanceEventTime(220L)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNode(paneMatcher("列表")).assertDoesNotExist()
        assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 3. 恢复默认后在 [80dp, 160dp)（约 124dp）以向左初速达阈值松手 -> 直接吸附 0dp 收起
        invokeDividerAction("默认宽度")
        composeRule.waitForIdle()
        assertEquals(274f, readPaneWidthDp("列表"), 1f)
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            moveBy(Offset(with(density) { -75.dp.toPx() }, 0f))
            advanceEventTime(16L)
            moveBy(Offset(with(density) { -75.dp.toPx() }, 0f))
            advanceEventTime(16L)
            up()
        }
        composeRule.waitForIdle()
        composeRule.onNode(paneMatcher("列表")).assertDoesNotExist()
        assertEquals(PaneSplit.COLLAPSED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun continuousDrag_emptyRightPane_enforces160FloorEveryFrame_andOmitsCollapse() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        val labels = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
            .fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }
        assertFalse("空右栏绝不可暴露「收起列表」", "收起列表" in labels)

        val density = composeRule.density
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput { down(center) }
            repeat(8) { step ->
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                    moveBy(Offset(with(density) { -35.dp.toPx() }, 0f), delayMillis = 16L)
                }
                composeRule.mainClock.advanceTimeByFrame()
                val wDp = readPaneWidthDp("列表")
                assertTrue("空右栏拖动中第 $step 帧中栏宽 ${wDp}dp 跌破 160dp 底线", wDp >= 159.5f)
            }
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput { up() }
            repeat(6) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                val wDp = readPaneWidthDp("列表")
                assertTrue("空右栏松手后第 $frame 帧中栏宽 ${wDp}dp 跌破 160dp 底线", wDp >= 159.5f)
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(160f, readPaneWidthDp("列表"), 1f)
        assertEquals(160, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun continuousDrag_sameFrameDownMoveUp_andMidAnimationInterrupt_noJumpBackOrLockup() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        val density = composeRule.density
        composeRule.mainClock.autoAdvance = false
        try {
            // 1. 同帧 down -> move -> up（0ms 间隔），立即落位 235dp 且绝不回跳旧偏移 274dp
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                down(center)
                moveBy(Offset(with(density) { -39.dp.toPx() }, 0f))
                up()
            }
            composeRule.mainClock.advanceTimeByFrame()
            assertEquals("同帧 down→move→up 后首帧即应停在 235dp，不得回跳 274dp", 235f, readPaneWidthDp("列表"), 1f)
            assertEquals(235, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

            // 2. 启动从 235dp -> 325dp（均衡）过渡动画，中途第 2 帧再次按下并向左拖 25dp，确认同步打断无回跳无锁死
            invokeDividerAction("均衡")
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            val midAnimW = readPaneWidthDp("列表")
            assertTrue("动画中段应离开起点 235dp 且未达终点 325dp，实际=$midAnimW", midAnimW > 236f && midAnimW < 324f)

            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                down(center)
                moveBy(Offset(with(density) { -20.dp.toPx() }, 0f), delayMillis = 0L)
                up()
            }
            composeRule.mainClock.advanceTimeByFrame()
            val afterInterruptW = readPaneWidthDp("列表")
            assertEquals("打断动画接管拖动后必须停在 midAnimW - 20dp", midAnimW - 20f, afterInterruptW, 2f)

            // 再推 15 帧，确认旧均衡动画不会继续抢回 325dp
            repeat(15) { composeRule.mainClock.advanceTimeByFrame() }
            assertEquals("旧动画被取消后不得继续把宽度拉回 325dp", afterInterruptW, readPaneWidthDp("列表"), 1.5f)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(PaneSplit.DEFAULT, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNotNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
    }

    /**
     * 闭合 R-M2 B1 & S2：
     * 1. 真实 DataStore + 三栏容器在死区吸附动画中途离开页面（卸载销毁）后再进入，UI 宽度与 DataStore 持久化宽度严格一致；
     * 2. `PaneDividerController` 过渡协程被取消时绝不吞异常，也不在未持久化前提下强跳 `targetPx` 致 UI 与 DataStore 失步；
     * 3. 从 `COLLAPSED` 关闭帖子切为空右栏时首帧即落位 `DEFAULT(274dp)`，无 `SideEffect` 1 帧 `160dp` 滞后。
     */
    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun continuousDrag_midAnimationLeaveAndDispose_preservesDataStoreConsistency_andNoSingleFrameLagOnEmptyFallback() {
        val file = File(tempFolder.newFolder(), "m2_mid_anim_dispose.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = PreferenceDataStoreFactory.create(scope = dsScope) { file }
            val repo = DataStoreSettingsRepository(ds)
            runBlocking { repo.setPaneMiddleWidthLandscapeDp(250) }
            val hostVm = NextAppHostViewModel(repo, null, null, null, 1)
            hostVm.openThread(ThreadNavArgs("1001", "标题", 2))
            val mounted = mutableStateOf(true)
            val layout = calculateShellPaneLayout(749f, 559f, hasDetailContent = true)
            var capturedScope: CoroutineScope? = null

            composeRule.setContent {
                capturedScope = rememberCoroutineScope()
                val settings = repo.settings.collectAsState(initial = AppSettings(paneMiddleWidthLandscapeDp = 250)).value
                val appState = hostVm.state.collectAsState().value
                HiTheme {
                    if (mounted.value) {
                        MultiPaneReadingContainer(
                            paneLayout = layout,
                            appState = appState,
                            hostViewModel = hostVm,
                            contentPadding = PaddingValues(0.dp),
                            persistedPaneSplit = settings.paneSplitLandscape,
                            persistedMiddleWidthDp = settings.paneMiddleWidthLandscapeDp,
                            onPaneSplitChange = { hostVm.persistPaneSplit(true, it) },
                            onMiddleWidthChange = { hostVm.persistPaneMiddleWidth(true, it) },
                            forumSwitchStyle = ForumSwitchStyle.TABS,
                            onOpenSidebarDrawer = null,
                            forumContent = { _, _, _ -> Text("列表正文") },
                            detailContent = { _, _, _, _, _ -> Text("详情正文") },
                        )
                    }
                }
            }
            composeRule.waitForIdle()
            assertEquals(250f, readPaneWidthDp("列表"), 1f)

            // Part A：死区慢拖至 70dp 松手触发 70dp -> 0dp 收起动画，中途第 2 帧卸载销毁容器，再重新挂载
            val density = composeRule.density
            composeRule.mainClock.autoAdvance = false
            try {
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                    down(center)
                    repeat(6) {
                        moveBy(Offset(with(density) { -30.dp.toPx() }, 0f), delayMillis = 50L)
                    }
                    advanceEventTime(220L)
                    up()
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                val midW = readPaneWidthDp("列表")
                assertTrue("收起动画中途应位于 (5dp, 69dp)，实际=$midW", midW > 5f && midW < 69f)
                assertEquals(250, runBlocking { repo.settings.first().paneMiddleWidthLandscapeDp })

                // 中途离开/销毁容器（显式冲刷快照确保当帧卸载整个三栏容器，取消 rememberCoroutineScope）
                composeRule.runOnIdle {
                    mounted.value = false
                    Snapshot.sendApplyNotifications()
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).assertDoesNotExist()
                composeRule.onNode(paneMatcher("列表")).assertDoesNotExist()
                // 再推 20 帧确认已取消的动画不会偷偷完成并写入 DataStore
                repeat(20) { composeRule.mainClock.advanceTimeByFrame() }
                val afterLeave = runBlocking { repo.settings.first() }
                assertEquals("动画中途离开不得写入未完成的 COLLAPSED", PaneSplit.DEFAULT, afterLeave.paneSplitLandscape)
                assertEquals("动画中途离开 DataStore 必须保留原宽度 250dp", 250, afterLeave.paneMiddleWidthLandscapeDp)

                // 重新进入容器，UI 渲染宽度必须与 DataStore 一致（250dp）
                composeRule.runOnIdle {
                    mounted.value = true
                    Snapshot.sendApplyNotifications()
                }
                repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
                assertEquals("重新进入页面后 UI 宽度必须与 DataStore 一致（250dp）", 250f, readPaneWidthDp("列表"), 1f)

                // Part B：直接验证 PaneDividerController 协程作用域中途取消时不强跳未持久化的 targetPx
                val baseScope = requireNotNull(capturedScope)
                val childJob = Job(baseScope.coroutineContext[Job])
                val childScope = CoroutineScope(baseScope.coroutineContext + childJob)
                val controller = PaneDividerController(initialPx = 500f, scope = childScope)
                var persistedOnComplete: PaneSplit? = null
                controller.animateTo(targetPx = 0f, reducedMotion = false) { persistedOnComplete = PaneSplit.COLLAPSED }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                assertTrue("取消前控制器应处于动画中段，widthPx=${controller.widthPx}", controller.isAnimating && controller.widthPx > 10f && controller.widthPx < 495f)
                childScope.cancel()
                composeRule.mainClock.advanceTimeByFrame()
                assertNull("取消后不得触发 onComplete 持久化", persistedOnComplete)
                assertFalse("取消后 isAnimating 必须归 false", controller.isAnimating)
                assertTrue("取消后未持久化时不得把 widthPx 强跳至 0f，widthPx=${controller.widthPx}", controller.widthPx > 10f)

                // Part C（S2）：COLLAPSED 下关帖变空右栏，首帧即落 DEFAULT(274dp) 无 1 帧 160dp 滞后
                runBlocking { repo.setPaneSplitLandscape(PaneSplit.COLLAPSED) }
                repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
                composeRule.onNode(paneMatcher("列表")).assertDoesNotExist()

                hostVm.closeThread()
                composeRule.mainClock.advanceTimeByFrame()
                assertEquals("空右栏回退首帧即应为 DEFAULT 274dp，无 1 帧 160dp 滞后", 274f, readPaneWidthDp("列表"), 1f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        } finally {
            dsScope.cancel()
            runBlocking { dsScope.coroutineContext[Job]?.join() }
            file.delete()
        }
    }

    /**
     * 闭合 V-M2 第二轮 probe2c 场景 3：
     * 1. 横屏三栏（933×696，预置 paneMiddleWidthLandscapeDp=300、paneSplitPortrait=DEFAULT）触发折叠动画中途，
     *    将窗口缩为竖屏单栏（411×891）并驻留跑完 70 帧再扩回 933×696：
     *    三栏局部作用域必须随离栏立即取消动画协程，既不污染竖屏 paneSplitPortrait，也不在离栏后写入横屏 COLLAPSED，回三栏 UI 与 DataStore 恒为 300dp；
     * 2. 即便动画进行中回调切换为另一方向，持久化仍严格绑定动画启动时的方向回调，绝不跨方向串写。
     */
    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun continuousDrag_midCollapseShrinkToPortraitSinglePaneAndStay_cancelsThreePaneAnimationWithoutPollutingPortrait() {
        val file = File(tempFolder.newFolder(), "m2_shrink_single_pane.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = createDataStore(file, dsScope)
            val repo = DataStoreSettingsRepository(ds)
            runBlocking {
                repo.setPaneSplitPortrait(PaneSplit.DEFAULT)
                repo.setPaneMiddleWidthLandscapeDp(300)
            }
            val harness = MultiPaneTestHarness()
            val hostVm = NextAppHostViewModel(repo, null, null, null, 1)
            val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))

            composeRule.setContent {
                Box(Modifier.size(windowSize.value)) {
                    MultiPaneResizableWindowHost(windowSize.value) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                            NextAppRoot(
                                settingsFlow = repo.settings,
                                currentAccountFlow = harness.authRepo.currentAccount,
                                smsUnreadCountFlow = harness.smsUnread,
                                notifyUnreadCountFlow = harness.notifyUnread,
                                imageLoader = OfflineTestImageLoader,
                                hostViewModel = hostVm,
                                forumViewModel = harness.forumViewModel,
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertEquals(300f, readPaneWidthDp("列表"), 1f)

            val density = composeRule.density
            composeRule.mainClock.autoAdvance = false
            try {
                // 在 933×696 横屏三栏把分隔线拖入 < 80dp 死区（约 69dp）并松手，启动收起动画
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                    down(center)
                    repeat(7) {
                        moveBy(Offset(with(density) { -33.dp.toPx() }, 0f), delayMillis = 45L)
                    }
                    advanceEventTime(220L)
                    up()
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                val midW = readPaneWidthDp("列表")
                assertTrue("收起动画中途应位于 (5dp, 95dp)，实际=$midW", midW > 5f && midW < 95f)

                // 动画飞行中途缩窄至竖屏单栏 411×891 并驻留 70 帧（远超完整 spring 时长）
                composeRule.runOnIdle {
                    windowSize.value = DpSize(411.dp, 891.dp)
                    Snapshot.sendApplyNotifications()
                }
                repeat(70) { composeRule.mainClock.advanceTimeByFrame() }
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).assertDoesNotExist()

                val afterShrink = runBlocking { repo.settings.first() }
                assertEquals("横屏折叠动画中途缩单栏驻留：绝不得污染竖屏 paneSplitPortrait", PaneSplit.DEFAULT, afterShrink.paneSplitPortrait)
                assertNull("横屏操作绝不得污染竖屏 paneMiddleWidthPortraitDp", afterShrink.paneMiddleWidthPortraitDp)
                assertEquals("离开三栏布局必须立即取消动画协程，横屏原自定义宽 300dp 保持不变", 300, afterShrink.paneMiddleWidthLandscapeDp)
                assertEquals("离开三栏后横屏档位不得被孤儿协程改为 COLLAPSED", PaneSplit.DEFAULT, afterShrink.paneSplitLandscape)

                // 扩回 933×696 三栏，UI 与 DataStore 宽度均保持 300dp 且右栏 ≥ 360dp
                composeRule.runOnIdle {
                    windowSize.value = DpSize(933.dp, 696.dp)
                    Snapshot.sendApplyNotifications()
                }
                repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
                assertEquals("回三栏后中栏宽度应与 DataStore 保持 300dp", 300f, readPaneWidthDp("列表"), 1f)
                assertTrue("回三栏后右栏必须 ≥ 360dp", readPaneWidthDp("正文") >= 359.5f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        } finally {
            dsScope.cancel()
            runBlocking { dsScope.coroutineContext[Job]?.join() }
            file.delete()
        }
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun continuousDrag_orientationCallbackCapturedAtAnimationStart_neverWritesNewOrientationKey() {
        val hostVm = NextAppHostViewModel()
        hostVm.openThread(ThreadNavArgs("1001", "标题", 2))
        val layout = calculateShellPaneLayout(749f, 559f, hasDetailContent = true)
        val landscapeWrites = mutableListOf<PaneSplit>()
        val portraitWrites = mutableListOf<PaneSplit>()
        val isLandscape = mutableStateOf(true)

        composeRule.setContent {
            val landscapeNow = isLandscape.value
            HiTheme {
                MultiPaneReadingContainer(
                    paneLayout = layout,
                    appState = hostVm.state.value,
                    hostViewModel = hostVm,
                    contentPadding = PaddingValues(0.dp),
                    persistedPaneSplit = PaneSplit.DEFAULT,
                    persistedMiddleWidthDp = null,
                    onPaneSplitChange = { split -> if (landscapeNow) landscapeWrites += split else portraitWrites += split },
                    onMiddleWidthChange = {},
                    forumSwitchStyle = ForumSwitchStyle.TABS,
                    onOpenSidebarDrawer = null,
                    forumContent = { _, _, _ -> Text("列表正文") },
                    detailContent = { _, _, _, _, _ -> Text("详情正文") },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        try {
            // 横屏启动切档动画（DEFAULT -> BALANCED），第 2 帧切换方向回调为竖屏，动画结束时仍只写入动画启动时的横屏键
            invokeDividerAction("均衡")
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.runOnIdle {
                isLandscape.value = false
                Snapshot.sendApplyNotifications()
            }
            repeat(60) { composeRule.mainClock.advanceTimeByFrame() }
            assertEquals("动画启动于横屏，完成后只允许写入横屏键", listOf(PaneSplit.BALANCED), landscapeWrites)
            assertTrue("动画中途方向回调切换后绝不得写入竖屏键：$portraitWrites", portraitWrites.isEmpty())
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
    }

    /**
     * U27 验收 5（M2 V 第二轮回归）：
     * 从 300dp 快速甩到 160dp 附近触发死区动画（回弹至 160dp 或快速左甩收起至 0dp），
     * 动画飞行中途分别缩到竖屏单栏（411×891）与旋转到竖屏三栏（744×860）：
     * 绝不向竖屏持久化键串写任何值，且离栏时立即取消协程不回写旧方向。
     */
    @Test
    @Config(qualifiers = "w933dp-h860dp-xhdpi")
    fun continuousDrag_fastFlickNear160From300_midAnimationRotateOrShrinkToPortrait_neverCrossWritesOrientation() {
        val file = File(tempFolder.newFolder(), "u27_flick160_rotate_race.preferences_pb")
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val ds = createDataStore(file, dsScope)
            val repo = DataStoreSettingsRepository(ds)
            runBlocking {
                repo.setPaneSplitPortrait(PaneSplit.DEFAULT)
                repo.setPaneMiddleWidthLandscapeDp(300)
            }
            val harness = MultiPaneTestHarness()
            val hostVm = NextAppHostViewModel(repo, null, null, null, 1)
            val windowSize = mutableStateOf(DpSize(933.dp, 696.dp))

            composeRule.setContent {
                Box(Modifier.size(windowSize.value)) {
                    MultiPaneResizableWindowHost(windowSize.value) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                            NextAppRoot(
                                settingsFlow = repo.settings,
                                currentAccountFlow = harness.authRepo.currentAccount,
                                smsUnreadCountFlow = harness.smsUnread,
                                notifyUnreadCountFlow = harness.notifyUnread,
                                imageLoader = OfflineTestImageLoader,
                                hostViewModel = hostVm,
                                forumViewModel = harness.forumViewModel,
                            )
                        }
                    }
                }
            }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertEquals(300f, readPaneWidthDp("列表"), 1f)

            val density = composeRule.density
            composeRule.mainClock.autoAdvance = false
            try {
                // 场景 A：300dp 拖入死区约 100dp（[80, 160)）松手启动回弹至 160dp 动画，中途缩到竖屏单栏 411×891
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                    down(center)
                    repeat(5) {
                        moveBy(Offset(with(density) { -40.dp.toPx() }, 0f), delayMillis = 45L)
                    }
                    advanceEventTime(220L)
                    up()
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                val midReboundW = readPaneWidthDp("列表")
                assertTrue("100dp -> 160dp 回弹中途应位于 (100dp, 159dp)，实际=$midReboundW", midReboundW > 100f && midReboundW < 159f)

                composeRule.runOnIdle {
                    windowSize.value = DpSize(411.dp, 891.dp)
                    Snapshot.sendApplyNotifications()
                }
                repeat(70) { composeRule.mainClock.advanceTimeByFrame() }
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).assertDoesNotExist()

                val afterShrink = runBlocking { repo.settings.first() }
                assertEquals("回弹动画中途缩到竖屏单栏不得串写竖屏 split", PaneSplit.DEFAULT, afterShrink.paneSplitPortrait)
                assertNull("回弹动画中途缩到竖屏单栏不得串写竖屏自定义宽", afterShrink.paneMiddleWidthPortraitDp)
                assertEquals("离栏取消回弹动画后横屏应保持 300dp", 300, afterShrink.paneMiddleWidthLandscapeDp)

                // 恢复 933×696，确认 UI 回到 300dp
                composeRule.runOnIdle {
                    windowSize.value = DpSize(933.dp, 696.dp)
                    Snapshot.sendApplyNotifications()
                }
                repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
                assertEquals(300f, readPaneWidthDp("列表"), 1f)

                // 场景 B：从 300dp 快速向左甩到 160dp 附近（约 140dp，高左速触发 140dp -> 0dp 收起动画），中途直接旋转到竖屏三栏 744×860
                composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
                    down(center)
                    moveBy(Offset(with(density) { -80.dp.toPx() }, 0f), delayMillis = 16L)
                    moveBy(Offset(with(density) { -80.dp.toPx() }, 0f), delayMillis = 16L)
                    up()
                }
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.mainClock.advanceTimeByFrame()
                val midFlickW = readPaneWidthDp("列表")
                assertTrue("140dp 甩手收起中途应位于 (5dp, 140dp)，实际=$midFlickW", midFlickW > 5f && midFlickW < 140f)

                composeRule.runOnIdle {
                    windowSize.value = DpSize(744.dp, 860.dp)
                    Snapshot.sendApplyNotifications()
                }
                repeat(70) { composeRule.mainClock.advanceTimeByFrame() }

                val afterRotate = runBlocking { repo.settings.first() }
                assertEquals("横屏甩手动画中途旋转至竖屏三栏不得串写竖屏 paneSplitPortrait", PaneSplit.DEFAULT, afterRotate.paneSplitPortrait)
                assertNull("横屏甩手动画中途旋转至竖屏三栏不得串写竖屏自定义宽", afterRotate.paneMiddleWidthPortraitDp)
                assertEquals("竖屏三栏（744×860）应保持自身默认宽 272dp", 272f, readPaneWidthDp("列表"), 1f)
            } finally {
                composeRule.mainClock.autoAdvance = true
            }
        } finally {
            dsScope.cancel()
            runBlocking { dsScope.coroutineContext[Job]?.join() }
            file.delete()
        }
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun coldSettingsFlow_restoresPersistedCustomMiddleWidthOnFirstFrameWithoutFlash() {
        val gate = CompletableDeferred<AppSettings>()
        val coldFlow = flow { emit(gate.await()) }
        val harness = MultiPaneTestHarness()
        val observedListWidths = mutableListOf<Float>()
        val density = composeRule.density

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = coldFlow,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread,
                        notifyUnreadCountFlow = harness.notifyUnread,
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            repeat(3) {
                composeRule.mainClock.advanceTimeByFrame()
                assertTrue(composeRule.onAllNodes(paneMatcher("列表")).fetchSemanticsNodes().isEmpty())
            }
            gate.complete(AppSettings(paneMiddleWidthLandscapeDp = 340))
            repeat(8) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(paneMatcher("列表")).fetchSemanticsNodes().firstOrNull()?.let { node ->
                    observedListWidths.add(with(density) { node.boundsInRoot.width.toDp().value })
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(observedListWidths.isNotEmpty())
        assertEquals("冷流首帧必须直接渲染自定义宽 340dp，不得先闪 298dp", 340f, observedListWidths.first(), 1f)
    }

    // ---- 3. 自定义宽下的无障碍「默认宽度」复位与方向键就近切档 ----

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun customWidth_a11yDefaultReset_andKeyboardNearestAnchorSnap_andStateDescription() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        // 933×696 锚点：COLLAPSED=0, DEFAULT=298, BALANCED=373
        // 拖到自定义 350dp（介于 DEFAULT=298 与 BALANCED=373 之间）
        dragDividerByDp(52f, steps = 3)
        composeRule.waitForIdle()
        assertEquals(350f, readPaneWidthDp("列表"), 1f)
        val customStateDesc = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        assertTrue("自定义宽 stateDescription 应包含当前宽度 350，实际=$customStateDesc", customStateDesc?.contains("350") == true)

        // 按左方向键：必须就近落至 DEFAULT(298dp)，绝不跳过落至 COLLAPSED(0dp)
        val divider = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
        divider.requestFocus()
        composeRule.waitForIdle()
        divider.performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        assertEquals("自定义 350dp 按左键必须落至默认宽度 298dp", 298f, readPaneWidthDp("列表"), 1f)
        assertNull("切回预设档必须清除自定义宽", harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
        assertEquals(
            "默认宽度",
            composeRule.onNodeWithTag(HiShellTestTags.PaneDivider)
                .fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
        )

        // 拖至自定义 235dp -> 点击无障碍「默认宽度」必须生效复位至 298dp（不被 target != currentSplit 吞掉）
        dragDividerByDp(-63f, steps = 3)
        composeRule.waitForIdle()
        assertEquals(235f, readPaneWidthDp("列表"), 1f)
        assertEquals(235, harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        invokeDividerAction("默认宽度")
        composeRule.waitForIdle()
        assertEquals("自定义 235dp 点无障碍「默认宽度」必须复位至 298dp", 298f, readPaneWidthDp("列表"), 1f)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)

        // 再拖至自定义 235dp -> 按右方向键就近落至 DEFAULT(298dp)；拖至 350dp 按右方向键落至 BALANCED(373dp)
        dragDividerByDp(-63f, steps = 3)
        composeRule.waitForIdle()
        divider.requestFocus()
        composeRule.waitForIdle()
        divider.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        assertEquals("自定义 235dp 按右键必须落至默认宽度 298dp", 298f, readPaneWidthDp("列表"), 1f)

        dragDividerByDp(52f, steps = 3)
        composeRule.waitForIdle()
        assertEquals(350f, readPaneWidthDp("列表"), 1f)
        divider.requestFocus()
        composeRule.waitForIdle()
        divider.performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        assertEquals("自定义 350dp 按右键必须落至均衡 373dp", 373f, readPaneWidthDp("列表"), 1f)
        assertEquals(PaneSplit.BALANCED, harness.settingsRepo.settingsFlow.value.paneSplitLandscape)
        assertNull(harness.settingsRepo.settingsFlow.value.paneMiddleWidthLandscapeDp)
    }

    // ---- 4. U23 跨卡校验：220dp 中栏 × STEP_10 (30sp) × fontScale 1.3f ----

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun crossCardU23_220dpMiddlePane_30spStep10_fontScale1_3_metaRowDoesNotOverlapAndAuthorVisible() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(fontStep = 9, paneMiddleWidthLandscapeDp = 220),
            richSampleContent = true,
        )
        harness.hostViewModel.openThread(
            ThreadNavArgs("1001", "折腾折叠屏客户端：三栏阅读与实时液态玻璃深度体验", 2, "Discovery", "linus_hi"),
        )
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                harness.RenderRoot()
            }
        }
        composeRule.waitForIdle()

        assertEquals(220f, readPaneWidthDp("列表"), 1f)

        val authorNode = composeRule.onNode(
            hasText("linus_hi · 技术") and hasAnyAncestor(paneMatcher("列表")),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        val replyNode = composeRule.onNode(
            hasText("68") and hasAnyAncestor(paneMatcher("列表")),
            useUnmergedTree = true,
        ).fetchSemanticsNode()
        val timeNode = composeRule.onNode(
            hasText("2 分钟前") and hasAnyAncestor(paneMatcher("列表")),
            useUnmergedTree = true,
        ).fetchSemanticsNode()

        assertTrue("220dp × 30sp × 1.3 下作者名不得裁切消失，width=${authorNode.boundsInRoot.width}", authorNode.boundsInRoot.width > 12f)
        assertTrue(
            "作者元信息与回复数不得重叠：authorRight=${authorNode.boundsInRoot.right}, replyLeft=${replyNode.boundsInRoot.left}",
            authorNode.boundsInRoot.right <= replyNode.boundsInRoot.left + 0.5f,
        )
        assertTrue(
            "回复数与时间不得重叠：replyRight=${replyNode.boundsInRoot.right}, timeLeft=${timeNode.boundsInRoot.left}",
            replyNode.boundsInRoot.right <= timeNode.boundsInRoot.left + 0.5f,
        )
    }

    /**
     * 闭合 V-M2 probe4b：220dp 与 340dp 中栏 × STEP_10 (30sp) × fontScale 1.3 下，
     * 面对置顶 + 投票 + 分类 + 长中文作者 + 三位数回复（999）+ 跨年日期（2025-12-31），
     * 作者名任何情况下均真实可见（visibleEnd > 0、有有效可见字符框）且元信息行零重叠、零溢出。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun crossCardU23_220dpAnd340dp_30spStep10_fontScale1_3_crossYearDateAndThreeDigitReply_authorAlwaysVisible() {
        val stressItem = ThreadListItem(
            summary = ThreadSummary(
                tid = "9901",
                title = "置顶投票超长标题测试：折叠屏窄中栏大字号与系统放大叠加排版校验",
                titleColor = null,
                typeName = "讨论",
                isSticky = true,
                isNew = false,
                isPoll = true,
                author = "超长作者用户名测试",
                authorId = "8888",
                avatarUrl = null,
                timeCreate = "2025-12-31",
                timeUpdate = "2025-12-31",
                lastPostAuthor = "回复者",
                replyCountText = "999",
                viewCountText = "12345",
                withPic = false,
                maxPage = 5,
            ),
            isVisited = false,
        )
        val widthDp = mutableStateOf(220.dp)
        composeRule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                HiTheme(fontSizeStep = HiFontSizeStep.STEP_10) {
                    Box(Modifier.size(width = widthDp.value, height = 240.dp)) {
                        ThreadListRow(
                            item = stressItem,
                            rowIndex = 0,
                            selected = false,
                            compactLayout = widthDp.value < 300.dp,
                            onClick = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        fun textLayoutOf(text: String): Pair<androidx.compose.ui.semantics.SemanticsNode, TextLayoutResult> {
            val node = composeRule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
            val results = mutableListOf<TextLayoutResult>()
            val ok = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results) == true
            assertTrue("应能读取「$text」的 TextLayoutResult", ok && results.isNotEmpty())
            return node to results.first()
        }

        // 1. 220dp 窄中栏 × 30sp × 1.3：作者名必须真实可见（visibleEnd > 0）且计数/时间均可见、零重叠
        val (author220, authorLayout220) = textLayoutOf("超长作者用户名测试 · 投票 · 讨论")
        val (reply220, replyLayout220) = textLayoutOf("999")
        val (time220, timeLayout220) = textLayoutOf("2025-12-31")
        val authorVisibleEnd220 = authorLayout220.getLineEnd(0, visibleEnd = true)
        assertTrue(
            "220dp×30sp×1.3 作者名不得裁切消失（widthDp=${with(composeRule.density) { author220.boundsInRoot.width.toDp().value }}, visibleEnd=$authorVisibleEnd220）",
            authorVisibleEnd220 > 0 && authorLayout220.getBoundingBox(0).width > 0f,
        )
        assertEquals("220dp 下三位数回复数应完整可见", 3, replyLayout220.getLineEnd(0, visibleEnd = true))
        assertTrue("220dp 下跨年时间应可见（可省略但不得为空）", timeLayout220.getLineEnd(0, visibleEnd = true) > 0)
        assertTrue("220dp 下作者与回复不得重叠", author220.boundsInRoot.right <= reply220.boundsInRoot.left + 1f)
        assertTrue("220dp 下回复与时间不得重叠", reply220.boundsInRoot.right <= time220.boundsInRoot.left + 1f)
        assertTrue("220dp 下时间不得超出 220dp 右边界", time220.boundsInRoot.right <= with(composeRule.density) { 220.dp.toPx() } + 1f)

        // 2. 340dp 自定义宽 × 30sp × 1.3：作者名可见，回复/浏览（999/12345）与跨年日期（2025-12-31）均完整不截断且零重叠
        widthDp.value = 340.dp
        composeRule.waitForIdle()
        val (author340, authorLayout340) = textLayoutOf("超长作者用户名测试 · 投票 · 讨论")
        val (count340, countLayout340) = textLayoutOf("999/12345")
        val (time340, timeLayout340) = textLayoutOf("2025-12-31")
        assertTrue("340dp×30sp×1.3 作者名必须可见", authorLayout340.getLineEnd(0, visibleEnd = true) > 0)
        assertFalse("340dp 下 999/12345 应完整不省略", countLayout340.isLineEllipsized(0))
        assertFalse("340dp 下 2025-12-31 应完整不省略", timeLayout340.isLineEllipsized(0))
        assertTrue("340dp 下作者与计数不得重叠", author340.boundsInRoot.right <= count340.boundsInRoot.left + 1f)
        assertTrue("340dp 下计数与时间不得重叠", count340.boundsInRoot.right <= time340.boundsInRoot.left + 1f)
    }

    // ---- 5. 「论坛」重选全形态语义、400ms 窗口、一次性无重放与请求上限 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun forumReselect_singlePane_detailCovered_closesDetailPreservesScrollZeroRequests() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = clock::get)
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        scrollFirstListBy(900f)
        val scrollBefore = readFirstListScrollValue()
        assertTrue("列表应滚至中段，scroll=$scrollBefore", scrollBefore > 0f)

        composeRule.onNodeWithText("测试帖子标题 1008").performClick()
        composeRule.waitForIdle()
        assertEquals("1008", harness.hostViewModel.state.value.selectedThread?.tid)
        val reqBefore = harness.threadListRepo.refreshCalls.get()

        composeRule.runOnIdle {
            harness.hostViewModel.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
        }
        composeRule.waitForIdle()

        assertNull("单栏有帖态重选论坛必须关闭详情", harness.hostViewModel.state.value.selectedThread)
        assertEquals("回列表请求增量必须为 0", reqBefore, harness.threadListRepo.refreshCalls.get())
        assertEquals("回列表必须保持原滚动位不变", scrollBefore, readFirstListScrollValue(), 2f)
    }

    @Test
    @Config(qualifiers = "w640dp-h1024dp-xhdpi")
    fun forumReselect_sidebarSinglePane_640x1024_clickingCurrentForumClosesDetailPreservesScrollZeroRequests() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = clock::get)
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        scrollFirstListBy(900f)
        val scrollBefore = readFirstListScrollValue()
        assertTrue(scrollBefore > 0f)

        composeRule.onNodeWithText("测试帖子标题 1008").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("8", "作者8") }
        composeRule.waitForIdle()
        assertNotNull(harness.hostViewModel.state.value.selectedThread)
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        val reqBefore = harness.threadListRepo.refreshCalls.get()
        // 点击左轨已选中的当前版块（fid=2）
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        composeRule.waitForIdle()

        assertNull("640dp 点当前版块必须关闭详情", harness.hostViewModel.state.value.selectedThread)
        assertTrue("640dp 点当前版块必须清空下钻栈", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("关闭详情回列表请求增量必须为 0", reqBefore, harness.threadListRepo.refreshCalls.get())
        assertEquals("关闭详情回列表必须保持原滚动位", scrollBefore, readFirstListScrollValue(), 2f)

        // 紧接着 200ms 内再单击一次：因前次关闭详情已清空双击窗口，本次只回顶、不刷新（0 请求）
        clock.addAndGet(200L)
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        composeRule.waitForIdle()
        assertEquals("关闭详情后再点一次只回顶不刷新", reqBefore, harness.threadListRepo.refreshCalls.get())
        assertEquals("应回到顶部", 0f, readFirstListScrollValue(), 1f)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun forumReselect_hingeTwoPane_withDetail_firstTapClosesDetailPreservesScroll_thenSingleTop_doubleRefreshes() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = clock::get)
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)

        withWindowLayoutFlow(flowOf(hingeInfo)) {
            composeRule.setContent { harness.RenderRoot() }
            composeRule.waitForIdle()

            scrollListInPane("列表", 900f)
            val scrollBefore = readListScrollInPane("列表")
            assertTrue(scrollBefore > 0f)

            composeRule.onNodeWithText("测试帖子标题 1008").performClick()
            composeRule.waitForIdle()
            assertEquals("1008", harness.hostViewModel.state.value.selectedThread?.tid)
            val reqBefore = harness.threadListRepo.refreshCalls.get()

            // 1. 铰链双栏右栏有帖时点击底部紧凑胶囊「论坛」-> 先关闭右栏详情回空占位、列表保滚动位、0 请求
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
            composeRule.waitForIdle()
            assertNull("铰链双栏有帖态重选论坛必须先关闭右栏详情", harness.hostViewModel.state.value.selectedThread)
            composeRule.onNodeWithText("选一篇帖子开始阅读").assertIsDisplayed()
            assertEquals("回列表请求增量为 0", reqBefore, harness.threadListRepo.refreshCalls.get())
            assertEquals("列表滚动位必须保持不变", scrollBefore, readListScrollInPane("列表"), 2f)

            // 2. 右栏已空后单击「论坛」-> 回顶、0 请求
            clock.addAndGet(150L)
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
            composeRule.waitForIdle()
            assertEquals("单击回顶请求增量为 0", reqBefore, harness.threadListRepo.refreshCalls.get())
            assertEquals("单击后列表应滚回顶部", 0f, readListScrollInPane("列表"), 1f)

            // 3. ≤ 400ms 内再单击 -> 触发双击回顶并刷新，请求增量严格 == 1
            scrollListInPane("列表", 600f)
            assertTrue(readListScrollInPane("列表") > 0f)
            clock.addAndGet(250L)
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
            composeRule.waitForIdle()
            assertEquals("双击刷新请求增量必须严格为 1", reqBefore + 1, harness.threadListRepo.refreshCalls.get())
            assertEquals("双击刷新后列表应回顶", 0f, readListScrollInPane("列表"), 1f)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun forumReselect_411BottomPill_singleScrollTop_400msDoubleRefresh_tripleNoDup_over400NoRefresh_inFlightGuard_andAccountSwitchClear() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = clock::get)
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        val initialReqs = harness.threadListRepo.refreshCalls.get()
        assertEquals(1, initialReqs)

        // 1. 向下滚动列表（收起顶栏上行），单击底栏「论坛」-> 展开顶栏 + 滚回 (0, 0)，0 请求
        scrollFirstListBy(1200f)
        assertTrue(readFirstListScrollValue() > 0f)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("单击回顶请求增量必须为 0", initialReqs, harness.threadListRepo.refreshCalls.get())
        assertEquals("单击后列表必须回到 (0, 0)", 0f, readFirstListScrollValue(), 1f)
        composeRule.onNodeWithContentDescription("发新帖").assertIsDisplayed()

        // 2. 超过 400ms（401ms）后再点：仍仅回顶，0 刷新请求
        scrollFirstListBy(800f)
        clock.addAndGet(401L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("间隔 > 400ms 不得触发刷新", initialReqs, harness.threadListRepo.refreshCalls.get())
        assertEquals(0f, readFirstListScrollValue(), 1f)

        // 3. ≤ 400ms（150ms）内再点：触发双击刷新（+1 批请求）
        scrollFirstListBy(700f)
        clock.addAndGet(150L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("双击刷新必须发出 1 批请求", initialReqs + 1, harness.threadListRepo.refreshCalls.get())
        assertEquals(0f, readFirstListScrollValue(), 1f)

        // 4. 紧接第 3 次点击（+150ms，距第 1 次仅 300ms ≤ 400ms）：双击已重置时间戳，绝不发第 2 批请求
        clock.addAndGet(150L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("三连击不得发出第 2 批刷新请求", initialReqs + 1, harness.threadListRepo.refreshCalls.get())

        // 5. 切往「消息」（走 M1 openMessagesDestination）再回「论坛」并迅速单击（≤ 400ms）：窗口已清空，不触发刷新
        clock.addAndGet(100L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
        composeRule.waitForIdle()
        clock.addAndGet(100L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        clock.addAndGet(100L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("切往消息再回论坛后首次重选不得误触发双击刷新", initialReqs + 1, harness.threadListRepo.refreshCalls.get())

        // 6. 刷新进行中再次双击：不并发触发第 2 批请求
        val refreshGate = CompletableDeferred<Unit>()
        harness.threadListRepo.refreshGate = refreshGate
        clock.addAndGet(1_000L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        clock.addAndGet(150L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("发起刷新中请求", initialReqs + 2, harness.threadListRepo.refreshCalls.get())

        // 刷新尚未完成时再快速双击两次 -> 忽略并发刷新
        clock.addAndGet(100L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        clock.addAndGet(100L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("刷新中双击严禁并发第 2 批请求", initialReqs + 2, harness.threadListRepo.refreshCalls.get())

        refreshGate.complete(Unit)
        harness.threadListRepo.refreshGate = null
        composeRule.waitForIdle()

        // 7. 切换账号清空双击窗口：首次单击后换号，200ms 内再点只回顶不刷新
        clock.addAndGet(1_000L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        val reqsBeforeAccountSwitch = harness.threadListRepo.refreshCalls.get()
        harness.authRepo.switchToAccount(SavedAccount(uid = "99", username = "OtherUser", passwordMd5 = "1".repeat(32), lastLoginAt = 2L))
        composeRule.waitForIdle()
        val reqsAfterAccountReload = harness.threadListRepo.refreshCalls.get()
        assertTrue(reqsAfterAccountReload >= reqsBeforeAccountSwitch)

        clock.addAndGet(150L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals("切换账号后双击窗口必须已清空，200ms 内点击不得再刷一次", reqsAfterAccountReload, harness.threadListRepo.refreshCalls.get())
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun forumReselect_threePaneSidebar_forumAndTodayNew_scrollsAndRefreshesWithoutClosingRightDetail() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = clock::get)
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 打开右栏帖子并滚动中栏列表
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        scrollListInPane("列表", 900f)
        assertTrue(readListScrollInPane("列表") > 0f)
        val forumReqs = harness.threadListRepo.refreshCalls.get()

        // 单击已选中的左侧栏版块 fid=2 -> 回顶、0 请求、绝不关闭右栏帖子
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(forumReqs, harness.threadListRepo.refreshCalls.get())
        assertEquals(0f, readListScrollInPane("列表"), 1f)

        // ≤ 400ms 内再单击 -> 回顶并刷新（+1 批），仍绝不关闭右栏帖子
        scrollListInPane("列表", 700f)
        clock.addAndGet(200L)
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        composeRule.waitForIdle()
        assertEquals("三栏双击重选版块绝不可关闭右栏当前阅读帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(forumReqs + 1, harness.threadListRepo.refreshCalls.get())
        assertEquals(0f, readListScrollInPane("列表"), 1f)

        // 切到「今日新帖」并开帖后测试「今日新帖」重选（单击回顶 0 请求，双击刷新 +1 批，不关右栏帖子）
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("今日新帖测试标题 9001").performClick()
        composeRule.waitForIdle()
        val todayNewReqs = harness.searchRepo.newPostsCalls.get()

        clock.addAndGet(1_000L)
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
        composeRule.waitForIdle()
        assertEquals("9001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(todayNewReqs, harness.searchRepo.newPostsCalls.get())

        clock.addAndGet(200L)
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)).performClick()
        composeRule.waitForIdle()
        assertEquals("9001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(todayNewReqs + 1, harness.searchRepo.newPostsCalls.get())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun forumReselect_narrowU22ModalSidebar_reselectsCurrentForum() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(
            initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR),
            clockMs = clock::get,
        )
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        scrollFirstListBy(900f)
        // 轻微回滑展开顶栏，确保列表仍明显偏离顶部且顶部「展开侧栏」按钮可见可点
        scrollFirstListBy(-150f)
        assertTrue(readFirstListScrollValue() > 0f)
        val reqsBefore = harness.threadListRepo.refreshCalls.get()

        // 打开 U22 240dp 模态侧栏，点击已选中的当前版块 fid=2 -> 关闭抽屉并回顶、0 请求
        composeRule.onNodeWithContentDescription("展开侧栏，7 条未读").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        composeRule.waitForIdle()
        assertEquals(reqsBefore, harness.threadListRepo.refreshCalls.get())
        assertEquals(0f, readFirstListScrollValue(), 1f)

        // 200ms 内再打开侧栏点击同一版块 -> 双击刷新 +1 批
        clock.addAndGet(200L)
        composeRule.onNodeWithContentDescription("展开侧栏，7 条未读").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
        composeRule.waitForIdle()
        assertEquals(reqsBefore + 1, harness.threadListRepo.refreshCalls.get())
    }

    @Test
    fun forumReselect_commandFlow_hasZeroReplayForNewSubscribers() = runTest {
        val clock = AtomicLong(1_000L)
        val pureVm = NextAppHostViewModel(null, null, null, null, 1, clockMs = clock::get)
        pureVm.forumReselectCommands.test {
            pureVm.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            assertEquals(ForumReselectCommand.ScrollToTop, awaitItem())
            clock.addAndGet(200L)
            pureVm.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            assertEquals(ForumReselectCommand.ScrollToTopAndRefresh, awaitItem())
            // S1：深链切往短消息对话时须清空双击窗口，400ms 内回论坛再重选不误触发双击刷新
            clock.addAndGet(100L)
            pureVm.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            assertEquals(ForumReselectCommand.ScrollToTop, awaitItem())
            clock.addAndGet(50L)
            pureVm.applyDeepLink(DeepLinkTarget.SmsConversation("u42"))
            clock.addAndGet(50L)
            pureVm.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            clock.addAndGet(50L)
            pureVm.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            assertEquals(ForumReselectCommand.ScrollToTop, awaitItem())
            expectNoEvents()
        }
        pureVm.forumReselectCommands.test {
            expectNoEvents()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun forumReselect_oneShotNoReplay_afterEnterThreadBackAndRotation() {
        // 1. 真实单栏进帖返回：滚动位不变且请求增量严格为 0
        val uiClock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = uiClock::get)
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 触发一次完整双击刷新
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        uiClock.addAndGet(200L)
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).performClick()
        composeRule.waitForIdle()
        assertEquals(2, harness.threadListRepo.refreshCalls.get())

        // 滚至中段（约第 15 条）
        scrollFirstListBy(1600f)
        val midScroll = readFirstListScrollValue()
        assertTrue("应滚至列表深处，scroll=$midScroll", midScroll > 5f)
        val reqSnapshot = harness.threadListRepo.refreshCalls.get()

        // 单栏进帖再返回列表：绝不重放回顶/刷新
        composeRule.onAllNodesWithText("测试帖子标题 1015").onFirst().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        assertEquals("进帖返回后请求增量必须为 0（无重放）", reqSnapshot, harness.threadListRepo.refreshCalls.get())
        assertEquals("进帖返回后列表必须停留在中段原滚动位", midScroll, readFirstListScrollValue(), 2f)

        // 2. 真实 Activity 配置变更旋转重建 ForumPane：不重放刷新
        val rotClock = AtomicLong(1_000L)
        val rotHarness = ReselectTestHarness(clockMs = rotClock::get)
        ReselectRotationActivity.activeHarness = rotHarness
        val controller = Robolectric.buildActivity(ReselectRotationActivity::class.java).setup()
        try {
            val activityBefore = controller.get()
            pumpFrames()
            val hostBefore = ViewModelProvider(activityBefore)[NextAppHostViewModel::class.java]
            hostBefore.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            pumpFrames()
            rotClock.addAndGet(200L)
            hostBefore.selectDestination(ShellDestination.Forum, ShellPaneLayoutMode.SinglePane)
            pumpFrames()
            val reqBeforeRot = rotHarness.threadListRepo.refreshCalls.get()
            assertEquals("旋转前双击刷新应已完成", 2, reqBeforeRot)

            val rotated = Configuration(activityBefore.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 749
                screenHeightDp = 559
            }
            controller.configurationChange(rotated)
            val activityAfter = controller.get()
            if (!activityAfter.window.decorView.isAttachedToWindow) controller.visible()
            pumpFrames()

            assertNotSame(activityBefore, activityAfter)
            assertSame(hostBefore, ViewModelProvider(activityAfter)[NextAppHostViewModel::class.java])
            assertEquals("配置变更旋转重建 ForumPane 后绝不得重放双击刷新", reqBeforeRot, rotHarness.threadListRepo.refreshCalls.get())
        } finally {
            controller.destroy()
            ReselectRotationActivity.activeHarness = null
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun bottomPill_horizontalDragOutAndBackToForum_doesNotTriggerReselectOrScroll() {
        val clock = AtomicLong(1_000L)
        val harness = ReselectTestHarness(clockMs = clock::get)
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        scrollFirstListBy(900f)
        val scrollBefore = readFirstListScrollValue()
        assertTrue(scrollBefore > 0f)
        val reqBefore = harness.threadListRepo.refreshCalls.get()

        val pillBounds = composeRule.onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot
        val forumCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Forum)).fetchSemanticsNode().boundsInRoot.center
        val msgCenter = composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).fetchSemanticsNode().boundsInRoot.center
        val startLocal = Offset(forumCenter.x - pillBounds.left, forumCenter.y - pillBounds.top)
        val msgLocal = Offset(msgCenter.x - pillBounds.left, msgCenter.y - pillBounds.top)

        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).performTouchInput {
            down(startLocal)
            moveTo(Offset((startLocal.x + msgLocal.x) / 2f, startLocal.y))
            advanceEventTime(16L)
            moveTo(msgLocal)
            advanceEventTime(16L)
            moveTo(startLocal)
            advanceEventTime(16L)
            up()
        }
        composeRule.waitForIdle()

        assertEquals("拖出再拖回原项绝不得触发论坛重选回顶", scrollBefore, readFirstListScrollValue(), 1f)
        assertEquals("拖出再拖回原项请求增量必须为 0", reqBefore, harness.threadListRepo.refreshCalls.get())
    }

    // ---- 辅助函数与可注时钟测试夹具 ----

    private fun readPaneWidthDp(paneTitle: String): Float = with(composeRule.density) {
        composeRule.onNode(paneMatcher(paneTitle)).fetchSemanticsNode().boundsInRoot.width.toDp().value
    }

    private fun dragDividerByDp(totalDxDp: Float, steps: Int = 3) {
        val density = composeRule.density
        val stepPx = with(density) { (totalDxDp / steps).dp.toPx() }
        composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).performTouchInput {
            down(center)
            repeat(steps) {
                moveBy(Offset(stepPx, 0f))
                advanceEventTime(16L)
            }
            up()
        }
    }

    private fun invokeDividerAction(label: String) {
        val node = composeRule.onNodeWithTag(HiShellTestTags.PaneDivider).fetchSemanticsNode()
        val action = node.config[SemanticsActions.CustomActions].first { it.label == label }
        composeRule.runOnIdle { action.action() }
    }

    private fun scrollFirstListBy(deltaY: Float) {
        val matcher = SemanticsMatcher("verticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config }
        composeRule.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, deltaY) }
        composeRule.waitForIdle()
    }

    private fun readFirstListScrollValue(): Float {
        val matcher = SemanticsMatcher("verticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config }
        return composeRule.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
    }

    private fun scrollListInPane(paneTitle: String, deltaY: Float) {
        val matcher = SemanticsMatcher("verticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config } and
            hasAnyAncestor(paneMatcher(paneTitle))
        composeRule.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, deltaY) }
        composeRule.waitForIdle()
    }

    private fun readListScrollInPane(paneTitle: String): Float {
        val matcher = SemanticsMatcher("verticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config } and
            hasAnyAncestor(paneMatcher(paneTitle))
        return composeRule.onAllNodes(matcher, useUnmergedTree = true).onFirst()
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
    }

    private fun pumpFrames() {
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()
        ShadowLooper.idleMainLooper()
        composeRule.waitForIdle()
    }
}

private class ReselectAuthRepository : AuthRepository {
    private val _account = MutableStateFlow<SavedAccount?>(
        SavedAccount(uid = "42", username = "HiUser", passwordMd5 = "0".repeat(32), lastLoginAt = 1L),
    )
    private val _authState = MutableStateFlow<AuthState>(AuthState.SignedIn(_account.value!!))
    override val currentAccount: StateFlow<SavedAccount?> = _account.asStateFlow()
    override val savedAccounts: StateFlow<List<SavedAccount>> = MutableStateFlow(listOfNotNull(_account.value))
    override val authState: StateFlow<AuthState> = _authState.asStateFlow()
    override val sessionEpoch: Long = 1L
    fun switchToAccount(account: SavedAccount) {
        _account.value = account
        _authState.value = AuthState.SignedIn(account)
    }
    override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) = LoginResult.Failure("offline")
    override suspend fun switchAccount(uid: String) = LoginResult.Failure("offline")
    override suspend fun logout() { _account.value = null; _authState.value = AuthState.SignedOut }
    override suspend fun removeAccount(uid: String) = Unit
    override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.NotLoggedIn
}

private class GatedThreadListRepository : ThreadListRepository {
    val refreshCalls = AtomicInteger(0)
    var refreshGate: CompletableDeferred<Unit>? = null
    private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
    private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

    override suspend fun loadPage(
        query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
    ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

    override suspend fun refresh(
        query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
    ): ThreadListLoadResult {
        refreshCalls.incrementAndGet()
        val flow = stateFor(query)
        flow.value = flow.value.copy(isLoading = true)
        refreshGate?.await()
        val base = if (query.fid == 2) 1000 else query.fid * 1000
        val summaries = (1..30).map { i ->
            val tid = (base + i).toString()
            ThreadSummary(tid, "测试帖子标题 $tid", null, null, false, false, false, "作者$i", "$i", null, "2026-11-25", "刚刚", "回复者$i", "${i * 3}", "${i * 20}", false, 2)
        }
        val items = summaries.map { ThreadListItem(it, isVisited = false) }
        flow.value = ThreadListLoadState(query, items, 1, 3, true, 1, offlinePageMeta(), isLoading = false)
        return ThreadListBatchResult(query, query.sortByPostTime == true, summaries, items, 1, 3, true, 1, offlinePageMeta())
    }

    override suspend fun loadMore(
        query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
    ): ThreadListLoadResult = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

    override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
    override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>): Flow<List<ThreadListItem>> =
        rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
}

private class FullPageSearchRepository : net.jejer.hipda.data.search.SearchRepository {
    val newPostsCalls = AtomicInteger(0)
    override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
    override suspend fun search(
        query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean,
    ): net.jejer.hipda.data.search.SearchResult = getNewPosts(page, searchId, priority)

    override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority): net.jejer.hipda.data.search.SearchResult {
        newPostsCalls.incrementAndGet()
        val items = (1..25).map { idx ->
            val tid = (9000 + idx).toString()
            net.jejer.hipda.parser.search.SearchItem(tid, null, "今日新帖测试标题 $tid", null, "新帖作者$idx", idx.toString(), null, "刚刚", "Discovery")
        }
        return net.jejer.hipda.data.search.SearchResult.Success(page, false, net.jejer.hipda.parser.search.SearchPage("sid-1", 2, items, offlinePageMeta()))
    }

    override suspend fun getMyThreads(page: Int, priority: AccessPriority): net.jejer.hipda.data.search.MyThreadsResult = throw UnsupportedOperationException()
    override suspend fun getMyReplies(page: Int, priority: AccessPriority): net.jejer.hipda.data.search.MyRepliesResult = throw UnsupportedOperationException()
    override suspend fun recordSearchHistory(query: String): List<String> = emptyList()
    override suspend fun removeSearchHistory(query: String): net.jejer.hipda.data.search.RemovedSearchHistoryEntry? = null
    override suspend fun restoreSearchHistory(query: String, index: Int): List<String> = emptyList()
    override suspend fun clearSearchHistory() = Unit
    override suspend fun resolveForumLink(rawInput: String): net.jejer.hipda.data.search.ResolvedForumLink? = null
}

private class ReselectTestHarness(
    initialSettings: AppSettings = AppSettings(),
    clockMs: () -> Long,
) {
    val settingsRepo = RecordingSettingsRepository(initialSettings)
    val authRepo = ReselectAuthRepository()
    val smsUnread = MutableStateFlow(2)
    val notifyUnread = MutableStateFlow(5)
    val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
    val threadListRepo = GatedThreadListRepository()
    val searchRepo = FullPageSearchRepository()
    val threadDetailRepo = OfflineThreadDetailRepository()
    val hostViewModel = NextAppHostViewModel(
        settingsRepository = settingsRepo,
        threadDetailRepository = threadDetailRepo,
        notificationScheduler = null,
        releaseNotesPromptStore = null,
        currentVersionCode = 1,
        clockMs = clockMs,
    )
    val forumViewModel = ForumViewModel(
        threadListRepo,
        searchRepo,
        settingsRepo,
        authRepo,
        gateway,
        todayProvider = { java.time.LocalDate.of(2026, 11, 25) },
    )

    val vmFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
            modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
            modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
            modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(threadDetailRepo, gateway) as T
            else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
        }
    }

    val parentOwner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
        override val viewModelStore: ViewModelStore = ViewModelStore()
        override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
    }

    @androidx.compose.runtime.Composable
    fun RenderRoot() {
        ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
            CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                NextAppRoot(
                    settingsFlow = settingsRepo.settings,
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

private class ReselectRotationActivity : ComponentActivity() {
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = requireNotNull(activeHarness).vmFactory

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val harness = requireNotNull(activeHarness)
        setContent {
            val hostVm = ViewModelProvider(this)[NextAppHostViewModel::class.java]
            val forumVm = ViewModelProvider(this)[ForumViewModel::class.java]
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                NextAppRoot(
                    settingsFlow = harness.settingsRepo.settings,
                    currentAccountFlow = harness.authRepo.currentAccount,
                    smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                    notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                    imageLoader = OfflineTestImageLoader,
                    hostViewModel = hostVm,
                    forumViewModel = forumVm,
                )
            }
        }
    }

    companion object {
        var activeHarness: ReselectTestHarness? = null
    }
}
