package top.cyixlq.cymusic.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * 换源后歌单里的那一条也要换。
 *
 * 只换队列不够：用户下次从歌单点进去还是原来那个坏链接。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistReplaceSongTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var library: LibraryRepository

    private fun song(id: String, platform: Platform = Platform.KW, name: String = "歌$id") = Song(
        platform = platform,
        id = id,
        name = name,
        artist = "歌手",
        album = "专辑",
        duration = 180_000L,
        cover = null,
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

    /** 换源后歌单里那条被替换，且位置不变。 */
    @Test
    fun replaceKeepsPosition() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))
        library.addSong(playlistId, song("2"))
        library.addSong(playlistId, song("3"))

        val replaced = library.replaceSong(playlistId, song("2"), song("20", Platform.KG))

        assertTrue(replaced)
        assertEquals(
            listOf("1", "20", "3"),
            library.observeSongs(playlistId).first().map { it.id },
        )
    }

    /** 换过去的那首换到新平台，播放时会走新平台的解析。 */
    @Test
    fun replacedSongUsesTargetPlatform() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))

        library.replaceSong(playlistId, song("1"), song("9", Platform.KG))

        val stored = library.observeSongs(playlistId).first().single()
        assertEquals(Platform.KG, stored.platform)
        assertEquals("9", stored.id)
    }

    /** 原歌不在歌单里时不做任何改动，并返回 false。 */
    @Test
    fun absentSongIsNotReplaced() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))

        val replaced = library.replaceSong(playlistId, song("999"), song("9", Platform.KG))

        assertFalse(replaced)
        assertEquals(1, library.observeSongs(playlistId).first().size)
    }

    /**
     * 目标歌已经在同一歌单里：不能因为主键冲突留下两条或直接崩溃。
     *
     * 实际是「本地歌单里同时有源平台的 A 和目标平台的 A」，换源后应该只剩一条 A。
     */
    @Test
    fun duplicateTargetDoesNotCrashOrDuplicate() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1", Platform.KW))
        library.addSong(playlistId, song("1", Platform.KG))

        val replaced = library.replaceSong(playlistId, song("1", Platform.KW), song("1", Platform.KG))

        assertTrue(replaced)
        val songs = library.observeSongs(playlistId).first()
        assertEquals("只剩目标平台那一条", 1, songs.size)
        assertEquals(Platform.KG, songs.single().platform)
    }

    /** 换成自己（同平台同 ID）时视为无效操作。 */
    @Test
    fun replacingWithItselfIsNoOp() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))

        assertFalse(library.replaceSong(playlistId, song("1"), song("1")))
        assertEquals(1, library.observeSongs(playlistId).first().size)
    }

    /** 替换不影响歌单里其它歌的顺序。 */
    @Test
    fun otherSongsKeepOrder() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        listOf("1", "2", "3", "4").forEach { library.addSong(playlistId, song(it)) }

        library.replaceSong(playlistId, song("2"), song("22", Platform.KG))

        assertEquals(
            listOf("1", "22", "3", "4"),
            library.observeSongs(playlistId).first().map { it.id },
        )
    }
}
