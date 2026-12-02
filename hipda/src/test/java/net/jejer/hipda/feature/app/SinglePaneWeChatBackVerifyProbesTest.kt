package net.jejer.hipda.feature.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.provider.Settings
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.favorite.FavoriteError
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.BrowseHistoryDao
import net.jejer.hipda.data.local.BrowseHistoryEntity
import net.jejer.hipda.data.local.DraftEntity
import net.jejer.hipda.data.local.DraftKey
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.message.MessageResult
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.message.NotifyFeed
import net.jejer.hipda.data.message.NotifyRepository
import net.jejer.hipda.data.message.NotificationPollResult
import net.jejer.hipda.data.message.SmsClearOutcome
import net.jejer.hipda.data.message.SmsRepository
import net.jejer.hipda.data.message.SmsSendOutcome
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.post.ImageUploadInput
import net.jejer.hipda.data.post.ImageUploadProgress
import net.jejer.hipda.data.post.ImageUploadRepository
import net.jejer.hipda.data.post.PostRepository
import net.jejer.hipda.data.post.PostSubmitRequest
import net.jejer.hipda.data.post.PostSubmitResult
import net.jejer.hipda.data.post.PrePostRequest
import net.jejer.hipda.data.post.PrePostResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSnapshot
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.common.ForumListSource
import net.jejer.hipda.feature.compose.FullEditorRequestBus
import net.jejer.hipda.feature.compose.FullEditorViewModel
import net.jejer.hipda.feature.compose.QuickReplyViewModel
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.imageviewer.ImageViewerMediaActions
import net.jejer.hipda.feature.imageviewer.ImageViewerRendererImpl
import net.jejer.hipda.feature.imageviewer.OriginalDownloadState
import net.jejer.hipda.feature.imageviewer.OriginalImageDownloader
import net.jejer.hipda.feature.messages.MessagesPaneRendererImpl
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.parser.message.SmsDetailPage
import net.jejer.hipda.parser.message.SmsListPage
import net.jejer.hipda.parser.message.SmsMessageItem
import net.jejer.hipda.parser.post.PrePostInfo
import net.jejer.hipda.parser.search.SearchItem
import net.jejer.hipda.parser.search.SearchPage
import net.jejer.hipda.parser.simplelist.FavoritesListPage
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.parser.user.UserProfile
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * V-U34 独立探针套件：
 * 全程挂载真实 `NextAppRoot` + `HiAdaptiveShell` + `MultiPaneReadingContainer` + 真实业务页面，
 * 从外显几何坐标、像素阴影/暗层、状态栈、滚动保持、打断连点与反例逐项验证。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SinglePaneWeChatBackVerifyProbesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val appContext: Context
        get() = ApplicationProvider.getApplicationContext()

    @After
    fun resetSystemAnimatorScale() {
        Settings.Global.putFloat(appContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    // -------------------------------------------------------------------------
    // 1. 单栏四大二级页：右滑 50% 跟手（顶页 0.5w 缩放 1、下层 -w/6 + 暗层/投影）、30% 慢松回 0、过阈值出栈 1 层
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1a_threadDetail_swipeBack_halfHold_slowCancel_and_commit() {
        val harness = RealChainHarness()
        harness.mount(composeRule, DpSize(411.dp, 891.dp))

        val contentTag = HiShellTestTags.ContentContainer
        val restForumBmp = composeRule.onNodeWithTag(contentTag).captureToImage().asAndroidBitmap()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()

        // 50% 右滑未松手：逐帧测量顶页 ≈ 0.5w 且缩放 1、下层页 ≈ -w/6
        val widthPx = composeRule.containerSizePx().width.toFloat()
        val slop = harness.touchSlopPx
        val downX = widthPx * 0.22f
        val midY = 500f

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.50f, midY))
        }
        composeRule.pumpFrames(2)

        val topAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true))
        val underlayAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002"))
        assertEquals("顶页 50% 进度应位于 0.5w", widthPx * 0.50f, topAt50.leftPx, 4f)
        assertEquals("顶页横向缩放应恒为 1", 1f, topAt50.scaleX, 0.005f)
        assertEquals("顶页纵向缩放应恒为 1", 1f, topAt50.scaleY, 0.005f)
        assertEquals("下层页 50% 进度应位于 -w/6", -widthPx / 6f, underlayAt50.leftPx, 4f)
        assertEquals("下层页缩放应恒为 1", 1f, underlayAt50.scaleX, 0.005f)
        assertEquals("未松手不应出栈", "1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 跟手回到 30% 并确认无跳跃
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
        }
        composeRule.pumpFrames(1)
        val topAt30 = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true))
        val underlayAt30 = composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002"))
        assertEquals("回退至 30% 顶页应跟手至 0.3w", widthPx * 0.30f, topAt30.leftPx, 4f)
        assertEquals("回退至 30% 下层页应跟手至 -0.7w/3", -widthPx * 0.70f / 3f, underlayAt30.leftPx, 4f)

        // 30% 慢松手（保持零速度停留后抬起）：弹回 0 且无残留
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            advanceEventTime(200L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.pumpFrames(2)
        val cancelMid = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true))
        assertTrue("30% 慢松弹回中间帧应处于 (0, 0.3w)，实际=${cancelMid.leftPx}", cancelMid.leftPx > 0f && cancelMid.leftPx < widthPx * 0.30f)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("30% 慢松不应关闭帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        val settledTop = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true))
        assertEquals("弹回结束后顶页位移应归零无残留", 0f, settledTop.leftPx, 0.5f)
        assertTrue("弹回结束后下层论坛列表必须已卸载无两层残留", composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isEmpty())

        // 50% 持手像素检查：下层暗层压暗 + 8dp 左缘投影
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.50f, midY))
        }
        composeRule.pumpFrames(2)
        val halfBmp = composeRule.onNodeWithTag(contentTag).captureToImage().asAndroidBitmap()
        // 暴露区均值亮度比原静止论坛对应偏移处更暗（0.125 黑色暗层），且 8dp 投影内相对投影外进一步变暗
        val shiftX = (widthPx / 6f).roundToInt()
        val sampleYStart = (halfBmp.height * 0.25f).roundToInt()
        val sampleYEnd = (halfBmp.height * 0.75f).roundToInt()
        val scrimZoneRatio = columnLumaRatio(halfBmp, restForumBmp, (widthPx * 0.25f).roundToInt(), shiftX, sampleYStart, sampleYEnd)
        assertTrue("50% 进度下暴露区暗层应明显压暗原页面 (ratio=$scrimZoneRatio)", scrimZoneRatio < 0.93f)

        val edgeX = (widthPx * 0.50f).roundToInt().coerceIn(30, halfBmp.width - 10)
        val shadowZoneRatio = columnLumaRatio(halfBmp, restForumBmp, edgeX - 2, shiftX, sampleYStart, sampleYEnd)
        val outerZoneRatio = columnLumaRatio(halfBmp, restForumBmp, edgeX - with(composeRule.density) { 14.dp.roundToPx() }, shiftX, sampleYStart, sampleYEnd)
        assertTrue(
            "顶页左缘 8dp 投影区($shadowZoneRatio)应比投影外($outerZoneRatio)更暗",
            shadowZoneRatio < outerZoneRatio - 0.01f,
        )

        // 过阈值（拖至 58% 慢松）完成：恰好出栈 1 层回到论坛列表
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.58f, midY))
            advanceEventTime(200L)
            moveTo(Offset(downX + widthPx * 0.58f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.pumpFrames(2)
        val commitMid = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true))
        assertTrue("过阈值松手退场中间帧位移应在 (0.58w, w)，实际=${commitMid.leftPx}", commitMid.leftPx > widthPx * 0.58f && commitMid.leftPx < widthPx)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull("过阈值后应出栈恰好 1 层", harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        val settledForum = composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002"))
        assertEquals("回到论坛后位置应归零", 0f, settledForum.leftPx, 0.5f)
        assertTrue("退场帖子详情节点应完全卸载", composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1b_userProfile_swipeBack_halfHold_slowCancel_and_popsOnlyOneLayer() {
        val harness = RealChainHarness()
        harness.mount(composeRule, DpSize(411.dp, 891.dp))

        // 列表 -> 帖子 1001 -> 点击 1 楼作者进入真实用户资料页
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true).assertIsDisplayed()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        val contentTag = HiShellTestTags.ContentContainer
        val widthPx = composeRule.containerSizePx().width.toFloat()
        val slop = harness.touchSlopPx
        val downX = widthPx * 0.20f
        val midY = 500f

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.50f, midY))
        }
        composeRule.pumpFrames(2)

        val profileAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true))
        val detailAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true))
        assertEquals("资料页 50% 进度应位于 0.5w", widthPx * 0.50f, profileAt50.leftPx, 4f)
        assertEquals("资料页缩放应恒为 1", 1f, profileAt50.scaleX, 0.005f)
        assertEquals("下层帖子详情 50% 进度应位于 -w/6", -widthPx / 6f, detailAt50.leftPx, 4f)

        // 30% 慢松回 0
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("30% 慢松后资料页仍在栈顶", 1, harness.hostViewModel.state.value.detailDrilldownStack.size)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true)).leftPx, 0.5f)
        assertTrue("回弹后下层帖子正文应卸载", composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // 过阈值松手：只出栈资料页（1 层），底层帖子 1001 仍保留
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.60f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertTrue("资料页应出栈", harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("必须恰好出栈 1 层，底层帖子 1001 仍在", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("这是用户 1 的真实资料页签名", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1c_smsConversation_swipeBack_halfHold_slowCancel_and_commit() {
        val harness = RealChainHarness()
        harness.mount(composeRule, DpSize(411.dp, 891.dp))

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("对话好友42").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("短消息对话正文42").assertIsDisplayed()
        assertEquals("42", harness.hostViewModel.state.value.selectedSmsConversation?.uid)

        val contentTag = HiShellTestTags.ContentContainer
        val widthPx = composeRule.containerSizePx().width.toFloat()
        val slop = harness.touchSlopPx
        val downX = widthPx * 0.20f
        val midY = 500f

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.50f, midY))
        }
        composeRule.pumpFrames(2)

        val smsAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("短消息对话正文42"))
        val listAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("会话列表摘要42"))
        assertEquals("短消息对话 50% 应位于 0.5w", widthPx * 0.50f, smsAt50.leftPx, 4f)
        assertEquals("短消息对话缩放应恒为 1", 1f, smsAt50.scaleX, 0.005f)
        assertEquals("下层短消息列表 50% 应位于 -w/6", -widthPx / 6f, listAt50.leftPx, 4f)

        // 30% 慢松回 0
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("42", harness.hostViewModel.state.value.selectedSmsConversation?.uid)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("短消息对话正文42")).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("会话列表摘要42").fetchSemanticsNodes().isEmpty())

        // 过阈值完成
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.58f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedSmsConversation)
        assertEquals(ShellDestination.Messages, harness.hostViewModel.state.value.selectedDestination)
        composeRule.onNodeWithText("会话列表摘要42").assertIsDisplayed()
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("会话列表摘要42")).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("短消息对话正文42").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe1d_settingsSubpage_swipeBack_halfHold_slowCancel_and_popsToSettingsGroups() {
        val harness = RealChainHarness()
        harness.mount(composeRule, DpSize(411.dp, 891.dp))

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("设置").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("外观与阅读").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("跟随系统").assertIsDisplayed()
        assertTrue(harness.hostViewModel.state.value.isSettingsDetailOpen)

        val contentTag = HiShellTestTags.ContentContainer
        val widthPx = composeRule.containerSizePx().width.toFloat()
        val slop = harness.touchSlopPx
        val downX = widthPx * 0.20f
        val midY = 500f

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.50f, midY))
        }
        composeRule.pumpFrames(2)

        val detailAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("跟随系统"))
        val groupsAt50 = composeRule.measurePageLayer(composeRule.onNodeWithText("通知与免打扰"))
        assertEquals("设置子页 50% 应位于 0.5w", widthPx * 0.50f, detailAt50.leftPx, 4f)
        assertEquals("设置子页缩放应恒为 1", 1f, detailAt50.scaleX, 0.005f)
        assertEquals("设置分组页 50% 应位于 -w/6", -widthPx / 6f, groupsAt50.leftPx, 4f)

        // 30% 慢松回 0
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            moveTo(Offset(downX + widthPx * 0.30f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertTrue(harness.hostViewModel.state.value.isSettingsDetailOpen)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("跟随系统")).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("通知与免打扰").fetchSemanticsNodes().isEmpty())

        // 过阈值完成：仅退出设置子页，回到设置分组页（不直接跳回我的总菜单）
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(downX, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, midY))
            advanceEventTime(16L)
            moveTo(Offset(downX + widthPx * 0.58f, midY))
            advanceEventTime(200L)
            up()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertFalse(harness.hostViewModel.state.value.isSettingsDetailOpen)
        assertEquals(ShellSidebarEntry.Settings, harness.hostViewModel.state.value.activeMineSubPage)
        composeRule.onNodeWithText("通知与免打扰").assertIsDisplayed()
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("通知与免打扰")).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("跟随系统").fetchSemanticsNodes().isEmpty())
    }

    // -------------------------------------------------------------------------
    // 2. 系统返回键、顶栏返回按钮、进入二级页：均存在有效中间帧位移，不再硬切
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2_enter_systemBack_and_topBarBack_allHaveExpectedIntermediateFrames() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))
        val widthPx = composeRule.containerSizePx().width.toFloat()

        // A. 进入二级页（列表 -> 帖子 1001）：新页在 (0, w)、下层页在 (-w/3, 0)
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        val enterMidTop = mutableListOf<Float>()
        val enterMidUnder = mutableListOf<Float>()
        repeat(8) {
            composeRule.pumpFrames(1)
            val topNodes = composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes()
            val underNodes = composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes()
            if (topNodes.isNotEmpty() && underNodes.isNotEmpty()) {
                val t = composeRule.measurePageLayer(topNodes.first())
                val u = composeRule.measurePageLayer(underNodes.first())
                if (t.leftPx > 1f && t.leftPx < widthPx - 1f) {
                    enterMidTop += t.leftPx
                    enterMidUnder += u.leftPx
                    assertEquals(1f, t.scaleX, 0.005f)
                    assertTrue("进入中间帧下层页应在 (-w/3, 0)，实际=${u.leftPx}", u.leftPx > -widthPx / 3f - 1f && u.leftPx < 0f)
                }
            }
        }
        assertTrue("进入帖子页必须出现中间帧位移 (0, w)", enterMidTop.isNotEmpty())
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)

        // A2. 进入二级页（帖子 1001 -> 资料页）：新页在 (0, w)、下层页在 (-w/3, 0)
        composeRule.mainClock.autoAdvance = false
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        val enterProfileTop = mutableListOf<Float>()
        repeat(8) {
            composeRule.pumpFrames(1)
            val topNodes = composeRule.onAllNodesWithText("这是用户 1 的真实资料页签名", substring = true).fetchSemanticsNodes()
            val underNodes = composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes()
            if (topNodes.isNotEmpty() && underNodes.isNotEmpty()) {
                val t = composeRule.measurePageLayer(topNodes.first())
                val u = composeRule.measurePageLayer(underNodes.first())
                if (t.leftPx > 1f && t.leftPx < widthPx - 1f) {
                    enterProfileTop += t.leftPx
                    assertTrue(u.leftPx > -widthPx / 3f - 1f && u.leftPx < 0f)
                }
            }
        }
        assertTrue("进入资料页必须出现中间帧位移 (0, w)", enterProfileTop.isNotEmpty())
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.waitForIdle()

        // B. 系统返回键（帖子 1001 -> 列表）：顶页在 (0, w)
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        val sysBackMidTop = mutableListOf<Float>()
        repeat(8) {
            composeRule.pumpFrames(1)
            val topNodes = composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes()
            if (topNodes.isNotEmpty()) {
                val t = composeRule.measurePageLayer(topNodes.first())
                if (t.leftPx > 1f && t.leftPx < widthPx - 1f) {
                    sysBackMidTop += t.leftPx
                    assertEquals(1f, t.scaleX, 0.005f)
                }
            }
        }
        assertTrue("系统返回键必须出现顶页中间帧位移 (0, w)", sysBackMidTop.isNotEmpty())
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertTrue(composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // C. 顶栏返回按钮（进入帖子 1002 -> 资料页 -> 点击顶栏返回按钮）
        composeRule.onNodeWithText("测试帖子标题 1002").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true).assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("返回").performClick()
        val topBarBackMid = mutableListOf<Float>()
        repeat(8) {
            composeRule.pumpFrames(1)
            val profileNodes = composeRule.onAllNodesWithText("这是用户 1 的真实资料页签名", substring = true).fetchSemanticsNodes()
            if (profileNodes.isNotEmpty()) {
                val p = composeRule.measurePageLayer(profileNodes.first())
                if (p.leftPx > 1f && p.leftPx < widthPx - 1f) {
                    topBarBackMid += p.leftPx
                    assertEquals(1f, p.scaleX, 0.005f)
                }
            }
        }
        assertTrue("资料页顶栏返回按钮必须出现顶页中间帧位移 (0, w)", topBarBackMid.isNotEmpty())
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        assertEquals("1002", harness.hostViewModel.state.value.selectedThread?.tid)

        // D. 帖子详情顶栏返回按钮回到列表
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("返回").performClick()
        val detailTopBarBackMid = mutableListOf<Float>()
        repeat(8) {
            composeRule.pumpFrames(1)
            val detailNodes = composeRule.onAllNodesWithText("帖子 1002 第 1 楼正文内容", substring = true).fetchSemanticsNodes()
            if (detailNodes.isNotEmpty()) {
                val d = composeRule.measurePageLayer(detailNodes.first())
                if (d.leftPx > 1f && d.leftPx < widthPx - 1f) detailTopBarBackMid += d.leftPx
            }
        }
        assertTrue("帖子详情顶栏返回按钮必须出现中间帧位移 (0, w)", detailTopBarBackMid.isNotEmpty())
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1002").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe2b_smsAndSettings_enter_systemBack_and_topBarBack_allAnimateWithoutHardCut() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))
        val widthPx = composeRule.containerSizePx().width.toFloat()

        // 短消息对话：进入 + 系统返回 + 再进入 + 顶栏返回
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Messages)).performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("对话好友42").performClick()
        composeRule.assertHasMidFrame(widthPx) { composeRule.onAllNodesWithText("短消息对话正文42").fetchSemanticsNodes().firstOrNull() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.assertHasMidFrame(widthPx) { composeRule.onAllNodesWithText("短消息对话正文42").fetchSemanticsNodes().firstOrNull() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        composeRule.onNodeWithText("对话好友42").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.assertHasMidFrame(widthPx) { composeRule.onAllNodesWithText("短消息对话正文42").fetchSemanticsNodes().firstOrNull() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        // 设置子页：进入 + 系统返回 + 再进入 + 顶栏返回
        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("设置").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("外观与阅读").performClick()
        composeRule.assertHasMidFrame(widthPx) { composeRule.onAllNodesWithText("跟随系统").fetchSemanticsNodes().firstOrNull() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.assertHasMidFrame(widthPx) { composeRule.onAllNodesWithText("跟随系统").fetchSemanticsNodes().firstOrNull() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        composeRule.onNodeWithText("外观与阅读").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.assertHasMidFrame(widthPx) { composeRule.onAllNodesWithText("跟随系统").fetchSemanticsNodes().firstOrNull() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertFalse(harness.hostViewModel.state.value.isSettingsDetailOpen)
    }

    // -------------------------------------------------------------------------
    // 3. 打断与连点：退场中再按返回、进入中按返回、连续快速返回 3 次；滚动位置保持
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3a_interruptDuringExit_and_rapidThreeBacks_popsExactLayersWithoutBlankOrResidue() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))

        // 1) 退场动画中逐层打断：列表(滚到第12项) -> 帖子1013 -> 资料(uid=1) -> 站内短消息(uid=1)（共 3 层二级页）
        composeRule.onNode(hasScrollableList()).performScrollToIndex(12)
        composeRule.waitForIdle()
        val savedListOffsetTop = composeRule.onNodeWithText("测试帖子标题 1013").fetchSemanticsNode().boundsInRoot.top

        composeRule.onNodeWithText("测试帖子标题 1013").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发短消息").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("短消息对话正文1").assertIsDisplayed()
        assertEquals(2, harness.hostViewModel.state.value.detailDrilldownStack.size)

        // 退场中再按返回（间隔 2 帧）连续 3 次
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { dispatcher.onBackPressed() } // 弹出短消息
        composeRule.pumpFrames(2)
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        composeRule.runOnUiThread { dispatcher.onBackPressed() } // 退场中再返回：弹出资料页
        composeRule.pumpFrames(2)
        assertEquals(0, harness.hostViewModel.state.value.detailDrilldownStack.size)
        assertEquals("1013", harness.hostViewModel.state.value.selectedThread?.tid)

        composeRule.runOnUiThread { dispatcher.onBackPressed() } // 退场中再返回：弹出帖子详情
        composeRule.pumpFrames(2)
        assertNull(harness.hostViewModel.state.value.selectedThread)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        composeRule.onNodeWithText("测试帖子标题 1013").assertIsDisplayed()
        assertEquals("回到根列表后滚动位置应保持", savedListOffsetTop, composeRule.onNodeWithText("测试帖子标题 1013").fetchSemanticsNode().boundsInRoot.top, 2f)
        assertTrue(composeRule.onAllNodesWithText("短消息对话正文1").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("这是用户 1 的真实资料页签名", substring = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("帖子 1013 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // 2) 每隔 1 帧（16ms）连续返回 3 次：压入 3 层后连按 3 次应全部出栈回到根列表
        composeRule.onNodeWithText("测试帖子标题 1013").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发短消息").performClick()
        composeRule.waitForIdle()

        composeRule.mainClock.autoAdvance = false
        repeat(3) {
            composeRule.runOnUiThread { dispatcher.onBackPressed() }
            composeRule.pumpFrames(1)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
        composeRule.onNodeWithText("测试帖子标题 1013").assertIsDisplayed()
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1013")).leftPx, 0.5f)
        assertEquals(1, composeRule.countSinglePaneLayers(composeRule.onNodeWithText("测试帖子标题 1013")))

        // 3) 浅栈（仅 1 层二级页）连续快速返回 3 次：不得越过根页崩溃或出现空白页
        composeRule.onNodeWithText("测试帖子标题 1013").performClick()
        composeRule.waitForIdle()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.onBackPressed()
            dispatcher.onBackPressed()
            dispatcher.onBackPressed()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
        assertNull(harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1013").assertIsDisplayed()
        assertEquals("浅栈连点 3 次后列表滚动位置仍应保持", savedListOffsetTop, composeRule.onNodeWithText("测试帖子标题 1013").fetchSemanticsNode().boundsInRoot.top, 2f)
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3c_rapidThreeBacksInSameBatch_popsAllThreeLayers() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))

        composeRule.onNode(hasScrollableList()).performScrollToIndex(12)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1013").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发短消息").performClick()
        composeRule.waitForIdle()
        assertEquals(2, harness.hostViewModel.state.value.detailDrilldownStack.size)

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.onBackPressed()
            dispatcher.onBackPressed()
            dispatcher.onBackPressed()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        val afterRapidState = harness.hostViewModel.state.value
        assertNull(
            "同批次连按 3 次返回应出栈全部 3 层至列表（不吞键），实际 selectedThread=${afterRapidState.selectedThread?.tid}, drilldownSize=${afterRapidState.detailDrilldownStack.size}",
            afterRapidState.selectedThread,
        )
        assertTrue(afterRapidState.detailDrilldownStack.isEmpty())
    }

    @Test
    @Config(qualifiers = "w1200dp-h891dp-xhdpi")
    fun probe3d_threePane_rapidThreeBacksInSameBatch_popsAllThreeLayers() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(1200.dp, 891.dp))

        composeRule.onNode(hasScrollableList()).performScrollToIndex(12)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1013").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("发短消息").performClick()
        composeRule.waitForIdle()
        assertEquals(2, harness.hostViewModel.state.value.detailDrilldownStack.size)

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.onBackPressed()
            dispatcher.onBackPressed()
            dispatcher.onBackPressed()
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull("三栏 BackHandler 同批次连按 3 次可完整出栈全部 3 层", harness.hostViewModel.state.value.selectedThread)
        assertTrue(harness.hostViewModel.state.value.detailDrilldownStack.isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe3b_backDuringEnterAnimation_reversesWithoutJumpAndPreservesListScroll() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))
        val widthPx = composeRule.containerSizePx().width.toFloat()

        composeRule.onNode(hasScrollableList()).performScrollToIndex(14)
        composeRule.waitForIdle()
        val savedTop = composeRule.onNodeWithText("测试帖子标题 1015").fetchSemanticsNode().boundsInRoot.top

        // 点击进入，推进帧直到进入动画已开始向 0 移动（处于 (0, w)），立即按系统返回打断
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("测试帖子标题 1015").performClick()
        var enteringPos = widthPx
        repeat(5) {
            composeRule.pumpFrames(1)
            val node = composeRule.onAllNodesWithText("帖子 1015 第 1 楼正文内容", substring = true).fetchSemanticsNodes().firstOrNull()
            if (node != null) {
                enteringPos = composeRule.measurePageLayer(node).leftPx
                if (enteringPos > 1f && enteringPos < widthPx - 1f) return@repeat
            }
        }
        assertTrue("进入动画中间帧应处于 (0, w)，实际=$enteringPos", enteringPos > 1f && enteringPos < widthPx - 1f)

        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.pumpFrames(2)
        val reversedPos = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1015 第 1 楼正文内容", substring = true)).leftPx
        assertTrue("进入中被打断应从当前进度平滑反向退场（不跳回 0），原=$enteringPos 现=$reversedPos", reversedPos > enteringPos - 1f)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        composeRule.onNodeWithText("测试帖子标题 1015").assertIsDisplayed()
        assertEquals("进入被打断返回后列表滚动位置必须完全不变", savedTop, composeRule.onNodeWithText("测试帖子标题 1015").fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1015")).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("帖子 1015 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // 同样验证进入动画中点击顶栏返回按钮打断
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("测试帖子标题 1015").performClick()
        var enteringPos2 = widthPx
        repeat(5) {
            composeRule.pumpFrames(1)
            val node = composeRule.onAllNodesWithText("帖子 1015 第 1 楼正文内容", substring = true).fetchSemanticsNodes().firstOrNull()
            if (node != null) {
                enteringPos2 = composeRule.measurePageLayer(node).leftPx
                if (enteringPos2 > 1f && enteringPos2 < widthPx - 1f) return@repeat
            }
        }
        assertTrue("进入动画2中间帧应处于 (0, w)，实际=$enteringPos2", enteringPos2 > 1f && enteringPos2 < widthPx - 1f)
        // 移动中的 48dp 返回按钮在 performClick 的 down->up 延迟期间会滑出触摸区，用语义点击触发顶栏 onBack 回调
        composeRule.onNodeWithContentDescription("返回").performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        val reversePositions = (1..4).map {
            composeRule.pumpFrames(1)
            composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1015 第 1 楼正文内容", substring = true)).leftPx
        }
        assertTrue("顶栏返回打断进入动画全程不得跳回 0：frames=$reversePositions", reversePositions.all { it > widthPx * 0.25f && it < widthPx })
        assertTrue(
            "顶栏返回打断进入动画切入 Committing 后应单调向右退场并超过原进入位置：原=$enteringPos2 frames=$reversePositions",
            reversePositions[2] > reversePositions[1] + 1f && reversePositions[3] > reversePositions[2] + 1f && reversePositions[3] > enteringPos2,
        )

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertEquals(savedTop, composeRule.onNodeWithText("测试帖子标题 1015").fetchSemanticsNode().boundsInRoot.top, 1f)
    }

    // -------------------------------------------------------------------------
    // 4. 模拟 BackEventCompat 预测性返回：中途取消复原 + 跟手中途旋转/切到三栏不崩不丢阅读位置
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe4a_predictiveBackCompatSequence_scrubAndCancel_restoresStateAndPosition() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))
        val widthPx = composeRule.containerSizePx().width.toFloat()

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollableList()).performScrollToIndex(10)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true).assertIsDisplayed()
        val floor11TopBefore = composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true).fetchSemanticsNode().boundsInRoot.top

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackProgressed(BackEventCompat(80f, 300f, 0.25f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(widthPx * 0.25f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true)).leftPx, 2f)
        assertEquals(-widthPx * 0.75f / 3f, composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002")).leftPx, 2f)

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackProgressed(BackEventCompat(180f, 300f, 0.55f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(widthPx * 0.55f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true)).leftPx, 2f)
        assertEquals(-widthPx * 0.45f / 3f, composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002")).leftPx, 2f)

        // 中途取消
        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        composeRule.pumpFrames(2)
        val cancellingLeft = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true)).leftPx
        assertTrue("取消后应向 0 弹回，实际=$cancellingLeft", cancellingLeft >= 0f && cancellingLeft < widthPx * 0.55f)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true)).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isEmpty())
        assertEquals(
            "预测性返回取消后帖子阅读滚动位置应完全复原",
            floor11TopBefore,
            composeRule.onNodeWithText("帖子 1001 第 11 楼正文内容", substring = true).fetchSemanticsNode().boundsInRoot.top,
            1f,
        )

        // 取消后再次正常返回仍可工作
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
    }

    @Test
    @Config(qualifiers = "w900dp-h900dp-xhdpi")
    fun probe4b_midScrub_switchToThreePaneAndBack_doesNotCrashAndPreservesReadingPosition() {
        val harness = RealChainHarness()
        val windowSizeState = mutableStateOf(DpSize(411.dp, 891.dp))
        val dispatcher = harness.mount(composeRule, windowSizeState)

        // 列表滚到第 10 项并打开帖子 1011，帖子内滚到第 12 楼
        composeRule.onNode(hasScrollableList()).performScrollToIndex(10)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("测试帖子标题 1011").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollableList()).performScrollToIndex(11)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1011 第 12 楼正文内容", substring = true).assertIsDisplayed()
        val detailVmBefore = harness.createdDetailVms.last()
        val loadsBefore = harness.threadDetailRepo.loadPageCalls.get()

        // 1) BackEventCompat 跟手中途（0.50）切到三栏（840x891）
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        val width411 = composeRule.containerSizePx().width.toFloat()
        assertEquals(width411 * 0.50f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1011 第 12 楼正文内容", substring = true)).leftPx, 3f)

        // 未取消直接切换为三栏
        windowSizeState.value = DpSize(840.dp, 891.dp)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals("1011", harness.hostViewModel.state.value.selectedThread?.tid)
        assertSame("切到三栏应保留同一个 ThreadDetailViewModel", detailVmBefore, harness.createdDetailVms.last())
        assertEquals("切到三栏不应触发额外网络请求", loadsBefore, harness.threadDetailRepo.loadPageCalls.get())
        assertEquals("三栏下中栏列表和右栏顶栏应同时展示目标标题", 2, composeRule.onAllNodesWithText("测试帖子标题 1011").fetchSemanticsNodes().size)
        composeRule.onAllNodesWithText("测试帖子标题 1011").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("帖子 1011 第 12 楼正文内容", substring = true).assertIsDisplayed()

        // 再切回单栏（411dp），继续用手指右滑跟手中途切横屏三栏（840x600）
        windowSizeState.value = DpSize(411.dp, 891.dp)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1011 第 12 楼正文内容", substring = true).assertIsDisplayed()

        val slop = harness.touchSlopPx
        val downX = width411 * 0.22f
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(HiShellTestTags.ContentContainer).performTouchInput {
            down(Offset(downX, 450f))
            advanceEventTime(16L)
            moveTo(Offset(downX + slop + 4f, 450f))
            advanceEventTime(16L)
            moveTo(Offset(downX + width411 * 0.48f, 450f))
        }
        composeRule.pumpFrames(1)

        // 手指仍按住时旋转到横屏三栏
        windowSizeState.value = DpSize(840.dp, 600.dp)
        composeRule.pumpFrames(2)
        composeRule.onNodeWithTag(HiShellTestTags.ContentContainer).performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()

        assertEquals("1011", harness.hostViewModel.state.value.selectedThread?.tid)
        composeRule.onNodeWithText("帖子 1011 第 12 楼正文内容", substring = true).assertIsDisplayed()
        assertEquals(2, composeRule.onAllNodesWithText("测试帖子标题 1011").fetchSemanticsNodes().size)
        composeRule.onAllNodesWithText("测试帖子标题 1011").onFirst().assertIsDisplayed()
    }

    // -------------------------------------------------------------------------
    // 5. 反例：三栏/铰链双栏同级淡入淡出；看图/编辑器/快速回复/侧栏浮层无此动画；根列表右滑切版块；减少动效无中间帧
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w900dp-h900dp-xhdpi")
    fun probe5a_threePaneAndHingeTwoPane_siblingThreadSwitch_crossfadesWithoutHorizontalSlide() {
        // A. 三栏（840x891）同级换帖
        val harness = RealChainHarness()
        val windowSizeState = mutableStateOf(DpSize(840.dp, 891.dp))
        harness.mount(composeRule, windowSizeState)

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()
        val detailRestLeft = composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNode().boundsInRoot.left

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("测试帖子标题 1002").performClick()
        repeat(6) {
            composeRule.pumpFrames(1)
            composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().firstOrNull()?.let { n ->
                assertEquals("三栏退场帖应原地淡出无横向平移", detailRestLeft, n.boundsInRoot.left, 1f)
            }
            composeRule.onAllNodesWithText("帖子 1002 第 1 楼正文内容", substring = true).fetchSemanticsNodes().firstOrNull()?.let { n ->
                assertEquals("三栏入场帖应原地淡入无横向平移", detailRestLeft, n.boundsInRoot.left, 1f)
            }
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1002 第 1 楼正文内容", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h891dp-xhdpi")
    fun probe5a2_hingeTwoPane_siblingThreadSwitch_crossfadesWithoutHorizontalSlide() {
        val harness = RealChainHarness()
        val hingeInfo = with(composeRule.density) {
            verticalHingeLayoutInfo(leftDp = 360f, rightDp = 384f, heightDp = 891f, density = density, isSeparating = true)
        }
        withWindowLayoutFlow(flowOf(hingeInfo)) {
            harness.mount(composeRule, DpSize(800.dp, 891.dp))
            composeRule.onNodeWithText("测试帖子标题 1001").performClick()
            composeRule.waitForIdle()
            val restLeft = composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNode().boundsInRoot.left

            composeRule.mainClock.autoAdvance = false
            composeRule.onNodeWithText("测试帖子标题 1002").performClick()
            repeat(6) {
                composeRule.pumpFrames(1)
                composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().firstOrNull()?.let { n ->
                    assertEquals("铰链双栏退场帖应原地淡出", restLeft, n.boundsInRoot.left, 1f)
                }
                composeRule.onAllNodesWithText("帖子 1002 第 1 楼正文内容", substring = true).fetchSemanticsNodes().firstOrNull()?.let { n ->
                    assertEquals("铰链双栏入场帖应原地淡入", restLeft, n.boundsInRoot.left, 1f)
                }
            }
            composeRule.mainClock.autoAdvance = true
            composeRule.waitForIdle()
            composeRule.onNodeWithText("帖子 1002 第 1 楼正文内容", substring = true).assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5b1_overlays_imageViewer_quickReply_fullEditor_disableWeChatSwipeAndBack() {
        val harness = RealChainHarness(includeImageInFirstFloor = true)
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))
        val contentTag = HiShellTestTags.ContentContainer
        val widthPx = composeRule.containerSizePx().width.toFloat()
        val slop = harness.touchSlopPx

        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()

        // 1) 快速回复面板打开时：整屏右滑不触发单栏返回，按返回键直接收起面板且帖子无平移动画
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("收起回复面板").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("展开全屏").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(widthPx * 0.22f, 250f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.22f + slop + 4f, 250f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.80f, 250f))
            up()
        }
        composeRule.pumpFrames(2)
        assertEquals("快速回复打开时右滑不得出栈", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isEmpty())

        // 按返回键关闭快速回复：底层帖子不得产生横向位移或出栈
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        repeat(4) {
            composeRule.pumpFrames(1)
            assertEquals("关闭快速回复时底层帖子不得横向平移", 0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(composeRule.onAllNodesWithContentDescription("收起回复面板").fetchSemanticsNodes().isEmpty())

        // 2) 完整编辑器打开时：右滑不触发单栏返回，按返回键关闭编辑器且底层帖子无平移动画
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("展开全屏").performClick()
        composeRule.waitForIdle()
        assertTrue(harness.fullEditorViewModel.uiState.value.isOpen)
        composeRule.onNodeWithText("发送").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(widthPx * 0.22f, 400f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.22f + slop + 4f, 400f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.80f, 400f))
            up()
        }
        composeRule.pumpFrames(2)
        assertEquals("完整编辑器打开时右滑不得出栈帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(harness.fullEditorViewModel.uiState.value.isOpen)

        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertFalse(harness.fullEditorViewModel.uiState.value.isOpen)
        assertTrue(composeRule.onAllNodesWithText("发送").fetchSemanticsNodes().isEmpty())
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)

        // 3) 看图浮层打开时：右滑不触发单栏返回，按返回键关闭看图且底层帖子无平移动画
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("关闭").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(contentTag).performTouchInput {
            down(Offset(widthPx * 0.22f, 450f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.22f + slop + 4f, 450f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.80f, 450f))
            up()
        }
        composeRule.pumpFrames(2)
        assertEquals("看图打开时右滑不得出栈帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)

        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        repeat(4) {
            composeRule.pumpFrames(1)
            assertEquals("关闭看图期间底层帖子不得发生微信平移动画", 0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(composeRule.onAllNodesWithContentDescription("关闭").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w640dp-h891dp-xhdpi")
    fun probe5b2_modalSidebarOpen_overSecondaryPage_disablesSwipeBackAndNoWeChatAnim() {
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(640.dp, 891.dp))

        // 640dp SidebarSinglePane 下打开帖子 1001，先记录内容宽再点侧栏展开按钮打开模态侧栏浮层
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()
        val widthPx = composeRule.containerSizePx().width.toFloat()
        val slop = harness.touchSlopPx

        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag(HiShellTestTags.ContentContainer, useUnmergedTree = true).performTouchInput {
            down(Offset(widthPx * 0.22f, 400f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.22f + slop + 4f, 400f))
            advanceEventTime(16L)
            moveTo(Offset(widthPx * 0.80f, 400f))
            up()
        }
        composeRule.pumpFrames(2)
        assertEquals("侧栏浮层打开时右滑不得返回帖子", "1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true, useUnmergedTree = true)).leftPx, 0.5f)

        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        repeat(4) {
            composeRule.pumpFrames(1)
            assertEquals("关闭侧栏浮层时底层帖子不得平移", 0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true, useUnmergedTree = true)).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(composeRule.onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5b3_narrowSidebarMode_modalDrawerOpen_backClosesDrawerWithNoWeChatAnim() {
        val harness = RealChainHarness(initialSettings = AppSettings(forumSwitchStyle = ForumSwitchStyle.SIDEBAR))
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))

        composeRule.onNodeWithContentDescription("展开侧栏", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        repeat(4) {
            composeRule.pumpFrames(1)
            assertEquals("关闭根页侧栏浮层时底层论坛列表不得横向平移", 0f, composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002", useUnmergedTree = true)).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithTag(HiShellTestTags.SidebarModalDrawer).fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5c_rootForumList_rightSwipe_stillSwitchesForumTab() {
        val harness = RealChainHarness(
            initialSettings = AppSettings(
                forumSwitchStyle = ForumSwitchStyle.TABS,
                followedForums = listOf(2, 6),
            ),
        )
        harness.mount(composeRule, DpSize(411.dp, 891.dp))
        assertEquals(ForumListSource.Forum(2), harness.hostViewModel.state.value.activeForumSource)

        // 根列表（fid=2 Discovery 位于 TodayNew 右侧）在列表区域右滑应切到「今日新帖」
        val listNode = composeRule.onNode(hasScrollableList())
        val bounds = listNode.fetchSemanticsNode().boundsInRoot
        composeRule.onNode(hasScrollableList()).performTouchInput {
            swipeRight(
                startX = bounds.width * 0.20f,
                endX = bounds.width * 0.85f,
                durationMillis = 250L,
            )
        }
        composeRule.waitForIdle()
        assertEquals("根列表右滑应切换版块到今日新帖", ForumListSource.TodayNew, harness.hostViewModel.state.value.activeForumSource)
        composeRule.onNodeWithText("今日新帖测试标题 9001").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe5d_reducedMotion_noIntermediateSlideFramesOnEnterBackAndPredictiveScrub() {
        Settings.Global.putFloat(appContext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val harness = RealChainHarness()
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))

        // 1) 进入帖子详情：首帧即到位，无 (0, w) 中间帧、无双层同时挂起
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.pumpFrames(1)
        val detailPos = composeRule.measurePageLayer(composeRule.onNodeWithContentDescription("返回"))
        assertEquals("减少动效进入时首帧即应直接 0 位移到位", 0f, detailPos.leftPx, 0.5f)
        assertTrue("减少动效进入时不应同时渲染下层列表", composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isEmpty())
        composeRule.pumpFrames(3)
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()

        // 2) BackEventCompat 跟手进度序列在减少动效下不得跟随位移
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(
            "减少动效下预测性返回进度序列不得产生跟手位移",
            0f,
            composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx,
            0.5f,
        )
        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        composeRule.pumpFrames(1)

        // 3) 系统返回键：1 帧直接回到列表，无中间帧
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.pumpFrames(1)
        assertNull(harness.hostViewModel.state.value.selectedThread)
        val forumPos = composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002"))
        assertEquals("减少动效返回时应直接 0 位移回到列表", 0f, forumPos.leftPx, 0.5f)
        assertTrue("减少动效返回后退场详情必须立即卸载", composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // 4) 顶栏返回按钮：1 帧直接回到列表，无中间帧
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.pumpFrames(1)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithContentDescription("返回")).leftPx, 0.5f)
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.pumpFrames(1)
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("测试帖子标题 1002")).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithContentDescription("返回").fetchSemanticsNodes().isEmpty())
        composeRule.mainClock.autoAdvance = true
    }

    // -------------------------------------------------------------------------
    // 6. V-U34 复验增量探针：Mine 子页 SinglePane<->SidebarSinglePane 双向切窗 + SinglePaneBackHandler 序列与上层优先级
    // -------------------------------------------------------------------------

    @Test
    @Config(qualifiers = "w900dp-h900dp-xhdpi")
    fun probe6a_mineSubpage_singlePaneAndSidebarSinglePane_bidirectionalResizeDoesNotCrashAndPreservesState() {
        val historySeed = (1..20).map { i ->
            BrowseHistoryEntity(
                tid = "20${i.toString().padStart(2, '0')}",
                title = "浏览历史测试帖 $i",
                fid = "2",
                forumName = "Discovery",
                author = "历史作者$i",
                lastVisitedAt = 1_700_000_000_000L - i * 1000L,
            )
        }
        // A. 从 SinglePane(411dp) -> Mine -> 浏览历史 -> 切 SidebarSinglePane(640dp) -> 再切回 SinglePane(411dp)
        val harness = RealChainHarness(initialBrowseHistory = historySeed)
        val windowSizeState = mutableStateOf(DpSize(411.dp, 891.dp))
        harness.mount(composeRule, windowSizeState)

        composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("浏览历史").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollableList()).performScrollToIndex(12)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("浏览历史测试帖 13").assertIsDisplayed()
        val topAt411 = composeRule.onNodeWithText("浏览历史测试帖 13").fetchSemanticsNode().boundsInRoot.top

        // SinglePane -> SidebarSinglePane：不崩、无滑动动画、仅单层且保留子页状态与滚动列表
        composeRule.mainClock.autoAdvance = false
        windowSizeState.value = DpSize(640.dp, 891.dp)
        repeat(4) {
            composeRule.pumpFrames(1)
            val node = composeRule.onAllNodesWithText("浏览历史测试帖 13").fetchSemanticsNodes().firstOrNull()
            assertNotNull("SinglePane->SidebarSinglePane 切窗期间历史子页不得卸载", node)
            assertEquals("跨形态切窗不得触发横向滑出动画", 0f, composeRule.measurePageLayer(node!!).leftPx, 0.5f)
            assertEquals(1, composeRule.countSinglePaneLayers(composeRule.onNodeWithText("浏览历史测试帖 13")))
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.selectedSidebarEntry)
        composeRule.onNodeWithText("浏览历史测试帖 13").assertIsDisplayed()

        // SidebarSinglePane -> SinglePane：不崩、无进入滑入动画、保留 activeMineSubPage 与原列表位置
        composeRule.mainClock.autoAdvance = false
        windowSizeState.value = DpSize(411.dp, 891.dp)
        repeat(4) {
            composeRule.pumpFrames(1)
            val node = composeRule.onAllNodesWithText("浏览历史测试帖 13").fetchSemanticsNodes().firstOrNull()
            assertNotNull("SidebarSinglePane->SinglePane 切窗期间历史子页不得卸载", node)
            assertEquals("切回 SinglePane 不得播放从 w 滑入动画", 0f, composeRule.measurePageLayer(node!!).leftPx, 0.5f)
            assertEquals(1, composeRule.countSinglePaneLayers(composeRule.onNodeWithText("浏览历史测试帖 13")))
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.activeMineSubPage)
        assertEquals(topAt411, composeRule.onNodeWithText("浏览历史测试帖 13").fetchSemanticsNode().boundsInRoot.top, 2f)

        // 单栏下仍可正常返回到我的总菜单（不卡状态）
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.activeMineSubPage)

        // B. 切换至 640dp 后再切回 411dp，验证二次双向切换依然不崩不播动画
        composeRule.onNodeWithText("浏览历史").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollableList()).performScrollToIndex(12)
        composeRule.waitForIdle()
        windowSizeState.value = DpSize(640.dp, 891.dp)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("浏览历史测试帖 13").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        windowSizeState.value = DpSize(411.dp, 891.dp)
        repeat(4) {
            composeRule.pumpFrames(1)
            val n = composeRule.onAllNodesWithText("浏览历史测试帖 13").fetchSemanticsNodes().firstOrNull()
            assertNotNull(n)
            assertEquals(0f, composeRule.measurePageLayer(n!!).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.activeMineSubPage)

        // 单栏下预测手势跟手 0.40 中途切到 SidebarSinglePane(640dp)：自动 reset 不崩溃、不卡双层
        val dispatcher = harness.mountedDispatcher!!
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(120f, 300f, 0.40f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        windowSizeState.value = DpSize(640.dp, 891.dp)
        composeRule.pumpFrames(2)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.selectedSidebarEntry)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("浏览历史测试帖 13")).leftPx, 0.5f)
        assertEquals(1, composeRule.countSinglePaneLayers(composeRule.onNodeWithText("浏览历史测试帖 13")))
    }

    @Test
    @Config(qualifiers = "w900dp-h900dp-xhdpi")
    fun probe6a2_mineSubpage_startFromSidebarSinglePane_toSinglePane_doesNotCrash() {
        val historySeed = (1..20).map { i ->
            BrowseHistoryEntity(
                tid = "20${i.toString().padStart(2, '0')}",
                title = "浏览历史测试帖 $i",
                fid = "2",
                forumName = "Discovery",
                author = "历史作者$i",
                lastVisitedAt = 1_700_000_000_000L - i * 1000L,
            )
        }
        val harness = RealChainHarness(initialBrowseHistory = historySeed)
        val windowSizeState = mutableStateOf(DpSize(640.dp, 891.dp))
        harness.mount(composeRule, windowSizeState)

        // 从 640dp SidebarSinglePane 展开侧栏直接进入「浏览历史」并滚动
        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("浏览历史").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasScrollableList()).performScrollToIndex(12)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("浏览历史测试帖 13").assertIsDisplayed()

        // 640dp(SidebarSinglePane) -> 411dp(SinglePane)：不崩、无进入滑入动画、状态保留
        composeRule.mainClock.autoAdvance = false
        windowSizeState.value = DpSize(411.dp, 891.dp)
        repeat(4) {
            composeRule.pumpFrames(1)
            val node = composeRule.onAllNodesWithText("浏览历史测试帖 13").fetchSemanticsNodes().firstOrNull()
            assertNotNull("从 640dp 切 411dp 期间历史子页不得卸载", node)
            assertEquals("从 640dp 切 411dp 不得播放滑入动画", 0f, composeRule.measurePageLayer(node!!).leftPx, 0.5f)
            assertEquals(1, composeRule.countSinglePaneLayers(composeRule.onNodeWithText("浏览历史测试帖 13")))
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellDestination.Mine, harness.hostViewModel.state.value.selectedDestination)
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.activeMineSubPage)
        composeRule.onNodeWithText("浏览历史测试帖 13").assertIsDisplayed()

        // 再切回 640dp(SidebarSinglePane)：不崩、无滑出动画、历史页与滚动保留
        composeRule.mainClock.autoAdvance = false
        windowSizeState.value = DpSize(640.dp, 891.dp)
        repeat(4) {
            composeRule.pumpFrames(1)
            val node = composeRule.onAllNodesWithText("浏览历史测试帖 13").fetchSemanticsNodes().firstOrNull()
            assertNotNull("从 411dp 切回 640dp 期间历史子页不得卸载", node)
            assertEquals("切回 640dp 不得播放滑出动画", 0f, composeRule.measurePageLayer(node!!).leftPx, 0.5f)
            assertEquals(1, composeRule.countSinglePaneLayers(composeRule.onNodeWithText("浏览历史测试帖 13")))
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.History, harness.hostViewModel.state.value.selectedSidebarEntry)
        composeRule.onNodeWithText("浏览历史测试帖 13").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun probe6b_singlePaneBackHandler_predictiveSequenceAndOverlayPositionStackPriority() {
        val harness = RealChainHarness(includeImageInFirstFloor = true)
        val dispatcher = harness.mount(composeRule, DpSize(411.dp, 891.dp))
        val widthPx = composeRule.containerSizePx().width.toFloat()

        // 1. 列表 -> 帖子 1001 -> 用户资料：在资料页验证 started->progressed->cancelled 复原 与 started->progressed->completed 出栈 1 层
        composeRule.onNodeWithText("测试帖子标题 1001").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasContentDescription("楼层作者1，", substring = true)).performClick()
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(90f, 300f, 0.30f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(widthPx * 0.30f, composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true)).leftPx, 3f)
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackProgressed(BackEventCompat(180f, 300f, 0.60f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(widthPx * 0.60f, composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true)).leftPx, 3f)
        assertEquals(-widthPx * 0.40f / 3f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 3f)

        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals(1, harness.hostViewModel.state.value.detailDrilldownStack.size)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true)).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("帖子 1001 第 1 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // started -> progressed(0.45) -> completed：从 0.45w 顺延退场并仅弹出资料页（1 层），保留底层帖子 1001
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(140f, 300f, 0.45f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(widthPx * 0.45f, composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true)).leftPx, 3f)

        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.pumpFrames(2)
        val midAfterCompleted = composeRule.measurePageLayer(composeRule.onNodeWithText("这是用户 1 的真实资料页签名", substring = true))
        assertTrue("completed 应从 0.45w 顺延向 w 退场，实际=${midAfterCompleted.leftPx}", midAfterCompleted.leftPx > widthPx * 0.45f && midAfterCompleted.leftPx < widthPx)
        assertEquals(1f, midAfterCompleted.scaleX, 0.005f)

        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("completed 应仅出栈资料页 1 层", 0, harness.hostViewModel.state.value.detailDrilldownStack.size)
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)

        // 2. 帖子跳楼位置栈 PositionStack 优先于 SinglePaneBackHandler（含预测性序列）
        composeRule.onNode(hasScrollableList()).performScrollToIndex(17)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 18 楼正文内容", substring = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("点按展开楼层跳转", substring = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("顶楼").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true).assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("帖子 1001 第 18 楼正文内容", substring = true).fetchSemanticsNodes().isEmpty())

        // 位置栈非空时注入 started->progressed(0.50)：不得触发单栏跟手右滑，也不得挂载论坛底层
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals("PositionStack 激活时 SinglePaneBackHandler 不得接管拖动", 0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        assertTrue(composeRule.onAllNodesWithText("测试帖子标题 1002").fetchSemanticsNodes().isEmpty())

        // completed：先弹出位置栈回到第 18 楼附近，帖子不出栈、无微信滑动
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        repeat(3) {
            composeRule.pumpFrames(1)
            val anyFloor = composeRule.onAllNodesWithText("帖子 1001", substring = true).fetchSemanticsNodes().first()
            assertEquals("弹出 PositionStack 期间页面不得横向滑移", 0f, composeRule.measurePageLayer(anyFloor).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        composeRule.onNodeWithText("帖子 1001 第 18 楼正文内容", substring = true).assertIsDisplayed()

        // 3. 上层浮层（快速回复、完整编辑器、看图浮层）在预测性序列 started->progressed->cancelled/completed 下均优先于单栏返回
        composeRule.onNode(hasScrollableList()).performScrollToIndex(0)
        composeRule.waitForIdle()
        // 3a. 快速回复面板
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("收起回复面板").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("收起回复面板").assertIsDisplayed()

        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
            dispatcher.onBackPressed()
        }
        repeat(4) {
            composeRule.pumpFrames(1)
            assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(composeRule.onAllNodesWithContentDescription("收起回复面板").fetchSemanticsNodes().isEmpty())

        // 3b. 完整编辑器
        composeRule.onNodeWithText("回复").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("展开全屏").performClick()
        composeRule.waitForIdle()
        assertTrue(harness.fullEditorViewModel.uiState.value.isOpen)
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
            dispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        assertFalse(harness.fullEditorViewModel.uiState.value.isOpen)
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)

        // 3c. 看图浮层
        composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image)).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("关闭").assertIsDisplayed()
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(150f, 300f, 0.50f, BackEventCompat.EDGE_LEFT))
            dispatcher.onBackPressed()
        }
        repeat(4) {
            composeRule.pumpFrames(1)
            assertEquals(0f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 0.5f)
        }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertEquals("1001", harness.hostViewModel.state.value.selectedThread?.tid)
        assertTrue(composeRule.onAllNodesWithContentDescription("关闭").fetchSemanticsNodes().isEmpty())

        // 4. 所有位置栈与浮层清除后，started->progressed(0.40)->completed 正常出栈帖子 1001 回列表
        composeRule.mainClock.autoAdvance = false
        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 300f, 0f, BackEventCompat.EDGE_LEFT))
            dispatcher.dispatchOnBackProgressed(BackEventCompat(130f, 300f, 0.40f, BackEventCompat.EDGE_LEFT))
        }
        composeRule.pumpFrames(1)
        assertEquals(widthPx * 0.40f, composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx, 3f)
        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.pumpFrames(2)
        val exitMid = composeRule.measurePageLayer(composeRule.onNodeWithText("帖子 1001 第 1 楼正文内容", substring = true)).leftPx
        assertTrue("清栈后 completed 应继续向 w 退场，实际=$exitMid", exitMid > widthPx * 0.40f && exitMid < widthPx)
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        assertNull(harness.hostViewModel.state.value.selectedThread)
        assertEquals(ShellDestination.Forum, harness.hostViewModel.state.value.selectedDestination)
    }

    // -------------------------------------------------------------------------
    // 真实链路测试夹具与离线替身
    // -------------------------------------------------------------------------

    @OptIn(DelicateCoilApi::class)
    private inner class RealChainHarness(
        initialSettings: AppSettings = AppSettings(),
        private val includeImageInFirstFloor: Boolean = false,
        initialBrowseHistory: List<BrowseHistoryEntity> = emptyList(),
    ) {
        val imageLoader: ImageLoader = createSolidImageLoader()

        init {
            SingletonImageLoader.setUnsafe(imageLoader)
        }

        val settingsRepo = RecordingSettingsRepository(initialSettings)
        val authRepo = OfflineAuthRepository()
        val smsUnread = MutableStateFlow(1)
        val notifyUnread = MutableStateFlow(0)
        val gateway = SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled })
        val threadListRepo = OfflineThreadListRepository()
        val searchRepo = OfflineSearchRepository()
        val threadDetailRepo = RichProbeThreadDetailRepository(includeImageInFirstFloor)
        val postRepo = ProbePostRepository()
        val imageUploadRepo = ProbeImageUploadRepository()
        val smsRepo = ProbeSmsRepository()
        val notifyRepo = ProbeNotifyRepository()
        val favoriteRepo = ProbeFavoriteRepository()
        val browseHistoryDao = ProbeBrowseHistoryDao(initialBrowseHistory)
        val blacklistRepo = ProbeBlacklistRepository()
        val userRepo = ProbeUserRepository()
        val notificationScheduler = ProbeNotificationScheduler()
        val updateController = ProbeUpdateController()

        val hostViewModel = NextAppHostViewModel(settingsRepo, threadDetailRepo, notificationScheduler, null, 602, updateController = updateController)
        val forumViewModel = ForumViewModel(
            threadListRepo,
            searchRepo,
            settingsRepo,
            authRepo,
            gateway,
            todayProvider = { java.time.LocalDate.of(2026, 12, 2) },
        )
        val fullEditorViewModel = FullEditorViewModel(postRepo, imageUploadRepo, authRepo, settingsRepo)
        val fullEditorRequestBus = FullEditorRequestBus()

        val messagesRenderer = MessagesPaneRendererImpl(smsRepo, notifyRepo, authRepo, gateway)
        val searchMineRenderer = SearchMinePaneRendererImpl(searchRepo, favoriteRepo, browseHistoryDao, authRepo, settingsRepo, gateway)
        val settingsProfileRenderer = SettingsProfilePaneRendererImpl(
            appContext, settingsRepo, notificationScheduler, imageLoader, authRepo, blacklistRepo, userRepo, updateController,
        )
        val imageViewerRenderer = ImageViewerRendererImpl(ProbeOriginalDownloader(), ProbeMediaActions())

        val createdDetailVms = mutableListOf<ThreadDetailViewModel>()

        val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> hostViewModel as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> forumViewModel as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                    ThreadDetailViewModel(threadDetailRepo, gateway, authRepo, favoriteRepo, settingsRepo, postRepo).also {
                        createdDetailVms.add(it)
                    } as T
                modelClass.isAssignableFrom(QuickReplyViewModel::class.java) ->
                    QuickReplyViewModel(postRepo, authRepo) as T
                modelClass.isAssignableFrom(FullEditorViewModel::class.java) -> fullEditorViewModel as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }

        val parentOwner = HarnessViewModelStoreOwner(vmFactory)

        var touchSlopPx: Float = 16f
            private set
        var mountedDispatcher: OnBackPressedDispatcher? = null
            private set

        fun mount(rule: ComposeContentTestRule, fixedSize: DpSize): OnBackPressedDispatcher =
            mount(rule, mutableStateOf(fixedSize))

        fun mount(rule: ComposeContentTestRule, windowSizeState: MutableState<DpSize>): OnBackPressedDispatcher {
            var dispatcher: OnBackPressedDispatcher? = null
            rule.setContent {
                touchSlopPx = LocalViewConfiguration.current.touchSlop
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                SizedResizableWindowHost(windowSizeState.value) {
                    ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                            NextAppRoot(
                                settingsFlow = settingsRepo.settings,
                                currentAccountFlow = authRepo.currentAccount,
                                smsUnreadCountFlow = smsUnread.asStateFlow(),
                                notifyUnreadCountFlow = notifyUnread.asStateFlow(),
                                imageLoader = imageLoader,
                                messagesPaneRenderer = messagesRenderer,
                                searchMinePaneRenderer = searchMineRenderer,
                                settingsProfilePaneRenderer = settingsProfileRenderer,
                                imageViewerRenderer = imageViewerRenderer,
                                hostViewModel = hostViewModel,
                                forumViewModel = forumViewModel,
                                fullEditorViewModel = fullEditorViewModel,
                                fullEditorRequestBus = fullEditorRequestBus,
                            )
                        }
                    }
                }
            }
            rule.waitForIdle()
            return requireNotNull(dispatcher).also { mountedDispatcher = it }
        }
    }
}

