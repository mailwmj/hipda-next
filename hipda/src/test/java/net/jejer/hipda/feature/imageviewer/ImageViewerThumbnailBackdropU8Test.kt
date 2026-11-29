package net.jejer.hipda.feature.imageviewer

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import coil3.Image as CoilImage
import coil3.asImage
import coil3.decode.DataSource
import coil3.memory.MemoryCache
import coil3.request.SuccessResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import net.jejer.hipda.data.local.ReadingFilterMode
import net.jejer.hipda.data.local.ReadingPositionEntity
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.threaddetail.PollVoteResult
import net.jejer.hipda.data.threaddetail.ThreadDetailFilter
import net.jejer.hipda.data.threaddetail.ThreadDetailFloorItem
import net.jejer.hipda.data.threaddetail.ThreadDetailLoadResult
import net.jejer.hipda.data.threaddetail.ThreadDetailRepository
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.offlinePageMeta
import net.jejer.hipda.feature.common.ImageViewerLaunchArgs
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.feature.threaddetail.media.ImageAspectRatioCache
import net.jejer.hipda.feature.threaddetail.media.buildGalleryLaunchArgs
import net.jejer.hipda.feature.threaddetail.media.extractThreadGalleryItems
import net.jejer.hipda.parser.threaddetail.ContentBlock
import net.jejer.hipda.parser.threaddetail.InlineSpan
import net.jejer.hipda.parser.threaddetail.PostFloor
import net.jejer.hipda.parser.threaddetail.ThreadDetailPage
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 第 5 项验收（看图进场缩略图垫底）：
 * - (a) `thumbUrl != fullUrl`、缩略图在 Coil 内存缓存、`fullUrl` 挂起不返回时，进场首帧至 Settled 前页面同步画出缩略图（非空）；
 * - (b) 真实三栏帖子页（`NextAppRoot + ThreadDetailPane + ImageViewerRendererImpl`）多图点开第 3 张 → 关闭 → 再点开第 1 张 / 第 2 张，
 *       进场期各页严格画出对应下标缩略图（第 3 张缩略图绝不串垫到第 1 张）；
 * - 危险 scheme 缩略图在图集提取、启动参数构造及浮层消费三层均被白名单拦截。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class ImageViewerThumbnailBackdropU8Test {

    @Before
    fun setUp() {
        ImageAspectRatioCache.Default.clear()
    }

    @After
    fun tearDown() {
        ImageAspectRatioCache.Default.clear()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun u8_item5_frame0AndEntering_rendersMemoryCachedThumbnailWhileFullUrlSuspended() = withAnimatorDurationScale(1f) {
        val thumbUrl = "https://img.example.invalid/att_01.thumb.jpg"
        val fullUrl = "https://img.example.invalid/att_01.jpg"
        val fullGate = CompletableDeferred<CoilImage>()

        val memoryCache = MemoryCache.Builder().maxSizeBytes(16L * 1024 * 1024).build()
        val thumbImage = solidBitmap(400, 300, 0xFFE63946.toInt()).asImage()
        memoryCache[MemoryCache.Key(thumbUrl)] = MemoryCache.Value(thumbImage)

        val loader = ViewerTestImageLoader(memoryCache = memoryCache) { request ->
            if (request.data.toString() == fullUrl) {
                SuccessResult(fullGate.await(), request, DataSource.NETWORK)
            } else {
                SuccessResult(thumbImage, request, DataSource.MEMORY_CACHE)
            }
        }

        val floor = PostFloor(
            postId = "p1", floor = 1, page = 1, uid = "1", author = "linus_hi", avatarUrl = null,
            timePost = "2026-11-29 12:00", isWarned = false, postStatus = null, signature = null, poll = null,
            blocks = listOf(ContentBlock.Image(fullUrl = fullUrl, thumbUrl = thumbUrl, fileSizeBytes = 2048L)),
        )
        val gallery = extractThreadGalleryItems(listOf(ThreadDetailFloorItem(floor, false)))
        val d = density.density
        val thumbRect = Rect(48f * d, 140f * d, 248f * d, 290f * d)
        val launchArgs = buildGalleryLaunchArgs(
            clickedUrl = fullUrl,
            floorPostId = "p1",
            gallery = gallery,
            sourceBoundsInWindow = thumbRect,
            imageIndexInFloor = 0,
            clickedThumbnailUrl = thumbUrl,
        )
        assertEquals(listOf(thumbUrl), launchArgs.thumbnailUrls)

        val renderer = ImageViewerRendererImpl(FakeOriginalImageDownloader(), FakeImageViewerMediaActions())
        mainClock.autoAdvance = false
        try {
            setContent {
                CompositionLocalProvider(LocalHiImageLoader provides loader) {
                    HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                            renderer.Overlay(args = launchArgs, onDismiss = {})
                        }
                    }
                }
            }

            // 首帧（Entering 起点，尚未 Settled）：必须同步命中 Coil 内存缓存画出红色缩略图，而非纯黑空框
            assertTrue(
                "首帧应处于 Entering 期（顶栏关闭按钮尚未出现）",
                onAllNodes(hasContentDescription("关闭")).fetchSemanticsNodes().isEmpty(),
            )
            val frame0Pixel = sampleNodeCenterPixel("1 / 1")
            assertTrue(
                "首帧必须画出红色缩略图而非空透明框，实际 pixel=$frame0Pixel",
                frame0Pixel.red > 0.75f && frame0Pixel.green < 0.35f && frame0Pixel.blue < 0.35f,
            )

            // 推进进场中段若干帧（仍处于 Settled 前，fullUrl 持续挂起）：每帧必须持续画出红色缩略图且不断放大
            val frame0Width = onNode(viewerImageMatcher("1 / 1"), useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.width
            var sawExpandedEnteringFrame = false
            repeat(12) {
                mainClock.advanceTimeByFrame()
                val stillEntering = onAllNodes(hasContentDescription("关闭")).fetchSemanticsNodes().isEmpty()
                val curWidth = onNode(viewerImageMatcher("1 / 1"), useUnmergedTree = true).fetchSemanticsNode().boundsInWindow.width
                val midPixel = sampleNodeCenterPixel("1 / 1")
                assertTrue(
                    "进场帧必须持续画出红色缩略图，实际 pixel=$midPixel",
                    midPixel.red > 0.75f && midPixel.green < 0.35f && midPixel.blue < 0.35f,
                )
                if (stillEntering && curWidth > frame0Width + 10f) sawExpandedEnteringFrame = true
            }
            assertTrue("进场期间缩略图应已开始从源边界向外放大（仍处于 Settled 之前）", sawExpandedEnteringFrame)
            assertFalse("原图请求必须仍处于挂起态（证明全程由缩略图垫底渲染）", fullGate.isCompleted)
        } finally {
            mainClock.autoAdvance = true
        }
    }

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun u8_item5_realNextAppRootMultiImage_openCloseReopenDifferentIndex_mapsExactThumbnailPerPage() =
        withAnimatorDurationScale(1f) {
            val specs = listOf(
                Triple("https://img.example.invalid/multi_0.thumb.jpg", "https://img.example.invalid/multi_0.jpg", 0xFFD62828.toInt()), // 红
                Triple("https://img.example.invalid/multi_1.thumb.jpg", "https://img.example.invalid/multi_1.jpg", 0xFF1D4ED8.toInt()), // 蓝
                Triple("https://img.example.invalid/multi_2.thumb.jpg", "https://img.example.invalid/multi_2.jpg", 0xFF15803D.toInt()), // 绿
            )
            val fullGates = specs.associate { (_, full, _) -> full to CompletableDeferred<CoilImage>() }
            val thumbImages = specs.associate { (thumb, _, color) -> thumb to solidBitmap(600, 240, color).asImage() }
            val memoryCache = MemoryCache.Builder().maxSizeBytes(32L * 1024 * 1024).build()

            val loader = ViewerTestImageLoader(memoryCache = memoryCache) { request ->
                val url = request.data.toString()
                val thumb = thumbImages[url]
                if (thumb != null) {
                    memoryCache[MemoryCache.Key(url)] = MemoryCache.Value(thumb)
                    SuccessResult(thumb, request, DataSource.NETWORK)
                } else {
                    val gate = requireNotNull(fullGates[url]) { "Unexpected image URL: $url" }
                    SuccessResult(gate.await(), request, DataSource.NETWORK)
                }
            }

            val repo = MultiThumbThreadDetailRepository(specs.map { (t, f, _) -> t to f })
            val harness = MultiPaneTestHarness()
            val parentOwner = ownerWithThreadDetailRepo(harness, repo)
            val renderer = ImageViewerRendererImpl(FakeOriginalImageDownloader(), FakeImageViewerMediaActions())
            harness.hostViewModel.openThread(ThreadNavArgs("2026", "多图附件缩略图垫底验证帖", 2))

            setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        imageLoader = loader,
                        imageViewerRenderer = renderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            waitForIdle()

            // 确认正文 3 张缩略图均已进 Coil 内存缓存，且 3 张原图均未入缓存
            specs.forEach { (thumb, full, _) ->
                assertNotNull("缩略图应已进入 Coil 内存缓存：$thumb", memoryCache[MemoryCache.Key(thumb)])
                assertNull("原图不应提前存在于 Coil 内存缓存：$full", memoryCache[MemoryCache.Key(full)])
            }

            val thumbMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image) and
                hasClickAction() and
                !hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "看图"))
            val thumbNodes = onAllNodes(thumbMatcher, useUnmergedTree = true).fetchSemanticsNodes()
            assertEquals("右栏应同时渲染 3 张可点击附件缩略图", 3, thumbNodes.size)

            fun openVerifyEnteringColorAndClose(index: Int, expectedPageLabel: String, colorCheckName: String, predicate: (Color) -> Boolean) {
                val sourceBounds = onAllNodes(thumbMatcher, useUnmergedTree = true)[index].fetchSemanticsNode().boundsInWindow
                mainClock.autoAdvance = false
                try {
                    onAllNodes(thumbMatcher, useUnmergedTree = true)[index].performClick()
                    var verifiedDuringEntering = false
                    var lastSample: Color? = null
                    for (frame in 0 until 40) {
                        mainClock.advanceTimeByFrame()
                        val nodes = onAllNodes(viewerImageMatcher(expectedPageLabel), useUnmergedTree = true).fetchSemanticsNodes()
                        if (nodes.isEmpty()) continue
                        val stillEntering = onAllNodes(hasContentDescription("关闭")).fetchSemanticsNodes().isEmpty()
                        val viewerBounds = nodes.first().boundsInWindow
                        // 三栏右栏缩略图在右侧，看图放大时向全屏居中左扩：采样严格位于原缩略图左外侧、且在看图框内的像素
                        if (stillEntering && viewerBounds.left < sourceBounds.left - 32f) {
                            val rootPixels = onRoot().captureToImage().toPixelMap()
                            val sampleX = ((viewerBounds.left + sourceBounds.left) * 0.5f).toInt().coerceIn(0, rootPixels.width - 1)
                            val sampleY = viewerBounds.center.y.toInt().coerceIn(0, rootPixels.height - 1)
                            val sampled = rootPixels[sampleX, sampleY]
                            lastSample = sampled
                            if (predicate(sampled)) {
                                verifiedDuringEntering = true
                                break
                            }
                        }
                    }
                    assertTrue(
                        "打开第 ${index + 1} 张（$expectedPageLabel）进场期（Settled 前）必须画出 $colorCheckName 缩略图，实际采样=$lastSample",
                        verifiedDuringEntering,
                    )
                } finally {
                    mainClock.autoAdvance = true
                }
                waitForIdle()
                onNodeWithText(expectedPageLabel).assertIsDisplayed()
                onNodeWithContentDescription("关闭").performClick()
                waitForIdle()
                assertTrue(
                    "关闭看图后浮层应完全卸载",
                    onAllNodes(viewerImageMatcher(expectedPageLabel), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
                )
            }

            // 1. 先点第 3 张（下标 2，绿）
            openVerifyEnteringColorAndClose(2, "3 / 3", "绿色") { c -> c.green > c.red + 0.25f && c.green > c.blue + 0.12f }
            // 2. 关闭后再点第 1 张（下标 0，红）—— 第 3 张绿色缩略图绝不能垫到第 1 张
            openVerifyEnteringColorAndClose(0, "1 / 3", "红色") { c -> c.red > c.green + 0.35f && c.red > c.blue + 0.35f }
            // 3. 再点第 2 张（下标 1，蓝）
            openVerifyEnteringColorAndClose(1, "2 / 3", "蓝色") { c -> c.blue > c.red + 0.35f && c.blue > c.green + 0.15f }

            fullGates.values.forEach { gate ->
                assertFalse("所有原图全程挂起未返回，证明进场画面 100% 来自对应下标的缩略图垫底", gate.isCompleted)
            }
        }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun u8_item5_dangerousThumbnailUrl_blockedByWhitelistAcrossOverlayAndRenderer() = withAnimatorDurationScale(1f) {
        val validUrl = "https://img.example.invalid/safe_full.jpg"
        val dangerousThumbs = listOf(
            "javascript:alert(1)",
            "file:///etc/passwd",
            "content://media/external/images/1",
            "intent://scan/#Intent;end",
            "data:image/png;base64,AAA",
            "mailto:test@example.com",
        )
        val memoryCache = MemoryCache.Builder().maxSizeBytes(8L * 1024 * 1024).build()
        val poisonImage = solidBitmap(100, 100, 0xFFFF00FF.toInt()).asImage()
        dangerousThumbs.forEach { bad ->
            memoryCache[MemoryCache.Key(bad)] = MemoryCache.Value(poisonImage)
        }
        val loader = ViewerTestImageLoader(memoryCache = memoryCache) { request ->
            SuccessResult(solidBitmap(400, 300, 0xFF336699.toInt()).asImage(), request, DataSource.NETWORK)
        }
        val renderer = ImageViewerRendererImpl(FakeOriginalImageDownloader(), FakeImageViewerMediaActions())

        setContent {
            CompositionLocalProvider(LocalHiImageLoader provides loader) {
                HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                    renderer.Overlay(
                        args = ImageViewerLaunchArgs(
                            urls = dangerousThumbs.map { validUrl },
                            initialIndex = 0,
                            thumbnailUrls = dangerousThumbs,
                        ),
                        onDismiss = {},
                    )
                }
            }
        }
        waitForIdle()

        assertTrue(
            "所有危险 scheme 缩略图必须被白名单拦截，禁止发起 Coil 请求：actual=${loader.requestedUrls}",
            loader.requestedUrls.all { it == validUrl },
        )
    }

    private fun ComposeUiTest.sampleNodeCenterPixel(pageIndicator: String): Color {
        val pixels = onNode(viewerImageMatcher(pageIndicator), useUnmergedTree = true)
            .captureToImage()
            .toPixelMap()
        return pixels[pixels.width / 2, pixels.height / 2]
    }

    private fun viewerImageMatcher(desc: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image) and
            hasContentDescription(desc) and
            hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "看图"))

    private fun solidBitmap(width: Int, height: Int, argb: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) }

    private fun ownerWithThreadDetailRepo(
        harness: MultiPaneTestHarness,
        repo: ThreadDetailRepository,
    ): ViewModelStoreOwner {
        val vmFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) -> ThreadDetailViewModel(repo, harness.gateway) as T
                else -> harness.vmFactory.create(modelClass)
            }
        }
        return object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = ViewModelStore()
            override val defaultViewModelProviderFactory = vmFactory
        }
    }
}

