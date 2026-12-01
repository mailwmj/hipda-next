package net.jejer.hipda.feature.app

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Dimension
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.favorite.FavoriteKind
import net.jejer.hipda.data.favorite.FavoriteListResult
import net.jejer.hipda.data.favorite.FavoriteMutationResult
import net.jejer.hipda.data.favorite.FavoriteRepository
import net.jejer.hipda.data.favorite.FavoriteSyncResult
import net.jejer.hipda.data.local.HiDatabase
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.BlacklistSyncResult
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.accountAvatarUrl
import net.jejer.hipda.feature.login.LoginOverlayRendererImpl
import net.jejer.hipda.feature.mine.MineMenuScreen
import net.jejer.hipda.feature.mine.SearchMinePaneRendererImpl
import net.jejer.hipda.feature.settings.AccountManagementContent
import net.jejer.hipda.feature.settings.AccountManagementUiState
import net.jejer.hipda.feature.settings.SettingsGroupsPane
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U17 验收 1–3：设置首行（32dp）、「我的」顶部账号卡（48dp）、账号浮层（40dp，多账号按各自 uid 加载）
 * 的真实头像 URL 接线、未登录零请求与人像占位、失败回退首字母以及成功时边界精确贴合占位 Box 无溢出。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class AccountAvatarEntriesU17Test {

    @get:Rule
    val composeRule = createComposeRule()

    private val forumServer = "https://forum.example.invalid"
    private val alice = SavedAccount("42", "alice", "0".repeat(32), lastLoginAt = 2_000L)
    private val bob = SavedAccount("7", "bob", "1".repeat(32), lastLoginAt = 1_000L)

    @Test
    fun u17_acceptance1_realNextAppRoot_wiresExpectedAvatarUrlsToMineSettingsAndAccountOverlay() {
        val expectedAliceUrl = requireNotNull(accountAvatarUrl("42", forumServer))
        val expectedBobUrl = requireNotNull(accountAvatarUrl("7", forumServer))
        val requested = CopyOnWriteArrayList<ImageRequest>()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val recordingLoader = createTestImageLoader(context, requested, AtomicBoolean(false))
        val harness = MultiPaneTestHarness(initialSettings = AppSettings(forumServer = forumServer))
        val multiAuthRepo = FakeMultiAccountAuthRepository(active = alice, saved = listOf(alice, bob))
        val db = Room.inMemoryDatabaseBuilder(context, HiDatabase::class.java).allowMainThreadQueries().build()

        val searchMineRenderer = SearchMinePaneRendererImpl(
            searchRepository = harness.searchRepo,
            favoriteRepository = StubFavoriteRepository,
            browseHistoryDao = db.browseHistoryDao(),
            authRepository = multiAuthRepo,
            settingsRepository = harness.settingsRepo,
            siteAccessGateway = harness.gateway,
        )
        val settingsProfileRenderer = SettingsProfilePaneRendererImpl(
            appContext = context,
            settingsRepository = harness.settingsRepo,
            notificationScheduler = NoOpNotificationScheduler,
            imageLoader = recordingLoader,
            authRepository = multiAuthRepo,
            blacklistRepository = StubBlacklistRepository,
            userRepository = StubUserRepository,
            updateController = object : UpdateController {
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
            },
        )
        val loginOverlayRenderer = LoginOverlayRendererImpl(
            authRepository = multiAuthRepo,
            siteAccessGateway = harness.gateway,
        )

        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = multiAuthRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        imageLoader = recordingLoader,
                        loginOverlayRenderer = loginOverlayRenderer,
                        searchMinePaneRenderer = searchMineRenderer,
                        settingsProfilePaneRenderer = settingsProfileRenderer,
                        hostViewModel = harness.hostViewModel,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
            composeRule.waitForIdle()

            // 1. 「我的」顶部账号卡（48dp）
            requested.clear()
            composeRule.onNodeWithTag(HiShellTestTags.navItem(ShellDestination.Mine)).performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { requested.isNotEmpty() }
            composeRule.waitForIdle()
            assertEquals("「我的」账号卡请求 URL 集合必须等于 accountAvatarUrl(42)", setOf(expectedAliceUrl), requested.map { it.data.toString() }.toSet())
            assertRequestSizeDp(requested.first { it.data.toString() == expectedAliceUrl }, 48.dp, "「我的」账号卡")

            // 2. 设置首行（32dp）
            requested.clear()
            composeRule.onNodeWithText("设置").performClick()
            composeRule.waitUntil(timeoutMillis = 5_000L) { requested.isNotEmpty() }
            composeRule.waitForIdle()
            assertEquals("设置首行请求 URL 集合必须等于 accountAvatarUrl(42)", setOf(expectedAliceUrl), requested.map { it.data.toString() }.toSet())
            assertRequestSizeDp(requested.first { it.data.toString() == expectedAliceUrl }, 32.dp, "设置首行")

            // 3. 账号浮层（40dp，两个已保存账号 uid=42 与 uid=7 各自请求自己 uid 的地址）
            requested.clear()
            composeRule.onNode(hasText("alice") and hasAnyAncestor(hasTestTag(HiShellTestTags.ContentContainer)))
                .assertIsDisplayed()
                .performClick()
            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 5_000L) { requested.size >= 2 }
            composeRule.waitForIdle()
            val overlayUrls = requested.map { it.data.toString() }.toSet()
            assertEquals(
                "账号浮层两行必须分别请求 uid 42 和 uid 7 各自的头像地址",
                setOf(expectedAliceUrl, expectedBobUrl),
                overlayUrls,
            )
            assertRequestSizeDp(requested.first { it.data.toString() == expectedAliceUrl }, 40.dp, "账号浮层 uid=42")
            assertRequestSizeDp(requested.first { it.data.toString() == expectedBobUrl }, 40.dp, "账号浮层 uid=7")
        } finally {
            recordingLoader.shutdown()
            db.close()
        }
    }

    @Test
    fun u17_acceptance2_loggedOut_allThreeEntriesEmitNoImageRequestsAndShowPlaceholder() {
        val requested = CopyOnWriteArrayList<ImageRequest>()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val recordingLoader = createTestImageLoader(context, requested, AtomicBoolean(false))
        var activeEntry by mutableStateOf(0)
        var strayAvatarUrl by mutableStateOf<String?>(null)

        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalHiImageLoader provides recordingLoader) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        when (activeEntry) {
                            0 -> SettingsGroupsPane(
                                selectedGroup = SettingsGroup.Appearance,
                                isSidebar = false,
                                showBack = true,
                                onBack = {},
                                onSelectGroup = {},
                                contentPadding = PaddingValues(0.dp),
                                listState = LazyListState(),
                                account = null,
                                accountAvatarUrl = strayAvatarUrl,
                                onAccountClick = {},
                            )

                            1 -> MineMenuScreen(
                                account = null,
                                onAccountClick = {},
                                onSelectSubEntry = {},
                                accountAvatarUrl = strayAvatarUrl,
                            )

                            else -> AccountManagementContent(
                                uiState = AccountManagementUiState(currentAccount = null, savedAccounts = emptyList()),
                                onSwitchAccount = {},
                                onAddAccount = {},
                                onLogout = {},
                                onClearCredentials = {},
                                onDismiss = {},
                                resolveAvatarUrl = { uid -> accountAvatarUrl(uid, forumServer) },
                            )
                        }
                    }
                }
            }

            // 1. 设置首行未登录（即使误传非空 avatarUrl 也不发请求）
            composeRule.waitForIdle()
            assertTrue("设置首行未登录不得发图片请求，实际=$requested", requested.isEmpty())
            composeRule.onNodeWithText("登录").assertIsDisplayed()
            assertTrue("设置首行未登录不应渲染 AsyncImage", findAsyncImageLayouts(rootLayout()).isEmpty())
            assertPersonIconVisibleInSquareBox(32.dp, "设置首行未登录")
            strayAvatarUrl = accountAvatarUrl("42", forumServer)
            composeRule.waitForIdle()
            assertTrue("设置首行未登录即使传入非空 URL 也不得发请求，实际=$requested", requested.isEmpty())

            // 2. 「我的」账号卡未登录（即使误传非空 avatarUrl 也不发请求）
            strayAvatarUrl = null
            activeEntry = 1
            composeRule.waitForIdle()
            assertTrue("「我的」账号卡未登录不得发图片请求，实际=$requested", requested.isEmpty())
            composeRule.onNodeWithText("登录").assertIsDisplayed()
            composeRule.onNodeWithText("登录后即可操作").assertIsDisplayed()
            assertTrue("「我的」账号卡未登录不应渲染 AsyncImage", findAsyncImageLayouts(rootLayout()).isEmpty())
            assertPersonIconVisibleInSquareBox(48.dp, "「我的」账号卡未登录")
            strayAvatarUrl = accountAvatarUrl("42", forumServer)
            composeRule.waitForIdle()
            assertTrue("「我的」账号卡未登录即使传入非空 URL 也不得发请求，实际=$requested", requested.isEmpty())

            // 3. 账号浮层未登录（无账号）
            activeEntry = 2
            composeRule.waitForIdle()
            assertTrue("账号浮层无账号不得发图片请求，实际=$requested", requested.isEmpty())
            composeRule.onNodeWithText("账号").assertIsDisplayed()
            composeRule.onNodeWithText("添加账号").assertIsDisplayed()
            assertTrue("账号浮层无账号不应渲染 AsyncImage", findAsyncImageLayouts(rootLayout()).isEmpty())
        } finally {
            recordingLoader.shutdown()
        }
    }

    @Test
    fun u17_acceptance3_errorFallbackShowsInitial_andSuccessImageMatchesPlaceholderBoxBoundsWithoutOverflow() {
        val aliceUrl = requireNotNull(accountAvatarUrl("42", forumServer))
        val bobUrl = requireNotNull(accountAvatarUrl("7", forumServer))
        val requested = CopyOnWriteArrayList<ImageRequest>()
        val shouldFail = AtomicBoolean(true)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val testLoader = createTestImageLoader(context, requested, shouldFail)

        var activeEntry by mutableStateOf(0)
        var urlSeed by mutableStateOf(0)

        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalHiImageLoader provides testLoader) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        val suffix = if (urlSeed == 0) "" else "?v=$urlSeed"
                        when (activeEntry) {
                            0 -> SettingsGroupsPane(
                                selectedGroup = SettingsGroup.Appearance,
                                isSidebar = false,
                                showBack = true,
                                onBack = {},
                                onSelectGroup = {},
                                contentPadding = PaddingValues(0.dp),
                                listState = LazyListState(),
                                account = alice,
                                accountAvatarUrl = "$aliceUrl$suffix",
                                onAccountClick = {},
                            )

                            1 -> MineMenuScreen(
                                account = alice,
                                onAccountClick = {},
                                onSelectSubEntry = {},
                                accountAvatarUrl = "$aliceUrl$suffix",
                            )

                            else -> AccountManagementContent(
                                uiState = AccountManagementUiState(currentAccount = alice, savedAccounts = listOf(alice, bob)),
                                onSwitchAccount = {},
                                onAddAccount = {},
                                onLogout = {},
                                onClearCredentials = {},
                                onDismiss = {},
                                resolveAvatarUrl = { uid -> accountAvatarUrl(uid, forumServer)?.let { "$it$suffix" } },
                            )
                        }
                    }
                }
            }

            // ---- 1. 设置首行（32dp） ----
            verifyEntryFallbackAndSuccess(
                expectedInitials = listOf("A"),
                expectedBoxSize = 32.dp,
                expectedImageCount = 1,
                label = "设置首行",
                requested = requested,
                shouldFail = shouldFail,
                bumpUrlSeed = { urlSeed++ },
            )

            // ---- 2. 「我的」账号卡（48dp） ----
            requested.clear()
            shouldFail.set(true)
            activeEntry = 1
            verifyEntryFallbackAndSuccess(
                expectedInitials = listOf("A"),
                expectedBoxSize = 48.dp,
                expectedImageCount = 1,
                label = "「我的」账号卡",
                requested = requested,
                shouldFail = shouldFail,
                bumpUrlSeed = { urlSeed++ },
            )

            // ---- 3. 账号浮层（40dp × 2 行） ----
            requested.clear()
            shouldFail.set(true)
            activeEntry = 2
            verifyEntryFallbackAndSuccess(
                expectedInitials = listOf("A", "B"),
                expectedBoxSize = 40.dp,
                expectedImageCount = 2,
                label = "账号浮层",
                requested = requested,
                shouldFail = shouldFail,
                bumpUrlSeed = { urlSeed++ },
            )
        } finally {
            testLoader.shutdown()
        }
    }

    private fun verifyEntryFallbackAndSuccess(
        expectedInitials: List<String>,
        expectedBoxSize: Dp,
        expectedImageCount: Int,
        label: String,
        requested: CopyOnWriteArrayList<ImageRequest>,
        shouldFail: AtomicBoolean,
        bumpUrlSeed: () -> Unit,
    ) {
        // 失败分支：返回 ErrorResult 时仍显示首字母占位，不绘制成功图洋红像素
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) { requested.size >= expectedImageCount }
        composeRule.waitForIdle()
        expectedInitials.forEach { initial ->
            composeRule.onNodeWithText(initial, useUnmergedTree = true).assertIsDisplayed()
        }
        val errorImages = findAsyncImageLayouts(rootLayout())
        assertEquals("$label 失败态应挂载 $expectedImageCount 个图片节点", expectedImageCount, errorImages.size)
        val errorBmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        errorImages.forEach { img ->
            val boxBounds = requireNotNull(img.parentInfo).coordinates.boundsInRoot()
            val centerPixel = errorBmp.getPixel(boxBounds.center.x.roundToInt(), boxBounds.center.y.roundToInt())
            assertNotEquals("$label 加载失败时不应绘制成功图片像素", AndroidColor.MAGENTA, centerPixel)
        }

        // 成功分支：切到 SuccessResult 并换 URL 触发重新加载 -> 图片节点边界精确等于占位 Box（32 / 48 / 40dp），且无溢出
        requested.clear()
        shouldFail.set(false)
        bumpUrlSeed()
        composeRule.waitForIdle()
        composeRule.waitUntil(timeoutMillis = 5_000L) { requested.size >= expectedImageCount }
        composeRule.waitForIdle()

        val successImages = findAsyncImageLayouts(rootLayout())
        assertEquals("$label 成功态应挂载 $expectedImageCount 个图片节点", expectedImageCount, successImages.size)
        val successBmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        successImages.forEachIndexed { idx, img ->
            val imgBounds = img.coordinates.boundsInRoot()
            val boxBounds = requireNotNull(img.parentInfo).coordinates.boundsInRoot()
            assertBoundsEqual(boxBounds, imgBounds, "$label[$idx] 图片节点边界必须等于占位 Box 边界")
            assertEquals("$label[$idx] 占位 Box 宽应为 $expectedBoxSize", expectedBoxSize.value, with(composeRule.density) { boxBounds.width.toDp().value }, 0.5f)
            assertEquals("$label[$idx] 占位 Box 高应为 $expectedBoxSize", expectedBoxSize.value, with(composeRule.density) { boxBounds.height.toDp().value }, 0.5f)
            assertEquals("$label[$idx] 图片节点宽应为 $expectedBoxSize", expectedBoxSize.value, with(composeRule.density) { imgBounds.width.toDp().value }, 0.5f)
            assertEquals("$label[$idx] 图片节点高应为 $expectedBoxSize", expectedBoxSize.value, with(composeRule.density) { imgBounds.height.toDp().value }, 0.5f)
            assertImagePixelsInsideBoundsOnly(successBmp, boxBounds, "$label[$idx]")
        }
    }

    private fun assertRequestSizeDp(request: ImageRequest, expectedSize: Dp, label: String) {
        val expectedPx = with(composeRule.density) { expectedSize.roundToPx() }
        val resolved = runBlocking { request.sizeResolver.size() }
        assertEquals("$label 头像解码宽度应为 $expectedSize", Dimension.Pixels(expectedPx), resolved.width)
        assertEquals("$label 头像解码高度应为 $expectedSize", Dimension.Pixels(expectedPx), resolved.height)
    }

    private fun assertBoundsEqual(expected: Rect, actual: Rect, message: String) {
        assertEquals("$message (left)", expected.left, actual.left, 0.5f)
        assertEquals("$message (top)", expected.top, actual.top, 0.5f)
        assertEquals("$message (right)", expected.right, actual.right, 0.5f)
        assertEquals("$message (bottom)", expected.bottom, actual.bottom, 0.5f)
    }

    private fun assertImagePixelsInsideBoundsOnly(bmp: Bitmap, box: Rect, label: String) {
        val cx = box.center.x.roundToInt().coerceIn(0, bmp.width - 1)
        val cy = box.center.y.roundToInt().coerceIn(0, bmp.height - 1)
        assertEquals("$label 成功时占位 Box 中心应绘制真实图片像素", AndroidColor.MAGENTA, bmp.getPixel(cx, cy))

        val outsidePoints = listOf(
            (box.left - 3f).roundToInt() to cy,
            (box.right + 3f).roundToInt() to cy,
            cx to (box.top - 3f).roundToInt(),
            cx to (box.bottom + 3f).roundToInt(),
        ).filter { (x, y) -> x in 0 until bmp.width && y in 0 until bmp.height }
        outsidePoints.forEach { (x, y) ->
            assertNotEquals("$label 图片像素不得溢出占位 Box 外部 ($x,$y)", AndroidColor.MAGENTA, bmp.getPixel(x, y))
        }
    }

    private fun assertPersonIconVisibleInSquareBox(expectedSize: Dp, label: String) {
        val targetPx = with(composeRule.density) { expectedSize.toPx() }
        val boxes = mutableListOf<LayoutInfo>()
        walkLayouts(rootLayout()) { node ->
            val bounds = node.coordinates.boundsInRoot()
            if (abs(bounds.width - targetPx) <= 1f && abs(bounds.height - targetPx) <= 1f) {
                boxes += node
            }
        }
        assertTrue("$label 应存在 ${expectedSize}×${expectedSize} 占位 Box", boxes.isNotEmpty())
        val boxBounds = boxes.first().coordinates.boundsInRoot()
        val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val xStart = (boxBounds.left + 4f).roundToInt().coerceIn(0, bmp.width - 1)
        val xEnd = (boxBounds.right - 4f).roundToInt().coerceIn(0, bmp.width - 1)
        val yStart = (boxBounds.top + 4f).roundToInt().coerceIn(0, bmp.height - 1)
        val yEnd = (boxBounds.bottom - 4f).roundToInt().coerceIn(0, bmp.height - 1)
        val bgPixel = bmp.getPixel(xStart, yStart)
        var nonBgPixels = 0
        for (y in yStart..yEnd) {
            for (x in xStart..xEnd) {
                if (bmp.getPixel(x, y) != bgPixel) nonBgPixels++
            }
        }
        assertTrue("$label 占位 Box 内应绘制人像图标像素，实际=$nonBgPixels", nonBgPixels > 10)
    }

    private fun rootLayout(): LayoutInfo = composeRule.onRoot().fetchSemanticsNode().layoutInfo

    private fun findAsyncImageLayouts(root: LayoutInfo): List<LayoutInfo> {
        val result = mutableListOf<LayoutInfo>()
        walkLayouts(root) { node ->
            if (node.getModifierInfo().any { it.modifier.javaClass.name.startsWith("coil3.compose.") }) {
                result += node
            }
        }
        return result
    }

    private fun walkLayouts(node: LayoutInfo, visit: (LayoutInfo) -> Unit) {
        visit(node)
        val getter = node.javaClass.methods.firstOrNull {
            (it.name == "getChildren" || it.name.startsWith("getChildren$")) && it.parameterCount == 0
        }
        val children = (getter?.invoke(node) as? List<*>).orEmpty()
        for (child in children) {
            if (child is LayoutInfo) walkLayouts(child, visit)
        }
    }

    private fun createTestImageLoader(
        context: Application,
        requested: CopyOnWriteArrayList<ImageRequest>,
        shouldFail: AtomicBoolean,
    ): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(
                Interceptor { chain ->
                    requested += chain.request
                    if (shouldFail.get()) {
                        ErrorResult(null, chain.request, IOException("simulated load failure"))
                    } else {
                        SuccessResult(ColorImage(AndroidColor.MAGENTA, 128, 128), chain.request)
                    }
                },
            )
        }
        .build()

    private class FakeMultiAccountAuthRepository(
        active: SavedAccount?,
        saved: List<SavedAccount>,
    ) : AuthRepository {
        private val _current = MutableStateFlow(active)
        private val _saved = MutableStateFlow(saved)
        override val currentAccount: StateFlow<SavedAccount?> = _current.asStateFlow()
        override val savedAccounts: StateFlow<List<SavedAccount>> = _saved.asStateFlow()
        override val authState: StateFlow<AuthState> =
            MutableStateFlow(if (active != null) AuthState.SignedIn(active) else AuthState.SignedOut).asStateFlow()
        override var sessionEpoch: Long = 1L
        override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String) =
            error("unused")
        override suspend fun switchAccount(uid: String): LoginResult = error("unused")
        override suspend fun logout() = Unit
        override suspend fun removeAccount(uid: String) = Unit
        override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority) = SilentReloginResult.Suppressed
    }

    private object NoOpNotificationScheduler : NotificationScheduler {
        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
        override suspend fun syncFromSettings() = Unit
        override fun schedule() = Unit
        override fun cancel() = Unit
    }

    private object StubFavoriteRepository : FavoriteRepository {
        override val favoriteTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val attentionTids: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override fun isFavorite(tid: String) = false
        override fun isAttention(tid: String) = false
        override suspend fun getList(kind: FavoriteKind, page: Int, priority: AccessPriority): FavoriteListResult = error("unused")
        override suspend fun syncCache(kind: FavoriteKind, maxPages: Int, priority: AccessPriority): FavoriteSyncResult = error("unused")
        override suspend fun add(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun remove(kind: FavoriteKind, tid: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
        override suspend fun removeByForm(kind: FavoriteKind, tid: String, formhash: String, priority: AccessPriority): FavoriteMutationResult = error("unused")
    }

    private object StubBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String) = false
        override suspend fun syncBlacklist(priority: AccessPriority): BlacklistSyncResult = error("unused")
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
    }

    private object StubUserRepository : UserRepository {
        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult = error("unused")
        override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult = error("unused")
    }
}
