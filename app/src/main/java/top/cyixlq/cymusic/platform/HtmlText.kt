package top.cyixlq.cymusic.platform

/**
 * 平台文本里的 HTML 实体解码（各平台通用）。
 *
 * 酷我、QQ 音乐等接口的歌名/歌单名常带 `&amp;`、`&#32;`（空格）、`&#45;`（连字符）
 * 这类转义，未解码会在界面上原样显示。这里只处理实体，不解析任何标签。
 */
object HtmlText {

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
    )
    private val ENTITY = Regex("""&(#x[0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")

    fun decode(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return ENTITY.replace(raw) { match ->
            val body = match.groupValues[1]
            when {
                body.startsWith("#x") -> body.substring(2).toIntOrNull(16)?.let(::codePointToString) ?: match.value
                body.startsWith("#") -> body.substring(1).toIntOrNull()?.let(::codePointToString) ?: match.value
                else -> NAMED[body] ?: match.value
            }
        }
    }

    private fun codePointToString(codePoint: Int): String? =
        if (Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint)) else null
}
