package top.cyixlq.cymusic.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {

    @Query(
        "SELECT playlist.*, (SELECT COUNT(*) FROM playlist_song WHERE playlist_id = playlist.id) AS song_count " +
            "FROM playlist ORDER BY updated_at DESC",
    )
    fun observePlaylists(): Flow<List<PlaylistWithCount>>

    @Query("SELECT * FROM playlist WHERE id = :playlistId")
    fun observePlaylist(playlistId: Long): Flow<PlaylistEntity?>

    @Query("SELECT * FROM playlist WHERE id = :playlistId")
    suspend fun find(playlistId: Long): PlaylistEntity?

    /** 与 [observePlaylists] 同形状的单条读取：仓储对外只给共享 `LocalPlaylist`，歌曲数要一起带上。 */
    @Query(
        "SELECT playlist.*, (SELECT COUNT(*) FROM playlist_song WHERE playlist_id = playlist.id) AS song_count " +
            "FROM playlist WHERE id = :playlistId",
    )
    suspend fun findWithCount(playlistId: Long): PlaylistWithCount?

    /** 同一平台同一在线歌单只能导入一次，用它拦住重复导入。 */
    @Query("SELECT * FROM playlist WHERE source_platform = :platform AND source_playlist_id = :playlistId LIMIT 1")
    suspend fun findBySource(platform: String, playlistId: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_song WHERE playlist_id = :playlistId ORDER BY position ASC")
    fun observeSongs(playlistId: Long): Flow<List<PlaylistSongEntity>>

    /**
     * 按位置升序读整张歌单。
     *
     * 必须显式 ORDER BY：不指定时 SQLite 按内部存储顺序返回，看起来「差不多是插入顺序」，
     * 但整表重写（批量换源）之后那些位置就全乱了，界面会显示成完全不同的排法。
     */
    @Query("SELECT * FROM playlist_song WHERE playlist_id = :playlistId ORDER BY position ASC")
    suspend fun songsOf(playlistId: Long): List<PlaylistSongEntity>

    @Query("SELECT playlist_id FROM playlist_song WHERE platform = :platform AND song_id = :songId")
    fun observeMembership(platform: String, songId: String): Flow<List<Long>>

    @Query("SELECT COUNT(*) FROM playlist_song WHERE playlist_id = :playlistId")
    suspend fun songCount(playlistId: Long): Int

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_song WHERE playlist_id = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int

    @Insert
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSong(song: PlaylistSongEntity): Long

    @Query("UPDATE playlist SET source_platform = :platform, source_playlist_id = :sourceId, updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun setSource(playlistId: Long, platform: String?, sourceId: String?, updatedAt: Long)

    @Query("UPDATE playlist SET name = :name, updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, updatedAt: Long)

    @Query("UPDATE playlist SET updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun touch(playlistId: Long, updatedAt: Long)

    @Query("UPDATE playlist SET cover_url = :coverUrl, updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun updateCover(playlistId: Long, coverUrl: String?, updatedAt: Long)

    @Query("DELETE FROM playlist_song WHERE playlist_id = :playlistId AND platform = :platform AND song_id = :songId")
    suspend fun deleteSong(playlistId: Long, platform: String, songId: String)

    /** 换源用：取这首歌在歌单里的位置，替换后要占回原位。 */
    @Query("SELECT position FROM playlist_song WHERE playlist_id = :playlistId AND platform = :platform AND song_id = :songId")
    suspend fun positionOf(playlistId: Long, platform: String, songId: String): Int?

    /** 换源用：同一首歌是否已在歌单里（换成别的平台后可能与本地的另一条重合）。 */
    @Query("SELECT COUNT(*) FROM playlist_song WHERE playlist_id = :playlistId AND platform = :platform AND song_id = :songId")
    suspend fun contains(playlistId: Long, platform: String, songId: String): Int

    /**
     * 批量换源：在**一个事务**里把多首换掉，全部保持原位置。
     *
     * 做法是「整表重写」而不是逐条 update：换源会改变 platform/song_id（即主键的一部分），
     * 逐条 update 既要先删后插、又要处理目标已存在的情况，容易在中途留下半截状态。
     * 这里先把当前歌单读进内存、按 [replacements] 重排，再整表删掉写回：
     * - 界面只会观察到一次变更，不会闪出「换了一半」的列表；
     * - 位置由重排后的顺序决定，天然保持原位置；
     * - 目标歌已在歌单里时合并成一条（与单条换源语义一致）。
     *
     * [replacements] 的 key 是原歌的 `平台:ID`，value 是换过去后的实体（position 会被覆盖）。
     * @return 实际替换成功的首数。
     */
    @Transaction
    suspend fun replaceSongs(
        playlistId: Long,
        replacements: List<Pair<String, PlaylistSongEntity>>,
        updatedAt: Long,
    ): Int {
        if (replacements.isEmpty()) return 0
        val byOrigin = replacements.toMap()
        val current = songsOf(playlistId)
        if (current.isEmpty()) return 0

        // 目标键集合：换完之后哪些歌已经在列表里，用来去掉重复项。
        val pendingTargets = replacements.map { it.second }
            .map { "${it.platform}:${it.songId}" }
            .toSet()

        // 每首歌换完之后应该带的身份：始终指向**最初那些**。
        // 多次换源时不能让身份跟着目标走，否则第二次换源后同步又对不上了。
        // 用集合并集而不是单值：两首同名在线歌换到同一个目标会合并成一行，
        // 只留一个身份会让另一首在下次同步时被当成新增插回来（真机上《外婆》就是这么回来的）。
        val identities = HashMap<String, LinkedHashSet<String>>()
        for (song in current) {
            val target = byOrigin["${song.platform}:${song.songId}"] ?: continue
            val targetKey = "${target.platform}:${target.songId}"
            val inherited = identities.getOrPut(targetKey) { LinkedHashSet() }
            inherited += song.originIdentities().ifEmpty { setOf("${song.platform}:${song.songId}") }
        }

        val rebuilt = ArrayList<PlaylistSongEntity>(current.size)
        val seen = HashSet<String>()
        var replaced = 0
        for (song in current) {
            val key = "${song.platform}:${song.songId}"
            val target = byOrigin[key]
            if (target == null) {
                // 未被替换的歌原样保留，但若它就是某次换源的目标且已经落位，则去重。
                if (key in pendingTargets && seen.contains(key)) continue
                if (seen.add(key)) rebuilt += song
                continue
            }
            replaced++
            val targetKey = "${target.platform}:${target.songId}"
            if (!seen.add(targetKey)) continue
            rebuilt += target.copy(position = song.position, addedAt = song.addedAt)
        }

        // 身份统一在这一步贴上去：换过去的歌如果因为去重被合并，
        // 最后留下的那一条（可能是原本就在歌单里的同目标歌）也要承接全部身份。
        val applied = rebuilt.map { entity ->
            val targetKey = "${entity.platform}:${entity.songId}"
            val inherited = identities[targetKey] ?: return@map entity
            // 留下的那条本身也可能带身份（它就是之前换过源的），一并并起来。
            entity.withOriginIdentities(inherited + entity.originIdentities())
        }

        deleteSongsOf(playlistId)
        applied.forEachIndexed { index, entity ->
            insertSong(entity.copy(playlistId = playlistId, position = index))
        }
        touch(playlistId, updatedAt)
        return replaced
    }

    /** 按主键读单条，换源时要拿旧行的锚点继承到新行上。 */
    @Query("SELECT * FROM playlist_song WHERE playlist_id = :playlistId AND platform = :platform AND song_id = :songId")
    suspend fun findSong(playlistId: Long, platform: String, songId: String): PlaylistSongEntity?

    /**
     * 给某一行写回换源身份：单条换源的目标已存在、或同步回填历史锚点时使用。
     *
     * 三个列一起写：`origin_platform`/`origin_song_id` 是第一个身份（便于阅读），
     * `origin_keys` 是全集（`平台:ID` 换行分隔）。只改前两列会让一行只能记一首原曲，
     * 两首同名歌合并成一行后另一首的身份会丢，同步时又插回来。
     */
    @Query(
        "UPDATE playlist_song SET origin_platform = :anchorPlatform, origin_song_id = :anchorSongId, " +
            "origin_keys = :originKeys " +
            "WHERE playlist_id = :playlistId AND platform = :platform AND song_id = :songId",
    )
    suspend fun setOriginKeys(
        playlistId: Long,
        platform: String,
        songId: String,
        anchorPlatform: String,
        anchorSongId: String,
        originKeys: String,
    )

    /** 单锚点快捷方式：等价于只含一个身份的全集。 */
    suspend fun setAnchor(
        playlistId: Long,
        platform: String,
        songId: String,
        originPlatform: String,
        originSongId: String,
    ) {
        setOriginKeys(playlistId, platform, songId, originPlatform, originSongId, "$originPlatform:$originSongId")
    }

    /** 历史锚点回填完成标记：回填只做一次，之后同步只走精确匹配。 */
    @Query("UPDATE playlist SET anchors_ported = 1, updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun markAnchorsPorted(playlistId: Long, updatedAt: Long)

    @Query("DELETE FROM playlist_song WHERE playlist_id = :playlistId")
    suspend fun deleteSongsOf(playlistId: Long)

    @Query("DELETE FROM playlist WHERE id = :playlistId")
    suspend fun deletePlaylistRow(playlistId: Long)

    @Transaction
    suspend fun deletePlaylist(playlistId: Long) {
        deleteSongsOf(playlistId)
        deletePlaylistRow(playlistId)
    }
}
