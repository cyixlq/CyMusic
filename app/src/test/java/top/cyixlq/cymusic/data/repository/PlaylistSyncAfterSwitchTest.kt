package top.cyixlq.cymusic.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.data.local.originIdentities
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 换源之后的导入歌单同步。
 *
 * 回归：换源会改写 `(platform, song_id)`，同步只按 `平台:ID` 判断「本地有没有」时，
 * 在线列表里的原曲会被当成新增再插一遍，歌单里出现两份。
 *
 * 修法是给每次换源保留原始身份（锚点），同步用「自己的键 ∪ 锚点键」做精确匹配。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaylistSyncAfterSwitchTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var library: LibraryRepository

    private fun song(
        id: String,
        platform: Platform = Platform.KW,
        name: String = "歌$id",
        artist: String = "歌手",
        durationSec: Long = 180L,
    ) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = artist,
        album = "专辑",
        duration = durationSec * 1000,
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

    /** 导入一张两首歌的歌单。 */
    private suspend fun imported(songs: List<Song> = listOf(song("1"), song("2"))): Long =
        library.importPlaylist("歌单", null, Platform.KW, "100", songs)

    /**
     * 造一个「升级前就存在」的导入歌单：`anchors_ported = 0`。
     *
     * 新导入的歌单直接置 1（不可能含有旧版本换过源的行），
     * 所以历史数据只能这样构造。
     */
    private suspend fun legacyImported(): Long = db.playlistDao().insertPlaylist(
        top.cyixlq.cymusic.data.local.PlaylistEntity(
            name = "老歌单",
            coverUrl = null,
            createdAt = 1,
            updatedAt = 1,
            sourcePlatform = Platform.KW.id,
            sourcePlaylistId = "100",
            anchorsPorted = false,
        ),
    )

    /** 换源后同步：原曲不该被当成新增插回来。 */
    @Test
    fun syncAfterSwitchDoesNotReAddOrigin() = runBlocking {
        val id = imported()
        library.replaceSong(id, song("1"), song("901", Platform.KG))

        val added = library.syncPlaylist(id, listOf(song("1"), song("2")))

        assertEquals("线上那首已经换过源了，不该算新增", 0, added)
        val rows = db.playlistDao().songsOf(id)
        assertEquals(2, rows.size)
        assertEquals("kg:901", "${rows[0].platform}:${rows[0].songId}")
        assertEquals("kw:1", "${rows[0].originPlatform}:${rows[0].originSongId}")
    }

    /** 批量换源同样要留锚点。 */
    @Test
    fun batchSwitchLeavesAnchors() = runBlocking {
        val id = imported(listOf(song("1"), song("2"), song("3")))
        library.replaceSongs(
            id,
            listOf(song("1") to song("901", Platform.KG), song("3") to song("903", Platform.TX)),
        )

        val added = library.syncPlaylist(id, listOf(song("1"), song("2"), song("3")))

        assertEquals(0, added)
        val rows = db.playlistDao().songsOf(id)
        assertEquals(listOf("kg:901", "kw:2", "tx:903"), rows.map { "${it.platform}:${it.songId}" })
        assertEquals(
            listOf("kw:1", null, "kw:3"),
            rows.map { row -> row.originPlatform?.let { "$it:${row.originSongId}" } },
        )
    }

    /** 连续换两次源：锚点必须一直指向最初那首，不能被中间目标覆盖。 */
    @Test
    fun anchorStaysAtOriginalAcrossRepeatedSwitches() = runBlocking {
        val id = imported(listOf(song("1")))
        library.replaceSong(id, song("1"), song("901", Platform.KG))
        library.replaceSong(id, song("901", Platform.KG), song("902", Platform.TX))

        val row = db.playlistDao().songsOf(id).single()
        assertEquals("tx:902", "${row.platform}:${row.songId}")
        assertEquals("kw:1", "${row.originPlatform}:${row.originSongId}")

        assertEquals(0, library.syncPlaylist(id, listOf(song("1"))))
    }

    /** 换到的目标原本就在歌单里（被合并掉）：锚点补到留下的那一条上。 */
    @Test
    fun anchorMovesToMergedTarget() = runBlocking {
        val id = imported(listOf(song("1"), song("9", Platform.KG)))
        library.replaceSong(id, song("1"), song("9", Platform.KG))

        val rows = db.playlistDao().songsOf(id)
        assertEquals(1, rows.size)
        assertEquals("kw:1", "${rows.single().originPlatform}:${rows.single().originSongId}")

        // 原曲与目标都在线列表里：两首都已「有」了，不该再插。
        assertEquals(0, library.syncPlaylist(id, listOf(song("1"), song("9", Platform.KG))))
    }

    /** 线上新加的歌照常补进来，锚点匹配不能把新增的歌吞掉。 */
    @Test
    fun genuinelyNewSongIsStillAdded() = runBlocking {
        val id = imported()
        library.replaceSong(id, song("1"), song("901", Platform.KG))

        val added = library.syncPlaylist(id, listOf(song("1"), song("2"), song("3")))

        assertEquals(1, added)
        assertEquals(listOf("kg:901", "kw:2", "kw:3"), db.playlistDao().songsOf(id).map { "${it.platform}:${it.songId}" })
    }

    /** 手动加进歌单的歌（不是换来的）不受影响，锚点为空。 */
    @Test
    fun manuallyAddedSongHasNoAnchor() = runBlocking {
        val id = imported()
        library.addSong(id, song("manual"))

        assertNull(db.playlistDao().findSong(id, "kw", "manual")!!.originPlatform)
        assertEquals(0, library.syncPlaylist(id, listOf(song("1"), song("2"), song("manual"))))
    }

    /**
     * 升级前的换源数据没有锚点：第一次同步要用内容比对把锚点补上，而不是重新插一遍。
     */
    @Test
    fun legacySwitchWithoutAnchorIsBackfilledOnFirstSync() = runBlocking {
        // 用老库的形态造数据：导入歌单、直接把 kw:1 写成 kg:901（模拟旧版本换源）。
        val id = legacyImported()
        db.playlistDao().insertSong(
            song("901", Platform.KG, name = "歌1", artist = "歌手").toEntity(id, 0, 1).copy(originPlatform = null, originSongId = null),
        )
        db.playlistDao().insertSong(
            song("2", Platform.KW, name = "歌2", artist = "歌手").toEntity(id, 1, 1),
        )

        val added = library.syncPlaylist(id, listOf(song("1"), song("2")))

        assertEquals("kw:1 应被识别为已换过源的那一首", 0, added)
        val row = db.playlistDao().findSong(id, "kg", "901")!!
        assertEquals("kw", row.originPlatform)
        assertEquals("1", row.originSongId)
        // 回填只做一次：标记已置位
        assertEquals(true, db.playlistDao().find(id)!!.anchorsPorted)
    }

    /** 回填用的门槛是「严格同一首」：只有时长撞上（不同歌名）不能认领。 */
    @Test
    fun backfillRejectsSameDurationDifferentName() = runBlocking {
        val id = legacyImported()
        db.playlistDao().insertSong(
            song("901", Platform.KG, name = "一生所爱", artist = "卢冠廷").toEntity(id, 0, 1),
        )

        val added = library.syncPlaylist(id, listOf(song("1", name = "偷情", artist = "张国荣")))

        assertEquals("不同歌不能靠时长认领", 1, added)
        assertNull(db.playlistDao().findSong(id, "kg", "901")!!.originPlatform)
    }

    /** 回填只发生一次：置位之后再同步不会拿新歌去和旧行凑。 */
    @Test
    fun backfillRunsOnlyOnce() = runBlocking {
        val id = legacyImported()
        db.playlistDao().insertSong(song("901", Platform.KG).toEntity(id, 0, 1))
        library.syncPlaylist(id, listOf(song("1")))

        // 假设线上删了 kw:1、新加了一首同名同歌手的（真实的两首不同歌）。
        val added = library.syncPlaylist(id, listOf(song("5")))

        assertEquals("第二次同步不再做模糊匹配，应算新增", 1, added)
        assertNotNull(db.playlistDao().findSong(id, "kw", "5"))
    }

    /**
     * 「本次没有缺歌」也要把回填标记置位。
     *
     * 否则标记会一直挂着，等以后线上真加了歌再回填——那首新歌可能被旧的换源行误认领。
     */
    @Test
    fun portingIsMarkedEvenWhenNothingIsMissing() = runBlocking {
        val id = legacyImported()
        db.playlistDao().insertSong(song("901", Platform.KG).toEntity(id, 0, 1))

        // 在线列表全是「已在本地」的歌：走不到缺歌分支。
        assertEquals(0, library.syncPlaylist(id, listOf(song("901", Platform.KG))))

        assertEquals("回填标记必须已置位", true, db.playlistDao().find(id)!!.anchorsPorted)
    }

    /**
     * 在线歌单自己重复收录同一首（真机：QQ 音乐歌单里两首同名的《外婆》，
     * 两个不同 mid、同歌手同时长）：两行换到同一个目标后合并成一行，
     * 同步时**两首原曲都不能**被当成新增插回来。
     *
     * 回归：合并后只留一个锚点，另一首的身份丢掉，下次同步就把它插回来了。
     */
    @Test
    fun duplicateOriginalsMergedIntoOneTargetSurviveSync() = runBlocking {
        val id = imported(listOf(song("1"), song("2"), song("3")))
        // 两首在线歌（不同 ID、同内容）都换到同一个目标 kg:999。
        library.replaceSongs(
            id,
            listOf(song("1") to song("999", Platform.KG), song("2") to song("999", Platform.KG)),
        )

        val rows = db.playlistDao().songsOf(id)
        assertEquals("两首并成一行", 2, rows.size)

        // 同步：在线列表仍有这两首（歌单本身重复收录），都不该算新增。
        val added = library.syncPlaylist(id, listOf(song("1"), song("2"), song("3")))

        assertEquals("两首都已换过源，一首都不能插回来", 0, added)
        assertEquals(2, db.playlistDao().songsOf(id).size)
        // 合并后的那一行必须记住两个原始身份。
        val merged = db.playlistDao().findSong(id, "kg", "999")!!
        assertEquals(setOf("kw:1", "kw:2"), merged.originIdentities())
    }

    /** 连续批量换源：合并行的身份全集也要一路带下去，不能退回单个。 */
    @Test
    fun mergedIdentitiesSurviveSecondSwitch() = runBlocking {
        val id = imported(listOf(song("1"), song("2")))
        library.replaceSongs(
            id,
            listOf(song("1") to song("999", Platform.KG), song("2") to song("999", Platform.KG)),
        )
        library.replaceSongs(id, listOf(song("999", Platform.KG) to song("888", Platform.TX)))

        val row = db.playlistDao().songsOf(id).single()
        assertEquals("tx:888", "${row.platform}:${row.songId}")
        assertEquals(setOf("kw:1", "kw:2"), row.originIdentities())

        assertEquals(0, library.syncPlaylist(id, listOf(song("1"), song("2"))))
    }

    /** 两首在线歌不许抢同一行：一次回填里本地行只能被认领一次。 */
    @Test
    fun oneRowIsClaimedByOnlyOneOnlineSong() = runBlocking {
        val id = legacyImported()
        db.playlistDao().insertSong(song("901", Platform.KG, name = "歌", artist = "歌手").toEntity(id, 0, 1))

        val added = library.syncPlaylist(
            id,
            listOf(song("1", name = "歌", artist = "歌手"), song("3", name = "歌", artist = "歌手")),
        )

        assertEquals("第二首同名歌必须作为新增插入", 1, added)
        assertEquals(2, db.playlistDao().songsOf(id).size)
    }
}
