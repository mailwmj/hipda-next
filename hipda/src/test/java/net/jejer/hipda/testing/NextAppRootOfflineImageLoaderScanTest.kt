package net.jejer.hipda.testing

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * `NextAppRoot` 测试离线图片加载器源码扫描门禁（U16 / R-U16 B1 防同类回归）：
 *
 * 与运行时全局兜底 [OfflineTestCoilNetworkBlockerTarget] 互补：
 * - 运行时守卫确保即使单测遗漏配置也绝不发出真实外网请求（但 Coil 会把 Fetcher 异常静默转为 `ErrorResult`）；
 * - 本源码扫描门禁在编译与 CI 阶段显式标红：凡在 `hipda/src/test/` 中调用 `NextAppRoot(...)`，
 *   必须显式传入非空 `imageLoader = ...`，或在同函数通过 `LocalHiImageLoader provides ...` 提供加载器，
 *   或使用已统一配置离线加载器的 `MultiPaneTestHarness`。使用自定义 `TestHarness` 却不传 `imageLoader` 会立即失败。
 */
class NextAppRootOfflineImageLoaderScanTest {

    data class Violation(
        val relativePath: String,
        val line: Int,
        val enclosingContext: String,
    ) {
        fun format(): String =
            "$relativePath:$line [$enclosingContext]: 调用 `NextAppRoot(...)` 未显式传入非空 `imageLoader` 参数，" +
                "且未在所在函数/类中通过 `LocalHiImageLoader provides ...` 或 `MultiPaneTestHarness` 配置离线图片加载器。" +
                "改法：传入 `imageLoader = OfflineTestImageLoader`（或测试专用离线 `ImageLoader`）。"
    }

