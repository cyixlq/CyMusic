package top.cyixlq.cymusic.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.isLocalFile

/**
 * 本地音乐行映射。
 *
 * 媒体库里的字段比想象中脏：`TITLE` 可能为空、`ARTIST` 常见 `<unknown>`。
 * 这里固定兜底规则，避免本地列表出现空白歌名。
 */
class LocalSongMapperTest {

    @Test
    fun mapsMediaStoreRowToLocalSong() {
        val song = LocalSongMapper.create(
            id = 42L,
            title = "七里香",
            displayName = "七里香 - 周杰伦.mp3",
            artist = "周杰伦",
            album = "七里香",
            durationMs = 299_000L,
            albumId = 7L,
        )

        assertEquals(Platform.LOCAL, song.platform)
        assertEquals("42", song.id)
        assertEquals("七里香", song.name)
        assertEquals("周杰伦", song.artist)
        assertEquals("七里香", song.album)
        assertEquals(299_000L, song.duration)
        assertEquals("content://media/external/audio/media/42", song.localUri)
        assertEquals("content://media/external/audio/albumart/7", song.cover)
        assertTrue("本地文件不应有平台音质", song.availableQualities.isEmpty())
        assertTrue(song.isLocalFile)
    }

    @Test
    fun blankTitleFallsBackToFileName() {
        val song = LocalSongMapper.create(
            id = 1L,
            title = "   ",
            displayName = "未命名录音.flac",
            artist = null,
            album = null,
            durationMs = 0L,
            albumId = 0L,
        )

        assertEquals("未命名录音", song.name)
        assertEquals("未知艺术家", song.artist)
        assertNull(song.album)
        assertNull("没有专辑封面时不应拼出无效地址", song.cover)
    }

    @Test
    fun unknownPlaceholdersAreTreatedAsMissing() {
        val song = LocalSongMapper.create(
            id = 2L,
            title = "<unknown>",
            displayName = null,
            artist = "<unknown>",
            album = "<unknown>",
            durationMs = -5L,
            albumId = 0L,
        )

        assertEquals("未知歌曲", song.name)
        assertEquals("未知艺术家", song.artist)
        assertNull(song.album)
        assertEquals("负时长要收敛到 0", 0L, song.duration)
    }
}
