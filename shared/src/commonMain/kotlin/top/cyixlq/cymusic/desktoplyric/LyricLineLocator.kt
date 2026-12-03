package top.cyixlq.cymusic.desktoplyric

import top.cyixlq.cymusic.model.bean.LyricItem

/**
 * 桌面歌词的行定位：按播放进度找出该显示的那一行。
 *
 * 两端共用同一份——Android 的悬浮窗与桌面的置顶窗口要显示「同一时刻、同一句话」，
 * 各写一份迟早会在边界条件上分叉（比如刚开播时该显示首行还是空串）。
 */
object LyricLineLocator {

    /**
     * 在按时间升序的歌词里定位 [positionMs] 所在行。
     *
     * 位置早于首行时返回首行文本（而不是空串）：否则刚开播的一瞬间桌面歌词会
     * 闪一下空白。没有歌词时返回空串——**不用兜底文案占屏幕**，用户反馈过
     * 「没歌词却一直显示示例文字」。
     */
    fun lineAt(lines: List<LyricItem>, positionMs: Long): String {
        if (lines.isEmpty()) return ""
        var current = lines.first()
        for (line in lines) {
            if (line.time <= positionMs) current = line else break
        }
        return textOf(current)
    }

    /** `LyricItem` 是 sealed class，只有这两类带可显示文本。 */
    fun textOf(item: LyricItem): String = when (item) {
        is LyricItem.NormalLyric -> item.content
        is LyricItem.WordsLyric -> item.words.joinToString("") { it.content }
    }
}
