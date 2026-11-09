package top.cyixlq.cymusic.platform.tx

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import java.io.File

class TxMappingTest {

    private val gson = Gson()

    private fun <T> fixture(name: String, type: Class<T>): T =
        gson.fromJson(File("src/test/resources/tx/$name").readText(Charsets.UTF_8), type)

    @Test
    fun recommendPlaylistsMapToPublicEntity() {
        val body = fixture("recommend.json", TxRecommendResponse::class.java)
        val items = body.playlist!!.data!!.feedRsp!!.list.mapNotNull { it.playlist?.basic?.toSummary() }
        assertTrue(items.isNotEmpty())
        assertEquals(Platform.TX, items.first().platform)
        assertTrue(items.all { it.id.isNotBlank() && it.name.isNotBlank() })
    }

    @Test
    fun playlistDetailMapsSongsWithExtraAndQualities() {
        val body = fixture("playlist_detail.json", TxPlaylistDetailResponse::class.java)
        val detail = body.cdlist.first()
        val summary = detail.toSummary("7217720898")
        assertEquals(detail.dissname, summary.name)
        assertTrue(detail.songlist.isNotEmpty())

        val song = detail.songlist.first().toSong()
        assertEquals(Platform.TX, song.platform)
        assertEquals(detail.songlist.first().mid, song.id)
        assertTrue(song.name.isNotBlank())
        assertTrue(song.duration > 0)
        // 技术方案 4.2：tx 的 extra 需要 songId、strMediaMid、albumMid。
        assertTrue(song.extra["songId"]!!.toLong() > 0)
        assertTrue(!song.extra["strMediaMid"].isNullOrBlank())
        assertTrue(!song.extra["albumMid"].isNullOrBlank())
        assertTrue(song.availableQualities.isNotEmpty())
    }

    @Test
    fun qualityMappingFollowsFileSizes() {
        assertEquals(
            listOf(Quality.FLAC, Quality.K320, Quality.K128),
            txQualitiesOf(128, 320, 1024, 0),
        )
        assertEquals(
            listOf(Quality.FLAC24, Quality.FLAC, Quality.K320, Quality.K128),
            txQualitiesOf(128, 320, 1024, 2048),
        )
        assertEquals(listOf(Quality.K128), txQualitiesOf(128, 0, 0, 0))
        assertTrue(txQualitiesOf(0, 0, 0, 0).isEmpty())
    }

    @Test
    fun searchMapsSongsAndKeepsSongId() {
        val body = fixture("search.json", TxSearchResponse::class.java)
        val items = body.data!!.song!!.list.map { it.toSong() }
        assertTrue(items.isNotEmpty())
        assertTrue(items.all { it.id.isNotBlank() })
        assertTrue(items.all { it.duration > 0 })
        // 转发的 songId 用于评论与歌词接口；缺失时会退化为按 mid 反查。
        assertTrue(items.any { it.extra["songId"]?.toLongOrNull()?.let { id -> id > 0 } == true })
    }

    @Test
    fun toplistMapsBoardNamesAndGroup() {
        val body = fixture("toplist.json", TxToplistListResponse::class.java)
        val boards = body.data!!.topList.map { it.toBoard() }
        assertTrue(boards.isNotEmpty())
        assertTrue(boards.all { it.platform == Platform.TX && it.group == "排行榜" })
        // 「巅峰榜·流行指数」需要去掉前缀并补「榜」。
        assertTrue(boards.none { it.name.startsWith("巅峰榜·") })
        assertTrue(boards.all { it.name.endsWith("榜") })
    }

    @Test
    fun coverFallsBackToSingerWhenAlbumMissing() {
        assertEquals(TX_ALBUM_COVER_PREFIX + "abc.jpg", txCoverOf("abc", "专辑", null))
        assertEquals(TX_SINGER_COVER_PREFIX + "s1.jpg", txCoverOf(null, null, "s1"))
        assertEquals(null, txCoverOf(null, null, null))
    }

    @Test
    fun signIsStableAndShaped() {
        val sign = TxCrypto.sign("""{"a":1}""")
        assertTrue(sign.startsWith("zzc"))
        assertEquals(sign.lowercase(), sign)
        assertTrue(sign.length > 20)
        assertEquals(sign, TxCrypto.sign("""{"a":1}"""))
        assertFalse(sign.any { it == '+' || it == '/' || it == '=' })
    }

    @Test
    fun commentMappingHandlesBothSources() {
        val latest = TxLatestComment(
            commentId = "1",
            rootContent = "内容",
            rootNick = "@张三",
            time = 1_700_000_000L,
            praiseNum = 3,
        ).toComment(1_800_000_000L)
        assertEquals("张三", latest.userName)
        assertEquals("内容", latest.content)
        assertTrue(latest.time.isNotBlank())
        assertEquals(3, latest.likeCount)

        val hot = TxHotComment(
            cmId = "2",
            content = "热评",
            nick = "李四",
            pubTime = 1_700_000_000L,
            praiseNum = 9,
        ).toComment(1_800_000_000L)
        assertEquals("热评", hot.content)
        assertEquals("李四", hot.userName)
        assertEquals(9, hot.likeCount)
    }

    @Test
    fun playlistDetailFallbackMapsDissInfoSongs() {
        val body = fixture("playlist_dissinfo.json", TxDissInfoResponse::class.java)
        val detail = body.req!!.data!!.toPlaylistDetail()!!
        assertTrue(detail.dissname.isNotBlank())
        assertEquals(2, detail.songlist.size)

        val songs = detail.songlist.map { it.toSong() }
        assertTrue(songs.all { it.platform == Platform.TX && it.id.isNotBlank() && it.name.isNotBlank() })
        assertTrue(songs.all { it.duration > 0 && it.availableQualities.isNotEmpty() })
    }
}
