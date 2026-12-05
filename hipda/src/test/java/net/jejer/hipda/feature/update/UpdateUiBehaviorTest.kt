package net.jejer.hipda.feature.update

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.MotionEvent
import androidx.activity.ComponentDialog
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.jejer.hipda.data.account.SavedAccount
import net.jejer.hipda.data.auth.AuthRepository
import net.jejer.hipda.data.auth.AuthState
import net.jejer.hipda.data.auth.LoginResult
import net.jejer.hipda.data.auth.SilentReloginResult
import net.jejer.hipda.data.network.access.AccessPriority
import net.jejer.hipda.data.settings.AppSettings
import net.jejer.hipda.data.settings.FakeSettingsRepository
import net.jejer.hipda.data.update.UpdateController
import net.jejer.hipda.data.update.UpdateFailure
import net.jejer.hipda.data.update.UpdateManifest
import net.jejer.hipda.data.update.UpdateState
import net.jejer.hipda.data.user.BlacklistMutationResult
import net.jejer.hipda.data.user.BlacklistRepository
import net.jejer.hipda.data.user.UserProfileResult
import net.jejer.hipda.data.user.UserRepository
import net.jejer.hipda.data.user.UserThreadsResult
import net.jejer.hipda.feature.app.MultiPaneTestHarness
import net.jejer.hipda.feature.app.NextAppHostViewModel
import net.jejer.hipda.feature.app.NextAppRoot
import net.jejer.hipda.feature.app.OfflineTestImageLoader
import net.jejer.hipda.feature.app.ReleaseNotesPromptStore
import net.jejer.hipda.feature.common.FeatureScreenshotQualifiers
import net.jejer.hipda.feature.common.SettingsGroup
import net.jejer.hipda.feature.forum.ForumViewModel
import net.jejer.hipda.feature.routing.AndroidExternalLinkOpener
import net.jejer.hipda.feature.routing.ExternalLinkOpener
import net.jejer.hipda.feature.settings.SettingsCacheManager
import net.jejer.hipda.feature.settings.SettingsDetailPane
import net.jejer.hipda.feature.settings.SettingsErrorLogStore
import net.jejer.hipda.feature.settings.SettingsProfilePaneRendererImpl
import net.jejer.hipda.feature.settings.SettingsViewModel
import net.jejer.hipda.feature.threaddetail.ThreadDetailViewModel
import net.jejer.hipda.service.NotificationScheduler
import net.jejer.hipda.testing.withAnimatorDurationScale
import net.jejer.hipda.ui.designsystem.HiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = FeatureScreenshotQualifiers.PHONE_411_891)
class UpdateUiBehaviorTest {

    private val sampleManifest = UpdateManifest(
        versionCode = 600,
        versionName = "0.6.0",
        apkUrl = "https://github.com/mailwmj/hipda-next/releases/download/v0.6.0/hipda-next-v0.6.0.apk",
        sha256 = "a".repeat(64),
        size = 4_642_697L,
        notes = "1. 新增应用内检查更新与安装包校验\n2. 支持设置页手动检查更新\n3. 优化大屏分隔线连续拖动体验",
    )

    // -------------------------------------------------------------------------
    // 验收 1：各 UpdateState 弹窗、按钮、返回键、点外部、无弹窗态
    // -------------------------------------------------------------------------

