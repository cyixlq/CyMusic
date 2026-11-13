package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import top.cyixlq.cymusic.data.local.PlaylistDao
import top.cyixlq.cymusic.data.local.PlaylistEntity
import top.cyixlq.cymusic.data.local.PlaylistSongEntity
import top.cyixlq.cymusic.data.local.PlaylistWithCount
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.GsonUtil

data class LocalPlaylist(
    val id: Long,
    val name: String,
    val songCount: Int,
    val cover: String?,
)

class LibraryRepository(
    private val dao: PlaylistDao,
    private val now: () -> Long = { System.currentTimeMillis() },
) {

    fun observePlaylists(): Flow<List<LocalPlaylist>> =
        dao.observePlaylists().map { rows -> rows.map { it.toLocalPlaylist() } }

    fun observePlaylistName(playlistId: Long): Flow<String?> =
        dao.observePlaylist(playlistId).map { it?.name }

    fun observePlaylistCover(playlistId: Long): Flow<String?> =
        dao.observePlaylist(playlistId).map { it?.coverUrl }

    fun observeSongs(playlistId: Long): Flow<List<Song>> =
        dao.observeSongs(playlistId).map { rows -> rows.mapNotNull { it.toSong() } }

    fun observeMembership(song: Song): Flow<Set<Long>> =
        dao.observeMembership(song.platform.id, song.id).map { it.toSet() }

    suspend fun createPlaylist(name: String): Long {
        val timestamp = now()
        return dao.insertPlaylist(
            PlaylistEntity(name = name, coverUrl = null, createdAt = timestamp, updatedAt = timestamp),
        )
    }

    /** @return true 表示新增，false 表示该歌单已包含这首歌。 */
    suspend fun addSong(playlistId: Long, song: Song): Boolean {
        val position = dao.maxPosition(playlistId) + 1
        val inserted = dao.insertSong(song.toEntity(playlistId, position, now()))
        if (inserted == -1L) return false
        // 歌单封面取第一首歌的封面（UI 规格）；已有封面时不覆盖。
        if (position == 0 && song.cover != null) {
            dao.updateCover(playlistId, song.cover, now())
        }
        return true
    }

    suspend fun removeSong(playlistId: Long, song: Song) {
        dao.deleteSong(playlistId, song.platform.id, song.id)
    }

    suspend fun renamePlaylist(playlistId: Long, name: String) {
        dao.renamePlaylist(playlistId, name, now())
    }

    suspend fun deletePlaylist(playlistId: Long) {
        dao.deletePlaylist(playlistId)
    }

    private fun PlaylistWithCount.toLocalPlaylist() = LocalPlaylist(
        id = playlist.id,
        name = playlist.name,
        songCount = songCount,
        cover = playlist.coverUrl,
    )
}

internal fun Song.toEntity(playlistId: Long, position: Int, addedAt: Long) = PlaylistSongEntity(
    playlistId = playlistId,
    platform = platform.id,
    songId = id,
    name = name,
    artist = artist,
    album = album,
    durationSec = duration / 1000,
    coverUrl = cover,
    qualities = availableQualities.joinToString(",") { it.id },
    extraJson = GsonUtil.toJson(extra),
    addedAt = addedAt,
    position = position,
    // 本地歌必须一起存播放地址，否则收进歌单后点了没声音。
    localUri = localUri,
)

internal fun PlaylistSongEntity.toSong(): Song? {
    val resolvedPlatform = Platform.entries.firstOrNull { it.id == this.platform } ?: return null
    return Song(
        platform = resolvedPlatform,
        id = songId,
        name = name,
        artist = artist,
        album = album,
        duration = (durationSec ?: 0L) * 1000,
        cover = coverUrl,
        availableQualities = qualities.split(',').mapNotNull { id -> Quality.entries.firstOrNull { it.id == id } },
        extra = extraJson.toExtraMap(),
        localUri = localUri,
    )
}

private fun String.toExtraMap(): Map<String, String> {
    if (isBlank()) return emptyMap()
    return runCatching {
        GsonUtil.getGson().fromJson<Map<String, String>>(this, object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type)
    }.getOrElse {
        CLog.e(TAG, "playlist song extra parse failed: $this", it)
        emptyMap()
    }.orEmpty()
}

private const val TAG = "LibraryRepository"
