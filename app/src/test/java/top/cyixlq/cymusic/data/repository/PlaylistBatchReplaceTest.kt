package top.cyixlq.cymusic.data.repository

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
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 批量换源落库：多首一次性替换，全部保持原位置。
 *
 * 批量与单条的关键差异是「一次事务写完整张表」：中途不能出现换了一半的列表，
 * 位置必须按原顺序保留。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistBatchReplaceTest {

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

    /** 多首一起换，位置全部不变，未选中的歌也不动。 */
    @Test
    fun replacesMultipleSongsKeepingPositions() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        listOf("1", "2", "3", "4").forEach { library.addSong(playlistId, song(it)) }

        library.replaceSongs(
            playlistId,
            listOf(
                song("1") to song("101", Platform.KG),
                song("3") to song("103", Platform.KG),
            ),
        )

        assertEquals(
            listOf("101", "2", "103", "4"),
            library.observeSongs(playlistId).first().map { it.id },
        )
    }

    /** 返回实际替换成功的首数；不在歌单里的不算。 */
    @Test
    fun returnsNumberOfReplacedSongs() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))

        val replaced = library.replaceSongs(
            playlistId,
            listOf(
                song("1") to song("101", Platform.KG),
                song("999") to song("999", Platform.KG),
            ),
        )

        assertEquals(1, replaced)
    }

    /** 换过去的目标歌原本就在歌单里：合并成一条，不留重复。 */
    @Test
    fun duplicateTargetIsMerged() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1", Platform.KW))
        library.addSong(playlistId, song("1", Platform.KG))

        library.replaceSongs(playlistId, listOf(song("1", Platform.KW) to song("1", Platform.KG)))

        val songs = library.observeSongs(playlistId).first()
        assertEquals("只剩目标平台那一条", 1, songs.size)
        assertEquals(Platform.KG, songs.single().platform)
    }

    /** 目标平台生效：换过去后播放走新平台的解析。 */
    @Test
    fun replacedSongUsesTargetPlatform() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))

        library.replaceSongs(playlistId, listOf(song("1") to song("9", Platform.TX)))

        val stored = library.observeSongs(playlistId).first().single()
        assertEquals(Platform.TX, stored.platform)
        assertEquals("9", stored.id)
    }

    /** 两首换成同一个目标：只保留一条，不能主键冲突崩掉。 */
    @Test
    fun twoOriginsToSameTargetKeepsOne() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1", Platform.KW))
        library.addSong(playlistId, song("2", Platform.KW))
        library.addSong(playlistId, song("3"))

        library.replaceSongs(
            playlistId,
            listOf(
                song("1", Platform.KW) to song("9", Platform.KG),
                song("2", Platform.KW) to song("9", Platform.KG),
            ),
        )

        val ids = library.observeSongs(playlistId).first().map { "${it.platform.id}:${it.id}" }
        assertEquals(listOf("kg:9", "kw:3"), ids)
    }

    /** 空替换列表不做任何改动。 */
    @Test
    fun emptyReplacementsChangeNothing() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1"))

        assertEquals(0, library.replaceSongs(playlistId, emptyList()))
        assertEquals(1, library.observeSongs(playlistId).first().size)
    }

    /** 空歌单上换源不抛异常。 */
    @Test
    fun emptyPlaylistIsSafe() = runBlocking {
        val playlistId = library.createPlaylist("空")

        assertEquals(0, library.replaceSongs(playlistId, listOf(song("1") to song("101", Platform.KG))))
    }

    /**
     * 整表重写后位置必须严格按原顺序复现。
     *
     * 回归：`songsOf` 原先没有 `ORDER BY position`，整表重写后行顺序变成内部存储顺序，
     * 歌单显示成完全不同的排法（真机上换源后前 5 首全变了）。
     */
    @Test
    fun orderIsPreservedAfterRewrite() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        listOf("1", "2", "3", "4", "5").forEach { library.addSong(playlistId, song(it)) }

        library.replaceSongs(playlistId, listOf(song("2") to song("102", Platform.KG)))

        assertEquals(
            listOf("1", "102", "3", "4", "5"),
            library.observeSongs(playlistId).first().map { it.id },
        )
        assertEquals(
            "songsOf 也必须按位置返回",
            listOf("1", "102", "3", "4", "5"),
            db.playlistDao().songsOf(playlistId).map { it.songId },
        )
    }

    /** 歌名/歌手/专辑等元信息跟着换过去，不能只剩个 ID。 */
    @Test
    fun metadataComesFromTargetSong() = runBlocking {
        val playlistId = library.createPlaylist("测试")
        library.addSong(playlistId, song("1", name = "旧名字"))

        library.replaceSongs(
            playlistId,
            listOf(song("1") to song("9", Platform.KG, name = "新名字")),
        )

        val stored = library.observeSongs(playlistId).first().single()
        assertEquals("新名字", stored.name)
        assertEquals(Platform.KG, stored.platform)
    }
}
