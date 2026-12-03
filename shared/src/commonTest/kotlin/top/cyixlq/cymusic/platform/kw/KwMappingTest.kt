package top.cyixlq.cymusic.platform.kw

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import java.io.File

class KwMappingTest {

    private val gson = Gson()

    private fun fixture(name: String): String =
        File("src/test/resources/kw/$name").readText(Charsets.UTF_8)

    @Test
    fun searchSongMapsIdAndStripsPrefix() {
        val body = gson.fromJson(fixture("search_page.json"), KwSearchResponse::class.java)
        val song = body.abslist.first().toSong()
        assertEquals("228908", song.id)
        assertEquals(Platform.KW, song.platform)
        assertEquals("晴天", song.name)
        assertEquals("周杰伦", song.artist)
        assertEquals(269_000L, song.duration)
    }

    @Test
    fun searchSongCoverUsesHttpsAlbumcover() {
        val body = gson.fromJson(fixture("search_page.json"), KwSearchResponse::class.java)
        val cover = body.abslist.first().toSong().cover
        assertEquals("https://img1.kuwo.cn/star/albumcover/120/s3s94/93/211513640.jpg", cover)
    }

    @Test
    fun searchSongWithoutCoverFieldYieldsNull() {
        val song = KwSearchSong(musicRid = "MUSIC_1", songName = "a", artist = "b", albumPicShort = "").toSong()
        assertNull(song.cover)
    }

    @Test
    fun playlistSongFallsBackToPlaylistCoverWhenAlbumEmpty() {
        val detail = gson.fromJson(fixture("playlist_detail.json"), KwPlaylistDetailResponse::class.java)
        val withoutAlbum = detail.musiclist.single { it.albumpic.isNullOrEmpty() }
        val song = withoutAlbum.toSong(detail.pic)
        assertEquals(detail.pic?.replace("http://", "https://"), song.cover)
    }

    @Test
    fun playlistSongKeepsOwnAlbumCoverAsHttps() {
        val detail = gson.fromJson(fixture("playlist_detail.json"), KwPlaylistDetailResponse::class.java)
        val withAlbum = detail.musiclist.first { !it.albumpic.isNullOrEmpty() }
        val song = withAlbum.toSong(detail.pic)
        assertTrue(song.cover!!.startsWith("https://"))
        assertEquals(withAlbum.albumpic!!.replace("http://", "https://"), song.cover)
    }

    @Test
    fun playlistSongDurationFromSecondsToMillis() {
        val detail = gson.fromJson(fixture("playlist_detail.json"), KwPlaylistDetailResponse::class.java)
        assertTrue(detail.musiclist.all { (it.toSong(null).duration) > 0 })
    }

    @Test
    fun playlistSummaryMapsListFields() {
        val list = gson.fromJson(fixture("playlist_list.json"), KwPlaylistListResponse::class.java)
        val first = list.data!!.data.first()
        val summary = first.toSummary()
        assertEquals("kw", summary.platform.id)
        assertEquals(first.id, summary.id)
        assertEquals(first.listencnt!!.toLong(), summary.playCount)
        assertEquals(first.total!!.toInt(), summary.songCount)
        assertTrue(summary.cover!!.startsWith("https://"))
    }

    @Test
    fun boardsKeepOnlySource1AndCarryGroup() {
        val tree = gson.fromJson(fixture("board_tree.json"), KwBoardNode::class.java)
        val boards = flattenBoards(tree)
        assertEquals(31, boards.size)
        assertTrue(boards.all { it.id.matches(Regex("\\d+")) })
        assertTrue(boards.all { it.group == "排行榜" })
        assertTrue(boards.all { it.cover?.startsWith("https://") == true })
    }

    @Test
    fun boardGroupIsDirectParentNotAncestor() {
        val board = { id: String -> KwBoardNode(id = id, name = "榜$id", source = "1", sourceid = id) }
        val tree = KwBoardNode(
            name = "根",
            child = listOf(
                KwBoardNode(name = "分组A", source = "5", child = listOf(
                    KwBoardNode(name = "二级", source = "5", child = listOf(board("1"))),
                )),
                KwBoardNode(name = "分组B", source = "5", child = listOf(board("2"))),
            ),
        )
        val boards = flattenBoards(tree).associateBy { it.id }
        assertEquals("二级", boards.getValue("1").group)
        assertEquals("分组B", boards.getValue("2").group)
    }

    @Test
    fun boardWithoutParentNameHasNullGroup() {
        val tree = KwBoardNode(
            name = "",
            child = listOf(KwBoardNode(name = "榜", source = "1", sourceid = "9")),
        )
        assertNull(flattenBoards(tree).single().group)
    }

    @Test
    fun qualityParsingKeepsOnlyKnownBitratesInFixedOrder() {
        val raw = "level:ff,bitrate:2000,format:flac,size:52.83Mb;" +
            "level:p,bitrate:320,format:mp3,size:10.29Mb;" +
            "level:h,bitrate:128,format:mp3,size:4.12Mb;" +
            "level:zp,bitrate:20000,format:zp,size:zpMb"
        assertEquals(listOf(Quality.FLAC, Quality.K320, Quality.K128), KwQualities.parse(raw))
    }

    @Test
    fun qualityParsingReturnsEmptyForBlank() {
        assertTrue(KwQualities.parse(null).isEmpty())
        assertTrue(KwQualities.parse("").isEmpty())
    }

    @Test
    fun textDecodeHandlesNamedAndNumericEntities() {
        assertEquals("A&B", KwText.decode("A&amp;B"))
        assertEquals("<tag>", KwText.decode("&lt;tag&gt;"))
        assertEquals("你", KwText.decode("&#20320;"))
        assertEquals("你", KwText.decode("&#x4f60;"))
        assertEquals("plain", KwText.decode("plain"))
    }

    @Test
    fun httpsRewriteOnlyTouchesHttpUrls() {
        assertEquals("https://img1.kuwo.cn/star/upload/8/8/1543919795640_.png",
            "http://img2.kwcdn.kuwo.cn/star/upload/8/8/1543919795640_.png".toHttps())
        assertEquals("https://star.kuwo.cn/a.jpg", "http://star.kuwo.cn/a.jpg".toHttps())
        assertEquals("https://x/y.jpg", "https://x/y.jpg".toHttps())
    }
}
