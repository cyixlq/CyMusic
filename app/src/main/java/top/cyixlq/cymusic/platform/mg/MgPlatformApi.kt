package top.cyixlq.cymusic.platform.mg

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

/**
 * 咪咕音乐平台层（M11，技术方案 6）。
 *
 * 歌单排序只有「推荐」（D1）：`sortList` 里的「最新」已被对标项目注释且无「最热」。
 * 歌词取 `lrcUrl`/`lyricUrl` 指向的纯文本 LRC，不需要解密。
 * 榜单来自 `pc/bmw/rank`，榜单歌曲与歌单歌曲走不同的接口。
 */
class MgPlatformApi(
    private val http: PlatformHttp = PlatformHttp(),
) : PlatformApi {

    override val platform = Platform.MG
    override val playlistSorts = setOf(PlaylistSort.RECOMMEND)

    /** 带标签的歌单列表（`musiclistplaza-listbytag`），未选标签时退化为广场列表。 */
    override suspend fun playlists(
        sort: PlaylistSort,
        tag: PlaylistTag?,
        page: Int,
    ): PageResult<PlaylistSummary> {
        if (tag == null) return playlists(sort, page)
        val body = http.getJson(
            "$API/pc/v1.0/template/musiclistplaza-listbytag/release" +
                "?pageNumber=$page&templateVersion=2&tagId=${tag.id}",
            MgPlazaResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) throw PlatformParseException("mg tag playlist code=${body.code}")
        val items = body.data?.contentItemList.orEmpty()
            .flatMap { it.itemList }
            .mapNotNull { it.toSummary() }
        // 与广场列表一致：接口不返回总数，按"本页有数据就还能翻"处理。
        return PageResult(items, if (items.isNotEmpty()) page + 1 else null)
    }

    /** 分类标签：`musiclistplaza-taglist` 的第一个分组是「热门」，其余是「风格 / 语种」等。 */
    override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> {
        val body = http.getJson(MG_TAG_URL, MgTagListResponse::class.java, MG_HEADERS)
        if (body.code != SUCCESS) throw PlatformParseException("mg tag list code=${body.code}")
        return body.data.orEmpty().flatMap { group ->
            group.content.mapNotNull { item ->
                // `texts` = [显示名, 标签 ID, URL 编码名]，标签 ID 是第二个元素。
                val id = item.texts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                PlaylistTag(id = id, name = item.texts.firstOrNull().orEmpty(), group = group.header?.title)
            }
        }
    }

    override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> {
        // getMusicData 返回扁平歌单列表（`contentItemList[].itemList[]`），`start` 从 1 开始。
        // 备选的 pc/bmw/page-data 接口是嵌套栏目结构，不适合直接当列表用。
        val body = http.getJson(
            "$API/MIGUM2.0/v2.0/content/getMusicData.do?count=$PLAYLIST_PAGE_SIZE&start=$page" +
                "&templateVersion=5&type=1",
            MgPlazaResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) throw PlatformParseException("mg plaza code=${body.code}")
        val items = body.data?.contentItemList.orEmpty()
            .flatMap { it.itemList }
            .mapNotNull { it.toSummary() }
        // 该接口不返回总数，按"本页取满就还能翻"处理。
        return PageResult(items, if (items.size >= PLAYLIST_PAGE_SIZE) page + 1 else null)
    }

    override suspend fun playlistInfo(id: String): PlaylistSummary {
        val info = fetchInfo(id)
        return info.toSummary(id, songCount = infoSongCount(id))
    }

    private suspend fun infoSongCount(id: String): Int {
        val body = http.getJson(
            "$API/MIGUM3.0/resource/playlist/song/v2.0?pageNo=1&pageSize=1&playlistId=$id",
            MgPlaylistSongsResponse::class.java,
            MG_HEADERS,
        )
        return body.data?.totalCount ?: 0
    }

    override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> {
        // 服务端每页 30（技术方案 6.3），数据层合并为界面页 50 条。
        val needed = page * SONG_PAGE_SIZE
        val collected = mutableListOf<Song>()
        var serverPage = 1
        var total = 0
        while (collected.size < needed) {
            val body = http.getJson(
                "$API/MIGUM3.0/resource/playlist/song/v2.0?pageNo=$serverPage&pageSize=$SERVER_PAGE_SIZE&playlistId=$id",
                MgPlaylistSongsResponse::class.java,
                MG_HEADERS,
            )
            if (body.code != SUCCESS) throw PlatformParseException("mg playlist songs code=${body.code}")
            val data = body.data ?: break
            total = data.totalCount ?: 0
            if (data.songList.isEmpty()) break
            collected += data.songList.map { it.toSong() }
            serverPage++
            if (collected.size >= total) break
        }
        val from = (page - 1) * SONG_PAGE_SIZE
        val items = collected.drop(from).take(SONG_PAGE_SIZE)
        return PageResult(items, if (from + items.size < total) page + 1 else null)
    }

    override suspend fun boards(): List<Board> {
        val body = http.getJson("$API/pc/bmw/rank/rank-index/v1.0", MgRankResponse::class.java, MG_HEADERS)
        if (body.code != SUCCESS) throw PlatformParseException("mg rank code=${body.code}")
        return body.data?.contents.orEmpty().flatMap { group ->
            group.contents.mapNotNull { item ->
                item.rankId?.takeIf { it.isNotBlank() }?.let { item.toBoard(group.style) }
            }
        }
    }

    /**
     * 榜单歌曲：`MIGUM2.0/v1.0/content/querycontentbyId.do` 一次返回整榜（对标 `mg/leaderboard.js`），
     * 数据层按界面每页 50 条切分。
     */
    override suspend fun boardSongs(id: String, page: Int): PageResult<Song> {
        val body = http.getJson(
            "$API/MIGUM2.0/v1.0/content/querycontentbyId.do?columnId=$id&needAll=0",
            MgColumnResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) throw PlatformParseException("mg board songs code=${body.code}")
        val all = body.columnInfo?.contents.orEmpty()
            .mapNotNull { it.objectInfo?.toSong() }
            .filter { it.id.isNotBlank() }
        val from = (page - 1) * SONG_PAGE_SIZE
        val items = all.drop(from).take(SONG_PAGE_SIZE)
        return PageResult(items, if (from + items.size < all.size) page + 1 else null)
    }

    /**
     * 搜索联想：`search_suggest.do` 返回 `songSuggests` 与 `albumSuggests` 两组。
     *
     * 歌曲项带 `singerName`，拼成「歌名 歌手」更利于点选后精确命中。
     */
    override suspend fun searchSuggestions(keyword: String): List<SearchSuggestion> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "$API/MIGUM2.0/v1.0/content/search_suggest.do?text=$encoded",
            MgSuggestResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) return emptyList()
        val songs = body.songSuggests.mapNotNull { item ->
            val name = item.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val singer = item.singerName?.takeIf { it.isNotBlank() }
            SearchSuggestion(
                // 与对标项目一致用「歌名 - 歌手」。
                keyword = if (singer != null) "$name - $singer" else name,
                hint = singer,
            )
        }
        val albums = body.albumSuggests.mapNotNull { item ->
            item.name?.takeIf { it.isNotBlank() }?.let { SearchSuggestion(it, "专辑") }
        }
        return (songs + albums).distinctBy { it.keyword }.take(SUGGESTION_LIMIT)
    }

    override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val switch = URLEncoder.encode(SEARCH_SWITCH, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "$API/MIGUM2.0/v1.0/content/search_all.do?isCopyright=1&isCorrect=1" +
                "&pageNo=$page&pageSize=$SEARCH_PAGE_SIZE&searchSwitch=$switch&sort=0&text=$encoded",
            MgSearchResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) throw PlatformParseException("mg search code=${body.code}")
        val data = body.songResultData ?: return PageResult(emptyList(), null)
        // resultList 是「每组若干首」的二维结构，展平后按 copyrightId 去重。
        val seen = mutableSetOf<String>()
        val items = data.resultList.flatten()
            .map { it.toSong() }
            .filter { it.id.isNotBlank() }
            .filter { seen.add(it.id) }
        val total = data.totalCount?.toIntOrNull() ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    /** 歌单搜索（Q23）：`search_all.do` 打开 `songlist` 开关，结果在 `songListResultData`。 */
    override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> {
        val encoded = URLEncoder.encode(keyword, "UTF-8").replace("+", "%20")
        val switch = URLEncoder.encode(PLAYLIST_SEARCH_SWITCH, "UTF-8").replace("+", "%20")
        val body = http.getJson(
            "$API/MIGUM2.0/v1.0/content/search_all.do?isCopyright=1&isCorrect=1" +
                "&pageNo=$page&pageSize=$SEARCH_PAGE_SIZE&searchSwitch=$switch&sort=0&text=$encoded",
            MgPlaylistSearchResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) throw PlatformParseException("mg playlist search code=${body.code}")
        val data = body.songListResultData ?: return PageResult(emptyList(), null)
        val items = data.result.map { it.toSummary() }
        val total = data.totalCount?.toIntOrNull() ?: 0
        val fetched = (page - 1) * SEARCH_PAGE_SIZE + items.size
        return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
    }

    override suspend fun lyric(song: Song): String? = try {
        val url = lyricUrlOf(song) ?: return null
        http.fetchText(url, MG_LYRIC_HEADERS).takeIf { it.isNotBlank() }
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        CLog.w(TAG, "lyric unavailable for ${song.id}: ${error.javaClass.simpleName}")
        null
    }

    /**
     * 歌曲数据里带 `lrcUrl`（也可用 `copyrightId` 走歌曲信息接口补取）。
     * 榜单歌曲的 `lrcUrl` 直接可用，搜索结果需要再取一次歌曲信息。
     */
    private suspend fun lyricUrlOf(song: Song): String? {
        val direct = song.extra["lrcUrl"]
        if (!direct.isNullOrBlank()) return direct
        return null
    }

    override suspend fun comments(song: Song, kind: CommentKind, page: Int): PageResult<Comment> {
        // 咪咕的「最新」用 commentId 链式翻页，只能顺序加载（技术方案 6.4）；
        // 这里按"每次从第一页链到目标页"实现，避免跨页状态丢失。
        val nowSeconds = System.currentTimeMillis() / 1000
        if (kind == CommentKind.HOT) {
            val body = http.getJson(
                "$API/MIGUM3.0/user/comment/stack/v1.0?pageSize=$COMMENT_PAGE_SIZE&queryType=2" +
                    "&resourceId=${song.id}&resourceType=2&hotCommentStart=${(page - 1) * COMMENT_PAGE_SIZE}",
                MgCommentResponse::class.java,
                MG_HEADERS,
            )
            if (body.code != SUCCESS) throw PlatformParseException("mg hot comment code=${body.code}")
            val data = body.data ?: return PageResult(emptyList(), null)
            val items = data.hotComments.map { it.toComment(nowSeconds) }
            val total = data.hotCount?.toIntOrNull() ?: 0
            val fetched = (page - 1) * COMMENT_PAGE_SIZE + items.size
            return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
        }
        var cursor = ""
        var current = 0
        while (true) {
            val body = http.getJson(
                "$API/MIGUM3.0/user/comment/stack/v1.0?pageSize=$COMMENT_PAGE_SIZE&queryType=1" +
                    "&resourceId=${song.id}&resourceType=2&commentId=$cursor",
                MgCommentResponse::class.java,
                MG_HEADERS,
            )
            if (body.code != SUCCESS) throw PlatformParseException("mg comment code=${body.code}")
            val data = body.data ?: return PageResult(emptyList(), null)
            current++
            if (current == page) {
                val items = data.comments.map { it.toComment(nowSeconds) }
                val total = data.commentNums?.toIntOrNull() ?: 0
                val fetched = (page - 1) * COMMENT_PAGE_SIZE + items.size
                return PageResult(items, if (items.isNotEmpty() && fetched < total) page + 1 else null)
            }
            val next = data.comments.lastOrNull()?.commentId
            if (next.isNullOrBlank()) return PageResult(emptyList(), null)
            cursor = next
        }
    }

    private suspend fun fetchInfo(id: String): MgPlaylistInfo {
        val body = http.getJson(
            "$API/MIGUM3.0/resource/playlist/v2.0?playlistId=$id",
            MgPlaylistInfoResponse::class.java,
            MG_HEADERS,
        )
        if (body.code != SUCCESS) throw PlatformParseException("mg playlist info code=${body.code}")
        return body.data ?: throw PlatformParseException("mg playlist info is empty")
    }

    companion object {
        private const val TAG = "MgPlatformApi"
        private const val API = "https://app.c.nf.migu.cn"
        private const val SUCCESS = "000000"

        /** 标签列表；第一个分组是「热门」。 */
        private const val MG_TAG_URL = "$API/pc/v1.0/template/musiclistplaza-taglist/release"
        private const val SUGGESTION_LIMIT = 10
        const val PLAYLIST_PAGE_SIZE = 30
        const val SONG_PAGE_SIZE = 50
        const val SEARCH_PAGE_SIZE = 30
        const val COMMENT_PAGE_SIZE = 20
        private const val SERVER_PAGE_SIZE = 30
        private const val SEARCH_SWITCH =
            "{\"song\":1,\"album\":0,\"singer\":0,\"tagSong\":0,\"mvSong\":0,\"songlist\":0,\"bestShow\":0}"
        private const val PLAYLIST_SEARCH_SWITCH =
            "{\"song\":0,\"album\":0,\"singer\":0,\"tagSong\":0,\"mvSong\":0,\"songlist\":1,\"bestShow\":0}"

        private val MG_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; U; Android 11.0.0; zh-cn; MI 11) AppleWebKit/534.30 " +
                "(KHTML, like Gecko) Version/4.0 Mobile Safari/534.30",
            "Referer" to "https://m.music.migu.cn/",
        )
        private val MG_LYRIC_HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (Linux; Android 5.1.1; Nexus 6 Build/LYZ28E) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/59.0.3071.115 Mobile Safari/537.36",
            "Referer" to "https://app.c.nf.migu.cn/",
            "channel" to "0146921",
        )
    }
}
