package net.jejer.hipda.feature.threaddetail

import android.app.Application
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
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
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.common.DetailChromeSpec
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.threaddetail.media.ImageAspectRatioCache
import net.jejer.hipda.feature.threaddetail.media.OfflineTestImageLoader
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
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U38 帖子详情正文顶部完整标题截图基线（前缀 `thread_detail_full_title_`）：
 * - 411dp 浅色 / 深色（长标题在正文顶部完整折行，顶栏标题隐藏）；
 * - 340dp + 30sp（`STEP_10`）+ `@Config(fontScale = 1.3f)` 浅色（验证大字窄屏完整无截断）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ThreadDetailFullTitleScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_detail_full_title_w411_light() = captureFullTitle(
        name = "thread_detail_full_title_w411_light",
        themeMode = HiThemeMode.LIGHT,
        expectedFontScale = 1.0f,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun thread_detail_full_title_w411_dark() = captureFullTitle(
        name = "thread_detail_full_title_w411_dark",
        themeMode = HiThemeMode.DARK,
        expectedFontScale = 1.0f,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.NARROW_340_800, fontScale = 1.3f)
    fun thread_detail_full_title_w340_step10_scale13_light() = captureFullTitle(
        name = "thread_detail_full_title_w340_step10_scale13_light",
        themeMode = HiThemeMode.LIGHT,
        fontSizeStep = HiFontSizeStep.STEP_10,
        expectedFontScale = 1.3f,
    )

    private fun captureFullTitle(
        name: String,
        themeMode: HiThemeMode,
        fontSizeStep: HiFontSizeStep = HiFontSizeStep.STEP_3,
        expectedFontScale: Float,
    ) {
        val repo = LongTitleSnapshotRepository()
        val vm = ThreadDetailViewModel(repo, createIdleGateway())
        val offlineImageLoader = OfflineTestImageLoader.success(
            width = 400,
            height = 300,
            dark = themeMode == HiThemeMode.DARK,
        )
        ImageAspectRatioCache.Default.clear()
        val staticScale = object : MotionDurationScale {
            override val scaleFactor: Float = 0f
        }
        var observedFontScale = 0f

        composeRule.setContent {
            observedFontScale = LocalDensity.current.fontScale
            CompositionLocalProvider(LocalHiImageLoader provides offlineImageLoader) {
                HiTheme(
                    themeMode = themeMode,
                    seed = HiColorPresets.Brand.toSeed(),
                    fontSizeStep = fontSizeStep,
                    motionDurationScale = staticScale,
                ) {
                    ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                        val listState = rememberLazyListState()
                        ThreadDetailPane(
                            args = ThreadNavArgs(
                                tid = "2603800",
                                title = LONG_SNAPSHOT_TITLE,
                                fid = 2,
                                forumName = "Discovery",
                                author = "linus_hi",
                            ),
                            chromeSpec = DetailChromeSpec(showBack = true),
                            onBack = {},
                            onOpenLogin = {},
                            listState = listState,
                            viewModel = vm,
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals("LocalDensity.current.fontScale 必须匹配 @Config(fontScale)", expectedFontScale, observedFontScale, 0.01f)
        val titleNodes = composeRule.onAllNodesWithText(LONG_SNAPSHOT_TITLE).fetchSemanticsNodes()
        assertEquals("顶部状态语义树只能暴露 1 份正文标题", 1, titleNodes.size)
        val layouts = mutableListOf<TextLayoutResult>()
        val ok = titleNodes.single().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) == true
        assertTrue(ok && layouts.isNotEmpty())
        assertFalse("截图中的长标题不得出现视觉截断", layouts.single().hasVisualOverflow)
        assertTrue("截图中的长标题应折行显示", layouts.single().lineCount >= 2)
        assertEquals(expectedFontScale, layouts.single().layoutInput.density.fontScale, 0.01f)

        composeRule.assertGlassSurfaceCountAtMost(2)
        composeRule.onRoot().captureHiSnapshot(name)
        ImageAspectRatioCache.Default.clear()
    }

    private class LongTitleSnapshotRepository : ThreadDetailRepository {
        override suspend fun loadPage(
            tid: String,
            page: Int,
            filter: ThreadDetailFilter,
            recordHistory: Boolean,
            forumName: String?,
            priority: AccessPriority,
        ): ThreadDetailLoadResult = ThreadDetailLoadResult.Success(
            page = ThreadDetailPage(
                tid = tid,
                fid = 2,
                title = LONG_SNAPSHOT_TITLE,
                page = page,
                lastPage = 3,
                floors = sampleFloors(),
                postsPerPageEstimate = 20,
                meta = DiscuzPageMeta(
                    session = DiscuzSessionInfo(isLoggedIn = true, uid = "1001", username = "linus_hi"),
                    formhash = "abcd1234",
                    errorMessage = null,
                    promptCounts = PromptCounts(),
                ),
                hasPostList = true,
            ),
            filter = filter,
            threadAuthorId = "1001",
        )

        override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid, 3, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
            loadPage(tid ?: "2603800", 1, ThreadDetailFilter.All, recordHistory, forumName, priority)

        override suspend fun getReadingPosition(tid: String): ReadingPositionEntity? = null
        override suspend fun saveReadingPosition(tid: String, page: Int, pid: String, offsetPx: Int, filterMode: ReadingFilterMode, filterUid: String?, filterUserName: String?) = Unit
        override fun observeFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> =
            floorsFlow.map { list -> list.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) } }
        override fun observeVisibleFloors(floorsFlow: Flow<List<PostFloor>>): Flow<List<ThreadDetailFloorItem>> = observeFloors(floorsFlow)
        override fun mapFloorsWithBlacklist(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<ThreadDetailFloorItem> =
            floors.map { ThreadDetailFloorItem(it, isAuthorBlocked = false) }
        override fun filterBlockedFloors(floors: List<PostFloor>, blockedUsernames: Set<String>?): List<PostFloor> = floors
        override suspend fun submitPollVote(fid: Int, tid: String, formhash: String, optionIds: List<String>, maxChoices: Int?, priority: AccessPriority): PollVoteResult =
            throw UnsupportedOperationException()
    }

    companion object {
        private const val LONG_SNAPSHOT_TITLE =
            "关于在移动端与折叠屏阅读器里完整展示超长帖子主题标题的实测记录与排版细节讨论：从常规单栏屏幕到极窄小窗与超大适老化阅读字号场景下的折行对齐、顶栏淡入淡出衔接及连续翻页楼层锚定体验总结报告"

        private fun createIdleGateway() = SiteAccessGateway(
            client = OkHttpClient(),
            detector = ChallengeDetector(),
            solver = ChallengeSolver { SolveResult.Cancelled },
        )

        private fun sampleFloors(): List<PostFloor> = listOf(
            PostFloor(
                postId = "53538001",
                floor = 1,
                page = 1,
                uid = "1001",
                author = "linus_hi",
                avatarUrl = null,
                timePost = "2026-12-11 09:30",
                isWarned = false,
                postStatus = null,
                signature = null,
                poll = null,
                blocks = listOf(
                    ContentBlock.Text(
                        listOf(
                            InlineSpan.Plain("1 楼正文紧跟在完整标题下方，左右与标题保持 16dp 对齐。上滑将标题完全收进顶栏后，顶栏单行标题才会淡入接管。"),
                        ),
                    ),
                ),
            ),
            PostFloor(
                postId = "53538002",
                floor = 2,
                page = 1,
                uid = "1002",
                author = "geek_reader",
                avatarUrl = null,
                timePost = "2026-12-11 09:42",
                isWarned = false,
                postStatus = null,
                signature = null,
                poll = null,
                blocks = listOf(
                    ContentBlock.Text(
                        listOf(
                            InlineSpan.Plain("赞同！长标题在列表里被截断后，点进详情终于能一眼看全了。"),
                        ),
                    ),
                ),
            ),
        )
    }
}
