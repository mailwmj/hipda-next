package net.jejer.hipda.data.update

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Build
import dagger.hilt.internal.GeneratedComponentManager
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import net.jejer.hipda.BuildConfig
import net.jejer.hipda.di.UpdateModule
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okio.ByteString.Companion.toByteString
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.ClassName
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Resetter
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowApplicationPackageManager
import org.robolectric.shadows.ShadowPackageInstaller
import org.robolectric.shadows.ShadowPackageParser
import org.robolectric.util.ReflectionHelpers

internal const val TEST_PACKAGE_NAME: String = "net.jejer.hipda.next"
internal val TEST_CURRENT_VC: Int = BuildConfig.VERSION_CODE
internal val TEST_OLDER_VC: Int = TEST_CURRENT_VC - 1
internal val TEST_NEXT_VC: Int = TEST_CURRENT_VC + 1
internal val TEST_NEXT_VC_2: Int = TEST_CURRENT_VC + 2
internal val TEST_NEXT_VC_3: Int = TEST_CURRENT_VC + 3
internal const val TEST_APK_URL: String = "https://github.com/mailwmj/hipda-next/releases/download/v0.6.0/hipda-next-v0.6.0.apk"

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toByteString().hex()

internal fun updatesDirFor(context: Context): File =
    File(context.cacheDir, DefaultUpdateController.UPDATES_DIR_NAME)

internal fun manifestJsonString(
    versionCode: Int = TEST_NEXT_VC,
    versionName: String = "0.6.0",
    apkUrl: String = TEST_APK_URL,
    sha256: String = sha256Hex("fake-apk-bytes".toByteArray()),
    size: Long = "fake-apk-bytes".toByteArray().size.toLong(),
    minSdk: Int? = 26,
    notes: String = "+ 更新说明",
    extraFieldJson: String = "",
): String = buildString {
    append("{")
    append("\"versionCode\":$versionCode,")
    append("\"versionName\":\"$versionName\",")
    append("\"apkUrl\":\"$apkUrl\",")
    append("\"sha256\":\"$sha256\",")
    append("\"size\":$size,")
    if (minSdk != null) append("\"minSdk\":$minSdk,")
    if (extraFieldJson.isNotEmpty()) append("$extraFieldJson,")
    append("\"notes\":\"$notes\"")
    append("}")
}

internal fun jsonResponse(body: String, code: Int = 200): MockResponse =
    MockResponse.Builder()
        .code(code)
        .addHeader("Content-Type", "application/json")
        .body(body)
        .build()

internal fun redirectResponse(location: String, code: Int = 302): MockResponse =
    MockResponse.Builder()
        .code(code)
        .addHeader("Location", location)
        .build()

/**
 * Test-only forwarding interceptor per UPD-1 spec #4:
 * Rewrites any request that survives production URL validation onto the local [MockWebServer]
 * while preserving original scheme/host/port in headers and passing through status, Location,
 * and streaming response body untouched.
 */
internal fun createForwardingClient(
    server: MockWebServer,
    recordedOrigins: MutableList<String> = CopyOnWriteArrayList(),
): OkHttpClient {
    val serverBase = server.url("/")
    val forwarder = Interceptor { chain ->
        val orig = chain.request()
        recordedOrigins += "${orig.url.scheme}://${orig.url.host}:${orig.url.port}${orig.url.encodedPath}"
        val rewrittenUrl = orig.url.newBuilder()
            .scheme(serverBase.scheme)
            .host(serverBase.host)
            .port(serverBase.port)
            .build()
        val forwarded = orig.newBuilder()
            .url(rewrittenUrl)
            .header("X-Orig-Scheme", orig.url.scheme)
            .header("X-Orig-Host", orig.url.host)
            .header("X-Orig-Port", orig.url.port.toString())
            .build()
        chain.proceed(forwarded)
    }
    return UpdateModule.provideUpdateOkHttpClient()
        .newBuilder()
        .addInterceptor(forwarder)
        .build()
}

internal fun closeClient(client: OkHttpClient) {
    client.dispatcher.cancelAll()
    client.dispatcher.executorService.shutdownNow()
    client.connectionPool.evictAll()
}