    companion object {
        private const val SELF_RELATIVE_PATH =
            "src/test/java/net/jejer/hipda/testing/NextAppRootOfflineImageLoaderScanTest.kt"

        private val NEXT_APP_ROOT_CALL_REGEX = Regex("""\bNextAppRoot\s*\(""")
        private val IMAGE_LOADER_ARG_REGEX = Regex("""\bimageLoader\s*=\s*([^\s,)\n]+)""")
        private val LOCAL_IMAGE_LOADER_PROVIDE_REGEX = Regex("""\bLocalHiImageLoader\s+provides\s+([^\s,)\n]+)""")
        private val MULTI_PANE_HARNESS_REGEX = Regex("""\bMultiPaneTestHarness\b""")
        private val MEMBER_FUN_REGEX = Regex("""(?m)^\s*(?:(?:private|internal|protected|public|override|suspend)\s+)*fun\s+(?:<[^>]+>\s+)?(`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)\s*\(""")

        private fun resolveHipdaModuleDir(): File {
            val candidates = listOf(File("."), File("hipda"))
            return candidates.firstOrNull { dir ->
                File(dir, "src/test/java").isDirectory
            } ?: error("无法定位 hipda 模块目录（当前工作目录：${File(".").absolutePath}）")
        }

        internal fun scanDirectory(moduleDir: File): Pair<List<String>, List<Violation>> {
            val testRoot = File(moduleDir, "src/test/java")
            val ktFiles = testRoot.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .sortedBy { it.relativeTo(moduleDir).invariantSeparatorsPath }
                .toList()

            val scannedPaths = mutableListOf<String>()
            val violations = mutableListOf<Violation>()
            for (file in ktFiles) {
                val relPath = file.relativeTo(moduleDir).invariantSeparatorsPath
                if (relPath == SELF_RELATIVE_PATH) continue
                scannedPaths += relPath
                violations += scanKotlinSource(relPath, file.readText(Charsets.UTF_8))
            }
            return scannedPaths to violations
        }

        internal fun scanKotlinSource(relativePath: String, rawSource: String): List<Violation> {
            val clean = stripCommentsAndStringsPreservingLines(rawSource)
            val lineStarts = computeLineStarts(clean)
            val violations = mutableListOf<Violation>()

            val memberFunRanges = findMemberFunRanges(clean)
            val fileUsesMultiPaneHarnessAsClassField =
                Regex("""\b(?:val|var)\s+[A-Za-z_][A-Za-z0-9_]*\s*(?::\s*MultiPaneTestHarness\??)?\s*=\s*MultiPaneTestHarness\b""")
                    .containsMatchIn(clean) ||
                    Regex("""\b(?:val|var)\s+[A-Za-z_][A-Za-z0-9_]*\s*:\s*MultiPaneTestHarness\??""")
                        .containsMatchIn(clean) ||
                    Regex("""\bclass\s+MultiPaneTestHarness\b""").containsMatchIn(clean)

            for (callMatch in NEXT_APP_ROOT_CALL_REGEX.findAll(clean)) {
                val openParen = callMatch.range.last
                val closeParen = findBalanced(clean, openParen, '(', ')')
                val argsText = clean.substring(openParen + 1, closeParen)

                val explicitLoader = IMAGE_LOADER_ARG_REGEX.find(argsText)?.groupValues?.get(1)
                if (explicitLoader != null && explicitLoader != "null") {
                    continue
                }

                val enclosing = memberFunRanges.firstOrNull { callMatch.range.first in it.bodyStart..it.bodyEnd }
                val scopeText = if (enclosing != null) {
                    clean.substring(enclosing.headerStart, callMatch.range.first)
                } else {
                    clean.substring(0, callMatch.range.first)
                }
                val providedLocal = LOCAL_IMAGE_LOADER_PROVIDE_REGEX.find(scopeText)?.groupValues?.get(1)
                if (providedLocal != null && providedLocal != "null") {
                    continue
                }

                val usesMultiPaneHarness = fileUsesMultiPaneHarnessAsClassField ||
                    MULTI_PANE_HARNESS_REGEX.containsMatchIn(scopeText)
                if (usesMultiPaneHarness) {
                    continue
                }

                violations += Violation(
                    relativePath = relativePath,
                    line = lineNumberAt(lineStarts, callMatch.range.first),
                    enclosingContext = enclosing?.name ?: "<top-level>",
                )
            }
            return violations
        }

        private data class FunRange(
            val name: String,
            val headerStart: Int,
            val bodyStart: Int,
            val bodyEnd: Int,
        )

        private fun findMemberFunRanges(clean: String): List<FunRange> {
            val ranges = mutableListOf<FunRange>()
            for (m in MEMBER_FUN_REGEX.findAll(clean)) {
                val lineStart = clean.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
                val indent = m.range.first - lineStart
                // 仅按顶层或直接成员函数（缩进 <= 8 空格）界定测试作用域，避免把匿名 ViewModelProvider.Factory.create 误当外层
                if (indent > 8) continue
                val openParen = m.range.last
                val closeParen = findBalanced(clean, openParen, '(', ')')
                var i = closeParen + 1
                var parenDepth = 0
                while (i < clean.length) {
                    when (clean[i]) {
                        '(' -> parenDepth++
                        ')' -> if (parenDepth > 0) parenDepth--
                        '{' -> if (parenDepth == 0) {
                            val closeBrace = findBalanced(clean, i, '{', '}')
                            ranges += FunRange(
                                name = m.groupValues[1].trim('`'),
                                headerStart = m.range.first,
                                bodyStart = i,
                                bodyEnd = closeBrace,
                            )
                            break
                        }
                        else -> Unit
                    }
                    i++
                }
            }
            return ranges
        }

        private fun findBalanced(text: String, openIdx: Int, openCh: Char, closeCh: Char): Int {
            var depth = 0
            for (i in openIdx until text.length) {
                val ch = text[i]
                if (ch == openCh) depth++
                else if (ch == closeCh) {
                    depth--
                    if (depth == 0) return i
                }
            }
            return text.lastIndex
        }

        private fun computeLineStarts(text: String): IntArray {
            val starts = ArrayList<Int>(128)
            starts += 0
            for (idx in text.indices) {
                if (text[idx] == '\n') starts += idx + 1
            }
            return starts.toIntArray()
        }

        private fun lineNumberAt(lineStarts: IntArray, offset: Int): Int {
            var lo = 0
            var hi = lineStarts.lastIndex
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                if (lineStarts[mid] <= offset) lo = mid + 1 else hi = mid - 1
            }
            return hi + 1
        }

