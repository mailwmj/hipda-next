package net.jejer.hipda.feature.common

import java.io.File
import javax.xml.parsers.SAXParserFactory
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.xml.sax.Attributes
import org.xml.sax.Locator
import org.xml.sax.helpers.DefaultHandler

class CopyTerminologyScanTest {

    data class AllowlistEntry(
        val relativePath: String,
        val resourceName: String,
        val matchedRule: String,
        val reason: String,
    )

    data class Violation(
        val relativePath: String,
        val line: Int,
        val resourceName: String,
        val rule: String,
        val matchedText: String,
        val value: String,
    ) {
        fun format(): String =
            "$relativePath:$line [$resourceName]: 命中禁用规则 [$rule]（匹配 \"$matchedText\"，原文 \"$value\"）"
    }

    data class ScanReport(
        val scannedFiles: List<String>,
        val unexpectedViolations: List<Violation>,
        val staleAllowlistEntries: List<AllowlistEntry>,
    ) {
        fun assertClean() {
            val messages = buildList {
                unexpectedViolations.forEach { add(it.format()) }
                staleAllowlistEntries.forEach { entry ->
                    add(
                        "白名单条目已无对应违规，白名单只能缩短，请立即删除：${entry.relativePath} " +
                            "[${entry.resourceName} / ${entry.matchedRule}]（${entry.reason}）",
                    )
                }
            }
            if (messages.isNotEmpty()) {
                fail(
                    buildString {
                        appendLine("文案术语与错误泄漏扫描失败（共 ${messages.size} 项）：")
                        messages.forEach { appendLine("  - $it") }
                    },
                )
            }
        }
    }

