package net.jejer.hipda.feature.mine

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.*
import net.jejer.hipda.data.favorite.*
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.network.*
import net.jejer.hipda.data.network.access.*
import net.jejer.hipda.data.search.*
import net.jejer.hipda.data.settings.*
import net.jejer.hipda.feature.common.LocalPaneSnackbarController
import net.jejer.hipda.feature.common.SingleHostPaneSnackbarController
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.parser.simplelist.MyRepliesPage
import net.jejer.hipda.parser.simplelist.MyReplyItem
import net.jejer.hipda.parser.simplelist.MyThreadItem
import net.jejer.hipda.parser.simplelist.MyThreadsPage
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.feedback.HiSnackbarHost
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 「我的」子页核心交互自动化测试（验收 2：收藏/关注 MockWebServer 取消与撤销恢复、我的帖子单栏/宽屏与 targetPid、浏览历史离线 Room 删除/清空撤销、未登录原地登录、零毛玻璃）。 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class MinePagesBehaviorTest {

    @get:Rule
    val composeRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: HiDatabase
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private val clients = mutableListOf<OkHttpClient>()
    private val testAccount = SavedAccount("10000", "HiUser", "0".repeat(32), lastLoginAt = 2_000L)

    @Before
    fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(ctx)
        database = Room.inMemoryDatabaseBuilder(ctx, HiDatabase::class.java).allowMainThreadQueries().build()
        server = MockWebServer().apply { start() }
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        clients.forEach {
            it.dispatcher.cancelAll()
            it.dispatcher.executorService.shutdownNow()
            it.connectionPool.evictAll()
        }
        clients.clear()
        server.close()
        database.close()
    }

    @Test
    fun mineMenu_triggersAccountAndAllFourSubEntriesWithMin48dpTouchTargets() {
        var accountClicks = 0
        val selected = mutableListOf<ShellSidebarEntry>()

        composeRule.setContent {
            HiTheme(HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                MineMenuScreen(
                    account = testAccount,
                    onAccountClick = { accountClicks++ },
                    onSelectSubEntry = selected::add,
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("HiUser").assertIsDisplayed().performClick()
        assertEquals(1, accountClicks)

        val entries = listOf(
            "收藏与关注" to ShellSidebarEntry.FavoritesAndAttention,
            "我的帖子" to ShellSidebarEntry.MyThreads,
            "浏览历史" to ShellSidebarEntry.History,
            "设置" to ShellSidebarEntry.Settings,
        )
        for ((label, expected) in entries) {
            val node = composeRule.onNodeWithText(label).assertIsDisplayed()
            val bounds = node.fetchSemanticsNode().boundsInRoot
            assertTrue("$label 触控区高度必须 ≥ 48dp", with(composeRule.density) { bounds.height.toDp() } >= 48.dp)
            node.performClick()
            assertEquals(expected, selected.last())
        }
        composeRule.assertGlassSurfaceCountAtMost(0)
    }

    @Test
    fun favoritesAndAttention_removeAndUndoRestoresViaMockWebServer() {
        val recordedTargets = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target
                recordedTargets += target
                return when {
                    target.contains("item=favorites&type=thread") -> gbkHtmlResponse(
                        favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, listOf("7001" to "收藏主题一", "7002" to "收藏主题二")),
                    )
                    target.contains("item=attention&type=thread") -> gbkHtmlResponse(
                        favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.ATTENTION, listOf("8001" to "关注主题一")),
                    )
                    target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                    target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
                    target.contains("item=attention&action=remove") -> gbkXmlResponse("已取消对此主题的关注。")
                    target.contains("item=attention&action=add") -> gbkXmlResponse("指定主题已成功加入到关注列表中。")
                    else -> MockResponse(code = 404)
                }
            }
        }

        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)
        val opened = mutableListOf<ThreadNavArgs>()

        composeRule.setContent {
            MineTestHost {
                FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = opened::add, onOpenLogin = {})
            }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("收藏主题一").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.assertGlassSurfaceCountAtMost(0)

        // 点击进入帖子
        composeRule.onNodeWithText("收藏主题二").performClick()
        assertEquals(listOf(ThreadNavArgs("7002", "收藏主题二", forumName = "Discovery")), opened)

        // 取消收藏 -> 立即移除 + Snackbar “已取消收藏” + “撤销”恢复
        composeRule.onAllNodesWithContentDescription("取消收藏").assertCountEquals(0)
        removeFavoriteFromMenu("收藏主题一")
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("已取消收藏").fetchSemanticsNodes().isNotEmpty() && !favRepo.isFavorite("7001")
        }
        composeRule.onNodeWithText("收藏主题一").assertDoesNotExist()
        assertFalse(favRepo.isFavorite("7001"))

        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("收藏主题一").fetchSemanticsNodes().isNotEmpty() && favRepo.isFavorite("7001")
        }
        assertTrue(recordedTargets.any { it.contains("item=favorites&action=remove") && it.contains("tid=7001") })
        assertTrue(recordedTargets.any { it.contains("item=favorites&action=add") && it.contains("tid=7001") })

        // 切至“关注”标签 -> 取消关注 + “撤销”恢复
        composeRule.onNodeWithText("关注").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("关注主题一").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithContentDescription("取消关注").assertDoesNotExist()
        removeFavoriteFromMenu("关注主题一", "取消关注")
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("已取消关注").fetchSemanticsNodes().isNotEmpty() && !favRepo.isAttention("8001")
        }
        composeRule.onNodeWithText("关注主题一").assertDoesNotExist()
        assertFalse(favRepo.isAttention("8001"))

        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("关注主题一").fetchSemanticsNodes().isNotEmpty() && favRepo.isAttention("8001")
        }
        assertTrue(recordedTargets.any { it.contains("item=attention&action=remove") && it.contains("tid=8001") })
        assertTrue(recordedTargets.any { it.contains("item=attention&action=add") && it.contains("tid=8001") })
    }

    @Test
    fun favorites_consecutiveCancel7001Then7002_undoRestoresOnly7002AtOriginalPosition() {
        server.dispatcher = standardFavoritesDispatcher(
            listOf("7001" to "收藏甲", "7002" to "收藏乙", "7003" to "收藏丙"),
        )
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)
        val tokens = CopyOnWriteArrayList<FavoriteUndoToken>()
        val collectJob = scope.launch(Dispatchers.Unconfined) {
            viewModel.snackbarEvents.collect { if (it is FavoritesSnackbarEvent.Removed) tokens += it.token }
        }
        try {
            composeRule.setContent {
                MineTestHost {
                    FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = {}, onOpenLogin = {})
                }
            }
            waitUntilIdleAnd {
                viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003") &&
                    composeRule.onAllNodesWithText("收藏甲").fetchSemanticsNodes().isNotEmpty()
            }

            // 连续取消 7001、7002
            removeFavoriteFromMenu("收藏甲")
            composeRule.waitForIdle()
            removeFavoriteFromMenu("收藏乙")
            waitUntilIdleAnd {
                tokens.size == 2 && !favRepo.isFavorite("7001") && !favRepo.isFavorite("7002") &&
                    composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
            }

            // 旧令牌（7001）已确认，不能再撤销
            viewModel.undoRemove(tokens[0].id)
            composeRule.waitForIdle()
            assertEquals(listOf("7003"), viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid })

            // 点击当前 Snackbar「撤销」只恢复 7002，且回到 7003 之前
            composeRule.onNodeWithText("撤销").performClick()
            waitUntilIdleAnd {
                favRepo.isFavorite("7002") &&
                    viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7002", "7003") &&
                    composeRule.onAllNodesWithText("收藏乙").fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(favRepo.isFavorite("7001"))
            assertEquals(setOf("7002", "7003"), favRepo.favoriteTids.value)
            val y7002 = composeRule.onNodeWithText("收藏乙").fetchSemanticsNode().positionInRoot.y
            val y7003 = composeRule.onNodeWithText("收藏丙").fetchSemanticsNode().positionInRoot.y
            assertTrue("7002 必须排在 7003 之前", y7002 < y7003)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun favorites_cancel7002Then7001_undoRestores7001InOrderAndFallbackRankPreservesOrder() {
        val failRemove7002 = java.util.concurrent.atomic.AtomicBoolean(false)
        val remove7002Gate = CountDownLatch(1)
        val remove7002Entered = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target
                return when {
                    target.contains("item=favorites&type=thread") -> gbkHtmlResponse(
                        favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, listOf("7001" to "收藏甲", "7002" to "收藏乙", "7003" to "收藏丙")),
                    )
                    target.contains("item=favorites&action=remove") && target.contains("tid=7002") && failRemove7002.get() -> {
                        remove7002Entered.countDown()
                        remove7002Gate.await(5, TimeUnit.SECONDS)
                        gbkXmlResponse("操作失败，请稍后重试。")
                    }
                    target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                    target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
                    else -> MockResponse(code = 404)
                }
            }
        }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)

        composeRule.setContent {
            MineTestHost {
                FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = {}, onOpenLogin = {})
            }
        }
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003") &&
                composeRule.onAllNodesWithText("收藏甲").fetchSemanticsNodes().isNotEmpty()
        }

        // 1) 先取消 7002、再取消 7001，然后点撤销 -> 恢复 7001，顺序为 [7001, 7003]
        removeFavoriteFromMenu("收藏乙")
        composeRule.waitForIdle()
        removeFavoriteFromMenu("收藏甲")
        waitUntilIdleAnd {
            !favRepo.isFavorite("7002") && !favRepo.isFavorite("7001") &&
                composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            favRepo.isFavorite("7001") &&
                viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7003")
        }
        assertFalse(favRepo.isFavorite("7002"))
        assertEquals(setOf("7001", "7003"), favRepo.favoriteTids.value)

        // 2) 锚点消失时按原序秩回插：重新加载 [7001, 7002, 7003]，先取消 7002（锚点 7001，网络失败延迟返回），再取消 7001 -> 回滚 7002 必须落回 [7002, 7003] 而非 [7003, 7002]
        viewModel.refresh(FavoriteKind.FAVORITE)
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003") &&
                composeRule.onAllNodesWithText("收藏乙").fetchSemanticsNodes().isNotEmpty()
        }
        failRemove7002.set(true)
        removeFavoriteFromMenu("收藏乙")
        assertTrue(remove7002Entered.await(5, TimeUnit.SECONDS))
        removeFavoriteFromMenu("收藏甲")
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7003")
        }
        remove7002Gate.countDown()
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7002", "7003")
        }
    }

    @Test
    fun favorites_cancelWhileGetListInFlight_doesNotResurrectRemovedItem() {
        val listCalls = AtomicInteger(0)
        val secondListStarted = CountDownLatch(1)
        val releaseSecondList = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val target = request.target
                return when {
                    target.contains("item=favorites&type=thread") -> {
                        if (listCalls.incrementAndGet() == 2) {
                            secondListStarted.countDown()
                            releaseSecondList.await(5, TimeUnit.SECONDS)
                        }
                        gbkHtmlResponse(
                            favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, listOf("7001" to "收藏甲", "7002" to "收藏乙", "7003" to "收藏丙")),
                        )
                    }
                    target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                    else -> MockResponse(code = 404)
                }
            }
        }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)

        composeRule.setContent {
            MineTestHost {
                FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = {}, onOpenLogin = {})
            }
        }
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003") &&
                composeRule.onAllNodesWithText("收藏甲").fetchSemanticsNodes().isNotEmpty()
        }

        // 发起在途刷新 getList（服务端仍返回旧数据 [7001, 7002, 7003]），期间取消 7001
        viewModel.refresh(FavoriteKind.FAVORITE)
        assertTrue(secondListStarted.await(5, TimeUnit.SECONDS))
        removeFavoriteFromMenu("收藏甲")
        waitUntilIdleAnd { !favRepo.isFavorite("7001") }

        // 放行在途 getList 返回，7001 绝不复活
        releaseSecondList.countDown()
        waitUntilIdleAnd { !viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).isRefreshing }
        assertEquals(listOf("7002", "7003"), viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid })
        assertEquals(setOf("7002", "7003"), favRepo.favoriteTids.value)
        composeRule.onNodeWithText("收藏甲").assertDoesNotExist()

        // 跨组件直接调用仓库 remove(7002)，列表通过 favoriteTids 实时同步剔除
        runBlocking { favRepo.remove(FavoriteKind.FAVORITE, "7002") }
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7003")
        }
    }

    @Test
    fun rE10R2S1_favorites_refreshReordersFirstPage_cancelTopAndUndoRestoresAtFirstPosition() {
        val serverItems = java.util.concurrent.atomic.AtomicReference(
            listOf("7001" to "收藏甲", "7002" to "收藏乙", "7003" to "收藏丙"),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.contains("item=favorites&type=thread") -> gbkHtmlResponse(
                    favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, serverItems.get()),
                )
                request.target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                request.target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
                else -> MockResponse(code = 404)
            }
        }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)

        composeRule.setContent {
            MineTestHost {
                FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = {}, onOpenLogin = {})
            }
        }
        waitUntilIdleAnd {
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003") &&
                composeRule.onAllNodesWithText("收藏甲").fetchSemanticsNodes().isNotEmpty()
        }

        // 刷新首页返回重排新序 [7003, 7001, 7002]（无活跃撤销令牌且无在途变更 -> 重建秩表）
        serverItems.set(listOf("7003" to "收藏丙", "7001" to "收藏甲", "7002" to "收藏乙"))
        viewModel.refresh(FavoriteKind.FAVORITE)
        waitUntilIdleAnd {
            val tab = viewModel.uiState.value.tabState(FavoriteKind.FAVORITE)
            !tab.isRefreshing && tab.items.map { it.tid } == listOf("7003", "7001", "7002")
        }

        // 取消首位 7003 后立即点「撤销」-> 必须精确恢复回第 1 位 [7003, 7001, 7002]
        removeFavoriteFromMenu("收藏丙")
        waitUntilIdleAnd {
            !favRepo.isFavorite("7003") &&
                viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002") &&
                composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            favRepo.isFavorite("7003") &&
                viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.size == 3 &&
                composeRule.onAllNodesWithText("收藏丙").fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(
            "刷新首页重排后撤销首位 7003 必须回到第 1 位，绝不得按旧秩落回末尾",
            listOf("7003", "7001", "7002"),
            viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid },
        )
        val y7003 = composeRule.onNodeWithText("收藏丙").fetchSemanticsNode().positionInRoot.y
        val y7001 = composeRule.onNodeWithText("收藏甲").fetchSemanticsNode().positionInRoot.y
        val y7002 = composeRule.onNodeWithText("收藏乙").fetchSemanticsNode().positionInRoot.y
        assertTrue("界面渲染顺序必须为 7003 < 7001 < 7002（实测 $y7003, $y7001, $y7002）", y7003 < y7001 && y7001 < y7002)
    }

    @Test
    fun rM6PolishS1_unmountingFavoritesPaneWhileUndoInFlight_expiresTokenAndRebuildsRanks() {
        val serverItems = java.util.concurrent.atomic.AtomicReference(
            listOf("7001" to "收藏甲", "7002" to "收藏乙", "7003" to "收藏丙"),
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.contains("item=favorites&type=thread") -> gbkHtmlResponse(
                    favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, serverItems.get()),
                )
                request.target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                request.target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
                else -> MockResponse(code = 404)
            }
        }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)
        val emittedTokens = mutableListOf<FavoriteUndoToken>()
        val collectJob = scope.launch(Dispatchers.Unconfined) {
            viewModel.snackbarEvents.collect {
                if (it is FavoritesSnackbarEvent.Removed) emittedTokens += it.token
            }
        }
        var showFavorites by mutableStateOf(true)
        try {
            composeRule.setContent {
                MineTestHost {
                    if (showFavorites) {
                        FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = {}, onOpenLogin = {})
                    }
                }
            }
            waitUntilIdleAnd {
                viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003") &&
                    composeRule.onAllNodesWithText("收藏甲").fetchSemanticsNodes().isNotEmpty()
            }

            // 取消首位 7001，10 秒撤销条在途（未超时）立即切离页面
            removeFavoriteFromMenu("收藏甲")
            waitUntilIdleAnd {
                !favRepo.isFavorite("7001") &&
                    emittedTokens.size == 1 &&
                    composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
            }

            showFavorites = false
            composeRule.waitForIdle()

            // try/finally 必须立即过期令牌，旧令牌无法再撤回 7001
            viewModel.undoRemove(emittedTokens[0].id)
            composeRule.waitForIdle()
            assertEquals("切离页面后旧撤销令牌必须失效", listOf("7002", "7003"), viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid })

            // 后续刷新返回重排新序 [7003, 7002] -> 活跃令牌已为 false，秩表应重建
            serverItems.set(listOf("7003" to "收藏丙", "7002" to "收藏乙"))
            viewModel.refresh(FavoriteKind.FAVORITE)
            waitUntilIdleAnd {
                val tab = viewModel.uiState.value.tabState(FavoriteKind.FAVORITE)
                !tab.isRefreshing && tab.items.map { it.tid } == listOf("7003", "7002")
            }

            // 回到收藏页取消首位 7003 后立即点撤销 -> 必须恢复回第 1 位 [7003, 7002]
            showFavorites = true
            waitUntilIdleAnd { composeRule.onAllNodesWithText("收藏丙").fetchSemanticsNodes().isNotEmpty() }
            removeFavoriteFromMenu("收藏丙")
            waitUntilIdleAnd {
                !favRepo.isFavorite("7003") &&
                    composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("撤销").performClick()
            waitUntilIdleAnd {
                favRepo.isFavorite("7003") &&
                    viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.size == 2 &&
                    composeRule.onAllNodesWithText("收藏丙").fetchSemanticsNodes().isNotEmpty()
            }

            assertEquals(listOf("7003", "7002"), viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid })
            val y7003 = composeRule.onNodeWithText("收藏丙").fetchSemanticsNode().positionInRoot.y
            val y7002 = composeRule.onNodeWithText("收藏乙").fetchSemanticsNode().positionInRoot.y
            assertTrue("重排后撤销首位 7003 必须回到第 1 位（y7003=$y7003, y7002=$y7002）", y7003 < y7002)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun rM6PolishS1_refreshErrorPreemptingUndo_invalidatesTokenAndAllowsRankRebuild() {
        val serverItems = java.util.concurrent.atomic.AtomicReference(
            listOf("7001" to "收藏甲", "7002" to "收藏乙", "7003" to "收藏丙"),
        )
        val failNextList = java.util.concurrent.atomic.AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.contains("item=favorites&type=thread") -> {
                    if (failNextList.compareAndSet(true, false)) {
                        MockResponse(code = 500, body = "server error")
                    } else {
                        gbkHtmlResponse(
                            favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, serverItems.get()),
                        )
                    }
                }
                request.target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                request.target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
                else -> MockResponse(code = 404)
            }
        }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)
        val emittedTokens = mutableListOf<FavoriteUndoToken>()
        val emittedErrors = mutableListOf<FavoritesSnackbarEvent.ActionError>()
        val uiJob = scope.launch(Dispatchers.Unconfined) { viewModel.uiState.collect {} }
        val eventJob = scope.launch(Dispatchers.Unconfined) {
            viewModel.snackbarEvents.collect { ev ->
                when (ev) {
                    is FavoritesSnackbarEvent.Removed -> emittedTokens += ev.token
                    is FavoritesSnackbarEvent.ActionError -> emittedErrors += ev
                }
            }
        }
        try {
            // 不挂载 FavoritesPane，隔离验证刷新报错 ActionError 路径调用 undoManager.invalidate()
            waitUntilIdleAnd {
                viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid } == listOf("7001", "7002", "7003")
            }

            val item7001 = viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.first()
            viewModel.removeItem(FavoriteKind.FAVORITE, item7001)
            waitUntilIdleAnd { !favRepo.isFavorite("7001") && emittedTokens.size == 1 }

            // 触发刷新报错 -> ActionError 必须同步调用 undoManager.invalidate()
            failNextList.set(true)
            viewModel.refresh(FavoriteKind.FAVORITE)
            waitUntilIdleAnd {
                !viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).isRefreshing && emittedErrors.isNotEmpty()
            }

            // 旧令牌必须失效
            viewModel.undoRemove(emittedTokens[0].id)
            composeRule.waitForIdle()
            assertEquals("刷新报错顶替后旧令牌必须失效", listOf("7002", "7003"), viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid })

            // 下次刷新返回重排 [7003, 7002] -> 因活跃令牌已归 false，秩表应重建
            serverItems.set(listOf("7003" to "收藏丙", "7002" to "收藏乙"))
            viewModel.refresh(FavoriteKind.FAVORITE)
            waitUntilIdleAnd {
                val tab = viewModel.uiState.value.tabState(FavoriteKind.FAVORITE)
                !tab.isRefreshing && tab.items.map { it.tid } == listOf("7003", "7002")
            }

            // 移除首位 7003 再用新令牌撤销 -> 必须恢复回第 1 位 [7003, 7002]
            val item7003 = viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.first()
            viewModel.removeItem(FavoriteKind.FAVORITE, item7003)
            waitUntilIdleAnd { !favRepo.isFavorite("7003") && emittedTokens.size == 2 }
            viewModel.undoRemove(emittedTokens[1].id)
            waitUntilIdleAnd {
                favRepo.isFavorite("7003") && viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.size == 2
            }

            assertEquals("ActionError invalidate 后重排撤销首位 7003 必须回到第 1 位", listOf("7003", "7002"), viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).items.map { it.tid })
        } finally {
            eventJob.cancel()
            uiJob.cancel()
        }
    }

    @Test
    fun myPosts_singlePaneShowsDualTabsAndReplyCarriesTargetPid_sidebarHidesDuplicateTabs() {
        val authRepo = MutableAuthRepo(testAccount)
        val searchRepo = FakeMyPostsSearchRepo(
            threads = listOf(MyThreadItem("9001", "我发布的主题", "2026-11-26", "Discovery")),
            replies = listOf(MyReplyItem("9002", "778899", "我回复的讨论帖", "这是我的回复预览", "2026-11-26", "Geek Talks")),
        )
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val singleVm = MyPostsViewModel(searchRepo, authRepo, gateway)
        val switchedEntries = mutableListOf<ShellSidebarEntry>()
        val opened = mutableListOf<ThreadNavArgs>()

        composeRule.setContent {
            MineTestHost {
                MyPostsPane(
                    viewModel = singleVm,
                    entry = ShellSidebarEntry.MyThreads,
                    isSidebar = false,
                    showBack = true,
                    onBack = {},
                    onSelectMineEntry = switchedEntries::add,
                    onOpenThread = opened::add,
                    onOpenLogin = {},
                )
            }
        }
        composeRule.waitForIdle()

        // 单栏下显示“主题 | 回复”双标签
        composeRule.onNodeWithText("主题").assertIsDisplayed()
        composeRule.onNodeWithText("回复").assertIsDisplayed()
        composeRule.onNodeWithText("我发布的主题").assertIsDisplayed()
        composeRule.assertGlassSurfaceCountAtMost(0)

        // 切到“回复”标签并点击回复项，验证携带 targetPid
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(ShellSidebarEntry.MyReplies), switchedEntries)
        composeRule.onNodeWithText("我回复的讨论帖").assertIsDisplayed().performClick()
        assertEquals(listOf(ThreadNavArgs("9002", "我回复的讨论帖", forumName = "Geek Talks", targetPid = "778899")), opened)
    }

    @Test
    fun myPosts_wideSidebar_hidesDuplicateTabsAndShowsSingleEntry() {
        val authRepo = MutableAuthRepo(testAccount)
        val searchRepo = FakeMyPostsSearchRepo(
            threads = emptyList(),
            replies = listOf(MyReplyItem("9010", "556677", "宽屏侧栏我的回复项", "回复摘录", "昨天", "Discovery")),
        )
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val wideVm = MyPostsViewModel(searchRepo, authRepo, gateway, initialTab = MyPostsTab.Replies)
        val opened = mutableListOf<ThreadNavArgs>()

        composeRule.setContent {
            MineTestHost {
                MyPostsPane(
                    viewModel = wideVm,
                    entry = ShellSidebarEntry.MyReplies,
                    isSidebar = true,
                    showBack = false,
                    onBack = null,
                    onSelectMineEntry = {},
                    onOpenThread = opened::add,
                    onOpenLogin = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("我的回复").assertIsDisplayed()
        composeRule.onNodeWithText("主题").assertDoesNotExist()
        composeRule.onNodeWithText("回复").assertDoesNotExist()
        composeRule.onNodeWithText("宽屏侧栏我的回复项").assertIsDisplayed().performClick()
        assertEquals("556677", opened.single().targetPid)
        composeRule.assertGlassSurfaceCountAtMost(0)
    }

    @Test
    fun favorites_stalledNextPage_pausesShortListAutoLoadAndResumesOnLoadMoreButton() {
        val authRepo = MutableAuthRepo(testAccount)
        val requestedPages = CopyOnWriteArrayList<Int>()
        val meta = DiscuzPageMeta(DiscuzSessionInfo(true, testAccount.uid, testAccount.username), "fh", null, PromptCounts())
        val item1 = FavoriteThreadItem("7001", "收藏首屏帖", "2026-11-26 09:30", "Discovery")
        val item3 = FavoriteThreadItem("7003", "收藏第三页新帖", "2026-11-25 10:00", "Geek Talks")
        val pagedFavRepo = object : FavoriteRepository {
            override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(setOf("7001", "7003")).asStateFlow()
            override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet<String>()).asStateFlow()
            override fun isFavorite(tid: String): Boolean = tid in favoriteTids.value
            override fun isAttention(tid: String): Boolean = false
            override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult {
                requestedPages += page
                return when (page) {
                    1 -> FavoriteListResult.Success(kind, 1, FavoritesListPage(5, listOf(item1), meta))
                    // 第 2 页无新增可见条目但服务端声明 maxPage=5：必须暂停短列表自动续载，禁止连拉第 3/4/5 页
                    2 -> FavoriteListResult.Success(kind, 2, FavoritesListPage(5, listOf(item1), meta))
                    else -> FavoriteListResult.Success(kind, page, FavoritesListPage(page, listOf(item3), meta))
                }
            }
            override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority) =
                FavoriteSyncResult.Success(kind, favoriteTids.value, 1, 1, 0L)
            override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority) =
                FavoriteMutationResult.Success(kind, tid, "ok")
            override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority) =
                FavoriteMutationResult.Success(kind, tid, "ok")
            override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority) =
                FavoriteMutationResult.Success(kind, tid, "ok")
        }
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val viewModel = FavoritesViewModel(pagedFavRepo, authRepo, gateway)

        composeRule.setContent {
            MineTestHost {
                FavoritesPane(viewModel, showBack = true, onBack = {}, onOpenThread = {}, onOpenLogin = {})
            }
        }
        composeRule.waitForIdle()

        assertEquals("收藏无增量续载后必须停在第 2 页，不得自动连拉第 3 页", listOf(1, 2), requestedPages)
        assertTrue(viewModel.uiState.value.tabState(FavoriteKind.FAVORITE).autoLoadMorePaused)
        composeRule.onNodeWithText("加载更多").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(1, 2, 3), requestedPages)
        composeRule.onNodeWithText("收藏第三页新帖").assertIsDisplayed()
        composeRule.onNodeWithText("没有更多了").assertIsDisplayed()
        composeRule.onNodeWithText("加载更多").assertDoesNotExist()
    }

    @Test
    fun myPosts_stalledNextPage_pausesShortListAutoLoadAndResumesOnLoadMoreButton() {
        val authRepo = MutableAuthRepo(testAccount)
        val meta = DiscuzPageMeta(DiscuzSessionInfo(true, testAccount.uid, testAccount.username), "fh", null, PromptCounts())
        val item1 = MyThreadItem("9101", "我的首屏主题", "2026-11-26", "Discovery")
        val item3 = MyThreadItem("9103", "我的第三页主题", "2026-11-24", "Geek Talks")
        val searchRepo = FakeMyPostsSearchRepo(
            threads = listOf(item1),
            replies = emptyList(),
            pagedThreads = mapOf(
                1 to MyThreadsResult.Success(1, MyThreadsPage(5, listOf(item1), meta, hasTable = true)),
                2 to MyThreadsResult.Success(2, MyThreadsPage(5, listOf(item1), meta, hasTable = true)),
                3 to MyThreadsResult.Success(3, MyThreadsPage(3, listOf(item3), meta, hasTable = true)),
            ),
        )
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val viewModel = MyPostsViewModel(searchRepo, authRepo, gateway)

        composeRule.setContent {
            MineTestHost {
                MyPostsPane(viewModel, ShellSidebarEntry.MyThreads, false, true, {}, {}, {}, {})
            }
        }
        composeRule.waitForIdle()

        assertEquals("我的帖子无增量续载后必须停在第 2 页，不得自动连拉第 3 页", listOf(1, 2), searchRepo.requestedThreadPages)
        assertTrue(viewModel.uiState.value.tabState(MyPostsTab.Threads).autoLoadMorePaused)
        composeRule.onNodeWithText("加载更多").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(1, 2, 3), searchRepo.requestedThreadPages)
        composeRule.onNodeWithText("我的第三页主题").assertIsDisplayed()
        composeRule.onNodeWithText("没有更多了").assertIsDisplayed()
        composeRule.onNodeWithText("加载更多").assertDoesNotExist()
    }

    @Test
    fun browseHistory_worksOfflineAndRestoresRoomOnSingleDeleteAndClearAllUndo() {
        val dao = database.browseHistoryDao()
        val e1 = BrowseHistoryEntity("101", "离线历史一", "2", "Discovery", "alice", 1_764_100_000_000L)
        val e2 = BrowseHistoryEntity("102", "离线历史二", "6", "Buy & Sell", "bob", 1_764_090_000_000L)
        val e3 = BrowseHistoryEntity("103", "离线历史三", "7", "Geek Talks", "carol", 1_764_080_000_000L)
        runBlocking { dao.upsert(e1); dao.upsert(e2); dao.upsert(e3) }

        val vm = BrowseHistoryViewModel(dao)
        val opened = mutableListOf<ThreadNavArgs>()
        composeRule.setContent {
            MineTestHost {
                BrowseHistoryPane(vm, showBack = true, onBack = {}, onOpenThread = opened::add)
            }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("离线历史一").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithText("离线历史一").assertIsDisplayed().performClick()
        assertEquals(listOf(ThreadNavArgs("101", "离线历史一", 2, "Discovery", "alice")), opened)
        composeRule.assertGlassSurfaceCountAtMost(0)

        // 单条删除 + 撤销完整恢复 Room 记录
        val deleteButton = composeRule.onAllNodesWithContentDescription("删除")[1]
        deleteButton.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("已删除").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("离线历史二").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithText("离线历史二").assertDoesNotExist()
        assertEquals(listOf("101", "103"), runBlocking { dao.observeRecent(10).first().map { it.tid } })

        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("离线历史二").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf(e1, e2, e3), runBlocking { dao.observeRecent(10).first() })

        // 一键清空 -> 空态 “暂无浏览历史” -> 撤销完整恢复全部 Room 记录
        composeRule.onNodeWithText("清空").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("暂无浏览历史").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(runBlocking { dao.observeRecent(10).first().isEmpty() })

        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("离线历史一").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("离线历史三").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf(e1, e2, e3), runBlocking { dao.observeRecent(10).first() })
    }

    @Test
    fun browseHistory_twoDeletesThenUndo_restoresOnlySecondRecordInOrder() {
        val dao = database.browseHistoryDao()
        val entries = (1..4).map { i ->
            BrowseHistoryEntity("$i", "历史帖子 $i", "2", "Discovery", "alice", 1_764_100_000_000L - i)
        }
        runBlocking { entries.forEach { dao.upsert(it) } }
        val vm = BrowseHistoryViewModel(dao)
        composeRule.setContent {
            MineTestHost { BrowseHistoryPane(vm, showBack = false, onBack = null, onOpenThread = {}) }
        }
        waitUntilIdleAnd { composeRule.onAllNodesWithContentDescription("删除").fetchSemanticsNodes().size == 4 }

        composeRule.onAllNodesWithContentDescription("删除")[1].performClick()
        waitUntilIdleAnd { composeRule.onAllNodesWithContentDescription("删除").fetchSemanticsNodes().size == 3 }
        composeRule.onAllNodesWithContentDescription("删除")[1].performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithContentDescription("删除").fetchSemanticsNodes().size == 2 &&
                composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().size == 1
        }
        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd { composeRule.onAllNodesWithText("历史帖子 3").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("历史帖子 2").assertDoesNotExist()
        assertEquals(listOf(entries[0], entries[2], entries[3]), runBlocking { dao.observeRecent(10).first() })
    }

    @Test
    fun secondaryThreadRows_formatHistoryAndRawSiteTimeAgainstFixedDate() {
        val today = LocalDate.of(2026, 11, 29)
        val nearDates = listOf(today, today.minusDays(1), today.minusDays(2), today.minusYears(1))
        val entries = nearDates.mapIndexed { i, date ->
            val timestamp = date.atTime(9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            BrowseHistoryEntity("$i", "历史帖子 $i", "2", "Discovery", "alice", timestamp)
        }
        composeRule.setContent {
            MineTestHost {
                Column {
                    MineThreadRow(title = "非标准站点时间", time = "5分钟前", referenceDate = today, onClick = {})
                    BrowseHistoryScreenContent(
                        uiState = BrowseHistoryUiState(isLoading = false, items = entries),
                        referenceDate = today,
                    )
                }
            }
        }
        listOf("09:05", "昨天", "11-27", "2025-11-29", "5分钟前").forEach {
            composeRule.onNodeWithText(it).assertIsDisplayed()
        }
        composeRule.onAllNodesWithText("Discovery · alice").assertCountEquals(4)
        val layouts = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("09:05", useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertTrue("应能读取次级行时间 TextLayoutResult", layouts.isNotEmpty())
        assertEquals("次级行时间必须启用 tnum", "tnum", layouts.first().layoutInput.style.fontFeatureSettings)
    }

    @Test
    fun mineThreadRow_formatsRawSiteTimeFourTiersAndPassthroughWithTnum() {
        val today = LocalDate.of(2026, 11, 29)
        composeRule.setContent {
            MineTestHost {
                Column {
                    MineThreadRow(title = "今日帖", forumName = "Discovery", author = "alice", time = "2026-11-29 08:05", referenceDate = today, onClick = {})
                    MineThreadRow(title = "昨日帖", forumName = "Geek Talks", time = "2026-11-28 21:15", referenceDate = today, onClick = {})
                    MineThreadRow(title = "当年帖", author = "bob", time = "2026-06-03 14:20", referenceDate = today, onClick = {})
                    MineThreadRow(title = "跨年帖", forumName = "E-INK", author = "carol", time = "2025-11-24 19:40", referenceDate = today, onClick = {})
                    MineThreadRow(title = "透传帖", forumName = "吃喝玩乐", time = "10分钟前", referenceDate = today, onClick = {})
                }
            }
        }
        listOf("08:05", "昨天", "06-03", "2025-11-24", "10分钟前").forEach { expected ->
            val node = composeRule.onNodeWithText(expected, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            assertTrue("应能读取 $expected TextLayoutResult", layouts.isNotEmpty())
            assertEquals("$expected 必须启用 tnum", "tnum", layouts.first().layoutInput.style.fontFeatureSettings)
        }
        composeRule.onNodeWithText("Discovery · alice").assertIsDisplayed()
        composeRule.onNodeWithText("Geek Talks").assertIsDisplayed()
        composeRule.onNodeWithText("bob").assertIsDisplayed()
        composeRule.onNodeWithText("E-INK · carol").assertIsDisplayed()
    }

    /** #3：收藏与关注 / 浏览历史点顶栏标题滚回顶部（含减动效 0ms 单帧校验），返回箭头与清空按钮不误触发滚顶。 */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun mineTopBar_tapTitleScrollsToTop_andButtonsDoNotTriggerScroll() = net.jejer.hipda.testing.withAnimatorDurationScale(0f) {
        val dao = database.browseHistoryDao()
        runBlocking {
            for (i in 1..30) {
                dao.upsert(BrowseHistoryEntity("${200 + i}", "历史滚顶条目 $i", "2", "Discovery", "user$i", 1_764_200_000_000L - i * 1000L))
            }
        }
        val historyVm = BrowseHistoryViewModel(dao)
        var historyListState: androidx.compose.foundation.lazy.LazyListState? = null
        var backClicks = 0

        setContent {
            MineTestHost {
                val state = rememberLazyListState()
                historyListState = state
                BrowseHistoryPane(historyVm, showBack = true, onBack = { backClicks++ }, onOpenThread = {}, listState = state)
            }
        }
        waitUntil(timeoutMillis = 5_000L) {
            onAllNodesWithText("历史滚顶条目 1").fetchSemanticsNodes().isNotEmpty()
        }

        val hState = requireNotNull(historyListState)
        runOnIdle { hState.requestScrollToItem(15, 32) }
        waitForIdle()
        assertTrue(hState.firstVisibleItemIndex >= 15)

        // 点击返回按钮不误触发滚顶
        onNodeWithContentDescription("返回").performClick()
        waitForIdle()
        assertEquals(1, backClicks)
        assertTrue(hState.firstVisibleItemIndex >= 15)

        // 减动效 0ms 单帧校验：单击「浏览历史」顶栏标题一帧滚回 (0, 0)
        mainClock.autoAdvance = false
        try {
            onNodeWithText("浏览历史").performClick()
            mainClock.advanceTimeByFrame()
            assertEquals(0, hState.firstVisibleItemIndex)
            assertEquals(0, hState.firstVisibleItemScrollOffset)
            assertEquals(1, backClicks)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    /** #3：收藏与关注页点顶栏空白滚回当前活跃标签顶部，点击返回按钮不误触发滚顶。 */
    @Test
    fun favoritesTopBar_tapTitleScrollsActiveTabToTop() {
        val favItems = (1..25).map { idx -> "${7100 + idx}" to "收藏滚顶帖 $idx" }
        server.dispatcher = standardFavoritesDispatcher(favItems)
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val viewModel = FavoritesViewModel(favRepo, authRepo, gateway)
        var favListState: androidx.compose.foundation.lazy.LazyListState? = null
        var backClicks = 0

        composeRule.setContent {
            MineTestHost {
                val state = rememberLazyListState()
                favListState = state
                FavoritesPane(viewModel, showBack = true, onBack = { backClicks++ }, onOpenThread = {}, onOpenLogin = {}, listState = state)
            }
        }
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("收藏滚顶帖 1").fetchSemanticsNodes().isNotEmpty()
        }

        val state = requireNotNull(favListState)
        composeRule.runOnIdle { state.requestScrollToItem(12, 24) }
        composeRule.waitForIdle()
        assertTrue(state.firstVisibleItemIndex >= 12)

        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        assertEquals(1, backClicks)
        assertTrue(state.firstVisibleItemIndex >= 12)

        composeRule.onNodeWithText("收藏与关注").performClick()
        composeRule.waitForIdle()
        assertEquals(0, state.firstVisibleItemIndex)
        assertEquals(0, state.firstVisibleItemScrollOffset)
    }

    /** #4：收藏/关注长按弹出「转到最新回复」与「取消收藏/取消关注」（走统一撤销令牌）；我的帖子（主题/回复）与浏览历史长按直达末页。 */
    @Test
    fun mineLists_longPress_favoritesShowsActionMenuWithUndo_andMyPostsAndHistoryOpenLastPageDirectly() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.contains("item=favorites&type=thread") -> gbkHtmlResponse(
                    favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, listOf("7201" to "长按收藏帖一", "7202" to "长按收藏帖二")),
                )
                request.target.contains("item=attention&type=thread") -> gbkHtmlResponse(
                    favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.ATTENTION, listOf("8201" to "长按关注帖一")),
                )
                request.target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
                request.target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
                request.target.contains("item=attention&action=remove") -> gbkXmlResponse("已取消对此主题的关注。")
                request.target.contains("item=attention&action=add") -> gbkXmlResponse("指定主题已成功加入到关注列表中。")
                else -> MockResponse(code = 404)
            }
        }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val favVm = FavoritesViewModel(favRepo, authRepo, gateway)

        val myPostsRepo = FakeMyPostsSearchRepo(
            threads = listOf(MyThreadItem("9301", "长按我的主题", "2026-11-26", "Discovery")),
            replies = listOf(MyReplyItem("9302", "889900", "长按我的回复", "回复预览", "2026-11-26", "Geek Talks")),
        )
        val myPostsVm = MyPostsViewModel(myPostsRepo, authRepo, gateway)

        val dao = database.browseHistoryDao()
        runBlocking { dao.upsert(BrowseHistoryEntity("9401", "长按浏览历史帖", "2", "Discovery", "alice", 1_764_100_000_000L)) }
        val historyVm = BrowseHistoryViewModel(dao)

        val opened = mutableListOf<ThreadNavArgs>()
        var screenMode by mutableStateOf(0)

        composeRule.setContent {
            MineTestHost {
                when (screenMode) {
                    0 -> FavoritesPane(favVm, showBack = true, onBack = {}, onOpenThread = opened::add, onOpenLogin = {})
                    1 -> MyPostsPane(myPostsVm, ShellSidebarEntry.MyThreads, false, true, {}, {}, opened::add, {})
                    else -> BrowseHistoryPane(historyVm, showBack = true, onBack = {}, onOpenThread = opened::add)
                }
            }
        }
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("长按收藏帖一").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. 收藏：单击 openLastPage=false；长按弹窗点「转到最新回复」-> openLastPage=true
        composeRule.onNodeWithText("长按收藏帖一").performClick()
        assertFalse(opened.last().openLastPage)

        composeRule.onNodeWithText("长按收藏帖一").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("转到最新回复").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("7201", opened.last().tid)
        assertTrue("收藏长按菜单「转到最新回复」必须触发 openLastPage=true", opened.last().openLastPage)

        // 收藏长按菜单点「取消收藏」走既有可撤销路径
        composeRule.onNodeWithText("长按收藏帖一").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("取消收藏").assertIsDisplayed().performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("已取消收藏").fetchSemanticsNodes().isNotEmpty() && !favRepo.isFavorite("7201")
        }
        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("长按收藏帖一").fetchSemanticsNodes().isNotEmpty() && favRepo.isFavorite("7201")
        }

        // 2. 关注：长按弹窗点「转到最新回复」-> openLastPage=true，点「取消关注」走既有可撤销路径
        composeRule.onNodeWithText("关注").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("长按关注帖一").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("长按关注帖一").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("转到最新回复").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals("8201", opened.last().tid)
        assertTrue("关注长按菜单「转到最新回复」必须触发 openLastPage=true", opened.last().openLastPage)

        composeRule.onNodeWithText("长按关注帖一").performTouchInput { longClick() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("取消关注").assertIsDisplayed().performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("已取消关注").fetchSemanticsNodes().isNotEmpty() && !favRepo.isAttention("8201")
        }
        composeRule.onNodeWithText("撤销").performClick()
        waitUntilIdleAnd {
            composeRule.onAllNodesWithText("长按关注帖一").fetchSemanticsNodes().isNotEmpty() && favRepo.isAttention("8201")
        }

        // 3. 我的帖子（主题 & 回复）：单击 openLastPage=false，长按 openLastPage=true
        screenMode = 1
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("长按我的主题").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("长按我的主题").performClick()
        assertFalse(opened.last().openLastPage)
        composeRule.onNodeWithText("长按我的主题").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("9301", opened.last().tid)
        assertTrue("我的主题长按必须触发 openLastPage=true", opened.last().openLastPage)

        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("长按我的回复").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("长按我的回复").performClick()
        assertFalse(opened.last().openLastPage)
        composeRule.onNodeWithText("长按我的回复").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("9302", opened.last().tid)
        assertTrue("我的回复长按必须触发 openLastPage=true", opened.last().openLastPage)

        // 4. 浏览历史：单击 openLastPage=false，长按 openLastPage=true
        screenMode = 2
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("长按浏览历史帖").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("长按浏览历史帖").performClick()
        assertFalse(opened.last().openLastPage)
        composeRule.onNodeWithText("长按浏览历史帖").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("9401", opened.last().tid)
        assertTrue("浏览历史长按必须触发 openLastPage=true", opened.last().openLastPage)
    }

    @Test
    fun browseHistory_singleDeleteThenClearAllThenUndo_restoresAllPreClearRecordsWithTimestampsAndOrder() {
        val dao = database.browseHistoryDao()
        val e1 = BrowseHistoryEntity("101", "历史一", "2", "Discovery", "alice", 1_764_100_300_000L)
        val e2 = BrowseHistoryEntity("102", "历史二", "6", "Buy & Sell", "bob", 1_764_100_200_000L)
        val e3 = BrowseHistoryEntity("103", "历史三", "7", "Geek Talks", "carol", 1_764_100_100_000L)
        runBlocking { dao.upsert(e1); dao.upsert(e2); dao.upsert(e3) }

        val vm = BrowseHistoryViewModel(dao)
        composeRule.setContent {
            MineTestHost { BrowseHistoryPane(vm, showBack = true, onBack = {}, onOpenThread = {}) }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("历史一").fetchSemanticsNodes().isNotEmpty()
        }

        // 先单删 e2，紧接着不等第一条 Snackbar 结束立刻点「清空」
        composeRule.onAllNodesWithContentDescription("删除")[1].performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("已删除").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("清空").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("暂无浏览历史").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("撤销").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(runBlocking { dao.observeRecent(10).first().isEmpty() })

        // 点「撤销」恢复清空前的全部记录 [e1, e3]（含精确时间戳与排序），已确认单删的 e2 不复活
        composeRule.onNodeWithText("撤销").performClick()
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("历史一").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("历史三").fetchSemanticsNodes().isNotEmpty()
        }
        val restored = runBlocking { dao.observeRecent(10).first() }
        assertEquals(listOf(e1, e3), restored)
        assertEquals(listOf(1_764_100_300_000L, 1_764_100_100_000L), restored.map { it.lastVisitedAt })
        composeRule.onNodeWithText("历史二").assertDoesNotExist()
    }

    @Test
    fun browseHistory_singleDeleteThenClearAll_previousSingleDeleteCanNoLongerBeUndone() {
        val dao = database.browseHistoryDao()
        val e1 = BrowseHistoryEntity("201", "记录甲", "2", "Discovery", "alice", 1_764_200_300_000L)
        val e2 = BrowseHistoryEntity("202", "记录乙", "6", "Buy & Sell", "bob", 1_764_200_200_000L)
        val e3 = BrowseHistoryEntity("203", "记录丙", "7", "Geek Talks", "carol", 1_764_200_100_000L)
        runBlocking { dao.upsert(e1); dao.upsert(e2); dao.upsert(e3) }

        val vm = BrowseHistoryViewModel(dao)
        val tokens = CopyOnWriteArrayList<BrowseHistoryUndoToken>()
        val collectJob = scope.launch(Dispatchers.Unconfined) {
            vm.snackbarEvents.collect { if (it is BrowseHistorySnackbarEvent.Deleted) tokens += it.token }
        }
        try {
            composeRule.setContent {
                MineTestHost { BrowseHistoryPane(vm, showBack = true, onBack = {}, onOpenThread = {}) }
            }
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("记录甲").fetchSemanticsNodes().isNotEmpty()
            }

            // 单删 e2（令牌 1），紧接着清空（令牌 2 取代令牌 1）
            composeRule.onAllNodesWithContentDescription("删除")[1].performClick()
            waitUntilIdleAnd { tokens.size == 1 }
            composeRule.onNodeWithText("清空").performClick()
            waitUntilIdleAnd {
                tokens.size == 2 && composeRule.onAllNodesWithText("暂无浏览历史").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(tokens[0].id != tokens[1].id)

            // 尝试撤销前一次单删令牌：必须无效，Room 维持空
            vm.undoDelete(tokens[0].id)
            composeRule.waitForIdle()
            assertTrue(runBlocking { dao.observeRecent(10).first().isEmpty() })
            composeRule.onNodeWithText("记录乙").assertDoesNotExist()
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun signedOut_showsInPlaceLoginPromptAndTriggersCallback() {
        val authRepo = MutableAuthRepo(initialAccount = null)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val favVm = FavoritesViewModel(favRepo, authRepo, gateway)
        var loginClicks = 0

        composeRule.setContent {
            MineTestHost {
                FavoritesPane(favVm, showBack = false, onBack = null, onOpenThread = {}, onOpenLogin = { loginClicks++ })
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("需要登录才能查看").assertIsDisplayed()
        composeRule.onNodeWithText("登录").assertIsDisplayed().performClick()
        assertEquals(1, loginClicks)
        composeRule.assertGlassSurfaceCountAtMost(0)
    }

    @Test
    fun rendererImpl_mountsHistoryAndMenuWithZeroGlass() {
        val dao = database.browseHistoryDao()
        runBlocking { dao.upsert(BrowseHistoryEntity("501", "渲染器直连历史", "2", "Discovery", "alice", 1_764_100_000_000L)) }
        val authRepo = MutableAuthRepo(testAccount)
        val (favRepo, gateway) = createMockWebFavoriteRepo(authRepo)
        val renderer = SearchMinePaneRendererImpl(
            searchRepository = FakeMyPostsSearchRepo(emptyList(), emptyList()),
            favoriteRepository = favRepo,
            browseHistoryDao = dao,
            authRepository = authRepo,
            settingsRepository = StaticSettingsRepo(AppSettings()),
            siteAccessGateway = gateway,
        )

        composeRule.setContent {
            MineTestHost {
                renderer.MineSubPageContent(
                    entry = ShellSidebarEntry.History,
                    isSidebar = true,
                    showBack = false,
                    onBack = null,
                    onSelectMineEntry = {},
                    onOpenThread = {},
                    onOpenLogin = {},
                    contentPadding = PaddingValues(0.dp),
                    listState = rememberLazyListState(),
                )
            }
        }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("渲染器直连历史").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("渲染器直连历史").assertIsDisplayed()
        composeRule.assertGlassSurfaceCountAtMost(0)
    }

    @androidx.compose.runtime.Composable
    private fun MineTestHost(content: @androidx.compose.runtime.Composable () -> Unit) {
        val snackbarHostState = remember { SnackbarHostState() }
        val controller = remember(snackbarHostState) { SingleHostPaneSnackbarController(snackbarHostState) }
        HiTheme(HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
            CompositionLocalProvider(LocalPaneSnackbarController provides controller) {
                Box(Modifier.fillMaxSize()) {
                    content()
                    HiSnackbarHost(hostState = snackbarHostState, bottomClearance = 16.dp)
                }
            }
        }
    }

    private fun removeFavoriteFromMenu(title: String, action: String = "取消收藏") {
        composeRule.onNodeWithText(title).performSemanticsAction(SemanticsActions.OnLongClick)
        composeRule.onNodeWithText(action).assertIsDisplayed().performClick()
    }

    private fun waitUntilIdleAnd(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        composeRule.waitUntil(timeoutMs) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            condition()
        }
    }

    private fun standardFavoritesDispatcher(items: List<Pair<String, String>>) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse = when {
            request.target.contains("item=favorites&type=thread") -> gbkHtmlResponse(
                favoriteListHtml(testAccount.uid, testAccount.username, FavoriteKind.FAVORITE, items),
            )
            request.target.contains("item=favorites&action=remove") -> gbkXmlResponse("此主题已成功从您的收藏夹中移除。")
            request.target.contains("item=favorites&action=add") -> gbkXmlResponse("此主题已成功添加到您的收藏夹中。")
            else -> MockResponse(code = 404)
        }
    }

    private fun createMockWebFavoriteRepo(authRepo: AuthRepository): Pair<DefaultFavoriteRepository, SiteAccessGateway> {
        val now = AtomicLong(1_700_000_000_000L)
        val client = HttpClientModule.provideOkHttpClient(
            siteCookieStore = InMemorySiteCookieStore { now.get() },
            userAgentProvider = UserAgentProvider { "Mozilla/5.0" },
            transportInterceptor = TransportInterceptor({ null }, { false }),
        ).also(clients::add)
        val gateway = SiteAccessGateway(client, ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }, { now.get() }, scope, 5.seconds)
        val settingsRepo = StaticSettingsRepo(AppSettings(forumServer = server.url("").toString().trimEnd('/')))
        val httpClient = ForumHttpClient(gateway, settingsRepo, authRepo)
        val dataStore = PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            scope = scope,
            produceFile = { File(tempFolder.newFolder(), "fav.preferences_pb") },
        )
        val repo = DefaultFavoriteRepository(httpClient, authRepo, FavoriteCacheStore(dataStore), { now.get() }, scope)
        return repo to gateway
    }

    private class MutableAuthRepo(initialAccount: SavedAccount?) : AuthRepository {
        private val accountFlow = MutableStateFlow(initialAccount)
        private val stateFlow = MutableStateFlow<AuthState>(initialAccount?.let(AuthState::SignedIn) ?: AuthState.SignedOut)
        override val currentAccount: StateFlow<SavedAccount?> = accountFlow.asStateFlow()
        override val savedAccounts: StateFlow<List<SavedAccount>> = accountFlow.map { listOfNotNull(it) }.stateIn(CoroutineScope(Dispatchers.Unconfined), SharingStarted.Eagerly, listOfNotNull(initialAccount))
        override val authState: StateFlow<AuthState> = stateFlow.asStateFlow()
        override var sessionEpoch: Long = if (initialAccount != null) 1L else 0L
        override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) = LoginResult.Failure("offline")
        override suspend fun switchAccount(uid: String) = LoginResult.Failure("offline")
        override suspend fun logout() { accountFlow.value = null; stateFlow.value = AuthState.SignedOut }
        override suspend fun removeAccount(uid: String) = Unit
        override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.NotLoggedIn
    }

    private class FakeMyPostsSearchRepo(
        private val threads: List<MyThreadItem>,
        private val replies: List<MyReplyItem>,
        private val pagedThreads: Map<Int, MyThreadsResult> = emptyMap(),
    ) : SearchRepository {
        val requestedThreadPages = CopyOnWriteArrayList<Int>()
        override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
        override suspend fun search(query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean) =
            SearchResult.Success(1, false, SearchPage(null, 1, emptyList(), meta()))
        override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority) =
            SearchResult.Success(1, false, SearchPage(null, 1, emptyList(), meta()))
        override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult {
            requestedThreadPages += page
            return pagedThreads[page] ?: MyThreadsResult.Success(page, MyThreadsPage(1, threads, meta(), hasTable = true))
        }
        override suspend fun getMyReplies(page: Int, priority: AccessPriority) =
            MyRepliesResult.Success(page, MyRepliesPage(1, replies, meta(), hasTable = true))
        override suspend fun recordSearchHistory(query: String) = emptyList<String>()
        override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
        override suspend fun restoreSearchHistory(query: String, index: Int) = emptyList<String>()
        override suspend fun clearSearchHistory() = Unit
        override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
        private fun meta() = DiscuzPageMeta(DiscuzSessionInfo(true, "10000", "HiUser"), "fh", null, PromptCounts())
    }

    private class StaticSettingsRepo(initial: AppSettings) : SettingsRepository {
        override val settings: Flow<AppSettings> = MutableStateFlow(initial)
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

    private companion object {
        val GBK: Charset = Charset.forName("GBK")

        fun gbkHtmlResponse(html: String): MockResponse = MockResponse.Builder()
            .code(200)
            .addHeader("Content-Type", "text/html; charset=gbk")
            .body(Buffer().write(html.toByteArray(GBK)))
            .build()

        fun gbkXmlResponse(message: String): MockResponse {
            val xml = """<?xml version="1.0" encoding="gbk"?><root><![CDATA[$message]]></root>"""
            return MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "text/xml; charset=gbk")
                .body(Buffer().write(xml.toByteArray(GBK)))
                .build()
        }

        fun favoriteListHtml(uid: String, username: String, kind: FavoriteKind, items: List<Pair<String, String>>): String {
            val rows = items.joinToString("\n") { (tid, title) ->
                """
                <tr>
                    <td class="selector"><input class="checkbox" type="checkbox" name="delete[]" value="$tid" /></td>
                    <th><a href="viewthread.php?tid=$tid" target="_blank">$title</a></th>
                    <td class="forum"><a href="forumdisplay.php?fid=2" target="_blank">Discovery</a></td>
                    <td class="nums">12</td>
                    <td class="lastpost"><cite><a href="space.php?uid=$uid">$username</a></cite><em>2026-11-26 09:30</em></td>
                </tr>
                """.trimIndent()
            }
            return """
                <html><body>
                <div id="umenu"><cite><a href="space.php?uid=$uid">$username</a></cite><a href="logging.php?action=logout&amp;formhash=a1b2c3d4">退出</a></div>
                <form method="post" action="my.php?item=${kind.itemParam}&amp;type=thread">
                <input type="hidden" name="formhash" value="a1b2c3d4" />
                <table class="datatable"><tbody>$rows</tbody></table>
                </form>
                </body></html>
            """.trimIndent()
        }
    }
}
