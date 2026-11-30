package net.jejer.hipda.feature.login

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.U24LoopbackForum
import net.jejer.hipda.data.auth.U24_FORM
import net.jejer.hipda.data.auth.U24_SUCCESS_XML
import net.jejer.hipda.data.auth.u24Html
import net.jejer.hipda.data.network.access.ChallengeSolver
import net.jejer.hipda.data.network.access.SolveResult
import net.jejer.hipda.data.search.SearchError
import net.jejer.hipda.data.threaddetail.ThreadDetailError
import net.jejer.hipda.data.threadlist.ThreadListError
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.UiErrorAction
import net.jejer.hipda.feature.common.UiErrorMapper
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiColorPresets
import net.jejer.hipda.ui.designsystem.HiTheme
import net.jejer.hipda.ui.designsystem.HiThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class U24LoginCopyProbeTest {
    @Test
    fun loopbackFailuresRenderSpecificCopyInTheLoginScreen() = withAnimatorDurationScale(0f) {
        val solverOutcome = AtomicReference<SolveResult>(SolveResult.Cancelled)
        U24LoopbackForum(ChallengeSolver { solverOutcome.get() }).use { forum ->
            val repository = forum.repository()
            // Resolve loopback I/O before each Compose click so the test clock only drives UI work.
            lateinit var resolvedResult: LoginResult
            val screenRepository = object : AuthRepository by repository {
                override suspend fun login(
                    username: String,
                    passwordOrMd5: String,
                    securityQuestionId: Int,
                    securityAnswer: String,
                ): LoginResult = resolvedResult
            }
            val models = ViewModelStore()
            val vm = ViewModelProvider.create(
                store = models,
                factory = viewModelFactory { initializer { LoginViewModel(screenRepository, forum.gateway) } },
            )[LoginViewModel::class]
            try {
                setContent {
                    HiTheme(themeMode = HiThemeMode.LIGHT, seed = HiColorPresets.Brand.toSeed()) {
                        LoginScreen(onDismiss = {}, onLoginSuccess = {}, viewModel = vm)
                    }
                }
                runOnIdle {
                    vm.onUsernameChange("本地账号")
                    vm.onPasswordChange("LocalFixture")
                    vm.onSecurityQuestionSelected(2)
                    vm.onSecurityAnswerChange("本地答案")
                }

                val form = u24Html(U24_FORM)
                val longText = "甲".repeat(119)
                val challenge = u24Html("验证探针", 403, listOf("cf-mitigated" to "challenge"))
                val cases = listOf(
                    Case("论坛服务器地址无效，请在设置中检查", serverAddress = "malformed local address"),
                    Case("登录失败，请重试", u24Html("<div class=alert_error> <b></b> </div>")),
                    Case(
                        "登录失败：维护，稍后开放",
                        u24Html("<div class=alert_info>登录失败：<b>维护！</b>稍后开放。<a>返回</a><script>隐藏</script></div>"),
                    ),
                    Case("登录失败：$longText", u24Html("<div class=alert_error>$longText。后半段！</div>")),
                    Case(
                        "登录失败，站点返回了无法识别的结果：本地维护,请稍后",
                        form,
                        u24Html("<div class=alert_error><strong>本地维护!</strong>请稍后！</div>"),
                    ),
                    Case("登录失败，站点返回了无法识别的结果", form, u24Html("<script>hidden</script>")),
                    Case("登录未完成，请重试", form, u24Html(U24_SUCCESS_XML), u24Html("<p>访客</p>")),
                    Case("登录失败，站点返回错误 502", u24Html("上游错误", 502)),
                    Case(
                        "网络连接失败，请重试",
                        MockResponse.Builder().body("fixture".repeat(12_000))
                            .onResponseBody(SocketEffect.CloseSocket()).build(),
                    ),
                    Case(
                        "安全提问回答错误",
                        form,
                        u24Html("<root><![CDATA[<p>登录失败，安全提问回答错误</p>]]></root>"),
                    ),
                    Case("用户名或密码错误", form, u24Html("<p>登录失败，密码错误，余 3 次</p>")),
                    Case("安全验证未完成", challenge),
                    Case("验证未通过", challenge, challenge, solve = SolveResult.Cleared),
                )
                for (case in cases) {
                    resolvedResult = runBlocking {
                        forum.settings.setForumServer(case.serverAddress ?: forum.root.toString())
                        if (case.solve != null) solverOutcome.set(case.solve)
                        case.responses.forEach { forum.server.enqueue(it) }
                        repository.login("本地账号", "LocalFixture", 2, "本地答案")
                    }
                    onNodeWithText("登录").performClick()
                    waitForIdle()
                    onNodeWithText(case.copy).assertExists()
                    onNodeWithText("加载失败", substring = true).assertDoesNotExist()
                    if (case.copy == "登录失败，请重试") assertNull(vm.uiState.value.generalError?.action)
                    if (case.copy == "安全提问回答错误") {
                        assertEquals(LoginField.SecurityAnswer, vm.uiState.value.focusRequest?.field ?: vm.uiState.value.fieldError?.field)
                    }
                }
            } finally {
                models.clear()
            }
        }
    }

    @Test
    fun listDetailSearchAndUnexpectedErrorsStillRenderLoadFailedWithRetry() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val errors = listOf(
            UiErrorMapper.map(ThreadListError.SiteError("版块暂不可访问")),
            UiErrorMapper.map(ThreadDetailError.InvalidInput("无效帖子")),
            UiErrorMapper.map(SearchError.InvalidInput("无效搜索")),
            UiErrorMapper.map(IllegalStateException("本地测试异常")),
        )
        errors.forEach { error ->
            assertEquals("加载失败", context.getString(error.messageRes))
            assertEquals(UiErrorAction.Retry, error.action)
        }
    }

    private class Case(
        val copy: String,
        vararg val responses: MockResponse,
        val serverAddress: String? = null,
        val solve: SolveResult? = null,
    )
}
