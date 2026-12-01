package net.jejer.hipda.data.update

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element

/**
 * UPD-1 验收 7（APK 校验与 API 28–29 签名旗标/禁回退）、验收 8（安装会话 fsync+close 顺序与异常 abandon）、
 * 验收 8b（Receiver 回调分派、不启动 Activity、sessionId 过滤、Manifest 声明）、
 * 验收 9（PendingIntent 显式组件 + FLAG_MUTABLE）、验收 10（未知来源权限与篡改重验）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class UpdateVerificationAndInstallTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private lateinit var updatesDir: File
    private val clients = mutableListOf<OkHttpClient>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        OkHttp.initialize(context)
        context.getSharedPreferences(UpdatePrefsStore.PREFS_NAME, Application.MODE_PRIVATE).edit().clear().commit()
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        updatesDir = tempFolder.newFolder("updates")
    }

    @After
    fun tearDown() {
        scope.cancel()
        clients.forEach(::closeClient)
        clients.clear()
        server.close()
    }

    private fun forwardingClient(): OkHttpClient = createForwardingClient(server).also { clients += it }

    private fun enqueueManifestAndApk(versionCode: Int = 600, apkBytes: ByteArray = "apk-body".toByteArray()): ByteArray {
        val sha = sha256Hex(apkBytes)
        server.enqueue(jsonResponse(manifestJsonString(versionCode = versionCode, sha256 = sha, size = apkBytes.size.toLong())))
        server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build())
        return apkBytes
    }

    // -------------------------------------------------------------------------
    // 验收 7：APK 校验（包名、versionCode、降级、签名集合、空签名、API 28–29 旗标与禁回退）
    // -------------------------------------------------------------------------

    @Test
    @Suppress("DEPRECATION")
    fun apkVerifier_selectsCorrectFlagsByApiLevel_andNeverFallsBackToLegacySignaturesOnApi28Plus() {
        assertEquals(PackageManager.GET_SIGNATURES.toLong(), ApkVerifier.signingQueryFlags(26))
        assertEquals(PackageManager.GET_SIGNATURES.toLong(), ApkVerifier.signingQueryFlags(27))
        assertEquals(
            (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong(),
            ApkVerifier.signingQueryFlags(28),
        )
        assertEquals(
            (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong(),
            ApkVerifier.signingQueryFlags(29),
        )
        assertEquals(
            (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES).toLong(),
            ApkVerifier.signingQueryFlags(32),
        )
        assertEquals(PackageManager.GET_SIGNING_CERTIFICATES.toLong(), ApkVerifier.signingQueryFlags(33))
        assertEquals(PackageManager.GET_SIGNING_CERTIFICATES.toLong(), ApkVerifier.signingQueryFlags(36))

        // API 28-29: bridge requires GET_SIGNATURES to populate signingInfo; ApkVerifier passes both -> succeeds
        val sig = createTestSignature(primary = true)
        val api28Bridge = FakePackageManagerBridge(
            simulatedSdkInt = 28,
            archiveVersionCode = 600,
            archiveSignatures = arrayOf(sig),
            installedSignatures = arrayOf(sig),
        )
        val dummyApk = File(updatesDir, "600.apk").apply { writeBytes("apk".toByteArray()) }
        val manifest = UpdateManifest(600, "0.6.0", TEST_APK_URL, sha256Hex("apk".toByteArray()), 3L, "notes")
        val verifier28 = ApkVerifier(TEST_PACKAGE_NAME, 503, sdkInt = 28, bridge = api28Bridge)
        assertTrue(verifier28.verify(dummyApk, manifest))

        // Critical: when signingInfo == null on API 28+ EVEN WITH legacy signatures pre-filled non-empty -> MUST FAIL!
        api28Bridge.forceNullSigningInfoWithLegacyFilled = true
        assertFalse(
            "API 28+ signingInfo == null 时即使 signatures 非空也绝不得回退，必须判失败",
            verifier28.verify(dummyApk, manifest),
        )

        // API 26-27: uses GET_SIGNATURES and legacy PackageInfo.signatures -> succeeds
        val api26Bridge = FakePackageManagerBridge(
            simulatedSdkInt = 26,
            archiveVersionCode = 600,
            archiveSignatures = arrayOf(sig),
            installedSignatures = arrayOf(sig),
        )
        assertTrue(ApkVerifier(TEST_PACKAGE_NAME, 503, sdkInt = 26, bridge = api26Bridge).verify(dummyApk, manifest))
    }

    @Test
    fun apkVerificationFailures_allFailWithVerificationAndDeleteApkFile() = runBlocking {
        val validSig = createTestSignature(primary = true)
        val otherSig = createTestSignature(primary = false)

        data class Case(val name: String, val bridge: FakePackageManagerBridge)
        val cases = listOf(
            Case("wrong packageName", FakePackageManagerBridge(archivePackageName = "com.evil.other", archiveVersionCode = 600)),
            Case("versionCode != manifest", FakePackageManagerBridge(archiveVersionCode = 601)),
            Case("versionCode <= current", FakePackageManagerBridge(archiveVersionCode = 503)),
            Case("different signers", FakePackageManagerBridge(archiveVersionCode = 600, archiveSignatures = arrayOf(otherSig), installedSignatures = arrayOf(validSig))),
            Case("empty signers", FakePackageManagerBridge(archiveVersionCode = 600, archiveSignatures = emptyArray(), installedSignatures = arrayOf(validSig))),
            Case("API 28+ null signingInfo with non-empty legacy signatures", FakePackageManagerBridge(simulatedSdkInt = 28, archiveVersionCode = 600, archiveSignatures = arrayOf(validSig), installedSignatures = arrayOf(validSig), forceNullSigningInfoWithLegacyFilled = true)),
        )

        val client = forwardingClient()
        for (case in cases) {
            enqueueManifestAndApk(versionCode = 600)
            val installer = FakeUpdateInstallerGateway(context, canInstall = true)
            val controller = createTestController(
                context,
                client,
                scope,
                updatesDir,
                installer = installer,
                bridge = case.bridge,
                currentVersionCode = 503,
                currentSdkInt = case.bridge.simulatedSdkInt,
            )
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            controller.startUpdate()
            awaitCondition { controller.state.value is UpdateState.Failed }

            assertEquals("失败类型应为 Verification (${case.name})", UpdateFailure.Verification, (controller.state.value as UpdateState.Failed).failure)
            assertTrue("校验失败后必须删除 APK 文件 (${case.name})", updatesDir.listFiles().orEmpty().isEmpty())
            assertTrue("校验失败不得创建安装会话 (${case.name})", installer.createdSessions.isEmpty())
        }
    }

    @Test
    fun apkVerification_allMatch_proceedsToInstall() = runBlocking {
        val apkBytes = enqueueManifestAndApk(versionCode = 600, apkBytes = "good-signed-apk".toByteArray())
        val sig = createTestSignature(primary = true)
        val bridge = FakePackageManagerBridge(archiveVersionCode = 600, archiveSignatures = arrayOf(sig), installedSignatures = arrayOf(sig))
        val installer = FakeUpdateInstallerGateway(context, canInstall = true)
        val controller = createTestController(context, forwardingClient(), scope, updatesDir, installer = installer, bridge = bridge)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { installer.createdSessions.any { it.committed } }

        val session = installer.createdSessions.single()
        assertEquals(apkBytes.toList(), session.writtenBytes().toList())
    }

    // -------------------------------------------------------------------------
    // 验收 8：安装会话（fsync+close 先于 commit、异常 abandon、onConfirmIntentLaunchFailed abandon）
    // -------------------------------------------------------------------------

    @Test
    fun installSession_enforcesFsyncAndCloseBeforeCommit_andAbandonsOnWriteOrCommitOrLaunchFailure() = runBlocking {
        val client = forwardingClient()

        // 1. Happy path: strict fake throws SecurityException if commit before fsync+close
        val apkBytes = enqueueManifestAndApk(versionCode = 600, apkBytes = "strict-order-apk-bytes".toByteArray())
        val okInstaller = FakeUpdateInstallerGateway(context, canInstall = true)
        val cOk = createTestController(context, client, scope, updatesDir, installer = okInstaller)
        cOk.checkNow()
        awaitCondition { cOk.state.value is UpdateState.Available }
        cOk.startUpdate()
        awaitCondition { okInstaller.createdSessions.any { it.committed } }

        val session = okInstaller.createdSessions.single()
        assertEquals(TEST_PACKAGE_NAME to apkBytes.size.toLong(), okInstaller.createParams.single())
        assertEquals(apkBytes.toList(), session.writtenBytes().toList())
        assertEquals(
            listOf("openWrite:base.apk:0:${apkBytes.size}", "fsync", "streamClose", "commit", "sessionClose"),
            session.events.toList(),
        )

        // 2. Write throws IOException -> abandon() + Failed(Install)
        updatesDir.listFiles().orEmpty().forEach { it.delete() }
        enqueueManifestAndApk(versionCode = 600)
        val writeFailInstaller = FakeUpdateInstallerGateway(context, canInstall = true, throwOnWrite = IOException("disk full"))
        val cWriteFail = createTestController(context, client, scope, updatesDir, installer = writeFailInstaller)
        cWriteFail.checkNow()
        awaitCondition { cWriteFail.state.value is UpdateState.Available }
        cWriteFail.startUpdate()
        awaitCondition { cWriteFail.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Install, (cWriteFail.state.value as UpdateState.Failed).failure)
        assertTrue(writeFailInstaller.createdSessions.single().abandoned)

        // 3. Commit throws RuntimeException -> abandon() + Failed(Install)
        updatesDir.listFiles().orEmpty().forEach { it.delete() }
        enqueueManifestAndApk(versionCode = 600)
        val commitFailInstaller = FakeUpdateInstallerGateway(context, canInstall = true, throwOnCommit = IllegalStateException("commit failed"))
        val cCommitFail = createTestController(context, client, scope, updatesDir, installer = commitFailInstaller)
        cCommitFail.checkNow()
        awaitCondition { cCommitFail.state.value is UpdateState.Available }
        cCommitFail.startUpdate()
        awaitCondition { cCommitFail.state.value is UpdateState.Failed }
        assertEquals(UpdateFailure.Install, (cCommitFail.state.value as UpdateState.Failed).failure)
        assertTrue(commitFailInstaller.createdSessions.single().abandoned)

        // 4. onConfirmIntentLaunchFailed() -> abandonSession() + Failed(Install)
        val sessionId = session.sessionId
        val receiver = UpdateInstallReceiver { cOk }
        val confirmActivityIntent = Intent("android.content.pm.action.CONFIRM_INSTALL")
        receiver.onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmActivityIntent),
        )
        assertTrue(cOk.state.value is UpdateState.ConfirmInstall)
        cOk.onConfirmIntentLaunchFailed()
        assertEquals(UpdateFailure.Install, (cOk.state.value as UpdateState.Failed).failure)
        assertTrue("onConfirmIntentLaunchFailed 必须 abandon 会话", sessionId in okInstaller.abandonedSessionIds)
    }

    // -------------------------------------------------------------------------
    // 验收 8b：安装回调分派、Receiver 不启动 Activity、sessionId 过滤、Manifest 检查
    // -------------------------------------------------------------------------

    @Test
    fun installCallback_dispatchesAllStatuses_neverStartsActivity_andIgnoresWrongSessionId() = runBlocking {
        val client = forwardingClient()

        suspend fun prepareCommittedController(): Pair<DefaultUpdateController, Int> {
            updatesDir.listFiles().orEmpty().forEach { it.delete() }
            enqueueManifestAndApk(versionCode = 600)
            val installer = FakeUpdateInstallerGateway(context, canInstall = true)
            val controller = createTestController(context, client, scope, updatesDir, installer = installer)
            controller.checkNow()
            awaitCondition { controller.state.value is UpdateState.Available }
            controller.startUpdate()
            awaitCondition { installer.createdSessions.any { it.committed } }
            return controller to installer.createdSessions.single().sessionId
        }

        // 1. STATUS_PENDING_USER_ACTION -> ConfirmInstall, 0 startActivity; mismatched sessionId ignored; onConfirmIntentLaunched -> Installing; STATUS_SUCCESS -> unchanged
        val (c1, sid1) = prepareCommittedController()
        val receiver1 = UpdateInstallReceiver { c1 }
        val confirmIntent = Intent("android.content.pm.action.CONFIRM_INSTALL")
        receiver1.onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid1)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                .putExtra(Intent.EXTRA_INTENT, confirmIntent),
        )
        val confirmState = c1.state.value as UpdateState.ConfirmInstall
        assertSame(confirmIntent, confirmState.confirmIntent)
        assertNull("Receiver 绝不得自己调用 startActivity", shadowOf(context).nextStartedActivity)

        // Wrong sessionId broadcast must be ignored
        receiver1.onReceive(
            context,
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

        receiver1.onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid1)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS),
        )
        assertSame("STATUS_SUCCESS 状态保持不变", installingState, c1.state.value)

        // 2. STATUS_FAILURE_ABORTED -> Idle
        val (c2, sid2) = prepareCommittedController()
        UpdateInstallReceiver { c2 }.onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid2)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED),
        )
        assertEquals(UpdateState.Idle, c2.state.value)

        // 3. STATUS_FAILURE -> Failed(Install)
        val (c3, sid3) = prepareCommittedController()
        UpdateInstallReceiver { c3 }.onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid3)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
        )
        assertEquals(UpdateFailure.Install, (c3.state.value as UpdateState.Failed).failure)

        // 4. STATUS_FAILURE_STORAGE -> Failed(Install)
        val (c4, sid4) = prepareCommittedController()
        UpdateInstallReceiver { c4 }.onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid4)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_STORAGE),
        )
        assertEquals(UpdateFailure.Install, (c4.state.value as UpdateState.Failed).failure)

        // Default no-arg constructor safely no-ops when Application is not Hilt-backed
        UpdateInstallReceiver().onReceive(
            context,
            Intent(context, UpdateInstallReceiver::class.java)
                .putExtra(PackageInstaller.EXTRA_SESSION_ID, sid4)
                .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE),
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
        val pi = AndroidUpdateInstallerGateway.createInstallStatusPendingIntent(context, sessionId = 42)
        val shadow = shadowOf(pi)
        assertTrue("必须是 broadcast PendingIntent", shadow.isBroadcast)
        assertEquals(UpdateInstallReceiver::class.java.name, shadow.savedIntent.component?.className)
        assertTrue("API 31+ 必须含 FLAG_MUTABLE", (shadow.flags and PendingIntent.FLAG_MUTABLE) != 0)
        assertTrue("必须含 FLAG_UPDATE_CURRENT", (shadow.flags and PendingIntent.FLAG_UPDATE_CURRENT) != 0)
    }

    @Test
    @Config(sdk = [28])
    fun pendingIntent_api28_isExplicitUpdateInstallReceiverWithFlagUpdateCurrent() {
        val pi = AndroidUpdateInstallerGateway.createInstallStatusPendingIntent(context, sessionId = 42)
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
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith(".apk")) {
                    apkRequests.incrementAndGet()
                    MockResponse.Builder().code(200).body(Buffer().write(apkBytes)).build()
                } else {
                    jsonResponse(manifestJsonString(versionCode = 600, sha256 = sha, size = apkBytes.size.toLong()))
                }
        }

        val installer = FakeUpdateInstallerGateway(context, canInstall = false)
        val controller = createTestController(context, forwardingClient(), scope, updatesDir, installer = installer)

        controller.checkNow()
        awaitCondition { controller.state.value is UpdateState.Available }
        controller.startUpdate()
        awaitCondition { controller.state.value is UpdateState.NeedsInstallPermission }

        val firstNeedsPerm = controller.state.value
        val cachedFile = File(updatesDir, "600.apk")
        assertTrue(cachedFile.isFile)
        assertEquals(1, apkRequests.get())

        // Still false -> MUST keep exact same state instance, keep file, 0 sessions; checkNow() ignored
        val reqCountBeforeCheckNow = server.requestCount
        controller.checkNow()
        controller.onInstallPermissionResult()
        delay(50L)
        assertEquals("NeedsInstallPermission 时 checkNow 必须 0 新请求", reqCountBeforeCheckNow, server.requestCount)
        assertSame("仍无权限时必须保持同一个 NeedsInstallPermission 实例不变", firstNeedsPerm, controller.state.value)
        assertTrue(cachedFile.isFile)
        assertTrue(installer.createdSessions.isEmpty())

        // Flip to true -> NO new download request, proceeds directly to install
        installer.canInstall = true
        controller.onInstallPermissionResult()
        awaitCondition { installer.createdSessions.any { it.committed } }
        assertEquals("授权返回后不得重新下载", 1, apkRequests.get())
        assertEquals(apkBytes.toList(), installer.createdSessions.single().writtenBytes().toList())

        // Tamper 1 byte in cached APK while waiting for permission -> Failed(Verification) and file deleted
        updatesDir.listFiles().orEmpty().forEach { it.delete() }
        val installer2 = FakeUpdateInstallerGateway(context, canInstall = false)
        val controller2 = createTestController(context, forwardingClient(), scope, updatesDir, installer = installer2)
        controller2.checkNow()
        awaitCondition { controller2.state.value is UpdateState.Available }
        controller2.startUpdate()
        awaitCondition { controller2.state.value is UpdateState.NeedsInstallPermission }

        val cachedFile2 = File(updatesDir, "600.apk")
        val tampered = cachedFile2.readBytes()
        tampered[0] = (tampered[0].toInt() xor 0xFF).toByte()
        cachedFile2.writeBytes(tampered)

        installer2.canInstall = true
        controller2.onInstallPermissionResult()
        awaitCondition { controller2.state.value is UpdateState.Failed }

        assertEquals(UpdateFailure.Verification, (controller2.state.value as UpdateState.Failed).failure)
        assertFalse("篡改缓存 APK 复验失败后必须删除文件", cachedFile2.exists())
        assertTrue("篡改复验失败不得创建安装会话", installer2.createdSessions.isEmpty())
    }
}
