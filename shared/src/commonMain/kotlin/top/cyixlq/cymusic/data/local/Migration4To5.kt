package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v4 → v5：新增 `local_song` 表（本地音乐落库）。
 *
 * 老版本不存本地扫描结果，因此新表初始为空；用户首次进本地页或点「扫描歌曲」时填充。
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `local_song` (
                `song_id` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT,
                `duration` INTEGER NOT NULL,
                `cover` TEXT,
                `local_uri` TEXT NOT NULL,
                `scanned_at` INTEGER NOT NULL,
                PRIMARY KEY(`song_id`)
            )
            """.trimIndent(),
        )
    }
}
