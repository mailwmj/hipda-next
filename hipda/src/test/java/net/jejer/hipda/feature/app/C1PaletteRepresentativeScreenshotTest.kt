package net.jejer.hipda.feature.app

import android.Manifest
import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.R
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
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.LightBackground
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.forum.ForumPane
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * C1 代表截图基线（共 12 张 `c1_rep_*`）：
 * 固定 `seed = HiColorPresets.Brand.id`（关闭跟随壁纸），覆盖
 * 标准 / 纯白 / 暖纸 / 淡绿 / 深色 / 纯黑 × 设置外观页 + 论坛列表。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class C1PaletteRepresentativeScreenshotTest {

    @Before
    fun grantNotificationPermission() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    // ---- 设置外观页（6 张） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun c1_rep_settings_appearance_standard() = captureSettingsAppearance(
        name = "c1_rep_settings_appearance_standard",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.STANDARD,
        settingLightBg = LightBackground.STANDARD,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun c1_rep_settings_appearance_pure_white() = captureSettingsAppearance(
        name = "c1_rep_settings_appearance_pure_white",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.PURE_WHITE,
        settingLightBg = LightBackground.PURE_WHITE,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun c1_rep_settings_appearance_warm_paper() = captureSettingsAppearance(
        name = "c1_rep_settings_appearance_warm_paper",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.WARM_PAPER,
        settingLightBg = LightBackground.WARM_PAPER,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun c1_rep_settings_appearance_pale_green() = captureSettingsAppearance(
        name = "c1_rep_settings_appearance_pale_green",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.PALE_GREEN,
        settingLightBg = LightBackground.PALE_GREEN,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun c1_rep_settings_appearance_dark() = captureSettingsAppearance(
        name = "c1_rep_settings_appearance_dark",
        themeMode = HiThemeMode.DARK,
        pureBlack = false,
        lightBg = HiLightBackground.STANDARD,
        settingLightBg = LightBackground.STANDARD,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun c1_rep_settings_appearance_pure_black() = captureSettingsAppearance(
        name = "c1_rep_settings_appearance_pure_black",
        themeMode = HiThemeMode.DARK,
        pureBlack = true,
        lightBg = HiLightBackground.STANDARD,
        settingLightBg = LightBackground.STANDARD,
    )

    // ---- 论坛列表（三栏展开含侧栏选中、斑马格与选中行，6 张） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun c1_rep_forum_standard() = captureForum(
        name = "c1_rep_forum_standard",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.STANDARD,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun c1_rep_forum_pure_white() = captureForum(
        name = "c1_rep_forum_pure_white",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.PURE_WHITE,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun c1_rep_forum_warm_paper() = captureForum(
        name = "c1_rep_forum_warm_paper",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.WARM_PAPER,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun c1_rep_forum_pale_green() = captureForum(
        name = "c1_rep_forum_pale_green",
        themeMode = HiThemeMode.LIGHT,
        pureBlack = false,
        lightBg = HiLightBackground.PALE_GREEN,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun c1_rep_forum_dark() = captureForum(
        name = "c1_rep_forum_dark",
        themeMode = HiThemeMode.DARK,
        pureBlack = false,
        lightBg = HiLightBackground.STANDARD,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun c1_rep_forum_pure_black() = captureForum(
        name = "c1_rep_forum_pure_black",
        themeMode = HiThemeMode.DARK,
        pureBlack = true,
        lightBg = HiLightBackground.STANDARD,
    )

    private fun captureSettingsAppearance(
        name: String,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        lightBg: HiLightBackground,
        settingLightBg: LightBackground,
    ) = withAnimatorDurationScale(0f) {
        val settings = AppSettings(
            themeMode = if (themeMode == HiThemeMode.DARK) ThemeMode.DARK else ThemeMode.LIGHT,
            pureBlack = pureBlack,
            lightBackground = settingLightBg,
            themeSeed = HiColorPresets.Brand.id,
        )
        setContent {
            HiTheme(
                themeMode = themeMode,
                pureBlack = pureBlack,
                seed = HiColorPresets.Brand.toSeed(),
                lightBackground = lightBg,
            ) {
                val vm = remember { previewSettingsVm(settings) }
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { false },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot(name)
    }

    private fun captureForum(
        name: String,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        lightBg: HiLightBackground,
    ) = withAnimatorDurationScale(0f) {
        val harness = ForumRepHarness()
        val offlineLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext()).build()
        try {
            setContent {
                HiTheme(
                    themeMode = themeMode,
                    pureBlack = pureBlack,
                    seed = HiColorPresets.Brand.toSeed(),
                    lightBackground = lightBg,
                ) {
                    CompositionLocalProvider(LocalHiImageLoader provides offlineLoader) {
                        HiAdaptiveShell(
                            selected = ShellDestination.Forum,
                            onSelect = {},
                            sidebarState = HiSidebarState(
                                selectedEntry = ShellSidebarEntry.Forum(2),
                                followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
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
                            Row(Modifier.fillMaxSize()) {
                                ForumPane(
                                    source = ForumListSource.Forum(2),
                                    chromeSpec = chromeSpec,
                                    selectedTid = "1002",
                                    onSelectSource = {},
                                    onOpenThread = {},
                                    onOpenLogin = {},
                                    modifier = Modifier.width(paneLayout.middlePaneWidthDp.dp).fillMaxHeight(),
                                    listState = state,
                                    contentPadding = padding,
                                    shellContentScope = this@HiAdaptiveShell,
                                    viewModel = harness.viewModel,
                                )
                                Box(Modifier.width(1.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    HiEmptyState(stringResource(R.string.shell_empty_select_thread))
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            assertGlassSurfaceCountAtMost(HiGlassTokens.MaxGlassSurfacesOnScreen)
            onRoot().captureHiSnapshot(name)
        } finally {
            offlineLoader.shutdown()
        }
    }

    private fun previewSettingsVm(settings: AppSettings): SettingsViewModel = SettingsViewModel(
        settingsRepository = FakeSettingsRepository(settings),
        notificationScheduler = object : NotificationScheduler {
            override fun syncSchedule(notificationsEnabled: Boolean) = Unit
            override suspend fun syncFromSettings() = Unit
            override fun schedule() = Unit
            override fun cancel() = Unit
        },
        cacheManager = object : SettingsCacheManager {
            override suspend fun getImageCacheSizeBytes(): Long = 0L
            override suspend fun clearImageCache(): Long = 0L
            override suspend fun clearWebCache(): Long = 0L
        },
        errorLogStore = SettingsErrorLogStore { "" },
    )

    private class ForumRepHarness {
        private val states = LinkedHashMap<ThreadListQuery, MutableStateFlow<ThreadListLoadState>>()
        private val items = listOf(
            ThreadListItem(
                ThreadSummary("1001", "【公告】2026 冬季版规更新与客户端使用建议汇总", "#EE1B2E", "公告", true, false, false, "站务组", "1", null, "2026-11-20", "10分钟前", "站务组", "128", "6.4k", false, 5, isTitleBold = true),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1002", "Galaxy Z Fold8 展开态三栏阅读排版与 120Hz 流畅度实测记录", null, "数码", false, true, false, "linus_cn", "2", null, "2026-11-26", "刚刚", "mira", "64", "2180", true, 3),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1003", "已读标题对比度校准样例：护眼纸面与深色模式清晰可辨", null, null, false, false, false, "old_timer", "3", null, "2026-11-25", "18分钟前", "kane", "31", "940", false, 2),
                isVisited = true,
            ),
            ThreadListItem(
                ThreadSummary("1004", "周末大家最常看哪几个版块？来投个票统计下默认关注排序", null, "投票", false, false, true, "poll_host", "4", null, "2026-11-25", "35分钟前", "yuki", "89", "3120", false, 4),
                isVisited = false,
            ),
            ThreadListItem(
                ThreadSummary("1005", "秋日山脊徒步实拍：富士直出色彩与便携三脚架选购心得", "#2B65B7", "摄影", false, false, false, "shutter_bug", "5", null, "2026-11-25", "1小时前", "lens", "45", "1620", true, 2),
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
                ThreadSummary("1008", "客制化机械键盘消音棉与卫星轴润脂对比记录", null, null, false, false, false, "keycap_fan", "8", null, "2026-11-24", "5小时前", "tactile", "53", "1940", true, 2),
                isVisited = true,
            ),
        )

        private fun stateFor(q: ThreadListQuery) = states.getOrPut(q) { MutableStateFlow(ThreadListLoadState(query = q)) }
        private fun emptyMeta() = DiscuzPageMeta(DiscuzSessionInfo(true, "42", "HiPDA"), "fh", null, PromptCounts())

        private val threadRepo = object : ThreadListRepository {
            override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) =
                refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult {
                stateFor(query).value = ThreadListLoadState(query, items, 1, 3, true, 1, emptyMeta(), isLoading = false)
                return ThreadListBatchResult(query, false, items.map(ThreadListItem::summary), items, 1, 3, true, 1, emptyMeta())
            }
            override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) =
                refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = stateFor(query)
            override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { l -> l.map { ThreadListItem(it, false) } }
        }

        private val searchRepo = object : SearchRepository {
            override val searchHistory: Flow<List<String>> = MutableStateFlow(emptyList())
            override suspend fun search(query: String, author: String, forumId: Int?, fullText: Boolean, page: Int, searchId: String?, priority: AccessPriority, recordHistory: Boolean) =
                getNewPosts(page, searchId, priority)
            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority) =
                SearchResult.Success(page, false, SearchPage("sid-1", 1, emptyList(), emptyMeta()))
            override suspend fun getMyThreads(page: Int, priority: AccessPriority): MyThreadsResult = throw UnsupportedOperationException()
            override suspend fun getMyReplies(page: Int, priority: AccessPriority): MyRepliesResult = throw UnsupportedOperationException()
            override suspend fun recordSearchHistory(query: String) = emptyList<String>()
            override suspend fun removeSearchHistory(query: String): RemovedSearchHistoryEntry? = null
            override suspend fun restoreSearchHistory(query: String, index: Int) = emptyList<String>()
            override suspend fun clearSearchHistory() = Unit
            override suspend fun resolveForumLink(rawInput: String): ResolvedForumLink? = null
        }

        private val account = SavedAccount("42", "HiPDA", "0".repeat(32), lastLoginAt = 1L)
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

        val viewModel = ForumViewModel(
            threadListRepository = threadRepo,
            searchRepository = searchRepo,
            settingsRepository = FakeSettingsRepository(AppSettings(followedForums = ForumMetadataRegistry.DefaultFollowedForumIds)),
            authRepository = authRepo,
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { LocalDate.of(2026, 11, 26) },
        )
    }
}
