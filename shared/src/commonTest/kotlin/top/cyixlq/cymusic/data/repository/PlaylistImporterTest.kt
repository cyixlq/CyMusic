package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.CommentKind
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.model.bean.SearchSuggestion
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi
import top.cyixlq.cymusic.platform.PlatformParseException

/**
 * 导入歌单时取在线歌单原名。
 *
 * 名字取不到（链接失效、平台拒绝）时返回 null，由调用方回退到「平台名 · 曲目数」，
 * 不能让取名失败把整个导入拖垮。
 */
class PlaylistImporterTest {

    private class FakeApi(
        private val info: (String) -> PlaylistSummary?,
        private val failInfo: Boolean = false,
    ) : PlatformApi {
        override val platform = Platform.WY
        override val playlistSorts = setOf(PlaylistSort.NEW)

        override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> =
            PageResult(emptyList(), null)

        override suspend fun playlistInfo(id: String): PlaylistSummary {
            if (failInfo) throw PlatformParseException("HTTP 404")
            return info(id) ?: throw PlatformParseException("not found")
        }

        override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> =
            PageResult(emptyList(), null)

        override suspend fun boards(): List<Board> = emptyList()
        override suspend fun boardSongs(id: String, page: Int) = PageResult(emptyList<Song>(), null)
        override suspend fun searchSongs(keyword: String, page: Int) = PageResult(emptyList<Song>(), null)
        override suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> = emptyList()
        override suspend fun searchPlaylists(keyword: String, page: Int) =
            PageResult(emptyList<PlaylistSummary>(), null)
        override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> = emptyList()
        override suspend fun lyric(song: Song): String? = null
        override suspend fun comments(song: Song, kind: CommentKind, page: Int) =
            PageResult(emptyList<Comment>(), null)
    }

    private fun summary(name: String) = PlaylistSummary(
        platform = Platform.WY, id = "1", name = name, cover = null, author = "",
        playCount = 0, favoriteCount = null, songCount = 0, description = null,
    )

    private fun importerOf(api: PlatformApi) =
        PlaylistImporter(PlatformRepository(registry = { api }, cache = ListCache(MemoryStringStore())))

    @Test
    fun playlistNameReturnsOnlineName() = runBlocking {
        val importer = importerOf(FakeApi(info = { summary("听了心情会变好的欢快古风小调") }))
        assertEquals("听了心情会变好的欢快古风小调", importer.playlistName(Platform.WY, "1"))
    }

    /** 名字前后空白要裁掉，避免落库后显示异常。 */
    @Test
    fun playlistNameTrimsWhitespace() = runBlocking {
        val importer = importerOf(FakeApi(info = { summary("  欢快古风  ") }))
        assertEquals("欢快古风", importer.playlistName(Platform.WY, "1"))
    }

    /** 接口失败（链接失效、平台拒绝）返回 null，由调用方回退默认名。 */
    @Test
    fun playlistNameReturnsNullWhenInfoFails() = runBlocking {
        val importer = importerOf(FakeApi(info = { summary("x") }, failInfo = true))
        assertNull(importer.playlistName(Platform.WY, "1"))
    }

    /** 名字是空白串时同样返回 null，不能拿空名落库。 */
    @Test
    fun playlistNameReturnsNullWhenBlank() = runBlocking {
        val importer = importerOf(FakeApi(info = { summary("   ") }))
        assertNull(importer.playlistName(Platform.WY, "1"))
    }

    private class MemoryStringStore : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }
}
