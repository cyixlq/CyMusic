package top.cyixlq.cymusic.platform.mg

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import java.io.File

class MgMappingTest {

    private val gson = Gson()

    private fun <T> fixture(name: String, type: Class<T>): T =
        gson.fromJson(File("src/test/resources/mg/$name").readText(Charsets.UTF_8), type)

    @Test
    fun searchFlattensGroupedResultAndDedupes() {
        val body = fixture("search.json", MgSearchResponse::class.java)
        val data = body.songResultData!!
        assertTrue(data.resultList.isNotEmpty())
        val songs = data.resultList.flatten().map { it.toSong() }.filter { it.id.isNotBlank() }
        assertTrue(songs.isNotEmpty())
        assertTrue(songs.all { it.platform == Platform.MG })
        assertTrue(songs.all { it.name.isNotBlank() })
        assertTrue(songs.all { it.artist.isNotBlank() })
        // copyrightId 是播放地址解析的必需字段（技术方案 4.2）。
        assertTrue(songs.all { !it.extra["copyrightId"].isNullOrBlank() })
    }

    @Test
    fun qualityMappingFollowsFormatType() {
        val formats = listOf(
            MgFormat(formatType = "PQ", size = "1000"),
            MgFormat(formatType = "HQ", size = "2000"),
            MgFormat(formatType = "SQ", size = "3000"),
            MgFormat(formatType = "ZQ", androidSize = "4000"),
        )
        assertEquals(
            listOf(Quality.FLAC24, Quality.FLAC, Quality.K320, Quality.K128),
            mgQualitiesOf(formats),
        )
        assertTrue(mgQualitiesOf(emptyList()).isEmpty())
    }

    @Test
    fun playlistSongsMapCoverAndDuration() {
        val body = fixture("playlist_songs.json", MgPlaylistSongsResponse::class.java)
        val data = body.data!!
        assertTrue(data.songList.isNotEmpty())
        val song = data.songList.first().toSong()
        assertEquals(Platform.MG, song.platform)
        assertTrue(song.name.isNotBlank())
        assertTrue(song.duration > 0)
        assertTrue(song.id.isNotBlank())
        // 封面可能是相对路径，映射后必须是可加载的绝对 https 地址。
        assertTrue(song.cover == null || song.cover!!.startsWith("https://"))
    }

    @Test
    fun playlistInfoMapsToSummary() {
        val body = fixture("playlist_info.json", MgPlaylistInfoResponse::class.java)
        val info = body.data!!
        val summary = info.toSummary("161044573", songCount = 12)
        assertEquals("161044573", summary.id)
        assertEquals(info.title, summary.name)
        assertTrue(summary.songCount == 12)
        assertTrue(summary.cover!!.startsWith("https://"))
    }

    @Test
    fun relativeCoverBecomesAbsoluteHttps() {
        assertEquals("https://d.musicapp.migu.cn/data/oss/x.webp", mgCover("/data/oss/x.webp"))
        assertEquals("https://d.musicapp.migu.cn/data/oss/x.webp", mgCover("http://d.musicapp.migu.cn/data/oss/x.webp"))
        assertEquals("https://d.musicapp.migu.cn/x.webp", mgCover("//d.musicapp.migu.cn/x.webp"))
        assertEquals(null, mgCover(null))
    }

    @Test
    fun commentTimeParsesServerFormat() {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
            .parse("2024-12-25 13:20:11")!!.time / 1000 + 3600
        val text = formatMgTime("2024-12-25 13:20:11", now)
        assertEquals("1小时前", text)
        assertEquals("", formatMgTime(null, now))
        // 无法解析时原样返回，界面仍可展示。
        assertEquals("unknown", formatMgTime("unknown", now))
    }
}
