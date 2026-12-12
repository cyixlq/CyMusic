package top.cyixlq.cymusic.desktop.data

import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.data.local.CyMusicDatabase
import top.cyixlq.cymusic.data.repository.DownloadStore
import top.cyixlq.cymusic.data.repository.LibraryRepository
import top.cyixlq.cymusic.data.repository.LocalMusicStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 桌面端数据层：用真 Room + [JdbcSQLiteDriver] 验证读写闭环。
 *
 * 这里**不测** `DesktopDatabase.get()`（它写用户主目录），而是用内存库跑同一套
 * Repository——要验证的是「共享的实体/DAO 在桌面的 SQLite 驱动上能正常工作」，
 * 这与库文件放在哪里无关。
 *
 * 驱动必须用 [JdbcSQLiteDriver]：androidx 的 `BundledSQLiteDriver` 在 Intel Mac 上
 * 连初始化都过不去（缺 osx_x64 原生库），拿它测等于什么都没测。
 */
class DesktopDatabaseTest {

    private fun newDatabase(): CyMusicDatabase =
        Room.inMemoryDatabaseBuilder<CyMusicDatabase> {
            Class.forName(CyMusicDatabase::class.java.name + "_Impl")
                .getDeclaredConstructor()
                .newInstance() as CyMusicDatabase
        }
            .setDriver(JdbcSQLiteDriver())
            .build()

    private fun song(id: String, name: String = "歌$id") = Song(
        platform = Platform.KW,
        id = id,
        name = name,
        artist = "歌手",
        album = null,
        duration = 180_000L,
        cover = null,
        availableQualities = listOf(Quality.K320),
    )

    @Test
    fun libraryRoundTrip() = runTest {
        val db = newDatabase()
        try {
            val library = LibraryRepository(db.playlistDao())

            val playlistId = library.createPlaylist("测试歌单")
            assertTrue(playlistId > 0)

            assertTrue(library.addSong(playlistId, song("a", "第一首")))
            assertTrue(library.addSong(playlistId, song("b", "第二首")))
            // 同一首再加一次应被忽略——这是 LibraryStore 的契约，Room 版与内存版都要满足。
            assertTrue(!library.addSong(playlistId, song("a")))

            val songs = library.observeSongs(playlistId).first()
            assertEquals(2, songs.size)
            assertEquals(listOf("第一首", "第二首"), songs.map { it.name })

            val playlists = library.observePlaylists().first()
            assertEquals(1, playlists.size)
            assertEquals(2, playlists.first().songCount)

            library.removeSong(playlistId, song("a"))
            assertEquals(listOf("第二首"), library.observeSongs(playlistId).first().map { it.name })
        } finally {
            db.close()
        }
    }

    @Test
    fun downloadStoreReadWrite() = runTest {
        val db = newDatabase()
        try {
            val store = DownloadStore(db.downloadTaskDao())
            val target = song("dl")

            store.enqueue(target, Quality.K320, "dl.mp3", createdAt = 1_000L)
            // 入队 ≠ 已下载：isDownloaded 看的是 status=DONE，
            // 只有文件真正落盘后 complete() 才会置成 DONE。
            assertTrue(!store.isDownloaded(target, Quality.K320))

            val task = store.find(target, Quality.K320)
            assertNotNull(task)
            assertEquals("dl.mp3", task!!.fileName)

            store.complete(target, Quality.K320, mediaUri = "file:///tmp/dl.mp3", sizeBytes = 1024L)
            assertTrue(store.isDownloaded(target, Quality.K320))
            assertTrue(store.isDownloadedAnyQuality(target))

            store.delete(target, Quality.K320)
            assertTrue(!store.isDownloaded(target, Quality.K320))
        } finally {
            db.close()
        }
    }

    @Test
    fun localMusicStoreReplaceAll() = runTest {
        val db = newDatabase()
        try {
            val store = LocalMusicStore(db.localSongDao())
            assertEquals(2, store.replaceAll(listOf(song("l1"), song("l2"))))
            assertEquals(2, store.count())

            store.delete(song("l1"))
            assertEquals(1, store.count())
            assertEquals(listOf("l2"), store.observeAll().first().map { it.id })
        } finally {
            db.close()
        }
    }
}
