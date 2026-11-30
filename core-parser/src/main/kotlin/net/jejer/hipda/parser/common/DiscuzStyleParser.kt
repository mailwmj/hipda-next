package net.jejer.hipda.parser.common

/**
 * Discuz! 帖子标题内联 `style` 属性纯 JVM 解析辅助（供 `ThreadListParser` 与 `SearchParser` 共用）。
 */
object DiscuzStyleParser {

    private val IMPORTANT_SUFFIX_REGEX = Regex("""\s*!\s*important\s*$""", RegexOption.IGNORE_CASE)

    fun extractStyleColor(styleAttr: String): String? = extractProperty(styleAttr, "color")

    fun isStyleBold(styleAttr: String): Boolean {
        val value = extractProperty(styleAttr, "font-weight") ?: return false
        if (value.equals("bold", ignoreCase = true) || value.equals("bolder", ignoreCase = true)) {
            return true
        }
        return value.all { it in '0'..'9' } && (value.toIntOrNull() ?: 0) >= 600
    }

    private fun extractProperty(styleAttr: String, propertyName: String): String? {
        if (styleAttr.isBlank()) return null
        var matched: String? = null
        for (declaration in styleAttr.split(';')) {
            val colonIndex = declaration.indexOf(':')
            if (colonIndex <= 0) continue
            val property = declaration.substring(0, colonIndex).trim()
            if (property.equals(propertyName, ignoreCase = true)) {
                val value = declaration.substring(colonIndex + 1).trim().replace(IMPORTANT_SUFFIX_REGEX, "").trim()
                if (value.isNotEmpty()) matched = value
            }
        }
        return matched
    }
}