    companion object {
        private val ALLOWLIST: List<AllowlistEntry> = emptyList()

        val FORBIDDEN_PHRASES: List<String> = listOf(
            "回帖",
            "回复帖子",
            "发表新帖",
            "发表主题",
            "发布新帖",
            "发布帖子",
            "按发表排序",
            "按发表时间排序",
            "引用回帖",
            "私信",
            "站内信",
            "信息提醒",
            "消息提醒",
            "帖子提醒",
            "消息通知",
            "只看主帖作者",
            "只看该作者",
            "只查看该作者",
            "搜索帖子",
            "他的帖子",
            "版面",
            "浏览记录",
            "屏蔽列表",
            "注销",
            "清除账号",
            "退出并清除",
            "没有数据",
            "暂无数据",
            "请稍候",
            "正在处理",
        )

        /** 楼层误用正则：检出 `第3层`/`5层`/`%1$d层`/`%d层`，不误报 `楼层`/`层级`/`图层`。 */
        val FLOOR_MISUSE_REGEX: Regex = Regex("""(?:第\s*)?(?:\d+|%\d*\$?[ds])\s*层""")

        /** 异常类名泄漏正则（覆盖 `IOException`/`SocketTimeoutException` 及裸 `Exception`/`Throwable`）。 */
        val EXCEPTION_CLASS_REGEX: Regex = Regex("""\b(?:[A-Z][A-Za-z0-9_]*)?(?:Exception|Throwable)\b""")

        /** HTTP 状态码模板泄漏正则。 */
        val HTTP_STATUS_TEMPLATE_REGEX: Regex = Regex("""(?:HTTP\s*[45]\d{2}|错误代码\s*\(\s*\d{3}\s*\))""")

        private val FEATURE_FILE = Regex("strings_[a-z][a-z0-9_]*\\.xml")
        private val HALF_WIDTH_SEPARATOR = Regex("""(?<=\p{IsHan})[,;:?]|[,;:?](?=\p{IsHan})""")
        private val BBCODE = Regex("""\[/?(?:attach(?:img)?|img|quote|url|color|size|code)(?:=[^\]]*)?]""", RegexOption.IGNORE_CASE)

        private fun resolveHipdaModuleDir(): File {
            val candidates = listOf(File("."), File("hipda"))
            return candidates.firstOrNull { dir ->
                File(dir, "src/main/res/values").isDirectory && File(dir, "src/debug/res/values").isDirectory
            } ?: error("无法定位 hipda 模块目录（当前工作目录：${File(".").absolutePath}）")
        }

        internal fun collectTargetXmlFiles(moduleDir: File): List<File> {
            return moduleDir.resolve("src").listFiles().orEmpty()
                .flatMap { it.resolve("res").listFiles().orEmpty().toList() }
                .filter { it.isDirectory && (it.name == "values" || it.name.startsWith("values-")) }
                .flatMap { it.listFiles().orEmpty().toList() }
                .filter { it.isFile && it.extension == "xml" }
                .sortedBy { it.relativeTo(moduleDir).invariantSeparatorsPath }
        }

        internal fun scanDirectory(
            moduleDir: File,
            allowlist: List<AllowlistEntry> = ALLOWLIST,
        ): ScanReport {
            val files = collectTargetXmlFiles(moduleDir)
            val sources = linkedMapOf<String, String>()
            for (file in files) {
                val rel = file.relativeTo(moduleDir).invariantSeparatorsPath
                sources[rel] = file.readText()
            }
            return scanXmlMap(sources = sources, allowlist = allowlist)
        }

        internal fun scanXmlMap(
            sources: Map<String, String>,
            allowlist: List<AllowlistEntry> = emptyList(),
        ): ScanReport {
            val violations = mutableListOf<Violation>()
            for ((relPath, xml) in sources) {
                violations += scanXmlContent(relPath, xml)
            }

            val remainingAllowlist = allowlist.toMutableList()
            val unexpected = mutableListOf<Violation>()
            for (v in violations) {
                val idx = remainingAllowlist.indexOfFirst {
                    it.relativePath == v.relativePath &&
                        it.resourceName == v.resourceName &&
                        it.matchedRule == v.rule
                }
                if (idx >= 0) {
                    remainingAllowlist.removeAt(idx)
                } else {
                    unexpected += v
                }
            }
            return ScanReport(
                scannedFiles = sources.keys.toList(),
                unexpectedViolations = unexpected,
                staleAllowlistEntries = remainingAllowlist.toList(),
            )
        }

        internal fun scanXmlContent(relativePath: String, rawXml: String): List<Violation> {
            val violations = mutableListOf<Violation>()
            val parser = SAXParserFactory.newInstance().apply {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }.newSAXParser()
            parser.parse(rawXml.byteInputStream(), object : DefaultHandler() {
                private lateinit var location: Locator
                private var container: String? = null
                private var resource: String? = null
                private var startLine = 0
                private val text = StringBuilder()

                override fun setDocumentLocator(locator: Locator) {
                    location = locator
                }

                override fun startElement(uri: String, local: String, tag: String, attrs: Attributes) {
                    when (tag) {
                        "plurals", "string-array" -> container = attrs.getValue("name")
                        "string", "item" -> {
                            val name = if (tag == "string" || attrs.getValue("type") == "string") {
                                attrs.getValue("name")
                            } else {
                                container
                            } ?: return
                            resource = name
                            startLine = location.lineNumber
                            text.clear()
                        }
                    }
                }

                override fun characters(ch: CharArray, start: Int, length: Int) {
                    if (resource != null) text.append(ch, start, length)
                }

                override fun endElement(uri: String, local: String, tag: String) {
                    when (tag) {
                        "plurals", "string-array" -> container = null
                        "string", "item" -> {
                            val name = resource ?: return
                            violations += checkEntry(relativePath, startLine, name, text.toString().trim())
                            resource = null
                        }
                    }
                }
            })
            return violations
        }

        private fun checkEntry(
            relativePath: String,
            line: Int,
            resourceName: String,
            value: String,
        ): List<Violation> {
            val hits = mutableListOf<Violation>()
            val fileName = relativePath.substringAfterLast('/')
            if (!FEATURE_FILE.matches(fileName)) {
                hits += Violation(relativePath, line, resourceName, "strings_<feature>.xml", fileName, value)
            }
            for (mark in value.filter { it == '！' || it == '!' }) {
                hits += Violation(relativePath, line, resourceName, "感叹号", mark.toString(), value)
            }
            for (match in HALF_WIDTH_SEPARATOR.findAll(value)) {
                hits += Violation(relativePath, line, resourceName, "中文标点", match.value, value)
            }
            for (match in BBCODE.findAll(value)) {
                hits += Violation(relativePath, line, resourceName, "BBCode", match.value, value)
            }
            for (phrase in FORBIDDEN_PHRASES) {
                if (value.contains(phrase)) {
                    hits += Violation(relativePath, line, resourceName, phrase, phrase, value)
                }
            }
            for (m in FLOOR_MISUSE_REGEX.findAll(value)) {
                hits += Violation(relativePath, line, resourceName, "楼层误用(第N层/N层)", m.value, value)
            }
            for (m in EXCEPTION_CLASS_REGEX.findAll(value)) {
                hits += Violation(relativePath, line, resourceName, "异常类名泄漏", m.value, value)
            }
            for (m in HTTP_STATUS_TEMPLATE_REGEX.findAll(value)) {
                hits += Violation(relativePath, line, resourceName, "HTTP状态码模板泄漏", m.value, value)
            }
            return hits
        }
    }

