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
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.R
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
import net.jejer.hipda.feature.mine.PagedTabState
import net.jejer.hipda.feature.search.SearchScreenContent
import net.jejer.hipda.feature.search.SearchUiState
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiLightBackground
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
 * M3 版主高亮专项 Roborazzi 截图基线（共 4 张）：
 * 1. `thread_highlight_forum_w411_light`：411×891 浅色标准（偶/奇斑马底 × 红/绿/蓝/纯加粗/普通 × 未读与已读对照）
 * 2. `thread_highlight_forum_w411_warm_paper`：411×891 护眼暖纸浅色（验证护眼暖底高亮可读性与已读柔和区分）
 * 3. `thread_highlight_forum_w749_dark_selected`：749×559 深色紧凑三栏含选中高亮帖（验证深色斑马两底 + 选中圆角底校正）
 * 4. `thread_highlight_search_w411_oled_pure_black`：411×891 OLED 纯黑搜索结果（验证 SearchPane / MineThreadRow 颜色 + 加粗与纯黑分隔线共存）
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ThreadHighlightScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_highlight_forum_w411_light() = captureForumHighlight(
        name = "thread_highlight_forum_w411_light",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_highlight_forum_w411_warm_paper() = captureForumHighlight(
        name = "thread_highlight_forum_w411_warm_paper",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.WARM_PAPER,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun thread_highlight_forum_w749_dark_selected() = captureForumHighlight(
        name = "thread_highlight_forum_w749_dark_selected",
        themeMode = HiThemeMode.DARK,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        selectedTid = "2002",
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_highlight_search_w411_oled_pure_black() {
        val items = listOf(
            SearchItem("3057651", null, "hipda已迁移到新域名4d4y，版主置顶红字加粗公告", "站务重要迁移公告，所有版块同步展示版主红字加粗高亮。", "4d4y", "29", null, "10分钟前", "Discovery", titleColor = "#EE1B2E", isTitleBold = true),
            SearchItem("3477742", null, "我复刻的12元论坛客户端上架苹果App Store啦", "搜索结果支持 Discuz 绿字高亮并按 OLED 纯黑底色校准对比度。", "dev_ios", "108", null, "2小时前", "Discovery", titleColor = "#3C9D40", isTitleBold = true),
            SearchItem("3477810", null, "深紫高亮在纯黑背景自动提亮至 WCAG 4.5:1 可读档", null, "mod_purple", "205", null, "昨天", "Geek Talks", titleColor = "#8F2A90", isTitleBold = true),
            SearchItem("3477900", null, "纯加粗无色高亮结果：保持主文字色并提升为 Bold 字重", "验证无颜色属性仅设 font-weight: bold 的版主高亮条目。", "bold_only", "310", null, "2026-11-24 18:20", "E-INK", titleColor = null, isTitleBold = true),
            SearchItem("3477944", null, "普通搜索结果对照：常规 Medium 字重与 OLED 纯黑分隔线", "未设高亮样式的帖子保持默认主文字色与常规字重。", "normal_user", "412", null, "2026-11-23 14:10", "Buy & Sell"),
        )
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.DARK, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                SearchScreenContent(
                    uiState = SearchUiState(
                        query = "高亮",
                        fullText = true,
                        hasSubmitted = true,
                        results = PagedTabState(items = items, page = 1, hasMore = false, hasLoadedOnce = true),
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.assertGlassSurfaceCountAtMost(0)
        composeRule.onRoot().captureHiSnapshot("thread_highlight_search_w411_oled_pure_black")
    }

    private fun captureForumHighlight(
        name: String,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        lightBackground: HiLightBackground,
        selectedTid: String?,
    ) {
        val followedForums = ForumMetadataRegistry.DefaultFollowedForumIds
        val viewModel = ForumViewModel(
            threadListRepository = StaticHighlightThreadListRepository(),
            searchRepository = OfflineSearchRepository(),
            settingsRepository = RecordingSettingsRepository(),
            authRepository = OfflineAuthRepository(),
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { LocalDate.of(2026, 11, 30) },
        )
        composeRule.setContent {
            HiTheme(
                themeMode = themeMode,
                pureBlack = pureBlack,
                lightBackground = lightBackground,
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

    private class StaticHighlightThreadListRepository : ThreadListRepository {
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private val items: List<ThreadListItem> = listOf(
            ThreadListItem(
                ThreadSummary("2001", "【公告】hipda已迁移到新域名4d4y，版主置顶红字加粗高亮", "#EE1B2E", "公告", true, false, false, "站务组", "1", null, "2026-11-30", "10分钟前", "站务组", "128", "6.4k", false, 5, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("2002", "【精华】Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 绿字加粗实测", "#3C9D40", "数码", false, true, false, "linus_cn", "2", null, "2026-11-30", "刚刚", "mira", "64", "2180", true, 3, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("2003", "已读红字高亮：保留暖红略淡不变灰", "#EE1B2E", "版务", false, false, false, "mod_red", "3", null, "2026-11-29", "18分钟前", "kane", "31", "940", false, 2, isTitleBold = true),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("2004", "已读绿字高亮：奇行斑马柔和绿达标", "#3C9D40", "分享", false, false, false, "mod_green", "4", null, "2026-11-29", "35分钟前", "yuki", "89", "3120", false, 4, isTitleBold = true),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("2005", "【推荐】低功耗 HomeLab 静音机箱风道改造蓝字加粗帖", "#2B65B7", "折腾", false, false, false, "nas_builder", "5", null, "2026-11-29", "1小时前", "dev", "72", "2850", true, 3, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("2006", "已读蓝字高亮：保留蓝调区分已读灰", "#2B65B7", "摄影", false, false, false, "shutter_bug", "6", null, "2026-11-28", "2小时前", "lens", "45", "1620", true, 2, isTitleBold = true),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("2007", "纯加粗无色高亮：仅提升字重至 Bold", null, "讨论", false, false, false, "bold_host", "7", null, "2026-11-28", "3小时前", "barista", "19", "710", false, 1, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("2008", "普通未读帖对照：默认前景色与 Medium 字重", null, "生活", false, false, false, "coffee_note", "8", null, "2026-11-27", "5小时前", "tactile", "53", "1940", true, 2),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("2009", "普通已读帖对照：默认已读灰与 Normal 字重", null, null, false, false, false, "old_timer", "9", null, "2026-11-26", "昨天", "kane", "11", "420", false, 1),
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