private class HarnessViewModelStoreOwner(
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory,
) : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
    override val viewModelStore: ViewModelStore = ViewModelStore()
}

@Composable
private fun SizedResizableWindowHost(windowSize: DpSize, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val base = LocalWindowInfo.current
    val fakeWindowInfo = object : WindowInfo {
        override val isWindowFocused: Boolean get() = base.isWindowFocused
        override val containerDpSize: DpSize get() = windowSize
        override val containerSize: IntSize
            get() = with(density) { IntSize(windowSize.width.toPx().roundToInt(), windowSize.height.toPx().roundToInt()) }
    }
    CompositionLocalProvider(LocalWindowInfo provides fakeWindowInfo) {
        Box(modifier = Modifier.size(windowSize), contentAlignment = Alignment.TopStart) {
            Box(modifier = Modifier.fillMaxSize()) { content() }
        }
    }
}

private data class PageLayerBounds(
    val leftPx: Float,
    val topPx: Float,
    val widthPx: Float,
    val heightPx: Float,
    val containerWidthPx: Float,
    val containerHeightPx: Float,
) {
    val scaleX: Float get() = if (containerWidthPx > 0f) widthPx / containerWidthPx else 0f
    val scaleY: Float get() = if (containerHeightPx > 0f) heightPx / containerHeightPx else 0f
}

