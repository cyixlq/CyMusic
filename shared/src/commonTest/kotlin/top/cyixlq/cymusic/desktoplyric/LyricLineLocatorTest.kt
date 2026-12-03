package top.cyixlq.cymusic.desktoplyric

import top.cyixlq.cymusic.model.bean.LyricItem
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 桌面歌词的行定位。
 *
 * 这份逻辑原先只存在于 Android 的 `DesktopLyricCoordinator` 里，阶段 8 抽到共享层，
 * 供桌面的置顶歌词窗口复用。**两端必须显示同一句话**，所以边界条件在这里固定下来：
 * 空歌词、早于首行、正好落在某行的起始时刻、超出末行。
 */
class LyricLineLocatorTest {

    private fun normal(time: Long, content: String) = LyricItem.NormalLyric(
        content = content,
        time = time,
        key = "$time-$content",
    )

    @Test
    fun emptyLyricShowsNothing() {
        assertEquals("", LyricLineLocator.lineAt(emptyList(), 1_000))
    }

    /** 真实歌词首行通常从 0 开始，用这组数据才能覆盖「正好落在行首」的语义。 */
    private val lines = listOf(
        normal(0, "第一行"),
        normal(5_000, "第二行"),
        normal(10_000, "第三行"),
    )

    @Test
    fun beforeFirstLineShowsFirstLine() {
        // 首行在 5s 的歌：0ms 时仍返回首行，否则刚开播一瞬间会闪成空白。
        val late = listOf(normal(5_000, "第一行"), normal(10_000, "第二行"))
        assertEquals("第一行", LyricLineLocator.lineAt(late, 0))
        assertEquals("第一行", LyricLineLocator.lineAt(late, 4_999))
    }

    @Test
    fun exactTimeBoundaryPicksNewLine() {
        // time <= position 取最后一条匹配：正好落在某行起始时刻时切到该行。
        assertEquals("第二行", LyricLineLocator.lineAt(lines, 5_000))
        assertEquals("第三行", LyricLineLocator.lineAt(lines, 10_000))
    }

    @Test
    fun beyondLastLineKeepsLast() {
        val lines = listOf(normal(1_000, "唯一行"))
        assertEquals("唯一行", LyricLineLocator.lineAt(lines, 99_999))
    }

    @Test
    fun wordLevelLyricJoinsSegments() {
        val words = LyricItem.WordsLyric(
            words = listOf(
                LyricItem.WordsLyric.WordWithTiming("逐", 0, 100),
                LyricItem.WordsLyric.WordWithTiming("字", 100, 200),
                LyricItem.WordsLyric.WordWithTiming("歌词", 200, 400),
            ),
            translation = emptyList(),
            startTime = 0,
            endTime = 400,
            key = "words",
        )
        assertEquals("逐字歌词", LyricLineLocator.textOf(words))
    }
}
