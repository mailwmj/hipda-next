package net.jejer.hipda.feature.settings

import android.Manifest
import android.app.Application
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import dagger.Binds
import dagger.Module
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import net.jejer.hipda.data.settings.*
import net.jejer.hipda.di.SettingsProfileUiModule
import net.jejer.hipda.feature.common.*
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.update.GITHUB_RELEASES_LATEST_URL
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.assertColorSchemeEquals
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.designsystem.feedback.HiSnackbarHost
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class SettingsViewModelAndScreenTest {

    @Before
    fun grantNotificationPermission() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun appearanceSettings_persistAndThemeSwitchPreservesCompositionScrollAndFocus() = withAnimatorDurationScale(0f) {
        val repo = InMemorySettingsRepository()
        val vm = SettingsViewModel(repo, RecordingNotificationScheduler(), FakeCacheManager(), SettingsErrorLogStore { "" })
        var disposeCount = 0
        var rememberedToken: Any? = null
        val focusRequester = FocusRequester()

        setContent {
            val uiState by vm.uiState.collectAsStateWithLifecycle()
            val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
            HiTheme(
                cfg.themeMode,
                cfg.pureBlack,
                cfg.seed,
                cfg.fontSizeStep,
                cfg.lineHeightPreset,
                lightBackground = cfg.lightBackground,
            ) {
                val token = remember { Any() }
                rememberedToken = token
                DisposableEffect(Unit) { onDispose { disposeCount++ } }
                SettingsDetailPane(
                    group = SettingsGroup.Appearance,
                    viewModel = vm,
                    onOpenSystemNotificationSettings = { true },
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    blacklistContent = { _, _ -> },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.focusRequester(focusRequester),
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        val initialToken = requireNotNull(rememberedToken)

        onNodeWithText("深色").performClick()
        waitForIdle()
        assertEquals(ThemeMode.DARK, repo.state.value.themeMode)
        assertSame("主题切换不得重建设置页组合树", initialToken, rememberedToken)
        assertEquals("主题切换不得触发 onDispose", 0, disposeCount)

        onNodeWithText("纯黑深色背景").performClick()
        waitForIdle()
        assertTrue(repo.state.value.pureBlack)

        onNodeWithContentDescription(HiColorPresets.Red.label).performScrollTo().performClick()
        waitForIdle()
        assertEquals(HiColorPresets.Red.id, repo.state.value.themeSeed)

        onNodeWithText("跟随壁纸").performScrollTo().assertIsDisplayed().performClick()
        waitForIdle()
        assertEquals(AppSettings.THEME_SEED_WALLPAPER, repo.state.value.themeSeed)

        onNodeWithText("跟随壁纸").performScrollTo().performClick()
        waitForIdle()
        assertEquals(HiColorPresets.Brand.id, repo.state.value.themeSeed)

        onNodeWithContentDescription("增大字号").performScrollTo().performClick()
        waitForIdle()
        onNodeWithContentDescription("增大字号").performClick()
        waitForIdle()
        assertEquals(4, repo.state.value.fontStep)

        onNodeWithText("宽松").performScrollTo().performClick()
        waitForIdle()
        assertEquals(LineSpacing.LOOSE, repo.state.value.lineSpacing)

        onNodeWithText("整屏右滑返回").performScrollTo().assertIsDisplayed().performClick()
        waitForIdle()
        assertFalse(repo.state.value.swipeBackEnabled)
        onNodeWithText("整屏右滑返回").performClick()
        waitForIdle()
        assertTrue(repo.state.value.swipeBackEnabled)

        onNodeWithText("浅色").performScrollTo().performClick()
        waitForIdle()
        assertEquals(ThemeMode.LIGHT, repo.state.value.themeMode)
        assertSame(initialToken, rememberedToken)
        assertEquals(0, disposeCount)
    }

    @Test
    fun lightBackgroundSegmentedControl_persistsUpdatesColorSchemeWithoutRecreatingPreservingScrollAndFocus() =
        withAnimatorDurationScale(0f) {
            val repo = FakeSettingsRepository(
                AppSettings(
                    themeMode = ThemeMode.LIGHT,
                    themeSeed = HiColorPresets.Brand.id,
                ),
            )
            val vm = SettingsViewModel(repo, RecordingNotificationScheduler(), FakeCacheManager(), SettingsErrorLogStore { "" })
            var disposeCount = 0
            var rememberedToken: Any? = null
            var observedScheme: ColorScheme? = null
            val focusRequester = FocusRequester()
            var anchorFocused = false

            setContent {
                val uiState by vm.uiState.collectAsStateWithLifecycle()
                val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
                HiTheme(
                    cfg.themeMode,
                    cfg.pureBlack,
                    cfg.seed,
                    cfg.fontSizeStep,
                    cfg.lineHeightPreset,
                    lightBackground = cfg.lightBackground,
                ) {
                    val token = remember { Any() }
                    rememberedToken = token
                    val cs = MaterialTheme.colorScheme
                    SideEffect { observedScheme = cs }
                    DisposableEffect(Unit) { onDispose { disposeCount++ } }
                    Column(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .size(1.dp)
                                .focusRequester(focusRequester)
                                .onFocusChanged { anchorFocused = it.isFocused }
                                .focusable(),
                        )
                        SettingsDetailPane(
                            group = SettingsGroup.Appearance,
                            viewModel = vm,
                            onOpenSystemNotificationSettings = { true },
                            showBack = true,
                            onBack = {},
                            onOpenThread = {},
                            blacklistContent = { _, _ -> },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.weight(1f),
                            externalLinkOpener = { false },
                        )
                    }
                }
            }
            waitForIdle()
            val initialToken = requireNotNull(rememberedToken)

            // 向下微滚一点并建立焦点，验证四档切换不重置滚动位置与焦点、不重建页面
            onNodeWithText("护眼背景").assertIsDisplayed()
            val topBefore = onNodeWithText("护眼背景").fetchSemanticsNode().boundsInRoot.top
            runOnIdle { focusRequester.requestFocus() }
            waitForIdle()
            assertTrue("切换前焦点锚点应处于聚焦态", anchorFocused)

            val steps = listOf(
                Triple("纯白", LightBackground.PURE_WHITE, HiLightBackground.PURE_WHITE),
                Triple("暖纸", LightBackground.WARM_PAPER, HiLightBackground.WARM_PAPER),
                Triple("淡绿", LightBackground.PALE_GREEN, HiLightBackground.PALE_GREEN),
                Triple("标准", LightBackground.STANDARD, HiLightBackground.STANDARD),
            )
            steps.forEach { (label, expectedSetting, expectedThemeBg) ->
                if (label == "标准") {
                    // 护眼背景位于行距之前，取首项精准命中护眼背景分段条中的「标准」
                    onAllNodesWithText("标准").onFirst().performClick()
                } else {
                    onNodeWithText(label).performClick()
                }
                waitForIdle()
                assertEquals("点击「$label」必须写入仓库", expectedSetting, repo.state.value.lightBackground)
                val expectedScheme = hiColorSchemeFromSeed(
                    seedColor = HiColorPresets.Brand.color,
                    darkTheme = false,
                    lightBackground = expectedThemeBg,
                )
                assertColorSchemeEquals(
                    "点击「$label」后 MaterialTheme.colorScheme 应实时生效",
                    expectedScheme,
                    requireNotNull(observedScheme),
                )
                assertSame("点击「$label」不得重建组合树", initialToken, rememberedToken)
                assertEquals("点击「$label」不得触发 onDispose", 0, disposeCount)
                assertEquals(
                    "点击「$label」不得改变设置列表滚动位置",
                    topBefore,
                    onNodeWithText("护眼背景").fetchSemanticsNode().boundsInRoot.top,
                    1f,
                )
                assertTrue("点击「$label」不得丢失焦点", anchorFocused)
            }
        }

    @Test
    fun forumNotificationNetworkAndAboutGroups_interactValidateAndSanitizeViewCopyShare() = withAnimatorDurationScale(0f) {
        val repo = InMemorySettingsRepository()
        val scheduler = RecordingNotificationScheduler()
        val imageClearGate = CompletableDeferred<Long>()
        val cacheManager = FakeCacheManager(initialImageBytes = 4L * 1024L * 1024L, pendingImageClear = imageClearGate, webClearBytes = 2L * 1024L * 1024L)
        // 传入未经预脱敏的合成假敏感日志，确保查看/复制/分享三条路径均走 SettingsViewModel 统一脱敏入口
        val rawUnsanitizedLogs = """
            CrashTraceLine
            Cookie: cdb_auth=SYNTH_SHARE_CK; __cf_bm=SYNTH_SHARE_CFBM
            password="SYNTH_SHARE_QPW" m_formhash=SYNTH_SHARE_MFH
            url: space.php?uid=765432&srchuid=876543&authorid=654321
            avatar: uc_server/data/avatar/000/76/54/32_avatar_middle.jpg
            json: {"uid":"765432","formhash":"SYNTH_SHARE_JFH","password":"a\"SYNTH_SHARE_JPW"}
            encoded: space.php%3Fuid%3D246813%26cdb_auth%3DSYNTH_SHARE_ECA
            SavedAccount(uid=765432, username=synth_user_share, passwordMd5=***, securityAnswer=***)
            UID: 852963
        """.trimIndent()
        val secrets = listOf(
            "SYNTH_SHARE_CK", "SYNTH_SHARE_CFBM", "SYNTH_SHARE_QPW", "SYNTH_SHARE_MFH",
            "765432", "876543", "654321", "000/76/54/32", "SYNTH_SHARE_JFH", "SYNTH_SHARE_JPW",
            "246813", "SYNTH_SHARE_ECA", "synth_user_share", "852963",
        )
        val vm = SettingsViewModel(repo, scheduler, cacheManager, SettingsErrorLogStore { rawUnsanitizedLogs })

        var currentGroup by mutableStateOf(SettingsGroup.ForumAndPost)
        var openedNotificationSettings = 0
        val openedUrls = mutableListOf<String>()
        var openerResolvesToBrowser = true

        setContent {
            val snackbarHostState = remember { SnackbarHostState() }
            val controller = remember(snackbarHostState) { SingleHostPaneSnackbarController(snackbarHostState) }
            HiTheme {
                CompositionLocalProvider(LocalPaneSnackbarController provides controller) {
                    Box(Modifier.fillMaxSize()) {
                        SettingsDetailPane(
                            group = currentGroup,
                            viewModel = vm,
                            onOpenSystemNotificationSettings = { openedNotificationSettings++; true },
                            showBack = false,
                            onBack = null,
                            onOpenThread = {},
                            blacklistContent = { _, _ -> },
                            contentPadding = PaddingValues(0.dp),
                            externalLinkOpener = { openedUrls += it; openerResolvesToBrowser },
                        )
                        HiSnackbarHost(snackbarHostState, bottomClearance = 16.dp)
                    }
                }
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)

        // 1. 论坛与发帖
        onNodeWithText("显示置顶帖").performClick()
        waitForIdle()
        assertFalse(repo.state.value.showStickyThreads)

        onNodeWithText("小尾巴").performClick()
        waitForIdle()
        assertTrue(repo.state.value.tailEnabled)

        onNodeWithText("尾巴链接").assertIsDisplayed().performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextInput("javascript:alert(1)")
        onNodeWithText("确定").performClick()
        waitForIdle()
        onNodeWithText("请输入以 http:// 或 https:// 开头的有效网址").assertIsDisplayed()
        assertEquals("", repo.state.value.tailUrl)

        onNode(hasSetTextAction()).performTextReplacement("https://example.com/tail")
        onNodeWithText("确定").performClick()
        waitForIdle()
        assertEquals("https://example.com/tail", repo.state.value.tailUrl)

        onNodeWithText("管理版块").performClick()
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onNodeWithContentDescription("上移 Buy & Sell").performClick()
        waitForIdle()
        assertEquals(listOf(6, 2, 7), repo.state.value.followedForums)
        onNodeWithContentDescription("移除 Geek Talks").performClick()
        waitForIdle()
        assertEquals(listOf(6, 2), repo.state.value.followedForums)
        onNodeWithContentDescription("添加 E-INK").performScrollTo().performClick()
        waitForIdle()
        assertEquals(listOf(6, 2, 59), repo.state.value.followedForums)
        onNodeWithContentDescription("返回").performClick()
        waitForIdle()

        // 2. 通知与免打扰
        currentGroup = SettingsGroup.Notification
        waitForIdle()
        onNodeWithText("接收提醒通知").performClick()
        waitForIdle()
        assertFalse(repo.state.value.notificationsEnabled)
        assertEquals(listOf(false), scheduler.syncedValues)

        onNodeWithText("通知声音与样式").performClick()
        waitForIdle()
        assertEquals(1, openedNotificationSettings)

        onNodeWithText("免打扰时段").performClick()
        waitForIdle()
        assertTrue(repo.state.value.silentModeEnabled)
        onNodeWithText("开始时间").assertIsDisplayed()
        onNodeWithText("结束时间").assertIsDisplayed()

        // 3. 网络与缓存（含 S1 校验拦截 ?query/#fragment/userinfo）
        currentGroup = SettingsGroup.NetworkAndCache
        waitForIdle()
        onNodeWithText("论坛服务器").performClick()
        waitForIdle()
        onNode(hasSetTextAction()).performTextReplacement("https://user:pass@bbs.example.com?q=1#h")
        onNodeWithText("确定").performClick()
        waitForIdle()
        onNodeWithText("请输入以 http:// 或 https:// 开头的有效网址").assertIsDisplayed()
        assertEquals(AppSettings.DEFAULT_FORUM_SERVER, repo.state.value.forumServer)

        onNode(hasSetTextAction()).performTextReplacement("https://bbs.example.com/")
        onNodeWithText("确定").performClick()
        waitForIdle()
        assertEquals("https://bbs.example.com", repo.state.value.forumServer)

        onNodeWithText("图片缓存上限").performClick()
        waitForIdle()
        onNodeWithText("1 GB").performClick()
        waitForIdle()
        assertEquals(1024, repo.state.value.imageCacheLimitMb)

        onNodeWithText("已占用 4 MB").assertIsDisplayed()
        mainClock.autoAdvance = false
        onNodeWithText("清除图片缓存").performClick()
        mainClock.advanceTimeByFrame()
        waitForIdle()
        onNodeWithText("正在清除…").assertIsDisplayed()
        imageClearGate.complete(4L * 1024L * 1024L)
        mainClock.advanceTimeBy(200L)
        waitForIdle()
        onNodeWithText("已清除 4 MB").assertIsDisplayed()

        mainClock.advanceTimeBy(4_500L)
        waitForIdle()
        onNodeWithText("清除网页缓存").performClick()
        mainClock.advanceTimeBy(200L)
        waitForIdle()
        onNodeWithText("已清除 2 MB").assertIsDisplayed()
        mainClock.advanceTimeBy(4_500L)
        mainClock.autoAdvance = true
        waitForIdle()

        // 4. 关于：版本、发布页外链（成功直开 / 无浏览器兜底）、错误日志查看 / 复制 / 分享三条路径全脱敏断言
        currentGroup = SettingsGroup.About
        waitForIdle()
        onNodeWithText("发布页").performClick()
        waitForIdle()
        assertEquals(listOf(GITHUB_RELEASES_LATEST_URL), openedUrls)
        openerResolvesToBrowser = false
        onNodeWithText("发布页").performClick()
        waitForIdle()
        onNodeWithText("未找到可用的浏览器").assertIsDisplayed()
        openerResolvesToBrowser = true
        mainClock.advanceTimeBy(4_500L)
        waitForIdle()

        // 4a. 查看
        onNodeWithText("查看").performClick()
        waitForIdle()
        onNodeWithText("CrashTraceLine", substring = true).assertIsDisplayed()
        secrets.forEach { secret -> onNodeWithText(secret, substring = true).assertDoesNotExist() }
        onNodeWithText("关闭").performClick()
        waitForIdle()

        // 4b. 复制
        val app = ApplicationProvider.getApplicationContext<Application>()
        onNodeWithText("复制").performClick()
        waitForIdle()
        val clip = app.getSystemService(ClipboardManager::class.java)?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
        assertTrue("复制日志应保留诊断堆栈", clip.contains("CrashTraceLine"))
        secrets.forEach { secret -> assertFalse("复制日志不得包含 [$secret]:\n$clip", clip.contains(secret)) }

        // 4c. 分享（捕获 Intent.ACTION_CHOOSER -> EXTRA_INTENT 的 ACTION_SEND EXTRA_TEXT）
        shadowOf(app).clearNextStartedActivities()
        onNodeWithText("分享").performClick()
        waitForIdle()
        val chooserIntent = shadowOf(app).nextStartedActivity
        assertNotNull("点击分享应发出 Chooser Intent", chooserIntent)
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        @Suppress("DEPRECATION")
        val sendIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull("Chooser 内应包裹 ACTION_SEND Intent", sendIntent)
        assertEquals(Intent.ACTION_SEND, sendIntent!!.action)
        val sharedText = sendIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue("分享日志应保留诊断堆栈", sharedText.contains("CrashTraceLine"))
        secrets.forEach { secret -> assertFalse("分享日志不得包含 [$secret]:\n$sharedText", sharedText.contains(secret)) }
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.FOLD8_LANDSCAPE_749_559)
    fun settingsDetail_rotationPreservesScrollPositionAndUnsavedTextDialogDraft() = withAnimatorDurationScale(0f) {
        val repo = InMemorySettingsRepository()
        val vm = SettingsViewModel(repo, RecordingNotificationScheduler(), FakeCacheManager(), SettingsErrorLogStore { "" })
        var group by mutableStateOf(SettingsGroup.Appearance)
        var mounted by mutableStateOf(true)
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })

        setContent {
            HiTheme {
                CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                    if (mounted) {
                        SettingsDetailPane(
                            group = group,
                            viewModel = vm,
                            onOpenSystemNotificationSettings = { true },
                            showBack = false,
                            onBack = null,
                            onOpenThread = {},
                            blacklistContent = { _, _ -> },
                            contentPadding = PaddingValues(0.dp),
                            externalLinkOpener = { false },
                        )
                    }
                }
            }
        }
        waitForIdle()

        // 1. 矮宽屏下将外观与阅读滚动到底部使“宽松”可见，模拟旋转保存与恢复
        onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("宽松"))
        waitForIdle()
        onNodeWithText("宽松").assertIsDisplayed()
        val topBefore = onNodeWithText("宽松").fetchSemanticsNode().boundsInRoot.top

        val savedScroll = registry.performSave()
        mounted = false
        waitForIdle()
        registry = SaveableStateRegistry(savedScroll) { true }
        mounted = true
        waitForIdle()

        val topAfter = onNodeWithText("宽松").fetchSemanticsNode().boundsInRoot.top
        assertEquals("旋转恢复后设置详情页滚动位置应保持不变", topBefore, topAfter, 4f)

        // 2. 切至网络与缓存 -> 打开“论坛服务器”对话框输入未提交草稿 -> 模拟旋转保存与恢复
        group = SettingsGroup.NetworkAndCache
        waitForIdle()
        onNodeWithText("论坛服务器").performClick()
        waitForIdle()
        val draftUrl = "https://draft-rotated.example.com"
        onNode(hasSetTextAction()).performTextReplacement(draftUrl)
        waitForIdle()

        val savedDialog = registry.performSave()
        mounted = false
        waitForIdle()
        registry = SaveableStateRegistry(savedDialog) { true }
        mounted = true
        waitForIdle()

        onNodeWithText(draftUrl).assertIsDisplayed()
        assertEquals("未点确定前草稿不应提前写入仓库", AppSettings.DEFAULT_FORUM_SERVER, repo.state.value.forumServer)
    }

    @Test
    fun fontSizeControls_stepButtonsAndSliderHitAllTenStepsIncludingFloatBoundaryAndRespectBounds() =
        withAnimatorDurationScale(0f) {
            val expectedSpByStep = listOf(14, 15, 16, 17, 18, 20, 22, 24, 27, 30)
            val repo = InMemorySettingsRepository(AppSettings(themeMode = ThemeMode.LIGHT))
            val vm = SettingsViewModel(repo, RecordingNotificationScheduler(), FakeCacheManager(), SettingsErrorLogStore { "" })
            var containerWidthDp by mutableStateOf(411.dp)

            setContent {
                val uiState by vm.uiState.collectAsStateWithLifecycle()
                val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
                HiTheme(
                    cfg.themeMode,
                    cfg.pureBlack,
                    cfg.seed,
                    cfg.fontSizeStep,
                    cfg.lineHeightPreset,
                    lightBackground = cfg.lightBackground,
                ) {
                    Box(Modifier.width(containerWidthDp)) {
                        SettingsDetailPane(
                            group = SettingsGroup.Appearance,
                            viewModel = vm,
                            onOpenSystemNotificationSettings = { true },
                            showBack = true,
                            onBack = {},
                            onOpenThread = {},
                            blacklistContent = { _, _ -> },
                            contentPadding = PaddingValues(0.dp),
                            externalLinkOpener = { false },
                        )
                    }
                }
            }
            waitForIdle()

            val sliderMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
            val decNode = onNodeWithContentDescription("减小字号").performScrollTo()
            val incNode = onNodeWithContentDescription("增大字号").performScrollTo()
            val sliderNode = onNode(sliderMatcher).performScrollTo()
            waitForIdle()

            // 1. 全部控件触控区 >= 48dp
            val decBounds = decNode.assertIsDisplayed().assertIsEnabled().fetchSemanticsNode().boundsInRoot
            val incBounds = incNode.assertIsDisplayed().assertIsEnabled().fetchSemanticsNode().boundsInRoot
            val sliderBounds = sliderNode.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("减小字号触控宽应 >= 48dp", with(density) { decBounds.width.toDp() } >= 48.dp)
            assertTrue("减小字号触控高应 >= 48dp", with(density) { decBounds.height.toDp() } >= 48.dp)
            assertTrue("增大字号触控宽应 >= 48dp", with(density) { incBounds.width.toDp() } >= 48.dp)
            assertTrue("增大字号触控高应 >= 48dp", with(density) { incBounds.height.toDp() } >= 48.dp)
            assertTrue("字号滑块触控高应 >= 48dp", with(density) { sliderBounds.height.toDp() } >= 48.dp)

            fun assertAtStep(step: Int) {
                val expectedSp = expectedSpByStep[step]
                val expectedLabel = "${expectedSp}sp"
                assertEquals("仓库 fontStep 应为 $step", step, repo.state.value.fontStep)
                onNodeWithText(expectedLabel).assertIsDisplayed()
                assertEquals(
                    "滑块 stateDescription 应为 $expectedLabel",
                    expectedLabel,
                    onNode(sliderMatcher).fetchSemanticsNode().config[SemanticsProperties.StateDescription],
                )
                val titleLayouts = mutableListOf<TextLayoutResult>()
                onNodeWithText("字号与行距预览").performScrollTo()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
                assertEquals("预览标题字号应同步到 $expectedLabel", expectedSp.sp, titleLayouts.single().layoutInput.style.fontSize)

                val bodyLayouts = mutableListOf<TextLayoutResult>()
                onNodeWithText("读得舒服，找得快，回得顺手。调整字号与行距时，这里的排版效果会实时变化。")
                    .performScrollTo()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(bodyLayouts) }
                assertEquals("预览正文字号应同步到 $expectedLabel", expectedSp.sp, bodyLayouts.single().layoutInput.style.fontSize)
            }

            // 2. 通过步进按钮先回退至最小档 0（14sp），验证边界禁用，再逐档升至最大档 9（30sp）
            assertAtStep(2)
            decNode.performScrollTo().performClick()
            waitForIdle()
            assertAtStep(1)
            decNode.performScrollTo().performClick()
            waitForIdle()
            assertAtStep(0)
            decNode.performScrollTo().assertIsNotEnabled()
            incNode.performScrollTo().assertIsEnabled()

            for (step in 1..9) {
                incNode.performScrollTo().performClick()
                waitForIdle()
                assertAtStep(step)
            }
            incNode.performScrollTo().assertIsNotEnabled()
            decNode.performScrollTo().assertIsEnabled()

            // 3. 通过 SetProgress 逐档命中全部 0..9 与浮点边界值（如 7.9999995f -> 8）
            onNode(sliderMatcher).performScrollTo()
            for (step in 9 downTo 0) {
                onNode(sliderMatcher).performSemanticsAction(SemanticsActions.SetProgress) { it(step.toFloat()) }
                waitForIdle()
                assertAtStep(step)
            }
            val floatBoundaryCases = listOf(
                0.99999994f to 1,
                1.9999999f to 2,
                3.9999998f to 4,
                7.9999995f to 8,
                8.999999f to 9,
            )
            floatBoundaryCases.forEach { (rawProgress, expectedStep) ->
                assertEquals(
                    "resolveFontStepFromSliderValue($rawProgress) 必须四舍五入命中第 $expectedStep 档（严禁 toInt 截断）",
                    expectedStep,
                    resolveFontStepFromSliderValue(rawProgress),
                )
                onNode(sliderMatcher).performSemanticsAction(SemanticsActions.SetProgress) { it(rawProgress) }
                waitForIdle()
                assertEquals("SetProgress($rawProgress) 必须精确命中第 $expectedStep 档", expectedStep, repo.state.value.fontStep)
            }
            assertEquals(0, resolveFontStepFromSliderValue(-0.5f))
            assertEquals(9, resolveFontStepFromSliderValue(9.5f))

            // 4. 在真实滑块轨道上按步进刻度点击，覆盖 IEEE-754 轨道反算产生 < n 浮点值（如 7.9999995f）的宽度，防止 toInt() 截断错档
            val probeWidths = listOf(310.dp, 340.dp, 364.dp, 411.dp)
            for (w in probeWidths) {
                containerWidthDp = w
                waitForIdle()
                onNode(sliderMatcher).performScrollTo()
                waitForIdle()
                val edgeInsetPx = with(density) { 12.dp.toPx() }
                for (targetStep in listOf(1, 2, 4, 8, 9, 0)) {
                    onNode(sliderMatcher).performScrollTo()
                    waitForIdle()
                    onNode(sliderMatcher).performTouchInput {
                        val span = (width - edgeInsetPx * 2f).coerceAtLeast(1f)
                        val x = edgeInsetPx + span * (targetStep / 9f)
                        click(Offset(x, centerY))
                    }
                    waitForIdle()
                    assertEquals(
                        "宽 $w 触摸滑块刻度 $targetStep/9 必须精确命中第 $targetStep 档（不得因 toInt() 截断错档）",
                        targetStep,
                        repo.state.value.fontStep,
                    )
                }
            }
        }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun fontSizeControls_w340_step10_scale130_unclippedAndTouchTargetsAtLeast48dp() =
        withAnimatorDurationScale(0f) {
            val repo = InMemorySettingsRepository(AppSettings(themeMode = ThemeMode.LIGHT, fontStep = AppSettings.MAX_FONT_STEP))
            val vm = SettingsViewModel(repo, RecordingNotificationScheduler(), FakeCacheManager(), SettingsErrorLogStore { "" })

            setContent {
                val uiState by vm.uiState.collectAsStateWithLifecycle()
                val cfg = HiThemeSettingsAdapter.toThemeConfig(uiState.settings)
                HiTheme(
                    cfg.themeMode,
                    cfg.pureBlack,
                    cfg.seed,
                    cfg.fontSizeStep,
                    cfg.lineHeightPreset,
                    lightBackground = cfg.lightBackground,
                ) {
                    SettingsDetailPane(
                        group = SettingsGroup.Appearance,
                        viewModel = vm,
                        onOpenSystemNotificationSettings = { true },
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

            val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
            val sliderMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
            val titleBounds = onNodeWithText("字号").performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val valueBounds = onNodeWithText("30sp").performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("字号标题与 30sp 值不得重叠", titleBounds.right <= valueBounds.left + 1f)
            assertTrue("字号标题不得越出 340dp 根边界", titleBounds.left >= rootBounds.left - 0.5f && valueBounds.right <= rootBounds.right + 0.5f)

            val decBounds = onNodeWithContentDescription("减小字号").performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val sliderBounds = onNode(sliderMatcher).performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val incBounds = onNodeWithContentDescription("增大字号").performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot

            listOf("减小字号" to decBounds, "字号滑块" to sliderBounds, "增大字号" to incBounds).forEach { (name, b) ->
                assertTrue("$name 不得越出 340dp 根边界：$b vs $rootBounds", b.left >= rootBounds.left - 0.5f && b.right <= rootBounds.right + 0.5f)
                assertTrue("$name 高度应 >= 48dp", with(density) { b.height.toDp() } >= 48.dp)
            }
            assertTrue("减小字号宽应 >= 48dp", with(density) { decBounds.width.toDp() } >= 48.dp)
            assertTrue("增大字号宽应 >= 48dp", with(density) { incBounds.width.toDp() } >= 48.dp)
            assertTrue("滑块宽度应充裕（>= 120dp）", with(density) { sliderBounds.width.toDp() } >= 120.dp)
            assertTrue("减小字号与滑块不得重叠：$decBounds vs $sliderBounds", decBounds.right <= sliderBounds.left + 1f)
            assertTrue("滑块与增大字号不得重叠：$sliderBounds vs $incBounds", sliderBounds.right <= incBounds.left + 1f)
        }

    @Test
    fun settingsGroupsPane_displaysAllFiveGroupsAndNotifiesSelection() = withAnimatorDurationScale(0f) {
        val clicked = mutableListOf<SettingsGroup>()
        setContent {
            HiTheme {
                SettingsGroupsPane(
                    selectedGroup = SettingsGroup.Appearance,
                    isSidebar = true,
                    showBack = false,
                    onBack = null,
                    onSelectGroup = { clicked += it },
                    contentPadding = PaddingValues(0.dp),
                    listState = LazyListState(),
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        listOf("外观与阅读", "论坛与发帖", "通知与免打扰", "网络与缓存", "关于").forEach { label ->
            onNodeWithText(label).assertIsDisplayed()
        }
        onNodeWithText("关于").performClick()
        assertEquals(listOf(SettingsGroup.About), clicked)
    }

    @Test
    fun settingsProfileUiModule_bindsSettingsProfilePaneRendererImplAsSingleton() {
        assertNotNull(SettingsProfileUiModule::class.java.getAnnotation(Module::class.java))
        assertTrue(SettingsProfilePaneRendererImpl::class.java.isAnnotationPresent(Singleton::class.java))
        assertTrue(SettingsProfilePaneRendererImpl::class.java.declaredConstructors.any { it.isAnnotationPresent(Inject::class.java) })
        val bindMethod = SettingsProfileUiModule::class.java.getDeclaredMethod("bindSettingsProfilePaneRenderer", SettingsProfilePaneRendererImpl::class.java)
        assertTrue(bindMethod.isAnnotationPresent(Binds::class.java))
        assertTrue(bindMethod.isAnnotationPresent(Singleton::class.java))
        assertEquals(SettingsProfilePaneRenderer::class.java, bindMethod.returnType)
    }

    private class InMemorySettingsRepository(initial: AppSettings = AppSettings()) : FakeSettingsRepository(initial)

    private class RecordingNotificationScheduler : NotificationScheduler {
        val syncedValues = mutableListOf<Boolean>()
        override fun syncSchedule(notificationsEnabled: Boolean) { syncedValues += notificationsEnabled }
        override suspend fun syncFromSettings() = Unit
        override fun schedule() { syncedValues += true }
        override fun cancel() { syncedValues += false }
    }

    private class FakeCacheManager(
        private var initialImageBytes: Long = 0L,
        private val pendingImageClear: CompletableDeferred<Long>? = null,
        private val webClearBytes: Long = 0L,
    ) : SettingsCacheManager {
        override suspend fun getImageCacheSizeBytes(): Long = initialImageBytes
        override suspend fun clearImageCache(): Long {
            val freed = pendingImageClear?.await() ?: initialImageBytes
            initialImageBytes = 0L
            return freed
        }
        override suspend fun clearWebCache(): Long = webClearBytes
    }
}
