package net.jejer.hipda.data.auth

import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginErrorLogWriterTest {

    @Test
    fun recordFailure_formatsStructuredSingleLineWithInjectedClockAndNoneDefaults() = runBlocking {
        val logsDir = createTempDirectory("u24-writer-format").toFile()
        try {
            val fixedTimeMs = 1_764_500_000_000L
            val expectedTimestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(fixedTimeMs))
            val writer = FileLoginErrorLogWriter(logsDir = logsDir, clock = { fixedTimeMs })

            writer.recordFailure(
                LoginFailureLogEntry(
                    stage = LoginFailureLogStages.CONFIG,
                    reason = LoginFailureLogReasons.INVALID_SERVER_ADDRESS,
                ),
            )
            writer.recordFailure(
                LoginFailureLogEntry(
                    stage = LoginFailureLogStages.FORM,
                    reason = LoginFailureLogReasons.SITE_MESSAGE,
                    httpStatus = 200,
                    siteMessage = "密码错误次数过多，\n请 15 分钟后再试",
                ),
            )

            val logFile = File(logsDir, FileLoginErrorLogWriter.LOG_FILE_NAME)
            assertTrue(logFile.isFile)
            val lines = logFile.readLines(Charsets.UTF_8)
            assertEquals(2, lines.size)
            assertEquals(
                "$expectedTimestamp stage=config reason=INVALID_SERVER_ADDRESS http=none site=none",
                lines[0],
            )
            assertEquals(
                "$expectedTimestamp stage=form reason=SITE_MESSAGE http=200 site=密码错误次数过多， 请 15 分钟后再试",
                lines[1],
            )
        } finally {
            logsDir.deleteRecursively()
        }
    }

    @Test
    fun sanitizeLoginSiteText_redactsBareWhitespaceCollapsedUrlEncodedAndBoundarySecrets() {
        val plainPw = "Plain  Pass!99 "
        val md5Pw = "0123456789abcdef0123456789abcdef"
        val answer = " 蓝色  星星 "
        val formhash = "fh_bare_6655"
        val username = "Alice  Bob"
        val utf8Ans = URLEncoder.encode(answer.trim(), "UTF-8")
        val gbkAns = URLEncoder.encode("蓝色星星", "GBK")

        val sanitized = sanitizeLoginSiteText(
            raw = "用户 Alice Bob 答案 蓝色 星星 与 $utf8Ans 与 $gbkAns，密码 Plain Pass!99 $md5Pw $formhash cdb_auth=ck_auth_11",
            knownSecrets = listOf(plainPw, md5Pw, answer, "蓝色星星", formhash),
            username = username,
        )
        listOf("Plain Pass!99", "Plain", md5Pw, "蓝色 星星", "蓝色星星", utf8Ans, gbkAns, formhash, "Alice Bob", "ck_auth_11").forEach { secret ->
            assertFalse("Sanitized site text leaked '$secret': $sanitized", sanitized.contains(secret, ignoreCase = true))
        }
        assertTrue("Expected [USER] placeholder: $sanitized", sanitized.contains("[USER]"))
        assertTrue("Expected [REDACTED] placeholder: $sanitized", sanitized.contains("[REDACTED]"))

        // Boundary-crossing secret near 120-char cap + username overlapping "[REDACTED]" ("red")
        val boundarySecret = "BOUNDARY_SECRET_XYZ_987654321"
        val bounded = sanitizeLoginSiteText(
            raw = "X".repeat(110) + boundarySecret,
            knownSecrets = listOf(boundarySecret, "act"),
            username = "red",
        )
        assertFalse("Boundary secret full value leaked: $bounded", bounded.contains(boundarySecret))
        assertFalse("Boundary secret prefix leaked: $bounded", bounded.contains("BOUNDARY_SECRET"))
        assertTrue("Site summary must be <= 120 chars, got ${bounded.length}", bounded.length <= 120)
        assertFalse("Username 'red' must not corrupt [REDACTED]: $bounded", bounded.contains("[[USER]"))
    }

    @Test
    fun recordFailure_trimsOldestLinesWhenExceedingMaxBytesAndHandlesConcurrencyAndIoErrors() = runBlocking {
        val logsDir = createTempDirectory("u24-writer-roll").toFile()
        try {
            val writer = FileLoginErrorLogWriter(logsDir = logsDir, clock = { 1_764_500_000_000L })
            val totalEntries = 260
            for (i in 1..totalEntries) {
                writer.recordFailure(
                    LoginFailureLogEntry(
                        stage = LoginFailureLogStages.FORM,
                        reason = LoginFailureLogReasons.SITE_MESSAGE,
                        httpStatus = 200,
                        siteMessage = "站点错误序号_%04d_%s".format(Locale.US, i, "甲乙丙丁".repeat(8)),
                    ),
                )
            }
            val logFile = File(logsDir, FileLoginErrorLogWriter.LOG_FILE_NAME)
            val bytes = logFile.readBytes()
            assertTrue("File size ${bytes.size} must be <= 16_384 bytes", bytes.size <= FileLoginErrorLogWriter.DEFAULT_MAX_BYTES)
            val lines = logFile.readLines(Charsets.UTF_8)
            assertTrue("Should retain multiple recent entries", lines.size > 10)
            assertFalse("Oldest entry 0001 must be trimmed", lines.any { it.contains("站点错误序号_0001_") })
            assertTrue("Newest entry $totalEntries must be retained", lines.last().contains("站点错误序号_0260_"))

            val concurrentDir = createTempDirectory("u24-writer-concurrent").toFile()
            try {
                val concurrentWriter = FileLoginErrorLogWriter(logsDir = concurrentDir, clock = { 1_764_500_000_000L })
                (1..24).map { idx ->
                    async {
                        concurrentWriter.recordFailure(
                            LoginFailureLogEntry(
                                stage = LoginFailureLogStages.SUBMIT,
                                reason = LoginFailureLogReasons.INVALID_CREDENTIALS,
                                httpStatus = 200,
                                siteMessage = "并发失败_%02d".format(Locale.US, idx),
                            ),
                        )
                    }
                }.awaitAll()
                val concurrentLines = File(concurrentDir, FileLoginErrorLogWriter.LOG_FILE_NAME).readLines(Charsets.UTF_8)
                assertEquals(24, concurrentLines.size)
                for (idx in 1..24) {
                    val marker = "并发失败_%02d".format(Locale.US, idx)
                    assertEquals("Expected exact entry $marker", 1, concurrentLines.count { it.contains(marker) })
                }
            } finally {
                concurrentDir.deleteRecursively()
            }

            val blockingFile = File(logsDir, "not-a-dir").apply { writeText("file") }
            val failingWriter = FileLoginErrorLogWriter(logsDir = blockingFile, clock = { 1_764_500_000_000L })
            failingWriter.recordFailure(
                LoginFailureLogEntry(
                    stage = LoginFailureLogStages.CONFIG,
                    reason = LoginFailureLogReasons.INVALID_SERVER_ADDRESS,
                ),
            )
        } finally {
            logsDir.deleteRecursively()
        }
    }

    @Test
    fun sourceGuards_neverUseLogOrClassSimpleName() {
        val moduleDir = listOf(File("."), File("hipda")).first {
            File(it, "src/main/java/net/jejer/hipda/data/auth/LoginErrorLogWriter.kt").isFile
        }
        val source = File(moduleDir, "src/main/java/net/jejer/hipda/data/auth/LoginErrorLogWriter.kt").readText()
        assertFalse("LoginErrorLogWriter must not call android.util.Log.*", Regex("""\bLog\.[vdiwea]\s*\(""").containsMatchIn(source))
        assertFalse("LoginErrorLogWriter must not use ::class.simpleName", source.contains("simpleName"))
    }
}
