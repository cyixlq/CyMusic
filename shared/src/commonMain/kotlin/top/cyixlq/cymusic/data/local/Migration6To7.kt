package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v6 → v7：`playlist` 增加来源平台与在线歌单 ID。
 *
 * 用于「导入歌单」：导入后要能从原平台重新拉列表做增量同步，
 * 也要能在列表项上标注来源。手动新建的歌单两列为空，行为不变。
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `playlist` ADD COLUMN `source_platform` TEXT")
        connection.execSQL("ALTER TABLE `playlist` ADD COLUMN `source_playlist_id` TEXT")
    }
}
