package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.R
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
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.threadlist.DefaultThreadListRepository
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.app.MultiPaneResizableWindowHost
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.OfflineAuthRepository
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.OfflineThreadDetailRepository
import net.jejer.hipda.feature.app.RecordingSettingsRepository
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.ForumReselectCommand
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * U27 独立验证探针（顶栏 160–260dp 全矩阵扫描、折叠临界点、Buy & Sell「更多→分类」筛选面板与单批请求验证）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class U27ForumTopBarNarrowVerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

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

    /**
     * 探针 4a：160–260dp 每 10dp × (Buy & Sell / Discovery 普通版块) × (无/有侧栏按钮) × (16sp / 30sp) 共 88 组合，
     * 叠加大字体缩放 1.3× 复测关键窄宽度：全部按钮不重叠、不裁切、触控区 >= 48dp、在顶栏边界内；
     * 折入「更多」的阈值精确且首项为「分类」（未筛选绝不显示「全部」）。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4a_topBarSweep_160to260Step10_all88MatrixConfigs_noOverlapNoClipping() {
        val res = ApplicationProvider.getApplicationContext<Application>().resources
        val cdSidebar = res.getString(R.string.shell_sidebar_expand)
        val cdFilter = res.getString(R.string.forum_action_filter_type)
        val cdNew = res.getString(R.string.forum_action_new_thread)
        val cdMore = res.getString(R.string.forum_action_more)
        val labelAll = res.getString(R.string.forum_bs_type_all)
        val labelSortReply = res.getString(R.string.forum_sort_by_reply)

        var widthDpState by mutableIntStateOf(160)
        var sourceState by mutableStateOf<ForumListSource>(ForumListSource.Forum(BUY_AND_SELL_FID))
        var withSidebarState by mutableStateOf(false)
        var fontStepState by mutableStateOf(HiFontSizeStep.STEP_3)
        var fontScaleState by mutableStateOf(1.0f)
        var selectedTypeIdState by mutableStateOf<String?>(null)

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = fontScaleState),
            ) {
                HiTheme(fontSizeStep = fontStepState) {
                    val src = sourceState
                    val title = if (src == ForumListSource.Forum(BUY_AND_SELL_FID)) "Buy & Sell" else "Discovery"
                    Box(Modifier.width(widthDpState.dp).testTag("topbar_container")) {
                        ForumTopBar(
                            title = title,
                            source = src,
                            followedForums = listOf(2, 6, 7),
                            sortByPostTime = false,
                            showForumTabs = false,
                            glassState = null,
                            isScrolled = { false },
                            scrollState = rememberForumTopBarScrollState(collapsible = false),
                            onSelectSource = {},
                            onNewThreadClick = {},
                            onSelectSortByPostTime = {},
                            onManageForumsClick = {},
                            onOpenSidebar = if (withSidebarState) ({}) else null,
                            selectedTypeId = selectedTypeIdState,
                            onSelectTypeId = { selectedTypeIdState = it },
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        fun assertGeometryClean(tag: String, expectFilterButtonInBar: Boolean) {
            val containerBounds = composeRule.onNodeWithTag("topbar_container").fetchSemanticsNode().boundsInRoot
            val expectedTouchPx = with(composeRule.density) { 48.dp.toPx() }
            val titleText = if (sourceState == ForumListSource.Forum(BUY_AND_SELL_FID)) "Buy & Sell" else "Discovery"
            val titleNode = composeRule.onNodeWithText(titleText).fetchSemanticsNode()
            val titleBounds = titleNode.boundsInRoot

            val sidebarNodes = composeRule.onAllNodesWithContentDescription(cdSidebar).fetchSemanticsNodes()
            val filterNodes = composeRule.onAllNodesWithContentDescription(cdFilter).fetchSemanticsNodes()
            val newNodes = composeRule.onAllNodesWithContentDescription(cdNew).fetchSemanticsNodes()
            val moreNodes = composeRule.onAllNodesWithContentDescription(cdMore).fetchSemanticsNodes()

            assertEquals("$tag 侧栏按钮数量", if (withSidebarState) 1 else 0, sidebarNodes.size)
            assertEquals("$tag 顶栏分类按钮数量", if (expectFilterButtonInBar) 1 else 0, filterNodes.size)
            assertEquals("$tag 发新帖按钮数量", 1, newNodes.size)
            assertEquals("$tag 更多按钮数量", 1, moreNodes.size)

            val allButtons = buildList {
                sidebarNodes.forEach { add("sidebar" to it.boundsInRoot) }
                filterNodes.forEach { add("filter" to it.boundsInRoot) }
                newNodes.forEach { add("new" to it.boundsInRoot) }
                moreNodes.forEach { add("more" to it.boundsInRoot) }
            }.sortedBy { it.second.left }

            // 1. 每个按钮都必须在顶栏边界内且触控区 >= 48dp
            allButtons.forEach { (name, b) ->
                assertTrue("$tag 按钮 $name 宽度(${b.width}) < 48dp($expectedTouchPx)", b.width >= expectedTouchPx - 1f)
                assertTrue("$tag 按钮 $name 高度(${b.height}) < 48dp($expectedTouchPx)", b.height >= expectedTouchPx - 1f)
                assertTrue("$tag 按钮 $name 左越界(${b.left} < ${containerBounds.left})", b.left >= containerBounds.left - 0.5f)
                assertTrue("$tag 按钮 $name 右越界(${b.right} > ${containerBounds.right})", b.right <= containerBounds.right + 0.5f)
                assertTrue("$tag 按钮 $name 上越界(${b.top} < ${containerBounds.top})", b.top >= containerBounds.top - 0.5f)
                assertTrue("$tag 按钮 $name 下越界(${b.bottom} > ${containerBounds.bottom})", b.bottom <= containerBounds.bottom + 0.5f)
            }

            // 2. 按钮之间两两不得重叠
            for (i in 0 until allButtons.lastIndex) {
                val (n1, b1) = allButtons[i]
                val (n2, b2) = allButtons[i + 1]
                assertTrue("$tag 按钮 $n1(${b1.right}) 与 $n2(${b2.left}) 发生重叠", b1.right <= b2.left + 0.5f)
            }

            // 3. 标题在顶栏边界内、宽度 > 0、不与任何按钮重叠
            assertTrue("$tag 标题宽度应大于 0，实际=${titleBounds.width}", titleBounds.width > 0.5f)
            assertTrue("$tag 标题左越界", titleBounds.left >= containerBounds.left - 0.5f)
            assertTrue("$tag 标题右越界(${titleBounds.right} > ${containerBounds.right})", titleBounds.right <= containerBounds.right + 0.5f)
            allButtons.forEach { (name, b) ->
                val disjointX = titleBounds.right <= b.left + 0.5f || b.right <= titleBounds.left + 0.5f
                assertTrue("$tag 标题($titleBounds)与按钮 $name($b) 重叠", disjointX)
            }
        }

        var combinations = 0
        for (w in 160..260 step 10) {
            for (isBs in listOf(true, false)) {
                for (hasSidebar in listOf(false, true)) {
                    for (step in listOf(HiFontSizeStep.STEP_3, HiFontSizeStep.STEP_10)) {
                        combinations++
                        widthDpState = w
                        sourceState = if (isBs) ForumListSource.Forum(BUY_AND_SELL_FID) else ForumListSource.Forum(2)
                        withSidebarState = hasSidebar
                        fontStepState = step
                        fontScaleState = 1.0f
                        composeRule.waitForIdle()

                        val collapseThreshold = if (hasSidebar) 248 else 212
                        val expectFilterInBar = isBs && w >= collapseThreshold
                        assertGeometryClean("w=${w}_bs=${isBs}_sb=${hasSidebar}_sp=${step.baseSp.toInt()}", expectFilterInBar)
                    }
                }
            }
        }
        assertEquals(88, combinations)

        // 叠加大系统字体缩放 1.3× 复测关键档位（160, 200, 210, 220, 240, 250, 260）
        fontScaleState = 1.3f
        fontStepState = HiFontSizeStep.STEP_10
        for (w in listOf(160, 200, 210, 220, 240, 250, 260)) {
            for (hasSidebar in listOf(false, true)) {
                widthDpState = w
                sourceState = ForumListSource.Forum(BUY_AND_SELL_FID)
                withSidebarState = hasSidebar
                composeRule.waitForIdle()
                val threshold = if (hasSidebar) 248 else 212
                assertGeometryClean("scale1.3_w=${w}_sb=$hasSidebar", w >= threshold)
            }
        }

        // 验证「更多」菜单内容规则：
        // - 折叠态未筛选显示「分类」（绝不是「全部」），已筛选显示「分类 · 手机」，且排在菜单第一项；
        // - 展开态（>= 阈值）与普通版块，「更多」里不含「分类」。
        fontScaleState = 1.0f
        fontStepState = HiFontSizeStep.STEP_3
        widthDpState = 160
        withSidebarState = false
        sourceState = ForumListSource.Forum(BUY_AND_SELL_FID)
        selectedTypeIdState = null
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription(cdMore).performClick()
        composeRule.waitForIdle()
        val filterItemTop = composeRule.onNodeWithText(cdFilter).fetchSemanticsNode().boundsInRoot.top
        val sortReplyTop = composeRule.onNodeWithText(labelSortReply).fetchSemanticsNode().boundsInRoot.top
        assertTrue("「分类」必须在「更多」菜单第一项", filterItemTop < sortReplyTop)
        assertEquals("未筛选不得显示「全部」", 0, composeRule.onAllNodesWithText(labelAll).fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithText("$cdFilter · $labelAll").fetchSemanticsNodes().size)
        // 关闭菜单
        composeRule.onNodeWithText(labelSortReply).performClick()
        composeRule.waitForIdle()

        // 切换到已筛选「手机」("1") -> 显示「分类 · 手机」
        selectedTypeIdState = "1"
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(cdMore).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("$cdFilter · ${res.getString(R.string.forum_bs_type_phone)}").assertIsDisplayed()
        composeRule.onNodeWithText(labelSortReply).performClick()
        composeRule.waitForIdle()

        // 宽度足够（220dp 无侧栏 >= 212dp）时，「更多」内不得出现「分类」
        widthDpState = 220
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(cdFilter).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(cdMore).performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText(cdFilter, substring = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithText(labelSortReply).performClick()
        composeRule.waitForIdle()

        // 普通版块（fid=2）160dp 下「更多」也不含「分类」
        sourceState = ForumListSource.Forum(2)
        widthDpState = 160
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(cdMore).performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithText(cdFilter, substring = true).fetchSemanticsNodes().size)
    }

    /**
     * 探针 4b：精确测量阈值边界 211 vs 212dp（无侧栏）与 247 vs 248dp（有侧栏）。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4b_exactCollapseThresholds_211vs212_and_247vs248() {
        val res = ApplicationProvider.getApplicationContext<Application>().resources
        val cdFilter = res.getString(R.string.forum_action_filter_type)

        var widthDp by mutableIntStateOf(211)
        var withSidebar by mutableStateOf(false)

        composeRule.setContent {
            HiTheme {
                Box(Modifier.width(widthDp.dp)) {
                    ForumTopBar(
                        title = "Buy & Sell",
                        source = ForumListSource.Forum(BUY_AND_SELL_FID),
                        followedForums = listOf(2, 6, 7),
                        sortByPostTime = false,
                        showForumTabs = false,
                        glassState = null,
                        isScrolled = { false },
                        scrollState = rememberForumTopBarScrollState(collapsible = false),
                        onSelectSource = {},
                        onNewThreadClick = {},
                        onSelectSortByPostTime = {},
                        onManageForumsClick = {},
                        onOpenSidebar = if (withSidebar) ({}) else null,
                    )
                }
            }
        }
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithContentDescription(cdFilter).fetchSemanticsNodes().size)

        widthDp = 212
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithContentDescription(cdFilter).fetchSemanticsNodes().size)

        withSidebar = true
        widthDp = 247
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodesWithContentDescription(cdFilter).fetchSemanticsNodes().size)

        widthDp = 248
        composeRule.waitForIdle()
        assertEquals(1, composeRule.onAllNodesWithContentDescription(cdFilter).fetchSemanticsNodes().size)
    }

    /**
     * 探针 4c（真实 ForumPane + ForumViewModel + DefaultThreadListRepository + MockWebServer）：
     * 160dp 宽 Buy & Sell 中点「更多」→「分类」：
     * 1) 「更多」关闭、分类面板打开；
     * 2) 选「手机」后，MockWebServer 仅收到 1 批含 `typeid=1` 的请求（不重发、不误触发 loadMore）；
     * 3) 列表正确更新为筛选结果，「更多」第一项变为「分类 · 手机」；
     * 4) 再点「分类 · 手机」→「全部」，只发 1 批不带 `typeid` 请求并还原为「分类」。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4c_narrow160_moreCategoryFilterFlow_withRealForumPaneAndMockWebServer_sendsSingleBatchRequest() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val res = context.resources
        val cdMore = res.getString(R.string.forum_action_more)
        val labelFilter = res.getString(R.string.forum_action_filter_type)
        val labelPhone = res.getString(R.string.forum_bs_type_phone)
        val labelAll = res.getString(R.string.forum_bs_type_all)
        val labelSortReply = res.getString(R.string.forum_sort_by_reply)

        val directExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer()
        val recordedRequests = CopyOnWriteArrayList<String>()
        var clientToClose: OkHttpClient? = null

        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.target
                    recordedRequests += path
                    val fid = request.url.queryParameter("fid")?.toIntOrNull() ?: BUY_AND_SELL_FID
                    val typeId = request.url.queryParameter("typeid")
                    val page = request.url.queryParameter("page")?.toIntOrNull() ?: 1
                    val rows = (1..22).map { idx ->
                        val tid = when {
                            fid != BUY_AND_SELL_FID -> fid * 10000 + idx
                            typeId == "1" -> 61000 + idx
                            else -> 60000 + idx
                        }
                        val prefix = when {
                            fid != BUY_AND_SELL_FID -> "非BS贴"
                            typeId == "1" -> "手机筛选贴"
                            else -> "全部分类贴"
                        }
                        syntheticRowHtml(fid = fid, tid = tid, title = "${prefix}_$idx")
                    }
                    return gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 3))
                }
            }
            server.start()

            val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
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
            val realRepo = DefaultThreadListRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = ProbeBlacklistRepository(),
                browseHistoryDao = db.browseHistoryDao(),
                notifyRepository = ProbeNotifyRepository(),
            )
            val refreshLogs = CopyOnWriteArrayList<String>()
            val loadMoreCount = AtomicInteger(0)
            val countingRepo = object : ThreadListRepository by realRepo {
                override suspend fun refresh(
                    query: ThreadListQuery,
                    minVisibleItems: Int,
                    maxAutoBackfillPages: Int,
                    priority: AccessPriority,
                ): ThreadListLoadResult {
                    val stack = Throwable().stackTrace.take(8).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                    refreshLogs += "refresh($query) @ $stack"
                    return realRepo.refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
                }

                override suspend fun loadMore(
                    query: ThreadListQuery,
                    minVisibleItems: Int,
                    maxAutoBackfillPages: Int,
                    priority: AccessPriority,
                ): ThreadListLoadResult {
                    val stack = Throwable().stackTrace.take(8).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                    refreshLogs += "loadMore($query) @ $stack"
                    loadMoreCount.incrementAndGet()
                    return realRepo.loadMore(query, minVisibleItems, maxAutoBackfillPages, priority)
                }
            }
            val forumVm = ForumViewModel(
                countingRepo,
                OfflineSearchRepository(),
                settingsRepo,
                authRepo,
                gateway,
                todayProvider = { LocalDate.of(2026, 11, 25) },
            ).apply {
                bindSource(ForumListSource.Forum(BUY_AND_SELL_FID))
            }

            composeRule.setContent {
                HiTheme {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.size(160.dp, 696.dp)) {
                            ForumPane(
                                source = ForumListSource.Forum(BUY_AND_SELL_FID),
                                chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                selectedTid = null,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                viewModel = forumVm,
                            )
                        }
                    }
                }
            }

            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("全部分类贴_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val initialBsRequests = recordedRequests.filter { it.contains("fid=$BUY_AND_SELL_FID") }
            assertEquals("Buy & Sell 初始加载应只发 1 个请求，实际=$initialBsRequests", 1, initialBsRequests.size)
            assertEquals(0, loadMoreCount.get())

            // 1. 点「更多」→ 首项为「分类」
            composeRule.onNodeWithContentDescription(cdMore).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelFilter).assertIsDisplayed()
            composeRule.onNodeWithText(labelSortReply).assertIsDisplayed()

            // 2. 点「分类」→「更多」关闭，分类面板打开
            composeRule.onNodeWithText(labelFilter).performClick()
            composeRule.waitForIdle()
            assertEquals("点击分类后「更多」菜单必须关闭", 0, composeRule.onAllNodesWithText(labelSortReply).fetchSemanticsNodes().size)
            composeRule.onNodeWithText(labelAll).assertIsDisplayed()
            composeRule.onNodeWithText(labelPhone).assertIsDisplayed()

            // 3. 点「手机」→ 面板关闭，且仅发 1 批含 typeid=1 的请求
            val beforeFilterCount = recordedRequests.size
            composeRule.onNodeWithText(labelPhone).performClick()
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("手机筛选贴_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            assertEquals("选择分类后分类面板必须关闭", 0, composeRule.onAllNodesWithText(labelAll).fetchSemanticsNodes().size)
            val newRequests = recordedRequests.drop(beforeFilterCount)
            assertEquals("选择分类后必须且只能发出 1 批（1 个）HTTP 请求，实际=$newRequests, logs=$refreshLogs", 1, newRequests.size)
            assertTrue("请求必须携带 typeid=1，实际=${newRequests.single()}", newRequests.single().contains("typeid=1"))
            assertEquals("筛选后不应自动触发 loadMore", 0, loadMoreCount.get())

            // 4. 再点「更多」→ 首项为「分类 · 手机」
            composeRule.onNodeWithContentDescription(cdMore).performClick()
            composeRule.waitForIdle()
            val filteredLabel = "$labelFilter · $labelPhone"
            composeRule.onNodeWithText(filteredLabel).assertIsDisplayed()

            // 5. 点「分类 · 手机」→ 点「全部」→ 只发 1 批不带 typeid 的请求并恢复「分类」
            val beforeResetCount = recordedRequests.size
            composeRule.onNodeWithText(filteredLabel).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelAll).performClick()
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("全部分类贴_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val resetRequests = recordedRequests.drop(beforeResetCount)
            assertEquals("重置全部必须只发 1 个请求，实际=$resetRequests", 1, resetRequests.size)
            assertTrue("重置全部请求不得带 typeid，实际=${resetRequests.single()}", !resetRequests.single().contains("typeid="))

            composeRule.onNodeWithContentDescription(cdMore).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelFilter).assertIsDisplayed()
        } finally {
            scope.cancel()
            clientToClose?.let { c ->
                c.dispatcher.cancelAll()
                c.dispatcher.executorService.shutdownNow()
                c.connectionPool.evictAll()
            }
            server.close()
            db.close()
        }
    }

    /**
     * 探针 4d（全链路 NextAppRoot 三栏 160dp 拖窄后切 Buy & Sell 筛选）：
     * 933×696 拖到 160dp 后切至 Buy & Sell，验证顶栏折叠入口、筛选与打开帖子后中栏仍保持 160dp。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe4d_nextAppRoot_160dpMiddlePane_buyAndSellCategoryFlow() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val res = context.resources
        val cdMore = res.getString(R.string.forum_action_more)
        val labelFilter = res.getString(R.string.forum_action_filter_type)
        val labelPhone = res.getString(R.string.forum_bs_type_phone)

        val directExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer()
        val recordedRequests = CopyOnWriteArrayList<String>()
        var clientToClose: OkHttpClient? = null

        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    recordedRequests += request.target
                    val fid = request.url.queryParameter("fid")?.toIntOrNull() ?: 2
                    val typeId = request.url.queryParameter("typeid")
                    val rows = (1..22).map { idx ->
                        val tid = fid * 10000 + (if (typeId == "1") 100 else 0) + idx
                        val label = if (typeId == "1") "三栏BS手机_$idx" else "三栏BS全部_$idx"
                        syntheticRowHtml(fid = fid, tid = tid, title = label)
                    }
                    return gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = 1, lastPage = 3))
                }
            }
            server.start()

            val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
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
            val realRepo = DefaultThreadListRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = ProbeBlacklistRepository(),
                browseHistoryDao = db.browseHistoryDao(),
                notifyRepository = ProbeNotifyRepository(),
            )
            val detailRepo = OfflineThreadDetailRepository()
            val hostVm = NextAppHostViewModel(settingsRepo, detailRepo)
            val forumVm = ForumViewModel(realRepo, OfflineSearchRepository(), settingsRepo, authRepo, gateway)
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
            val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                override val viewModelStore: ViewModelStore = ViewModelStore()
                override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
            }

            composeRule.setContent {
                Box(Modifier.size(DpSize(933.dp, 696.dp))) {
                    MultiPaneResizableWindowHost(DpSize(933.dp, 696.dp)) {
                        ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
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
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("三栏BS全部_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            // 拖至 160dp
            val contentNode = composeRule.onNodeWithTag(HiShellTestTags.ContentContainer, useUnmergedTree = true)
            val contentBounds = contentNode.fetchSemanticsNode().boundsInRoot
            val listBounds = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "列表"), useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val pxPerDp = composeRule.density.density
            val originX = listBounds.left - contentBounds.left
            val startX = listBounds.right - contentBounds.left
            val y = contentBounds.height / 2f
            contentNode.performTouchInput {
                down(Offset(startX, y))
                advanceEventTime(16L)
                moveTo(Offset(startX - 16f * pxPerDp, y))
                advanceEventTime(16L)
                moveTo(Offset(originX + 160f * pxPerDp, y))
                advanceEventTime(200L)
                up()
            }
            composeRule.waitForIdle()

            // 切到 Buy & Sell
            composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(net.jejer.hipda.ui.shell.ShellSidebarEntry.Forum(BUY_AND_SELL_FID))).performClick()
            waitUntilDrainingLooper {
                recordedRequests.any { it.contains("fid=6") }
            }
            composeRule.waitForIdle()

            // 在 160dp 中栏下通过「更多 → 分类 → 手机」筛选
            val beforeBsFilter = recordedRequests.size
            composeRule.onNodeWithContentDescription(cdMore).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelFilter).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelPhone).performClick()
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("三栏BS手机_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val bsRequests = recordedRequests.drop(beforeBsFilter)
            assertEquals("三栏 160dp 下选择 Buy & Sell 分类后必须仅发 1 批请求，实际=$bsRequests", 1, bsRequests.size)

            // 打开筛选出的帖子，中栏仍为 160dp
            composeRule.onNodeWithText("三栏BS手机_1").performClick()
            composeRule.waitForIdle()
            val listWidthAfter = with(composeRule.density) {
                composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "列表"), useUnmergedTree = true)
                    .fetchSemanticsNode().boundsInRoot.width.toDp().value
            }
            assertTrue("三栏 160dp 下打开 Buy & Sell 筛选帖后中栏应保持 160dp，实际=$listWidthAfter", abs(listWidthAfter - 160f) <= 1.5f)
            owner.viewModelStore.clear()
        } finally {
            scope.cancel()
            clientToClose?.let { c ->
                c.dispatcher.cancelAll()
                c.dispatcher.executorService.shutdownNow()
                c.connectionPool.evictAll()
            }
            server.close()
            db.close()
        }
    }

    private class LiveForumHarness(
        val recordedRequests: CopyOnWriteArrayList<String>,
        val refreshCount: AtomicInteger,
        val loadMoreCount: AtomicInteger,
        val settingsRepo: RecordingSettingsRepository,
        val authRepo: OfflineAuthRepository,
        val gateway: SiteAccessGateway,
        val threadListRepo: ThreadListRepository,
        val forumVm: ForumViewModel,
    )

    private fun withLiveForumHarness(
        initialSettings: AppSettings = AppSettings(),
        dispatchResponse: (RecordedRequest) -> MockResponse,
        block: (LiveForumHarness) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val directExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer()
        val recordedRequests = CopyOnWriteArrayList<String>()
        var clientToClose: OkHttpClient? = null
        try {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    recordedRequests += request.target
                    return dispatchResponse(request)
                }
            }
            server.start()
            val serverUrl = "${server.url("").toString().trimEnd('/')}/forum"
            val settingsRepo = RecordingSettingsRepository(initialSettings.copy(forumServer = serverUrl))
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
            val realRepo = DefaultThreadListRepository(
                forumHttpClient = forumHttpClient,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = ProbeBlacklistRepository(),
                browseHistoryDao = db.browseHistoryDao(),
                notifyRepository = ProbeNotifyRepository(),
            )
            val refreshCount = AtomicInteger(0)
            val loadMoreCount = AtomicInteger(0)
            val countingRepo = object : ThreadListRepository by realRepo {
                override suspend fun refresh(
                    query: ThreadListQuery,
                    minVisibleItems: Int,
                    maxAutoBackfillPages: Int,
                    priority: AccessPriority,
                ): ThreadListLoadResult {
                    refreshCount.incrementAndGet()
                    return realRepo.refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
                }

                override suspend fun loadMore(
                    query: ThreadListQuery,
                    minVisibleItems: Int,
                    maxAutoBackfillPages: Int,
                    priority: AccessPriority,
                ): ThreadListLoadResult {
                    loadMoreCount.incrementAndGet()
                    return realRepo.loadMore(query, minVisibleItems, maxAutoBackfillPages, priority)
                }
            }
            val forumVm = ForumViewModel(
                countingRepo,
                OfflineSearchRepository(),
                settingsRepo,
                authRepo,
                gateway,
                todayProvider = { LocalDate.of(2026, 11, 25) },
            )
            block(
                LiveForumHarness(
                    recordedRequests = recordedRequests,
                    refreshCount = refreshCount,
                    loadMoreCount = loadMoreCount,
                    settingsRepo = settingsRepo,
                    authRepo = authRepo,
                    gateway = gateway,
                    threadListRepo = countingRepo,
                    forumVm = forumVm,
                ),
            )
        } finally {
            scope.cancel()
            clientToClose?.let { c ->
                c.dispatcher.cancelAll()
                c.dispatcher.executorService.shutdownNow()
                c.connectionPool.evictAll()
            }
            server.close()
            db.close()
        }
    }

    /**
     * 探针 4e（二轮风险 ① + R 建议）：
     * 1) 160dp Buy & Sell 折叠态「更多」按钮按未筛选/已筛选切换 `StateDescription`；
     * 2) 请求进行中连续快速切换分类 `A(手机) → B(电脑) → A(手机)`、切回「全部」再切回「手机」、
     *    以及在「全部」请求进行中切到「电脑」：每次用户操作最多 1 批请求，最终列表与所选分类一致。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4e_rapidCategorySwitching_AtoBtoA_inFlight_andAllAndBack_singleBatchPerActionAndConsistentList() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cdMore = context.getString(R.string.forum_action_more)
        val labelFilter = context.getString(R.string.forum_action_filter_type)
        val labelAll = context.getString(R.string.forum_bs_type_all)
        val labelPhone = context.getString(R.string.forum_bs_type_phone)
        val labelComputer = context.getString(R.string.forum_bs_type_pda)

        val type1Hits = AtomicInteger(0)
        val type2Hits = AtomicInteger(0)
        val allHits = AtomicInteger(0)
        val gateA1Entered = AtomicBoolean(false)
        val gateA1 = CountDownLatch(1)
        val gateBEntered = AtomicBoolean(false)
        val gateB = CountDownLatch(1)
        val gateAllInFlightEntered = AtomicBoolean(false)
        val gateAllInFlight = CountDownLatch(1)
        val armAllInFlightGate = AtomicBoolean(false)

        try {
            withLiveForumHarness(
                dispatchResponse = { request ->
                    val fid = request.url.queryParameter("fid")?.toIntOrNull() ?: BUY_AND_SELL_FID
                    val typeId = request.url.queryParameter("typeid")
                    val page = request.url.queryParameter("page")?.toIntOrNull() ?: 1
                    if (fid != BUY_AND_SELL_FID) {
                        val rows = (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = fid * 10000 + idx, title = "其它版块_$idx") }
                        return@withLiveForumHarness gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 2))
                    }
                    when (typeId) {
                        "1" -> {
                            val hit = type1Hits.incrementAndGet()
                            if (hit == 1) {
                                gateA1Entered.set(true)
                                gateA1.await(5, TimeUnit.SECONDS)
                            }
                            val prefix = if (hit == 1) "手机首轮" else "手机第${hit}轮"
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = BUY_AND_SELL_FID, tid = 61000 + hit * 100 + idx, title = "${prefix}_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = BUY_AND_SELL_FID, rows = rows, currentPage = page, lastPage = 2))
                        }
                        "2" -> {
                            val hit = type2Hits.incrementAndGet()
                            if (hit == 1) {
                                gateBEntered.set(true)
                                gateB.await(5, TimeUnit.SECONDS)
                            }
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = BUY_AND_SELL_FID, tid = 62000 + hit * 100 + idx, title = "电脑第${hit}轮_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = BUY_AND_SELL_FID, rows = rows, currentPage = page, lastPage = 2))
                        }
                        else -> {
                            val hit = allHits.incrementAndGet()
                            if (armAllInFlightGate.get() && !gateAllInFlightEntered.getAndSet(true)) {
                                gateAllInFlight.await(5, TimeUnit.SECONDS)
                            }
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = BUY_AND_SELL_FID, tid = 60000 + hit * 100 + idx, title = "全部第${hit}轮_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = BUY_AND_SELL_FID, rows = rows, currentPage = page, lastPage = 2))
                        }
                    }
                },
            ) { harness ->
                harness.forumVm.bindSource(ForumListSource.Forum(BUY_AND_SELL_FID))
                composeRule.setContent {
                    HiTheme {
                        CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                            Box(Modifier.size(160.dp, 696.dp)) {
                                ForumPane(
                                    source = ForumListSource.Forum(BUY_AND_SELL_FID),
                                    chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                    selectedTid = null,
                                    onSelectSource = {},
                                    onOpenThread = {},
                                    onOpenLogin = {},
                                    viewModel = harness.forumVm,
                                )
                            }
                        }
                    }
                }

                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("全部第1轮_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val initialBs = harness.recordedRequests.filter { it.contains("fid=$BUY_AND_SELL_FID") }
                assertEquals("初始全部加载应仅发 1 次 fid=6 请求，实际=$initialBs", 1, initialBs.size)
                assertNull(
                    "未筛选时折叠「更多」按钮不应设置 StateDescription",
                    composeRule.onNodeWithContentDescription(cdMore).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
                )

                fun selectCategoryFromMore(currentMenuLabel: String, targetCategoryLabel: String) {
                    composeRule.onNodeWithContentDescription(cdMore).performClick()
                    composeRule.waitForIdle()
                    composeRule.onNodeWithText(currentMenuLabel).performClick()
                    composeRule.waitForIdle()
                    composeRule.onNodeWithText(targetCategoryLabel).performClick()
                }

                // 1) A（手机）发起并在途中保持挂起
                val beforeA1 = harness.recordedRequests.size
                selectCategoryFromMore(labelFilter, labelPhone)
                waitUntilDrainingLooper { gateA1Entered.get() }
                assertEquals(
                    "选中「手机」后折叠「更多」StateDescription 必须立即更新",
                    labelPhone,
                    composeRule.onNodeWithContentDescription(cdMore).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
                )
                assertEquals("点选 A(手机) 只能发 1 个请求", 1, harness.recordedRequests.drop(beforeA1).size)

                // 2) 请求进行中切 B（电脑），同时保持 A 与 B 在途中
                val beforeB = harness.recordedRequests.size
                selectCategoryFromMore("$labelFilter · $labelPhone", labelComputer)
                waitUntilDrainingLooper { gateBEntered.get() }
                assertEquals(
                    "切至「电脑」后折叠「更多」StateDescription 必须更新",
                    labelComputer,
                    composeRule.onNodeWithContentDescription(cdMore).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
                )
                assertEquals("进行中切换 B(电脑) 只能发 1 个请求", 1, harness.recordedRequests.drop(beforeB).size)

                // 3) 进行中再切回 A（手机），随后放行旧的 A1/B 请求，验证终态与请求次数
                val beforeA2 = harness.recordedRequests.size
                selectCategoryFromMore("$labelFilter · $labelComputer", labelPhone)
                composeRule.waitForIdle()
                gateA1.countDown()
                gateB.countDown()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("手机第2轮_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val reqsAfterA2 = harness.recordedRequests.drop(beforeA2)
                assertEquals("切回 A(手机) 只能发 1 个请求，实际=$reqsAfterA2", 1, reqsAfterA2.size)
                assertEquals(0, composeRule.onAllNodesWithText("电脑第1轮_1").fetchSemanticsNodes().size)
                assertEquals(0, composeRule.onAllNodesWithText("手机首轮_1").fetchSemanticsNodes().size)
                assertEquals(labelPhone, composeRule.onNodeWithContentDescription(cdMore).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))

                // 4) 切到「全部」→ 落定 → 再切回「手机」：每次各最多 1 批
                val beforeAll = harness.recordedRequests.size
                selectCategoryFromMore("$labelFilter · $labelPhone", labelAll)
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("全部第2轮_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val allReqs = harness.recordedRequests.drop(beforeAll)
                assertEquals("切回全部应仅发 1 批请求，实际=$allReqs", 1, allReqs.size)
                assertTrue("全部请求不应携带 typeid，实际=$allReqs", !allReqs.single().contains("typeid="))
                assertNull(
                    "切回全部后折叠「更多」StateDescription 必须清除",
                    composeRule.onNodeWithContentDescription(cdMore).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription),
                )

                val beforePhoneAgain = harness.recordedRequests.size
                selectCategoryFromMore(labelFilter, labelPhone)
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("手机第3轮_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val phoneAgainReqs = harness.recordedRequests.drop(beforePhoneAgain)
                assertEquals("再次切回手机应仅发 1 批请求，实际=$phoneAgainReqs", 1, phoneAgainReqs.size)
                assertTrue(phoneAgainReqs.single().contains("typeid=1"))

                // 5) 在「全部」请求进行中切至「电脑」：验证在途取消「全部」后落定到「电脑」
                armAllInFlightGate.set(true)
                val beforeAllInFlight = harness.recordedRequests.size
                selectCategoryFromMore("$labelFilter · $labelPhone", labelAll)
                waitUntilDrainingLooper { gateAllInFlightEntered.get() }
                selectCategoryFromMore(labelFilter, labelComputer)
                composeRule.waitForIdle()
                gateAllInFlight.countDown()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("电脑第2轮_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val twoStepReqs = harness.recordedRequests.drop(beforeAllInFlight)
                assertEquals("进行中 全部→电脑 共 2 次点击最多发 2 个请求，实际=$twoStepReqs", 2, twoStepReqs.size)
                assertTrue(twoStepReqs.last().contains("typeid=2"))
                assertEquals(labelComputer, composeRule.onNodeWithContentDescription(cdMore).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
                assertEquals("分类筛选全程不应自动触发 loadMore", 0, harness.loadMoreCount.get())
            }
        } finally {
            gateA1.countDown()
            gateB.countDown()
            gateAllInFlight.countDown()
        }
    }

    /**
     * 探针 4f（二轮风险 ②：「取消时回滚」路径）：
     * 1) Buy & Sell 选择「手机」(typeid=1) 请求未完成时立刻切往「发现」版块并在新版块刷新触发在途任务取消（回滚 initializedQueries），
     *    切回 Buy & Sell 时同一分类必须自动正常加载而非因 initializedQueries 残留卡死空白；
     * 2) 选「电脑」(typeid=2) 途中立刻切「手机」取消之，再切到「发现」又返回 Buy & Sell 重新选回「电脑」，仍必须发出请求并正常加载；
     * 3) 选「数码」(typeid=3) 请求途中不额外刷新直接切到「发现」再返回，亦不丢失请求或卡死空白。
     */
    @Test
    @Config(qualifiers = "w1280dp-h1024dp-xhdpi")
    fun probe4f_selectCategory_cancelledOnLeaveOrSwitchForum_rollsBackInitializedQueries_andReloadsOnReturn() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cdMore = context.getString(R.string.forum_action_more)
        val labelFilter = context.getString(R.string.forum_action_filter_type)
        val labelPhone = context.getString(R.string.forum_bs_type_phone)
        val labelComputer = context.getString(R.string.forum_bs_type_pda)
        val labelDigital = context.getString(R.string.forum_bs_type_laptop)

        val fid2Hits = AtomicInteger(0)
        val bsType1Hits = AtomicInteger(0)
        val bsType2Hits = AtomicInteger(0)
        val bsType3Hits = AtomicInteger(0)

        val gateType1Entered = AtomicBoolean(false)
        val gateType1 = CountDownLatch(1)
        val gateType2Entered = AtomicBoolean(false)
        val gateType2 = CountDownLatch(1)
        val gateType3Entered = AtomicBoolean(false)
        val gateType3 = CountDownLatch(1)

        try {
            withLiveForumHarness(
                dispatchResponse = { request ->
                    val fid = request.url.queryParameter("fid")?.toIntOrNull() ?: 2
                    val typeId = request.url.queryParameter("typeid")
                    val page = request.url.queryParameter("page")?.toIntOrNull() ?: 1
                    when {
                        fid == BUY_AND_SELL_FID && typeId == "1" -> {
                            val hit = bsType1Hits.incrementAndGet()
                            if (hit == 1) {
                                gateType1Entered.set(true)
                                gateType1.await(5, TimeUnit.SECONDS)
                            }
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = 61000 + hit * 100 + idx, title = "回滚手机第${hit}次_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 2))
                        }
                        fid == BUY_AND_SELL_FID && typeId == "2" -> {
                            val hit = bsType2Hits.incrementAndGet()
                            if (hit == 1) {
                                gateType2Entered.set(true)
                                gateType2.await(5, TimeUnit.SECONDS)
                            }
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = 62000 + hit * 100 + idx, title = "回滚电脑第${hit}次_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 2))
                        }
                        fid == BUY_AND_SELL_FID && typeId == "3" -> {
                            val hit = bsType3Hits.incrementAndGet()
                            if (hit == 1) {
                                gateType3Entered.set(true)
                                gateType3.await(5, TimeUnit.SECONDS)
                            }
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = 63000 + hit * 100 + idx, title = "切版数码第${hit}次_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 2))
                        }
                        fid == BUY_AND_SELL_FID -> {
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = 60000 + idx, title = "回滚BS全部_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 2))
                        }
                        else -> {
                            val hit = fid2Hits.incrementAndGet()
                            val rows = (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = 20000 + hit * 100 + idx, title = "回滚发现第${hit}次_$idx") }
                            gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 2))
                        }
                    }
                },
            ) { harness ->
                val hostVm = NextAppHostViewModel(harness.settingsRepo, OfflineThreadDetailRepository())
                val smsUnread = MutableStateFlow(0)
                val notifyUnread = MutableStateFlow(0)
                val vmFactory = object : ViewModelProvider.Factory {
                    @Suppress("UNCHECKED_CAST")
                    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                        modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostVm as T
                        modelClass.isAssignableFrom(ForumViewModel::class.java) -> harness.forumVm as T
                        modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(OfflineThreadDetailRepository(), harness.gateway) as T
                        else -> throw IllegalArgumentException("Unexpected VM: $modelClass")
                    }
                }
                val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
                    override val viewModelStore: ViewModelStore = ViewModelStore()
                    override val defaultViewModelProviderFactory: ViewModelProvider.Factory = vmFactory
                }

                composeRule.setContent {
                    Box(Modifier.size(DpSize(933.dp, 696.dp))) {
                        MultiPaneResizableWindowHost(DpSize(933.dp, 696.dp)) {
                            ProvideGlassEnvironment(GlassEnvironmentState.RefractionAndBlur) {
                                CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
                                    NextAppRoot(
                                        settingsFlow = harness.settingsRepo.settings,
                                        currentAccountFlow = harness.authRepo.currentAccount,
                                        smsUnreadCountFlow = smsUnread.asStateFlow(),
                                        notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                                        imageLoader = OfflineTestImageLoader,
                                        hostViewModel = hostVm,
                                        forumViewModel = harness.forumVm,
                                    )
                                }
                            }
                        }
                    }
                }

                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚发现第1次_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()

                // 先将中栏拖窄到 160dp，使 Buy & Sell 的「分类」折入「更多」
                val contentNode = composeRule.onNodeWithTag(HiShellTestTags.ContentContainer, useUnmergedTree = true)
                val contentBounds = contentNode.fetchSemanticsNode().boundsInRoot
                val listBounds = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "列表"), useUnmergedTree = true)
                    .fetchSemanticsNode().boundsInRoot
                val pxPerDp = composeRule.density.density
                val originX = listBounds.left - contentBounds.left
                val startX = listBounds.right - contentBounds.left
                val y = contentBounds.height / 2f
                contentNode.performTouchInput {
                    down(Offset(startX, y))
                    advanceEventTime(16L)
                    moveTo(Offset(startX - 16f * pxPerDp, y))
                    advanceEventTime(16L)
                    moveTo(Offset(originX + 160f * pxPerDp, y))
                    advanceEventTime(200L)
                    up()
                }
                composeRule.waitForIdle()

                // 切到 Buy & Sell（fid=6）
                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(BUY_AND_SELL_FID))).performClick()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚BS全部_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()

                // 路径 1：选中「手机」途中立即切版块到「发现」并触发刷新（取消在途 selectTypeId 请求），再切回 Buy & Sell
                composeRule.onNodeWithContentDescription(cdMore).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText(labelFilter).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText(labelPhone).performClick()
                waitUntilDrainingLooper { gateType1Entered.get() }

                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
                composeRule.waitForIdle()
                // 在「发现」触发一次刷新取消之前 Buy & Sell 的 activeRefreshJob，随后放行服务端闸门
                composeRule.runOnUiThread { harness.forumVm.refresh() }
                gateType1.countDown()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚发现第2次_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()

                val beforeReturn1 = harness.recordedRequests.size
                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(BUY_AND_SELL_FID))).performClick()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚手机第2次_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val returnReqs1 = harness.recordedRequests.drop(beforeReturn1)
                assertEquals("取消回滚后切回 Buy & Sell 必须重新加载手机分类且仅发 1 次请求，实际=$returnReqs1", 1, returnReqs1.size)
                assertTrue(returnReqs1.single().contains("typeid=1"))

                // 路径 2：先选「电脑」在途中切到「手机」取消「电脑」，再切出「发现」又回 Buy & Sell 后重选「电脑」
                composeRule.onNodeWithContentDescription(cdMore).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText("$labelFilter · $labelPhone").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText(labelComputer).performClick()
                waitUntilDrainingLooper { gateType2Entered.get() }

                composeRule.onNodeWithContentDescription(cdMore).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText("$labelFilter · $labelComputer").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText(labelPhone).performClick()
                gateType2.countDown()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚手机第3次_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()

                // 切往「发现」再回 Buy & Sell，重选同一被取消分类「电脑」
                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚发现第2次_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(BUY_AND_SELL_FID))).performClick()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚手机第3次_1").fetchSemanticsNodes().isNotEmpty()
                }
                val beforeReselectComputer = harness.recordedRequests.size
                composeRule.onNodeWithContentDescription(cdMore).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText("$labelFilter · $labelPhone").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText(labelComputer).performClick()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("回滚电脑第2次_1").fetchSemanticsNodes().isNotEmpty()
                }
                composeRule.waitForIdle()
                val computerReqs = harness.recordedRequests.drop(beforeReselectComputer)
                assertEquals("回来重选此前被取消的「电脑」必须正常发 1 次请求并加载，实际=$computerReqs", 1, computerReqs.size)
                assertTrue(computerReqs.single().contains("typeid=2"))

                // 路径 3：选「数码」途中直接切走版块（不手动刷新），随后放行再切回，绝不卡死空白且后续重选正常
                composeRule.onNodeWithContentDescription(cdMore).performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText("$labelFilter · $labelComputer").performClick()
                composeRule.waitForIdle()
                composeRule.onNodeWithText(labelDigital).performClick()
                waitUntilDrainingLooper { gateType3Entered.get() }

                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2))).performClick()
                composeRule.waitForIdle()
                gateType3.countDown()
                composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(BUY_AND_SELL_FID))).performClick()
                waitUntilDrainingLooper {
                    composeRule.onAllNodesWithText("切版数码第1次_1").fetchSemanticsNodes().isNotEmpty()
                }
                assertEquals("路径 3「数码」应仅发 1 次请求", 1, bsType3Hits.get())
                owner.viewModelStore.clear()
            }
        } finally {
            gateType1.countDown()
            gateType2.countDown()
            gateType3.countDown()
        }
    }

    /**
     * 探针 4g（二轮风险 ③）：
     * 普通版块（Discovery fid=2）在 160dp 窄中栏下：
     * 1) 初始加载 1 次请求；2) 滚到底部翻页仅触发 1 次 loadMore(page=2)；
     * 3) 刷新（ScrollToTopAndRefresh）仅发 1 次 page=1 请求；4) 切「按发帖时间」排序仅发 1 次带 orderby=dateline 且无 typeid 的请求。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4g_normalForum_160dp_refreshSortAndLoadMore_requestCountsDoNotRegress() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cdMore = context.getString(R.string.forum_action_more)
        val labelFilter = context.getString(R.string.forum_action_filter_type)
        val labelSortPost = context.getString(R.string.forum_sort_by_post)
        val labelSortReply = context.getString(R.string.forum_sort_by_reply)

        val refreshRound = AtomicInteger(0)

        withLiveForumHarness(
            dispatchResponse = { request ->
                val fid = request.url.queryParameter("fid")?.toIntOrNull() ?: 2
                val page = request.url.queryParameter("page")?.toIntOrNull() ?: 1
                val orderBy = request.url.queryParameter("orderby")
                val rows = if (fid == 2) {
                    when {
                        orderBy == "dateline" && page >= 2 -> (1..22).map { idx -> syntheticRowHtml(fid = 2, tid = 29200 + idx, title = "发帖第2页_$idx") }
                        orderBy == "dateline" -> (1..22).map { idx -> syntheticRowHtml(fid = 2, tid = 29000 + idx, title = "发帖排序_1_$idx") }
                        else -> {
                            val round = refreshRound.incrementAndGet()
                            val prefix = if (round == 1) "发现首屏" else "发现刷新$round"
                            (1..22).map { idx -> syntheticRowHtml(fid = 2, tid = 21000 + idx, title = "${prefix}_$idx") }
                        }
                    }
                } else {
                    (1..22).map { idx -> syntheticRowHtml(fid = fid, tid = fid * 10000 + idx, title = "非预期版块_$idx") }
                }
                gbkHtmlResponse(syntheticForumHtml(fid = fid, rows = rows, currentPage = page, lastPage = 3))
            },
        ) { harness ->
            val reselectCommands = MutableSharedFlow<ForumReselectCommand>(extraBufferCapacity = 4)
            harness.forumVm.bindSource(ForumListSource.Forum(2))
            lateinit var lazyListState: androidx.compose.foundation.lazy.LazyListState

            composeRule.setContent {
                val listState = rememberLazyListState()
                lazyListState = listState
                HiTheme {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.size(160.dp, 696.dp)) {
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = ForumChromeSpec(showForumTabs = true, useGlassTopBar = false),
                                selectedTid = null,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                listState = listState,
                                viewModel = harness.forumVm,
                                reselectCommands = reselectCommands,
                            )
                        }
                    }
                }
            }

            // 1) 初始加载 1 次请求
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("发现首屏_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val initFid2 = harness.recordedRequests.filter { it.contains("fid=2") }
            assertEquals("普通版块初始加载应仅 1 个 fid=2 请求，实际=$initFid2", 1, initFid2.size)
            assertEquals(0, harness.loadMoreCount.get())

            // 验证普通版块「更多」不含「分类」，点击已选的「按回复时间」仅收起菜单不重发请求
            composeRule.onNodeWithContentDescription(cdMore).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelSortReply).assertIsDisplayed()
            composeRule.onNodeWithText(labelSortPost).assertIsDisplayed()
            assertEquals(0, composeRule.onAllNodesWithText(labelFilter).fetchSemanticsNodes().size)
            composeRule.onNodeWithText(labelSortReply).performClick()
            composeRule.waitForIdle()
            assertEquals("点击当前已选排序不应发出请求", 1, harness.recordedRequests.count { it.contains("fid=2") })

            // 2) 轻微下滑后重选刷新（ScrollToTopAndRefresh）：只发 1 批 page=1 请求，滚回顶部且不触发 loadMore
            composeRule.runOnIdle { lazyListState.requestScrollToItem(5) }
            composeRule.waitForIdle()
            val beforeRefresh = harness.recordedRequests.size
            composeRule.runOnUiThread { reselectCommands.tryEmit(ForumReselectCommand.ScrollToTopAndRefresh) }
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("发现刷新2_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val refreshReqs = harness.recordedRequests.drop(beforeRefresh)
            assertEquals("普通版块刷新应仅发 1 个 page=1 请求，实际=$refreshReqs", 1, refreshReqs.size)
            assertTrue(refreshReqs.single().contains("page=1"))
            assertEquals(0, harness.loadMoreCount.get())

            // 3) 「更多 → 按发帖时间」排序：仅发 1 批请求且不带 typeid
            val beforeSort = harness.recordedRequests.size
            composeRule.onNodeWithContentDescription(cdMore).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelSortPost).performClick()
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("发帖排序_1_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val sortReqs = harness.recordedRequests.drop(beforeSort)
            assertEquals("普通版块切排序应仅发 1 个请求，实际=$sortReqs", 1, sortReqs.size)
            assertTrue(sortReqs.single().contains("orderby=dateline"))
            assertTrue(!sortReqs.single().contains("typeid="))
            assertEquals(0, harness.loadMoreCount.get())

            // 4) 滑到底部触发翻页：必须只发 1 批 page=2 请求（且不再自动连发 page=3）
            val beforeLoadMore = harness.recordedRequests.size
            composeRule.runOnIdle { lazyListState.requestScrollToItem(harness.forumVm.uiState.value.items.lastIndex) }
            composeRule.waitForIdle()
            waitUntilDrainingLooper(
                onTimeoutMessage = {
                    val st = harness.forumVm.uiState.value
                    "翻页超时: items=${st.items.size}, hasMore=${st.hasMore}, loadingMore=${st.isLoadingMore}, " +
                        "paused=${st.autoLoadMorePaused}, err=${st.error}, firstVis=${lazyListState.firstVisibleItemIndex}, " +
                        "lastVis=${lazyListState.layoutInfo.visibleItemsInfo.lastOrNull()?.index}, " +
                        "loadMoreCount=${harness.loadMoreCount.get()}, reqs=${harness.recordedRequests}"
                },
            ) {
                val state = harness.forumVm.uiState.value
                state.items.size >= 44 && !state.isLoadingMore
            }
            composeRule.runOnIdle { lazyListState.requestScrollToItem(22) }
            waitUntilDrainingLooper {
                composeRule.onAllNodesWithText("发帖第2页_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            val page2Reqs = harness.recordedRequests.drop(beforeLoadMore)
            assertEquals("普通版块翻页只能发 1 批 page=2 请求，实际=$page2Reqs", 1, page2Reqs.size)
            assertTrue("翻页请求应为 page=2，实际=$page2Reqs", page2Reqs.single().contains("page=2"))
            assertEquals(1, harness.loadMoreCount.get())
        }
    }

    private class ProbeBlacklistRepository : BlacklistRepository {
        private val blocked = MutableStateFlow<Set<String>>(emptySet())
        override val blockedUsernames: StateFlow<Set<String>> = blocked.asStateFlow()
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) =
            BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), isEmptyConfirmed = true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
    }

    private class ProbeNotifyRepository : NotifyRepository {
        override val smsUnreadCount: StateFlow<Int> = MutableStateFlow(0)
        override val notifyUnreadCount: StateFlow<Int> = MutableStateFlow(0)
        override val notifications: StateFlow<List<NotifyEntry>> = MutableStateFlow(emptyList())
        override suspend fun getNotifications(priority: AccessPriority): MessageResult<NotifyFeed> =
            MessageResult.Success(NotifyFeed(emptyList(), emptyMeta(), hasFeedContainer = true))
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

        private fun emptyMeta() = DiscuzPageMeta(
            session = DiscuzSessionInfo(true, "42", "HiUser"),
            formhash = "fh123",
            errorMessage = null,
            promptCounts = PromptCounts(),
        )
    }
}
