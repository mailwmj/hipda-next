package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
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
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.ImageViewerLaunchArgs
import net.jejer.hipda.feature.common.ImageViewerRenderer
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.MessagesPaneRenderer
import net.jejer.hipda.feature.common.SearchMinePaneRenderer
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.compose.FakeImageUploadRepository
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.imageviewer.ImageViewerMediaActions
import net.jejer.hipda.feature.imageviewer.ImageViewerOverlay
import net.jejer.hipda.feature.imageviewer.OriginalImageDownloader
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsGroupsPane
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.shouldCommitInteriorRightSwipe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * U29 验收测试：
 * 1. 纯函数启用矩阵（4 种单栏模式 × 4 种二级返回动作、多栏、其他返回动作、各类浮层、设置开关）；
 * 2. 手势判定（单栏帖子详情/资料页/短消息对话/设置子页右滑过半恰好返回 1 次、30% 慢速取消、快速短甩提交、竖向与斜向不返回且列表正常滚动、左滑无反应、开关关闭无反应、子控件 Slider 消费横向拖动不触发、浮层抑制）；
 * 3. 冲突反例（根列表右滑切版块、看图右滑切图、帖子详情位置栈先回跳楼前、三栏右栏右滑不触发）；
 * 4. 逐帧跟手动画（progress=0.5 缩放 0.95±0.01 且上一层可见、取消后回 1.0 且零残留位移、减少动效时不跟手、开关关闭后系统边缘返回跟手动画照常、底层帖子位置栈不劫持下钻返回）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SinglePaneSwipeBackTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ============================================================================================
    // 验收 1：纯函数启用矩阵与阈值判定
    // ============================================================================================

    @Test
    fun enablementMatrix_allFourSinglePaneModesTimesFourAllowedActions_returnsTrue() {
        val singlePaneModes = listOf(
            ShellPaneLayoutMode.SidebarSinglePane,
            ShellPaneLayoutMode.SinglePane,
            ShellPaneLayoutMode.CompactSinglePane,
            ShellPaneLayoutMode.HingeFallbackSinglePane,
        )
        val allowedActions = listOf(
            MultiPaneBackAction.PopDetailDrilldown,
            MultiPaneBackAction.CloseDetailThread,
            MultiPaneBackAction.CloseSinglePaneSettingsDetail,
            MultiPaneBackAction.CloseMineSubPageToMenu,
        )
        for (mode in singlePaneModes) {
            for (action in allowedActions) {
                assertTrue(
                    "单栏 $mode × $action 必须启用整屏右滑返回",
                    isSinglePaneSwipeBackEnabled(
                        layoutMode = mode,
                        backAction = action,
                        swipeBackEnabled = true,
                        hasOverlay = false,
                    ),
                )
            }
        }
    }

    @Test
    fun enablementMatrix_multiPaneModesDisallowedActionsOverlaysAndToggleOff_allReturnFalse() {
        val singlePaneModes = listOf(
            ShellPaneLayoutMode.SidebarSinglePane,
            ShellPaneLayoutMode.SinglePane,
            ShellPaneLayoutMode.CompactSinglePane,
            ShellPaneLayoutMode.HingeFallbackSinglePane,
        )
        val multiPaneModes = listOf(
            ShellPaneLayoutMode.HingeTwoPane,
            ShellPaneLayoutMode.CompactThreePane,
            ShellPaneLayoutMode.ExpandedThreePane,
        )
        val allowedActions = listOf(
            MultiPaneBackAction.PopDetailDrilldown,
            MultiPaneBackAction.CloseDetailThread,
            MultiPaneBackAction.CloseSinglePaneSettingsDetail,
            MultiPaneBackAction.CloseMineSubPageToMenu,
        )
        val disallowedActions = listOf(
            MultiPaneBackAction.ReturnToDefaultForum,
            MultiPaneBackAction.PassToSystem,
            MultiPaneBackAction.ExitFullScreen,
            MultiPaneBackAction.CloseLoginOverlay,
            MultiPaneBackAction.DemoteHingeMineSubList,
            MultiPaneBackAction.CloseHingeSettingsToMine,
        )

        // 三栏 / 铰链双栏一律为假
        for (mode in multiPaneModes) {
            for (action in allowedActions + disallowedActions) {
                assertFalse(
                    "多栏 $mode × $action 不得启用整屏右滑返回",
                    isSinglePaneSwipeBackEnabled(mode, action, swipeBackEnabled = true),
                )
            }
        }

        // 禁用动作在全部单栏模式下均为假
        for (mode in singlePaneModes) {
            for (action in disallowedActions) {
                assertFalse(
                    "单栏 $mode × 禁用动作 $action 不得启用整屏右滑返回",
                    isSinglePaneSwipeBackEnabled(mode, action, swipeBackEnabled = true),
                )
            }
        }

        // 应用内浮层打开时在全部单栏 × 允许动作下均为假
        for (mode in singlePaneModes) {
            for (action in allowedActions) {
                assertFalse(
                    "应用内浮层打开时 $mode × $action 必须停用整屏右滑返回",
                    isSinglePaneSwipeBackEnabled(
                        layoutMode = mode,
                        backAction = action,
                        swipeBackEnabled = true,
                        hasOverlay = true,
                    ),
                )
            }
        }

        // 设置开关关闭时均为假
        for (mode in singlePaneModes) {
            for (action in allowedActions) {
                assertFalse(
                    "设置关闭时 $mode × $action 必须为假",
                    isSinglePaneSwipeBackEnabled(mode, action, swipeBackEnabled = false),
                )
            }
        }
    }

    @Test
    fun enablementMatrix_withResolveMultiPaneBackAction_matchesExpectedAcrossAllModes() {
        val threadState = NextAppState(selectedThread = ThreadNavArgs("1001", "标题", 2))
        val drilldownState = threadState.copy(detailDrilldownStack = listOf(DetailDrilldownEntry.UserProfile("42", "作者")))
        val settingsDetailState = NextAppState(
            selectedDestination = ShellDestination.Mine,
            selectedSidebarEntry = ShellSidebarEntry.Settings,
            activeMineSubPage = ShellSidebarEntry.Settings,
            isSettingsDetailOpen = true,
        )
        val mineSubState = NextAppState(
            selectedDestination = ShellDestination.Mine,
            selectedSidebarEntry = ShellSidebarEntry.History,
            activeMineSubPage = ShellSidebarEntry.History,
        )
        val rootForumState = NextAppState(
            selectedDestination = ShellDestination.Forum,
            selectedSidebarEntry = ShellSidebarEntry.Forum(6),
            activeForumSource = ForumListSource.Forum(6),
        )
        val defaultForumState = NextAppState()
        val loginOverlayState = threadState.copy(loginOverlayMode = LoginOverlayMode.Login)
        val fullScreenState = threadState.copy(isFullScreenReading = true)

        fun enabledFor(state: NextAppState, mode: ShellPaneLayoutMode): Boolean =
            isSinglePaneSwipeBackEnabled(mode, resolveMultiPaneBackAction(state, mode), swipeBackEnabled = true)

        for (mode in listOf(
            ShellPaneLayoutMode.SinglePane,
            ShellPaneLayoutMode.CompactSinglePane,
            ShellPaneLayoutMode.HingeFallbackSinglePane,
        )) {
            assertTrue(enabledFor(threadState, mode))
            assertTrue(enabledFor(drilldownState, mode))
            assertTrue(enabledFor(settingsDetailState, mode))
            assertTrue(enabledFor(mineSubState, mode))
            assertFalse(enabledFor(rootForumState, mode))
            assertFalse(enabledFor(defaultForumState, mode))
            assertFalse(enabledFor(loginOverlayState, mode))
            assertFalse(enabledFor(fullScreenState, mode))
        }

        // SidebarSinglePane 有常驻左轨，无 MineMenu 回退，但详情/下钻/设置详情均为真
        assertTrue(enabledFor(threadState, ShellPaneLayoutMode.SidebarSinglePane))
        assertTrue(enabledFor(drilldownState, ShellPaneLayoutMode.SidebarSinglePane))
        assertTrue(enabledFor(settingsDetailState, ShellPaneLayoutMode.SidebarSinglePane))
        assertFalse(enabledFor(mineSubState, ShellPaneLayoutMode.SidebarSinglePane))
        assertFalse(enabledFor(threadState, ShellPaneLayoutMode.CompactThreePane))
        assertFalse(enabledFor(threadState, ShellPaneLayoutMode.HingeTwoPane))
    }

    @Test
    fun pureThresholds_commitAndTransformMath_matchSpec() {
        assertTrue(shouldCommitInteriorRightSwipe(progress = 0.5f, velocityXPxPerSec = 0f, flingVelocityThresholdPxPerSec = 1200f))
        assertTrue(shouldCommitInteriorRightSwipe(progress = 0.15f, velocityXPxPerSec = 1200f, flingVelocityThresholdPxPerSec = 1200f))
        assertFalse(shouldCommitInteriorRightSwipe(progress = 0.30f, velocityXPxPerSec = 400f, flingVelocityThresholdPxPerSec = 1200f))
        assertFalse(shouldCommitInteriorRightSwipe(progress = 0.30f, velocityXPxPerSec = -1500f, flingVelocityThresholdPxPerSec = 1200f))
        assertFalse(shouldCommitInteriorRightSwipe(progress = 0f, velocityXPxPerSec = 2000f, flingVelocityThresholdPxPerSec = 1200f))

        val idle = computeSinglePaneBackTransform(progress = 0f, containerWidthPx = 900f)
        assertEquals(0f, idle.topTranslationX, 0.0001f)
        assertEquals(-300f, idle.underlayTranslationX, 0.001f)
        assertEquals(0.25f, idle.underlayScrimAlpha, 0.0001f)
        assertEquals(SINGLE_PANE_EDGE_SHADOW_MAX_ALPHA, idle.topEdgeShadowAlpha, 0.0001f)

        val half = computeSinglePaneBackTransform(progress = 0.5f, containerWidthPx = 900f)
        assertEquals(450f, half.topTranslationX, 0.001f)
        assertEquals(-150f, half.underlayTranslationX, 0.001f)
        assertEquals(0.125f, half.underlayScrimAlpha, 0.0001f)
        assertEquals(SINGLE_PANE_EDGE_SHADOW_MAX_ALPHA * 0.5f, half.topEdgeShadowAlpha, 0.0001f)

        val full = computeSinglePaneBackTransform(progress = 1.0f, containerWidthPx = 900f)
        assertEquals(900f, full.topTranslationX, 0.001f)
        assertEquals(0f, full.underlayTranslationX, 0.0001f)
        assertEquals(0f, full.underlayScrimAlpha, 0.0001f)
        assertEquals(0f, full.topEdgeShadowAlpha, 0.0001f)
    }

    // ============================================================================================
    // 验收 2：手势判定（帖子详情、资料页、短消息对话、设置子页、阈值/方向/左滑/开关/Slider）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun singlePaneThreadDetail_midScreenSwipeOverHalf_returnsOnce_slow30Cancels_fastFlickCommits_leftAndDisabledNoOp() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 打开帖子并再下钻一层资料页，验证一次右滑严格只返回一级
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("42", "资料测试用户") }
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        // 1. 资料页中部右滑过半（55% 宽度，慢速）-> 返回到帖子详情（恰好 1 次，不连关帖子）
        composeRule.onRoot().performTouchInput {
            val startX = width * 0.35f
            val endX = width * 0.92f
            swipeRight(startX = startX, endX = endX, durationMillis = 600L)
        }
        composeRule.waitForIdle()
        assertTrue("资料页右滑过半应弹出下钻栈", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("一次手势只得返回一级，不得连关帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 2. 帖子详情右滑 30% 慢速松手 -> 取消不返回
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.40f, endX = width * 0.70f, durationMillis = 900L)
        }
        composeRule.waitForIdle()
        assertEquals("30% 慢速右滑不得返回", "1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 3. 向左滑无反应（在正文区滑动，避开可点击作者栏）
        val bodyY = composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。")
            .fetchSemanticsNode().boundsInRoot.center.y
        composeRule.onRoot().performTouchInput {
            swipe(start = Offset(width * 0.80f, bodyY), end = Offset(width * 0.15f, bodyY), durationMillis = 200L)
        }
        composeRule.waitForIdle()
        assertEquals("向左滑不得返回", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())

        // 4. 关闭开关后右滑过半无反应
        composeRule.runOnIdle { harness.settingsRepo.updateSettings { it.copy(swipeBackEnabled = false) } }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            swipe(start = Offset(width * 0.30f, bodyY), end = Offset(width * 0.95f, bodyY), durationMillis = 200L)
        }
        composeRule.waitForIdle()
        assertEquals("设置关闭后右滑不得返回", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())

        // 5. 重新开启开关后快速短甩（~22% 宽、快速松手）-> 返回到帖子列表
        composeRule.runOnIdle { harness.settingsRepo.updateSettings { it.copy(swipeBackEnabled = true) } }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            val distance = width * 0.22f
            down(Offset(width * 0.45f, bodyY))
            repeat(4) {
                moveBy(Offset(distance / 4f, 0f), delayMillis = 10L)
            }
            up()
        }
        composeRule.waitForIdle()
        assertNull("快速短甩应关闭帖子回到列表", harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun singlePaneThreadDetail_verticalAndDiagonalSwipes_doNotTriggerBackAndScrollListNormally() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val floor1Before = composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。").fetchSemanticsNode().boundsInRoot.top

        // 1. 竖向滚动：不触发返回且列表正常上滚
        composeRule.onRoot().performTouchInput {
            swipeUp(startY = height * 0.70f, endY = height * 0.35f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals("竖向滚动不得返回", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        val floor1AfterVertical = composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。")
            .fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
        assertTrue(
            "竖向滚动后列表应向下滚动（floor1 top 变小或滚出屏外）",
            floor1AfterVertical == null || floor1AfterVertical < floor1Before - 20f,
        )

        // 2. 斜向拖动（dx = 160dp, dy = -100dp，|dx| = 1.6|dy| ≤ 2|dy|）：不触发返回且列表继续响应竖向滚动
        val floorAfterVerticalRef = composeRule.onAllNodesWithText("帖子 1001 第 4 楼正文内容，用于验证多栏阅读与状态迁移。")
            .fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
        composeRule.onRoot().performTouchInput {
            val start = Offset(width * 0.25f, height * 0.65f)
            val end = Offset(start.x + 160.dp.toPx(), start.y - 100.dp.toPx())
            swipe(start = start, end = end, durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertEquals("斜向拖动（|dx| ≤ 2|dy|）不得返回", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        if (floorAfterVerticalRef != null) {
            val afterDiag = composeRule.onAllNodesWithText("帖子 1001 第 4 楼正文内容，用于验证多栏阅读与状态迁移。")
                .fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.top
            assertTrue(
                "斜向拖动期间列表应正常响应竖向滚动",
                afterDiag == null || afterDiag < floorAfterVerticalRef - 10f,
            )
        }

        // 3. 边界斜向（|dx| == 2|dy|）：严格要求 |dx| > 2|dy|，等于时不触发返回
        composeRule.onRoot().performTouchInput {
            val start = Offset(width * 0.20f, height * 0.65f)
            val dxPx = 220.dp.toPx()
            val dyPx = -110.dp.toPx()
            swipe(start = start, end = Offset(start.x + dxPx, start.y + dyPx), durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertEquals("边界斜向（|dx| == 2|dy|）不得触发返回", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun singlePaneSmsConversation_andSettingsSubPage_andSliderChildPriority_workCorrectly() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val harness = MultiPaneTestHarness()
        val settingsVm = SettingsViewModel(
            settingsRepository = harness.settingsRepo,
            notificationScheduler = object : NotificationScheduler {
                override fun syncSchedule(notificationsEnabled: Boolean) = Unit
                override suspend fun syncFromSettings() = Unit
                override fun schedule() = Unit
                override fun cancel() = Unit
            },
            cacheManager = object : SettingsCacheManager {
                override suspend fun getImageCacheSizeBytes(): Long = 0L
                override suspend fun clearImageCache(): Long = 0L
                override suspend fun clearWebCache(): Long = 0L
            },
            errorLogStore = SettingsErrorLogStore { "" },
        )
        val settingsRenderer = object : SettingsProfilePaneRenderer {
            @Composable
            override fun SettingsGroupsContent(
                selectedGroup: SettingsGroup,
                isSidebar: Boolean,
                showBack: Boolean,
                onBack: (() -> Unit)?,
                onSelectGroup: (SettingsGroup) -> Unit,
                contentPadding: PaddingValues,
                listState: LazyListState,
            ) {
                SettingsGroupsPane(selectedGroup, isSidebar, showBack, onBack, onSelectGroup, contentPadding, listState)
            }

            @Composable
            override fun SettingsDetailContent(
                group: SettingsGroup,
                showBack: Boolean,
                onBack: (() -> Unit)?,
                onOpenThread: (ThreadNavArgs) -> Unit,
                externalLinkOpener: ExternalLinkOpener,
                onOpenLogin: () -> Unit,
                contentPadding: PaddingValues,
            ) {
                SettingsDetailPane(
                    group = group,
                    viewModel = settingsVm,
                    onOpenSystemNotificationSettings = { false },
                    showBack = showBack,
                    onBack = onBack,
                    onOpenThread = onOpenThread,
                    blacklistContent = { _, _ -> },
                    contentPadding = contentPadding,
                    externalLinkOpener = { false },
                )
            }

            @Composable
            override fun UserProfileContent(
                uid: String, username: String, openThreadsTab: Boolean, navId: Long,
                showBack: Boolean, onBack: () -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenSmsConversation: (SmsConversationArgs) -> Unit, onOpenLogin: () -> Unit, contentPadding: PaddingValues,
            ) {
                Box(Modifier.fillMaxSize())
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
                        settingsProfilePaneRenderer = settingsRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 单栏短消息对话：中部右滑过半返回消息列表
        composeRule.runOnIdle {
            harness.hostViewModel.selectDestination(ShellDestination.Messages, ShellPaneLayoutMode.SinglePane)
            harness.hostViewModel.openSmsConversation(SmsConversationArgs(uid = "88", username = "老友"))
        }
        composeRule.waitForIdle()
        assertNotNull(harness.hostViewModel.state.value.selectedSmsConversation)
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.35f, endX = width * 0.92f, durationMillis = 350L)
        }
        composeRule.waitForIdle()
        assertNull("短消息对话右滑过半应关闭对话回到消息列表", harness.hostViewModel.state.value.selectedSmsConversation)

        // 2. 设置子页（外观与阅读）：向右拖动字号 Slider 时子控件优先消费横向拖动，不触发整屏右滑返回
        composeRule.runOnIdle {
            harness.hostViewModel.openSettingsGroup(SettingsGroup.Appearance, openDetailInSinglePane = true)
        }
        composeRule.waitForIdle()
        val sliderMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
        val initialFontStep = harness.settingsRepo.settingsFlow.value.fontStep
        composeRule.onNode(sliderMatcher).performScrollTo().performTouchInput {
            swipeRight(startX = width * 0.20f, endX = width * 0.90f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertTrue("拖动字号滑块时设置详情页必须仍保持打开", harness.hostViewModel.state.value.isSettingsDetailOpen)
        assertTrue("拖动字号滑块应增大字号档位", harness.settingsRepo.settingsFlow.value.fontStep > initialFontStep)

        // 3. 设置子页（论坛与发帖 -> 管理版块内部子页）：第 1 次右滑关闭管理版块（SettingsScreens.kt:226），第 2 次关闭设置详情，第 3 次退回我的菜单
        composeRule.runOnIdle {
            harness.hostViewModel.openSettingsGroup(SettingsGroup.ForumAndPost, openDetailInSinglePane = true)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("管理版块").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("已关注").assertIsDisplayed()

        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.35f, endX = width * 0.92f, durationMillis = 350L)
        }
        composeRule.waitForIdle()
        assertTrue("第 1 次右滑应先关闭管理版块子页，仍留在设置详情", harness.hostViewModel.state.value.isSettingsDetailOpen)
        composeRule.onNodeWithText("管理版块").assertIsDisplayed()

        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.35f, endX = width * 0.92f, durationMillis = 350L)
        }
        composeRule.waitForIdle()
        assertFalse("第 2 次右滑应关闭设置详情回到设置分组列表", harness.hostViewModel.state.value.isSettingsDetailOpen)
        assertEquals(ShellSidebarEntry.Settings, harness.hostViewModel.state.value.activeMineSubPage)

        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.35f, endX = width * 0.92f, durationMillis = 350L)
        }
        composeRule.waitForIdle()
        assertNull("第 3 次右滑应关闭我的子页回到我的菜单", harness.hostViewModel.state.value.activeMineSubPage)
    }

    // ============================================================================================
    // 验收 3：冲突反例（根列表切版块、看图切图、位置栈先回跳楼前、三栏右栏、浮层抑制）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun conflictCounterExample_rootForumListSwipeRight_switchesToPreviousForumAndDoesNotTriggerBack() {
        val harness = MultiPaneTestHarness()
        // 停在 Buy & Sell（followedForums = [2, 6, 7] 中索引 1；前一项是 Discovery fid=2）
        harness.hostViewModel.selectForumSource(ForumListSource.Forum(6))
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)

        // 再切到 Geek Talks (fid=7)，右滑应切到 Buy & Sell (fid=6)，而非 ReturnToDefaultForum (fid=2)
        composeRule.runOnIdle { harness.hostViewModel.selectForumSource(ForumListSource.Forum(7)) }
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.90f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals(
            "根列表 Geek Talks 右滑必须切到上一个版块 Buy & Sell（fid=6），而非触发返回默认版块（fid=2）",
            ForumListSource.Forum(6),
            harness.hostViewModel.state.value.activeForumSource,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun conflictCounterExample_imageViewerSwipeRight_pagesToPreviousImageWithoutClosingViewerOrThread() {
        val harness = MultiPaneTestHarness()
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
                            ContentBlock.Text(listOf(InlineSpan.Plain("含两张图片的帖子正文"))),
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
            override fun Overlay(
                args: ImageViewerLaunchArgs,
                onDismiss: () -> Unit,
                resolveBoundsForIndex: (index: Int) -> Rect?,
            ) {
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

        // 1. 打开帖子并点击正文第 2 张图 -> 经 NextAppRoot 真实链路打开看图（isImageViewerOpen = true，位于第 2 / 2 页）
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image))[1]
            .performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("2 / 2").assertIsDisplayed()

        // 2. 在看图第 2 页右滑 -> 切回第 1 页，不得关看图也不得关帖子
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.20f, endX = width * 0.90f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 / 2").assertIsDisplayed()
        assertEquals("看图右滑不得关闭底层帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun conflictCounterExample_threadDetailWithPositionStack_firstSwipePopsPositionStackBeforeClosingThread() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val detailVm = harness.createdDetailVms.single()
        assertFalse(detailVm.uiState.value.canPopPositionStack)

        // 跳到最新回复（末页），压入位置栈
        composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("最新回复").performClick()
        composeRule.waitForIdle()
        assertTrue("跳到最新回复后必须存在位置栈", detailVm.uiState.value.canPopPositionStack)
        assertEquals(3, detailVm.uiState.value.page)

        // 第 1 次整屏右滑 -> 应走 OnBackPressedDispatcher 命中 ThreadDetailPane 位置栈，先回到跳楼前位置（第 1 页），不关帖
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.35f, endX = width * 0.92f, durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertEquals("第 1 次右滑不得关闭帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertFalse("第 1 次右滑应弹出位置栈", detailVm.uiState.value.canPopPositionStack)
        assertEquals("第 1 次右滑应回到跳楼前的第 1 页", 1, detailVm.uiState.value.page)

        // 第 2 次整屏右滑 -> 位置栈已空，关闭帖子回到列表
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.35f, endX = width * 0.92f, durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertNull("第 2 次右滑应关闭帖子", harness.hostViewModel.state.value.selectedThread)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun conflictCounterExample_quickReplyAndInlineJumpBarOpen_suppressSwipeBack() {
        val harness = MultiPaneTestHarness()
        val fakePostRepo = FakePostRepository()
        val combinedFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(QuickReplyViewModel::class.java) -> QuickReplyViewModel(fakePostRepo, harness.authRepo) as T
                else -> harness.vmFactory.create(modelClass)
            }
        }
        val combinedOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = harness.parentOwner.viewModelStore
            override val defaultViewModelProviderFactory = combinedFactory
        }
        var spyActive by mutableStateOf(false)
        var backStartedCalls = 0
        var backPressedCalls = 0

        composeRule.setContent {
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides combinedOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            androidx.activity.compose.PredictiveBackHandler(enabled = spyActive) { progress ->
                progress.collect { backStartedCalls++ }
                backPressedCalls++
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        // 1. 展开内联跳页条后，整屏右滑不得触发 OnBackPressedDispatcher，且不关帖
        composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("最新回复").assertIsDisplayed()
        spyActive = true
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.92f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals("内联跳页条展开时右滑不得触发 backStarted", 0, backStartedCalls)
        assertEquals("内联跳页条展开时右滑不得触发 onBackPressed", 0, backPressedCalls)
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        spyActive = false
        composeRule.waitForIdle()
        // 若点击外部遮罩尚未收起，则显式关闭跳页条以便继续测试快速回复
        if (composeRule.onAllNodesWithText("最新回复").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithContentDescription("关闭").performClick()
            composeRule.waitForIdle()
        }

        // 2. 展开快速回复面板后，在输入框区域右滑不得触发 OnBackPressedDispatcher，且快速回复与帖子保持打开
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
        val sendBounds = composeRule.onNodeWithText("发送").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        spyActive = true
        composeRule.waitForIdle()
        composeRule.onRoot().performTouchInput {
            val y = sendBounds.top - 24.dp.toPx()
            swipe(
                start = Offset(width * 0.20f, y),
                end = Offset(width * 0.85f, y),
                durationMillis = 250L,
            )
        }
        composeRule.waitForIdle()
        assertEquals("快速回复打开时右滑不得触发 backStarted", 0, backStartedCalls)
        assertEquals("快速回复打开时右滑不得触发 onBackPressed", 0, backPressedCalls)
        composeRule.onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    @Test
    @Config(qualifiers = "w640dp-h1024dp-xhdpi")
    fun conflictCounterExample_sidebarSinglePaneModalDrawerOpen_suppressesSwipeBack() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        // 240dp 侧栏浮层打开时，在右侧内容区右滑不得触发返回关帖
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.45f, endX = width * 0.95f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals("240dp 侧栏浮层打开时右滑不得关闭帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun systemEdgeGestureZone_touchStartingInsideSystemLeftInset_doesNotTriggerCustomSwipeBack() {
        var startedCount = 0
        var backPressedCount = 0
        val dispatcher = OnBackPressedDispatcher()
        dispatcher.addCallback(
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackStarted(backEvent: BackEventCompat) {
                    startedCount++
                }
                override fun handleOnBackPressed() {
                    backPressedCount++
                }
            },
        )

        composeRule.setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .singlePaneSwipeBack(
                        enabled = true,
                        getDispatcher = { dispatcher },
                        getRootOffsetXPx = { 0f },
                        getSystemGestureLeftPx = { 60f },
                        onSwipeStart = {},
                        onSwipeRelease = {},
                        onSwipeEnd = {},
                    ),
            )
        }
        composeRule.waitForIdle()

        // 起点 x = 20px < systemGestureLeftPx (60px)：交给系统边缘手势，不触发自定义整屏右滑
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = 20f, endX = width * 0.85f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals("系统边缘区起点不得触发自定义 onBackStarted", 0, startedCount)
        assertEquals("系统边缘区起点不得触发自定义 onBackPressed", 0, backPressedCount)

        // 起点 x = 120px > systemGestureLeftPx (60px)：正常触发自定义整屏右滑，且恰好 1 次
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = 120f, endX = width * 0.90f, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals(1, startedCount)
        assertEquals(1, backPressedCount)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun conflictCounterExample_threePaneRightPaneSwipeRight_doesNotTriggerBack() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 三栏右栏（338dp..749dp）中部右滑不触发返回
        composeRule.onRoot().performTouchInput {
            val rightPaneStart = width * 0.55f
            val rightPaneEnd = width * 0.96f
            swipeRight(startX = rightPaneStart, endX = rightPaneEnd, durationMillis = 250L)
        }
        composeRule.waitForIdle()
        assertEquals("三栏右栏右滑不得关闭帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    // ============================================================================================
    // 验收 4：跟手动画（逐帧：进度 0.5 1:1 右移 + 无缩放 + 下层 -w/6 视差、取消回 0 零残留、减动效不跟手）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun predictiveBackAnimation_atHalfProgress_scalesTo095AndRevealsUnderlay_cancelRestoresExact10() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val listItemRestX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val backNodeRest = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
        val titleNodeRest = composeRule.onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot

        // 1. 系统/手势统一入口推进到 progress = 0.5
        composeRule.runOnIdle {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(400f, 300f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.waitForIdle()

        val backNodeHalf = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
        val listItemHalfX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x
        val scaleX = backNodeHalf.width / backNodeRest.width
        val scaleY = backNodeHalf.height / backNodeRest.height
        assertEquals("进度 0.5 时当前页水平缩放恒为 1.0", 1.0f, scaleX, 0.005f)
        assertEquals("进度 0.5 时当前页垂直缩放恒为 1.0", 1.0f, scaleY, 0.005f)
        assertEquals("进度 0.5 时当前页必须 1:1 右移半屏", rootWidth * 0.5f, backNodeHalf.left - backNodeRest.left, 1.5f)
        assertEquals("进度 0.5 时下层页必须位于 -w/6 视差位", -rootWidth / 6f, listItemHalfX - listItemRestX, 1.5f)
        // 上一层帖子列表必须在下方可见
        composeRule.onNodeWithText("测试帖子标题 1002").assertIsDisplayed()
        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

        // 2. 取消返回 -> 逐帧验证 HiMotion.spatialSnap() 弹回过程存在中间帧，最终回到 0 且零残留位移、底层卸载
        var cancelMidLeft = 0f
        var cancelMidScale = 0f
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).dispatchOnBackCancelled() }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            val midBounds = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
            cancelMidLeft = midBounds.left
            cancelMidScale = midBounds.width / backNodeRest.width
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("取消弹回过程缩放恒为 1.0", 1.0f, cancelMidScale, 0.005f)
        assertTrue(
            "取消返回应经 HiMotion.spatialSnap() 平滑弹回而非瞬切（midLeft=$cancelMidLeft, rest=${backNodeRest.left}, half=${backNodeHalf.left}）",
            cancelMidLeft > backNodeRest.left + 1f && cancelMidLeft < backNodeHalf.left - 1f,
        )

        val backNodeAfterCancel = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
        val titleNodeAfterCancel = composeRule.onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
        assertEquals("取消后缩放必须保持 1.0", 1.0f, backNodeAfterCancel.width / backNodeRest.width, 0.005f)
        assertEquals("取消后水平位置必须零残留位移", backNodeRest.left, backNodeAfterCancel.left, 0.5f)
        assertEquals("取消后垂直位置必须零残留位移", backNodeRest.top, backNodeAfterCancel.top, 0.5f)
        assertEquals("取消后标题位置必须零残留位移", titleNodeRest.left, titleNodeAfterCancel.left, 0.5f)
        assertEquals("取消后仍留在帖子 1001", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        composeRule.onNodeWithText("测试帖子标题 1002").assertDoesNotExist()

        // 3. 再次推进到 progress = 0.5 后提交 -> 逐帧验证退出动画从跟手位置顺滑向右继续滑出（无归零闪帧），最终回到列表
        composeRule.runOnIdle {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(400f, 300f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.waitForIdle()
        val halfBeforeCommitLeft = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot.left
        var commitMidLeft = 0f
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            commitMidLeft = composeRule.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
            ).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.left ?: Float.MAX_VALUE
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertTrue(
            "提交退场必须从跟手位置继续向右滑出（halfLeft=$halfBeforeCommitLeft, midLeft=$commitMidLeft）",
            commitMidLeft >= halfBeforeCommitLeft,
        )
        assertNull("提交返回后应关闭帖子回到列表", harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1002").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun predictiveBackAnimation_whenSwipeBackSettingDisabled_systemEdgePredictiveBackStillAnimates() {
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(swipeBackEnabled = false))
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val listItemRestX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val backRest = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot

        composeRule.runOnIdle {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(400f, 300f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.waitForIdle()

        val backHalf = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
        val listItemHalfX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x
        assertEquals("关闭整屏右滑开关后，系统边缘预测性返回仍须保持 1.0 无缩放", 1.0f, backHalf.width / backRest.width, 0.005f)
        assertEquals("关闭整屏右滑开关后，系统边缘预测性返回仍须 1:1 右移半屏", rootWidth * 0.5f, backHalf.left - backRest.left, 1.5f)
        assertEquals("关闭整屏右滑开关后，下层页仍须处于 -w/6 视差位", -rootWidth / 6f, listItemHalfX - listItemRestX, 1.5f)
        composeRule.onNodeWithText("测试帖子标题 1002").assertIsDisplayed()

        composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertNull("系统边缘预测性返回提交后应正常关闭帖子", harness.hostViewModel.state.value.selectedThread)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun predictiveBackAnimation_reducedMotion_doesNotTrackFingerAndSwitchesDirectlyOnCommit() =
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness()
            var dispatcher: OnBackPressedDispatcher? = null

            setContent {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                harness.RenderRoot()
            }
            waitForIdle()

            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            val backRest = onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot

            runOnIdle {
                val d = requireNotNull(dispatcher)
                d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(400f, 300f, 0.5f, BackEventCompat.EDGE_LEFT))
            }
            waitForIdle()

            val backHalf = onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
            assertEquals("减少动效时不得跟手缩放", backRest.width, backHalf.width, 0.5f)
            assertEquals("减少动效时不得跟手平移", backRest.left, backHalf.left, 0.5f)
            onNodeWithText("测试帖子标题 1002").assertDoesNotExist()

            runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            waitForIdle()
            assertNull("减少动效时松手提交仍直接返回", harness.hostViewModel.state.value.selectedThread)
            onNodeWithText("测试帖子标题 1002").assertIsDisplayed()
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun predictiveBackAnimation_drilldownOverThreadWithPositionStack_underlayDoesNotHijackBackDispatcher() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        // 1. 打开帖子并压入位置栈，再下钻到用户资料页
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("最新回复").performClick()
        composeRule.waitForIdle()
        val detailVm = harness.createdDetailVms.single()
        assertTrue(detailVm.uiState.value.canPopPositionStack)

        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("42", "资料测试用户") }
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        // 2. 在资料页触发预测性返回到 0.5 -> 底层挂载帖子 1001（带位置栈），不得劫持 dispatcher
        composeRule.runOnIdle {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(400f, 300f, 0.5f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.waitForIdle()

        // 3. 提交返回 -> 必须先关闭资料页，且帖子 1001 仍保留其位置栈
        composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
        composeRule.waitForIdle()
        assertTrue("应弹出资料页回到帖子详情", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue("底层帖子原有位置栈不得被提前弹出", detailVm.uiState.value.canPopPositionStack)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun predictiveBackAnimation_duringBottomPillExit_neverExceedsThreeGlassMarkers() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot(glassEnvironment = GlassEnvironmentState.RefractionAndBlur)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed()

        // 冻结时钟：点开帖子后仅推进 2 帧，确保底部导航胶囊仍在退场动画中挂载（1 块玻璃 + 详情顶底 2 块 = 3 块）
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()

            assertTrue(
                "底栏胶囊退场动画未完时 BottomPill 应仍在组合树中",
                composeRule.onAllNodesWithTag(HiShellTestTags.BottomPill).fetchSemanticsNodes().isNotEmpty(),
            )
            composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)

            // 立即在底栏退场中途发起预测性返回至 0.5 -> 底层 Forum 必须挂起液态玻璃，同屏 HiGlassMarker 严守 ≤ 3
            val d = requireNotNull(dispatcher)
            composeRule.runOnUiThread {
                d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
                d.dispatchOnBackProgressed(BackEventCompat(400f, 300f, 0.5f, BackEventCompat.EDGE_LEFT))
            }
            repeat(3) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            }
            // 上一层帖子列表已可见，但因底层挂起玻璃，总玻璃数仍 ≤ 3
            assertTrue(
                "跟手半程底层帖子列表必须已挂载",
                composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isNotEmpty(),
            )

            // 提交返回，逐帧检查退场动画全程（ActiveUnderlay + ExitingTop 均挂起玻璃，底栏胶囊重新入场）≤ 3
            composeRule.runOnUiThread { d.onBackPressed() }
            repeat(15) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertNull("提交返回后应回到帖子列表", harness.hostViewModel.state.value.selectedThread)
        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun swipeBackGesture_dispatcherChangesMidDrag_pairsStartAndEndOnOriginalDispatcher() {
        var startedCount = 0
        var progressedCount = 0
        var cancelledCount = 0
        val firstDispatcher = OnBackPressedDispatcher()
        firstDispatcher.addCallback(
            object : androidx.activity.OnBackPressedCallback(true) {
                override fun handleOnBackStarted(backEvent: BackEventCompat) { startedCount++ }
                override fun handleOnBackProgressed(backEvent: BackEventCompat) { progressedCount++ }
                override fun handleOnBackCancelled() { cancelledCount++ }
                override fun handleOnBackPressed() = Unit
            },
        )
        var currentDispatcher: OnBackPressedDispatcher? = firstDispatcher

        composeRule.setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .singlePaneSwipeBack(
                        enabled = true,
                        getDispatcher = { currentDispatcher },
                        getRootOffsetXPx = { 0f },
                        getSystemGestureLeftPx = { 0f },
                        onSwipeStart = {},
                        onSwipeRelease = {},
                        onSwipeEnd = {},
                    ),
            )
        }
        composeRule.waitForIdle()

        composeRule.onRoot().performTouchInput {
            down(Offset(width * 0.30f, height * 0.5f))
            moveBy(Offset(width * 0.15f, 0f), delayMillis = 200L)
        }
        assertEquals(1, startedCount)
        // 锁定手势后宿主 dispatcher 置空，后续 progress 与 cancel 仍必须成对落回首次缓存的 firstDispatcher
        currentDispatcher = null
        composeRule.onRoot().performTouchInput {
            moveBy(Offset(width * 0.10f, 0f), delayMillis = 200L)
            up()
        }
        composeRule.waitForIdle()

        assertEquals(1, startedCount)
        assertTrue(progressedCount >= 2)
        assertEquals("Started 与 Cancelled 必须严格成对作用于同一 dispatcher", 1, cancelledCount)
    }
}
