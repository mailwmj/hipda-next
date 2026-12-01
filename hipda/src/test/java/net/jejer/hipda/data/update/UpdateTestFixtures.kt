package net.jejer.hipda.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.CookieJar
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

internal const val TEST_PACKAGE_NAME: String = "net.jejer.hipda.next"
internal const val TEST_APK_URL: String = "https://github.com/mailwmj/hipda-next/releases/download/v0.6.0/hipda-next-v0.6.0.apk"

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()

internal fun manifestJsonString(
    versionCode: Int = 600,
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
    return OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .addInterceptor(UpdateUserAgentInterceptor())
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
        org.robolectric.Shadows.shadowOf(this).setSignatures(arrayOf(*signatures))
    }

internal fun createTestPackageInfo(
    packageName: String = TEST_PACKAGE_NAME,
    versionCode: Int = 600,
    signingInfo: SigningInfo? = null,
    legacySignatures: Array<Signature>? = null,
): PackageInfo = PackageInfo().apply {
    this.packageName = packageName
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        this.longVersionCode = versionCode.toLong()
        this.signingInfo = signingInfo
    }
    @Suppress("DEPRECATION")
    this.versionCode = versionCode
    @Suppress("DEPRECATION")
    this.signatures = legacySignatures
}

/**
 * Fake [PackageManagerBridge] that accurately models the AOSP API 28–29 bug:
 * when [simulatedSdkInt] is 28 or 29 and [PackageManager.GET_SIGNATURES] is omitted,
 * [PackageInfo.signingInfo] is null even though legacy [PackageInfo.signatures] is pre-filled.
 */
internal class FakePackageManagerBridge(
    var simulatedSdkInt: Int = Build.VERSION.SDK_INT,
    var archivePackageName: String = TEST_PACKAGE_NAME,
    var archiveVersionCode: Int = 600,
    var archiveSignatures: Array<Signature> = arrayOf(createTestSignature(primary = true)),
    var installedSignatures: Array<Signature> = arrayOf(createTestSignature(primary = true)),
    var forceNullSigningInfoWithLegacyFilled: Boolean = false,
    var returnNullArchive: Boolean = false,
) : PackageManagerBridge {
    val archiveFlagsSeen = CopyOnWriteArrayList<Long>()
    val installedFlagsSeen = CopyOnWriteArrayList<Long>()

    override fun getPackageArchiveInfo(apkPath: String, flags: Long): PackageInfo? {
        archiveFlagsSeen += flags
        if (returnNullArchive) return null
        return buildPackageInfo(archivePackageName, archiveVersionCode, archiveSignatures, flags, isArchive = true)
    }

    override fun getInstalledPackageInfo(packageName: String, flags: Long): PackageInfo? {
        installedFlagsSeen += flags
        return buildPackageInfo(packageName, 503, installedSignatures, flags, isArchive = false)
    }

    @Suppress("DEPRECATION")
    private fun buildPackageInfo(
        pkg: String,
        vc: Int,
        sigs: Array<Signature>,
        flags: Long,
        isArchive: Boolean,
    ): PackageInfo {
        val hasGetSignatures = (flags and PackageManager.GET_SIGNATURES.toLong()) != 0L
        val hasGetSigningCerts = (flags and PackageManager.GET_SIGNING_CERTIFICATES.toLong()) != 0L
        val aosp2829BugTriggered = isArchive && simulatedSdkInt in 28..29 && !hasGetSignatures

        val signingInfo: SigningInfo? = when {
            simulatedSdkInt < Build.VERSION_CODES.P -> null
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
            versionCode = vc,
            signingInfo = signingInfo,
            legacySignatures = legacySigs,
        )
    }
}

