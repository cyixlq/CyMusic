package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.data.local.PlaylistDao
import top.cyixlq.cymusic.data.local.PlaylistEntity
import top.cyixlq.cymusic.data.local.PlaylistSongEntity
import top.cyixlq.cymusic.data.local.PlaylistWithCount
import top.cyixlq.cymusic.data.local.encodeOriginKeys
import top.cyixlq.cymusic.data.local.originIdentities
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * Android 侧的 [LibraryStore] 实现：背后是 Room 的 `playlist`/`playlist_song` 表。
 *
 * 阶段 6 起 `LocalPlaylist` 与接口本身都在 `:shared`，这里只负责在 Room 实体与
 * 共享类型之间转换，界面层不再看得到 `PlaylistEntity`。
 */
class LibraryRepository(
    private val dao: PlaylistDao,
    private val now: () -> Long = { System.currentTimeMillis() },
) : LibraryStore {

    override fun observePlaylists(): Flow<List<LocalPlaylist>> =
        dao.observePlaylists().map { rows -> rows.map { it.toLocalPlaylist() } }

    override fun observePlaylistName(playlistId: Long): Flow<String?> =
        dao.observePlaylist(playlistId).map { it?.name }

    override fun observePlaylistCover(playlistId: Long): Flow<String?> =
        dao.observePlaylist(playlistId).map { it?.coverUrl }

    override fun observeSongs(playlistId: Long): Flow<List<Song>> =
        dao.observeSongs(playlistId).map { rows -> rows.mapNotNull { it.toSong() } }

    override fun observeMembership(song: Song): Flow<Set<Long>> =
        dao.observeMembership(song.platform.id, song.id).map { it.toSet() }

    override suspend fun createPlaylist(name: String): Long {
        val timestamp = now()
        return dao.insertPlaylist(
            PlaylistEntity(name = name, coverUrl = null, createdAt = timestamp, updatedAt = timestamp),
        )
    }

    /** @return true 表示新增，false 表示该歌单已包含这首歌。 */
    override suspend fun addSong(playlistId: Long, song: Song): Boolean {
        val position = dao.maxPosition(playlistId) + 1
        val inserted = dao.insertSong(song.toEntity(playlistId, position, now()))
        if (inserted == -1L) return false
        // 歌单封面取第一首歌的封面（UI 规格）；已有封面时不覆盖。
        if (position == 0 && song.cover != null) {
            dao.updateCover(playlistId, song.cover, now())
        }
        return true
    }

    override suspend fun removeSong(playlistId: Long, song: Song) {
        dao.deleteSong(playlistId, song.platform.id, song.id)
    }

    /**
     * 换源：把歌单里的 [origin] 换成 [target]，保持原来的位置。
     *
     * 返回 false 表示这首歌不在该歌单里（调用方无需处理）。
     * 访客换成自己时（同平台同 ID）不做任何改动。
     */
    override suspend fun replaceSong(playlistId: Long, origin: Song, target: Song): Boolean {
        if (origin.platform == target.platform && origin.id == target.id) return false
        val position = dao.positionOf(playlistId, origin.platform.id, origin.id) ?: return false
        // 锚点指向最初那首：本行之前换过源就沿用旧锚点，否则锚点就是自己。
        val old = dao.findSong(playlistId, origin.platform.id, origin.id)
        val identities = old?.originIdentities().orEmpty().ifEmpty { setOf("${origin.platform.id}:${origin.id}") }
        // 目标歌已在同一歌单里时不能插第二次（主键冲突），只删掉旧的，身份并到目标那条上。
        // 目标是**并集**而不是覆盖：两首同名的在线歌换到同一个目标时会合并成一行，
        // 只留一个身份会让另一首在下次同步时被当成新增重新插回来。
        val duplicated = dao.contains(playlistId, target.platform.id, target.id) > 0
        dao.deleteSong(playlistId, origin.platform.id, origin.id)
        if (duplicated) {
            val existing = dao.findSong(playlistId, target.platform.id, target.id)
            val merged = LinkedHashSet(existing?.originIdentities().orEmpty()).apply { addAll(identities) }
            dao.setOriginKeys(
                playlistId = playlistId,
                platform = target.platform.id,
                songId = target.id,
                anchorPlatform = merged.first().substringBefore(':'),
                anchorSongId = merged.first().substringAfter(':'),
                originKeys = encodeOriginKeys(merged),
            )
        } else {
            val first = identities.first()
            dao.insertSong(
                target.toEntity(playlistId, position, now()).copy(
                    originPlatform = first.substringBefore(':'),
                    originSongId = first.substringAfter(':'),
                    originKeys = encodeOriginKeys(identities),
                ),
            )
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
    override suspend fun replaceSongs(playlistId: Long, pairs: List<Pair<Song, Song>>): Int {
        if (pairs.isEmpty()) return 0
        return dao.replaceSongs(
            playlistId = playlistId,
            replacements = pairs.map { (origin, target) -> origin.toKey() to target.toEntity(playlistId, 0, now()) },
            updatedAt = now(),
        )
    }

    override suspend fun renamePlaylist(playlistId: Long, name: String) {
        dao.renamePlaylist(playlistId, name, now())
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        dao.deletePlaylist(playlistId)
    }

    /**
     * 单个歌单的元信息（判断是否为导入歌单、拿同步参数）。
     *
     * 对外返回共享的 [LocalPlaylist] 而不是 Room 实体：接口在 commonMain，
     * 带 `@Entity` 注解的类型不能出现。
     *
     * 走 `findWithCount` 一次拿全（与 [observePlaylists] 同形状），
     * 与列表页的 `toLocalPlaylist()` 转换保持一行代码就能对照。
     */
    override suspend fun findPlaylist(playlistId: Long): LocalPlaylist? =
        dao.findWithCount(playlistId)?.toLocalPlaylist()

    /**
     * 导入在线歌单：新建一个本地歌单并把在线歌曲存进去。
     *
     * 同一平台同一在线歌单只导入一次，重复导入时返回已存在的歌单 ID 并追加缺的歌曲。
     * @return 本地歌单 ID。
     */
    override suspend fun importPlaylist(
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
                    // 全新导入的歌单不可能有「升级前换过源」的行，不必做锚点回填。
                    anchorsPorted = true,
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
     * 「本地有没有」不能只看 `平台:ID`：换源会把主键改掉（`kw:123` → `kg:456`），
     * 于是在线列表里的 `kw:123` 会被判成新增，歌单里出现一份换过源的、一份原平台的。
     * 因此匹配用**并集**：每行自己的键 ∪ 它的换源锚点键。
     *
     * 升级前的换源没有锚点。这种情况下第一次同步会跑一次内容比对（[SongMatcher.isSameSong]）
     * 把锚点回填，回填完置 `anchors_ported`，之后彻底走精确匹配、不再做模糊判断。
     *
     * @return 本次新增的歌曲数（不包含靠回填识别出的「同一首」）。
     */
    override suspend fun syncPlaylist(playlistId: Long, onlineSongs: List<Song>): Int {
        val rows = dao.songsOf(playlistId)
        val playlist = dao.find(playlistId)
        val onlineKeys = onlineSongs.mapTo(HashSet()) { "${it.platform.id}:${it.id}" }
        var missing = onlineSongs.filterNot { "${it.platform.id}:${it.id}" in keysOf(rows) }

        // 回填必须无条件跑一次（哪怕这次没有缺歌）：否则「本次没有新增」时不置位，
        // 以后第一次出现新增时才回填，那首新歌就可能被旧的换源行误认领。
        if (playlist != null && !playlist.anchorsPorted) {
            missing = portAnchors(playlistId, rows, onlineKeys, missing)
        }
        if (missing.isEmpty()) return 0
        insertSongs(playlistId, missing)
        return missing.size
    }

    /** 每行的有效身份：自己 + 全部换源锚点（没换过源时锚点集为空）。 */
    private fun keysOf(rows: List<PlaylistSongEntity>): Set<String> = rows.flatMap { row ->
        row.originIdentities() + "${row.platform}:${row.songId}"
    }.toSet()

    /**
     * 历史锚点回填：给升级前换过源的歌补上原始身份，只做一次。
     *
     * 不止看「缺的那几首」：本地某一行自己不在在线列表里（`kw:1` 换成了 `kg:901`），
     * 就说明它来自换源，要在在线列表里找它的原曲。这样即使本次同步没有新增，
     * 也能把历史换源的锚点补上。
     *
     * 匹配用严格门槛，且**一个本地行只能认领一首在线歌**，避免两首在线歌（同名不同版本）
     * 抢到同一行、互相覆盖锚点。
     */
    private suspend fun portAnchors(
        playlistId: Long,
        rows: List<PlaylistSongEntity>,
        onlineKeys: Set<String>,
        missing: List<Song>,
    ): List<Song> {
        // 本地有、在线没有的行：候选的「换源结果」，帮它找回原曲。
        // 已经有锚点的（新版本换源写下的）不需要回填，跳过——否则会拿它自己的原曲再覆盖一遍。
        // 手动加进歌单的歌也可能落在这里，理论上会和后来上线的一首同名歌混淆；
        // 这个判断只发生在回填这一次，代价可接受。
        val orphans = rows.filter {
            it.originIdentities().isEmpty() && "${it.platform}:${it.songId}" !in onlineKeys
        }
        // 在线有、本地没有的歌：既可能是新增，也可能是某个 orphan 的原曲。
        // 用「取走」而不是打标记，保证一首在线歌只会被认领一次。
        val candidates = missing.toMutableList()

        for (orphan in orphans) {
            val orphanSong = orphan.toSong() ?: continue
            val index = candidates.indexOfFirst { SongMatcher.isSameSong(it, orphanSong) }
            if (index < 0) continue
            val origin = candidates.removeAt(index)
            dao.setOriginKeys(
                playlistId = playlistId,
                platform = orphan.platform,
                songId = orphan.songId,
                anchorPlatform = origin.platform.id,
                anchorSongId = origin.id,
                originKeys = encodeOriginKeys(listOf("${origin.platform.id}:${origin.id}")),
            )
        }

        // 剩下的才是真正新增的歌。
        // 无论是否全部匹配上，都置位：模糊判断只允许发生一次，
        // 否则以后每次同步都会拿新入的歌去和旧的换源行凑。
        dao.markAnchorsPorted(playlistId, now())
        return candidates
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
