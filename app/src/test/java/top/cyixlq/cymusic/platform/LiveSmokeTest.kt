package top.cyixlq.cymusic.platform

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.CommentKind
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.availableQualitiesOf
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.kg.KgPlatformApi
import top.cyixlq.cymusic.platform.mg.MgPlatformApi
import top.cyixlq.cymusic.platform.tx.TxPlatformApi
import top.cyixlq.cymusic.platform.wy.WyPlatformApi

/**
 * wy / tx / mg / kg 的实网冒烟（M9–M12 出口标准：每个平台 6 类接口）。
 *
 * 默认跳过，需显式开启：
 * ```
 * $env:LIVE_SMOKE="1"; .\gradlew.bat test --tests "top.cyixlq.cymusic.platform.LiveSmokeTest"
 * ```
 * 与 [top.cyixlq.cymusic.platform.kw.KwLiveSmokeTest] 的 `KW_LIVE_SMOKE` 保持独立开关。
 */
class LiveSmokeTest {

    private val live = System.getenv("LIVE_SMOKE") == "1"

    // ---------- wy ----------

    @Test
    fun wyCoversPlaylistsDetailBoardsSearch() = runBlocking {
        assumeTrue(live)
        val api = WyPlatformApi()
        val playlists = api.playlists(PlaylistSort.HOT, 1)
        assertTrue("wy playlists empty", playlists.items.isNotEmpty())

        val boards = api.boards()
        assertTrue("wy boards empty", boards.isNotEmpty())

        val search = api.searchSongs("周杰伦", 1)
        assertTrue("wy search empty", search.items.isNotEmpty())
        assertTrue(search.items.all { it.platform == Platform.WY && it.id.isNotBlank() })

        val playlist = playlists.items.first()
        val songs = api.playlistSongs(playlist.id, 1)
        assertTrue("wy playlist songs empty", songs.items.isNotEmpty())
        val info = api.playlistInfo(playlist.id)
        assertTrue(info.name.isNotBlank())
    }

    /**
     * 回归：网易的 `playlist/detail` 会截断 `tracks`（实测 111 首的歌单只返回 10 首，
     * `n=1000` 被忽略），`trackIds` 才是完整的。导入只进来 10 首就是这个原因。
     */
    @Test
    fun wyLargePlaylistReturnsEverySong() = runBlocking {
        assumeTrue(live)
        val api = WyPlatformApi()
        // 用户提供的测试歌单（111 首）。
        val playlistId = "2163404529"
        val total = api.playlistInfo(playlistId).songCount
        assertTrue("该歌单应有上百首，实测总数为 $total", total > 100)

        val collected = mutableListOf<String>()
        var page = 1
        while (page <= 10) {
            val result = api.playlistSongs(playlistId, page)
            collected += result.items.map { it.id }
            val next = result.nextPage ?: break
            if (next <= page) break
            page = next
        }

        assertEquals("翻页应按总首数取全，实际 ${collected.size} / $total", total, collected.size)
        assertEquals("翻页结果不应有重复", collected.size, collected.toSet().size)
    }

    @Test
    fun wyLyricAndComments() = runBlocking {
        assumeTrue(live)
        val api = WyPlatformApi()
        val song = api.searchSongs("周杰伦", 1).items.first()
        val lyric = api.lyric(song)
        assertTrue("wy lyric missing", lyric != null && lyric.contains("[00:"))

        val hot = api.comments(song, CommentKind.HOT, 1)
        assertTrue("wy hot comments empty", hot.items.isNotEmpty())
        val latest = api.comments(song, CommentKind.LATEST, 1)
        assertTrue("wy latest comments empty", latest.items.isNotEmpty())
    }

    // ---------- tx ----------

