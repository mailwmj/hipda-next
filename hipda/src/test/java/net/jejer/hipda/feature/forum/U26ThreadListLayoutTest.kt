package net.jejer.hipda.feature.forum

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Dimension
import coil3.size.Size
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.MyRepliesResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.DataStoreSettingsRepository
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.data.settings.ThreadListLayout
import net.jejer.hipda.data.threadlist.ThreadListBatchResult
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threadlist.ThreadListLoadResult
import net.jejer.hipda.data.threadlist.ThreadListLoadState
import net.jejer.hipda.data.threadlist.ThreadListQuery
import net.jejer.hipda.data.threadlist.ThreadListRepository
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.OfflineAuthRepository
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.RecordingSettingsRepository
import net.jejer.hipda.feature.app.offlinePageMeta
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.mine.BrowseHistoryScreenContent
import net.jejer.hipda.feature.mine.BrowseHistoryUiState
import net.jejer.hipda.feature.mine.FavoritesScreenContent
import net.jejer.hipda.feature.mine.FavoritesUiState
import net.jejer.hipda.feature.mine.MyPostsPane
import net.jejer.hipda.feature.mine.MyPostsViewModel
import net.jejer.hipda.feature.mine.PagedTabState
import net.jejer.hipda.feature.profile.UserProfileScreenContent
import net.jejer.hipda.feature.profile.UserProfileTab
import net.jejer.hipda.feature.profile.UserProfileUiState
import net.jejer.hipda.feature.profile.parseProfileDetails
import net.jejer.hipda.feature.search.SearchScreenContent
import net.jejer.hipda.feature.search.SearchUiState
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.MyRepliesPage
import net.jejer.hipda.parser.simplelist.MyReplyItem
import net.jejer.hipda.parser.simplelist.MyThreadItem
import net.jejer.hipda.parser.simplelist.MyThreadsPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.HiThreadListLayout
import net.jejer.hipda.ui.designsystem.hiTypographyTokens
import net.jejer.hipda.ui.designsystem.glass.wcagContrastRatio
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.designsystem.state.HiLoadState
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U26 验收 1–7 行为与像素断言测试：
 * 1. 设置默认值、DataStore 重建持久化、外观与阅读分组位置与纯黑生效时隐藏斑马格开关；
 * 2. 6 类帖子列表的斑马格/纯黑/分隔线矩阵与 64dp/16dp/12dp 分隔线起点 + NextAppRoot 端到端链路；
 * 3. 头像布局适用范围（论坛/今日新帖/搜索生效，其余 5 页保持标准）与元信息顺序；
 * 4. 头像顶对齐几何（1 行与 2 行等距、16sp 下 头像顶 - 标题顶 ∈ [1.5, 2.5]dp、30sp×1.3 保持 36dp 且首字母不溢出）；
 * 5. 窄宽度阶梯（240/239/220/219/160dp + 30sp + 跨年日期，论坛与搜索双覆）；
 * 6. 选中高亮通栏方角无竖条同高 + 全 20 预设 × 6 档 OKLCH |ΔL| ≥ 0.03 与 WCAG ≥ 4.5:1；
 * 7. 头像 URL 经 `SafeLinkPolicy.sanitizeHttpUrl` 白名单过滤与合法地址 `size(sizePx)` 解码。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class U26ThreadListLayoutTest {

    @get:Rule
    val tempFolder: TemporaryFolder = TemporaryFolder()

    private val refDate = LocalDate.of(2026, 12, 1)

    // ---- 验收 1：设置默认值、DataStore 持久化与纯黑隐藏规则 ----

    @Test
    fun acceptance1_settingsDefaultsPersistAcrossRebuild_andPureBlackHidesZebraRowPreservingValue() = runBlocking {
        // 1) 默认值检查
        val defaults = AppSettings()
        assertEquals(ThreadListLayout.STANDARD, defaults.threadListLayout)
        assertTrue(defaults.threadListZebra)

        // 2) DataStore 持久化与重建恢复 + 脏枚举回退
        val file = File(tempFolder.newFolder(), "u26_settings.preferences_pb")
        val job1 = SupervisorJob()
        val scope1 = CoroutineScope(job1 + Dispatchers.IO)
        try {
            val ds1 = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope1,
                produceFile = { file },
            )
            val repo1 = DataStoreSettingsRepository(ds1)
            val initial = repo1.settings.first()
            assertEquals(ThreadListLayout.STANDARD, initial.threadListLayout)
            assertTrue(initial.threadListZebra)

            repo1.setThreadListLayout(ThreadListLayout.AVATAR)
            repo1.setThreadListZebra(false)
            val updated = repo1.settings.first()
            assertEquals(ThreadListLayout.AVATAR, updated.threadListLayout)
            assertEquals(false, updated.threadListZebra)
        } finally {
            job1.cancelAndJoin()
        }

        val job2 = SupervisorJob()
        val scope2 = CoroutineScope(job2 + Dispatchers.IO)
        try {
            val ds2 = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope2,
                produceFile = { file },
            )
            val repo2 = DataStoreSettingsRepository(ds2)
            val rebuilt = repo2.settings.first()
            assertEquals("重建后 threadListLayout 应保留 AVATAR", ThreadListLayout.AVATAR, rebuilt.threadListLayout)
            assertEquals("重建后 threadListZebra 应保留 false", false, rebuilt.threadListZebra)

            // 未知布局枚举名应安全回退 STANDARD
            ds2.edit { prefs -> prefs[stringPreferencesKey("thread_list_layout")] = "UNKNOWN_LAYOUT" }
            assertEquals(ThreadListLayout.STANDARD, repo2.settings.first().threadListLayout)
        } finally {
            job2.cancelAndJoin()
        }

        // 3) 设置页 UI 交互：位置（主题色之后、字号之前）、切换持久化、深色+纯黑隐藏开关但不改保存值、切回浅色恢复
        withAnimatorDurationScale(0f) {
            val repo = FakeSettingsRepository(AppSettings(themeMode = ThemeMode.LIGHT, pureBlack = false))
            val vm = createSettingsVm(repo)
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    SettingsDetailPane(
                        group = SettingsGroup.Appearance,
                        viewModel = vm,
                        onOpenSystemNotificationSettings = { false },
                        showBack = true,
                        onBack = {},
                        onOpenThread = {},
                        blacklistContent = { _, _ -> },
                        contentPadding = PaddingValues(0.dp),
                        isDynamicColorSupported = false,
                        externalLinkOpener = { false },
                    )
                }
            }
            waitForIdle()

            onNodeWithText("列表布局").performScrollTo().assertIsDisplayed()
            val themeColorTop = onNodeWithText("主题色").fetchSemanticsNode().boundsInRoot.top
            val layoutTop = onNodeWithText("列表布局").fetchSemanticsNode().boundsInRoot.top
            onNodeWithText("列表斑马格").performScrollTo().assertIsDisplayed()
            val zebraTop = onNodeWithText("列表斑马格").fetchSemanticsNode().boundsInRoot.top
            onNodeWithText("字号").performScrollTo().assertIsDisplayed()
            val fontSizeTop = onNodeWithText("字号").fetchSemanticsNode().boundsInRoot.top
            assertTrue("列表布局应位于主题色之后", layoutTop > themeColorTop)
            assertTrue("列表斑马格应位于列表布局之后", zebraTop > layoutTop)
            assertTrue("字号应位于列表斑马格之后", fontSizeTop > zebraTop)

            // 切换列表布局为「头像」并关闭「列表斑马格」
            onNodeWithText("头像").performScrollTo().performClick()
            waitForIdle()
            assertEquals(ThreadListLayout.AVATAR, repo.state.value.threadListLayout)

            val zebraNode = onNodeWithText("列表斑马格").performScrollTo()
            zebraNode.assertIsOn()
            // 确认无次要说明行（节点仅含标题 1 段文本）
            val zebraTexts = zebraNode.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
            assertEquals("列表斑马格行不得包含说明文字", listOf("列表斑马格"), zebraTexts)

            zebraNode.performClick()
            waitForIdle()
            assertEquals(false, repo.state.value.threadListZebra)
            onNodeWithText("列表斑马格").assertIsOff()

            // 开启深色 + 纯黑：列表斑马格行必须不存在，且保存值仍为 false
            onNodeWithText("深色").performScrollTo().performClick()
            onNodeWithText("纯黑深色背景").performScrollTo().performClick()
            waitForIdle()
            assertEquals(ThemeMode.DARK, repo.state.value.themeMode)
            assertTrue(repo.state.value.pureBlack)
            onNodeWithText("列表布局").performScrollTo().assertIsDisplayed()
            onNodeWithText("列表斑马格").assertDoesNotExist()
            assertEquals("纯黑隐藏斑马格行不得改写保存值", false, repo.state.value.threadListZebra)

            // 切回浅色（pureBlack 仍开但未生效）：列表斑马格重新出现且保持关闭态
            onNodeWithText("浅色").performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("列表斑马格").performScrollTo().assertIsDisplayed().assertIsOff()
            assertEquals(false, repo.state.value.threadListZebra)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    fun acceptance1_systemDarkWithPureBlack_hidesZebraRowAndPreservesSavedValue() = withAnimatorDurationScale(0f) {
        val repo = FakeSettingsRepository(
            AppSettings(
                themeMode = ThemeMode.SYSTEM,
                pureBlack = true,
                threadListZebra = false,
            ),
        )
        val vm = createSettingsVm(repo)
        setContent {
            HiTheme(themeMode = HiThemeMode.SYSTEM, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { false },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    isDynamicColorSupported = false,
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()
        onNodeWithText("列表布局").performScrollTo().assertIsDisplayed()
        onNodeWithText("列表斑马格").assertDoesNotExist()
        assertEquals(false, repo.state.value.threadListZebra)

        // 切到浅色后重新出现且保持原值 false
        onNodeWithText("浅色").performScrollTo().performClick()
        waitForIdle()
        onNodeWithText("列表斑马格").performScrollTo().assertIsDisplayed().assertIsOff()
        assertEquals(false, repo.state.value.threadListZebra)
    }

    // ---- 验收 2：6 类列表斑马格/纯黑/分隔线起点 + NextAppRoot 集成 ----

    @Test
    fun acceptance2_allSixThreadLists_zebraOffAndPureBlack_dividersAndIndents() {
        // 1) 论坛 & 今日新帖（411dp AVATAR 64dp、239dp AVATAR 16dp、219dp 12dp、zebra on/off × pureBlack on/off）
        assertForumZebraAndDivider(
            label = "Forum/light/zebraOff/AVATAR/411",
            source = ForumListSource.Forum(2),
            width = 411.dp,
            themeMode = HiThemeMode.LIGHT,
            pureBlack = false,
            layout = HiThreadListLayout.AVATAR,
            zebra = false,
            expectZebra = false,
            expectDividerIndentDp = 64f,
        )
        assertForumZebraAndDivider(
            label = "Forum/dark/zebraOn/AVATAR/411",
            source = ForumListSource.Forum(2),
            width = 411.dp,
            themeMode = HiThemeMode.DARK,
            pureBlack = false,
            layout = HiThreadListLayout.AVATAR,
            zebra = true,
            expectZebra = true,
            expectDividerIndentDp = null,
        )
        assertForumZebraAndDivider(
            label = "Forum/pureBlack/zebraOn/AVATAR/411",
            source = ForumListSource.Forum(2),
            width = 411.dp,
            themeMode = HiThemeMode.DARK,
            pureBlack = true,
            layout = HiThreadListLayout.AVATAR,
            zebra = true,
            expectZebra = false,
            expectDividerIndentDp = 64f,
        )
        assertForumZebraAndDivider(
            label = "TodayNew/light/zebraOff/AVATAR/411",
            source = ForumListSource.TodayNew,
            width = 411.dp,
            themeMode = HiThemeMode.LIGHT,
            pureBlack = false,
            layout = HiThreadListLayout.AVATAR,
            zebra = false,
            expectZebra = false,
            expectDividerIndentDp = 64f,
        )
        assertForumZebraAndDivider(
            label = "Forum/light/zebraOff/AVATAR/239fallback",
            source = ForumListSource.Forum(2),
            width = 239.dp,
            themeMode = HiThemeMode.LIGHT,
            pureBlack = false,
            layout = HiThreadListLayout.AVATAR,
            zebra = false,
            expectZebra = false,
            expectDividerIndentDp = 16f,
        )
        assertForumZebraAndDivider(
            label = "Forum/light/zebraOff/AVATAR/219ultraNarrow",
            source = ForumListSource.Forum(2),
            width = 219.dp,
            themeMode = HiThemeMode.LIGHT,
            pureBlack = false,
            layout = HiThreadListLayout.AVATAR,
            zebra = false,
            expectZebra = false,
            expectDividerIndentDp = 12f,
        )

        // 2) 搜索结果：zebraOff + AVATAR(411dp -> 64dp, 239dp -> 16dp, 219dp -> 12dp) & STANDARD(411dp -> 16dp) & zebraOn
        val searchItems = listOf(
            SearchItem("s1", null, "搜索斑马线测试一", null, "alice", "1", null, "2026-12-01 09:00", "Discovery"),
            SearchItem("s2", null, "搜索斑马线测试二", null, "bob", "2", null, "2026-11-30 10:00", "Geek Talks"),
            SearchItem("s3", null, "搜索斑马线测试三", null, "carol", "3", null, "2026-11-29 11:00", "E-INK"),
        )
        fun renderSearch(): @Composable () -> Unit = {
            SearchScreenContent(
                uiState = SearchUiState(
                    query = "测试",
                    hasSubmitted = true,
                    results = PagedTabState(items = searchItems, page = 1, hasMore = false, hasLoadedOnce = true),
                ),
            )
        }
        assertMineListMatrix("Search/zebraOff/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 64f, "搜索斑马线测试一", "搜索斑马线测试二", renderSearch())
        assertMineListMatrix("Search/zebraOn/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, true, true, null, "搜索斑马线测试一", "搜索斑马线测试二", renderSearch())
        assertMineListMatrix("Search/pureBlack/AVATAR/411", 411.dp, HiThemeMode.DARK, true, HiThreadListLayout.AVATAR, true, false, 64f, "搜索斑马线测试一", "搜索斑马线测试二", renderSearch())
        assertMineListMatrix("Search/zebraOff/STANDARD/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.STANDARD, false, false, 16f, "搜索斑马线测试一", "搜索斑马线测试二", renderSearch())
        assertMineListMatrix("Search/zebraOff/AVATAR/239", 239.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 16f, "搜索斑马线测试一", "搜索斑马线测试二", renderSearch())
        assertMineListMatrix("Search/zebraOff/AVATAR/219", 219.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 12f, "搜索斑马线测试一", "搜索斑马线测试二", renderSearch())

        // 3) 收藏：AVATAR 下仍保持标准 16dp 缩进（<220dp 12dp），遵循斑马格开关
        val favState = FavoritesUiState(
            selectedKind = FavoriteKind.FAVORITE,
            isSignedIn = true,
            tabs = mapOf(
                FavoriteKind.FAVORITE to PagedTabState(
                    items = listOf(
                        FavoriteThreadItem("f1", "收藏测试一", "09:00", "Discovery"),
                        FavoriteThreadItem("f2", "收藏测试二", "昨天", "Geek Talks"),
                    ),
                    page = 1,
                    hasMore = false,
                    hasLoadedOnce = true,
                ),
            ),
        )
        assertMineListMatrix("Favorites/zebraOff/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 16f, "收藏测试一", "收藏测试二") {
            FavoritesScreenContent(uiState = favState, showBack = true, onBack = {})
        }
        assertMineListMatrix("Favorites/zebraOn/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, true, true, null, "收藏测试一", "收藏测试二") {
            FavoritesScreenContent(uiState = favState, showBack = true, onBack = {})
        }
        assertMineListMatrix("Favorites/zebraOff/219", 219.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 12f, "收藏测试一", "收藏测试二") {
            FavoritesScreenContent(uiState = favState, showBack = true, onBack = {})
        }

        // 4) 我的帖子 / 我的回复
        val harness = MultiPaneTestHarness()
        val myPostsRepo = object : SearchRepository by OfflineSearchRepository() {
            override suspend fun getMyThreads(page: Int, priority: AccessPriority) = MyThreadsResult.Success(
                page,
                MyThreadsPage(
                    maxPage = 1,
                    items = listOf(
                        MyThreadItem("m1", "我的主题一", "09:00", "Discovery"),
                        MyThreadItem("m2", "我的主题二", "昨天", "Geek Talks"),
                    ),
                    meta = offlinePageMeta(),
                    hasTable = true,
                ),
            )
            override suspend fun getMyReplies(page: Int, priority: AccessPriority) = MyRepliesResult.Success(
                page,
                MyRepliesPage(
                    maxPage = 1,
                    items = listOf(
                        MyReplyItem("r1", "p1", "我的回复一", "回复摘录一", "09:00", "Discovery"),
                        MyReplyItem("r2", "p2", "我的回复二", "回复摘录二", "昨天", "Geek Talks"),
                    ),
                    meta = offlinePageMeta(),
                    hasTable = true,
                ),
            )
        }
        val myThreadsVm = MyPostsViewModel(myPostsRepo, harness.authRepo, harness.gateway)
        assertMineListMatrix("MyThreads/zebraOff/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 16f, "我的主题一", "我的主题二") {
            MyPostsPane(myThreadsVm, ShellSidebarEntry.MyThreads, false, true, {}, {}, {}, {})
        }
        val myRepliesVm = MyPostsViewModel(myPostsRepo, harness.authRepo, harness.gateway)
        assertMineListMatrix("MyReplies/zebraOff/AVATAR/411", 411.dp, HiThemeMode.DARK, false, HiThreadListLayout.AVATAR, false, false, 16f, "我的回复一", "我的回复二") {
            MyPostsPane(myRepliesVm, ShellSidebarEntry.MyReplies, true, true, {}, {}, {}, {})
        }

        // 5) 浏览历史
        fun ts(daysAgo: Long): Long = refDate.minusDays(daysAgo).atTime(9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val historyState = BrowseHistoryUiState(
            isLoading = false,
            items = listOf(
                BrowseHistoryEntity("h1", "历史测试一", "2", "Discovery", "authorA", ts(0)),
                BrowseHistoryEntity("h2", "历史测试二", "7", "Geek Talks", "authorB", ts(1)),
            ),
        )
        assertMineListMatrix("BrowseHistory/zebraOff/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 16f, "历史测试一", "历史测试二") {
            BrowseHistoryScreenContent(uiState = historyState, showBack = true, onBack = {}, referenceDate = refDate)
        }
        assertMineListMatrix("BrowseHistory/zebraOff/219", 219.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 12f, "历史测试一", "历史测试二") {
            BrowseHistoryScreenContent(uiState = historyState, showBack = true, onBack = {}, referenceDate = refDate)
        }

        // 6) TA 的帖子（UserProfileScreen）
        val details = parseProfileDetails("基本资料\n\n用户组: 会员\n积分: 100")
        val profileState = UserProfileUiState(
            uid = "10000",
            displayUsername = "HiUser",
            avatarUrl = null,
            isOnline = false,
            headerStats = details.headerStats,
            selectedTab = UserProfileTab.Threads,
            profileLoadState = HiLoadState.Content(details),
            threadsLoadState = HiLoadState.Content(
                listOf(
                    SearchItem("p1", null, "资料帖测试一", null, "HiUser", "10000", null, "09:05", "Discovery"),
                    SearchItem("p2", null, "资料帖测试二", null, "HiUser", "10000", null, "昨天", "Geek Talks"),
                ),
            ),
            hasLoadedThreads = true,
        )
        assertMineListMatrix("UserProfile/zebraOff/AVATAR/411", 411.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 16f, "资料帖测试一", "资料帖测试二") {
            UserProfileScreenContent(
                uiState = profileState,
                showBack = true,
                onBack = {},
                onSelectTab = {},
                onRetryProfile = {},
                onRetryThreads = {},
                onLoadMoreThreads = {},
                onOpenSms = {},
                onToggleBlacklist = {},
                onOpenThread = {},
                onOpenLogin = {},
                contentPadding = PaddingValues(0.dp),
            )
        }
        assertMineListMatrix("UserProfile/zebraOff/219", 219.dp, HiThemeMode.LIGHT, false, HiThreadListLayout.AVATAR, false, false, 12f, "资料帖测试一", "资料帖测试二") {
            UserProfileScreenContent(
                uiState = profileState,
                showBack = true,
                onBack = {},
                onSelectTab = {},
                onRetryProfile = {},
                onRetryThreads = {},
                onLoadMoreThreads = {},
                onOpenSms = {},
                onToggleBlacklist = {},
                onOpenThread = {},
                onOpenLogin = {},
                contentPadding = PaddingValues(0.dp),
            )
        }
    }

    @Test
    fun acceptance2_nextAppRootIntegration_switchingToAvatarAndZebraOffTakesEffectImmediately() = withAnimatorDurationScale(0f) {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(
                themeMode = ThemeMode.LIGHT,
                pureBlack = false,
                themeSeed = HiColorPresets.Brand.id,
                threadListLayout = ThreadListLayout.STANDARD,
                threadListZebra = true,
            ),
            richSampleContent = false,
        )
        setContent { harness.RenderRoot() }
        waitForIdle()

        val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        val bgArgb = cs.background.toArgb()
        val scArgb = cs.surfaceContainer.toArgb()
        val divArgb = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.background).toArgb()
        val d = density.density

        // 初始：STANDARD + zebra=true -> 标题左缘 16dp，奇行 surfaceContainer，无分隔线
        val row0Before = onNodeWithText("测试帖子标题 1001", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row1Before = onNodeWithText("测试帖子标题 1002", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row1ContainerBefore = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
        assertEquals("NextAppRoot 初始 STANDARD 标题应在 16dp", 16f, row0Before.left / d, 0.8f)
        val bmpBefore = onRoot().captureToImage().asAndroidBitmap()
        assertColorClose("NextAppRoot 初始奇行应为斑马底色", scArgb, bmpBefore.getPixel((2 * d).roundToInt(), row1ContainerBefore.center.y.roundToInt()))
        assertNoDivider(bmpBefore, onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot.bottom, row1ContainerBefore.top, bgArgb, scArgb, d)

        // 经同一 SettingsRepository -> HiThemeSettingsAdapter -> NextAppRoot 路径实时切换为 AVATAR + zebra=false
        runBlocking {
            harness.settingsRepo.setThreadListLayout(ThreadListLayout.AVATAR)
            harness.settingsRepo.setThreadListZebra(false)
        }
        waitForIdle()

        val row0After = onNodeWithText("测试帖子标题 1001", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row0ContainerAfter = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
        val row1ContainerAfter = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
        assertEquals("NextAppRoot 切 AVATAR 后标题左缘应立刻变为 64dp", 64f, row0After.left / d, 0.8f)
        val bmpAfter = onRoot().captureToImage().asAndroidBitmap()
        assertColorClose("NextAppRoot 关斑马后奇行应立刻变为 background", bgArgb, bmpAfter.getPixel((2 * d).roundToInt(), row1ContainerAfter.center.y.roundToInt()))
        assertIndentedDivider("NextAppRoot AVATAR+关斑马", bmpAfter, row0ContainerAfter.bottom, row1ContainerAfter.top, bgArgb, divArgb, indentDp = 64f, d = d)
    }

    // ---- 验收 3：头像布局适用页面与底行顺序 ----

    @Test
    fun acceptance3_avatarLayoutScopeAndMetaOrder() {
        // 1) 论坛版块（AVATAR）：36dp 头像、无 18dp 小头像、底行「作者 · 投票 · 分类」
        withAnimatorDurationScale(0f) {
            val pollItem = ThreadListItem(
                ThreadSummary("t1", "论坛投票分类帖", null, "数码", false, false, true, "alpha_user", "1", null, "2026-12-01", "09:30", "alpha_user", "12", "300", false, 1),
                isVisited = false,
            )
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.width(411.dp).testTag("forum_avatar")) {
                            ThreadListRow(pollItem, rowIndex = 0, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                        }
                    }
                }
            }
            waitForIdle()
            val avatars = findAvatarsIn("forum_avatar", "A")
            assertEquals("AVATAR 模式下只应有 1 个 36dp 头像，底行不得再画 18dp 头像", 1, avatars.size)
            assertEquals(36f, avatars.single().width / density.density, 0.5f)
            onNodeWithText("alpha_user · 投票 · 数码", useUnmergedTree = true).assertIsDisplayed()
        }

        // 2) 今日新帖（AVATAR）：36dp 头像、底行「作者 · 版块」
        withAnimatorDurationScale(0f) {
            val todayVm = createTodayNewForumVm(
                listOf(SearchItem("tn1", null, "今日新帖头像布局", null, "beta_user", "2", null, "2026-12-01 09:30", "Discovery")),
            )
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.fillMaxSize().testTag("today_avatar")) {
                            ForumPane(
                                source = ForumListSource.TodayNew,
                                chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                selectedTid = null,
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                viewModel = todayVm,
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val avatars = findAvatarsIn("today_avatar", "B")
            assertEquals("今日新帖 AVATAR 应渲染唯一 36dp 头像", 1, avatars.size)
            assertEquals(36f, avatars.single().width / density.density, 0.5f)
            onNodeWithText("beta_user · Discovery", useUnmergedTree = true).assertIsDisplayed()
        }

        // 3) 搜索结果：AVATAR -> 36dp 头像 +「作者 · 版块」；STANDARD -> 无 36dp 头像 +「版块 · 作者」
        withAnimatorDurationScale(0f) {
            var layout by mutableStateOf(HiThreadListLayout.AVATAR)
            val searchItem = SearchItem("sr1", null, "搜索头像与顺序校验", "全文摘录", "carol_u", "3", null, "2026-12-01 09:30", "Geek Talks")
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = layout, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.fillMaxSize().testTag("search_scope")) {
                            SearchScreenContent(
                                uiState = SearchUiState(
                                    query = "校验",
                                    hasSubmitted = true,
                                    results = PagedTabState(items = listOf(searchItem), page = 1, hasMore = false, hasLoadedOnce = true),
                                ),
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val avatars = findAvatarsIn("search_scope", "C")
            assertEquals("搜索 AVATAR 应渲染唯一 36dp 头像", 1, avatars.size)
            assertEquals(36f, avatars.single().width / density.density, 0.5f)
            onNodeWithText("carol_u · Geek Talks", useUnmergedTree = true).assertIsDisplayed()

            layout = HiThreadListLayout.STANDARD
            waitForIdle()
            assertEquals("搜索 STANDARD 不得渲染头像", 0, findAvatarsIn("search_scope", "C").size)
            onNodeWithText("Geek Talks · carol_u", useUnmergedTree = true).assertIsDisplayed()
        }

        // 4) 收藏、我的帖子、我的回复、浏览历史、TA 的帖子在 AVATAR 下均无 36dp 头像（标题左缘保持 16dp）
        val d = 1f
        withAnimatorDurationScale(0f) {
            val today = refDate
            val ts = today.atTime(9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val details = parseProfileDetails("基本资料\n\n用户组: 会员")
            val harness = MultiPaneTestHarness()
            val myRepo = object : SearchRepository by OfflineSearchRepository() {
                override suspend fun getMyThreads(page: Int, priority: AccessPriority) = MyThreadsResult.Success(
                    page,
                    MyThreadsPage(1, listOf(MyThreadItem("mt1", "我的主题无头像", "09:00", "Discovery")), offlinePageMeta(), true),
                )
                override suspend fun getMyReplies(page: Int, priority: AccessPriority) = MyRepliesResult.Success(
                    page,
                    MyRepliesPage(1, listOf(MyReplyItem("mr1", "p1", "我的回复无头像", "摘要", "09:00", "Discovery")), offlinePageMeta(), true),
                )
            }
            val vmThreads = MyPostsViewModel(myRepo, harness.authRepo, harness.gateway)
            val vmReplies = MyPostsViewModel(myRepo, harness.authRepo, harness.gateway)
            val screens: List<Pair<String, @Composable () -> Unit>> = listOf(
                "收藏无头像" to {
                    FavoritesScreenContent(
                        uiState = FavoritesUiState(
                            selectedKind = FavoriteKind.FAVORITE,
                            isSignedIn = true,
                            tabs = mapOf(FavoriteKind.FAVORITE to PagedTabState(listOf(FavoriteThreadItem("fv1", "收藏无头像", "09:00", "Discovery")), 1, false, true)),
                        ),
                        showBack = true,
                        onBack = {},
                    )
                },
                "我的主题无头像" to { MyPostsPane(vmThreads, ShellSidebarEntry.MyThreads, true, true, {}, {}, {}, {}) },
                "我的回复无头像" to { MyPostsPane(vmReplies, ShellSidebarEntry.MyReplies, true, true, {}, {}, {}, {}) },
                "浏览历史无头像" to {
                    BrowseHistoryScreenContent(
                        uiState = BrowseHistoryUiState(isLoading = false, items = listOf(BrowseHistoryEntity("bh1", "浏览历史无头像", "2", "Discovery", "dave", ts))),
                        showBack = true,
                        onBack = {},
                        referenceDate = today,
                    )
                },
                "TA的帖子无头像" to {
                    UserProfileScreenContent(
                        uiState = UserProfileUiState(
                            uid = "10000",
                            displayUsername = "Elena",
                            avatarUrl = null,
                            isOnline = false,
                            headerStats = details.headerStats,
                            selectedTab = UserProfileTab.Threads,
                            profileLoadState = HiLoadState.Content(details),
                            threadsLoadState = HiLoadState.Content(listOf(SearchItem("up1", null, "TA的帖子无头像", null, "Elena", "10000", null, "09:00", "Discovery"))),
                            hasLoadedThreads = true,
                        ),
                        showBack = true,
                        onBack = {},
                        onSelectTab = {},
                        onRetryProfile = {},
                        onRetryThreads = {},
                        onLoadMoreThreads = {},
                        onOpenSms = {},
                        onToggleBlacklist = {},
                        onOpenThread = {},
                        onOpenLogin = {},
                        contentPadding = PaddingValues(0.dp),
                    )
                },
            )
            var currentIndex by mutableStateOf(0)
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.fillMaxSize()) { screens[currentIndex].second() }
                    }
                }
            }
            screens.forEachIndexed { idx, (titleText, _) ->
                currentIndex = idx
                waitForIdle()
                val titleBounds = onNodeWithText(titleText, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertEquals("$titleText 在 AVATAR 模式下不应出现 36dp 头像列，标题左缘须保持 16dp", 16f, titleBounds.left / density.density, 1f)
            }
            assertTrue(d > 0f)
        }
    }

    // ---- 验收 4：头像顶对齐与 30sp + fontScale 1.3 守卫 ----

    @Test
    fun acceptance4_avatarTopAlignmentAcross1And2LineTitles_andFixed36dpAt30spScale130() {
        val oneLine = ThreadListItem(
            ThreadSummary("a1", "单行短标题", null, "数码", false, false, false, "alpha", "1", null, "2026-12-01", "09:30", "alpha", "8", "120", false, 1),
            isVisited = false,
        )
        val twoLine = ThreadListItem(
            ThreadSummary("a2", "双行超长标题用于验证头像严格顶对齐而不随标题行数居中偏移导致上下跳动的问题", null, "讨论", false, false, false, "beta", "2", null, "2026-12-01", "09:20", "beta", "42", "990", false, 2),
            isVisited = false,
        )

        // 1) 16sp 下：1 行标题与 2 行标题同屏，头像顶到行顶距离相等（±0.5dp），头像顶 - 标题顶 ∈ [1.5dp, 2.5dp]
        withAnimatorDurationScale(0f) {
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, fontSizeStep = HiFontSizeStep.STEP_3, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Column(Modifier.width(411.dp)) {
                            Box(Modifier.testTag("row_1line")) {
                                ThreadListRow(oneLine, rowIndex = 0, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                            }
                            Box(Modifier.testTag("row_2line")) {
                                ThreadListRow(twoLine, rowIndex = 1, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val d = density.density
            val row1Bounds = onNodeWithTag("row_1line").fetchSemanticsNode().boundsInRoot
            val row2Bounds = onNodeWithTag("row_2line").fetchSemanticsNode().boundsInRoot
            val title1Bounds = onNode(hasText("单行短标题") and hasAnyAncestor(hasTestTag("row_1line")), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val title2Bounds = onNode(hasText("双行超长标题", substring = true) and hasAnyAncestor(hasTestTag("row_2line")), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val avatar1Bounds = findAvatarsIn("row_1line", "A").single()
            val avatar2Bounds = findAvatarsIn("row_2line", "B").single()

            assertTrue("确认第 2 行为 2 行标题（高度大于单行）", title2Bounds.height > title1Bounds.height * 1.4f)
            val offset1Dp = (avatar1Bounds.top - row1Bounds.top) / d
            val offset2Dp = (avatar2Bounds.top - row2Bounds.top) / d
            assertEquals("1 行与 2 行标题的头像顶到行顶距离必须相等", offset1Dp, offset2Dp, 0.5f)

            val delta1Dp = (avatar1Bounds.top - title1Bounds.top) / d
            val delta2Dp = (avatar2Bounds.top - title2Bounds.top) / d
            assertTrue("1 行标题 头像顶 - 标题顶($delta1Dp) 须在 [1.5, 2.5]dp", delta1Dp in 1.5f..2.5f)
            assertTrue("2 行标题 头像顶 - 标题顶($delta2Dp) 须在 [1.5, 2.5]dp", delta2Dp in 1.5f..2.5f)
            assertEquals(36f, avatar1Bounds.width / d, 0.5f)
            assertEquals(36f, avatar1Bounds.height / d, 0.5f)
            assertEquals(64f, (title1Bounds.left - row1Bounds.left) / d, 0.5f)
        }

        // 2) 30sp + fontScale 1.3：头像仍为 36dp，首字母不溢出圆框，且不进合并语义树
        withAnimatorDurationScale(0f) {
            setContent {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale = 1.3f),
                    LocalHiImageLoader provides OfflineTestImageLoader,
                ) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, fontSizeStep = HiFontSizeStep.STEP_10, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.width(340.dp).testTag("row_30sp")) {
                            ThreadListRow(oneLine, rowIndex = 0, selected = false, compactLayout = false, onClick = {}, referenceDate = refDate)
                        }
                    }
                }
            }
            waitForIdle()
            val d = density.density
            val initialNode = onNode(hasText("A") and hasAnyAncestor(hasTestTag("row_30sp")), useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val titleNode = onNode(hasText("单行短标题") and hasAnyAncestor(hasTestTag("row_30sp")), useUnmergedTree = true).fetchSemanticsNode()
            val avatarNode = requireNotNull(initialNode.parent)
            val avatarBounds = avatarNode.boundsInRoot
            val initialBounds = initialNode.boundsInRoot
            assertEquals("30sp+1.3x 下头像宽仍须为 36dp", 36f, avatarBounds.width / d, 0.5f)
            assertEquals("30sp+1.3x 下头像高仍须为 36dp", 36f, avatarBounds.height / d, 0.5f)
            val expectedOffsetDp = with(Density(d, fontScale = 1.3f)) {
                resolveLargeAvatarTopOffset(hiTypographyTokens(HiFontSizeStep.STEP_10).threadTitle.lineHeight.toDp()).value
            }
            assertEquals(
                "30sp+1.3x 下头像顶部应按 ((首行行高 - 36dp) * 0.5).coerceIn(2dp, 8dp) 对齐首行重心",
                expectedOffsetDp,
                (avatarBounds.top - titleNode.boundsInRoot.top) / d,
                0.5f,
            )
            assertEquals(2.dp, resolveLargeAvatarTopOffset(22.4.dp))
            assertEquals(3.dp, resolveLargeAvatarTopOffset(42.dp))
            assertEquals(8.dp, resolveLargeAvatarTopOffset(54.6.dp))
            assertTrue(
                "30sp+1.3x 下首字母 bounds($initialBounds) 不得溢出 36dp 头像圆框($avatarBounds)",
                initialBounds.left >= avatarBounds.left - 0.5f &&
                    initialBounds.top >= avatarBounds.top - 0.5f &&
                    initialBounds.right <= avatarBounds.right + 0.5f &&
                    initialBounds.bottom <= avatarBounds.bottom + 0.5f,
            )
            onNodeWithText("A", useUnmergedTree = false).assertDoesNotExist()
        }
    }

    // ---- 验收 5：窄宽度规则（论坛与搜索，240/239/220/219/160 + 30sp + 跨年日期） ----

    @Test
    fun acceptance5_narrowWidthRules_forumAndSearch_and160dp30spStress() {
        val forumItem = ThreadListItem(
            ThreadSummary("n1", "窄宽度阶梯测试帖子标题验证截断与防重叠", null, "数码", false, false, true, "超长作者用户名测试", "1", null, "2025-12-31", "2025-12-31", "超长作者用户名测试", "999", "12345", false, 5),
            isVisited = false,
        )
        val searchItem = SearchItem("sn1", null, "搜索窄宽度阶梯测试标题验证防重叠", null, "超长作者用户名测试", "1", null, "2025-12-31 18:00", "Discovery")

        // 1) 论坛行：240 / 239 / 220 / 219 / 160dp
        withAnimatorDurationScale(0f) {
            var widthDp by mutableStateOf(240.dp)
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.width(widthDp).testTag("forum_narrow")) {
                            ThreadListRow(forumItem, rowIndex = 0, selected = false, compactLayout = widthDp < 300.dp, onClick = {}, referenceDate = refDate)
                        }
                    }
                }
            }
            val d = density.density

            // 240dp：仍有 36dp 头像
            waitForIdle()
            assertEquals("论坛 240dp 仍有 36dp 头像", 36f, findAvatarsIn("forum_narrow", "超").single().width / d, 0.5f)
            onNodeWithText("2025-12-31", useUnmergedTree = true).assertIsDisplayed()

            // 239dp：无 36dp 头像，退回 18dp 行内头像
            widthDp = 239.dp
            waitForIdle()
            assertEquals("论坛 239dp 退回 18dp 行内头像", 18f, findAvatarsIn("forum_narrow", "超").single().width / d, 0.5f)
            onNodeWithText("2025-12-31", useUnmergedTree = true).assertIsDisplayed()

            // 220dp：仍有 18dp 头像与时间
            widthDp = 220.dp
            waitForIdle()
            assertEquals("论坛 220dp 仍有 18dp 头像", 18f, findAvatarsIn("forum_narrow", "超").single().width / d, 0.5f)
            onNodeWithText("2025-12-31", useUnmergedTree = true).assertIsDisplayed()

            // 219dp & 160dp：无任何头像、12dp 内边距、无时间与分类/投票、作者与回复数可见
            listOf(219.dp, 160.dp).forEach { w ->
                widthDp = w
                waitForIdle()
                assertEquals("论坛 ${w.value.toInt()}dp 无任何头像", 0, findAvatarsIn("forum_narrow", "超").size)
                val hostBounds = onNodeWithTag("forum_narrow").fetchSemanticsNode().boundsInRoot
                val titleBounds = onNodeWithText("窄宽度阶梯测试", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertEquals("论坛 ${w.value.toInt()}dp 左内边距须为 12dp", 12f, (titleBounds.left - hostBounds.left) / d, 0.5f)
                onNodeWithText("2025-12-31", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("数码", substring = true, useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("投票", substring = true, useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("12345", substring = true, useUnmergedTree = true).assertDoesNotExist()
                val authorNode = onNodeWithText("超长作者用户名测试", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                val replyNode = onNodeWithText("999", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                assertTrue("论坛 ${w.value.toInt()}dp 作者 visibleEnd > 0", textLayoutOf(authorNode).getLineEnd(0, visibleEnd = true) > 0)
                assertTrue("论坛 ${w.value.toInt()}dp 回复数 visibleEnd > 0", textLayoutOf(replyNode).getLineEnd(0, visibleEnd = true) > 0)
                assertTrue("论坛 ${w.value.toInt()}dp 作者与回复数不重叠", authorNode.boundsInRoot.right <= replyNode.boundsInRoot.left + 1f)
            }
        }

        // 2) 搜索结果：240 / 239 / 220 / 219 / 160dp
        withAnimatorDurationScale(0f) {
            var widthDp by mutableStateOf(240.dp)
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.width(widthDp).testTag("search_narrow")) {
                            SearchScreenContent(
                                uiState = SearchUiState(
                                    query = "测试",
                                    hasSubmitted = true,
                                    results = PagedTabState(items = listOf(searchItem), page = 1, hasMore = false, hasLoadedOnce = true),
                                ),
                            )
                        }
                    }
                }
            }
            val d = density.density

            waitForIdle()
            assertEquals("搜索 240dp 仍有 36dp 头像", 36f, findAvatarsIn("search_narrow", "超").single().width / d, 0.5f)
            onNodeWithText("2025-12-31", useUnmergedTree = true).assertIsDisplayed()

            widthDp = 239.dp
            waitForIdle()
            assertEquals("搜索 239dp 退回 18dp 行内头像", 18f, findAvatarsIn("search_narrow", "超").single().width / d, 0.5f)
            onNodeWithText("2025-12-31", useUnmergedTree = true).assertIsDisplayed()

            widthDp = 220.dp
            waitForIdle()
            assertEquals("搜索 220dp 仍有 18dp 头像", 18f, findAvatarsIn("search_narrow", "超").single().width / d, 0.5f)
            onNodeWithText("2025-12-31", useUnmergedTree = true).assertIsDisplayed()

            listOf(219.dp, 160.dp).forEach { w ->
                widthDp = w
                waitForIdle()
                assertEquals("搜索 ${w.value.toInt()}dp 无任何头像", 0, findAvatarsIn("search_narrow", "超").size)
                val hostBounds = onNodeWithTag("search_narrow").fetchSemanticsNode().boundsInRoot
                val titleBounds = onNodeWithText("搜索窄宽度阶梯", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertEquals("搜索 ${w.value.toInt()}dp 左内边距须为 12dp", 12f, (titleBounds.left - hostBounds.left) / d, 0.5f)
                onNodeWithText("2025-12-31", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("Discovery", substring = true, useUnmergedTree = true).assertDoesNotExist()
                val authorNode = onNodeWithText("超长作者用户名测试", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                assertTrue("搜索 ${w.value.toInt()}dp 作者 visibleEnd > 0", textLayoutOf(authorNode).getLineEnd(0, visibleEnd = true) > 0)
            }
        }

        // 3) 160dp + 30sp + fontScale 1.3 + 跨年日期：论坛与搜索均不崩溃、不重叠
        withAnimatorDurationScale(0f) {
            setContent {
                val base = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(base.density, fontScale = 1.3f),
                    LocalHiImageLoader provides OfflineTestImageLoader,
                ) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, fontSizeStep = HiFontSizeStep.STEP_10, seed = HiColorPresets.Brand.toSeed()) {
                        Column(Modifier.width(160.dp)) {
                            Box(Modifier.width(160.dp).testTag("stress_forum")) {
                                ThreadListRow(forumItem, rowIndex = 0, selected = false, compactLayout = true, onClick = {}, referenceDate = refDate)
                            }
                            Box(Modifier.width(160.dp).testTag("stress_search")) {
                                SearchScreenContent(
                                    uiState = SearchUiState(
                                        query = "测试",
                                        hasSubmitted = true,
                                        results = PagedTabState(items = listOf(searchItem), page = 1, hasMore = false, hasLoadedOnce = true),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val forumHost = onNodeWithTag("stress_forum").fetchSemanticsNode().boundsInRoot
            val fTitle = onNode(hasText("窄宽度阶梯测试", substring = true) and hasAnyAncestor(hasTestTag("stress_forum")), useUnmergedTree = true).fetchSemanticsNode()
            val fAuthor = onNode(hasText("超长作者用户名测试") and hasAnyAncestor(hasTestTag("stress_forum")), useUnmergedTree = true).fetchSemanticsNode()
            val fReply = onNode(hasText("999") and hasAnyAncestor(hasTestTag("stress_forum")), useUnmergedTree = true).fetchSemanticsNode()
            assertTrue("160dp+30sp 论坛标题与底行不纵向重叠", fTitle.boundsInRoot.bottom <= fAuthor.boundsInRoot.top + 1f)
            assertTrue("160dp+30sp 论坛作者与回复数不横向重叠", fAuthor.boundsInRoot.right <= fReply.boundsInRoot.left + 1f)
            assertTrue("160dp+30sp 论坛回复数不溢出右界", fReply.boundsInRoot.right <= forumHost.right + 1f)
            assertTrue("160dp+30sp 论坛作者 visibleEnd > 0", textLayoutOf(fAuthor).getLineEnd(0, visibleEnd = true) > 0)
            assertTrue("160dp+30sp 论坛回复 visibleEnd > 0", textLayoutOf(fReply).getLineEnd(0, visibleEnd = true) > 0)

            val searchHost = onNodeWithTag("stress_search").fetchSemanticsNode().boundsInRoot
            val sTitle = onNode(hasText("搜索窄宽度阶梯", substring = true) and hasAnyAncestor(hasTestTag("stress_search")), useUnmergedTree = true).fetchSemanticsNode()
            val sAuthor = onNode(hasText("超长作者用户名测试") and hasAnyAncestor(hasTestTag("stress_search")), useUnmergedTree = true).fetchSemanticsNode()
            assertTrue("160dp+30sp 搜索标题与作者不纵向重叠", sTitle.boundsInRoot.bottom <= sAuthor.boundsInRoot.top + 1f)
            assertTrue("160dp+30sp 搜索作者不溢出右界", sAuthor.boundsInRoot.right <= searchHost.right + 1f)
            assertTrue("160dp+30sp 搜索作者 visibleEnd > 0", textLayoutOf(sAuthor).getLineEnd(0, visibleEnd = true) > 0)
        }
    }

    // ---- 验收 6：选中高亮几何（满宽方角无竖条同高）+ 20 预设 × 6 档对比度与 OKLCH |ΔL| ----

    @Test
    fun acceptance6_selectedHighlightGeometry_andAll20PresetsSixModesContrastAndOklchDeltaL() {
        // 1) 像素几何断言：满宽四边紧贴、无 2dp 缝隙、无圆角、无左缘竖条、与未选中行高差 <= 0.5dp
        listOf(
            Triple("light/STANDARD", HiThemeMode.LIGHT, HiThreadListLayout.STANDARD),
            Triple("dark/AVATAR", HiThemeMode.DARK, HiThreadListLayout.AVATAR),
        ).forEach { (label, mode, layout) ->
            withAnimatorDurationScale(0f) {
                val harness = MultiPaneTestHarness(richSampleContent = false)
                var expectedSelArgb = 0
                var expectedEvenArgb = 0
                setContent {
                    HiTheme(themeMode = mode, pureBlack = false, threadListLayout = layout, threadListZebra = true, seed = HiColorPresets.Brand.toSeed()) {
                        val cs = MaterialTheme.colorScheme
                        expectedSelArgb = resolveThreadRowSelectedBackground(cs, mode == HiThemeMode.DARK).toArgb()
                        expectedEvenArgb = cs.background.toArgb()
                        CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                            Box(Modifier.fillMaxSize().background(cs.background)) {
                                ForumPane(
                                    source = ForumListSource.Forum(2),
                                    chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                    selectedTid = "1002",
                                    onSelectSource = {},
                                    onOpenThread = {},
                                    onOpenLogin = {},
                                    viewModel = harness.forumViewModel,
                                )
                            }
                        }
                    }
                }
                waitForIdle()
                val bmp = onRoot().captureToImage().asAndroidBitmap()
                val d = density.density
                val row0 = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
                val row1 = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
                val row2 = onNodeWithText("测试帖子标题 1003").fetchSemanticsNode().boundsInRoot

                // 四边与四角紧贴，无内缩无圆角无 2dp 缝隙
                val topY = row1.top.roundToInt().coerceIn(0, bmp.height - 1)
                val botY = (row1.bottom.roundToInt() - 1).coerceIn(0, bmp.height - 1)
                val midY = row1.center.y.roundToInt()
                assertColorClose("$label 左上角(0px)方角紧贴", expectedSelArgb, bmp.getPixel(0, topY), tolerance = 3)
                assertColorClose("$label 左下角(0px)方角紧贴", expectedSelArgb, bmp.getPixel(0, botY), tolerance = 3)
                assertColorClose("$label 右上角方角紧贴", expectedSelArgb, bmp.getPixel(bmp.width - 1, topY), tolerance = 3)
                assertColorClose("$label 右下角方角紧贴", expectedSelArgb, bmp.getPixel(bmp.width - 1, botY), tolerance = 3)
                assertColorClose("$label 左缘 1dp 无竖条", expectedSelArgb, bmp.getPixel((1 * d).roundToInt(), midY), tolerance = 3)
                assertColorClose("$label 左缘 2dp 无竖条", expectedSelArgb, bmp.getPixel((2 * d).roundToInt(), midY), tolerance = 3)
                assertColorClose("$label 上方相邻行底像素直接相接无 2dp 缝隙", expectedEvenArgb, bmp.getPixel(0, (topY - 1).coerceAtLeast(0)), tolerance = 3)
                assertColorClose("$label 下方相邻行顶像素直接相接无 2dp 缝隙", expectedEvenArgb, bmp.getPixel(0, (botY + 1).coerceAtMost(bmp.height - 1)), tolerance = 3)
                assertEquals("$label 选中行紧贴上行无缝隙", row0.bottom, row1.top, 0.5f)
                assertEquals("$label 选中行紧贴下行无缝隙", row1.bottom, row2.top, 0.5f)
            }
        }

        // 2) 斑马格关闭时，紧邻选中行上下边界不画分隔线，以等高 0.5dp 空白代替且高度无跳动
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness(richSampleContent = false)
            var bgArgb = 0
            var divArgb = 0
            var selArgb = 0
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, pureBlack = false, threadListLayout = HiThreadListLayout.AVATAR, threadListZebra = false, seed = HiColorPresets.Brand.toSeed()) {
                    val cs = MaterialTheme.colorScheme
                    bgArgb = cs.background.toArgb()
                    divArgb = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.background).toArgb()
                    selArgb = resolveThreadRowSelectedBackground(cs, false).toArgb()
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.fillMaxSize().background(cs.background)) {
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                selectedTid = "1002",
                                onSelectSource = {},
                                onOpenThread = {},
                                onOpenLogin = {},
                                viewModel = harness.forumViewModel,
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val bmp = onRoot().captureToImage().asAndroidBitmap()
            val d = density.density
            val row0 = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
            val row1 = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
            val row2 = onNodeWithText("测试帖子标题 1003").fetchSemanticsNode().boundsInRoot
            val row3 = onNodeWithText("测试帖子标题 1004").fetchSemanticsNode().boundsInRoot
            assertColorClose("关斑马选中行左缘应为选中底色", selArgb, bmp.getPixel(0, row1.center.y.roundToInt()), tolerance = 3)
            assertNoDivider(bmp, row0.bottom, row1.top, bgArgb, selArgb, d)
            assertNoDivider(bmp, row1.bottom, row2.top, selArgb, bgArgb, d)
            assertIndentedDivider("关斑马非选中普通行(2-3)", bmp, row2.bottom, row3.top, bgArgb, divArgb, indentDp = 64f, d = d)
        }

        // 3) 20 套预设 × 6 档主题态：OKLCH |ΔL| >= 0.03（相对 background 与 surfaceContainer）+ 未读/已读/版主高亮已读对比度 >= 4.5:1
        val discuzColors = listOf("#EE1B2E", "#3C9D40", "#2B65B7", "#EC1282", "#EE5023", "#8F2A90", "#2897C5", "#996600", "#FFFF00", "red", "rgb(60, 157, 64)", "#000000", "#FFFFFF")
        val modeNames = listOf("light/STANDARD", "light/PURE_WHITE", "light/WARM_PAPER", "light/PALE_GREEN", "dark", "pureBlack")
        val worstByMode = linkedMapOf<String, FloatArray>() // [minDeltaBg, minDeltaSc, minUnread, minRead, minModRead]
        modeNames.forEach { worstByMode[it] = floatArrayOf(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE) }

        HiColorPresets.ALL.forEach { preset ->
            val sixModes = HiLightBackground.entries.map { lb ->
                Triple("light/${lb.name}", hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = lb), false)
            } + listOf(
                Triple("dark", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false), true),
                Triple("pureBlack", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true), true),
            )
            sixModes.forEach { (mode, scheme, isDark) ->
                val selectedBg = resolveThreadRowSelectedBackground(scheme, isDark)
                assertTrue("${preset.id}/$mode 选中底色必须不透明", selectedBg.alpha >= 0.999f)
                val deltaBg = abs(oklchL(selectedBg) - oklchL(scheme.background))
                val deltaSc = abs(oklchL(selectedBg) - oklchL(scheme.surfaceContainer))
                assertTrue("${preset.id}/$mode |ΔL(selected, bg)|=$deltaBg < 0.03", deltaBg >= 0.03f)
                assertTrue("${preset.id}/$mode |ΔL(selected, sc)|=$deltaSc < 0.03", deltaSc >= 0.03f)

                val unreadFg = resolveThreadTitleColor(scheme, isVisited = false, darkTheme = isDark).compositeOver(selectedBg)
                val readFg = resolveThreadTitleColor(scheme, isVisited = true, darkTheme = isDark).compositeOver(selectedBg)
                val unreadRatio = wcagContrastRatio(unreadFg, selectedBg)
                val readRatio = wcagContrastRatio(readFg, selectedBg)
                assertTrue("${preset.id}/$mode 未读对比度=$unreadRatio < 4.5", unreadRatio >= 4.5f)
                assertTrue("${preset.id}/$mode 普通已读对比度=$readRatio < 4.5", readRatio >= 4.5f)

                var minModRead = Float.MAX_VALUE
                discuzColors.forEach { css ->
                    val modUnread = resolveHighlightedThreadTitleColor(scheme, css, selectedBg, isVisited = false, darkTheme = isDark)
                    val modRead = resolveHighlightedThreadTitleColor(scheme, css, selectedBg, isVisited = true, darkTheme = isDark)
                    val rUnread = wcagContrastRatio(modUnread, selectedBg)
                    val rRead = wcagContrastRatio(modRead, selectedBg)
                    assertTrue("${preset.id}/$mode/$css 版主高亮未读对比度=$rUnread < 4.5", rUnread >= 4.5f)
                    assertTrue("${preset.id}/$mode/$css 版主高亮已读对比度=$rRead < 4.5", rRead >= 4.5f)
                    if (rRead < minModRead) minModRead = rRead
                }

                val acc = worstByMode.getValue(mode)
                acc[0] = minOf(acc[0], deltaBg)
                acc[1] = minOf(acc[1], deltaSc)
                acc[2] = minOf(acc[2], unreadRatio)
                acc[3] = minOf(acc[3], readRatio)
                acc[4] = minOf(acc[4], minModRead)
            }
        }
        // 打印各档最差值供验收报告逐项引用
        worstByMode.forEach { (mode, v) ->
            println("U26_SELECTED_MATRIX $mode dL_bg=%.4f dL_sc=%.4f unread=%.2f read=%.2f modRead=%.2f".format(v[0], v[1], v[2], v[3], v[4]))
        }
    }

    // ---- 验收 7：头像 URL 白名单过滤与合法地址 size(sizePx) ----

    @Test
    fun acceptance7_avatarUrlSanitization_blocksDangerousSchemes_andPassesSizePxForValidUrls() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dangerousUrls = listOf(
            "javascript:alert(1)",
            "JAVASCRIPT:alert(1)",
            "file:///etc/passwd",
            "content://com.android.contacts/contacts",
            "data:image/png;base64,iVBORw0KGgo=",
            "intent://evil#Intent;end",
            "mailto:test@example.com",
        )

        // 1) 危险 scheme 在 STANDARD(18dp)、AVATAR(36dp 论坛与搜索)、AVATAR 239dp 回退(18dp 搜索) 下全部被拦截，Coil 收到 0 次请求
        val blockedRequests = CopyOnWriteArrayList<ImageRequest>()
        val blockedLoader = createRecordingImageLoader(context, blockedRequests)
        try {
            withAnimatorDurationScale(0f) {
                setContent {
                    CompositionLocalProvider(LocalHiImageLoader provides blockedLoader) {
                        Column(Modifier.width(411.dp)) {
                            HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.STANDARD, seed = HiColorPresets.Brand.toSeed()) {
                                Column {
                                    dangerousUrls.forEachIndexed { idx, url ->
                                        ThreadListRow(
                                            item = ThreadListItem(
                                                ThreadSummary("ds$idx", "标准危险头像 $idx", null, null, false, false, false, "Safe$idx", "$idx", url, "2026-12-01", "09:00", "Safe$idx", "1", "10", false, 1),
                                                isVisited = false,
                                            ),
                                            rowIndex = idx,
                                            selected = false,
                                            compactLayout = false,
                                            onClick = {},
                                            referenceDate = refDate,
                                        )
                                    }
                                }
                            }
                            HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                                Column {
                                    dangerousUrls.forEachIndexed { idx, url ->
                                        ThreadListRow(
                                            item = ThreadListItem(
                                                ThreadSummary("da$idx", "头像模式危险头像 $idx", null, null, false, false, false, "Zafe$idx", "$idx", url, "2026-12-01", "09:00", "Zafe$idx", "1", "10", false, 1),
                                                isVisited = false,
                                            ),
                                            rowIndex = idx,
                                            selected = false,
                                            compactLayout = false,
                                            onClick = {},
                                            referenceDate = refDate,
                                        )
                                    }
                                    Box(Modifier.width(411.dp)) {
                                        SearchScreenContent(
                                            uiState = SearchUiState(
                                                query = "危险",
                                                hasSubmitted = true,
                                                results = PagedTabState(
                                                    items = dangerousUrls.mapIndexed { idx, url ->
                                                        SearchItem("sd$idx", null, "搜索危险头像 $idx", null, "Qafe$idx", "$idx", url, "09:00", "Discovery")
                                                    },
                                                    page = 1,
                                                    hasMore = false,
                                                    hasLoadedOnce = true,
                                                ),
                                            ),
                                        )
                                    }
                                    Box(Modifier.width(239.dp)) {
                                        SearchScreenContent(
                                            uiState = SearchUiState(
                                                query = "危险窄",
                                                hasSubmitted = true,
                                                results = PagedTabState(
                                                    items = listOf(SearchItem("sdn", null, "搜索窄回退危险头像", null, "Nafe", "9", "javascript:alert(2)", "09:00", "Discovery")),
                                                    page = 1,
                                                    hasMore = false,
                                                    hasLoadedOnce = true,
                                                ),
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                assertEquals("全部危险 scheme 的 avatarUrl 不得交给 Coil，实际请求=${blockedRequests.map { it.data }}", 0, blockedRequests.size)
                assertTrue("应显示首字母占位", onAllNodesWithText("S", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                assertTrue("AVATAR 模式应显示首字母占位", onAllNodesWithText("Z", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
            }
        } finally {
            blockedLoader.shutdown()
        }

        // 2) 合法 https URL 请求必须携带精确 size(sizePx)：STANDARD=18dp，AVATAR=36dp
        val validUrl18 = "https://www.4d4y.com/forum/uc_server/data/avatar/000/01/00/01_avatar_middle.jpg"
        val validUrl36 = "https://www.4d4y.com/forum/uc_server/data/avatar/000/01/00/02_avatar_middle.jpg"
        val validUrlSearch36 = "https://www.4d4y.com/forum/uc_server/data/avatar/000/01/00/03_avatar_middle.jpg"
        val validRequests = CopyOnWriteArrayList<ImageRequest>()
        val validLoader = createRecordingImageLoader(context, validRequests)
        try {
            withAnimatorDurationScale(0f) {
                setContent {
                    CompositionLocalProvider(LocalHiImageLoader provides validLoader) {
                        Column(Modifier.width(411.dp)) {
                            HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.STANDARD, seed = HiColorPresets.Brand.toSeed()) {
                                ThreadListRow(
                                    item = ThreadListItem(
                                        ThreadSummary("v18", "合法 18dp 头像", null, null, false, false, false, "Alice", "1", validUrl18, "2026-12-01", "09:00", "Alice", "1", "10", false, 1),
                                        isVisited = false,
                                    ),
                                    rowIndex = 0,
                                    selected = false,
                                    compactLayout = false,
                                    onClick = {},
                                    referenceDate = refDate,
                                )
                            }
                            HiTheme(themeMode = HiThemeMode.LIGHT, threadListLayout = HiThreadListLayout.AVATAR, seed = HiColorPresets.Brand.toSeed()) {
                                Column {
                                    ThreadListRow(
                                        item = ThreadListItem(
                                            ThreadSummary("v36", "合法 36dp 头像", null, null, false, false, false, "Bob", "2", validUrl36, "2026-12-01", "09:00", "Bob", "1", "10", false, 1),
                                            isVisited = false,
                                        ),
                                        rowIndex = 0,
                                        selected = false,
                                        compactLayout = false,
                                        onClick = {},
                                        referenceDate = refDate,
                                    )
                                    SearchScreenContent(
                                        uiState = SearchUiState(
                                            query = "合法",
                                            hasSubmitted = true,
                                            results = PagedTabState(
                                                items = listOf(SearchItem("vs36", null, "搜索合法 36dp 头像", null, "Carol", "3", validUrlSearch36, "09:00", "Discovery")),
                                                page = 1,
                                                hasMore = false,
                                                hasLoadedOnce = true,
                                            ),
                                        ),
                                    )
                                }
                            }
                        }
                    }
                }
                waitForIdle()
                val px18 = with(density) { 18.dp.roundToPx() }
                val px36 = with(density) { 36.dp.roundToPx() }
                val req18 = validRequests.firstOrNull { it.data == validUrl18 }
                val req36 = validRequests.firstOrNull { it.data == validUrl36 }
                val reqSearch36 = validRequests.firstOrNull { it.data == validUrlSearch36 }
                assertNotNull("合法 STANDARD 头像应发出请求", req18)
                assertNotNull("合法 AVATAR 论坛头像应发出请求", req36)
                assertNotNull("合法 AVATAR 搜索头像应发出请求", reqSearch36)
                runBlocking {
                    assertEquals(Size(Dimension(px18), Dimension(px18)), requireNotNull(req18).sizeResolver.size())
                    assertEquals(Size(Dimension(px36), Dimension(px36)), requireNotNull(req36).sizeResolver.size())
                    assertEquals(Size(Dimension(px36), Dimension(px36)), requireNotNull(reqSearch36).sizeResolver.size())
                }
            }
        } finally {
            validLoader.shutdown()
        }
    }

    // ---- 辅助方法 ----

    private fun assertForumZebraAndDivider(
        label: String,
        source: ForumListSource,
        width: Dp,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        layout: HiThreadListLayout,
        zebra: Boolean,
        expectZebra: Boolean,
        expectDividerIndentDp: Float?,
    ) = withAnimatorDurationScale(0f) {
        val vm = if (source == ForumListSource.TodayNew) {
            createTodayNewForumVm(
                listOf(
                    SearchItem("1001", null, "测试帖子标题 1001", null, "author1", "1", null, "2026-12-01 09:30", "Discovery"),
                    SearchItem("1002", null, "测试帖子标题 1002", null, "author2", "2", null, "2026-12-01 09:20", "Geek Talks"),
                ),
            )
        } else {
            MultiPaneTestHarness(richSampleContent = false).forumViewModel
        }
        var bgArgb = 0
        var scArgb = 0
        var divArgb = 0
        setContent {
            HiTheme(themeMode = themeMode, pureBlack = pureBlack, threadListLayout = layout, threadListZebra = zebra, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                bgArgb = cs.background.toArgb()
                scArgb = cs.surfaceContainer.toArgb()
                divArgb = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.background).toArgb()
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    Box(Modifier.width(width).fillMaxSize().background(cs.background)) {
                        ForumPane(
                            source = source,
                            chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                            selectedTid = null,
                            onSelectSource = {},
                            onOpenThread = {},
                            onOpenLogin = {},
                            viewModel = vm,
                        )
                    }
                }
            }
        }
        waitForIdle()
        val bmp = onRoot().captureToImage().asAndroidBitmap()
        val d = density.density
        val row0 = onNodeWithText("测试帖子标题 1001").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row1 = onNodeWithText("测试帖子标题 1002").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val leftX = (2 * d).roundToInt()
        assertColorClose("$label 偶行底色", bgArgb, bmp.getPixel(leftX, row0.center.y.roundToInt()))
        assertColorClose("$label 奇行底色", if (expectZebra) scArgb else bgArgb, bmp.getPixel(leftX, row1.center.y.roundToInt()))
        if (expectDividerIndentDp == null) {
            assertNoDivider(bmp, row0.bottom, row1.top, bgArgb, scArgb, d)
        } else {
            assertIndentedDivider(label, bmp, row0.bottom, row1.top, bgArgb, divArgb, expectDividerIndentDp, d)
        }
    }

    private fun assertMineListMatrix(
        label: String,
        width: Dp,
        themeMode: HiThemeMode,
        pureBlack: Boolean,
        layout: HiThreadListLayout,
        zebra: Boolean,
        expectZebra: Boolean,
        expectDividerIndentDp: Float?,
        title0: String,
        title1: String,
        content: @Composable () -> Unit,
    ) = withAnimatorDurationScale(0f) {
        var bgArgb = 0
        var scArgb = 0
        var divArgb = 0
        setContent {
            HiTheme(themeMode = themeMode, pureBlack = pureBlack, threadListLayout = layout, threadListZebra = zebra, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                bgArgb = cs.background.toArgb()
                scArgb = cs.surfaceContainer.toArgb()
                divArgb = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.background).toArgb()
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    Box(Modifier.width(width).fillMaxSize().background(cs.background)) { content() }
                }
            }
        }
        waitForIdle()
        val bmp = onRoot().captureToImage().asAndroidBitmap()
        val d = density.density
        val row0 = onNodeWithText(title0).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row1 = onNodeWithText(title1).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val leftX = (2 * d).roundToInt()
        assertColorClose("$label 偶行底色", bgArgb, bmp.getPixel(leftX, row0.center.y.roundToInt()))
        assertColorClose("$label 奇行底色", if (expectZebra) scArgb else bgArgb, bmp.getPixel(leftX, row1.center.y.roundToInt()))
        if (expectDividerIndentDp == null) {
            assertNoDivider(bmp, row0.bottom, row1.top, bgArgb, scArgb, d)
        } else {
            assertIndentedDivider(label, bmp, row0.bottom, row1.top, bgArgb, divArgb, expectDividerIndentDp, d)
        }
    }

    private fun androidx.compose.ui.test.ComposeUiTest.findAvatarsIn(
        hostTag: String,
        initialText: String,
    ): List<androidx.compose.ui.geometry.Rect> =
        onAllNodes(hasText(initialText) and hasAnyAncestor(hasTestTag(hostTag)), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { it.parent?.boundsInRoot }

    private fun createSettingsVm(repo: FakeSettingsRepository): SettingsViewModel = SettingsViewModel(
        settingsRepository = repo,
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

    private fun createTodayNewForumVm(items: List<SearchItem>): ForumViewModel {
        val searchRepo = object : SearchRepository by OfflineSearchRepository() {
            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority): SearchResult =
                SearchResult.Success(page, false, SearchPage("tn", 1, items, offlinePageMeta()))
        }
        val emptyThreadRepo = object : ThreadListRepository {
            private val st = MutableStateFlow(ThreadListLoadState(ThreadListQuery(2, false)))
            override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult =
                ThreadListBatchResult(query, false, emptyList(), emptyList(), 1, 1, false, 1, offlinePageMeta())
            override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = st
            override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { list -> list.map { ThreadListItem(it, false) } }
        }
        return ForumViewModel(
            threadListRepository = emptyThreadRepo,
            searchRepository = searchRepo,
            settingsRepository = RecordingSettingsRepository(),
            authRepository = OfflineAuthRepository(),
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { refDate },
        )
    }

    private fun createRecordingImageLoader(
        context: Application,
        requested: CopyOnWriteArrayList<ImageRequest>,
    ): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(
                Interceptor { chain ->
                    requested += chain.request
                    SuccessResult(ColorImage(AndroidColor.CYAN, 64, 64), chain.request)
                },
            )
        }
        .build()

    private fun textLayoutOf(node: SemanticsNode): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        val ok = node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true
        assertTrue("缺少 GetTextLayoutResult", ok && layouts.isNotEmpty())
        return layouts.first()
    }

    private fun oklchL(color: Color): Float {
        fun srgbToLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        val r = srgbToLinear(color.red)
        val g = srgbToLinear(color.green)
        val b = srgbToLinear(color.blue)
        val l = cbrt((0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b).toDouble()).toFloat()
        val m = cbrt((0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b).toDouble()).toFloat()
        val s = cbrt((0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b).toDouble()).toFloat()
        return 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
    }

    private fun pixelDelta(a: Int, b: Int): Int = maxOf(
        abs(AndroidColor.red(a) - AndroidColor.red(b)),
        abs(AndroidColor.green(a) - AndroidColor.green(b)),
        abs(AndroidColor.blue(a) - AndroidColor.blue(b)),
    )

    private fun assertColorClose(label: String, expected: Int, actual: Int, tolerance: Int = 2) {
        val delta = pixelDelta(expected, actual)
        assertTrue(
            "$label 期望 #${expected.toUInt().toString(16)} 实际 #${actual.toUInt().toString(16)} (delta=$delta > $tolerance)",
            delta <= tolerance,
        )
    }

    private fun assertNoDivider(bmp: Bitmap, upperBottom: Float, lowerTop: Float, upperBg: Int, lowerBg: Int, d: Float) {
        val yStart = (upperBottom - 2 * d).roundToInt().coerceIn(0, bmp.height - 1)
        val yEnd = (lowerTop + 2 * d).roundToInt().coerceIn(yStart, bmp.height - 1)
        listOf(10f, 30f, 80f, 150f).forEach { xDp ->
            val x = (xDp * d).roundToInt().coerceIn(0, bmp.width - 1)
            for (y in yStart..yEnd) {
                val px = bmp.getPixel(x, y)
                val ok = pixelDelta(px, upperBg) <= 3 || pixelDelta(px, lowerBg) <= 3
                assertTrue("无分隔线接缝处 x=${xDp}dp y=$y 出现异常色 #${px.toUInt().toString(16)}", ok)
            }
        }
    }

    private fun assertIndentedDivider(
        label: String,
        bmp: Bitmap,
        upperBottom: Float,
        lowerTop: Float,
        bgArgb: Int,
        expectedDividerArgb: Int,
        indentDp: Float,
        d: Float,
    ) {
        val yStart = (upperBottom - 1).roundToInt().coerceIn(0, bmp.height - 1)
        val yEnd = (lowerTop + 1).roundToInt().coerceIn(yStart, bmp.height - 1)
        val beforeX = ((indentDp - 4f).coerceAtLeast(2f) * d).roundToInt().coerceIn(0, bmp.width - 1)
        val afterX = ((indentDp + 8f) * d).roundToInt().coerceIn(0, bmp.width - 1)
        for (y in yStart..yEnd) {
            assertColorClose("$label 缩进 ${indentDp}dp 左侧(${indentDp - 4f}dp)不得画分隔线", bgArgb, bmp.getPixel(beforeX, y), tolerance = 3)
        }
        var foundDivider = false
        for (y in yStart..yEnd) {
            val px = bmp.getPixel(afterX, y)
            if (pixelDelta(px, bgArgb) >= 6 && pixelDelta(px, expectedDividerArgb) <= 12) {
                foundDivider = true
                break
            }
        }
        assertTrue("$label 缩进 ${indentDp}dp 右侧(${indentDp + 8f}dp)必须存在分隔线", foundDivider)
    }
}
