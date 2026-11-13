package top.cyixlq.cymusic.model.bean

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本地文件判定。
 *
 * 播放失败时的音质降级依赖这个判断：本地音频只有一份，
 * 走降级只会把同一个文件重试三次，把一次真实失败拖成十几秒。
 */
class LocalFileFlagTest {

    private fun song(platform: Platform, localUri: String? = null) = Song(
        platform = platform,
        id = "1",
        name = "歌",
        artist = "手",
        album = null,
        duration = 0L,
        cover = null,
        availableQualities = emptyList(),
        localUri = localUri,
    )

    @Test
    fun scannedLocalSongIsLocal() {
        assertTrue(song(Platform.LOCAL).isLocalFile)
    }

    @Test
    fun downloadedSongIsLocalEvenWithPlatformId() {
        assertTrue(song(Platform.KW, "content://media/external/audio/media/9").isLocalFile)
    }

    @Test
    fun onlineSongIsNotLocal() {
        assertFalse(song(Platform.KW).isLocalFile)
        assertFalse("空串 localUri 不算本地", song(Platform.KW, "").isLocalFile)
    }
}