        private fun stripCommentsAndStringsPreservingLines(src: String): String {
            val out = StringBuilder(src.length)
            var i = 0
            val n = src.length
            while (i < n) {
                val c = src[i]
                if (c == '"' && i + 2 < n && src[i + 1] == '"' && src[i + 2] == '"') {
                    out.append("   ")
                    i += 3
                    while (i < n) {
                        if (src[i] == '"' && i + 2 < n && src[i + 1] == '"' && src[i + 2] == '"') {
                            out.append("   ")
                            i += 3
                            break
                        }
                        out.append(if (src[i] == '\n') '\n' else ' ')
                        i++
                    }
                    continue
                }
                if (c == '"') {
                    out.append(' ')
                    i++
                    while (i < n) {
                        val sc = src[i]
                        if (sc == '\\' && i + 1 < n) {
                            out.append(if (src[i + 1] == '\n') " \n" else "  ")
                            i += 2
                            continue
                        }
                        out.append(if (sc == '\n') '\n' else ' ')
                        i++
                        if (sc == '"' || sc == '\n') break
                    }
                    continue
                }
                if (c == '\'') {
                    out.append(' ')
                    i++
                    while (i < n) {
                        val sc = src[i]
                        if (sc == '\\' && i + 1 < n) {
                            out.append("  ")
                            i += 2
                            continue
                        }
                        out.append(if (sc == '\n') '\n' else ' ')
                        i++
                        if (sc == '\'' || sc == '\n') break
                    }
                    continue
                }
                if (c == '/' && i + 1 < n && src[i + 1] == '/') {
                    while (i < n && src[i] != '\n') {
                        out.append(' ')
                        i++
                    }
                    continue
                }
                if (c == '/' && i + 1 < n && src[i + 1] == '*') {
                    var depth = 1
                    out.append("  ")
                    i += 2
                    while (i < n && depth > 0) {
                        if (src[i] == '/' && i + 1 < n && src[i + 1] == '*') {
                            depth++
                            out.append("  ")
                            i += 2
                        } else if (src[i] == '*' && i + 1 < n && src[i + 1] == '/') {
                            depth--
                            out.append("  ")
                            i += 2
                        } else {
                            out.append(if (src[i] == '\n') '\n' else ' ')
                            i++
                        }
                    }
                    continue
                }
                out.append(c)
                i++
            }
            return out.toString()
        }
    }

    @Test
    fun allNextAppRootTests_provideOfflineImageLoader() {
        val moduleDir = resolveHipdaModuleDir()
        val (scannedPaths, violations) = scanDirectory(moduleDir)
        val expectedTargets = listOf(
            "src/test/java/net/jejer/hipda/feature/threaddetail/SameThreadRepeatJumpNavSeqTest.kt",
            "src/test/java/net/jejer/hipda/feature/app/NextAppTracerBulletTest.kt",
            "src/test/java/net/jejer/hipda/feature/app/ForumSwipeAccountSwitchRegressionTest.kt",
        )
        expectedTargets.forEach { target ->
            assertTrue("应扫描到 $target，实际文件数=${scannedPaths.size}", target in scannedPaths)
        }
        if (violations.isNotEmpty()) {
            fail(
                buildString {
                    appendLine("检测到未配置离线 ImageLoader 的 NextAppRoot 测试调用（共 ${violations.size} 处）：")
                    violations.forEach { appendLine("  - ${it.format()}") }
                },
            )
        }
    }

    @Test
    fun scanner_catchesMissingOrNullImageLoaderAndCustomHarness() {
        val badSource = """
            package test.bad

            class BadNextAppRootSamples {
                fun bareCallWithoutLoader() {
                    val harness = CustomLocalTestHarness()
                    NextAppRoot(
                        settingsFlow = harness.settings,
                        currentAccountFlow = harness.account,
                    )
                }

                fun explicitNullImageLoader() {
                    NextAppRoot(
                        settingsFlow = settings,
                        imageLoader = null,
                    )
                }
            }
        """.trimIndent()

        val violations = scanKotlinSource("BadNextAppRootSamples.kt", badSource)
        assertEquals(
            setOf("bareCallWithoutLoader", "explicitNullImageLoader"),
            violations.map { it.enclosingContext }.toSet(),
        )
    }

    @Test
    fun scanner_allowsExplicitLoaderLocalProviderAndMultiPaneTestHarness() {
        val goodSource = """
            package test.good

            class GoodNextAppRootSamples {
                fun explicitOfflineLoader() {
                    // 注释里的 NextAppRoot() 不应误报
                    NextAppRoot(
                        settingsFlow = settings,
                        imageLoader = OfflineTestImageLoader,
                    )
                }

                fun compositionLocalProviderLoader() {
                    CompositionLocalProvider(LocalHiImageLoader provides OfflineTestImageLoader) {
                        NextAppRoot(settingsFlow = settings)
                    }
                }

                fun multiPaneHarnessBacked() {
                    val harness = MultiPaneTestHarness()
                    NextAppRoot(settingsFlow = harness.settingsRepo.settings)
                }
            }
        """.trimIndent()

        val violations = scanKotlinSource("GoodNextAppRootSamples.kt", goodSource)
        assertTrue("合规写法应 0 违规，实际=$violations", violations.isEmpty())
    }
}
