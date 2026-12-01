package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
 * U27 V-U27 阻断回归测试：
 * 1. 原样保留 V-U27 探针 `probe4c`、`probe4d`（来源 `verify/U27-probes` @ `a77df92`）；
 * 2. 补充宽顶栏内联「分类」按钮路径的单批请求计数回归测试（确认无论顶栏按钮还是「更多」菜单，每次选分类严格发出 1 批请求）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ForumCategoryFilterRequestCountRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    /**
     * 探针 4c（来源 V-U27 `a77df92`）：真实 ForumPane + DefaultThreadListRepository + MockWebServer，
     * 160dp 下经「更多 → 分类 → 手机」筛选，每次选择严格只发 1 批请求。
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
     * 探针 4d（来源 V-U27 `a77df92`）：全链路 NextAppRoot 三栏 160dp 拖窄后切 Buy & Sell 筛选，
     * 验证顶栏折叠入口、筛选单批请求与打开帖子后中栏仍保持 160dp。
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

    /**
     * 宽顶栏（411dp）直接点击顶栏「分类」图标按钮选「手机」与重置「全部」：
     * 每次选择分类同样严格只发出 1 批（1 个）HTTP 请求，无重复刷新、无多余 loadMore。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun wideTopBar_inlineCategoryButtonFilterFlow_withRealForumPaneAndMockWebServer_sendsSingleBatchRequest() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val res = context.resources
        val cdFilter = res.getString(R.string.forum_action_filter_type)
        val labelPhone = res.getString(R.string.forum_bs_type_phone)
        val labelAll = res.getString(R.string.forum_bs_type_all)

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
                    val fid = request.url.queryParameter("fid")?.toIntOrNull() ?: BUY_AND_SELL_FID
                    val typeId = request.url.queryParameter("typeid")
                    val page = request.url.queryParameter("page")?.toIntOrNull() ?: 1
                    val rows = (1..22).map { idx ->
                        val tid = if (typeId == "1") 62000 + idx else 60000 + idx
                        val prefix = if (typeId == "1") "宽栏手机贴" else "宽栏全部贴"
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
            val loadMoreCount = AtomicInteger(0)
            val countingRepo = object : ThreadListRepository by realRepo {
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
            ).apply {
                bindSource(ForumListSource.Forum(BUY_AND_SELL_FID))
            }

            composeRule.setContent {
                HiTheme {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.size(411.dp, 696.dp)) {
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
                composeRule.onAllNodesWithText("宽栏全部贴_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            assertEquals(1, recordedRequests.count { it.contains("fid=$BUY_AND_SELL_FID") })

            // 直接点击宽顶栏内联「分类」按钮 → 点「手机」→ 严格只发 1 批 typeid=1 请求
            val beforeFilterCount = recordedRequests.size
            composeRule.onNodeWithContentDescription(cdFilter).assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelPhone).assertIsDisplayed().performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("宽栏手机贴_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            val phoneRequests = recordedRequests.drop(beforeFilterCount)
            assertEquals("宽顶栏直接点「分类 → 手机」必须仅发 1 个 HTTP 请求，实际=$phoneRequests", 1, phoneRequests.size)
            assertTrue("请求必须携带 typeid=1，实际=${phoneRequests.single()}", phoneRequests.single().contains("typeid=1"))
            assertEquals(0, loadMoreCount.get())

            // 再次点击内联「分类」按钮 → 点「全部」→ 严格只发 1 批不带 typeid 请求
            val beforeResetCount = recordedRequests.size
            composeRule.onNodeWithContentDescription(cdFilter).assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText(labelAll).assertIsDisplayed().performClick()
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("宽栏全部贴_1").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()

            val resetRequests = recordedRequests.drop(beforeResetCount)
            assertEquals("宽顶栏重置「全部」必须仅发 1 个 HTTP 请求，实际=$resetRequests", 1, resetRequests.size)
            assertTrue("重置请求不得携带 typeid，实际=${resetRequests.single()}", !resetRequests.single().contains("typeid="))
            assertEquals(0, loadMoreCount.get())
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
