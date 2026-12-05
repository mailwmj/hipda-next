package net.jejer.hipda.feature.app

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runEmptyComposeUiTest
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.settings.LightBackground
import net.jejer.hipda.data.settings.ThemeMode
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.SearchMinePaneRenderer
import net.jejer.hipda.feature.common.ThreadNavArgs
import net.jejer.hipda.ui.challenge.AndroidChallengeWebViewHost
import net.jejer.hipda.ui.challenge.ChallengeActivity
import net.jejer.hipda.ui.challenge.ChallengeInteractionReason
import net.jejer.hipda.ui.challenge.ChallengeInteractionSession
import net.jejer.hipda.ui.challenge.ComposeChallengeInteractionPresenter
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiLightBackground
import net.jejer.hipda.ui.designsystem.assertColorSchemeEquals
import net.jejer.hipda.ui.designsystem.hiColorSchemeFromSeed
import net.jejer.hipda.ui.shell.ShellDestination
import net.jejer.hipda.ui.shell.ShellSidebarEntry
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * U21 验收 2 真实宿主链路测试：
 * 1. 挂载真实 `NextAppRoot`，通过 `SettingsRepository` 切换 `lightBackground`，断言组合树内
 *    `MaterialTheme.colorScheme.background` 与 `surfaceContainerLowest` 实时生效，且深色/纯黑下隔离；
 * 2. 挂载真实 `ComposeChallengeInteractionPresenter`，通过 `SettingsRepository` 切换 `lightBackground`，
 *    断言安全验证面板实际渲染表面像素随 `WARM_PAPER` / `PALE_GREEN` / `PURE_WHITE` / `STANDARD` 实时更新。
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class LightBackgroundHostWiringTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun nextAppRoot_propagatesLightBackgroundFromSettingsRepositoryToMaterialTheme() {
        val harness = MultiPaneTestHarness(
            initialSettings = AppSettings(
                themeMode = ThemeMode.LIGHT,
                pureBlack = false,
                lightBackground = LightBackground.STANDARD,
                themeSeed = HiColorPresets.Brand.id,
            ),
        )
        harness.hostViewModel.selectDestination(ShellDestination.Mine)

        var observedScheme: ColorScheme? = null
        val observerRenderer = object : SearchMinePaneRenderer {
            @Composable
            override fun SearchContent(
                showBack: Boolean,
                onBack: (() -> Unit)?,
                onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenForum: (fid: Int) -> Unit,
                onOpenUserProfile: (uid: String, username: String) -> Unit,
                onOpenLogin: () -> Unit,
                contentPadding: PaddingValues,
                listState: LazyListState,
                searchFocusRequestToken: Long,
                onConsumeSearchFocusRequest: (Long) -> Boolean,
            ) = Unit

            @Composable
            override fun MineMenuContent(
                account: SavedAccount?,
                onAccountClick: () -> Unit,
                onSelectSubEntry: (ShellSidebarEntry) -> Unit,
                contentPadding: PaddingValues,
            ) {
                val cs = MaterialTheme.colorScheme
                SideEffect { observedScheme = cs }
                Box(Modifier.fillMaxSize())
            }

            @Composable
            override fun MineSubPageContent(
                entry: ShellSidebarEntry,
                isSidebar: Boolean,
                showBack: Boolean,
                onBack: (() -> Unit)?,
                onSelectMineEntry: (ShellSidebarEntry) -> Unit,
                onOpenThread: (ThreadNavArgs) -> Unit,
                onOpenLogin: () -> Unit,
                contentPadding: PaddingValues,
                listState: LazyListState,
            ) = Unit
        }

        composeRule.setContent {
            CompositionLocalProvider(LocalViewModelStoreOwner provides harness.parentOwner) {
                NextAppRoot(
                    settingsFlow = harness.settingsRepo.settings,
                    currentAccountFlow = harness.authRepo.currentAccount,
                    smsUnreadCountFlow = harness.smsUnread,
                    notifyUnreadCountFlow = harness.notifyUnread,
                    imageLoader = OfflineTestImageLoader,
                    searchMinePaneRenderer = observerRenderer,
                    hostViewModel = harness.hostViewModel,
                    forumViewModel = harness.forumViewModel,
                )
            }
        }
        composeRule.waitForIdle()

        val transitions = listOf(
            LightBackground.STANDARD to HiLightBackground.STANDARD,
            LightBackground.WARM_PAPER to HiLightBackground.WARM_PAPER,
            LightBackground.PALE_GREEN to HiLightBackground.PALE_GREEN,
            LightBackground.PURE_WHITE to HiLightBackground.PURE_WHITE,
            LightBackground.STANDARD to HiLightBackground.STANDARD,
        )
        transitions.forEach { (setting, hiBg) ->
            runBlocking { harness.settingsRepo.setLightBackground(setting) }
            composeRule.waitForIdle()
            val expected = hiColorSchemeFromSeed(
                seedColor = HiColorPresets.Brand.color,
                darkTheme = false,
                lightBackground = hiBg,
            )
            val actual = requireNotNull(observedScheme) { "NextAppRoot must compose Mine slot with MaterialTheme" }
            assertEquals("NextAppRoot $setting background", expected.background, actual.background)
            assertEquals("NextAppRoot $setting surfaceContainerLowest", expected.surfaceContainerLowest, actual.surfaceContainerLowest)
        }

        // 深色与纯黑模式下，即便 lightBackground 为 WARM_PAPER 也绝不生效
        runBlocking {
            harness.settingsRepo.setLightBackground(LightBackground.WARM_PAPER)
            harness.settingsRepo.setThemeMode(ThemeMode.DARK)
            harness.settingsRepo.setPureBlack(false)
        }
        composeRule.waitForIdle()
        val expectedDark = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = true, pureBlack = false)
        assertColorSchemeEquals("NextAppRoot dark must ignore WARM_PAPER", expectedDark, requireNotNull(observedScheme))

        runBlocking { harness.settingsRepo.setPureBlack(true) }
        composeRule.waitForIdle()
        val expectedPureBlack = hiColorSchemeFromSeed(HiColorPresets.Brand.color, darkTheme = true, pureBlack = true)
        assertColorSchemeEquals("NextAppRoot pureBlack must ignore WARM_PAPER", expectedPureBlack, requireNotNull(observedScheme))
    }

    @Test
    fun composeChallengeInteractionPresenter_propagatesLightBackgroundLiveFromSettingsRepository() = runEmptyComposeUiTest {
        val application = ApplicationProvider.getApplicationContext<Application>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val forumUrl = "https://www.4d4y.com/forum/index.php".toHttpUrl()
        val ua = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        try {
            val host = AndroidChallengeWebViewHost(application)
            val acquireDeferred = scope.async { host.acquire(forumUrl, ua) }

            val deadline = System.currentTimeMillis() + 5_000L
            var startedIntent = shadowOf(application).nextStartedActivity
            while (startedIntent == null && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(5)
                startedIntent = shadowOf(application).nextStartedActivity
            }
            assertNotNull("ChallengeActivity intent should be started", startedIntent)

            val controller = Robolectric.buildActivity(ChallengeActivity::class.java, startedIntent).setup()
            shadowOf(Looper.getMainLooper()).idle()

            val handle = runBlocking { acquireDeferred.await() }
            val binding = requireNotNull(handle.activityBinding)
            val session = ChallengeInteractionSession(
                triggerUrl = forumUrl,
                reason = ChallengeInteractionReason.InteractiveBegin,
                webViewHandle = handle,
                activityBinding = binding,
                clearanceChecker = { false },
            )
            val settingsRepo = FakeSettingsRepository(
                AppSettings(
                    themeMode = ThemeMode.LIGHT,
                    pureBlack = false,
                    lightBackground = LightBackground.STANDARD,
                    themeSeed = HiColorPresets.Brand.id,
                    fontStep = 2,
                ),
            )
            val presenter = ComposeChallengeInteractionPresenter(settingsRepository = settingsRepo)
            val presentDeferred = scope.async { presenter.present(session) }

            val panelMatcher = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "安全验证")
            val showDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < showDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                waitForIdle()
                if (onAllNodes(panelMatcher).fetchSemanticsNodes().isNotEmpty()) break
                Thread.sleep(5)
            }
            assertTrue("安全验证面板必须显示", onAllNodes(panelMatcher).fetchSemanticsNodes().isNotEmpty())

            listOf(
                LightBackground.STANDARD to HiLightBackground.STANDARD,
                LightBackground.WARM_PAPER to HiLightBackground.WARM_PAPER,
                LightBackground.PALE_GREEN to HiLightBackground.PALE_GREEN,
                LightBackground.PURE_WHITE to HiLightBackground.PURE_WHITE,
            ).forEach { (setting, hiBg) ->
                runBlocking { settingsRepo.setLightBackground(setting) }
                repeat(8) {
                    shadowOf(Looper.getMainLooper()).idle()
                    waitForIdle()
                }
                val bmp = onNode(panelMatcher).captureToImage().asAndroidBitmap()
                val actualArgb = bmp.getPixel(bmp.width / 2, 12)
                val expectedColor = hiColorSchemeFromSeed(
                    seedColor = HiColorPresets.Brand.color,
                    darkTheme = false,
                    lightBackground = hiBg,
                ).surfaceContainerHigh
                assertColorClose(
                    label = "ComposeChallengeInteractionPresenter $setting panel surfaceContainerHigh",
                    expected = expectedColor,
                    actualArgb = actualArgb,
                )
            }

            onNodeWithText("取消").performClick()
            val closeDeadline = System.currentTimeMillis() + 5_000L
            while (!presentDeferred.isCompleted && System.currentTimeMillis() < closeDeadline) {
                shadowOf(Looper.getMainLooper()).idle()
                waitForIdle()
                Thread.sleep(5)
            }
            assertEquals(SolveResult.Cancelled, runBlocking { presentDeferred.await() })
            handle.close()
            shadowOf(Looper.getMainLooper()).idle()
            controller.destroy()
        } finally {
            scope.cancel()
        }
    }

    private fun assertColorClose(label: String, expected: Color, actualArgb: Int) {
        val expArgb = expected.toArgb()
        val dr = abs(android.graphics.Color.red(actualArgb) - android.graphics.Color.red(expArgb))
        val dg = abs(android.graphics.Color.green(actualArgb) - android.graphics.Color.green(expArgb))
        val db = abs(android.graphics.Color.blue(actualArgb) - android.graphics.Color.blue(expArgb))
        assertTrue(
            "$label expected=#${Integer.toHexString(expArgb)} actual=#${Integer.toHexString(actualArgb)} (dr=$dr dg=$dg db=$db)",
            dr <= 3 && dg <= 3 && db <= 3,
        )
    }
}
