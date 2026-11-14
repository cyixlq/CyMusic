package top.cyixlq.cymusic.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        DownloadTaskEntity::class,
        LocalSongEntity::class,
    ],
    version = 9,
    exportSchema = true,
)
abstract class CyMusicDatabase : RoomDatabase() {

    abstract fun playlistDao(): PlaylistDao

    abstract fun downloadTaskDao(): DownloadTaskDao

    abstract fun localSongDao(): LocalSongDao

    companion object {
        private const val DATABASE_NAME = "cymusic.db"

        @Volatile
        private var instance: CyMusicDatabase? = null

        fun get(context: Context): CyMusicDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, CyMusicDatabase::class.java, DATABASE_NAME)
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                        MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                    )
                    .build()
                    .also { instance = it }
            }
    }
}