    @Test
    fun misplacedOrStyledCopyCannotBypassChecks() {
        val xml = """
            <resources>
                <string name="styled">回<b>帖</b></string>
                <item type="string" name="alias">私&#x4fe1;</item>
                <string name="shout">登录失败！</string>
                <string name="markup">不支持 [attachimg]</string>
                <style name="Theme"><item name="test">回帖</item></style>
                <string name="normal">回复</string>
            </resources>
        """.trimIndent()
        val hits = scanXmlMap(mapOf("src/main/res/values/other.xml" to xml)).unexpectedViolations
        assertEquals(setOf("alias", "styled", "shout", "markup", "normal"), hits.map { it.resourceName }.toSet())
        assertEquals(
            setOf("回帖", "私信", "感叹号", "BBCode"),
            hits.filter { it.rule != "strings_<feature>.xml" }.map { it.rule }.toSet(),
        )
    }

    @Test
    fun chineseSeparatorsAreFullWidthWithoutChangingTimesOrLinks() {
        val xml = """
            <resources>
                <string name="time">时间：12:30</string>
                <string name="link">https://example.org:8080/</string>
                <string name="prompt">确认:删除,继续?</string>
            </resources>
        """.trimIndent()
        val hits = scanXmlContent("src/main/res/values/strings_test.xml", xml)
        assertEquals(listOf(":", ",", "?"), hits.map { it.matchedText })
        assertTrue(hits.all { it.resourceName == "prompt" && it.rule == "中文标点" })
    }

    @Test
    fun mainAndDebugStringResources_passTerminologyAndErrorLeakScan() {
        val moduleDir = resolveHipdaModuleDir()
        val report = scanDirectory(moduleDir, ALLOWLIST)
        assertTrue(
            "应扫描到 src/main/res/values/strings_common.xml，实际：${report.scannedFiles}",
            "src/main/res/values/strings_common.xml" in report.scannedFiles,
        )
        assertTrue(
            "应扫描到 src/debug/res/values/strings_preview.xml，实际：${report.scannedFiles}",
            "src/debug/res/values/strings_preview.xml" in report.scannedFiles,
        )
        assertTrue("src/main/res/values/strings_app.xml" in report.scannedFiles)
        report.assertClean()
    }