private fun ComposeContentTestRule.containerSizePx(): IntSize =
    onNodeWithTag(HiShellTestTags.ContentContainer).fetchSemanticsNode().layoutInfo.coordinates.size

private fun ComposeContentTestRule.pumpFrames(count: Int = 1) {
    repeat(count) {
        // 跨测试类共用 JVM 后 GlobalSnapshotManager 异步通道可能已脱离当前 Main 时钟，每帧前显式发送应用通知
        runOnUiThread { Snapshot.sendApplyNotifications() }
        ShadowLooper.idleMainLooper()
        mainClock.advanceTimeBy(16L)
        ShadowLooper.idleMainLooper()
    }
}

private fun ComposeContentTestRule.measurePageLayer(interaction: SemanticsNodeInteraction): PageLayerBounds =
    measurePageLayer(interaction.fetchSemanticsNode())

private fun ComposeContentTestRule.measurePageLayer(node: SemanticsNode): PageLayerBounds {
    val containerCoords = onNodeWithTag(HiShellTestTags.ContentContainer, useUnmergedTree = true).fetchSemanticsNode().layoutInfo.coordinates
    val containerSize = containerCoords.size
    var cur: LayoutInfo? = node.layoutInfo
    var pageRoot: LayoutInfo? = null
    while (cur != null) {
        val c = cur.coordinates
        if (c === containerCoords) break
        if (c.isAttached && c.size == containerSize) {
            pageRoot = cur
            break
        }
        cur = cur.parentInfo
    }
    val targetCoords = (pageRoot ?: node.layoutInfo).coordinates
    val rect: Rect = containerCoords.localBoundingBoxOf(targetCoords, clipBounds = false)
    return PageLayerBounds(
        leftPx = rect.left,
        topPx = rect.top,
        widthPx = rect.width,
        heightPx = rect.height,
        containerWidthPx = containerSize.width.toFloat(),
        containerHeightPx = containerSize.height.toFloat(),
    )
}

