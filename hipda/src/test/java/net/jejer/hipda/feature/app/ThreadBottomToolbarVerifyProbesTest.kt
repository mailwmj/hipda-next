package net.jejer.hipda.feature.app

import android.app.Application
import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.Velocity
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
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.nio.charset.Charset
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.auth.ForumHttpClient
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.HttpClientModule
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.data.network.UserAgentProvider
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.threaddetail.DefaultThreadDetailRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.common.LocalPaneSnackbarController
import net.jejer.hipda.feature.common.PaneSnackbarTarget
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.feature.threaddetail.chrome.ThreadBottomToolbarBottomGap
import net.jejer.hipda.feature.threaddetail.chrome.ThreadBottomToolbarHeight
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.testing.assertFrameContinuity
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassBlurActive
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellBarState
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.rememberShellBarState
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * V-U33 独立探针验证（真实链路：`NextAppRoot` + `HiAdaptiveShell` + `MultiPaneReadingContainer` +
 * `ThreadDetailPane` + `ThreadDetailViewModel` + `DefaultThreadDetailRepository` + `MockWebServer`）：
 * 1. 单栏与三栏右栏：跟手下滑隐藏、上滑出现、50% 两侧吸附、惯性甩动收尾、减动效按方向切换、隐藏态无障碍与焦点屏蔽、TalkBack 常显；
 * 2. 卡死反例：隐藏态下依次执行快速回复打开/收起、旋转、单栏↔三栏切换、切帖再切回、进用户资料再返回，每次均可恢复且不永久隐藏；
 * 3. 末尾与短帖：滚至末页末楼可见且不遮挡、加载失败尾项出现时可见、单页短帖始终可见；
 * 4. 跳页条：展开后滚动不隐藏、聚焦输入框弹键盘随键盘上移且底层列表 0dp 偏移、收起后恢复随滚；
 * 5. 请求上限：单次滚到页尾手势仅发 1 批下一页请求，工具条隐显 0 额外请求；
 * 6. Snackbar：显示/半隐/全隐态下复制链接 Snackbar 避让底栏且不重叠/不悬空过高，快速回复展开态同步避让；
 * 7. 首页导航胶囊回归：与 base 一致的滚动与状态输入产生完全一致的偏移序列。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ThreadBottomToolbarVerifyProbesTest {

    private lateinit var activeHarness: RealChainProbeHarness

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(context)
        val am = context.getSystemService(AccessibilityManager::class.java)
        shadowOf(am).setTouchExplorationEnabled(false)
        activeHarness = RealChainProbeHarness(context)
    }

    @After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val am = context.getSystemService(AccessibilityManager::class.java)
        shadowOf(am).setTouchExplorationEnabled(false)
        activeHarness.close()
    }

    // region Probe 1: 单栏与三栏右栏跟手、吸附、甩动、减动效与 TalkBack

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1a_singlePane_scrollTracking_50PercentSnap_and_fling() = withAnimatorDurationScale(1f) {
        verifyScrollHideShowSnapAndFling(isThreePane = false)
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun probe1b_threePaneRightPane_scrollTracking_50PercentSnap_fling_and_middlePaneIsolation() = withAnimatorDurationScale(1f) {
        verifyScrollHideShowSnapAndFling(isThreePane = true)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1c_reducedMotionSnapsByDirection_and_talkBackKeepsToolbarAlwaysVisible() {
        // 1) 减少动态效果：按方向直接切换，不半程停驻
        withAnimatorDurationScale(0f) {
            val h = RealChainProbeHarness(ApplicationProvider.getApplicationContext())
            try {
                h.hostViewModel.openThread(ThreadNavArgs(tid = "1001", title = "减动效测试帖", fid = 2))
                var touchSlop = 0f
                setContent {
                    touchSlop = LocalViewConfiguration.current.touchSlop
                    h.RenderRoot()
                }
                h.awaitThreadLoaded(this, "1001")

                val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
                val baseTop = findDetailToolbarSurfaceNode().positionInRoot.y
                val shadowPx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx().toFloat() }

                // 向下拖一小段（仅 20px < 50%），减动效下应直接切为全隐
                val listNode = findDetailListNode(isThreePane = false)
                listNode.performTouchInput {
                    down(center)
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -20f))
                    advanceEventTime(200L)
                    up()
                }
                waitForIdle()
                val hiddenTop = findDetailToolbarSurfaceNode().positionInRoot.y
                assertTrue(
                    "减动效下向下拖动一步应直接全隐，实际 top=$hiddenTop, rootBottom=$rootBottom",
                    hiddenTop >= rootBottom + shadowPx - 2f,
                )

                // 向上拖一小段（20px），减动效下应直接切回全显
                listNode.performTouchInput {
                    down(center)
                    moveBy(Offset(0f, touchSlop))
                    moveBy(Offset(0f, 20f))
                    advanceEventTime(200L)
                    up()
                }
                waitForIdle()
                val restoredTop = findDetailToolbarSurfaceNode().positionInRoot.y
                assertEquals("减动效下向上拖动一步应直接全显", baseTop, restoredTop, 2f)
            } finally {
                h.close()
            }
        }

        // 2) TalkBack（isTouchExplorationEnabled = true）：下滑/甩动后工具条常显不隐藏
        withAnimatorDurationScale(1f) {
            val context = ApplicationProvider.getApplicationContext<Application>()
            val am = context.getSystemService(AccessibilityManager::class.java)
            shadowOf(am).setTouchExplorationEnabled(true)
            val h = RealChainProbeHarness(context)
            try {
                h.hostViewModel.openThread(ThreadNavArgs(tid = "1001", title = "TalkBack测试帖", fid = 2))
                mountRoot(h)
                h.awaitThreadLoaded(this, "1001")

                val baseTop = findDetailToolbarSurfaceNode().positionInRoot.y
                val listNode = findDetailListNode(isThreePane = false)
                listNode.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 40f, durationMillis = 120L) }
                waitForIdle()
                val afterScrollTop = findDetailToolbarSurfaceNode().positionInRoot.y
                assertEquals("TalkBack 开启时底部工具条应常显不隐藏", baseTop, afterScrollTop, 1.5f)
                onNodeWithText("回复").assertIsDisplayed()
            } finally {
                shadowOf(am).setTouchExplorationEnabled(false)
                h.close()
            }
        }
    }

    private fun ComposeUiTest.verifyScrollHideShowSnapAndFling(isThreePane: Boolean) {
        val harness = activeHarness
        harness.hostViewModel.openThread(ThreadNavArgs(tid = "1001", title = "长帖工具条随滚验证", fid = 2))
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        harness.awaitThreadLoaded(this, "1001")

        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val baseNode = findDetailToolbarSurfaceNode()
        val baseTop = baseNode.positionInRoot.y
        val baseHeight = baseNode.size.height.toFloat()
        val shadowPx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx().toFloat() }
        val hiddenTop = rootBottom + shadowPx
        val hideDistance = hiddenTop - baseTop
        assertTrue("可隐藏总距离应 > 48dp，实际 hideDistance=$hideDistance", hideDistance > 48f)

        if (isThreePane) {
            val listPaneBounds = onNode(
                SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "列表"),
            ).fetchSemanticsNode().boundsInRoot
            assertTrue(
                "三栏右栏工具条左缘 (${baseNode.positionInRoot.x}) 不得跨入中栏 (right=${listPaneBounds.right})",
                baseNode.positionInRoot.x >= listPaneBounds.right - 1f,
            )
            // 三栏下滚动中栏列表不得隐藏右栏工具条
            val middleList = onNode(
                SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                    hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "列表")),
            )
            middleList.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 60f, durationMillis = 150L) }
            waitForIdle()
            assertEquals("三栏中栏滚动不得隐藏右栏工具条", baseTop, findDetailToolbarSurfaceNode().positionInRoot.y, 1.5f)
        }

        val detailList = findDetailListNode(isThreePane)

        // 1) 逐帧跟手下滑隐藏 + 上滑出现（不改工具条布局高度）
        val stepPx = (hideDistance / 4f).coerceAtLeast(10f)
        mainClock.autoAdvance = false
        try {
            detailList.performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
            }
            mainClock.advanceTimeByFrame()
            assertEquals(baseTop, findDetailToolbarSurfaceNode().positionInRoot.y, 1.5f)

            for (i in 1..3) {
                detailList.performTouchInput { moveBy(Offset(0f, -stepPx)) }
                mainClock.advanceTimeByFrame()
                val cur = findDetailToolbarSurfaceNode()
                assertEquals("向下拖动第 $i 步应逐帧跟手", baseTop + i * stepPx, cur.positionInRoot.y, 2f)
                assertEquals("隐藏过程不得改变工具条布局高度", baseHeight, cur.size.height.toFloat(), 0.5f)
            }

            for (i in 2 downTo 0) {
                detailList.performTouchInput { moveBy(Offset(0f, stepPx)) }
                mainClock.advanceTimeByFrame()
                val cur = findDetailToolbarSurfaceNode()
                assertEquals("向上拖动回退第 $i 步应逐帧跟手", baseTop + i * stepPx, cur.positionInRoot.y, 2f)
            }

            detailList.performTouchInput {
                advanceEventTime(200L)
                up()
            }
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()
        assertEquals(baseTop, findDetailToolbarSurfaceNode().positionInRoot.y, 1.5f)

        // 2) 半程停止按 50% 吸附（<= 50% 吸附回全显）
        detailList.performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(hideDistance * 0.42f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
        }
        waitForIdle()
        val beforeShowSnapTop = findDetailToolbarSurfaceNode().positionInRoot.y
        assertTrue(
            "松手前应在 50% 以内，实际 delta=${beforeShowSnapTop - baseTop} / $hideDistance",
            beforeShowSnapTop - baseTop <= hideDistance * 0.5f,
        )

        val snapShowResult = assertFrameContinuity(
            nodeProvider = { findDetailToolbarSurfaceInteraction() },
            frameCount = 24,
            maxStepDp = 25.dp,
            minTotalTravelDp = 10.dp,
            onFrame = { frame ->
                if (frame == 0) detailList.performTouchInput { up() }
            },
        )
        assertEquals("<= 50% 松手应吸附回全显", baseTop, snapShowResult.positionsPx.last().y, 1.5f)
        waitForIdle()

        // 3) 半程停止按 50% 吸附（> 50% 吸附到全隐 + 隐藏态不可聚焦/无障碍屏蔽）
        detailList.performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(hideDistance * 0.65f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
        }
        waitForIdle()
        val beforeHideSnapTop = findDetailToolbarSurfaceNode().positionInRoot.y
        assertTrue(
            "松手前应超过 50%，实际 delta=${beforeHideSnapTop - baseTop} / $hideDistance",
            beforeHideSnapTop - baseTop > hideDistance * 0.52f,
        )

        val snapHideResult = assertFrameContinuity(
            nodeProvider = { findDetailToolbarSurfaceInteraction() },
            frameCount = 24,
            maxStepDp = 25.dp,
            minTotalTravelDp = 10.dp,
            onFrame = { frame ->
                if (frame == 0) detailList.performTouchInput { up() }
            },
        )
        assertEquals("> 50% 松手应吸附到全隐", hiddenTop, snapHideResult.positionsPx.last().y, 1.5f)
        waitForIdle()
        assertToolbarFullyHiddenAccessibility(isThreePane)

        // 先上滑恢复全显再测快速甩动
        detailList.performTouchInput { swipeDown(startY = top + 120f, endY = bottom * 0.7f, durationMillis = 120L) }
        waitForIdle()
        assertEquals("上滑甩动后工具条应回到全显", baseTop, findDetailToolbarSurfaceNode().positionInRoot.y, 1.5f)

        // 4) 快速甩动向下隐藏 + 向上恢复：惯性滚动结束后状态正确（停在页内，未触底强制显露）
        detailList.performTouchInput { swipeUp(startY = bottom * 0.7f, endY = top + height * 0.25f, durationMillis = 120L) }
        waitForIdle()
        val postFlingScrollInfo = detailList.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(
            "向下快速甩动验证应在第一页内结束滚动（未触底），实际 value=${postFlingScrollInfo.value()}, max=${postFlingScrollInfo.maxValue()}",
            postFlingScrollInfo.value() < postFlingScrollInfo.maxValue() - 1f,
        )
        assertEquals("向下快速甩动结束后应停在全隐", hiddenTop, findDetailToolbarSurfaceNode().positionInRoot.y, 2f)
        assertToolbarFullyHiddenAccessibility(isThreePane)

        detailList.performTouchInput { swipeDown(startY = top + 120f, endY = bottom * 0.75f, durationMillis = 80L) }
        waitForIdle()
        assertEquals("向上快速甩动结束后应停在全显", baseTop, findDetailToolbarSurfaceNode().positionInRoot.y, 2f)
        onNodeWithText("回复").assertIsDisplayed()
    }

    // endregion

    // region Probe 2: 隐藏状态下 5 类卡死反例恢复验证

    @Test
    @Config(qualifiers = "w960dp-h960dp-xhdpi")
    fun probe2_hiddenStateRecovery_quickReply_rotation_paneSwitch_threadSwitch_and_userProfile() = withAnimatorDurationScale(1f) {
        val harness = activeHarness
        val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
        var backDispatcher: OnBackPressedDispatcher? = null
        var touchSlop = 0f

        harness.hostViewModel.openThread(ThreadNavArgs(tid = "1001", title = "卡死反例验证帖", fid = 2))

        setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            touchSlop = LocalViewConfiguration.current.touchSlop
            Box(Modifier.size(windowSize.value).testTag("probe_window_root")) {
                MultiPaneResizableWindowHost(windowSize.value) {
                    harness.RenderRoot()
                }
            }
        }
        harness.awaitThreadLoaded(this, "1001")

        fun currentWindowBottomPx(): Float =
            onNodeWithTag("probe_window_root", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom

        fun scrollDownToHideToolbar(isThreePane: Boolean) {
            val listNode = findDetailListNode(isThreePane)
            val baseTop = findDetailToolbarSurfaceNode().positionInRoot.y
            val shadowPx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx().toFloat() }
            val hiddenTop = currentWindowBottomPx() + shadowPx
            val hideDistance = (hiddenTop - baseTop).coerceAtLeast(100f)
            listNode.performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -(hideDistance + 120f)))
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()
            val afterTop = findDetailToolbarSurfaceNode().positionInRoot.y
            assertTrue(
                "前提失败：工具条应处于隐藏态，实际 afterTop=$afterTop, windowBottom=${currentWindowBottomPx()}",
                afterTop >= currentWindowBottomPx() - 2f,
            )
            assertToolbarFullyHiddenAccessibility(isThreePane)
        }

        fun swipeUpListToRevealToolbar(isThreePane: Boolean, label: String) {
            val listNode = findDetailListNode(isThreePane)
            listNode.performTouchInput {
                down(center)
                moveBy(Offset(0f, touchSlop))
                moveBy(Offset(0f, 180f))
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()
            val toolbarTop = findDetailToolbarSurfaceNode().positionInRoot.y
            assertTrue(
                "$label 后上滑必须恢复可见，不得永久卡在隐藏态，实际 toolbarTop=$toolbarTop, windowBottom=${currentWindowBottomPx()}",
                toolbarTop < currentWindowBottomPx() - 20f,
            )
            onNodeWithText("回复").assertIsDisplayed()
        }

        val singlePaneBaseTop = findDetailToolbarSurfaceNode().positionInRoot.y

        // 反例 1：隐藏状态下打开再收起快速回复面板
        scrollDownToHideToolbar(isThreePane = false)
        longPressVisibleFloorCard(isThreePane = false, maxBottomPx = currentWindowBottomPx() - 120f)
        waitForIdle()
        onNodeWithText("回复").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
        runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        waitForIdle()
        assertEquals(0, onAllNodesWithContentDescription("收起回复面板").fetchSemanticsNodes().size)
        assertEquals(
            "打开再收起快速回复面板后工具条应恢复可见",
            singlePaneBaseTop,
            findDetailToolbarSurfaceNode().positionInRoot.y,
            2f,
        )
        onNodeWithText("回复").assertIsDisplayed()

        // 反例 2：隐藏状态下旋转（竖屏 411×891 -> 横屏 599×411 -> 竖屏 411×891）
        scrollDownToHideToolbar(isThreePane = false)
        windowSize.value = DpSize(599.dp, 411.dp)
        Snapshot.sendApplyNotifications()
        waitForIdle()
        swipeUpListToRevealToolbar(isThreePane = false, label = "隐藏态旋转至横屏")

        scrollDownToHideToolbar(isThreePane = false)
        windowSize.value = DpSize(411.dp, 891.dp)
        Snapshot.sendApplyNotifications()
        waitForIdle()
        swipeUpListToRevealToolbar(isThreePane = false, label = "横屏隐藏态旋回竖屏")

        // 反例 3：隐藏状态下 单栏 <-> 三栏 切换
        scrollDownToHideToolbar(isThreePane = false)
        windowSize.value = DpSize(933.dp, 696.dp)
        Snapshot.sendApplyNotifications()
        waitForIdle()
        swipeUpListToRevealToolbar(isThreePane = true, label = "单栏隐藏态切到三栏")

        scrollDownToHideToolbar(isThreePane = true)
        windowSize.value = DpSize(411.dp, 891.dp)
        Snapshot.sendApplyNotifications()
        waitForIdle()
        swipeUpListToRevealToolbar(isThreePane = false, label = "三栏隐藏态切回单栏")

        // 反例 4：隐藏状态下切到别的帖子再切回来（三栏点选切换 + 切回原帖）
        windowSize.value = DpSize(933.dp, 696.dp)
        Snapshot.sendApplyNotifications()
        waitForIdle()
        scrollDownToHideToolbar(isThreePane = true)
        onNodeWithText("测试帖子标题 1002").performClick()
        harness.awaitThreadLoaded(this, "1002")
        assertTrue(
            "切到帖子 1002 后工具条应立即可见",
            findDetailToolbarSurfaceNode().positionInRoot.y < currentWindowBottomPx() - 20f,
        )
        onNodeWithText("回复").assertIsDisplayed()

        // 在 1002 上隐藏后切回 1001
        scrollDownToHideToolbar(isThreePane = true)
        onNodeWithText("测试帖子标题 1001").performClick()
        harness.awaitThreadLoaded(this, "1001")
        assertTrue(
            "切回帖子 1001 后工具条应立即可见",
            findDetailToolbarSurfaceNode().positionInRoot.y < currentWindowBottomPx() - 20f,
        )
        onNodeWithText("回复").assertIsDisplayed()

        // 反例 5：隐藏状态下进入用户资料再返回（三栏右栏下钻 + 单栏下钻）
        scrollDownToHideToolbar(isThreePane = true)
        val threePaneAuthor = clickVisibleFloorAuthor(isThreePane = true, maxBottomPx = currentWindowBottomPx() - 120f)
        waitForIdle()
        onNodeWithText("资料页:$threePaneAuthor").assertIsDisplayed()
        runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        waitForIdle()
        assertTrue(
            "三栏从用户资料返回后工具条应可见",
            findDetailToolbarSurfaceNode().positionInRoot.y < currentWindowBottomPx() - 20f,
        )
        onNodeWithText("回复").assertIsDisplayed()

        // 单栏下进入用户资料再返回
        windowSize.value = DpSize(411.dp, 891.dp)
        Snapshot.sendApplyNotifications()
        waitForIdle()
        scrollDownToHideToolbar(isThreePane = false)
        val singlePaneAuthor = clickVisibleFloorAuthor(isThreePane = false, maxBottomPx = currentWindowBottomPx() - 120f)
        waitForIdle()
        onNodeWithText("资料页:$singlePaneAuthor").assertIsDisplayed()
        runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        waitForIdle()
        assertTrue(
            "单栏从用户资料返回后工具条应可见且可响应后续滚动",
            findDetailToolbarSurfaceNode().positionInRoot.y < currentWindowBottomPx() - 20f,
        )
        onNodeWithText("回复").assertIsDisplayed()
        scrollDownToHideToolbar(isThreePane = false)
        swipeUpListToRevealToolbar(isThreePane = false, label = "用户资料返回后再次滚动恢复")
    }

    // endregion

    // region Probe 3: 末尾可见不遮挡、加载失败尾项可见、单页短帖始终可见

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3a_endOfThread_keepsToolbarVisibleWithoutOccludingLastFloor() = withAnimatorDurationScale(1f) {
        val harness = activeHarness
        harness.hostViewModel.openThread(ThreadNavArgs(tid = "1004", title = "末尾可见验证帖", fid = 2))
        mountRoot(harness)
        val detailVm = harness.awaitThreadLoaded(this, "1004")

        val baseTop = findDetailToolbarSurfaceNode().boundsInRoot.top
        val listNode = findDetailListNode(isThreePane = false)

        // 连续向下滑动直到第 2 页加载完成且滑到最底部（第 24 楼与末尾提示完全可见）
        var safety = 0
        while ((detailVm.uiState.value.lastLoadedPage < 2 ||
                detailVm.uiState.value.floors.lastOrNull()?.floor?.floor != 24 ||
                onAllNodesWithText("已经到底了").fetchSemanticsNodes().isEmpty()) &&
            safety < 16
        ) {
            listNode.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 100f, durationMillis = 120L) }
            waitForIdle()
            harness.awaitNotAppending(this, "1004")
            safety++
        }
        repeat(3) {
            listNode.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 120f, durationMillis = 120L) }
            waitForIdle()
        }

        val endToolbarBounds = findDetailToolbarSurfaceNode().boundsInRoot
        assertEquals("滚到最后一楼时工具条必须强制可见", baseTop, endToolbarBounds.top, 2f)
        onNodeWithText("回复").assertIsDisplayed()

        val lastFloorTextNode = onNodeWithText("帖子 1004 第 24 楼", substring = true).assertIsDisplayed()
        val lastFloorCardNode = findFloorCardNodeContaining("帖子 1004 第 24 楼")
        assertTrue(
            "末楼底边 (${lastFloorCardNode.boundsInRoot.bottom}) 必须在工具条顶边 (${endToolbarBounds.top}) 之上，不得被遮挡",
            lastFloorCardNode.boundsInRoot.bottom <= endToolbarBounds.top + 1.5f,
        )
        assertTrue(lastFloorTextNode.fetchSemanticsNode().boundsInRoot.bottom <= endToolbarBounds.top + 1.5f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3b_failedTailFooter_revealsToolbar_and_shortThreadNeverHides() = withAnimatorDurationScale(1f) {
        val harness = activeHarness
        // 1) 加载失败尾项出现时可见
        harness.failPage2ForTid.add("1005")
        harness.hostViewModel.openThread(ThreadNavArgs(tid = "1005", title = "加载失败尾项验证帖", fid = 2))
        mountRoot(harness)
        val detailVm = harness.awaitThreadLoaded(this, "1005")

        val baseTop = findDetailToolbarSurfaceNode().boundsInRoot.top
        val listNode = findDetailListNode(isThreePane = false)
        val slopPx = android.view.ViewConfiguration.get(ApplicationProvider.getApplicationContext()).scaledTouchSlop.toFloat()

        // 向下滚动触发第 2 页加载（返回 500 产生 appendError）并滚到底部露出「加载失败，点击重试」
        var safety = 0
        while ((detailVm.uiState.value.appendError == null ||
                onAllNodesWithText("加载失败，点击重试").fetchSemanticsNodes().isEmpty()) &&
            safety < 14
        ) {
            listNode.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 100f, durationMillis = 120L) }
            waitForIdle()
            harness.awaitNotAppending(this, "1005")
            safety++
        }
        repeat(2) {
            listNode.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 120f, durationMillis = 120L) }
            waitForIdle()
        }

        val failedFooterNode = onNodeWithText("加载失败，点击重试").assertIsDisplayed().fetchSemanticsNode()
        val toolbarBounds = findDetailToolbarSurfaceNode().boundsInRoot
        assertEquals("加载失败尾项出现并滚到底时工具条必须可见", baseTop, toolbarBounds.top, 2f)
        assertTrue(
            "加载失败尾项底边 (${failedFooterNode.boundsInRoot.bottom}) 不得被工具条 (${toolbarBounds.top}) 遮挡",
            failedFooterNode.boundsInRoot.bottom <= toolbarBounds.top + 1.5f,
        )

        // 2) 单页短帖始终可见（不足一屏，反复向下拖拽/甩动均不隐藏）
        harness.hostViewModel.openThread(ThreadNavArgs(tid = "1003", title = "单页短帖验证", fid = 2))
        harness.awaitThreadLoaded(this, "1003")
        val shortBaseTop = findDetailToolbarSurfaceNode().boundsInRoot.top
        val shortList = findDetailListNode(isThreePane = false)
        repeat(3) {
            shortList.performTouchInput {
                down(center)
                moveBy(Offset(0f, -slopPx))
                moveBy(Offset(0f, -260f))
            }
            waitForIdle()
            assertEquals("单页短帖向下拖拽中工具条不得隐藏", shortBaseTop, findDetailToolbarSurfaceNode().boundsInRoot.top, 1.5f)
            shortList.performTouchInput { up() }
            waitForIdle()
            shortList.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 80f, durationMillis = 90L) }
            waitForIdle()
            assertEquals("单页短帖甩动后工具条仍须始终可见", shortBaseTop, findDetailToolbarSurfaceNode().boundsInRoot.top, 1.5f)
        }
        onNodeWithText("回复").assertIsDisplayed()
    }

    // endregion

    // region Probe 4: 跳页条展开不隐藏、键盘上移（底层不滚）、收起后恢复随滚

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4_jumpBar_blocksScrollHide_movesAboveImeWithoutScrollingList_andRestoresAutoHideOnCollapse() =
        withAnimatorDurationScale(1f) {
            val harness = activeHarness
            var hostView: View? = null
            var touchSlop = 0f
            harness.hostViewModel.openThread(ThreadNavArgs(tid = "1001", title = "跳页条验证帖", fid = 2))
            setContent {
                hostView = LocalView.current
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            harness.awaitThreadLoaded(this, "1001")

            val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
            val baseCollapsedTop = findDetailToolbarSurfaceNode().positionInRoot.y
            val listNode = findDetailListNode(isThreePane = false)

            // 先向下滚一段再回拉，确保列表处于中间可滚位置且工具条全显
            listNode.performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -360f))
                advanceEventTime(200L)
                up()
            }
            waitForIdle()
            listNode.performTouchInput {
                down(center)
                moveBy(Offset(0f, touchSlop))
                moveBy(Offset(0f, 160f))
                advanceEventTime(200L)
                up()
            }
            waitForIdle()
            assertEquals("前提：工具条应处于全显", baseCollapsedTop, findDetailToolbarSurfaceNode().positionInRoot.y, 2f)

            // 1) 展开跳页条 -> 向下滚动不隐藏（通过 LazyColumn 语义滚动绕过全屏点击遮罩，真实驱动 nestedScroll）
            onNodeWithContentDescription("点按展开楼层跳转", substring = true).performClick()
            waitForIdle()
            onNodeWithText("顶楼").assertIsDisplayed()
            val expandedNoImeTop = findDetailToolbarSurfaceNode().positionInRoot.y
            val beforeJumpScroll = listNode.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

            listNode.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 300f) }
            waitForIdle()
            val afterJumpScroll = listNode.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
            assertTrue(
                "跳页条展开期间列表应已向下滚动，实际 before=$beforeJumpScroll, after=$afterJumpScroll",
                afterJumpScroll > beforeJumpScroll + 1f,
            )
            onNodeWithText("顶楼").assertIsDisplayed()
            assertEquals(
                "跳页条展开后向下滚动不得隐藏工具条",
                expandedNoImeTop,
                findDetailToolbarSurfaceNode().positionInRoot.y,
                2f,
            )

            // 记录键盘弹出前某可见楼层的屏幕纵坐标（验证底层列表 0dp 偏移）
            val anchorFloorNode = onAllNodes(
                SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick),
            ).fetchSemanticsNodes().first { it.boundsInRoot.top > 120f && it.boundsInRoot.bottom < expandedNoImeTop }
            val anchorFloorText = collectNodeText(anchorFloorNode).first { it.contains("帖子 1001") }
            val beforeImeFloorTop = anchorFloorNode.boundsInRoot.top

            // 2) 聚焦跳页数字输入框并注入 280dp IME：工具条随键盘上移，绝不隐藏，底层列表不动
            onNodeWithContentDescription("页码").performClick()
            waitForIdle()
            val imeHeightPx = with(density) { 280.dp.roundToPx() }
            val view = requireNotNull(hostView)
            runOnUiThread {
                ViewCompat.dispatchApplyWindowInsets(
                    view,
                    WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imeHeightPx))
                        .setVisible(WindowInsetsCompat.Type.ime(), true)
                        .build(),
                )
            }
            waitForIdle()

            val expandedWithImeNode = findDetailToolbarSurfaceNode()
            val expandedWithImeBottom = expandedWithImeNode.positionInRoot.y + expandedWithImeNode.size.height
            val expectedGapPx = with(density) { ThreadBottomToolbarBottomGap.toPx() }
            assertEquals(
                "键盘弹出时工具条底边应紧贴 IME 上方 8dp（不隐藏）",
                rootBottom - imeHeightPx - expectedGapPx,
                expandedWithImeBottom,
                2f,
            )
            onNodeWithText("顶楼").assertIsDisplayed()

            // 验证底层楼层列表位置 0dp 漂移
            val afterImeFloorTop = findFloorCardNodeContaining(anchorFloorText).boundsInRoot.top
            assertEquals("跳页条聚焦弹键盘绝不得滚动底层帖子列表", beforeImeFloorTop, afterImeFloorTop, 1.5f)

            // 移除 IME 并关闭跳页条 -> 恢复随滚隐显
            runOnUiThread {
                ViewCompat.dispatchApplyWindowInsets(
                    view,
                    WindowInsetsCompat.Builder()
                        .setInsets(WindowInsetsCompat.Type.ime(), Insets.NONE)
                        .setVisible(WindowInsetsCompat.Type.ime(), false)
                        .build(),
                )
            }
            waitForIdle()
            onNodeWithContentDescription("关闭").performClick()
            waitForIdle()

            val shadowPx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx().toFloat() }
            val hideDistance = (rootBottom + shadowPx - baseCollapsedTop).coerceAtLeast(100f)
            listNode.performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -(hideDistance + 80f)))
                advanceEventTime(200L)
                up()
            }
            waitForIdle()
            assertTrue(
                "收起跳页条后向下滚动必须恢复隐藏，实际 top=${findDetailToolbarSurfaceNode().positionInRoot.y}",
                findDetailToolbarSurfaceNode().positionInRoot.y >= rootBottom + shadowPx - 2f,
            )
            listNode.performTouchInput { swipeDown(startY = top + 120f, endY = bottom * 0.7f, durationMillis = 100L) }
            waitForIdle()
            assertEquals("收起后上滑应恢复全显", baseCollapsedTop, findDetailToolbarSurfaceNode().positionInRoot.y, 2f)
        }

    // endregion

    // region Probe 5: 滚到页尾仅发 1 批下一页请求；工具条隐显 0 额外请求

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5_scrollToPageTailSendsSingleNextPageRequest_and_toolbarHideShowSendsZeroExtraRequests() =
        withAnimatorDurationScale(1f) {
            val harness = activeHarness
            var touchSlop = 0f
            harness.hostViewModel.openThread(ThreadNavArgs(tid = "1006", title = "请求上限验证帖", fid = 2))
            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            val detailVm = harness.awaitThreadLoaded(this, "1006")

            assertEquals("初始加载应只请求第 1 页 1 次", 1, harness.requestCountFor("1006", 1))
            assertEquals("初始不得预请求第 2 页", 0, harness.requestCountFor("1006", 2))

            val listNode = findDetailListNode(isThreePane = false)
            // 1) 单次向下拖至第 1 页尾部手势：仅发 1 批第 2 页请求
            listNode.performTouchInput {
                down(Offset(center.x, bottom * 0.85f))
                moveBy(Offset(0f, -touchSlop))
                repeat(4) { moveBy(Offset(0f, -360f)) }
                advanceEventTime(200L)
                up()
            }
            harness.awaitWallCondition(this, 5_000L, {
                "req2=${harness.requestCountFor("1006", 2)}, appending=${detailVm.uiState.value.isAppending}, targets=${harness.recordedTargets}"
            }) {
                harness.requestCountFor("1006", 2) >= 1 && !detailVm.uiState.value.isAppending
            }
            waitForIdle()
            assertEquals("一次向下滚到页尾手势仅可发出 1 次第 2 页请求", 1, harness.requestCountFor("1006", 2))
            assertEquals("未继续滚至第 2 页尾前不得提前请求第 3 页", 0, harness.requestCountFor("1006", 3))

            // 2) 工具条反复隐藏、显现不得触发任何额外网络请求
            val totalBeforeToggle = harness.totalThreadRequests("1006")
            val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
            val baseTop = findDetailToolbarSurfaceNode().boundsInRoot.top
            val hideDistance = (rootBottom - baseTop + 40f).coerceAtLeast(100f)

            repeat(3) {
                listNode.performTouchInput {
                    down(center)
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -hideDistance))
                    advanceEventTime(200L)
                    up()
                }
                waitForIdle()
                listNode.performTouchInput {
                    down(center)
                    moveBy(Offset(0f, touchSlop))
                    moveBy(Offset(0f, hideDistance))
                    advanceEventTime(200L)
                    up()
                }
                waitForIdle()
            }
            assertEquals(
                "工具条隐显切换不得触发额外加载请求",
                totalBeforeToggle,
                harness.totalThreadRequests("1006"),
            )
        }

    // endregion

    // region Probe 6: 复制链接 Snackbar 在显/半隐/全隐/快速回复下的避让对齐

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe6a_singlePane_copyLinkSnackbar_tracksVisibleHalfHiddenAndHiddenStates_withoutOverlapOrHighGap() =
        withAnimatorDurationScale(1f) {
            verifyCopyLinkSnackbarClearance(isThreePane = false)
        }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun probe6b_threePane_copyLinkSnackbar_tracksVisibleHalfHiddenAndHiddenStates_withoutOverlapOrHighGap() =
        withAnimatorDurationScale(1f) {
            verifyCopyLinkSnackbarClearance(isThreePane = true)
        }

    private fun ComposeUiTest.verifyCopyLinkSnackbarClearance(isThreePane: Boolean) {
        val harness = activeHarness
        var hostView: View? = null
        var touchSlop = 0f
        harness.hostViewModel.openThread(ThreadNavArgs(tid = "1001", title = "Snackbar避让验证帖", fid = 2))
        setContent {
            hostView = LocalView.current
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        harness.awaitThreadLoaded(this, "1001")

        // 先经用户资料槽位捕获 NextAppRoot 内部的 MultiPaneSnackbarController，再立刻回到帖子详情
        runOnIdle { harness.hostViewModel.pushUserProfile("1001", "楼主1") }
        waitForIdle()
        val controller = requireNotNull(harness.activeSnackbarController)
        runOnIdle { harness.hostViewModel.popDetailDrilldown() }
        waitForIdle()

        // 注入 24dp 底部导航栏安全区，验证在真实安全区下也精确对齐
        val navBarDp = 24.dp
        val navBarPx = with(density) { navBarDp.roundToPx() }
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
        val safeAreaTopDp = rootBottomDp - navBarDp.value
        val shadowPx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx().toFloat() }
        val visibleToolbarTopPx = findDetailToolbarSurfaceNode().positionInRoot.y
        val visibleToolbarTopDp = with(density) { visibleToolbarTopPx.toDp().value }
        val hideDistancePx = onRoot().fetchSemanticsNode().boundsInRoot.bottom + shadowPx - visibleToolbarTopPx

        // 1) 工具条显示态：点击「更多」→「复制链接」
        val moreButton = if (isThreePane) {
            onNode(
                hasContentDescription("更多") and hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文")),
            )
        } else {
            onNodeWithContentDescription("更多")
        }
        moreButton.performClick()
        waitForIdle()
        onNodeWithText("复制链接").performClick()
        waitForIdle()

        val snackVisible = findSnackbarContainerBounds("链接已复制")
        val snackVisibleBottomDp = with(density) { snackVisible.bottom.toDp().value }
        val visibleGapDp = visibleToolbarTopDp - snackVisibleBottomDp
        assertTrue(
            "显示态复制链接 Snackbar 应位于工具条上方 8dp±1.5，实际 gap=$visibleGapDp (toolbarTop=$visibleToolbarTopDp, snackBottom=$snackVisibleBottomDp)",
            visibleGapDp in 6.5f..9.5f,
        )

        // 2) 半隐态：向下拖拽一半距离（保持按住），Snackbar 随工具条跟手下降且不重叠/不悬空
        val listNode = findDetailListNode(isThreePane)
        listNode.performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(hideDistancePx * 0.45f)))
        }
        waitForIdle()
        val halfToolbarTopDp = with(density) { findDetailToolbarSurfaceNode().positionInRoot.y.toDp().value }
        val snackHalfBottomDp = with(density) {
            findSnackbarContainerBounds("链接已复制").bottom.toDp().value
        }
        val halfGapDp = halfToolbarTopDp - snackHalfBottomDp
        assertTrue(
            "半隐态 Snackbar 应随工具条下移而非滞留高位，visibleBottom=$snackVisibleBottomDp, halfBottom=$snackHalfBottomDp",
            snackHalfBottomDp > snackVisibleBottomDp + 10f,
        )
        assertTrue(
            "半隐态 Snackbar 应保持在工具条上方 8dp±2，不重叠不悬空，实际 gap=$halfGapDp",
            halfGapDp in 6.0f..10.0f,
        )

        // 3) 全隐态：继续下拖越过 50% 并松手，工具条隐藏后 Snackbar 落到底部安全区上方 8dp±1.5
        listNode.performTouchInput {
            moveBy(Offset(0f, -(hideDistancePx * 0.45f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertToolbarFullyHiddenAccessibility(isThreePane)
        val hiddenToolbarTopDp = with(density) { findDetailToolbarSurfaceNode().positionInRoot.y.toDp().value }
        val snackHiddenBottomDp = with(density) {
            findSnackbarContainerBounds("链接已复制").bottom.toDp().value
        }
        val hiddenGapAboveSafeAreaDp = safeAreaTopDp - snackHiddenBottomDp
        assertTrue(
            "全隐态 Snackbar 必须落到安全区上方 8dp±1.5（不悬空过高），实际 gap=$hiddenGapAboveSafeAreaDp",
            hiddenGapAboveSafeAreaDp in 6.5f..9.5f,
        )
        assertTrue(
            "全隐态 Snackbar 不得与工具条重叠，snackBottom=$snackHiddenBottomDp, toolbarTop=$hiddenToolbarTopDp",
            snackHiddenBottomDp <= hiddenToolbarTopDp + 1f,
        )

        // 4) 全隐状态下新弹出的 DetailPane Snackbar（长按楼层复制 + 直接触发 DetailPane Snackbar）直接落在安全区上方 8dp
        runOnIdle {
            controller.hostState.currentSnackbarData?.dismiss()
            Unit
        }
        waitForIdle()
        longPressVisibleFloorCard(
            isThreePane = isThreePane,
            maxBottomPx = onRoot().fetchSemanticsNode().boundsInRoot.bottom - navBarPx - 40f,
        )
        waitForIdle()
        onNodeWithText("复制").performClick()
        waitForIdle()
        val freshHiddenBottomDp = with(density) {
            findSnackbarContainerBounds("内容已复制").bottom.toDp().value
        }
        val freshHiddenGapDp = safeAreaTopDp - freshHiddenBottomDp
        assertTrue(
            "全隐态新弹出 Snackbar 应直接落在安全区上方 8dp±1.5，实际 gap=$freshHiddenGapDp",
            freshHiddenGapDp in 6.5f..9.5f,
        )

        // 5) 快速回复面板在隐藏态打开后弹出 Snackbar（回归 a7a1439）：避让 56dp 底栏高度不遮挡底栏按钮
        longPressVisibleFloorCard(
            isThreePane = isThreePane,
            maxBottomPx = onRoot().fetchSemanticsNode().boundsInRoot.bottom - navBarPx - 40f,
        )
        waitForIdle()
        onNodeWithText("回复").performClick()
        waitForIdle()
        onNodeWithContentDescription("收起回复面板").assertIsDisplayed()

        runOnIdle {
            controller.hostState.currentSnackbarData?.dismiss()
            harness.uiScope?.launch { controller.show("快速回复避让验证", PaneSnackbarTarget.DetailPane) }
            Unit
        }
        waitForIdle()
        val qrSnackBottomDp = with(density) {
            findSnackbarContainerBounds("快速回复避让验证").bottom.toDp().value
        }
        val qrExpectedClearanceDp = ThreadBottomToolbarHeight.value + ThreadBottomToolbarBottomGap.value + 8f
        val qrActualAboveSafeAreaDp = safeAreaTopDp - qrSnackBottomDp
        assertTrue(
            "快速回复展开时 Snackbar 应在安全区上方 ${qrExpectedClearanceDp}dp±2（不遮挡发送/表情栏），实际=$qrActualAboveSafeAreaDp",
            abs(qrActualAboveSafeAreaDp - qrExpectedClearanceDp) <= 2f,
        )
    }

    // endregion

    // region Probe 7: 首页导航胶囊随滚行为与 base 一致

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe7a_shellBarState_offsetSequenceMatchesBaseAlgorithm() = withAnimatorDurationScale(1f) {
        var barState: ShellBarState? = null
        var scope: CoroutineScope? = null
        setContent {
            scope = rememberCoroutineScope()
            val state = rememberShellBarState()
            barState = state
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(selected = ShellDestination.Forum, onSelect = {}, barState = state) { _, contentPadding ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().testTag("home_probe_list"),
                        contentPadding = contentPadding,
                    ) {
                        items(50) { idx ->
                            Text("首页条目 $idx", modifier = Modifier.fillMaxWidth().height(56.dp))
                        }
                    }
                }
            }
        }
        waitForIdle()

        val state = requireNotNull(barState)
        val maxOffset = state.maxHiddenOffsetPx
        assertTrue("maxHiddenOffsetPx 应 > 0", maxOffset > 0f)
        val conn = state.nestedScrollConnection
        val coroutineScope = requireNotNull(scope)

        val actualSeq = mutableListOf<Float>()
        val expectedSeq = mutableListOf<Float>()

        fun record(actual: Float, expected: Float) {
            actualSeq += actual
            expectedSeq += expected.coerceIn(0f, maxOffset)
        }

        // 1) 初始 0
        record(state.hiddenOffsetPx, 0f)
        // 2) 下滑 30px
        conn.onPostScroll(Offset(0f, -30f), Offset.Zero, NestedScrollSource.UserInput)
        record(state.hiddenOffsetPx, 30f)
        // 3) 触顶上滑回退 10px（含 available.y > 0 触顶拉回规则）
        conn.onPostScroll(Offset.Zero, Offset(0f, 10f), NestedScrollSource.UserInput)
        record(state.hiddenOffsetPx, 20f)
        // 4) 下滑至恰好 50%
        val half = maxOffset * 0.5f
        conn.onPostScroll(Offset(0f, -(half - 20f)), Offset.Zero, NestedScrollSource.UserInput)
        record(state.hiddenOffsetPx, half)
        // 5) 恰好 50% 松手吸附 -> 回 0
        coroutineScope.launch { conn.onPostFling(Velocity.Zero, Velocity.Zero) }
        waitForIdle()
        record(state.hiddenOffsetPx, 0f)
        // 6) 下滑超 50%（65%）-> 松手吸附到 maxOffset
        conn.onPostScroll(Offset(0f, -(maxOffset * 0.65f)), Offset.Zero, NestedScrollSource.UserInput)
        record(state.hiddenOffsetPx, maxOffset * 0.65f)
        coroutineScope.launch { conn.onPostFling(Velocity.Zero, Velocity.Zero) }
        waitForIdle()
        record(state.hiddenOffsetPx, maxOffset)
        // 7) 隐藏态上滑 40px 后松手（此时余量 > 50% 仍吸附回 maxOffset）
        conn.onPostScroll(Offset(0f, 40f), Offset.Zero, NestedScrollSource.UserInput)
        record(state.hiddenOffsetPx, maxOffset - 40f)
        coroutineScope.launch { conn.onPostFling(Velocity.Zero, Velocity.Zero) }
        waitForIdle()
        record(state.hiddenOffsetPx, maxOffset)
        // 8) 再上滑至 <= 50% 后松手 -> 回 0
        conn.onPostScroll(Offset(0f, maxOffset * 0.6f), Offset.Zero, NestedScrollSource.UserInput)
        record(state.hiddenOffsetPx, maxOffset * 0.4f)
        coroutineScope.launch { conn.onPostFling(Velocity.Zero, Velocity.Zero) }
        waitForIdle()
        record(state.hiddenOffsetPx, 0f)

        assertEquals(expectedSeq.size, actualSeq.size)
        for (i in actualSeq.indices) {
            assertEquals("第 $i 步偏移必须与 base (d149ae2) 序列完全一致", expectedSeq[i], actualSeq[i], 0.05f)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe7b_realNextAppRoot_homeNavigationPill_scrollTrackingAndRestore() = withAnimatorDurationScale(1f) {
        val h = activeHarness
        var touchSlop = 0f
        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            h.RenderRoot()
        }
        waitForIdle()

        val pillBaseTop = onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot.top
        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val shadowPx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx().toFloat() }
        val expectedHiddenTop = rootBottom + shadowPx
        val forumList = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))

        val step = 20f
        val observedPillTops = mutableListOf<Float>()
        mainClock.autoAdvance = false
        try {
            forumList.performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
            }
            mainClock.advanceTimeByFrame()
            observedPillTops += onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot.top

            repeat(3) {
                forumList.performTouchInput { moveBy(Offset(0f, -step)) }
                mainClock.advanceTimeByFrame()
                observedPillTops += onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot.top
            }
            forumList.performTouchInput {
                advanceEventTime(200L)
                up()
            }
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()

        for (k in 0..3) {
            assertEquals("真实 NextAppRoot 首页导航胶囊第 $k 步应逐帧跟手", pillBaseTop + k * step, observedPillTops[k], 1.5f)
        }
        // < 50% 松手回到原位
        assertEquals(pillBaseTop, onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot.top, 1.5f)

        // 快速下滑甩动后隐藏，切换目的地回到可见
        forumList.performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 80f, durationMillis = 100L) }
        waitForIdle()
        assertEquals(expectedHiddenTop, onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot.top, 2f)
        onNodeWithTag(HiShellTestTags.BottomPill).assertIsNotDisplayed()

        runOnIdle { h.hostViewModel.selectDestination(ShellDestination.Search) }
        waitForIdle()
        assertEquals(pillBaseTop, onNodeWithTag(HiShellTestTags.BottomPill).fetchSemanticsNode().boundsInRoot.top, 2f)
        onNodeWithTag(HiShellTestTags.BottomPill).assertIsDisplayed()
    }

    // endregion

    // region Helpers

    private fun ComposeUiTest.mountRoot(harness: RealChainProbeHarness) {
        setContent {
            harness.RenderRoot()
        }
        waitForIdle()
    }

    private fun ComposeUiTest.findDetailListNode(isThreePane: Boolean) = if (isThreePane) {
        onNode(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
                hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文")),
        )
    } else {
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    }

    private fun ComposeUiTest.findSnackbarContainerBounds(message: String) = onNode(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion) and hasAnyDescendant(hasText(message)),
    ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

    private fun detailToolbarSurfaceMatcher(): SemanticsMatcher =
        SemanticsMatcher.keyIsDefined(HiGlassBlurActive) and hasAnyAncestor(SemanticsMatcher.expectValue(HiGlassMarker, true))

    private fun ComposeUiTest.findDetailToolbarSurfaceInteraction() =
        onNode(detailToolbarSurfaceMatcher(), useUnmergedTree = true)

    private fun ComposeUiTest.findDetailToolbarSurfaceNode(): SemanticsNode =
        findDetailToolbarSurfaceInteraction().fetchSemanticsNode()

    private fun ComposeUiTest.assertToolbarFullyHiddenAccessibility(isThreePane: Boolean) {
        // 工具条完全隐藏后，内部「回复」「更多」「收藏」语义与焦点交互不可达；三栏下需限定到「正文」窗格，避免命中中栏顶栏的「更多」
        fun detailActionCount(desc: String): Int {
            val matcher = if (isThreePane) {
                hasContentDescription(desc) and hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文"))
            } else {
                hasContentDescription(desc)
            }
            return onAllNodes(matcher).fetchSemanticsNodes().size
        }
        assertEquals(0, detailActionCount("更多"))
        assertEquals(0, detailActionCount("收藏"))
        assertEquals(0, detailActionCount("取消收藏"))
    }

    private fun ComposeUiTest.longPressVisibleFloorCard(isThreePane: Boolean, maxBottomPx: Float) {
        val matcher = if (isThreePane) {
            SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and
                hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文"))
        } else {
            SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)
        }
        val nodes = onAllNodes(matcher).fetchSemanticsNodes()
        val target = nodes.firstOrNull { n ->
            n.boundsInRoot.top >= 150f && n.boundsInRoot.bottom <= maxBottomPx
        } ?: nodes.first { it.boundsInRoot.height > 40f }
        val localCenter = Offset(target.size.width / 2f, target.size.height / 2f)
        onAllNodes(matcher)[nodes.indexOf(target)].performTouchInput { longClick(localCenter) }
    }

    private fun ComposeUiTest.clickVisibleFloorAuthor(isThreePane: Boolean, maxBottomPx: Float): String {
        val baseMatcher = SemanticsMatcher("FloorAuthorDesc") { node ->
            val desc = if (node.config.contains(SemanticsProperties.ContentDescription)) {
                node.config[SemanticsProperties.ContentDescription].firstOrNull()
            } else null
            desc != null && desc.startsWith("楼主")
        }
        val matcher = if (isThreePane) {
            baseMatcher and hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "正文"))
        } else {
            baseMatcher
        }
        val nodes = onAllNodes(matcher).fetchSemanticsNodes()
        val target = nodes.firstOrNull { n ->
            n.boundsInRoot.top >= 150f && n.boundsInRoot.bottom <= maxBottomPx
        } ?: nodes.first()
        val desc = target.config[SemanticsProperties.ContentDescription].first()
        val username = desc.substringBefore("，")
        onAllNodes(matcher)[nodes.indexOf(target)].performClick()
        return username
    }

    private fun ComposeUiTest.findFloorCardNodeContaining(textSnippet: String): SemanticsNode {
        val textNode = onNodeWithText(textSnippet, substring = true).fetchSemanticsNode()
        var cur: SemanticsNode? = textNode
        while (cur != null) {
            if (cur.config.contains(SemanticsActions.OnLongClick)) return cur
            cur = cur.parent
        }
        error("未找到包含 '$textSnippet' 的楼层卡片 SemanticsNode")
    }

    private fun collectNodeText(node: SemanticsNode): List<String> {
        val result = mutableListOf<String>()
        node.config.let { cfg ->
            if (cfg.contains(SemanticsProperties.Text)) {
                cfg[SemanticsProperties.Text].forEach { result += it.text }
            }
        }
        node.children.forEach { child -> result += collectNodeText(child) }
        return result
    }

    // endregion
}

