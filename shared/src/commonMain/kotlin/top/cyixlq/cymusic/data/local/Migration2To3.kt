package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v2 → v3：`download_record` 升级为 `download_task`（下载管理）。
 *
 * 旧表只存已完成项，无法表达排队、下载中进度与失败原因。
 * 新表补齐状态、进度、失败原因与歌曲元数据；
 * 旧记录全部视为已完成（`status='done'`、`progress=100`），不丢任何已下载条目。
 *
 * 歌曲名/歌手在旧表里没有，迁移时留空——下载列表会回填：
 * 若为空则显示“未知歌曲”，重新下载同音质会覆盖为完整信息。
 */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `download_task` (
                `platform` TEXT NOT NULL,
                `song_id` TEXT NOT NULL,
                `quality` TEXT NOT NULL,
                `song_name` TEXT NOT NULL,
                `artist` TEXT NOT NULL,
                `album` TEXT,
                `cover` TEXT,
                `duration` INTEGER NOT NULL,
                `status` TEXT NOT NULL,
                `progress` INTEGER NOT NULL,
                `file_name` TEXT NOT NULL,
                `media_uri` TEXT,
                `size_bytes` INTEGER NOT NULL,
                `error` TEXT,
                `created_at` INTEGER NOT NULL,
                PRIMARY KEY(`platform`, `song_id`, `quality`)
            )
            """.trimIndent(),
        )
        // 旧记录一律视为已完成；歌名/歌手留空，由调用方决定显示方式。
        connection.execSQL(
            """
            INSERT OR REPLACE INTO `download_task`
                (`platform`, `song_id`, `quality`, `song_name`, `artist`, `album`, `cover`,
                 `duration`, `status`, `progress`, `file_name`, `media_uri`, `size_bytes`, `error`, `created_at`)
            SELECT `platform`, `song_id`, `quality`, '', '', NULL, NULL,
                   0, 'done', 100, `file_name`, `media_uri`, `size_bytes`, NULL, `created_at`
            FROM `download_record`
            """.trimIndent(),
        )
        connection.execSQL("DROP TABLE IF EXISTS `download_record`")
    }
}