internal fun createTestSignature(primary: Boolean = true): Signature {
    val certBase64 = if (primary) TEST_CERT_1_B64 else TEST_CERT_2_B64
    return Signature(java.util.Base64.getDecoder().decode(certBase64))
}

private const val TEST_CERT_1_B64 =
    "MIIBQTCB6KADAgECAgkAssiLYVjiscgwCgYIKoZIzj0EAwMwFDESMBAGA1UEAxMJVGVzdENlcnQxMCAXDTI2MTIwMTAxMDgxN1oYDzIxMjYxMTA3MDEwODE3WjAUMRIwEAYDVQQDEwlUZXN0Q2VydDEwWTATBgcqhkjOPQIBBggqhkjOPQMBBwNCAAQaqNxbhRhTl2+9o+KbATtR+TOu643N/BBKBKXhjllUu4M4ERAedG+wCCfbYeF9mIohm8XBAW1OvnxI1sZvlJAdoyEwHzAdBgNVHQ4EFgQUxiidMm+tEYrYv6fUrvR08LcnGWAwCgYIKoZIzj0EAwMDSAAwRQIhAPhG7rHocJ6TD1lcNrHNVbhVHzG89CuF9XbIz+LCwkxdAiATbyuEVj+atqhduMQMYSFxXOgev/4mZk1bUkHa2RdrKw=="

private const val TEST_CERT_2_B64 =
    "MIIBPzCB56ADAgECAgg8ANsRkiMp/jAKBggqhkjOPQQDAzAUMRIwEAYDVQQDEwlUZXN0Q2VydDIwIBcNMjYxMjAxMDEwODE4WhgPMjEyNjExMDcwMTA4MThaMBQxEjAQBgNVBAMTCVRlc3RDZXJ0MjBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABBA0ltBOXWSXldU50DuRCZs9Pm8Vxen+aw8QTo/p3goN6t0YvwC5YQdAdKObAmy+Aorg+U+KyGCLQYgTJOtCFpGjITAfMB0GA1UdDgQWBBRUp+nS3p6WnV2RjB2eumChfO/XXzAKBggqhkjOPQQDAwNHADBEAiBDc8o3FnMraVX4VKPF/YT4sFaADGwroRN7boyP6lA/vwIgfTv9dUsOJedg0RLxnx0LT3/WTalOm6PlJtAW/qeoOVk="

internal fun createTestSigningInfo(vararg signatures: Signature): SigningInfo =
    SigningInfo().apply {
        shadowOf(this).setSignatures(arrayOf(*signatures))
    }

internal fun createTestPackageInfo(
    packageName: String = TEST_PACKAGE_NAME,
    longVersionCode: Long = TEST_NEXT_VC.toLong(),
    signingInfo: SigningInfo? = null,
    legacySignatures: Array<Signature>? = null,
): PackageInfo = PackageInfo().apply {
    this.packageName = packageName
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        this.longVersionCode = longVersionCode
        this.signingInfo = signingInfo
    }
    @Suppress("DEPRECATION")
    this.versionCode = longVersionCode.toInt()
    @Suppress("DEPRECATION")
    this.signatures = legacySignatures
}

/**
 * Minimal Hilt-compatible Application test double so the real no-arg `@AndroidEntryPoint`
 * [UpdateInstallReceiver] can be exercised end-to-end without any test hook in production code.
 */
internal class FakeHiltUpdateApplication(
    base: Context,
    private val controller: DefaultUpdateController,
) : Application(), GeneratedComponentManager<Any> {
    init {
        attachBaseContext(base)
    }

    override fun getApplicationContext(): Context = this

    override fun generatedComponent(): Any = UpdateInstallReceiver_GeneratedInjector { receiver ->
        receiver.controller = controller
    }
}

internal fun deliverInstallBroadcast(
    base: Context,
    controller: DefaultUpdateController,
    intent: Intent,
): FakeHiltUpdateApplication {
    val hiltApp = FakeHiltUpdateApplication(base, controller)
    UpdateInstallReceiver().onReceive(hiltApp, intent)
    return hiltApp
}

