package net.jejer.hipda.feature.login

import android.app.Application
import android.content.res.Configuration
import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import android.util.SparseArray
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import dagger.Binds
import dagger.Module
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginFailureReason
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.network.ChallengeDetector
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SiteAccessGateway
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.di.LoginUiModule
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.LocalPaneSnackbarController
import net.jejer.hipda.feature.common.LoginOverlayMode
import net.jejer.hipda.feature.common.LoginOverlayRenderer
import net.jejer.hipda.feature.common.SingleHostPaneSnackbarController
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import net.jejer.hipda.ui.designsystem.feedback.HiSnackbarHost
import net.jejer.hipda.ui.designsystem.glass.assertGlassSurfaceCountAtMost
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = FeatureScreenshotQualifiers.PHONE_411_891,
)
class LoginScreenTest {

    // region 验收 1：安全提问条件展开与切回“无安全提问”载荷净化（B4-E15 ①）

    @Test
    fun securityQuestion_expandInputThenRevertToNone_hidesFieldAndSubmitsZeroAndEmptyAnswer() =
        withAnimatorDurationScale(0f) {
            val repo = RecordingAuthRepository()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            var successCount = 0
            try {
                val vm = LoginViewModel(repo, createIdleGateway(scope))
                setContent {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        LoginScreen(
                            onDismiss = {},
                            onLoginSuccess = { successCount++ },
                            viewModel = vm,
                        )
                    }
                }
                waitForIdle()

                // 默认不展示“提问回答”
                onNodeWithText("登录 HiPDA").assertIsDisplayed()
                onNodeWithText("提问回答").assertDoesNotExist()
                assertGlassSurfaceCountAtMost(0)

                onNode(hasSetTextAction() and hasText("用户名")).performTextInput("alice")
                onNode(hasSetTextAction() and hasText("密码")).performTextInput("pass1234")

                // 选安全提问 -> 展开“提问回答”并输入“王芳”
                onNodeWithText("安全提问").performClick()
                waitForIdle()
                onNodeWithText("母亲的名字").assertIsDisplayed().performClick()
                waitForIdle()

                onNode(hasSetTextAction() and hasText("提问回答")).assertIsDisplayed().performTextInput("王芳")
                waitForIdle()
                // 跨过双击超时阈值，避免测试虚拟时钟把两次点击下拉框合成双击选词触发 Robolectric Magnifier
                mainClock.advanceTimeBy(500L)

                // 再切回“无安全提问” -> “提问回答”收起
                onNodeWithText("安全提问").performClick()
                waitForIdle()
                onNodeWithText("无安全提问").assertIsDisplayed().performClick()
                waitForIdle()
                onNodeWithText("提问回答").assertDoesNotExist()

                // 点击登录 -> 硬断言传给 AuthRepository.login 的参数满足 securityQuestionId == 0 && securityAnswer == ""
                onNodeWithText("登录").performClick()
                waitForIdle()

                assertEquals(1, repo.loginCalls.size)
                val call = repo.loginCalls.single()
                assertEquals("alice", call.username)
                assertEquals("pass1234", call.password)
                assertEquals(0, call.securityQuestionId)
                assertEquals("", call.securityAnswer)
                assertEquals(1, successCount)
            } finally {
                scope.cancel()
            }
        }

    // endregion

    // region 验收 2：0ms 进度圈防连点、失败保留输入、原地字段报错与精确焦点路由（B4-E15 ②）

    @Test
    fun submit_0msSpinnerAntiDoubleSubmit_preservesInputsRoutesFocusAndShowsCloudflareStatus() =
        withAnimatorDurationScale(0f) {
            val repo = RecordingAuthRepository()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = LoginViewModel(repo, createIdleGateway(scope))
                setContent {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        LoginScreen(
                            onDismiss = {},
                            onLoginSuccess = {},
                            viewModel = vm,
                        )
                    }
                }
                waitForIdle()

                // 密码显隐按钮触控区 >= 48dp 且可切换明/密文
                val minTouchPx = with(density) { 48.dp.toPx() } - 0.5f
                val toggleNode = onNodeWithContentDescription("显示密码").fetchSemanticsNode()
                assertTrue("密码显隐按钮宽 >= 48dp", toggleNode.touchBoundsInRoot.width >= minTouchPx)
                assertTrue("密码显隐按钮高 >= 48dp", toggleNode.touchBoundsInRoot.height >= minTouchPx)

                onNode(hasSetTextAction() and hasText("用户名")).performTextInput("alice")
                onNode(hasSetTextAction() and hasText("密码")).performTextInput("mySecret9")
                onNodeWithText("安全提问").performClick()
                waitForIdle()
                onNodeWithText("母亲的名字").performClick()
                waitForIdle()
                onNode(hasSetTextAction() and hasText("提问回答")).performTextInput("王芳")
                waitForIdle()

                // 1) 点击登录 -> 0ms 切换 HiLoadingSpinner（内容描述“正在登录…”）且禁用防连点
                val gate = CompletableDeferred<LoginResult>()
                repo.nextLoginDeferred = gate

                mainClock.autoAdvance = false
                onNodeWithText("登录").performClick()
                mainClock.advanceTimeByFrame()
                waitForIdle()

                onNodeWithContentDescription("正在登录…").assertIsDisplayed().assertIsNotEnabled()
                onNodeWithText("登录").assertDoesNotExist()
                assertEquals("挂起提交期间仅发起 1 次登录请求", 1, repo.loginCalls.size)

                // 2) 返回 InvalidCredentials（密码错）：保留全部输入、下方原地报错、焦点移至密码框
                mainClock.autoAdvance = true
                gate.complete(LoginResult.InvalidCredentials("登录失败，您还可以尝试 4 次", remainingAttempts = 4))
                waitForIdle()

                onNodeWithText("用户名或密码错误").assertIsDisplayed()
                onNodeWithText("登录失败", substring = true).assertDoesNotExist()
                onNode(hasSetTextAction() and hasText("密码")).assertIsFocused()

                val passwordBounds = onNode(hasSetTextAction() and hasText("密码")).fetchSemanticsNode().boundsInRoot
                val credErrBounds = onNodeWithText("用户名或密码错误").fetchSemanticsNode().boundsInRoot
                assertTrue(
                    "用户名或密码错误应位于密码输入框区域内/下方",
                    credErrBounds.top >= passwordBounds.top && credErrBounds.bottom <= passwordBounds.bottom + with(density) { 8.dp.toPx() },
                )

                // 所有输入原样保留
                assertEquals("alice", vm.uiState.value.username)
                assertEquals("mySecret9", vm.uiState.value.password)
                assertEquals("王芳", vm.uiState.value.securityAnswer)
                // 切显密码验证密码仍在界面
                onNodeWithContentDescription("显示密码").performClick()
                waitForIdle()
                onNodeWithContentDescription("隐藏密码").assertIsDisplayed()
                onNodeWithText("mySecret9").assertIsDisplayed()

                // 3) 返回安全提问回答错误：保留输入、挂在“提问回答”下方且精确聚焦“提问回答”框
                repo.nextLoginDeferred = null
                repo.nextLoginResult = LoginResult.InvalidCredentials("安全提问回答错误")
                onNodeWithText("登录").performClick()
                waitForIdle()

                onNodeWithText("安全提问回答错误").assertIsDisplayed()
                onNode(hasSetTextAction() and hasText("提问回答")).assertIsFocused()
                val answerBounds = onNode(hasSetTextAction() and hasText("提问回答")).fetchSemanticsNode().boundsInRoot
                val answerErrBounds = onNodeWithText("安全提问回答错误").fetchSemanticsNode().boundsInRoot
                assertTrue(
                    "安全提问回答错误应挂在提问回答输入框下方",
                    answerErrBounds.top >= answerBounds.top && answerErrBounds.bottom <= answerBounds.bottom + with(density) { 8.dp.toPx() },
                )
                assertEquals("alice", vm.uiState.value.username)
                assertEquals("mySecret9", vm.uiState.value.password)
                assertEquals("王芳", vm.uiState.value.securityAnswer)

                // 4) 网络错误：原地显示“网络连接失败，请重试”，不泄露异常名与状态码
                repo.nextLoginResult = LoginResult.NetworkError("SocketTimeoutException HTTP 503", IOException("boom"))
                onNodeWithText("登录").performClick()
                waitForIdle()

                onNodeWithText("网络连接失败，请重试").assertIsDisplayed()
                onNodeWithText("SocketTimeoutException", substring = true).assertDoesNotExist()
                onNodeWithText("503", substring = true).assertDoesNotExist()
                assertEquals("alice", vm.uiState.value.username)

                // 5) Cloudflare 验证：复用 ChallengeStatusView 并可点击“重新验证”重触发
                repo.nextLoginResult = LoginResult.ChallengeRequired(cooldownUntilMs = null, rejected = false)
                onNodeWithText("登录").performClick()
                waitForIdle()

                onNodeWithText("安全验证未完成").assertIsDisplayed()
                onNodeWithText("重新验证").assertIsDisplayed()

                val callsBeforeRetry = repo.loginCalls.size
                repo.nextLoginResult = LoginResult.ChallengeRequired(cooldownUntilMs = null, rejected = true)
                onNodeWithText("重新验证").performClick()
                waitForIdle()

                assertEquals(callsBeforeRetry + 1, repo.loginCalls.size)
                onNodeWithText("验证未通过").assertIsDisplayed()
            } finally {
                scope.cancel()
            }
        }

    // endregion

    // region 验收 3：宽屏居中模态（<= 480dp）、临时退出登录出口与 LoginUiModule 绑定

    @Test
    @Config(qualifiers = FeatureScreenshotQualifiers.TABLET_1280_800)
    fun wideScreen_rendersCenteredModalCardMax480dpAndCloseDismisses() = withAnimatorDurationScale(0f) {
        val repo = RecordingAuthRepository()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        var dismissCount = 0
        try {
            val vm = LoginViewModel(repo, createIdleGateway(scope))
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    LoginScreen(
                        onDismiss = { dismissCount++ },
                        onLoginSuccess = {},
                        viewModel = vm,
                    )
                }
            }
            waitForIdle()

            assertGlassSurfaceCountAtMost(0)
            val cardNode = onNode(
                androidx.compose.ui.test.SemanticsMatcher.expectValue(
                    androidx.compose.ui.semantics.SemanticsProperties.PaneTitle,
                    "登录 HiPDA",
                ),
            ).fetchSemanticsNode()
            val cardBounds = cardNode.boundsInRoot
            val maxCardWidthPx = with(density) { 480.dp.toPx() }
            assertTrue(
                "宽屏登录卡片宽应 <= 480dp，实际 ${with(density) { cardBounds.width.toDp() }}",
                cardBounds.width <= maxCardWidthPx + 1f,
            )
            val windowWidthPx = with(density) { 1280.dp.toPx() }
            assertTrue(
                "宽屏登录卡片应水平居中",
                abs((cardBounds.left) - (windowWidthPx - cardBounds.right)) <= with(density) { 2.dp.toPx() },
            )

            onNodeWithContentDescription("关闭").assertIsDisplayed().performClick()
            waitForIdle()
            assertEquals(1, dismissCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun accountMenu_temporaryLogoutCallsRepositoryDirectlyDismissesAndShowsSnackbar() = withAnimatorDurationScale(0f) {
        val signedInAccount = SavedAccount(
            uid = "2026",
            username = "hipda_veteran",
            passwordMd5 = "0123456789abcdef0123456789abcdef",
            lastLoginAt = 10_000L,
        )
        val repo = RecordingAuthRepository(initialAccount = signedInAccount)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val renderer = LoginOverlayRendererImpl(repo, createIdleGateway(scope))
        var overlayMode by mutableStateOf<LoginOverlayMode?>(LoginOverlayMode.AccountMenu)
        var dismissCount = 0

        try {
            setContent {
                val snackbarHostState = remember { SnackbarHostState() }
                val controller = remember(snackbarHostState) { SingleHostPaneSnackbarController(snackbarHostState) }
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    CompositionLocalProvider(LocalPaneSnackbarController provides controller) {
                        Box(Modifier.fillMaxSize()) {
                            overlayMode?.let { mode ->
                                renderer.Content(
                                    mode = mode,
                                    onDismiss = {
                                        dismissCount++
                                        overlayMode = null
                                    },
                                    onLoginSuccess = { overlayMode = null },
                                )
                            }
                            HiSnackbarHost(hostState = snackbarHostState, bottomClearance = 24.dp)
                        }
                    }
                }
            }
            waitForIdle()

            onNodeWithText("账号").assertIsDisplayed()
            onNodeWithText("hipda_veteran").assertIsDisplayed()
            onNodeWithText("当前账号").assertIsDisplayed()
            onNodeWithText("添加账号").assertIsDisplayed()
            onNodeWithText("退出登录").assertIsDisplayed()
            onNodeWithText("清除登录信息").assertIsDisplayed()

            // 直接点击退出登录：无二次确认框，立即调 AuthRepository.logout()、关闭浮层并在宿主中展示“已退出登录”
            onNodeWithText("退出登录").performClick()
            waitForIdle()

            assertEquals(1, repo.logoutCalls)
            assertNull(repo.currentAccount.value)
            assertEquals(1, dismissCount)
            onNodeWithText("当前账号").assertDoesNotExist()
            onNodeWithText("确定").assertDoesNotExist()
            onNodeWithText("已退出登录").assertIsDisplayed()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun focusRouting_usernameErrorAndCollapsedSecurityQuestionErrorFocusTargetFields() =
        withAnimatorDurationScale(0f) {
            val repo = RecordingAuthRepository()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = LoginViewModel(repo, createIdleGateway(scope))
                setContent {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        LoginScreen(onDismiss = {}, onLoginSuccess = {}, viewModel = vm)
                    }
                }
                waitForIdle()

                // 1) 空用户名直接提交 -> 错误挂在用户名下方，焦点精确落到用户名框
                onNodeWithText("登录").performClick()
                waitForIdle()
                onNodeWithText("用户名或密码错误").assertIsDisplayed()
                onNode(hasSetTextAction() and hasText("用户名")).assertIsFocused()

                // 2) 填入用户名和密码后服务端返回用户名不存在 -> 焦点仍精确落回用户名框
                onNode(hasSetTextAction() and hasText("用户名")).performTextInput("ghost_user")
                onNode(hasSetTextAction() and hasText("密码")).performTextInput("pass1234")
                waitForIdle()
                repo.nextLoginResult = LoginResult.InvalidCredentials("用户名不存在")
                onNodeWithText("登录").performClick()
                waitForIdle()
                onNodeWithText("用户名或密码错误").assertIsDisplayed()
                onNode(hasSetTextAction() and hasText("用户名")).assertIsFocused()

                // 3) 安全提问未展开（无安全提问）时返回安全提问回答错误 -> 焦点落到安全提问下拉框
                onNodeWithText("提问回答").assertDoesNotExist()
                repo.nextLoginResult = LoginResult.InvalidCredentials("安全提问回答错误")
                onNodeWithText("登录").performClick()
                waitForIdle()
                onNodeWithText("安全提问回答错误").assertIsDisplayed()
                onNodeWithText("安全提问").assertIsFocused()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun rotationAndSaveableStateRegistry_neverSerializesPasswordOrSecurityAnswerIntoBundle() {
        val passwordSentinel = "SENTINEL_PWD_9xK7q2M4"
        val answerSentinel = "SENTINEL_ANS_8zR3v5P1"

        // Part A: SaveableStateRegistry 直接保存/恢复，断言全文搜索不含密码或答案哨兵
        withAnimatorDurationScale(0f) {
            val repo = RecordingAuthRepository()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            try {
                val vm = LoginViewModel(repo, createIdleGateway(scope))
                val initialRegistry = SaveableStateRegistry(restoredValues = null, canBeSaved = { true })
                var currentRegistry by mutableStateOf(initialRegistry)
                setContent {
                    CompositionLocalProvider(LocalSaveableStateRegistry provides currentRegistry) {
                        HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                            LoginScreen(onDismiss = {}, onLoginSuccess = {}, viewModel = vm)
                        }
                    }
                }
                waitForIdle()

                onNode(hasSetTextAction() and hasText("用户名")).performTextInput("alice")
                onNode(hasSetTextAction() and hasText("密码")).performTextInput(passwordSentinel)
                onNodeWithContentDescription("显示密码").performClick()
                onNodeWithText("安全提问").performClick()
                waitForIdle()
                onNodeWithText("母亲的名字").performClick()
                waitForIdle()
                onNode(hasSetTextAction() and hasText("提问回答")).performTextInput(answerSentinel)
                waitForIdle()

                val savedMap = initialRegistry.performSave()
                val dumpedRegistry = dumpArbitraryValue(savedMap)
                assertTrue("正例校验：rememberSaveable(passwordVisible=true) 应被保存到 Registry", dumpedRegistry.contains("true"))
                assertFalse("SaveableStateRegistry 不得保存密码哨兵：$dumpedRegistry", dumpedRegistry.contains(passwordSentinel))
                assertFalse("SaveableStateRegistry 不得保存安全提问答案哨兵：$dumpedRegistry", dumpedRegistry.contains(answerSentinel))

                // 恢复到新 SaveableStateRegistry 后再次保存，依旧零泄露
                val restoredRegistry = SaveableStateRegistry(restoredValues = savedMap, canBeSaved = { true })
                currentRegistry = restoredRegistry
                waitForIdle()
                val dumpedRestored = dumpArbitraryValue(restoredRegistry.performSave())
                assertFalse("恢复后的 SaveableStateRegistry 不得包含密码哨兵", dumpedRestored.contains(passwordSentinel))
                assertFalse("恢复后的 SaveableStateRegistry 不得包含答案哨兵", dumpedRestored.contains(answerSentinel))
            } finally {
                scope.cancel()
            }
        }

        // Part B: 真实 Activity 旋转保存 onSaveInstanceState(Bundle) + Parcel 二进制全文扫描
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val repo = RecordingAuthRepository()
        val gateway = createIdleGateway(scope)
        LoginRotationHarnessActivity.vmFactory = viewModelFactory { initializer { LoginViewModel(repo, gateway) } }
        LoginRotationHarnessActivity.composedActivities.clear()
        val controller = Robolectric.buildActivity(LoginRotationHarnessActivity::class.java).setup()
        try {
            val activityBefore = controller.get()
            repeat(4) { shadowOf(Looper.getMainLooper()).idle() }
            assertTrue(activityBefore in LoginRotationHarnessActivity.composedActivities)

            val vmBefore = ViewModelProvider(activityBefore)[LoginViewModel::class.java]
            vmBefore.onUsernameChange("alice")
            vmBefore.onPasswordChange(passwordSentinel)
            vmBefore.onSecurityQuestionSelected(1)
            vmBefore.onSecurityAnswerChange(answerSentinel)
            repeat(4) { shadowOf(Looper.getMainLooper()).idle() }

            val outState = Bundle()
            controller.saveInstanceState(outState)

            // 1) 递归展开 Bundle 全文搜索
            val bundleDump = dumpBundle(outState)
            assertFalse("onSaveInstanceState Bundle 不得包含密码哨兵：$bundleDump", bundleDump.contains(passwordSentinel))
            assertFalse("onSaveInstanceState Bundle 不得包含答案哨兵：$bundleDump", bundleDump.contains(answerSentinel))

            // 2) Parcel 原始二进制 UTF-8 与 UTF-16LE 全文扫描（覆盖所有 Parcelable 内部字节）
            val parcel = Parcel.obtain()
            val marshalled = try {
                outState.writeToParcel(parcel, 0)
                parcel.marshall()
            } finally {
                parcel.recycle()
            }
            val utf8Text = String(marshalled, StandardCharsets.UTF_8)
            val utf16Text = String(marshalled, StandardCharsets.UTF_16LE)
            assertFalse("Parcel UTF-8 字节流不得包含密码哨兵", utf8Text.contains(passwordSentinel))
            assertFalse("Parcel UTF-16LE 字节流不得包含密码哨兵", utf16Text.contains(passwordSentinel))
            assertFalse("Parcel UTF-8 字节流不得包含答案哨兵", utf8Text.contains(answerSentinel))
            assertFalse("Parcel UTF-16LE 字节流不得包含答案哨兵", utf16Text.contains(answerSentinel))

            // 3) 真实旋转后新 Activity 复用内存中的 LoginViewModel，用户输入不丢失
            val rotatedConfig = Configuration(activityBefore.resources.configuration).apply {
                orientation = Configuration.ORIENTATION_LANDSCAPE
                screenWidthDp = 749
                screenHeightDp = 559
            }
            controller.configurationChange(rotatedConfig)
            val activityAfter = controller.get()
            if (!activityAfter.window.decorView.isAttachedToWindow) {
                controller.visible()
            }
            repeat(4) { shadowOf(Looper.getMainLooper()).idle() }

            assertNotSame(activityBefore, activityAfter)
            assertTrue("旋转后新 Activity 应完成首次 Compose", activityAfter in LoginRotationHarnessActivity.composedActivities)
            val vmAfter = ViewModelProvider(activityAfter)[LoginViewModel::class.java]
            assertSame("旋转后应复用内存 LoginViewModel", vmBefore, vmAfter)
            assertEquals(passwordSentinel, vmAfter.uiState.value.password)
            assertEquals(answerSentinel, vmAfter.uiState.value.securityAnswer)

            // 旋转恢复后再次保存 Bundle，同样零凭据泄露
            val outStateAfter = Bundle()
            controller.saveInstanceState(outStateAfter)
            val afterDump = dumpBundle(outStateAfter)
            assertFalse("旋转后再次保存的 Bundle 不得包含密码哨兵", afterDump.contains(passwordSentinel))
            assertFalse("旋转后再次保存的 Bundle 不得包含答案哨兵", afterDump.contains(answerSentinel))
        } finally {
            controller.destroy()
            LoginRotationHarnessActivity.vmFactory = null
            LoginRotationHarnessActivity.composedActivities.clear()
            scope.cancel()
        }
    }

    @Test
    fun loginUiModule_bindsLoginOverlayRendererImplAsSingleton() {
        assertNotNull(LoginUiModule::class.java.getAnnotation(Module::class.java))
        assertTrue(LoginOverlayRendererImpl::class.java.isAnnotationPresent(Singleton::class.java))
        val ctor = LoginOverlayRendererImpl::class.java.getDeclaredConstructor(
            AuthRepository::class.java,
            SiteAccessGateway::class.java,
        )
        assertTrue(ctor.isAnnotationPresent(Inject::class.java))

        val bindMethod = LoginUiModule::class.java.getDeclaredMethod(
            "bindLoginOverlayRenderer",
            LoginOverlayRendererImpl::class.java,
        )
        assertTrue(bindMethod.isAnnotationPresent(Binds::class.java))
        assertTrue(bindMethod.isAnnotationPresent(Singleton::class.java))
        assertEquals(LoginOverlayRenderer::class.java, bindMethod.returnType)
    }

    @Test
    fun loginScreen_rendersDistinctCategorizedLoginFailuresIncludingFormattedHttpStatus() = withAnimatorDurationScale(0f) {
        val repo = RecordingAuthRepository()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vm = LoginViewModel(repo, createIdleGateway(scope))
            setContent {
                HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                    LoginScreen(onDismiss = {}, onLoginSuccess = {}, viewModel = vm)
                }
            }
            waitForIdle()
            onNode(hasSetTextAction() and hasText("用户名")).performTextInput("alice")
            onNode(hasSetTextAction() and hasText("密码")).performTextInput("pass1234")

            repo.nextLoginResult = LoginResult.Failure("", LoginFailureReason.UnrecognizedSubmitResponse)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("登录失败，站点返回了无法识别的结果").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            repo.nextLoginResult = LoginResult.Failure("安全提问选择错误，请重新填写。", LoginFailureReason.UnrecognizedSubmitResponse)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("登录失败，站点返回了无法识别的结果：安全提问选择错误，请重新填写").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            repo.nextLoginResult = LoginResult.Failure("登录失败：密码错误次数过多，请 15 分钟后再试！", LoginFailureReason.SiteMessage)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("登录失败：密码错误次数过多，请 15 分钟后再试").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            repo.nextLoginResult = LoginResult.Failure("论坛服务器地址无效", LoginFailureReason.InvalidServerAddress)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("论坛服务器地址无效，请在设置中检查").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            repo.nextLoginResult = LoginResult.Failure("raw", LoginFailureReason.SessionNotConfirmed)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("登录未完成，请重试").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            repo.nextLoginResult = LoginResult.Failure("raw", LoginFailureReason.HttpStatus(503))
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("登录失败，站点返回错误 503").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            repo.nextLoginResult = LoginResult.Failure("无法获取登录凭据", LoginFailureReason.Other)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("登录失败，请重试").assertIsDisplayed()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()

            // 缺「次」安全提问回答错误精确聚焦安全提问下拉框（展开时聚焦提问回答）
            repo.nextLoginResult = LoginResult.InvalidCredentials("登录失败，安全提问回答错误", remainingAttempts = null)
            onNodeWithText("登录").performClick()
            waitForIdle()
            onNodeWithText("安全提问回答错误").assertIsDisplayed()
            onNodeWithText("安全提问").assertIsFocused()
            onNodeWithText("加载失败", substring = true).assertDoesNotExist()
        } finally {
            scope.cancel()
        }
    }

    // endregion

    private fun createIdleGateway(scope: CoroutineScope): SiteAccessGateway = SiteAccessGateway(
        client = OkHttpClient(),
        detector = ChallengeDetector(),
        solver = ChallengeSolver { SolveResult.Cleared },
        clock = { 10_000L },
        gatewayScope = scope,
    )

    private data class RecordedLoginCall(
        val username: String,
        val password: String,
        val securityQuestionId: Int,
        val securityAnswer: String,
    )

    private class RecordingAuthRepository(
        initialAccount: SavedAccount? = null,
    ) : AuthRepository {
        private val _currentAccount = MutableStateFlow(initialAccount)
        override val currentAccount: StateFlow<SavedAccount?> = _currentAccount.asStateFlow()
        override val savedAccounts: StateFlow<List<SavedAccount>> =
            MutableStateFlow(listOfNotNull(initialAccount)).asStateFlow()
        override val authState: StateFlow<AuthState> = MutableStateFlow(
            if (initialAccount != null) AuthState.SignedIn(initialAccount) else AuthState.SignedOut,
        ).asStateFlow()
        override var sessionEpoch: Long = 1L

        val loginCalls = mutableListOf<RecordedLoginCall>()
        var logoutCalls = 0
        var nextLoginDeferred: CompletableDeferred<LoginResult>? = null
        var nextLoginResult: LoginResult = LoginResult.Success(
            SavedAccount("1001", "alice", "0123456789abcdef0123456789abcdef", lastLoginAt = 1_000L),
        )

        override suspend fun login(
            username: String,
            passwordOrMd5: String,
            securityQuestionId: Int,
            securityAnswer: String,
        ): LoginResult {
            loginCalls += RecordedLoginCall(username, passwordOrMd5, securityQuestionId, securityAnswer)
            val result = nextLoginDeferred?.await() ?: nextLoginResult
            if (result is LoginResult.Success) {
                _currentAccount.value = result.account
                sessionEpoch++
            }
            return result
        }

        override suspend fun switchAccount(uid: String): LoginResult = error("unused")
        override suspend fun logout() {
            logoutCalls++
            _currentAccount.value = null
        }

        override suspend fun removeAccount(uid: String) = Unit
        override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority): SilentReloginResult =
            SilentReloginResult.Suppressed
    }

    private fun dumpBundle(bundle: Bundle): String = buildString {
        for (key in bundle.keySet()) {
            append(key).append('=')
            @Suppress("DEPRECATION")
            append(dumpArbitraryValue(bundle.get(key)))
            append('\n')
        }
    }

    private fun dumpArbitraryValue(value: Any?): String = when (value) {
        null -> "null"
        is Bundle -> "{${dumpBundle(value)}}"
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (k, v) -> "$k=${dumpArbitraryValue(v)}" }
        is Iterable<*> -> value.joinToString(",", "[", "]") { dumpArbitraryValue(it) }
        is Array<*> -> value.joinToString(",", "[", "]") { dumpArbitraryValue(it) }
        is SparseArray<*> -> buildString {
            append('[')
            for (i in 0 until value.size()) {
                if (i > 0) append(',')
                append(value.keyAt(i)).append(':').append(dumpArbitraryValue(value.valueAt(i)))
            }
            append(']')
        }
        else -> value.toString()
    }
}

class LoginRotationHarnessActivity : ComponentActivity() {
    override val defaultViewModelProviderFactory: ViewModelProvider.Factory
        get() = requireNotNull(vmFactory)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val viewModel = ViewModelProvider(this)[LoginViewModel::class.java]
        setContent {
            composedActivities.add(this)
            HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                LoginScreen(onDismiss = {}, onLoginSuccess = {}, viewModel = viewModel)
            }
        }
    }

    companion object {
        var vmFactory: ViewModelProvider.Factory? = null
        val composedActivities = mutableSetOf<LoginRotationHarnessActivity>()
    }
}
