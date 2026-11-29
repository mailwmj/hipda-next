package net.jejer.hipda.testing

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 并发事件收集竞态源码扫描门禁（T1）：
 *
 * ViewModel 常先更新 `uiState`（如关闭编辑器、清掉 loading）再调用 `_events.tryEmit(...)`；
 * 当测试在独立协程里并发收集事件流到列表（`launch { ... .collect { events += it } }` 或
 * `.onEach { events += it }.launchIn(...)`），随后先用轮询等待某个状态条件
 * （`awaitCondition` / `waitUntil` / `waitUntilIdleAnd` / `awaitWallCondition` / `awaitViewModelCondition` / `while (...) delay(...)`）
 * 而未等待事件本身到达，就立即对该事件列表调用 `.single()` / `.first()` / `.last()` / `.size` / `.isEmpty()` /
 * `.filterIsInstance` 等断言，会在跨线程调度下偶发 `NoSuchElementException: List is empty` 或断言失败。
 *
 * 本测试扫描 `hipda/src/test/` 下全部 `.kt` 源码，发现上述模式立即报错并给出改法。
 */
class ConcurrentEventWaitScanTest {

    data class Violation(
        val relativePath: String,
        val testName: String,
        val listVar: String,
        val waitCall: String,
        val waitLine: Int,
        val readLine: Int,
        val readSnippet: String,
    ) {
        fun format(): String = buildString {
            append("$relativePath:$readLine [$testName]: ")
            append("在第 $waitLine 行调用 `$waitCall` 等待状态条件（未检查并发收集的事件列表 `$listVar`）后，")
            append("未等待事件到达便直接读取/断言 `$readSnippet`。")
            append("改法：在读取 `$listVar` 前显式等待事件本身到达（例如 `awaitCondition { $listVar.any { it is YourEvent } }` ")
            append("或把 `$listVar` 条件合并进 `waitUntil`），并保留原有 `.single()`/`.size` 断言；")
            append("或者改用单调度器 `StandardTestDispatcher` + `advanceUntilIdle()`/`runCurrent()` 确定性排空，")
            append("或使用 `CompletableDeferred` / Turbine `.test { awaitItem() }` 直接等待事件。")
        }
    }

    private data class CollectorBinding(
        val varName: String,
        val offsetInBody: Int,
    )

    private data class WaitOccurrence(
        val name: String,
        val startInBody: Int,
        val endInBody: Int,
        val predicateText: String,
    )

