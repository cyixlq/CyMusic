package top.cyixlq.cymusic.ui.util

/**
 * 毫秒 → `mm:ss`。
 *
 * 不用 `String.format(Locale)`：commonMain 没有 `java.util.Locale`；
 * 分钟/秒都是非负整数，两位补零与 `%02d` 等价。
 */
fun formatMusicTime(time: Long): String {
    val seconds = (time / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    val remainingSeconds = seconds % 60
    return "${minutes.toString().padStart(2, '0')}:${remainingSeconds.toString().padStart(2, '0')}"
}
