package net.jejer.hipda.feature.forum

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.MyThreadsResult
import net.jejer.hipda.data.search.SearchRepository
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.OfflineSearchRepository
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.offlinePageMeta
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ForumChromeSpec
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.messages.FakeAuthRepository
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.messages.FakeSmsRepository
import net.jejer.hipda.feature.messages.MessagesListScreen
import net.jejer.hipda.feature.messages.MessagesListViewModel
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
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.parser.simplelist.MyThreadItem
import net.jejer.hipda.parser.simplelist.MyThreadsPage
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.designsystem.state.HiLoadState
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U25 验收 2（帖子列表满宽斑马格、选中优先级、OLED 纯黑回退、6 处帖子类列表全覆盖与非帖子列表隔离）。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class ThreadListZebraTest {

    @Test
    fun resolveThreadRowZebraBackground_alternatesEvenOddAndDisablesOnPureBlack() {
        HiColorPresets.ALL.forEach { preset ->
            val sixModes = HiLightBackground.entries.map { lightBg ->
                Triple(
                    "light/${lightBg.name}",
                    hiColorSchemeFromSeed(preset.color, darkTheme = false, pureBlack = false, lightBackground = lightBg),
                    false,
                )
            } + listOf(
                Triple("dark", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = false), false),
                Triple("pureBlack", hiColorSchemeFromSeed(preset.color, darkTheme = true, pureBlack = true), true),
            )
            sixModes.forEach { (mode, scheme, isPureBlack) ->
                assertEquals("${preset.id}/$mode 偶行(0)应为 background", scheme.background, resolveThreadRowZebraBackground(scheme, 0, isPureBlack))
                assertEquals("${preset.id}/$mode 偶行(2)应为 background", scheme.background, resolveThreadRowZebraBackground(scheme, 2, isPureBlack))
                if (isPureBlack) {
                    assertEquals("${preset.id}/$mode 纯黑奇行(1)应关闭斑马返回 background", scheme.background, resolveThreadRowZebraBackground(scheme, 1, true))
                    assertEquals("${preset.id}/$mode 纯黑奇行(3)应关闭斑马返回 background", scheme.background, resolveThreadRowZebraBackground(scheme, 3, true))
                } else {
                    assertNotEquals("${preset.id}/$mode background 与 surfaceContainer 必须可区分", scheme.background, scheme.surfaceContainer)
                    assertEquals("${preset.id}/$mode 奇行(1)应为 surfaceContainer", scheme.surfaceContainer, resolveThreadRowZebraBackground(scheme, 1, false))
                    assertEquals("${preset.id}/$mode 奇行(3)应为 surfaceContainer", scheme.surfaceContainer, resolveThreadRowZebraBackground(scheme, 3, false))
                }
                // 保持 resolveThreadRowBackground 原签名与语义不变（供 SmsConversationRow 复用）
                assertEquals(scheme.surface, resolveThreadRowBackground(scheme, selected = false))
                assertEquals(
                    scheme.secondaryContainer.copy(alpha = THREAD_ROW_SELECTED_ALPHA),
                    resolveThreadRowBackground(scheme, selected = true),
                )
            }
        }
    }

    @Test
    fun forumPane_lightAndDark_renderFullWidthZebraWithoutDividers() {
        listOf(
            "light" to HiThemeMode.LIGHT,
            "dark" to HiThemeMode.DARK,
        ).forEach { (label, mode) ->
            withAnimatorDurationScale(0f) {
                val harness = MultiPaneTestHarness(richSampleContent = false)
                var bgArgb = 0
                var scArgb = 0
                setContent {
                    HiTheme(themeMode = mode, pureBlack = false, seed = HiColorPresets.Brand.toSeed()) {
                        val cs = MaterialTheme.colorScheme
                        bgArgb = cs.background.toArgb()
                        scArgb = cs.surfaceContainer.toArgb()
                        CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                            Box(Modifier.fillMaxSize().background(cs.background)) {
                                ForumPane(
                                    source = ForumListSource.Forum(2),
                                    chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                    selectedTid = null,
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
                assertTrue("$label background 与 surfaceContainer 像素差应明显可见", pixelDelta(bgArgb, scArgb) >= 8)

                val bmp = onRoot().captureToImage().asAndroidBitmap()
                val d = density.density
                val row0 = onNodeWithText("测试帖子标题 1001").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row1 = onNodeWithText("测试帖子标题 1002").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row2 = onNodeWithText("测试帖子标题 1003").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row3 = onNodeWithText("测试帖子标题 1004").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

                val leftX = (2 * d).roundToInt()
                val rightX = bmp.width - (2 * d).roundToInt()
                listOf(row0 to bgArgb, row1 to scArgb, row2 to bgArgb, row3 to scArgb).forEachIndexed { idx, (bounds, expected) ->
                    val cy = bounds.center.y.roundToInt()
                    assertColorClose("$label ForumPane 行 $idx 左缘(2dp)满宽底色", expected, bmp.getPixel(leftX, cy))
                    assertColorClose("$label ForumPane 行 $idx 右缘满宽底色", expected, bmp.getPixel(rightX, cy))
                }

                // 相邻行间无 outlineVariant 分隔线，条带无缝衔接
                assertNoDividerAcrossSeam("$label ForumPane 0-1", bmp, row0.bottom, row1.top, bgArgb, scArgb, d)
                assertNoDividerAcrossSeam("$label ForumPane 1-2", bmp, row1.bottom, row2.top, scArgb, bgArgb, d)
                assertNoDividerAcrossSeam("$label ForumPane 2-3", bmp, row2.bottom, row3.top, bgArgb, scArgb, d)
            }
        }
    }

    @Test
    fun forumPane_selectedOddAndEvenRow_prioritizesRoundedHighlightOverZebra_with16dpAlignmentAndZeroHeightJump() {
        listOf(
            "light" to HiThemeMode.LIGHT,
            "dark" to HiThemeMode.DARK,
        ).forEach { (label, mode) ->
            withAnimatorDurationScale(0f) {
                val harness = MultiPaneTestHarness(richSampleContent = false)
                var selectedTid by mutableStateOf<String?>(null)
                var bgArgb = 0
                var scArgb = 0
                var selectedCompositeArgb = 0
                setContent {
                    HiTheme(themeMode = mode, pureBlack = false, seed = HiColorPresets.Brand.toSeed()) {
                        val cs = MaterialTheme.colorScheme
                        bgArgb = cs.background.toArgb()
                        scArgb = cs.surfaceContainer.toArgb()
                        selectedCompositeArgb = resolveThreadRowSelectedBackground(cs, mode == HiThemeMode.DARK).toArgb()
                        CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                            Box(Modifier.fillMaxSize().background(cs.background)) {
                                ForumPane(
                                    source = ForumListSource.Forum(2),
                                    chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                    selectedTid = selectedTid,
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
                val d = density.density
                val unselectedRow0Top = onNodeWithText("测试帖子标题 1001", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
                val unselectedRow1Top = onNodeWithText("测试帖子标题 1002", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
                val unselectedRow2Top = onNodeWithText("测试帖子标题 1003", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
                val expectedRow0Step = unselectedRow1Top - unselectedRow0Top
                val expectedRow1Step = unselectedRow2Top - unselectedRow1Top

                // 1) 选中奇行（index = 1, tid = 1002）：U26 满宽方角选中底，四边紧贴、无内缩圆角
                selectedTid = "1002"
                waitForIdle()
                val bmpOdd = onRoot().captureToImage().asAndroidBitmap()
                val oddRowBounds = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
                val oddTitleBounds = onNodeWithText("测试帖子标题 1002", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val row2TitleAfterOdd = onNodeWithText("测试帖子标题 1003", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val leftEdgeX = (2 * d).roundToInt()
                val rightEdgeX = bmpOdd.width - (2 * d).roundToInt()
                val pillInnerX = (14 * d).roundToInt()

                assertColorClose("$label 选中奇行左外缘(2dp)必须满宽呈选中底色", selectedCompositeArgb, bmpOdd.getPixel(leftEdgeX, oddRowBounds.center.y.roundToInt()), tolerance = 3)
                assertColorClose("$label 选中奇行右外缘必须满宽呈选中底色", selectedCompositeArgb, bmpOdd.getPixel(rightEdgeX, oddRowBounds.center.y.roundToInt()), tolerance = 3)
                assertColorClose("$label 选中奇行顶角方角仍为选中底色", selectedCompositeArgb, bmpOdd.getPixel((9 * d).roundToInt(), oddRowBounds.top.roundToInt()), tolerance = 3)
                assertColorClose("$label 选中奇行内区必须为 resolveThreadRowSelectedBackground", selectedCompositeArgb, bmpOdd.getPixel(pillInnerX, oddRowBounds.center.y.roundToInt()), tolerance = 3)
                assertEquals("$label 选中奇行标题左缘必须保持 16dp", 16f, oddTitleBounds.left / d, 0.5f)
                assertEquals("$label 选中奇行总高与未选中差必须 <= 0.5dp", expectedRow1Step / d, (row2TitleAfterOdd.top - oddTitleBounds.top) / d, 0.5f)

                // 2) 选中偶行（index = 0, tid = 1001）
                selectedTid = "1001"
                waitForIdle()
                val bmpEven = onRoot().captureToImage().asAndroidBitmap()
                val evenRowBounds = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
                val evenTitleBounds = onNodeWithText("测试帖子标题 1001", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val row1TitleAfterEven = onNodeWithText("测试帖子标题 1002", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val row1BoundsAfterEven = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot

                assertColorClose("$label 选中偶行左外缘(2dp)应为选中底色", selectedCompositeArgb, bmpEven.getPixel(leftEdgeX, evenRowBounds.center.y.roundToInt()), tolerance = 3)
                assertColorClose("$label 选中偶行右外缘应为选中底色", selectedCompositeArgb, bmpEven.getPixel(rightEdgeX, evenRowBounds.center.y.roundToInt()), tolerance = 3)
                assertColorClose("$label 选中偶行内区应为 resolveThreadRowSelectedBackground", selectedCompositeArgb, bmpEven.getPixel(pillInnerX, evenRowBounds.center.y.roundToInt()), tolerance = 3)
                assertColorClose("$label 取消选中后奇行恢复 surfaceContainer", scArgb, bmpEven.getPixel(leftEdgeX, row1BoundsAfterEven.center.y.roundToInt()))
                assertEquals("$label 选中偶行标题左缘必须保持 16dp", 16f, evenTitleBounds.left / d, 0.5f)
                assertEquals("$label 选中偶行总高与未选中差必须 <= 0.5dp", expectedRow0Step / d, (row1TitleAfterEven.top - evenTitleBounds.top) / d, 0.5f)
            }
        }

        // 3) 直接对照 ThreadListRow(selected=false) 与 ThreadListRow(selected=true) 渲染高度精确一致（差 <= 0.5dp）
        withAnimatorDurationScale(0f) {
            val sample = ThreadListItem(
                ThreadSummary("501", "高度一致性对照标题", null, "讨论", false, false, false, "linus", "1", null, "2026-11-30", "09:05", "linus", "12", "300", false, 1),
                isVisited = false,
            )
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Column(Modifier.width(411.dp)) {
                            Box(Modifier.testTag("row_unselected")) {
                                ThreadListRow(sample, rowIndex = 1, selected = false, compactLayout = false, onClick = {}, referenceDate = LocalDate.of(2026, 11, 30))
                            }
                            Box(Modifier.testTag("row_selected")) {
                                ThreadListRow(sample, rowIndex = 1, selected = true, compactLayout = false, onClick = {}, referenceDate = LocalDate.of(2026, 11, 30))
                            }
                        }
                    }
                }
            }
            waitForIdle()
            val hUnselectedDp = onNodeWithTag("row_unselected").fetchSemanticsNode().boundsInRoot.height / density.density
            val hSelectedDp = onNodeWithTag("row_selected").fetchSemanticsNode().boundsInRoot.height / density.density
            assertEquals("选中切换前后 ThreadListRow 高度必须一致", hUnselectedDp, hSelectedDp, 0.5f)
        }
    }

    @Test
    fun oledPureBlack_disablesZebraAndRetainsDividers_whileLightWithPureBlackKeepsZebra() {
        // (a1) DARK + pureBlack = true：ForumPane 无斑马格（全 #000000），保留 0.5dp 缩进 16dp 分隔线，且紧邻选中行隐藏分隔线
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness(richSampleContent = false)
            var themePureBlack = false
            var expectedDividerArgb = 0
            var expectedSelectedArgb = 0
            setContent {
                HiTheme(themeMode = HiThemeMode.DARK, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                    val cs = MaterialTheme.colorScheme
                    themePureBlack = HiTheme.state.pureBlack
                    expectedDividerArgb = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(Color.Black).toArgb()
                    expectedSelectedArgb = resolveThreadRowBackground(cs, true).compositeOver(Color.Black).toArgb()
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
            assertTrue("深色 + pureBlack=true 时 HiTheme.state.pureBlack 必须为 true", themePureBlack)
            val bmp = onRoot().captureToImage().asAndroidBitmap()
            val d = density.density
            val blackArgb = Color.Black.toArgb()
            val row0 = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
            val row1 = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
            val row2 = onNodeWithText("测试帖子标题 1003").fetchSemanticsNode().boundsInRoot
            val row3 = onNodeWithText("测试帖子标题 1004").fetchSemanticsNode().boundsInRoot

            val leftX = (2 * d).roundToInt()
            val rightX = bmp.width - (2 * d).roundToInt()
            listOf(row0, row2, row3).forEachIndexed { idx, bounds ->
                assertColorClose("OLED ForumPane 未选中行($idx)左缘应为纯黑 #000000", blackArgb, bmp.getPixel(leftX, bounds.center.y.roundToInt()))
                assertColorClose("OLED ForumPane 未选中行($idx)右缘应为纯黑 #000000", blackArgb, bmp.getPixel(rightX, bounds.center.y.roundToInt()))
            }
            val expectedFlushSelectedArgb = resolveThreadRowSelectedBackground(
                hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = true, pureBlack = true),
                isDark = true,
            ).toArgb()
            assertColorClose("OLED 选中行左外缘应满宽呈选中底色", expectedFlushSelectedArgb, bmp.getPixel(leftX, row1.center.y.roundToInt()), tolerance = 3)
            assertColorClose("OLED 选中行内区应呈满宽选中底色", expectedFlushSelectedArgb, bmp.getPixel((14 * d).roundToInt(), row1.center.y.roundToInt()), tolerance = 3)

            // 紧邻选中行的上下分隔线隐藏（以 0.5dp 纯黑空白代替）
            assertGapMatchesColor("OLED 选中行上方(0-1)", bmp, row0.bottom.roundToInt(), (row1.top - 1).roundToInt(), blackArgb, d)
            assertGapMatchesColor("OLED 选中行下方(1-2)", bmp, row1.bottom.roundToInt(), (row2.top - 1).roundToInt(), blackArgb, d)
            // 普通行(2-3)保留 16dp 缩进 0.5dp outlineVariant@0.5f 分隔线
            assertIndentedDividerPresent("OLED ForumPane 普通行(2-3)", bmp, row2.bottom, row3.top, blackArgb, expectedDividerArgb, indentBeforeDp = 10f, indentAfterDp = 24f, d = d)
        }

        // (a2) DARK + pureBlack = true：MineThreadRow 列表（收藏与浏览历史）同样关闭斑马并保留 MineThreadDivider
        withAnimatorDurationScale(0f) {
            var expectedDividerArgb = 0
            setContent {
                HiTheme(themeMode = HiThemeMode.DARK, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                    expectedDividerArgb = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f).compositeOver(Color.Black).toArgb()
                    FavoritesScreenContent(
                        uiState = sampleFavoritesState(),
                        showBack = true,
                        onBack = {},
                    )
                }
            }
            waitForIdle()
            val bmp = onRoot().captureToImage().asAndroidBitmap()
            val d = density.density
            val blackArgb = Color.Black.toArgb()
            val row0 = onNodeWithText("收藏斑马测试帖 A").fetchSemanticsNode().boundsInRoot
            val row1 = onNodeWithText("收藏斑马测试帖 B").fetchSemanticsNode().boundsInRoot
            assertColorClose("OLED 收藏行 0 左缘应为纯黑", blackArgb, bmp.getPixel((2 * d).roundToInt(), row0.center.y.roundToInt()))
            assertColorClose("OLED 收藏行 1 左缘应为纯黑（无斑马）", blackArgb, bmp.getPixel((2 * d).roundToInt(), row1.center.y.roundToInt()))
            assertIndentedDividerPresent("OLED 收藏列表(0-1)", bmp, row0.bottom, row1.top, blackArgb, expectedDividerArgb, indentBeforeDp = 10f, indentAfterDp = 24f, d = d)
        }

        // (b) LIGHT + pureBlack = true：HiTheme.state.pureBlack == false，浅色仍正常显示斑马格、不画分隔线
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness(richSampleContent = false)
            var themePureBlack = true
            var bgArgb = 0
            var scArgb = 0
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                    val cs = MaterialTheme.colorScheme
                    themePureBlack = HiTheme.state.pureBlack
                    bgArgb = cs.background.toArgb()
                    scArgb = cs.surfaceContainer.toArgb()
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        Box(Modifier.fillMaxSize().background(cs.background)) {
                            ForumPane(
                                source = ForumListSource.Forum(2),
                                chromeSpec = ForumChromeSpec(showForumTabs = false, useGlassTopBar = false),
                                selectedTid = null,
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
            assertFalse("浅色 + pureBlack=true 时 HiTheme.state.pureBlack 必须为 false", themePureBlack)
            val bmp = onRoot().captureToImage().asAndroidBitmap()
            val d = density.density
            val row0 = onNodeWithText("测试帖子标题 1001").fetchSemanticsNode().boundsInRoot
            val row1 = onNodeWithText("测试帖子标题 1002").fetchSemanticsNode().boundsInRoot
            assertColorClose("浅色开启纯黑设置时行 0 仍为 background", bgArgb, bmp.getPixel((2 * d).roundToInt(), row0.center.y.roundToInt()))
            assertColorClose("浅色开启纯黑设置时行 1 仍为 surfaceContainer 斑马", scArgb, bmp.getPixel((2 * d).roundToInt(), row1.center.y.roundToInt()))
            assertNoDividerAcrossSeam("浅色开启纯黑设置时仍无分隔线", bmp, row0.bottom, row1.top, bgArgb, scArgb, d)
        }
    }

    @Test
    fun allFiveOtherThreadLists_lightAndDark_applyFullWidthZebraWithoutDividers() {
        listOf("light" to HiThemeMode.LIGHT, "dark" to HiThemeMode.DARK).forEach { (modeLabel, mode) ->
            // 1. 搜索结果列表（SearchScreenContent）
            assertMineListZebra("SearchResults/$modeLabel", mode, "搜索斑马结果 A", "搜索斑马结果 B", "搜索斑马结果 C") {
                SearchScreenContent(
                    uiState = SearchUiState(
                        query = "斑马",
                        hasSubmitted = true,
                        results = PagedTabState(
                            items = listOf(
                                SearchItem("6001", null, "搜索斑马结果 A", "摘要文本 A", "userA", "1", null, "09:00", "Discovery"),
                                SearchItem("6002", null, "搜索斑马结果 B", "摘要文本 B", "userB", "2", null, "昨天", "Geek Talks"),
                                SearchItem("6003", null, "搜索斑马结果 C", null, "userC", "3", null, "11-20", "E-INK"),
                            ),
                            page = 1,
                            hasMore = false,
                            hasLoadedOnce = true,
                        ),
                    ),
                )
            }

            // 2. 收藏与关注列表（FavoritesScreenContent）
            assertMineListZebra("Favorites/$modeLabel", mode, "收藏斑马测试帖 A", "收藏斑马测试帖 B", "收藏斑马测试帖 C") {
                FavoritesScreenContent(uiState = sampleFavoritesState(), showBack = true, onBack = {})
            }

            // 3. 我的帖子列表（MyPostsPane）
            val harness = MultiPaneTestHarness()
            val myPostsSearchRepo = object : SearchRepository by OfflineSearchRepository() {
                override suspend fun getMyThreads(page: Int, priority: AccessPriority) = MyThreadsResult.Success(
                    page,
                    MyThreadsPage(
                        maxPage = 1,
                        items = listOf(
                            MyThreadItem("7001", "我的主题斑马 A", "09:05", "Discovery"),
                            MyThreadItem("7002", "我的主题斑马 B", "昨天", "Geek Talks"),
                            MyThreadItem("7003", "我的主题斑马 C", "11-18", "E-INK"),
                        ),
                        meta = offlinePageMeta(),
                        hasTable = true,
                    ),
                )
            }
            val myPostsVm = MyPostsViewModel(myPostsSearchRepo, harness.authRepo, harness.gateway)
            assertMineListZebra("MyPosts/$modeLabel", mode, "我的主题斑马 A", "我的主题斑马 B", "我的主题斑马 C") {
                MyPostsPane(myPostsVm, ShellSidebarEntry.MyThreads, false, true, {}, {}, {}, {})
            }

            // 4. 浏览历史列表（BrowseHistoryScreenContent）
            val today = LocalDate.of(2026, 11, 30)
            fun ts(daysAgo: Long): Long = today.minusDays(daysAgo).atTime(9, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            assertMineListZebra("BrowseHistory/$modeLabel", mode, "浏览历史斑马 A", "浏览历史斑马 B", "浏览历史斑马 C") {
                BrowseHistoryScreenContent(
                    uiState = BrowseHistoryUiState(
                        isLoading = false,
                        items = listOf(
                            BrowseHistoryEntity("8001", "浏览历史斑马 A", "2", "Discovery", "authorA", ts(0)),
                            BrowseHistoryEntity("8002", "浏览历史斑马 B", "7", "Geek Talks", "authorB", ts(1)),
                            BrowseHistoryEntity("8003", "浏览历史斑马 C", "59", "E-INK", "authorC", ts(2)),
                        ),
                    ),
                    showBack = true,
                    onBack = {},
                    referenceDate = today,
                )
            }

            // 5. 用户资料「TA 的帖子」标签（UserProfileScreenContent）
            val details = parseProfileDetails("基本资料\n\n用户组: 会员\n积分: 100")
            assertMineListZebra("UserProfileThreads/$modeLabel", mode, "用户资料帖子斑马 A", "用户资料帖子斑马 B", "用户资料帖子斑马 C") {
                UserProfileScreenContent(
                    uiState = UserProfileUiState(
                        uid = "10000",
                        displayUsername = "HiUser",
                        avatarUrl = null,
                        isOnline = false,
                        headerStats = details.headerStats,
                        selectedTab = UserProfileTab.Threads,
                        profileLoadState = HiLoadState.Content(details),
                        threadsLoadState = HiLoadState.Content(
                            listOf(
                                SearchItem("9001", null, "用户资料帖子斑马 A", null, "HiUser", "10000", null, "09:05", "Discovery"),
                                SearchItem("9002", null, "用户资料帖子斑马 B", null, "HiUser", "10000", null, "昨天", "Geek Talks"),
                                SearchItem("9003", null, "用户资料帖子斑马 C", null, "HiUser", "10000", null, "11-18", "E-INK"),
                            ),
                        ),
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

    @Test
    fun nonThreadLists_searchInitialAndMessages_doNotApplyZebraAndKeepDividers() {
        // 1. 搜索初始态「最近搜索」关键词列表：无斑马格且保留分隔线
        withAnimatorDurationScale(0f) {
            var surfaceArgb = 0
            var scArgb = 0
            var expectedDividerArgb = 0
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    val cs = MaterialTheme.colorScheme
                    surfaceArgb = cs.surface.toArgb()
                    scArgb = cs.surfaceContainer.toArgb()
                    expectedDividerArgb = cs.outlineVariant.copy(alpha = 0.4f).compositeOver(cs.surface).toArgb()
                    SearchScreenContent(
                        uiState = SearchUiState(
                            hasSubmitted = false,
                            recentHistory = listOf("最近关键词一", "最近关键词二", "最近关键词三"),
                        ),
                    )
                }
            }
            waitForIdle()
            val bmp = onRoot().captureToImage().asAndroidBitmap()
            val d = density.density
            val row0 = onNodeWithText("最近关键词一").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val row1 = onNodeWithText("最近关键词二").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val leftX = (2 * d).roundToInt()
            assertColorClose("最近搜索行 0 底色应为 surface", surfaceArgb, bmp.getPixel(leftX, row0.center.y.roundToInt()))
            assertColorClose("最近搜索行 1 不得加斑马格（应保持 surface）", surfaceArgb, bmp.getPixel(leftX, row1.center.y.roundToInt()))
            assertTrue("确认 surface 与 surfaceContainer 像素不同", pixelDelta(surfaceArgb, scArgb) >= 8)
            assertIndentedDividerPresent("最近搜索分隔线(0-1)", bmp, row0.bottom, row1.top, surfaceArgb, expectedDividerArgb, indentBeforeDp = 20f, indentAfterDp = 100f, d = d)
        }

        // 2. 短消息会话列表：无斑马格且保留分隔线（resolveThreadRowBackground 选中态不受影响）
        withAnimatorDurationScale(0f) {
            val smsRepo = FakeSmsRepository(
                initialConversations = listOf(
                    SmsConversationItem("30001", "AlphaSms", null, "2026-11-30 09:05", "短消息摘要一", isNew = false),
                    SmsConversationItem("30002", "BetaSms", null, "2026-11-29 18:00", "短消息摘要二", isNew = false),
                    SmsConversationItem("30003", "GammaSms", null, "2026-11-28 12:00", "短消息摘要三", isNew = false),
                ),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val vm = MessagesListViewModel(
                smsRepo,
                FakeNotifyRepository(),
                FakeAuthRepository(signedIn = true),
                SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }, clock = System::currentTimeMillis, gatewayScope = scope),
            )
            var surfaceArgb = 0
            var expectedDividerArgb = 0
            var selectedCompositeArgb = 0
            try {
                setContent {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        val cs = MaterialTheme.colorScheme
                        surfaceArgb = cs.surface.toArgb()
                        expectedDividerArgb = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surface).toArgb()
                        selectedCompositeArgb = resolveThreadRowBackground(cs, true).compositeOver(cs.surface).toArgb()
                        CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                            MessagesListScreen(
                                entry = ShellSidebarEntry.Sms,
                                isSidebar = true,
                                showBack = false,
                                onBack = null,
                                selectedConversationUid = "30003",
                                onSelectMessageEntry = {},
                                onOpenConversation = {},
                                onOpenThread = {},
                                onOpenUserProfile = { _, _, _ -> },
                                onOpenLogin = {},
                                contentPadding = PaddingValues(0.dp),
                                listState = rememberLazyListState(),
                                viewModel = vm,
                                referenceDate = LocalDate.of(2026, 11, 30),
                            )
                        }
                    }
                }
                waitForIdle()
                val bmp = onRoot().captureToImage().asAndroidBitmap()
                val d = density.density
                val row0 = onNodeWithText("AlphaSms").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row1 = onNodeWithText("BetaSms").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val row2 = onNodeWithText("GammaSms").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val leftX = (2 * d).roundToInt()

                assertColorClose("短消息行 0 底色应为 surface", surfaceArgb, bmp.getPixel(leftX, row0.center.y.roundToInt()))
                assertColorClose("短消息行 1 不得加斑马格（应保持 surface）", surfaceArgb, bmp.getPixel(leftX, row1.center.y.roundToInt()))
                assertIndentedDividerPresent("短消息普通分隔线(0-1)", bmp, row0.bottom, row1.top, surfaceArgb, expectedDividerArgb, indentBeforeDp = 40f, indentAfterDp = 100f, d = d)
                assertColorClose("短消息选中行仍正常使用 resolveThreadRowBackground", selectedCompositeArgb, bmp.getPixel((14 * d).roundToInt(), (row2.top + 8 * d).roundToInt()), tolerance = 3)
            } finally {
                scope.cancel()
            }
        }
    }

    private fun assertMineListZebra(
        label: String,
        mode: HiThemeMode,
        title0: String,
        title1: String,
        title2: String,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) = withAnimatorDurationScale(0f) {
        var bgArgb = 0
        var scArgb = 0
        setContent {
            HiTheme(themeMode = mode, pureBlack = false, seed = HiColorPresets.Brand.toSeed()) {
                val cs = MaterialTheme.colorScheme
                bgArgb = cs.background.toArgb()
                scArgb = cs.surfaceContainer.toArgb()
                CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                    content()
                }
            }
        }
        waitForIdle()
        val bmp = onRoot().captureToImage().asAndroidBitmap()
        val d = density.density
        val row0 = onNodeWithText(title0).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row1 = onNodeWithText(title1).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val row2 = onNodeWithText(title2).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val leftX = (2 * d).roundToInt()
        val rightX = bmp.width - (2 * d).roundToInt()

        assertColorClose("$label 行 0 左缘应为 background", bgArgb, bmp.getPixel(leftX, row0.center.y.roundToInt()))
        assertColorClose("$label 行 0 右缘应为 background", bgArgb, bmp.getPixel(rightX, row0.center.y.roundToInt()))
        assertColorClose("$label 行 1 左缘应为 surfaceContainer", scArgb, bmp.getPixel(leftX, row1.center.y.roundToInt()))
        assertColorClose("$label 行 1 右缘应为 surfaceContainer", scArgb, bmp.getPixel(rightX, row1.center.y.roundToInt()))
        assertColorClose("$label 行 2 左缘应为 background", bgArgb, bmp.getPixel(leftX, row2.center.y.roundToInt()))
        assertNoDividerAcrossSeam("$label 0-1", bmp, row0.bottom, row1.top, bgArgb, scArgb, d)
        assertNoDividerAcrossSeam("$label 1-2", bmp, row1.bottom, row2.top, scArgb, bgArgb, d)
    }

    private fun sampleFavoritesState() = FavoritesUiState(
        selectedKind = FavoriteKind.FAVORITE,
        isSignedIn = true,
        tabs = mapOf(
            FavoriteKind.FAVORITE to PagedTabState(
                items = listOf(
                    FavoriteThreadItem("5001", "收藏斑马测试帖 A", "08:30", "Discovery"),
                    FavoriteThreadItem("5002", "收藏斑马测试帖 B", "昨天", "Geek Talks"),
                    FavoriteThreadItem("5003", "收藏斑马测试帖 C", "11-20", "E-INK"),
                ),
                page = 1,
                hasMore = false,
                hasLoadedOnce = true,
            ),
        ),
    )

    private fun assertGapMatchesColor(
        label: String,
        bmp: Bitmap,
        yStart: Int,
        yEnd: Int,
        expectedArgb: Int,
        d: Float,
    ) {
        val clampedStart = yStart.coerceIn(0, bmp.height - 1)
        val clampedEnd = yEnd.coerceIn(clampedStart, bmp.height - 1)
        listOf(10f, 24f, 200f).forEach { xDp ->
            val x = (xDp * d).roundToInt().coerceIn(0, bmp.width - 1)
            for (y in clampedStart..clampedEnd) {
                assertColorClose("$label x=${xDp}dp y=$y", expectedArgb, bmp.getPixel(x, y))
            }
        }
    }

    private fun assertNoDividerAcrossSeam(
        label: String,
        bmp: Bitmap,
        upperRowBottom: Float,
        lowerRowTop: Float,
        upperBgArgb: Int,
        lowerBgArgb: Int,
        d: Float,
    ) {
        val yStart = (upperRowBottom - 3 * d).roundToInt().coerceIn(0, bmp.height - 1)
        val yEnd = (lowerRowTop + 3 * d).roundToInt().coerceIn(yStart, bmp.height - 1)
        listOf(10f, 24f, 200f).forEach { xDp ->
            val x = (xDp * d).roundToInt().coerceIn(0, bmp.width - 1)
            for (y in yStart..yEnd) {
                val px = bmp.getPixel(x, y)
                val dUpper = pixelDelta(px, upperBgArgb)
                val dLower = pixelDelta(px, lowerBgArgb)
                assertTrue(
                    "$label x=${xDp}dp y=$y 出现非斑马分隔线像素(px=${hex(px)}, upper=${hex(upperBgArgb)}, lower=${hex(lowerBgArgb)}, dU=$dUpper, dL=$dLower)",
                    minOf(dUpper, dLower) <= 3,
                )
            }
        }
    }

    private fun assertIndentedDividerPresent(
        label: String,
        bmp: Bitmap,
        upperRowBottom: Float,
        lowerRowTop: Float,
        bgArgb: Int,
        expectedDividerArgb: Int,
        indentBeforeDp: Float,
        indentAfterDp: Float,
        d: Float,
    ) {
        val yStart = (upperRowBottom - 2 * d).roundToInt().coerceIn(0, bmp.height - 1)
        val yEnd = (lowerRowTop + 2 * d).roundToInt().coerceIn(yStart, bmp.height - 1)
        val xBefore = (indentBeforeDp * d).roundToInt().coerceIn(0, bmp.width - 1)
        val xAfter = (indentAfterDp * d).roundToInt().coerceIn(0, bmp.width - 1)
        val xMid = (200f * d).roundToInt().coerceIn(0, bmp.width - 1)

        var maxDeltaBefore = 0
        var minDistAfter = Int.MAX_VALUE
        var minDistMid = Int.MAX_VALUE
        var maxDeltaAfter = 0
        for (y in yStart..yEnd) {
            maxDeltaBefore = maxOf(maxDeltaBefore, pixelDelta(bmp.getPixel(xBefore, y), bgArgb))
            val pxAfter = bmp.getPixel(xAfter, y)
            val pxMid = bmp.getPixel(xMid, y)
            maxDeltaAfter = maxOf(maxDeltaAfter, pixelDelta(pxAfter, bgArgb))
            minDistAfter = minOf(minDistAfter, pixelDelta(pxAfter, expectedDividerArgb))
            minDistMid = minOf(minDistMid, pixelDelta(pxMid, expectedDividerArgb))
        }
        assertTrue("$label 缩进前(${indentBeforeDp}dp)不得绘分隔线(delta=$maxDeltaBefore)", maxDeltaBefore <= 2)
        assertTrue("$label 缩进后(${indentAfterDp}dp)必须绘可见分隔线(delta=$maxDeltaAfter, distToExpected=$minDistAfter)", maxDeltaAfter >= 8 && minDistAfter <= 5)
        assertTrue("$label 中段(200dp)必须绘可见分隔线(distToExpected=$minDistMid)", minDistMid <= 5)
    }

    private fun assertColorClose(label: String, expectedArgb: Int, actualArgb: Int, tolerance: Int = 2) {
        val delta = pixelDelta(expectedArgb, actualArgb)
        assertTrue("$label 颜色不符：expected=${hex(expectedArgb)}, actual=${hex(actualArgb)}, delta=$delta", delta <= tolerance)
    }

    private fun pixelDelta(a: Int, b: Int): Int = maxOf(
        abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)),
        abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)),
        abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)),
    )

    private fun hex(argb: Int): String = String.format("#%08X", argb)
}