/**
 * Robolectric shadow for [android.app.ApplicationPackageManager] that records exact PackageInfo
 * flags across all API levels (including API 33+ [PackageManager.PackageInfoFlags]) and models
 * the AOSP API 28–29 bug where omitting [PackageManager.GET_SIGNATURES] causes [PackageInfo.signingInfo]
 * to be null even while legacy [PackageInfo.signatures] is populated.
 */
@Implements(className = "android.app.ApplicationPackageManager")
class TestPackageManagerShadow : ShadowApplicationPackageManager() {

    @Implementation
    override fun getPackageArchiveInfo(archiveFilePath: String, flags: Int): PackageInfo? =
        resolveArchiveInfo(flags.toLong())

    @Implementation(minSdk = 33)
    protected fun getPackageArchiveInfo(
        archiveFilePath: String,
        @ClassName("android.content.pm.PackageManager\$PackageInfoFlags") flags: Any,
    ): PackageInfo? = resolveArchiveInfo((flags as PackageManager.PackageInfoFlags).value)

    @Implementation
    override fun getPackageInfo(packageName: String, flags: Int): PackageInfo? =
        resolveInstalledInfo(packageName, flags.toLong()) { super.getPackageInfo(packageName, flags) }

    @Implementation(minSdk = 33)
    override fun getPackageInfo(
        packageName: String,
        @ClassName("android.content.pm.PackageManager\$PackageInfoFlags") flags: Any,
    ): PackageInfo? = resolveInstalledInfo(
        packageName,
        (flags as PackageManager.PackageInfoFlags).value,
    ) { super.getPackageInfo(packageName, flags) }

    companion object {
        @Volatile var archivePackageName: String = TEST_PACKAGE_NAME
        @Volatile var archiveLongVersionCode: Long = TEST_NEXT_VC.toLong()
        @Volatile var archiveSignatures: Array<Signature> = arrayOf(createTestSignature(primary = true))
        @Volatile var installedSignatures: Array<Signature> = arrayOf(createTestSignature(primary = true))
        @Volatile var forceNullSigningInfoWithLegacyFilled: Boolean = false
        @Volatile var returnNullArchive: Boolean = false
        val archiveFlagsSeen = CopyOnWriteArrayList<Long>()
        val installedFlagsSeen = CopyOnWriteArrayList<Long>()

        @JvmStatic
        @Resetter
        fun resetShadowState() = reset()

        fun reset() {
            archivePackageName = TEST_PACKAGE_NAME
            archiveLongVersionCode = TEST_NEXT_VC.toLong()
            archiveSignatures = arrayOf(createTestSignature(primary = true))
            installedSignatures = arrayOf(createTestSignature(primary = true))
            forceNullSigningInfoWithLegacyFilled = false
            returnNullArchive = false
            archiveFlagsSeen.clear()
            installedFlagsSeen.clear()
        }

        internal fun resolveArchiveInfo(flags: Long): PackageInfo? {
            archiveFlagsSeen += flags
            if (returnNullArchive) return null
            return buildPackageInfo(archivePackageName, archiveLongVersionCode, archiveSignatures, flags, isArchive = true)
        }

        private inline fun resolveInstalledInfo(
            packageName: String,
            flags: Long,
            fallback: () -> PackageInfo?,
        ): PackageInfo? {
            if (packageName != TEST_PACKAGE_NAME) return fallback()
            installedFlagsSeen += flags
            return buildPackageInfo(packageName, TEST_CURRENT_VC.toLong(), installedSignatures, flags, isArchive = false)
        }

        @Suppress("DEPRECATION")
        private fun buildPackageInfo(
            pkg: String,
            vc: Long,
            sigs: Array<Signature>,
            flags: Long,
            isArchive: Boolean,
        ): PackageInfo {
            val sdkInt = Build.VERSION.SDK_INT
            val hasGetSignatures = (flags and PackageManager.GET_SIGNATURES.toLong()) != 0L
            val hasGetSigningCerts = (flags and PackageManager.GET_SIGNING_CERTIFICATES.toLong()) != 0L
            val aosp2829BugTriggered = isArchive && sdkInt in 28..29 && !hasGetSignatures

            val signingInfo: SigningInfo? = when {
                sdkInt < Build.VERSION_CODES.P -> null
                forceNullSigningInfoWithLegacyFilled && isArchive -> null
                aosp2829BugTriggered -> null
                !hasGetSigningCerts -> null
                sigs.isEmpty() -> SigningInfo()
                else -> createTestSigningInfo(*sigs)
            }
            val legacySigs: Array<Signature>? = when {
                forceNullSigningInfoWithLegacyFilled && isArchive -> sigs.takeIf { it.isNotEmpty() }
                aosp2829BugTriggered -> sigs.takeIf { it.isNotEmpty() }
                hasGetSignatures -> sigs
                else -> null
            }
            return createTestPackageInfo(
                packageName = pkg,
                longVersionCode = vc,
                signingInfo = signingInfo,
                legacySignatures = legacySigs,
            )
        }
    }
}

