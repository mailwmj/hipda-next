package net.jejer.hipda.data.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import net.jejer.hipda.BuildConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal class UpdateVerificationException(message: String) : IOException(message)

internal class UpdateUserAgentInterceptor(
    private val userAgent: String = UPDATE_USER_AGENT,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response =
        chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
}

internal object UpdateNetwork {
    const val MANIFEST_URL: String = "https://github.com/mailwmj/hipda-next/releases/latest/download/update.json"
    const val MAX_REDIRECTS: Int = 5
    const val MAX_MANIFEST_BYTES: Long = 64L * 1024L
    const val MAX_APK_BYTES: Long = 200L * 1024L * 1024L
    const val PROGRESS_MIN_BYTES: Long = 256L * 1024L

    private const val HTTPS_PORT: Int = 443
    private const val BUFFER_SIZE: Int = 8 * 1024
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")
    private val ALLOWED_HOSTS = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    private val json = Json { ignoreUnknownKeys = true }

    internal fun resolveAndValidateUrl(base: HttpUrl?, raw: String): HttpUrl? {
        if (raw.isEmpty() || '\\' in raw || raw.any { it.isISOControl() || it.isWhitespace() || Character.isSpaceChar(it) || it == '\u200B' || it == '\uFEFF' }) {
            return null
        }
        if (base == null && !raw.startsWith("https://", ignoreCase = true)) return null
        val authorityPrefix = when {
            raw.contains("://") -> raw.substringAfter("://").takeIf { it.isNotEmpty() && !it.startsWith('/') } ?: return null
            raw.startsWith("//") -> raw.substring(2)
            else -> null
        }
        if (authorityPrefix != null) {
            val authority = authorityPrefix.substringBefore('/').substringBefore('?').substringBefore('#')
            if (authority.isEmpty() || '@' in authority) return null
        }
        val resolved = (if (base == null) raw.toHttpUrlOrNull() else base.resolve(raw)) ?: return null
        return resolved.takeIf(::isAllowedHttpUrl)
    }

    private fun isAllowedHttpUrl(url: HttpUrl): Boolean {
        if (url.scheme != "https" || url.port != HTTPS_PORT || url.host.lowercase(Locale.ROOT) !in ALLOWED_HOSTS) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty() || url.encodedUsername.isNotEmpty() || url.encodedPassword.isNotEmpty() || '@' in url.host) {
            return false
        }
        val uri = runCatching { URI(url.toString()) }.getOrNull() ?: return true
        return uri.rawUserInfo.isNullOrEmpty() && !uri.rawAuthority.isNullOrBlank() &&
            uri.scheme == "https" && uri.host?.lowercase(Locale.ROOT) in ALLOWED_HOSTS && (uri.port == -1 || uri.port == HTTPS_PORT)
    }

    internal suspend fun <T> executeAllowedGet(client: OkHttpClient, rawUrl: String, onResponse: (Call, Response) -> T): T {
        var currentUrl = resolveAndValidateUrl(null, rawUrl) ?: throw IOException("Disallowed update URL")
        var redirects = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val call = client.newCall(Request.Builder().url(currentUrl).get().header("User-Agent", UPDATE_USER_AGENT).build())
            val response = call.awaitResponse()
            if (response.code in REDIRECT_CODES) {
                val location = response.header("Location")
                response.close()
                if (location.isNullOrEmpty() || redirects >= MAX_REDIRECTS) throw IOException("Invalid or excessive redirects")
                currentUrl = resolveAndValidateUrl(currentUrl, location) ?: throw IOException("Disallowed redirect URL")
                redirects++
                continue
            }
            return coroutineScope {
                var finished = false
                val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        if (!finished) call.cancel()
                    }
                }
                try {
                    response.use { res ->
                        if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                        onResponse(call, res)
                    }.also { finished = true }
                } finally {
                    cancelWatcher.cancel()
                }
            }
        }
    }

    internal suspend fun fetchManifest(client: OkHttpClient): UpdateManifest =
        executeAllowedGet(client, MANIFEST_URL) { call, response ->
            val body = response.body
            if (body.contentLength() > MAX_MANIFEST_BYTES) {
                call.cancel()
                throw IOException("Manifest exceeds limit")
            }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(BUFFER_SIZE)
            var total = 0L
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    total += read
                    if (total > MAX_MANIFEST_BYTES) {
                        call.cancel()
                        throw IOException("Manifest exceeds limit")
                    }
                    out.write(buf, 0, read)
                }
            }
            val manifest = json.decodeFromString(UpdateManifest.serializer(), out.toByteArray().decodeToString(throwOnInvalidSequence = true))
            if (manifest.versionCode <= 0 || manifest.versionName.isBlank() || manifest.size !in 1L..MAX_APK_BYTES ||
                !SHA256_REGEX.matches(manifest.sha256) || resolveAndValidateUrl(null, manifest.apkUrl) == null
            ) {
                throw IOException("Invalid update manifest")
            }
            manifest
        }

    internal suspend fun downloadApkToPart(client: OkHttpClient, manifest: UpdateManifest, partFile: File, onProgress: (Long) -> Unit) {
        var completed = false
        try {
            partFile.parentFile?.mkdirs()
            partFile.delete()
            executeAllowedGet(client, manifest.apkUrl) { call, response ->
                val body = response.body
                if (body.contentLength() > manifest.size) {
                    call.cancel()
                    throw UpdateVerificationException("APK exceeds manifest size")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                val minStep = minOf(PROGRESS_MIN_BYTES, maxOf(1L, manifest.size / 100L))
                val buf = ByteArray(BUFFER_SIZE)
                var written = 0L
                var reported = 0L
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            if (written + read > manifest.size) {
                                call.cancel()
                                throw UpdateVerificationException("APK exceeds manifest size")
                            }
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            written += read
                            if (written - reported >= minStep || written == manifest.size) {
                                reported = written
                                onProgress(written)
                            }
                        }
                        output.fd.sync()
                    }
                }
                if (written != manifest.size || !digest.digest().toLowerHex().equals(manifest.sha256, ignoreCase = true)) {
                    throw UpdateVerificationException("APK integrity mismatch")
                }
                completed = true
            }
        } finally {
            if (!completed) partFile.delete()
        }
    }

    internal fun verifyFileSizeAndSha256(file: File, manifest: UpdateManifest): Boolean {
        if (!file.isFile || file.length() != manifest.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER_SIZE)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().toLowerHex().equals(manifest.sha256, ignoreCase = true)
    }

    private suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }
}

internal const val UPDATE_USER_AGENT: String = "HiPDA-Next/${BuildConfig.VERSION_NAME}"

internal fun ByteArray.toLowerHex(): String = buildString(size * 2) {
    for (byte in this@toLowerHex) {
        val v = byte.toInt() and 0xFF
        append("0123456789abcdef"[v ushr 4])
        append("0123456789abcdef"[v and 0x0F])
    }
}
