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

/**
 * 总时长 → `mm:ss`；**未知时长显示 `--:--`**。
 *
 * 与 [formatMusicTime] 分开是因为 0 的含义不同：
 * - 当前进度为 0 是常态（歌刚开始放），必须显示 `00:00`；
 * - 总时长为 0 表示**还不知道**（流媒体尚未解析出来），显示 `00:00` 会让用户
 *   以为这是一首 0 秒的歌，`--:--` 才是准确的表达。
 */
fun formatDurationTime(duration: Long): String =
    if (duration <= 0L) "--:--" else formatMusicTime(duration)
