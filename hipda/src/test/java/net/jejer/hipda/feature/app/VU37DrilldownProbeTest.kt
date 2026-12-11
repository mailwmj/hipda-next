package net.jejer.hipda.feature.app

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import java.io.Closeable
import java.time.LocalDate
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.PaneSnackbarTarget
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.routing.DeepLinkTarget
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassMarker
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * V-U37 独立探针（不复用实现者断言）：在真实 `NextAppRoot` + 真实 `ThreadDetailPane` 链路里验证
 * 「详情内打开另一篇帖子压入右栏下钻栈、返回逐级回到上一页」，并自带参考模型与自带离线数据源。
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class VU37DrilldownProbeTest {

    @get:Rule
    val composeRule = createComposeRule()

    // ==========================================================================================
    // 探针 1：单栏 411dp，列表 → A → 帖内链接 B → 三种返回方式 → A（首可见楼层不变）→ 列表
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1_singlePane411_linkToAnotherThread_backByThreeWays_restoresAFirstVisibleFloor_thenList() {
        val harness = VU37Harness()
        harness.detailRepo.linkUrl = { _, _ -> "https://www.4d4y.com/forum/viewthread.php?tid=1002" }
        var dispatcher: OnBackPressedDispatcher? = null
        composeRule.setContent {
            dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        listOf("systemBack", "topBarBack", "swipeBack").forEach { way ->
            // 1. 列表 -> A
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            assertEquals("A 必须打开", "1001", harness.hostViewModel.state.value.visibleThread?.tid)

            // 2. 滚动 A，记录首个可见楼层 postId
            repeat(4) { composeRule.onRoot().performTouchInput { swipeUp() } }
            composeRule.waitForIdle()
            val floorBefore = firstVisibleFloorPostId("1001")
            assertNotEquals("A 应已滚离顶部（首个可见楼层 $floorBefore）", "100101", floorBefore)

            // 3. 点帖内链接 -> 详情内压栈到 B
            clickVisibleFloorLink("1001")
            composeRule.waitForIdle()
            val afterLink = harness.hostViewModel.state.value
            assertEquals("[$way] 帖内链接必须压入下钻栈", "1002", afterLink.visibleThread?.tid)
            assertEquals("[$way] 每级下钻一层", 1, afterLink.detailDrilldownStack.size)
            assertEquals("[$way] 根帖子必须仍是 A", "1001", afterLink.selectedThread?.tid)

            // 4. 三种返回方式各一遍：只退一级，回到 A 且首个可见楼层不变
            when (way) {
                "systemBack" -> composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
                "topBarBack" -> composeRule.onNodeWithContentDescription("返回").performClick()
                else -> composeRule.onRoot().performTouchInput {
                    swipeRight(startX = width * 0.35f, endX = width * 0.94f, durationMillis = 600L)
                }
            }
            composeRule.waitForIdle()
            val afterBack = harness.hostViewModel.state.value
            assertEquals("[$way] 一次返回只退一级（必须回到 A）", "1001", afterBack.visibleThread?.tid)
            assertTrue("[$way] 下钻栈应已清空", afterBack.detailDrilldownStack.isEmpty())
            assertEquals("[$way] 回到 A 后首个可见楼层 postId 必须与离开前一致", floorBefore, firstVisibleFloorPostId("1001"))

            // 5. 再返回 -> 列表
            composeRule.runOnIdle { requireNotNull(dispatcher).onBackPressed() }
            composeRule.waitForIdle()
            val afterClose = harness.hostViewModel.state.value
            assertNull("[$way] 再返回必须回列表（无选中帖子）", afterClose.selectedThread)
            assertTrue("[$way] 回列表后不得残留下钻栈", afterClose.detailDrilldownStack.isEmpty())
        }
    }

    // ==========================================================================================
    // 探针 1b/1c：三栏 933dp 与铰链双栏同一路径，右栏内逐级退回
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun probe1b_threePane933_profileThenThreadsTab_thread_returnStepByStep_selectionUnchanged() {
        val harness = VU37Harness()
        harness.detailRepo.linkUrl = { tid, _ ->
            if (tid == "1002") "https://www.4d4y.com/forum/viewthread.php?tid=1003" else null
        }
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.visibleThread?.tid)

        // A -> 作者资料 -> TA 的帖子 -> B(1002)
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("1001", "linus_hi") }
        composeRule.waitForIdle()
        assertNull("下钻到资料页时 visibleThread 必须为 null", harness.hostViewModel.state.value.visibleThread)
        composeRule.onNodeWithText("TA 的帖子").performClick()
        composeRule.waitForIdle()
        val afterThreadsTab = harness.hostViewModel.state.value
        assertEquals("资料页「TA 的帖子」必须压栈而不是替换根帖子", "1002", afterThreadsTab.visibleThread?.tid)
        assertEquals("根帖子仍是 A", "1001", afterThreadsTab.selectedThread?.tid)
        assertEquals(2, afterThreadsTab.detailDrilldownStack.size)

        // B -> 帖内链接 -> C(1003)
        clickVisibleFloorLink("1002")
        composeRule.waitForIdle()
        assertEquals("1003", harness.hostViewModel.state.value.visibleThread?.tid)
        assertEquals(3, harness.hostViewModel.state.value.detailDrilldownStack.size)

        // 逐级返回：C -> B -> 资料 -> A -> 列表；中栏选中高亮始终为 A
        composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.CompactThreePane) }
        composeRule.waitForIdle()
        assertEquals("一次返回必须退回 B", "1002", harness.hostViewModel.state.value.visibleThread?.tid)
        composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.CompactThreePane) }
        composeRule.waitForIdle()
        assertNull("再返回必须回到资料页（visibleThread 为 null）", harness.hostViewModel.state.value.visibleThread)
        composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.CompactThreePane) }
        composeRule.waitForIdle()
        assertEquals("再返回必须回到 A", "1001", harness.hostViewModel.state.value.visibleThread?.tid)
        assertEquals("逐级返回期间中栏选中高亮必须始终为 A", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.CompactThreePane) }
        composeRule.waitForIdle()
        assertNull("最后一次返回必须关闭帖子回到列表", harness.hostViewModel.state.value.selectedThread)
        composeRule.onNode(hasText("测试帖子标题 1002") and hasAnyAncestor(paneMatcher("列表"))).assertExists()
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun probe1c_hingeTwoPane_drilldownStepsBackInRightPane() {
        val hingeInfo = verticalHingeLayoutInfo(leftDp = 371f, rightDp = 378f, heightDp = 559f, density = 2f, isSeparating = true)
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            val harness = VU37Harness()
            harness.detailRepo.linkUrl = { tid, _ ->
                if (tid == "1001") "https://www.4d4y.com/forum/viewthread.php?tid=1002" else null
            }
            composeRule.setContent { harness.RenderRoot() }
            composeRule.waitForIdle()

            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            clickVisibleFloorLink("1001")
            composeRule.waitForIdle()
            assertEquals("铰链双栏右栏应下钻到 B", "1002", harness.hostViewModel.state.value.visibleThread?.tid)
            composeRule.onNodeWithText("帖子 1002 第 1 楼正文内容，用于验证下钻返回。").assertExists()

            composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.HingeTwoPane) }
            composeRule.waitForIdle()
            assertEquals("铰链双栏一次返回只退一级", "1001", harness.hostViewModel.state.value.visibleThread?.tid)
            assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

            composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.HingeTwoPane) }
            composeRule.waitForIdle()
            assertNull("再返回关闭帖子", harness.hostViewModel.state.value.selectedThread)
        }
    }

    // ==========================================================================================
    // 探针 2：随机序列（320 步）对照自建参考模型
    // ==========================================================================================

    @Test
    fun probe2_randomWalk320Steps_matchesReferenceModel() {
        val harness = VU37Harness()
        val vm = harness.hostViewModel
        val model = ReferenceModel()
        val tids = (1..8).map { (1000 + it).toString() }
        var seed = 0x5DEECE66DL
        fun next(bound: Int): Int {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            return ((seed ushr 17).toInt() and 0x7fffffff) % bound
        }

        repeat(320) { step ->
            val op = next(10)
            val tid = tids[next(tids.size)]
            val label: String
            when {
                op == 0 -> {
                    label = "middle:$tid"
                    vm.openThread(ThreadNavArgs(tid = tid, title = "t$tid", fid = 2))
                    model.middleOpen(tid)
                }
                op in 1..4 -> {
                    label = "detail:$tid"
                    vm.openThreadInDetail(ThreadNavArgs(tid = tid, title = "t$tid", fid = 2))
                    model.detailOpen(tid)
                }
                op == 5 -> {
                    label = "profile"
                    vm.pushUserProfile("u$tid", "n$tid")
                    model.pushNonThread()
                }
                op == 6 -> {
                    label = "sms"
                    vm.pushSmsConversation(SmsConversationArgs("9$tid", "n$tid"))
                    model.pushNonThread()
                }
                op == 7 -> {
                    label = "deepLink:$tid"
                    vm.applyDeepLink(DeepLinkTarget.Thread(tid, 1))
                    model.middleOpen(tid)
                }
                else -> {
                    label = "back"
                    vm.handleBack(ShellPaneLayoutMode.SinglePane)
                    model.back()
                }
            }
            val state = vm.state.value
            assertEquals("[step $step / $label] visibleThread", model.visibleThread(), state.visibleThread?.tid)
            assertEquals(
                "[step $step / $label] 下钻栈内容",
                model.expectedStackDescription(),
                state.detailDrilldownStack.joinToString(",") {
                    when (it) {
                        is DetailDrilldownEntry.Thread -> "t:${it.args.tid}"
                        is DetailDrilldownEntry.UserProfile -> "x"
                        is DetailDrilldownEntry.SmsConversation -> "x"
                    }
                },
            )
            assertEquals("[step $step / $label] activeThreadTids", model.activeThreadTids(), state.activeThreadTids())
            assertTrue("[step $step / $label] 栈长必须 ≤ 10，实际=${state.detailDrilldownStack.size}", state.detailDrilldownStack.size <= 10)
            assertEquals("[step $step / $label] 根帖子", model.root, state.selectedThread?.tid)
            val threadTids = state.detailDrilldownStack.filterIsInstance<DetailDrilldownEntry.Thread>().map { it.args.tid }
            assertEquals("[step $step / $label] 栈内 tid 不得重复", threadTids.size, threadTids.toSet().size)
            assertFalse(
                "[step $step / $label] 根帖子不得同时出现在下钻栈内，stack=$threadTids root=${state.selectedThread?.tid}",
                state.selectedThread != null && state.selectedThread!!.tid in threadTids,
            )
        }
    }

    // ==========================================================================================
    // 探针 3：同 tid 四种情形
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3a_sameThreadLink_doesNotAddLayer_movesToFloor() {
        val harness = VU37Harness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        val vm = harness.hostViewModel
        composeRule.runOnIdle {
            vm.openThread(ThreadNavArgs(tid = "1001", title = "A 标题", fid = 2, forumName = "Discovery", author = "alice"))
        }
        composeRule.waitForIdle()
        val seqBefore = vm.state.value.selectedThread?.navSeq

        // A -> 链接回 A 的第 7 楼：不新增层，定位到该楼
        composeRule.runOnIdle { vm.applyInDetailLink(DeepLinkTarget.Post("1001", floorPostId("1001", 7))) }
        composeRule.waitForIdle()
        val state = vm.state.value
        assertTrue("同帖跳楼不得新增下钻层，实际=${state.detailDrilldownStack}", state.detailDrilldownStack.isEmpty())
        assertEquals("1001", state.visibleThread?.tid)
        assertEquals("必须定位到第 7 楼", floorPostId("1001", 7), state.visibleThread?.targetPid)
        assertNotEquals("同帖重定位必须换新 navSeq", seqBefore, state.visibleThread?.navSeq)
        assertEquals("必须保留原层非空标题", "A 标题", state.visibleThread?.title)
        assertEquals("必须保留原层 fid", 2, state.visibleThread?.fid)
        assertEquals("必须保留原层作者", "alice", state.visibleThread?.author)
        assertTrue("一次返回即回列表", vm.handleBack(ShellPaneLayoutMode.SinglePane))
        assertNull(vm.state.value.selectedThread)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3b_aToBThenLinkBackToA_truncatesStack_oneBackReturnsToList() {
        val harness = VU37Harness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        val vm = harness.hostViewModel
        composeRule.runOnIdle {
            vm.openThread(ThreadNavArgs(tid = "1001", title = "A", fid = 2))
            vm.openThreadInDetail(ThreadNavArgs(tid = "1002", title = "B", fid = 2))
            vm.openThreadInDetail(ThreadNavArgs(tid = "1003", title = "C", fid = 2))
        }
        composeRule.waitForIdle()
        assertEquals(2, vm.state.value.detailDrilldownStack.size)

        composeRule.runOnIdle { vm.applyInDetailLink(DeepLinkTarget.Post("1001", floorPostId("1001", 4))) }
        composeRule.waitForIdle()
        val state = vm.state.value
        assertTrue("链回根帖子 A 必须把栈截断为空", state.detailDrilldownStack.isEmpty())
        assertEquals("1001", state.visibleThread?.tid)
        assertEquals(floorPostId("1001", 4), state.visibleThread?.targetPid)
        assertTrue("一次返回即回列表", vm.handleBack(ShellPaneLayoutMode.SinglePane))
        assertNull(vm.state.value.selectedThread)
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun probe3c_threePane_promoteDrilledThreadViaMiddleClick_noCrash_vmKept() {
        val harness = VU37Harness()
        harness.detailRepo.linkUrl = { tid, _ ->
            if (tid == "1001") "https://www.4d4y.com/forum/viewthread.php?tid=1002" else null
        }
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        clickVisibleFloorLink("1001")
        composeRule.waitForIdle()
        assertEquals("1002", harness.hostViewModel.state.value.visibleThread?.tid)
        val createdBefore = harness.createdDetailVms.size
        assertEquals("A 与 B 各应创建一次详情 VM，实际=$createdBefore", 2, createdBefore)

        // 中栏点 B：替换根帖子并清空下钻栈，B 的 VM 不得重建
        composeRule.onNode(hasText("测试帖子标题 1002") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        val state = harness.hostViewModel.state.value
        assertEquals("中栏点 B 必须替换根帖子", "1002", state.selectedThread?.tid)
        assertEquals("中栏点 B 必须清空下钻栈", emptyList<DetailDrilldownEntry>(), state.detailDrilldownStack)
        assertEquals("B 的详情 VM 不得重建", createdBefore, harness.createdDetailVms.size)
        composeRule.onNodeWithText("帖子 1002 第 1 楼正文内容，用于验证下钻返回。").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3d_singlePane_deepLinkToDrilledThread_noCrash_replacesRoot() {
        val harness = VU37Harness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        val vm = harness.hostViewModel
        composeRule.runOnIdle {
            vm.openThread(ThreadNavArgs(tid = "1001", title = "A", fid = 2))
            vm.openThreadInDetail(ThreadNavArgs(tid = "1002", title = "B", fid = 2))
        }
        composeRule.waitForIdle()

        composeRule.runOnIdle { vm.applyDeepLink(DeepLinkTarget.Thread("1002", 1)) }
        composeRule.waitForIdle()
        val state = vm.state.value
        assertEquals("外部深链必须替换根帖子为 B", "1002", state.selectedThread?.tid)
        assertTrue("外部深链必须清空下钻栈", state.detailDrilldownStack.isEmpty())
        composeRule.onNodeWithText("帖子 1002 第 1 楼正文内容，用于验证下钻返回。").assertExists()
    }

    // ==========================================================================================
    // 探针 4：异步解析期间返回不得补压栈；只落最后一次意图
    // ==========================================================================================

    @Test
    fun probe4_staleResolveAfterBack_doesNotPush_andOnlyLastIntentLands() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val harness = VU37Harness()
            val vm = harness.hostViewModel
            val gate = CompletableDeferred<Unit>()
            harness.detailRepo.postGate = gate
            vm.openThread(ThreadNavArgs(tid = "1001", title = "A", fid = 2))
            advanceUntilIdle()

            // 1. 慢速 Post(pid) 解析中按返回
            vm.applyInDetailLink(DeepLinkTarget.Post(null, floorPostId("1002", 3)))
            advanceUntilIdle()
            assertTrue("返回必须命中关帖", vm.handleBack(ShellPaneLayoutMode.SinglePane))
            advanceUntilIdle()
            assertNull("关帖后不得残留根帖子", vm.state.value.selectedThread)
            gate.complete(Unit)
            advanceUntilIdle()
            assertTrue(
                "解析返回后不得补压入下钻栈，实际=${vm.state.value.detailDrilldownStack}",
                vm.state.value.detailDrilldownStack.isEmpty(),
            )
            assertNull("解析返回后不得重新打开帖子", vm.state.value.selectedThread)

            // 2. 慢速解析中改点另一条链接：只落最后一次意图
            val gate2 = CompletableDeferred<Unit>()
            harness.detailRepo.postGate = gate2
            vm.openThread(ThreadNavArgs(tid = "1001", title = "A", fid = 2))
            advanceUntilIdle()
            vm.applyInDetailLink(DeepLinkTarget.Post(null, floorPostId("1003", 5)))
            advanceUntilIdle()
            harness.detailRepo.postGate = null
            vm.applyInDetailLink(DeepLinkTarget.Thread("1004", 1))
            advanceUntilIdle()
            assertEquals("最后一次意图必须立刻生效", "1004", vm.state.value.visibleThread?.tid)
            gate2.complete(Unit)
            advanceUntilIdle()
            assertEquals("陈旧解析不得把 1003 压到栈顶", "1004", vm.state.value.visibleThread?.tid)
            assertEquals("陈旧解析不得新增层", 1, vm.state.value.detailDrilldownStack.size)
            assertEquals("陈旧解析不得改变根帖子", "1001", vm.state.value.selectedThread?.tid)

            // 3. 资料页长按末页（openLastPage）在下钻语义下也压栈并复位 openLastPage
            val gate3 = CompletableDeferred<Unit>()
            harness.detailRepo.lastPageGate = gate3
            vm.pushUserProfile("1001", "linus_hi")
            val stackBeforeStaleLastPage = vm.state.value.detailDrilldownStack.size
            vm.openThreadInDetail(ThreadNavArgs(tid = "1005", openLastPage = true))
            advanceUntilIdle()
            harness.detailRepo.lastPageGate = null
            vm.handleBack(ShellPaneLayoutMode.SinglePane)
            advanceUntilIdle()
            gate3.complete(Unit)
            advanceUntilIdle()
            assertEquals(
                "末页解析中返回后，解析结果不得再压栈，实际=${vm.state.value.detailDrilldownStack}",
                stackBeforeStaleLastPage - 1,
                vm.state.value.detailDrilldownStack.size,
            )
            assertTrue(
                "陈旧末页解析不得把 1005 压入栈",
                vm.state.value.detailDrilldownStack.none { it is DetailDrilldownEntry.Thread && it.args.tid == "1005" },
            )

            vm.pushUserProfile("1001", "linus_hi")
            vm.openThreadInDetail(ThreadNavArgs(tid = "1005", openLastPage = true))
            advanceUntilIdle()
            val state = vm.state.value
            assertEquals("末页长按必须压入下钻栈", "1005", state.visibleThread?.tid)
            assertEquals("末页长按不得替换根帖子", "1001", state.selectedThread?.tid)
            assertFalse("末页解析提交后 openLastPage 必须复位", state.visibleThread!!.openLastPage)
            assertEquals("末页长按必须定位到末楼", floorPostId("1005", 25), state.visibleThread?.targetPid)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // ==========================================================================================
    // 探针 5：下钻深度上限 10，最旧两层 store 释放
    // ==========================================================================================

    @Test
    fun probe5_depthCapTwelveDropsOldestAndReleasesTheirStores() {
        val harness = VU37Harness()
        val vm = harness.hostViewModel
        val factory = harness.vmFactory
        vm.openThread(ThreadNavArgs(tid = "2000", title = "A", fid = 2))
        val oldStores = (1..12).associate { i ->
            val tid = "20" + i.toString().padStart(2, '0')
            tid to vm.viewModelStoreOwnerForThread(tid, factory).viewModelStore
        }
        repeat(12) { idx ->
            val tid = "20" + (idx + 1).toString().padStart(2, '0')
            vm.openThreadInDetail(ThreadNavArgs(tid = tid, title = "B$tid", fid = 2))
        }
        val state = vm.state.value
        assertEquals("栈长必须停在 10", 10, state.detailDrilldownStack.size)
        assertEquals("栈顶必须是最新一篇", "2012", state.visibleThread?.tid)
        assertEquals(
            "最早两层必须被丢弃",
            (3..12).map { "20" + it.toString().padStart(2, '0') },
            state.detailDrilldownStack.map { (it as DetailDrilldownEntry.Thread).args.tid },
        )
        listOf("2001", "2002").forEach { dropped ->
            assertNotSame(
                "被裁底的 $dropped 的 ViewModelStore 必须已释放",
                oldStores.getValue(dropped),
                vm.viewModelStoreOwnerForThread(dropped, factory).viewModelStore,
            )
        }
        listOf("2003", "2012").forEach { kept ->
            assertTrue(
                "仍在栈内的 $kept 的 ViewModelStore 不得被释放",
                oldStores.getValue(kept) === vm.viewModelStoreOwnerForThread(kept, factory).viewModelStore,
            )
        }
    }

    // ==========================================================================================
    // 探针 6：逐帧进入/退场位移单调 + 返回后玻璃挂载与静止一致
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe6_frameByFrame_enterAndExitAreMonotonic_andGlassMountMatchesStatic() {
        val harness = VU37Harness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        val glassStatic = glassMarkerCount()
        val aBodyLeft = composeRule.onAllNodes(hasText(aFloorText())).fetchSemanticsNodes().first().boundsInRoot.left

        // 1. 进入 A -> B 逐帧采样 B 的位移（Entering：从 +w 单调左移到静止位）
        val entering = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.applyInDetailLink(DeepLinkTarget.Thread("1002", 1)) }
            repeat(24) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(hasText(bFloorText())).fetchSemanticsNodes().firstOrNull()?.let {
                    entering += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("进入后必须停在 B", "1002", harness.hostViewModel.state.value.visibleThread?.tid)
        val bSettledLeft = composeRule.onAllNodes(hasText(bFloorText())).fetchSemanticsNodes().first().boundsInRoot.left
        assertEquals("B 静止位应与 A 完全一致（同一详情版式）", aBodyLeft, bSettledLeft, 2f)
        assertTrue("进入过程必须从右侧推入（实测=$entering）", (entering.maxOrNull() ?: 0f) > bSettledLeft + 20f)
        assertTrue("进入过程必须有中间帧（实测=$entering）", entering.count { it > bSettledLeft + 4f } >= 2)
        assertMonotonicAfterExtreme("进入 A→B 时 B 应单调左移（无回跳帧）", entering, decreasing = true)
        assertEquals("进入动画结束后 B 必须落在静止位（不得停在过渡中间态）", bSettledLeft, entering.last(), 2f)

        // 2. 退场 B -> A 逐帧采样 B 的位移（Committing：从静止位单调右移出屏）
        val exiting = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.SinglePane) }
            repeat(24) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(hasText(bFloorText())).fetchSemanticsNodes().firstOrNull()?.let {
                    exiting += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("退场后必须停在 A", "1001", harness.hostViewModel.state.value.visibleThread?.tid)
        assertTrue("退场期间 B 必须真的移出屏幕，实测 max=${exiting.maxOrNull()}", (exiting.maxOrNull() ?: 0f) > bSettledLeft + 20f)
        assertTrue("退场过程必须有中间帧（实测=$exiting）", exiting.count { it > bSettledLeft + 4f } >= 2)
        assertMonotonicAfterExtreme("退场 B→A 时 B 应单调右移（无整屏回跳帧）", exiting, decreasing = false)
        assertNull("退场结束后 B 必须离场", composeRule.onAllNodes(hasText(bFloorText())).fetchSemanticsNodes().firstOrNull())
        assertEquals(
            "退场后 A 必须回到静止位（无整屏回跳）",
            aBodyLeft,
            composeRule.onAllNodes(hasText(aFloorText())).fetchSemanticsNodes().first().boundsInRoot.left,
            2f,
        )

        assertEquals("返回 A 后玻璃挂载必须与静止时一致", glassStatic, glassMarkerCount())
    }

    // ==========================================================================================
    // 探针 7：进程回收恢复 [资料, B] 逐级返回；窗口切三栏栈不丢
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe7_stateRestoration_profileAndThread_thenStepBack_andPaneSwitchKeepsStack() {
        val restorationTester = StateRestorationTester(composeRule)
        val windowSize = mutableStateOf(DpSize(411.dp, 891.dp))
        val harness = VU37Harness()
        val hostVms = mutableListOf<NextAppHostViewModel>()
        restorationTester.setContent {
            val hostVm = remember { NextAppHostViewModel(harness.settingsRepo, harness.detailRepo).also(hostVms::add) }
            MultiPaneResizableWindowHost(windowSize.value) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides harness.ownerFor(hostVm)) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = harness.authRepo.currentAccount,
                            smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                            notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                            imageLoader = OfflineTestImageLoader,
                            settingsProfilePaneRenderer = VU37ProfileRenderer,
                            externalLinkOpener = ExternalLinkOpener { false },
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
        composeRule.runOnIdle { hostVms.last().pushUserProfile("1002", "资料用户") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TA 的帖子").performClick()
        composeRule.waitForIdle()
        assertEquals("1002", hostVms.last().state.value.visibleThread?.tid)
        assertEquals(2, hostVms.last().state.value.detailDrilldownStack.size)

        // 切三栏（窗口尺寸变化）后栈不得丢
        windowSize.value = DpSize(933.dp, 696.dp)
        composeRule.waitForIdle()
        assertEquals("切到三栏后栈不得丢", 2, hostVms.last().state.value.detailDrilldownStack.size)
        assertEquals("1002", hostVms.last().state.value.visibleThread?.tid)
        windowSize.value = DpSize(411.dp, 891.dp)
        composeRule.waitForIdle()
        assertEquals("切回单栏后栈不得丢", 2, hostVms.last().state.value.detailDrilldownStack.size)

        // 进程回收
        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.waitForIdle()
        assertEquals("进程回收必须生成全新的 host VM", 2, hostVms.size)
        val restoredVm = hostVms[1]
        val restored = restoredVm.state.value
        assertEquals("恢复根帖子 A", "1001", restored.selectedThread?.tid)
        assertEquals(
            "恢复下钻栈 [资料, B]",
            listOf("x", "t"),
            restored.detailDrilldownStack.map {
                when (it) {
                    is DetailDrilldownEntry.Thread -> "t"
                    is DetailDrilldownEntry.UserProfile -> "x"
                    is DetailDrilldownEntry.SmsConversation -> "x"
                }
            },
        )
        assertEquals("恢复后 visibleThread 必须是 B", "1002", restored.visibleThread?.tid)

        composeRule.runOnIdle { restoredVm.handleBack(ShellPaneLayoutMode.SinglePane) }
        composeRule.waitForIdle()
        assertNull("恢复后第一次返回必须回到资料页", restoredVm.state.value.visibleThread)
        assertEquals(1, restoredVm.state.value.detailDrilldownStack.size)
        composeRule.runOnIdle { restoredVm.handleBack(ShellPaneLayoutMode.SinglePane) }
        composeRule.waitForIdle()
        assertEquals("第二次返回必须回到 A", "1001", restoredVm.state.value.visibleThread?.tid)
        composeRule.runOnIdle { restoredVm.handleBack(ShellPaneLayoutMode.SinglePane) }
        composeRule.waitForIdle()
        assertNull("第三次返回必须回列表", restoredVm.state.value.selectedThread)
    }

    // ==========================================================================================
    // 探针 8：替换语义不变（栈非空时中栏点帖、外部深链）
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun probe8_middleClickAndDeepLinkStillReplaceEverything() {
        val harness = VU37Harness()
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()
        val vm = harness.hostViewModel

        composeRule.onNode(hasText("测试帖子标题 1001") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        composeRule.runOnIdle {
            vm.pushUserProfile("1002", "资料用户")
            vm.openThreadInDetail(ThreadNavArgs(tid = "1003", title = "B", fid = 2))
        }
        composeRule.waitForIdle()
        assertEquals(2, vm.state.value.detailDrilldownStack.size)

        composeRule.onNode(hasText("测试帖子标题 1005") and hasAnyAncestor(paneMatcher("列表"))).performClick()
        composeRule.waitForIdle()
        val afterMiddleClick = vm.state.value
        assertEquals("中栏点帖子必须替换根", "1005", afterMiddleClick.selectedThread?.tid)
        assertTrue("中栏点帖子必须清空下钻栈", afterMiddleClick.detailDrilldownStack.isEmpty())

        composeRule.runOnIdle {
            vm.pushUserProfile("1002", "资料用户")
            vm.openThreadInDetail(ThreadNavArgs(tid = "1003", title = "B", fid = 2))
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { vm.applyDeepLink(DeepLinkTarget.Thread("1007", 1)) }
        composeRule.waitForIdle()
        val afterDeepLink = vm.state.value
        assertEquals("外部深链必须替换根", "1007", afterDeepLink.selectedThread?.tid)
        assertTrue("外部深链必须清空下钻栈", afterDeepLink.detailDrilldownStack.isEmpty())
    }

    // ==========================================================================================
    // 探针 9：消费点 —— B 的浮层抑制右滑、B 的底部工具条留白（visibleThread 消费点）
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe9_drilledThread_suppressesSwipeBackWhileQuickReplyOpen_andKeepsToolbarClearance() {
        val harness = VU37Harness()
        harness.detailRepo.linkUrl = { tid, _ ->
            if (tid == "1001") "https://www.4d4y.com/forum/viewthread.php?tid=1002" else null
        }
        var scope: kotlinx.coroutines.CoroutineScope? = null
        composeRule.setContent {
            scope = androidx.compose.runtime.rememberCoroutineScope()
            harness.RenderRoot()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()

        // 先取一次控制器的引用（Snackbar 控制器只暴露给详情槽内容）
        composeRule.runOnIdle { harness.hostViewModel.pushUserProfile("1001", "linus_hi") }
        composeRule.waitForIdle()
        val controller = requireNotNull(VU37ProfileRenderer.capturedController)
        composeRule.runOnIdle { harness.hostViewModel.popDetailDrilldown() }
        composeRule.waitForIdle()

        val density = composeRule.density
        val rootBottomDp = with(density) { composeRule.onRoot().fetchSemanticsNode().boundsInRoot.bottom.toDp().value }
        fun snackbarGapDp(message: String): Float {
            composeRule.runOnIdle {
                controller.hostState.currentSnackbarData?.dismiss()
                requireNotNull(scope).launch { controller.show(message, PaneSnackbarTarget.DetailPane) }
            }
            composeRule.waitForIdle()
            val bottom = with(density) {
                composeRule.onNodeWithText(message).fetchSemanticsNode().boundsInRoot.bottom.toDp().value
            }
            return rootBottomDp - bottom
        }
        val gapOnA = snackbarGapDp("A 的提示")
        assertTrue("A 上 Snackbar 必须避让 56dp 底部工具条，实测 gap=$gapOnA", gapOnA >= 56f)

        // A -> B：B 的底部工具条留白必须与根帖子一致
        clickVisibleFloorLink("1001")
        composeRule.waitForIdle()
        assertEquals("1002", harness.hostViewModel.state.value.visibleThread?.tid)
        val gapOnB = snackbarGapDp("B 的提示")
        assertEquals("下钻帖子 B 的 Snackbar 留白必须与根帖子一致", gapOnA, gapOnB, 2f)

        // 在 B 上展开快速回复浮层，右滑必须被抑制（不得出栈、不得关帖）
        composeRule.runOnIdle { controller.hostState.currentSnackbarData?.dismiss() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发送").assertExists()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.94f, durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertEquals("快速回复打开时在 B 上右滑不得出栈", "1002", harness.hostViewModel.state.value.visibleThread?.tid)
        assertEquals("快速回复打开时在 B 上右滑不得改变下钻栈", 1, harness.hostViewModel.state.value.detailDrilldownStack.size)
        assertEquals("快速回复打开时在 B 上右滑不得关闭根帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 对照：同样的浮层与右滑在根帖子 A 上行为必须一致（确认下钻不是特例）
        composeRule.runOnIdle { harness.hostViewModel.handleBack(ShellPaneLayoutMode.SinglePane) }
        composeRule.waitForIdle()
        assertEquals("对照步应回到根帖子 A", "1001", harness.hostViewModel.state.value.visibleThread?.tid)
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发送").assertExists()
        composeRule.onRoot().performTouchInput {
            swipeRight(startX = width * 0.30f, endX = width * 0.94f, durationMillis = 300L)
        }
        composeRule.waitForIdle()
        assertEquals("对照：根帖子 A 上右滑同样不得关帖", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
    }

    // ==========================================================================================
    // 探针 10：满栈（10 层）逐帧横向位移 —— 推资料页 / 推短消息 / 详情内开新帖 / 进入中途按返回 / 静止后返回
    // ==========================================================================================

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe10_fullStack_cappedPushesAnimate_midEnterBackIsContinuous_thenExitsMonotonically() {
        val harness = VU37Harness()
        val vm = harness.hostViewModel
        composeRule.setContent { harness.RenderRoot() }
        composeRule.waitForIdle()

        composeRule.runOnIdle { vm.openThread(ThreadNavArgs(tid = "1001", title = "A", fid = 2)) }
        composeRule.waitForIdle()
        repeat(10) { idx ->
            composeRule.runOnIdle { vm.openThreadInDetail(ThreadNavArgs(tid = (1002 + idx).toString(), title = "B", fid = 2)) }
            composeRule.waitForIdle()
        }
        assertEquals("满栈必须是 10 层", 10, vm.state.value.detailDrilldownStack.size)
        assertEquals("栈顶必须是 1011", "1011", vm.state.value.visibleThread?.tid)

        // 1. 满栈推资料页（10→10 裁底）必须走前进过渡且位移单调
        runCappedPush(label = "满栈推资料页", nodeText = { "资料:linus_hi" }) {
            vm.pushUserProfile("1001", "linus_hi")
        }
        assertEquals("满栈推资料页后栈长仍为 10", 10, vm.state.value.detailDrilldownStack.size)
        assertNull("资料页可见时 visibleThread 应为 null", vm.state.value.visibleThread)

        // 2. 满栈推短消息（10→10 裁底）
        runCappedPush(label = "满栈推短消息", nodeText = { "短消息:4242" }) {
            vm.pushSmsConversation(SmsConversationArgs("4242", "短消息好友"))
        }
        assertEquals("满栈推短消息后栈长仍为 10", 10, vm.state.value.detailDrilldownStack.size)

        // 3. 满栈静止后返回：10→9 走退场动画（有中间帧且单调右移）
        val exitSamples = mutableListOf<Float>()
        val exitText = "短消息:4242"
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { vm.handleBack(ShellPaneLayoutMode.SinglePane) }
            repeat(20) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(hasText(exitText)).fetchSemanticsNodes().firstOrNull()?.let {
                    exitSamples += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("满栈静止后返回只退一级", 9, vm.state.value.detailDrilldownStack.size)
        assertTrue("满栈静止后返回必须走退场动画（中间帧=$exitSamples）", exitSamples.count { it > 4f } >= 2)
        val paneWidthPx = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.width
        val exitVisible = exitSamples.takeWhile { it < paneWidthPx * 0.98f } +
            exitSamples.filter { it >= paneWidthPx * 0.98f }.take(1)
        assertTrue("满栈返回必须真的移出屏幕（采样=$exitSamples）", exitVisible.any { it >= paneWidthPx * 0.9f })
        assertMonotonicAfterExtreme("满栈静止后返回必须单调右移退场", exitVisible, decreasing = false)

        // 4. 满栈详情内开新帖（10→10 裁底）
        runCappedPush(label = "满栈详情内开新帖", nodeText = { "帖子 1030 第 1 楼正文内容，用于验证下钻返回。" }) {
            vm.openThreadInDetail(ThreadNavArgs(tid = "1030", title = "C", fid = 2))
        }
        assertEquals("满栈开新帖后栈长仍为 10", 10, vm.state.value.detailDrilldownStack.size)
        assertEquals("栈顶必须是 1030", "1030", vm.state.value.visibleThread?.tid)

        // 5. 满栈进入中途按返回：打断前最后一帧与打断后第一帧必须连续（不跳回起点），随后单调退出
        val midEnterText = "帖子 1031 第 1 楼正文内容，用于验证下钻返回。"
        val continuity = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle { vm.openThreadInDetail(ThreadNavArgs(tid = "1031", title = "D", fid = 2)) }
            repeat(5) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(hasText(midEnterText)).fetchSemanticsNodes().firstOrNull()?.let {
                    continuity += it.boundsInRoot.left
                }
            }
            composeRule.runOnIdle { vm.handleBack(ShellPaneLayoutMode.SinglePane) }
            repeat(20) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(hasText(midEnterText)).fetchSemanticsNodes().firstOrNull()?.let {
                    continuity += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertEquals("满栈进入中途返回必须只退一级", 9, vm.state.value.detailDrilldownStack.size)
        assertEquals("返回后必须回到 1030", "1030", vm.state.value.visibleThread?.tid)

        assertEquals("进入中途采样帧数必须是 5", 5, minOf(continuity.size, 5))
        val enterPart = continuity.take(5)
        val normalStep = enterPart.zipWithNext { a, b -> abs(a - b) }.maxOrNull() ?: 0f
        assertTrue("进入阶段应有正常步进（采样=$enterPart）", normalStep > 1f)
        val beforeBack = continuity[4]
        val afterBack = continuity[5]
        assertTrue(
            "打断后第一帧必须与打断前连续（不得跳回起点）：before=$beforeBack after=$afterBack step=$normalStep 采样=$continuity",
            abs(afterBack - beforeBack) <= normalStep * 1.5f + 1f,
        )
        assertMonotonicAfterExtreme("打断后必须单调右移退出", continuity.drop(5), decreasing = false)
    }

    // ==========================================================================================
    // helpers
    // ==========================================================================================

    private fun runCappedPush(label: String, nodeText: () -> String, trigger: () -> Unit) {
        val samples = mutableListOf<Float>()
        composeRule.mainClock.autoAdvance = false
        try {
            composeRule.runOnIdle(trigger)
            repeat(16) {
                composeRule.mainClock.advanceTimeByFrame()
                composeRule.onAllNodes(hasText(nodeText())).fetchSemanticsNodes().firstOrNull()?.let {
                    samples += it.boundsInRoot.left
                }
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        val settled = composeRule.onAllNodes(hasText(nodeText())).fetchSemanticsNodes().first().boundsInRoot.left
        assertTrue("[$label] 必须有中间帧（实测=$samples）", samples.count { it > settled + 4f } >= 2)
        assertTrue("[$label] 必须从右侧推入（samples=$samples settled=$settled）", (samples.maxOrNull() ?: 0f) > settled + 20f)
        assertMonotonicAfterExtreme("[$label] 横向位移必须单调（无回跳帧）", samples, decreasing = true)
        assertEquals("[$label] 进入结束必须落在静止位", settled, samples.last(), 2f)
    }

    private fun bFloorText(): String = "帖子 1002 第 1 楼正文内容，用于验证下钻返回。"

    private fun aFloorText(): String = "帖子 1001 第 1 楼正文内容，用于验证下钻返回。"

    private fun paneMatcher(title: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, title)

    private fun glassMarkerCount(): Int =
        composeRule.onAllNodes(SemanticsMatcher.expectValue(HiGlassMarker, true), useUnmergedTree = true)
            .fetchSemanticsNodes().size

    /** 从极值帧起校验单调，规避首个「过渡还没起手」的采样帧（静止帧取恒等进度）。 */
    private fun assertMonotonicAfterExtreme(label: String, samples: List<Float>, decreasing: Boolean) {
        if (samples.size < 3) return
        val pivot = if (decreasing) samples.indices.maxByOrNull { samples[it] } else samples.indices.minByOrNull { samples[it] }
        if (pivot == null) return
        for (i in pivot + 1 until samples.size) {
            val prev = samples[i - 1]
            val cur = samples[i]
            val ok = if (decreasing) cur <= prev + 0.75f else cur >= prev - 0.75f
            assertTrue("$label：第 $i 帧回跳 $prev -> $cur，采样=$samples", ok)
        }
    }

    /** 首个可见楼层（按 postId 断言：楼层正文里的链接文案编码了 `tid` 与楼层号）。 */
    private fun firstVisibleFloorPostId(tid: String): String {
        val nodes = composeRule.onAllNodes(hasText("帖${tid}第", substring = true)).fetchSemanticsNodes()
        val top = nodes.minByOrNull { it.boundsInRoot.top } ?: error("帖子 $tid 没有可见楼层")
        val text = top.config[SemanticsProperties.Text].joinToString("") { it.text }
        val floor = Regex("""帖${Regex.escape(tid)}第(\d+)楼""").find(text)?.groupValues?.get(1)
            ?: error("无法从 '$text' 解析楼层号")
        return floorPostId(tid, floor.toInt())
    }

    private fun clickVisibleFloorLink(tid: String) {
        val labels = composeRule.onAllNodes(hasText("帖${tid}第", substring = true)).fetchSemanticsNodes()
            .filter { it.boundsInRoot.top >= 0f }
            .sortedBy { it.boundsInRoot.top }
            .map { it.config[SemanticsProperties.Text].joinToString("") { span -> span.text } }
        val label = labels.lastOrNull() ?: error("帖子 $tid 没有可见的帖内链接")
        // 链接是楼层正文的第一个行内元素：Text 是 fillMaxWidth，节点中心落在链接之外，必须点左边缘（同 DeepLinkAndPostRoutingTest）
        composeRule.onNodeWithText(label).performTouchInput { click(Offset(12f, centerY)) }
    }
}

// ==============================================================================================
// 参考模型（负责人语义：列表 + 栈，独立于实现）
// ==============================================================================================

internal class ReferenceModel {
    var root: String? = null
    private val stack = mutableListOf<String?>()

    fun middleOpen(tid: String) {
        root = tid
        stack.clear()
    }

    fun detailOpen(tid: String) {
        if (root == null && stack.isEmpty()) {
            root = tid
            stack.clear()
            return
        }
        if (root == tid) {
            stack.clear()
            return
        }
        val idx = stack.indexOfFirst { it == tid }
        if (idx >= 0) {
            while (stack.size > idx + 1) stack.removeAt(stack.size - 1)
            return
        }
        stack.add(tid)
        trim()
    }

    fun pushNonThread() {
        stack.add(null)
        trim()
    }

    fun back() {
        if (stack.isNotEmpty()) {
            stack.removeAt(stack.size - 1)
        } else {
            root = null
        }
    }

    fun visibleThread(): String? = when (val top = stack.lastOrNull()) {
        null -> if (stack.isEmpty()) root else null
        else -> top
    }

    fun activeThreadTids(): Set<String> = buildSet {
        root?.let(::add)
        stack.filterNotNull().forEach(::add)
    }

    fun expectedStackDescription(): String = stack.joinToString(",") { it?.let { tid -> "t:$tid" } ?: "x" }

    private fun trim() {
        while (stack.size > 10) stack.removeAt(0)
    }
}

// ==============================================================================================
// 探针专用宿主：真实 NextAppRoot + 真实 ThreadDetailPane，数据源可注入帖内链接
// ==============================================================================================

internal fun floorPostId(tid: String, floor: Int): String = tid + floor.toString().padStart(2, '0')

internal fun floorLinkLabel(tid: String, floor: Int): String = "帖${tid}第${floor}楼"

@OptIn(DelicateCoilApi::class)
internal class VU37Harness {
    init {
        SingletonImageLoader.setUnsafe(OfflineTestImageLoader)
    }

    val settingsRepo = RecordingSettingsRepository()
    val authRepo = OfflineAuthRepository()
    val smsUnread = MutableStateFlow(0)
    val notifyUnread = MutableStateFlow(0)
    val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
    val threadListRepo = OfflineThreadListRepository()
    val searchRepo = OfflineSearchRepository()
    val detailRepo = VU37ThreadDetailRepo()
    val hostViewModel = NextAppHostViewModel(settingsRepo, detailRepo)
    val forumViewModel = ForumViewModel(
        threadListRepo,
        searchRepo,
        settingsRepo,
        authRepo,
        gateway,
        todayProvider = { LocalDate.of(2026, 11, 25) },
    )
    val createdDetailVms = mutableListOf<ThreadDetailViewModel>()

    val vmFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
            modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
            modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
            modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                ThreadDetailViewModel(detailRepo, gateway).also { createdDetailVms.add(it) } as T
            modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                QuickReplyViewModel(FakePostRepository(), authRepo) as T
            else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
        }
    }

    val parentOwner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
        override val viewModelStore: ViewModelStore = ViewModelStore()
        override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
    }

    fun ownerFor(hostVm: NextAppHostViewModel): ViewModelStoreOwner {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                    ThreadDetailViewModel(detailRepo, gateway).also { createdDetailVms.add(it) } as T
                modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                    QuickReplyViewModel(FakePostRepository(), authRepo) as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }
        return object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = factory
        }
    }

    @Composable
    fun RenderRoot() {
        ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
            CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                NextAppRoot(
                    settingsFlow = settingsRepo.settings,
                    currentAccountFlow = authRepo.currentAccount,
                    smsUnreadCountFlow = smsUnread.asStateFlow(),
                    notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                    imageLoader = OfflineTestImageLoader,
                    messagesPaneRenderer = VU37MessagesRenderer,
                    settingsProfilePaneRenderer = VU37ProfileRenderer,
                    externalLinkOpener = ExternalLinkOpener { false },
                    hostViewModel = hostViewModel,
                    forumViewModel = forumViewModel,
                )
            }
        }
    }
}

/** 短消息对话替身：给满栈推短消息探针一个唯一位移采样点。 */
internal object VU37MessagesRenderer : net.jejer.hipda.feature.common.MessagesPaneRenderer {
    @Composable
    override fun ListContent(
        entry: net.jejer.hipda.ui.shell.ShellSidebarEntry,
        isSidebar: Boolean,
        showBack: Boolean,
        onBack: (() -> Unit)?,
        selectedConversationUid: String?,
        onSelectMessageEntry: (net.jejer.hipda.ui.shell.ShellSidebarEntry) -> Unit,
        onOpenConversation: (SmsConversationArgs) -> Unit,
        onOpenThread: (ThreadNavArgs) -> Unit,
        onOpenUserProfile: (uid: String, username: String, openThreadsTab: Boolean) -> Unit,
        onOpenLogin: () -> Unit,
        contentPadding: PaddingValues,
        listState: LazyListState,
    ) = Unit

    @Composable
    override fun ConversationContent(
        args: SmsConversationArgs,
        showBack: Boolean,
        onBack: () -> Unit,
        onOpenUserProfile: (uid: String, username: String, openThreadsTab: Boolean) -> Unit,
        onOpenLogin: () -> Unit,
        contentPadding: PaddingValues,
    ) {
        Column(Modifier.fillMaxSize()) { Text("短消息:${args.uid}") }
    }
}

/** 资料页替身：提供「TA 的帖子」入口，验证资料 → TA 的帖子 → 帖子 的下钻接线。 */
internal object VU37ProfileRenderer : SettingsProfilePaneRenderer {
    var capturedController: MultiPaneSnackbarController? = null

    @Composable
    override fun SettingsGroupsContent(
        selectedGroup: SettingsGroup,
        isSidebar: Boolean,
        showBack: Boolean,
        onBack: (() -> Unit)?,
        onSelectGroup: (SettingsGroup) -> Unit,
        contentPadding: PaddingValues,
        listState: LazyListState,
    ) = Unit

    @Composable
    override fun SettingsDetailContent(
        group: SettingsGroup,
        showBack: Boolean,
        onBack: (() -> Unit)?,
        externalLinkOpener: ExternalLinkOpener,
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
        val paneController = net.jejer.hipda.feature.common.LocalPaneSnackbarController.current as? MultiPaneSnackbarController
        androidx.compose.runtime.SideEffect { capturedController = paneController }
        Column(Modifier.fillMaxSize()) {
            Text("资料:$username")
            TextButton(onClick = { onOpenThread(ThreadNavArgs(tid = "1002", title = "TA 的帖子", fid = 2)) }) {
                Text("TA 的帖子")
            }
            TextButton(onClick = onBack) { Text("资料返回") }
        }
    }
}

/** 探针专用详情数据源：楼层正文可注入帖内链接，并可对解析加闸门。 */
internal class VU37ThreadDetailRepo : ThreadDetailRepository {
    var linkUrl: (tid: String, floor: Int) -> String? = { _, _ -> null }
    var postGate: CompletableDeferred<Unit>? = null
    var lastPageGate: CompletableDeferred<Unit>? = null
    var pageGate: CompletableDeferred<Unit>? = null

    override suspend fun loadPage(
        tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority,
    ): ThreadDetailLoadResult {
        if (page > 1) pageGate?.await()
        val floors = (1..25).map { i ->
            val url = linkUrl(tid, i)
            val blocks = if (url != null) {
                listOf(ContentBlock.Text(listOf(InlineSpan.Link(label = floorLinkLabel(tid, i), url = url))))
            } else {
                listOf(ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $i 楼正文内容，用于验证下钻返回。"))))
            }
            PostFloor(
                postId = floorPostId(tid, i), floor = i, page = page, uid = "${1000 + i}", author = "楼层作者$i",
                avatarUrl = null, timePost = "2026-11-25 10:${i.toString().padStart(2, '0')}", isWarned = false,
                postStatus = null, signature = null, poll = null, blocks = blocks,
            )
        }
        return ThreadDetailLoadResult.Success(
            page = ThreadDetailPage(tid, 2, "测试帖子标题 $tid", page, 3, floors, 30, probePageMeta(), true),
            filter = filter,
            forumName = forumName,
            threadAuthorId = floors.first().uid,
        )
    }

    override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult {
        lastPageGate?.await()
        return loadPage(tid, 3, ThreadDetailFilter.All, recordHistory, forumName, priority)
    }

    override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult {
        postGate?.await()
        val resolvedTid = tid ?: pid.dropLast(2)
        return loadPage(resolvedTid, 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
    }

    override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null

    override suspend fun saveReadingPosition(
        tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?,
    ) = Unit

    override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
        floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, false) } }

    override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)

    override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?) =
        floors.map { ThreadDetailFloorItem(it, false) }

    override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors

    override suspend fun submitPollVote(
        fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority,
    ): PollVoteResult = throw UnsupportedOperationException()
}

private fun probePageMeta(): DiscuzPageMeta = DiscuzPageMeta(
    session = DiscuzSessionInfo(isLoggedIn = true, uid = "42", username = "HiUser"),
    formhash = "abc12345",
    errorMessage = null,
    promptCounts = PromptCounts(),
)
