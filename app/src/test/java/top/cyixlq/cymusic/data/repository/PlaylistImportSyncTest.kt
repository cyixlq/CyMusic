package top.cyixlq.cymusic.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

/**
 * 导入歌单与增量同步。
 *
 * 需求：导入后存为本地歌单；「同步歌单」只补在线有、本地没有的歌，
 * **本地多出来的不删**。这两条是用户明确要求的行为，必须固定住。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistImportSyncTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var library: LibraryRepository

    private fun song(id: String, name: String = "歌$id", platform: Platform = Platform.KW) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = "歌手",
        album = "专辑",
        duration = 180_000L,
        cover = "https://img.example/$id.jpg",
        availableQualities = listOf(Quality.K320),
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CyMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        library = LibraryRepository(db.playlistDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun importedPlaylistStoresSourceInfoAndSongs() = runBlocking {
        val playlistId = library.importPlaylist(
            name = "KW 歌单 · 2 首",
            cover = "https://img.example/1.jpg",
            platform = Platform.KW,
            sourcePlaylistId = "2886046289",
            songs = listOf(song("1"), song("2")),
        )

        val playlists = library.observePlaylists().first()
        val imported = playlists.single { it.id == playlistId }
        assertEquals(2, imported.songCount)
        assertEquals(Platform.KW, imported.sourcePlatform)
        assertEquals("2886046289", imported.sourcePlaylistId)
        assertTrue("应被识别为导入歌单", imported.isImported)

        assertEquals(listOf("1", "2"), library.observeSongs(playlistId).first().map { it.id })
    }

    /** 手动新建的歌单不应被当成导入歌单（否则详情页会多出同步入口）。 */
    @Test
    fun manuallyCreatedPlaylistIsNotImported() = runBlocking {
        val id = library.createPlaylist("新建的")

        val playlist = library.observePlaylists().first().single { it.id == id }
        assertFalse(playlist.isImported)
        assertEquals(null, playlist.sourcePlatform)
    }

    /** 同步只补充缺的歌，本地多出来的保留。 */
    @Test
    fun syncOnlyAddsMissingAndKeepsExtras() = runBlocking {
        val id = library.importPlaylist(
            name = "歌单",
            cover = null,
            platform = Platform.KW,
            sourcePlaylistId = "1",
            songs = listOf(song("1"), song("2")),
        )
        // 用户手动删掉了一首，或本地本来就有在线列表里没有的歌。
        library.addSong(id, song("local-only"))
        library.removeSong(id, song("2"))

        val added = library.syncPlaylist(id, listOf(song("1"), song("2"), song("3")))

        val ids = library.observeSongs(id).first().map { it.id }
        assertEquals("只补了 2 与 3", 2, added)
        assertEquals(listOf("1", "local-only", "2", "3").sorted(), ids.sorted())
        assertTrue("本地多出来的必须保留", "local-only" in ids)
    }

    /** 本地已包含全部在线歌曲时，同步不产生任何改动。 */
    @Test
    fun syncWhenUpToDateAddsNothing() = runBlocking {
        val id = library.importPlaylist(
            name = "歌单",
            cover = null,
            platform = Platform.KW,
            sourcePlaylistId = "1",
            songs = listOf(song("1"), song("2")),
        )

        val added = library.syncPlaylist(id, listOf(song("1"), song("2")))

        assertEquals(0, added)
        assertEquals(2, library.observeSongs(id).first().size)
    }

    /** 同一在线歌单重复导入不应产生两个本地歌单。 */
    @Test
    fun reimportingSameSourceReusesPlaylist() = runBlocking {
        val first = library.importPlaylist("A", null, Platform.KW, "999", listOf(song("1")))
        val second = library.importPlaylist("A", null, Platform.KW, "999", listOf(song("1"), song("2")))

        assertEquals("应复用同一个本地歌单", first, second)
        assertEquals(1, library.observePlaylists().first().size)
    }

    /** 导入的歌曲保留平台与音质信息，才能在界面正常播放/下载。 */
    @Test
    fun importedSongsKeepPlatformAndQualities() = runBlocking {
        val id = library.importPlaylist("A", null, Platform.KG, "5", listOf(song("7", platform = Platform.KG)))

        val imported = library.observeSongs(id).first().single()
        assertEquals(Platform.KG, imported.platform)
        assertEquals(listOf(Quality.K320), imported.availableQualities)
        assertNotNull(imported.cover)
    }
}
