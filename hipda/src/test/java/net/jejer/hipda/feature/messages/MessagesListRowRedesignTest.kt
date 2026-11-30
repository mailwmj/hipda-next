package net.jejer.hipda.feature.messages

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.jejer.hipda.data.message.MessageResult
import net.jejer.hipda.data.message.NotifyEntry
import net.jejer.hipda.data.message.NotifyFeed
import net.jejer.hipda.data.message.SmsClearOutcome
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.UiErrorAction
import net.jejer.hipda.parser.message.NotifyItem
import net.jejer.hipda.parser.message.NotifyKind
import net.jejer.hipda.parser.message.SmsConversationItem
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U11 验收自动化行为与像素测试：
 * 1. 短消息空/空白摘要不渲染第二行、行高收紧、头像与文字垂直居中、纯黑下已读/未读发件人均为 `onSurface` 且未读加粗/已读常规；
 * 2. 短消息与提醒时间四档（今日 `HH:mm` / 昨天 / 当年 `MM-dd` / 跨年 `yyyy-MM-dd`）+ 透传（注入时钟，含动态切日）+ `tnum`；
 * 3. 去掉常驻 `⋮`、长按菜单与原 `⋮` 菜单一致且回调正确、清空中转圈占用时间位；
 * 4. 未登录与错误态均不显示「全部已读」，登录后恢复；
 * 5. 顶栏底线静止不可见、滚动后 0.5dp 淡入可见；
 * 6. 未读点位于时间左侧不改变标题/发件人起点 x，提醒引文无 3dp 主色竖条；
 * 7. 窄中栏 `< 300dp` 20dp 内联头像 + 16dp 分隔线，宽栏 40dp 头像 + 68dp 分隔线，选中态隐藏紧邻上下分隔线。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = FeatureScreenshotQualifiers.PHONE_411_891,
)
class MessagesListRowRedesignTest {

