package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.R
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.app.OfflineAuthRepository
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.RecordingSettingsRepository
import net.jejer.hipda.feature.app.offlinePageMeta
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.mine.FavoritesScreenContent
import net.jejer.hipda.feature.mine.FavoritesUiState
import net.jejer.hipda.feature.mine.PagedTabState
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.designsystem.state.HiEmptyState
import net.jejer.hipda.ui.shell.ForumMetadataRegistry
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiSidebarAccount
import net.jejer.hipda.ui.shell.HiSidebarState
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U25 帖子列表斑马格与 OLED 纯黑回退专项 Roborazzi 截图基线（共 4 张）：
 * 1. `thread_zebra_forum_w411_light`：411×891 浅色论坛列表（满宽斑马交替、无分隔线、含置顶/未读/已读）
 * 2. `thread_zebra_forum_w411_dark`：411×891 深色论坛列表（满宽斑马交替、无分隔线）
 * 3. `thread_zebra_forum_w749_oled_pure_black`：749×559 紧凑三栏 OLED 纯黑含选中行（无斑马、保留分隔线、紧邻选中行隐藏分隔线、圆角高亮）
 * 4. `thread_zebra_mine_w411_oled_pure_black`：411×891 OLED 纯黑收藏列表（`MineThreadRow` 关闭斑马、保留 `MineThreadDivider`）
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ThreadListZebraScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_zebra_forum_w411_light() = captureForumZebra(
        name = "thread_zebra_forum_w411_light",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_zebra_forum_w411_dark() = captureForumZebra(
        name = "thread_zebra_forum_w411_dark",
        themeMode = HiThemeMode.DARK,
        pureBlack = false,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun thread_zebra_forum_w749_oled_pure_black() = captureForumZebra(
        name = "thread_zebra_forum_w749_oled_pure_black",
        themeMode = HiThemeMode.DARK,
        pureBlack = true,
        selectedTid = "1002",
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_zebra_mine_w411_oled_pure_black() {
        val items = listOf(
            FavoriteThreadItem("3468951", "2026 冬季版规更新与客户端常用技巧整理", "08:30", "Discovery"),
            FavoriteThreadItem("3468902", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", "昨天", "Geek Talks"),
            FavoriteThreadItem("3468810", "今年读完最推荐的五本非虚构电子书与墨水屏排版心得", "2025-11-24 19:40", "E-INK"),
            FavoriteThreadItem("3468740", "长途自驾秋季赏枫路线与沿途补能服务区实测攻略", "2025-11-23 14:10", "吃喝玩乐"),
            FavoriteThreadItem("3468688", "客制化机械键盘消音棉与卫星轴润脂对比记录（附实测录音）", "2025-11-22 21:05", "Geek Talks"),
        )
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                FavoritesScreenContent(
                    uiState = FavoritesUiState(
                        selectedKind = FavoriteKind.FAVORITE,
                        isSignedIn = true,
                        tabs = mapOf(
                            FavoriteKind.FAVORITE to PagedTabState(items = items, page = 1, hasMore = false, hasLoadedOnce = true),
                        ),
                    ),
                    showBack = true,
                    onBack = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.assertGlassSurfaceCountAtMost(0)
        composeRule.onRoot().captureHiSnapshot("thread_zebra_mine_w411_oled_pure_black")
    }

    private fun captureForumZebra(
        name: String,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        selectedTid: String?,
    ) {
        val followedForums = ForumMetadataRegistry.DefaultFollowedForumIds
        val viewModel = ForumViewModel(
            threadListRepository = StaticZebraThreadListRepository(),
            searchRepository = OfflineSearchRepository(),
            settingsRepository = RecordingSettingsRepository(),
            authRepository = OfflineAuthRepository(),
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { java.time.LocalDate.of(2026, 11, 26) },
        )
        composeRule.setContent {
            HiTheme(
                themeMode = themeMode,
                pureBlack = pureBlack,
                seed = HiColorPresets.Brand.toSeed(),
            ) {
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                        sidebarState = HiSidebarState(
                            selectedEntry = ShellSidebarEntry.Forum(2),
                            followedForumIds = followedForums,
                            unreadSmsCount = 2,
                            unreadNotifyCount = 5,
                            account = HiSidebarAccount(username = "HiPDA"),
                        ),
                        managesGlassSource = { it == ShellDestination.Forum },
                    ) { _, padding ->
                        val state = rememberLazyListState()
                        val chromeSpec = ForumChromeSpec(
                            showForumTabs = !paneLayout.isSidebar,
                            useGlassTopBar = true,
                            externalGlassState = shellGlassState,
                        )
                        val forumSlot: @Composable (Modifier) -> Unit = { slotModifier ->
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = chromeSpec,
                                selectedTid = selectedTid,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                modifier = slotModifier,
                                listState = state,
                                contentPadding = padding,
                                shellContentScope = this,
                                viewModel = viewModel,
                            )
                        }
                        if (paneLayout.hasDetailPane) {
                            Row(Modifier.fillMaxSize()) {
                                forumSlot(Modifier.width(paneLayout.middlePaneWidthDp.dp).fillMaxHeight())
                                Box(Modifier.width(0.5.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    HiEmptyState(stringResource(R.string.shell_empty_select_thread))
                                }
                            }
                        } else {
                            forumSlot(Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
        composeRule.onRoot().captureHiSnapshot(name)
    }

    private class StaticZebraThreadListRepository : ThreadListRepository {
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private val items: List<ThreadListItem> = listOf(
            ThreadListItem(
                ThreadSummary("1001", "【公告】2026 冬季版规更新与客户端使用建议汇总", null, "公告", true, false, false, "站务组", "1", null, "2026-11-20", "10分钟前", "站务组", "128", "6.4k", false, 5),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1002", "Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 流畅度实测记录", null, "数码", false, true, false, "linus_cn", "2", null, "2026-11-26", "刚刚", "mira", "64", "2180", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1003", "已读标题对比度校准样例：深色与 OLED 纯黑模式下与未读清晰可辨", null, null, false, false, false, "old_timer", "3", null, "2026-11-25", "18分钟前", "kane", "31", "940", false, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("1004", "周末大家最常看哪几个版块？来投个票统计下默认关注排序", null, "投票", false, false, true, "poll_host", "4", null, "2026-11-25", "35分钟前", "yuki", "89", "3120", false, 4),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1005", "秋日山脊徒步实拍：富士直出色彩与便携三脚架选购心得", null, "摄影", false, false, false, "shutter_bug", "5", null, "2026-11-25", "1小时前", "lens", "45", "1620", true, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("1006", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", null, "折腾", false, false, false, "nas_builder", "6", null, "2026-11-24", "2小时前", "dev", "72", "2850", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1007", "手冲耶加雪菲水温分段萃取笔记：浅烘豆风味平衡实践", null, "生活", false, false, false, "coffee_note", "7", null, "2026-11-24", "3小时前", "barista", "19", "710", false, 1),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1008", "客制化机械键盘消音棉与卫星轴润脂对比记录（附实测录音）", null, null, false, false, false, "keycap_fan", "8", null, "2026-11-24", "5小时前", "tactile", "53", "1940", true, 2),
                isVisited = true,
            ),
        )

        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }

        override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) =
            refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult {
            stateFor(query).value = ThreadListLoadState(query, items, 1, 2, true, 1, offlinePageMeta(), isLoading = false)
            return ThreadListBatchResult(query, false, items.map(ThreadListItem::summary), items, 1, 2, true, 1, offlinePageMeta())
        }

        override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) =
            refresh(query, minVisibleItems, maxAutoBackfillPages, priority)

        override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
        override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { l -> l.map { ThreadListItem(it, false) } }
    }
}
