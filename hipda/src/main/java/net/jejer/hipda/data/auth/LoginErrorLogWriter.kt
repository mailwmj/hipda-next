package net.jejer.hipda.data.auth

import java.io.File
import java.net.URLEncoder
import java.nio.charset.Charset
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
}

data class LoginFailureLogEntry(
    val stage: String,
    val reason: String,
    val httpStatus: Int? = null,
    val siteMessage: String? = null,
)

fun interface LoginErrorLogWriter {
    suspend fun recordFailure(entry: LoginFailureLogEntry)
}

private const val MAX_SITE_CHARS = 120
private const val REDACTED = "[REDACTED]"
private const val USER_PLACEHOLDER = "[USER]"
private val WHITESPACE_REGEX = Regex("""\s+""")
private val URL_ENCODE_CHARSETS: List<Charset> = listOf(Charsets.UTF_8, Charset.forName("GBK"))

private fun expandSecretVariants(rawToken: String): Sequence<String> {
    val collapsed = WHITESPACE_REGEX.replace(rawToken, " ").trim()
    if (collapsed.isEmpty()) return emptySequence()
    return sequence {
        yield(collapsed)
        for (base in setOf(rawToken, rawToken.trim(), collapsed)) {
            for (charset in URL_ENCODE_CHARSETS) {
                val encoded = URLEncoder.encode(base, charset.name())
                yield(encoded)
                if ('+' in encoded) yield(encoded.replace("+", "%20"))
            }
        }
    }
}

/**
 * 仓库边界唯一脱敏入口：在任何截断之前按长词优先单遍遮罩运行期已知秘密（原串、空白折叠、UTF-8/GBK URL 编码）
 * 及当前用户名，再经 [ErrorLogSanitizer] 兜底并单行折叠、截断至 120 字；界面与错误日志共用同一结果。
 */
internal fun sanitizeLoginSiteText(
    raw: String?,
    knownSecrets: Collection<String>,
    username: String?,
): String {
    val input = raw?.trim().orEmpty()
    if (input.isEmpty()) return ""
    val secrets = knownSecrets.asSequence()
        .flatMap(::expandSecretVariants)
        .distinctBy { it.lowercase(Locale.ROOT) }
        .toList()
    val secretLower = secrets.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
    val userTokens = username?.let(::expandSecretVariants).orEmpty()
        .distinctBy { it.lowercase(Locale.ROOT) }
        .filter { it.lowercase(Locale.ROOT) !in secretLower }
        .toList()
    val tokens = (secrets + userTokens)
        .sortedWith(compareByDescending<String> { it.length }.thenBy { if (it.lowercase(Locale.ROOT) in secretLower) 0 else 1 })
    val preRedacted = if (tokens.isEmpty()) input else {
        val pattern = tokens.joinToString("|") { token ->
            token.split(' ').joinToString("""\s+""") { Regex.escape(it) }
        }
        Regex(pattern, RegexOption.IGNORE_CASE).replace(input) { m ->
            val normalized = WHITESPACE_REGEX.replace(m.value, " ").lowercase(Locale.ROOT)
            if (normalized in secretLower) REDACTED else USER_PLACEHOLDER
        }
    }
    return WHITESPACE_REGEX.replace(ErrorLogSanitizer.sanitize(preRedacted), " ").trim().take(MAX_SITE_CHARS)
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
        val site = entry.siteMessage?.let {
            WHITESPACE_REGEX.replace(ErrorLogSanitizer.sanitize(it), " ").trim().take(MAX_SITE_CHARS)
        }?.ifEmpty { NONE } ?: NONE
        return "$ts stage=${entry.stage} reason=${entry.reason} http=${entry.httpStatus ?: NONE} site=$site"
    }

    private fun trimToMaxBytes(lines: List<String>, limitBytes: Int): String {
        val kept = ArrayDeque<String>()
        var used = 0
        for (i in lines.lastIndex downTo 0) {
            val size = lines[i].toByteArray(Charsets.UTF_8).size + 1
            if (used + size > limitBytes) break
            kept.addFirst(lines[i])
            used += size
        }
        return kept.joinToString(separator = "\n", postfix = "\n")
    }

    companion object {
        const val LOG_FILE_NAME = "login-errors.log"
        const val DEFAULT_MAX_BYTES = 16_384
        private const val NONE = "none"
    }
}
