package top.cyixlq.cymusic.platform.kw

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.GsonUtil
import java.net.URLEncoder

class KwPlatformApi(
    private val fetcher: KwFetcher = KwFetcher(),
) : PlatformApi {

    override val platform = Platform.KW
    override val playlistSorts = setOf(PlaylistSort.NEW, PlaylistSort.HOT)

    override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        val order = if (sort == PlaylistSort.HOT) "hot" else "new"
        val data = fetcher.getJson(
            "https://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList" +
                "?loginUid=0&loginSid=0&appUid=76039576&order=$order&pn=${page - 1}&rn=$PLAYLIST_PAGE_SIZE",
            KwPlaylistListResponse::class.java,
        ).data ?: throw KwParseException("playlist list has no data")
        val items = data.data.map { it.toSummary() }
        val fetched = data.pn * PLAYLIST_PAGE_SIZE + items.size
        val total = data.total?.toIntOrNull() ?: fetched
        return PageResult(items, if (fetched < total && items.isNotEmpty()) page + 1 else null)
    }

    /**
     * 带标签的歌单列表（对标 `kw/songList.js` 的 `getTagPlayList`）。
     *
     * 标签 ID 形如 `366-10000`（`id-digest`），请求只需前半段；该接口不支持排序参数，
     * 因此「最新 / 最热」在选定标签后由同一份数据提供。
     */
    override suspend fun playlists(
        sort: PlaylistSort,
        tag: PlaylistTag?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        if (tag == null) return playlists(sort, page)
        val tagId = tag.id.substringBefore('-')
        val data = fetcher.getJson(
            "https://wapi.kuwo.cn/api/pc/classify/playlist/getTagPlayList" +
                "?loginUid=0&loginSid=0&appUid=76039576&id=$tagId&pn=${page - 1}&rn=$PLAYLIST_PAGE_SIZE",
            KwPlaylistListResponse::class.java,
        ).data ?: throw KwParseException("tag playlist list has no data")
        val items = data.data.map { it.toSummary() }
        val fetched = data.pn * PLAYLIST_PAGE_SIZE + items.size
        val total = data.total?.toIntOrNull() ?: fetched
        return PageResult(items, if (fetched < total && items.isNotEmpty()) page + 1 else null)
    }

    /** 分类标签：`getTagList` 返回按「场景 / 心情 / 曲风流派」等分组的标签。 */
    override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> {
        val body = fetcher.getJson(KW_TAG_LIST_URL, KwTagListResponse::class.java)
        if (body.code != 200) throw KwParseException("tag list code=${body.code}")
        return body.data.orEmpty().flatMap { group ->
            group.data.orEmpty()
                .filter { it.digest == TAG_DIGEST_PLAYLIST }
                .map { tag -> PlaylistTag(id = "${tag.id}-${tag.digest}", name = tag.name, group = group.name) }
        }
    }

    override suspend fun playlistInfo(id: String): PlaylistSummary =
        fetchPlaylistDetail(id, 0, 1).toSummary(id)

    override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> {
        val all = fetchPlaylistSongs(id)
        val from = (page - 1) * SONG_PAGE_SIZE
        val items = all.drop(from).take(SONG_PAGE_SIZE)
        return PageResult(items, if (from + items.size < all.size) page + 1 else null)
    }

    override suspend fun boards(): List<Board> {
        val root = fetcher.getJson(BOARD_TREE_URL, KwBoardNode::class.java)
        return flattenBoards(root)
    }

    override suspend fun lyric(song: Song): String? = try {
        val bytes = fetcher.fetchBytes(
            "https://mlyric.kuwo.cn/mobi.s?f=web&type=lyric&lrcx=0&rid=${song.id}&encode=utf8",
        )
        KwLyricDecoder.decode(bytes)
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        CLog.w(TAG, "lyric unavailable for ${song.id}: ${error.javaClass.simpleName}")
        null
    }

    override suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment> {
        val type = if (kind == CommentKind.HOT) "get_rec_comment" else "get_comment"
        val start = (page - 1).coerceAtLeast(0) * COMMENT_PAGE_SIZE
        val body = fetcher.getJson(
            "https://ncomment.kuwo.cn/com.s?f=web&aapiver=1&prod=kwplayer_ar_10.5.2.0" +
                "&digest=15&msgflag=1&newver=3&uid=0&type=$type&sid=${song.id}" +
                "&start=$start&count=$COMMENT_PAGE_SIZE",
            KwCommentResponse::class.java,
        )
        val nowSeconds = System.currentTimeMillis() / 1000
        val raw = if (kind == CommentKind.HOT) body.hotComments else body.comments
        val items = raw.map { it.toComment(nowSeconds) }
        val total = (if (kind == CommentKind.HOT) body.hotCommentsCounts else body.commentsCounts)
            ?.toIntOrNull() ?: 0
        val fetched = start + items.size
        return PageResult(items, if (fetched < total && items.isNotEmpty()) page + 1 else null)
    }

    /**
     * 榜单歌曲（Q22）。
     *
     * `wbd.kuwo.cn/api/bd/bang/bang_info` 的请求参数与响应体都是 AES-128-ECB 加密的，
     * 规则见 [KwWbdCrypto]。响应一次只返回一页，用 `pn` 翻页（从 0 开始）。
     */
    override suspend fun boardSongs(id: String, page: Int): PageResult<Song> {
        val body = com.google.gson.JsonObject().apply {
            addProperty("uid", "")
            addProperty("devId", "")
            addProperty("sFrom", "kuwo_sdk")
            addProperty("user_type", "AP")
            addProperty("carSource", "kwplayercar_ar_6.0.1.0_apk_keluze.apk")
            addProperty("id", id)
            addProperty("pn", page - 1)
            addProperty("rn", BOARD_PAGE_SIZE)
        }
        val query = KwWbdCrypto.buildParam(body.toString(), System.currentTimeMillis())
        val raw = fetcher.fetchText("$BOARD_DETAIL_URL?$query", KW_BOARD_HEADERS)
        val json = runCatching { KwWbdCrypto.decodeData(raw) }
            .getOrElse { throw KwParseException("board detail decrypt failed") }
        val response = runCatching {
            GsonUtil.getGson().fromJson(json, KwBangResponse::class.java)
        }.getOrNull() ?: throw KwParseException("board detail empty")
        if (response.code != 200) throw KwParseException("board detail code=${response.code}")
        val data = response.data ?: throw KwParseException("board detail has no data")
        val items = data.musiclist.map { it.toSong() }
        val total = data.total?.toIntOrNull() ?: 0
        val fetched = (page - 1) * BOARD_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val body = fetcher.getJson(
            "https://search.kuwo.cn/r.s?client=kt&all=$encoded&pn=${page - 1}&rn=$SEARCH_PAGE_SIZE" +
                "&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1" +
                "&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1",
            KwSearchResponse::class.java,
        )
        val items = body.abslist.map { it.toSong() }
        val total = body.total?.toIntOrNull() ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (fetched < total && items.isNotEmpty()) page + 1 else null)
    }

    /**
     * 搜索联想：`tips.kuwo.cn/t.s`（对标 lx-music-mobile 的 `kw/tipSearch.js`）。
     *
     * 该接口直接返回候选词数组（`WORDITEMS[].RELWORD`），不需要 token；
     * 站点自带的 `/api/www/search/searchKey` 需要签发的 token 且会返回 `request is illegal`，
     * 因此按对标项目的选择改用这个 tips 端点。
     */
    override suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        // 该接口需要 Referer，KwFetcher.getJson 不带请求头，因此单独取文本再解析。
        val text = fetcher.fetchText(
            "https://tips.kuwo.cn/t.s?corp=kuwo&newver=3&p2p=1&notrace=0&c=mbox" +
                "&w=$encoded&encoding=utf8&rformat=json",
            KW_TIP_HEADERS,
        )
        val body = GsonUtil.fromJson<KwTipResponse>(text) ?: return emptyList()
        return body.wordItems.orEmpty()
            .mapNotNull { item ->
                item.relWord?.replace("&nbsp;", " ")?.trim()?.takeIf { it.isNotBlank() }
            }
            .distinct()
            .take(SUGGESTION_LIMIT)
            .map { SearchSuggestion(it) }
    }

    /**
     * 歌单搜索（Q23）。
     *
     * 走 `search.kuwo.cn` 的 `ft=playlist`；响应是单引号包裹的类 JSON，需先规范化。
     */
    override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val raw = fetcher.fetchText(
            "https://search.kuwo.cn/r.s?client=kt&all=$encoded&pn=${page - 1}&rn=$SEARCH_PAGE_SIZE" +
                "&ft=playlist&encoding=utf8&rformat=json",
            KW_BOARD_HEADERS,
        )
        // 该接口返回单引号包裹的类 JSON，先规范化为标准 JSON。
        val normalized = raw.replace('\'', '"')
        val body = runCatching {
            GsonUtil.getGson().fromJson(normalized, KwPlaylistSearchResponse::class.java)
        }.getOrNull() ?: throw KwParseException("playlist search parse failed")
        val items = body.abslist.map { it.toSummary() }
        val total = body.total?.toIntOrNull() ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    private suspend fun fetchPlaylistDetail(id: String, pn: Int, rn: Int): KwPlaylistDetailResponse {
        val body = fetcher.getJson(
            "https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid=$id&pn=$pn&rn=$rn" +
                "&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1",
            KwPlaylistDetailResponse::class.java,
        )
        if (body.result != "ok") throw KwParseException("playlist detail result=${body.result}")
        return body
    }

    private suspend fun fetchPlaylistSongs(id: String): List<Song> {
        songCache[id]?.let { return it }
        return songMutex.withLock {
            songCache[id] ?: run {
                val detail = fetchPlaylistDetail(id, 0, FULL_LIST_LIMIT)
                detail.musiclist.map { it.toSong(detail.pic) }.also { songCache[id] = it }
            }
        }
    }

    private val songCache = java.util.concurrent.ConcurrentHashMap<String, List<Song>>()
    private val songMutex = Mutex()

    companion object {
        private const val TAG = "KwPlatformApi"
        const val PLAYLIST_PAGE_SIZE = 30
        const val SONG_PAGE_SIZE = 50
        const val SEARCH_PAGE_SIZE = 30
        const val COMMENT_PAGE_SIZE = 20
        const val FULL_LIST_LIMIT = 1000
        const val BOARD_PAGE_SIZE = 50
        private const val SUGGESTION_LIMIT = 10
        private const val BOARD_DETAIL_URL = "https://wbd.kuwo.cn/api/bd/bang/bang_info"

        private val KW_BOARD_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
        )

        /** 联想接口需要 Referer（对标 `kw/tipSearch.js`），缺了会被拒。 */
        private val KW_TIP_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36",
            "Referer" to "http://www.kuwo.cn/",
        )
        private const val BOARD_TREE_URL =
            "https://qukudata.kuwo.cn/q.k?op=query&cont=tree&node=2&pn=0&rn=1000&fmt=json&level=2"

        /**
         * 歌单分类标签列表。
         *
         * `digest` 区分标签类型：`10000` 是普通歌单标签（可用 `getTagPlayList` 列表），
         * `43` 是「专区」，它的列表走另一个接口，这里直接过滤掉。
         */
        private const val KW_TAG_LIST_URL =
            "https://wapi.kuwo.cn/api/pc/classify/playlist/getTagList" +
                "?cmd=rcm_keyword_playlist&user=0&prod=kwplayer_pc_9.0.5.0&vipver=9.0.5.0" +
                "&source=kwplayer_pc_9.0.5.0&loginUid=0&loginSid=0&appUid=76039576"
        private const val TAG_DIGEST_PLAYLIST = "10000"
    }
}

