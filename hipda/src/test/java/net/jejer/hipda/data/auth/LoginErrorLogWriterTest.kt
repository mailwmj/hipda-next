package net.jejer.hipda.data.auth

import java.io.File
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
    fun recordFailure_redactsBareSecretsOverlappingUsernameAndKeyValueTokensBeforeTruncation() = runBlocking {
        val logsDir = createTempDirectory("u24-writer-redact").toFile()
        try {
            val writer = FileLoginErrorLogWriter(logsDir = logsDir, clock = { 1_764_500_000_000L })
            val plainPw = "PlainPass!9988"
            val md5Pw = "0123456789abcdef0123456789abcdef"
            val answer = "MySecretAns77"
            val formhash = "fh_bare_6655"
            val username = "RealAlice99"

            writer.recordFailure(
                LoginFailureLogEntry(
                    stage = LoginFailureLogStages.SUBMIT,
                    reason = LoginFailureLogReasons.INVALID_CREDENTIALS,
                    httpStatus = 200,
                    siteMessage = "用户 $username 安全提问回答 $answer 错误，裸密码 $plainPw 与 $md5Pw 与 $formhash，cdb_auth=ck_auth_11 cdb_sid=ck_sid_22",
                    username = username,
                    knownSecrets = listOf(plainPw, md5Pw, answer, formhash),
                ),
            )

            // Boundary-crossing secret near 120-char cap + username overlapping "[REDACTED]" ("red")
            val boundarySecret = "BOUNDARY_SECRET_XYZ_987654321"
            writer.recordFailure(
                LoginFailureLogEntry(
                    stage = LoginFailureLogStages.SUBMIT,
                    reason = LoginFailureLogReasons.UNRECOGNIZED_SUBMIT_RESPONSE,
                    httpStatus = 200,
                    siteMessage = "X".repeat(110) + boundarySecret,
                    username = "red",
                    knownSecrets = listOf(boundarySecret, "act"),
                ),
            )

            val lines = File(logsDir, FileLoginErrorLogWriter.LOG_FILE_NAME).readLines(Charsets.UTF_8)
            assertEquals(2, lines.size)

            val first = lines[0]
            listOf(plainPw, md5Pw, answer, formhash, username, "ck_auth_11", "ck_sid_22").forEach { secret ->
                assertFalse("First log line leaked '$secret': $first", first.contains(secret, ignoreCase = true))
            }
            assertTrue("Expected [USER] placeholder: $first", first.contains("[USER]"))
            assertTrue("Expected [REDACTED] placeholder: $first", first.contains("[REDACTED]"))

            val second = lines[1]
            assertFalse("Boundary secret full value leaked: $second", second.contains(boundarySecret))
            assertFalse("Boundary secret prefix leaked: $second", second.contains("BOUNDARY_SECRET"))
            val sitePart = second.substringAfter("site=")
            assertTrue("Site summary must be <= 120 chars, got ${sitePart.length}", sitePart.length <= 120)
            assertFalse("Username 'red' must not corrupt [REDACTED] placeholder: $second", second.contains("[[USER]"))
        } finally {
            logsDir.deleteRecursively()
        }
    }

    @Test
    fun recordFailure_trimsOldestLinesWhenExceedingMaxBytesAndHandlesConcurrencyAndIoErrors() = runBlocking {
        val logsDir = createTempDirectory("u24-writer-roll").toFile()
        try {
            // 1) Default 16_384 bytes rolling cap: write enough entries to exceed 16_384 bytes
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

            // 2) Concurrent writes stay serialized with zero lost lines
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

            // 3) Unwritable path (regular file instead of directory) never throws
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
    fun entryToStringAndSourceGuards_neverLeakSecretsUseLogOrUseClassSimpleName() {
        val entry = LoginFailureLogEntry(
            stage = LoginFailureLogStages.SUBMIT,
            reason = LoginFailureLogReasons.INVALID_CREDENTIALS,
            httpStatus = 200,
            siteMessage = "SecretSiteEcho",
            username = "SecretUser",
            knownSecrets = listOf("SecretPw", "SecretAns"),
        )
        val rendered = entry.toString()
        assertFalse(rendered.contains("SecretSiteEcho"))
        assertFalse(rendered.contains("SecretUser"))
        assertFalse(rendered.contains("SecretPw"))
        assertFalse(rendered.contains("SecretAns"))

        val moduleDir = listOf(File("."), File("hipda")).first {
            File(it, "src/main/java/net/jejer/hipda/data/auth/LoginErrorLogWriter.kt").isFile
        }
        val source = File(moduleDir, "src/main/java/net/jejer/hipda/data/auth/LoginErrorLogWriter.kt").readText()
        assertFalse("LoginErrorLogWriter must not call android.util.Log.*", Regex("""\bLog\.[vdiwea]\s*\(""").containsMatchIn(source))
        assertFalse("LoginErrorLogWriter must not use ::class.simpleName", source.contains("simpleName"))
    }
}
