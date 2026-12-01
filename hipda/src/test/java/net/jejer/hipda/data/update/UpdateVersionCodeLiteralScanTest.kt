package net.jejer.hipda.data.update

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 守护测试：扫描 `data/update` 相关测试源码，禁止写死 3 位及以上数字的 versionCode 字面量
 * （清单版本、APK 替身版本、缓存 `<vc>.apk` 文件名、versionCode 断言等），强制基于
 * `BuildConfig.VERSION_CODE` 相对派生，防止后续发版提升 `versionCode` 时导致测试批量失败。
 */
class UpdateVersionCodeLiteralScanTest {

    data class Violation(
        val relativePath: String,
        val line: Int,
        val rule: String,
        val snippet: String,
    ) {
        fun format(): String =
            "$relativePath:$line [$rule] 禁止写死 versionCode 字面量 `$snippet`，" +
                "请改用相对 BuildConfig.VERSION_CODE 派生的常量（如 TEST_CURRENT_VC / TEST_OLDER_VC / TEST_NEXT_VC）。"
    }

    @Test
    fun dataUpdateTests_forbidHardcodedThreeDigitVersionCodeLiterals() {
        val updateTestDir = resolveUpdateTestDir()
        val files = updateTestDir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.extension == "kt" && it.name != SELF_FILE_NAME }
            .sortedBy { it.name }

        assertTrue(
            "应扫描到 data/update 测试文件（至少 4 个），实际：${files.map { it.name }}",
            files.size >= 4,
        )