private class RealChainProbeHarness(context: Context) {
    val failPage2ForTid: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val requestCounts = ConcurrentHashMap<String, AtomicInteger>()
    private val totalRequestsByTid = ConcurrentHashMap<String, AtomicInteger>()
    val recordedTargets = CopyOnWriteArrayList<String>()

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val database = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
        .allowMainThreadQueries()
        .build()
    private val clientsToClose = mutableListOf<OkHttpClient>()

    val settingsRepo: RecordingSettingsRepository
    val authRepo = OfflineAuthRepository()
    val smsUnread = MutableStateFlow(0)
    val notifyUnread = MutableStateFlow(0)
    val postRepo = FakePostRepository()
    val favoriteRepo: FavoriteRepository = StubFavoriteRepository()
    val threadListRepo = OfflineThreadListRepository()
    val searchRepo = OfflineSearchRepository()
    val gateway: SiteAccessGateway
    val threadDetailRepo: DefaultThreadDetailRepository
    val hostViewModel: NextAppHostViewModel
    val forumViewModel: ForumViewModel

    val createdDetailVms = ConcurrentHashMap<String, ThreadDetailViewModel>()
    var activeSnackbarController: MultiPaneSnackbarController? = null
    var uiScope: CoroutineScope? = null

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target
                recordedTargets += target
                if (request.url.encodedPath != "/forum/viewthread.php") {
                    return MockResponse.Builder().code(404).body("Not Found").build()
                }
                val tid = request.url.queryParameter("tid").orEmpty()
                val page = request.url.queryParameter("page")?.toIntOrNull() ?: 1
                requestCounts.computeIfAbsent("$tid:$page") { AtomicInteger(0) }.incrementAndGet()
                totalRequestsByTid.computeIfAbsent(tid) { AtomicInteger(0) }.incrementAndGet()