    @Test
    fun txCoversSixCategories() = runBlocking {
        assumeTrue(live)
        val api = TxPlatformApi()
        for (sort in api.playlistSorts) {
            val page = api.playlists(sort, 1)
            assertTrue("tx playlists empty for $sort", page.items.isNotEmpty())
        }
        val boards = api.boards()
        assertTrue("tx boards empty", boards.isNotEmpty())

        val search = api.searchSongs("周杰伦", 1)
        assertTrue("tx search empty", search.items.isNotEmpty())
        val song = search.items.first()
        assertTrue(song.extra["songId"]?.toLongOrNull()?.let { it > 0 } == true)

        val lyric = api.lyric(song)
        assertTrue("tx lyric missing", lyric != null && lyric.contains("[00:"))

        val hot = api.comments(song, CommentKind.HOT, 1)
        assertTrue("tx hot comments empty", hot.items.isNotEmpty())
        val latest = api.comments(song, CommentKind.LATEST, 1)
        assertTrue("tx latest comments empty", latest.items.isNotEmpty())

        val playlist = api.playlists(PlaylistSort.RECOMMEND, 1).items.first()
        val songs = api.playlistSongs(playlist.id, 1)
        assertTrue("tx playlist songs empty", songs.items.isNotEmpty())
        assertTrue(songs.items.all { it.availableQualities.isNotEmpty() })
    }

    // ---------- mg ----------

    @Test
    fun mgCoversSixCategories() = runBlocking {
        assumeTrue(live)
        val api = MgPlatformApi()
        val playlists = api.playlists(PlaylistSort.RECOMMEND, 1)
        assertTrue("mg playlists empty", playlists.items.isNotEmpty())

        val boards = api.boards()
        assertTrue("mg boards empty", boards.isNotEmpty())

        val search = api.searchSongs("周杰伦", 1)
        assertTrue("mg search empty", search.items.isNotEmpty())
        val song = search.items.first()
        assertTrue(!song.extra["copyrightId"].isNullOrBlank())

        val lyric = api.lyric(song)
        assertTrue("mg lyric missing", lyric != null && lyric.contains("[00:"))

        val hot = api.comments(song, CommentKind.HOT, 1)
        assertTrue("mg hot comments empty", hot.items.isNotEmpty())
        val latest = api.comments(song, CommentKind.LATEST, 1)
        assertTrue("mg latest comments empty", latest.items.isNotEmpty())

        val playlist = playlists.items.first()
        val songs = api.playlistSongs(playlist.id, 1)
        assertTrue("mg playlist songs empty", songs.items.isNotEmpty())
    }

    // ---------- kg ----------

    @Test
    fun kgCoversSixCategories() = runBlocking {
        assumeTrue(live)
        val api = KgPlatformApi()
        for (sort in api.playlistSorts) {
            val page = api.playlists(sort, 1)
            assertTrue("kg playlists empty for $sort", page.items.isNotEmpty())
        }
        val boards = api.boards()
        assertTrue("kg boards empty", boards.isNotEmpty())

        val search = api.searchSongs("周杰伦", 1)
        assertTrue("kg search empty", search.items.isNotEmpty())
        val song = search.items.first()
        assertTrue(!song.extra["hash"].isNullOrBlank())

        val hot = api.comments(song, CommentKind.HOT, 1)
        assertTrue("kg hot comments empty", hot.items.isNotEmpty())

        val playlist = api.playlists(PlaylistSort.HOT, 1).items.first()
        val songs = api.playlistSongs(playlist.id, 1)
        assertTrue("kg playlist songs empty", songs.items.isNotEmpty())
        assertTrue(songs.items.all { it.availableQualities.isNotEmpty() })
    }

    @Test
    fun kgLyricLooksUpByHash() = runBlocking {
        assumeTrue(live)
        val api = KgPlatformApi()
        val song = api.searchSongs("发如雪", 1).items.first()
        val lyric = api.lyric(song)
        assertTrue("kg lyric missing for ${song.name}", lyric != null && lyric.contains("[00:"))
    }