    @Test
    fun availableState_rendersTitleScrollableNotesButtonsAndHandlesBackAndOutsideDismiss() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.Available(sampleManifest))
        val openedUrls = mutableListOf<String>()

        setContent {
            HiTheme {
                UpdateDialogHost(
                    controller = controller,
                    externalLinkOpener = ExternalLinkOpener { url -> openedUrls += url; true },
                )
            }
        }
        waitForIdle()

        onNodeWithText("发现新版本 0.6.0").assertIsDisplayed()
        onNode(hasText("新增应用内检查更新", substring = true) and hasScrollAction()).assertIsDisplayed()

        onNodeWithText("更新").assertIsDisplayed().performClick()
        assertEquals(1, controller.startUpdateCalls)

        onNodeWithText("稍后").assertIsDisplayed().performClick()
        assertEquals(1, controller.dismissCalls)

        onNodeWithText("忽略此版本").assertIsDisplayed().performClick()
        assertEquals(1, controller.ignoreCurrentCalls)

        // 返回键 = 稍后（dismiss）
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        dialog.onBackPressedDispatcher.onBackPressed()
        waitForIdle()
        assertEquals(2, controller.dismissCalls)

        // 点外部 = 稍后（dismiss）
        dispatchOutsideTouch(dialog)
        waitForIdle()
        assertEquals(3, controller.dismissCalls)
        assertTrue(openedUrls.isEmpty())
    }

    @Test
    fun downloadingState_rendersProgressCancelBackCallsCancelOnlyAndOutsideClickDoesNotDismiss() = withAnimatorDurationScale(0f) {
        val total = 10L * 1024L * 1024L
        val downloaded = 4L * 1024L * 1024L
        val controller = FakeUpdateController(
            UpdateState.Downloading(
                manifest = sampleManifest,
                downloadedBytes = downloaded,
                totalBytes = total,
            ),
        )

        setContent {
            HiTheme {
                UpdateDialogHost(
                    controller = controller,
                    externalLinkOpener = ExternalLinkOpener { true },
                )
            }
        }
        waitForIdle()

        onNodeWithText("正在下载…").assertIsDisplayed()
        onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo(0.4f, 0f..1f))).assertIsDisplayed()
        onNodeWithText("4 MB / 10 MB").assertIsDisplayed()

        // 点弹窗外部不关闭，不调 cancel 也不调 dismiss
        val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
        dispatchOutsideTouch(dialog)
        waitForIdle()
        assertEquals("Downloading 点外部不得调用 cancel", 0, controller.cancelCalls)
        assertEquals("Downloading 点外部不得调用 dismiss", 0, controller.dismissCalls)
        onNodeWithText("正在下载…").assertIsDisplayed()

        // 返回键调 cancel() 1 次，dismiss() 0 次
        dialog.onBackPressedDispatcher.onBackPressed()
        waitForIdle()
        assertEquals("Downloading 按返回应调用 cancel 1 次", 1, controller.cancelCalls)
        assertEquals("Downloading 按返回不得调用 dismiss", 0, controller.dismissCalls)

        // 点「取消」按钮再调 cancel() 1 次
        onNodeWithText("取消").assertIsDisplayed().performClick()
        assertEquals(2, controller.cancelCalls)
        assertEquals(0, controller.dismissCalls)
    }

    @Test
    fun failedStates_renderExpectedTitlesBodiesAndButtonsAndOpenConstantGitHubUrl() = withAnimatorDurationScale(0f) {
        val maliciousManifest = sampleManifest.copy(
            apkUrl = "javascript:alert(1)",
            notes = "https://evil.example/phishing",
        )
        val controller = FakeUpdateController(UpdateState.Failed(maliciousManifest, UpdateFailure.Download))
        val openedUrls = mutableListOf<String>()

        setContent {
            HiTheme {
                UpdateDialogHost(
                    controller = controller,
                    externalLinkOpener = ExternalLinkOpener { url -> openedUrls += url; true },
                )
            }
        }
        waitForIdle()

        // 1. Download 失败：标题「下载失败」、无正文
        onNodeWithText("下载失败").assertIsDisplayed()
        onNodeWithText("下载的文件不完整或来源不符，已删除。").assertDoesNotExist()
        onNodeWithText("重试").performClick()
        assertEquals(1, controller.startUpdateCalls)
        onNodeWithText("关闭").performClick()
        assertEquals(1, controller.dismissCalls)
        onNodeWithText("前往 GitHub 下载").performClick()
        assertEquals(listOf(GITHUB_RELEASES_LATEST_URL), openedUrls)
        assertEquals(2, controller.dismissCalls)

        // 2. Verification 失败：标题「安装包校验失败」+ 对应正文
        controller.mutableState.value = UpdateState.Failed(maliciousManifest, UpdateFailure.Verification)
        waitForIdle()
        onNodeWithText("安装包校验失败").assertIsDisplayed()
        onNodeWithText("下载的文件不完整或来源不符，已删除。").assertIsDisplayed()
        onNodeWithText("重试").performClick()
        assertEquals(2, controller.startUpdateCalls)
        onNodeWithText("前往 GitHub 下载").performClick()
        assertEquals(listOf(GITHUB_RELEASES_LATEST_URL, GITHUB_RELEASES_LATEST_URL), openedUrls)
        assertEquals(3, controller.dismissCalls)
        onNodeWithText("关闭").performClick()
        assertEquals(4, controller.dismissCalls)

        // 3. Install 失败：标题「安装失败」、无正文
        controller.mutableState.value = UpdateState.Failed(maliciousManifest, UpdateFailure.Install)
        waitForIdle()
        onNodeWithText("安装失败").assertIsDisplayed()
        onNodeWithText("下载的文件不完整或来源不符，已删除。").assertDoesNotExist()
        onNodeWithText("重试").performClick()
        assertEquals(3, controller.startUpdateCalls)
        onNodeWithText("前往 GitHub 下载").performClick()
        assertEquals(3, openedUrls.size)
        assertTrue(openedUrls.all { it == "https://github.com/mailwmj/hipda-next/releases/latest" })
        assertEquals(5, controller.dismissCalls)
        onNodeWithText("关闭").performClick()
        assertEquals(6, controller.dismissCalls)
    }

    @Test
    fun nonDialogStates_neverShowDialog() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.Idle)
        setContent {
            HiTheme {
                UpdateDialogHost(
                    controller = controller,
                    externalLinkOpener = ExternalLinkOpener { true },
                )
            }
        }
        val silentStates = listOf(
            UpdateState.Idle,
            UpdateState.Checking,
            UpdateState.UpToDate,
            UpdateState.Installing(sampleManifest),
            UpdateState.Failed(null, UpdateFailure.Check),
        )
        for (s in silentStates) {
            controller.mutableState.value = s
            waitForIdle()
            onAllNodes(isDialog()).assertCountEquals(0)
        }
    }

    // -------------------------------------------------------------------------
    // 验收 1（设置行五态）+ SettingsProfilePaneRendererImpl 真实 DI 接线
    // -------------------------------------------------------------------------

    @Test
    fun settingsAboutRow_rendersFiveStatesAndClickability_viaRendererImpl() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.Idle)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val settingsRepo = FakeSettingsRepository(AppSettings())
        val renderer = SettingsProfilePaneRendererImpl(
            appContext = app,
            settingsRepository = settingsRepo,
            notificationScheduler = NoOpNotificationScheduler,
            imageLoader = OfflineTestImageLoader,
            authRepository = StubAuthRepository,
            blacklistRepository = StubBlacklistRepository,
            userRepository = StubUserRepository,
            updateController = controller,
        )

        setContent {
            HiTheme {
                renderer.SettingsDetailContent(
                    group = SettingsGroup.About,
                    showBack = true,
                    onBack = {},
                    onOpenThread = {},
                    onOpenLogin = {},
                    contentPadding = PaddingValues(0.dp),
                    externalLinkOpener = { false },
                )
            }
        }
        waitForIdle()

        // 1. Idle：无 summary，点击 checkNow() +1
        onNodeWithText("检查更新").assertIsDisplayed().assertHasClickAction()
        onNodeWithText("正在检查…").assertDoesNotExist()
        onNodeWithText("已是最新版本").assertDoesNotExist()
        onNodeWithText("发现新版本 0.6.0").assertDoesNotExist()
        onNodeWithText("检查失败，请稍后再试").assertDoesNotExist()
        onNodeWithText("检查更新").performClick()
        assertEquals(1, controller.checkNowCalls)

        // 2. Checking：summary 为「正在检查…」，禁用不可点，点击不增加 checkNow() 计数
        controller.mutableState.value = UpdateState.Checking
        waitForIdle()
        onNodeWithText("正在检查…").assertIsDisplayed()
        onNodeWithText("检查更新").assertHasNoClickAction().performClick()
        assertEquals("Checking 态点击不得增加 checkNow 计数", 1, controller.checkNowCalls)

        // 3. UpToDate：summary 为「已是最新版本」，可点击
        controller.mutableState.value = UpdateState.UpToDate
        waitForIdle()
        onNodeWithText("已是最新版本").assertIsDisplayed()
        onNodeWithText("检查更新").assertHasClickAction().performClick()
        assertEquals(2, controller.checkNowCalls)

        // 4. Downloading（以及 Available）：summary 为「发现新版本 0.6.0」，可点击
        controller.mutableState.value = UpdateState.Downloading(sampleManifest, 2_000_000L, 4_000_000L)
        waitForIdle()
        onNodeWithText("发现新版本 0.6.0").assertIsDisplayed()
        onNodeWithText("检查更新").assertHasClickAction().performClick()
        assertEquals(3, controller.checkNowCalls)

        // 5. Failed(null, Check)：summary 为「检查失败，请稍后再试」，可点击
        controller.mutableState.value = UpdateState.Failed(null, UpdateFailure.Check)
        waitForIdle()
        onNodeWithText("检查失败，请稍后再试").assertIsDisplayed()
        onNodeWithText("检查更新").assertHasClickAction().performClick()
        assertEquals(4, controller.checkNowCalls)
    }

    // -------------------------------------------------------------------------
    // 验收 2：ConfirmInstall 四项语义 (a) (b) (c) (d)
    // -------------------------------------------------------------------------

    @Test
    fun confirmInstall_deduplicatesRecompositionAndRecreation_andRelaunchesNewInstance() = withAnimatorDurationScale(0f) {
        val confirmIntent = Intent("net.jejer.hipda.TEST_CONFIRM_INSTALL")
        val firstInstance = UpdateState.ConfirmInstall(sampleManifest, confirmIntent)
        val controller = FakeUpdateController(firstInstance)
        val startedIntents = CopyOnWriteArrayList<Intent>()
        var recomposeTick by mutableIntStateOf(0)
        var activityGeneration by mutableIntStateOf(0)
        var lifecycleOwner by mutableStateOf(ControlledLifecycleOwner(Lifecycle.State.RESUMED))

        setContent {
            val baseContext = LocalContext.current
            val recordingContext = remember(baseContext, activityGeneration) {
                RecordingStartActivityContext(baseContext) { intent -> startedIntents += intent }
            }
            // 读取 recomposeTick 触发主动重组
            @Suppress("UNUSED_VARIABLE")
            val tick = recomposeTick
            key(activityGeneration) {
                CompositionLocalProvider(
                    LocalContext provides recordingContext,
                    LocalLifecycleOwner provides lifecycleOwner,
                ) {
                    HiTheme {
                        UpdateDialogHost(
                            controller = controller,
                            externalLinkOpener = ExternalLinkOpener { true },
                        )
                    }
                }
            }
        }
        waitForIdle()

        // (a) 同一个状态对象重组 3 次
        assertEquals(1, startedIntents.size)
        assertEquals(1, controller.confirmIntentLaunchedCalls)
        assertEquals(0, controller.confirmIntentLaunchFailedCalls)
        onAllNodes(isDialog()).assertCountEquals(0)

        repeat(3) {
            recomposeTick++
            waitForIdle()
        }
        assertEquals("重组 3 次不得重复 startActivity", 1, startedIntents.size)
        assertEquals("重组 3 次不得重复 onConfirmIntentLaunched", 1, controller.confirmIntentLaunchedCalls)

        // (a) 模拟 Activity 重建 1 次（旧宿主 DESTROYED，新建宿主 RESUMED，组合树重建）
        lifecycleOwner.moveTo(Lifecycle.State.DESTROYED)
        val recreatedOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        lifecycleOwner = recreatedOwner
        activityGeneration++
        waitForIdle()
        assertEquals("模拟 Activity 重建不得重复启动同一 ConfirmInstall 实例", 1, startedIntents.size)
        assertEquals(1, controller.confirmIntentLaunchedCalls)

        // (b) 经 Idle 后推入同版本的新 ConfirmInstall 实例（哪怕复用同一 Intent）→ 两者各增到 2
        controller.mutableState.value = UpdateState.Idle
        waitForIdle()
        val secondInstance = UpdateState.ConfirmInstall(sampleManifest, confirmIntent)
        controller.mutableState.value = secondInstance
        waitForIdle()
        assertEquals("同版本新 ConfirmInstall 实例必须再次启动", 2, startedIntents.size)
        assertEquals(2, controller.confirmIntentLaunchedCalls)
    }

    @Test
    fun confirmInstall_waitsUntilHostResumedBeforeLaunching() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.Idle)
        val startedIntents = CopyOnWriteArrayList<Intent>()
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.CREATED)

        setContent {
            val baseContext = LocalContext.current
            val recordingContext = remember(baseContext) {
                RecordingStartActivityContext(baseContext) { intent -> startedIntents += intent }
            }
            CompositionLocalProvider(
                LocalContext provides recordingContext,
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                HiTheme {
                    UpdateDialogHost(
                        controller = controller,
                        externalLinkOpener = ExternalLinkOpener { true },
                    )
                }
            }
        }
        waitForIdle()

        // (c) 宿主处于 CREATED 时推入 ConfirmInstall → 0 次
        controller.mutableState.value = UpdateState.ConfirmInstall(sampleManifest, Intent("action.CREATED"))
        waitForIdle()
        assertEquals("CREATED 态不得启动 confirmIntent", 0, startedIntents.size)
        assertEquals(0, controller.confirmIntentLaunchedCalls)

        // 切到 STARTED（未 RESUMED）再退回 CREATED（相当于 STOPPED）→ 仍 0 次
        lifecycleOwner.moveTo(Lifecycle.State.STARTED)
        waitForIdle()
        assertEquals("STARTED 态不得启动 confirmIntent", 0, startedIntents.size)
        lifecycleOwner.moveTo(Lifecycle.State.CREATED)
        waitForIdle()
        assertEquals("STOPPED/CREATED 态不得启动 confirmIntent", 0, startedIntents.size)

        // 切到 RESUMED → 精确 1 次
        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        waitForIdle()
        assertEquals("进入 RESUMED 后应立即启动 confirmIntent 1 次", 1, startedIntents.size)
        assertEquals(1, controller.confirmIntentLaunchedCalls)
    }

    @Test
    fun confirmInstall_startActivityThrows_callsLaunchFailedOnly() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(
            UpdateState.ConfirmInstall(sampleManifest, Intent("action.FAIL")),
        )
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)

        setContent {
            val baseContext = LocalContext.current
            val throwingContext = remember(baseContext) {
                RecordingStartActivityContext(baseContext) {
                    throw ActivityNotFoundException("no installer activity")
                }
            }
            CompositionLocalProvider(
                LocalContext provides throwingContext,
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                HiTheme {
                    UpdateDialogHost(
                        controller = controller,
                        externalLinkOpener = ExternalLinkOpener { true },
                    )
                }
            }
        }
        waitForIdle()

        assertEquals(1, controller.confirmIntentLaunchFailedCalls)
        assertEquals(0, controller.confirmIntentLaunchedCalls)
    }

    @Test
    fun confirmInstall_startActivityThrowsCancellationException_callsLaunchFailedAndKeepsCollectorAlive() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(
            UpdateState.ConfirmInstall(sampleManifest, Intent("action.CANCEL_THROW")),
        )
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        var shouldThrowCancellation = true
        val launchedIntents = CopyOnWriteArrayList<Intent>()

        setContent {
            val baseContext = LocalContext.current
            val context = remember(baseContext) {
                RecordingStartActivityContext(baseContext) { intent ->
                    if (shouldThrowCancellation) {
                        throw CancellationException("simulated startActivity cancellation")
                    }
                    launchedIntents += intent
                }
            }
            CompositionLocalProvider(
                LocalContext provides context,
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                HiTheme {
                    UpdateDialogHost(
                        controller = controller,
                        externalLinkOpener = ExternalLinkOpener { true },
                    )
                }
            }
        }
        waitForIdle()

        assertEquals("startActivity 抛 CancellationException 也必须调用 onConfirmIntentLaunchFailed", 1, controller.confirmIntentLaunchFailedCalls)
        assertEquals(0, controller.confirmIntentLaunchedCalls)
        assertEquals(0, launchedIntents.size)

        // 收集协程不得被取消：后续经 Idle 推入新 ConfirmInstall 实例必须正常启动
        shouldThrowCancellation = false
        controller.mutableState.value = UpdateState.Idle
        waitForIdle()
        controller.mutableState.value = UpdateState.ConfirmInstall(sampleManifest, Intent("action.NEXT_CONFIRM"))
        waitForIdle()

        assertEquals("抛 CancellationException 后收集协程应仍存活并启动后续新实例", 1, launchedIntents.size)
        assertEquals("action.NEXT_CONFIRM", launchedIntents.single().action)
        assertEquals(1, controller.confirmIntentLaunchedCalls)
        assertEquals(1, controller.confirmIntentLaunchFailedCalls)
    }

    // -------------------------------------------------------------------------
    // 验收 3 & 验收 4：更新记录优先 + NextAppHostViewModel 自动检查只调一次
    // -------------------------------------------------------------------------

    @Test
    fun nextAppRoot_releaseNotesPromptTakesPrecedenceAndAutoCheckRunsOnceAcrossConfigChange() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.Available(sampleManifest))
        val harness = MultiPaneTestHarness()
        val promptStore = object : ReleaseNotesPromptStore {
            var lastSeen = 503
            override suspend fun getLastSeenVersionCode(): Int = lastSeen
            override suspend fun setLastSeenVersionCode(versionCode: Int) {
                lastSeen = versionCode
            }
        }
        val vmStore = ViewModelStore()
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
                modelClass.isAssignableFrom(NextAppHostViewModel::class.java) -> NextAppHostViewModel(
                    settingsRepository = harness.settingsRepo,
                    threadDetailRepository = harness.threadDetailRepo,
                    notificationScheduler = null,
                    releaseNotesPromptStore = promptStore,
                    currentVersionCode = 600,
                    updateController = controller,
                ) as T
                modelClass.isAssignableFrom(ForumViewModel::class.java) -> harness.forumViewModel as T
                modelClass.isAssignableFrom(ThreadDetailViewModel::class.java) ->
                    ThreadDetailViewModel(harness.threadDetailRepo, harness.gateway) as T
                else -> throw IllegalArgumentException("Unexpected ViewModel: $modelClass")
            }
        }
        val owner = object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = vmStore
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = factory
        }

        // 首次从 ViewModelStore 获取 NextAppHostViewModel → autoCheckOnLaunch() 调 1 次
        val hostVm = ViewModelProvider(owner, factory)[NextAppHostViewModel::class.java]
        assertEquals("创建 NextAppHostViewModel 应调用 autoCheckOnLaunch 1 次", 1, controller.autoCheckCalls)

        // 模拟配置变化（同一 ViewModelStore 再取）→ 仍为 1 次
        val hostVmAfterConfig = ViewModelProvider(owner, factory)[NextAppHostViewModel::class.java]
        assertEquals(hostVm, hostVmAfterConfig)
        assertEquals("配置变化后同一 ViewModelStore 不得重复调用 autoCheckOnLaunch", 1, controller.autoCheckCalls)

        var mounted by mutableStateOf(true)
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })

        setContent {
            CompositionLocalProvider(
                LocalViewModelStoreOwner provides owner,
                LocalSaveableStateRegistry provides registry,
            ) {
                if (mounted) {
                    NextAppRoot(
                        settingsFlow = harness.settingsRepo.settings,
                        currentAccountFlow = harness.authRepo.currentAccount,
                        smsUnreadCountFlow = harness.smsUnread.asStateFlow(),
                        notifyUnreadCountFlow = harness.notifyUnread.asStateFlow(),
                        imageLoader = OfflineTestImageLoader,
                        hostViewModel = hostVm,
                        forumViewModel = harness.forumViewModel,
                    )
                }
            }
        }

        // 更新记录优先：showReleaseNotesPrompt == true 且 UpdateState.Available → 只显示更新记录弹窗
        waitUntil(timeoutMillis = 3_000L) { hostVm.showReleaseNotesPrompt.value }
        waitForIdle()
        onNodeWithText("更新记录").assertIsDisplayed()
        onNodeWithText("发现新版本 0.6.0").assertDoesNotExist()

        // 关闭更新记录弹窗后 → 立即显示更新弹窗
        onNodeWithText("关闭").performClick()
        waitForIdle()
        onNodeWithText("更新记录").assertDoesNotExist()
        onNodeWithText("发现新版本 0.6.0").assertIsDisplayed()

        // 模拟配置变化重建组合树（同一 ViewModelStore）→ autoCheckOnLaunch 仍为 1
        val saved = registry.performSave()
        mounted = false
        waitForIdle()
        registry = SaveableStateRegistry(saved) { true }
        mounted = true
        waitForIdle()
        assertEquals("配置变化重建组合树后 autoCheckOnLaunch 仍为 1", 1, controller.autoCheckCalls)

        vmStore.clear()
    }

    // -------------------------------------------------------------------------
    // 验收 5：真实 AndroidExternalLinkOpener 走 SafeLinkPolicy + 危险 scheme 反例
    // -------------------------------------------------------------------------

    @Test
    fun androidExternalLinkOpener_allowsGitHubReleaseConstantAndBlocksDangerousSchemes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val launched = mutableListOf<Intent>()
        val opener = AndroidExternalLinkOpener(app) { intent -> launched += intent }

        assertTrue(opener.open(GITHUB_RELEASES_LATEST_URL))
        assertEquals(1, launched.size)
        assertEquals(Intent.ACTION_VIEW, launched.single().action)
        assertEquals(Uri.parse("https://github.com/mailwmj/hipda-next/releases/latest"), launched.single().data)

        val dangerousSchemes = listOf(
            "javascript:alert(1)",
            "intent://scan/#Intent;scheme=zxing;package=com.google.zxing.client.android;end",
            "file:///etc/passwd",
            "content://com.android.contacts/contacts",
            "data:text/html,<script>alert(1)</script>",
            "vbscript:msgbox(1)",
            "tel:10086",
        )
        for (badUrl in dangerousSchemes) {
            assertFalse("危险 scheme 必须被拒绝: $badUrl", opener.open(badUrl))
        }
        assertEquals("所有危险 scheme 不得发起任何 startActivity", 1, launched.size)
    }

    // -------------------------------------------------------------------------
    // 验收 6：NeedsInstallPermission（RESUMED 挂载不误触、点设置后 ON_PAUSE->ON_RESUME 触发、降级与双失败兜底）
    // -------------------------------------------------------------------------

    @Test
    fun needsInstallPermission_doesNotTriggerOnInitialResumedMount_triggersOnlyAfterOpeningSettingsAndReturning() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.NeedsInstallPermission(sampleManifest))
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        val startedIntents = CopyOnWriteArrayList<Intent>()

        setContent {
            val baseContext = LocalContext.current
            val recordingContext = remember(baseContext) {
                RecordingStartActivityContext(baseContext) { intent -> startedIntents += intent }
            }
            CompositionLocalProvider(
                LocalContext provides recordingContext,
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                HiTheme {
                    UpdateDialogHost(
                        controller = controller,
                        externalLinkOpener = ExternalLinkOpener { true },
                    )
                }
            }
        }
        waitForIdle()

        onNodeWithText("允许安装应用").assertIsDisplayed()
        onNodeWithText("在系统设置中允许 HiPDA 安装应用，返回后继续更新。").assertIsDisplayed()
        assertEquals("在已 RESUMED 宿主上挂载不得立即调用 onInstallPermissionResult", 0, controller.installPermissionResultCalls)

        // 未点「打开系统设置」时经历 ON_PAUSE -> ON_RESUME 也不应触发
        lifecycleOwner.moveTo(Lifecycle.State.STARTED)
        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        waitForIdle()
        assertEquals(0, controller.installPermissionResultCalls)

        // 点击「打开系统设置」：校验 Intent action 与 package:<applicationId>
        onNodeWithText("打开系统设置").assertIsDisplayed().performClick()
        waitForIdle()
        assertEquals(1, startedIntents.size)
        val intent = startedIntents.single()
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        val expectedPackage = ApplicationProvider.getApplicationContext<Context>().packageName
        assertEquals(Uri.parse("package:$expectedPackage"), intent.data)
        assertEquals("尚未返回前台前不得提前调用 onInstallPermissionResult", 0, controller.installPermissionResultCalls)

        // 经历 ON_PAUSE -> ON_RESUME → 调用 1 次
        lifecycleOwner.moveTo(Lifecycle.State.STARTED)
        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        waitForIdle()
        assertEquals(1, controller.installPermissionResultCalls)

        // 再次 ON_PAUSE -> ON_RESUME（未再点设置）→ 仍为 1 次
        lifecycleOwner.moveTo(Lifecycle.State.STARTED)
        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        waitForIdle()
        assertEquals(1, controller.installPermissionResultCalls)

        // 点「取消」→ dismiss() 1 次
        onNodeWithText("取消").assertIsDisplayed().performClick()
        assertEquals(1, controller.dismissCalls)
    }

    @Test
    fun needsInstallPermission_fallsBackToSecuritySettingsAndSurvivesWhenBothFail() = withAnimatorDurationScale(0f) {
        val controller = FakeUpdateController(UpdateState.NeedsInstallPermission(sampleManifest))
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        val attemptedActions = CopyOnWriteArrayList<String>()
        var failBoth = false

        setContent {
            val baseContext = LocalContext.current
            val fallbackContext = remember(baseContext) {
                RecordingStartActivityContext(baseContext) { intent ->
                    val action = intent.action.orEmpty()
                    attemptedActions += action
                    if (action == Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES || failBoth) {
                        throw ActivityNotFoundException("no handler for $action")
                    }
                }
            }
            CompositionLocalProvider(
                LocalContext provides fallbackContext,
                LocalLifecycleOwner provides lifecycleOwner,
            ) {
                HiTheme {
                    UpdateDialogHost(
                        controller = controller,
                        externalLinkOpener = ExternalLinkOpener { true },
                    )
                }
            }
        }
        waitForIdle()

        // 主 Intent 抛 ActivityNotFoundException → 自动退回 ACTION_SECURITY_SETTINGS
        onNodeWithText("打开系统设置").performClick()
        waitForIdle()
        assertEquals(
            listOf(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Settings.ACTION_SECURITY_SETTINGS),
            attemptedActions.toList(),
        )
        lifecycleOwner.moveTo(Lifecycle.State.STARTED)
        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        waitForIdle()
        assertEquals("退回安全设置成功后返回前台仍应触发 onInstallPermissionResult", 1, controller.installPermissionResultCalls)

        // 两者都失败：不崩溃，且返回前台不误触发 onInstallPermissionResult
        attemptedActions.clear()
        failBoth = true
        onNodeWithText("打开系统设置").performClick()
        waitForIdle()
        assertEquals(
            listOf(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Settings.ACTION_SECURITY_SETTINGS),
            attemptedActions.toList(),
        )
        lifecycleOwner.moveTo(Lifecycle.State.STARTED)
        lifecycleOwner.moveTo(Lifecycle.State.RESUMED)
        waitForIdle()
        assertEquals("两个 Intent 均失败时不应增加 onInstallPermissionResult 计数", 1, controller.installPermissionResultCalls)
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun dispatchOutsideTouch(dialog: ComponentDialog) {
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, -10f, -10f, 0)
        val up = MotionEvent.obtain(0L, 10L, MotionEvent.ACTION_UP, -10f, -10f, 0)
        try {
            dialog.onTouchEvent(down)
            dialog.onTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    private class ControlledLifecycleOwner(initialState: Lifecycle.State) : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply {
            currentState = initialState
        }

        override val lifecycle: Lifecycle get() = registry

        fun moveTo(state: Lifecycle.State) {
            registry.currentState = state
        }
    }

    private class RecordingStartActivityContext(
        base: Context,
        private val onStartActivity: (Intent) -> Unit,
    ) : ContextWrapper(base) {
        override fun startActivity(intent: Intent) {
            onStartActivity(intent)
        }

        override fun startActivity(intent: Intent, options: Bundle?) {
            onStartActivity(intent)
        }
    }

    private class FakeUpdateController(initial: UpdateState) : UpdateController {
        val mutableState = MutableStateFlow(initial)
        override val state: StateFlow<UpdateState> = mutableState.asStateFlow()

        var autoCheckCalls = 0
        var checkNowCalls = 0
        var startUpdateCalls = 0
        var installPermissionResultCalls = 0
        var confirmIntentLaunchedCalls = 0
        var confirmIntentLaunchFailedCalls = 0
        var cancelCalls = 0
        var ignoreCurrentCalls = 0
        var dismissCalls = 0

        override fun autoCheckOnLaunch() {
            autoCheckCalls++
        }

        override fun checkNow() {
            checkNowCalls++
        }

        override fun startUpdate() {
            startUpdateCalls++
        }

        override fun onInstallPermissionResult() {
            installPermissionResultCalls++
        }

        override fun onConfirmIntentLaunched() {
            confirmIntentLaunchedCalls++
        }

        override fun onConfirmIntentLaunchFailed() {
            confirmIntentLaunchFailedCalls++
        }

        override fun cancel() {
            cancelCalls++
        }

        override fun ignoreCurrent() {
            ignoreCurrentCalls++
        }

        override fun dismiss() {
            dismissCalls++
        }
    }

    private object NoOpNotificationScheduler : NotificationScheduler {
        override fun syncSchedule(notificationsEnabled: Boolean) = Unit
        override suspend fun syncFromSettings() = Unit
        override fun schedule() = Unit
        override fun cancel() = Unit
    }

    private object StubAuthRepository : AuthRepository {
        override val currentAccount: StateFlow<SavedAccount?> = MutableStateFlow(null)
        override val savedAccounts: StateFlow<List<SavedAccount>> = MutableStateFlow(emptyList())
        override val authState: StateFlow<AuthState> = MutableStateFlow(AuthState.SignedOut)
        override val sessionEpoch: Long = 0L
        override suspend fun login(username: String, passwordOrMd5: String, securityQuestionId: Int, securityAnswer: String): LoginResult = error("unused")
        override suspend fun switchAccount(uid: String): LoginResult = error("unused")
        override suspend fun logout() = Unit
        override suspend fun removeAccount(uid: String) = Unit
        override suspend fun trySilentRelogin(failedEpoch: Long, priority: AccessPriority): SilentReloginResult = error("unused")
    }

    private object StubBlacklistRepository : BlacklistRepository {
        override val blockedUsernames: StateFlow<Set<String>> = MutableStateFlow(emptySet())
        override val lastSyncedAtMs: StateFlow<Long?> = MutableStateFlow(null)
        override fun isBlocked(username: String): Boolean = false
        override suspend fun syncBlacklist(priority: AccessPriority) = error("unused")
        override suspend fun addToBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
        override suspend fun removeFromBlacklist(username: String, formhash: String?, priority: AccessPriority): BlacklistMutationResult = error("unused")
    }

    private object StubUserRepository : UserRepository {
        override suspend fun getUserProfile(uid: String, priority: AccessPriority): UserProfileResult = error("unused")
        override suspend fun getUserThreads(uid: String, page: Int, searchId: String?, priority: AccessPriority): UserThreadsResult = error("unused")
    }
}
