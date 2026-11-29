package net.jejer.hipda.feature.imageviewer

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.unit.dp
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
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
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
import net.jejer.hipda.feature.common.ImageViewerBoundsRegistry
import net.jejer.hipda.feature.common.ImageViewerLaunchArgs
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.LocalImageViewerBoundsRegistry
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.feature.threaddetail.body.PostBodyRenderer
import net.jejer.hipda.feature.threaddetail.media.ImageAspectRatioCache
import net.jejer.hipda.feature.threaddetail.media.LocalThreadImageGallery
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
 * U8 第 5 项 + R-U8 B2/B3 回归验证：
 * - (a) `thumbUrl != fullUrl`、缩略图在 Coil 内存缓存、`fullUrl` 挂起不返回时，进场首帧至 Settled 前页面同步画出缩略图；
 * - (b) 真实三栏多图点开第 3 张 → 关闭 → 再点开第 1 张 / 第 2 张，各页严格画出对应下标缩略图；
 * - B2：同楼原地编辑 `[U, V, U] -> [U, U, U]`（3 张同原图 URL、不同缩略图）点中间图仍打开第 2 页且垫底中间图自己的缩略图，并覆盖跨楼重复原图 URL + 不同缩略图；
 * - B3：危险 scheme 缩略图（含大小写、前后空白、ISO 控制字符变体）即使已预置 Coil 内存缓存，仍零缓存读取、零绘制、零 Coil 请求。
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

            assertTrue(
                "首帧应处于 Entering 期（顶栏关闭按钮尚未出现）",
                onAllNodes(hasContentDescription("关闭")).fetchSemanticsNodes().isEmpty(),
            )
            val frame0Pixel = sampleNodeCenterPixel("1 / 1")
            assertTrue(
                "首帧必须画出红色缩略图而非空透明框，实际 pixel=$frame0Pixel",
                frame0Pixel.red > 0.75f && frame0Pixel.green < 0.35f && frame0Pixel.blue < 0.35f,
            )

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
                when {
                    thumb != null -> {
                        memoryCache[MemoryCache.Key(url)] = MemoryCache.Value(thumb)
                        SuccessResult(thumb, request, DataSource.NETWORK)
                    }
                    url.contains("/uc_server/data/avatar/") -> ErrorResult(null, request, IOException("offline avatar"))
                    else -> {
                        val gate = requireNotNull(fullGates[url]) { "Unexpected image URL: $url" }
                        SuccessResult(gate.await(), request, DataSource.NETWORK)
                    }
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

            openVerifyEnteringColorAndClose(2, "3 / 3", "绿色") { c -> c.green > c.red + 0.25f && c.green > c.blue + 0.12f }
            openVerifyEnteringColorAndClose(0, "1 / 3", "红色") { c -> c.red > c.green + 0.35f && c.red > c.blue + 0.35f }
            openVerifyEnteringColorAndClose(1, "2 / 3", "蓝色") { c -> c.blue > c.red + 0.35f && c.blue > c.green + 0.15f }

            fullGates.values.forEach { gate ->
                assertFalse("所有原图全程挂起未返回，证明进场画面 100% 来自对应下标的缩略图垫底", gate.isCompleted)
            }
        }

    /**
     * B2 核心回归：同楼三张图 `[U, V, U]` 原地编辑（保留 `floorPostId` 组合）改为 `[U, U, U]`，
     * 三张图共用原图 URL `U` 但各有独立缩略图（红/蓝/绿）；点中间图必须打开第 2 页（`initialIndex = 1`）并垫底中间图自己的蓝色缩略图。
     */
    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun u8_b2_sameFloorInPlaceEditDuplicateOriginalUrl_opensMiddlePageWithMiddleThumbnail() =
        withAnimatorDurationScale(1f) {
            val sharedUrl = "https://img.example.invalid/shared_full.jpg"
            val otherUrl = "https://img.example.invalid/other_full.jpg"
            val thumb0 = "https://img.example.invalid/slot0.thumb.jpg" // 红
            val thumbV = "https://img.example.invalid/slotV.thumb.jpg" // 黄
            val thumb1 = "https://img.example.invalid/slot1.thumb.jpg" // 蓝（原地编辑后的中间图缩略图）
            val thumb2 = "https://img.example.invalid/slot2.thumb.jpg" // 绿

            val fullGates = mapOf(
                sharedUrl to CompletableDeferred<CoilImage>(),
                otherUrl to CompletableDeferred<CoilImage>(),
            )
            val thumbImages = mapOf(
                thumb0 to solidBitmap(600, 240, 0xFFD62828.toInt()).asImage(),
                thumbV to solidBitmap(600, 240, 0xFFEAB308.toInt()).asImage(),
                thumb1 to solidBitmap(600, 240, 0xFF1D4ED8.toInt()).asImage(),
                thumb2 to solidBitmap(600, 240, 0xFF15803D.toInt()).asImage(),
            )
            val memoryCache = MemoryCache.Builder().maxSizeBytes(32L * 1024 * 1024).build()
            val loader = ViewerTestImageLoader(memoryCache = memoryCache) { request ->
                val url = request.data.toString()
                val thumb = thumbImages[url]
                if (thumb != null) {
                    memoryCache[MemoryCache.Key(url)] = MemoryCache.Value(thumb)
                    SuccessResult(thumb, request, DataSource.NETWORK)
                } else {
                    SuccessResult(requireNotNull(fullGates[url]).await(), request, DataSource.NETWORK)
                }
            }

            var blocks by mutableStateOf<List<ContentBlock>>(
                listOf(
                    ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumb0, fileSizeBytes = 1024L),
                    ContentBlock.Image(fullUrl = otherUrl, thumbUrl = thumbV, fileSizeBytes = 1024L),
                    ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumb2, fileSizeBytes = 1024L),
                ),
            )
            var activeViewerArgs by mutableStateOf<ImageViewerLaunchArgs?>(null)
            val openedArgs = mutableListOf<ImageViewerLaunchArgs>()
            val boundsRegistry = ImageViewerBoundsRegistry()
            val renderer = ImageViewerRendererImpl(FakeOriginalImageDownloader(), FakeImageViewerMediaActions())

            setContent {
                val floor = remember(blocks) {
                    PostFloor(
                        postId = "p_edit_1", floor = 1, page = 1, uid = "1", author = "alice", avatarUrl = null,
                        timePost = "2026-11-29 12:00", isWarned = false, postStatus = null, signature = null, poll = null,
                        blocks = blocks,
                    )
                }
                val gallery = remember(floor) { extractThreadGalleryItems(listOf(ThreadDetailFloorItem(floor, false))) }
                CompositionLocalProvider(
                    LocalHiImageLoader provides loader,
                    LocalThreadImageGallery provides gallery,
                    LocalImageViewerBoundsRegistry provides boundsRegistry,
                ) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.fillMaxSize()) {
                            val listState = rememberLazyListState()
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                PostBodyRenderer(
                                    blocks = blocks,
                                    floorPostId = "p_edit_1",
                                    listState = listState,
                                    onOpenImageViewer = { args ->
                                        openedArgs += args
                                        activeViewerArgs = args
                                    },
                                )
                            }
                            activeViewerArgs?.let { args ->
                                Box(Modifier.fillMaxSize().background(Color.Black)) {
                                    renderer.Overlay(args = args, onDismiss = { activeViewerArgs = null })
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()

            // 原地编辑：保留 floorPostId = "p_edit_1"，把中间图从 otherUrl 改为与首尾相同的 sharedUrl（独立蓝色缩略图 thumb1）
            blocks = listOf(
                ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumb0, fileSizeBytes = 1024L),
                ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumb1, fileSizeBytes = 1024L),
                ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumb2, fileSizeBytes = 1024L),
            )
            waitForIdle()
            assertNotNull("编辑后的中间图蓝色缩略图应已进入 Coil 内存缓存", memoryCache[MemoryCache.Key(thumb1)])

            val thumbMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image) and
                hasClickAction() and
                !hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "看图"))
            assertEquals(3, onAllNodes(thumbMatcher, useUnmergedTree = true).fetchSemanticsNodes().size)

            // 点击中间图（下标 1）：必须打开第 2 页（initialIndex == 1）并同步以中间图自己的蓝色缩略图垫底
            mainClock.autoAdvance = false
            try {
                onAllNodes(thumbMatcher, useUnmergedTree = true)[1].performClick()
                mainClock.advanceTimeByFrame()
                val args = requireNotNull(openedArgs.lastOrNull())
                assertEquals("同楼原地编辑产生 3 个相同原图 URL 后，点中间图必须仍打开中间页（initialIndex = 1）", 1, args.initialIndex)
                assertEquals(listOf(sharedUrl, sharedUrl, sharedUrl), args.urls)
                assertEquals("每页缩略图必须按画廊条目下标严格一一对应", listOf(thumb0, thumb1, thumb2), args.thumbnailUrls)

                assertTrue(
                    "首帧应处于 Entering 期（关闭按钮尚未出现）",
                    onAllNodes(hasContentDescription("关闭")).fetchSemanticsNodes().isEmpty(),
                )
                val enteringPixel = sampleNodeCenterPixel("2 / 3")
                assertTrue(
                    "进场期第 2 页必须画出中间图自己的蓝色缩略图（绝不能串为首图红或末图绿），实际 pixel=$enteringPixel",
                    enteringPixel.blue > enteringPixel.red + 0.35f && enteringPixel.blue > enteringPixel.green + 0.15f,
                )
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            onNodeWithText("2 / 3").assertIsDisplayed()
            assertFalse("共享原图 URL 全程挂起未返回", fullGates.getValue(sharedUrl).isCompleted)
        }

    /**
     * B2 补充：跨楼重复原图 URL + 不同缩略图（p1 红 / p2 黄 / p3 绿），点 p3 进场为绿、关后再点 p1 进场为红。
     */
    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun u8_b2_crossFloorDuplicateOriginalUrl_distinctThumbnails_mapsExactPageAndThumb() =
        withAnimatorDurationScale(1f) {
            val sharedUrl = "https://img.example.invalid/cross_shared.jpg"
            val midUrl = "https://img.example.invalid/cross_mid.jpg"
            val thumbP1 = "https://img.example.invalid/cross_p1.thumb.jpg" // 红
            val thumbP2 = "https://img.example.invalid/cross_p2.thumb.jpg" // 黄
            val thumbP3 = "https://img.example.invalid/cross_p3.thumb.jpg" // 绿

            val fullGate = CompletableDeferred<CoilImage>()
            val thumbImages = mapOf(
                thumbP1 to solidBitmap(600, 240, 0xFFD62828.toInt()).asImage(),
                thumbP2 to solidBitmap(600, 240, 0xFFEAB308.toInt()).asImage(),
                thumbP3 to solidBitmap(600, 240, 0xFF15803D.toInt()).asImage(),
            )
            val memoryCache = MemoryCache.Builder().maxSizeBytes(32L * 1024 * 1024).build()
            val loader = ViewerTestImageLoader(memoryCache = memoryCache) { request ->
                val url = request.data.toString()
                thumbImages[url]?.let { img ->
                    memoryCache[MemoryCache.Key(url)] = MemoryCache.Value(img)
                    SuccessResult(img, request, DataSource.NETWORK)
                } ?: SuccessResult(fullGate.await(), request, DataSource.NETWORK)
            }

            val floors = listOf(
                ThreadDetailFloorItem(
                    PostFloor("p1", 1, 1, "1", "alice", null, "2026-11-29 12:00", false, null, null, null,
                        listOf(ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumbP1, fileSizeBytes = 1024L))),
                    false,
                ),
                ThreadDetailFloorItem(
                    PostFloor("p2", 2, 1, "2", "bob", null, "2026-11-29 12:01", false, null, null, null,
                        listOf(ContentBlock.Image(fullUrl = midUrl, thumbUrl = thumbP2, fileSizeBytes = 1024L))),
                    false,
                ),
                ThreadDetailFloorItem(
                    PostFloor("p3", 3, 1, "3", "charlie", null, "2026-11-29 12:02", false, null, null, null,
                        listOf(ContentBlock.Image(fullUrl = sharedUrl, thumbUrl = thumbP3, fileSizeBytes = 1024L))),
                    false,
                ),
            )
            var activeViewerArgs by mutableStateOf<ImageViewerLaunchArgs?>(null)
            val boundsRegistry = ImageViewerBoundsRegistry()
            val renderer = ImageViewerRendererImpl(FakeOriginalImageDownloader(), FakeImageViewerMediaActions())

            setContent {
                val gallery = remember { extractThreadGalleryItems(floors) }
                CompositionLocalProvider(
                    LocalHiImageLoader provides loader,
                    LocalThreadImageGallery provides gallery,
                    LocalImageViewerBoundsRegistry provides boundsRegistry,
                ) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.fillMaxSize()) {
                            val listState = rememberLazyListState()
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                floors.forEach { item ->
                                    PostBodyRenderer(
                                        blocks = item.floor.blocks,
                                        floorPostId = item.floor.postId,
                                        listState = listState,
                                        onOpenImageViewer = { activeViewerArgs = it },
                                    )
                                }
                            }
                            activeViewerArgs?.let { args ->
                                Box(Modifier.fillMaxSize().background(Color.Black)) {
                                    renderer.Overlay(args = args, onDismiss = { activeViewerArgs = null })
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()

            val thumbMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image) and
                hasClickAction() and
                !hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "看图"))

            // 1. 点击 p3（下标 2，绿）
            mainClock.autoAdvance = false
            try {
                onAllNodes(thumbMatcher, useUnmergedTree = true)[2].performClick()
                mainClock.advanceTimeByFrame()
                val p3Pixel = sampleNodeCenterPixel("3 / 3")
                assertTrue("跨楼点击 p3 进场应画出绿色缩略图，实际 pixel=$p3Pixel", p3Pixel.green > p3Pixel.red + 0.25f && p3Pixel.green > p3Pixel.blue + 0.12f)
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            onNodeWithContentDescription("关闭").performClick()
            waitForIdle()

            // 2. 关闭后点击 p1（下标 0，红）
            mainClock.autoAdvance = false
            try {
                onAllNodes(thumbMatcher, useUnmergedTree = true)[0].performClick()
                mainClock.advanceTimeByFrame()
                val p1Pixel = sampleNodeCenterPixel("1 / 3")
                assertTrue("跨楼点击 p1 进场应画出红色缩略图，实际 pixel=$p1Pixel", p1Pixel.red > p1Pixel.green + 0.35f && p1Pixel.red > p1Pixel.blue + 0.35f)
            } finally {
                mainClock.autoAdvance = true
            }
            waitForIdle()
            assertFalse(fullGate.isCompleted)
        }

    /**
     * B3 完整白名单回归（覆盖缓存命中路径 + 像素绘制 + Coil 请求）：
     * 逐项测试大小写、前后空白、ISO 控制字符与全部危险 scheme，均预置洋红毒图至 Coil 内存缓存且挂起合法原图，
     * 断言绝不查询危险缓存键、绝不画出洋红像素、绝不向 Coil 发起危险缩略图请求。
     */
    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun u8_item5_dangerousThumbnailUrl_blockedByWhitelistAcrossOverlayAndRenderer() = withAnimatorDurationScale(1f) {
        val validUrl = "https://img.example.invalid/safe_full.jpg"
        val dangerousThumbs = listOf(
            "JAVASCRIPT:alert(1)",
            " javascript:alert(1)",
            "javascript:alert(1) ",
            "java\u0000script:alert(1)",
            "file:///etc/passwd",
            "content://media/external/images/1",
            "data:image/png;base64,AAA",
            "intent://scan/#Intent;end",
            "mailto:test@example.com",
        )
        val backingCache = MemoryCache.Builder().maxSizeBytes(16L * 1024 * 1024).build()
        val recordingCache = RecordingMemoryCache(backingCache)
        val poisonImage = solidBitmap(400, 300, 0xFFFF00FF.toInt()).asImage() // 鲜明洋红毒图
        dangerousThumbs.forEach { bad ->
            backingCache[MemoryCache.Key(bad)] = MemoryCache.Value(poisonImage)
            backingCache[MemoryCache.Key(bad.trim())] = MemoryCache.Value(poisonImage)
            backingCache[MemoryCache.Key(bad.trim().lowercase())] = MemoryCache.Value(poisonImage)
        }
        val fullGate = CompletableDeferred<CoilImage>()
        val loader = ViewerTestImageLoader(memoryCache = recordingCache) { request ->
            if (request.data.toString() == validUrl) {
                SuccessResult(fullGate.await(), request, DataSource.NETWORK)
            } else {
                SuccessResult(poisonImage, request, DataSource.NETWORK)
            }
        }
        val renderer = ImageViewerRendererImpl(FakeOriginalImageDownloader(), FakeImageViewerMediaActions())
        var caseIndex by mutableIntStateOf(0)

        mainClock.autoAdvance = false
        try {
            setContent {
                CompositionLocalProvider(LocalHiImageLoader provides loader) {
                    HiTheme(themeMode = HiThemeMode.DARK, seed = HiColorPresets.Brand.toSeed()) {
                        Box(Modifier.fillMaxSize().background(Color.Black)) {
                            val currentBad = dangerousThumbs[caseIndex]
                            key(caseIndex) {
                                renderer.Overlay(
                                    args = ImageViewerLaunchArgs(
                                        urls = listOf(validUrl),
                                        initialIndex = 0,
                                        thumbnailUrls = listOf(currentBad),
                                    ),
                                    onDismiss = {},
                                )
                            }
                        }
                    }
                }
            }

            dangerousThumbs.forEachIndexed { idx, badThumb ->
                if (idx > 0) {
                    recordingCache.queriedKeys.clear()
                    caseIndex = idx
                }
                mainClock.advanceTimeByFrame()
                mainClock.advanceTimeByFrame()

                // 1. 缓存命中路径：危险缩略图绝不可用于查询 MemoryCache
                assertFalse(
                    "危险缩略图 [$badThumb] 不得查询 Coil MemoryCache，实际查询键=${recordingCache.queriedKeys}",
                    recordingCache.queriedKeys.any { it.key == badThumb || it.key == badThumb.trim() || it.key == badThumb.trim().lowercase() },
                )

                // 2. 像素渲染路径：原图挂起且背景纯黑，绝不可画出预置的洋红毒图
                val px = sampleNodeCenterPixel("1 / 1")
                assertTrue(
                    "危险缩略图 [$badThumb] 即使已在内存缓存也不得绘制洋红毒图，实际 pixel=$px",
                    px.red < 0.05f && px.green < 0.05f && px.blue < 0.05f,
                )

                // 3. 网络/解码请求路径：Coil 仅允许请求合法主图 validUrl
                assertTrue(
                    "危险缩略图 [$badThumb] 不得发起 Coil 请求，实际请求=${loader.requestedUrls}",
                    loader.requestedUrls.all { it == validUrl },
                )
            }
            assertFalse(fullGate.isCompleted)
        } finally {
            mainClock.autoAdvance = true
        }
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

private class RecordingMemoryCache(
    private val delegate: MemoryCache,
) : MemoryCache by delegate {
    val queriedKeys = CopyOnWriteArrayList<MemoryCache.Key>()

    override fun get(key: MemoryCache.Key): MemoryCache.Value? {
        queriedKeys += key
        return delegate[key]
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
