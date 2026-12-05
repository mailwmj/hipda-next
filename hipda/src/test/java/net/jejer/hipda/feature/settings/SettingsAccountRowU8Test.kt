package net.jejer.hipda.feature.settings

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.message.deriveAvatarBaseUrl
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.resolveSidebarAccount
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.LoginOverlayRenderer
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.parser.common.DiscuzUrlHelper
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.captureHiSnapshot
import net.jejer.hipda.ui.designsystem.glass.GlassEnvironmentState
import net.jejer.hipda.ui.designsystem.glass.ProvideGlassEnvironment
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import net.jejer.hipda.ui.shell.HiShellTestTags
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U8 裁决第 1 项（方案 B：设置首行独立账号入口）：
 * - 截图：`u8_settings_account_row_logged_in_light` / `u8_settings_account_row_logged_out_light`（浅色各一张）；
 * - 断言：单栏与宽屏均渲染首行账号行（行高 ≥ 56dp、位于「外观与阅读」上方且留分组间距）；
 * - 真实 `NextAppRoot` 链路：已登录点击触发 `LoginOverlayMode.AccountMenu`，未登录点击触发 `LoginOverlayMode.Login`。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34])
class SettingsAccountRowU8Test {

    private val sampleAccount = SavedAccount(
        uid = "1001",
        username = "hipda_veteran",
        passwordMd5 = "0123456789abcdef0123456789abcdef",
        lastLoginAt = 2_000L,
    )

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u8_settings_account_row_logged_in_light() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                SettingsGroupsPane(
                    selectedGroup = SettingsGroup.Appearance,
                    isSidebar = false,
                    showBack = true,
                    onBack = {},
                    onSelectGroup = {},
                    contentPadding = PaddingValues(0.dp),
                    listState = LazyListState(),
                    account = sampleAccount,
                    onAccountClick = {},
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onNodeWithText("hipda_veteran").assertIsDisplayed()
        onRoot().captureHiSnapshot("u8_settings_account_row_logged_in_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u8_settings_account_row_logged_out_light() = withAnimatorDurationScale(0f) {
        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                SettingsGroupsPane(
                    selectedGroup = SettingsGroup.Appearance,
                    isSidebar = false,
                    showBack = true,
                    onBack = {},
                    onSelectGroup = {},
                    contentPadding = PaddingValues(0.dp),
                    listState = LazyListState(),
                    account = null,
                    onAccountClick = {},
                )
            }
        }
        waitForIdle()
        assertGlassSurfaceCountAtMost(0)
        onNodeWithText("登录").assertIsDisplayed()
        onRoot().captureHiSnapshot("u8_settings_account_row_logged_out_light")
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
    fun u8_settingsAccountRow_heightSpacingAndClicks_acrossSinglePaneAndSidebar() = withAnimatorDurationScale(0f) {
        var account by mutableStateOf<SavedAccount?>(null)
        var isSidebar by mutableStateOf(false)
        var clickCount = 0

        setContent {
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                SettingsGroupsPane(
                    selectedGroup = SettingsGroup.Appearance,
                    isSidebar = isSidebar,
                    showBack = !isSidebar,
                    onBack = {},
                    onSelectGroup = {},
                    contentPadding = PaddingValues(0.dp),
                    listState = LazyListState(),
                    account = account,
                    onAccountClick = { clickCount++ },
                )
            }
        }
        waitForIdle()

