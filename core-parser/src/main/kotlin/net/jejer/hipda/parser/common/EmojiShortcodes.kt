package net.jejer.hipda.parser.common

/** GitHub gemoji v4.1.0 的 db/emoji.json 展平为每行一个 alias 和对应的完整 Unicode 序列。 */
object EmojiShortcodes {
    private val aliases by lazy {
        val stream = javaClass.getResourceAsStream("/emoji/gemoji.tsv") ?: return@lazy emptyMap()
        stream.bufferedReader().useLines { lines ->
            lines.associate { it.substringBefore('\t') to it.substringAfter('\t') }
        }
    }

    // 引用、标题等纯文本也可能包含网址，先跳过完整链接，避免替换路径或查询参数。
    private val token = Regex("""(?i:https?://|www\.)[^\s<>"'，。！？]+|:([a-z0-9_+-]+):""")

    /** 短消息中与论坛表情重名的短码优先使用原有图片。 */
    fun expand(text: String, reserved: Set<String> = emptySet()): String {
        if (text.indexOf(':') == text.lastIndexOf(':')) return text
        return token.replace(text) { match ->
            val alias = match.groups[1]?.value
            if (alias == null || match.value in reserved) match.value else aliases[alias] ?: match.value
        }
    }
}