    @Test
    fun scanner_catchesForbiddenPhrasesPluralsSingleQuotesCdataAndValuesQualifiers() {
        val badXml = """
            <resources>
                <string name="bad_reply">快速回帖</string>
                <string name="bad_new_thread">发表新帖</string>
                <string name='bad_single_quote'>查看站内信</string>
                <string name="bad_wait">请稍候…</string>
                <string name="bad_floor_1">第3层引用</string>
                <string name="bad_floor_2">共 5层</string>
                <string name="bad_floor_3">%1${'$'}d层</string>
                <string name="bad_floor_4">跳转%d层</string>
                <string name="bad_exception">发生 SocketTimeoutException</string>
                <string name="bad_throwable">未知 Throwable</string>
                <string name="bad_cdata"><![CDATA[出现 IOException 故障]]></string>
                <string name="bad_http">请求失败 HTTP 403</string>
                <string name="bad_code">错误代码 (502)</string>
                <string-array name="bad_array">
                    <item>只看该作者</item>
                </string-array>
                <plurals name='bad_plurals'>
                    <item quantity="other">共 %d层</item>
                </plurals>
            </resources>
        """.trimIndent()

        val violations = scanXmlContent("src/main/res/values-zh-rCN/strings_bad.xml", badXml)
        val byResource = violations.associateBy { it.resourceName }

        assertEquals("回帖", byResource["bad_reply"]?.rule)
        assertEquals("发表新帖", byResource["bad_new_thread"]?.rule)
        assertEquals("站内信", byResource["bad_single_quote"]?.rule)
        assertEquals("请稍候", byResource["bad_wait"]?.rule)
        assertEquals("楼层误用(第N层/N层)", byResource["bad_floor_1"]?.rule)
        assertEquals("楼层误用(第N层/N层)", byResource["bad_floor_2"]?.rule)
        assertEquals("楼层误用(第N层/N层)", byResource["bad_floor_3"]?.rule)
        assertEquals("楼层误用(第N层/N层)", byResource["bad_floor_4"]?.rule)
        assertEquals("异常类名泄漏", byResource["bad_exception"]?.rule)
        assertEquals("异常类名泄漏", byResource["bad_throwable"]?.rule)
        assertEquals("异常类名泄漏", byResource["bad_cdata"]?.rule)
        assertEquals("HTTP状态码模板泄漏", byResource["bad_http"]?.rule)
        assertEquals("HTTP状态码模板泄漏", byResource["bad_code"]?.rule)
        assertEquals("只看该作者", byResource["bad_array"]?.rule)
        assertEquals("楼层误用(第N层/N层)", byResource["bad_plurals"]?.rule)

        val tempModule = createTempDirectory("copy-scan-qualifiers").toFile()
        try {
            File(tempModule, "src/main/res/values").apply { mkdirs() }
                .resolve("strings.xml").writeText("<resources><string name=\"old\">回帖</string></resources>")
            File(tempModule, "src/main/res/values-zh-rCN").apply { mkdirs() }
                .resolve("strings_locale.xml").writeText("<resources><plurals name=\"p\"><item quantity=\"other\">私信</item></plurals></resources>")
            File(tempModule, "src/debug/res/values-night").apply { mkdirs() }
                .resolve("strings_debug_night.xml").writeText("<resources><string name=\"d\">正在处理</string></resources>")

            val dirReport = scanDirectory(tempModule, allowlist = emptyList())
            assertEquals(
                listOf(
                    "src/debug/res/values-night/strings_debug_night.xml",
                    "src/main/res/values-zh-rCN/strings_locale.xml",
                    "src/main/res/values/strings.xml",
                ),
                dirReport.scannedFiles,
            )
            assertEquals(setOf("私信", "正在处理", "回帖", "strings_<feature>.xml"), dirReport.unexpectedViolations.map { it.rule }.toSet())
        } finally {
            tempModule.deleteRecursively()
        }
    }

    @Test
    fun scanner_doesNotFalsePositiveOnValidFloorAndLayerTermsAndEnforcesShrinkOnlyAllowlist() {
        val validXml = """
            <resources>
                <!-- 注释里的 回帖 第3层 IOException HTTP 500 不应误报 -->
                <string name="ok_floor">没有符合条件的楼层</string>
                <string name="ok_hierarchy">版块标题与页面层级</string>
                <string name="ok_layer">混合图层效果</string>
                <string name="ok_floor_badge">%1${'$'}d楼</string>
                <string name="ok_floor_title">第 1 楼 · 作者</string>
                <string name="ok_sort">按发帖排序</string>
                <string name="ok_account">账号信息</string>
                <plurals name="ok_plurals">
                    <item quantity="other">%d 个楼层</item>
                </plurals>
            </resources>
        """.trimIndent()

        val cleanReport = scanXmlMap(
            sources = mapOf("src/main/res/values/strings_valid.xml" to validXml),
        )
        cleanReport.assertClean()

        val staleEntry = AllowlistEntry(
            relativePath = "src/main/res/values/strings_valid.xml",
            resourceName = "ok_sort",
            matchedRule = "按发表排序",
            reason = "已修复条目",
        )
        val staleReport = scanXmlMap(
            sources = mapOf("src/main/res/values/strings_valid.xml" to validXml),
            allowlist = listOf(staleEntry),
        )
        assertEquals(listOf(staleEntry), staleReport.staleAllowlistEntries)
    }
}
