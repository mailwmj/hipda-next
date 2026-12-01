package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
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
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.HiThreadListLayout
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
 * U26 帖子列表头像布局、斑马格开关、窄宽度阶梯与通栏选中高亮专项 Roborazzi 截图基线（共 11 张）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class U26ThreadListScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val refDate = LocalDate.of(2026, 12, 1)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u26_avatar_forum_w411_light() = captureForumAvatar(
        name = "u26_avatar_forum_w411_light",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        zebra = true,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u26_avatar_forum_w411_dark() = captureForumAvatar(
        name = "u26_avatar_forum_w411_dark",
        themeMode = HiThemeMode.DARK,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        zebra = true,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u26_avatar_forum_w411_oled_pure_black() = captureForumAvatar(
        name = "u26_avatar_forum_w411_oled_pure_black",
        themeMode = HiThemeMode.DARK,
        pureBlack = true,
        lightBackground = HiLightBackground.STANDARD,
        zebra = true,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u26_avatar_forum_w411_warm_paper() = captureForumAvatar(
        name = "u26_avatar_forum_w411_warm_paper",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.WARM_PAPER,
        zebra = true,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u26_avatar_forum_w411_zebra_off_light() = captureForumAvatar(
        name = "u26_avatar_forum_w411_zebra_off_light",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        zebra = false,
        selectedTid = null,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800)
    fun u26_avatar_forum_w340_30sp_scale130_light() = captureForumAvatar(
        name = "u26_avatar_forum_w340_30sp_scale130_light",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        zebra = true,
        selectedTid = null,
        fontSizeStep = HiFontSizeStep.STEP_10,
        fontScale = 1.3f,
    )

    @Test
    @Config(qualifiers = "w239dp-h420dp-xhdpi")
    fun u26_narrow_row_w239_light() = captureNarrowRows("u26_narrow_row_w239_light", 239.dp)

    @Test
    @Config(qualifiers = "w219dp-h420dp-xhdpi")
    fun u26_narrow_row_w219_light() = captureNarrowRows("u26_narrow_row_w219_light", 219.dp)

    @Test
    @Config(qualifiers = "w160dp-h420dp-xhdpi")
    fun u26_narrow_row_w160_light() = captureNarrowRows("u26_narrow_row_w160_light", 160.dp)

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun u26_selected_row_w749_light() = captureForumAvatar(
        name = "u26_selected_row_w749_light",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        zebra = true,
        selectedTid = "3002",
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun u26_selected_row_w749_dark() = captureForumAvatar(
        name = "u26_selected_row_w749_dark",
        themeMode = HiThemeMode.DARK,
        pureBlack = false,
        lightBackground = HiLightBackground.STANDARD,
        zebra = true,
        selectedTid = "3002",
    )

    private fun captureNarrowRows(name: String, width: Dp) {
        val rows = listOf(
            ThreadListItem(
                ThreadSummary("n1", "单行短标题窄宽校验", null, "数码", false, false, false, "alpha_user", "1", null, "2026-12-01", "2026-12-01 09:30", "alpha_user", "18", "420", false, 1),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("n2", "双行较长帖子标题验证窄中栏 239/219/160dp 阶梯退让与截断效果", null, "讨论", false, false, true, "super_long_author_name", "2", null, "2025-12-31", "2025-12-31", "super_long_author_name", "999", "12345", false, 5),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("n3", "选中态已读帖子在窄宽度下通栏方角展示", null, "折腾", false, false, false, "nas_builder", "3", null, "2026-11-30", "2026-11-30 18:00", "nas_builder", "64", "2180", false, 3),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("n4", "关闭斑马格时的缩进分隔线位置对照行", null, "生活", false, false, false, "coffee_note", "4", null, "2026-11-28", "2026-11-28 11:00", "coffee_note", "12", "340", false, 1),
                isVisited = false,
            ),
        )
        composeRule.setContent {
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                pureBlack = false,
                threadListLayout = HiThreadListLayout.AVATAR,
                threadListZebra = false,
                seed = HiColorPresets.Brand.toSeed(),
            ) {
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    val indent = resolveThreadRowDividerStartIndent(HiThreadListLayout.AVATAR, width, allowAvatarLayout = true)
                    Column(Modifier.width(width).background(MaterialTheme.colorScheme.background).padding(vertical = 4.dp)) {
                        rows.forEachIndexed { idx, item ->
                            val isSel = idx == 2
                            val nextSel = idx + 1 == 2
                            ThreadListRow(
                                item = item,
                                rowIndex = idx,
                                selected = isSel,
                                compactLayout = width < FORUM_COMPACT_ROW_WIDTH_THRESHOLD,
                                referenceDate = refDate,
                                availableWidth = width,
                                onClick = {},
                            )
                            if (idx < rows.lastIndex && !isSel && !nextSel) {
                                HorizontalDivider(
                                    Modifier.padding(start = indent),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                    thickness = 0.5.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureHiSnapshot(name)
    }

    private fun captureForumAvatar(
        name: String,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        lightBackground: HiLightBackground,
        zebra: Boolean,
        selectedTid: String?,
        fontSizeStep: HiFontSizeStep = HiFontSizeStep.DEFAULT,
        fontScale: Float? = null,
    ) {
        val followedForums = ForumMetadataRegistry.DefaultFollowedForumIds
        val viewModel = ForumViewModel(
            threadListRepository = StaticAvatarThreadListRepository(),
            searchRepository = OfflineSearchRepository(),
            settingsRepository = RecordingSettingsRepository(),
            authRepository = OfflineAuthRepository(),
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { refDate },
        )
        composeRule.setContent {
            val baseDensity = LocalDensity.current
            val effectiveDensity = if (fontScale != null) Density(baseDensity.density, fontScale) else baseDensity
            CompositionLocalProvider(
                LocalDensity provides effectiveDensity,
                LocalHiImageLoader provides OfflineTestImageLoader,
            ) {
                HiTheme(
                    themeMode = themeMode,
                    pureBlack = pureBlack,
                    lightBackground = lightBackground,
                    fontSizeStep = fontSizeStep,
                    threadListLayout = HiThreadListLayout.AVATAR,
                    threadListZebra = zebra,
                    seed = HiColorPresets.Brand.toSeed(),
                ) {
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

    private class StaticAvatarThreadListRepository : ThreadListRepository {
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private val items: List<ThreadListItem> = listOf(
            ThreadListItem(
                ThreadSummary("3001", "【公告】2026 冬季版规更新与客户端使用建议汇总", "#EE1B2E", "公告", true, false, false, "站务组", "1", null, "2026-12-01", "2026-12-01 10:25", "站务组", "128", "6.4k", false, 5, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("3002", "Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 流畅度实测记录", null, "数码", false, false, false, "linus_cn", "2", null, "2026-12-01", "2026-12-01 09:40", "mira", "64", "2180", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("3003", "单行短标题顶对齐对照", null, null, false, false, false, "old_timer", "3", null, "2026-11-30", "2026-11-30 21:15", "kane", "31", "940", false, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("3004", "周末大家最常看哪几个版块？来投个票统计下默认关注排序", "#3C9D40", "讨论", false, false, true, "poll_host", "4", null, "2026-11-28", "2026-11-28 18:05", "yuki", "89", "3120", false, 4, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("3005", "秋日山脊徒步实拍：富士直出色彩与便携三脚架选购心得", null, "摄影", false, false, false, "shutter_bug", "5", null, "2026-11-26", "2026-11-26 14:20", "lens", "45", "1620", true, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("3006", "低功耗 HomeLab 静音机箱风道改造与硬盘休眠功耗实测", null, "折腾", false, false, false, "nas_builder", "6", null, "2025-11-20", "2025-11-20 11:10", "dev", "72", "2850", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("3007", "手冲耶加雪菲水温分段萃取笔记：浅烘豆风味平衡实践", null, "生活", false, false, false, "coffee_note", "7", null, "2026-11-22", "2026-11-22 08:30", "barista", "19", "710", false, 1),
                isVisited = false,
            ),
        )

        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }
        override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
        override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult {
            stateFor(query).value = ThreadListLoadState(query, items, 1, 2, true, 1, offlinePageMeta(), isLoading = false)
            return ThreadListBatchResult(query, false, items.map(ThreadListItem::summary), items, 1, 2, true, 1, offlinePageMeta())
        }
        override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
        override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
        override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { l -> l.map { ThreadListItem(it, false) } }
    }
}