/**
 * Robolectric 4.18.1's [org.robolectric.shadows.ShadowPackageManager] only shadows the legacy
 * `getPackageArchiveInfo(String, int)` overload; on API 33+, `PackageManager.getPackageArchiveInfo(String, PackageInfoFlags)`
 * runs real AOSP bytecode delegating into `PackageParser`. Shadowing `PackageParser` on API 33+
 * routes synthetic APK archive files directly into [TestPackageManagerShadow.resolveArchiveInfo]
 * without any test hook in production code.
 */
@Implements(className = "android.content.pm.PackageParser", isInAndroidSdk = false)
class TestPackageParserShadow : ShadowPackageParser() {

    @Implementation(minSdk = 33)
    protected fun parsePackage(packageFile: File, flags: Int, useCaches: Boolean): Any =
        ReflectionHelpers.callConstructor(
            Class.forName("android.content.pm.PackageParser\$Package"),
            ReflectionHelpers.ClassParameter.from(String::class.java, TestPackageManagerShadow.archivePackageName),
        )

    companion object {
        @JvmStatic
        @Implementation(minSdk = 33)
        fun collectCertificates(
            @ClassName("android.content.pm.PackageParser\$Package") pkg: Any,
            skipVerify: Boolean,
        ) {
            // No-op for synthetic archive test files
        }

        @JvmStatic
        @Implementation(minSdk = 33)
        fun generatePackageInfo(
            @ClassName("android.content.pm.PackageParser\$Package") p: Any,
            gids: IntArray?,
            flags: Int,
            firstInstallTime: Long,
            lastUpdateTime: Long,
            grantedPermissions: Set<String>?,
            @ClassName("android.content.pm.pkg.FrameworkPackageUserState") state: Any,
        ): PackageInfo? {
            @Suppress("DEPRECATION")
            val signingBits = flags and (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_SIGNATURES)
            return TestPackageManagerShadow.resolveArchiveInfo(signingBits.toLong())
        }
    }
}

data class RecordedSessionParams(
    val mode: Int,
    val appPackageName: String?,
    val sizeBytes: Long,
)

@Implements(PackageInstaller::class)
class TestPackageInstallerShadow : ShadowPackageInstaller() {

    @Implementation
    override fun createSession(params: PackageInstaller.SessionParams): Int = synchronized(installerLock) {
        val sid = super.createSession(params)
        createParams += RecordedSessionParams(
            mode = ReflectionHelpers.getField(params, "mode"),
            appPackageName = ReflectionHelpers.getField(params, "appPackageName"),
            sizeBytes = ReflectionHelpers.getField(params, "sizeBytes"),
        )
        sid
    }

    @Implementation
    override fun openSession(sessionId: Int): PackageInstaller.Session = synchronized(installerLock) {
        val session = super.openSession(sessionId)
        val shadow = Shadow.extract<TestPackageInstallerSessionShadow>(session)
        shadow.sessionId = sessionId
        if (openedSessions.none { it === shadow }) {
            openedSessions += shadow
        }
        session
    }

