package top.cyixlq.cymusic.data.repository

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.toSong
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 下载记录的实体映射与状态流转。
 *
 * 重点覆盖两处回归：下载完成后 [DownloadTask.toSong] 必须带上 `localUri`（否则
 * 下载列表点击无法播放）；失败时必须把可读原因写进 `error`（否则界面只有“下载失败”）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadStoreTest {

    private lateinit var db: CyMusicDatabase
    private lateinit var store: DownloadStore

    private val song = Song(
        platform = Platform.KW,
        id = "123",
        name = "测试歌曲",
        artist = "测试歌手",
        album = "专辑",
        duration = 1000L,
        cover = "https://img1.kuwo.cn/x.jpg",
        availableQualities = listOf(Quality.K128),
    )

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), CyMusicDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = DownloadStore(db.downloadTaskDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun doneTaskCarriesLocalUriForPlayback() = runBlocking {
        store.enqueue(song, Quality.K128, "a.mp3", 1L)
        store.complete(song, Quality.K128, "content://media/audio/1", 100L)

        val task = store.find(song, Quality.K128)!!
        assertEquals(DownloadStatus.DONE, task.status)
        val mapped = task.toSong()
        assertEquals("content://media/audio/1", mapped.localUri)
        assertEquals(Platform.KW, mapped.platform)
        assertEquals("测试歌曲", mapped.name)
    }

    @Test
    fun unfinishedTaskHasNoLocalUri() = runBlocking {
        store.enqueue(song, Quality.K128, "a.mp3", 1L)
        val task = store.find(song, Quality.K128)!!
        assertEquals(DownloadStatus.QUEUED, task.status)
        // 未完成时 localUri 必须为 null，避免点击后被当成可播放的本地文件。
        assertNull(task.toSong().localUri)
    }

    /**
     * 平台附加字段必须随任务落库并在 toSong 里恢复：
     * 下载列表播放本地文件时不再走平台接口，但歌词接口仍需要 kg 的 hash。
     */
    @Test
    fun doneTaskKeepsPlatformExtraForLyrics() = runBlocking {
        val withExtra = song.copy(extra = mapOf("hash" to "ABC123", "hash_320" to "DEF456"))
        store.enqueue(withExtra, Quality.K128, "a.mp3", 1L)
        store.complete(withExtra, Quality.K128, "content://media/audio/1", 100L)

        val mapped = store.find(withExtra, Quality.K128)!!.toSong()
        assertEquals("ABC123", mapped.extra["hash"])
        assertEquals("DEF456", mapped.extra["hash_320"])
    }

    @Test
    fun failedTaskKeepsReason() = runBlocking {
        store.enqueue(song, Quality.K128, "a.mp3", 1L)
        store.fail(song, Quality.K128, "音源插件启动超时")

        val task = store.find(song, Quality.K128)!!
        assertEquals(DownloadStatus.FAILED, task.status)
        assertEquals("音源插件启动超时", task.error)
        assertTrue(task.toSong().localUri.isNullOrBlank())
    }
}