        val violations = files.flatMap { file ->
            scanSource("src/test/java/net/jejer/hipda/data/update/${file.name}", file.readText(Charsets.UTF_8))
        }
        if (violations.isNotEmpty()) {
            fail(
                buildString {
                    appendLine("发现 ${violations.size} 处写死的 versionCode 字面量：")
                    violations.forEach { appendLine("  - ${it.format()}") }
                },
            )
        }
    }

    @Test
    fun scanner_catchesHardcodedVersionCodeLiterals_andAllowsRelativeDerivations() {
        val badSamples = listOf(
            "named param" to """server.enqueue(jsonResponse(manifestJsonString(versionCode = 600)))""",
            "named param Long" to """TestPackageManagerShadow.archiveLongVersionCode = 601L""",
            "bitmask with literal" to """TestPackageManagerShadow.archiveLongVersionCode = (1L shl 32) or 600L""",
            "positional UpdateManifest" to """val m = UpdateManifest(600, "0.6.0", TEST_APK_URL, sha, 3L, "notes")""",
            "json versionCode int" to """val raw = "{\"versionCode\":600,\"versionName\":\"0.6.0\"}"""",
            "json versionCode string" to """val raw = "{\"versionCode\":\"600\"}"""",
            "cached apk literal" to """File(updatesDir, "600.apk").writeBytes(bytes)""",
            "cached part literal" to """File(updatesDir, "601-1.apk.part").writeBytes(bytes)""",
            "assertEquals literal left" to """assertEquals(600, available.manifest.versionCode)""",
            "assertEquals literal right" to """assertEquals(available.manifest.versionCode, 601)""",
            "buildPackageInfo literal" to """return buildPackageInfo(packageName, 503L, sigs, flags, false)""",
        )
        for ((label, snippet) in badSamples) {
            val hits = scanSource("Sample.kt", snippet)
            assertTrue("扫描器必须检出 [$label]：$snippet", hits.isNotEmpty())
        }

        val goodSample = """
            // 注释里写 versionCode = 600 或 "600.apk" 不应误报
            /* 块注释 versionCode = 601 */
            internal val TEST_CURRENT_VC: Int = BuildConfig.VERSION_CODE
            internal val TEST_OLDER_VC: Int = TEST_CURRENT_VC - 1
            internal val TEST_NEXT_VC: Int = TEST_CURRENT_VC + 1
            val a = manifestJsonString(versionCode = TEST_NEXT_VC)
            val b = manifestJsonString(versionCode = 0)
            val c = manifestJsonString(versionCode = -1)
            val d = UpdateManifest(TEST_NEXT_VC, "0.6.0", TEST_APK_URL, sha, 3L, "notes")
            TestPackageManagerShadow.archiveLongVersionCode = (1L shl 32) or TEST_NEXT_VC.toLong()
            val f1 = File(updatesDir, "${'$'}TEST_NEXT_VC.apk")
            val f2 = File(updatesDir, "${'$'}TEST_NEXT_VC-1.apk.part")
            assertEquals(TEST_NEXT_VC, available.manifest.versionCode)
            assertEquals(15_000, client.connectTimeoutMillis)
            val r = MockResponse.Builder().code(200).body("ok").build()
            val p = buildPackageInfo(packageName, TEST_CURRENT_VC.toLong(), sigs, flags, false)
        """.trimIndent()
        val falsePositives = scanSource("CleanSample.kt", goodSample)
        assertTrue(
            "相对派生写法不应误报，实际误报：${falsePositives.map { it.format() }}",
            falsePositives.isEmpty(),
        )
    }

    companion object {
        private const val SELF_FILE_NAME = "UpdateVersionCodeLiteralScanTest.kt"

        private val RULES: List<Pair<String, Regex>> = listOf(
            "versionCode assignment/param" to Regex(
                """\b(?:versionCode|longVersionCode|archiveLongVersionCode|currentVersionCode|ignoredVersionCode)\s*(?::\s*(?:Int|Long)\s*)?=\s*(?:(?:\([^)\n]*\)|[^,\n)])*?\b)?\d{3,}(?:_\d+)*L?\b""",
            ),
            "UpdateManifest positional versionCode" to Regex(
                """\bUpdateManifest\s*\(\s*\d{3,}(?:_\d+)*\b""",
            ),
            "JSON versionCode literal" to Regex(
                """\\?"versionCode\\?"\s*:\s*\\?"?\d{3,}(?:_\d+)*\\?"?""",
            ),
            "APK/part filename literal" to Regex(
                """"\d{3,}(?:-\d+)?\.apk(?:\.part)?"""",
            ),
            "assertEquals versionCode literal (expected)" to Regex(
                """assertEquals\s*\(\s*(?:"[^"]*"\s*,\s*)?\d{3,}(?:_\d+)*L?\s*,\s*[^)\n]*\.versionCode\b""",
            ),
            "assertEquals versionCode literal (actual)" to Regex(
                """assertEquals\s*\(\s*(?:"[^"]*"\s*,\s*)?[^,\n]*\.versionCode\b\s*,\s*\d{3,}(?:_\d+)*L?""",
            ),
            "buildPackageInfo hardcoded versionCode" to Regex(
                """\bbuildPackageInfo\s*\(\s*[^,\n]+,\s*\d{3,}(?:_\d+)*L\b""",
            ),
        )

        internal fun scanSource(relativePath: String, rawSource: String): List<Violation> {
            val stripped = stripCommentsPreservingLines(rawSource)
            val violations = mutableListOf<Violation>()
            stripped.lines().forEachIndexed { idx, lineText ->
                val lineNumber = idx + 1
                for ((ruleName, regex) in RULES) {
                    regex.findAll(lineText).forEach { match ->
                        violations += Violation(
                            relativePath = relativePath,
                            line = lineNumber,
                            rule = ruleName,
                            snippet = match.value.trim(),
                        )
                    }
                }
            }
            return violations
        }

        private fun stripCommentsPreservingLines(source: String): String {
            val out = StringBuilder(source.length)
            var i = 0
            var inString = false
            var inTripleString = false
            var inLineComment = false
            var inBlockComment = false
            while (i < source.length) {
                val c = source[i]
                val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
                val next2 = if (i + 2 < source.length) source[i + 2] else '\u0000'
                when {
                    inLineComment -> {
                        if (c == '\n') {
                            inLineComment = false
                            out.append('\n')
                        } else {
                            out.append(' ')
                        }
                        i++
                    }
                    inBlockComment -> {
                        if (c == '*' && next == '/') {
                            inBlockComment = false
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (c == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    inTripleString -> {
                        if (c == '"' && next == '"' && next2 == '"') {
                            inTripleString = false
                            out.append("\"\"\"")
                            i += 3
                        } else {
                            out.append(c)
                            i++
                        }
                    }
                    inString -> {
                        if (c == '\\' && i + 1 < source.length) {
                            out.append(c).append(next)
                            i += 2
                        } else {
                            if (c == '"') inString = false
                            out.append(c)
                            i++
                        }
                    }
                    c == '/' && next == '/' -> {
                        inLineComment = true
                        out.append("  ")
                        i += 2
                    }
                    c == '/' && next == '*' -> {
                        inBlockComment = true
                        out.append("  ")
                        i += 2
                    }
                    c == '"' && next == '"' && next2 == '"' -> {
                        inTripleString = true
                        out.append("\"\"\"")
                        i += 3
                    }
                    c == '"' -> {
                        inString = true
                        out.append(c)
                        i++
                    }
                    else -> {
                        out.append(c)
                        i++
                    }
                }
            }
            return out.toString()
        }

        private fun resolveUpdateTestDir(): File {
            val candidates = listOf(
                File("src/test/java/net/jejer/hipda/data/update"),
                File("hipda/src/test/java/net/jejer/hipda/data/update"),
            )
            return candidates.firstOrNull { it.isDirectory }
                ?: error("Cannot locate data/update test directory from ${File(".").absolutePath}")
        }
    }
}
