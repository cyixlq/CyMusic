package top.cyixlq.cymusic.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistDaoTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var dao: PlaylistDao

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CyMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.playlistDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun song(playlistId: Long, songId: String, platform: String = "kw", position: Int = 0) =
        PlaylistSongEntity(
            playlistId = playlistId,
            platform = platform,
            songId = songId,
            name = "song-$songId",
            artist = "artist",
            album = null,
            durationSec = 200,
            coverUrl = null,
            qualities = "flac,320k",
            extraJson = "{}",
            addedAt = 1_000L,
            position = position,
        )

    @Test
    fun duplicateFavoriteIsIgnored() = runBlocking {
        val playlistId = dao.insertPlaylist(PlaylistEntity(name = "p", coverUrl = null, createdAt = 1, updatedAt = 1))
        val first = dao.insertSong(song(playlistId, "228908"))
        val second = dao.insertSong(song(playlistId, "228908"))
        assertEquals(1, dao.songCount(playlistId))
        assert(first != -1L)
        assertEquals(-1L, second)
    }

    @Test
    fun sameSongInDifferentPlaylistsIsAllowed() = runBlocking {
        val a = dao.insertPlaylist(PlaylistEntity(name = "a", coverUrl = null, createdAt = 1, updatedAt = 1))
        val b = dao.insertPlaylist(PlaylistEntity(name = "b", coverUrl = null, createdAt = 1, updatedAt = 1))
        dao.insertSong(song(a, "1"))
        dao.insertSong(song(b, "1"))
        assertEquals(1, dao.songCount(a))
        assertEquals(1, dao.songCount(b))
    }

    @Test
    fun sameSongIdOnDifferentPlatformsIsAllowed() = runBlocking {
        val id = dao.insertPlaylist(PlaylistEntity(name = "p", coverUrl = null, createdAt = 1, updatedAt = 1))
        dao.insertSong(song(id, "1", platform = "kw"))
        dao.insertSong(song(id, "1", platform = "tx"))
        assertEquals(2, dao.songCount(id))
    }

    @Test
    fun deletingPlaylistRemovesItsSongs() = runBlocking {
        val id = dao.insertPlaylist(PlaylistEntity(name = "p", coverUrl = null, createdAt = 1, updatedAt = 1))
        dao.insertSong(song(id, "1"))
        dao.insertSong(song(id, "2"))
        dao.deletePlaylist(id)
        assertEquals(0, dao.songCount(id))
        assertEquals(emptyList<PlaylistEntity>(), dao.observePlaylists().first().map { it.playlist })
    }

    @Test
    fun membershipQueryFindsContainingPlaylists() = runBlocking {
        val a = dao.insertPlaylist(PlaylistEntity(name = "a", coverUrl = null, createdAt = 1, updatedAt = 1))
        val b = dao.insertPlaylist(PlaylistEntity(name = "b", coverUrl = null, createdAt = 1, updatedAt = 1))
        dao.insertSong(song(a, "42"))
        dao.insertSong(song(b, "42"))
        assertEquals(setOf(a, b), dao.observeMembership("kw", "42").first().toSet())
        assertEquals(emptySet<Long>(), dao.observeMembership("kw", "99").first().toSet())
    }

    @Test
    fun songsObservedInPositionOrder() = runBlocking {
        val id = dao.insertPlaylist(PlaylistEntity(name = "p", coverUrl = null, createdAt = 1, updatedAt = 1))
        dao.insertSong(song(id, "b", position = 1))
        dao.insertSong(song(id, "a", position = 0))
        assertEquals(listOf("a", "b"), dao.observeSongs(id).first().map { it.songId })
    }

    @Test
    fun maxPositionStartsAtMinusOneAndTracksInserts() = runBlocking {
        val id = dao.insertPlaylist(PlaylistEntity(name = "p", coverUrl = null, createdAt = 1, updatedAt = 1))
        assertEquals(-1, dao.maxPosition(id))
        dao.insertSong(song(id, "a", position = 3))
        assertEquals(3, dao.maxPosition(id))
    }

    @Test
    fun playlistListReportsSongCounts() = runBlocking {
        val id = dao.insertPlaylist(PlaylistEntity(name = "p", coverUrl = null, createdAt = 1, updatedAt = 1))
        dao.insertSong(song(id, "a"))
        dao.insertSong(song(id, "b"))
        val listed = dao.observePlaylists().first().single()
        assertEquals(2, listed.songCount)
        assertEquals("p", listed.playlist.name)
    }
}