private class MultiThumbThreadDetailRepository(
    private val imagePairs: List<Pair<String, String>>,
) : ThreadDetailRepository {
    override suspend fun loadPage(
        tid: String, page: Int, filter: ThreadDetailFilter, recordHistory: Boolean, forumName: String?, priority: AccessPriority,
    ): ThreadDetailLoadResult {
        val blocks = buildList {
            add(ContentBlock.Text(listOf(InlineSpan.Plain("多图附件缩略图验证正文"))))
            imagePairs.forEach { (thumb, full) ->
                add(ContentBlock.Image(fullUrl = full, thumbUrl = thumb, fileSizeBytes = 2048L))
            }
        }
        val floor = PostFloor(
            postId = "${tid}_1", floor = 1, page = page, uid = "1", author = "贴图楼主", avatarUrl = null,
            timePost = "2026-11-29 12:00", isWarned = false, postStatus = null, signature = null, poll = null,
            blocks = blocks,
        )
        return ThreadDetailLoadResult.Success(
            page = ThreadDetailPage(tid, 2, "多图附件缩略图垫底验证帖", page, 1, listOf(floor), 1, offlinePageMeta(), true),
            filter = filter, forumName = forumName, threadAuthorId = "1",
        )
    }

    override suspend fun loadLastPage(tid: String, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
        loadPage(tid, 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
    override suspend fun loadByPostId(pid: String, tid: String?, recordHistory: Boolean, forumName: String?, priority: AccessPriority) =
        loadPage(tid ?: "2026", 1, ThreadDetailFilter.All, recordHistory, forumName, priority)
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
