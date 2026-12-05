package net.jejer.hipda.feature.threaddetail.chrome

import android.app.Application
import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.nio.charset.Charset
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.ForumHttpClient
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.HttpClientModule
import net.jejer.hipda.data.network.InMemorySiteCookieStore
import net.jejer.hipda.data.network.TransportInterceptor
import net.jejer.hipda.data.network.UserAgentProvider
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.threaddetail.DefaultThreadDetailRepository
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailError
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.feature.messages.FakeNotifyRepository
import net.jejer.hipda.feature.app.MultiPaneSnackbarController
import net.jejer.hipda.feature.app.MultiPaneSnackbarHost
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.common.DetailChromeSpec
import net.jejer.hipda.feature.common.LocalPaneSnackbarController
import net.jejer.hipda.feature.common.MessagesPaneRenderer
import net.jejer.hipda.feature.common.PaneSnackbarController
import net.jejer.hipda.feature.common.PaneSnackbarTarget
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.threaddetail.ThreadDetailPane
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.testing.assertFrameContinuity
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassBlurActive
import net.jejer.hipda.ui.designsystem.glass.HiGlassTokens
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.rememberHiGlassState
import net.jejer.hipda.ui.shell.HiAdaptiveShell
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ScrollHideBarController
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellNavigationMode
import net.jejer.hipda.ui.shell.ShellPaneLayout
import net.jejer.hipda.ui.shell.ShellPaneLayoutMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import net.jejer.hipda.ui.shell.rememberScrollHideBarController
import net.jejer.hipda.ui.shell.rememberShellBarState
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * 覆盖 U33 帖子详情底部工具条随滚动隐显全部 8 项验收与 6 项规格。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class ThreadBottomToolbarAutoHideTest {

    // ---- 验收 1：长帖向下滚动 200dp 全隐；向上 40dp 吸附全显；半程松手 50% 两侧各一例；固定底部留白 ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance1_longThreadScrollHideShow_andFiftyPercentSnapBothSides() = withAnimatorDurationScale(1f) {
        val repo = AutoHideFakeRepository(floorsPerPage = 25, totalPages = 1)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        var touchSlop = 0f
        var bottomInsetDp by mutableStateOf(0.dp)
        lateinit var listState: LazyListState

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    listState = rememberLazyListState()
                    ThreadDetailPane(
                        args = ThreadNavArgs(tid = "3301", title = "长帖工具条隐显验收"),
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = {},
                        onOpenLogin = {},
                        listState = listState,
                        contentPadding = PaddingValues(bottom = bottomInsetDp),
                        viewModel = vm,
                    )
                }
            }
        }
        waitForIdle()

        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val baseTop = findToolbarGlassNode().positionInRoot.y
        val shadowClearancePx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx() }
        val expectedHiddenTop = rootBottom + shadowClearancePx
        val hideDistancePx = expectedHiddenTop - baseTop
        val initialAfterPadding = listState.layoutInfo.afterContentPadding

        // 1. 向下滚动 200dp -> 工具条完全隐藏（移出量 = 高度 + 间距 + 安全区 + 阴影净空），且列表底部留白不变
        val scroll200Px = with(density) { 200.dp.toPx() }
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        val hiddenTop = findToolbarGlassNode().positionInRoot.y
        assertEquals("长帖向下滚动 200dp 后工具条应完全隐藏到屏幕底部之外", expectedHiddenTop, hiddenTop, 2f)
        assertEquals("隐藏工具条不得改动 LazyColumn 底部固定留白", initialAfterPadding, listState.layoutInfo.afterContentPadding)

        // 2. 再向上滚动 40dp 后松手 -> 吸附到完全可见
        val scroll40Px = with(density) { 40.dp.toPx() }
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, touchSlop))
            moveBy(Offset(0f, scroll40Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
        }
        waitForIdle()
        val snapBack = assertFrameContinuity(
            nodeProvider = { onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true)[lastGlassIndex()] },
            frameCount = 24,
            maxStepDp = 25.dp,
            minTotalTravelDp = 8.dp,
            onFrame = { frame -> if (frame == 0) onRoot().performTouchInput { up() } },
        )
        assertEquals("向上拖动 40dp 松手后应吸附回完全可见", baseTop, snapBack.positionsPx.last().y, 2f)
        onNodeWithText("回复").assertIsDisplayed()

        // 3. 半程松手（> 50%，约 65%）-> 吸附到全隐
        mainClock.autoAdvance = true
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(hideDistancePx * 0.65f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals("超过 50% 松手应吸附到完全隐藏", expectedHiddenTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 先完全拉回可见
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, touchSlop))
            moveBy(Offset(0f, scroll200Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals(baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 4. 半程松手（<= 50%，约 40%）-> 吸附到全显
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -(hideDistancePx * 0.40f)))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals("不超过 50% 松手应吸附回完全可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 5. 带 24dp 底部安全区时，向下滚动 200dp 后同样完全移出安全区外
        bottomInsetDp = 24.dp
        waitForIdle()
        val baseTopWithInset = findToolbarGlassNode().positionInRoot.y
        assertTrue("24dp 安全区应使工具条基线上移", baseTopWithInset < baseTop - with(density) { 20.dp.toPx() })
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals("带底部安全区完全隐藏时偏移应包含安全区", expectedHiddenTop, findToolbarGlassNode().positionInRoot.y, 2f)
    }

    // ---- 验收 2：强制可见（跳页条展开、滚到末尾含加载/失败尾项、单页短帖、跳页/只看楼主/新帖） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2_forceVisibleConditions_keepToolbarVisibleAndIgnoreDownScroll() = withAnimatorDurationScale(0f) {
        val repo = AutoHideFakeRepository(floorsPerPage = 18, totalPages = 3)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        var touchSlop = 0f
        var navArgs by mutableStateOf(ThreadNavArgs(tid = "3302", title = "强制可见验收", navSeq = 1L))
        lateinit var listState: LazyListState

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    listState = rememberLazyListState()
                    ThreadDetailPane(
                        args = navArgs,
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = {},
                        onOpenLogin = {},
                        listState = listState,
                        viewModel = vm,
                    )
                }
            }
        }
        waitForIdle()

        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val baseTop = findToolbarGlassNode().positionInRoot.y
        val scroll200Px = with(density) { 200.dp.toPx() }

        // 1. 展开跳页条后列表滚动（含手势与编程滚动），工具条保持可见不动
        onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        waitForIdle()
        val expandedTopBeforeScroll = findToolbarGlassNode().positionInRoot.y
        onRoot().performTouchInput {
            down(Offset(center.x, center.y * 0.4f))
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            cancel()
        }
        waitForIdle()
        assertEquals("展开跳页条期间拖动屏幕工具条不得隐藏", expandedTopBeforeScroll, findToolbarGlassNode().positionInRoot.y, 2f)
        runOnIdle {
            kotlinx.coroutines.runBlocking { listState.scrollBy(scroll200Px) }
        }
        waitForIdle()
        assertEquals("展开跳页条期间列表滚动工具条不得隐藏", expandedTopBeforeScroll, findToolbarGlassNode().positionInRoot.y, 2f)
        onNodeWithContentDescription("关闭").performClick()
        waitForIdle()

        // 2. 下滚隐藏后跳页 -> 工具条恢复可见
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertTrue("前提：长帖中段下滚后工具条应已隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)

        runOnIdle { vm.jumpToPage(2) }
        waitForIdle()
        assertEquals("跳页完成后工具条应强制恢复可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 3. 下滚隐藏后切换「只看楼主」-> 工具条恢复可见
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertTrue("前提：第 2 页下滚后工具条应已隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)

        runOnIdle { vm.toggleAuthorOnly() }
        waitForIdle()
        assertEquals("切换只看楼主后工具条应恢复可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        runOnIdle { vm.clearFilter() }
        waitForIdle()

        // 4. 挂起下一页加载（正在加载尾项）并滚到尾项 -> 工具条可见；失败尾项同理可见
        val page3Gate = CompletableDeferred<Unit>()
        repo.gateForPage[3] = page3Gate
        runOnIdle { vm.loadPage(2) }
        waitForIdle()
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertTrue(findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)

        runOnIdle { vm.loadNextPage() }
        waitForIdle()
        assertTrue("第 3 页应处于加载中", vm.uiState.value.isAppending)
        runOnIdle { listState.requestScrollToItem(listState.layoutInfo.totalItemsCount - 1, 0) }
        waitForIdle()
        assertEquals("滚到正在加载尾项时工具条应强制可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 让第 3 页失败 -> 尾项为加载失败重试行，同样保持可见
        repo.errorForPage[3] = ThreadDetailError.NetworkError("离线模拟加载失败")
        page3Gate.complete(Unit)
        waitForIdle()
        assertTrue(vm.uiState.value.appendError != null)
        assertEquals("滚到加载失败尾项时工具条应强制可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 5. 滚到末页最后一楼（End 尾项）-> 工具条可见
        repo.errorForPage.remove(3)
        repo.gateForPage.remove(3)
        runOnIdle { vm.loadPage(3) }
        waitForIdle()
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertTrue("前提：第 3 页中段下滚后工具条应已隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)
        runOnIdle { listState.requestScrollToItem(listState.layoutInfo.totalItemsCount - 1, 0) }
        waitForIdle()
        assertEquals("滚到末页最后一楼时工具条应强制可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)

        // 6. 重新打开帖子（navSeq 变化）-> 工具条恢复可见
        runOnIdle { vm.loadPage(1) }
        waitForIdle()
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertTrue(findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)
        navArgs = navArgs.copy(navSeq = 2L)
        waitForIdle()
        assertEquals("新打开/重进帖子时工具条应恢复可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance2_shortSinglePageThread_toolbarAlwaysVisibleOnDownDrag() = withAnimatorDurationScale(1f) {
        val repo = AutoHideFakeRepository(floorsPerPage = 2, totalPages = 1)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    ThreadDetailPane(
                        args = ThreadNavArgs(tid = "33021", title = "单页短帖验收"),
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = {},
                        onOpenLogin = {},
                        viewModel = vm,
                    )
                }
            }
        }
        waitForIdle()

        val baseTop = findToolbarGlassNode().boundsInRoot.top
        val scroll200Px = with(density) { 200.dp.toPx() }
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertEquals("单页短帖不足一屏时工具条应始终保持可见", baseTop, findToolbarGlassNode().boundsInRoot.top, 1.5f)
        onNodeWithText("回复").assertIsDisplayed()
    }

    // ---- 验收 3：键盘反例（对照 ShellBarState 在 imeVisible 时隐藏，证明工具条随键盘上移且不隐藏） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance3_imeCounterexample_jumpInputFocusedLiftsToolbarWithoutHiding_unlikeShellBarState() = withAnimatorDurationScale(0f) {
        // 对照组：ShellBarState 在 IME 弹出时强制隐藏首页胶囊
        var shellView: View? = null
        var shellBarStateRef: net.jejer.hipda.ui.shell.ShellBarState? = null
        var showDetail by mutableStateOf(false)
        var detailView: View? = null
        var touchSlop = 0f
        val repo = AutoHideFakeRepository(floorsPerPage = 20, totalPages = 5)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    if (!showDetail) {
                        shellView = LocalView.current
                        val barState = rememberShellBarState()
                        shellBarStateRef = barState
                        HiAdaptiveShell(
                            selected = ShellDestination.Forum,
                            onSelect = {},
                            barState = barState,
                        ) { _, contentPadding ->
                            LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
                                items(30) { idx -> Text("列表项 $idx", Modifier.fillMaxWidth().height(64.dp)) }
                            }
                        }
                    } else {
                        detailView = LocalView.current
                        ThreadDetailPane(
                            args = ThreadNavArgs(tid = "3303", title = "键盘反例验收"),
                            chromeSpec = DetailChromeSpec(showBack = true),
                            onBack = {},
                            onOpenLogin = {},
                            contentPadding = PaddingValues(bottom = 48.dp),
                            viewModel = vm,
                        )
                    }
                }
            }
        }
        waitForIdle()

        val navPx = with(density) { 48.dp.roundToPx() }
        val imePx = with(density) { 280.dp.roundToPx() }
        runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                requireNotNull(shellView),
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navPx))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imePx))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build(),
            )
        }
        waitForIdle()
        assertEquals(
            "对照前提：ShellBarState 在 imeVisible=true 时必须强制隐藏导航胶囊",
            requireNotNull(shellBarStateRef).maxHiddenOffsetPx,
            requireNotNull(shellBarStateRef).hiddenOffsetPx,
            1f,
        )
        onNodeWithTag(HiShellTestTags.BottomPill).assertIsNotDisplayed()

        // 实验组：帖子详情工具条展开内联跳页条、聚焦页码输入框、键盘弹出时，随键盘上移且绝不隐藏
        showDetail = true
        waitForIdle()
        onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        waitForIdle()
        onNodeWithContentDescription("页码").requestFocus()
        waitForIdle()

        runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                requireNotNull(detailView),
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navPx))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imePx))
                    .setVisible(WindowInsetsCompat.Type.ime(), true)
                    .build(),
            )
        }
        waitForIdle()

        val rootHeightPx = onRoot().fetchSemanticsNode().boundsInRoot.height
        val toolbarBoundsWithIme = findToolbarGlassNode().boundsInRoot
        val gapFromBottomDp = with(density) { (rootHeightPx - toolbarBoundsWithIme.bottom).toDp() }
        assertTrue(
            "跳页条输入框聚焦且 280dp 键盘弹出时工具条必须随键盘上移（期望 ~288dp，实际 $gapFromBottomDp）",
            gapFromBottomDp in 284.dp..294.dp,
        )
        onNodeWithContentDescription("页码").assertIsDisplayed()

        // 键盘弹出且聚焦期间向下拖动，工具条依然保持上移可见不被隐藏
        val scroll200Px = with(density) { 200.dp.toPx() }
        onRoot().performTouchInput {
            down(Offset(center.x, center.y * 0.35f))
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            cancel()
        }
        waitForIdle()
        assertEquals("键盘弹出聚焦期间下滚工具条不得被隐藏", toolbarBoundsWithIme.top, findToolbarGlassNode().boundsInRoot.top, 2f)
    }

    // ---- 验收 4：跳到末楼 -> 末楼底边在工具条顶边之上（测量断言） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance4_jumpToLastFloor_lastFloorBottomIsStrictlyAboveToolbarTop() = withAnimatorDurationScale(0f) {
        val repo = AutoHideFakeRepository(floorsPerPage = 16, totalPages = 3)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    ThreadDetailPane(
                        args = ThreadNavArgs(tid = "3304", title = "末楼不被遮挡验收"),
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = {},
                        onOpenLogin = {},
                        viewModel = vm,
                    )
                }
            }
        }
        waitForIdle()

        // 通过内联跳页条点击「最新回复」跳到末页末楼（第 3 页第 48 楼）
        onNodeWithContentDescription("第 1 楼，点按展开楼层跳转").performClick()
        waitForIdle()
        onNodeWithText("最新回复").performClick()
        waitForIdle()

        onNodeWithText("回复").assertIsDisplayed()
        val toolbarBounds = findToolbarGlassNode().boundsInRoot
        val lastFloorTextBounds = onNodeWithText("第 3 页第 48 楼正文内容", substring = true)
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "跳到末楼后，末楼底边（${lastFloorTextBounds.bottom}）必须位于工具条顶边（${toolbarBounds.top}）之上",
            lastFloorTextBounds.bottom <= toolbarBounds.top + 1f,
        )
    }

    // ---- 验收 5：Snackbar 跟随工具条偏移（隐藏时安全区上方 8dp±1，可见时工具条上方 8dp±1，连续变化不跳） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance5_snackbarTracksToolbarContinuously_singlePaneWithNavBar() =
        verifySnackbarTracksToolbarContinuously()

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun acceptance5_snackbarTracksToolbarContinuously_threePaneRightPane() =
        verifySnackbarTracksToolbarContinuously()

    private fun verifySnackbarTracksToolbarContinuously() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness(richSampleContent = false)
        var capturedController: PaneSnackbarController? = null
        var hostView: View? = null
        var touchSlop = 0f
        lateinit var scope: CoroutineScope

        val settingsRenderer = object : SettingsProfilePaneRenderer {
            @androidx.compose.runtime.Composable
            override fun SettingsGroupsContent(
                selectedGroup: SettingsGroup, isSidebar: Boolean, showBack: Boolean, onBack: (() -> Unit)?,
                onSelectGroup: (SettingsGroup) -> Unit, contentPadding: PaddingValues, listState: LazyListState,
            ) = Unit

            @androidx.compose.runtime.Composable
            override fun SettingsDetailContent(
                group: SettingsGroup, showBack: Boolean, onBack: (() -> Unit)?,
                onOpenThread: (ThreadNavArgs) -> Unit,
                externalLinkOpener: ExternalLinkOpener,
                onOpenLogin: () -> Unit, contentPadding: PaddingValues,
            ) = Unit

            @androidx.compose.runtime.Composable
            override fun UserProfileContent(
                uid: String, username: String, openThreadsTab: Boolean, navId: Long, showBack: Boolean,
                onBack: () -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenSmsConversation: (SmsConversationArgs) -> Unit, onOpenLogin: () -> Unit, contentPadding: PaddingValues,
            ) {
                val c = LocalPaneSnackbarController.current
                SideEffect { capturedController = c }
                Box(Modifier.fillMaxSize())
            }
        }

        val messagesRenderer = object : MessagesPaneRenderer {
            @androidx.compose.runtime.Composable
            override fun ListContent(
                entry: ShellSidebarEntry, isSidebar: Boolean, showBack: Boolean, onBack: (() -> Unit)?,
                selectedConversationUid: String?, onSelectMessageEntry: (ShellSidebarEntry) -> Unit,
                onOpenConversation: (SmsConversationArgs) -> Unit, onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenUserProfile: (uid: String, username: String, openThreadsTab: Boolean) -> Unit,
                onOpenLogin: () -> Unit, contentPadding: PaddingValues, listState: LazyListState,
            ) = Unit

            @androidx.compose.runtime.Composable
            override fun ConversationContent(
                args: SmsConversationArgs, showBack: Boolean, onBack: () -> Unit,
                onOpenUserProfile: (uid: String, username: String, openThreadsTab: Boolean) -> Unit,
                onOpenLogin: () -> Unit, contentPadding: PaddingValues,
            ) = Unit
        }

        harness.hostViewModel.openThread(ThreadNavArgs(tid = "3305", title = "Snackbar 避让联动验收", fid = 2))

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            hostView = LocalView.current
            scope = rememberCoroutineScope()
            ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        messagesPaneRenderer = messagesRenderer,
                        settingsProfilePaneRenderer = settingsRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
        }
        waitForIdle()

        // 抓取真实 NextAppRoot 内部的 MultiPaneSnackbarController
        runOnIdle { harness.hostViewModel.pushUserProfile("42", "alice") }
        waitForIdle()
        val controller = requireNotNull(capturedController as? MultiPaneSnackbarController)
        runOnIdle { harness.hostViewModel.popDetailDrilldown() }
        waitForIdle()

        // 注入 24dp 底部手势安全区
        val navBarDp = 24f
        val navBarPx = with(density) { navBarDp.dp.roundToPx() }
        runOnUiThread {
            ViewCompat.dispatchApplyWindowInsets(
                requireNotNull(hostView),
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navBarPx))
                    .build(),
            )
        }
        waitForIdle()

        val rootBottomDp = with(density) { onRoot().fetchSemanticsNode().boundsInRoot.bottom.toDp().value }

        // 1. 工具条可见时触发「链接已复制」Snackbar -> 底边在工具条顶边上方 8dp±1
        runOnIdle {
            controller.hostState.currentSnackbarData?.dismiss()
            scope.launch { controller.show("链接已复制", PaneSnackbarTarget.DetailPane) }
        }
        waitForIdle()
        val visibleToolbarTopDp = with(density) { findToolbarGlassNode().positionInRoot.y.toDp().value }
        onNodeWithText("链接已复制").assertIsDisplayed()
        val visibleSnackBottomDp = with(density) { findSnackbarContainerNode().boundsInRoot.bottom.toDp().value }
        val gapAboveToolbarDp = visibleToolbarTopDp - visibleSnackBottomDp
        assertTrue(
            "工具条可见时 Snackbar 底边应位于工具条顶边上方 8dp±1，实际 gap=$gapAboveToolbarDp (toolbarTop=$visibleToolbarTopDp snackBottom=$visibleSnackBottomDp)",
            abs(gapAboveToolbarDp - 8f) <= 1f,
        )

        // 2. 向下拖动 24dp（不松手）：Snackbar 随工具条偏移连续下降，始终保持在工具条上方 8dp±1
        val dragStartX = findToolbarGlassNode().boundsInRoot.center.x
        val drag24Px = with(density) { 24.dp.toPx() }
        onRoot().performTouchInput {
            down(Offset(dragStartX, center.y))
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -drag24Px))
        }
        waitForIdle()
        val midToolbarTopDp = with(density) { findToolbarGlassNode().positionInRoot.y.toDp().value }
        onNodeWithText("链接已复制").assertIsDisplayed()
        val midSnackBottomDp = with(density) { findSnackbarContainerNode().boundsInRoot.bottom.toDp().value }
        assertTrue("中段拖动时工具条应已下移 ~24dp", abs((midToolbarTopDp - visibleToolbarTopDp) - 24f) <= 2f)
        assertTrue(
            "中段拖动时 Snackbar 应连续跟随工具条保持上方 8dp±1，实际 gap=${midToolbarTopDp - midSnackBottomDp}",
            abs((midToolbarTopDp - midSnackBottomDp) - 8f) <= 1f,
        )

        // 3. 继续向下滚动 200dp 使工具条完全隐藏 -> 显示「链接已复制」Snackbar，底边位于安全区上方 8dp±1
        val drag200Px = with(density) { 200.dp.toPx() }
        onRoot().performTouchInput {
            moveBy(Offset(0f, -drag200Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        runOnIdle {
            controller.hostState.currentSnackbarData?.dismiss()
            scope.launch { controller.show("链接已复制", PaneSnackbarTarget.DetailPane) }
        }
        waitForIdle()
        onNodeWithText("链接已复制").assertIsDisplayed()
        val hiddenSnackBottomDp = with(density) { findSnackbarContainerNode().boundsInRoot.bottom.toDp().value }
        val gapAboveSafeAreaDp = (rootBottomDp - navBarDp) - hiddenSnackBottomDp
        assertTrue(
            "工具条完全隐藏时 Snackbar 底边应位于底部安全区上方 8dp±1，实际 gapAboveSafeArea=$gapAboveSafeAreaDp (rootBottom=$rootBottomDp navBar=$navBarDp snackBottom=$hiddenSnackBottomDp)",
            abs(gapAboveSafeAreaDp - 8f) <= 1f,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun spec4_snackbarHostSkipsClearanceReadsDuringScrollWhenNoSnackbarActive() = withAnimatorDurationScale(0f) {
        var controllerRef: ScrollHideBarController? = null
        var snackbarControllerRef: MultiPaneSnackbarController? = null
        var scopeRef: CoroutineScope? = null
        var providerReads = 0
        val singlePane = ShellPaneLayout(ShellPaneLayoutMode.SinglePane, ShellNavigationMode.BottomPill, 411, 0, false, false, 411, 0)

        setContent {
            scopeRef = rememberCoroutineScope()
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val scrollController = rememberScrollHideBarController(key = "snack-recomp")
                SideEffect { scrollController.syncMaxOffset(120f) }
                controllerRef = scrollController
                val hostState = remember { SnackbarHostState() }
                snackbarControllerRef = remember(hostState) { MultiPaneSnackbarController(hostState) }
                MultiPaneSnackbarHost(
                    hostState = hostState,
                    paneLayout = singlePane,
                    effectiveMiddleWidthDp = 411.dp,
                    isFullScreen = false,
                    bottomPillVisible = false,
                    bottomPillClearanceDp = 0.dp,
                    navBarsBottomDp = 24.dp,
                    detailDynamicClearanceProvider = {
                        providerReads++
                        scrollController.visibleToolbarClearanceDp(density)
                    },
                )
            }
        }
        waitForIdle()

        val scrollController = requireNotNull(controllerRef)
        val snackbarController = requireNotNull(snackbarControllerRef)
        val scope = requireNotNull(scopeRef)

        assertEquals("无 Snackbar 时首次组合不得读取工具条动态偏移", 0, providerReads)
        repeat(10) {
            scrollController.nestedScrollConnection.onPostScroll(Offset(0f, -10f), Offset.Zero, NestedScrollSource.UserInput)
            waitForIdle()
        }
        assertEquals("无 Snackbar 时连续滚动 10 帧不得触发 MultiPaneSnackbarHost 读取偏移或重组", 0, providerReads)

        // 显示 DetailPane Snackbar 后读取并跟随偏移变化
        runOnIdle { scope.launch { snackbarController.show("链接已复制", PaneSnackbarTarget.DetailPane) } }
        waitForIdle()
        val readsAfterShow = providerReads
        assertTrue("显示详情页 Snackbar 后应读取动态偏移", readsAfterShow > 0)
        scrollController.nestedScrollConnection.onPostScroll(Offset(0f, 30f), Offset.Zero, NestedScrollSource.UserInput)
        waitForIdle()
        assertTrue("Snackbar 可见期间滚动应持续更新避让偏移", providerReads > readsAfterShow)

        // 关闭 Snackbar 后恢复零读取
        runOnIdle { snackbarController.hostState.currentSnackbarData?.dismiss() }
        waitForIdle()
        providerReads = 0
        repeat(10) {
            scrollController.nestedScrollConnection.onPostScroll(Offset(0f, -8f), Offset.Zero, NestedScrollSource.UserInput)
            waitForIdle()
        }
        assertEquals("Snackbar 退场关闭后继续滚动不得再次读取工具条偏移", 0, providerReads)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun controllerBoundary_exactFiftyPercentSnapsVisible_andForceVisibleBlocksNestedScroll() = withAnimatorDurationScale(0f) {
        var forced by mutableStateOf(false)
        var controllerRef: ScrollHideBarController? = null
        var scopeRef: CoroutineScope? = null

        setContent {
            scopeRef = rememberCoroutineScope()
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                val controller = rememberScrollHideBarController(key = "unit", snapByDirectionOnReducedMotion = true) { !forced }
                SideEffect { controller.syncMaxOffset(120f) }
                controllerRef = controller
            }
        }
        waitForIdle()

        val controller = requireNotNull(controllerRef)
        val scope = requireNotNull(scopeRef)

        // 强制可见（如跳页条展开/更多菜单展开/TalkBack 开启）期间直接派发 nestedScroll 也不得产生任何偏移
        forced = true
        waitForIdle()
        controller.nestedScrollConnection.onPostScroll(Offset(0f, -100f), Offset.Zero, NestedScrollSource.UserInput)
        assertEquals("强制可见期间 nestedScroll 不得隐藏工具条", 0f, controller.hiddenOffsetPx, 0.01f)

        // 非减动效控制器验证精确 50.0% 归全显、50.1% 归全隐
        val smoothController = ScrollHideBarController(
            scope = scope,
            isReducedMotion = { false },
            snapByDirectionOnReducedMotion = true,
        )
        smoothController.syncMaxOffset(120f)
        smoothController.nestedScrollConnection.onPostScroll(Offset(0f, -60f), Offset.Zero, NestedScrollSource.UserInput)
        assertEquals(0.5f, smoothController.hiddenFraction, 0.0001f)
        scope.launch { smoothController.nestedScrollConnection.onPostFling(Velocity.Zero, Velocity.Zero) }
        waitForIdle()
        assertEquals("精确 50.0% 应吸附到全显", 0f, smoothController.hiddenOffsetPx, 0.01f)

        smoothController.nestedScrollConnection.onPostScroll(Offset(0f, -60.2f), Offset.Zero, NestedScrollSource.UserInput)
        scope.launch { smoothController.nestedScrollConnection.onPostFling(Velocity.Zero, Velocity.Zero) }
        waitForIdle()
        assertEquals("超过 50% 应吸附到全隐", 120f, smoothController.hiddenOffsetPx, 0.01f)
    }

    // ---- 验收 7：自动加载上限（MockWebServer 请求计数证明隐显不额外触发加载） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun acceptance7_mockWebServerAutoLoad_scrollHideDoesNotTriggerExtraNextPageRequests() = withAnimatorDurationScale(1f) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        OkHttp.initialize(context)
        val server = MockWebServer()
        server.start()
        val database = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val okHttp = HttpClientModule.provideOkHttpClient(
            siteCookieStore = InMemorySiteCookieStore(),
            userAgentProvider = UserAgentProvider { "HiPDA-Test-UA" },
            transportInterceptor = TransportInterceptor(delegateFactory = { null }, isMainThread = { false }),
        )
        val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val baseUrl = server.url("").toString().trimEnd('/')
            val gbk = Charset.forName("GB18030")
            val requestedTargets = CopyOnWriteArrayList<String>()
            server.dispatcher = object : mockwebserver3.Dispatcher() {
                override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                    val target = request.target
                    requestedTargets += target
                    val page = Regex("page=(\\d+)").find(target)?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    val html = buildGbkMultiPageHtml(tid = "3307", page = page, totalPages = 3, floorsPerPage = 16)
                    return MockResponse.Builder()
                        .code(200)
                        .addHeader("Content-Type", "text/html; charset=gbk")
                        .body(Buffer().write(html.toByteArray(gbk)))
                        .build()
                }
            }

            val settingsRepo = FakeSettingsRepository(AppSettings(forumServer = baseUrl))
            val account = SavedAccount(uid = "10000", username = "HiUser", passwordMd5 = "0".repeat(32), lastLoginAt = 100L)
            val authRepo = StaticAuthRepository(account)
            val gateway = SiteAccessGateway(okHttp, ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
            val forumHttp = ForumHttpClient(gateway, settingsRepo, authRepo)
            val detailRepo = DefaultThreadDetailRepository(
                forumHttpClient = forumHttp,
                authRepository = authRepo,
                settingsRepository = settingsRepo,
                blacklistRepository = EmptyBlacklistRepository(),
                browseHistoryDao = database.browseHistoryDao(),
                readingPositionDao = database.readingPositionDao(),
                notifyRepository = FakeNotifyRepository(),
            )
            val vm = ThreadDetailViewModel(detailRepo, gateway, authRepo, null, settingsRepo)
            var touchSlop = 0f

            setContent {
                touchSlop = LocalViewConfiguration.current.touchSlop
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                        ThreadDetailPane(
                            args = ThreadNavArgs(tid = "3307", title = "自动加载上限 MockWebServer 验收"),
                            chromeSpec = DetailChromeSpec(showBack = true),
                            onBack = {},
                            onOpenLogin = {},
                            viewModel = vm,
                        )
                    }
                }
            }

            awaitWallCondition(5_000L, { "state=${vm.uiState.value} reqs=$requestedTargets" }) {
                vm.uiState.value.floors.size == 16 && !vm.uiState.value.isLoading
            }
            val initialRequests = requestedTargets.count { it.contains("viewthread.php") }
            assertEquals("首屏应仅发起 1 次 viewthread 请求", 1, initialRequests)

            // 一次手势向下滚 ~1000dp 到第 1 页末尾（同时触发工具条隐藏与第 2 页预取，但不越过第 2 页预取阈值）
            val stepPx = with(density) { 200.dp.toPx() }
            onRoot().performTouchInput {
                down(Offset(center.x, bottom * 0.8f))
                moveBy(Offset(0f, -touchSlop))
                repeat(5) {
                    moveBy(Offset(0f, -stepPx))
                }
                advanceEventTime(200L)
                moveBy(Offset.Zero)
                up()
            }
            awaitWallCondition(5_000L, { "lastLoaded=${vm.uiState.value.lastLoadedPage} reqs=$requestedTargets" }) {
                vm.uiState.value.lastLoadedPage >= 2 && !vm.uiState.value.isAppending
            }
            waitForIdle()

            // 再做两轮小幅上滚显栏 + 下滚隐栏，验证纯隐显往返绝不触发第 3 页请求
            val togglePx = with(density) { 120.dp.toPx() }
            repeat(2) {
                onRoot().performTouchInput {
                    down(center)
                    moveBy(Offset(0f, touchSlop))
                    moveBy(Offset(0f, togglePx))
                    advanceEventTime(150L)
                    moveBy(Offset.Zero)
                    up()
                }
                waitForIdle()
                onRoot().performTouchInput {
                    down(center)
                    moveBy(Offset(0f, -touchSlop))
                    moveBy(Offset(0f, -togglePx))
                    advanceEventTime(150L)
                    moveBy(Offset.Zero)
                    up()
                }
                waitForIdle()
            }

            val viewThreadRequests = requestedTargets.filter { it.contains("viewthread.php") }
            val nextPageRequests = viewThreadRequests.drop(1)
            assertEquals(
                "单次向下滚动到页尾的手势中，下一页请求数应严格为 1 批（改动前相同，不因隐显额外触发），实际：$viewThreadRequests",
                1,
                nextPageRequests.size,
            )
            assertTrue("唯一追加请求应为 page=2：$nextPageRequests", nextPageRequests.single().contains("page=2"))
        } finally {
            repoScope.cancel()
            database.close()
            okHttp.dispatcher.cancelAll()
            okHttp.dispatcher.executorService.shutdownNow()
            okHttp.connectionPool.evictAll()
            server.close()
        }
    }

    // ---- 规格 5：三栏右栏生效 + HiTheme.isReducedMotion 不跟手按方向直接显隐 ----

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun spec5_threePaneRightPane_toolbarAutoHidesAndShowsOnScroll() = withAnimatorDurationScale(1f) {
        val harness = MultiPaneTestHarness(richSampleContent = false)
        harness.hostViewModel.openThread(ThreadNavArgs(tid = "3308", title = "三栏右栏随滚隐显验收", fid = 2))
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            harness.RenderRoot()
        }
        waitForIdle()

        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val toolbarNode = findToolbarGlassNode()
        val baseTop = toolbarNode.positionInRoot.y
        val rightPaneCenterX = toolbarNode.boundsInRoot.center.x
        val midY = rootBottom * 0.5f
        val scroll200Px = with(density) { 200.dp.toPx() }
        val scroll40Px = with(density) { 40.dp.toPx() }

        // 三栏右栏向下滚动 200dp -> 右栏工具条隐藏
        onRoot().performTouchInput {
            down(Offset(rightPaneCenterX, midY))
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertTrue("三栏右栏下滚 200dp 后工具条应完全隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)

        // 向上滚动 40dp 后松手 -> 恢复可见
        onRoot().performTouchInput {
            down(Offset(rightPaneCenterX, midY))
            moveBy(Offset(0f, touchSlop))
            moveBy(Offset(0f, scroll40Px))
            advanceEventTime(200L)
            moveBy(Offset.Zero)
            up()
        }
        waitForIdle()
        assertEquals("三栏右栏上滚 40dp 松手后工具条应恢复完全可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun spec5_reducedMotion_snapsDirectlyByDirectionWithoutScrubbing() = withAnimatorDurationScale(0f) {
        val repo = AutoHideFakeRepository(floorsPerPage = 25, totalPages = 1)
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        var touchSlop = 0f

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    ThreadDetailPane(
                        args = ThreadNavArgs(tid = "3309", title = "减动效按方向直接显隐验收"),
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = {},
                        onOpenLogin = {},
                        viewModel = vm,
                    )
                }
            }
        }
        waitForIdle()

        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val baseTop = findToolbarGlassNode().positionInRoot.y
        val shadowClearancePx = with(density) { HiGlassTokens.FloatingShadowElevation.roundToPx() }
        val expectedHiddenTop = rootBottom + shadowClearancePx
        val smallDragPx = with(density) { 12.dp.toPx() } // 远小于 50%（30dp）

        // 减动效下轻向下拖动 12dp（不松手）：不跟手停在半程，直接跳到完全隐藏
        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -smallDragPx))
        }
        waitForIdle()
        assertEquals(
            "减动效下向下滚动应不跟手，直接切换为完全隐藏",
            expectedHiddenTop,
            findToolbarGlassNode().positionInRoot.y,
            2f,
        )

        // 再轻向上拖动 12dp（不松手）：不跟手停在半程，直接跳回完全可见
        onRoot().performTouchInput {
            moveBy(Offset(0f, smallDragPx))
        }
        waitForIdle()
        assertEquals(
            "减动效下向上滚动应不跟手，直接切换为完全可见",
            baseTop,
            findToolbarGlassNode().positionInRoot.y,
            2f,
        )
        onRoot().performTouchInput { up() }
        waitForIdle()
    }

    // ---- 规格 6：无障碍（完全隐藏时节点不可聚焦；TalkBack 开启时常显不隐藏） ----

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun spec6_accessibility_hiddenToolbarNotFocusable_andTalkBackAlwaysVisible() = withAnimatorDurationScale(0f) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val am = context.getSystemService(AccessibilityManager::class.java)!!
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setTouchExplorationEnabled(false)

        val repo = AutoHideFakeRepository(floorsPerPage = 25, totalPages = 1)
        val favoriteRepo = RecordingFavoriteRepository()
        val vm = ThreadDetailViewModel(repo, createIdleGateway(), authRepository = null, favoriteRepository = favoriteRepo)
        var touchSlop = 0f
        var inputModeManager: InputModeManager? = null
        var focusManager: FocusManager? = null
        var replyClicks = 0
        var backClicks = 0

        setContent {
            touchSlop = LocalViewConfiguration.current.touchSlop
            inputModeManager = LocalInputModeManager.current
            focusManager = LocalFocusManager.current
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    ThreadDetailPane(
                        args = ThreadNavArgs(tid = "3310", title = "无障碍与 TalkBack 验收"),
                        chromeSpec = DetailChromeSpec(showBack = true),
                        onBack = { backClicks++ },
                        onOpenLogin = {},
                        onOpenReply = { replyClicks++ },
                        viewModel = vm,
                    )
                }
            }
        }
        waitForIdle()

        val rootBottom = onRoot().fetchSemanticsNode().boundsInRoot.bottom
        val baseTop = findToolbarGlassNode().positionInRoot.y
        val scroll200Px = with(density) { 200.dp.toPx() }

        // 1. 键盘模式下先聚焦工具条「回复」按钮，再下滚完全隐藏 -> 焦点立即释放，按 Enter 不得触发 onReplyClick
        runOnIdle { requireNotNull(inputModeManager).requestInputMode(InputMode.Keyboard) }
        waitForIdle()
        onNodeWithText("回复").requestFocus()
        waitForIdle()
        onNodeWithText("回复").assertIsFocused()

        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertTrue("下滚 200dp 后工具条应完全隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)
        assertEquals("工具条完全隐藏时「回复」节点不得留在无障碍语义树", 0, onAllNodesWithText("回复").fetchSemanticsNodes().size)
        assertEquals("工具条完全隐藏时「收藏」节点不得留在无障碍语义树", 0, onAllNodesWithContentDescription("收藏").fetchSemanticsNodes().size)
        assertEquals("工具条完全隐藏时「更多」节点不得留在无障碍语义树", 0, onAllNodesWithContentDescription("更多").fetchSemanticsNodes().size)

        // 若焦点隔离失效、焦点停留在被 clearAndSetSemantics 遮蔽的离屏「回复」按钮上，此处 Enter 会直接触发 replyClicks++
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals("工具条完全隐藏后立即按 Enter 不得触发回复回调", 0, replyClicks)
        assertEquals("工具条完全隐藏后立即按 Enter 不得触发收藏回调", 0, favoriteRepo.mutationCount)
        assertEquals("工具条完全隐藏后立即按 Enter 不得展开跳页条", 0, onAllNodesWithText("顶楼").fetchSemanticsNodes().size)

        // 先聚焦与工具条紧邻的可见顶栏「返回」按钮（不触发列表滚动，工具条保持完全隐藏），验证 Key.Enter 可真实激活可见按钮
        runOnIdle { requireNotNull(inputModeManager).requestInputMode(InputMode.Keyboard) }
        onNodeWithContentDescription("返回").requestFocus()
        waitForIdle()
        onNodeWithContentDescription("返回").assertIsFocused()
        assertTrue("聚焦可见顶栏「返回」时工具条仍应完全隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)
        val backClicksBefore = backClicks
        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals("Key.Enter 应真实激活聚焦中的可见「返回」按钮（证明按键派发有效）", backClicksBefore + 1, backClicks)

        // 聚焦可视区最底端楼层作者按钮（视觉上紧邻隐藏中的底部工具条上方），再单步 moveFocus(Next)：
        // 若无焦点隔离，焦点会直接落入下方被 clearAndSetSemantics 隐藏的工具条（focused 为空且按 Enter 触发隐藏工具条回调）
        val bottomVisibleAuthor = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .fetchSemanticsNodes()
            .filter { it.boundsInRoot.height > 0f && it.boundsInRoot.top > baseTop * 0.4f && it.boundsInRoot.bottom < rootBottom - 1f }
            .maxBy { it.boundsInRoot.bottom }
        val bottomAuthorText = bottomVisibleAuthor.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
        assertTrue("应找到可视区底端可聚焦楼层作者按钮", !bottomAuthorText.isNullOrBlank())
        runOnIdle { requireNotNull(inputModeManager).requestInputMode(InputMode.Keyboard) }
        onNodeWithText(bottomAuthorText!!).requestFocus()
        waitForIdle()
        assertTrue("聚焦可视区底端楼层时工具条仍应完全隐藏", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)

        for (step in 1..4) {
            runOnIdle {
                requireNotNull(inputModeManager).requestInputMode(InputMode.Keyboard)
                requireNotNull(focusManager).moveFocus(FocusDirection.Next)
            }
            waitForIdle()
            val focusedAfterMove = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes()
            assertTrue(
                "底端单步 moveFocus(Next) #$step 必须落在可见语义节点上（为空说明焦点落入了被 clearAndSetSemantics 隐藏的工具条子树）",
                focusedAfterMove.isNotEmpty(),
            )
            assertTrue(
                "底端单步 moveFocus(Next) #$step 的聚焦节点必须位于屏幕可见区内，实际=${focusedAfterMove.map { it.boundsInRoot }}",
                focusedAfterMove.all { it.boundsInRoot.height > 0f && it.positionInRoot.y < rootBottom - 1f },
            )
            onRoot().performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals("底端单步 moveFocus(Next) #$step 按 Enter 不得触发隐藏工具条「回复」", 0, replyClicks)
            assertEquals("底端单步 moveFocus(Next) #$step 按 Enter 不得触发隐藏工具条「收藏」", 0, favoriteRepo.mutationCount)
            assertEquals("底端单步 moveFocus(Next) #$step 按 Enter 不得展开隐藏工具条「跳页条」", 0, onAllNodesWithText("顶楼").fetchSemanticsNodes().size)
            assertEquals("底端单步 moveFocus(Next) #$step 按 Enter 不得展开隐藏工具条「更多」菜单", 0, onAllNodesWithText("复制链接").fetchSemanticsNodes().size)
        }

        // 若单步聚焦楼层引起 LazyColumn BringIntoView 轻滚露出工具条，先重新下滚 200dp 再验证 TalkBack 立即恢复可见
        if (findToolbarGlassNode().positionInRoot.y < rootBottom - 1f) {
            onRoot().performTouchInput {
                down(center)
                moveBy(Offset(0f, -touchSlop))
                moveBy(Offset(0f, -scroll200Px))
                advanceEventTime(200L)
                up()
            }
            waitForIdle()
            assertTrue("重新下滚 200dp 后工具条应处于完全隐藏态", findToolbarGlassNode().positionInRoot.y >= rootBottom - 1f)
        }

        // 2. 开启 TalkBack（TouchExplorationEnabled）-> 工具条立即常显且向下滚动 200dp 不再隐藏
        runOnUiThread { shadowAm.setTouchExplorationEnabled(true) }
        waitForIdle()
        assertEquals("开启 TalkBack 后隐藏中的工具条应立即恢复可见", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)
        onNodeWithText("回复").assertIsDisplayed()

        onRoot().performTouchInput {
            down(center)
            moveBy(Offset(0f, -touchSlop))
            moveBy(Offset(0f, -scroll200Px))
            advanceEventTime(200L)
            up()
        }
        waitForIdle()
        assertEquals("TalkBack 开启时向下滚动工具条必须常显不隐藏", baseTop, findToolbarGlassNode().positionInRoot.y, 2f)
        onNodeWithText("回复").assertIsDisplayed()

        shadowAm.setTouchExplorationEnabled(false)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun spec6_hiddenToolbarSingleStepFocusCycle_skipsAllFourHiddenButtonsAndNeverActivates() = withAnimatorDurationScale(0f) {
        var controllerRef: ScrollHideBarController? = null
        var inputModeManager: InputModeManager? = null
        var focusManager: FocusManager? = null
        var topClicks = 0
        var midClicks = 0
        var replyClicks = 0
        var jumpExpands = 0
        var favoriteClicks = 0
        var moreOpens = 0
        var jumpExpanded by mutableStateOf(false)

        setContent {
            inputModeManager = LocalInputModeManager.current
            focusManager = LocalFocusManager.current
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    val glassState = rememberHiGlassState()
                    val controller = rememberScrollHideBarController(key = "focus-cycle", snapByDirectionOnReducedMotion = true)
                    SideEffect { controller.syncMaxOffset(200f) }
                    controllerRef = controller
                    Box(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().height(48.dp).clickable(role = Role.Button) { topClicks++ }) {
                                Text("可见顶部按钮")
                            }
                            Box(Modifier.fillMaxWidth().height(48.dp).clickable(role = Role.Button) { midClicks++ }) {
                                Text("可见中部按钮")
                            }
                        }
                        ThreadBottomToolbar(
                            page = 1,
                            lastPage = 3,
                            isFavorited = false,
                            isAttention = false,
                            glassState = glassState,
                            suppressBottomGlass = false,
                            isJumpBarExpanded = jumpExpanded,
                            onExpandedChange = {
                                if (it) jumpExpands++
                                jumpExpanded = it
                            },
                            onReplyClick = { replyClicks++ },
                            onJumpToPage = {},
                            onToggleFavorite = { favoriteClicks++ },
                            onRefreshClick = {},
                            onToggleAttention = {},
                            onCopyLinkClick = {},
                            onOpenInBrowserClick = {},
                            onShareClick = {},
                            scrollController = controller,
                            onMoreMenuExpandedChange = { if (it) moreOpens++ },
                        )
                    }
                }
            }
        }
        waitForIdle()

        val controller = requireNotNull(controllerRef)
        // 先聚焦「回复」，再完全隐藏工具条 -> 焦点立即释放，按 Enter 不触发 onReplyClick
        runOnIdle { requireNotNull(inputModeManager).requestInputMode(InputMode.Keyboard) }
        onNodeWithText("回复").requestFocus()
        waitForIdle()
        onNodeWithText("回复").assertIsFocused()

        runOnIdle { controller.hideImmediate() }
        waitForIdle()
        assertTrue("工具条应处于完全隐藏态", controller.isFullyHidden)

        onRoot().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        assertEquals("隐藏后立即按 Enter 不得触发 onReplyClick", 0, replyClicks)

        // 逐次单步 moveFocus(Next) 完整循环 10 步：工具条全程保持隐藏，每步焦点必须落在可见按钮上，且按键从不触发工具条 4 个回调
        for (step in 1..10) {
            runOnIdle {
                requireNotNull(inputModeManager).requestInputMode(InputMode.Keyboard)
                requireNotNull(focusManager).moveFocus(FocusDirection.Next)
            }
            waitForIdle()
            assertTrue("第 $step 步工具条应全程保持完全隐藏", controller.isFullyHidden)
            val focused = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true)).fetchSemanticsNodes()
            assertEquals(
                "第 $step 步 moveFocus(Next) 必须精准落在 1 个可见节点上（为 0 说明落入隐藏工具条黑洞），实际=$focused",
                1,
                focused.size,
            )
            val label = focused.single().config.getOrNull(SemanticsProperties.Text)?.joinToString("") ?: ""
            assertTrue("第 $step 步聚焦节点应为可见按钮，实际='$label'", label == "可见顶部按钮" || label == "可见中部按钮")

            onRoot().performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals("第 $step 步按 Enter 不得触发 onReplyClick", 0, replyClicks)
            assertEquals("第 $step 步按 Enter 不得触发 onExpandedChange", 0, jumpExpands)
            assertEquals("第 $step 步按 Enter 不得触发 onToggleFavorite", 0, favoriteClicks)
            assertEquals("第 $step 步按 Enter 不得触发更多菜单", 0, moreOpens)
        }
        assertTrue("单步遍历应多轮经过并激活「可见顶部按钮」，实际 topClicks=$topClicks", topClicks >= 2)
        assertTrue("单步遍历应多轮经过并激活「可见中部按钮」，实际 midClicks=$midClicks", midClicks >= 2)
    }

    // ---- Helpers ----

    private fun ComposeUiTest.lastGlassIndex(): Int =
        onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true).fetchSemanticsNodes().lastIndex

    private fun ComposeUiTest.findToolbarGlassNode(): SemanticsNode =
        onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .last()

    private fun ComposeUiTest.findSnackbarContainerNode(): SemanticsNode =
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion), useUnmergedTree = true)
            .fetchSemanticsNode()

    private fun ComposeUiTest.awaitWallCondition(
        timeoutMs: Long,
        failureDetail: () -> String,
        predicate: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            waitForIdle()
            if (predicate()) return
            Thread.sleep(15L)
        }
        waitForIdle()
        if (!predicate()) throw AssertionError("Condition timed out after ${timeoutMs}ms: ${failureDetail()}")
    }

    private fun createIdleGateway() = SiteAccessGateway(
        client = OkHttpClient(),
        detector = ChallengeDetector(),
        solver = ChallengeSolver { SolveResult.Cancelled },
    )

    private fun buildGbkMultiPageHtml(tid: String, page: Int, totalPages: Int, floorsPerPage: Int): String = buildString {
        append("<html><body><div id=\"wrap\">")
        append("<div id=\"umenu\"><cite><a href=\"space.php?uid=10000\">HiUser</a></cite><a href=\"logging.php?action=logout&amp;formhash=aabbccdd\">退出</a></div>")
        append("<div id=\"nav\"><a href=\"index.php\">HiPDA</a> &raquo; <a href=\"forumdisplay.php?fid=2\">Discovery</a> &raquo; 自动加载上限验收</div>")
        append("<div class=\"forumcontrol\"><div class=\"pages\">")
        for (p in 1..totalPages) {
            if (p == page) append("<strong>$p</strong>") else append("<a href=\"viewthread.php?tid=$tid&amp;page=$p\">$p</a>")
        }
        append("</div></div><div id=\"postlist\">")
        for (idx in 1..floorsPerPage) {
            val floor = (page - 1) * floorsPerPage + idx
            val pid = "${page}${idx.toString().padStart(3, '0')}"
            append("<div id=\"post_$pid\"><table><tbody><tr>")
            append("<td class=\"postauthor\"><div class=\"postinfo\"><a href=\"space.php?uid=${1000 + idx}\">坛友$floor</a></div></td>")
            append("<td class=\"postcontent\"><div class=\"postinfo\"><strong><a><em>$floor</em></a></strong>")
            append("<div class=\"posterinfo\"><div class=\"authorinfo\"><em>发表于 2026-12-02 10:${(idx % 60).toString().padStart(2, '0')}</em></div></div></div>")
            append("<div class=\"defaultpost\"><div class=\"postmessage\"><div class=\"t_msgfontfix\"><table><tbody><tr><td class=\"t_msgfont\">")
            append("第 $page 页第 $floor 楼正文内容：用于离线验证滚动隐藏工具条时不会触发多余的下一页自动加载请求。")
            append("</td></tr></tbody></table></div></div></div></td></tr></tbody></table></div>")
        }
        append("</div></div></body></html>")
    }

    private class AutoHideFakeRepository(
        private val floorsPerPage: Int,
        private val totalPages: Int,
    ) : ThreadDetailRepository {
        val gateForPage = mutableMapOf<Int, CompletableDeferred<Unit>>()
        val errorForPage = mutableMapOf<Int, ThreadDetailError>()

        override suspend fun loadPage(
            tid: String,
            page: Int,
            filter: ThreadDetailFilter,
            recordHistory: Boolean,
            forumName: String?,
            priority: AccessPriority,
        ): ThreadDetailLoadResult {
            gateForPage[page]?.await()
            errorForPage[page]?.let { return it }
            val safePage = page.coerceIn(1, totalPages)
            val allFloors = (1..floorsPerPage).map { idx ->
                val floorNum = (safePage - 1) * floorsPerPage + idx
                PostFloor(
                    postId = "p_${safePage}_$idx",
                    floor = floorNum,
                    page = safePage,
                    uid = if (idx == 1) "1001" else "${1000 + idx}",
                    author = if (idx == 1) "楼主" else "坛友$floorNum",
                    avatarUrl = null,
                    timePost = "2026-12-02 10:${(idx % 60).toString().padStart(2, '0')}",
                    isWarned = false,
                    postStatus = null,
                    signature = null,
                    poll = null,
                    blocks = listOf(
                        ContentBlock.Text(
                            listOf(
                                InlineSpan.Plain(
                                    "第 $safePage 页第 $floorNum 楼正文内容：测试长帖滚动隐藏底部工具条与吸附回弹，包含足够高度确保列表可顺滑滚动多屏。",
                                ),
                            ),
                        ),
                    ),
                )
            }
            val filtered = if (filter is ThreadDetailFilter.AuthorOnly) allFloors.filter { it.uid == "1001" } else allFloors
            return ThreadDetailLoadResult.Success(
                page = ThreadDetailPage(
                    tid = tid,
                    fid = 2,
                    title = "工具条随滚隐显测试",
                    page = safePage,
                    lastPage = if (filter is ThreadDetailFilter.All) totalPages else 1,
                    floors = filtered,
                    postsPerPageEstimate = floorsPerPage,
                    meta = DiscuzPageMeta(DiscuzSessionInfo(true, "1001", "楼主"), "fh_u33", null, PromptCounts()),
                    hasPostList = true,
                ),
                filter = if (filter is ThreadDetailFilter.AuthorOnly) ThreadDetailFilter.AuthorOnly("1001") else filter,
                threadAuthorId = "1001",
            )
        }

        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid, totalPages, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid ?: "3301", 1, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
        override suspend fun saveReadingPosition(
            tid: String, page: Int, pid: String, offsetPx: Int,
            filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?,
        ) = Unit

        override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
            floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) } }

        override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)
        override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<ThreadDetailFloorItem> =
            floors.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) }

        override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<PostFloor> = floors
        override suspend fun submitPollVote(
            fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority,
        ): PollVoteResult = throw UnsupportedOperationException()
    }

    private class StaticAuthRepository(account: SavedAccount) : AuthRepository {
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

    private class RecordingFavoriteRepository : FavoriteRepository {
        var mutationCount: Int = 0
        override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override fun isFavorite(tid: String): Boolean = false
        override fun isAttention(tid: String): Boolean = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult =
            throw UnsupportedOperationException()
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult =
            FavoriteSyncResult.Success(kind, emptySet(), 1, 1, 0L)
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult {
            mutationCount++
            return FavoriteMutationResult.Success(kind, tid, "ok")
        }
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult {
            mutationCount++
            return FavoriteMutationResult.Success(kind, tid, "ok")
        }
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult {
            mutationCount++
            return FavoriteMutationResult.Success(kind, tid, "ok")
        }
    }

    private class EmptyBlacklistRepository : BlacklistRepository {
        private val blocked = MutableStateFlow(emptySet<String>())
        override val blockedUsernames: StateFlow<Set<String>> = blocked.asStateFlow()
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null).asStateFlow()
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) =
            BlacklistSyncResult.Success(BlacklistSnapshot(usernames = emptySet()), true)
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority) =
            BlacklistMutationResult.Success(username, emptySet())
    }
}
