package top.cyixlq.cymusic.utils

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全部音质降级失败后是否切下一首。
 *
 * 单曲循环 / 队列只有一首时必须停下来，否则 `REPEAT_MODE_ONE` 下 `hasNextMediaItem()` 为真，
 * 会无限重播同一首并反复报错。
 */
class ShouldSkipAfterFailureTest {

    @Test
    fun skipsWhenQueueHasNextItem() {
        assertTrue(
            shouldSkipAfterFailure(
                repeatMode = Player.REPEAT_MODE_OFF,
                mediaItemCount = 50,
                hasNextMediaItem = true,
            )
        )
    }

    @Test
    fun doesNotSkipOnRepeatOne() {
        assertFalse(
            shouldSkipAfterFailure(
                repeatMode = Player.REPEAT_MODE_ONE,
                mediaItemCount = 50,
                hasNextMediaItem = true,
            )
        )
    }

    @Test
    fun doesNotSkipSingleSongQueue() {
        assertFalse(
            shouldSkipAfterFailure(
                repeatMode = Player.REPEAT_MODE_OFF,
                mediaItemCount = 1,
                hasNextMediaItem = false,
            )
        )
    }

    @Test
    fun doesNotSkipAtQueueEnd() {
        assertFalse(
            shouldSkipAfterFailure(
                repeatMode = Player.REPEAT_MODE_OFF,
                mediaItemCount = 50,
                hasNextMediaItem = false,
            )
        )
    }

    @Test
    fun skipsWithRepeatAll() {
        assertTrue(
            shouldSkipAfterFailure(
                repeatMode = Player.REPEAT_MODE_ALL,
                mediaItemCount = 50,
                hasNextMediaItem = true,
            )
        )
    }

    /**
     * 回归：失败后播放器停在 IDLE，切歌必须补 prepare，否则下一首不出声也不再报错（卡住）。
     */
    @Test
    fun prepareIsRequiredFromIdleAndEnded() {
        assertTrue(needsPrepareAfterSeek(Player.STATE_IDLE))
        assertTrue(needsPrepareAfterSeek(Player.STATE_ENDED))
    }

    @Test
    fun prepareIsNotRequiredWhileBufferingOrReady() {
        assertFalse(needsPrepareAfterSeek(Player.STATE_BUFFERING))
        assertFalse(needsPrepareAfterSeek(Player.STATE_READY))
    }
}
