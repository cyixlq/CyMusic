package top.cyixlq.cymusic.platform.tx

import com.google.gson.annotations.SerializedName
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
import java.util.Base64

/**
 * QQ 音乐平台层（M10，技术方案 6）。
 *
 * 歌单排序为「推荐、最热、最新」（技术方案 2.3）：
 * 推荐走 `PlaylistSquare.GetRecommendWhole`，最热/最新走分类接口的 `titleid` 3 与 2。
 * 歌词优先取音乐老接口的 Base64 LRC（无需 QRC 的 3DES 解码），拿不到再退回 QRC 接口。
 */
class TxPlatformApi(
    private val http: PlatformHttp = PlatformHttp(),
) : PlatformApi {

    override val platform = Platform.TX
    override val playlistSorts = setOf(PlaylistSort.RECOMMEND, PlaylistSort.HOT, PlaylistSort.NEW)

    override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        return if (sort == PlaylistSort.RECOMMEND) recommendPlaylists(page) else categoryPlaylists(sort, page)
    }

    private suspend fun recommendPlaylists(page: Int): PageResult<PlaylistSummary> {
        val payload = mapOf(
            "comm" to mapOf("cv" to 1602, "ct" to 20),
            "playlist" to mapOf(
                "module" to "music.playlist.PlaylistSquare",
                "method" to "GetRecommendWhole",
                "param" to mapOf(
                    "IsReqFeed" to true,
                    "FeedReq" to mapOf(
                        "From" to (page - 1) * PLAYLIST_PAGE_SIZE,
                        "Size" to PLAYLIST_PAGE_SIZE,
                    ),
                ),
            ),
        )
        val url = "$MUSICU?loginUin=0&hostUin=0&format=json&inCharset=utf-8&outCharset=utf-8" +
            "&notice=0&platform=wk_v15.json&needNewCode=0&data=" +
            URLEncoder.encode(GsonUtil.toJson(payload), "UTF-8").replace("+", "%20")
        val body = http.getJson(url, TxRecommendResponse::class.java, TX_HEADERS)
        if (body.code != 0) throw PlatformParseException("tx recommend code=${body.code}")
        val feed = body.playlist?.data?.feedRsp ?: return PageResult(emptyList(), null)
        val items = feed.list.mapNotNull { it.playlist?.basic?.toSummary() }
        return PageResult(items, if (items.size >= PLAYLIST_PAGE_SIZE) page + 1 else null)
    }

    /**
     * 带标签的歌单列表：与 [categoryPlaylists] 同接口，只把 `titleid` 换成标签 ID。
     *
     * 没选标签时退化为普通分类列表，选定标签后「推荐」也按标签走（与对标项目一致）。
     */
    override suspend fun playlists(
        sort: PlaylistSort,
        tag: PlaylistTag?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        if (tag == null) return playlists(sort, page)
        val titleId = tag.id.toIntOrNull() ?: return playlists(sort, page)
        return categoryPlaylists(titleId, page)
    }

    /** 分类标签：`get_all_categories` 返回「热门 / 主题 / 场景」等分组。 */
    override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> {
        val payload = mapOf(
            "tags" to mapOf(
                "method" to "get_all_categories",
                "param" to mapOf("qq" to ""),
                "module" to "playlist.PlaylistAllCategoriesServer",
            ),
        )
        val url = "$MUSICU?loginUin=0&hostUin=0&format=json&inCharset=utf-8&outCharset=utf-8" +
            "&notice=0&platform=wk_v15.json&needNewCode=0&data=" +
            URLEncoder.encode(GsonUtil.toJson(payload), "UTF-8").replace("+", "%20")
        val body = http.getJson(url, TxTagsResponse::class.java, TX_HEADERS)
        if (body.code != 0) throw PlatformParseException("tx tags code=${body.code}")
        return body.tags?.data?.groups.orEmpty().flatMap { group ->
            group.items.map { tag ->
                PlaylistTag(id = tag.id.toString(), name = tag.name, group = group.groupName)
            }
        }
    }

    /**
     * 搜索联想：`smartbox_new.fcg` 一次返回歌曲/歌手/专辑三组候选。
     *
     * 歌曲候选带上歌手名（「七里香 周杰伦」）更利于点选后精确命中；
     * 歌手与专辑只在歌曲不足时补充，避免联想列表被非歌曲项占满。
     */
    override suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "$SMARTBOX?key=$encoded&format=json",
            TxSmartBoxResponse::class.java,
            TX_SEARCH_HEADERS,
        )
        if (body.code != 0) return emptyList()
        val data = body.data ?: return emptyList()
        val songs = data.song?.itemlist.orEmpty().mapNotNull { item ->
            val name = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val singer = item.singer?.takeIf { it.isNotBlank() }
            SearchSuggestion(
                // 与对标项目一致用「歌名 - 歌手」，搜索接口对这种格式的匹配更好。
                keyword = if (singer != null) "$name - $singer" else name,
                hint = singer,
            )
        }
        val others = data.singer?.itemlist.orEmpty().mapNotNull { item ->
            item.name?.takeIf { it.isNotBlank() }?.let { SearchSuggestion(it, "歌手") }
        } + data.album?.itemlist.orEmpty().mapNotNull { item ->
            item.name?.takeIf { it.isNotBlank() }?.let { SearchSuggestion(it, "专辑") }
        }
        return (songs + others).distinctBy { it.keyword }.take(SUGGESTION_LIMIT)
    }

    private suspend fun categoryPlaylists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        val titleId = if (sort == PlaylistSort.NEW) 2 else 3
        return categoryPlaylists(titleId, page)
    }

    private suspend fun categoryPlaylists(titleId: Int, page: Int): PageResult<PlaylistSummary> {
        val payload = mapOf(
            "comm" to mapOf("cv" to 1602, "ct" to 20),
            "playlist" to mapOf(
                "method" to "get_category_content",
                "param" to mapOf(
                    "titleid" to titleId,
                    "caller" to "0",
                    "category_id" to titleId,
                    "size" to PLAYLIST_PAGE_SIZE,
                    "page" to page - 1,
                    "use_page" to 1,
                ),
                "module" to "playlist.PlayListCategoryServer",
            ),
        )
        val url = "$MUSICU?loginUin=0&hostUin=0&format=json&inCharset=utf-8&outCharset=utf-8" +
            "&notice=0&platform=wk_v15.json&needNewCode=0&data=" +
            URLEncoder.encode(GsonUtil.toJson(payload), "UTF-8").replace("+", "%20")
        val body = http.getJson(url, TxCategoryResponse::class.java, TX_HEADERS)
        if (body.code != 0) throw PlatformParseException("tx category code=${body.code}")
        val content = body.playlist?.data?.content ?: return PageResult(emptyList(), null)
        val items = content.items.mapNotNull { it.basic?.toSummary() }
        val total = content.totalCount ?: 0
        val fetched = (page - 1) * PLAYLIST_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    override suspend fun playlistInfo(id: String): PlaylistSummary =
        fetchPlaylistDetail(id).toSummary(id)

    override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> {
        val detail = fetchPlaylistDetail(id)
        return slice(detail.songlist.map { it.toSong() }, page)
    }

    override suspend fun boards(): List<Board> {
        val body = http.getJson("$TOP_LIST?$TOP_LIST_QUERY", TxToplistListResponse::class.java, TX_HEADERS)
        if (body.code != 0) throw PlatformParseException("tx toplist code=${body.code}")
        return body.data?.topList.orEmpty()
            .filter { it.id > 0 }
            .map { it.toBoard() }
    }

    /**
     * 榜单歌曲：`musicToplist.ToplistInfoServer / GetDetail` 一次返回整榜（对标 `tx/leaderboard.js`），
     * 数据层按界面每页 50 条切分。
     */
    override suspend fun boardSongs(id: String, page: Int): PageResult<Song> {
        val topId = id.toIntOrNull() ?: throw PlatformParseException("tx board id not numeric: $id")
        val payload = mapOf(
            "toplist" to mapOf(
                "module" to "musicToplist.ToplistInfoServer",
                "method" to "GetDetail",
                "param" to mapOf("topid" to topId, "num" to BOARD_FETCH_LIMIT, "period" to ""),
            ),
            "comm" to mapOf("uin" to 0, "format" to "json", "ct" to 20, "cv" to 1859),
        )
        val body = http.postJson(MUSICU, GsonUtil.toJson(payload), TxToplistDetailResponse::class.java, TX_HEADERS)
        if (body.code != 0 || body.toplist?.code != 0) {
            throw PlatformParseException("tx board songs code=${body.code}")
        }
        // 上面的 `body.toplist?.code != 0` 已经排除 null（null 会进 throw 分支），
        // 这里编译器已把 toplist 智能转换为非空，不需要再写 `?.`。
        val all = body.toplist.data?.songs.orEmpty().map { it.toSong() }
        val from = (page - 1) * SONG_PAGE_SIZE
        val items = all.drop(from).take(SONG_PAGE_SIZE)
        return PageResult(items, if (from + items.size < all.size) page + 1 else null)
    }

    override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val url = "$SEARCH?s=$encoded&w=$encoded&p=$page&n=$SEARCH_PAGE_SIZE&format=json&cr=1&t=0"
        val body = http.getJson(url, TxSearchResponse::class.java, TX_SEARCH_HEADERS)
        if (body.code != 0) throw PlatformParseException("tx search code=${body.code}")
        val song = body.data?.song ?: return PageResult(emptyList(), null)
        val items = song.list.map { it.toSong() }
        val total = song.totalnum ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    /** 歌单搜索（Q23）：`client_music_search_songlist`，无需签名。 */
    override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val url = "$PLAYLIST_SEARCH?page_no=${page - 1}&num_per_page=$SEARCH_PAGE_SIZE&format=json" +
            "&query=$encoded&remoteplace=txt.yqq.playlist&inCharset=utf8&outCharset=utf-8"
        val body = http.getJson(url, TxPlaylistSearchResponse::class.java, TX_SEARCH_HEADERS)
        if (body.code != 0) throw PlatformParseException("tx playlist search code=${body.code}")
        val data = body.data ?: return PageResult(emptyList(), null)
        val items = data.list.map { it.toSummary() }
        val total = data.sum ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    override suspend fun lyric(song: Song): String? = try {
        legacyLyric(song.id) ?: qrcLyric(song.extra["songId"]?.toLongOrNull() ?: song.id.toLongOrNull())
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        CLog.w(TAG, "lyric unavailable for ${song.id}: ${error.javaClass.simpleName}")
        null
    }

    /** 老歌词接口返回 Base64 的标准 LRC，无需 QRC 解密。 */
    private suspend fun legacyLyric(mid: String): String? {
        val body = http.getJson(
            "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=$mid" +
                "&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&platform=yqq",
            TxLegacyLyricResponse::class.java,
            TX_LYRIC_HEADERS,
        )
        if (body.code != 0) return null
        val raw = body.lyric ?: return null
        val decoded = runCatching {
            String(Base64.getDecoder().decode(raw), Charsets.UTF_8)
        }.getOrNull().orEmpty()
        return decoded.takeIf { it.isNotBlank() }
    }

    /**
     * QRC 接口作为兜底。
     *
     * 该接口的 `lyric` 字段是 3DES + zlib 加密的十六进制串；本期不做该解密（技术方案 6.5 的
     * 移植项在 M13 评估），因此只取未加密的 `trans`（翻译歌词），拿不到就返回 null。
     */
    private suspend fun qrcLyric(songId: Long?): String? {
        if (songId == null || songId <= 0L) return null
        val payload = mapOf(
            "comm" to mapOf("ct" to "19", "cv" to "1859", "uin" to "0"),
            "req" to mapOf(
                "method" to "GetPlayLyricInfo",
                "module" to "music.musichallSong.PlayLyricInfo",
                "param" to mapOf(
                    "format" to "json",
                    "crypt" to 1,
                    "ct" to 19,
                    "cv" to 1873,
                    "interval" to 0,
                    "lrc_t" to 0,
                    "qrc" to 1,
                    "qrc_t" to 0,
                    "roma" to 1,
                    "roma_t" to 0,
                    "songID" to songId,
                    "trans" to 1,
                    "trans_t" to 0,
                    "type" to -1,
                ),
            ),
        )
        val body = http.postJson(
            MUSICU,
            GsonUtil.toJson(payload),
            TxLyricResponse::class.java,
            TX_LYRIC_HEADERS,
        )
        if (body.code != 0 || body.req?.code != 0) return null
        // `req` 已由上一行排除 null，这里直接解引用即可。
        return body.req.data?.trans?.takeIf { it.isNotBlank() }
    }

    override suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment> {
        val nowSeconds = System.currentTimeMillis() / 1000
        val songId = song.extra["songId"]?.toLongOrNull()
            ?: resolveSongId(song.id)
            ?: throw PlatformParseException("tx comment needs songId for ${song.id}")
        return if (kind == CommentKind.HOT) hotComments(songId, page, nowSeconds) else latestComments(songId, page, nowSeconds)
    }

    private suspend fun latestComments(songId: Long, page: Int, nowSeconds: Long): PageResult<Comment> {
        val form = mapOf(
            "uin" to "0",
            "format" to "json",
            "cid" to "205360772",
            "reqtype" to "2",
            "biztype" to "1",
            "topid" to songId.toString(),
            "cmd" to "8",
            "needmusiccrit" to "1",
            "pagenum" to (page - 1).toString(),
            "pagesize" to COMMENT_PAGE_SIZE.toString(),
        )
        val body = http.postForm(
            "https://c.y.qq.com/base/fcgi-bin/fcg_global_comment_h5.fcg",
            form,
            TxCommentResponse::class.java,
            TX_SEARCH_HEADERS,
        )
        if (body.code != 0) throw PlatformParseException("tx comment code=${body.code}")
        val data = body.comment ?: return PageResult(emptyList(), null)
        val items = data.comments.map { it.toComment(nowSeconds) }
        val total = data.total ?: 0
        val fetched = (page - 1) * COMMENT_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    private suspend fun hotComments(songId: Long, page: Int, nowSeconds: Long): PageResult<Comment> {
        val payload = mapOf(
            "comm" to mapOf(
                "cv" to 4747474,
                "ct" to 24,
                "format" to "json",
                "inCharset" to "utf-8",
                "outCharset" to "utf-8",
                "notice" to 0,
                "platform" to "yqq.json",
                "needNewCode" to 1,
                "uin" to 0,
            ),
            "req" to mapOf(
                "module" to "music.globalComment.CommentRead",
                "method" to "GetHotCommentList",
                "param" to mapOf(
                    "BizType" to 1,
                    "BizId" to songId.toString(),
                    "LastCommentSeqNo" to "",
                    "PageSize" to COMMENT_PAGE_SIZE,
                    "PageNum" to page - 1,
                    "HotType" to 1,
                    "WithAirborne" to 0,
                    "PicEnable" to 1,
                ),
            ),
        )
        val body = http.postJson(MUSICU, GsonUtil.toJson(payload), TxHotCommentResponse::class.java, TX_HOT_COMMENT_HEADERS)
        if (body.code != 0 || body.req?.code != 0) throw PlatformParseException("tx hot comment code=${body.code}")
        // `req` 已由上一行排除 null，这里直接解引用即可。
        val list = body.req.data?.commentList ?: return PageResult(emptyList(), null)
        val items = list.comments.map { it.toComment(nowSeconds) }
        val total = list.total ?: 0
        val fetched = (page - 1) * COMMENT_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    /** 搜索与榜单结果已带数字 ID；缺失时用 `mid` 反查歌曲详情。 */
    private suspend fun resolveSongId(mid: String): Long? {
        songIdCache[mid]?.let { return it }
        val body = runCatching {
            http.getJson("$MUSICU?$SONG_DETAIL_QUERY&mid=$mid", TxSongDetailResponse::class.java, TX_HEADERS)
        }.getOrNull() ?: return null
        val id = body.req?.data?.trackInfo?.firstOrNull()?.id ?: return null
        songIdCache[mid] = id
        return id
    }

    private suspend fun fetchPlaylistDetail(id: String): TxPlaylistDetail {
        val body = http.getJson(
            "https://c.y.qq.com/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1" +
                "&onlysong=0&new_format=1&disstid=$id&loginUin=0&hostUin=0&format=json" +
                "&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0",
            TxPlaylistDetailResponse::class.java,
            TX_PLAYLIST_HEADERS,
        )
        if (body.code != 0) throw PlatformParseException("tx playlist detail code=${body.code}")
        val detail = body.cdlist.firstOrNull()
        if (body.subcode == 0 && detail != null) return detail
        return fetchDissInfo(id)
    }

    /** cdinfo 对部分歌单返回 subcode 4000，回退到 uniform_get_Dissinfo（与 lx-music-mobile 一致）。 */
    private suspend fun fetchDissInfo(id: String): TxPlaylistDetail {
        val disstid = id.toLongOrNull() ?: throw PlatformParseException("tx playlist id not numeric: $id")
        val payload = mapOf(
            "comm" to mapOf(
                "cv" to 4747474,
                "ct" to 24,
                "format" to "json",
                "inCharset" to "utf-8",
                "outCharset" to "utf-8",
                "platform" to "yqq.json",
                "needNewCode" to 1,
                "uin" to 0,
            ),
            "req_1" to mapOf(
                "module" to "music.srfDissInfo.aiDissInfo",
                "method" to "uniform_get_Dissinfo",
                "param" to mapOf(
                    "disstid" to disstid,
                    "userinfo" to 1,
                    "tag" to 1,
                    "orderlist" to 1,
                    "song_begin" to 0,
                    "song_num" to DISS_INFO_SONG_LIMIT,
                    "onlysonglist" to 0,
                    "enc_host_uin" to "",
                ),
            ),
        )
        val headers = TX_PLAYLIST_HEADERS + mapOf("Referer" to "https://y.qq.com/n/yqq/playsquare/$disstid.html")
        val body = http.postJson(MUSICU, GsonUtil.toJson(payload), TxDissInfoResponse::class.java, headers)
        if (body.code != 0 || body.req?.code != 0) {
            throw PlatformParseException("tx playlist detail fallback code=${body.code}")
        }
        // `req` 已由上面的 throw 分支排除 null。
        return body.req.data?.toPlaylistDetail() ?: throw PlatformParseException("tx playlist detail fallback is empty")
    }

    private fun slice(all: List<Song>, page: Int): PageResult<Song> {
        val from = (page - 1) * SONG_PAGE_SIZE
        val items = all.drop(from).take(SONG_PAGE_SIZE)
        return PageResult(items, if (from + items.size < all.size) page + 1 else null)
    }

    private val songIdCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    companion object {
        private const val TAG = "TxPlatformApi"
        private const val MUSICU = "https://u.y.qq.com/cgi-bin/musicu.fcg"
        private const val SEARCH = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp"
        private const val PLAYLIST_SEARCH = "https://c.y.qq.com/soso/fcgi-bin/client_music_search_songlist"
        private const val TOP_LIST = "https://c.y.qq.com/v8/fcg-bin/fcg_myqq_toplist.fcg"
        private const val SMARTBOX = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg"
        private const val SUGGESTION_LIMIT = 10
        private const val TOP_LIST_QUERY =
            "g_tk=1928093487&inCharset=utf-8&outCharset=utf-8&notice=0&format=json&uin=0&needNewCode=1&platform=h5"
        private const val SONG_DETAIL_QUERY = "format=json&data=%7B%22comm%22%3A%7B%22ct%22%3A24%2C%22cv%22%3A0%7D%7D"
        const val PLAYLIST_PAGE_SIZE = 36
        const val SONG_PAGE_SIZE = 50
        const val SEARCH_PAGE_SIZE = 30
        const val COMMENT_PAGE_SIZE = 20
        const val BOARD_FETCH_LIMIT = 300
        private const val DISS_INFO_SONG_LIMIT = 100000

        private val TX_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (compatible; MSIE 9.0; Windows NT 6.1; WOW64; Trident/5.0)",
            "Referer" to "https://y.qq.com/",
        )
        private val TX_SEARCH_HEADERS = TX_HEADERS + mapOf("Origin" to "https://y.qq.com")
        private val TX_PLAYLIST_HEADERS = TX_HEADERS + mapOf("Origin" to "https://y.qq.com")
        private val TX_LYRIC_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/86.0.4240.198 Safari/537.36",
            "Referer" to "https://y.qq.com/",
        )
        private val TX_HOT_COMMENT_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/113.0.0.0 Safari/537.36 Edg/113.0.0.0",
            "Referer" to "https://y.qq.com/",
            "Origin" to "https://y.qq.com",
        )
    }
}

/** 老歌词接口的响应（与主 DTO 分开，避免字段冲突）。 */
internal data class TxLegacyLyricResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("subcode") val subcode: Int = 0,
    @SerializedName("lyric") val lyric: String? = null,
    @SerializedName("trans") val trans: String? = null,
)

/** `musicu.fcg` 歌曲详情（mid → 数字 ID）。 */
internal data class TxSongDetailResponse(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("req") val req: TxSongDetailPayload? = null,
)

internal data class TxSongDetailPayload(
    @SerializedName("code") val code: Int = 0,
    @SerializedName("data") val data: TxSongDetailData? = null,
)

internal data class TxSongDetailData(
    @SerializedName("trackInfo") val trackInfo: List<TxSongDetailTrack> = emptyList(),
)

internal data class TxSongDetailTrack(@SerializedName("id") val id: Long = 0)