private fun ComposeContentTestRule.countSinglePaneLayers(nodeInsideLayer: SemanticsNodeInteraction): Int {
    val containerCoords = onNodeWithTag(HiShellTestTags.ContentContainer).fetchSemanticsNode().layoutInfo.coordinates
    val containerSize = containerCoords.size
    var cur: LayoutInfo? = nodeInsideLayer.fetchSemanticsNode().layoutInfo
    var highestSameSizeBeforeHost: LayoutInfo? = null
    while (cur != null) {
        if (cur.coordinates === containerCoords) break
        if (cur.coordinates.size == containerSize) {
            highestSameSizeBeforeHost = cur
        }
        cur = cur.parentInfo
    }
    val layerRoot = highestSameSizeBeforeHost ?: return 1
    // 查找具有多子层的直接层容器（即 SinglePaneTransitionLayer 所在外层 Box）
    var probe: LayoutInfo? = nodeInsideLayer.fetchSemanticsNode().layoutInfo
    while (probe != null && probe !== layerRoot) {
        val parent = probe.parentInfo
        if (parent != null && parent.coordinates.size == containerSize) {
            val getter = parent.javaClass.methods.firstOrNull { (it.name == "getChildren" || it.name.startsWith("getChildren$")) && it.parameterCount == 0 }
            val siblings = (getter?.invoke(parent) as? List<*>)?.filterIsInstance<LayoutInfo>()?.count { it.coordinates.size == containerSize } ?: 1
            if (siblings > 1) return siblings
        }
        probe = parent
    }
    return 1
}

