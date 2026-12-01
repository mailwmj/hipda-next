package net.jejer.hipda.data.update

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttp
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/**
 * UPD-1 验收 7（APK 校验与各 API 签名旗标/禁回退）、验收 8（安装会话 fsync+close 顺序与异常 abandon）、
 * 验收 8b（Receiver 回调分派、不启动 Activity、sessionId 过滤、Manifest 声明）、
 * 验收 9（PendingIntent 显式组件 + FLAG_MUTABLE）、验收 10（未知来源权限与篡改重验），
 * 以及 R-B4 / V-3 / S2 回归测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    shadows = [
        TestPackageManagerShadow::class,
        TestPackageParserShadow::class,
        TestPackageInstallerShadow::class,
        TestPackageInstallerSessionShadow::class,
    ],
)
class UpdateVerificationAndInstallTest {

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var updatesDir: File
    private val clients = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
        context = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(context)
        context.getSharedPreferences(DefaultUpdateController.PREFS_NAME, Application.MODE_PRIVATE).edit().clear().commit()
        updatesDir = updatesDirFor(context).apply {
            deleteRecursively()
            mkdirs()
        }
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        clients.forEach(::closeClient)
        clients.clear()
        server.close()
        updatesDir.deleteRecursively()
        TestPackageManagerShadow.reset()
        TestPackageInstallerShadow.reset()
    }

    private fun forwardingClient(): OkHttpClient = createForwardingClient(server).also { clients += it }

    private fun enqueueManifestAndApk(versionCode: Int = TEST_NEXT_VC, apkBytes: ByteArray = "apk-body".toByteArray()): ByteArray {
        val sha = sha256Hex(apkBytes)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = versionCode, sha256 = sha, size = apkBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        return apkBytes
    }

    // -------------------------------------------------------------------------
    // 验收 7：各 API 签名查询旗标（通过 Robolectric @Config(sdk) 测真实 Build.VERSION.SDK_INT 分支）
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [26])
    @Suppress("DEPRECATION")
    fun apkVerifier_api26_usesGetSignaturesAndLegacySignatures() {
        val sig = createTestSignature(primary = true)
        TestPackageManagerShadow.archiveSignatures = arrayOf(sig)
        TestPackageManagerShadow.installedSignatures = arrayOf(sig)
        val dummyApk = File(updatesDir, "$TEST_NEXT_VC.apk").apply { writeBytes("apk".toByteArray()) }
        val manifest = UpdateManifest(TEST_NEXT_VC, "0.6.0", TEST_APK_URL, sha256Hex("apk".toByteArray()), 3L, "notes")

        assertTrue(verifyApkArchive(context, dummyApk, manifest))
        assertEquals(listOf(PackageManager.GET_SIGNATURES.toLong()), TestPackageManagerShadow.archiveFlagsSeen.toList())
        assertEquals(listOf(PackageManager.GET_SIGNATURES.toLong()), TestPackageManagerShadow.installedFlagsSeen.toList())
    }

    @Test
    @Config(sdk = [28])
    @Suppress("DEPRECATION")
    fun apkVerifier_api28_passesBothFlags_andNeverFallsBackWhenSigningInfoNull() {
        assertApi28To32FlagsAndNoLegacyFallback()
    }

    @Test
    @Config(sdk = [29])
    @Suppress("DEPRECATION")
    fun apkVerifier_api29_passesBothFlags_andNeverFallsBackWhenSigningInfoNull() {
        assertApi28To32FlagsAndNoLegacyFallback()
    }

    @Test
    @Config(sdk = [32])
    @Suppress("DEPRECATION")
    fun apkVerifier_api32_passesBothFlags_andNeverFallsBackWhenSigningInfoNull() {
        assertApi28To32FlagsAndNoLegacyFallback()
    }

    @Suppress("DEPRECATION")
    private fun assertApi28To32FlagsAndNoLegacyFallback() {
        val sig = createTestSignature(primary = true)
        TestPackageManagerShadow.archiveSignatures = arrayOf(sig)
        TestPackageManagerShadow.installedSignatures = arrayOf(sig)
        val dummyApk = File(updatesDir, "$TEST_NEXT_VC.apk").apply { writeBytes("apk".toByteArray()) }
        val manifest = UpdateManifest(TEST_NEXT_VC, "0.6.0", TEST_APK_URL, sha256Hex("apk".toByteArray()), 3L, "notes")

        // Shadow requires GET_SIGNATURES on API 28-29 to populate signingInfo; ApkVerifier passes both -> succeeds
        assertTrue(verifyApkArchive(context, dummyApk, manifest))
        val expectedFlags = (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong()
        assertEquals(listOf(expectedFlags), TestPackageManagerShadow.archiveFlagsSeen.toList())
        assertEquals(listOf(expectedFlags), TestPackageManagerShadow.installedFlagsSeen.toList())

        // Critical: when signingInfo == null on API 28+ EVEN WITH legacy signatures pre-filled non-empty -> MUST FAIL
        TestPackageManagerShadow.forceNullSigningInfoWithLegacyFilled = true
        assertFalse(
            "API 28+ signingInfo == null 时即使 signatures 非空也绝不得回退，必须判失败",
            verifyApkArchive(context, dummyApk, manifest),
        )
    }

    @Test
    @Config(sdk = [33])
    fun apkVerifier_api33_passesOnlyGetSigningCertificates_andNeverFallsBackWhenSigningInfoNull() {
        assertApi33PlusFlagsAndNoLegacyFallback()
    }

    @Test
    @Config(sdk = [34])
    fun apkVerifier_api34_passesOnlyGetSigningCertificates_andNeverFallsBackWhenSigningInfoNull() {
        assertApi33PlusFlagsAndNoLegacyFallback()
    }

    private fun assertApi33PlusFlagsAndNoLegacyFallback() {
        val sig = createTestSignature(primary = true)
        TestPackageManagerShadow.archiveSignatures = arrayOf(sig)
        TestPackageManagerShadow.installedSignatures = arrayOf(sig)
        val dummyApk = File(updatesDir, "$TEST_NEXT_VC.apk").apply { writeBytes("apk".toByteArray()) }
        val manifest = UpdateManifest(TEST_NEXT_VC, "0.6.0", TEST_APK_URL, sha256Hex("apk".toByteArray()), 3L, "notes")

        assertTrue(verifyApkArchive(context, dummyApk, manifest))
        val expectedFlags = PackageManager.GET_SIGNING_CERTIFICATES.toLong()
        assertEquals(listOf(expectedFlags), TestPackageManagerShadow.archiveFlagsSeen.toList())
        assertEquals(listOf(expectedFlags), TestPackageManagerShadow.installedFlagsSeen.toList())

        TestPackageManagerShadow.forceNullSigningInfoWithLegacyFilled = true
        assertFalse(
            "API 33+ signingInfo == null 时即使 signatures 非空也绝不得回退，必须判失败",
            verifyApkArchive(context, dummyApk, manifest),
        )
    }

    @Test
    fun apkVerificationFailures_allFailWithVerificationAndDeleteApkFile() = runBlocking {
        val validSig = createTestSignature(primary = true)
        val otherSig = createTestSignature(primary = false)

        data class Case(val name: String, val configure: () -> Unit)
        val cases = listOf(
            Case("wrong packageName") {
                TestPackageManagerShadow.archivePackageName = "com.evil.other"
                TestPackageManagerShadow.archiveLongVersionCode = TEST_NEXT_VC.toLong()
            },
            Case("versionCode != manifest") {
                TestPackageManagerShadow.archiveLongVersionCode = TEST_NEXT_VC_2.toLong()
            },
            Case("versionCode <= current") {
                TestPackageManagerShadow.archiveLongVersionCode = TEST_CURRENT_VC.toLong()
            },
            Case("versionCodeMajor != 0") {
                TestPackageManagerShadow.archiveLongVersionCode = (1L shl 32) or TEST_NEXT_VC.toLong()
            },
            Case("different signers") {
                TestPackageManagerShadow.archiveSignatures = arrayOf(otherSig)
                TestPackageManagerShadow.installedSignatures = arrayOf(validSig)
            },
            Case("empty signers") {
                TestPackageManagerShadow.archiveSignatures = emptyArray()
                TestPackageManagerShadow.installedSignatures = arrayOf(validSig)
            },
            Case("API 28+ null signingInfo with non-empty legacy signatures") {
                TestPackageManagerShadow.archiveSignatures = arrayOf(validSig)
                TestPackageManagerShadow.installedSignatures = arrayOf(validSig)
                TestPackageManagerShadow.forceNullSigningInfoWithLegacyFilled = true
            },
        )

        val client = forwardingClient()
        for (case in cases) {
            TestPackageManagerShadow.reset()
            TestPackageInstallerShadow.reset()
            updatesDir.listFiles().orEmpty().forEach { it.delete() }
            case.configure()

            enqueueManifestAndApk(versionCode = TEST_NEXT_VC)
            val controller = createTestController(context, client, scope)
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            controller.startUpdate()
            awaitCondition { controller.state.value is UpdateState.Failed }

            assertEquals("失败类型应为 Verification (${case.name})", UpdateFailure.Verification, (controller.state.value as UpdateState.Failed).failure)
            assertTrue("校验失败后必须删除 APK 文件 (${case.name})", updatesDir.listFiles().orEmpty().isEmpty())
            assertTrue("校验失败不得创建安装会话 (${case.name})", TestPackageInstallerShadow.openedSessions.isEmpty())
        }
    }

    // S2 回归：签名集合真超集反例（[validSig, otherSig] vs [validSig] 必须判失败并删文件）
    @Test
    fun apkVerification_strictSupersetSigners_failsVerificationAndDeletesApk() = runBlocking {
        val validSig = createTestSignature(primary = true)
        val otherSig = createTestSignature(primary = false)
        TestPackageManagerShadow.archiveSignatures = arrayOf(validSig, otherSig)
        TestPackageManagerShadow.installedSignatures = arrayOf(validSig)

        enqueueManifestAndApk(versionCode = TEST_NEXT_VC, apkBytes = "superset-signed-apk".toByteArray())
        val controller = createTestController(context, forwardingClient(), scope)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { controller.state.value is UpdateState.Failed }

        assertEquals(UpdateFailure.Verification, (controller.state.value as UpdateState.Failed).failure)
        assertTrue("多签真超集反例校验失败后必须删除 APK 文件", updatesDir.listFiles().orEmpty().isEmpty())
        assertTrue("多签真超集反例不得创建安装会话", TestPackageInstallerShadow.openedSessions.isEmpty())
    }

    @Test
    fun apkVerification_allMatch_proceedsToInstall() = runBlocking {
        val apkBytes = enqueueManifestAndApk(versionCode = TEST_NEXT_VC, apkBytes = "good-signed-apk".toByteArray())
        val sig = createTestSignature(primary = true)
        TestPackageManagerShadow.archiveLongVersionCode = TEST_NEXT_VC.toLong()
        TestPackageManagerShadow.archiveSignatures = arrayOf(sig)
        TestPackageManagerShadow.installedSignatures = arrayOf(sig)
        val controller = createTestController(context, forwardingClient(), scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }

        val session = TestPackageInstallerShadow.openedSessions.single()
        assertEquals(apkBytes.toList(), session.writtenBytes().toList())
    }

    // -------------------------------------------------------------------------
    // 验收 8：安装会话（fsync+close 先于 commit、异常 abandon、onConfirmIntentLaunchFailed abandon）
    // -------------------------------------------------------------------------

    @Test
    fun installSession_enforcesFsyncAndCloseBeforeCommit_andAbandonsOnWriteOrCommitOrLaunchFailure() = runBlocking {
        val client = forwardingClient()

        // 1. Happy path: strict shadow throws SecurityException if commit before fsync+close
        val apkBytes = enqueueManifestAndApk(versionCode = TEST_NEXT_VC, apkBytes = "strict-order-apk-bytes".toByteArray())
        val cOk = createTestController(context, client, scope)
        cOk.checkNow()
        awaitCondition { cOk.state.value is UpdateState.Available }
        cOk.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }

        val session = TestPackageInstallerShadow.openedSessions.single()
        val params = TestPackageInstallerShadow.createParams.single()
        assertEquals(PackageInstaller.SessionParams.MODE_FULL_INSTALL, params.mode)
        assertEquals(TEST_PACKAGE_NAME, params.appPackageName)
        assertEquals(apkBytes.size.toLong(), params.sizeBytes)
        assertEquals(apkBytes.toList(), session.writtenBytes().toList())
        assertEquals(
            listOf("openWrite:base.apk:0:${apkBytes.size}", "fsync", "streamClose", "commit", "sessionClose"),
            session.events.toList(),
        )

        // 2. Write throws IOException -> abandon() + Failed(Install)
        TestPackageInstallerShadow.reset()
        updatesDir.listFiles().orEmpty().forEach { it.delete() }
        TestPackageInstallerShadow.throwOnWrite = IOException("disk full")
        enqueueManifestAndApk(versionCode = TEST_NEXT_VC)
        val cWriteFail = createTestController(context, client, scope)
        cWriteFail.checkNow()
        awaitCondition { cWriteFail.state.value is UpdateState.Available }
        cWriteFail.startUpdate()
        awaitCondition { cWriteFail.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Install, (cWriteFail.state.value as UpdateState.Failed).failure)
        assertTrue(TestPackageInstallerShadow.openedSessions.single().abandoned)

        // 3. Commit throws IllegalStateException -> abandon() + Failed(Install)
        TestPackageInstallerShadow.reset()
        updatesDir.listFiles().orEmpty().forEach { it.delete() }
        TestPackageInstallerShadow.throwOnCommit = IllegalStateException("commit failed")
        enqueueManifestAndApk(versionCode = TEST_NEXT_VC)
        val cCommitFail = createTestController(context, client, scope)
        cCommitFail.checkNow()
        awaitCondition { cCommitFail.state.value is UpdateState.Available }
        cCommitFail.startUpdate()
        awaitCondition { cCommitFail.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Install, (cCommitFail.state.value as UpdateState.Failed).failure)
        assertTrue(TestPackageInstallerShadow.openedSessions.single().abandoned)

        // 4. onConfirmIntentLaunchFailed() -> abandonSession() + Failed(Install)
        TestPackageInstallerShadow.reset()
        val sessionId = session.sessionId
        val confirmActivityIntent = Intent("android.content.pm.action.CONFIRM_INSTALL")
        deliverInstallBroadcast(
            context,
            cOk,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmActivityIntent),
        )
        assertTrue(cOk.state.value is UpdateState.ConfirmInstall)
        cOk.onConfirmIntentLaunchFailed()
        assertEquals(UpdateFailure.Install, (cOk.state.value as UpdateState.Failed).failure)
        assertTrue("onConfirmIntentLaunchFailed 必须 abandon 会话", sessionId in TestPackageInstallerShadow.abandonedSessionIds)
    }

    // -------------------------------------------------------------------------
    // 验收 8b：安装回调分派（通过真实无参 @AndroidEntryPoint UpdateInstallReceiver）、不启动 Activity、sessionId 过滤
    // -------------------------------------------------------------------------

    @Test
    fun installCallback_dispatchesAllStatuses_neverStartsActivity_andIgnoresWrongSessionId() = runBlocking {
        val client = forwardingClient()

        suspend fun prepareCommittedController(): Pair<DefaultUpdateController, Int> {
            TestPackageInstallerShadow.reset()
            updatesDir.listFiles().orEmpty().forEach { it.delete() }
            enqueueManifestAndApk(versionCode = TEST_NEXT_VC)
            val controller = createTestController(context, client, scope)
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            controller.startUpdate()
            awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
            return controller to TestPackageInstallerShadow.openedSessions.single().sessionId
        }

        // 1. STATUS_PENDING_USER_ACTION -> ConfirmInstall, 0 startActivity; mismatched sessionId ignored; onConfirmIntentLaunched -> Installing; STATUS_SUCCESS -> unchanged
        val (c1, sid1) = prepareCommittedController()
        val confirmIntent = Intent("android.content.pm.action.CONFIRM_INSTALL")
        val hiltApp1 = deliverInstallBroadcast(
            context,
            c1,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid1)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent),
        )
        val confirmState = c1.state.value as UpdateState.ConfirmInstall
        assertSame(confirmIntent, confirmState.confirmIntent)
        assertNull("Receiver 绝不得自己调用 startActivity", shadowOf(hiltApp1).nextStartedActivity)
        assertNull("Receiver 绝不得自己调用 startActivity", shadowOf(context).nextStartedActivity)

        // Wrong sessionId broadcast must be ignored
        deliverInstallBroadcast(
            context,
            c1,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid1 + 999)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertSame("不匹配 sessionId 的广播必须被忽略", confirmState, c1.state.value)

        // checkNow() ignored in ConfirmInstall and Installing
        val reqBeforeConfirmCheckNow = server.requestCount
        c1.checkNow()
        delay(40L)
        assertEquals("ConfirmInstall 时 checkNow 必须 0 新请求", reqBeforeConfirmCheckNow, server.requestCount)
        assertSame(confirmState, c1.state.value)

        c1.onConfirmIntentLaunched()
        val installingState = c1.state.value
        assertTrue(installingState is UpdateState.Installing)
        c1.checkNow()
        delay(40L)
        assertEquals("Installing 时 checkNow 必须 0 新请求", reqBeforeConfirmCheckNow, server.requestCount)
        assertSame(installingState, c1.state.value)

        deliverInstallBroadcast(
            context,
            c1,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid1)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS),
        )
        assertSame("STATUS_SUCCESS 状态保持不变", installingState, c1.state.value)

        // 2. STATUS_FAILURE_ABORTED -> Idle
        val (c2, sid2) = prepareCommittedController()
        deliverInstallBroadcast(
            context,
            c2,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid2)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertEquals(UpdateState.Idle, c2.state.value)

        // 3. STATUS_FAILURE -> Failed(Install)
        val (c3, sid3) = prepareCommittedController()
        deliverInstallBroadcast(
            context,
            c3,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid3)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
        )
        assertEquals(UpdateFailure.Install, (c3.state.value as UpdateState.Failed).failure)

        // 4. STATUS_FAILURE_STORAGE -> Failed(Install)
        val (c4, sid4) = prepareCommittedController()
        deliverInstallBroadcast(
            context,
            c4,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid4)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_STORAGE),
        )
        assertEquals(UpdateFailure.Install, (c4.state.value as UpdateState.Failed).failure)
    }

    // V-3 回归（原样拷自 verify/UPD-1-probes @ eeb2a58）
    @Test
    fun probe_installCallbacks_duplicatePendingUserActionWhileInstalling_mustNotRegressToConfirmInstall() = runBlocking {
        val apkBytes = "apk-dup-pending-while-installing".encodeToByteArray()
        val manifestJson = manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha256Hex(apkBytes), size = apkBytes.size.toLong())
        val c = createTestController(context, forwardingClient(), scope)

        server.enqueue(MockResponse.Builder().code(200).body(manifestJson).build())
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        c.checkNow()
        withTimeout(5_000) { c.state.first { it is UpdateState.Available } }
        c.startUpdate()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        val sid = TestPackageInstallerShadow.openedSessions.single().sessionId
        val confirmIntent = Intent("fake.confirm")

        deliverInstallBroadcast(
            context,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent),
        )
        c.onConfirmIntentLaunched()
        assertTrue(c.state.value is UpdateState.Installing)

        // 重复的 STATUS_PENDING_USER_ACTION 广播到达时，不应将 Installing 倒退回 ConfirmInstall
        deliverInstallBroadcast(
            context,
            c,
            Intent().putExtra(PackageInstaller.EXTRA_SESSION_ID, sid)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent),
        )
        assertTrue(
            "Duplicate STATUS_PENDING_USER_ACTION while already Installing regressed to ${c.state.value}",
            c.state.value is UpdateState.Installing,
        )
    }

    @Test
    fun manifest_declaresRequestInstallPackagesAndNonExportedReceiverWithoutIntentFilter() {
        val candidates = listOf(File("."), File("hipda"))
        val manifestFile = candidates.map { File(it, "src/main/AndroidManifest.xml") }.first { it.isFile }
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(manifestFile)
        val androidNs = "http://schemas.android.com/apk/res/android"

        val permissions = (0 until doc.getElementsByTagName("uses-permission").length)
            .map { (doc.getElementsByTagName("uses-permission").item(it) as Element).getAttributeNS(androidNs, "name") }
        assertTrue("清单必须声明 REQUEST_INSTALL_PACKAGES", "android.permission.REQUEST_INSTALL_PACKAGES" in permissions)

        val receivers = doc.getElementsByTagName("receiver")
        val updateReceiver = (0 until receivers.length)
            .map { receivers.item(it) as Element }
            .firstOrNull { it.getAttributeNS(androidNs, "name") == ".data.update.UpdateInstallReceiver" }
        assertNotNull("清单必须静态声明 UpdateInstallReceiver", updateReceiver)
        assertEquals("false", updateReceiver!!.getAttributeNS(androidNs, "exported"))
        assertEquals("UpdateInstallReceiver 不得有 intent-filter", 0, updateReceiver.getElementsByTagName("intent-filter").length)
    }

    // -------------------------------------------------------------------------
    // 验收 9：PendingIntent（显式 UpdateInstallReceiver + FLAG_MUTABLE）
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = [34])
    fun pendingIntent_api31Plus_isExplicitUpdateInstallReceiverWithFlagMutable() {
        val pi = createInstallStatusPendingIntent(context, sessionId = 42)
        val shadow = shadowOf(pi)
        assertTrue("必须是 broadcast PendingIntent", shadow.isBroadcast)
        assertEquals(UpdateInstallReceiver::class.java.name, shadow.savedIntent.component?.className)
        assertTrue("API 31+ 必须含 FLAG_MUTABLE", (shadow.flags and PendingIntent.FLAG_MUTABLE) != 0)
        assertTrue("必须含 FLAG_UPDATE_CURRENT", (shadow.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)
    }

    @Test
    @Config(sdk = [28])
    fun pendingIntent_api28_isExplicitUpdateInstallReceiverWithFlagUpdateCurrent() {
        val pi = createInstallStatusPendingIntent(context, sessionId = 42)
        val shadow = shadowOf(pi)
        assertTrue(shadow.isBroadcast)
        assertEquals(UpdateInstallReceiver::class.java.name, shadow.savedIntent.component?.className)
        assertTrue((shadow.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)
    }

    // -------------------------------------------------------------------------
    // 验收 10：无安装权限（保持同实例、不重下、篡改重验失败并删除）
    // -------------------------------------------------------------------------

    @Test
    fun installPermission_falseKeepsSameInstance_trueReusesWithoutRedownload_andTamperedFailsVerification() = runBlocking {
        val apkBytes = "permission-flow-apk".toByteArray()
        val sha = sha256Hex(apkBytes)
        val apkRequests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkRequests.incrementAndGet()
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                } else {
                    jsonResponse(manifestJsonString(versionCode = TEST_NEXT_VC, sha256 = sha, size = apkBytes.size.toLong()))
                }
        }

        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        val controller = createTestController(context, forwardingClient(), scope)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { controller.state.value is UpdateState.NeedsInstallPermission }

        val firstNeedsPerm = controller.state.value
        val cachedFile = File(updatesDir, "$TEST_NEXT_VC.apk")
        assertTrue(cachedFile.isFile)
        assertEquals(1, apkRequests.get())

        val reqCountBeforeCheckNow = server.requestCount
        controller.checkNow()
        controller.onInstallPermissionResult()
        delay(50L)
        assertEquals("NeedsInstallPermission 时 checkNow 必须 0 新请求", reqCountBeforeCheckNow, server.requestCount)
        assertSame("仍无权限时必须保持同一个 NeedsInstallPermission 实例不变", firstNeedsPerm, controller.state.value)
        assertTrue(cachedFile.isFile)
        assertTrue(TestPackageInstallerShadow.openedSessions.isEmpty())

        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        controller.onInstallPermissionResult()
        awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
        assertEquals("授权返回后不得重新下载", 1, apkRequests.get())
        assertEquals(apkBytes.toList(), TestPackageInstallerShadow.openedSessions.single().writtenBytes().toList())

        // Tamper 1 byte in cached APK while waiting for permission -> Failed(Verification) and file deleted
        TestPackageInstallerShadow.reset()
        updatesDir.listFiles().orEmpty().forEach { it.delete() }
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        val controller2 = createTestController(context, forwardingClient(), scope)
        controller2.checkNow()
        awaitCondition { controller2.state.value is UpdateState.Available }
        controller2.startUpdate()
        awaitCondition { controller2.state.value is UpdateState.NeedsInstallPermission }

        val cachedFile2 = File(updatesDir, "$TEST_NEXT_VC.apk")
        val tampered = cachedFile2.readBytes()
        tampered[0] = (tampered[0].toInt() xor 0xFF).toByte()
        cachedFile2.writeBytes(tampered)

        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        controller2.onInstallPermissionResult()
        awaitCondition { controller2.state.value is UpdateState.Failed }

        assertEquals(UpdateFailure.Verification, (controller2.state.value as UpdateState.Failed).failure)
        assertFalse("篡改缓存 APK 复验失败后必须删除文件", cachedFile2.exists())
        assertTrue("篡改复验失败不得创建安装会话", TestPackageInstallerShadow.openedSessions.isEmpty())
    }

    // -------------------------------------------------------------------------
    // R-B4 回归：NeedsInstallPermission 下 dismiss()/cancel() 与写会话期间 cancel() 必须彻底中止并 abandon
    // -------------------------------------------------------------------------

    @Test
    fun dismissAndCancelFromNeedsInstallPermission_cancelsStagingAbandonsSession_andLateCallbackStaysIdle() = runBlocking {
        val apkBytes = "rb4-needs-perm-dismiss-apk".toByteArray()
        val client = forwardingClient()

        // Case 1: dismiss() during staging write after onInstallPermissionResult()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        enqueueManifestAndApk(versionCode = TEST_NEXT_VC, apkBytes = apkBytes)
        val c1 = createTestController(context, client, scope)
        c1.checkNow()
        awaitCondition { c1.state.value is UpdateState.Available }
        c1.startUpdate()
        awaitCondition { c1.state.value is UpdateState.NeedsInstallPermission }

        val enteredWrite = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        TestPackageInstallerShadow.onWriteHook = {
            enteredWrite.countDown()
            releaseWrite.await(5, TimeUnit.SECONDS)
        }

        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        c1.onInstallPermissionResult()
        assertTrue(enteredWrite.await(5, TimeUnit.SECONDS))
        assertTrue(c1.state.value is UpdateState.NeedsInstallPermission)

        // User clicks cancel -> dismiss() must cancel in-flight work, abandon session, and move to Idle
        c1.dismiss()
        assertEquals(UpdateState.Idle, c1.state.value)
        releaseWrite.countDown()

        val s1 = TestPackageInstallerShadow.openedSessions.single()
        awaitCondition { s1.sessionClosed }
        assertFalse("NeedsInstallPermission 期间 dismiss() 后绝不得调用 commit()", s1.committed)
        assertTrue("NeedsInstallPermission 期间 dismiss() 必须 abandon 会话", s1.abandoned)
        assertTrue(s1.sessionId in TestPackageInstallerShadow.abandonedSessionIds)

        // Any late callback arriving afterwards must NOT advance Idle -> ConfirmInstall
        deliverInstallBroadcast(
            context,
            c1,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, s1.sessionId)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, Intent("late.confirm")),
        )
        assertEquals("取消后迟到的回调不得把状态从 Idle 推进到 ConfirmInstall", UpdateState.Idle, c1.state.value)

        // Case 2: dismiss() and cancel() right after commit() before broadcast arrives -> abandon + late callback ignored
        for (useCancel in listOf(false, true)) {
            TestPackageInstallerShadow.reset()
            updatesDir.listFiles().orEmpty().forEach { it.delete() }
            shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
            enqueueManifestAndApk(versionCode = TEST_NEXT_VC, apkBytes = apkBytes)
            val c2 = createTestController(context, client, scope)
            c2.checkNow()
            awaitCondition { c2.state.value is UpdateState.Available }
            c2.startUpdate()
            awaitCondition { c2.state.value is UpdateState.NeedsInstallPermission }

            shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
            c2.onInstallPermissionResult()
            awaitCondition { TestPackageInstallerShadow.openedSessions.any { it.committed } }
            val sid2 = TestPackageInstallerShadow.openedSessions.single().sessionId

            if (useCancel) c2.cancel() else c2.dismiss()
            assertEquals(UpdateState.Idle, c2.state.value)
            assertTrue("取消后必须 abandon 已建会话", sid2 in TestPackageInstallerShadow.abandonedSessionIds)

            deliverInstallBroadcast(
                context,
                c2,
                Intent(context, UpdateInstallReceiver::class.java)
                    .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid2)
                    .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                    .putExtra(Intent.EXTRA_INTENT, Intent("late.confirm")),
            )
            assertEquals("取消后迟到的回调不得推进到 ConfirmInstall", UpdateState.Idle, c2.state.value)
        }
    }

    @Test
    fun cancelDuringSessionWrite_abortsWithoutCommit_andAbandonsSession() = runBlocking {
        val apkBytes = "rb4-cancel-during-write-apk".toByteArray()
        enqueueManifestAndApk(versionCode = TEST_NEXT_VC, apkBytes = apkBytes)

        val enteredWrite = CountDownLatch(1)
        val releaseWrite = CountDownLatch(1)
        TestPackageInstallerShadow.onWriteHook = {
            enteredWrite.countDown()
            releaseWrite.await(5, TimeUnit.SECONDS)
        }

        val controller = createTestController(context, forwardingClient(), scope)
        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        assertTrue(enteredWrite.await(5, TimeUnit.SECONDS))
        assertTrue("写会话期间取消前应处于 Downloading", controller.state.value is UpdateState.Downloading)

        controller.cancel()
        assertEquals(UpdateState.Idle, controller.state.value)
        releaseWrite.countDown()

        val session = TestPackageInstallerShadow.openedSessions.single()
        awaitCondition { session.sessionClosed }
        assertFalse("写会话期间 cancel() 后绝不得调用 commit()", session.committed)
        assertTrue("写会话期间 cancel() 必须 abandon 会话", session.abandoned)
        assertTrue(session.sessionId in TestPackageInstallerShadow.abandonedSessionIds)
        assertEquals(UpdateState.Idle, controller.state.value)

        deliverInstallBroadcast(
            context,
            controller,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, session.sessionId)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, Intent("late.confirm")),
        )
        assertEquals(UpdateState.Idle, controller.state.value)
    }
}
