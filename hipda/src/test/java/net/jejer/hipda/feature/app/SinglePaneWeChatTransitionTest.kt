package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsGroupsPane
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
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

/**
 * U34 验收测试：微信式单栏整页平移动画（跟手 1:1 + 底层 -1/3 视差、非手势返回、进入二级页、连点/打断、减少动效与三栏反例）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class SinglePaneWeChatTransitionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun paneMatcher(title: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    private fun SemanticsNode.unclippedWidthInRoot(): Float {
        val coords = layoutInfo.coordinates
        return coords.localToRoot(Offset(size.width.toFloat(), 0f)).x - coords.localToRoot(Offset.Zero).x
    }

    private fun SemanticsNode.unclippedHeightInRoot(): Float {
        val coords = layoutInfo.coordinates
        return coords.localToRoot(Offset(0f, size.height.toFloat())).y - coords.localToRoot(Offset.Zero).y
    }

    private fun scrollFirstListBy(deltaY: Float) {
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)
        composeRule.onAllNodes(scrollable)[0].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, deltaY) }
        composeRule.waitForIdle()
    }

    private fun readFirstListScroll(): Float {
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        return composeRule.onAllNodes(scrollable)[0].fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
    }

    // ============================================================================================
    // 验收 1：几何纯函数单测与松手初速度传递验证
    // ============================================================================================

    @Test
    fun geometryPureFunction_progressZeroHalfOneAndClamping_matchesWeChatSpec() {
        val w = 900f
        val at0 = computeSinglePaneBackTransform(progress = 0f, containerWidthPx = w)
        assertEquals(0f, at0.topTranslationX, 0.0001f)
        assertEquals(-w / 3f, at0.underlayTranslationX, 0.001f)
        assertEquals(0.25f, at0.underlayScrimAlpha, 0.0001f)
        assertEquals(SINGLE_PANE_EDGE_SHADOW_MAX_ALPHA, at0.topEdgeShadowAlpha, 0.0001f)

        val atHalf = computeSinglePaneBackTransform(progress = 0.5f, containerWidthPx = w)
        assertEquals(w * 0.5f, atHalf.topTranslationX, 0.001f)
        assertEquals(-w / 6f, atHalf.underlayTranslationX, 0.001f)
        assertEquals(0.125f, atHalf.underlayScrimAlpha, 0.0001f)
        assertEquals(SINGLE_PANE_EDGE_SHADOW_MAX_ALPHA * 0.5f, atHalf.topEdgeShadowAlpha, 0.0001f)

        val at1 = computeSinglePaneBackTransform(progress = 1f, containerWidthPx = w)
        assertEquals(w, at1.topTranslationX, 0.001f)
        assertEquals(0f, at1.underlayTranslationX, 0.0001f)
        assertEquals(0f, at1.underlayScrimAlpha, 0.0001f)
        assertEquals(0f, at1.topEdgeShadowAlpha, 0.0001f)

        // 越界裁剪与零宽安全
        assertEquals(at0, computeSinglePaneBackTransform(progress = -0.3f, containerWidthPx = w))
        assertEquals(at1, computeSinglePaneBackTransform(progress = 1.4f, containerWidthPx = w))
        val zeroW = computeSinglePaneBackTransform(progress = 0.5f, containerWidthPx = 0f)
        assertEquals(0f, zeroW.topTranslationX, 0.0001f)
        assertEquals(0f, zeroW.underlayTranslationX, 0.0001f)
        assertEquals(0.125f, zeroW.underlayScrimAlpha, 0.0001f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun releaseVelocity_positiveVelocityAdvancesCommitExitFasterThanZeroVelocity() {
        var slowController: SinglePanePredictiveBackController? = null
        var fastController: SinglePanePredictiveBackController? = null
        val dummyState = NextAppState()
        composeRule.setContent {
            val scope = net.jejer.hipda.ui.designsystem.motion.rememberHiMotionCoroutineScope()
            slowController = androidx.compose.runtime.remember(scope) { SinglePanePredictiveBackController(scope) }
            fastController = androidx.compose.runtime.remember(scope) { SinglePanePredictiveBackController(scope) }
        }
        composeRule.waitForIdle()

        val slow = requireNotNull(slowController)
        val fast = requireNotNull(fastController)
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle {
                slow.commitExit("exiting", dummyState, "target", ShellPaneLayoutMode.SinglePane, startProgress = 0.25f, initialVelocity = 0f)
                fast.commitExit("exiting", dummyState, "target", ShellPaneLayoutMode.SinglePane, startProgress = 0.25f, initialVelocity = 6f)
            }
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            assertTrue(
                "携带正向松手初速度的退场在前几帧应比零初速度推进更远（fast=${fast.progress}, slow=${slow.progress}）",
                fast.progress > slow.progress + 0.02f,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(SinglePaneBackPhase.Idle, slow.phase)
        assertEquals(SinglePaneBackPhase.Idle, fast.phase)
    }

    // ============================================================================================
    // 验收 2：逐帧跟手测试（右滑 50% 两层位置、不足阈值回 0 无残留、过阈值出栈 1 层）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun frameByFrame_swipeHoldAtHalf_tracksOneToOneAndUnderlayMinusOneSixth_cancelAndCommit() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val listItemRestX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x

        // 进入帖子并等动画结束
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val backRestNode = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode()
        val backRestX = backRestNode.positionInRoot.x
        val backRestY = backRestNode.positionInRoot.y
        val backRestW = backRestNode.unclippedWidthInRoot()
        val backRestH = backRestNode.unclippedHeightInRoot()

        // 1. 真实触摸右滑至恰好 50% 宽度并按住不松手 -> 逐帧测量两层位置
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onRoot().performTouchInput {
                val y = height * 0.5f
                val startX = width * 0.25f
                down(Offset(startX, y))
                // 缓慢向右滑满 50% 宽度（0.25w -> 0.75w）
                val steps = 10
                val stepDx = (width * 0.5f) / steps
                repeat(steps) { moveBy(Offset(stepDx, 0f), delayMillis = 30L) }
            }
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }

            val backHalfNode = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode()
            val backHalfX = backHalfNode.positionInRoot.x
            val listItemHalfX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x

            assertEquals("跟手 50% 时当前页水平缩放恒为 1.0", 1.0f, backHalfNode.unclippedWidthInRoot() / backRestW, 0.005f)
            assertEquals("跟手 50% 时当前页垂直缩放恒为 1.0", 1.0f, backHalfNode.unclippedHeightInRoot() / backRestH, 0.005f)
            assertEquals(
                "跟手 50% 时当前页应 1:1 右移 0.5w",
                rootWidth * 0.5f,
                backHalfX - backRestX,
                2.5f,
            )
            assertEquals(
                "跟手 50% 时下层页应位于 -w/6 视差位",
                -rootWidth / 6f,
                listItemHalfX - listItemRestX,
                2.5f,
            )

            // 拖回 30% 慢速松手 -> 不足阈值走 spatialSnap 回到 0，无残留位移
            composeRule.onRoot().performTouchInput {
                moveBy(Offset(-width * 0.20f, 0f), delayMillis = 300L)
            }
            composeRule.mainClock.advanceTimeByFrame()
            val beforeReleaseX = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().positionInRoot.x
            composeRule.onRoot().performTouchInput { up() }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            val cancelMidNode = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode()
            val cancelMidX = cancelMidNode.positionInRoot.x
            assertEquals("取消弹回过程缩放恒为 1.0", 1.0f, cancelMidNode.unclippedWidthInRoot() / backRestW, 0.005f)
            assertTrue(
                "取消弹回期间应存在平滑中间帧（x=$cancelMidX, beforeRelease=$beforeReleaseX, rest=$backRestX）",
                cancelMidX > backRestX + 1f && cancelMidX < beforeReleaseX - 1f,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        val backAfterCancel = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode()
        assertEquals("取消后当前页水平零残留位移", backRestX, backAfterCancel.positionInRoot.x, 0.5f)
        assertEquals("取消后当前页垂直零残留位移", backRestY, backAfterCancel.positionInRoot.y, 0.5f)
        assertEquals("取消后应留在原帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 2. 下钻到用户资料页后再右滑过阈值 -> 恰好出栈 1 层（回到帖子 1001，不连关帖子）
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("42", "测试作者") }
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onRoot().performTouchInput {
                swipeRight(startX = width * 0.25f, endX = width * 0.85f, durationMillis = 300L)
            }
            repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertTrue("过阈值释放应出栈资料页", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("一次返回必须恰好出栈 1 层，留在帖子 1001", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    // ============================================================================================
    // 验收 3：非手势返回（系统返回键与顶栏返回按钮走 0 -> 1 退场动画，不再硬切）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun nonGestureBack_systemBackKey_animatesExitFromZeroToWidthAndPopsOneLayer() {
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
        val backRestNode = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode()
        val backRestX = backRestNode.positionInRoot.x
        val backRestW = backRestNode.unclippedWidthInRoot()

        val observedTopDeltas = mutableListOf<Float>()
        val observedUnderlayDeltas = mutableListOf<Float>()

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                val backNodes = composeRule.onAllNodes(
                    SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
                ).fetchSemanticsNodes()
                if (backNodes.isNotEmpty()) {
                    val node = backNodes.first()
                    assertEquals("非手势退场缩放恒为 1.0", 1.0f, node.unclippedWidthInRoot() / backRestW, 0.005f)
                    observedTopDeltas += node.positionInRoot.x - backRestX
                }
                val listNodes = composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes()
                if (listNodes.isNotEmpty()) {
                    observedUnderlayDeltas += listNodes.first().positionInRoot.x - listItemRestX
                }
                composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(
            "按返回键推进若干帧时当前页位移应落在 (0, w) 之间（不再硬切），observed=$observedTopDeltas",
            observedTopDeltas.any { it > 10f && it < rootWidth - 10f },
        )
        assertTrue(
            "按返回键退场期间下层页位移应落在 (-w/3, 0) 之间，observed=$observedUnderlayDeltas",
            observedUnderlayDeltas.any { it < -10f && it > -rootWidth / 3f - 2f },
        )
        assertNull("退场结束后应出栈 1 层回到列表", harness.hostViewModel.state.value.selectedThread)
        val finalListX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x
        assertEquals("退场结束后下层页必须精确归零", listItemRestX, finalListX, 0.5f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun nonGestureBack_topBarBackButton_animatesExitAndPopsOneLayer() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val listItemRestX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val backRestX = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().positionInRoot.x

        val observedTopDeltas = mutableListOf<Float>()
        val observedUnderlayDeltas = mutableListOf<Float>()

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithContentDescription("返回").performClick()
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                val backNodes = composeRule.onAllNodes(
                    SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
                ).fetchSemanticsNodes()
                if (backNodes.isNotEmpty()) {
                    observedTopDeltas += backNodes.first().positionInRoot.x - backRestX
                }
                val listNodes = composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes()
                if (listNodes.isNotEmpty()) {
                    observedUnderlayDeltas += listNodes.first().positionInRoot.x - listItemRestX
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(
            "点顶栏返回按钮推进若干帧时当前页位移应落在 (0, w) 之间，observed=$observedTopDeltas",
            observedTopDeltas.any { it > 10f && it < rootWidth - 10f },
        )
        assertTrue(
            "点顶栏返回按钮退场期间下层页位移应落在 (-w/3, 0) 之间，observed=$observedUnderlayDeltas",
            observedUnderlayDeltas.any { it < -10f && it > -rootWidth / 3f - 2f },
        )
        assertNull("退场结束后应关闭帖子回到列表", harness.hostViewModel.state.value.selectedThread)
    }

    // ============================================================================================
    // 验收 4：进入二级页（新页 w -> 0，下层页 0 -> -w/3，零首帧硬切闪烁）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun enterSecondaryPage_listToThread_slidesNewPageInFromRightAndUnderlayLeft() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val listItemRestX = composeRule.onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().positionInRoot.x

        val observedTopXs = mutableListOf<Float>()
        val observedUnderlayDeltas = mutableListOf<Float>()

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.mainClock.advanceTimeByFrame()
            // 首帧绝不能闪在 0 位（应从右侧容器宽附近起推）
            val firstBackX = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().positionInRoot.x
            assertTrue("进入首帧新页必须仍在右侧而非硬切到 0（firstBackX=$firstBackX）", firstBackX > rootWidth * 0.5f)

            repeat(12) {
                composeRule.mainClock.advanceTimeByFrame()
                val backNodes = composeRule.onAllNodes(
                    SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
                ).fetchSemanticsNodes()
                if (backNodes.isNotEmpty()) {
                    observedTopXs += backNodes.first().positionInRoot.x
                }
                val listNodes = composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes()
                if (listNodes.isNotEmpty()) {
                    observedUnderlayDeltas += listNodes.first().positionInRoot.x - listItemRestX
                }
                composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        val settledBackX = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().positionInRoot.x
        val observedTopDeltas = observedTopXs.map { it - settledBackX }
        assertTrue(
            "进入推进若干帧时新页位移应落在 (0, w) 之间，observed=$observedTopDeltas",
            observedTopDeltas.any { it > 10f && it < rootWidth - 10f },
        )
        assertTrue(
            "进入推进若干帧时下层页位移应落在 (-w/3, 0) 之间，observed=$observedUnderlayDeltas",
            observedUnderlayDeltas.any { it < -10f && it > -rootWidth / 3f - 2f },
        )
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        composeRule.onNodeWithText("测试帖子标题 1002").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun enterSecondaryPage_drilldownSmsSettingsAndMineSubPage_allSlideFromRight() {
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
                selectedGroup: SettingsGroup, isSidebar: Boolean, showBack: Boolean, onBack: (() -> Unit)?,
                onSelectGroup: (SettingsGroup) -> Unit, contentPadding: PaddingValues, listState: LazyListState,
            ) = SettingsGroupsPane(selectedGroup, isSidebar, showBack, onBack, onSelectGroup, contentPadding, listState)

            @Composable
            override fun SettingsDetailContent(
                group: SettingsGroup, showBack: Boolean, onBack: (() -> Unit)?,
                onOpenThread: (ThreadNavArgs) -> Unit,
                externalLinkOpener: ExternalLinkOpener,
                onOpenLogin: () -> Unit, contentPadding: PaddingValues,
            ) = SettingsDetailPane(
                group = group, viewModel = settingsVm, onOpenSystemNotificationSettings = { false },
                showBack = showBack, onBack = onBack, onOpenThread = onOpenThread,
                blacklistContent = { _, _ -> }, contentPadding = contentPadding,
                externalLinkOpener = externalLinkOpener,
            )

            @Composable
            override fun UserProfileContent(
                uid: String, username: String, openThreadsTab: Boolean, navId: Long,
                showBack: Boolean, onBack: () -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenSmsConversation: (SmsConversationArgs) -> Unit, onOpenLogin: () -> Unit, contentPadding: PaddingValues,
            ) {
                Box(Modifier.fillMaxSize()) {
                    androidx.compose.material3.Text("资料:$username")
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
                        settingsProfilePaneRenderer = settingsRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        // 1. 帖子 -> 用户资料
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val profileLefts = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("42", "老友") }
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodesWithText("资料:老友").fetchSemanticsNodes().firstOrNull()?.let {
                    profileLefts += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertTrue("帖子进入用户资料应从右侧推入，observed=$profileLefts", profileLefts.any { it > 10f && it < rootWidth - 10f })

        // 2. 消息 -> 短消息对话
        composeRule.runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Messages, ShellPaneLayoutMode.SinglePane) }
        composeRule.waitForIdle()
        val smsLefts = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.openSmsConversation(SmsConversationArgs("88", "对话好友")) }
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodesWithText("对话好友").fetchSemanticsNodes().firstOrNull()?.let {
                    smsLefts += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertTrue("进入短消息对话应从右侧推入，observed=$smsLefts", smsLefts.any { it > 10f && it < rootWidth - 10f })

        // 3. 我的 -> 设置分组 -> 设置详情（含我的子页与设置子页）
        composeRule.runOnIdle { harness.hostViewModel.selectDestination(ShellDestination.Mine, ShellPaneLayoutMode.SinglePane) }
        composeRule.waitForIdle()
        val settingsGroupLefts = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Settings, ShellPaneLayoutMode.SinglePane) }
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodesWithText("外观与阅读").fetchSemanticsNodes().firstOrNull()?.let {
                    settingsGroupLefts += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertTrue("进入我的子页应从右侧推入，observed=$settingsGroupLefts", settingsGroupLefts.any { it > 10f && it < rootWidth - 10f })

        val settingsDetailLefts = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.selectSettingsGroup(SettingsGroup.Appearance, openDetailInSinglePane = true) }
            repeat(10) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodesWithText("主题").fetchSemanticsNodes().firstOrNull()?.let {
                    settingsDetailLefts += it.positionInRoot.x
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertTrue("进入设置子页应从右侧推入，observed=$settingsDetailLefts", settingsDetailLefts.any { it > 10f && it < rootWidth - 10f })
    }

    // ============================================================================================
    // 验收 5：连点与打断（动画中再次返回恰好按次数出栈不越根；进入动画中返回回到列表且滚动位不变）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun rapidBackDuringExit_popsExactCountAndNeverOvershootsRoot() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        // 压两层：Forum (0) -> Thread 1001 (1) -> UserProfile 42 (2)
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("42", "测试作者") }
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

        composeRule.mainClock.autoAdvance = false
        try {
            val d = requireNotNull(dispatcher)
            // 第 1 次返回：出栈资料页，推进 3 帧处于退场动画中途
            composeRule.runOnIdle { d.onBackPressed() }
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            assertTrue("第 1 次返回应弹出资料页", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
            assertEquals("第 1 次返回仍应留在帖子 1001", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
            val exitingProfileOrBackNodes = composeRule.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
            ).fetchSemanticsNodes()
            assertTrue("第 1 次退场动画中途应仍挂载退场页与下层帖子（nodes=${exitingProfileOrBackNodes.size}）", exitingProfileOrBackNodes.size >= 2)

            // 第 2 次返回（动画中途）：出栈帖子 1001，推进 3 帧处于退场动画中途
            composeRule.runOnIdle { d.onBackPressed() }
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            assertNull("第 2 次返回应关闭帖子回到列表", harness.hostViewModel.state.value.selectedThread)
            assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)

            // 第 3 次返回（已在根页且退场动画中途）：不得越过根页或触发异常
            composeRule.runOnIdle {
                assertFalse("根页时 handleBack 必须返回 false（PassToSystem）", harness.hostViewModel.handleBack(ShellPaneLayoutMode.SinglePane))
            }
            repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun doubleTapExitingPage_duringExitAnimation_doesNotDoublePopUnderlay() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        // 压两层：Forum (0) -> Thread 1001 (1) -> UserProfile 42 (2)
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("42", "测试作者") }
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        composeRule.mainClock.autoAdvance = false
        try {
            // 点击资料页顶栏返回按钮开始退场，推进 3 帧后再次点击退场中资料页自身的返回按钮 -> 不得连关帖子 1001
            composeRule.onNodeWithContentDescription("返回").performClick()
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            val backNodes = composeRule.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
            ).fetchSemanticsNodes()
            val exitingBackNode = backNodes.maxByOrNull { it.boundsInRoot.left }
            assertNotNull("退场中途应找到向右移动中的资料页返回按钮", exitingBackNode)
            val exitingCenter = requireNotNull(exitingBackNode).boundsInRoot.center
            composeRule.onRoot().performTouchInput {
                down(exitingCenter)
                up()
            }
            repeat(2) { composeRule.mainClock.advanceTimeByFrame() }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertTrue("资料页应已关闭", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("连点退场中页面的返回按钮不得多弹一层关闭帖子 1001", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun animationFrames_underlayDoesNotRecomposePerFrameDuringTransition() {
        val harness = MultiPaneTestHarness()
        var forumComposeCount = 0
        var dispatcher: OnBackPressedDispatcher? = null

        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            net.jejer.hipda.ui.designsystem.HiTheme {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                        val appState by harness.hostViewModel.state.collectAsState()
                        val slotHolder = rememberMultiPaneSlotHolder(harness.hostViewModel)
                        val paneLayout = net.jejer.hipda.ui.shell.currentShellPaneLayout(leftCollapsedPref = false, hasDetailContent = appState.hasDetailContent)
                        MultiPaneReadingContainer(
                            paneLayout = paneLayout,
                            appState = appState,
                            hostViewModel = harness.hostViewModel,
                            contentPadding = PaddingValues(),
                            persistedPaneSplit = net.jejer.hipda.data.settings.PaneSplit.DEFAULT,
                            persistedMiddleWidthDp = null,
                            onPaneSplitChange = {},
                            onMiddleWidthChange = {},
                            forumSwitchStyle = net.jejer.hipda.data.settings.ForumSwitchStyle.TABS,
                            onOpenSidebarDrawer = null,
                            slotHolder = slotHolder,
                            forumContent = { _, _, _ ->
                                forumComposeCount++
                                Box(Modifier.fillMaxSize()) { androidx.compose.material3.Text("底层论坛列表") }
                            },
                            detailContent = { args, _, _, _, _ ->
                                Box(Modifier.fillMaxSize()) { androidx.compose.material3.Text("帖子:${args.tid}") }
                            },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.hostViewModel.openThread(ThreadNavArgs("1001", "标题", 2)) }
        composeRule.waitForIdle()

        // 跟手从 0.1 推到 0.8（7 次进度变化）：下层页在进度更新期间应 0 次逐帧重组
        composeRule.runOnIdle {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(80f, 300f, 0.1f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.waitForIdle()
        val countAfterScrubStart = forumComposeCount
        for (step in 2..8) {
            composeRule.runOnIdle {
                requireNotNull(dispatcher).dispatchOnBackProgressed(
                    BackEventCompat(step * 80f, 300f, step * 0.1f, BackEventCompat.EDGE_LEFT),
                )
            }
            composeRule.waitForIdle()
        }
        assertEquals(
            "跟手进度逐帧变化期间下层页不得逐帧重组",
            countAfterScrubStart,
            forumComposeCount,
        )
    }

    // ============================================================================================
    // 修改轮回归：B1（SinglePane ↔ SidebarSinglePane 我的子页切窗不崩）与 B3（同批次连按 3 次返回）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w640dp-h1024dp-xhdpi")
    fun b1_mineSubPage_singlePaneAndSidebarSinglePaneRoundTrip_doesNotCrashOrAnimateAndPreservesScroll() {
        val harness = MultiPaneTestHarness()
        val windowSize = mutableStateOf(DpSize(559.dp, 749.dp))
        val mineRenderer = object : net.jejer.hipda.feature.common.SearchMinePaneRenderer {
            @Composable
            override fun SearchContent(
                showBack: Boolean, onBack: (() -> Unit)?, onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenForum: (Int) -> Unit, onOpenUserProfile: (String, String) -> Unit,
                onOpenLogin: () -> Unit, contentPadding: PaddingValues, listState: LazyListState,
                searchFocusRequestToken: Long,
                onConsumeSearchFocusRequest: (Long) -> Unit,
            ) = Box(Modifier.fillMaxSize())

            @Composable
            override fun MineMenuContent(
                account: net.jejer.hipda.data.account.SavedAccount?, onAccountClick: () -> Unit,
                onSelectSubEntry: (ShellSidebarEntry) -> Unit, contentPadding: PaddingValues,
            ) {
                Box(Modifier.fillMaxSize()) { androidx.compose.material3.Text("我的菜单") }
            }

            @Composable
            override fun MineSubPageContent(
                entry: ShellSidebarEntry, isSidebar: Boolean, showBack: Boolean, onBack: (() -> Unit)?,
                onSelectMineEntry: (ShellSidebarEntry) -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenLogin: () -> Unit, contentPadding: PaddingValues, listState: LazyListState,
            ) {
                androidx.compose.foundation.lazy.LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(30) { idx ->
                        androidx.compose.material3.Text(
                            text = "浏览历史条目 $idx",
                            modifier = Modifier.fillMaxWidth().height(64.dp),
                        )
                    }
                }
            }
        }

        composeRule.setContent {
            MultiPaneResizableWindowHost(windowSize.value) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = harness.authRepo.currentAccount,
                            smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                            notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                            imageLoader = OfflineTestImageLoader,
                            searchMinePaneRenderer = mineRenderer,
                            hostViewModel = harness.hostViewModel,
                            forumViewModel = harness.forumViewModel,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 559×749dp (SinglePane) 进入「我的」->「浏览历史」子页并滚动至中段
        composeRule.runOnIdle {
            harness.hostViewModel.selectDestination(ShellDestination.Mine, ShellPaneLayoutMode.SinglePane)
            harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.History, ShellPaneLayoutMode.SinglePane)
        }
        composeRule.waitForIdle()
        scrollFirstListBy(400f)
        val scrollBefore = readFirstListScroll()
        assertTrue("浏览历史应先滚离顶部，scrollBefore=$scrollBefore", scrollBefore > 0f)

        // 2. 正向切窗 559×749dp (SinglePane) -> 640×1024dp (SidebarSinglePane)：不崩、不播单栏平移动画、保留滚动位
        val visibleItemText = (0 until 30).map { "浏览历史条目 $it" }.first {
            composeRule.onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty()
        }
        val sidebarWidthPx = with(composeRule.density) { 64.dp.toPx() }
        composeRule.mainClock.autoAdvance = false
        try {
            windowSize.value = DpSize(640.dp, 1024.dp)
            repeat(4) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                val nodes = composeRule.onAllNodesWithText(visibleItemText).fetchSemanticsNodes()
                assertEquals("切至 SidebarSinglePane 第 $frame 帧不得双份挂载子页", 1, nodes.size)
                val x = nodes.single().positionInRoot.x
                assertTrue(
                    "切至 SidebarSinglePane 第 $frame 帧仅允许壳层侧栏伸缩 [0, 64dp]，不得触发单栏进退平移（x=$x）",
                    x in -1f..(sidebarWidthPx + 1f),
                )
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("切至 SidebarSinglePane 后必须保留子页滚动位", scrollBefore, readFirstListScroll(), 2f)

        // 3. 反向切窗 640×1024dp (SidebarSinglePane) -> 559×749dp (SinglePane)：不崩、不播单栏平移动画、保留滚动位
        composeRule.mainClock.autoAdvance = false
        try {
            windowSize.value = DpSize(559.dp, 749.dp)
            repeat(4) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                val nodes = composeRule.onAllNodesWithText(visibleItemText).fetchSemanticsNodes()
                assertEquals("切回 SinglePane 第 $frame 帧不得双份挂载子页", 1, nodes.size)
                val x = nodes.single().positionInRoot.x
                assertTrue(
                    "切回 SinglePane 第 $frame 帧仅允许壳层侧栏伸缩 [0, 64dp]，不得触发单栏进退平移（x=$x）",
                    x in -1f..(sidebarWidthPx + 1f),
                )
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("切回 SinglePane 后必须保留子页滚动位", scrollBefore, readFirstListScroll(), 2f)

        // 4. 转场动画中途跨断点切窗（MineMenu -> History 进入动画中途从 559dp 切到 640dp）：不崩、立即清掉过渡态
        composeRule.runOnIdle { harness.hostViewModel.returnToMineMenu(false) }
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.History, ShellPaneLayoutMode.SinglePane) }
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            windowSize.value = DpSize(640.dp, 1024.dp)
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.mainClock.advanceTimeByFrame()
            composeRule.onNodeWithText("我的菜单").assertDoesNotExist()
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.selectedSidebarEntry)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun b3_rapidThreeSystemBacksInSameBatch_popsAllThreeLayersWithoutSwallowing() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        // 压入 3 层二级页：Forum (0) -> Thread 1001 (1) -> UserProfile 42 (2) -> SmsConversation 42 (3)
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            harness.hostViewModel.pushUserProfile("42", "资料用户")
            harness.hostViewModel.pushSmsConversation(SmsConversationArgs("42", "资料用户"))
        }
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(2, harness.hostViewModel.state.value.detailDrilldownStack.size)

        // 同批次连续触发 3 次系统返回（未排干主线程异步协程队列）：必须出栈全部 3 层，不吞键
        composeRule.mainClock.autoAdvance = false
        try {
            val d = requireNotNull(dispatcher)
            composeRule.runOnUiThread {
                d.onBackPressed()
                d.onBackPressed()
                d.onBackPressed()
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        val finalState = harness.hostViewModel.state.value
        assertTrue("同批次 3 次返回应清空下钻栈，实际=${finalState.detailDrilldownStack}", finalState.detailDrilldownStack.isEmpty())
        assertNull("同批次 3 次返回应关闭帖子回到列表，实际=${finalState.selectedThread}", finalState.selectedThread)
        assertEquals(ShellDestination.Forum, finalState.selectedDestination)
        composeRule.onNodeWithText("测试帖子标题 1001").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun interruptEnterWithBack_returnsToListPreservingExactScrollPositionAndZeroExtraRequests() {
        val harness = MultiPaneTestHarness()
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        // 先把列表滚到中段
        scrollFirstListBy(950f)
        val scrollBefore = readFirstListScroll()
        assertTrue("列表应先滚离顶部，scrollBefore=$scrollBefore", scrollBefore > 0f)
        val refreshCallsBefore = harness.threadListRepo.refreshCalls.get()
        val rootWidth = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width

        // 找当前屏内可见的帖子条目点击进入
        val visibleThreadTitle = (1001..1030)
            .map { "测试帖子标题 $it" }
            .first { title ->
                composeRule.onAllNodesWithText(title).fetchSemanticsNodes().any { node ->
                    node.boundsInRoot.top > 180f && node.boundsInRoot.bottom < 1400f
                }
            }

        var enterMidLeft = 0f
        var reverseMidLeft = 0f

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithText(visibleThreadTitle).performClick()
            repeat(4) { composeRule.mainClock.advanceTimeByFrame() }
            enterMidLeft = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot.left
            assertTrue(
                "进入动画中途新页应位于 (0, w) 之间（enterMidLeft=$enterMidLeft, w=$rootWidth）",
                enterMidLeft > 10f && enterMidLeft < rootWidth - 10f,
            )

            // 进入动画中途按返回键打断 -> 从当前位置反向退出，不跳回 0
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            repeat(3) { composeRule.mainClock.advanceTimeByFrame() }
            reverseMidLeft = composeRule.onAllNodes(
                SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回")),
            ).fetchSemanticsNodes().firstOrNull()?.boundsInRoot?.left ?: Float.MAX_VALUE
            assertTrue(
                "进入中途打断返回必须从当前位置平滑向右退场而非跳回 0（enterMid=$enterMidLeft, reverseMid=$reverseMidLeft）",
                reverseMidLeft >= enterMidLeft - 1f,
            )
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()

        assertNull("打断后应回到列表", harness.hostViewModel.state.value.selectedThread)
        assertEquals("回到列表后不得重拉列表请求", refreshCallsBefore, harness.threadListRepo.refreshCalls.get())
        assertEquals("进入动画中途返回后列表滚动位置必须完全不变", scrollBefore, readFirstListScroll(), 2f)
    }

    // ============================================================================================
    // 验收 6：减少动效（进入与非手势返回均无中间帧位移）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun reducedMotion_enterAndNonGestureBack_haveZeroIntermediateFrameTranslation() =
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness()
            var dispatcher: OnBackPressedDispatcher? = null
            setContent {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                harness.RenderRoot()
            }
            waitForIdle()

            val listRestLeft = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot.left

            // 先在稳态下测一次返回按钮静止左缘作为基准
            onNodeWithText("测试帖子标题 1001").performClick()
            waitForIdle()
            val backRestLeft = onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot.left
            runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            waitForIdle()

            // 1. 减少动效进入：首帧直接到位，无中间帧位移，下层不双挂
            mainClock.autoAdvance = false
            try {
                onNodeWithText("测试帖子标题 1001").performClick()
                mainClock.advanceTimeByFrame()
                val backFrame1Left = onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot.left
                assertEquals("减少动效进入首帧必须直接到位，无平移中间帧", backRestLeft, backFrame1Left, 0.5f)
                onNodeWithText("测试帖子标题 1002").assertDoesNotExist()

                // 2. 减少动效非手势返回：首帧直接切回列表，无中间帧位移
                runOnIdle { requireNotNull(dispatcher).onBackPressed() }
                mainClock.advanceTimeByFrame()
                val listFrame1Left = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot.left
                assertEquals("减少动效返回首帧必须直接到位，无视差位移", listRestLeft, listFrame1Left, 0.5f)
                assertTrue(
                    "减少动效返回首帧退场详情应已卸载",
                    onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("返回"))).fetchSemanticsNodes().isEmpty(),
                )
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
        }

    // ============================================================================================
    // 验收 7：三栏反例（右栏切帖保持原地交叉淡入淡出，不做水平位移）
    // ============================================================================================

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun threePaneCounterExample_switchingThreadsInRightPane_crossfadesInPlaceWithoutHorizontalSlide() {
        val harness = MultiPaneTestHarness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val body1001RestLeft = composeRule.onNode(
            hasText("帖子 1001 第 1 楼正文内容，用于验证多栏阅读与状态迁移。") and hasAnyAncestor(paneMatcher("正文")),
        ).fetchSemanticsNode().boundsInRoot.left

        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.onNodeWithText("测试帖子标题 1002").performClick()
            repeat(12) { frame ->
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(
                    hasText("帖子 1002 第 1 楼正文内容，用于验证多栏阅读与状态迁移。") and hasAnyAncestor(paneMatcher("正文")),
                ).fetchSemanticsNodes().firstOrNull()?.let { node ->
                    assertEquals(
                        "三栏右栏切帖第 $frame 帧必须原地交叉淡入淡出，不得水平位移",
                        body1001RestLeft,
                        node.boundsInRoot.left,
                        1.0f,
                    )
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("1002", harness.hostViewModel.state.value.selectedThread?.tid)
    }
}
