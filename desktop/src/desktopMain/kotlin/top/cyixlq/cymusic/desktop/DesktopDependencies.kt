package top.cyixlq.cymusic.desktop

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import top.cyixlq.cymusic.data.AppDependencies
import top.cyixlq.cymusic.data.DownloadStoreApi
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.data.LocalMusicStoreApi
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import java.util.concurrent.atomic.AtomicLong

/**
 * 桌面端的依赖组装。
 *
 * 三个本地存储先用内存实现——阶段 7 会把 Room 换成 KMP 版（`BundledSQLiteDriver`），
 * 届时这里的实现直接替换，界面层不用动。接口本来就是为这一刻准备的。
 */
fun desktopDependencies(): AppDependencies {
    val platform = PlatformRepository(cache = ListCache(PreferenceStringStore))
    return AppDependencies(
        platform = platform,
        playlistImporter = PlaylistImporter(platform),
        sourceSwitcher = SongSourceSwitcher(platform),
        library = InMemoryLibraryStore(),
        download = InMemoryDownloadStore(),
        localMusic = InMemoryLocalMusicStore(),
    )
}

/**
 * 内存版自建歌单。
 *
 * 语义要与 Room 版一致：`addSong` 去重、`removeSong` 幂等、`importPlaylist` 整单落库。
 * 只在桌面进程存活期内有效，退出即丢——这是阶段 7 之前的有意取舍。
 */
private class InMemoryLibraryStore : LibraryStore {

    private data class Entry(val playlist: LocalPlaylist, val songs: MutableList<Song>)

    private val playlists = MutableStateFlow<Map<Long, Entry>>(emptyMap())
    private val nextId = AtomicLong(1)

    override fun observePlaylists(): Flow<List<LocalPlaylist>> =
        playlists.map { map -> map.values.map { it.playlist } }

    override fun observePlaylistName(playlistId: Long): Flow<String?> =
        playlists.map { it[playlistId]?.playlist?.name }

    override fun observePlaylistCover(playlistId: Long): Flow<String?> =
        playlists.map { it[playlistId]?.songs?.firstOrNull()?.cover }

    override fun observeSongs(playlistId: Long): Flow<List<Song>> =
        playlists.map { it[playlistId]?.songs?.toList().orEmpty() }

    override fun observeMembership(song: Song): Flow<Set<Long>> =
        playlists.map { map ->
            map.filterValues { entry -> entry.songs.any { it.sameAs(song) } }.keys
        }

    override suspend fun createPlaylist(name: String): Long {
        val id = nextId.getAndIncrement()
        playlists.value = playlists.value + (id to Entry(
            playlist = LocalPlaylist(id = id, name = name, cover = null, songCount = 0),
            songs = mutableListOf(),
        ))
        return id
    }

    override suspend fun addSong(playlistId: Long, song: Song): Boolean {
        val entry = playlists.value[playlistId] ?: return false
        if (entry.songs.any { it.sameAs(song) }) return false
        entry.songs += song
        publish(playlistId, entry)
        return true
    }

    override suspend fun removeSong(playlistId: Long, song: Song) {
        val entry = playlists.value[playlistId] ?: return
        entry.songs.removeAll { it.sameAs(song) }
        publish(playlistId, entry)
    }

    override suspend fun replaceSong(playlistId: Long, origin: Song, target: Song): Boolean {
        val entry = playlists.value[playlistId] ?: return false
        val index = entry.songs.indexOfFirst { it.sameAs(origin) }
        if (index < 0) return false
        entry.songs[index] = target
        publish(playlistId, entry)
        return true
    }

    override suspend fun replaceSongs(playlistId: Long, pairs: List<Pair<Song, Song>>): Int {
        val entry = playlists.value[playlistId] ?: return 0
        var replaced = 0
        pairs.forEach { (origin, target) ->
            val index = entry.songs.indexOfFirst { it.sameAs(origin) }
            if (index >= 0) {
                entry.songs[index] = target
                replaced++
            }
        }
        publish(playlistId, entry)
        return replaced
    }

    override suspend fun renamePlaylist(playlistId: Long, name: String) {
        val entry = playlists.value[playlistId] ?: return
        publish(playlistId, entry.copy(playlist = entry.playlist.copy(name = name)))
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        playlists.value = playlists.value - playlistId
    }

    override suspend fun findPlaylist(playlistId: Long): LocalPlaylist? =
        playlists.value[playlistId]?.playlist

    override suspend fun importPlaylist(
        name: String,
        cover: String?,
        platform: top.cyixlq.cymusic.model.bean.Platform,
        sourcePlaylistId: String,
        songs: List<Song>,
    ): Long {
        val id = nextId.getAndIncrement()
        playlists.value = playlists.value + (id to Entry(
            playlist = LocalPlaylist(
                id = id,
                name = name,
                songCount = songs.size,
                cover = cover,
                sourcePlatform = platform,
                sourcePlaylistId = sourcePlaylistId,
            ),
            songs = songs.distinctBy { "${it.platform.id}:${it.id}" }.toMutableList(),
        ))
        return id
    }

    /** 只补本地没有的歌，与 Room 版语义一致。 */
    override suspend fun syncPlaylist(playlistId: Long, onlineSongs: List<Song>): Int {
        val entry = playlists.value[playlistId] ?: return 0
        val existing = entry.songs.map { "${it.platform.id}:${it.id}" }.toSet()
        val incoming = onlineSongs.filter { "${it.platform.id}:${it.id}" !in existing }
        entry.songs += incoming
        publish(playlistId, entry)
        return incoming.size
    }

    private fun publish(id: Long, entry: Entry) {
        entry.playlist.let { }
        playlists.value = playlists.value + (id to Entry(
            playlist = entry.playlist.copy(songCount = entry.songs.size, cover = entry.songs.firstOrNull()?.cover ?: entry.playlist.cover),
            songs = entry.songs,
        ))
    }
}

/** 内存版下载记录：阶段 7 前桌面端不做真实下载，只维持「未下载」的一致表现。 */
private class InMemoryDownloadStore : DownloadStoreApi {
    private val tasks = MutableStateFlow<List<DownloadTask>>(emptyList())

    override fun observeAll(): Flow<List<DownloadTask>> = tasks
    override fun observeBySong(song: Song): Flow<List<DownloadTask>> =
        tasks.map { list -> list.filter { it.platform == song.platform.id && it.songId == song.id } }

    override suspend fun find(song: Song, quality: Quality): DownloadTask? = null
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

/** 内存版本地音乐：桌面端还没有媒体库扫描，恒为空。 */
private class InMemoryLocalMusicStore : LocalMusicStoreApi {
    private val songs = MutableStateFlow<List<Song>>(emptyList())

    override fun observeAll(): Flow<List<Song>> = songs
    override suspend fun count(): Int = songs.value.size
    override suspend fun replaceAll(songs: List<Song>): Int {
        this.songs.value = songs
        return songs.size
    }

    override suspend fun delete(song: Song) {
        songs.value = songs.value.filterNot { it.sameAs(song) }
    }
}

/** `平台:ID` 相等即同一首歌；歌单内去重与替换都按这个判定。 */
private fun Song.sameAs(other: Song): Boolean =
    platform == other.platform && id == other.id