    @Test
    fun smsRow_blankSummaryOmitsSecondLine_tightensHeight_centersAvatar_andUsesReadableOnSurfaceAuthor() =
        withAnimatorDurationScale(0f) {
            val smsRepo = FakeSmsRepository(
                initialConversations = listOf(
                    SmsConversationItem("20001", "WithSummary", null, "2026-11-29 09:05", "这是一条有两行摘要内容的测试消息用于撑开第二行高度以对比空摘要行高", isNew = true),
                    SmsConversationItem("20002", "EmptySummary", null, "2026-11-28 18:00", "", isNew = false),
                    SmsConversationItem("20003", "SpacesSummary", null, "2026-06-03 12:00", "   \n\t  ", isNew = false),
                ),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val vm = MessagesListViewModel(smsRepo, FakeNotifyRepository(), FakeAuthRepository(signedIn = true), idleGateway(scope))
            var expectedOnSurface = Color.Unspecified
            var expectedThreadTitleFontSizeSp = 0f
            try {
                setContent {
                    val listState = rememberLazyListState()
                    HiTheme(themeMode = HiThemeMode.DARK, pureBlack = true, seed = HiColorPresets.Brand.toSeed()) {
                        expectedOnSurface = MaterialTheme.colorScheme.onSurface
                        expectedThreadTitleFontSizeSp = HiTheme.typography.threadTitle.fontSize.value
                        MessagesListScreen(
                            entry = ShellSidebarEntry.Sms, isSidebar = false, showBack = false, onBack = null,
                            selectedConversationUid = null, onSelectMessageEntry = {}, onOpenConversation = {},
                            onOpenThread = {}, onOpenUserProfile = { _, _, _ -> }, onOpenLogin = {},
                            contentPadding = PaddingValues(0.dp), listState = listState, viewModel = vm,
                            referenceDate = LocalDate.of(2026, 11, 29),
                        )
                    }
                }
                waitForIdle()

                val withRow = onNodeWithText("WithSummary").fetchSemanticsNode()
                val emptyRow = onNodeWithText("EmptySummary").fetchSemanticsNode()
                val spacesRow = onNodeWithText("SpacesSummary").fetchSemanticsNode()

                // 空/空白摘要不渲染第二行 Text（头像成为独立 clickable 按钮后，整行合并文本仅含发件人、时间与摘要）
                assertEquals(
                    listOf("WithSummary", "09:05", "这是一条有两行摘要内容的测试消息用于撑开第二行高度以对比空摘要行高"),
                    withRow.config[SemanticsProperties.Text].map { it.text },
                )
                assertEquals(
                    listOf("EmptySummary", "昨天"),
                    emptyRow.config[SemanticsProperties.Text].map { it.text },
                )
                assertEquals(
                    listOf("SpacesSummary", "06-03"),
                    spacesRow.config[SemanticsProperties.Text].map { it.text },
                )

                // 空摘要行高明显收紧且与纯空白摘要行高一致
                val withHeightDp = with(density) { withRow.boundsInRoot.height.toDp().value }
                val emptyHeightDp = with(density) { emptyRow.boundsInRoot.height.toDp().value }
                val spacesHeightDp = with(density) { spacesRow.boundsInRoot.height.toDp().value }
                assertTrue("空摘要行高($emptyHeightDp dp)应明显低于带摘要行($withHeightDp dp)", withHeightDp - emptyHeightDp >= 16f)
                assertEquals("纯空白摘要行高应与空串完全一致", emptyHeightDp, spacesHeightDp, 0.5f)

                // 头像与发件人垂直居中
                val emptyAvatar = onNodeWithText("E", useUnmergedTree = true).fetchSemanticsNode()
                val emptyAuthor = onNodeWithText("EmptySummary", useUnmergedTree = true).fetchSemanticsNode()
                assertEquals("空摘要行头像与发件人应垂直居中对齐", emptyAvatar.boundsInRoot.center.y, emptyAuthor.boundsInRoot.center.y, 2f)

                // 发件人字号对齐 HiTheme.typography.threadTitle，未读 onSurface + SemiBold，已读 onSurface + Normal
                val unreadLayout = textLayoutOf(onNodeWithText("WithSummary", useUnmergedTree = true).fetchSemanticsNode())
                val readLayout = textLayoutOf(emptyAuthor)
                assertEquals(expectedThreadTitleFontSizeSp, unreadLayout.layoutInput.style.fontSize.value, 0.01f)
                assertEquals(expectedThreadTitleFontSizeSp, readLayout.layoutInput.style.fontSize.value, 0.01f)
                assertEquals(FontWeight.SemiBold, unreadLayout.layoutInput.style.fontWeight)
                assertEquals(FontWeight.Normal, readLayout.layoutInput.style.fontWeight)
                assertEquals(expectedOnSurface, unreadLayout.layoutInput.style.color)
                assertEquals("纯黑下已读发件人应保持 onSurface 不灰暗", expectedOnSurface, readLayout.layoutInput.style.color)
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun smsAndNotifyRows_formatThreadTimeAllFourTiersAndPassThroughWithInjectedClockAndTnum() =
        withAnimatorDurationScale(0f) {
            val smsRepo = FakeSmsRepository(
                initialConversations = listOf(
                    SmsConversationItem("20001", "TodayUser", null, "2026-11-29 9:05", "今日摘要", isNew = true),
                    SmsConversationItem("20002", "YesterdayUser", null, "2026-11-28 21:40", "昨日摘要", isNew = false),
                    SmsConversationItem("20003", "SameYearUser", null, "2026-6-3 14:20", "当年摘要", isNew = false),
                    SmsConversationItem("20004", "CrossYearUser", null, "2025-12-28 18:32", "跨年摘要", isNew = false),
                    SmsConversationItem("20005", "PassthroughUser", null, "18分钟前", "透传摘要", isNew = false),
                ),
            )
            val notifyRepo = FakeNotifyRepository(
                initialEntries = listOf(
                    NotifyEntry("n1", NotifyItem(NotifyKind.THREAD, "今日提醒", "回复内容", "Alice", "1", null, "101", "1", "2026-11-29 08:30", true), isRead = false),
                    NotifyEntry("n2", NotifyItem(NotifyKind.REPLY, "昨日提醒", "回复内容", "Bob", "2", null, "102", "2", "2026-11-28 19:15", false), isRead = true),
                    NotifyEntry("n3", NotifyItem(NotifyKind.QUOTE, "当年提醒", "", "Cara", "3", null, "103", "3", "2026-3-9 10:00", false, "原帖", "回复"), isRead = true),
                    NotifyEntry("n4", NotifyItem(NotifyKind.SYSTEM, "跨年提醒", "系统消息", null, null, null, null, null, "2024-11-5 11:11", false), isRead = true),
                    NotifyEntry("n5", NotifyItem(NotifyKind.SYSTEM, "透传提醒", "系统消息", null, null, null, null, null, "刚刚", false), isRead = true),
                ),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val vm = MessagesListViewModel(smsRepo, notifyRepo, FakeAuthRepository(signedIn = true), idleGateway(scope))
            var activeEntry by mutableStateOf<ShellSidebarEntry>(ShellSidebarEntry.Sms)
            var refDate by mutableStateOf(LocalDate.of(2026, 11, 29))
            try {
                setContent {
                    val listState = rememberLazyListState()
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        MessagesListScreen(
                            entry = activeEntry, isSidebar = false, showBack = false, onBack = null,
                            selectedConversationUid = null, onSelectMessageEntry = { activeEntry = it },
                            onOpenConversation = {}, onOpenThread = {}, onOpenUserProfile = { _, _, _ -> },
                            onOpenLogin = {}, contentPadding = PaddingValues(0.dp), listState = listState,
                            viewModel = vm, referenceDate = refDate,
                        )
                    }
                }
                waitForIdle()

                // 短消息：四档 + 透传 + tnum
                listOf("09:05", "昨天", "06-03", "2025-12-28", "18分钟前").forEach { expected ->
                    val node = onNodeWithText(expected, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                    assertEquals("时间 $expected 必须启用 tnum", "tnum", textLayoutOf(node).layoutInput.style.fontFeatureSettings)
                }

                // 注入时钟推进 1 天 -> 2026-11-29 变「昨天」，2026-11-28 变「11-28」
                refDate = LocalDate.of(2026, 11, 30)
                waitForIdle()
                onNodeWithText("09:05", useUnmergedTree = true).assertDoesNotExist()
                onNodeWithText("昨天", useUnmergedTree = true).assertIsDisplayed()
                onNodeWithText("11-28", useUnmergedTree = true).assertIsDisplayed()

                // 切到提醒标签并恢复基准日 2026-11-29：四档 + 透传 + tnum
                refDate = LocalDate.of(2026, 11, 29)
                activeEntry = ShellSidebarEntry.Notify
                waitForIdle()
                listOf("08:30", "昨天", "03-09", "2024-11-05", "刚刚").forEach { expected ->
                    val node = onNodeWithText(expected, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                    assertEquals("提醒时间 $expected 必须启用 tnum", "tnum", textLayoutOf(node).layoutInput.style.fontFeatureSettings)
                }
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun smsRow_removesMoreButton_longPressMenuMatchesOldItemsAndCallbacks_andClearingSpinnerReplacesTimeSlot() =
        withAnimatorDurationScale(0f) {
            val clearedUids = mutableListOf<String>()
            val clearGate = CompletableDeferred<SmsClearOutcome>()
            val haptics = mutableListOf<HapticFeedbackType>()
            val smsRepo = FakeSmsRepository(
                initialConversations = listOf(
                    SmsConversationItem("20001", "Alice", null, "2026-11-29 09:05", "你好", isNew = true),
                    SmsConversationItem("20002", "Bob", null, "2026-11-28 18:00", "", isNew = false),
                ),
                onClear = { uid ->
                    clearedUids += uid
                    clearGate.await()
                },
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val vm = MessagesListViewModel(smsRepo, FakeNotifyRepository(), FakeAuthRepository(signedIn = true), idleGateway(scope))
            var primaryArgb = 0
            try {
                setContent {
                    val listState = rememberLazyListState()
                    CompositionLocalProvider(
                        LocalHapticFeedback provides object : HapticFeedback {
                            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                                haptics += hapticFeedbackType
                            }
                        },
                    ) {
                        HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                            primaryArgb = MaterialTheme.colorScheme.primary.toArgb()
                            MessagesListScreen(
                                entry = ShellSidebarEntry.Sms, isSidebar = false, showBack = false, onBack = null,
                                selectedConversationUid = null, onSelectMessageEntry = {}, onOpenConversation = {},
                                onOpenThread = {}, onOpenUserProfile = { _, _, _ -> }, onOpenLogin = {},
                                contentPadding = PaddingValues(0.dp), listState = listState, viewModel = vm,
                                referenceDate = LocalDate.of(2026, 11, 29),
                            )
                        }
                    }
                }
                waitForIdle()

                // 411dp 正常宽也不再显示每行常驻 ⋮
                onNodeWithContentDescription("更多").assertDoesNotExist()
                val timeBoundsBeforeClear = onNodeWithText("09:05", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val beforeClearBmp = onRoot().captureToImage().asAndroidBitmap()
                val timeSlotPrimaryBefore = countColorPixels(
                    beforeClearBmp,
                    left = timeBoundsBeforeClear.left.roundToInt(),
                    top = (timeBoundsBeforeClear.top - with(density) { 4.dp.toPx() }).roundToInt(),
                    right = timeBoundsBeforeClear.right.roundToInt(),
                    bottom = (timeBoundsBeforeClear.bottom + with(density) { 4.dp.toPx() }).roundToInt(),
                    targetArgb = primaryArgb,
                )
                assertEquals("清空前时间位不应绘制主色转圈", 0, timeSlotPrimaryBefore)

                // 长按触发触感并弹出与原 ⋮ 完全一致的菜单项（仅「清空」1 项）
                onNodeWithText("Alice").performTouchInput { longClick() }
                waitForIdle()
                assertEquals(listOf(HapticFeedbackType.LongPress), haptics)
                val popupMenuItems = onAllNodes(
                    SemanticsMatcher("isMenuItemInPopup") { node ->
                        node.config.contains(SemanticsActions.OnClick) &&
                            generateSequence(node) { it.parent }.any { it.config.contains(SemanticsProperties.IsPopup) }
                    },
                ).fetchSemanticsNodes()
                assertEquals(
                    "长按菜单项必须与原 ⋮ 菜单完全一致（仅「清空」）",
                    listOf("清空"),
                    popupMenuItems.map { it.config[SemanticsProperties.Text].joinToString("") { s -> s.text } },
                )
                onNodeWithText("清空").assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithText("清空与 Alice 的全部短消息？").assertIsDisplayed()
                onNodeWithText("取消").assertIsDisplayed().performClick()
                waitForIdle()
                assertTrue("取消清空不得触发回调", clearedUids.isEmpty())

                // 再次长按并确认清空：清空中转圈占用时间位（原时间隐藏、原时间位绘出主色转圈且再次长按不再弹窗）
                onNodeWithText("Alice").performTouchInput { longClick() }
                waitForIdle()
                onNodeWithText("清空").performClick()
                waitForIdle()
                onNodeWithText("清空").performClick()
                waitForIdle()

                onNodeWithText("09:05", useUnmergedTree = true).assertDoesNotExist()
                val clearingBmp = onRoot().captureToImage().asAndroidBitmap()
                val timeSlotPrimaryDuringClear = countColorPixels(
                    clearingBmp,
                    left = (timeBoundsBeforeClear.right - with(density) { 20.dp.toPx() }).roundToInt(),
                    top = (timeBoundsBeforeClear.top - with(density) { 4.dp.toPx() }).roundToInt(),
                    right = (timeBoundsBeforeClear.right + with(density) { 2.dp.toPx() }).roundToInt(),
                    bottom = (timeBoundsBeforeClear.bottom + with(density) { 4.dp.toPx() }).roundToInt(),
                    targetArgb = primaryArgb,
                    tolerance = 35,
                )
                assertTrue(
                    "清空转圈应绘制在时间位（原时间右缘区域），实际主色像素=$timeSlotPrimaryDuringClear",
                    timeSlotPrimaryDuringClear >= 20,
                )

                // 清空中禁止再次触发长按菜单
                onNodeWithText("Alice").performTouchInput { longClick() }
                waitForIdle()
                onNodeWithText("清空").assertDoesNotExist()

                // 完成清空后该会话移除
                clearGate.complete(SmsClearOutcome.Cleared)
                waitUntil { vm.uiState.value.sms.clearingUid == null && vm.uiState.value.sms.items.none { it.uid == "20001" } }
                waitForIdle()
                assertEquals(listOf("20001"), clearedUids)
                onNodeWithText("Alice").assertDoesNotExist()
                onNodeWithText("Bob").assertIsDisplayed()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun notifyTopBar_hidesMarkAllReadWhenSignedOutOrError_showsWhenLoggedInLoaded() =
        withAnimatorDurationScale(0f) {
            val failNotify = AtomicBoolean(false)
            val loadedEntries = listOf(
                NotifyEntry("n1", NotifyItem(NotifyKind.THREAD, "测试提醒", "Alice 回复了您", "Alice", "1", null, "101", "1", "2026-11-29 10:00", true), isRead = false),
            )
            val entriesFlow = kotlinx.coroutines.flow.MutableStateFlow<List<NotifyEntry>>(emptyList())
            val unreadFlow = kotlinx.coroutines.flow.MutableStateFlow(0)
            val baseNotifyRepo = FakeNotifyRepository(initialEntries = emptyList())
            val notifyRepo = object : net.jejer.hipda.data.message.NotifyRepository by baseNotifyRepo {
                override val notifications = entriesFlow
                override val notifyUnreadCount = unreadFlow
                override suspend fun getNotifications(priority: AccessPriority): MessageResult<NotifyFeed> {
                    if (failNotify.get()) return MessageResult.Error("network")
                    entriesFlow.value = loadedEntries
                    unreadFlow.value = loadedEntries.count { !it.isRead }
                    return MessageResult.Success(NotifyFeed(loadedEntries, fakePageMeta(), hasFeedContainer = true))
                }
            }
            val authRepo = FakeAuthRepository(signedIn = false)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val vm = MessagesListViewModel(FakeSmsRepository(), notifyRepo, authRepo, idleGateway(scope))
            try {
                setContent {
                    val listState = rememberLazyListState()
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        MessagesListScreen(
                            entry = ShellSidebarEntry.Notify, isSidebar = false, showBack = false, onBack = null,
                            selectedConversationUid = null, onSelectMessageEntry = {}, onOpenConversation = {},
                            onOpenThread = {}, onOpenUserProfile = { _, _, _ -> }, onOpenLogin = {},
                            contentPadding = PaddingValues(0.dp), listState = listState, viewModel = vm,
                            referenceDate = LocalDate.of(2026, 11, 29),
                        )
                    }
                }
                waitForIdle()

                // 1. 未登录：不显示「全部已读」
                onNodeWithText("需要登录才能查看").assertIsDisplayed()
                onNodeWithText("全部已读").assertDoesNotExist()

                // 2. 已登录但接口失败进入错误态：同样不显示「全部已读」
                failNotify.set(true)
                authRepo.signIn(net.jejer.hipda.data.account.SavedAccount("10000", "HiUser", "0".repeat(32), lastLoginAt = 100L))
                waitForIdle()
                assertEquals(UiErrorAction.Retry, vm.uiState.value.notify.error?.action)
                onNodeWithText("重试").assertIsDisplayed()
                onNodeWithText("全部已读").assertDoesNotExist()

                // 3. 重试恢复正常后显示且可用
                failNotify.set(false)
                onNodeWithText("重试").performClick()
                waitForIdle()
                assertTrue(vm.uiState.value.notify.error == null && vm.uiState.value.notify.entries.isNotEmpty())
                onNodeWithText("全部已读").assertIsDisplayed().assertIsEnabled()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun messagesTopBar_bottomDividerHiddenAtRest_fadesInOnScroll() = withAnimatorDurationScale(1f) {
        var scrolled by mutableStateOf(false)
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                Box(Modifier.fillMaxWidth().testTag("msg_top_bar_host")) {
                    MessagesSolidTopBarFrame(
                        title = "短消息", showBack = false, onBack = null, isScrolled = scrolled,
                    )
                }
            }
        }
        waitForIdle()

        fun bottomLineDelta(): Int {
            val bmp = onNodeWithTag("msg_top_bar_host").captureToImage().asAndroidBitmap()
            val yDiv = bmp.height - 1
            val yAbove = (bmp.height - 4).coerceAtLeast(0)
            return maxChannelDelta(bmp.getPixel(bmp.width / 2, yDiv), bmp.getPixel(bmp.width / 2, yAbove))
        }

        assertEquals("静止态消息顶栏底线必须完全不可见（delta=0）", 0, bottomLineDelta())

        mainClock.autoAdvance = false
        try {
            scrolled = true
            Snapshot.sendApplyNotifications()
            repeat(3) { mainClock.advanceTimeByFrame() }
            val midDelta = bottomLineDelta()
            mainClock.advanceTimeBy(1_000L)
            val settledDelta = bottomLineDelta()
            assertTrue("滚动后顶栏底线必须淡入可见（settledDelta=$settledDelta）", settledDelta >= 10)
            assertTrue("底线淡入过程应平滑而非瞬跳（midDelta=$midDelta, settledDelta=$settledDelta）", midDelta in 1 until settledDelta)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    @Test
    fun messagesListScreen_realListScrollRevealsTopBarDivider() = withAnimatorDurationScale(0f) {
        val items = (1..20).map { i ->
            SmsConversationItem("200$i", "User$i", null, "2026-11-29 09:${"%02d".format(i)}", "第 $i 条摘要", isNew = i == 1)
        }
        val smsRepo = FakeSmsRepository(initialConversations = items)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vm = MessagesListViewModel(smsRepo, FakeNotifyRepository(), FakeAuthRepository(signedIn = true), idleGateway(scope))
        var capturedListState: LazyListState? = null
        var surfaceArgb = 0
        var surfaceContainerArgb = 0
        try {
            setContent {
                val listState = rememberLazyListState()
                capturedListState = listState
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    surfaceArgb = MaterialTheme.colorScheme.surface.toArgb()
                    surfaceContainerArgb = MaterialTheme.colorScheme.surfaceContainer.toArgb()
                    MessagesListScreen(
                        entry = ShellSidebarEntry.Sms, isSidebar = true, showBack = false, onBack = null,
                        selectedConversationUid = null, onSelectMessageEntry = {}, onOpenConversation = {},
                        onOpenThread = {}, onOpenUserProfile = { _, _, _ -> }, onOpenLogin = {},
                        contentPadding = PaddingValues(0.dp), listState = listState, viewModel = vm,
                        referenceDate = LocalDate.of(2026, 11, 29),
                    )
                }
            }
            waitForIdle()

            val dividerY = with(density) { 48.dp.toPx().roundToInt() }
            val restBmp = onRoot().captureToImage().asAndroidBitmap()
            assertEquals(
                "列表静止在顶部时顶栏 48dp 底缘应与背景完全一致",
                0,
                maxChannelDelta(restBmp.getPixel(restBmp.width / 2, dividerY), surfaceArgb),
            )

            runOnIdle { requireNotNull(capturedListState).requestScrollToItem(3, 20) }
            waitForIdle()
            val scrolledBmp = onRoot().captureToImage().asAndroidBitmap()
            val scrolledDelta = maxChannelDelta(scrolledBmp.getPixel(scrolledBmp.width / 2, dividerY), surfaceContainerArgb)
            assertTrue("列表滚动后顶栏 48dp 底缘应显示 0.5dp 底线（delta=$scrolledDelta）", scrolledDelta >= 10)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun unreadDot_doesNotShiftTitleStartX_andNotifyQuoteHasNoPrimaryStripe() = withAnimatorDurationScale(0f) {
        val smsRepo = FakeSmsRepository(
            initialConversations = listOf(
                SmsConversationItem("20001", "UnreadSender", null, "2026-11-29 09:05", "未读短消息", isNew = true),
                SmsConversationItem("20002", "ReadSender", null, "2026-11-28 18:00", "已读短消息", isNew = false),
            ),
        )
        val notifyRepo = FakeNotifyRepository(
            initialEntries = listOf(
                NotifyEntry(
                    "n1",
                    NotifyItem(NotifyKind.QUOTE, "未读引用标题", "", "linus_cn", "1", null, "101", "1", "2026-11-29 10:15", true, "被引用的原帖正文", "赞同楼上看法"),
                    isRead = false,
                ),
                NotifyEntry(
                    "n2",
                    NotifyItem(NotifyKind.THREAD, "已读普通标题", "shutter_bug 回复了您的帖子", "shutter_bug", "2", null, "102", "2", "2026-11-28 08:00", false),
                    isRead = true,
                ),
            ),
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vm = MessagesListViewModel(smsRepo, notifyRepo, FakeAuthRepository(signedIn = true), idleGateway(scope))
        var activeEntry by mutableStateOf<ShellSidebarEntry>(ShellSidebarEntry.Notify)
        var primaryArgb = 0
        try {
            setContent {
                val listState = rememberLazyListState()
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    primaryArgb = MaterialTheme.colorScheme.primary.toArgb()
                    MessagesListScreen(
                        entry = activeEntry, isSidebar = false, showBack = false, onBack = null,
                        selectedConversationUid = null, onSelectMessageEntry = { activeEntry = it },
                        onOpenConversation = {}, onOpenThread = {}, onOpenUserProfile = { _, _, _ -> },
                        onOpenLogin = {}, contentPadding = PaddingValues(0.dp), listState = listState,
                        viewModel = vm, referenceDate = LocalDate.of(2026, 11, 29),
                    )
                }
            }
            waitForIdle()

            // 1. 提醒行：未读与已读标题起点 x 完全一致
            val unreadTitle = onNodeWithText("未读引用标题", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val readTitle = onNodeWithText("已读普通标题", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            assertEquals("提醒行未读点不得改变标题起点 x", readTitle.boundsInRoot.left, unreadTitle.boundsInRoot.left, 0.5f)

            val notifyBmp = onRoot().captureToImage().asAndroidBitmap()
            val titleBandPrimaryLeft = countColorPixels(
                notifyBmp,
                left = (unreadTitle.boundsInRoot.left - with(density) { 14.dp.toPx() }).roundToInt(),
                top = unreadTitle.boundsInRoot.top.roundToInt(),
                right = unreadTitle.boundsInRoot.left.roundToInt(),
                bottom = unreadTitle.boundsInRoot.bottom.roundToInt(),
                targetArgb = primaryArgb,
            )
            assertEquals("提醒标题左侧不得再绘制未读主色圆点", 0, titleBandPrimaryLeft)

            // 未读点位于时间左侧
            val notifyTime = onNodeWithText("10:15", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val dotLeftOfTime = countColorPixels(
                notifyBmp,
                left = (notifyTime.boundsInRoot.left - with(density) { 18.dp.toPx() }).roundToInt(),
                top = notifyTime.boundsInRoot.top.roundToInt(),
                right = notifyTime.boundsInRoot.left.roundToInt(),
                bottom = notifyTime.boundsInRoot.bottom.roundToInt(),
                targetArgb = primaryArgb,
            )
            assertTrue("提醒未读主色圆点应渲染在时间左侧，实际像素=$dotLeftOfTime", dotLeftOfTime >= 40)

            // 提醒引文左侧不得再绘制 3dp 主色竖条
            val quoteText = onNodeWithText("被引用的原帖正文", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val quoteStripePrimary = countColorPixels(
                notifyBmp,
                left = (quoteText.boundsInRoot.left - with(density) { 12.dp.toPx() }).roundToInt(),
                top = (quoteText.boundsInRoot.top - with(density) { 6.dp.toPx() }).roundToInt(),
                right = quoteText.boundsInRoot.left.roundToInt(),
                bottom = (quoteText.boundsInRoot.bottom + with(density) { 6.dp.toPx() }).roundToInt(),
                targetArgb = primaryArgb,
                tolerance = 90,
            )
            assertEquals("提醒引文块左侧不得保留 3dp 主色竖条", 0, quoteStripePrimary)

            // 2. 短消息行：未读与已读发件人起点 x 完全一致，未读点位于时间左侧
            activeEntry = ShellSidebarEntry.Sms
            waitForIdle()
            val unreadAuthor = onNodeWithText("UnreadSender", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val readAuthor = onNodeWithText("ReadSender", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            assertEquals("短消息行未读点不得改变发件人起点 x", readAuthor.boundsInRoot.left, unreadAuthor.boundsInRoot.left, 0.5f)
            val smsBmp = onRoot().captureToImage().asAndroidBitmap()
            val smsTime = onNodeWithText("09:05", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val smsDotLeftOfTime = countColorPixels(
                smsBmp,
                left = (smsTime.boundsInRoot.left - with(density) { 18.dp.toPx() }).roundToInt(),
                top = smsTime.boundsInRoot.top.roundToInt(),
                right = smsTime.boundsInRoot.left.roundToInt(),
                bottom = smsTime.boundsInRoot.bottom.roundToInt(),
                targetArgb = primaryArgb,
            )
            assertTrue("短消息未读主色圆点应渲染在时间左侧，实际像素=$smsDotLeftOfTime", smsDotLeftOfTime >= 40)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun smsList_compactWidth20dpInlineAvatarAnd16dpDivider_andSelectedRowHidesAdjacentDividers() =
        withAnimatorDurationScale(0f) {
            val smsRepo = FakeSmsRepository(
                initialConversations = listOf(
                    SmsConversationItem("20001", "AlphaUser", null, "2026-11-29 09:05", "首行摘要", isNew = false),
                    SmsConversationItem("20002", "SelectedUser", null, "2026-11-28 18:00", "选中行摘要", isNew = false),
                    SmsConversationItem("20003", "ThirdUser", null, "2026-11-20 12:00", "第三行摘要", isNew = false),
                    SmsConversationItem("20004", "FourthUser", null, "2025-12-28 18:32", "第四行摘要", isNew = false),
                ),
            )
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val vm = MessagesListViewModel(smsRepo, FakeNotifyRepository(), FakeAuthRepository(signedIn = true), idleGateway(scope))
            var paneWidthDp by mutableStateOf(411.dp)
            var selectedUid by mutableStateOf<String?>("20002")
            var surfaceArgb = 0
            try {
                setContent {
                    val listState = rememberLazyListState()
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        surfaceArgb = MaterialTheme.colorScheme.surface.toArgb()
                        Box(Modifier.width(paneWidthDp).fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                            MessagesListScreen(
                                entry = ShellSidebarEntry.Sms, isSidebar = true, showBack = false, onBack = null,
                                selectedConversationUid = selectedUid, onSelectMessageEntry = {}, onOpenConversation = {},
                                onOpenThread = {}, onOpenUserProfile = { _, _, _ -> }, onOpenLogin = {},
                                contentPadding = PaddingValues(0.dp), listState = listState, viewModel = vm,
                                referenceDate = LocalDate.of(2026, 11, 29),
                            )
                        }
                    }
                }
                waitForIdle()

                // 1. 411dp 标准宽：40dp 头像（中心 x=36dp）、正文起点 68dp、选中行隐藏上下紧邻分隔线、非选中分隔线内缩 68dp
                val firstAvatar = onNodeWithText("A", useUnmergedTree = true).fetchSemanticsNode()
                val firstAuthor = onNodeWithText("AlphaUser", useUnmergedTree = true).fetchSemanticsNode()
                val firstSummary = onNodeWithText("首行摘要", useUnmergedTree = true).fetchSemanticsNode()
                assertEquals("标准宽 40dp 头像中心 x 应为 36dp", 36f, with(density) { firstAvatar.boundsInRoot.center.x.toDp().value }, 1.5f)
                assertEquals("标准宽正文起点应为 68dp", 68f, with(density) { firstAuthor.boundsInRoot.left.toDp().value }, 1.5f)
                assertEquals("标准宽摘要起点应为 68dp", 68f, with(density) { firstSummary.boundsInRoot.left.toDp().value }, 1.5f)

                val row0Bounds = onNodeWithText("AlphaUser").fetchSemanticsNode().boundsInRoot
                val row1Bounds = onNodeWithText("SelectedUser").fetchSemanticsNode().boundsInRoot
                val row2Bounds = onNodeWithText("ThirdUser").fetchSemanticsNode().boundsInRoot
                val row3Bounds = onNodeWithText("FourthUser").fetchSemanticsNode().boundsInRoot
                val wideBmp = onRoot().captureToImage().asAndroidBitmap()
                val xAfter68 = with(density) { 100.dp.toPx().roundToInt() }
                val xBefore68 = with(density) { 40.dp.toPx().roundToInt() }

                assertEquals(
                    "选中行上方分隔线必须隐藏",
                    0,
                    maxLineDeltaInGap(wideBmp, xAfter68, row0Bounds.bottom.roundToInt(), row1Bounds.top.roundToInt(), surfaceArgb),
                )
                assertEquals(
                    "选中行下方分隔线必须隐藏",
                    0,
                    maxLineDeltaInGap(wideBmp, xAfter68, row1Bounds.bottom.roundToInt(), row2Bounds.top.roundToInt(), surfaceArgb),
                )
                val unselectedGapDelta = maxLineDeltaInGap(wideBmp, xAfter68, row2Bounds.bottom.roundToInt(), row3Bounds.top.roundToInt(), surfaceArgb)
                assertTrue("非选中行之间应绘制 0.5dp 分隔线（delta=$unselectedGapDelta）", unselectedGapDelta >= 8)
                assertEquals(
                    "标准宽分隔线在 68dp 之前必须内缩留空",
                    0,
                    maxLineDeltaInGap(wideBmp, xBefore68, row2Bounds.bottom.roundToInt(), row3Bounds.top.roundToInt(), surfaceArgb),
                )

                // 2. 274dp 窄中栏（< 300dp）：20dp 内联头像（中心 x=26dp、发件人起点 42dp）、正文起点 16dp、分隔线内缩 16dp
                selectedUid = null
                paneWidthDp = 274.dp
                waitForIdle()
                val compactAvatar = onNodeWithText("A", useUnmergedTree = true).fetchSemanticsNode()
                val compactSummary = onNodeWithText("首行摘要", useUnmergedTree = true).fetchSemanticsNode()
                val compactAuthor = onNodeWithText("AlphaUser", useUnmergedTree = true).fetchSemanticsNode()
                assertEquals("窄中栏 20dp 头像中心 x 应为 26dp", 26f, with(density) { compactAvatar.boundsInRoot.center.x.toDp().value }, 1.5f)
                assertEquals("窄中栏发件人应紧接 20dp 内联头像+6dp 间距（起点 42dp）", 42f, with(density) { compactAuthor.boundsInRoot.left.toDp().value }, 1.5f)
                assertEquals("窄中栏内联头像应与发件人同行居中", compactAvatar.boundsInRoot.center.y, compactAuthor.boundsInRoot.center.y, 2f)
                assertEquals("窄中栏正文起点应为 16dp", 16f, with(density) { compactSummary.boundsInRoot.left.toDp().value }, 1.5f)

                val cRow2 = onNodeWithText("ThirdUser").fetchSemanticsNode().boundsInRoot
                val cRow3 = onNodeWithText("FourthUser").fetchSemanticsNode().boundsInRoot
                val compactBmp = onRoot().captureToImage().asAndroidBitmap()
                val xAfter16 = with(density) { 40.dp.toPx().roundToInt() }
                val xBefore16 = with(density) { 8.dp.toPx().roundToInt() }
                assertTrue(
                    "窄中栏分隔线在 16dp 后应可见",
                    maxLineDeltaInGap(compactBmp, xAfter16, cRow2.bottom.roundToInt(), cRow3.top.roundToInt(), surfaceArgb) >= 8,
                )
                assertEquals(
                    "窄中栏分隔线在 16dp 之前必须内缩留空",
                    0,
                    maxLineDeltaInGap(compactBmp, xBefore16, cRow2.bottom.roundToInt(), cRow3.top.roundToInt(), surfaceArgb),
                )
            } finally {
                scope.cancel()
            }
        }

    private fun textLayoutOf(node: androidx.compose.ui.semantics.SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    private fun maxChannelDelta(a: Int, b: Int): Int = maxOf(
        abs(android.graphics.Color.red(a) - android.graphics.Color.red(b)),
        abs(android.graphics.Color.green(a) - android.graphics.Color.green(b)),
        abs(android.graphics.Color.blue(a) - android.graphics.Color.blue(b)),
    )

    private fun maxLineDeltaInGap(bmp: Bitmap, x: Int, fromY: Int, toY: Int, bgArgb: Int): Int {
        val clampedX = x.coerceIn(0, bmp.width - 1)
        val startY = (fromY + 1).coerceIn(0, bmp.height - 1)
        val endY = (toY - 1).coerceIn(startY + 1, bmp.height)
        var maxDelta = 0
        for (y in startY until endY) {
            maxDelta = maxOf(maxDelta, maxChannelDelta(bmp.getPixel(clampedX, y), bgArgb))
        }
        return maxDelta
    }

    private fun countColorPixels(
        bmp: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        targetArgb: Int,
        tolerance: Int = 20,
    ): Int {
        val x0 = left.coerceIn(0, bmp.width)
        val x1 = right.coerceIn(x0, bmp.width)
        val y0 = top.coerceIn(0, bmp.height)
        val y1 = bottom.coerceIn(y0, bmp.height)
        var count = 0
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                if (maxChannelDelta(bmp.getPixel(x, y), targetArgb) <= tolerance) count++
            }
        }
        return count
    }

    private fun idleGateway(scope: CoroutineScope): SiteAccessGateway =
        SiteAccessGateway(OkHttpClient(), ChallengeDetector(), ChallengeSolver { SolveResult.Cancelled }, clock = System::currentTimeMillis, gatewayScope = scope)
}
