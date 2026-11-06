package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi

class PlatformRepositoryTest {

    private class MemoryStore : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    private class FakeApi : PlatformApi {
        override val platform = Platform.KW
        override val playlistSorts = setOf(PlaylistSort.NEW)
        var playlistCalls = 0
        var boardCalls = 0

        override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
            playlistCalls++
            return PageResult(listOf(summary("p$page")), nextPage = page + 1)
        }

        override suspend fun playlistInfo(id: String): PlaylistSummary = summary(id)

        override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> =
            PageResult(listOf(song("s$page")), nextPage = null)

        override suspend fun boards(): List<Board> {
            boardCalls++
            return listOf(Board(Platform.KW, "93", "飙升榜", null, null, "排行榜"))
        }

        override suspend fun boardSongs(id: String, page: Int) = PageResult(emptyList<Song>(), null)
        override suspend fun searchPlaylists(keyword: String, page: Int) =
            PageResult(emptyList<PlaylistSummary>(), null)
        override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> =
            PageResult(emptyList(), nextPage = null)

        override suspend fun lyric(song: Song): String? = null

        override suspend fun comments(
            song: Song,
            kind: top.cyixlq.cymusic.model.bean.CommentKind,
            page: Int,
        ): PageResult<top.cyixlq.cymusic.model.bean.Comment> = PageResult(emptyList(), nextPage = null)

        private fun summary(id: String) = PlaylistSummary(
            platform = Platform.KW, id = id, name = id, cover = null, author = "",
            playCount = 0, favoriteCount = null, songCount = 0, description = null,
        )

        private fun song(id: String) = Song(
            platform = Platform.KW, id = id, name = id, artist = "", album = null,
            duration = 0, cover = null, availableQualities = emptyList(),
        )
    }

    private val listType = TypeToken.getParameterized(PageResult::class.java, PlaylistSummary::class.java).type

    @Test
    fun playlistsReadsCacheOnSecondCall() = runBlocking {
        val api = FakeApi()
        val repo = PlatformRepository(registry = { api }, cache = ListCache(MemoryStore()))
        repo.playlists(Platform.KW, PlaylistSort.NEW, 1)
        repo.playlists(Platform.KW, PlaylistSort.NEW, 1)
        assertEquals(1, api.playlistCalls)
    }

    @Test
    fun playlistsDifferentPagesAreCachedSeparately() = runBlocking {
        val api = FakeApi()
        val repo = PlatformRepository(registry = { api }, cache = ListCache(MemoryStore()))
        repo.playlists(Platform.KW, PlaylistSort.NEW, 1)
        repo.playlists(Platform.KW, PlaylistSort.NEW, 2)
        assertEquals(2, api.playlistCalls)
    }

    @Test
    fun boardsReadCacheOnSecondCall() = runBlocking {
        val api = FakeApi()
        val repo = PlatformRepository(registry = { api }, cache = ListCache(MemoryStore()))
        repo.boards(Platform.KW)
        repo.boards(Platform.KW)
        assertEquals(1, api.boardCalls)
    }

    @Test
    fun unknownPlatformFailsFast() {
        val repo = PlatformRepository(registry = { null }, cache = ListCache(MemoryStore()))
        val thrown = runCatching { kotlinx.coroutines.runBlocking { repo.boards(Platform.MG) } }.exceptionOrNull()
        assertEquals(UnsupportedOperationException::class.java, thrown?.javaClass)
    }

    @Test
    fun playlistSongsPassesPageThroughWithoutCaching() = runBlocking {
        val api = FakeApi()
        val repo = PlatformRepository(registry = { api }, cache = ListCache(MemoryStore()))
        val page = repo.playlistSongs(Platform.KW, "9", 2)
        assertEquals("s2", page.items.single().id)
        assertNull(page.nextPage)
    }
}
