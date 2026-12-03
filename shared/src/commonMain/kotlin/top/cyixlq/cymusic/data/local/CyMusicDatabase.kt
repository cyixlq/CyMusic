package top.cyixlq.cymusic.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * 数据库定义。**跨平台**：实体、DAO、版本与迁移全部在 commonMain。
 *
 * 各端只负责给一个 `RoomDatabase.Builder`：
 * - Android：`Room.databaseBuilder(context, ...)`，走系统自带 SQLite；
 * - 桌面：`Room.databaseBuilder<CyMusicDatabase>(name)` + `BundledSQLiteDriver`。
 *
 * 迁移链放在这里而不是搭建器那边，保证两端用的是同一份升级路径——
 * 桌面端将来也要能读老库（用户把数据目录拷过去的情况）。
 */
@Database(
    entities = [
        PlaylistEntity::class,
        PlaylistSongEntity::class,
        DownloadTaskEntity::class,
        LocalSongEntity::class,
    ],
    version = CyMusicDatabase.VERSION,
    exportSchema = true,
)
abstract class CyMusicDatabase : RoomDatabase() {

    abstract fun playlistDao(): PlaylistDao

    abstract fun downloadTaskDao(): DownloadTaskDao

    abstract fun localSongDao(): LocalSongDao

    companion object {
        /** 数据库文件名。桌面端落在 `~/.cymusic/` 下，文件名与 Android 保持一致。 */
        const val NAME = "cymusic.db"

        const val VERSION = 9

        /** 全部迁移，按起始版本升序。两端共用。 */
        val ALL_MIGRATIONS = arrayOf(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
            MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
        )
    }
}