        val loginNode = onNodeWithText("登录").assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        val loginBounds = loginNode.fetchSemanticsNode().boundsInRoot
        val firstGroupBounds = onNodeWithText("外观与阅读").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "未登录账号行应位于首组上方并留有分组间距：loginBottom=${loginBounds.bottom}, groupTop=${firstGroupBounds.top}",
            firstGroupBounds.top - loginBounds.bottom >= with(density) { 12.dp.toPx() },
        )
        loginNode.performClick()
        assertEquals(1, clickCount)

        // 切至宽屏侧栏态 + 已登录：同样显示账号行并可点击
        isSidebar = true
        account = sampleAccount
        waitForIdle()
        val accountNode = onNodeWithText("hipda_veteran").assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        val accountBounds = accountNode.fetchSemanticsNode().boundsInRoot
        val groupBoundsWide = onNodeWithText("外观与阅读").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "宽屏已登录账号行应位于首组上方并留有分组间距",
            groupBoundsWide.top - accountBounds.bottom >= with(density) { 12.dp.toPx() },
        )
        accountNode.performClick()
        assertEquals(2, clickCount)
    }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.TABLET_1280_800)
    fun u8_settingsAccountRow_inRealNextAppRoot_triggersAccountMenuWhenLoggedInAndLoginWhenLoggedOut() =
        withAnimatorDurationScale(0f) {
            val harness = MultiPaneTestHarness()
            val accountFlow = MutableStateFlow<SavedAccount?>(sampleAccount)
            val openedModes = mutableListOf<LoginOverlayMode>()

            val loginRenderer = object : LoginOverlayRenderer {
                @Composable
                override fun Content(mode: LoginOverlayMode, onDismiss: () -> Unit, onLoginSuccess: () -> Unit) {
                    if (openedModes.lastOrNull() != mode) openedModes += mode
                }
            }
            val settingsRenderer = object : SettingsProfilePaneRenderer {
                @Composable
                override fun SettingsGroupsContent(
                    selectedGroup: SettingsGroup,
                    isSidebar: Boolean,
                    showBack: Boolean,
                    onBack: (() -> Unit)?,
                    onSelectGroup: (SettingsGroup) -> Unit,
                    contentPadding: PaddingValues,
                    listState: LazyListState,
                ) = SettingsGroupsPane(selectedGroup, isSidebar, showBack, onBack, onSelectGroup, contentPadding, listState)

                @Composable
                override fun SettingsGroupsContent(
                    selectedGroup: SettingsGroup,
                    isSidebar: Boolean,
                    showBack: Boolean,
                    onBack: (() -> Unit)?,
                    onSelectGroup: (SettingsGroup) -> Unit,
                    contentPadding: PaddingValues,
                    listState: LazyListState,
                    account: SavedAccount?,
                    onAccountClick: () -> Unit,
                ) = SettingsGroupsPane(
                    selectedGroup = selectedGroup,
                    isSidebar = isSidebar,
                    showBack = showBack,
                    onBack = onBack,
                    onSelectGroup = onSelectGroup,
                    contentPadding = contentPadding,
                    listState = listState,
                    account = account,
                    onAccountClick = onAccountClick,
                )

                @Composable
                override fun SettingsDetailContent(
                    group: SettingsGroup,
                    showBack: Boolean,
                    onBack: (() -> Unit)?,
                    onOpenThread: (ThreadNavArgs) -> Unit,
                    externalLinkOpener: ExternalLinkOpener,
                    onOpenLogin: () -> Unit,
                    contentPadding: PaddingValues,
                ) = Unit

                @Composable
                override fun UserProfileContent(
                    uid: String,
                    username: String,
                    openThreadsTab: Boolean,
                    navId: Long,
                    showBack: Boolean,
                    onBack: () -> Unit,
                    onOpenThread: (ThreadNavArgs) -> Unit,
                    onOpenSmsConversation: (SmsConversationArgs) -> Unit,
                    onOpenLogin: () -> Unit,
                    contentPadding: PaddingValues,
                ) = Unit
            }

            harness.hostViewModel.selectSidebarEntry(ShellSidebarEntry.Settings)

            setContent {
                ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                    CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                        NextAppRoot(
                            settingsFlow = harness.settingsRepo.settings,
                            currentAccountFlow = accountFlow.asStateFlow(),
                            smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                            notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                            loginOverlayRenderer = loginRenderer,
                            settingsProfilePaneRenderer = settingsRenderer,
                            hostViewModel = harness.hostViewModel,
                            forumViewModel = harness.forumViewModel,
                        )
                    }
                }
            }
            waitForIdle()

            // 1280dp 下展开侧栏顶部与设置首行均各自提供账号入口：先验证侧栏账号入口打开 AccountMenu
            onNode(hasTestTag(HiShellTestTags.SidebarAccountRow) and hasText("hipda_veteran")).assertIsDisplayed().performClick()
            waitForIdle()
            assertEquals(
                "已登录点击侧栏账号入口必须以 AccountMenu 模式打开账号浮层",
                LoginOverlayMode.AccountMenu,
                harness.hostViewModel.state.value.loginOverlayMode,
            )
            harness.hostViewModel.dismissLoginOverlay()
            openedModes.clear()
            waitForIdle()

            // 再验证设置首行账号入口打开 AccountMenu
            onNode(hasText("hipda_veteran") and hasAnyAncestor(hasTestTag(HiShellTestTags.ContentContainer)))
                .assertIsDisplayed()
                .performClick()
            waitForIdle()
            assertEquals(
                "已登录点击设置首行必须以 AccountMenu 模式打开账号浮层",
                LoginOverlayMode.AccountMenu,
                harness.hostViewModel.state.value.loginOverlayMode,
            )
            assertEquals(listOf(LoginOverlayMode.AccountMenu), openedModes)

            // 关闭浮层并切到未登录态：验证侧栏账号入口打开 Login
            harness.hostViewModel.dismissLoginOverlay()
            accountFlow.value = null
            waitForIdle()

            onNode(hasTestTag(HiShellTestTags.SidebarAccountRow) and hasText("登录")).assertIsDisplayed().performClick()
            waitForIdle()
            assertEquals(
                "未登录点击侧栏账号入口必须以 Login 模式打开登录浮层",
                LoginOverlayMode.Login,
                harness.hostViewModel.state.value.loginOverlayMode,
            )
            harness.hostViewModel.dismissLoginOverlay()
            openedModes.removeLast()
            waitForIdle()

            // 再验证设置首行「登录」打开 Login
            onNode(hasText("登录") and hasAnyAncestor(hasTestTag(HiShellTestTags.ContentContainer)))
                .assertIsDisplayed()
                .performClick()
            waitForIdle()
            assertEquals(
                "未登录点击设置首行必须以 Login 模式打开登录浮层",
                LoginOverlayMode.Login,
                harness.hostViewModel.state.value.loginOverlayMode,
            )
            assertEquals(listOf(LoginOverlayMode.AccountMenu, LoginOverlayMode.Login), openedModes)
        }

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.TABLET_1280_800)
    fun u16_realNextAppRoot_sidebarAvatarRequestsDerivedUrl_skipsWhenLoggedOut_andFallsBackToInitialOnError() =
        withAnimatorDurationScale(0f) {
            val testForumServer = "https://forum.example.invalid"
            val loggedInAccount = SavedAccount(
                uid = "12345",
                username = "hipda_veteran",
                passwordMd5 = "0123456789abcdef0123456789abcdef",
                lastLoginAt = 2_000L,
            )
            val expectedUrl = requireNotNull(
                DiscuzUrlHelper.avatarUrlForUid("12345", deriveAvatarBaseUrl(testForumServer)),
            )
            assertEquals(expectedUrl, resolveSidebarAccount(loggedInAccount, testForumServer).avatarUrl)
            assertEquals(null, resolveSidebarAccount(null, testForumServer).avatarUrl)
            listOf(
                "javascript:alert(1)",
                "JAVASCRIPT:alert(1)",
                "  javascript:alert(1)",
                "java\u0000script:alert(1)",
                "\u0000https://forum.example.invalid",
                "https://forum.example.invalid\n/evil",
                "file:///etc/passwd",
                "content://net.jejer.hipda/secret",
                "data:text/html,<script>alert(1)</script>",
                "intent://example.com/#Intent;end",
            ).forEach { badServer ->
                assertEquals(
                    "危险 forumServer ($badServer) 必须被过滤为 null",
                    null,
                    resolveSidebarAccount(loggedInAccount, badServer).avatarUrl,
                )
            }
            val requested = CopyOnWriteArrayList<ImageRequest>()
            val failingRecordingLoader = ImageLoader.Builder(ApplicationProvider.getApplicationContext())
                .components {
                    add(
                        Interceptor { chain ->
                            requested += chain.request
                            ErrorResult(null, chain.request, IOException("offline test error"))
                        },
                    )
                }
                .build()

            val harness = MultiPaneTestHarness(
                initialSettings = AppSettings(forumServer = testForumServer),
            )
            val accountFlow = MutableStateFlow<SavedAccount?>(loggedInAccount)

            try {
                setContent {
                    ProvideGlassEnvironment(state = GlassEnvironmentState.RefractionAndBlur) {
                        CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                            NextAppRoot(
                                settingsFlow = harness.settingsRepo.settings,
                                currentAccountFlow = accountFlow.asStateFlow(),
                                smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                                notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                                imageLoader = failingRecordingLoader,
                                hostViewModel = harness.hostViewModel,
                                forumViewModel = harness.forumViewModel,
                            )
                        }
                    }
                }
                waitUntil(timeoutMillis = 5_000L) { requested.any { it.data.toString() == expectedUrl } }
                waitForIdle()

                // 1. 已登录：NextAppRoot 传给侧栏的 avatarUrl 精确等于 DiscuzUrlHelper.avatarUrlForUid("12345", deriveAvatarBaseUrl(forumServer))
                assertEquals(
                    "已登录时 NextAppRoot 必须按公式向侧栏头像发出精确 URL 请求",
                    listOf(expectedUrl),
                    requested.map { it.data.toString() }.distinct(),
                )
                // 2. 加载失败时仍显示首字母占位
                onNode(
                    hasText("H") and hasAnyAncestor(hasTestTag(HiShellTestTags.SidebarAccountRow)),
                    useUnmergedTree = true,
                ).assertIsDisplayed()

                // 3. 切到未登录态：avatarUrl 为 null 且不发出新图片请求
                requested.clear()
                accountFlow.value = null
                waitForIdle()
                assertTrue("未登录态不得发出任何头像图片请求，实际=$requested", requested.isEmpty())
                onNode(hasTestTag(HiShellTestTags.SidebarAccountRow) and hasText("登录")).assertIsDisplayed()
            } finally {
                failingRecordingLoader.shutdown()
            }
        }
}
