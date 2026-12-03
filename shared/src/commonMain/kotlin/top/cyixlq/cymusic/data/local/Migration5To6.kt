package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v5 → v6：`playlist_song` 增加 `local_uri` 列。
 *
 * 本地歌收藏进歌单后要能直接播放，必须连同本地文件地址一起存；
 * 旧记录的该列为空（老版本不允许收藏本地歌，因此不影响已有数据）。
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `playlist_song` ADD COLUMN `local_uri` TEXT")
    }
}
