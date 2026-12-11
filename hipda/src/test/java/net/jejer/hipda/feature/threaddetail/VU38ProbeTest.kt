package net.jejer.hipda.feature.threaddetail

import android.app.Application
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.onLayoutRectChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailError
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.DetailChromeSpec
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.parser.common.DiscuzPageMeta
import net.jejer.hipda.parser.common.DiscuzSessionInfo
import net.jejer.hipda.parser.common.PromptCounts
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiFontSizeStep
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowNetworkInfo

/**
 * V-U38 独立探针：在真实 `ThreadDetailPane`（离线假仓库，零真实网络）上验证 U38 卡片声明。
 *
 * 只读验证，不改被测生产代码与实现方测试。判定依据全部来自生产组件的外部可观察行为
 * （语义树、`LazyListState` 布局信息、真实像素）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class VU38ProbeTest {

    @get:Rule
    val composeRule = createComposeRule()

    private var tokenFontSp: Float = -1f
    private var tokenOnSurface: androidx.compose.ui.graphics.Color? = null

    private val longTitle =
        "把折叠屏当主力机用了三个月之后我整理出一份关于论坛客户端正文排版、表情渲染与多栏布局的超长标题" +
            "📱🦄PixelSupercalifragilisticexpialidocious后面还有补充说明文字用来确保标题超过八十个字符"

    @Before
    fun setUpNetwork() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        val shadowCm = shadowOf(cm)
        shadowCm.setDefaultNetworkActive(true)
        @Suppress("DEPRECATION")
        shadowCm.setActiveNetworkInfo(
            ShadowNetworkInfo.newInstance(
                NetworkInfo.DetailedState.CONNECTED,
                ConnectivityManager.TYPE_WIFI,
                0,
                true,
                NetworkInfo.State.CONNECTED,
            ),
        )
        shadowCm.setRestrictBackgroundStatus(ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
    }

    // ==================================================== P1 长标题完整显示

    /** T1：长标题在 411dp 默认字号下完整显示（≥2 行、无省略号），顶栏标题不在语义树。 */
    @Test
    fun p1_longTitle_411dp_fullyRendered_andTopBarTitleHidden() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()

        assertEquals("正文标题项必须出现一次", 1, bodyTitleCount())
        assertEquals("标题可见时顶栏标题必须不在语义树", 0, topBarTitleCount())
        assertEquals("落位应为 (0, 0)", 0 to 0, listPosition(listState))

        val layout = titleLayoutResult()
        assertFalse("正文标题不得出现视觉截断（实际 ${layout.lineCount} 行）", layout.hasVisualOverflow)
        assertTrue("长标题应折行（实际 ${layout.lineCount} 行）", layout.lineCount >= 2)

        val bodyNode = bodyTitleNodes().fetchSemanticsNodes().first()
        val widthDp = with(composeRule.density) { bodyNode.boundsInRoot.width.toDp().value }
        assertTrue("标题宽度不得超过 PostMaxContentWidth（实际 ${widthDp}dp）", widthDp <= PostMaxContentWidth.value + 1f)

        val style = layout.layoutInput.style
        assertEquals("字号必须取 threadTitle 令牌（${tokenFontSp}sp）", tokenFontSp, style.fontSize.value, 0.01f)
        assertEquals("字重必须是 SemiBold", androidx.compose.ui.text.font.FontWeight.SemiBold, style.fontWeight)
        assertEquals("颜色必须是 onSurface", tokenOnSurface, style.color)
        assertEquals("标题必须左对齐", 0f, layout.getLineLeft(0), 0.5f)
        println("[P1] titleItem=${titleItemInfo(listState)} barBottom=${topBarBottomPx()} lines=${layout.lineCount} width=$widthDp")
    }

    /** T1b：340dp + 30sp（STEP_10）+ 系统字体 1.3 倍仍完整显示。 */
    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun p1b_longTitle_340dp_step10_scale13_fullyRendered() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it }, fontSizeStep = HiFontSizeStep.STEP_10)
        composeRule.waitForIdle()

        val fontScale = composeRule.runOnIdle { composeRule.density.fontScale }
        assertEquals("探针要求真实字体缩放 1.3 倍", 1.3f, fontScale, 0.001f)
        assertEquals("正文标题项必须出现一次", 1, bodyTitleCount())
        val layout = titleLayoutResult()
        assertFalse("大字号窄窗口下正文标题不得截断（实际 ${layout.lineCount} 行）", layout.hasVisualOverflow)
        assertTrue("大字号下标题应折行（实际 ${layout.lineCount} 行）", layout.lineCount >= 2)
        println("[P1b] fontScale=$fontScale titleItem=${titleItemInfo(listState)} lines=${layout.lineCount}")
    }

    /** T1c：933dp 宽屏下完整显示。 */
    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.EXPANDED_933_696)
    fun p1c_longTitle_933dp_fullyRendered() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()
        assertEquals("正文标题项必须出现一次", 1, bodyTitleCount())
        val layout = titleLayoutResult()
        assertFalse("933dp 下正文标题不得截断（实际 ${layout.lineCount} 行）", layout.hasVisualOverflow)
        println("[P1c] titleItem=${titleItemInfo(listState)} lines=${layout.lineCount}")
    }

    // ============================================== P2 顶栏标题显隐边界与透明度

    /** T2：逐像素找出顶栏标题翻转点，必须等于「标题项下沿到达顶栏底沿」。 */
    @Test
    fun p2a_topBarTitleFlipPixel_matchesTitleItemBottomReachingBarBottom() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()

        val titleSize = titleItemInfo(listState)!!.second
        val barBottom = topBarBottomPx()
        println("[P2a] titleItemSize=$titleSize barBottomPx=$barBottom density=${composeRule.density.density}")

        fun sampleScroll(k: Int): Pair<Int, Int> {
            composeRule.runOnIdle { listState.requestScrollToItem(0, k) }
            composeRule.waitForIdle()
            val item = titleItemInfo(listState)
            val itemBottomInRoot = if (item != null) barBottom + item.first + item.second else barBottom - k + titleSize
            return topBarTitleCount() to itemBottomInRoot.toInt()
        }

        var coarseFlip = -1
        var k = 0
        while (k <= titleSize + 60) {
            if (sampleScroll(k).first == 1) {
                coarseFlip = k
                break
            }
            k += 4
        }
        assertTrue("标题项滚过顶栏底沿后顶栏标题必须出现（粗扫未找到翻转点）", coarseFlip >= 0)

        var fineFlip = coarseFlip
        for (probe in maxOf(0, coarseFlip - 4) until coarseFlip) {
            if (sampleScroll(probe).first == 1) {
                fineFlip = probe
                break
            }
        }
        val flipSample = sampleScroll(fineFlip)
        val beforeSample = if (fineFlip > 0) sampleScroll(fineFlip - 1) else (-1 to -1)
        println("[P2a] coarseFlip=$coarseFlip fineFlip=$fineFlip flip=$(flipSample) before=$(beforeSample)")

        assertEquals("翻转前 1px 顶栏标题必须仍隐藏（alpha 目标 0）", 0, beforeSample.first)
        assertEquals("翻转像素上顶栏标题必须出现（alpha 目标 1）", 1, flipSample.first)
        assertEquals("翻转点必须等于标题项下沿到达顶栏底沿那一像素（标题项高 $titleSize px）", titleSize, fineFlip)
        assertTrue(
            "翻转像素上标题项下沿应落在顶栏底沿（bottom=${flipSample.second} barBottom=${barBottom.toInt()}）",
            abs(flipSample.second - barBottom.toInt()) <= 1,
        )
    }

    /** T2①：标题半露时顶栏标题仍隐藏，且点按顶栏标题区可回顶到 (0,0)。 */
    @Test
    fun p2b_halfRevealedTitle_keepsTopBarTitleHidden_andTopBarTapScrollsToTop() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()
        val titleSize = titleItemInfo(listState)!!.second
        val half = titleSize / 2
        composeRule.runOnIdle { listState.requestScrollToItem(0, half) }
        composeRule.waitForIdle()

        assertTrue("半露状态必须已进入滚动态", listState.firstVisibleItemScrollOffset > 0)
        assertTrue(
            "标题项必须仍处半露（offset+size=${titleItemInfo(listState)!!.let { it.first + it.second }}）",
            titleItemInfo(listState)!!.let { it.first + it.second } > 0,
        )
        assertEquals("标题半露时顶栏标题必须在语义树外（alpha 0）", 0, topBarTitleCount())

        val barBounds = composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot
        val tapX = barBounds.right + composeRule.density.density * 40f
        composeRule.onRoot().performTouchInput { click(Offset(tapX, barBounds.center.y)) }
        composeRule.waitForIdle()

        assertEquals("点按顶栏标题区必须回顶 (0, 0)", 0 to 0, listPosition(listState))
        assertEquals("回顶后正文标题必须可见", 1, bodyTitleCount())
        assertEquals("回顶后顶栏标题必须隐藏", 0, topBarTitleCount())
    }

    /** T2③：底栏「顶楼」回顶落 (0,0)、标题完整、「顶楼」变为已在顶部状态；隐藏时语义树只有一个标题节点。 */
    @Test
    fun p2c_bottomToolbarTopFloor_landsOnTitleAndDisablesItself() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()

        composeRule.runOnIdle { listState.requestScrollToItem(6, 0) }
        composeRule.waitForIdle()
        assertTrue("滚动后位置应离开顶部", listPosition(listState).first > 0)
        assertEquals("滚动后应看到顶栏标题", 1, topBarTitleCount())

        expandJumpBar()
        composeRule.onNodeWithText("顶楼").assertIsEnabled().performClick()
        composeRule.waitForIdle()

        assertEquals("「顶楼」必须落 (0, 0)", 0 to 0, listPosition(listState))
        assertEquals("落位后正文标题必须可见", 1, bodyTitleCount())
        assertEquals("落位后顶栏标题必须隐藏", 0, topBarTitleCount())
        val bodyBounds = bodyTitleNodes().fetchSemanticsNodes().first().boundsInRoot
        assertTrue(
            "正文标题必须完整露出（top=${bodyBounds.top} >= 顶栏底沿 ${topBarBottomPx()}）",
            bodyBounds.top >= topBarBottomPx() - 1f,
        )
        assertEquals(
            "顶栏标题隐藏时语义树里必须只有一个标题节点",
            1,
            composeRule.onAllNodesWithText(longTitle).fetchSemanticsNodes().size,
        )

        expandJumpBar()
        composeRule.onNodeWithText("顶楼").assertIsNotEnabled()
    }

    /** T2 透明度像素证据：静息 alpha 0（顶栏带区无标题墨迹），完全遮住后 alpha 1（墨迹接近正文色）。 */
    @Test
    fun p2d_topBarTitleAlpha_pixelEvidence_atRestAndWhenCovered() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()

        val restInk = bandInk()
        println("[P2d] rest: darkPixels=${restInk.first} minLuma=${restInk.second}")
        assertEquals("静息（标题完整可见）时顶栏带区不得出现标题墨迹，即 alpha=0", 0, restInk.first)

        val titleSize = titleItemInfo(listState)!!.second
        composeRule.runOnIdle { listState.requestScrollToItem(0, titleSize + 40) }
        composeRule.waitForIdle()
        assertEquals("完全遮住后顶栏标题必须在语义树内", 1, topBarTitleCount())
        val coveredInk = bandInk()
        println("[P2d] covered: darkPixels=${coveredInk.first} minLuma=${coveredInk.second}")
        assertTrue("完全遮住后顶栏带区必须出现标题墨迹（实际 ${coveredInk.first} 像素）", coveredInk.first > 40)
        assertTrue(
            "顶栏标题墨迹必须接近正文色（minLuma=${coveredInk.second} 应 < 100；alpha 明显低于 1 时会明显变浅）",
            coveredInk.second < 100,
        )
    }

    /** T2 动画：翻转后顶栏标题按动效令牌渐显（首帧最淡 → 中间帧介于 → 稳定帧最浓）。 */
    @Test
    fun p2e_topBarTitle_fadesInWithMotionToken() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()
        val titleSize = titleItemInfo(listState)!!.second

        composeRule.mainClock.autoAdvance = false
        val inks = mutableListOf<Int>()
        try {
            composeRule.runOnIdle { listState.requestScrollToItem(0, titleSize + 40) }
            repeat(30) {
                composeRule.mainClock.advanceTimeByFrame()
                inks += bandInk().first
            }
            composeRule.mainClock.advanceTimeBy(1_000L)
            inks += bandInk().first
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        println("[P2e] frameInk=$inks")
        val settled = inks.last()
        assertTrue("稳定帧顶栏标题必须有墨迹（settled=$settled）", settled > 40)
        assertTrue(
            "翻转首帧顶栏标题墨迹必须远少于稳定帧（first=${inks.first()} settled=$settled）",
            inks.first() < settled / 2,
        )
        assertTrue(
            "渐显过程中必须存在介于 0 与稳定值之间的中间帧，而不是硬切（frameInk=$inks）",
            inks.any { it in 1 until settled },
        )
        composeRule.waitForIdle()
        assertEquals("动画结束后顶栏标题仍在语义树内", 1, topBarTitleCount())
    }

    // ==================================================== P3 {N}楼 指示

    /** T3：`{N}楼` 指示随首可见楼层变化（顶部 1楼，第 5 楼在顶 5楼）。 */
    @Test
    fun p3_floorIndicator_tracksFirstVisibleFloor() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()

        assertCapsuleFloor(1)
        composeRule.runOnIdle { listState.requestScrollToItem(5, 0) }
        composeRule.waitForIdle()
        assertCapsuleFloor(5)
        println("[P3] capsule floor indicator follows first visible floor")
    }

    // ============================ P4 从第 3 页向上加载到第 1 页的锚点与标题项

    /** T4：从第 3 页打开无标题项、顶栏标题可见；向上加载到第 1 页后标题项出现且锚点零跳动。 */
    @Test
    fun p4_openLastPage_thenPrependToFirstPage_keepsAnchorAndRevealsTitle() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        val layoutFrames = java.util.Collections.synchronizedList(mutableListOf<LayoutFrameSample>())
        val layoutProbeStep = androidx.compose.runtime.mutableIntStateOf(0)
        setPane(
            repo = repo,
            listStateHolder = { listState = it },
            args = ThreadNavArgs(tid = repo.tid, title = repo.threadTitle, openLastPage = true),
            onVm = { vm = it },
            overlay = { state -> LayoutFrameProbe(state, vm!!, layoutProbeStep.intValue, layoutFrames) },
        )
        val viewModel = vm!!
        composeRule.waitForIdle()

        assertEquals("打开第 3 页应只加载第 3 页", listOf(3), repo.requestedPages.toList())
        assertEquals("第 3 页首楼应为第 41 楼", 41, viewModel.uiState.value.floors.first().floor.floor)
        assertEquals("从第 3 页打开不得出现正文标题项", 0, bodyTitleCount())
        assertEquals("从第 3 页打开顶栏标题必须可见", 1, topBarTitleCount())

        prependOnce(repo, listState, viewModel, pageToGate = 2)
        assertEquals("合入第 2 页后首加载页应为 2", 2, viewModel.uiState.value.firstLoadedPage)
        assertEquals("第 2 页首楼不是 1 楼时不得出现标题项", 0, bodyTitleCount())
        assertEquals("第 2 页首楼不是 1 楼时顶栏标题必须可见（标题项不存在）", 1, topBarTitleCount())

        // 第二次向上插页：第 2 页 → 第 1 页，标题项出现（先挂起响应，再触发）
        val gate = CompletableDeferred<Unit>()
        repo.gateForPage[1] = gate
        val requestsBefore = repo.requestedPages.count { it == 1 }
        composeRule.runOnIdle { listState.requestScrollToItem(4, 0) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { listState.requestScrollToItem(1, 34) }
        composeRule.waitForIdle()
        if (!viewModel.uiState.value.isPrepending) {
            viewModel.loadPreviousPage()
            composeRule.waitForIdle()
        }
        val anchorBefore = firstVisibleFloorSample(listState)
        assertTrue("向上加载第 1 页必须进入 prepending 态", viewModel.uiState.value.isPrepending)
        assertEquals("向上加载第 1 页必须只发 1 批请求", 1, repo.requestedPages.count { it == 1 } - requestsBefore)

        val frames = mutableListOf<Pair<String?, Int>>()
        val mergeDoneBefore = viewModel.uiState.value.floors.size
        layoutFrames.clear()
        var preMergeSamples = 0
        composeRule.mainClock.autoAdvance = false
        try {
            repeat(3) {
                composeRule.runOnIdle { layoutProbeStep.intValue++ }
                composeRule.mainClock.advanceTimeByFrame()
            }
            preMergeSamples = layoutFrames.size
            composeRule.runOnIdle { gate.complete(Unit) }
            repeat(24) {
                composeRule.runOnIdle { layoutProbeStep.intValue++ }
                composeRule.mainClock.advanceTimeByFrame()
                frames += firstVisibleFloorSample(listState)
            }
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        println("[P4] layoutFrames=${layoutFrames.toList()} (before=$mergeDoneBefore)")
        composeRule.waitForIdle()

        assertEquals("合入第 1 页后首加载页应为 1", 1, viewModel.uiState.value.firstLoadedPage)
        val anchorAfter = firstVisibleFloorSample(listState)
        println("[P4] anchorBefore=$anchorBefore anchorAfter=$anchorAfter frames=${frames.distinct()}")
        assertEquals("插页前后首个可见楼层 postId 必须不变", anchorBefore.first, anchorAfter.first)
        assertTrue(
            "插页前后首个可见楼层屏幕偏移必须不变（before=${anchorBefore.second} after=${anchorAfter.second}）",
            abs(anchorAfter.second - anchorBefore.second) <= 1,
        )
        assertTrue("布局帧探针必须在合入前已开始采样（frames=${layoutFrames.toList().take(3)}）", preMergeSamples > 0)
        assertTrue(
            "合入前采到的帧必须仍是合入前楼层数（before=$mergeDoneBefore frames=${layoutFrames.take(preMergeSamples)}）",
            layoutFrames.take(preMergeSamples).all { it.floorsCount == mergeDoneBefore },
        )
        val mergedFrames = layoutFrames.filter { it.floorsCount > mergeDoneBefore }
        assertTrue(
            "布局帧探针必须捕到合入帧（before=$mergeDoneBefore frames=${layoutFrames.toList()}）",
            mergedFrames.isNotEmpty(),
        )
        val jumped = mergedFrames.filter { it.firstFloorKey != anchorBefore.first || abs(it.firstFloorOffset - anchorBefore.second) > 1 }
        assertTrue("合入后每个布局帧都必须零跳动，实际偏离帧=${jumped.take(8)}", jumped.isEmpty())
        val jumpedSamples = frames.filter { (pid, offset) -> pid != anchorBefore.first || abs(offset - anchorBefore.second) > 1 }
        assertTrue("逐帧采样必须零跳动，实际偏离帧=${jumpedSamples.take(8)}", jumpedSamples.isEmpty())
        assertCapsuleFloor(21)

        // 回到最顶：标题项必须完整可见，顶栏标题隐藏
        composeRule.runOnIdle { listState.requestScrollToItem(0, 0) }
        composeRule.waitForIdle()
        val leading = listState.layoutInfo.visibleItemsInfo.sortedBy { it.index }.take(2).map { it.index to (it.key as String) }
        println(
            "[P4] leading=$leading floors=${viewModel.uiState.value.floors.size} " +
                "totalItems=${listState.layoutInfo.totalItemsCount}",
        )
        assertFalse("合入第 1 页后首项必须是标题项而不是楼层", (leading.first().second).startsWith("floor:"))
        assertEquals("合入第 1 页后第 2 项必须是 1 楼", "floor:${repo.tid}_p1_1", leading[1].second)
        assertEquals("合入第 1 页后回顶必须看到正文标题项", 1, bodyTitleCount())
        assertEquals("合入第 1 页后回顶顶栏标题必须隐藏", 0, topBarTitleCount())
        assertCapsuleFloor(1)
    }

    // ================================= P5 跳楼/位置栈/提醒定位/只看楼主

    /** T5a：跳到第 2 页某楼，按返回回到原楼（postId + 像素偏移）。 */
    @Test
    fun p5a_jumpToFloor_thenPopPosition_restoresOriginalFloorAndOffset() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        setPane(repo, { listState = it }, onVm = { vm = it })
        val viewModel = vm!!
        composeRule.waitForIdle()

        composeRule.runOnIdle { listState.requestScrollToItem(2, 120) }
        composeRule.waitForIdle()
        val originalFloor = firstVisibleFloorSample(listState)
        println("[P5a] original=$originalFloor")

        composeRule.runOnIdle { viewModel.jumpToFloor("${repo.tid}_p2_5") }
        composeRule.waitForIdle()
        assertEquals("跳楼应加载第 2 页", 2, viewModel.uiState.value.firstLoadedPage)
        val landed = firstVisibleFloorSample(listState)
        assertEquals("跳楼落点楼层必须正确", "${repo.tid}_p2_5", landed.first)
        assertEquals("跳楼落点必须贴顶（content-relative offset 0）", 0, landed.second)
        assertEquals("跳到第 2 页（首楼不是 1 楼）不得出现标题项", 0, bodyTitleCount())
        assertTrue("跳楼必须压入位置栈", viewModel.uiState.value.canPopPositionStack)

        assertTrue("位置栈必须可弹出", composeRule.runOnIdle { viewModel.popPosition() })
        composeRule.waitForIdle()
        val restored = firstVisibleFloorSample(listState)
        println("[P5a] restored=$restored")
        assertEquals("返回后楼层 postId 必须还原", originalFloor.first, restored.first)
        assertTrue(
            "返回后像素偏移必须还原（before=${originalFloor.second} after=${restored.second}）",
            abs(restored.second - originalFloor.second) <= 1,
        )
    }

    /** T5b：从提醒（targetPid）定位到 1 楼以外的楼层 → 落点楼层正确。 */
    @Test
    fun p5b_noticeLanding_onNonFirstFloor_landsOnTargetFloor() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        val targetPid = "${repo.tid}_p2_7"
        setPane(
            repo = repo,
            listStateHolder = { listState = it },
            args = ThreadNavArgs(tid = repo.tid, title = repo.threadTitle, targetPid = targetPid, navSeq = 1L),
        )
        composeRule.waitForIdle()
        assertEquals("提醒定位应精确加载目标页", listOf(2), repo.requestedPages.toList())
        val landed = firstVisibleFloorSample(listState)
        assertEquals("提醒定位落点楼层必须正确", targetPid, landed.first)
        assertEquals("提醒定位落点必须贴顶", 0, landed.second)
        assertEquals("定位到 1 楼以外时正文标题项不得出现", 0, bodyTitleCount())
        assertEquals("定位到 1 楼以外时顶栏标题必须可见", 1, topBarTitleCount())
    }

    /** T5c：只看楼主首条仍为 1 楼时显示标题；首条不是 1 楼时不显示。 */
    @Test
    fun p5c_authorOnlyTitleVisibility_dependsOnFirstFilteredFloor() {
        val repoWithFirstFloor = ProbeRepository()
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        setPane(repoWithFirstFloor, { listState = it }, onVm = { vm = it })
        composeRule.waitForIdle()
        composeRule.runOnIdle { vm!!.toggleAuthorOnly() }
        composeRule.waitForIdle()
        assertEquals("只看楼主过滤后首楼应为 1 楼", 1, vm!!.uiState.value.floors.first().floor.floor)
        assertEquals("首楼是 1 楼时只看楼主必须显示标题项", 1, bodyTitleCount())
        assertEquals("首楼是 1 楼时顶栏标题必须隐藏", 0, topBarTitleCount())
        assertEquals("过滤后必须落在 (0, 0)", 0 to 0, listPosition(listState))
    }

    /** T5c'：只看楼主首条不是 1 楼时无标题项（独立组合，避免同测试内二次 setContent）。 */
    @Test
    fun p5d_authorOnlyWithoutFirstFloor_hasNoTitleItem() {
        val repo = ProbeRepository(authorOnlyFirstFloor = 3)
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        setPane(repo, { listState = it }, onVm = { vm = it })
        composeRule.waitForIdle()
        composeRule.runOnIdle { vm!!.toggleAuthorOnly() }
        composeRule.waitForIdle()
        val firstFloor = vm!!.uiState.value.floors.first().floor.floor
        assertTrue("探针前提：过滤后首楼不是 1 楼（实际 $firstFloor）", firstFloor != 1)
        assertEquals("首楼不是 1 楼时不得显示标题项", 0, bodyTitleCount())
        assertEquals("首楼不是 1 楼时顶栏标题必须可见", 1, topBarTitleCount())
    }

    // ============================================== P6 短页请求计数上限

    /** T6a：短页（略超一屏、lastPage=3）打开停在顶部只发 1 批请求。 */
    @Test
    fun p6a_shortPage_openStaysWithSingleRequest() {
        val repo = ProbeRepository(lastPage = 3, firstPageFloors = 4)
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        setPane(repo, { listState = it }, onVm = { vm = it })
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()

        assertEquals(
            "打开短页停在顶部只允许 1 批请求（实际 ${repo.requestedPages.toList()}）",
            listOf(1),
            repo.requestedPages.toList(),
        )
        assertTrue("探针前提：短页必须仍有下一页", vm!!.uiState.value.hasNextPage)
        assertTrue("探针前提：略超一屏的短页必须可继续下滑", listState.canScrollForward)
        assertEquals("打开后应停在顶部", 0 to 0, listPosition(listState))
    }

    /** T6b：同一夹具的页面高度必须「略超一屏」（单独测量，滚动触发续载不影响 T6a 的计数）。 */
    @Test
    fun p6b_shortPageFixtureIsSlightlyAboveOneScreen() {
        val repo = ProbeRepository(lastPage = 3, firstPageFloors = 4)
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()
        val contentHeight = measureContentHeight(5, listState)
        val viewport = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height
        println("[P6b] contentHeight=$contentHeight viewport=$viewport")
        assertTrue("探针前提：第 1 页内容必须略超一屏（content=$contentHeight > viewport=$viewport）", contentHeight > viewport)
        assertTrue("探针前提：第 1 页内容不得远超一屏（content=$contentHeight < 2x viewport）", contentHeight < viewport * 2)
    }

    /** T6c：打开后单次上滑动作最多补发 1 批第 2 页请求，第 2 页落地后不得继续偷跑第 3 页。 */
    @Test
    fun p6c_singleSwipeAppendsAtMostOneBatch() {
        val repo = ProbeRepository(lastPage = 3, firstPageFloors = 4)
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()
        assertEquals("打开时只允许 1 批请求", listOf(1), repo.requestedPages.toList())

        val page2Gate = CompletableDeferred<Unit>()
        repo.gateForPage[2] = page2Gate
        composeRule.onNode(hasVerticalScrollMatcher()).performTouchInput {
            swipeUp(startY = bottom * 0.72f, endY = bottom * 0.48f, durationMillis = 350L)
        }
        composeRule.waitForIdle()
        println("[P6c] during flight requests=${repo.requestedPages.toList()}")
        assertEquals(
            "在途期间单次滑动只能发出 1 批第 2 页请求（实际 ${repo.requestedPages.toList()}）",
            listOf(1, 2),
            repo.requestedPages.toList(),
        )

        composeRule.runOnIdle { page2Gate.complete(Unit) }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
        println("[P6c] settled requests=${repo.requestedPages.toList()}")
        assertEquals(
            "第 2 页落地静止后不得继续自动请求第 3 页（实际 ${repo.requestedPages.toList()}）",
            listOf(1, 2),
            repo.requestedPages.toList(),
        )
    }

    /** T6d（观察项）：所有页都很短时，单次上滑可能连续补发 2 批；记录实际行为供报告引用。 */
    @Test
    fun p6d_observation_allPagesShort_singleSwipeChain() {
        val repo = ProbeRepository(lastPage = 3, floorsPerPage = 4)
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()
        assertEquals("打开时只允许 1 批请求", listOf(1), repo.requestedPages.toList())
        composeRule.onNode(hasVerticalScrollMatcher()).performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_000L)
        composeRule.waitForIdle()
        println("[P6d] all-pages-short after 1 swipe requests=${repo.requestedPages.toList()}")
        assertEquals("即便所有页都很短，第 2 页请求仍只有 1 批", 1, repo.requestedPages.count { it == 2 })
    }

    // ============================== P7 各入口落位 (0,0) + 标题可见 + 顶楼状态

    /** T7a：跳第 1 页落 (0,0)、标题可见、「顶楼」为已顶部状态。 */
    @Test
    fun p7a_jumpToPage1_landsOnTitle() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        setPane(repo, { listState = it }, onVm = { vm = it })
        val viewModel = vm!!
        composeRule.waitForIdle()

        composeRule.runOnIdle { viewModel.loadPage(2) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { listState.requestScrollToItem(5, 0) }
        composeRule.waitForIdle()
        assertEquals("第 2 页首楼不是 1 楼，不得出现标题项", 0, bodyTitleCount())

        composeRule.runOnIdle { viewModel.jumpToPage(1) }
        composeRule.waitForIdle()
        assertLandedOnTitle(listState, "跳第 1 页")
        expandJumpBar()
        composeRule.onNodeWithText("顶楼").assertIsNotEnabled()
    }

    /** T7b：带高亮的跳 1 楼仍落 1 楼（不落到标题项）。 */
    @Test
    fun p7b_highlightedJumpToFirstFloor_landsOnFloorNotOnTitleItem() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        var vm: ThreadDetailViewModel? = null
        setPane(repo, { listState = it }, onVm = { vm = it })
        val viewModel = vm!!
        composeRule.waitForIdle()

        composeRule.runOnIdle { listState.requestScrollToItem(6, 0) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { viewModel.jumpToFloor("${repo.tid}_p1_1") }
        composeRule.waitForIdle()

        assertTrue("带高亮跳 1 楼必须压入位置栈", viewModel.uiState.value.canPopPositionStack)
        assertEquals("带高亮跳 1 楼必须落在 1 楼（首可见项索引 1，标题项在 0）", 1, listPosition(listState).first)
        assertEquals("带高亮跳 1 楼落 1 楼顶", 0, listPosition(listState).second)
        assertEquals("带高亮跳 1 楼落点必须是 1 楼", "${repo.tid}_p1_1", firstVisibleFloorSample(listState).first)
        assertNotNull("带高亮跳 1 楼必须仍在高亮中", viewModel.uiState.value.highlightedFloor)
    }

    /** T7c：切新帖（同一 VM 重绑 tid）落 (0,0)、标题可见。 */
    @Test
    fun p7c_switchThread_landsOnTitle() {
        val repo = ProbeRepository()
        lateinit var listState: LazyListState
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        var args by mutableStateOf(ThreadNavArgs(tid = repo.tid, title = repo.threadTitle))
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    val state = rememberLazyListState()
                    listState = state
                    Box(Modifier.fillMaxSize()) {
                        ThreadDetailPane(
                            args = args,
                            chromeSpec = DetailChromeSpec(showBack = true),
                            onBack = {},
                            onOpenLogin = {},
                            listState = state,
                            viewModel = vm,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { listState.requestScrollToItem(7, 0) }
        composeRule.waitForIdle()
        assertTrue("切帖前应离开顶部", listPosition(listState).first > 0)

        composeRule.runOnIdle { args = ThreadNavArgs(tid = "7002", title = repo.threadTitle, navSeq = 1L) }
        composeRule.waitForIdle()
        composeRule.waitForIdle()

        assertEquals("切新帖后必须回顶 (0, 0)", 0 to 0, listPosition(listState))
        assertTrue("切新帖后必须是新帖楼层", vm.uiState.value.floors.first().postId.startsWith("7002_"))
        assertEquals("切新帖后正文标题必须可见", 1, bodyTitleCount())
        assertEquals("切新帖后顶栏标题必须隐藏", 0, topBarTitleCount())
        expandJumpBar()
        composeRule.onNodeWithText("顶楼").assertIsNotEnabled()
    }

    /** T7d：退出重进恢复 1 楼顶部阅读位 → 落 (0,0) + 标题可见。 */
    @Test
    fun p7d_resumeAtFirstFloorTop_landsOnTitle() {
        val repo = ProbeRepository(
            readingPosition = ReadingPositionEntity(
                tid = "7001",
                page = 1,
                pid = "7001_p1_1",
                offsetPx = 0,
                updatedAt = 0L,
            ),
        )
        lateinit var listState: LazyListState
        setPane(repo, { listState = it })
        composeRule.waitForIdle()

        assertEquals("恢复 1 楼顶部阅读位必须落 (0, 0)", 0 to 0, listPosition(listState))
        assertEquals("恢复后正文标题必须可见", 1, bodyTitleCount())
        assertEquals("恢复后顶栏标题必须隐藏", 0, topBarTitleCount())
        expandJumpBar()
        composeRule.onNodeWithText("顶楼").assertIsNotEnabled()
    }

    // ================================================================ 辅助

    private fun setPane(
        repo: ProbeRepository,
        listStateHolder: (LazyListState) -> Unit,
        args: ThreadNavArgs? = null,
        fontSizeStep: HiFontSizeStep = HiFontSizeStep.STEP_3,
        onVm: (ThreadDetailViewModel) -> Unit = {},
        overlay: (@Composable (LazyListState) -> Unit)? = null,
    ): ThreadDetailViewModel {
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        onVm(vm)
        val navArgs = args ?: ThreadNavArgs(tid = repo.tid, title = repo.threadTitle)
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed(), fontSizeStep = fontSizeStep) {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    tokenFontSp = HiTheme.typography.threadTitle.fontSize.value
                    tokenOnSurface = MaterialTheme.colorScheme.onSurface
                    val listState = rememberLazyListState()
                    listStateHolder(listState)
                    Box(Modifier.fillMaxSize()) {
                        ThreadDetailPane(
                            args = navArgs,
                            chromeSpec = DetailChromeSpec(showBack = true),
                            onBack = {},
                            onOpenLogin = {},
                            listState = listState,
                            viewModel = vm,
                        )
                        overlay?.invoke(listState)
                    }
                }
            }
        }
        return vm
    }

    private data class LayoutFrameSample(
        val floorsCount: Int,
        val firstFloorKey: String?,
        val firstFloorOffset: Int,
    )

    /** 在每个布局帧（含向上插页合入首帧）采样首个可见楼层，用于逐帧零跳动校验。 */
    @Composable
    private fun LayoutFrameProbe(
        listState: LazyListState,
        viewModel: ThreadDetailViewModel,
        step: Int,
        sink: MutableList<LayoutFrameSample>,
    ) {
        Spacer(
            modifier = Modifier
                .width(1.dp)
                .height(if (step % 2 == 0) 1.dp else 2.dp)
                .onLayoutRectChanged(debounceMillis = 0L, throttleMillis = 0L) {
                    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull {
                        (it.key as? String)?.startsWith("floor:") == true && it.offset + it.size > 0
                    }
                    sink += LayoutFrameSample(
                        floorsCount = viewModel.uiState.value.floors.size,
                        firstFloorKey = (item?.key as? String)?.removePrefix("floor:"),
                        firstFloorOffset = item?.offset ?: Int.MIN_VALUE,
                    )
                },
        )
    }

    private fun bodyTitleNodes(): SemanticsNodeInteractionCollection =
        composeRule.onAllNodes(
            SemanticsMatcher("title text with heading()") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == longTitle } == true &&
                    SemanticsProperties.Heading in node.config
            },
        )

    private fun topBarTitleNodes(): SemanticsNodeInteractionCollection =
        composeRule.onAllNodes(
            SemanticsMatcher("title text without heading()") { node ->
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == longTitle } == true &&
                    SemanticsProperties.Heading !in node.config
            },
        )

    private fun topBarTitleCount(): Int = topBarTitleNodes().fetchSemanticsNodes().size

    private fun bodyTitleCount(): Int = bodyTitleNodes().fetchSemanticsNodes().size

    private fun titleLayoutResult(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        bodyTitleNodes()[0].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        assertTrue("正文标题节点必须暴露 GetTextLayoutResult", results.isNotEmpty())
        return results.first()
    }

    private fun topBarBottomPx(): Float =
        composeRule.onNodeWithContentDescription("返回").fetchSemanticsNode().boundsInRoot.bottom

    private fun titleItemInfo(listState: LazyListState): Pair<Int, Int>? =
        listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { it.offset to it.size }

    private fun listPosition(listState: LazyListState): Pair<Int, Int> =
        listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset

    private fun firstVisibleFloorSample(listState: LazyListState): Pair<String?, Int> {
        val item = listState.layoutInfo.visibleItemsInfo.firstOrNull {
            (it.key as? String)?.startsWith("floor:") == true && it.offset + it.size > 0
        }
        return (item?.key as? String)?.removePrefix("floor:") to (item?.offset ?: Int.MIN_VALUE)
    }

    private fun assertLandedOnTitle(listState: LazyListState, label: String) {
        assertEquals("$label 后必须落 (0, 0)", 0 to 0, listPosition(listState))
        assertEquals("$label 后正文标题必须可见", 1, bodyTitleCount())
        assertEquals("$label 后顶栏标题必须隐藏", 0, topBarTitleCount())
    }

    private fun assertCapsuleFloor(floor: Int) {
        composeRule.onNodeWithContentDescription("第 $floor 楼，点按展开楼层跳转").assertExists()
    }

    private fun expandJumpBar() {
        val desc = (1..60).map { "第 $it 楼，点按展开楼层跳转" }
            .firstOrNull { composeRule.onAllNodesWithContentDescription(it).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("底栏楼层胶囊必须存在", desc != null)
        composeRule.onNodeWithContentDescription(desc!!).performClick()
        composeRule.waitForIdle()
    }

    private fun measureContentHeight(itemCount: Int, listState: LazyListState): Int {
        var total = 0
        for (index in 0 until itemCount) {
            composeRule.runOnIdle { listState.requestScrollToItem(index, 0) }
            composeRule.waitForIdle()
            total += listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size ?: 0
        }
        composeRule.runOnIdle { listState.requestScrollToItem(0, 0) }
        composeRule.waitForIdle()
        return total
    }

    private fun prependOnce(
        repo: ProbeRepository,
        listState: LazyListState,
        viewModel: ThreadDetailViewModel,
        pageToGate: Int,
    ) {
        val gate = CompletableDeferred<Unit>()
        repo.gateForPage[pageToGate] = gate
        val requestsBefore = repo.requestedPages.count { it == pageToGate }
        composeRule.runOnIdle { listState.requestScrollToItem(4, 0) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { listState.requestScrollToItem(0, 0) }
        composeRule.waitForIdle()
        if (!viewModel.uiState.value.isPrepending) {
            viewModel.loadPreviousPage()
            composeRule.waitForIdle()
        }
        assertTrue("向上加载第 $pageToGate 页必须进入 prepending 态", viewModel.uiState.value.isPrepending)
        assertEquals("向上加载必须只发 1 批第 $pageToGate 页请求", 1, repo.requestedPages.count { it == pageToGate } - requestsBefore)
        composeRule.runOnIdle { gate.complete(Unit) }
        composeRule.waitForIdle()
        composeRule.waitForIdle()
    }

    private fun hasVerticalScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher("hasVerticalScroll") { SemanticsProperties.VerticalScrollAxisRange in it.config }

    /** 顶栏标题带区（避开返回按钮与右侧动作图标）的暗墨迹像素数与最暗亮度。 */
    private fun bandInk(): Pair<Int, Int> {
        val density = composeRule.density.density
        val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val barBottom = topBarBottomPx().toInt()
        val x0 = (60 * density).toInt().coerceIn(0, bmp.width)
        val x1 = (bmp.width - 60 * density).toInt().coerceIn(0, bmp.width)
        val y0 = (10 * density).toInt().coerceIn(0, bmp.height)
        val y1 = (barBottom - 10 * density).toInt().coerceIn(0, bmp.height)
        var dark = 0
        var minLuma = 255
        for (y in y0 until y1) {
            for (x in x0 until x1) {
                val p = bmp.getPixel(x, y)
                val luma = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                if (luma < minLuma) minLuma = luma
                if (luma < 100) dark++
            }
        }
        return dark to minLuma
    }

    // ============================================================ 离线假仓库

    private class ProbeRepository(
        val tid: String = "7001",
        private val lastPage: Int = 3,
        val floorsPerPage: Int = 20,
        private val firstPageFloors: Int = floorsPerPage,
        private val bodyLines: Int = 4,
        private val authorOnlyFirstFloor: Int = 1,
        private val readingPosition: ReadingPositionEntity? = null,
        private val titleText: String =
            "把折叠屏当主力机用了三个月之后我整理出一份关于论坛客户端正文排版、表情渲染与多栏布局的超长标题" +
                "📱🦄PixelSupercalifragilisticexpialidocious后面还有补充说明文字用来确保标题超过八十个字符",
    ) : ThreadDetailRepository {
        val threadTitle: String get() = titleText
        val requestedPages = CopyOnWriteArrayList<Int>()
        var traceLoads: Boolean = false
        val gateForPage = mutableMapOf<Int, CompletableDeferred<Unit>>()

        override suspend fun loadPage(
            tid: String,
            page: Int,
            filter: ThreadDetailFilter,
            recordHistory: Boolean,
            forumName: String?,
            priority: AccessPriority,
        ): ThreadDetailLoadResult {
            requestedPages += page
            if (traceLoads) {
                println("[REPO] loadPage($page) stack=" + Throwable().stackTrace.take(14).joinToString(" <- ") { "${it.className.substringAfterLast('.')}.${it.methodName}" })
            }
            gateForPage.remove(page)?.await()
            val floors = (1..(if (page == 1) firstPageFloors else floorsPerPage)).map { idx ->
                val isOp = idx == 1 || idx % 5 == 0
                val text = buildString {
                    append("第 $page 页第 $idx 楼正文段落")
                    repeat(bodyLines) { append("\n这是用于撑高楼层高度的第 ${it + 1} 行说明文字，保证楼层高度接近半屏。") }
                }
                PostFloor(
                    postId = "${tid}_p${page}_$idx",
                    floor = (page - 1) * floorsPerPage + idx,
                    page = page,
                    uid = if (isOp) "100" else "${200 + idx}",
                    author = if (isOp) "楼主大人" else "坛友$idx",
                    avatarUrl = null,
                    timePost = "2026-12-11 10:${idx.toString().padStart(2, '0')}",
                    isWarned = false,
                    postStatus = null,
                    signature = null,
                    poll = null,
                    blocks = listOf(ContentBlock.Text(listOf(InlineSpan.Plain(text)))),
                )
            }
            val filtered = when (filter) {
                ThreadDetailFilter.All -> floors
                is ThreadDetailFilter.AuthorOnly -> floors.filter { it.uid == "100" }.drop(authorOnlyFirstFloor - 1)
                is ThreadDetailFilter.UserOnly -> floors.filter { it.uid == filter.uid }
            }
            return ThreadDetailLoadResult.Success(
                page = ThreadDetailPage(
                    tid = tid,
                    fid = 2,
                    title = titleText,
                    page = page,
                    lastPage = lastPage,
                    floors = filtered,
                    postsPerPageEstimate = floorsPerPage,
                    meta = emptyMeta(),
                    hasPostList = true,
                ),
                filter = if (filter is ThreadDetailFilter.AuthorOnly) ThreadDetailFilter.AuthorOnly("100") else filter,
                threadAuthorId = "100",
            )
        }

        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid, lastPage, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority): ThreadDetailLoadResult {
            val page = Regex("_p(\\d+)_").find(pid)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            return loadPage(tid ?: this.tid, page, ThreadDetailFilter.All, recordHistory, forumName, priority)
        }

        override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? =
            readingPosition?.takeIf { it.tid == tid }

        override suspend fun saveReadingPosition(
            tid: String,
            page: Int,
            pid: String,
            offsetPx: Int,
            filterMode: ReadingFilterMode,
            filterUid: String?,
            filterUserName: String?,
        ) = Unit

        override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
            floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) } }

        override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)

        override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<ThreadDetailFloorItem> =
            floors.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) }

        override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<PostFloor> = floors

        override suspend fun submitPollVote(
            fid: Int,
            tid: String,
            formhash: String,
            optionIds: List<String>,
            maxChoices: Int?,
            priority: AccessPriority,
        ): PollVoteResult = throw UnsupportedOperationException()
    }

    companion object {
        private fun emptyMeta() = DiscuzPageMeta(
            session = DiscuzSessionInfo(isLoggedIn = true, uid = "100", username = "楼主大人"),
            formhash = "abcd1234",
            errorMessage = null,
            promptCounts = PromptCounts(),
        )

        private fun createIdleGateway() = SiteAccessGateway(
            client = OkHttpClient(),
            detector = ChallengeDetector(),
            solver = ChallengeSolver { SolveResult.Cancelled },
        )
    }
}
