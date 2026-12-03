package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v1 → v2：新增 `download_record` 表（M6 下载记录）。
 *
 * 只做加表，不改动既有表结构，因此用户已有的自建歌单数据完整保留。
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `download_record` (
                `platform` TEXT NOT NULL,
                `song_id` TEXT NOT NULL,
                `quality` TEXT NOT NULL,
                `file_name` TEXT NOT NULL,
                `media_uri` TEXT NOT NULL,
                `size_bytes` INTEGER NOT NULL,
                `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`platform`, `song_id`, `quality`)
            )
            """.trimIndent(),
        )
    }
}