internal fun KwPlaylistItem.toSummary() = PlaylistSummary(
    platform = Platform.KW,
    id = id,
    name = KwText.decode(name),
    cover = img?.toHttps(),
    author = KwText.decode(uname),
    playCount = listencnt?.toLongOrNull() ?: 0L,
    favoriteCount = favorcnt?.toLongOrNull(),
    songCount = total?.toIntOrNull() ?: 0,
    description = desc?.takeIf { it.isNotBlank() }?.let(KwText::decode),
)

internal fun KwPlaylistDetailResponse.toSummary(id: String) = PlaylistSummary(
    platform = Platform.KW,
    id = id,
    name = KwText.decode(title),
    cover = pic?.toHttps(),
    author = KwText.decode(uname),
    playCount = playnum,
    favoriteCount = null,
    songCount = total,
    description = info?.takeIf { it.isNotBlank() }?.let(KwText::decode),
)

internal fun KwPlaylistSong.toSong(playlistCover: String?): Song = Song(
    platform = Platform.KW,
    id = id,
    name = KwText.decode(name),
    artist = KwText.decode(artist),
    album = album?.takeIf { it.isNotBlank() }?.let(KwText::decode),
    duration = (duration?.toLongOrNull() ?: 0L) * 1000,
    cover = (albumpic?.takeIf { it.isNotBlank() } ?: playlistCover)?.toHttps(),
    availableQualities = KwQualities.parse(nMinfo),
)

