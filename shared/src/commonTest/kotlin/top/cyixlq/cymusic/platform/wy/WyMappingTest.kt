package top.cyixlq.cymusic.platform.wy

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import java.io.File

class WyMappingTest {

    private val gson = Gson()

    private fun <T> fixture(name: String, type: Class<T>): T =
        gson.fromJson(File("src/test/resources/wy/$name").readText(Charsets.UTF_8), type)

    @Test
    fun playlistListMapsToPublicEntity() {
        val body = fixture("playlist_list.json", WyPlaylistListResponse::class.java)
        assertEquals(200, body.code)
        assertTrue(body.playlists.isNotEmpty())
        val first = body.playlists.first().toSummary()
        assertEquals(Platform.WY, first.platform)
        assertTrue(first.id.isNotBlank())
        assertTrue(first.name.isNotBlank())
        assertTrue(first.songCount >= 0)
    }

    @Test
    fun listCoversAreHttps() {
        val body = fixture("playlist_list.json", WyPlaylistListResponse::class.java)
        assertTrue(
            body.playlists.map { it.toSummary() }
                .filter { it.cover != null }
                .all { it.cover!!.startsWith("https://") },
        )
    }

    @Test
    fun detailMapsTracksWithQualities() {
        val body = fixture("playlist_detail.json", WyPlaylistDetailResponse::class.java)
        val detail = body.playlist!!
        val summary = detail.toSummary()
        assertEquals(detail.name, summary.name)
        assertTrue(detail.tracks.isNotEmpty())

        val song = detail.tracks.first().toSong()
        assertEquals(Platform.WY, song.platform)
        assertEquals(detail.tracks.first().id.toString(), song.id)
        assertTrue(song.name.isNotBlank())
        assertTrue(song.duration > 0)
        assertTrue(song.availableQualities.isNotEmpty())
    }

    @Test
    fun hiresPrivilegeYieldsFlac24ButNotFlac() {
        val privilege = WyPrivilege(maxbr = 320_000, maxBrLevel = "hires")
        val qualities = wyQualitiesOf(privilege)
        assertTrue(qualities.contains(Quality.FLAC24))
        assertTrue(qualities.contains(Quality.K320))
        assertTrue(qualities.contains(Quality.K128))
        assertFalse(qualities.contains(Quality.FLAC))
    }

    @Test
    fun losslessPrivilegeYieldsFlacDownTo128() {
        val qualities = wyQualitiesOf(WyPrivilege(maxbr = 999_000, maxBrLevel = "lossless"))
        assertEquals(listOf(Quality.FLAC, Quality.K320, Quality.K128), qualities)
    }

    @Test
    fun lowBitratePrivilegeYieldsOnly128() {
        assertEquals(listOf(Quality.K128), wyQualitiesOf(WyPrivilege(maxbr = 128_000, maxBrLevel = "standard")))
    }

    @Test
    fun searchMapsSongsWithoutPrivilegeFallback() {
        val body = fixture("search.json", WySearchResponse::class.java)
        val songs = body.result!!.songs.map { it.toSong() }
        assertTrue(songs.isNotEmpty())
        assertTrue(songs.all { it.id.isNotBlank() })
        assertTrue(songs.all { it.duration > 0 })
        assertTrue(songs.first().availableQualities.isNotEmpty())
    }

    @Test
    fun toplistMapsToBoardsWithGroup() {
        val body = fixture("toplist.json", WyToplistResponse::class.java)
        val boards = body.list.map { it.toBoard() }
        assertTrue(boards.isNotEmpty())
        assertTrue(boards.all { it.platform == Platform.WY && it.group == "排行榜" })
        assertTrue(boards.all { it.cover == null || it.cover!!.startsWith("https://") })
    }

    @Test
    fun commentsMapTimeAndAuthor() {
        val body = fixture("comments.json", WyCommentResponse::class.java)
        val now = 1_800_000_000L
        val hot = body.hotComments.map { it.toComment(now) }
        assertTrue(hot.isNotEmpty())
        assertTrue(hot.all { it.content.isNotBlank() })
        assertTrue(hot.all { it.userName.isNotBlank() })
        assertTrue(hot.all { it.avatarUrl == null || it.avatarUrl!!.startsWith("https://") })

        val latest = body.comments.map { it.toComment(now) }
        assertTrue(latest.isNotEmpty())
        assertTrue(latest.all { it.time.isNotBlank() })
    }

    @Test
    fun lyricFixtureHasTimestampedLines() {
        val body = fixture("lyric.json", WyLyricResponse::class.java)
        assertTrue(body.lrc?.lyric.orEmpty().contains("[00:0"))
    }
}
