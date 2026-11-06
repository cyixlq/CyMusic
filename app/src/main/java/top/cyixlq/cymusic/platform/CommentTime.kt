package top.cyixlq.cymusic.platform

/**
 * 把 Unix 秒时间戳转为可展示文本（各平台评论时间共用，M9 起从 kw 包提升到公共层）。
 *
 * 与对标一致：1 分钟内「刚刚」，1 小时内「N分钟前」，24 小时内「N小时前」，
 * 更早显示 `yyyy-MM-dd`。无法解析时返回空串，界面不展示时间。
 */
internal fun formatCommentTime(raw: String?, nowSeconds: Long): String {
    val seconds = raw?.toLongOrNull() ?: return ""
    if (seconds <= 0L) return ""
    val diff = nowSeconds - seconds
    if (diff < 0L) return formatDate(seconds)
    return when {
        diff < 60L -> "刚刚"
        diff < 3_600L -> "${diff / 60}分钟前"
        diff < 86_400L -> "${diff / 3_600}小时前"
        else -> formatDate(seconds)
    }
}

/** 毫秒时间戳版本（wy 等平台使用毫秒）。 */
internal fun formatCommentTimeMillis(raw: Long?, nowSeconds: Long): String {
    if (raw == null || raw <= 0L) return ""
    return formatCommentTime((raw / 1000).toString(), nowSeconds)
}

private fun formatDate(epochSeconds: Long): String {
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = epochSeconds * 1000 }
    return "%04d-%02d-%02d".format(
        calendar.get(java.util.Calendar.YEAR),
        calendar.get(java.util.Calendar.MONTH) + 1,
        calendar.get(java.util.Calendar.DAY_OF_MONTH),
    )
}
