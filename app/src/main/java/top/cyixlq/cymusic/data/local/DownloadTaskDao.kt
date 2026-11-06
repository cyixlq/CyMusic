package top.cyixlq.cymusic.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadTaskDao {

    @Query("SELECT * FROM download_task ORDER BY created_at DESC")
    fun observeAll(): Flow<List<DownloadTaskEntity>>

    @Query("SELECT * FROM download_task WHERE platform = :platform AND song_id = :songId")
    fun observeBySong(platform: String, songId: String): Flow<List<DownloadTaskEntity>>

    @Query(
        "SELECT * FROM download_task WHERE platform = :platform AND song_id = :songId AND quality = :quality",
    )
    suspend fun find(platform: String, songId: String, quality: String): DownloadTaskEntity?

    @Query(
        "SELECT EXISTS(SELECT 1 FROM download_task WHERE platform = :platform AND song_id = :songId " +
            "AND quality = :quality AND status = 'done')",
    )
    suspend fun existsDone(platform: String, songId: String, quality: String): Boolean

    /** 某首歌是否有任一音质下载完成。 */
    @Query(
        "SELECT EXISTS(SELECT 1 FROM download_task WHERE platform = :platform AND song_id = :songId " +
            "AND status = 'done')",
    )
    suspend fun existsAnyDone(platform: String, songId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: DownloadTaskEntity)

    @Query(
        "UPDATE download_task SET status = :status, progress = :progress, error = :error " +
            "WHERE platform = :platform AND song_id = :songId AND quality = :quality",
    )
    suspend fun updateProgress(
        platform: String,
        songId: String,
        quality: String,
        status: String,
        progress: Int,
        error: String?,
    )

    @Query(
        "DELETE FROM download_task WHERE platform = :platform AND song_id = :songId AND quality = :quality",
    )
    suspend fun delete(platform: String, songId: String, quality: String)

    @Query("DELETE FROM download_task WHERE platform = :platform AND song_id = :songId")
    suspend fun deleteBySong(platform: String, songId: String)
}