    @Implementation
    override fun abandonSession(sessionId: Int) = synchronized(installerLock) {
        abandonedSessionIds += sessionId
        openedSessions.firstOrNull { it.sessionId == sessionId }?.abandoned = true
        super.abandonSession(sessionId)
    }

    @Implementation
    override fun getMySessions(): List<PackageInstaller.SessionInfo> = synchronized(installerLock) {
        ArrayList(super.getMySessions())
    }

    companion object {
        private val installerLock = Any()
        val openedSessions = CopyOnWriteArrayList<TestPackageInstallerSessionShadow>()
        val abandonedSessionIds = CopyOnWriteArrayList<Int>()
        val createParams = CopyOnWriteArrayList<RecordedSessionParams>()
        @Volatile var throwOnWrite: Throwable? = null
        @Volatile var throwOnCommit: Throwable? = null
        @Volatile var onWriteHook: ((Int) -> Unit)? = null
        @Volatile var onCommitHook: ((Int, IntentSender) -> Unit)? = null

        @JvmStatic
        @Resetter
        fun resetShadowState() = reset()

        fun reset() {
            openedSessions.clear()
            abandonedSessionIds.clear()
            createParams.clear()
            throwOnWrite = null
            throwOnCommit = null
            onWriteHook = null
            onCommitHook = null
        }
    }
}

@Implements(PackageInstaller.Session::class)
class TestPackageInstallerSessionShadow : ShadowPackageInstaller.ShadowSession() {
    @Volatile var sessionId: Int = -1
    val events = CopyOnWriteArrayList<String>()
    private val buffer = ByteArrayOutputStream()
    private var openStream: OutputStream? = null
    @Volatile var streamFsynced: Boolean = false
    @Volatile var streamClosed: Boolean = false
    @Volatile var committed: Boolean = false
    @Volatile var abandoned: Boolean = false
    @Volatile var sessionClosed: Boolean = false
    @Volatile var committedStatusReceiver: IntentSender? = null

    fun writtenBytes(): ByteArray = buffer.toByteArray()

    @Implementation
    override fun openWrite(name: String, offsetBytes: Long, lengthBytes: Long): OutputStream {
        events += "openWrite:$name:$offsetBytes:$lengthBytes"
        val stream = object : OutputStream() {
            override fun write(b: Int) {
                TestPackageInstallerShadow.onWriteHook?.invoke(sessionId)
                TestPackageInstallerShadow.throwOnWrite?.let { throw it }
                buffer.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                TestPackageInstallerShadow.onWriteHook?.invoke(sessionId)
                TestPackageInstallerShadow.throwOnWrite?.let { throw it }
                buffer.write(b, off, len)
            }

            override fun close() {
                if (!streamClosed) {
                    streamClosed = true
                    events += "streamClose"
                }
            }
        }
        openStream = stream
        return stream
    }

    @Implementation
    override fun fsync(out: OutputStream) {
        if (out !== openStream) throw IllegalArgumentException("fsync called with unknown stream")
        if (streamClosed) throw IllegalStateException("fsync called after stream closed")
        streamFsynced = true
        events += "fsync"
    }

    @Implementation
    override fun commit(statusReceiver: IntentSender) {
        if (!streamFsynced || !streamClosed) {
            throw SecurityException("PackageInstaller requires fsync + close before commit")
        }
        events += "commit"
        TestPackageInstallerShadow.throwOnCommit?.let { throw it }
        committedStatusReceiver = statusReceiver
        committed = true
        TestPackageInstallerShadow.onCommitHook?.invoke(sessionId, statusReceiver)
    }

    @Implementation
    override fun abandon() {
        abandoned = true
        events += "abandon"
        super.abandon()
    }

    @Implementation
    override fun close() {
        sessionClosed = true
        events += "sessionClose"
        super.close()
    }
}

internal fun createTestController(
    context: Context,
    httpClient: OkHttpClient,
    scope: CoroutineScope,
    clockMs: AtomicLong = AtomicLong(1_000_000L),
): DefaultUpdateController = DefaultUpdateController(
    context = context,
    httpClient = httpClient,
    clockMs = { clockMs.get() },
    scope = scope,
)

internal suspend fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!predicate()) {
            delay(10L)
        }
    }
}