                if (page == 2 && tid in failPage2ForTid) {
                    return MockResponse.Builder().code(500).body("Internal Server Error").build()
                }
                val html = buildThreadHtml(tid = tid, page = page)
                return MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "text/html; charset=gbk")
                    .body(Buffer().write(html.toByteArray(GBK)))
                    .build()
            }
        }
        server.start()

        val serverBase = server.url("").toString().trimEnd('/')
        settingsRepo = RecordingSettingsRepository(
            AppSettings(
                forumServer = serverBase,
                forumSwitchStyle = ForumSwitchStyle.TABS,
            ),
        )
        val client = HttpClientModule.provideOkHttpClient(
            siteCookieStore = InMemorySiteCookieStore(),
            userAgentProvider = UserAgentProvider { TEST_UA },
            transportInterceptor = TransportInterceptor(
                delegateFactory = { null },
                isMainThread = { false },
            ),
        ).also(clientsToClose::add)
        gateway = SiteAccessGateway(
            client = client,
            detector = ChallengeDetector(),
            solver = ChallengeSolver { SolveResult.Cancelled },
            clock = { 1_700_000_000_000L },
            gatewayScope = scope,
        )
        val forumHttpClient = ForumHttpClient(
            siteAccessGateway = gateway,
            settingsRepository = settingsRepo,
            authRepository = authRepo,
        )
        threadDetailRepo = DefaultThreadDetailRepository(
            forumHttpClient = forumHttpClient,
            authRepository = authRepo,
            settingsRepository = settingsRepo,
            blacklistRepository = StubBlacklistRepository(),
            browseHistoryDao = database.browseHistoryDao(),
            readingPositionDao = database.readingPositionDao(),
            notifyRepository = FakeNotifyRepository(),
        )
        hostViewModel = NextAppHostViewModel(settingsRepo)
        forumViewModel = ForumViewModel(
            threadListRepo,
            searchRepo,
            settingsRepo,
            authRepo,
            gateway,
            todayProvider = { LocalDate.of(2026, 12, 2) },
        )
    }

    fun requestCountFor(tid: String, page: Int): Int = requestCounts["$tid:$page"]?.get() ?: 0
    fun totalThreadRequests(tid: String): Int = totalRequestsByTid[tid]?.get() ?: 0

    private val vmFactory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
            modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
            modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
            modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                ThreadDetailViewModel(
                    threadDetailRepo,
                    gateway,
                    authRepo,
                    favoriteRepo,
                    settingsRepo,
                    postRepo,
                ).also { vm -> createdDetailVms["latest"] = vm } as T
            modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                QuickReplyViewModel(postRepo, authRepo) as T
            else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
        }
    }

    private val parentOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
        override val viewModelStore: ViewModelStore = ViewModelStore()
        override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
    }

    private val profileStubRenderer = object : SettingsProfilePaneRenderer {
        @Composable
        override fun SettingsGroupsContent(
            selectedGroup: SettingsGroup,
            isSidebar: Boolean,
            showBack: Boolean,
            onBack: (() -> Unit)?,
            onSelectGroup: (SettingsGroup) -> Unit,
            contentPadding: PaddingValues,
            listState: androidx.compose.foundation.lazy.LazyListState,
        ) = Unit

        @Composable
        override fun SettingsDetailContent(
            group: SettingsGroup,
            showBack: Boolean,
            onBack: (() -> Unit)?,
            onOpenThread: (ThreadNavArgs) -> Unit,
            onOpenLogin: () -> Unit,
            contentPadding: PaddingValues,
        ) = Unit

        @Composable
        override fun UserProfileContent(
            uid: String,
            username: String,
            openThreadsTab: Boolean,
            navId: Long,
            showBack: Boolean,
            onBack: () -> Unit,
            onOpenThread: (ThreadNavArgs) -> Unit,
            onOpenSmsConversation: (SmsConversationArgs) -> Unit,
            onOpenLogin: () -> Unit,
            contentPadding: PaddingValues,
        ) {
            val sb = LocalPaneSnackbarController.current
            SideEffect { if (sb is MultiPaneSnackbarController) activeSnackbarController = sb }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Button(onClick = onBack) { Text("资料页:$username") }
            }
        }
    }

    @Composable
    fun RenderRoot() {
        val scopeHere = rememberCoroutineScope()
        SideEffect { uiScope = scopeHere }
        ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
            CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                NextAppRoot(
                    settingsFlow = settingsRepo.settings,
                    currentAccountFlow = authRepo.currentAccount,
                    smsUnreadCountFlow = smsUnread.asStateFlow(),
                    notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                    imageLoader = OfflineTestImageLoader,
                    settingsProfilePaneRenderer = profileStubRenderer,
                    hostViewModel = hostViewModel,
                    forumViewModel = forumViewModel,
                )
            }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    fun awaitWallCondition(
        uiTest: ComposeUiTest,
        timeoutMs: Long,
        describe: () -> String,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper()
            Snapshot.sendApplyNotifications()
            uiTest.waitForIdle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        ShadowLooper.idleMainLooper()
        uiTest.waitForIdle()
        if (!predicate()) {
            throw AssertionError("Condition timed out after ${timeoutMs}ms (${describe()})")
        }
    }

    @OptIn(ExperimentalTestApi::class)
    fun awaitThreadLoaded(uiTest: ComposeUiTest, tid: String): ThreadDetailViewModel {
        awaitWallCondition(
            uiTest = uiTest,
            timeoutMs = 5_000L,
            describe = {
                val latest = createdDetailVms["latest"]?.uiState?.value
                val states = createdDetailVms.values.map {
                    val s = it.uiState.value
                    "tid=${s.tid},loading=${s.isLoading},floors=${s.floors.size},err=${s.error}"
                }
                "tid=$tid, latest=${latest?.tid}(loading=${latest?.isLoading},floors=${latest?.floors?.size}), targets=$recordedTargets, vms=$states"
            },
        ) {
            val vm = createdDetailVms["latest"]
            vm != null && vm.uiState.value.tid == tid && !vm.uiState.value.isLoading && vm.uiState.value.floors.isNotEmpty()
        }
        val vm = requireNotNull(createdDetailVms["latest"])
        createdDetailVms[tid] = vm
        return vm
    }

    @OptIn(ExperimentalTestApi::class)
    fun awaitNotAppending(uiTest: ComposeUiTest, tid: String) {
        awaitWallCondition(
            uiTest = uiTest,
            timeoutMs = 5_000L,
            describe = { "tid=$tid, appending=${createdDetailVms[tid]?.uiState?.value?.isAppending}" },
        ) {
            val vm = createdDetailVms[tid] ?: return@awaitWallCondition true
            !vm.uiState.value.isAppending
        }
    }

    fun close() {
        parentOwner.viewModelStore.clear()
        scope.cancel()
        database.close()
        clientsToClose.forEach { client ->
            client.dispatcher.cancelAll()
            client.dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
        clientsToClose.clear()
        server.close()
    }

    private fun buildThreadHtml(tid: String, page: Int): String {
        val (lastPage, floorsPerPage, title) = when (tid) {
            "1003" -> Triple(1, 2, "单页短帖 $tid")
            "1004" -> Triple(2, 12, "末尾校验双页帖 $tid")
            "1005" -> Triple(2, 12, "加载失败尾项帖 $tid")
            "1006" -> Triple(3, 12, "请求上限三页帖 $tid")
            "1002" -> Triple(2, 15, "测试帖子标题 1002")
            else -> Triple(3, 35, "测试帖子标题 $tid")
        }
        val safePage = page.coerceIn(1, lastPage)
        val startFloor = (safePage - 1) * floorsPerPage + 1
        val floors = (0 until floorsPerPage).map { idx ->
            val floorNo = startFloor + idx
            val pid = "${tid}_${floorNo}"
            val body = if (tid == "1003") {
                "短帖 $tid 第 $floorNo 楼内容"
            } else {
                "帖子 $tid 第 $floorNo 楼正文内容第一段，验证真实链路下底部工具条随滚动隐藏与恢复。<br/>补充段落确保长帖具备充分的可滚动高度，用于测试 50% 吸附与惯性甩动。"
            }
            """
            <div id="post_$pid"><table><tbody><tr>
              <td class="postauthor"><div class="postinfo"><a href="space.php?uid=${1000 + floorNo}">楼主$floorNo</a></div></td>
              <td class="postcontent">
                <div class="postinfo"><strong><a href="javascript:;"><em>$floorNo</em><sup>#</sup></a></strong>
                  <div class="posterinfo"><div class="authorinfo"><em>发表于 2026-12-02 10:${(floorNo % 60).toString().padStart(2, '0')}</em></div></div>
                </div>
                <div class="defaultpost"><div class="postmessage">
                  <div class="t_msgfontfix"><table><tbody><tr><td class="t_msgfont">$body</td></tr></tbody></table></div>
                </div></div>
              </td>
            </tr></tbody></table></div>
            """.trimIndent()
        }.joinToString("\n")

        val pagesHtml = if (lastPage > 1) {
            buildString {
                append("""<div class="pages">""")
                for (p in 1..lastPage) {
                    if (p == safePage) append("<strong>$p</strong>")
                    else append("""<a href="viewthread.php?tid=$tid&amp;page=$p">$p</a>""")
                }
                append("</div>")
            }
        } else ""

        return """
            <!DOCTYPE html>
            <html>
            <head><meta http-equiv="Content-Type" content="text/html; charset=gbk" /></head>
            <body>
              <div id="umenu"><cite><a href="space.php?uid=42" class="noborder">HiUser</a></cite><a href="logging.php?action=logout&amp;formhash=abc12345">退出</a></div>
              <div id="nav"><a href="index.php">4D4Y</a> &raquo; <a href="forumdisplay.php?fid=2">Discovery</a> &raquo; $title</div>
              <div id="wrap">
                <input type="hidden" name="tid" value="$tid" />
                <div class="forumcontrol">$pagesHtml</div>
                <div id="postlist">$floors</div>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private class StubBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) = BlacklistSyncResult.Success(BlacklistSnapshot(), true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet<String>())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet<String>())
    }

    private class StubFavoriteRepository : FavoriteRepository {
        private val favs = MutableStateFlow(emptySet<String>())
        private val atts = MutableStateFlow(emptySet<String>())
        override val favoriteTids: StateFlow<Set<String>> = favs.asStateFlow()
        override val attentionTids: StateFlow<Set<String>> = atts.asStateFlow()
        override fun isFavorite(tid: String): Boolean = tid in favs.value
        override fun isAttention(tid: String): Boolean = tid in atts.value
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority) =
            FavoriteListResult.Success(kind, page, FavoritesListPage(1, emptyList<FavoriteThreadItem>(), offlinePageMeta()))
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority) =
            FavoriteSyncResult.Success(kind, emptySet(), 1, 1, 0L)
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult {
            if (kind == FavoriteKind.FAVORITE) favs.value = favs.value + tid else atts.value = atts.value + tid
            return FavoriteMutationResult.Success(kind, tid, "ok")
        }
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult {
            if (kind == FavoriteKind.FAVORITE) favs.value = favs.value - tid else atts.value = atts.value - tid
            return FavoriteMutationResult.Success(kind, tid, "ok")
        }
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority) =
            remove(kind, tid, priority)
    }

    private companion object {
        val GBK: Charset = Charset.forName("GBK")
        const val TEST_UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
