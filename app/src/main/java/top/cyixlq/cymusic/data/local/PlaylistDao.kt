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

    /** 同一平台同一在线歌单只能导入一次，用它拦住重复导入。 */
    @Query("SELECT * FROM playlist WHERE source_platform = :platform AND source_playlist_id = :playlistId LIMIT 1")
    suspend fun findBySource(platform: String, playlistId: String): PlaylistEntity?

    @Query("SELECT * FROM playlist_song WHERE playlist_id = :playlistId ORDER BY position ASC")
    fun observeSongs(playlistId: Long): Flow<List<PlaylistSongEntity>>

    @Query("SELECT * FROM playlist_song WHERE playlist_id = :playlistId")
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
