package net.jejer.hipda.data.auth

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.jejer.hipda.feature.settings.ErrorLogSanitizer

object LoginFailureLogStages {
    const val CONFIG = "config"
    const val FORM = "form"
    const val SUBMIT = "submit"
    const val VERIFY = "verify"
    const val ACCOUNT = "account"
}

object LoginFailureLogReasons {
    const val SITE_MESSAGE = "SITE_MESSAGE"
    const val FORM_UNAVAILABLE = "FORM_UNAVAILABLE"
    const val CONFLICTING_SESSION = "CONFLICTING_SESSION"
    const val INVALID_SERVER_ADDRESS = "INVALID_SERVER_ADDRESS"
    const val UNRECOGNIZED_SUBMIT_RESPONSE = "UNRECOGNIZED_SUBMIT_RESPONSE"
    const val SESSION_NOT_CONFIRMED = "SESSION_NOT_CONFIRMED"
    const val HTTP_STATUS = "HTTP_STATUS"
    const val INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    const val NETWORK_ERROR = "NETWORK_ERROR"
    const val CHALLENGE_REJECTED = "CHALLENGE_REJECTED"
    const val CHALLENGE_INCOMPLETE = "CHALLENGE_INCOMPLETE"
    const val ACCOUNT_NOT_FOUND = "ACCOUNT_NOT_FOUND"
    const val OTHER = "OTHER"
}

data class LoginFailureLogEntry(
    val stage: String,
    val reason: String,
    val httpStatus: Int? = null,
    val siteMessage: String? = null,
    val username: String? = null,
    val knownSecrets: Collection<String> = emptyList(),
) {
    override fun toString(): String =
        "LoginFailureLogEntry(stage=$stage, reason=$reason, httpStatus=$httpStatus, siteMessage=***, username=***, knownSecrets=[${knownSecrets.size}])"
}

fun interface LoginErrorLogWriter {
    suspend fun recordFailure(entry: LoginFailureLogEntry)
}

/** 结构化登录失败滚动日志（`filesDir/logs/login-errors.log`，默认上限 16 KiB，不记录原始请求/响应载荷）。 */
class FileLoginErrorLogWriter(
    private val logsDir: File,
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val clock: () -> Long = System::currentTimeMillis,
) : LoginErrorLogWriter {
    private val writeMutex = Mutex()

    override suspend fun recordFailure(entry: LoginFailureLogEntry) {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                writeMutex.withLock {
                    if (!logsDir.exists() && !logsDir.mkdirs() && !logsDir.isDirectory) return@withLock
                    val logFile = File(logsDir, LOG_FILE_NAME)
                    val existing = if (logFile.isFile) logFile.readLines(Charsets.UTF_8).filter(String::isNotEmpty) else emptyList()
                    logFile.writeText(trimToMaxBytes(existing + formatSanitizedLine(entry), maxBytes), Charsets.UTF_8)
                }
            }
        }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
    }

    private fun formatSanitizedLine(entry: LoginFailureLogEntry): String {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(clock()))
        val site = sanitizeSiteMessage(entry.siteMessage, entry.knownSecrets, entry.username)
        val raw = "$ts stage=${entry.stage} reason=${entry.reason} http=${entry.httpStatus ?: NONE} site=$site"
        return WHITESPACE_REGEX.replace(ErrorLogSanitizer.sanitize(raw), " ").trim()
    }

    private fun sanitizeSiteMessage(siteMessage: String?, knownSecrets: Collection<String>, username: String?): String {
        val raw = siteMessage?.trim().orEmpty()
        if (raw.isEmpty()) return NONE
        val secrets = knownSecrets.asSequence().filter(String::isNotBlank).distinctBy { it.lowercase(Locale.ROOT) }.toList()
        val secretLower = secrets.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val userToken = username?.takeIf { it.isNotBlank() && it.lowercase(Locale.ROOT) !in secretLower }
        val tokens = (if (userToken != null) secrets + userToken else secrets)
            .sortedWith(compareByDescending<String> { it.length }.thenBy { if (it.lowercase(Locale.ROOT) in secretLower) 0 else 1 })
        val preRedacted = if (tokens.isEmpty()) raw else {
            Regex(tokens.joinToString("|") { Regex.escape(it) }, RegexOption.IGNORE_CASE).replace(raw) { m ->
                if (m.value.lowercase(Locale.ROOT) in secretLower) REDACTED else USER_PLACEHOLDER
            }
        }
        return WHITESPACE_REGEX.replace(ErrorLogSanitizer.sanitize(preRedacted), " ").trim().take(MAX_SITE_CHARS).ifEmpty { NONE }
    }

    private fun trimToMaxBytes(lines: List<String>, limitBytes: Int): String {
        if (limitBytes <= 0 || lines.isEmpty()) return ""
        val kept = ArrayDeque<String>()
        var used = 0
        for (i in lines.lastIndex downTo 0) {
            val size = lines[i].toByteArray(Charsets.UTF_8).size + 1
            if (used + size > limitBytes) break
            kept.addFirst(lines[i])
            used += size
        }
        if (kept.isNotEmpty()) return kept.joinToString(separator = "\n", postfix = "\n")
        val last = lines.last()
        var end = last.length
        while (end > 0 && last.substring(0, end).toByteArray(Charsets.UTF_8).size > limitBytes - 1) {
            end -= if (end >= 2 && Character.isLowSurrogate(last[end - 1])) 2 else 1
        }
        return if (end <= 0) "" else "${last.substring(0, end)}\n"
    }

    companion object {
        const val LOG_FILE_NAME = "login-errors.log"
        const val DEFAULT_MAX_BYTES = 16_384
        private const val MAX_SITE_CHARS = 120
        private const val NONE = "none"
        private const val REDACTED = "[REDACTED]"
        private const val USER_PLACEHOLDER = "[USER]"
        private val WHITESPACE_REGEX = Regex("""\s+""")
    }
}
