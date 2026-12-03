package top.cyixlq.cymusic.data.local

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase

/**
 * Android 端的数据库入口。
 *
 * 实体、DAO、迁移都在 `:shared` 的 commonMain，这里只负责把它们装进一个
 * 基于系统 SQLite 的实例——Android 上用 `Room.databaseBuilder(context, ...)`
 * 即可，不需要 `BundledSQLiteDriver`（系统自带的那份更省包体）。
 */
object AndroidDatabase {

    @Volatile
    private var instance: CyMusicDatabase? = null

    fun get(context: Context): CyMusicDatabase =
        instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                CyMusicDatabase::class.java,
                CyMusicDatabase.NAME,
            )
                .addMigrations(*CyMusicDatabase.ALL_MIGRATIONS)
                .build()
                .also { instance = it }
        }
}
