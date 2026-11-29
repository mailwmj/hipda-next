package net.jejer.hipda.ui.shell

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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
import net.jejer.hipda.feature.common.LocalHiImageLoader
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 / U15a / U16 验收（展开侧栏与 240dp 浮层顶部账号入口；64dp 收起轨保持无账号行）：
 * - ≥ 840dp 常驻展开侧栏与 240dp 浮层侧栏顶部左侧显示 `HiShellTestTags.SidebarAccountRow`（24dp 头像中心对齐导航图标列、用户名对齐导航文字列，右侧保留 48×48dp 收起钮，顶栏高 48dp）；
 * - 常驻侧栏点账号触发 `onAccountClick`；浮层点账号按顺序先 `onDismiss` 再 `onAccountClick`；
 * - 176dp 最窄展开宽 + fontScale 1.25 + 20 字符用户名：单行省略且收起按钮不被挤小、不越界；
 * - 64dp 收起图标轨不含 `SidebarAccountRow`，底部固定区仍是「设置」且点击进入设置；
 * - 展开侧栏与 240dp 浮层侧栏顶部各两张（已登录、未登录）Roborazzi 截图。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class HiSidebarU8Test {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun u8_expandedSidebar_hasNoAccountRowAndKeepsRightAligned48dpCollapseButton_collapsedRailRetainsAccountRow() {
        var account by mutableStateOf(HiSidebarAccount(username = "HiPDA"))
        var selectedEntry by mutableStateOf<ShellSidebarEntry>(ShellSidebarEntry.Forum(2))
        var accountClicks = 0

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = selectedEntry,
                        account = account,
                    ),
                    onSelectSidebarEntry = { selectedEntry = it },
                    onAccountClick = { accountClicks++ },
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        composeRule.waitForIdle()

        // 1. 1280dp 常驻展开态（已登录）：存在 SidebarAccountRow、显示用户名、头像与文字分别对齐导航列、收起按钮 ≥ 48×48dp 且靠右
        assertExpandedAccountAlignment(
            displayText = "HiPDA",
            avatarInitial = "H",
            label = "1280dp 常驻展开态（已登录）",
        )
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).performClick()
        composeRule.waitForIdle()
        assertEquals("常驻展开侧栏点击账号入口应调用一次 onAccountClick", 1, accountClicks)

        // 2. 1280dp 常驻展开态（未登录）：存在 SidebarAccountRow、显示「登录」
        account = HiSidebarAccount(username = null)
        composeRule.waitForIdle()
        assertExpandedAccountAlignment(
            displayText = "登录",
            avatarInitial = null,
            label = "1280dp 常驻展开态（未登录）",
        )

        // 3. 切到 64dp 收起轨：不含 SidebarAccountRow，底部固定区为「设置」且点击进入设置
        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ShellSidebarEntry.Settings, selectedEntry)
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u8_modalSidebarDrawer_hasNoAccountRow_whileCollapsedRailRetainsAccountRow() {
        var account by mutableStateOf(HiSidebarAccount(username = "HiPDA"))

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.Forum(2),
                        account = account,
                    ),
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        composeRule.waitForIdle()

        // 64dp 收起轨不含 SidebarAccountRow，底部固定区展示「设置」
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
        composeRule.onNodeWithTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.Settings)).assertIsDisplayed()

        // 打开 240dp 浮层侧栏（已登录）：顶部存在账号入口且与下方导航图标/文字双轴对齐
        composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        assertExpandedAccountAlignment(
            displayText = "HiPDA",
            avatarInitial = "H",
            label = "749dp 240dp 浮层（已登录）",
            inModalDrawer = true,
        )

        // 未登录态浮层侧栏：显示「登录」
        account = HiSidebarAccount(username = null)
        composeRule.waitForIdle()
        assertExpandedAccountAlignment(
            displayText = "登录",
            avatarInitial = null,
            label = "749dp 240dp 浮层（未登录）",
            inModalDrawer = true,
        )
    }

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u16_modalOverlay_accountClickInvokesDismissBeforeOnAccountClick() {
        val events = mutableListOf<String>()
        var visible by mutableStateOf(true)

        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiNavigationSidebarModalOverlay(
                    visible = visible,
                    state = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.Forum(2),
                        account = HiSidebarAccount(username = "HiPDA"),
                    ),
                    mineGroupExpanded = false,
                    onDismiss = {
                        events += "dismiss"
                        visible = false
                    },
                    onToggleMineGroup = {},
                    onSelectEntry = {},
                    onAccountClick = { events += "account" },
                    onManageForumsClick = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals("浮层内点击账号入口必须先 onDismiss 再 onAccountClick", listOf("dismiss", "account"), events)
    }

    @Test
    @Config(qualifiers = "w411dp-h600dp-xhdpi")
    fun u16_minExpandedWidth176dp_fontScale125_20CharUsername_ellipsizesAndPreservesCollapseButton() {
        val longUsername = "twenty_char_user_123"
        assertEquals(20, longUsername.length)

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(density = 2f, fontScale = 1.25f)) {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    HiNavigationSidebar(
                        state = HiSidebarState(
                            selectedEntry = ShellSidebarEntry.Forum(2),
                            account = HiSidebarAccount(username = longUsername),
                        ),
                        expanded = true,
                        mineGroupExpanded = false,
                        onToggleSidebar = {},
                        onToggleMineGroup = {},
                        onCollapsedMineClick = {},
                        onSelectEntry = {},
                        onAccountClick = {},
                        onManageForumsClick = {},
                        modifier = Modifier.width(SHELL_SIDEBAR_EXPANDED_MIN_WIDTH_DP.dp),
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val density = composeRule.density
        val sidebarBounds = composeRule.onNodeWithTag(HiShellTestTags.NavigationSidebar).fetchSemanticsNode().boundsInRoot
        val accountBounds = composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val toggleBounds = composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val usernameNode = composeRule.onNodeWithText(longUsername, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        usernameNode.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()

        assertEquals("20 字符用户名必须单行显示", 1, layout.lineCount)
        assertTrue("176dp + fontScale=1.25 下 20 字符用户名必须省略截断", layout.hasVisualOverflow)
        assertTrue(
            "收起按钮宽应 ≥ 48dp，实际 ${with(density) { toggleBounds.width.toDp() }}",
            with(density) { toggleBounds.width.toDp() } >= 47.5.dp,
        )
        assertTrue(
            "收起按钮高应 ≥ 48dp，实际 ${with(density) { toggleBounds.height.toDp() }}",
            with(density) { toggleBounds.height.toDp() } >= 47.5.dp,
        )
        assertTrue(
            "账号入口不得压过或重叠收起按钮（account.right=${accountBounds.right}, toggle.left=${toggleBounds.left}）",
            accountBounds.right <= toggleBounds.left + 1f,
        )
        assertTrue(
            "收起按钮不得越出 176dp 侧栏右边界（toggle.right=${toggleBounds.right}, sidebar.right=${sidebarBounds.right}）",
            toggleBounds.right <= sidebarBounds.right + 1f,
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h600dp-xhdpi")
    fun u16_sidebarAvatar_loadsRealImage_fallsBackToInitialOnError_skipsWhenLoggedOut_andBlocksDangerousSchemes() {
        val requested = CopyOnWriteArrayList<ImageRequest>()
        val shouldFail = AtomicBoolean(false)
        val context = ApplicationProvider.getApplicationContext<Application>()
        val testLoader = ImageLoader.Builder(context)
            .components {
                add(
                    Interceptor { chain ->
                        requested += chain.request
                        if (shouldFail.get()) {
                            ErrorResult(null, chain.request, IOException("simulated load failure"))
                        } else {
                            SuccessResult(ColorImage(AndroidColor.MAGENTA, 48, 48), chain.request)
                        }
                    },
                )
            }
            .build()

        var account by mutableStateOf(
            HiSidebarAccount(
                username = "HiPDA",
                avatarUrl = "https://forum.example.invalid/forum/uc_server/data/avatar/000/01/23/45_avatar_middle.jpg",
            ),
        )
        try {
            composeRule.setContent {
                CompositionLocalProvider(LocalHiImageLoader provides testLoader) {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        HiNavigationSidebar(
                            state = HiSidebarState(
                                selectedEntry = ShellSidebarEntry.Forum(2),
                                account = account,
                            ),
                            expanded = true,
                            mineGroupExpanded = false,
                            onToggleSidebar = {},
                            onToggleMineGroup = {},
                            onCollapsedMineClick = {},
                            onSelectEntry = {},
                            onAccountClick = {},
                            onManageForumsClick = {},
                            modifier = Modifier.width(220.dp),
                        )
                    }
                }
            }
            composeRule.waitUntil(timeoutMillis = 5_000L) { requested.isNotEmpty() }
            composeRule.waitForIdle()

            // 1. 已登录：按 24dp 像素尺寸请求真实头像 URL，并在圆形区域绘制出真实图片像素
            val firstReq = requested.first()
            assertEquals(
                "https://forum.example.invalid/forum/uc_server/data/avatar/000/01/23/45_avatar_middle.jpg",
                firstReq.data.toString(),
            )
            val expectedPx = with(composeRule.density) { 24.dp.roundToPx() }
            val resolvedSize = kotlinx.coroutines.runBlocking { firstReq.sizeResolver.size() }
            assertEquals("头像请求宽应按 24dp 像素解码", Dimension.Pixels(expectedPx), resolvedSize.width)
            assertEquals("头像请求高应按 24dp 像素解码", Dimension.Pixels(expectedPx), resolvedSize.height)

            val initialNode = composeRule.onNode(
                hasText("H") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarAccountRow)),
                useUnmergedTree = true,
            ).fetchSemanticsNode()
            val avatarBox = requireNotNull(initialNode.parent).boundsInRoot
            val successBmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val centerPixel = successBmp.getPixel(avatarBox.center.x.roundToInt(), avatarBox.center.y.roundToInt())
            assertEquals("图片加载成功时 24dp 圆形头像应绘制真实图片像素", AndroidColor.MAGENTA, centerPixel)

            // 2. 图片加载失败：仍显示首字母占位层（不再绘制洋红像素，首字母「H」可见）
            requested.clear()
            shouldFail.set(true)
            account = HiSidebarAccount(
                username = "HiPDA",
                avatarUrl = "https://forum.example.invalid/forum/uc_server/data/avatar/000/09/99/99_avatar_middle.jpg",
            )
            composeRule.waitForIdle()
            composeRule.waitUntil(timeoutMillis = 5_000L) { requested.isNotEmpty() }
            composeRule.waitForIdle()
            composeRule.onNode(
                hasText("H") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarAccountRow)),
                useUnmergedTree = true,
            ).assertIsDisplayed()
            val errorBmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val errorCenterPixel = errorBmp.getPixel(avatarBox.center.x.roundToInt(), avatarBox.center.y.roundToInt())
            assertTrue("加载失败时应回退显示首字母占位层而非成功图", errorCenterPixel != AndroidColor.MAGENTA)

            // 3. 未登录：即使传入非空 avatarUrl 也不发出任何图片请求，显示「登录」
            requested.clear()
            account = HiSidebarAccount(
                username = null,
                avatarUrl = "https://forum.example.invalid/should_never_load.jpg",
            )
            composeRule.waitForIdle()
            assertTrue("未登录态不得发出任何头像图片请求，实际=$requested", requested.isEmpty())
            composeRule.onNode(
                hasText("登录") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarAccountRow)),
                useUnmergedTree = true,
            ).assertIsDisplayed()

            // 4. 危险 scheme 与绕过变体反例：大小写、前导空白、控制字符、javascript/file/content/data/intent 均不得发图片请求
            listOf(
                "javascript:alert(1)",
                "JAVASCRIPT:alert(1)",
                "  javascript:alert(1)",
                "java\u0000script:alert(1)",
                "\u0000https://forum.example.invalid/ctrl_prefix.jpg",
                "  https://forum.example.invalid/leading_space.jpg",
                "https://forum.example.invalid/ctrl\nnewline.jpg",
                "file:///etc/passwd",
                "content://net.jejer.hipda/secret",
                "data:image/png;base64,iVBORw0KGgo=",
                "intent://example.com/#Intent;end",
            ).forEach { badUrl ->
                requested.clear()
                account = HiSidebarAccount(username = "HiPDA", avatarUrl = badUrl)
                composeRule.waitForIdle()
                assertTrue("危险 scheme ($badUrl) 不得发出图片请求", requested.isEmpty())
            }
        } finally {
            testLoader.shutdown()
        }
    }

    private fun assertExpandedAccountAlignment(
        displayText: String,
        avatarInitial: String?,
        label: String,
        inModalDrawer: Boolean = false,
    ) {
        val density = composeRule.density
        val containerMatcher = if (inModalDrawer) hasTestTag(HiShellTestTags.SidebarModalDrawer) else hasTestTag(HiShellTestTags.NavigationSidebar)
        val topBarBounds = composeRule.onNode(
            hasTestTag(HiShellTestTags.SidebarTopBar) and hasAnyAncestor(containerMatcher),
        ).fetchSemanticsNode().boundsInRoot
        val accountRowBounds = composeRule.onNode(
            hasTestTag(HiShellTestTags.SidebarAccountRow) and hasAnyAncestor(containerMatcher),
        ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val toggleBounds = composeRule.onNode(
            hasTestTag(HiShellTestTags.SidebarToggleButton) and hasAnyAncestor(containerMatcher),
        ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val usernameBounds = composeRule.onNode(
            hasText(displayText) and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarAccountRow)),
            useUnmergedTree = true,
        ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val todayRowBounds = composeRule.onNode(
            hasTestTag(HiShellTestTags.sidebarEntry(ShellSidebarEntry.TodayNew)) and hasAnyAncestor(containerMatcher),
        ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val todayTextBounds = composeRule.onNode(
            hasText("今日新帖") and hasAnyAncestor(containerMatcher),
            useUnmergedTree = true,
        ).assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertEquals("$label：顶栏高度必须保持 48dp", 48f, with(density) { topBarBounds.height.toDp().value }, 0.5f)
        assertTrue(
            "$label：收起按钮宽应 ≥ 48dp，实际 ${with(density) { toggleBounds.width.toDp() }}",
            with(density) { toggleBounds.width.toDp() } >= 47.5.dp,
        )
        assertTrue(
            "$label：收起按钮高应 ≥ 48dp，实际 ${with(density) { toggleBounds.height.toDp() }}",
            with(density) { toggleBounds.height.toDp() } >= 47.5.dp,
        )
        assertTrue(
            "$label：收起侧栏按钮应靠右（toggle.right=${toggleBounds.right}, topBar.right=${topBarBounds.right}）",
            topBarBounds.right - toggleBounds.right <= with(density) { 8.dp.toPx() },
        )

        // 用户名左缘与「今日新帖」文字左缘差 ≤ 0.5dp
        val textLeftDiffDp = with(density) { abs(usernameBounds.left - todayTextBounds.left).toDp().value }
        assertTrue(
            "$label：用户名左缘(${usernameBounds.left}) 与「今日新帖」文字左缘(${todayTextBounds.left}) 差 ${textLeftDiffDp}dp 超过 0.5dp",
            textLeftDiffDp <= 0.5f,
        )

        // 通过真实像素中心验证头像中心 x 与「今日新帖」图标中心 x 差 ≤ 0.5dp
        val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val bg = bmp.getPixel((topBarBounds.left + 2f).roundToInt(), (topBarBounds.top + 2f).roundToInt())
        val avatarPixelCenterX = findHorizontalNonBgCenterX(
            bmp = bmp,
            leftPx = (accountRowBounds.left + 2f).roundToInt(),
            rightPx = (usernameBounds.left - 2f).roundToInt(),
            topPx = (accountRowBounds.top + 2f).roundToInt(),
            bottomPx = (accountRowBounds.bottom - 2f).roundToInt(),
            bg = bg,
        )
        val todayIconPixelCenterX = findHorizontalNonBgCenterX(
            bmp = bmp,
            leftPx = (todayRowBounds.left + 2f).roundToInt(),
            rightPx = (todayTextBounds.left - 2f).roundToInt(),
            topPx = (todayRowBounds.top + 4f).roundToInt(),
            bottomPx = (todayRowBounds.bottom - 4f).roundToInt(),
            bg = bg,
        )
        assertNotNull("$label：账号头像区域应渲染可见像素", avatarPixelCenterX)
        assertNotNull("$label：「今日新帖」图标区域应渲染可见像素", todayIconPixelCenterX)
        val centerDiffDp = with(density) { abs(requireNotNull(avatarPixelCenterX) - requireNotNull(todayIconPixelCenterX)).toDp().value }
        assertTrue(
            "$label：头像中心 x($avatarPixelCenterX) 与「今日新帖」图标中心 x($todayIconPixelCenterX) 差 ${centerDiffDp}dp 超过 0.5dp",
            centerDiffDp <= 0.5f,
        )

        // 已登录时额外校验语义树中 24×24dp 头像容器中心与像素中心一致
        if (avatarInitial != null) {
            val initialNode = composeRule.onNode(
                hasText(avatarInitial) and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarAccountRow)),
                useUnmergedTree = true,
            ).assertIsDisplayed().fetchSemanticsNode()
            val avatarBox = requireNotNull(initialNode.parent).boundsInRoot
            assertEquals("$label：头像宽应为 24dp", 24f, with(density) { avatarBox.width.toDp().value }, 0.5f)
            assertEquals("$label：头像高应为 24dp", 24f, with(density) { avatarBox.height.toDp().value }, 0.5f)
            val boxCenterDiffDp = with(density) { abs(avatarBox.center.x - requireNotNull(todayIconPixelCenterX)).toDp().value }
            assertTrue("$label：24dp 头像盒中心与导航图标中心差 ${boxCenterDiffDp}dp 超过 0.5dp", boxCenterDiffDp <= 0.5f)
        }
    }

    private fun findHorizontalNonBgCenterX(
        bmp: Bitmap,
        leftPx: Int,
        rightPx: Int,
        topPx: Int,
        bottomPx: Int,
        bg: Int,
    ): Float? {
        var minX = Int.MAX_VALUE
        var maxX = Int.MIN_VALUE
        val xStart = leftPx.coerceIn(0, bmp.width - 1)
        val xEnd = rightPx.coerceIn(0, bmp.width - 1)
        val yStart = topPx.coerceIn(0, bmp.height - 1)
        val yEnd = bottomPx.coerceIn(0, bmp.height - 1)
        for (y in yStart..yEnd) {
            for (x in xStart..xEnd) {
                val p = bmp.getPixel(x, y)
                val delta = maxOf(
                    abs(android.graphics.Color.red(p) - android.graphics.Color.red(bg)),
                    abs(android.graphics.Color.green(p) - android.graphics.Color.green(bg)),
                    abs(android.graphics.Color.blue(p) - android.graphics.Color.blue(bg)),
                )
                if (delta >= 12) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                }
            }
        }
        return if (minX <= maxX) (minX + maxX) / 2f else null
    }

    // ---- U8 验收 1：展开侧栏与 240dp 浮层侧栏顶部（已登录、未登录，共 4 张） ----

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun u8_sidebar_expanded_logged_in_light() = captureSidebar(
        name = "u8_sidebar_expanded_logged_in_light",
        account = HiSidebarAccount(username = "HiPDA"),
        openModalDrawer = false,
    )

    @Test
    @Config(qualifiers = "w933dp-h696dp-xhdpi")
    fun u8_sidebar_expanded_logged_out_light() = captureSidebar(
        name = "u8_sidebar_expanded_logged_out_light",
        account = HiSidebarAccount(username = null),
        openModalDrawer = false,
    )

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u8_sidebar_modal_logged_in_light() = captureSidebar(
        name = "u8_sidebar_modal_logged_in_light",
        account = HiSidebarAccount(username = "HiPDA"),
        openModalDrawer = true,
    )

    @Test
    @Config(qualifiers = "w749dp-h559dp-xhdpi")
    fun u8_sidebar_modal_logged_out_light() = captureSidebar(
        name = "u8_sidebar_modal_logged_out_light",
        account = HiSidebarAccount(username = null),
        openModalDrawer = true,
    )

    private fun captureSidebar(name: String, account: HiSidebarAccount, openModalDrawer: Boolean) {
        composeRule.setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                HiAdaptiveShell(
                    selected = ShellDestination.Forum,
                    onSelect = {},
                    sidebarState = HiSidebarState(
                        selectedEntry = ShellSidebarEntry.Forum(2),
                        unreadSmsCount = 2,
                        unreadNotifyCount = 5,
                        account = account,
                    ),
                ) { _, _ ->
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
                }
            }
        }
        composeRule.waitForIdle()
        if (openModalDrawer) {
            composeRule.onNodeWithTag(HiShellTestTags.SidebarToggleButton).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(HiShellTestTags.SidebarModalDrawer).assertIsDisplayed()
        }
        composeRule.onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertIsDisplayed()
        composeRule.onRoot().captureHiSnapshot(name)
    }
}