internal class StrictFakeUpdateInstallSession(
    val sessionId: Int,
    private val throwOnWrite: Throwable? = null,
    private val throwOnCommit: Throwable? = null,
    private val onCommitHook: ((Int, IntentSender) -> Unit)? = null,
) : UpdateInstallSession {
    val events = CopyOnWriteArrayList<String>()
    private val buffer = ByteArrayOutputStream()
    private var openStream: OutputStream? = null
    @Volatile var streamFsynced: Boolean = false
    @Volatile var streamClosed: Boolean = false
    @Volatile var committed: Boolean = false
    @Volatile var abandoned: Boolean = false
    @Volatile var sessionClosed: Boolean = false

    fun writtenBytes(): ByteArray = buffer.toByteArray()

    override fun openWrite(name: String, offsetBytes: Long, lengthBytes: Long): OutputStream {
        events += "openWrite:$name:$offsetBytes:$lengthBytes"
        val stream = object : OutputStream() {
            override fun write(b: Int) {
                throwOnWrite?.let { throw it }
                buffer.write(b)
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                throwOnWrite?.let { throw it }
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

    override fun fsync(out: OutputStream) {
        if (out !== openStream) throw IllegalArgumentException("fsync called with unknown stream")
        if (streamClosed) throw IllegalStateException("fsync called after stream closed")
        streamFsynced = true
        events += "fsync"
    }

    override fun commit(statusReceiver: IntentSender) {
        if (!streamFsynced || !streamClosed) {
            throw SecurityException("PackageInstaller requires fsync + close before commit")
        }
        events += "commit"
        throwOnCommit?.let { throw it }
        committed = true
        onCommitHook?.invoke(sessionId, statusReceiver)
    }

    override fun abandon() {
        abandoned = true
        events += "abandon"
    }

    override fun close() {
        sessionClosed = true
        events += "sessionClose"
    }
}

internal class FakeUpdateInstallerGateway(
    private val context: Context,
    @Volatile var canInstall: Boolean = true,
    var initialUncommittedSessions: List<Int> = emptyList(),
    var throwOnWrite: Throwable? = null,
    var throwOnCommit: Throwable? = null,
    var onCommitHook: ((Int, IntentSender) -> Unit)? = null,
) : UpdateInstallerGateway {
    private val nextSessionId = AtomicInteger(100)
    val createdSessions = CopyOnWriteArrayList<StrictFakeUpdateInstallSession>()
    val abandonedSessionIds = CopyOnWriteArrayList<Int>()
    val createParams = CopyOnWriteArrayList<Pair<String, Long>>()

    override fun canRequestPackageInstalls(): Boolean = canInstall

    override fun createSession(packageName: String, sizeBytes: Long): Int {
        createParams += packageName to sizeBytes
        return nextSessionId.incrementAndGet()
    }

    override fun openSession(sessionId: Int): UpdateInstallSession =
        StrictFakeUpdateInstallSession(
            sessionId = sessionId,
            throwOnWrite = throwOnWrite,
            throwOnCommit = throwOnCommit,
            onCommitHook = onCommitHook,
        ).also { createdSessions += it }

    override fun abandonSession(sessionId: Int) {
        abandonedSessionIds += sessionId
        createdSessions.firstOrNull { it.sessionId == sessionId }?.abandon()
    }

    override fun uncommittedSessionIds(): List<Int> = initialUncommittedSessions

    override fun createStatusIntentSender(sessionId: Int): IntentSender =
        PendingIntent.getBroadcast(
            context,
            sessionId,
            Intent(context, UpdateInstallReceiver::class.java),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            },
        ).intentSender
}

internal fun createTestController(
    context: Context,
    httpClient: OkHttpClient,
    scope: CoroutineScope,
    updatesDir: File,
    installer: UpdateInstallerGateway = FakeUpdateInstallerGateway(context),
    bridge: PackageManagerBridge = FakePackageManagerBridge(),
    currentVersionCode: Int = 503,
    currentSdkInt: Int = 34,
    clockMs: AtomicLong = AtomicLong(1_000_000L),
): DefaultUpdateController = DefaultUpdateController(
    httpClient = httpClient,
    prefsStore = UpdatePrefsStore(context, Dispatchers.IO),
    apkVerifier = ApkVerifier(
        packageName = TEST_PACKAGE_NAME,
        currentVersionCode = currentVersionCode,
        sdkInt = currentSdkInt,
        bridge = bridge,
    ),
    installer = installer,
    updatesDir = updatesDir,
    packageName = TEST_PACKAGE_NAME,
    currentVersionCode = currentVersionCode,
    currentSdkInt = currentSdkInt,
    clockMs = { clockMs.get() },
    ioDispatcher = Dispatchers.IO,
    scope = scope,
)

internal suspend fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
    withTimeout(timeoutMs) {
        while (!predicate()) {
            delay(10L)
        }
    }
}
