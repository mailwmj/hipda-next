package net.jejer.hipda.feature.app

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.post.PrePostResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.LineSpacing
import net.jejer.hipda.data.settings.PaneSplit
import net.jejer.hipda.data.settings.SettingsRepository
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.compose.FakeComposeSettingsRepository
import net.jejer.hipda.feature.compose.FakeImageUploadRepository
import net.jejer.hipda.feature.compose.FakePostRepository
import net.jejer.hipda.feature.compose.FakeQuickReplyAuthRepository
import net.jejer.hipda.feature.compose.FullEditorRequest
import net.jejer.hipda.feature.compose.FullEditorScreen
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.compose.defaultSamplePrePostInfo
import net.jejer.hipda.feature.login.LoginScreenContent
import net.jejer.hipda.feature.login.LoginUiState
import net.jejer.hipda.feature.mine.BrowseHistoryScreenContent
import net.jejer.hipda.feature.mine.BrowseHistoryUiState
import net.jejer.hipda.feature.mine.FavoritesScreenContent
import net.jejer.hipda.feature.mine.FavoritesUiState
import net.jejer.hipda.feature.mine.MineSolidTopBar
import net.jejer.hipda.feature.mine.PagedTabState
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsSolidTopBar
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.parser.simplelist.FavoriteThreadItem
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.designsystem.topbar.HiSolidTopBar
import net.jejer.hipda.ui.shell.ForumMetadataRegistry
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.HiSidebarState
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U15a 验收专项测试与滚动态纯色顶栏 Roborazzi 截图基线：
 * 1. `749×559` 收起侧栏无 `SidebarAccountRow`，底部固定区放「设置」且所有入口完整落在可视区内，点击进入设置；
 * 2. 四处纯色顶栏（`HiSolidTopBar`、`MineSolidTopBar`、`SettingsSolidTopBar`、`FullEditorTopBar`）静止态底线 alpha=0、滚动后 0.5dp 底线可见；
 * 3. 登录页顶栏 48dp 高度与左右对齐（单栏 411dp 与 749dp 模态）；
 * 4. 完整编辑器版块/分类下拉无障碍描述合并「标签 + 已选值」；
 * 5. 四张纯色顶栏滚动态截图（设置、我的子页、浏览历史、完整编辑器），与既有静止态基线成对供独立审查员目视。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class U15aChromeVerificationTest {

    @Before
    fun grantNotificationPermission() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun collapsedRail749x559_noAccountRow_allEntriesAndBottomSettingsFullyVisible_andClickEntersSettings() =
        withAnimatorDurationScale(0f) {
            var selectedEntry by mutableStateOf<ShellSidebarEntry>(ShellSidebarEntry.Forum(2))
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                        sidebarState = HiSidebarState(
                            selectedEntry = selectedEntry,
                            followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
                        ),
                        onSelectSidebarEntry = { selectedEntry = it },
                    ) { _, _ ->
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                    }
                }
            }
            waitForIdle()

            onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
            val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
            val listBounds = onNodeWithTag(HiShellTestTags.SidebarList).fetchSemanticsNode().boundsInRoot
            val settingsNode = onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings))
                .assertIsDisplayed()
                .fetchSemanticsNode()
            val settingsBounds = settingsNode.boundsInRoot

            assertTrue(
                "749×559 下底部「设置」必须完整落在可视区内：settings=$settingsBounds, root=$rootBounds",
                settingsBounds.top >= rootBounds.top && settingsBounds.bottom <= rootBounds.bottom,
            )
            assertTrue(
                "「设置」必须位于底部固定区（list.bottom=${listBounds.bottom}, settings.top=${settingsBounds.top}）",
                settingsBounds.top >= listBounds.bottom - 1f,
            )
            assertEquals("底部设置槽位高度应为 48dp", 48f, with(density) { settingsBounds.height.toDp().value }, 0.5f)

            val expectedEntries = listOf(
                HiShellTestTags.SidebarToggleButton,
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew),
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.Search),
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.Sms),
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.Notify),
                HiShellTestTags.SidebarMineGroup,
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(2)),
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(6)),
                HiShellTestTags.sidebarEntry(ShellSidebarEntry.Forum(7)),
                HiShellTestTags.SidebarManageForumsButton,
            )
            expectedEntries.forEach { tag ->
                val b = onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(
                    "收起轨入口 $tag 必须完整可见且不被截半：bounds=$b, root=$rootBounds",
                    b.top >= rootBounds.top && b.bottom <= rootBounds.bottom,
                )
            }

            onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).performClick()
            waitForIdle()
            assertEquals(ShellSidebarEntry.Settings, selectedEntry)
        }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun allSolidTopBars_bottomDividerTransparentAtRest_andVisibleAfterScroll() = withAnimatorDurationScale(0f) {
        val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        var mode by mutableIntStateOf(0)
        var scrolled by mutableStateOf(false)
        val editorVm = FullEditorViewModel(
            FakePostRepository(),
            FakeImageUploadRepository(),
            FakeQuickReplyAuthRepository(),
            FakeComposeSettingsRepository(),
        ) { 10_000L }.apply {
            open(FullEditorRequest.NewThread(initialFid = 2))
        }

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                when (mode) {
                    0 -> Box(Modifier.fillMaxWidth().testTag("bar_host")) {
                        HiSolidTopBar(title = "通用纯色顶栏", isScrolled = scrolled, showBack = true, onBack = {})
                    }
                    1 -> Box(Modifier.fillMaxWidth().testTag("bar_host")) {
                        MineSolidTopBar(title = "我的子页", isScrolled = scrolled, showBack = true, onBack = {})
                    }
                    2 -> Box(Modifier.fillMaxWidth().testTag("bar_host")) {
                        SettingsSolidTopBar(title = "设置", scrolled = scrolled, showBack = true, onBack = {})
                    }
                    else -> FullEditorScreen(viewModel = editorVm, onOpenLogin = {})
                }
            }
        }
        waitForIdle()

        val expectedDividerColor = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surfaceContainer)

        listOf(0 to "HiSolidTopBar", 1 to "MineSolidTopBar", 2 to "SettingsSolidTopBar").forEach { (idx, name) ->
            mode = idx
            scrolled = false
            waitForIdle()
            val restBmp = onNodeWithTag("bar_host").captureToImage().asAndroidBitmap()
            assertRowMatchesColor("$name 静止态底缘不得绘制底线（alpha=0）", restBmp, restBmp.height - 1, cs.surface)

            scrolled = true
            waitForIdle()
            val scrolledBmp = onNodeWithTag("bar_host").captureToImage().asAndroidBitmap()
            assertRowMatchesColor("$name 滚动态底缘应显现 0.5dp 细线", scrolledBmp, scrolledBmp.height - 1, expectedDividerColor)
            assertRowMatchesColor("$name 滚动态主体背景应切换为 surfaceContainer", scrolledBmp, scrolledBmp.height - 6, cs.surfaceContainer)
        }

        // FullEditorTopBar：通过真实正文滚动驱动 isScrolled，校验静止无底线、滚后显现 0.5dp 细线
        mode = 3
        waitForIdle()
        runOnIdle {
            val longBody = (1..50).joinToString("\n") { "第 $it 行：完整编辑器长正文，用于触发顶栏滚动细线显现。" }
            editorVm.onTextBlockChanged(editorVm.uiState.value.body.firstTextBlockId, longBody, 0, 0)
        }
        waitForIdle()

        val barBottomPx = with(density) { 48.dp.roundToPx() }
        val editorRestBmp = onRoot().captureToImage().asAndroidBitmap()
        assertRowMatchesColor("FullEditorTopBar 静止态底缘不得绘制底线（alpha=0）", editorRestBmp, barBottomPx - 1, cs.surface)

        val editorVerticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and !hasSetTextAction()
        onNode(editorVerticalScroller).performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 120f) }
        waitForIdle()
        val editorScrolledBmp = onRoot().captureToImage().asAndroidBitmap()
        assertRowMatchesColor("FullEditorTopBar 滚动态底缘应显现 0.5dp 细线", editorScrolledBmp, barBottomPx - 1, expectedDividerColor)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun solidTopBar_scrolledDividerFadesInOverTimeUnderNormalMotionScale() = withAnimatorDurationScale(1f) {
        val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        var scrolled by mutableStateOf(false)
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxWidth().testTag("bar_host")) {
                    HiSolidTopBar(title = "淡入动效校验", isScrolled = scrolled)
                }
            }
        }
        waitForIdle()
        val expectedDividerColor = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surfaceContainer)

        mainClock.autoAdvance = false
        try {
            scrolled = true
            mainClock.advanceTimeByFrame()
            val frame0Bmp = onNodeWithTag("bar_host").captureToImage().asAndroidBitmap()
            assertRowMatchesColor("滚动切换首帧底线应从透明开始淡入而非硬切", frame0Bmp, frame0Bmp.height - 1, cs.surface)

            mainClock.advanceTimeBy(500L)
            val settledBmp = onNodeWithTag("bar_host").captureToImage().asAndroidBitmap()
            assertRowMatchesColor("动画结束后底线应完全显现", settledBmp, settledBmp.height - 1, expectedDividerColor)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun loginTopBar_phone411_is48dpAndAlignedWithOtherTopBars() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                LoginScreenContent(
                    uiState = LoginUiState(username = "hipda_user"),
                    onUsernameChange = {},
                    onPasswordChange = {},
                    onSecurityQuestionSelected = {},
                    onSecurityAnswerChange = {},
                    onSubmit = {},
                    onDismiss = {},
                    onConsumeFocusRequest = {},
                )
            }
        }
        waitForIdle()

        val backBounds = onNodeWithContentDescription("返回").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val titleBounds = onNodeWithText("登录 HiPDA").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals("单栏登录顶栏返回按钮高度应为 48dp", 48f, with(density) { backBounds.height.toDp().value }, 0.5f)
        assertEquals("单栏登录顶栏底边应为 48dp", 48f, with(density) { backBounds.bottom.toDp().value }, 0.5f)
        assertEquals("单栏登录返回按钮左侧内距应为 4dp", 4f, with(density) { backBounds.left.toDp().value }, 0.5f)
        assertEquals("单栏登录标题左缘应与其他顶栏对齐于 56dp", 56f, with(density) { titleBounds.left.toDp().value }, 1.0f)
        assertEquals("单栏登录标题应垂直居中于 48dp 顶栏", backBounds.center.y, titleBounds.center.y, 1.5f)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun loginTopBar_modal749_is48dpAndAlignedWithOtherTopBars() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                LoginScreenContent(
                    uiState = LoginUiState(username = "hipda_user"),
                    onUsernameChange = {},
                    onPasswordChange = {},
                    onSecurityQuestionSelected = {},
                    onSecurityAnswerChange = {},
                    onSubmit = {},
                    onDismiss = {},
                    onConsumeFocusRequest = {},
                )
            }
        }
        waitForIdle()

        val cardBounds = onNode(
            androidx.compose.ui.test.SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "登录 HiPDA"),
        ).fetchSemanticsNode().boundsInRoot
        val titleBounds = onNodeWithText("登录 HiPDA").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val closeBounds = onNodeWithContentDescription("关闭").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertEquals("模态登录顶栏关闭按钮高度应为 48dp", 48f, with(density) { closeBounds.height.toDp().value }, 0.5f)
        assertEquals("模态登录顶栏关闭按钮顶边应紧贴卡片顶边（无 vertical=8dp 外包）", cardBounds.top, closeBounds.top, 1.5f)
        assertEquals(
            "模态登录顶栏底边应位于卡片顶部下方 48dp",
            48f,
            with(density) { (closeBounds.bottom - cardBounds.top).toDp().value },
            0.5f,
        )
        assertEquals(
            "模态登录标题左缘应距卡片左缘 16dp",
            16f,
            with(density) { (titleBounds.left - cardBounds.left).toDp().value },
            1.0f,
        )
        assertEquals(
            "模态登录关闭按钮右缘应距卡片右缘 4dp",
            4f,
            with(density) { (cardBounds.right - closeBounds.right).toDp().value },
            1.0f,
        )
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun fullEditorDropdown_accessibilityTextIncludesBothLabelAndSelectedValue() = withAnimatorDurationScale(0f) {
        val postRepo = FakePostRepository().apply {
            prePostHandler = {
                PrePostResult.Success(defaultSamplePrePostInfo(typeOptions = linkedMapOf("0" to "分类", "56" to "Discovery")))
            }
        }
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }
        vm.open(FullEditorRequest.NewThread(initialFid = null))

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                FullEditorScreen(viewModel = vm, onOpenLogin = {})
            }
        }
        waitForIdle()

        // 未选时无障碍文本为标签本身
        onNodeWithContentDescription("版块").assertIsDisplayed().performClick()
        waitForIdle()
        onAllNodesWithText("Discovery").fetchSemanticsNodes().let {
            onAllNodesWithText("Discovery")[it.lastIndex].performClick()
        }
        waitForIdle()

        onNodeWithContentDescription("分类").assertIsDisplayed().performClick()
        waitForIdle()
        onAllNodesWithText("Discovery").fetchSemanticsNodes().let {
            onAllNodesWithText("Discovery")[it.lastIndex].performClick()
        }
        waitForIdle()

        // 已选后无障碍文本同时包含标签与已选值
        val forumDesc = onNodeWithContentDescription("版块 Discovery")
            .assertIsDisplayed()
            .assertTextContains("Discovery")
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        assertEquals(listOf("版块 Discovery"), forumDesc)

        val categoryDesc = onNodeWithContentDescription("分类 Discovery")
            .assertIsDisplayed()
            .assertTextContains("Discovery")
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        assertEquals(listOf("分类 Discovery"), categoryDesc)
    }

    // ---- 验收 1：各纯色顶栏滚动态（有 0.5dp 细线）截图（设置、我的子页、浏览历史、完整编辑器） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun u15a_topbar_settings_scrolled_w749_light() = withAnimatorDurationScale(0f) {
        val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val vm = remember { previewSettingsVm(AppSettings(themeMode = ThemeMode.LIGHT)) }
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { false },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    isDynamicColorSupported = true,
                )
            }
        }
        waitForIdle()
        val verticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        onNode(verticalScroller).performTouchInput { swipeUp(startY = bottom * 0.85f, endY = top + 80f) }
        waitForIdle()
        val barBottomPx = with(density) { 48.dp.roundToPx() }
        val expectedDivider = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surfaceContainer)
        assertRowMatchesColor("设置页滚动态截图前底线必须可见", onRoot().captureToImage().asAndroidBitmap(), barBottomPx - 1, expectedDivider)
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u15a_topbar_settings_scrolled_w749_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u15a_topbar_mine_scrolled_w411_light() = withAnimatorDurationScale(0f) {
        val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        val listState = LazyListState(firstVisibleItemIndex = 2, firstVisibleItemScrollOffset = 40)
        val items = (1..12).map { idx ->
            FavoriteThreadItem("34689%02d".format(idx), "第 $idx 条收藏主题：验证纯色顶栏滚动后底线显现", "2026-11-26 08:%02d".format(idx), "Discovery")
        }
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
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
                    favoritesListState = listState,
                )
            }
        }
        waitForIdle()
        val expectedDivider = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surfaceContainer)
        val scrollerTopPx = onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode().boundsInRoot.top.toInt()
        assertRowMatchesColor("我的子页滚动态截图前底线必须可见", onRoot().captureToImage().asAndroidBitmap(), scrollerTopPx - 1, expectedDivider)
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u15a_topbar_mine_scrolled_w411_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun u15a_topbar_history_scrolled_w933_dark() {
        val prevTz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
        try {
            withAnimatorDurationScale(0f) {
                val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = true)
                val listState = LazyListState(firstVisibleItemIndex = 2, firstVisibleItemScrollOffset = 40)
                val items = (1..12).map { idx ->
                    BrowseHistoryEntity(
                        "10%02d".format(idx),
                        "第 $idx 条浏览历史：深色模式下纯色顶栏滚动后显现 0.5dp 细线",
                        "2",
                        "Discovery",
                        "linus_cn",
                        1_764_115_200_000L - idx * 3_600_000L,
                    )
                }
                setContent {
                    HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                        BrowseHistoryScreenContent(
                            uiState = BrowseHistoryUiState(isLoading = false, items = items),
                            showBack = false,
                            onBack = null,
                            listState = listState,
                        )
                    }
                }
                waitForIdle()
                val barBottomPx = with(density) { 48.dp.roundToPx() }
                val expectedDivider = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surfaceContainer)
                assertRowMatchesColor("浏览历史滚动态截图前底线必须可见", onRoot().captureToImage().asAndroidBitmap(), barBottomPx - 1, expectedDivider)
                assertGlassSurfaceCountAtMost(0)
                onRoot().captureHiSnapshot("u15a_topbar_history_scrolled_w933_dark")
            }
        } finally {
            java.util.TimeZone.setDefault(prevTz)
        }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u15a_topbar_editor_scrolled_w411_light() = withAnimatorDurationScale(0f) {
        val cs = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = false)
        val postRepo = FakePostRepository().apply {
            prePostHandler = {
                PrePostResult.Success(defaultSamplePrePostInfo(typeOptions = linkedMapOf("0" to "分类", "56" to "Discovery")))
            }
        }
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }
        vm.open(FullEditorRequest.NewThread(initialFid = 2))

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                FullEditorScreen(viewModel = vm, onOpenLogin = {})
            }
        }
        waitForIdle()
        runOnIdle {
            vm.selectCategory("56")
            vm.onSubjectChanged("完整编辑器顶栏滚动态细线基线")
            val body = (1..45).joinToString("\n") { "第 $it 行正文内容：向下滚动后顶栏切换为 surfaceContainer 并淡入 0.5dp 细线。" }
            vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, body, 0, 0)
        }
        waitForIdle()
        val editorVerticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and !hasSetTextAction()
        onNode(editorVerticalScroller).performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 120f) }
        waitForIdle()
        val barBottomPx = with(density) { 48.dp.roundToPx() }
        val expectedDivider = cs.outlineVariant.copy(alpha = 0.5f).compositeOver(cs.surfaceContainer)
        assertRowMatchesColor("完整编辑器滚动态截图前底线必须可见", onRoot().captureToImage().asAndroidBitmap(), barBottomPx - 1, expectedDivider)
        assertGlassSurfaceCountAtMost(0)
        onRoot().captureHiSnapshot("u15a_topbar_editor_scrolled_w411_light")
    }

    private fun assertRowMatchesColor(message: String, bitmap: Bitmap, y: Int, expected: Color) {
        val expectedArgb = expected.toArgb()
        val expR = android.graphics.Color.red(expectedArgb)
        val expG = android.graphics.Color.green(expectedArgb)
        val expB = android.graphics.Color.blue(expectedArgb)
        val sampleXs = listOf(bitmap.width / 4, bitmap.width / 2, (bitmap.width * 3) / 4)
        sampleXs.forEach { x ->
            val px = bitmap.getPixel(x, y)
            val dr = abs(android.graphics.Color.red(px) - expR)
            val dg = abs(android.graphics.Color.green(px) - expG)
            val db = abs(android.graphics.Color.blue(px) - expB)
            assertTrue(
                "$message (x=$x, y=$y, actual=#${Integer.toHexString(px)}, expected=#${Integer.toHexString(expectedArgb)})",
                dr <= 3 && dg <= 3 && db <= 3,
            )
        }
    }

    private fun previewSettingsVm(settings: AppSettings): SettingsViewModel = SettingsViewModel(
        settingsRepository = object : SettingsRepository {
            override val settings: Flow<AppSettings> = MutableStateFlow(settings)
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
        },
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
}