private fun hasScrollableList(): SemanticsMatcher =
    SemanticsMatcher("scrollable vertical list") {
        SemanticsProperties.VerticalScrollAxisRange in it.config &&
            hasAnyAncestor(hasTestTag(HiShellTestTags.ContentContainer)).matches(it)
    }

private fun columnLumaRatio(
    halfBmp: Bitmap,
    restBmp: Bitmap,
    xHalf: Int,
    shiftX: Int,
    yStart: Int,
    yEnd: Int,
): Float {
    var sumHalf = 0f
    var sumRest = 0f
    var count = 0
    val xRest = (xHalf + shiftX).coerceIn(0, restBmp.width - 1)
    val clampedHalf = xHalf.coerceIn(0, halfBmp.width - 1)
    for (y in yStart until yEnd step 4) {
        sumHalf += pixelLuma(halfBmp, clampedHalf, y)
        sumRest += pixelLuma(restBmp, xRest, y)
        count++
    }
    return if (count == 0 || sumRest <= 0.001f) 1f else sumHalf / sumRest
}

private fun ComposeContentTestRule.assertHasMidFrame(widthPx: Float, nodeFinder: () -> SemanticsNode?) {
    var sawMid = false
    repeat(8) {
        pumpFrames(1)
        val n = nodeFinder()
        if (n != null) {
            val layer = measurePageLayer(n)
            if (layer.leftPx > 1f && layer.leftPx < widthPx - 1f) {
                assertEquals(1f, layer.scaleX, 0.005f)
                sawMid = true
            }
        }
    }
    assertTrue("应观测到 (0, w) 之间的中间帧位移", sawMid)
}

