package net.jejer.hipda.feature.threaddetail.interact

private val LABEL_COLON = Regex("""^(单选投票|多选投票|距结束还有)\s*[:：]\s*""")
private val LIMIT_PREFIX = Regex("""^(多选投票)：[(（]\s*最多可选\s*\d+\s*项\s*[)）]\s*[,，]?\s*""")
private val TITLE_COMMA = Regex("""(?<=[\u4e00-\u9fff])\s*,\s*""")

internal fun formatPollTitle(raw: String): String = raw
    .replaceFirst(LABEL_COLON, "$1：")
    .replaceFirst(LIMIT_PREFIX, "$1：")
    .replace(TITLE_COMMA, "，")
    .trimEnd('：', '，')

internal fun formatPollTimer(raw: String): String = raw.replaceFirst(LABEL_COLON, "$1：")
