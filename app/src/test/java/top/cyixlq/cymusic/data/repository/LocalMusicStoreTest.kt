package top.cyixlq.cymusic.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 本地音乐落库与读取。
 *
 * 需求：扫描结果必须存进数据库，界面优先读库，只有用户点扫描才更新；
 * 因此这里重点验证「整表替换」语义——媒体库里删掉的歌不能在本地列表里残留。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalMusicStoreTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var store: LocalMusicStore

    private fun song(id: String, name: String = "歌$id") = Song(
        platform = Platform.LOCAL,
        id = id,
        name = name,
        artist = "歌手",
        album = "专辑",
        duration = 1000L,
        cover = "file:///cache/cover/$id.img",
        availableQualities = emptyList(),
        localUri = "content://media/external/audio/media/$id",
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CyMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = LocalMusicStore(db.localSongDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun savedSongsAreReadBackWithLocalUri() = runBlocking {
        store.replaceAll(listOf(song("1"), song("2")))

        val songs = store.observeAll().first()
        assertEquals(2, songs.size)
        assertTrue("读回来必须仍是本地歌", songs.all { it.platform == Platform.LOCAL })
        assertTrue("必须带 localUri，否则点击播不了", songs.all { !it.localUri.isNullOrBlank() })
    }

    /** 重新扫描时消失的文件必须从列表里去掉，整表替换才能做到。 */
    @Test
    fun rescanRemovesVanishedSongs() = runBlocking {
        store.replaceAll(listOf(song("1"), song("2"), song("3")))
        assertEquals(3, store.count())

        store.replaceAll(listOf(song("1"), song("3")))

        val songs = store.observeAll().first()
        assertEquals(listOf("1", "3"), songs.map { it.id }.sorted())
    }

    @Test
    fun rescanWithEmptyResultClearsList() = runBlocking {
        store.replaceAll(listOf(song("1")))

        store.replaceAll(emptyList())

        assertEquals(0, store.count())
    }

    /** 只删记录：下次扫描同一首歌会重新出现（数据层不区分，靠扫描结果决定）。 */
    @Test
    fun deleteOnlyRemovesGivenSong() = runBlocking {
        store.replaceAll(listOf(song("1"), song("2")))

        store.delete(song("1"))

        assertEquals(listOf("2"), store.observeAll().first().map { it.id })
    }

    /** 重复扫描同一批歌是覆盖而不是重复插入（主键为 song_id）。 */
    @Test
    fun rescanningSameSongsDoesNotDuplicate() = runBlocking {
        store.replaceAll(listOf(song("1")))
        store.replaceAll(listOf(song("1", name = "改过的歌名")))

        val songs = store.observeAll().first()
        assertEquals(1, songs.size)
        assertEquals("改过的歌名", songs.first().name)
    }
}
