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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.LoginOverlayRenderer
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.common.SettingsProfilePaneRenderer
import net.jejer.hipda.feature.common.SmsConversationArgs
import net.jejer.hipda.feature.common.ThreadNavArgs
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
                    onOpenLogin: () -> Unit,
                    contentPadding: PaddingValues,
                ) = Unit

                @Composable
                override fun UserProfileContent(
                    uid: String,
                    username: String,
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

            // 展开侧栏顶部不再存在账号行，账号入口统一在设置首行
            onNodeWithTag(HiShellTestTags.SidebarAccountRow).assertDoesNotExist()
            onNodeWithText("hipda_veteran").assertIsDisplayed().performClick()
            waitForIdle()
            assertEquals(
                "已登录点击设置首行必须以 AccountMenu 模式打开账号浮层",
                LoginOverlayMode.AccountMenu,
                harness.hostViewModel.state.value.loginOverlayMode,
            )
            assertEquals(listOf(LoginOverlayMode.AccountMenu), openedModes)

            // 关闭浮层并切到未登录态，点击设置首行「登录」
            harness.hostViewModel.dismissLoginOverlay()
            accountFlow.value = null
            waitForIdle()

            onNodeWithText("登录").assertIsDisplayed().performClick()
            waitForIdle()
            assertEquals(
                "未登录点击设置首行必须以 Login 模式打开登录浮层",
                LoginOverlayMode.Login,
                harness.hostViewModel.state.value.loginOverlayMode,
            )
            assertEquals(listOf(LoginOverlayMode.AccountMenu, LoginOverlayMode.Login), openedModes)
        }
}
