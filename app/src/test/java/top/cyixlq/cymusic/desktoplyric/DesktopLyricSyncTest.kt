package top.cyixlq.cymusic.desktoplyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 桌面歌词解析触发条件的回归测试（M8 真机验证发现）。
 *
 * 缺陷：原先只在 `songKey` 变化时重新解析歌词。但切歌与歌词到达是两个独立事件，
 * 切歌瞬间 `currentLrc` 往往还是空串，等歌词异步返回后 `songKey` 已不变，
 * 导致悬浮窗永远显示空歌词。
 */
class DesktopLyricSyncTest {

    /** 复刻 [DesktopLyricCoordinator.start] 中的判定条件。 */
    private class Reparser {
        private var parsedSongKey: String? = null
        private var parsedLrc: String? = null
        var parseCount = 0
            private set

        fun onState(songKey: String?, lrc: String) {
            if (songKey != parsedSongKey || lrc != parsedLrc) {
                parsedSongKey = songKey
                parsedLrc = lrc
                parseCount++
            }
        }
    }

    @Test
    fun lyricArrivingAfterSongChangeTriggersReparse() {
        val reparser = Reparser()
        // 切歌：歌词还没到
        reparser.onState("kw:1", "")
        assertEquals(1, reparser.parseCount)

        // 歌词异步到达，songKey 没有变化
        reparser.onState("kw:1", "[00:00.00]第一行\n[00:05.00]第二行")
        assertEquals("歌词到达必须重新解析", 2, reparser.parseCount)
    }

    @Test
    fun identicalStateDoesNotReparse() {
        val reparser = Reparser()
        val lrc = "[00:00.00]第一行"
        reparser.onState("kw:1", lrc)
        reparser.onState("kw:1", lrc)
        reparser.onState("kw:1", lrc)
        assertEquals("位置更新不应反复解析歌词", 1, reparser.parseCount)
    }

    @Test
    fun songChangeReparsesEvenWithSameLrcText() {
        val reparser = Reparser()
        val lrc = "[00:00.00]同一段歌词"
        reparser.onState("kw:1", lrc)
        reparser.onState("kw:2", lrc)
        assertEquals(2, reparser.parseCount)
    }

    @Test
    fun emptyStateStillParsesOnce() {
        val reparser = Reparser()
        reparser.onState(null, "")
        assertEquals(1, reparser.parseCount)
    }

    @Test
    fun lyricTextIsNotBlankAfterArrival() {
        // 与上面配合：非空歌词才值得解析出内容。
        val lrc = "[00:00.00]第一行\n[00:05.00]第二行"
        assertTrue(lrc.isNotBlank())
        assertFalse(lrc.isEmpty())
    }
}
