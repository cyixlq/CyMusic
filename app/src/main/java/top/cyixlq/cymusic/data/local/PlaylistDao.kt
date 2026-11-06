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

    @Query("SELECT * FROM playlist_song WHERE playlist_id = :playlistId ORDER BY position ASC")
    fun observeSongs(playlistId: Long): Flow<List<PlaylistSongEntity>>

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

    @Query("UPDATE playlist SET name = :name, updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun renamePlaylist(playlistId: Long, name: String, updatedAt: Long)

    @Query("UPDATE playlist SET cover_url = :coverUrl, updated_at = :updatedAt WHERE id = :playlistId")
    suspend fun updateCover(playlistId: Long, coverUrl: String?, updatedAt: Long)

    @Query("DELETE FROM playlist_song WHERE playlist_id = :playlistId AND platform = :platform AND song_id = :songId")
    suspend fun deleteSong(playlistId: Long, platform: String, songId: String)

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
