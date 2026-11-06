package top.cyixlq.cymusic.platform.kw

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.Song

class KwLiveSmokeTest {

    private val api = KwPlatformApi()

    private val live = System.getenv("KW_LIVE_SMOKE") == "1"

    @Test
    fun playlistsPaginateToDistinctPages() = runBlocking {
        assumeTrue(live)
        val first = api.playlists(PlaylistSort.NEW, 1)
        val second = api.playlists(PlaylistSort.NEW, 2)
        assertEquals(30, first.items.size)
        assertTrue(first.items.map { it.id }.intersect(second.items.map { it.id }.toSet()).isEmpty())
        assertEquals(2, first.nextPage)
    }

    @Test
    fun hotPlaylistsReturnItems() = runBlocking {
        assumeTrue(live)
        assertTrue(api.playlists(PlaylistSort.HOT, 1).items.isNotEmpty())
    }

    @Test
    fun playlistSongsReturnSongsWithCovers() = runBlocking {
        assumeTrue(live)
        val page = api.playlistSongs("927216081", 1)
        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.all { it.platform == Platform.KW && it.id.matches(Regex("\\d+")) })
        assertTrue(page.items.all { it.cover == null || it.cover!!.startsWith("https://") })
    }

    @Test
    fun boardsReturnThirtyOneSource1Boards() = runBlocking {
        assumeTrue(live)
        val boards = api.boards()
        assertEquals(31, boards.size)
        assertTrue(boards.all { it.id.matches(Regex("\\d+")) })
        assertTrue(boards.all { it.group == "排行榜" })
    }

    @Test
    fun songSearchReturnsSongsWithoutPrefix() = runBlocking {
        assumeTrue(live)
        val page = api.searchSongs("周杰伦", 1)
        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.all { !it.id.startsWith("MUSIC_") })
    }

    @Test
    fun lyricDecodesToTimestampedLrcOverLiveEndpoint() = runBlocking {
        assumeTrue(live)
        val song = Song(
            platform = Platform.KW,
            id = "228908",
            name = "晴天",
            artist = "周杰伦",
            album = null,
            duration = 269_000L,
            cover = null,
            availableQualities = emptyList(),
        )
        val lrc = api.lyric(song)
        assertTrue("expected lyrics for 228908", lrc != null)
        assertTrue(lrc!!.contains("[00:00"))
    }

    @Test
    fun lyricLookupForArbitraryIdDoesNotThrow() = runBlocking {
        assumeTrue(live)
        // 服务端对某些 id 仍会返回歌词，因此只约束"不抛异常"，不假设一定为空。
        val song = Song(
            platform = Platform.KW,
            id = "1",
            name = "unknown",
            artist = "unknown",
            album = null,
            duration = 0L,
            cover = null,
            availableQualities = emptyList(),
        )
        val lrc = api.lyric(song)
        assertTrue("lyric() must not throw; returned length=${lrc?.length}", lrc == null || lrc.isNotEmpty())
    }
}
