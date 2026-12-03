package top.cyixlq.cymusic.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * [AppDependencies] 的组装契约，以及搬进共享层的两个 DTO 的语义。
 *
 * 容器本身没有逻辑，值得测的是：**六个依赖原样对外可用**。
 * 这恰恰是阶段 6 的关键前置——12 个 ViewModel 之后都从这里拿依赖，
 * 少一个字段或装配时拿错实例（典型是 `PlaylistImporter` 配了另一份
 * `PlatformRepository`，缓存与换源各用各的）在编译期看不出来。
 */
class AppDependenciesTest {

    private class MemoryStore : StringStore {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
    }

    /** 平台仓库：显式传空的 `registry`，保证测试不触网。 */
    private fun platformRepository() = PlatformRepository(
        registry = { null },
        cache = ListCache(MemoryStore()),
    )

    private class FakeLibraryStore(private val playlists: List<LocalPlaylist>) : LibraryStore {
        override fun observePlaylists(): Flow<List<LocalPlaylist>> = flowOf(playlists)
        override fun observePlaylistName(playlistId: Long): Flow<String?> = flowOf("歌单$playlistId")
        override fun observePlaylistCover(playlistId: Long): Flow<String?> = flowOf(null)
        override fun observeSongs(playlistId: Long): Flow<List<Song>> = flowOf(emptyList())
        override fun observeMembership(song: Song): Flow<Set<Long>> = flowOf(emptySet())
        override suspend fun createPlaylist(name: String): Long = 1L
        override suspend fun addSong(playlistId: Long, song: Song): Boolean = true
        override suspend fun removeSong(playlistId: Long, song: Song) = Unit
        override suspend fun replaceSong(playlistId: Long, origin: Song, target: Song): Boolean = true
        override suspend fun replaceSongs(playlistId: Long, pairs: List<Pair<Song, Song>>): Int = pairs.size
        override suspend fun renamePlaylist(playlistId: Long, name: String) = Unit
        override suspend fun deletePlaylist(playlistId: Long) = Unit
        override suspend fun findPlaylist(playlistId: Long): LocalPlaylist? =
            playlists.firstOrNull { it.id == playlistId }
        override suspend fun importPlaylist(
            name: String,
            cover: String?,
            platform: Platform,
            sourcePlaylistId: String,
            songs: List<Song>,
        ): Long = 2L
        override suspend fun syncPlaylist(playlistId: Long, onlineSongs: List<Song>): Int = 0
    }

    private class FakeDownloadStore(private val tasks: MutableStateFlow<List<DownloadTask>>) : DownloadStoreApi {
        override fun observeAll(): Flow<List<DownloadTask>> = tasks
        override fun observeBySong(song: Song): Flow<List<DownloadTask>> = tasks
        override suspend fun find(song: Song, quality: Quality): DownloadTask? = tasks.value.firstOrNull()
        override suspend fun isDownloaded(song: Song, quality: Quality): Boolean = false
        override suspend fun isDownloadedAnyQuality(song: Song): Boolean = false
        override suspend fun enqueue(song: Song, quality: Quality, fileName: String, createdAt: Long) = Unit
        override suspend fun updateProgress(
            song: Song,
            quality: Quality,
            status: String,
            progress: Int,
            error: String?,
        ) = Unit
        override suspend fun complete(song: Song, quality: Quality, mediaUri: String, sizeBytes: Long) = Unit
        override suspend fun fail(song: Song, quality: Quality, reason: String) = Unit
        override suspend fun delete(song: Song, quality: Quality) = Unit
        override suspend fun deleteBySong(song: Song) = Unit
    }

    private class FakeLocalMusicStore(private val songs: List<Song>) : LocalMusicStoreApi {
        override fun observeAll(): Flow<List<Song>> = flowOf(songs)
        override suspend fun count(): Int = songs.size
        override suspend fun replaceAll(songs: List<Song>): Int = songs.size
        override suspend fun delete(song: Song) = Unit
    }

    private fun song(id: String) = Song(
        platform = Platform.KW,
        id = id,
        name = "歌$id",
        artist = "歌手",
        album = "专辑",
        duration = 1000L,
        cover = null,
        availableQualities = listOf(Quality.K128),
    )

