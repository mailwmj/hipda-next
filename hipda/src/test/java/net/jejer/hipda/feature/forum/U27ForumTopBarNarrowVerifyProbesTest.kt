package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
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
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * U27 独立验证探针（顶栏 160–260dp 全矩阵扫描、折叠临界点、Buy & Sell「更多→分类」筛选面板与单批请求验证）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class U27ForumTopBarNarrowVerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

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

            composeRule.waitUntil(5_000L) {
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
            composeRule.waitUntil(5_000L) {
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
            composeRule.waitUntil(5_000L) {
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
            composeRule.waitUntil(5_000L) {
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
            composeRule.waitUntil(5_000L) {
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
            composeRule.waitUntil(5_000L) {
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