private fun pixelLuma(bitmap: Bitmap, x: Int, y: Int): Float {
    val c = bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1))
    return (0.2126f * AndroidColor.red(c) + 0.7152f * AndroidColor.green(c) + 0.0722f * AndroidColor.blue(c)) / 255f
}

private fun createSolidImageLoader(): ImageLoader = object : ImageLoader {
    override val defaults: ImageRequest.Defaults = ImageRequest.Defaults.DEFAULT
    override val components: ComponentRegistry = ComponentRegistry()
    override val memoryCache: MemoryCache? = null
    override val diskCache: DiskCache? = null
    override fun enqueue(request: ImageRequest): Disposable {
        val d = CompletableDeferred<ImageResult>(SuccessResult(ColorImage(0xFF336699.toInt(), 320, 200), request, DataSource.MEMORY))
        return object : Disposable {
            override val job: Deferred<ImageResult> = d
            override val isDisposed: Boolean get() = d.isCancelled
            override fun dispose() { d.cancel() }
        }
    }
    override suspend fun execute(request: ImageRequest): ImageResult =
        SuccessResult(ColorImage(0xFF336699.toInt(), 320, 200), request, DataSource.MEMORY)
    override fun shutdown() = Unit
    override fun newBuilder(): ImageLoader.Builder = throw UnsupportedOperationException()
}