    private fun deps(
        library: LibraryStore = FakeLibraryStore(emptyList()),
        download: DownloadStoreApi = FakeDownloadStore(MutableStateFlow(emptyList())),
        localMusic: LocalMusicStoreApi = FakeLocalMusicStore(emptyList()),
    ): AppDependencies {
        val platform = platformRepository()
        return AppDependencies(
            platform = platform,
            playlistImporter = PlaylistImporter(platform),
            sourceSwitcher = SongSourceSwitcher(platform),
            library = library,
            download = download,
            localMusic = localMusic,
        )
    }

    @Test
    fun exposesAllDependenciesUnchanged() {
        val platform = platformRepository()
        val importer = PlaylistImporter(platform)
        val switcher = SongSourceSwitcher(platform)
        val library = FakeLibraryStore(listOf(LocalPlaylist(id = 7, name = "我喜欢的", songCount = 3, cover = null)))
        val download = FakeDownloadStore(MutableStateFlow(emptyList()))
        val localMusic = FakeLocalMusicStore(listOf(song("1")))

        val container = AppDependencies(
            platform = platform,
            playlistImporter = importer,
            sourceSwitcher = switcher,
            library = library,
            download = download,
            localMusic = localMusic,
        )

        // 原样对外：不包装、不拷贝，调用方拿到的就是组装时那一份。
        assertSame(platform, container.platform)
        assertSame(importer, container.playlistImporter)
        assertSame(switcher, container.sourceSwitcher)
        assertSame(library, container.library)
        assertSame(download, container.download)
        assertSame(localMusic, container.localMusic)
    }

    /** 三个本地仓储都以共享类型收发：这是「commonMain 不引用 Room」的验收点。 */
    @Test
    fun localStoresSpeakSharedTypes() = runBlocking {
        val container = deps(
            library = FakeLibraryStore(
                listOf(LocalPlaylist(id = 7, name = "我喜欢的", songCount = 3, cover = null)),
            ),
            download = FakeDownloadStore(MutableStateFlow(listOf(task()))),
            localMusic = FakeLocalMusicStore(listOf(song("1"))),
        )

        val playlist: LocalPlaylist = container.library.findPlaylist(7)!!
        assertEquals("我喜欢的", playlist.name)
        assertEquals(false, playlist.isImported)

        val tasks: List<DownloadTask> = container.download.observeAll().first()
        assertEquals("kw:1", "${tasks.first().platform}:${tasks.first().songId}")

        assertEquals(1, container.localMusic.count())
    }

    /**
     * 导入的歌单 DTO 要能判断出来源：`MyPlaylistDetailViewModel` 靠它决定
     * 是否显示「同步歌单」，判定逻辑搬进共享层后不能退化。
     */
    @Test
    fun importedPlaylistIsRecognised() {
        val imported = LocalPlaylist(
            id = 1,
            name = "在线歌单",
            songCount = 10,
            cover = null,
            sourcePlatform = Platform.KG,
            sourcePlaylistId = "abc",
        )
        assertEquals(true, imported.isImported)

        // 只有平台没有 ID、或只有 ID 没有平台，都不算可同步的导入歌单。
        assertEquals(false, imported.copy(sourcePlaylistId = null).isImported)
        assertEquals(false, imported.copy(sourcePlaylistId = "  ").isImported)
        assertEquals(false, imported.copy(sourcePlatform = null).isImported)
    }

    /**
     * `DownloadTask.toSong()` 与 Android 侧原 `DownloadTaskEntity.toSong()` 语义一致：
     * 只有 DONE 才给 `localUri`（否则未完成的项点击后会被当成可播放的本地文件），
     * 平台附加字段必须还原（kg 的歌词接口要 `hash`）。
     */
    @Test
    fun downloadTaskMapsToSong() {
        val done = task().copy(
            status = DownloadStatus.DONE,
            mediaUri = "content://media/audio/1",
            extraJson = """{"hash":"ABC123"}""",
        )
        val song = done.toSong()
        assertEquals(Platform.KW, song.platform)
        assertEquals("歌1", song.name)
        assertEquals("content://media/audio/1", song.localUri)
        assertEquals("ABC123", song.extra["hash"])

        val queued = task().copy(status = DownloadStatus.QUEUED, mediaUri = "content://media/audio/1")
        assertNull(queued.toSong().localUri)
    }

    private fun task() = DownloadTask(
        platform = "kw",
        songId = "1",
        quality = "128k",
        songName = "歌1",
        artist = "歌手",
    )
}
