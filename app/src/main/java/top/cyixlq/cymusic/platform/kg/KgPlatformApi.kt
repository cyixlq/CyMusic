package top.cyixlq.cymusic.platform.kg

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
import java.net.URLEncoder
import java.util.Base64

/**
 * 酷狗音乐平台层（M12，技术方案 6）。
 *
 * 歌单排序为「最新、最热」（技术方案 2.3）：web 端 `getSpecial` 的 `t` 参数取值 5/6/7，
 * 分别对应推荐/最热/最新；这样不需要 `vendors/infSign.min.js` 的签名库（D2 备选）。
 *
 * 注意：`getSpecial` 与评论只在 HTTP 上可用（HTTPS 证书不匹配），因此这两处使用明文地址；
 * 其余接口（搜索、榜单、歌词、图片）走 HTTPS。
 */
class KgPlatformApi(
    private val http: PlatformHttp = PlatformHttp(),
) : PlatformApi {

    override val platform = Platform.KG
    override val playlistSorts = setOf(PlaylistSort.NEW, PlaylistSort.HOT)

    override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        // t=6 最热，t=7 最新（技术方案 2.3 的排序表）。
        val type = if (sort == PlaylistSort.HOT) 6 else 7
        return specialPlaylists(type, null, page)
    }

    /** 带标签的歌单列表：`c` 参数是标签 ID，为空表示全部（对标 `kg/songList.js`）。 */
    override suspend fun playlists(
        sort: PlaylistSort,
        tag: PlaylistTag?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        if (tag == null) return playlists(sort, page)
        val type = if (sort == PlaylistSort.HOT) 6 else 7
        return specialPlaylists(type, tag.id, page)
    }

    private suspend fun specialPlaylists(
        type: Int,
        tagId: String?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        val body = http.getJson(
            "http://www2.kugou.kugou.com/yueku/v9/special/getSpecial" +
                "?is_ajax=1&cdn=cdn&t=$type&c=${tagId.orEmpty()}&p=$page",
            KgSpecialListResponse::class.java,
            KG_HEADERS,
        )
        val items = body.specialDb.orEmpty().map { it.toSummary() }
        // web 接口不返回总数，按"本页有数据就还能翻"处理。
        return PageResult(items, if (items.isNotEmpty()) page + 1 else null)
    }

    /** 分类标签：`getSpecial`（不带 t/c/分页）返回 `tagids` 分组。 */
    override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> {
        val body = http.getJson(KG_TAG_URL, KgTagResponse::class.java, KG_HEADERS)
        if (body.status != 1) throw PlatformParseException("kg tags status=${body.status}")
        // `tagids` 是「分组名 → { id, data[] }」的映射，分组名在 JSON 的键上。
        return body.data?.tagIds.orEmpty().flatMap { (groupName, group) ->
            group.data.map { tag ->
                PlaylistTag(id = tag.id.toString(), name = tag.name, group = groupName)
            }
        }
    }

    override suspend fun playlistInfo(id: String): PlaylistSummary {
        val body = http.getJson(
            "https://m.kugou.com/plist/list/$id/?json=true",
            KgPlistDetailResponse::class.java,
            KG_PLIST_HEADERS,
        )
        val info = body.info?.list ?: throw PlatformParseException("kg playlist info is empty")
        return info.toSummary().copy(
            id = info.specialid?.toString() ?: id,
            songCount = info.songcount ?: body.list?.list?.info?.size ?: 0,
        )
    }

    override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> {
        // 服务端每页 30（技术方案 6.3），数据层合并为界面页 50 条。
        val needed = page * SONG_PAGE_SIZE
        val collected = mutableListOf<Song>()
        var serverPage = 1
        var total = 0
        while (collected.size < needed) {
            val body = http.getJson(
                "https://mobiles.kugou.com/api/v3/special/song?specialid=$id&page=$serverPage" +
                    "&pagesize=$SERVER_PAGE_SIZE&version=9108&plat=0&area_code=1",
                KgSpecialSongsResponse::class.java,
                KG_HEADERS,
            )
            if (body.errcode != null && body.errcode != 0) {
                throw PlatformParseException("kg playlist songs errcode=${body.errcode}")
            }
            val data = body.data ?: break
            total = data.total ?: 0
            if (data.info.isEmpty()) break
            collected += data.info.map { it.toSong() }
            serverPage++
            if (collected.size >= total) break
        }
        val from = (page - 1) * SONG_PAGE_SIZE
        val items = collected.drop(from).take(SONG_PAGE_SIZE)
        return PageResult(items, if (from + items.size < total) page + 1 else null)
    }

    override suspend fun boards(): List<Board> {
        val body = http.getJson(RANK_LIST_URL, KgRankListResponse::class.java, KG_HEADERS)
        if (body.errcode != null && body.errcode != 0) {
            throw PlatformParseException("kg rank errcode=${body.errcode}")
        }
        return body.data?.info.orEmpty()
            .filter { it.isvol == 1 && it.rankid != null }
            .map { it.toBoard(GROUP_TOP) }
    }

    /**
     * 榜单歌曲：`api/v3/rank/song` 一次返回一页，`page` 从 1 开始（对标 `kg/leaderboard.js`）。
     * 该接口只在 HTTP 上可用（HTTPS 证书不匹配），与歌单列表一致。
     */
    override suspend fun boardSongs(id: String, page: Int): PageResult<Song> {
        val body = http.getJson(
            "https://mobiles.kugou.com/api/v3/rank/song?version=9108&ranktype=1&plat=0" +
                "&pagesize=$BOARD_PAGE_SIZE&area_code=1&page=$page&rankid=$id&with_res_tag=0",
            KgRankSongsResponse::class.java,
            KG_HEADERS,
        )
        if (body.errcode != null && body.errcode != 0) {
            throw PlatformParseException("kg board songs errcode=${body.errcode}")
        }
        val data = body.data ?: return PageResult(emptyList(), null)
        val items = data.info.map { it.toSong() }
        val total = data.total ?: 0
        val fetched = (page - 1) * BOARD_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    /**
     * 搜索联想：`searchtip.kugou.com/getSearchTip`。
     *
     * `data` 是分组数组，第一组是歌名候选（「七里香」「七里香 周杰伦」…），
     * 第二组多为歌手/专辑；统一按 `HintInfo` 取关键词，保持平台给的顺序。
     */
    override suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "https://searchtip.kugou.com/getSearchTip?keyword=$encoded" +
                "&MusicTipCount=$SUGGESTION_LIMIT&MVTipCount=0&albumCount=0&foldername=",
            KgSuggestResponse::class.java,
            KG_HEADERS,
        )
        if (body.status != 1) return emptyList()
        return body.data.orEmpty()
            .flatMap { group -> group.recordDatas.orEmpty() }
            .mapNotNull { item -> item.hintInfo?.takeIf { it.isNotBlank() } }
            .distinct()
            .take(SUGGESTION_LIMIT)
            .map { SearchSuggestion(it) }
    }

    override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "https://songsearch.kugou.com/song_search_v2?keyword=$encoded&page=$page" +
                "&pagesize=$SEARCH_PAGE_SIZE&userid=0&clientver=&platform=WebFilter&filter=2" +
                "&iscorrection=1&privilege_filter=0&area_code=1",
            KgSearchResponse::class.java,
            KG_SEARCH_HEADERS,
        )
        if (body.status != 1) throw PlatformParseException("kg search status=${body.status}")
        val data = body.data ?: return PageResult(emptyList(), null)
        val items = data.lists.map { it.toSong() }
        val total = data.total ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    /** 歌单搜索（Q23）：`api/v3/search/special`，`page` 从 1 开始。 */
    override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "https://mobiles.kugou.com/api/v3/search/special?keyword=$encoded&page=$page" +
                "&pagesize=$SEARCH_PAGE_SIZE&version=9108&plat=0&area_code=1",
            KgSpecialSearchResponse::class.java,
            KG_HEADERS,
        )
        if (body.errcode != null && body.errcode != 0) {
            throw PlatformParseException("kg playlist search errcode=${body.errcode}")
        }
        val data = body.data ?: return PageResult(emptyList(), null)
        val items = data.info.map { it.toSummary() }
        val total = data.total ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    override suspend fun lyric(song: Song): String? = try {
        fetchLyric(song)
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        CLog.w(TAG, "lyric unavailable for ${song.id}: ${error.javaClass.simpleName}")
        null
    }

    /**
     * 先按歌名与 hash 搜索候选，再下载 `lrc` 格式（Base64 文本）。
     * `krc` 是酷狗私有格式，需要额外解密（技术方案 6.5 待移植项），本期只取 lrc。
     */
    private suspend fun fetchLyric(song: Song): String? {
        val hash = song.extra["hash"] ?: song.extra["hash_320"] ?: return null
        val keyword = URLEncoder.encode("${song.artist} - ${song.name}", "UTF-8").replace("+", "%20")
        val search = http.getJson(
            "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$keyword&hash=$hash" +
                "&timelength=${song.duration / 1000}&lrctxt=1",
            KgLyricSearchResponse::class.java,
            KG_LYRIC_HEADERS,
        )
        val candidate = search.candidates.firstOrNull() ?: return null
        val id = candidate.id ?: return null
        val accessKey = candidate.accesskey ?: return null
        // 首选 lrc（纯 Base64 文本）；没有 lrc 候选时下载 krc 并本地解码。
        val preferred = if (candidate.krctype == 1 && candidate.contenttype != 1) "krc" else "lrc"
        return downloadAndDecode(id, accessKey, preferred) ?: run {
            val fallback = if (preferred == "krc") "lrc" else "krc"
            downloadAndDecode(id, accessKey, fallback)
        }
    }

    private suspend fun downloadAndDecode(id: String, accessKey: String, fmt: String): String? {
        val download = http.getJson(
            "https://lyrics.kugou.com/download?ver=1&client=pc&id=$id&accesskey=$accessKey&fmt=$fmt&charset=utf8",
            KgLyricDownloadResponse::class.java,
            KG_LYRIC_HEADERS,
        )
        val content = download.content ?: return null
        return when (download.fmt ?: fmt) {
            "krc" -> KgLyricDecoder.decode(content)?.let(KgLyricDecoder::toLrc)
            else -> runCatching { String(Base64.getDecoder().decode(content), Charsets.UTF_8) }
                .getOrNull()
                ?.removePrefix("﻿")
                ?.let { KgLyricDecoder.stripWordTags(it) }
                ?.takeIf { it.isNotBlank() }
        }
    }

    override suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment> {
        val nowSeconds = System.currentTimeMillis() / 1000
        val hash = song.extra["hash"] ?: song.extra["hash_320"] ?: song.id
        val path = if (kind == CommentKind.HOT) "topliked" else "newest"
        val time = System.currentTimeMillis()
        // 签名参数顺序无关：[kgSignatureParams] 内部会排序。
        val params = "dfid=0&mid=$COMMENT_MID&clienttime=$time&uuid=0&extdata=$hash" +
            "&appid=1005&code=$COMMENT_CODE&schash=$hash&clientver=11409" +
            "&p=$page&clienttoken=&pagesize=$COMMENT_PAGE_SIZE&ver=10&kugouid=0"
        // 评论接口只在 HTTP 上可用（HTTPS 证书不匹配）。
        val body = http.getJson(
            "http://m.comment.service.kugou.com/r/v1/rank/$path?$params&signature=${kgSignatureParams(params)}",
            KgCommentResponse::class.java,
            KG_COMMENT_HEADERS,
        )
        if (body.errCode != null && body.errCode != 0) {
            throw PlatformParseException("kg comment err_code=${body.errCode}")
        }
        val items = body.list.map { it.toComment(nowSeconds) }
        val total = body.count ?: 0
        val fetched = (page - 1) * COMMENT_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    companion object {
        private const val TAG = "KgPlatformApi"
        private const val RANK_LIST_URL =
            "https://mobiles.kugou.com/api/v5/rank/list?version=9108&plat=0&showtype=2" +
                "&parentid=0&apiver=6&area_code=1&withsong=1"
        private const val GROUP_TOP = "排行榜"

        /** 评论接口要求固定设备标识与 `code`；均为对标项目中的公开常量，不含用户凭据。 */
        private const val COMMENT_MID = "16249512204336365674023395779019"
        private const val COMMENT_CODE = "fc4be23b4e972707f36b8a828a93ba8a"

        /** 标签接口：不带 `t`/`c`/`p` 时返回 `tagids` 全部分组。 */
        private const val KG_TAG_URL =
            "http://www2.kugou.kugou.com/yueku/v9/special/getSpecial?is_smarty=1&cdn=cdn"

        const val PLAYLIST_PAGE_SIZE = 30
        const val SONG_PAGE_SIZE = 50
        const val SEARCH_PAGE_SIZE = 30
        const val COMMENT_PAGE_SIZE = 20
        const val BOARD_PAGE_SIZE = 50
        private const val SUGGESTION_LIMIT = 10
        private const val SERVER_PAGE_SIZE = 30

        private val UA =
            "Mozilla/5.0 (Linux; Android 10; HLK-AL00) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/104.0.5112.102 Mobile Safari/537.36 EdgA/104.0.1293.70"

        private val KG_HEADERS = mapOf(
            "User-Agent" to UA,
            "Referer" to "https://m.kugou.com/",
        )
        private val KG_PLIST_HEADERS = KG_HEADERS
        private val KG_SEARCH_HEADERS = mapOf("User-Agent" to UA)
        private val KG_LYRIC_HEADERS = mapOf(
            "User-Agent" to "KuGou2012-9020-ExpandSearchManager",
            "KG-RC" to "1",
            "KG-THash" to "expand_search_manager.cpp:852736169:451",
        )
        private val KG_COMMENT_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/107.0.0.0 Safari/537.36 Edg/107.0.1418.24",
        )
    }
}

/** web 歌单列表的响应体（`special_db` 为数组，字段名带下划线）。 */
internal data class KgSpecialListResponse(
    @com.google.gson.annotations.SerializedName("special_db")
    val specialDb: List<KgPlaylist>? = null,
)