    /** 歌单搜索（Q23）：五个平台各搜一个关键词。 */
    @Test
    fun playlistSearchReturnsResultsOnAllPlatforms() = runBlocking {
        assumeTrue(live)
        val apis = listOf(WyPlatformApi(), TxPlatformApi(), MgPlatformApi(), KgPlatformApi())
        apis.forEach { api ->
            val page = api.searchPlaylists("周杰伦", 1)
            assertTrue("${api.platform.id} playlist search empty", page.items.isNotEmpty())
            assertTrue(
                "${api.platform.id} playlist search missing fields",
                page.items.all { it.id.isNotBlank() && it.name.isNotBlank() },
            )
        }
    }

    @Test
    fun kwPlaylistSearchReturnsResults() = runBlocking {
        assumeTrue(System.getenv("KW_LIVE_SMOKE") == "1")
        val api = top.cyixlq.cymusic.platform.kw.KwPlatformApi()
        val page = api.searchPlaylists("周杰伦", 1)
        assertTrue("kw playlist search empty", page.items.isNotEmpty())
        assertTrue(page.items.all { it.id.isNotBlank() && it.name.isNotBlank() })
    }

    /** 榜单详情（Q22）：五个平台各取一个榜单的第一页。 */
    @Test
    fun boardDetailsReturnSongsOnAllPlatforms() = runBlocking {
        assumeTrue(live)
        val apis = listOf(WyPlatformApi(), TxPlatformApi(), MgPlatformApi(), KgPlatformApi())
        apis.forEach { api ->
            val boards = api.boards()
            assertTrue("${api.platform.id} boards empty", boards.isNotEmpty())
            val board = boards.first()
            val page = api.boardSongs(board.id, 1)
            assertTrue(
                "${api.platform.id}/${board.name} board songs empty",
                page.items.isNotEmpty(),
            )
            assertTrue(
                "${api.platform.id} board songs missing id",
                page.items.all { it.id.isNotBlank() && it.name.isNotBlank() },
            )
        }
    }

    /** 酷我榜单详情需要 AES 加密（Q22），单独验证。 */
    @Test
    fun kwBoardDetailsDecryptAndReturnSongs() = runBlocking {
        assumeTrue(System.getenv("KW_LIVE_SMOKE") == "1")
        val api = top.cyixlq.cymusic.platform.kw.KwPlatformApi()
        val boards = api.boards()
        assertTrue("kw boards empty", boards.isNotEmpty())
        // 93 = 酷我飙升榜，实测稳定可用
        val page = api.boardSongs("93", 1)
        assertTrue("kw board songs empty", page.items.isNotEmpty())
        assertTrue(page.items.all { it.id.isNotBlank() && it.name.isNotBlank() })
        assertTrue(page.items.all { it.availableQualities.isNotEmpty() })
    }

    /**
     * 技术方案 4.3：平台可以声明 `flac24bit`（枚举保留），但**候选集合**必须落在本期可用集合内。
     * 这条断言防止平台层直接把声明集合当作候选集合返回。
     */
    @Test
    fun candidateQualitiesStayWithinAvailableSet() = runBlocking {
        assumeTrue(live)
        val apis = listOf(WyPlatformApi(), TxPlatformApi(), MgPlatformApi(), KgPlatformApi())
        apis.forEach { api ->
            val songs: List<Song> = api.searchSongs("周杰伦", 1).items
            assertTrue("${api.platform.id} search returned no songs", songs.isNotEmpty())
            val candidates = songs.flatMap { availableQualitiesOf(it.availableQualities) }.toSet()
            assertTrue(
                "${api.platform.id} candidate qualities out of scope: ${candidates - AVAILABLE}",
                candidates.all { it in AVAILABLE },
            )
            // 至少要能给出一个可播放音质，否则界面无法选择下载音质。
            assertTrue(
                "${api.platform.id} has no song with usable quality",
                songs.any { availableQualitiesOf(it.availableQualities).isNotEmpty() },
            )
        }
    }

    private companion object {
        val AVAILABLE = setOf(Quality.FLAC, Quality.K320, Quality.K128)
    }
}
