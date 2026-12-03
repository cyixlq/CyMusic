package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v3 → v4：`download_task` 增加 `extra` 列。
 *
 * 下载列表播放本地文件时不经过平台接口，但歌词接口仍依赖平台附加字段
 * （kg 的 `hash` 等）。旧记录的 `extra` 留空，重新下载同音质即可补齐；
 * 留空只影响歌词与二次解析，不影响本地播放。
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `download_task` ADD COLUMN `extra` TEXT")
    }
}
