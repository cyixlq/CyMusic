package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi
import top.cyixlq.cymusic.platform.PlatformRegistry

class PlatformRepository(
    private val registry: (Platform) -> PlatformApi? = PlatformRegistry::find,
    private val cache: ListCache,
) {

    fun api(platform: Platform): PlatformApi =
        registry(platform) ?: throw UnsupportedOperationException("platform ${platform.id} not implemented")

    suspend fun playlists(platform: Platform, sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> =
        playlists(platform, sort, null, page)

    /** 带标签的歌单列表；缓存键把标签 ID 也算进去，避免不同标签互相覆盖。 */
    suspend fun playlists(
        platform: Platform,
        sort: PlaylistSort,
        tag: PlaylistTag?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        val key = "list.${platform.id}.${sort.name}.${tag?.id.orEmpty()}.$page"
        val type = TypeToken.getParameterized(PageResult::class.java, PlaylistSummary::class.java).type
        cache.read<PageResult<PlaylistSummary>>(key, type)?.let { return it }
        return api(platform).playlists(sort, tag, page).also { cache.write(key, it) }
    }

    /** 歌单分类标签；平台不支持时返回空列表（界面隐藏展开三角）。 */
    suspend fun playlistTags(platform: Platform, sort: PlaylistSort): List<PlaylistTag> =
        api(platform).playlistTags(sort)

    suspend fun playlistSongs(platform: Platform, id: String, page: Int): PageResult<Song> =
        api(platform).playlistSongs(id, page)

    /** 在线歌单元信息（导入时取原名用）。 */
    suspend fun playlistInfo(platform: Platform, id: String): PlaylistSummary =
        api(platform).playlistInfo(id)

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
