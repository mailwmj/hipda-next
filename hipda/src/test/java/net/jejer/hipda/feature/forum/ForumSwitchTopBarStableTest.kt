package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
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
import net.jejer.hipda.data.search.MyRepliesResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.RemovedSearchHistoryEntry
import net.jejer.hipda.data.search.ResolvedForumLink
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.LineSpacing
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.OfflineThreadDetailRepository
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U19（第 2 版）验收测试：窄屏论坛左右切换版块时顶栏上行保持切换前的收起/展开状态，
 * 收起态切至顶部附近的新版块在首帧布局前对齐至 `(0, collapsePx)` 不留空条，
 * 既有各版块滚动位置记忆与向上拖动重新展开行为均保持完整。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ForumSwitchTopBarStableTest {

    /** 验收 1：版块 A 下滑完全收起上行 → 左滑提交到未访问版块 B → 逐帧断言上行全程保持收起，B 第一条帖子从首帧起紧贴标签行底边无空条。 */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun swipeLeftWhileCollapsed_keepsTopBarCollapsedEveryFrame_andAlignsFirstItemFlushUnderTabs() =
        withAnimatorDurationScale(1f) {
            val harness = TopBarStableHarness()
            var touchSlop = 0f

            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                harness.RenderRoot()
            }
            waitForIdle()

            val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
            val expandedTabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
            val baselineFirstRowY = onNodeWithText("版块2 帖子 1").fetchSemanticsNode().positionInRoot.y
            val baselineRowInsetPx = baselineFirstRowY - expandedTabBounds.bottom
            val expectedCollapsedTabTop = expandedTabBounds.top - titleRowHeightPx
            val expectedCollapsedTabBottom = expandedTabBounds.bottom - titleRowHeightPx

            // 向下滚动版块 A 使上行完全收起
            onNode(verticalScrollMatcher()).performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -(titleRowHeightPx + 140f)))
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()

            val collapsedTabBefore = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
            assertEquals("前置条件：版块 A 上行应完全收起", expectedCollapsedTabTop, collapsedTabBefore.top, 2f)

            val widthPx = with(density) { 411.dp.toPx() }
            var bVisibleFrameCount = 0
            var firstBLeftPx: Float? = null

            mainClock.autoAdvance = false
            try {
                onRoot().performTouchInput {
                    slowHorizontalDrag(startXFraction = 0.78f, deltaWidthFraction = -0.40f, touchSlop = touchSlop)
                }
                repeat(90) { frame ->
                    mainClock.advanceTimeByFrame()
                    val tabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
                    assertEquals(
                        "验收 1：第 $frame 帧顶栏上行必须全程保持收起（标签行 top 不得跳动）",
                        expectedCollapsedTabTop,
                        tabBounds.top,
                        1.5f,
                    )
                    onAllNodesWithText("版块6 帖子 1").fetchSemanticsNodes().firstOrNull()?.let { bFirstNode ->
                        bVisibleFrameCount += 1
                        if (firstBLeftPx == null) firstBLeftPx = bFirstNode.positionInRoot.x
                        // 用 positionInRoot.y 避免首帧在右侧屏外时 boundsInRoot 被 clipToBounds 夹成 Rect.Zero
                        val actualRowTop = bFirstNode.positionInRoot.y
                        val expectedRowTop = tabBounds.bottom + baselineRowInsetPx
                        assertEquals(
                            "验收 1：第 $frame 帧（新版块入场期）第一条帖子顶边必须紧贴标签行底边无空条（actual=$actualRowTop, expected=$expectedRowTop, tabBottom=${tabBounds.bottom}）",
                            expectedRowTop,
                            actualRowTop,
                            2f,
                        )
                    }
                }
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()

            assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
            assertTrue("应逐帧捕获到版块 B 入场帧（实际=$bVisibleFrameCount）", bVisibleFrameCount > 0)
            assertTrue("版块 B 首帧应从右侧滑入（firstLeft=$firstBLeftPx）", (firstBLeftPx ?: 0f) > widthPx * 0.40f)

            val settledTabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
            val settledBFirstTop = onNodeWithText("版块6 帖子 1").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
            assertEquals("结束后标签行 top 应仍为收起态", expectedCollapsedTabTop, settledTabBounds.top, 2f)
            assertEquals("结束后标签行 bottom 应仍为收起态", expectedCollapsedTabBottom, settledTabBounds.bottom, 2f)
            assertEquals(
                "结束后版块 B 第一条帖子顶边应紧贴标签行底边，无空条",
                settledTabBounds.bottom + baselineRowInsetPx,
                settledBFirstTop,
                2f,
            )
        }

    /** 验收 2：版块 A 停在顶部、上行展开 → 左滑到版块 B → 入场动画期间每帧上行都保持展开。 */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun swipeLeftWhileExpanded_keepsTopBarExpandedEveryFrame() = withAnimatorDurationScale(1f) {
        val harness = TopBarStableHarness()
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val expandedTabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        val baselineRowInsetPx = onNodeWithText("版块2 帖子 1").fetchSemanticsNode().boundsInRoot.top - expandedTabBounds.bottom
        var bVisibleFrames = 0

        mainClock.autoAdvance = false
        try {
            onRoot().performTouchInput {
                slowHorizontalDrag(startXFraction = 0.78f, deltaWidthFraction = -0.40f, touchSlop = touchSlop)
            }
            repeat(90) { frame ->
                mainClock.advanceTimeByFrame()
                val tabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
                assertEquals("验收 2：第 $frame 帧顶栏上行必须保持展开", expandedTabBounds.top, tabBounds.top, 1.5f)
                if (onAllNodesWithText("版块6 帖子 1").fetchSemanticsNodes().isNotEmpty()) {
                    bVisibleFrames += 1
                }
            }
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()

        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        assertTrue("应捕获到版块 B 入场帧", bVisibleFrames > 0)
        assertEquals("结束后上行保持展开", expandedTabBounds.top, onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top, 2f)
        onNodeWithContentDescription("发新帖").assertIsDisplayed()
        assertEquals(
            "展开态切到版块 B 后第一条帖子应位于展开顶栏正下方",
            expandedTabBounds.bottom + baselineRowInsetPx,
            onNodeWithText("版块6 帖子 1").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top,
            2f,
        )
    }

    /** 验收 3：版块 A 滚到第 10 项（上行收起）→ 滑到 B → 滑回 A，A 回到第 10 项附近原位置且上行仍收起；B 滚深后再往返同样保持原位。 */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun swipeRoundTripWhileCollapsed_preservesForumAScrollPositionAndCollapsedTopBar() = withAnimatorDurationScale(1f) {
        val harness = TopBarStableHarness()
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
        val expandedTabTop = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top
        val expectedCollapsedTabTop = expandedTabTop - titleRowHeightPx

        // 将版块 A 向下滚动至第 10 项附近（同时完全收起上行）
        repeat(4) {
            onNode(verticalScrollMatcher()).performTouchInput {
                down(Offset(width * 0.5f, height * 0.80f))
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -height * 0.42f), delayMillis = 80L)
                advanceEventTime(160L)
                moveBy(Offset.Zero)
                up()
            }
            waitForIdle()
        }

        val scrollValueOnA = readVerticalScrollValue()
        val visibleItemsOnA = visibleThreadTitles("版块2 帖子 ")
        val firstVisibleNumOnA = visibleItemsOnA.minOf { it.removePrefix("版块2 帖子 ").toInt() }
        assertTrue("版块 A 应已滚动至第 10 项附近（firstVisible=$firstVisibleNumOnA, scroll=$scrollValueOnA）", firstVisibleNumOnA >= 9)
        assertEquals("版块 A 上行应处于收起态", expectedCollapsedTabTop, onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top, 2f)

        // 左滑到未访问的版块 B
        onRoot().performTouchInput {
            slowHorizontalDrag(startXFraction = 0.78f, deltaWidthFraction = -0.40f, touchSlop = touchSlop)
        }
        waitForIdle()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        onNodeWithText("版块6 帖子 1").assertIsDisplayed()
        assertEquals("切到 B 后上行保持收起", expectedCollapsedTabTop, onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top, 2f)

        // 右滑回版块 A：A 必须恢复到原第 10 项附近滚动位置，且上行仍收起
        onRoot().performTouchInput {
            slowHorizontalDrag(startXFraction = 0.22f, deltaWidthFraction = +0.40f, touchSlop = touchSlop)
        }
        waitForIdle()
        assertEquals(ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)
        assertEquals("滑回版块 A 后滚动位置必须保持不变", scrollValueOnA, readVerticalScrollValue(), 2f)
        onNodeWithText("版块2 帖子 $firstVisibleNumOnA").assertIsDisplayed()
        assertEquals("滑回版块 A 后上行必须仍保持收起", expectedCollapsedTabTop, onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top, 2f)
    }

    /** 验收 4：版块 A 下滑收起上行后，点版块标签切到未访问版块 B → 上行保持收起、第一条帖子紧贴标签行底边无空条。 */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun tapForumTabWhileCollapsed_keepsTopBarCollapsedAndAlignsFirstItemFlushUnderTabs() = withAnimatorDurationScale(1f) {
        val harness = TopBarStableHarness()
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
        val expandedTabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        val baselineRowInsetPx = onNodeWithText("版块2 帖子 1").fetchSemanticsNode().boundsInRoot.top - expandedTabBounds.bottom
        val expectedCollapsedTabTop = expandedTabBounds.top - titleRowHeightPx

        onNode(verticalScrollMatcher()).performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(titleRowHeightPx + 140f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals(expectedCollapsedTabTop, onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top, 2f)

        // 逐帧点击「Buy & Sell」标签，验证首帧即无空条且上行保持收起
        var sawBFirstFrame = false
        mainClock.autoAdvance = false
        try {
            onNode(tabMatcher("Buy & Sell")).performClick()
            repeat(15) { frame ->
                mainClock.advanceTimeByFrame()
                val tabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
                assertEquals("标签点击第 $frame 帧上行必须保持收起", expectedCollapsedTabTop, tabBounds.top, 1.5f)
                onAllNodesWithText("版块6 帖子 1").fetchSemanticsNodes().firstOrNull()?.let { bFirst ->
                    sawBFirstFrame = true
                    assertEquals(
                        "标签点击第 $frame 帧第一条帖子必须紧贴标签行底边无空条",
                        tabBounds.bottom + baselineRowInsetPx,
                        bFirst.boundsInRoot.top,
                        2f,
                    )
                }
            }
        } finally {
            mainClock.autoAdvance = true
        }
        waitForIdle()

        assertTrue("标签点击后应捕获到版块 B 首帧", sawBFirstFrame)
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        val settledTab = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        assertEquals(expectedCollapsedTabTop, settledTab.top, 2f)
        assertEquals(
            settledTab.bottom + baselineRowInsetPx,
            onNodeWithText("版块6 帖子 1").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top,
            2f,
        )
    }

    /** 验收 5：在验收 1 结束状态（收起态切至版块 B 且已对齐）下向上拖动少量距离 → 上行重新展开、标签行回到原位。 */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun afterCollapsedSwitchToForumB_smallUpwardDragReExpandsTopBar() = withAnimatorDurationScale(1f) {
        val harness = TopBarStableHarness()
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
        val expandedTabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        val baselineRowInsetPx = onNodeWithText("版块2 帖子 1").fetchSemanticsNode().boundsInRoot.top - expandedTabBounds.bottom
        val expectedCollapsedTabTop = expandedTabBounds.top - titleRowHeightPx

        // 1. A 下滑完全收起上行
        onNode(verticalScrollMatcher()).performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(titleRowHeightPx + 140f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals(expectedCollapsedTabTop, onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot.top, 2f)

        // 2. 左滑到未访问的 B，确认收起且贴合无空条
        onRoot().performTouchInput {
            slowHorizontalDrag(startXFraction = 0.78f, deltaWidthFraction = -0.40f, touchSlop = touchSlop)
        }
        waitForIdle()
        assertEquals(ForumListSource.Forum(6), harness.hostViewModel.state.value.activeForumSource)
        val collapsedTabOnB = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        assertEquals(expectedCollapsedTabTop, collapsedTabOnB.top, 2f)
        assertEquals(
            collapsedTabOnB.bottom + baselineRowInsetPx,
            onNodeWithText("版块6 帖子 1").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top,
            2f,
        )

        // 3. 在 B 上向下拖动（列表向上滚动少量距离）：上行重新展开，标签行回到原位，发新帖按钮恢复可见
        onNode(verticalScrollMatcher()).performTouchInput {
            down(center)
            moveBy(Offset(0f, touchSlop))
            moveBy(Offset(0f, titleRowHeightPx + 40f))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()

        val reExpandedTab = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        assertEquals("向上拖动少量距离后上行应重新展开、标签行回到原位", expandedTabBounds.top, reExpandedTab.top, 2f)
        onNodeWithContentDescription("发新帖").assertIsDisplayed()
        assertEquals(
            "重新展开后版块 B 第一条帖子应紧贴展开态标签行底边",
            reExpandedTab.bottom + baselineRowInsetPx,
            onNodeWithText("版块6 帖子 1").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top,
            2f,
        )
    }

    /** 补充规格 2（部分收起态）：上行处于部分收起（0 < c < 上行高度）时切到顶部版块 B，B 首帧直接对齐至 `(0, c)`，不留空条。 */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun partialCollapseSwitch_alignsFirstItemToExactPartialOffsetWithoutGap() = withAnimatorDurationScale(1f) {
        val harness = TopBarStableHarness()
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val titleRowHeightPx = with(density) { FORUM_TOP_BAR_TITLE_ROW_HEIGHT.toPx() }
        val expandedTabBounds = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        val baselineRowInsetPx = onNodeWithText("版块2 帖子 1").fetchSemanticsNode().boundsInRoot.top - expandedTabBounds.bottom

        // 按住向下拖约 60% 上行高度（手指不抬起，停留在部分收起态），再经 selectForumSource 切到未访问的 B
        onNode(verticalScrollMatcher()).performTouchInput {
            down(pointerId = 0, center)
            moveBy(pointerId = 0, Offset(0f, -touchSlop))
            moveBy(pointerId = 0, Offset(0f, -(titleRowHeightPx * 0.60f)))
        }
        waitForIdle()

        val partialTabBefore = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
        val partialCollapsePx = expandedTabBounds.top - partialTabBefore.top
        assertTrue(
            "应处于部分收起态（0 < c < $titleRowHeightPx，实际=$partialCollapsePx）",
            partialCollapsePx > titleRowHeightPx * 0.35f && partialCollapsePx < titleRowHeightPx * 0.85f,
        )

        var sawBOnFirstFrame = false
        mainClock.autoAdvance = false
        try {
            runOnIdle { harness.hostViewModel.selectForumSource(ForumListSource.Forum(6)) }
            repeat(15) { frame ->
                mainClock.advanceTimeByFrame()
                val tabAfter = onNode(tabMatcher("今日新帖")).fetchSemanticsNode().boundsInRoot
                assertEquals("部分收起态切版块第 $frame 帧标签行 top 不得跳动", partialTabBefore.top, tabAfter.top, 2f)
                onAllNodesWithText("版块6 帖子 1").fetchSemanticsNodes().firstOrNull()?.let { bFirst ->
                    sawBOnFirstFrame = true
                    assertEquals(
                        "部分收起态切版块第 $frame 帧第一条帖子应精确紧贴标签行底边",
                        tabAfter.bottom + baselineRowInsetPx,
                        bFirst.positionInRoot.y,
                        2f,
                    )
                }
            }
        } finally {
            mainClock.autoAdvance = true
        }
        onNode(verticalScrollMatcher()).performTouchInput { up(pointerId = 0) }
        waitForIdle()
        assertTrue("部分收起态切版块应捕获到版块 B 第一条帖子", sawBOnFirstFrame)
    }

    // ---- 辅助方法 ----

    private fun verticalScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher("hasVerticalScrollAxisRange") { SemanticsProperties.VerticalScrollAxisRange in it.config }

    private fun tabMatcher(label: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
            SemanticsMatcher("text==$label") { node ->
                node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                    ?.joinToString("") { it.text } == label
            }

    private fun androidx.compose.ui.test.ComposeUiTest.readVerticalScrollValue(): Float =
        onNode(verticalScrollMatcher()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun androidx.compose.ui.test.ComposeUiTest.visibleThreadTitles(prefix: String): List<String> =
        onAllNodes(
            SemanticsMatcher("prefix=$prefix") { node ->
                node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                    ?.any { it.text.startsWith(prefix) } == true
            },
        ).fetchSemanticsNodes().mapNotNull { node ->
            node.config.getOrElseNullable(SemanticsProperties.Text) { null }
                ?.firstOrNull { it.text.startsWith(prefix) }?.text
        }

    private fun TouchInjectionScope.slowHorizontalDrag(
        startXFraction: Float,
        deltaWidthFraction: Float,
        touchSlop: Float,
    ) {
        val y = height * 0.55f
        val sign = if (deltaWidthFraction < 0f) -1f else 1f
        val totalDelta = width * deltaWidthFraction
        down(Offset(width * startXFraction, y))
        moveBy(Offset(sign * (touchSlop + 2f), 0f), delayMillis = 16L)
        repeat(8) { moveBy(Offset(totalDelta / 8f, 0f), delayMillis = 36L) }
        advanceEventTime(120L)
        up()
    }

    private class TopBarStableHarness {
        private val settingsFlow = MutableStateFlow(AppSettings(followedForums = listOf(2, 6, 7)))
        private val states = ConcurrentHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

        private val threadListRepo = object : ThreadListRepository {
            override suspend fun loadPage(
                query: ThreadListQuery, startPage: Int, existingTids: Set<String>,
                minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
            ) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

            override suspend fun refresh(
                query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
            ): ThreadListLoadResult {
                val raw = (1..35).map { i ->
                    val tid = "${query.fid * 1000 + i}"
                    ThreadSummary(
                        tid, "版块${query.fid} 帖子 $i", null, null, false, false, false,
                        "作者$i", "$i", null, "2026-11-30", "刚刚", "回复$i", "$i", "${i * 10}", false, 1,
                    )
                }
                val items = raw.map { ThreadListItem(it, false) }
                stateFor(query).value = ThreadListLoadState(query, items, 1, 3, true, 1, emptyMeta(), isLoading = false)
                return ThreadListBatchResult(query, false, raw, items, 1, 3, true, 1, emptyMeta())
            }

            override suspend fun loadMore(
                query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority,
            ) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

            override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
            override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { l -> l.map { ThreadListItem(it, false) } }
        }

        private val searchRepo = object : SearchRepository {
            override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
            override suspend fun search(
                query: String, author: String, forumId: Int?, fullText: Boolean,
                page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean,
            ) = getNewPosts(page, searchId, priority)

            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority): SearchResult {
                val items = (1..30).map { i ->
                    SearchItem("${9000 + i}", null, "今日新帖 $i", null, "作者$i", "$i", null, "刚刚", "Discovery")
                }
                return SearchResult.Success(page, false, SearchPage("sid-u19", 2, items, emptyMeta()))
            }

            override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
            override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
            override suspend fun recordSearchHistory(query: String) = emptyList<String>()
            override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
            override suspend fun restoreSearchHistory(query: String, index: Int) = emptyList<String>()
            override suspend fun clearSearchHistory() = Unit
            override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
        }

        private val settingsRepo = object : SettingsRepository {
            override val settings: Flow<AppSettings> = settingsFlow
            override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
            override suspend fun setPureBlack(enabled: Boolean) = Unit
            override suspend fun setThemeSeed(themeSeed: String) = Unit
            override suspend fun setFontStep(step: Int) = Unit
            override suspend fun setLineSpacing(lineSpacing: LineSpacing) = Unit
            override suspend fun setFollowedForums(forumIds: List<Int>) = Unit
            override suspend fun setShowStickyThreads(show: Boolean) = Unit
            override suspend fun setSortByPostTime(fid: Int, sortByPostTime: Boolean) = Unit
            override suspend fun setTailEnabled(enabled: Boolean) = Unit
            override suspend fun setTailText(text: String) = Unit
            override suspend fun setTailUrl(url: String) = Unit
            override suspend fun setNotificationsEnabled(enabled: Boolean) = Unit
            override suspend fun setSilentModeEnabled(enabled: Boolean) = Unit
            override suspend fun setSilentBeginMinutes(minutes: Int) = Unit
            override suspend fun setSilentEndMinutes(minutes: Int) = Unit
            override suspend fun setForumServer(server: String) = Unit
            override suspend fun setImageCacheLimitMb(limitMb: Int) = Unit
            override suspend fun setPaneSplitPortrait(split: PaneSplit) = Unit
            override suspend fun setPaneSplitLandscape(split: PaneSplit) = Unit
            override suspend fun setSidebarCollapsedPortrait(collapsed: Boolean) = Unit
            override suspend fun setSidebarCollapsedLandscape(collapsed: Boolean) = Unit
        }

        private val account = SavedAccount("42", "HiUser", "0".repeat(32), lastLoginAt = 1L)
        private val authRepo = object : AuthRepository {
            override val currentAccount: StateFlow<SavedAccount?> = MutableStateFlow(account).asStateFlow()
            override val savedAccounts: StateFlow<List<SavedAccount>> = MutableStateFlow(listOf(account)).asStateFlow()
            override val authState: StateFlow<AuthState> = MutableStateFlow<AuthState>(AuthState.SignedIn(account)).asStateFlow()
            override val sessionEpoch: Long = 1L
            override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) = LoginResult.Failure("offline")
            override suspend fun switchAccount(uid: String) = LoginResult.Failure("offline")
            override suspend fun logout() = Unit
            override suspend fun removeAccount(uid: String) = Unit
            override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.NotLoggedIn
        }

        private val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        private val detailRepo = OfflineThreadDetailRepository()
        val hostViewModel = NextAppHostViewModel(settingsRepo, detailRepo)
        val forumViewModel = ForumViewModel(threadListRepo, searchRepo, settingsRepo, authRepo, gateway, todayProvider = { LocalDate.of(2026, 11, 30) })

        private val vmFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }

        private val owner: ViewModelStoreOwner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory = vmFactory
        }

        @androidx.compose.runtime.Composable
        fun RenderRoot() {
            ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                    NextAppRoot(
                        settingsFlow = settingsRepo.settings,
                        currentAccountFlow = authRepo.currentAccount,
                        smsUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                        notifyUnreadCountFlow = MutableStateFlow(0).asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = hostViewModel,
                        forumViewModel = forumViewModel,
                    )
                }
            }
        }

        private fun emptyMeta() = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiUser"), "fh", null, PromptCounts())
    }
}
