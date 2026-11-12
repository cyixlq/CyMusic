package top.cyixlq.cymusic.platform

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

interface PlatformApi {
    val platform: Platform
    val playlistSorts: Set<PlaylistSort>
    suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary>

    /**
     * 带分类标签的歌单列表（对标项目的标签筛选）。
     *
     * [tag] 为 null 时与 [playlists] 完全等价；不支持标签的平台沿用默认实现即可。
     */
    suspend fun playlists(sort: PlaylistSort, tag: PlaylistTag?, page: Int): PageResult<PlaylistSummary> =
        playlists(sort, page)

    /**
     * 歌单分类标签。返回空列表表示该平台不支持标签筛选，界面据此隐藏展开三角。
     *
     * [sort] 传入是为了兼容「不同排序有不同标签集」的平台（当前实现都忽略它）。
     */
    suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> = emptyList()
    suspend fun playlistInfo(id: String): PlaylistSummary
    suspend fun playlistSongs(id: String, page: Int): PageResult<Song>
    suspend fun boards(): List<Board>

    /**
     * 榜单歌曲（Q22 已解除暂缓）。
     *
     * [id] 为 [Board.id]；[page] 从 1 开始，每页条数由各平台数据层决定（界面每页 50）。
     * 平台返回总数时用 `nextPage` 表达是否还有下一页。
     */
    suspend fun boardSongs(id: String, page: Int): PageResult<Song>

    suspend fun searchSongs(keyword: String, page: Int): PageResult<Song>

    /**
     * 搜索联想词（对标项目的输入联想）。
     *
     * 输入过程中调用，返回可点击的候选关键词；返回空列表表示该平台不支持或这次没有候选。
     * 默认实现返回空，平台按自己的联想接口覆盖。
     */
    suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> = emptyList()

    /** 歌单搜索（Q23 已解除暂缓）。[page] 从 1 开始。 */
    suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary>

    /** 返回 LRC 文本；无歌词时返回 null。 */
    suspend fun lyric(song: Song): String?

    /** 评论（R6）；[kind] 区分热门与最新，[page] 从 1 开始。 */
    suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment>
}
