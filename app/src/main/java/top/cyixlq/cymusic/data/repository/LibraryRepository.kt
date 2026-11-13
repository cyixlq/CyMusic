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
    /** 导入歌单的来源平台；手动新建为 null。 */
    val sourcePlatform: Platform? = null,
    /** 来源平台上的歌单 ID，同步时用它重新拉列表。 */
    val sourcePlaylistId: String? = null,
) {
    /** 是否为导入的在线歌单副本（详情页菜单与列表标识据此区分）。 */
    val isImported: Boolean get() = sourcePlatform != null && !sourcePlaylistId.isNullOrBlank()
}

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

    /**
     * 换源：把歌单里的 [origin] 换成 [target]，保持原来的位置。
     *
     * 返回 false 表示这首歌不在该歌单里（调用方无需处理）。
     * 访客换成自己时（同平台同 ID）不做任何改动。
     */
    suspend fun replaceSong(playlistId: Long, origin: Song, target: Song): Boolean {
        if (origin.platform == target.platform && origin.id == target.id) return false
        val position = dao.positionOf(playlistId, origin.platform.id, origin.id) ?: return false
        // 目标歌已在同一歌单里时不能插第二次（主键冲突），只删掉旧的。
        val duplicated = dao.contains(playlistId, target.platform.id, target.id) > 0
        dao.deleteSong(playlistId, origin.platform.id, origin.id)
        if (!duplicated) {
            dao.insertSong(target.toEntity(playlistId, position, now()))
        }
        dao.touch(playlistId, now())
        return true
    }

    /**
     * 批量换源：把歌单里多首 [origin] 一次性换成对应 [target]，全部保持原位置。
     *
     * 与逐条调 [replaceSong] 的区别：
     * - **一次事务写库**，界面只收到一次列表变更，不会中途看到「换了一半」的列表；
     * - 目标歌若已在同一歌单里，仍只保留一条（与单条换源语义一致）；
     * - 换过去的目标歌本身又是本次的换源源时，先按换完后的样子匹配，
     *   避免「A→B、B→C」两条链互相覆盖：按最终目标去重，先落位的那条赢。
     *
     * @return 实际替换成功的首数。
     */
    suspend fun replaceSongs(playlistId: Long, pairs: List<Pair<Song, Song>>): Int {
        if (pairs.isEmpty()) return 0
        return dao.replaceSongs(
            playlistId = playlistId,
            replacements = pairs.map { (origin, target) -> origin.toKey() to target.toEntity(playlistId, 0, now()) },
            updatedAt = now(),
        )
    }

    suspend fun renamePlaylist(playlistId: Long, name: String) {
        dao.renamePlaylist(playlistId, name, now())
    }

    suspend fun deletePlaylist(playlistId: Long) {
        dao.deletePlaylist(playlistId)
    }

    /** 单个歌单的元信息（判断是否为导入歌单、拿同步参数）。 */
    suspend fun findPlaylist(playlistId: Long): PlaylistEntity? = dao.find(playlistId)

    /**
     * 导入在线歌单：新建一个本地歌单并把在线歌曲存进去。
     *
     * 同一平台同一在线歌单只导入一次，重复导入时返回已存在的歌单 ID 并追加缺的歌曲。
     * @return 本地歌单 ID。
     */
    suspend fun importPlaylist(
        name: String,
        cover: String?,
        platform: Platform,
        sourcePlaylistId: String,
        songs: List<Song>,
    ): Long {
        val existing = dao.findBySource(platform.id, sourcePlaylistId)
        val playlistId = existing?.id ?: run {
            val timestamp = now()
            dao.insertPlaylist(
                PlaylistEntity(
                    name = name.ifBlank { sourcePlaylistId },
                    coverUrl = cover,
                    createdAt = timestamp,
                    updatedAt = timestamp,
                    sourcePlatform = platform.id,
                    sourcePlaylistId = sourcePlaylistId,
                ),
            )
        }
        if (songs.isNotEmpty()) {
            insertSongs(playlistId, songs)
        }
        return playlistId
    }

    /**
     * 增量同步：只补在线有、本地没有的歌，不删除本地多出来的。
     *
     * @return 本次新增的歌曲数。
     */
    suspend fun syncPlaylist(playlistId: Long, onlineSongs: List<Song>): Int {
        val localKeys = dao.songsOf(playlistId)
            .map { "${it.platform}:${it.songId}" }
            .toSet()
        val missing = onlineSongs.filter { "${it.platform.id}:${it.id}" !in localKeys }
        if (missing.isEmpty()) return 0
        insertSongs(playlistId, missing)
        return missing.size
    }

    /** 批量插入；从当前最大 position 之后追加，保持在线顺序。 */
    private suspend fun insertSongs(playlistId: Long, songs: List<Song>) {
        var position = dao.maxPosition(playlistId) + 1
        songs.forEach { song ->
            dao.insertSong(song.toEntity(playlistId, position, now()))
            position++
        }
        // 只刷新 updated_at：同步不该改歌单名。
        dao.touch(playlistId, now())
    }

    private fun PlaylistWithCount.toLocalPlaylist() = LocalPlaylist(
        id = playlist.id,
        name = playlist.name,
        songCount = songCount,
        cover = playlist.coverUrl,
        sourcePlatform = playlist.sourcePlatform?.let { id ->
            Platform.entries.firstOrNull { it.id == id }
        },
        sourcePlaylistId = playlist.sourcePlaylistId,
    )
}

/** 歌单内定位用的稳定键：`平台:ID`。 */
internal fun Song.toKey(): String = "${platform.id}:$id"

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
