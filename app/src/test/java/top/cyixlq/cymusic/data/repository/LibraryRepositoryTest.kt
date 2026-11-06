package top.cyixlq.cymusic.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LibraryRepositoryTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var repo: LibraryRepository

    private var clock = 1_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CyMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = LibraryRepository(db.playlistDao(), now = { clock })
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun song(
        id: String = "228908",
        platform: Platform = Platform.KW,
        cover: String? = "https://img1.kuwo.cn/a.jpg",
        qualities: List<Quality> = listOf(Quality.FLAC, Quality.K320),
        extra: Map<String, String> = emptyMap(),
    ) = Song(
        platform = platform,
        id = id,
        name = "晴天",
        artist = "周杰伦",
        album = "叶惠美",
        duration = 269_000L,
        cover = cover,
        availableQualities = qualities,
        extra = extra,
    )

    @Test
    fun createAndObservePlaylist() = runBlocking {
        val id = repo.createPlaylist("我的收藏")
        val listed = repo.observePlaylists().first().single()
        assertEquals(id, listed.id)
        assertEquals("我的收藏", listed.name)
        assertEquals(0, listed.songCount)
        assertNull(listed.cover)
    }

    @Test
    fun addSongRoundTripsAllFields() = runBlocking {
        val playlistId = repo.createPlaylist("p")
        val original = song(
            qualities = listOf(Quality.FLAC, Quality.K320, Quality.K128),
            extra = mapOf("strMediaMid" to "001abc", "albumMid" to "002def"),
        )
        assertTrue(repo.addSong(playlistId, original))

        val restored = repo.observeSongs(playlistId).first().single()
        assertEquals(original.platform, restored.platform)
        assertEquals(original.id, restored.id)
        assertEquals(original.name, restored.name)
        assertEquals(original.artist, restored.artist)
        assertEquals(original.album, restored.album)
        assertEquals(original.duration, restored.duration)
        assertEquals(original.cover, restored.cover)
        assertEquals(original.availableQualities, restored.availableQualities)
        assertEquals(original.extra, restored.extra)
    }

    @Test
    fun duplicateAddReturnsFalseAndKeepsOneRow() = runBlocking {
        val playlistId = repo.createPlaylist("p")
        assertTrue(repo.addSong(playlistId, song()))
        assertFalse(repo.addSong(playlistId, song()))
        assertEquals(1, repo.observeSongs(playlistId).first().size)
    }

    @Test
    fun playlistCoverUsesFirstSongCoverOnly() = runBlocking {
        val playlistId = repo.createPlaylist("p")
        repo.addSong(playlistId, song(id = "1", cover = "https://a/1.jpg"))
        repo.addSong(playlistId, song(id = "2", cover = "https://a/2.jpg"))
        assertEquals("https://a/1.jpg", repo.observePlaylists().first().single().cover)
    }

    @Test
    fun membershipTracksAllContainingPlaylists() = runBlocking {
        val a = repo.createPlaylist("a")
        val b = repo.createPlaylist("b")
        val target = song()
        repo.addSong(a, target)
        repo.addSong(b, target)
        assertEquals(setOf(a, b), repo.observeMembership(target).first())
    }

    @Test
    fun removeSongDropsItFromPlaylist() = runBlocking {
        val playlistId = repo.createPlaylist("p")
        val target = song()
        repo.addSong(playlistId, target)
        repo.removeSong(playlistId, target)
        assertTrue(repo.observeSongs(playlistId).first().isEmpty())
    }

    @Test
    fun renamePlaylistUpdatesName() = runBlocking {
        val playlistId = repo.createPlaylist("old")
        repo.renamePlaylist(playlistId, "new")
        assertEquals("new", repo.observePlaylists().first().single().name)
    }

    @Test
    fun deletePlaylistRemovesItAndItsSongs() = runBlocking {
        val playlistId = repo.createPlaylist("p")
        repo.addSong(playlistId, song())
        repo.deletePlaylist(playlistId)
        assertTrue(repo.observePlaylists().first().isEmpty())
        assertTrue(repo.observeSongs(playlistId).first().isEmpty())
    }

    @Test
    fun unknownPlatformRowIsSkipped() {
        val entity = top.cyixlq.cymusic.data.local.PlaylistSongEntity(
            playlistId = 1,
            platform = "unknown",
            songId = "1",
            name = "n",
            artist = "a",
            album = null,
            durationSec = 1,
            coverUrl = null,
            qualities = "",
            extraJson = "{}",
            addedAt = 1,
            position = 0,
        )
        assertNull(entity.toSong())
    }

    @Test
    fun corruptedExtraJsonDoesNotThrow() {
        val entity = top.cyixlq.cymusic.data.local.PlaylistSongEntity(
            playlistId = 1,
            platform = "kw",
            songId = "1",
            name = "n",
            artist = "a",
            album = null,
            durationSec = 1,
            coverUrl = null,
            qualities = "flac,unknown",
            extraJson = "{not json",
            addedAt = 1,
            position = 0,
        )
        val restored = entity.toSong()!!
        assertEquals(listOf(Quality.FLAC), restored.availableQualities)
        assertTrue(restored.extra.isEmpty())
    }

    @Test
    fun songExtraSurvivesRoundTrip() {
        val song = top.cyixlq.cymusic.model.bean.Song(
            platform = top.cyixlq.cymusic.model.bean.Platform.TX,
            id = "002abc",
            name = "干得漂亮",
            artist = "歌手",
            album = "专辑",
            duration = 200_000L,
            cover = "https://y.gtimg.cn/music/photo_new/T002R500x500M000abc.jpg",
            availableQualities = listOf(Quality.K128, Quality.K320),
            extra = mapOf("songId" to "12345", "mediaMid" to "m001", "albumMid" to "abc"),
        )
        val restored = song.toEntity(playlistId = 1, position = 0, addedAt = 1).toSong()!!
        assertEquals(song.platform, restored.platform)
        assertEquals(song.id, restored.id)
        assertEquals(song.extra, restored.extra)
    }
}
