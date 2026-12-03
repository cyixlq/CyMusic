package top.cyixlq.cymusic.platform.wy

import kotlinx.coroutines.delay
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
import top.cyixlq.cymusic.platform.PlatformHttp
import top.cyixlq.cymusic.platform.PlatformParseException
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.GsonUtil
import java.net.URLEncoder

/**
 * 网易云音乐平台层（M9，技术方案 6）。
 *
 * 仅使用 `weapi` 与公开的 `/api/` 读取接口；所有请求都带对标项目的 UA 与来源头。
 * 歌单排序只有「最热」（D1）：`order=new` 实测返回空列表，因此不声明 [PlaylistSort.NEW]。
 */
class WyPlatformApi(
    private val http: PlatformHttp = PlatformHttp(),
) : PlatformApi {

    override val platform = Platform.WY
    override val playlistSorts = setOf(PlaylistSort.HOT)

    /** 带标签的歌单列表：`cat` 直接传标签名（网易云的标签就是分类名）。 */
    override suspend fun playlists(
        sort: PlaylistSort,
        tag: PlaylistTag?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        if (tag == null) return playlists(sort, page)
        val body = weapiPost(
            "${BASE}/weapi/playlist/list",
            mapOf(
                "cat" to tag.name,
                "order" to "hot",
                "limit" to PLAYLIST_PAGE_SIZE,
                "offset" to (page - 1) * PLAYLIST_PAGE_SIZE,
                "total" to true,
            ),
            WyPlaylistListResponse::class.java,
        )
        if (body.code != 200) throw PlatformParseException("wy tag playlist code=${body.code}")
        val items = body.playlists.map { it.toSummary() }
        val total = body.total ?: 0
        val fetched = (page - 1) * PLAYLIST_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    /** 分类标签：`playlist/catalogue` 返回 `categories`（分类名前缀）与 `sub`（标签名）。 */
    override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> {
        val body = weapiPost("${BASE}/weapi/playlist/catalogue", emptyMap(), WyCatalogueResponse::class.java)
        if (body.code != 200) throw PlatformParseException("wy catalogue code=${body.code}")
        // `sub[].category` 是 categories 里的数字键；标签本身按名字请求（见上面的 playlists）。
        return body.sub.map { item ->
            PlaylistTag(
                id = item.name,
                name = item.name,
                group = body.categories?.get(item.category.toString()) ?: item.category.toString(),
            )
        }
    }

    override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        val body = weapiPost(
            "${BASE}/weapi/playlist/list",
            mapOf(
                "cat" to "全部",
                "order" to "hot",
                "limit" to PLAYLIST_PAGE_SIZE,
                "offset" to (page - 1) * PLAYLIST_PAGE_SIZE,
                "total" to true,
            ),
            WyPlaylistListResponse::class.java,
        )
        val code = body.code
        if (code != 200) throw PlatformParseException("wy playlist list code=$code")
        val items = body.playlists.map { it.toSummary() }
        val total = body.total ?: 0
        val fetched = (page - 1) * PLAYLIST_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    override suspend fun playlistInfo(id: String): PlaylistSummary {
        val detail = fetchDetail(id, page = 1).first
        return detail.toSummary()
    }

    override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> {
        val (detail, privileges) = fetchDetail(id, page)
        val from = (page - 1) * SONG_PAGE_SIZE
        // 详情接口返回的 tracks 可能被截断（实测 `n=1000` 被忽略，111 首的歌单只给 10 首），
        // 而 trackIds 始终是完整的。两者条数不等时按 trackIds 分批补取详情。
        val cached = if (detail.trackIds.size > detail.tracks.size) sessionTracks(detail) else null
        val tracks = cached?.tracks ?: detail.tracks
        val trackPrivileges = cached?.privileges ?: privileges
        val items = tracks.drop(from).take(SONG_PAGE_SIZE).mapIndexed { index, track ->
            track.toSong(trackPrivileges.getOrNull(from + index))
        }
        val hasMore = from + items.size < (cached?.tracks?.size ?: detail.trackCount ?: tracks.size)
        return PageResult(items, if (items.isNotEmpty() && hasMore) page + 1 else null)
    }

    override suspend fun boards(): List<Board> {
        val body = http.getJson("${BASE}/api/toplist", WyToplistResponse::class.java, WY_HEADERS)
        if (body.code != 200) throw PlatformParseException("wy toplist code=${body.code}")
        return body.list.map { it.toBoard() }
    }

    /**
     * 榜单歌曲：网易云榜单就是普通歌单，直接复用歌单详情接口（对标 `wy/leaderboard.js` 的 `getList`）。
     * `Board.id` 已经是纯数字的歌单 ID。
     */
    override suspend fun boardSongs(id: String, page: Int): PageResult<Song> = playlistSongs(id, page)

    override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val offset = (page - 1) * SEARCH_PAGE_SIZE
        // cloudsearch 的歌曲结构与 v3 详情一致（al/ar/dt/privilege），无需第二套映射。
        val body = http.getJson(
            "${BASE}/api/cloudsearch/pc?s=$encoded&type=1&offset=$offset&limit=$SEARCH_PAGE_SIZE",
            WySearchResponse::class.java,
            WY_HEADERS,
        )
        if (body.code != 200) throw PlatformParseException("wy search code=${body.code}")
        val result = body.result ?: return PageResult(emptyList(), null)
        val items = result.songs.map { it.toSong() }
        val total = result.songCount ?: 0
        return PageResult(items, if (items.isNotEmpty() && offset + items.size < total) page + 1 else null)
    }

    /**
     * 搜索联想：`api/search/suggest/web`（表单 POST）。
     *
     * 返回顺序由 `result.order` 给出，歌曲优先；歌手等非歌曲项只补足数量，避免联想列表被占满。
     */
    override suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> {
        val body = http.postForm(
            "$BASE/api/search/suggest/web",
            mapOf("s" to keyword, "limit" to SUGGESTION_LIMIT.toString()),
            WySuggestResponse::class.java,
            WY_HEADERS,
        )
        if (body.code != 200) return emptyList()
        val result = body.result ?: return emptyList()
        val songs = result.songs.mapNotNull { item ->
            val name = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val artist = item.artist?.name?.takeIf { it.isNotBlank() }
            SearchSuggestion(
                // 与对标项目一致用「歌名 - 歌手」。
                keyword = if (artist != null) "$name - $artist" else name,
                hint = artist,
            )
        }
        val others = result.artists.mapNotNull { item ->
            item.name?.takeIf { it.isNotBlank() }?.let { SearchSuggestion(it, "歌手") }
        } + result.albums.mapNotNull { item ->
            item.name?.takeIf { it.isNotBlank() }?.let { SearchSuggestion(it, "专辑") }
        }
        return (songs + others).distinctBy { it.keyword }.take(SUGGESTION_LIMIT)
    }

    /** 歌单搜索：`cloudsearch` 的 `type=1000`（Q23）。 */
    override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val offset = (page - 1) * SEARCH_PAGE_SIZE
        val body = http.getJson(
            "${BASE}/api/cloudsearch/pc?s=$encoded&type=1000&limit=$SEARCH_PAGE_SIZE&offset=$offset",
            WySearchPlaylistResponse::class.java,
            WY_HEADERS,
        )
        if (body.code != 200) throw PlatformParseException("wy playlist search code=${body.code}")
        val result = body.result ?: return PageResult(emptyList(), null)
        val items = result.playlists.map { it.toSummary() }
        val total = result.playlistCount ?: 0
        return PageResult(items, if (items.isNotEmpty() && offset + items.size < total) page + 1 else null)
    }

    override suspend fun lyric(song: Song): String? = try {
        val body = http.getJson(
            "${BASE}/api/song/lyric?id=${song.id}&lv=1&kv=1&tv=-1",
            WyLyricResponse::class.java,
            WY_HEADERS,
        )
        body.lrc?.lyric?.takeIf { it.isNotBlank() }
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        CLog.w(TAG, "lyric unavailable for ${song.id}: ${error.javaClass.simpleName}")
        null
    }

    override suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment> {
        val nowSeconds = System.currentTimeMillis() / 1000
        if (kind == CommentKind.HOT) {
            // 热门评论没有独立分页接口：实测 limit 变化不会改变热门条数（固定 15 条），只取第一页。
            if (page > 1) return PageResult(emptyList(), null)
            val body = http.getJson(
                "${BASE}/api/v1/resource/comments/R_SO_4_${song.id}?limit=100&offset=0",
                WyCommentResponse::class.java,
                WY_HEADERS,
            )
            if (body.code != 200) throw PlatformParseException("wy hot comment code=${body.code}")
            return PageResult(body.hotComments.map { it.toComment(nowSeconds) }, null)
        }
        val offset = (page - 1) * COMMENT_PAGE_SIZE
        val body = http.getJson(
            "${BASE}/api/v1/resource/comments/R_SO_4_${song.id}?limit=$COMMENT_PAGE_SIZE&offset=$offset",
            WyCommentResponse::class.java,
            WY_HEADERS,
        )
        if (body.code != 200) throw PlatformParseException("wy comment code=${body.code}")
        val items = body.comments.map { it.toComment(nowSeconds) }
        val total = body.total ?: 0
        val next = if (body.more == true && items.isNotEmpty() && offset + items.size < total) page + 1 else null
        return PageResult(items, next)
    }

    private suspend fun fetchDetail(id: String, page: Int): Pair<WyPlaylistDetail, List<WyPrivilege>> {
        val body = http.getJson(
            "${BASE}/api/v3/playlist/detail?id=$id&n=1000&s=8",
            WyPlaylistDetailResponse::class.java,
            WY_HEADERS,
        )
        if (body.code != 200) throw PlatformParseException("wy playlist detail code=${body.code}")
        val detail = body.playlist ?: throw PlatformParseException("wy playlist detail has no playlist")
        return detail to body.privileges
    }

    /**
     * 歌单被截断时按 `trackIds` 分批补取歌曲详情。
     *
     * 触发条件是 `trackIds` 比 `tracks` 长，而不是写死「超过 200 首」——
     * 实测 `n=1000` 也会被忽略，111 首的歌单 `tracks` 只给 10 条（导入只进来 10 首就是这个原因）。
     * 单次最多 200 个 ID（实测 200 一次能取全 111 首，500 会 HTTP 400），这里每批 100 个留余量。
     * 结果在会话内缓存，避免翻页重复请求（技术方案 6.3）。
     */
    private suspend fun sessionTracks(detail: WyPlaylistDetail): WyTrackBatch? {
        val id = detail.id.toString()
        fullTracks[id]?.let { return it }
        val ids = detail.trackIds.map { it.id }
        if (ids.isEmpty()) return null
        val collected = mutableListOf<WyTrack>()
        val privileges = mutableListOf<WyPrivilege>()
        ids.chunked(BATCH_DETAIL_SIZE).forEach { chunk ->
            val c = URLEncoder.encode(chunk.joinToString(",", "[", "]") { """{"id":$it}""" }, "UTF-8").replace("+", "%20")
            val body = http.getJson(
                "${BASE}/api/v3/song/detail?c=$c",
                WySongDetailResponse::class.java,
                WY_HEADERS,
            )
            if (body.code != 200) throw PlatformParseException("wy song detail code=${body.code}")
            collected += body.songs
            // song/detail 的 privileges 与 songs 一一对应；缺了会退回用歌单详情那份（仅前几首有）。
            privileges += body.privileges
            delay(BATCH_DELAY_MILLIS)
        }
        return collected.takeIf { it.isNotEmpty() }
            ?.let { WyTrackBatch(it, privileges) }
            ?.also { fullTracks[id] = it }
    }

    private suspend fun <T> weapiPost(url: String, payload: Map<String, Any>, type: Class<T>): T {
        val (params, encSecKey) = WyCrypto.weapi(GsonUtil.toJson(payload))
        return http.postForm(
            url,
            mapOf("params" to params, "encSecKey" to encSecKey),
            type,
            WY_HEADERS,
        )
    }

    private val fullTracks = java.util.concurrent.ConcurrentHashMap<String, WyTrackBatch>()

    /** 补取回来的整单歌曲与它们的 privileges（按 trackIds 顺序一一对应）。 */
    private class WyTrackBatch(
        val tracks: List<WyTrack>,
        val privileges: List<WyPrivilege>,
    )

    companion object {
        private const val TAG = "WyPlatformApi"
        private const val BASE = "https://music.163.com"
        const val PLAYLIST_PAGE_SIZE = 30
        const val SONG_PAGE_SIZE = 50
        const val SEARCH_PAGE_SIZE = 30
        const val COMMENT_PAGE_SIZE = 20
        private const val BATCH_DETAIL_SIZE = 100
        private const val BATCH_DELAY_MILLIS = 120L
        private const val SUGGESTION_LIMIT = 10

        private val WY_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/60.0.3112.90 Safari/537.36",
            "Referer" to "https://music.163.com/",
            "Origin" to "https://music.163.com",
        )
    }
}
