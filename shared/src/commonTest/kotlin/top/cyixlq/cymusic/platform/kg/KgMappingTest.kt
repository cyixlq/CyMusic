package top.cyixlq.cymusic.platform.kg

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import java.io.File

class KgMappingTest {

    private val gson = Gson()

    private fun <T> fixture(name: String, type: Class<T>): T =
        gson.fromJson(File("src/test/resources/kg/$name").readText(Charsets.UTF_8), type)

    @Test
    fun playlistListMapsToPublicEntity() {
        val body = fixture("playlist_list.json", KgSpecialListResponse::class.java)
        val items = body.specialDb.orEmpty().map { it.toSummary() }
        assertTrue(items.isNotEmpty())
        assertTrue(items.all { it.platform == Platform.KG })
        assertTrue(items.all { it.id.isNotBlank() && it.name.isNotBlank() })
        assertTrue(items.all { it.cover == null || it.cover!!.startsWith("https://") })
    }

    @Test
    fun playlistDetailMapsSongsWithHashes() {
        val body = fixture("playlist_detail.json", KgPlistDetailResponse::class.java)
        val songs = body.list!!.list!!.info
        assertTrue(songs.isNotEmpty())
        val song = songs.first().toSong()
        assertEquals(Platform.KG, song.platform)
        assertTrue(song.duration > 0)
        // 技术方案 4.2：kg 的 extra 保存各音质 hash。
        assertTrue(!song.extra["hash"].isNullOrBlank())
        assertTrue(song.availableQualities.isNotEmpty())
    }

    @Test
    fun fileNameSplitsIntoArtistAndTitle() {
        assertEquals("WHITE STUDIO" to "稚魚のお散歩 (鱼苗散步)", kgSplitFileName("WHITE STUDIO - 稚魚のお散歩 (鱼苗散步)"))
        assertEquals("" to "只有歌名", kgSplitFileName("只有歌名"))
        assertEquals("" to "", kgSplitFileName(null))
        // 以分隔符开头时不拆分，整串（已 trim）作为歌名。
        assertEquals("" to "- 前导分隔符", kgSplitFileName(" - 前导分隔符"))
    }

    @Test
    fun qualityMappingFollowsFileSizes() {
        assertEquals(
            listOf(Quality.FLAC, Quality.K320, Quality.K128),
            kgQualitiesOf(1024, 2048, 4096, 0),
        )
        assertEquals(
            listOf(Quality.FLAC24, Quality.FLAC, Quality.K320, Quality.K128),
            kgQualitiesOf(1024, 2048, 4096, 8192),
        )
        assertTrue(kgQualitiesOf(0, 0, 0, 0).isEmpty())
    }

    @Test
    fun searchMapsSongsWithPrivilegeFields() {
        val body = fixture("search.json", KgSearchResponse::class.java)
        val items = body.data!!.lists.map { it.toSong() }
        assertTrue(items.isNotEmpty())
        assertTrue(items.all { it.id.isNotBlank() })
        assertTrue(items.all { it.name.isNotBlank() })
        assertTrue(items.all { it.artist.isNotBlank() })
        assertTrue(items.all { it.cover == null || it.cover!!.startsWith("https://") })
    }

    @Test
    fun rankListMapsOnlyVolumeBoards() {
        val body = fixture("rank_list.json", KgRankListResponse::class.java)
        val boards = body.data!!.info.filter { it.isvol == 1 && it.rankid != null }.map { it.toBoard("排行榜") }
        assertTrue(boards.isNotEmpty())
        assertTrue(boards.all { it.platform == Platform.KG && it.group == "排行榜" })
        assertTrue(boards.all { it.id.matches(Regex("\\d+")) })
        assertTrue(boards.all { it.name.isNotBlank() })
    }

    /**
     * 榜单接口的 `trans_obj` 只含排序字段，封面在 `trans_param.union_cover`。
     * 只读 `trans_obj` 会让整页榜单歌曲落到默认占位图。
     */
    @Test
    fun rankSongsUseTransParamCover() {
        val body = fixture("rank_song.json", KgRankSongsResponse::class.java)
        val songs = body.data!!.info
        assertTrue(songs.isNotEmpty())
        val mapped = songs.map { it.toSong() }
        assertTrue("榜单歌曲应带封面", mapped.all { !it.cover.isNullOrBlank() })
        assertTrue(mapped.all { it.cover!!.startsWith("https://") })
        assertTrue(mapped.all { !it.cover!!.contains("{size}") })
    }

    @Test
    fun rankSongCoverFallsBackToAlbumCover() {
        val body = gson.fromJson(
            """
            {"errcode":0,"data":{"info":[{
              "audio_id":1,"filename":"a - b",
              "album_sizable_cover":"http://imge.kugou.com/stdmusic/{size}/x.jpg",
              "trans_param":{"union_cover":""}
            }]}}
            """.trimIndent(),
            KgRankSongsResponse::class.java,
        )
        val song = body.data!!.info.first().toSong()
        assertEquals("https://imge.kugou.com/stdmusic/240/x.jpg", song.cover)
    }

    @Test
    fun coverPlaceholderIsReplaced() {
        assertEquals(
            "https://imge.kugou.com/stdmusic/240/20250125/x.jpg",
            kgCover("http://imge.kugou.com/stdmusic/{size}/20250125/x.jpg"),
        )
        assertEquals(null, kgCover(null))
    }

    @Test
    fun signatureIsOrderIndependentAndStable() {
        val a = kgSignatureParams("appid=1005&p=1&pagesize=20")
        val b = kgSignatureParams("pagesize=20&p=1&appid=1005")
        assertEquals(a, b)
        assertEquals(a, kgSignatureParams("appid=1005&p=1&pagesize=20"))
        assertTrue(a.matches(Regex("[0-9a-f]{32}")))
    }

    @Test
    fun commentTimeParsesServerFormat() {
        val pattern = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
        val seconds = pattern.parse("2026-11-03 15:16:38")!!.time / 1000
        assertEquals("刚刚", kgCommentTime("2026-11-03 15:16:38", seconds + 30))
        assertEquals("", kgCommentTime(null, seconds))
    }
}