    companion object {
        private const val SELF_RELATIVE_PATH =
            "src/test/java/net/jejer/hipda/testing/ConcurrentEventWaitScanTest.kt"

        private val TEST_ANNOTATION_REGEX = Regex("""@Test\b""")
        private val FUN_SIGNATURE_REGEX = Regex("""\bfun\s+(`[^`]+`|[A-Za-z_][A-Za-z0-9_]*)\s*\(""")
        private val LAUNCH_REGEX = Regex("""\blaunch\b""")
        private val ON_EACH_REGEX = Regex("""\.\s*onEach\b""")
        private val COLLECT_CALL_REGEX = Regex("""\.\s*collect(?:Latest)?\b""")
        private val LAUNCH_IN_REGEX = Regex("""\.\s*launchIn\s*\(""")
        private val LIST_MUTATION_REGEX = Regex(
            """\b([A-Za-z_][A-Za-z0-9_]*)\s*(?:\+=|\.\s*(?:add|addAll)\s*\()""",
        )
        private val COLLECT_METHOD_REF_REGEX = Regex(
            """\.\s*collect(?:Latest)?\s*\(\s*([A-Za-z_][A-Za-z0-9_]*)\s*::\s*add\s*\)""",
        )
        private val NAMED_WAIT_REGEX = Regex(
            """\b(awaitCondition|awaitViewModelCondition|awaitWallCondition|waitUntilIdleAnd|waitUntil)\b""",
        )
        private val WHILE_REGEX = Regex("""\bwhile\b""")
        private val POLL_SLEEP_REGEX = Regex("""\b(?:delay|sleep|yield)\s*\(""")
        private val DRAIN_REGEX = Regex("""\b(?:advanceUntilIdle|runCurrent)\s*\(""")
        private val ASSERT_CALL_REGEX = Regex("""\bassert[A-Za-z0-9_]*\s*\(""")

        private val IGNORED_IDENTIFIERS = setOf("it", "this", "super", "return", "throw")

        private fun resolveHipdaModuleDir(): File {
            val candidates = listOf(File("."), File("hipda"))
            return candidates.firstOrNull { dir ->
                File(dir, "src/test/java").isDirectory
            } ?: error("无法定位 hipda 模块目录（当前工作目录：${File(".").absolutePath}）")
        }

        internal fun scanDirectory(moduleDir: File): Pair<List<String>, List<Violation>> {
            val testRoot = File(moduleDir, "src/test")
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

            for (testMatch in TEST_ANNOTATION_REGEX.findAll(clean)) {
                val (testName, bodyStart, bodyEnd) = findTestBody(clean, testMatch.range.last + 1) ?: continue
                val body = clean.substring(bodyStart, bodyEnd + 1)

                val collectors = findConcurrentCollectors(body)
                if (collectors.isEmpty()) continue

                val waits = findPollingWaits(body)
                if (waits.isEmpty()) continue

                for (collector in collectors) {
                    val v = collector.varName
                    val varWordRegex = Regex("""\b${Regex.escape(v)}\b""")
                    val clearRegex = Regex("""\b${Regex.escape(v)}\s*\.\s*clear\s*\(""")
                    val queryReadRegex = Regex(
                        """\b${Regex.escape(v)}\s*\.\s*(?:filterIsInstance|filter|single|singleOrNull|first|firstOrNull|last|lastOrNull|size|count|isEmpty|isNotEmpty|any|none|contains|containsAll|indexOf|elementAt|get)\b""",
                    )
                    val indexReadRegex = Regex("""\b${Regex.escape(v)}\s*\[""")

                    val waitsAfterCollector = waits.filter { it.startInBody > collector.offsetInBody }
                    var awaitedSinceReset = false

                    for (wi in waitsAfterCollector.indices) {
                        val wait = waitsAfterCollector[wi]
                        val nextBound = if (wi + 1 < waitsAfterCollector.size) {
                            waitsAfterCollector[wi + 1].startInBody
                        } else {
                            body.length
                        }
                        val waitMentionsVar = varWordRegex.containsMatchIn(wait.predicateText)
                        val segmentRaw = body.substring((wait.endInBody + 1).coerceAtMost(nextBound), nextBound)

                        if (waitMentionsVar) {
                            awaitedSinceReset = true
                            if (clearRegex.containsMatchIn(segmentRaw)) {
                                awaitedSinceReset = false
                            }
                            continue
                        }

                        // 在下一个等待或确定性调度排空/清空之前，检查对该事件列表的立即读取或断言
                        val stopOffset = listOfNotNull(
                            DRAIN_REGEX.find(segmentRaw)?.range?.first,
                            clearRegex.find(segmentRaw)?.range?.first,
                        ).minOrNull() ?: segmentRaw.length
                        val segment = segmentRaw.substring(0, stopOffset)

                        val hit = findPrematureRead(
                            segment = segment,
                            varWordRegex = varWordRegex,
                            queryReadRegex = queryReadRegex,
                            indexReadRegex = indexReadRegex,
                            allowNonAssertIndexRead = awaitedSinceReset,
                        )
                        if (hit != null) {
                            val (offsetInSegment, snippet) = hit
                            val waitLine = lineNumberAt(lineStarts, bodyStart + wait.startInBody)
                            val readLine = lineNumberAt(lineStarts, bodyStart + wait.endInBody + 1 + offsetInSegment)
                            violations += Violation(
                                relativePath = relativePath,
                                testName = testName,
                                listVar = v,
                                waitCall = wait.name,
                                waitLine = waitLine,
                                readLine = readLine,
                                readSnippet = snippet,
                            )
                        }

                        if (clearRegex.containsMatchIn(segmentRaw)) {
                            awaitedSinceReset = false
                        }
                    }
                }
            }

            return violations
                .distinctBy { Triple(it.relativePath, it.readLine, it.listVar) }
                .sortedWith(compareBy<Violation>({ it.relativePath }, { it.readLine }, { it.listVar }))
        }

        private fun findPrematureRead(
            segment: String,
            varWordRegex: Regex,
            queryReadRegex: Regex,
            indexReadRegex: Regex,
            allowNonAssertIndexRead: Boolean,
        ): Pair<Int, String>? {
            val candidates = mutableListOf<Pair<Int, String>>()

            queryReadRegex.find(segment)?.let { m ->
                candidates += m.range.first to m.value
            }

            for (assertMatch in ASSERT_CALL_REGEX.findAll(segment)) {
                val openParen = segment.indexOf('(', assertMatch.range.first)
                if (openParen < 0) continue
                val closeParen = findBalanced(segment, openParen, '(', ')')
                val argsText = segment.substring(openParen, closeParen + 1)
                if (varWordRegex.containsMatchIn(argsText)) {
                    candidates += assertMatch.range.first to "${assertMatch.value.trimEnd('(')}(...)"
                    break
                }
            }

            if (!allowNonAssertIndexRead) {
                indexReadRegex.find(segment)?.let { m ->
                    candidates += m.range.first to "${m.value}...]"
                }
            }

            return candidates.minByOrNull { it.first }
        }

        private fun findTestBody(clean: String, startOffset: Int): Triple<String, Int, Int>? {
            val searchLimit = (startOffset + 600).coerceAtMost(clean.length)
            val funMatch = FUN_SIGNATURE_REGEX.find(clean.substring(startOffset, searchLimit)) ?: return null
            val name = funMatch.groupValues[1].trim('`')
            val openParen = startOffset + funMatch.range.last
            val closeParen = findBalanced(clean, openParen, '(', ')')

            // 找到参数列表后第一个顶层 `{`（兼容普通块体与 `= runBlocking { ... }` / `= runTest(...) { ... }`）
            var i = closeParen + 1
            var parenDepth = 0
            while (i < clean.length) {
                when (clean[i]) {
                    '(' -> parenDepth++
                    ')' -> if (parenDepth > 0) parenDepth--
                    '{' -> if (parenDepth == 0) {
                        val closeBrace = findBalanced(clean, i, '{', '}')
                        return Triple(name, i, closeBrace)
                    }
                    else -> Unit
                }
                i++
            }
            return null
        }

        private fun findConcurrentCollectors(body: String): List<CollectorBinding> {
            val found = linkedMapOf<String, Int>()

            // 1) `launch(...) { ... .collect { events += it } }` / `launch { flow.collect(events::add) }`
            for (launchMatch in LAUNCH_REGEX.findAll(body)) {
                val blockRange = findTrailingLambdaBlock(body, launchMatch.range.last + 1) ?: continue
                val block = body.substring(blockRange.first, blockRange.last + 1)
                if (!COLLECT_CALL_REGEX.containsMatchIn(block)) continue
                extractMutatedListVars(block).forEach { v ->
                    found.putIfAbsent(v, launchMatch.range.first)
                }
            }

            // 2) `.onEach { events += it }.launchIn(scope)`
            for (onEachMatch in ON_EACH_REGEX.findAll(body)) {
                val blockRange = findTrailingLambdaBlock(body, onEachMatch.range.last + 1) ?: continue
                val afterEnd = (blockRange.last + 1 + 120).coerceAtMost(body.length)
                val tail = body.substring(blockRange.last + 1, afterEnd)
                if (!LAUNCH_IN_REGEX.containsMatchIn(tail)) continue
                val block = body.substring(blockRange.first, blockRange.last + 1)
                extractMutatedListVars(block).forEach { v ->
                    found.putIfAbsent(v, onEachMatch.range.first)
                }
            }

            return found.entries.map { CollectorBinding(it.key, it.value) }
        }

        private fun extractMutatedListVars(block: String): List<String> {
            val vars = linkedSetOf<String>()
            for (m in LIST_MUTATION_REGEX.findAll(block)) {
                val name = m.groupValues[1]
                if (name !in IGNORED_IDENTIFIERS) vars += name
            }
            for (m in COLLECT_METHOD_REF_REGEX.findAll(block)) {
                val name = m.groupValues[1]
                if (name !in IGNORED_IDENTIFIERS) vars += name
            }
            return vars.toList()
        }

        private fun findPollingWaits(body: String): List<WaitOccurrence> {
            val waits = mutableListOf<WaitOccurrence>()

            // 1) 常见轮询等待辅助函数：`awaitCondition { ... }` / `waitUntil(...) { ... }` 等
            for (m in NAMED_WAIT_REGEX.findAll(body)) {
                // 跳过辅助函数自身定义（如 `private fun awaitCondition(...)`）
                val prefixStart = (m.range.first - 16).coerceAtLeast(0)
                if (Regex("""\bfun\s+$""").containsMatchIn(body.substring(prefixStart, m.range.first))) continue

                var idx = skipWhitespace(body, m.range.last + 1)
                var parenRange: IntRange? = null
                if (idx < body.length && body[idx] == '(') {
                    val closeParen = findBalanced(body, idx, '(', ')')
                    parenRange = idx..closeParen
                    idx = skipWhitespace(body, closeParen + 1)
                }
                if (idx < body.length && body[idx] == '{') {
                    val closeBrace = findBalanced(body, idx, '{', '}')
                    waits += WaitOccurrence(
                        name = m.groupValues[1],
                        startInBody = m.range.first,
                        endInBody = closeBrace,
                        predicateText = body.substring(idx, closeBrace + 1),
                    )
                } else if (parenRange != null) {
                    waits += WaitOccurrence(
                        name = m.groupValues[1],
                        startInBody = m.range.first,
                        endInBody = parenRange.last,
                        predicateText = body.substring(parenRange.first, parenRange.last + 1),
                    )
                }
            }

            // 2) 内联轮询循环：`while (!cond) { delay(...) / Thread.sleep(...) }`
            for (m in WHILE_REGEX.findAll(body)) {
                val openParen = skipWhitespace(body, m.range.last + 1)
                if (openParen >= body.length || body[openParen] != '(') continue
                val closeParen = findBalanced(body, openParen, '(', ')')
                val afterCond = skipWhitespace(body, closeParen + 1)
                if (afterCond >= body.length) continue
                val loopEnd: Int
                val loopBody: String
                if (body[afterCond] == '{') {
                    loopEnd = findBalanced(body, afterCond, '{', '}')
                    loopBody = body.substring(afterCond, loopEnd + 1)
                } else {
                    val lineEnd = body.indexOf('\n', afterCond).let { if (it < 0) body.length - 1 else it }
                    loopEnd = lineEnd
                    loopBody = body.substring(afterCond, loopEnd + 1)
                }
                if (POLL_SLEEP_REGEX.containsMatchIn(loopBody)) {
                    waits += WaitOccurrence(
                        name = "while",
                        startInBody = m.range.first,
                        endInBody = loopEnd,
                        predicateText = body.substring(openParen, closeParen + 1),
                    )
                }
            }

            return waits.sortedBy { it.startInBody }
        }

        private fun findTrailingLambdaBlock(text: String, afterName: Int): IntRange? {
            var idx = skipWhitespace(text, afterName)
            if (idx < text.length && text[idx] == '(') {
                idx = findBalanced(text, idx, '(', ')') + 1
                idx = skipWhitespace(text, idx)
            }
            if (idx >= text.length || text[idx] != '{') return null
            val closeBrace = findBalanced(text, idx, '{', '}')
            return idx..closeBrace
        }

        private fun skipWhitespace(text: String, start: Int): Int {
            var i = start
            while (i < text.length && text[i].isWhitespace()) i++
            return i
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

        /**
         * 剥离 `//`、`/* ... */` 注释与字符串/字符字面量内容并保留全部换行，确保行号精确且不被注释/断言文案干扰。
         */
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
    fun allUnitTests_doNotAssertConcurrentlyCollectedEventsAfterStateOnlyWait() {
        val moduleDir = resolveHipdaModuleDir()
        val (scannedPaths, violations) = scanDirectory(moduleDir)
        val editPostTestPath = "src/test/java/net/jejer/hipda/feature/compose/EditPostMockWebServerAndDraftTest.kt"
        assertTrue(
            "应扫描到 $editPostTestPath，实际扫描文件数=${scannedPaths.size}",
            editPostTestPath in scannedPaths,
        )
        if (violations.isNotEmpty()) {
            fail(
                buildString {
                    appendLine("检测到「等状态后立即断言并发收集事件」潜在竞态（共 ${violations.size} 处）：")
                    violations.forEach { appendLine("  - ${it.format()}") }
                },
            )
        }
    }

    @Test
    fun scanner_catchesPrematureEventReadsAcrossWaitHelpersAndCollectionOps() {
        val badSource = """
            package test.bad

            import org.junit.Test

            class BadEventRaceSamples {
                @Test
                fun awaitConditionThenSingle() = runBlocking {
                    val events = CopyOnWriteArrayList<Any>()
                    val job = scope.launch { vm.events.collect { events += it } }
                    vm.submit()
                    awaitCondition { !vm.uiState.value.isOpen }
                    val ev = events.filterIsInstance<String>().single()
                }

                @Test
                fun waitUntilThenAssertEqualsAndFirst() {
                    val events = mutableListOf<String>()
                    val job = scope.launch { vm.events.collect(events::add) }
                    vm.submit()
                    waitUntil(timeoutMillis = 5_000L) { vm.uiState.value.done }
                    assertEquals(listOf("ok"), events)
                }

                @Test
                fun inlineWhileDelayThenLastAndOnEachLaunchIn() = runBlocking {
                    val emitted = CopyOnWriteArrayList<String>()
                    vm.events.onEach { emitted.add(it) }.launchIn(scope)
                    vm.submit()
                    while (!vm.uiState.value.done) { delay(20) }
                    val last = emitted.last()
                }

                @Test
                fun awaitConditionThenUnawaitedIndexRead() = runBlocking {
                    val tokens = CopyOnWriteArrayList<String>()
                    scope.launch { vm.snackbarEvents.collect { tokens += it } }
                    vm.remove()
                    awaitCondition { vm.uiState.value.items.isEmpty() }
                    vm.undo(tokens[0])
                }
            }
        """.trimIndent()

        val violations = scanKotlinSource("BadEventRaceSamples.kt", badSource)
        assertEquals(
            "4 个竞态样本均应被检出，实际：$violations",
            setOf(
                "awaitConditionThenSingle",
                "waitUntilThenAssertEqualsAndFirst",
                "inlineWhileDelayThenLastAndOnEachLaunchIn",
                "awaitConditionThenUnawaitedIndexRead",
            ),
            violations.map { it.testName }.toSet(),
        )
        assertTrue(
            "失败信息必须包含具体改法指引",
            violations.all {
                val msg = it.format()
                msg.contains("改法：") && msg.contains("awaitCondition")
            },
        )
    }

    @Test
    fun scanner_allowsEventWaitSingleSchedulerDrainAndPreviouslyAwaitedTokenLookup() {
        val goodSource = """
            package test.good

            import org.junit.Test

            class GoodEventWaitSamples {
                @Test
                fun waitsOnEventBeforeSingle() = runBlocking {
                    val events = CopyOnWriteArrayList<Any>()
                    val job = scope.launch { vm.events.collect { events += it } }
                    vm.submit()
                    awaitCondition { !vm.uiState.value.isOpen }
                    // 注释里的 events.single() 不应误报
                    val msg = "events.first() 字符串也不应误报"
                    awaitCondition { events.any { it is String } }
                    val ev = events.filterIsInstance<String>().single()
                }

                @Test
                fun waitsOnCombinedStateAndEvent() = runTest {
                    val events = mutableListOf<String>()
                    backgroundScope.launch { vm.events.collect { events += it } }
                    vm.markAllRead()
                    waitUntil { vm.uiState.value.unread == 0 && events.contains("done") }
                    assertEquals(1, events.size)
                }

                @Test
                fun singleSchedulerDrainBeforeAssertion() = runTest(dispatcher) {
                    val events = mutableListOf<String>()
                    launch { vm.events.collect { events += it } }
                    vm.submit()
                    awaitCondition { vm.uiState.value.step1 }
                    advanceUntilIdle()
                    assertEquals(1, events.size)
                }

                @Test
                fun reusesPreviouslyAwaitedTokenAfterDifferentEventWait() {
                    val emittedTokens = mutableListOf<String>()
                    val emittedErrors = mutableListOf<String>()
                    scope.launch(Dispatchers.Unconfined) {
                        vm.snackbarEvents.collect { ev ->
                            if (ev == "err") emittedErrors += ev else emittedTokens += ev
                        }
                    }
                    vm.remove()
                    waitUntilIdleAnd { emittedTokens.size == 1 }
                    vm.refresh()
                    waitUntilIdleAnd { !vm.uiState.value.isRefreshing && emittedErrors.isNotEmpty() }
                    vm.undo(emittedTokens[0])
                }
            }
        """.trimIndent()

        val violations = scanKotlinSource("GoodEventWaitSamples.kt", goodSource)
        assertTrue("合规写法应 0 违规，实际：$violations", violations.isEmpty())
    }

    /**
     * 自证测试：把真实 `EditPostMockWebServerAndDraftTest.kt` 中新加的 `awaitCondition { events.any { ... } }`
     * 在内存中撤回 1 行（还原回主分支 CI 46173461762 偶发失败时的写法），扫描器必须立即变红。
     */
    @Test
    fun mutationSelfProof_removingEventWaitInEditPostTestImmediatelyFailsScan() {
        val moduleDir = resolveHipdaModuleDir()
        val relPath = "src/test/java/net/jejer/hipda/feature/compose/EditPostMockWebServerAndDraftTest.kt"
        val realSource = File(moduleDir, relPath).readText(Charsets.UTF_8)
        assertTrue(
            "修复后的真实 EditPostMockWebServerAndDraftTest.kt 应零违规",
            scanKotlinSource(relPath, realSource).isEmpty(),
        )

        val waitLine = "awaitCondition { events.any { it is FullEditorEvent.PostEdited } }"
        assertTrue("真实源码应包含事件等待语句", realSource.contains(waitLine))
        val revertedSource = realSource.replace(waitLine, "")
        val violations = scanKotlinSource(relPath, revertedSource)
        assertTrue(
            "撤回事件等待后扫描器必须检出 EditPostMockWebServerAndDraftTest 竞态，实际：$violations",
            violations.any { it.listVar == "events" && it.waitCall == "awaitCondition" },
        )
    }
}
