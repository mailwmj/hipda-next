package net.jejer.hipda.parser.auth

import net.jejer.hipda.parser.common.DiscuzCommonParser
import net.jejer.hipda.parser.common.DiscuzTextDecoder
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser

/**
 * 登录页与登录 POST XML 响应的纯 JVM 解析器（对照旧 `LoginHelper.java:83-147`）。
 */
object LoginParser {

    private const val LOGIN_SUCCESS_MARKER = "欢迎您回来"
    private const val LOGIN_FAIL_MARKER = "登录失败"
    private const val ATTEMPTS_SUFFIX = "次"
    private const val DEFAULT_FORMHASH_ERROR = "无法获取登录凭据"
    private const val DEFAULT_LOGIN_FAIL_MESSAGE = "登录失败,请检查账户信息"

    private val REMAINING_ATTEMPTS_REGEX = Regex("""(\d+)\s*次""")
    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val CDATA_OR_COMMENT_REGEX = Regex(
        """<!\[CDATA\[(?:.*?]]>|.*)|<!--.*?-->""",
        setOf(RegexOption.DOT_MATCHES_ALL),
    )

    fun parseLoginPage(html: String): LoginFormParseResult = parseLoginPage(Jsoup.parse(html))

    fun parseLoginPage(doc: Document): LoginFormParseResult {
        val session = DiscuzCommonParser.parseSession(doc)
        if (session.isLoggedIn) {
            return LoginFormParseResult.AlreadyLoggedIn(
                session = session,
                logoutFormhash = DiscuzCommonParser.parseLogoutFormhash(doc),
            )
        }

        val formhash = DiscuzCommonParser.parseFormhash(doc)
        if (formhash != null) {
            return LoginFormParseResult.Ready(formhash)
        }

        val alertMessage = extractAlertTexts(doc, "div.alert_info").firstOrNull()
            ?: extractAlertTexts(doc, "div.alert_error").firstOrNull()
        if (alertMessage != null) {
            return LoginFormParseResult.SiteAlert(DiscuzTextDecoder.decodeDoubleEscapedEntities(alertMessage))
        }

        return LoginFormParseResult.FormUnavailable(DEFAULT_FORMHASH_ERROR)
    }

    fun parseLoginSubmitResponse(xml: String): LoginSubmitResult {
        if (xml.isBlank()) {
            return LoginSubmitResult.UnknownError("")
        }

        val visibleText = extractVisibleMessageText(xml)

        if (visibleText.contains(LOGIN_SUCCESS_MARKER)) {
            return LoginSubmitResult.Success(DiscuzTextDecoder.decodeDoubleEscapedEntities(visibleText))
        }
        if (visibleText.contains(LOGIN_FAIL_MARKER)) {
            return parseFailureFrom(visibleText)
        }

        val rawCandidate = stripCommentsOutsideCdata(xml)
        if (rawCandidate.contains(LOGIN_SUCCESS_MARKER)) {
            val message = visibleText.ifBlank { LOGIN_SUCCESS_MARKER }
            return LoginSubmitResult.Success(DiscuzTextDecoder.decodeDoubleEscapedEntities(message))
        }
        if (rawCandidate.contains(LOGIN_FAIL_MARKER)) {
            return parseFailureFrom(rawCandidate, rejectMarkup = true)
        }

        return LoginSubmitResult.UnknownError(cleanUnknownSnippet(visibleText))
    }

    private fun parseFailureFrom(
        source: String,
        rejectMarkup: Boolean = false,
    ): LoginSubmitResult.Failed {
        val failIndex = source.indexOf(LOGIN_FAIL_MARKER)
        val attemptsSuffixIndex = if (failIndex >= 0) source.indexOf(ATTEMPTS_SUFFIX, failIndex) else -1
        if (failIndex >= 0 && attemptsSuffixIndex >= failIndex) {
            val extracted = source.substring(failIndex, attemptsSuffixIndex + ATTEMPTS_SUFFIX.length)
            if (!rejectMarkup || (!extracted.contains('<') && !extracted.contains('>'))) {
                val remaining = REMAINING_ATTEMPTS_REGEX.find(extracted)?.groupValues?.get(1)?.toIntOrNull()
                return LoginSubmitResult.Failed(
                    message = DiscuzTextDecoder.decodeDoubleEscapedEntities(extracted),
                    remainingAttempts = remaining,
                )
            }
        }
        if (!rejectMarkup && failIndex >= 0) {
            val tail = WHITESPACE_REGEX.replace(
                DiscuzTextDecoder.decodeDoubleEscapedEntities(source.substring(failIndex)),
                " ",
            ).trim()
            val afterMarker = tail.removePrefix(LOGIN_FAIL_MARKER)
                .trimStart(' ', ',', '，', ':', '：', '、', '.', '。', '!', '！', '-', '—')
            if (afterMarker.isNotEmpty() && !tail.contains('<') && !tail.contains('>')) {
                return LoginSubmitResult.Failed(message = tail, remainingAttempts = null)
            }
        }
        return LoginSubmitResult.Failed(
            message = DEFAULT_LOGIN_FAIL_MESSAGE,
            remainingAttempts = null,
        )
    }

    private fun extractAlertTexts(doc: Document, selector: String): List<String> =
        doc.select(selector).mapNotNull { el ->
            el.clone().apply { select("a, script, style").remove() }.text().trim().ifEmpty { null }
        }

    private fun cleanUnknownSnippet(visibleText: String): String =
        WHITESPACE_REGEX.replace(DiscuzTextDecoder.decodeDoubleEscapedEntities(visibleText), " ").trim()

    private fun stripCommentsOutsideCdata(raw: String): String =
        CDATA_OR_COMMENT_REGEX.replace(raw) { match ->
            if (match.value.startsWith("<![CDATA[")) match.value else ""
        }

    private fun extractVisibleMessageText(xml: String): String {
        val xmlDoc = Jsoup.parse(xml, "", Parser.xmlParser())
        val rootElement = xmlDoc.select("root").lastOrNull()
        return if (rootElement != null) {
            val fragment = Jsoup.parseBodyFragment(rootElement.text())
            fragment.select("script, style").remove()
            fragment.body().text().trim()
        } else {
            val htmlDoc = Jsoup.parse(xml)
            htmlDoc.select("script, style").remove()
            val alertTexts = extractAlertTexts(htmlDoc, "div.alert_right, div.alert_info, div.alert_error")
            val alertText = alertTexts.firstOrNull {
                it.contains(LOGIN_SUCCESS_MARKER) || it.contains(LOGIN_FAIL_MARKER)
            } ?: alertTexts.firstOrNull()
            alertText ?: htmlDoc.body().text().trim().ifEmpty { htmlDoc.text().trim() }
        }
    }
}
