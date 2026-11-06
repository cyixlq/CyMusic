package top.cyixlq.cymusic.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

class DownloadFileNamesTest {

    private fun song(name: String = "晴天", artist: String = "周杰伦", id: String = "228908") = Song(
        platform = Platform.KW,
        id = id,
        name = name,
        artist = artist,
        album = null,
        duration = 269_000L,
        cover = null,
        availableQualities = listOf(Quality.K320),
    )

    @Test
    fun usesSongNameDashArtist() {
        assertEquals("晴天 - 周杰伦", DownloadFileNames.baseName(song()))
    }

    @Test
    fun extensionFollowsQuality() {
        assertEquals("mp3", DownloadFileNames.extension(Quality.K128))
        assertEquals("mp3", DownloadFileNames.extension(Quality.K320))
        assertEquals("flac", DownloadFileNames.extension(Quality.FLAC))
        assertEquals("flac", DownloadFileNames.extension(Quality.FLAC24))
    }

    @Test
    fun fullFileNameCombinesNameAndExtension() {
        assertEquals("晴天 - 周杰伦.flac", DownloadFileNames.fileName(song(), Quality.FLAC))
    }

    @Test
    fun replacesIllegalFilesystemCharacters() {
        val name = DownloadFileNames.baseName(song(name = "a/b\\c:d*e?f\"g<h>i|j"))
        assertTrue("/" !in name)
        assertTrue("\\" !in name)
        assertTrue(":" !in name)
        assertTrue("*" !in name)
        assertTrue("?" !in name)
        assertTrue("\"" !in name)
        assertTrue("<" !in name)
        assertTrue(">" !in name)
        assertTrue("|" !in name)
    }

    @Test
    fun trimsTrailingDotsAndSpaces() {
        // 只有整个文件名的尾部点/空格才需要去掉；名字中间的 "." 是合法字符。
        assertEquals("晴天. - 周杰伦", DownloadFileNames.baseName(song(name = "晴天. ")))
        assertEquals("晴天 - 周杰伦", DownloadFileNames.baseName(song(name = "晴天", artist = "周杰伦. ")))
    }

    @Test
    fun keepsDotsInsideName() {
        assertEquals("Version 1.5 - 歌手", DownloadFileNames.baseName(song(name = "Version 1.5", artist = "歌手")))
    }

    @Test
    fun fallsBackToSongIdWhenNameAndArtistBlank() {
        assertEquals("228908", DownloadFileNames.baseName(song(name = " ", artist = "")))
    }

    @Test
    fun omitsMissingArtist() {
        assertEquals("晴天", DownloadFileNames.baseName(song(artist = "")))
    }

    @Test
    fun capsExcessivelyLongNames() {
        val long = "长".repeat(400)
        assertTrue(DownloadFileNames.baseName(song(name = long)).length <= 120)
    }
}
