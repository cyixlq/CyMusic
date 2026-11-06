package top.cyixlq.cymusic.desktoplyric

import org.junit.Assert.assertEquals
import org.junit.Test
import top.cyixlq.cymusic.model.bean.LyricItem

class DesktopLyricLineTest {

    private fun line(timeMs: Long, text: String = "第${timeMs}行") =
        LyricItem.NormalLyric(content = text, time = timeMs, key = "k$timeMs")

    private val lines = listOf(
        line(0, "第一行"),
        line(5_000, "第二行"),
        line(10_000, "第三行"),
    )

    @Test
    fun emptyLyricsYieldEmptyString() {
        assertEquals("", DesktopLyricCoordinator.lineAt(emptyList(), 1_000))
    }

    @Test
    fun positionBeforeFirstLineReturnsFirstLine() {
        assertEquals("第一行", DesktopLyricCoordinator.lineAt(lines, 0))
        assertEquals("第一行", DesktopLyricCoordinator.lineAt(lines, 4_999))
    }

    @Test
    fun positionExactlyOnLineReturnsThatLine() {
        assertEquals("第二行", DesktopLyricCoordinator.lineAt(lines, 5_000))
        assertEquals("第三行", DesktopLyricCoordinator.lineAt(lines, 10_000))
    }

    @Test
    fun positionBetweenLinesReturnsPreviousLine() {
        assertEquals("第二行", DesktopLyricCoordinator.lineAt(lines, 7_500))
    }

    @Test
    fun positionAfterLastLineReturnsLastLine() {
        assertEquals("第三行", DesktopLyricCoordinator.lineAt(lines, 999_999))
    }

    @Test
    fun singleLineAlwaysMatches() {
        val single = listOf(line(3_000, "唯一行"))
        assertEquals("唯一行", DesktopLyricCoordinator.lineAt(single, 0))
        assertEquals("唯一行", DesktopLyricCoordinator.lineAt(single, 3_000))
        assertEquals("唯一行", DesktopLyricCoordinator.lineAt(single, 99_999))
    }

    @Test
    fun wordsLyricIsJoinedFromWordContents() {
        val words = LyricItem.WordsLyric(
            words = listOf(
                LyricItem.WordsLyric.WordWithTiming("逐", 0, 100),
                LyricItem.WordsLyric.WordWithTiming("字", 100, 200),
            ),
            translation = emptyList(),
            startTime = 0,
            endTime = 200,
            key = "w",
        )
        assertEquals("逐字", DesktopLyricCoordinator.textOf(words))
    }
}
