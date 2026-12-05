package net.jejer.hipda.feature.common

import android.Manifest
import android.app.Application
import android.net.ConnectivityManager
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import coil3.request.ErrorResult
import java.time.LocalDate
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.local.DraftEntity
import net.jejer.hipda.data.local.DraftKey
import net.jejer.hipda.data.post.PostSubmitResult
import net.jejer.hipda.data.post.PrePostResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.ForumSwitchStyle
import net.jejer.hipda.data.threadlist.ThreadListItem
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.compose.*
import net.jejer.hipda.feature.forum.*
import net.jejer.hipda.feature.imageviewer.*
import net.jejer.hipda.feature.mine.MineMenuScreen
import net.jejer.hipda.feature.settings.*
import net.jejer.hipda.feature.threaddetail.PostFloorCard
import net.jejer.hipda.feature.threaddetail.ThreadDetailTopBar
import net.jejer.hipda.feature.threaddetail.body.PostBodyRenderer
import net.jejer.hipda.feature.threaddetail.chrome.ThreadBottomToolbar
import net.jejer.hipda.feature.threaddetail.interact.QuoteBlock
import net.jejer.hipda.feature.threaddetail.interact.ThreadPollCard
import net.jejer.hipda.feature.threaddetail.media.ImageAspectRatioCache
import net.jejer.hipda.feature.threaddetail.media.PostImageBlock
import net.jejer.hipda.feature.threaddetail.media.configureTestNetworkState
import net.jejer.hipda.parser.threadlist.ThreadSummary
import net.jejer.hipda.parser.threaddetail.*
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.*
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.HiGlassBlurActive
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.rememberHiGlassState
import net.jejer.hipda.ui.designsystem.topbar.HiSolidTopBar
import net.jejer.hipda.ui.shell.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U23 30sp（`STEP_10`）× 系统字体缩放 `1.3` 核心排版验收测试（覆盖 `411dp`、`340dp` 与 `891×411dp` 矮屏弹键盘）：
 * 1. 帖子列表行（`ThreadListRow`）
 * 2. 楼层头（`PostFloorCard`）
 * 3. 引用块（`QuoteBlock`）
 * 4. 正文图片占位/失败重试、附件/跳楼/提示块与投票卡（`PostImageBlock`/`PostBodyRenderer`/`ThreadPollCard`）
 * 5. 完整编辑器（`FullEditorScreen`）
 * 6. 看图顶栏/底栏/GIF 角标/失败页（`ImageViewerChrome`/`ImageViewerPage`）
 * 7. 快速回复面板常规窗与 `891×411` 矮屏弹键盘态（`QuickReplySheet`）
 * 8. 壳层、全部 48dp 顶栏与非正文界面抽检（`AccountManagementOverlay`、`MineMenuScreen`、`SettingsScreens`、`ForumTopBar`、`ThreadDetailTopBar`、`HiSolidTopBar`、`HiNavigationSidebar`、`ThreadBottomToolbar`）
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class FontSize30SpLayoutTest {

    @Before
    fun setupPermissionsAndNetwork() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        configureTestNetworkState(app, metered = false, restrictStatus = ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        ImageAspectRatioCache.Default.clear()
    }

    // ---- 1. 帖子列表行（411dp & 340dp） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun threadListRow_w411_step10_scale130_titleAndMetaUnclippedAndNonOverlapping() =
        assertThreadListRowAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun threadListRow_w340_step10_scale130_titleAndMetaUnclippedAndNonOverlapping() =
        assertThreadListRowAt30Sp()

    private fun assertThreadListRowAt30Sp() = withAnimatorDurationScale(0f) {
        val item = ThreadListItem(
            summary = ThreadSummary(
                tid = "9001",
                title = "【置顶长标题测试】大字号三十号叠加一点三倍系统缩放下必须两行省略且内联置顶图钉不裁切不重叠",
                titleColor = null,
                typeName = "讨论",
                isSticky = true,
                isNew = false,
                isPoll = true,
                author = "长用户名测试账号_HiPDA",
                authorId = "1001",
                avatarUrl = null,
                timeCreate = "2025-11-20",
                timeUpdate = "2025-11-20",
                lastPostAuthor = "reply_user",
                replyCountText = "128",
                viewCountText = "6.4k",
                withPic = false,
                maxPage = 5,
            ),
            isVisited = false,
        )
        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                    Column(Modifier.fillMaxWidth()) {
                        ThreadListRow(
                            item = item,
                            rowIndex = 1,
                            selected = false,
                            compactLayout = false,
                            onClick = {},
                            referenceDate = LocalDate.of(2026, 11, 30),
                            modifier = Modifier.testTag("thread_row"),
                        )
                    }
                }
            }
        }
        waitForIdle()

        val rowBounds = onNodeWithTag("thread_row").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val titleNode = onNodeWithText("【置顶长标题测试】", substring = true, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val titleLayout = getTextLayoutResult(titleNode)
        assertEquals("列表标题字号应为 30sp", 30.sp, titleLayout.layoutInput.style.fontSize)
        assertEquals("超长标题应最多 2 行省略", 2, titleLayout.lineCount)
        assertTrue("第 2 行应正常省略", titleLayout.isLineEllipsized(1))
        assertRenderedLinesUnclipped("列表标题", titleNode, titleLayout)
        assertContainedIn("列表标题", titleNode.boundsInRoot, rowBounds)

        val authorNode = onNodeWithText("长用户名测试账号_HiPDA", substring = true, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val countNode = onNodeWithText("128/6.4k", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val timeNode = onNodeWithText("2025-11-20", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()

        val authorLayout = getTextLayoutResult(authorNode)
        val countLayout = getTextLayoutResult(countNode)
        val timeLayout = getTextLayoutResult(timeNode)
        assertEquals("元信息 bodySmall 必须封顶在 13sp", 13.sp, authorLayout.layoutInput.style.fontSize)
        assertRenderedLinesUnclipped("作者元信息", authorNode, authorLayout)
        assertFalse("计数不得纵向溢出", countLayout.didOverflowHeight)
        assertFalse("时间不得纵向溢出", timeLayout.didOverflowHeight)
        assertTrue("作者名在窄窗下仍必须可见（>= 3 个字符）", authorLayout.getLineEnd(0, visibleEnd = true) >= 3)
        assertTrue("作者区宽应 >= 48dp", with(density) { authorNode.boundsInRoot.width.toDp() } >= 48.dp)

        assertContainedIn("作者元信息", authorNode.boundsInRoot, rowBounds)
        assertContainedIn("回复/查看计数", countNode.boundsInRoot, rowBounds)
        assertContainedIn("发布时间", timeNode.boundsInRoot, rowBounds)
        assertNoHorizontalOverlap("作者元信息", authorNode.boundsInRoot, "回复计数", countNode.boundsInRoot)
        assertNoHorizontalOverlap("回复计数", countNode.boundsInRoot, "时间", timeNode.boundsInRoot)
        assertTrue("标题与元信息行不得纵向重叠", titleNode.boundsInRoot.bottom <= authorNode.boundsInRoot.top + 1f)
    }

    // ---- 2. 楼层头（411dp & 340dp） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun postFloorCard_w411_step10_scale130_headerUnclippedNonOverlappingAndTouchTargets48dp() =
        assertPostFloorCardAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun postFloorCard_w340_step10_scale130_headerUnclippedNonOverlappingAndTouchTargets48dp() =
        assertPostFloorCardAt30Sp()

    private fun assertPostFloorCardAt30Sp() = withAnimatorDurationScale(0f) {
        val floor = PostFloor(
            postId = "53529001",
            floor = 128,
            page = 1,
            uid = "1001",
            author = "veteran_long_username_2026",
            avatarUrl = null,
            timePost = "2026-11-30 21:45",
            isWarned = true,
            postStatus = null,
            signature = null,
            poll = null,
            blocks = listOf(ContentBlock.Text(listOf(InlineSpan.Plain("正文使用 30sp 适老化大字号渲染，确保多行换行自然且不与楼层头重叠。")))),
        )
        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                    val listState = rememberLazyListState()
                    PostFloorCard(
                        item = ThreadDetailFloorItem(floor = floor, isAuthorBlocked = false),
                        isOp = true,
                        listState = listState,
                        onOpenImageViewer = {},
                        onAuthorClick = { _, _ -> },
                        onWarningClick = {},
                        modifier = Modifier.testTag("floor_card"),
                    )
                }
            }
        }
        waitForIdle()

        val cardBounds = onNodeWithTag("floor_card").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val authorZone = onNodeWithContentDescription("veteran_long_username_2026，楼主，2026-11-30 21:45").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val warnZone = onNodeWithContentDescription("128楼，查看警告记录").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("作者区热区高度应 >= 48dp", with(density) { authorZone.height.toDp() } >= 48.dp)
        assertTrue("警告角标热区宽应 >= 48dp", with(density) { warnZone.width.toDp() } >= 48.dp)
        assertTrue("警告角标热区高应 >= 48dp", with(density) { warnZone.height.toDp() } >= 48.dp)

        val authorText = onNodeWithText("veteran_long_username_2026", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val opText = onNodeWithText("楼主", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val timeText = onNodeWithText("2026-11-30 21:45", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val floorText = onNodeWithText("128楼", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val bodyText = onNodeWithText("正文使用 30sp", substring = true, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()

        listOf("作者" to authorText, "楼主" to opText, "时间" to timeText, "楼层号" to floorText, "正文" to bodyText).forEach { (label, node) ->
            val layout = getTextLayoutResult(node)
            assertRenderedLinesUnclipped(label, node, layout)
            assertContainedIn(label, node.boundsInRoot, cardBounds)
        }
        assertEquals("正文应使用 30sp", 30.sp, getTextLayoutResult(bodyText).layoutInput.style.fontSize)
        assertNoHorizontalOverlap("作者名", authorText.boundsInRoot, "楼主角标", opText.boundsInRoot)
        assertNoHorizontalOverlap("作者点击区", authorZone, "警告角标", warnZone)
        assertTrue("作者行与时间行不得纵向重叠", authorText.boundsInRoot.bottom <= timeText.boundsInRoot.top + 1f)
        assertTrue("楼层头与正文不得纵向重叠", authorZone.bottom <= bodyText.boundsInRoot.top + 1f)
    }

    // ---- 3. 引用块（411dp & 340dp） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun quoteBlock_w411_step10_scale130_collapsedAndExpandedUnclipped() = assertQuoteBlockAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun quoteBlock_w340_step10_scale130_collapsedAndExpandedUnclipped() = assertQuoteBlockAt30Sp()

    private fun assertQuoteBlockAt30Sp() = withAnimatorDurationScale(0f) {
        val longQuote = ContentBlock.Quote(
            authorAndTime = "linus_hi 发表于 2026-11-30 21:05",
            contentHtml = "",
            contentText = (1..8).joinToString(" ") { "第${it}句较长的引用正文内容用于触发超过四行折叠并验证展开收起按钮布局不重叠不裁切。" },
            targetTid = "2602293",
            targetPid = "53529001",
        )
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                Box(Modifier.fillMaxWidth().padding(16.dp)) {
                    QuoteBlock(quote = longQuote, onJumpToFloor = { _, _ -> }, modifier = Modifier.testTag("quote_card"))
                }
            }
        }
        waitForIdle()

        val cardCollapsed = onNodeWithTag("quote_card").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val author = onNodeWithText("linus_hi 发表于 2026-11-30 21:05", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val body = onNodeWithText("第1句", substring = true, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val expandBtn = onNodeWithText("展开", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()

        val bodyCollapsedLayout = getTextLayoutResult(body)
        assertEquals("折叠态应限制为 4 行", 4, bodyCollapsedLayout.lineCount)
        assertTrue("折叠态第 4 行应省略", bodyCollapsedLayout.isLineEllipsized(3))
        assertRenderedLinesUnclipped("引用正文", body, bodyCollapsedLayout)
        assertContainedIn("引用作者", author.boundsInRoot, cardCollapsed)
        assertContainedIn("引用正文", body.boundsInRoot, cardCollapsed)
        assertContainedIn("展开按钮", expandBtn.boundsInRoot, cardCollapsed)
        assertTrue("作者与正文不得重叠", author.boundsInRoot.bottom <= body.boundsInRoot.top + 1f)
        assertTrue("正文与展开按钮不得重叠", body.boundsInRoot.bottom <= expandBtn.boundsInRoot.top + 1f)

        onNodeWithText("展开").performClick()
        waitForIdle()

        val cardExpanded = onNodeWithTag("quote_card").fetchSemanticsNode().boundsInRoot
        assertTrue("展开后引用块应自适应增高", cardExpanded.height > cardCollapsed.height)
        val collapseBtn = onNodeWithText("收起", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val bodyExpanded = onNodeWithText("第1句", substring = true, useUnmergedTree = true).fetchSemanticsNode()
        assertFalse("展开后正文不得纵向溢出", getTextLayoutResult(bodyExpanded).didOverflowHeight)
        assertContainedIn("收起按钮", collapseBtn.boundsInRoot, cardExpanded)
        assertTrue("展开后正文与收起按钮不得重叠", bodyExpanded.boundsInRoot.bottom <= collapseBtn.boundsInRoot.top + 1f)
    }

    // ---- 4. 正文图片占位/失败重试、附件/跳楼/提示块与投票卡（411dp & 340dp） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun postMediaAttachmentAndPoll_w411_step10_scale130_unclippedAndNonOverlapping() =
        assertMediaAttachmentAndPollAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun postMediaAttachmentAndPoll_w340_step10_scale130_unclippedAndNonOverlapping() =
        assertMediaAttachmentAndPollAt30Sp()

    private fun assertMediaAttachmentAndPollAt30Sp() = withAnimatorDurationScale(0f) {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val failingLoader = net.jejer.hipda.feature.threaddetail.media.OfflineTestImageLoader { request ->
            ErrorResult(image = null, request = request, throwable = RuntimeException("offline"))
        }
        val poll = ThreadPoll(
            titleHtml = "多选投票: ( 最多可选 2 项 ), 共有 128 人参与投票",
            timerHtml = "距结束还有: 3 天 5 小时",
            formhash = "abcd1234",
            maxChoices = 2,
            options = listOf(
                PollOption("opt1", "选项一：大字号适老化模式体验极佳，字迹清晰", "62.50% (80)"),
                PollOption("opt2", "选项二：继续保持标准 16sp 紧凑阅读体验", "37.50% (48)"),
            ),
            footer = "投票后可见最新结果",
        )
        var showTapToLoad by mutableStateOf(true)
        var retried = false
        // 必须在 setContent 初次组合前开启省流+计费网络，使 PostImageBlock 首次解析为 ClickToLoad
        configureTestNetworkState(app, metered = true, restrictStatus = ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED)

        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides failingLoader) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                    val listState = rememberLazyListState()
                    androidx.compose.foundation.lazy.LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item("tap_or_fail_img") {
                            if (showTapToLoad) {
                                PostImageBlock(
                                    image = ContentBlock.Image("https://img.example.invalid/tap.jpg", null, 256_000L),
                                    floorPostId = "p1",
                                    listState = listState,
                                    onOpenImageViewer = {},
                                    modifier = Modifier.testTag("img_tap"),
                                )
                            } else {
                                PostImageBlock(
                                    image = ContentBlock.Image("https://img.example.invalid/fail.jpg", null, 256_000L),
                                    floorPostId = "p2",
                                    listState = listState,
                                    onOpenImageViewer = {},
                                    modifier = Modifier.testTag("img_fail"),
                                )
                            }
                        }
                        item("blocks") {
                            PostBodyRenderer(
                                blocks = listOf(
                                    ContentBlock.GoToFloor("回复 1# linus_hi", "2602293", "53529001", 1, "linus_hi"),
                                    ContentBlock.Attachment("https://www.4d4y.com/forum/attachment.php?aid=4096", "benchmark_report_2026_accessibility_30sp.pdf", "248 KB · 下载次数 512"),
                                    ContentBlock.Notice("提示: 本楼层包含附件与跳楼引用，用于验证 30sp × 1.3 排版边界。"),
                                ),
                                floorPostId = "p3",
                                listState = listState,
                                onOpenImageViewer = {},
                                onJumpToFloor = { _, _ -> },
                                modifier = Modifier.testTag("body_blocks"),
                            )
                        }
                        item("poll") {
                            ThreadPollCard(
                                poll = poll,
                                isLoggedIn = true,
                                isSubmitting = false,
                                error = null,
                                onSubmitVote = { retried = true },
                                onOpenLogin = {},
                                modifier = Modifier.testTag("poll_card"),
                            )
                        }
                    }
                }
            }
        }

        // 4a. 点击加载占位态（省流 + 计费网络）
        waitForIdle()
        val tapCardBounds = onNodeWithTag("img_tap").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val tapText = onNodeWithText("点击加载图片（250 KB）").assertIsDisplayed().fetchSemanticsNode()
        assertContainedIn("图片点击加载占位文案", tapText.boundsInRoot, tapCardBounds)

        // 4b. 图片加载失败 + 重试按钮态
        configureTestNetworkState(app, metered = false, restrictStatus = ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        showTapToLoad = false
        waitForIdle()
        val failCardBounds = onNodeWithTag("img_fail").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val failText = onNodeWithText("图片加载失败").assertIsDisplayed().fetchSemanticsNode()
        val retryBtn = onNodeWithText("重试").assertIsDisplayed().fetchSemanticsNode()
        assertFalse("图片失败文案不得纵向溢出", getTextLayoutResult(failText).didOverflowHeight)
        assertContainedIn("图片失败文案", failText.boundsInRoot, failCardBounds)
        assertContainedIn("图片重试按钮", retryBtn.boundsInRoot, failCardBounds)
        assertTrue("图片重试按钮触控高应 >= 48dp", with(density) { retryBtn.boundsInRoot.height.toDp() } >= 48.dp)
        assertTrue("失败文案与重试按钮不得重叠", failText.boundsInRoot.bottom <= retryBtn.boundsInRoot.top + 1f)

        // 4c. 附件/跳楼/提示块
        val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
        onNodeWithText("benchmark_report_2026_accessibility_30sp.pdf").performScrollTo()
        waitForIdle()
        val attachTitle = onNodeWithText("benchmark_report_2026_accessibility_30sp.pdf", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val attachDesc = onNodeWithText("248 KB · 下载次数 512", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        assertRenderedLinesUnclipped("附件标题", attachTitle, getTextLayoutResult(attachTitle))
        assertRenderedLinesUnclipped("附件说明", attachDesc, getTextLayoutResult(attachDesc))
        assertContainedIn("附件标题", attachTitle.boundsInRoot, rootBounds)
        assertTrue("附件标题与说明不得重叠", attachTitle.boundsInRoot.bottom <= attachDesc.boundsInRoot.top + 1f)

        // 4d. 投票卡片
        onNodeWithText("选项一：大字号适老化模式体验极佳，字迹清晰").performScrollTo().assertIsDisplayed().performClick()
        waitForIdle()
        val voteBtn = onNodeWithText("投票").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val pollBounds = onNodeWithTag("poll_card").fetchSemanticsNode().boundsInRoot
        assertContainedIn("投票按钮", voteBtn.boundsInRoot, pollBounds)
        assertTrue("投票按钮触控高应 >= 48dp", with(density) { voteBtn.boundsInRoot.height.toDp() } >= 48.dp)
        onNodeWithText("投票").performClick()
        waitForIdle()
        assertTrue("投票按钮在 30sp × 1.3 下应可正常点击提交", retried)
    }

    // ---- 5. 完整编辑器（411dp & 340dp） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun fullEditor_w411_step10_scale130_topBarUnclippedSubjectAndBodyUseTokensAndSendClickable() =
        assertFullEditorAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun fullEditor_w340_step10_scale130_topBarUnclippedSubjectAndBodyUseTokensAndSendClickable() =
        assertFullEditorAt30Sp()

    private fun assertFullEditorAt30Sp() = withAnimatorDurationScale(0f) {
        var submitted = false
        val draftKey = DraftKey.newThread("2")
        val postRepo = FakePostRepository(
            initialDrafts = mapOf(draftKey.value to DraftEntity(draftKey.value, subject = "旧草稿标题", content = "旧草稿正文内容", updatedAt = 1_000L)),
        ).apply {
            prePostHandler = { PrePostResult.Success(defaultSamplePrePostInfo(typeOptions = linkedMapOf("0" to "分类", "56" to "Discovery"))) }
            submitHandler = { submitted = true; PostSubmitResult.NetworkError("offline") }
        }
        val vm = FullEditorViewModel(postRepo, FakeImageUploadRepository(), FakeQuickReplyAuthRepository(), FakeComposeSettingsRepository()) { 10_000L }
        vm.open(FullEditorRequest.NewThread(initialFid = 2))

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                FullEditorScreen(viewModel = vm, onOpenLogin = {})
            }
        }
        waitForIdle()

        runOnIdle {
            vm.selectCategory("56")
            vm.onSubjectChanged("三十号适老化大字号发帖标题测试")
            val longBody = (1..25).joinToString("\n") { "第 $it 行：完整编辑器 30sp × 1.3 正文滚动与发送验证。" }
            vm.onTextBlockChanged(vm.uiState.value.body.firstTextBlockId, longBody, 0, 0)
        }
        waitForIdle()

        val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
        val topBarMaxBottomPx = with(density) { 48.dp.toPx() }
        val backBounds = onNodeWithContentDescription("返回").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val titleNode = onNodeWithText("发新帖").assertIsDisplayed().fetchSemanticsNode()
        val sendNode = onNodeWithContentDescription("发送").assertIsDisplayed().fetchSemanticsNode()

        // 48dp 顶栏标题不得裁切、不得与返回/发送按钮重叠
        val titleLayout = getTextLayoutResult(titleNode)
        val renderedTitleH = titleLayout.getLineBottom(0) - titleLayout.getLineTop(0)
        assertEquals("完整编辑器顶栏标题 titleMedium 必须封顶在 18sp", 18.sp, titleLayout.layoutInput.style.fontSize)
        assertFalse("顶栏标题不得纵向溢出", titleLayout.didOverflowHeight)
        assertTrue("顶栏标题行高($renderedTitleH)应完整落在 48dp($topBarMaxBottomPx) 内", renderedTitleH <= topBarMaxBottomPx + 0.5f)
        assertTrue("顶栏标题应位于 48dp 顶栏内", titleNode.boundsInRoot.top >= -0.5f && titleNode.boundsInRoot.bottom <= topBarMaxBottomPx + 0.5f)
        assertNoHorizontalOverlap("返回按钮", backBounds, "顶栏标题", titleNode.boundsInRoot)
        assertNoHorizontalOverlap("顶栏标题", titleNode.boundsInRoot, "发送按钮", sendNode.boundsInRoot)
        assertTrue("发送按钮触控高应 >= 48dp", with(density) { sendNode.boundsInRoot.height.toDp() } >= 48.dp)

        // 发帖标题与正文走 HiTheme 30sp 令牌
        val subjectNode = onNodeWithText("三十号适老化大字号发帖标题测试", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val subjectLayout = getTextLayoutResult(subjectNode)
        assertEquals("发帖标题输入框必须走 HiTheme.typography.threadTitle (30sp)", 30.sp, subjectLayout.layoutInput.style.fontSize)
        assertFalse("发帖标题不得纵向溢出", subjectLayout.didOverflowHeight)

        val bodyNode = onNodeWithText("第 1 行：完整编辑器 30sp", substring = true, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val bodyLayout = getTextLayoutResult(bodyNode)
        assertEquals("发帖正文输入框必须走 HiTheme.typography.postBody (30sp)", 30.sp, bodyLayout.layoutInput.style.fontSize)
        assertFalse("发帖正文不得纵向溢出", bodyLayout.didOverflowHeight)

        // 版块/分类下拉与草稿条不重叠、不越界
        val forumDrop = onNodeWithContentDescription("版块 Discovery").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val catDrop = onNodeWithContentDescription("分类 Discovery").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertContainedIn("版块下拉", forumDrop, rootBounds)
        assertContainedIn("分类下拉", catDrop, rootBounds)
        assertNoHorizontalOverlap("版块下拉", forumDrop, "分类下拉", catDrop)
        onNodeWithText("已恢复上次草稿").assertIsDisplayed()

        // 触发发送验证点击可达并展示错误提示
        onNodeWithContentDescription("发送").performClick()
        waitForIdle()
        assertTrue("30sp × 1.3 下发送按钮应可正常点击触发提交", submitted)

        val editorVerticalScroller = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and !hasSetTextAction()
        onNode(editorVerticalScroller).performTouchInput { swipeUp(startY = bottom * 0.8f, endY = top + 120f) }
        waitForIdle()
        onNodeWithText("发送失败").performScrollTo().assertIsDisplayed()
    }

    // ---- 6. 看图说明与工具栏（411dp & 340dp） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun imageViewerChromeAndFailedPage_w411_step10_scale130_unclippedAndNonOverlapping() =
        assertImageViewerAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun imageViewerChromeAndFailedPage_w340_step10_scale130_unclippedAndNonOverlapping() =
        assertImageViewerAt30Sp()

    private fun assertImageViewerAt30Sp() = withAnimatorDurationScale(0f) {
        val failingLoader = net.jejer.hipda.feature.threaddetail.media.OfflineTestImageLoader { request ->
            ErrorResult(image = null, request = request, throwable = RuntimeException("offline"))
        }
        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides failingLoader) {
                HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                    Box(Modifier.fillMaxSize().background(ImageViewerPalette.ScrimColor)) {
                        ImageViewerPage(
                            pageIndex = 0,
                            rawUrl = "https://img.example.invalid/broken.jpg",
                            rawThumbnailUrl = null,
                            pendingOriginal = null,
                            isCurrentPage = true,
                            isGifPlaying = true,
                            viewportSize = Size(680f, 1600f),
                            fallbackBounds = null,
                            transitionFrame = ActiveTransitionFrame(false, androidx.compose.ui.geometry.Offset.Zero, Size.Zero, 1f),
                            imageContentDescription = "图片",
                            onImageDecoded = { _, _ -> },
                            onOriginalDecodeResult = { _, _, _ -> },
                            onZoomStateChanged = { _, _ -> },
                            onToggleChrome = {},
                            onLongPress = {},
                            onDismissDragStart = {},
                            onDismissDragUpdate = {},
                            onDismissDragEnd = { _, _ -> },
                        )
                        ImageViewerTopBar(
                            title = "超长看图帖子标题：验证三十号大字号叠加一点三倍缩放不与页码胶囊重叠",
                            currentPage = 11,
                            totalPages = 24,
                            onClose = {},
                            modifier = Modifier.align(Alignment.TopCenter).testTag("viewer_top"),
                        )
                        ImageViewerGifBadge(
                            isPlaying = true,
                            onToggle = {},
                            modifier = Modifier.align(Alignment.TopStart).padding(top = 72.dp, start = 16.dp).testTag("viewer_gif"),
                        )
                        ImageViewerBottomBar(
                            downloadState = OriginalDownloadState.Idle,
                            actionsEnabled = true,
                            isSaving = false,
                            isSharing = false,
                            onOriginalClick = {},
                            onSaveClick = {},
                            onShareClick = {},
                            modifier = Modifier.align(Alignment.BottomCenter).testTag("viewer_bottom"),
                        )
                    }
                }
            }
        }
        waitForIdle()

        val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
        val topBounds = onNodeWithTag("viewer_top").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val closeBounds = onNodeWithContentDescription("关闭").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val topTitle = onNodeWithText("超长看图帖子标题", substring = true).assertIsDisplayed().fetchSemanticsNode()
        val pagePill = onNodeWithText("12 / 24").assertIsDisplayed().fetchSemanticsNode()
        assertRenderedLinesUnclipped("看图顶栏标题", topTitle, getTextLayoutResult(topTitle))
        assertFalse("看图页码胶囊不得纵向溢出", getTextLayoutResult(pagePill).didOverflowHeight)
        assertContainedIn("看图关闭按钮", closeBounds, topBounds)
        assertContainedIn("看图标题", topTitle.boundsInRoot, topBounds)
        assertContainedIn("看图页码", pagePill.boundsInRoot, topBounds)
        assertNoHorizontalOverlap("关闭按钮", closeBounds, "看图标题", topTitle.boundsInRoot)
        assertNoHorizontalOverlap("看图标题", topTitle.boundsInRoot, "页码胶囊", pagePill.boundsInRoot)

        val bottomBounds = onNodeWithTag("viewer_bottom").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val shareBounds = onNodeWithContentDescription("分享").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val origNode = onNodeWithText("查看原图").assertIsDisplayed().fetchSemanticsNode()
        val saveBounds = onNodeWithContentDescription("保存图片").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertFalse("查看原图不得纵向溢出", getTextLayoutResult(origNode).didOverflowHeight)
        assertContainedIn("分享按钮", shareBounds, bottomBounds)
        assertContainedIn("查看原图", origNode.boundsInRoot, bottomBounds)
        assertContainedIn("保存按钮", saveBounds, bottomBounds)
        assertNoHorizontalOverlap("分享按钮", shareBounds, "查看原图", origNode.boundsInRoot)
        assertNoHorizontalOverlap("查看原图", origNode.boundsInRoot, "保存按钮", saveBounds)

        val gifBounds = onNodeWithTag("viewer_gif").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val gifText = onNodeWithText("GIF", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        assertContainedIn("GIF 角标文字", gifText.boundsInRoot, gifBounds)
        assertTrue("GIF 角标热区高应 >= 48dp", with(density) { gifBounds.height.toDp() } >= 48.dp)

        val failText = onNodeWithText("图片加载失败").assertIsDisplayed().fetchSemanticsNode()
        val retryBtn = onNodeWithText("重试").assertIsDisplayed().fetchSemanticsNode()
        assertEquals("看图失败提示 bodyLarge 必须封顶 18sp", 18.sp, getTextLayoutResult(failText).layoutInput.style.fontSize)
        assertFalse("看图失败提示不得纵向溢出", getTextLayoutResult(failText).didOverflowHeight)
        assertContainedIn("看图失败提示", failText.boundsInRoot, rootBounds)
        assertContainedIn("看图重试按钮", retryBtn.boundsInRoot, rootBounds)
        assertTrue("失败提示与重试按钮不得重叠", failText.boundsInRoot.bottom <= retryBtn.boundsInRoot.top + 1f)
    }

    // ---- 7. 快速回复面板（411×891、340×800 常规态 + 891×411 矮屏弹键盘态） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun quickReplySheet_w411_h891_step10_scale130_inputUnclippedAndActionsClickable() =
        assertQuickReplyAt30Sp(paneHeightDp = 891, statusBarDp = 24, imeValuesDp = listOf(0, 280))

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun quickReplySheet_w340_h800_step10_scale130_inputUnclippedAndActionsClickable() =
        assertQuickReplyAt30Sp(paneHeightDp = 800, statusBarDp = 24, imeValuesDp = listOf(0, 280))

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.COMPACT_891_411, fontScale = 1.3f)
    fun quickReplySheet_landscape891x411_imeOpen_step10_scale130_inputUnclippedAndSendClickable() =
        assertQuickReplyAt30Sp(
            paneHeightDp = 411,
            statusBarDp = 24,
            // netHeight = 140dp (ime=247dp) 与 120dp (ime=267dp) 两种极端矮屏软键盘态
            imeValuesDp = listOf(247, 267),
        )

    private fun assertQuickReplyAt30Sp(
        paneHeightDp: Int,
        statusBarDp: Int,
        imeValuesDp: List<Int>,
    ) = withAnimatorDurationScale(0f) {
        var submitted = false
        val postRepo = FakePostRepository().apply {
            submitHandler = { submitted = true; PostSubmitResult.NetworkError("offline") }
        }
        val qrVm = QuickReplyViewModel(postRepo, FakeQuickReplyAuthRepository(), clockMs = { 10_000L })
        qrVm.open(QuickReplyTarget(tid = "2609001", fid = 2, threadAuthor = "linus_hi"))
        var hostView: View? = null

        setContent {
            hostView = LocalView.current
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    val gs = rememberHiGlassState()
                    Box(Modifier.fillMaxSize()) {
                        QuickReplySheet(
                            viewModel = qrVm,
                            glassState = gs,
                            onDismissFinished = {},
                            onOpenLogin = {},
                            onExpandToFullEditor = {},
                            emojiPanelSlot = { Box(Modifier.fillMaxSize(), Alignment.Center) { Text("E7") } },
                        )
                    }
                }
            }
        }
        waitForIdle()
        runOnIdle { qrVm.onTextChanged("大字号快速回复测试") }
        waitForIdle()

        val statusBarPx = with(density) { statusBarDp.dp.roundToPx() }
        val minTouchPx = with(density) { 47.dp.toPx() }

        for (imeDp in imeValuesDp) {
            val imePx = with(density) { imeDp.dp.roundToPx() }
            runOnUiThread {
                val insets = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBarPx, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, imePx))
                    .setVisible(WindowInsetsCompat.Type.ime(), imeDp > 0)
                    .build()
                ViewCompat.dispatchApplyWindowInsets(requireNotNull(hostView), insets)
            }
            waitForIdle()

            val tag = "paneH=${paneHeightDp}dp, ime=${imeDp}dp (net=${paneHeightDp - statusBarDp - imeDp}dp)"
            val sheetNode = onAllNodes(SemanticsMatcher.keyIsDefined(HiGlassBlurActive), useUnmergedTree = true)
                .fetchSemanticsNodes().single()
            val sheetRect = Rect(
                left = sheetNode.positionInRoot.x,
                top = sheetNode.positionInRoot.y,
                right = sheetNode.positionInRoot.x + sheetNode.size.width,
                bottom = sheetNode.positionInRoot.y + sheetNode.size.height,
            )
            val imeTopPx = with(density) { (paneHeightDp - imeDp).dp.toPx() }
            assertTrue("$tag 面板不得超出状态栏：sheetTop=${sheetRect.top} < $statusBarPx", sheetRect.top >= statusBarPx - 2f)
            assertTrue("$tag 面板不得侵入键盘区：sheetBottom=${sheetRect.bottom} > $imeTopPx", sheetRect.bottom <= imeTopPx + 2f)

            val inputNode = onNodeWithContentDescription("输入回复内容").assertIsDisplayed().fetchSemanticsNode()
            val inputLayout = getTextLayoutResult(inputNode)
            val renderedLineHeight = inputLayout.getLineBottom(0) - inputLayout.getLineTop(0)
            assertEquals("$tag 快速回复输入框应使用 30sp 正文样式", 30.sp, inputLayout.layoutInput.style.fontSize)
            assertFalse("$tag 快速回复输入框文字不得纵向溢出", inputLayout.didOverflowHeight)
            assertTrue(
                "$tag 输入框可见高度(${inputNode.boundsInRoot.height}) 必须容纳完整 1 行 30sp×1.3 文字($renderedLineHeight)",
                inputNode.boundsInRoot.height >= renderedLineHeight - 1.5f,
            )
            assertTrue(
                "$tag 输入框不得越出面板上下边界：input=${inputNode.boundsInRoot}, sheet=$sheetRect",
                inputNode.boundsInRoot.top >= sheetRect.top - 1.5f && inputNode.boundsInRoot.bottom <= sheetRect.bottom + 1.5f,
            )

            val sendNode = onNodeWithContentDescription("发送", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            val imgNode = onNodeWithContentDescription("插入图片").assertIsDisplayed().fetchSemanticsNode()
            val emojiNode = onNodeWithContentDescription("表情").assertIsDisplayed().fetchSemanticsNode()
            val expandNode = onNodeWithContentDescription("展开全屏").assertIsDisplayed().fetchSemanticsNode()
            val actionNodes = listOf("插入图片" to imgNode, "表情" to emojiNode, "展开全屏" to expandNode, "发送" to sendNode)
            actionNodes.forEach { (name, node) ->
                val rect = Rect(
                    node.positionInRoot.x,
                    node.positionInRoot.y,
                    node.positionInRoot.x + node.size.width,
                    node.positionInRoot.y + node.size.height,
                )
                assertTrue("$tag 「$name」触控高应 >= 48dp，实际 ${node.size.height}px", node.size.height >= minTouchPx)
                assertContainedIn("$tag 「$name」", rect, sheetRect, tolerancePx = 2f)
                assertFalse(
                    "$tag 「$name」与输入框不得重叠：btn=$rect, input=${inputNode.boundsInRoot}",
                    rectsOverlap(rect, inputNode.boundsInRoot),
                )
            }
            for (i in 0 until actionNodes.lastIndex) {
                val (nA, nodeA) = actionNodes[i]
                val (nB, nodeB) = actionNodes[i + 1]
                assertNoHorizontalOverlap("$tag $nA", nodeA.boundsInRoot, "$tag $nB", nodeB.boundsInRoot)
            }
        }

        // 最后一态（矮屏最紧凑态）真实点击发送按钮必须生效
        onNodeWithContentDescription("发送", useUnmergedTree = true).performClick()
        waitForIdle()
        assertTrue("快速回复发送按钮在 30sp × 1.3 矮屏弹键盘态下应可点击触发提交", submitted)
    }

    // ---- 8. 壳层、全部 48dp 顶栏与非正文界面抽检（含 40dp/48dp 头像与错误日志行） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun nonBodyControlsAnd48dpTopBars_w340_step10_scale130_unclippedAndCapped() = withAnimatorDurationScale(0f) {
        val sampleAccounts = listOf(
            SavedAccount("1001", "hipda_veteran_long_name", "0".repeat(32), lastLoginAt = 2_000L),
            SavedAccount("1002", "geek_alt", "1".repeat(32), lastLoginAt = 1_000L),
        )
        var screen by mutableIntStateOf(0)

        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                    when (screen) {
                        0 -> AccountManagementContent(
                            uiState = AccountManagementUiState(currentAccount = sampleAccounts.first(), savedAccounts = sampleAccounts),
                            onSwitchAccount = {},
                            onAddAccount = {},
                            onLogout = {},
                            onClearCredentials = {},
                            onDismiss = {},
                        )
                        1 -> MineMenuScreen(
                            account = sampleAccounts.first(),
                            onAccountClick = {},
                            onSelectSubEntry = {},
                        )
                        2 -> {
                            val vm = remember {
                                SettingsViewModel(
                                    FakeSettingsRepository(AppSettings(fontStep = AppSettings.MAX_FONT_STEP)),
                                    object : NotificationScheduler {
                                        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
                                        override suspend fun syncFromSettings() = Unit
                                        override fun schedule() = Unit
                                        override fun cancel() = Unit
                                    },
                                    object : SettingsCacheManager {
                                        override suspend fun getImageCacheSizeBytes(): Long = 0L
                                        override suspend fun clearImageCache(): Long = 0L
                                        override suspend fun clearWebCache(): Long = 0L
                                    },
                                    SettingsErrorLogStore { "" },
                                )
                            }
                            SettingsDetailPane(
                                group = SettingsGroup.About,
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
                        else -> ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                            val gs = rememberHiGlassState()
                            val scrollState = rememberForumTopBarScrollState(collapsible = false)
                            val scrolledState = remember { mutableStateOf(false) }
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxWidth().testTag("bar_forum")) {
                                    ForumTopBar(
                                        title = "Discovery 版块标题",
                                        source = ForumListSource.Forum(2),
                                        followedForums = listOf(2, 6, 7),
                                        sortByPostTime = false,
                                        showForumTabs = false,
                                        glassState = null,
                                        isScrolled = { false },
                                        scrollState = scrollState,
                                        onSelectSource = {},
                                        onNewThreadClick = {},
                                        onSelectSortByPostTime = {},
                                        onManageForumsClick = {},
                                        onOpenSidebar = null,
                                    )
                                }
                                Box(Modifier.fillMaxWidth().testTag("bar_detail")) {
                                    ThreadDetailTopBar(
                                        title = "帖子详情超长标题验证 48dp 顶栏不裁切",
                                        chromeSpec = DetailChromeSpec(showBack = true),
                                        isScrolledState = scrolledState,
                                        glassState = gs,
                                        onBack = {},
                                    )
                                }
                                Box(Modifier.fillMaxWidth().testTag("bar_solid")) {
                                    HiSolidTopBar(
                                        title = "纯色顶栏标题验证",
                                        isScrolled = false,
                                        showBack = true,
                                        onBack = {},
                                    )
                                }
                                Box(Modifier.weight(1f).fillMaxWidth().testTag("bottom_toolbar_host")) {
                                    ThreadBottomToolbar(
                                        page = 1,
                                        lastPage = 12,
                                        isFavorited = false,
                                        isAttention = false,
                                        glassState = gs,
                                        suppressBottomGlass = false,
                                        isJumpBarExpanded = false,
                                        onExpandedChange = {},
                                        onReplyClick = {},
                                        onJumpToPage = {},
                                        onToggleFavorite = {},
                                        onRefreshClick = {},
                                        onToggleAttention = {},
                                        onCopyLinkClick = {},
                                        onOpenInBrowserClick = {},
                                        onShareClick = {},
                                        currentFloor = 128,
                                        totalFloors = 500,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()

        // 8a. AccountManagementOverlay：40dp 头像首字母与 48dp 顶栏标题不溢出裁切
        val accountInitial = onNodeWithText("H", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val accountInitialLayout = getTextLayoutResult(accountInitial)
        val accountInitialH = accountInitialLayout.getLineBottom(0) - accountInitialLayout.getLineTop(0)
        val avatar40Px = with(density) { 40.dp.toPx() }
        assertEquals("账号头像首字母 titleMedium 必须封顶 18sp", 18.sp, accountInitialLayout.layoutInput.style.fontSize)
        assertFalse("账号 40dp 头像首字母不得纵向溢出", accountInitialLayout.didOverflowHeight)
        assertTrue(
            "账号 40dp 头像首字母行高($accountInitialH) 必须 <= 40dp($avatar40Px) 以免裁切",
            accountInitialH <= avatar40Px + 0.5f,
        )
        val accountTitle = onNodeWithText("账号").assertIsDisplayed().fetchSemanticsNode()
        val accountTitleLayout = getTextLayoutResult(accountTitle)
        assertTrue(
            "账号顶栏标题行高应 <= 48dp",
            (accountTitleLayout.getLineBottom(0) - accountTitleLayout.getLineTop(0)) <= with(density) { 48.dp.toPx() } + 0.5f,
        )

        // 8b. MineMenuScreen：48dp 头像首字母与菜单行 bodyLarge 不溢出裁切
        screen = 1
        waitForIdle()
        val mineInitial = onNodeWithText("H", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val mineInitialLayout = getTextLayoutResult(mineInitial)
        val mineInitialH = mineInitialLayout.getLineBottom(0) - mineInitialLayout.getLineTop(0)
        val avatar48Px = with(density) { 48.dp.toPx() }
        assertEquals("我的页头像首字母 titleMedium 必须封顶 18sp", 18.sp, mineInitialLayout.layoutInput.style.fontSize)
        assertFalse("我的页 48dp 头像首字母不得纵向溢出", mineInitialLayout.didOverflowHeight)
        assertTrue("我的页 48dp 头像首字母行高($mineInitialH) 必须 <= 48dp($avatar48Px)", mineInitialH <= avatar48Px + 0.5f)
        val favRow = onNodeWithText("收藏与关注").assertIsDisplayed().fetchSemanticsNode()
        val favLayout = getTextLayoutResult(favRow)
        assertEquals("我的菜单行 bodyLarge 必须封顶 18sp", 18.sp, favLayout.layoutInput.style.fontSize)
        assertFalse("我的菜单行不得纵向溢出", favLayout.didOverflowHeight)

        // 8c. SettingsScreens 错误日志行在 340dp 下不越界不重叠
        screen = 2
        waitForIdle()
        val root340 = onRoot().fetchSemanticsNode().boundsInRoot
        val viewBtn = onNodeWithText("查看").performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val copyBtn = onNodeWithText("复制").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val shareBtn = onNodeWithText("分享").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        listOf("查看" to viewBtn, "复制" to copyBtn, "分享" to shareBtn).forEach { (name, b) ->
            assertContainedIn("错误日志「$name」", b, root340)
            assertTrue("错误日志「$name」触控高应 >= 48dp", with(density) { b.height.toDp() } >= 48.dp)
        }
        assertNoHorizontalOverlap("查看", viewBtn, "复制", copyBtn)
        assertNoHorizontalOverlap("复制", copyBtn, "分享", shareBtn)

        // 8d. 全部 48dp 顶栏与底部工具条（HiCappedFontScale 1.25× + titleLarge/titleMedium 封顶）
        screen = 3
        waitForIdle()
        val bar48Px = with(density) { 48.dp.toPx() }
        listOf(
            Triple("bar_forum", "Discovery 版块标题", 20.sp),
            Triple("bar_detail", "帖子详情超长标题验证 48dp 顶栏不裁切", 18.sp),
            Triple("bar_solid", "纯色顶栏标题验证", 20.sp),
        ).forEach { (tag, text, expectedSp) ->
            val barBounds = onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val titleNode = onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode()
            val layout = getTextLayoutResult(titleNode)
            val lineH = layout.getLineBottom(0) - layout.getLineTop(0)
            assertEquals("$tag 标题字号必须封顶 $expectedSp", expectedSp, layout.layoutInput.style.fontSize)
            assertRenderedLinesUnclipped("$tag 标题", titleNode, layout)
            assertTrue("$tag 标题行高($lineH)必须 <= 48dp($bar48Px)", lineH <= bar48Px + 0.5f)
            assertContainedIn("$tag 标题", titleNode.boundsInRoot, barBounds)
        }
        val floorCapsule = onNodeWithContentDescription("第 128 楼，点按展开楼层跳转").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val favAction = onNodeWithContentDescription("收藏").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val moreAction = onNode(hasContentDescription("更多") and hasAnyAncestor(hasTestTag("bottom_toolbar_host"))).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("底栏楼层入口高 >= 48dp", with(density) { floorCapsule.height.toDp() } >= 48.dp)
        assertNoHorizontalOverlap("楼层入口", floorCapsule, "收藏按钮", favAction)
        assertNoHorizontalOverlap("收藏按钮", favAction, "更多按钮", moreAction)
    }

    @Test
    @Config(qualifiers = "w840dp-h900dp-xhdpi", fontScale = 1.3f)
    fun navigationSidebar_w840_step10_scale130_accountRowAndEntriesUnclipped() = withAnimatorDurationScale(0f) {
        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = HiFontSizeStep.STEP_10) {
                    HiAdaptiveShell(
                        selected = ShellDestination.Forum,
                        onSelect = {},
                        sidebarState = HiSidebarState(
                            selectedEntry = ShellSidebarEntry.Forum(2),
                            followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
                            unreadSmsCount = 3,
                            unreadNotifyCount = 12,
                            account = HiSidebarAccount(username = "HiPDA_User"),
                        ),
                    ) { _, _ -> Box(Modifier.fillMaxSize()) }
                }
            }
        }
        waitForIdle()

        val sidebarBounds = onNodeWithTag(HiShellTestTags.NavigationSidebar).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val accountRowBounds = onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val accountText = onNodeWithText("HiPDA_User", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val accountLayout = getTextLayoutResult(accountText)
        assertEquals("侧栏账号行 titleSmall 必须封顶 16sp", 16.sp, accountLayout.layoutInput.style.fontSize)
        assertRenderedLinesUnclipped("侧栏账号行", accountText, accountLayout)
        assertTrue(
            "侧栏账号行文字行高必须落在 48dp 行高内",
            (accountLayout.getLineBottom(0) - accountLayout.getLineTop(0)) <= accountRowBounds.height + 0.5f,
        )
        assertContainedIn("侧栏账号行", accountRowBounds, sidebarBounds)
        val collapseBtnBounds = onNodeWithTag(HiShellTestTags.SidebarToggleButton).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertNoHorizontalOverlap("侧栏账号行", accountRowBounds, "收起侧栏按钮", collapseBtnBounds)
    }

    // ---- 9. U22 窄屏侧边栏模式顶栏、240dp 侧栏浮层与设置「版块切换」分段条（30sp × 1.3） ----

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891, fontScale = 1.3f)
    fun u22NarrowSidebarAndSettingsSwitch_w411_step10_scale130_unclippedAndNonOverlapping() =
        assertU22NarrowSidebarAndSettingsAt30Sp()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun u22NarrowSidebarAndSettingsSwitch_w340_step10_scale130_unclippedAndNonOverlapping() =
        assertU22NarrowSidebarAndSettingsAt30Sp()

    private fun assertU22NarrowSidebarAndSettingsAt30Sp() = withAnimatorDurationScale(0f) {
        val settingsRepo = FakeSettingsRepository(
            AppSettings(
                fontStep = AppSettings.MAX_FONT_STEP,
                forumSwitchStyle = ForumSwitchStyle.TABS,
            ),
        )
        val settingsVm = SettingsViewModel(
            settingsRepository = settingsRepo,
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
        var showSettings by mutableStateOf(false)

        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                HiTheme(
                    themeMode = HiThemeMode.LIGHT,
                    seed = HiColorPresets.Brand.toSeed(),
                    fontSizeStep = HiFontSizeStep.STEP_10,
                ) {
                    if (!showSettings) {
                        HiAdaptiveShell(
                            selected = ShellDestination.Forum,
                            onSelect = {},
                            sidebarState = HiSidebarState(
                                selectedEntry = ShellSidebarEntry.Forum(6),
                                followedForumIds = ForumMetadataRegistry.DefaultFollowedForumIds,
                                unreadSmsCount = 2,
                                unreadNotifyCount = 5,
                                account = HiSidebarAccount(username = "HiPDA_User"),
                            ),
                            allowNarrowModalSidebar = true,
                        ) { _, _ ->
                            val scrollState = rememberForumTopBarScrollState(collapsible = false)
                            Column(Modifier.fillMaxSize()) {
                                Box(Modifier.fillMaxWidth().testTag("u22_sidebar_topbar")) {
                                    ForumTopBar(
                                        title = "Buy & Sell",
                                        source = ForumListSource.Forum(6),
                                        followedForums = ForumMetadataRegistry.DefaultFollowedForumIds,
                                        sortByPostTime = false,
                                        showForumTabs = false,
                                        glassState = null,
                                        isScrolled = { false },
                                        scrollState = scrollState,
                                        onSelectSource = {},
                                        onNewThreadClick = {},
                                        onSelectSortByPostTime = {},
                                        onManageForumsClick = {},
                                        onOpenSidebar = onOpenSidebarDrawer,
                                    )
                                }
                            }
                        }
                    } else {
                        SettingsDetailPane(
                            group = SettingsGroup.ForumAndPost,
                            viewModel = settingsVm,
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
            }
        }
        waitForIdle()

        // 9a. 侧边栏模式顶栏：菜单按钮 + 标题 + 筛选/发帖/更多按钮在 48dp 顶栏内无裁切不重叠
        val barBounds = onNodeWithTag("u22_sidebar_topbar").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val menuBtnNode = onNodeWithContentDescription("展开侧栏").assertIsDisplayed().fetchSemanticsNode()
        val filterBtnBounds = onNodeWithContentDescription("分类").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val titleNode = onNodeWithText("Buy & Sell").assertIsDisplayed().fetchSemanticsNode()
        val titleLayout = getTextLayoutResult(titleNode)
        val bar48Px = with(density) { 48.dp.toPx() }
        assertTrue("侧栏菜单按钮宽应 >= 48dp", with(density) { menuBtnNode.boundsInRoot.width.toDp() } >= 48.dp)
        assertTrue("侧栏菜单按钮高应 >= 48dp", with(density) { menuBtnNode.boundsInRoot.height.toDp() } >= 48.dp)
        assertEquals("侧栏顶栏标题 titleLarge 必须封顶 20sp", 20.sp, titleLayout.layoutInput.style.fontSize)
        assertRenderedLinesUnclipped("侧栏顶栏标题", titleNode, titleLayout)
        assertTrue(
            "侧栏顶栏标题行高必须 <= 48dp",
            (titleLayout.getLineBottom(0) - titleLayout.getLineTop(0)) <= bar48Px + 0.5f,
        )
        assertContainedIn("侧栏菜单按钮", menuBtnNode.boundsInRoot, barBounds)
        assertContainedIn("侧栏顶栏标题", titleNode.boundsInRoot, barBounds)
        assertNoHorizontalOverlap("侧栏菜单按钮", menuBtnNode.boundsInRoot, "侧栏顶栏标题", titleNode.boundsInRoot)
        assertNoHorizontalOverlap("侧栏顶栏标题", titleNode.boundsInRoot, "分类筛选按钮", filterBtnBounds)

        // 9b. 240dp 侧栏浮层打开态：宽度 240dp，48dp 账号行与版块条目在 30sp × 1.3 下不裁切不重叠
        onNodeWithContentDescription("展开侧栏").performClick()
        waitForIdle()
        val drawerBounds = onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals("240dp 侧栏浮层宽度应精确匹配", 240f, with(density) { drawerBounds.width.toDp().value }, 1.5f)
        val accountRowBounds = onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val accountText = onNodeWithText("HiPDA_User", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val accountLayout = getTextLayoutResult(accountText)
        assertEquals("侧栏浮层账号行 titleSmall 必须封顶 16sp", 16.sp, accountLayout.layoutInput.style.fontSize)
        assertRenderedLinesUnclipped("侧栏浮层账号行", accountText, accountLayout)
        assertTrue(
            "侧栏浮层账号行文字行高必须落在 48dp 行高内",
            (accountLayout.getLineBottom(0) - accountLayout.getLineTop(0)) <= accountRowBounds.height + 0.5f,
        )
        assertContainedIn("侧栏浮层账号行", accountRowBounds, drawerBounds)
        val collapseBtnBounds = onNodeWithTag(HiShellTestTags.SidebarToggleButton).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("侧栏收起按钮高应 >= 48dp", with(density) { collapseBtnBounds.height.toDp() } >= 48.dp)
        assertNoHorizontalOverlap("侧栏浮层账号行", accountRowBounds, "收起侧栏按钮", collapseBtnBounds)
        listOf("今日新帖", "Discovery", "Buy & Sell", "Geek Talks").forEach { entryLabel ->
            val entryNode = onNode(
                hasText(entryLabel) and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarModalDrawer)),
                useUnmergedTree = true,
            ).assertIsDisplayed().fetchSemanticsNode()
            val entryLayout = getTextLayoutResult(entryNode)
            assertEquals("侧栏浮层「$entryLabel」必须单行", 1, entryLayout.lineCount)
            assertRenderedLinesUnclipped("侧栏浮层「$entryLabel」", entryNode, entryLayout)
            assertContainedIn("侧栏浮层「$entryLabel」", entryNode.boundsInRoot, drawerBounds)
        }
        val manageForumsBounds = onNodeWithTag(HiShellTestTags.SidebarManageForumsButton).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("侧栏浮层管理版块按钮高应 >= 48dp", with(density) { manageForumsBounds.height.toDp() } >= 48.dp)
        assertContainedIn("侧栏浮层管理版块按钮", manageForumsBounds, drawerBounds)

        // 9c. 设置「版块切换」分段条：标题封顶 18sp，双分段单行不裁切不重叠、热区 >= 48dp 且可切换持久化
        showSettings = true
        waitForIdle()
        val rootBounds = onRoot().fetchSemanticsNode().boundsInRoot
        val switchTitleNode = onNodeWithText("版块切换").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val switchTitleLayout = getTextLayoutResult(switchTitleNode)
        assertEquals("「版块切换」标题 titleMedium 必须封顶 18sp", 18.sp, switchTitleLayout.layoutInput.style.fontSize)
        assertRenderedLinesUnclipped("「版块切换」标题", switchTitleNode, switchTitleLayout)
        assertContainedIn("「版块切换」标题", switchTitleNode.boundsInRoot, rootBounds)

        val tabsNode = onNodeWithText("标签行").performScrollTo().assertIsDisplayed().fetchSemanticsNode()
        val sidebarNode = onNodeWithText("侧边栏").assertIsDisplayed().fetchSemanticsNode()
        listOf("标签行" to tabsNode, "侧边栏" to sidebarNode).forEach { (label, node) ->
            val layout = getTextLayoutResult(node)
            assertEquals("「$label」必须单行", 1, layout.lineCount)
            assertFalse("「$label」不得纵向溢出", layout.didOverflowHeight)
            assertFalse("「$label」不得省略号截断", layout.isLineEllipsized(0))
            assertRenderedLinesUnclipped("版块切换「$label」", node, layout)
            assertContainedIn("版块切换「$label」", node.boundsInRoot, rootBounds)
            assertTrue("版块切换「$label」触控高应 >= 48dp", with(density) { node.boundsInRoot.height.toDp() } >= 48.dp)
        }
        assertNoHorizontalOverlap("标签行", tabsNode.boundsInRoot, "侧边栏", sidebarNode.boundsInRoot)

        onNodeWithText("侧边栏").performClick()
        waitForIdle()
        assertEquals("点击「侧边栏」必须写入仓库", ForumSwitchStyle.SIDEBAR, settingsRepo.state.value.forumSwitchStyle)
    }

    // ---- 几何与排版断言工具 ----

    private fun getTextLayoutResult(node: SemanticsNode): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        assertTrue("节点缺少 TextLayoutResult：$node", results.isNotEmpty())
        return results.first()
    }

    private fun assertRenderedLinesUnclipped(name: String, node: SemanticsNode, layout: TextLayoutResult) {
        assertTrue("$name 应至少渲染 1 行", layout.lineCount >= 1)
        val renderedHeight = layout.getLineBottom(layout.lineCount - 1) - layout.getLineTop(0)
        assertTrue(
            "$name 实际绘制高度(${node.boundsInRoot.height}) 必须完整容纳已渲染行高($renderedHeight)",
            node.boundsInRoot.height >= renderedHeight - 1f,
        )
        assertTrue(
            "$name 布局高度(${layout.size.height}) 必须完整容纳已渲染行高($renderedHeight)",
            layout.size.height >= renderedHeight - 1f,
        )
    }

    private fun assertContainedIn(name: String, child: Rect, parent: Rect, tolerancePx: Float = 1.5f) {
        assertTrue(
            "$name 越出父容器边界：child=$child, parent=$parent",
            child.left >= parent.left - tolerancePx &&
                child.right <= parent.right + tolerancePx &&
                child.top >= parent.top - tolerancePx &&
                child.bottom <= parent.bottom + tolerancePx,
        )
    }

    private fun assertNoHorizontalOverlap(nameA: String, a: Rect, nameB: String, b: Rect, tolerancePx: Float = 1.5f) {
        assertTrue("$nameA 与 $nameB 不得水平重叠：a=$a, b=$b", a.right <= b.left + tolerancePx)
    }

    private fun rectsOverlap(a: Rect, b: Rect, tolerancePx: Float = 1.5f): Boolean =
        a.left < b.right - tolerancePx &&
            a.right > b.left + tolerancePx &&
            a.top < b.bottom - tolerancePx &&
            a.bottom > b.top + tolerancePx
}