private class RichProbeThreadDetailRepository(private val includeImage: Boolean = false) : ThreadDetailRepository {
    val loadPageCalls = AtomicInteger(0)

    override suspend fun loadPage(
        tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority,
    ): ThreadDetailLoadResult {
        loadPageCalls.incrementAndGet()
        val floors = (1..25).map { i ->
            val blocks = buildList {
                add(ContentBlock.Text(listOf(InlineSpan.Plain("帖子 $tid 第 $i 楼正文内容，用于独立探针验证。"))))
                if (includeImage && i == 1) {
                    add(ContentBlock.Image(fullUrl = "https://www.4d4y.com/forum/attachments/probe_$tid.jpg", thumbUrl = null, fileSizeBytes = 2048L))
                }
            }
            PostFloor(
                postId = "${tid}_$i", floor = i, page = page, uid = "$i", author = "楼层作者$i", avatarUrl = null,
                timePost = "2026-12-02 10:${i.toString().padStart(2, '0')}", isWarned = false, postStatus = null, signature = null, poll = null,
                blocks = blocks,
            )
        }
        return ThreadDetailLoadResult.Success(
            page = ThreadDetailPage(tid, 2, "测试帖子标题 $tid", page, 2, floors, 25, offlinePageMeta(), true),
            filter = filter,
            forumName = forumName,
            threadAuthorId = "1",
        )
    }

