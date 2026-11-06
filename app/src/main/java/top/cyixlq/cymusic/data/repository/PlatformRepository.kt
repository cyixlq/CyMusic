package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi
import top.cyixlq.cymusic.platform.PlatformRegistry

class PlatformRepository(
    private val registry: (Platform) -> PlatformApi? = PlatformRegistry::find,
    private val cache: ListCache,
) {

    fun api(platform: Platform): PlatformApi =
        registry(platform) ?: throw UnsupportedOperationException("platform ${platform.id} not implemented")

    suspend fun playlists(platform: Platform, sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        val key = "list.${platform.id}.${sort.name}.$page"
        val type = TypeToken.getParameterized(PageResult::class.java, PlaylistSummary::class.java).type
        cache.read<PageResult<PlaylistSummary>>(key, type)?.let { return it }
        return api(platform).playlists(sort, page).also { cache.write(key, it) }
    }

    suspend fun playlistSongs(platform: Platform, id: String, page: Int): PageResult<Song> =
        api(platform).playlistSongs(id, page)

    suspend fun boards(platform: Platform): List<Board> {
        val key = "boards.${platform.id}"
        val type = TypeToken.getParameterized(List::class.java, Board::class.java).type
        cache.read<List<Board>>(key, type)?.let { return it }
        return api(platform).boards().also { cache.write(key, it) }
    }

    suspend fun boardSongs(platform: Platform, id: String, page: Int): PageResult<Song> =
        api(platform).boardSongs(id, page)

    suspend fun searchSongs(platform: Platform, keyword: String, page: Int): PageResult<Song> =
        api(platform).searchSongs(keyword, page)
}
