package top.cyixlq.cymusic.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 播放失败提示的去重规则。
 *
 * 规则来自用户：一首歌失败只弹一次；自动切歌后下一首仍失败则再弹；启动期错误只弹一次。
 * `PlaybackState.errorMessage` 在成功与切歌时都不会被清，所以「按帧弹」会刷屏、
 * 「只看 songKey」会把上一首的错误记到新歌名下——这两条都在这里钉住。
 */
class PlaybackErrorDedupeTest {

    private val songA = "解析播放地址失败：花海（block ip）"
    private val songB = "解析播放地址失败：晴天（timeout）"

    @Test
    fun sameMessageOnlyToastsOnce() {
        val dedupe = PlaybackErrorDedupe()
        assertEquals(songA, dedupe.decide(songA))
        // 状态里还是同一条旧文案（成功回调与切歌都不清它）：不能再弹一次。
        assertNull(dedupe.decide(songA))
        assertNull(dedupe.decide(songA))
    }

    @Test
    fun nextSongFailureToastsAgain() {
        val dedupe = PlaybackErrorDedupe()
        assertEquals(songA, dedupe.decide(songA))
        // 自动切到下一首，它自己也失败了：文案不同 → 新失败，要弹。
        assertEquals(songB, dedupe.decide(songB))
    }

    /** 切歌那一帧 `errorMessage` 还是上一首的，不能被当成新错误再弹一次。 */
    @Test
    fun staleMessageSurvivesTrackChangeWithoutRepeating() {
        val dedupe = PlaybackErrorDedupe()
        assertEquals(songA, dedupe.decide(songA))
        // 切歌后状态里仍是 songA 的文案：不弹。
        assertNull(dedupe.decide(songA))
        // 新歌随后自己失败：弹新文案。
        assertEquals(songB, dedupe.decide(songB))
    }

    @Test
    fun clearedMessageThenSameMessageToastsAgain() {
        val dedupe = PlaybackErrorDedupe()
        assertEquals(songA, dedupe.decide(songA))
        // 状态被清空（例如队列清空后重建队列）：之后同样的失败是新事件。
        assertNull(dedupe.decide(null))
        assertEquals(songA, dedupe.decide(songA))
    }

    @Test
    fun startupErrorOnlyToastsOnce() {
        val dedupe = PlaybackErrorDedupe()
        val startup = "libVLC 加载失败"
        assertEquals(startup, dedupe.decide(startup))
        assertNull(dedupe.decide(startup))
        assertNull(dedupe.decide(startup))
    }

    @Test
    fun blankOrNullNeverToasts() {
        val dedupe = PlaybackErrorDedupe()
        assertNull(dedupe.decide(null))
        assertNull(dedupe.decide("   "))
        assertNull(dedupe.decide(null))
    }
}
