package net.jejer.hipda.feature.mine

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.test.onRoot
import net.jejer.hipda.R
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.offlinePageMeta
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.UiError
import net.jejer.hipda.feature.common.UiErrorAction
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.parser.simplelist.MyThreadItem
import net.jejer.hipda.parser.simplelist.MyThreadsPage
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「我的」菜单、收藏、我的帖子、浏览历史和分页状态的截图基线。 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class MineScreenshotTest {

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_menu_w411_light() = captureMine("mine_menu_w411_light", HiThemeMode.LIGHT) {
        MineMenuScreen(
            account = SavedAccount("10000", "HiPDA_User", "0".repeat(32), lastLoginAt = 1L),
            onAccountClick = {},
            onSelectSubEntry = {},
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_menu_w411_dark() = captureMine("mine_menu_w411_dark", HiThemeMode.DARK) {
        MineMenuScreen(
            account = null,
            onAccountClick = {},
            onSelectSubEntry = {},
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_favorites_w411_light() = captureMine("mine_favorites_w411_light", HiThemeMode.LIGHT) {
        FavoritesScreenContent(favoritesState(), showBack = true, onBack = {})
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_favorites_w411_dark() = captureMine("mine_favorites_w411_dark", HiThemeMode.DARK) {
        FavoritesScreenContent(favoritesState(), showBack = true, onBack = {})
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun mine_favorites_threepane_w933_light() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(richSampleContent = true)
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), HiDatabase::class.java).build()
        try {
            val renderer = SearchMinePaneRendererImpl(
                searchRepository = harness.searchRepo,
                favoriteRepository = ScreenshotFavoriteRepository(),
                browseHistoryDao = db.browseHistoryDao(),
                authRepository = harness.authRepo,
                settingsRepository = harness.settingsRepo,
                siteAccessGateway = harness.gateway,
            )
            harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.FavoritesAndAttention)
            setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread,
                        notifyUnreadCountFlow = harness.notifyUnread,
                        searchMinePaneRenderer = renderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            onNodeWithText(favoriteItems.first().title).assertIsDisplayed()
            onNodeWithTag(HiShellTestTags.PaneDivider).assertIsDisplayed()
            onRoot().captureHiSnapshot("mine_favorites_threepane_w933_light")
        } finally {
            db.close()
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_threads_w411_light() = captureMyPosts("mine_threads_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_threads_w411_dark() = captureMyPosts("mine_threads_w411_dark", HiThemeMode.DARK)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_history_w411_light() = captureHistory("mine_history_w411_light", HiThemeMode.LIGHT)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_history_w411_dark() = captureHistory("mine_history_w411_dark", HiThemeMode.DARK)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun mine_history_w933_dark() = captureHistory("mine_history_w933_dark", HiThemeMode.DARK)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_favorites_footer_failed_w411_light() = captureMine("mine_favorites_footer_failed_w411_light", HiThemeMode.LIGHT) {
        FavoritesScreenContent(favoritesState(failed = true), showBack = true, onBack = {})
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun mine_favorites_empty_w411_light() = captureMine("mine_favorites_empty_w411_light", HiThemeMode.LIGHT) {
        FavoritesScreenContent(
            uiState = FavoritesUiState(
                selectedKind = FavoriteKind.FAVORITE,
                isSignedIn = true,
                tabs = mapOf(
                    FavoriteKind.FAVORITE to PagedTabState(items = emptyList(), page = 1, hasMore = false, hasLoadedOnce = true),
                ),
            ),
            showBack = true,
            onBack = {},
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun mine_favorites_error_w933_dark() = captureMine("mine_favorites_error_w933_dark", HiThemeMode.DARK) {
        FavoritesScreenContent(
            uiState = FavoritesUiState(
                selectedKind = FavoriteKind.FAVORITE,
                isSignedIn = true,
                tabs = mapOf(
                    FavoriteKind.FAVORITE to PagedTabState(
                        items = emptyList(),
                        hasLoadedOnce = true,
                        error = UiError(R.string.common_error_network, "SocketTimeoutException: connect timed out", UiErrorAction.Retry),
                    ),
                ),
            ),
            showBack = false,
            onBack = null,
        )
    }

    private fun favoritesState(failed: Boolean = false) = FavoritesUiState(
        selectedKind = FavoriteKind.FAVORITE,
        isSignedIn = true,
        tabs = mapOf(
            FavoriteKind.FAVORITE to PagedTabState(
                items = favoriteItems,
                page = 1,
                hasMore = failed,
                hasLoadedOnce = true,
                error = if (failed) UiError(R.string.common_error_network, action = UiErrorAction.Retry) else null,
            ),
        ),
    )

    private fun captureHistory(name: String, themeMode: HiThemeMode) {
        val today = LocalDate.of(2026, 11, 29)
        fun historyTime(date: LocalDate): Long =
            date.atTime(9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val items = listOf(
            BrowseHistoryEntity("1002", "Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 流畅度实测记录", "2", "Discovery", "linus_cn", historyTime(today)),
            BrowseHistoryEntity("1005", "秋日山脊徒步实拍：富士直出色彩与便携三脚架选购心得", "50", "DC,NB,MP3,Gadgets", "shutter_bug", historyTime(today.minusDays(1))),
            BrowseHistoryEntity("1007", "手冲耶加雪菲水温分段萃取笔记：浅烘豆风味平衡实践", "25", "吃喝玩乐", "coffee_note", historyTime(today.minusDays(3))),
            BrowseHistoryEntity("1008", "客制化机械键盘消音棉与卫星轴润脂对比记录（附实测录音）", "7", "Geek Talks", "keycap_fan", historyTime(today.minusYears(1))),
        )
        captureMine(name, themeMode) {
            BrowseHistoryScreenContent(
                uiState = BrowseHistoryUiState(isLoading = false, items = items),
                showBack = name.contains("w411"),
                onBack = {},
                referenceDate = today,
            )
        }
    }

    private fun captureMyPosts(name: String, themeMode: HiThemeMode) {
        val harness = MultiPaneTestHarness()
        val searchRepository = object : SearchRepository by OfflineSearchRepository() {
            override suspend fun getMyThreads(page: Int, priority: AccessPriority) = MyThreadsResult.Success(
                page,
                MyThreadsPage(
                    maxPage = 1,
                    items = listOf(
                        MyThreadItem("2001", "通勤折叠屏一周体验与外屏输入记录", "刚刚", "Discovery"),
                        MyThreadItem("2002", "分享一套机械键盘消音改造方案", "昨天", "Geek Talks"),
                        MyThreadItem("2003", "墨水屏阅读器选购笔记", "2025-11-25 14:20", "E-INK"),
                    ),
                    meta = offlinePageMeta(),
                    hasTable = true,
                ),
            )
        }
        val vm = MyPostsViewModel(searchRepository, harness.authRepo, harness.gateway)
        captureMine(name, themeMode) {
            MyPostsPane(vm, ShellSidebarEntry.MyThreads, false, true, {}, {}, {}, {})
        }
    }

    private class ScreenshotFavoriteRepository : FavoriteRepository {
        override val favoriteTids = MutableStateFlow(favoriteItems.map { it.tid }.toSet())
        override val attentionTids = MutableStateFlow(emptySet<String>())
        override fun isFavorite(tid: String) = tid in favoriteTids.value
        override fun isAttention(tid: String) = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority) =
            FavoriteListResult.Success(kind, page, FavoritesListPage(1, favoriteItems, offlinePageMeta()))
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority) = error("Unused")
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority) = error("Unused")
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority) = error("Unused")
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority) = error("Unused")
    }

    private companion object {
        val favoriteItems = listOf(
            FavoriteThreadItem("3468951", "2026 冬季版规更新与客户端常用技巧整理", "08:30", "Discovery"),
            FavoriteThreadItem("3468902", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", "昨天", "Geek Talks"),
            FavoriteThreadItem("3468810", "今年读完最推荐的五本非虚构电子书与墨水屏排版心得", "2025-11-24 19:40", "E-INK"),
            FavoriteThreadItem("3468740", "长途自驾秋季赏枫路线与沿途补能服务区实测攻略", "2025-11-23 14:10", "吃喝玩乐"),
        )
    }

    private fun captureMine(
        name: String,
        themeMode: HiThemeMode,
        content: @Composable () -> Unit,
    ) = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = themeMode, seed = HiColorPresets.Brand.toSeed()) {
                content()
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot(name)
    }
}
