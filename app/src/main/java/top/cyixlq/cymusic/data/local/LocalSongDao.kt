package top.cyixlq.cymusic.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface LocalSongDao {

    @Query("SELECT * FROM local_song ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<LocalSongEntity>>

    @Query("SELECT COUNT(*) FROM local_song")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(songs: List<LocalSongEntity>)

    @Query("DELETE FROM local_song")
    suspend fun deleteAll()

    @Query("DELETE FROM local_song WHERE song_id = :songId")
    suspend fun delete(songId: String)

    /**
     * 用一次扫描的完整结果替换整张表。
     *
     * 整表替换而不是增量合并：媒体库里删掉/移走的文件不该继续留在本地列表里，
     * 增量合并识别不出「消失」这种情况。
     */
    @Transaction
    suspend fun replaceAll(songs: List<LocalSongEntity>) {
        deleteAll()
        if (songs.isNotEmpty()) upsertAll(songs)
    }
}