internal fun KwSearchSong.toSong(): Song = Song(
    platform = Platform.KW,
    id = musicRid.removePrefix("MUSIC_"),
    name = KwText.decode(songName),
    artist = KwText.decode(artist),
    album = album?.takeIf { it.isNotBlank() }?.let(KwText::decode),
    duration = (duration?.toLongOrNull() ?: 0L) * 1000,
    cover = albumPicShort?.takeIf { it.isNotBlank() }?.let { "https://img1.kuwo.cn/star/albumcover/$it" },
    availableQualities = KwQualities.parse(nMinfo),
)

internal fun flattenBoards(parent: KwBoardNode): List<Board> {
    val boards = mutableListOf<Board>()
    val group = parent.name.takeIf { it.isNotBlank() }
    for (node in parent.child) {
        if (node.source == "1") {
            boards += Board(
                platform = Platform.KW,
                id = node.sourceid,
                name = KwText.decode(node.name),
                cover = node.pic?.toHttps(),
                updateNote = node.info?.takeIf { it.isNotBlank() },
                group = group,
            )
        }
        boards += flattenBoards(node)
    }
    return boards
}

internal fun String.toHttps(): String = when {
    startsWith("http://img") && contains(".kwcdn.kuwo.cn/") ->
        "https://img1.kuwo.cn/" + substringAfter(".kwcdn.kuwo.cn/")
    startsWith("http://") -> "https://" + removePrefix("http://")
    else -> this
}