    override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
        loadPage(tid, 2, ThreadDetailFilter.All, recordHistory, forumName, priority)
    override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
        loadPage(tid ?: "1001", 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
    override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
    override suspend fun saveReadingPosition(tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?) = Unit
    override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
        floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, false) } }
    override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)
    override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors.map { ThreadDetailFloorItem(it, false) }
    override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?) = floors
    override suspend fun submitPollVote(fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority): PollVoteResult =
        throw UnsupportedOperationException()
}

private class ProbeSmsRepository : SmsRepository {
    private val _cooldown = MutableStateFlow(0L)
    override val cooldownUntilMs: StateFlow<Long> = _cooldown.asStateFlow()
    override fun getRemainingCooldownSeconds(): Int = 0
    override suspend fun getConversations(unreadOnly: Boolean, priority: AccessPriority): MessageResult<SmsListPage> =
        MessageResult.Success(
            SmsListPage(
                items = listOf(
                    SmsConversationItem("42", "对话好友42", null, "12:00", "会话列表摘要42", isNew = true),
                    SmsConversationItem("1", "楼层作者1", null, "11:00", "会话列表摘要1", isNew = false),
                ),
                meta = offlinePageMeta(),
                hasContainer = true,
            ),
        )

    override suspend fun getConversationDetail(uid: String, priority: AccessPriority): MessageResult<SmsDetailPage> =
        MessageResult.Success(
            SmsDetailPage(
                myUid = "42",
                myUsername = "HiUser",
                formhash = "fh",
                messages = listOf(
                    SmsMessageItem(uid, "对话好友$uid", null, "12:01", "短消息对话正文$uid", isNew = false, isMine = false),
                ),
                meta = offlinePageMeta(),
                hasContainer = true,
            ),
        )

    override suspend fun sendSms(uid: String?, username: String?, message: String, priority: AccessPriority): SmsSendOutcome = SmsSendOutcome.Sent
    override suspend fun clearConversation(uid: String, priority: AccessPriority): SmsClearOutcome = SmsClearOutcome.Cleared
}

private class ProbeNotifyRepository : NotifyRepository {
    override val smsUnreadCount: StateFlow<Int> = MutableStateFlow(1)
    override val notifyUnreadCount: StateFlow<Int> = MutableStateFlow(0)
    override val notifications: StateFlow<List<NotifyEntry>> = MutableStateFlow(emptyList())
    override suspend fun getNotifications(priority: AccessPriority): MessageResult<NotifyFeed> =
        MessageResult.Success(NotifyFeed(emptyList(), offlinePageMeta(), hasFeedContainer = true))
    override suspend fun markNotificationRead(key: String) = Unit
    override suspend fun markAllNotificationsRead() = Unit
    override suspend fun pollUnreadCounts(priority: AccessPriority): NotificationPollResult = NotificationPollResult.Failed("offline")
    override fun updateFromPageMeta(promptCounts: PromptCounts) = Unit
    override fun updateSmsUnreadState(unreadConversationUids: Set<String>, unreadCount: Int) = Unit
    override fun markSmsConversationRead(uid: String, hadUnreadMessages: Boolean) = Unit
}

private class ProbeUserRepository : UserRepository {
    override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult =
        UserProfileResult.Success(
            UserProfile(
                uid = uid,
                username = "楼层作者$uid",
                isOnline = true,
                avatarUrl = null,
                formhash = "fh",
                detail = "基本信息\n\n签名：这是用户 $uid 的真实资料页签名\n用户组：VIP",
                meta = offlinePageMeta(),
            ),
        )

    override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult =
        UserThreadsResult.Success(
            uid = uid,
            page = page,
            searchPage = SearchPage(
                searchId = "sid",
                maxPage = 1,
                items = listOf(SearchItem("1001", null, "测试帖子标题 1001", null, "楼层作者$uid", uid, null, "刚刚", "Discovery")),
                meta = offlinePageMeta(),
            ),
        )
}

private class ProbeBlacklistRepository : BlacklistRepository {
    override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
    override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
    override fun isBlocked(username: String): Boolean = false
    override suspend fun syncBlacklist(priority: AccessPriority): BlacklistSyncResult =
        BlacklistSyncResult.Success(BlacklistSnapshot(), isEmptyConfirmed = true)
    override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult =
        BlacklistMutationResult.Success(username, setOf(username))
    override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult =
        BlacklistMutationResult.Success(username, emptySet())
}

private class ProbeFavoriteRepository : FavoriteRepository {
    override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
    override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
    override fun isFavorite(tid: String): Boolean = false
    override fun isAttention(tid: String): Boolean = false
    override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult =
        FavoriteListResult.Success(kind, page, FavoritesListPage(1, emptyList(), offlinePageMeta()))
    override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult =
        FavoriteSyncResult.Success(kind, emptySet(), 1, 1, 1L)
    override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult =
        FavoriteMutationResult.Success(kind, tid, "ok")
    override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult =
        FavoriteMutationResult.Success(kind, tid, "ok")
    override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult =
        FavoriteMutationResult.Success(kind, tid, "ok")
}

private class ProbeBrowseHistoryDao(initialItems: List<BrowseHistoryEntity> = emptyList()) : BrowseHistoryDao {
    private val rows = MutableStateFlow(initialItems)
    override fun observeRecent(limit: Int): Flow<List<BrowseHistoryEntity>> = rows
    override fun observeVisitedTids(): Flow<List<String>> = rows.map { it.map(BrowseHistoryEntity::tid) }
    override suspend fun upsert(entity: BrowseHistoryEntity) = Unit
    override suspend fun delete(tid: String) = Unit
    override suspend fun restore(entity: BrowseHistoryEntity) = Unit
    override suspend fun trimTo(max: Int) = Unit
}

private class ProbeNotificationScheduler : NotificationScheduler {
    override fun syncSchedule(notificationsEnabled: Boolean) = Unit
    override suspend fun syncFromSettings() = Unit
    override fun schedule() = Unit
    override fun cancel() = Unit
}

private class ProbeUpdateController : UpdateController {
    override val state: StateFlow<UpdateState> = MutableStateFlow(UpdateState.Idle)
    override fun autoCheckOnLaunch() = Unit
    override fun checkNow() = Unit
    override fun startUpdate() = Unit
    override fun onInstallPermissionResult() = Unit
    override fun onConfirmIntentLaunched() = Unit
    override fun onConfirmIntentLaunchFailed() = Unit
    override fun cancel() = Unit
    override fun ignoreCurrent() = Unit
    override fun dismiss() = Unit
}

private class ProbePostRepository : PostRepository {
    override val cooldownUntilMs: StateFlow<Long> = MutableStateFlow(0L)
    override fun getRemainingCooldownSeconds(): Int = 0
    override suspend fun fetchPrePost(request: PrePostRequest, priority: AccessPriority): PrePostResult =
        PrePostResult.Success(
            PrePostInfo(
                formhash = "fh", uid = "42", hash = "hash", subject = null, text = "", quoteText = "",
                isDeletable = false, maxUploadFileSizeBytes = 1024 * 1024,
                noticeAuthor = null, noticeAuthorMsg = null, noticeTrimStr = null,
                existingImages = emptyList(), existingAttachments = emptyList(),
                typeId = "0", typeOptions = emptyMap(), meta = offlinePageMeta(),
            ),
        )
    override suspend fun submitPost(request: PostSubmitRequest, priority: AccessPriority): PostSubmitResult = PostSubmitResult.Success("1001")
    override fun observeDraft(key: DraftKey): Flow<DraftEntity?> = flowOf(null)
    override suspend fun saveDraft(key: DraftKey, subject: String, typeId: String, content: String, quotePid: String?, attachments: List<String>) = Unit
    override suspend fun deleteDraft(key: DraftKey) = Unit
}

private class ProbeImageUploadRepository : ImageUploadRepository {
    override fun uploadImage(input: ImageUploadInput, uid: String, hash: String, maxUploadBytes: Int?, priority: AccessPriority): Flow<ImageUploadProgress> =
        flowOf(ImageUploadProgress.Succeeded("1", 100L, true))
}

private class ProbeOriginalDownloader : OriginalImageDownloader {
    override fun download(url: String): Flow<OriginalDownloadState> = flowOf(OriginalDownloadState.Idle)
}

private class ProbeMediaActions : ImageViewerMediaActions {
    override suspend fun saveImage(url: String, cachedFile: File?): Boolean = true
    override suspend fun shareImage(url: String, cachedFile: File?): Boolean = true
}
