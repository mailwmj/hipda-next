package net.jejer.hipda.feature.forum

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.cbrt
import kotlin.math.hypot
import kotlin.math.pow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.search.SearchResult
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
import net.jejer.hipda.feature.profile.UserProfileScreenContent
import net.jejer.hipda.feature.profile.UserProfileTab
import net.jejer.hipda.feature.profile.UserProfileUiState
import net.jejer.hipda.feature.profile.parseProfileDetails
import net.jejer.hipda.feature.search.SearchScreenContent
import net.jejer.hipda.feature.search.SearchUiState
import net.jejer.hipda.feature.threaddetail.body.TextColorContrastAdjuster
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.wcagContrastRatio
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.designsystem.state.HiLoadState
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * M3 验收 2 & 3：
 * - 20 主题预设 × 6 主题态（浅标准/纯白/暖纸/淡绿/深色/OLED 纯黑）× 3 行底色（偶/奇/选中合成底）× 13 种 Discuz 高亮色对比度与已读保留彩度矩阵；
 * - 畸形颜色回退、半透明底色前置校验、字重映射；
 * - 经真实 `ForumViewModel` 的「今日新帖」端到端渲染；
 * - `SearchScreenContent` 与 `UserProfileScreenContent` 奇数斑马行实渲对比度（相对 `cs.surfaceContainer` ≥ 4.5:1）与 Bold 字重；
 * - 选中行合成底实渲对比度与 U23 30sp 字号兼容。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class ThreadHighlightContrastAndRenderTest {

    @Test
    fun all20Presets_sixModes_threeRowBackgrounds_allDiscuzColors_meetWcag4_5AndVisitedChromaInvariants() {
        assertEquals(20, HiColorPresets.ALL.size)
        assertEquals(4, HiLightBackground.entries.size)

        val chromaticColors = listOf(
            "#EE1B2E",
            "#3C9D40",
            "#2B65B7",
            "#EC1282",
            "#EE5023",
            "#8F2A90",
            "#2897C5",
            "#996600",
            "#FFFF00",
            "red",
            "rgb(60, 157, 64)",
        )
        val achromaticColors = listOf("#000000", "#FFFFFF")
        val allColors = chromaticColors + achromaticColors

        var totalChecked = 0
        HiColorPresets.ALL.forEach { preset ->
            val sixModes = HiLightBackground.entries.map { lightBg ->
                Triple(
                    "light/${lightBg.name}",
                    hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = lightBg),
                    false,
                )
            } + listOf(
                Triple("dark", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false), true),
                Triple("pureBlack", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true), true),
            )

            sixModes.forEach { (mode, scheme, darkTheme) ->
                val normalReadGray = resolveThreadTitleColor(scheme, isVisited = true, darkTheme = darkTheme)
                val rowBackgrounds = listOf(
                    "evenBg" to scheme.background,
                    "oddSurfaceContainer" to scheme.surfaceContainer,
                    "selectedComposite" to resolveThreadRowBackground(scheme, selected = true).compositeOver(scheme.background),
                )

                rowBackgrounds.forEach { (bgLabel, bg) ->
                    allColors.forEach { rawColor ->
                        totalChecked += 1
                        val tag = "${preset.id}/$mode/$bgLabel/$rawColor"
                        val unreadColor = resolveHighlightedThreadTitleColor(
                            colorScheme = scheme,
                            rawTitleColor = rawColor,
                            rowBackground = bg,
                            isVisited = false,
                            darkTheme = darkTheme,
                        )
                        val readColor = resolveHighlightedThreadTitleColor(
                            colorScheme = scheme,
                            rawTitleColor = rawColor,
                            rowBackground = bg,
                            isVisited = true,
                            darkTheme = darkTheme,
                        )

                        val unreadRatio = wcagContrastRatio(unreadColor, bg)
                        val readRatio = wcagContrastRatio(readColor, bg)
                        assertTrue("$tag 未读对比度=$unreadRatio < 4.5 ($unreadColor on $bg)", unreadRatio >= 4.5f)
                        assertTrue("$tag 已读对比度=$readRatio < 4.5 ($readColor on $bg)", readRatio >= 4.5f)

                        if (rawColor in chromaticColors) {
                            val unreadChroma = oklchChroma(unreadColor)
                            val readChroma = oklchChroma(readColor)
                            assertNotEquals("$tag 已读有彩色不得等于未读色", unreadColor, readColor)
                            assertNotEquals("$tag 已读有彩色不得退化为普通已读灰", normalReadGray, readColor)
                            assertTrue(
                                "$tag 已读彩度($readChroma)必须严格低于未读彩度($unreadChroma)",
                                readChroma < unreadChroma,
                            )
                            assertTrue(
                                "$tag 已读彩度($readChroma)必须 > 0.02f 以保留高亮色相",
                                readChroma > 0.02f,
                            )
                        } else if ((rawColor == "#000000" && !darkTheme) || (rawColor == "#FFFFFF" && darkTheme)) {
                            assertNotEquals("$tag 无彩色输入已读应较未读略淡($unreadColor vs $readColor)", unreadColor, readColor)
                        }
                    }
                }
            }
        }
        assertEquals(20 * 6 * 3 * 13, totalChecked)
    }

    @Test
    fun malformedColorsFallbackSafely_translucentBgRejected_andFontWeightsMatchSpec() {
        val lightScheme = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false, lightBackground = HiLightBackground.WARM_PAPER)
        val darkScheme = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = true, pureBlack = true)
        val invalidInputs = listOf(null, "", "   ", "not-a-color", "javascript:alert(1)", "expression(1)", "#zzzzzz", "url(https://evil.invalid)")

        listOf(lightScheme to false, darkScheme to true).forEach { (scheme, darkTheme) ->
            listOf(false, true).forEach { visited ->
                val expected = resolveThreadTitleColor(scheme, isVisited = visited, darkTheme = darkTheme)
                invalidInputs.forEach { raw ->
                    val actual = resolveHighlightedThreadTitleColor(scheme, raw, scheme.background, isVisited = visited, darkTheme = darkTheme)
                    assertEquals("畸形输入 '$raw' (dark=$darkTheme, visited=$visited) 必须回退默认色", expected, actual)
                }
            }

            // 未合成半透明选中底必须被前置条件拒绝，避免 adjustForBackground 静默丢 alpha
            val rawTranslucentSelected = resolveThreadRowBackground(scheme, selected = true)
            assertTrue(rawTranslucentSelected.alpha < 1f)
            try {
                resolveHighlightedThreadTitleColor(scheme, "#3C9D40", rawTranslucentSelected, isVisited = false, darkTheme = darkTheme)
                fail("传入未合成的半透明 rowBackground 应抛出 IllegalArgumentException")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }

        assertEquals(FontWeight.Bold, resolveThreadTitleFontWeight(isVisited = false, isTitleBold = true))
        assertEquals(FontWeight.SemiBold, resolveThreadTitleFontWeight(isVisited = true, isTitleBold = true))
        assertEquals(FontWeight.Medium, resolveThreadTitleFontWeight(isVisited = false, isTitleBold = false))
        assertEquals(FontWeight.Normal, resolveThreadTitleFontWeight(isVisited = true, isTitleBold = false))
    }

    @Test
    fun todayNew_endToEndThroughRealForumViewModel_rendersAdjustedHighlightColorAndBoldWeight() = withAnimatorDurationScale(0f) {
        val warmScheme = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false, lightBackground = HiLightBackground.WARM_PAPER)
        val boundaryGreen = "#1C7B22"
        val parsedBoundary = requireNotNull(TextColorContrastAdjuster.parseCssColor(boundaryGreen))
        assertTrue(wcagContrastRatio(parsedBoundary, warmScheme.background) >= 4.5f)
        assertTrue(wcagContrastRatio(parsedBoundary, warmScheme.surfaceContainer) < 4.5f)

        val todayNewSearchRepo = object : SearchRepository by OfflineSearchRepository() {
            override suspend fun getNewPosts(page: Int, searchId: String?, priority: AccessPriority): SearchResult =
                SearchResult.Success(
                    page = page,
                    fullText = false,
                    searchPage = SearchPage(
                        searchId = "tn-1",
                        maxPage = 1,
                        items = listOf(
                            SearchItem("7001", null, "今日新帖红字加粗高亮标题", null, "mod_red", "1", null, "2026-11-30 10:00", "Discovery", titleColor = "#EE1B2E", isTitleBold = true),
                            SearchItem("7002", null, "今日新帖奇行边界绿高亮标题", null, "mod_green", "2", null, "2026-11-30 09:50", "Discovery", titleColor = boundaryGreen, isTitleBold = true),
                            SearchItem("7003", null, "今日新帖普通无高亮标题", null, "normal_u", "3", null, "2026-11-30 09:40", "Discovery"),
                        ),
                        meta = offlinePageMeta(),
                    ),
                )
        }
        val emptyThreadRepo = object : ThreadListRepository {
            private val state = MutableStateFlow(ThreadListLoadState(ThreadListQuery(2, false)))
            override suspend fun loadPage(query: ThreadListQuery, startPage: Int, existingTids: Set<String>, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override suspend fun refresh(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority): ThreadListLoadResult =
                ThreadListBatchResult(query, false, emptyList(), emptyList(), 1, 1, false, 1, offlinePageMeta())
            override suspend fun loadMore(query: ThreadListQuery, minVisibleItems: Int, maxAutoBackfillPages: Int, priority: AccessPriority) = refresh(query, minVisibleItems, maxAutoBackfillPages, priority)
            override fun observeThreadList(query: ThreadListQuery): Flow<ThreadListLoadState> = state
            override fun observeFiltered(rawThreads: Flow<List<ThreadSummary>>) = rawThreads.map { list -> list.map { ThreadListItem(it, isVisited = false) } }
        }
        val vm = ForumViewModel(
            threadListRepository = emptyThreadRepo,
            searchRepository = todayNewSearchRepo,
            settingsRepository = RecordingSettingsRepository(),
            authRepository = OfflineAuthRepository(),
            siteAccessGateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }),
            todayProvider = { LocalDate.of(2026, 11, 30) },
        )
        var observedScheme: ColorScheme? = null

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, lightBackground = HiLightBackground.WARM_PAPER, seed = HiColorPresets.Brand.toSeed()) {
                observedScheme = MaterialTheme.colorScheme
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        ForumPane(
                            source = ForumListSource.TodayNew,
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

        val cs = requireNotNull(observedScheme)
        val row0Style = textLayoutOf(onNodeWithText("今日新帖红字加粗高亮标题", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
        val row1Style = textLayoutOf(onNodeWithText("今日新帖奇行边界绿高亮标题", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
        val row2Style = textLayoutOf(onNodeWithText("今日新帖普通无高亮标题", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style

        val expectedRow0Color = resolveHighlightedThreadTitleColor(cs, "#EE1B2E", cs.background, isVisited = false, darkTheme = false)
        val expectedRow1Color = resolveHighlightedThreadTitleColor(cs, boundaryGreen, cs.surfaceContainer, isVisited = false, darkTheme = false)

        assertEquals("今日新帖偶行应透传并校正 #EE1B2E 高亮色", expectedRow0Color, row0Style.color)
        assertNotEquals("今日新帖高亮色不得退回 onSurface（防 SearchItem.toThreadSummary 断链）", cs.onSurface, row0Style.color)
        assertTrue(wcagContrastRatio(row0Style.color, cs.background) >= 4.5f)
        assertEquals(FontWeight.Bold, row0Style.fontWeight)

        assertEquals("今日新帖奇行应按 surfaceContainer 校正边界绿", expectedRow1Color, row1Style.color)
        assertTrue("今日新帖奇行相对 surfaceContainer 对比度必须 >= 4.5:1", wcagContrastRatio(row1Style.color, cs.surfaceContainer) >= 4.5f)
        assertEquals(FontWeight.Bold, row1Style.fontWeight)

        assertEquals(cs.onSurface, row2Style.color)
        assertEquals(FontWeight.Medium, row2Style.fontWeight)
    }

    @Test
    fun threadListRow_selectedHighlightedRow_calibratesAgainstCompositedSelectedBgAndKeeps30spFontSize() = withAnimatorDurationScale(0f) {
        val unreadGreen = ThreadListItem(
            ThreadSummary("8101", "选中未读绿字加粗行", "#3C9D40", "讨论", false, false, false, "alice", "1", null, "2026-11-30", "10:00", "alice", "12", "200", false, 1, isTitleBold = true),
            isVisited = false,
        )
        val visitedGreen = ThreadListItem(
            ThreadSummary("8102", "选中已读绿字加粗行", "#3C9D40", "讨论", false, false, false, "bob", "2", null, "2026-11-30", "09:50", "bob", "5", "80", false, 1, isTitleBold = true),
            isVisited = true,
        )
        var observedScheme: ColorScheme? = null

        setContent {
            HiTheme(
                themeMode = HiThemeMode.LIGHT,
                lightBackground = HiLightBackground.WARM_PAPER,
                seed = HiColorPresets.Brand.toSeed(),
                fontSizeStep = HiFontSizeStep.STEP_10,
            ) {
                observedScheme = MaterialTheme.colorScheme
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    Column(Modifier.width(411.dp).background(MaterialTheme.colorScheme.background)) {
                        ThreadListRow(unreadGreen, rowIndex = 1, selected = true, compactLayout = false, onClick = {})
                        ThreadListRow(visitedGreen, rowIndex = 2, selected = true, compactLayout = false, onClick = {})
                    }
                }
            }
        }
        waitForIdle()

        val cs = requireNotNull(observedScheme)
        val selectedBg = resolveThreadRowBackground(cs, selected = true).compositeOver(cs.background)
        val unreadStyle = textLayoutOf(onNodeWithText("选中未读绿字加粗行", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
        val visitedStyle = textLayoutOf(onNodeWithText("选中已读绿字加粗行", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style

        assertEquals(resolveHighlightedThreadTitleColor(cs, "#3C9D40", selectedBg, isVisited = false, darkTheme = false), unreadStyle.color)
        assertEquals(resolveHighlightedThreadTitleColor(cs, "#3C9D40", selectedBg, isVisited = true, darkTheme = false), visitedStyle.color)
        assertTrue(wcagContrastRatio(unreadStyle.color, selectedBg) >= 4.5f)
        assertTrue(wcagContrastRatio(visitedStyle.color, selectedBg) >= 4.5f)
        assertNotEquals(unreadStyle.color, visitedStyle.color)
        assertEquals(FontWeight.Bold, unreadStyle.fontWeight)
        assertEquals(FontWeight.SemiBold, visitedStyle.fontWeight)
        assertEquals("U23 30sp 适老化字号必须保留", 30.sp, unreadStyle.fontSize)
        assertEquals("U23 30sp 适老化字号必须保留", 30.sp, visitedStyle.fontSize)
    }

    @Test
    fun searchAndUserProfileThreads_oddZebraRow_meetsWcag4_5AgainstSurfaceContainerAndBold() {
        val warmScheme = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false, lightBackground = HiLightBackground.WARM_PAPER)
        val boundaryGreen = "#1C7B22"
        val parsedBoundary = requireNotNull(TextColorContrastAdjuster.parseCssColor(boundaryGreen))
        assertTrue(
            "前置验证：边界色 $boundaryGreen 在暖纸 background 上应原本 >= 4.5:1",
            wcagContrastRatio(parsedBoundary, warmScheme.background) >= 4.5f,
        )
        assertTrue(
            "前置验证：边界色 $boundaryGreen 在暖纸 surfaceContainer 上应原本 < 4.5:1",
            wcagContrastRatio(parsedBoundary, warmScheme.surfaceContainer) < 4.5f,
        )

        val searchItems = listOf(
            SearchItem("9101", null, "搜索偶行红字加粗结果", "摘要 A", "userA", "1", null, "09:00", "Discovery", titleColor = "#EE1B2E", isTitleBold = true),
            SearchItem("9102", null, "搜索奇行边界绿加粗结果", "摘要 B", "userB", "2", null, "昨天", "Geek Talks", titleColor = boundaryGreen, isTitleBold = true),
            SearchItem("9103", null, "搜索普通无高亮结果", null, "userC", "3", null, "11-20", "E-INK"),
        )

        // 1. SearchScreenContent
        withAnimatorDurationScale(0f) {
            var observedScheme: ColorScheme? = null
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, lightBackground = HiLightBackground.WARM_PAPER, seed = HiColorPresets.Brand.toSeed()) {
                    observedScheme = MaterialTheme.colorScheme
                    SearchScreenContent(
                        uiState = SearchUiState(
                            query = "高亮",
                            hasSubmitted = true,
                            results = PagedTabState(items = searchItems, page = 1, hasMore = false, hasLoadedOnce = true),
                        ),
                    )
                }
            }
            waitForIdle()

            val cs = requireNotNull(observedScheme)
            val oddStyle = textLayoutOf(onNodeWithText("搜索奇行边界绿加粗结果", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
            val evenStyle = textLayoutOf(onNodeWithText("搜索偶行红字加粗结果", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
            val normalStyle = textLayoutOf(onNodeWithText("搜索普通无高亮结果", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style

            val oddRatio = wcagContrastRatio(oddStyle.color, cs.surfaceContainer)
            assertTrue("SearchScreenContent 奇数斑马行相对 surfaceContainer 对比度=$oddRatio 必须 >= 4.5:1", oddRatio >= 4.5f)
            assertNotEquals("SearchScreenContent 奇数斑马行不得错按 background 保留原色 $boundaryGreen", parsedBoundary, oddStyle.color)
            assertEquals(FontWeight.Bold, oddStyle.fontWeight)
            assertTrue(wcagContrastRatio(evenStyle.color, cs.background) >= 4.5f)
            assertEquals(FontWeight.Bold, evenStyle.fontWeight)
            assertEquals(cs.onSurface, normalStyle.color)
            assertEquals(FontWeight.Medium, normalStyle.fontWeight)
        }

        // 2. UserProfileScreenContent (ProfileThreadsTab)
        val details = parseProfileDetails("基本资料\n\n用户组: 会员\n积分: 100")
        val profileItems = listOf(
            SearchItem("9201", null, "资料偶行红字加粗帖", null, "HiUser", "10000", null, "09:05", "Discovery", titleColor = "#EE1B2E", isTitleBold = true),
            SearchItem("9202", null, "资料奇行边界绿加粗帖", null, "HiUser", "10000", null, "昨天", "Geek Talks", titleColor = boundaryGreen, isTitleBold = true),
            SearchItem("9203", null, "资料普通无高亮帖", null, "HiUser", "10000", null, "11-18", "E-INK"),
        )
        withAnimatorDurationScale(0f) {
            var observedScheme: ColorScheme? = null
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, lightBackground = HiLightBackground.WARM_PAPER, seed = HiColorPresets.Brand.toSeed()) {
                    observedScheme = MaterialTheme.colorScheme
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        UserProfileScreenContent(
                            uiState = UserProfileUiState(
                                uid = "10000",
                                displayUsername = "HiUser",
                                avatarUrl = null,
                                isOnline = false,
                                headerStats = details.headerStats,
                                selectedTab = UserProfileTab.Threads,
                                profileLoadState = HiLoadState.Content(details),
                                threadsLoadState = HiLoadState.Content(profileItems),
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
                    }
                }
            }
            waitForIdle()

            val cs = requireNotNull(observedScheme)
            val oddStyle = textLayoutOf(onNodeWithText("资料奇行边界绿加粗帖", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
            val evenStyle = textLayoutOf(onNodeWithText("资料偶行红字加粗帖", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style
            val normalStyle = textLayoutOf(onNodeWithText("资料普通无高亮帖", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()).layoutInput.style

            val oddRatio = wcagContrastRatio(oddStyle.color, cs.surfaceContainer)
            assertTrue("ProfileThreadsTab 奇数斑马行相对 surfaceContainer 对比度=$oddRatio 必须 >= 4.5:1", oddRatio >= 4.5f)
            assertNotEquals("ProfileThreadsTab 奇数斑马行不得错按 background 保留原色 $boundaryGreen", parsedBoundary, oddStyle.color)
            assertEquals(FontWeight.Bold, oddStyle.fontWeight)
            assertTrue(wcagContrastRatio(evenStyle.color, cs.background) >= 4.5f)
            assertEquals(FontWeight.Bold, evenStyle.fontWeight)
            assertEquals(cs.onSurface, normalStyle.color)
            assertEquals(FontWeight.Medium, normalStyle.fontWeight)
        }
    }

    private fun textLayoutOf(node: SemanticsNode): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        val action = node.config[SemanticsActions.GetTextLayoutResult].action
        assertTrue("节点缺少 GetTextLayoutResult", action?.invoke(layouts) == true && layouts.isNotEmpty())
        return layouts.first()
    }

    private fun oklchChroma(color: Color): Float {
        fun srgbToLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        val r = srgbToLinear(color.red)
        val g = srgbToLinear(color.green)
        val b = srgbToLinear(color.blue)
        val l = cbrt((0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b).toDouble()).toFloat()
        val m = cbrt((0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b).toDouble()).toFloat()
        val s = cbrt((0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b).toDouble()).toFloat()
        val okA = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
        val okB = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
        return hypot(okA, okB)
    }
}
