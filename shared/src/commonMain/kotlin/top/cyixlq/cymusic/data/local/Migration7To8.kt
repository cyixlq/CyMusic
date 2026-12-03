package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v7 → v8：`playlist_song` 增加换源锚点，`playlist` 增加「锚点已回填」标记。
 *
 * 换源会改写 `(platform, song_id)`（也就是主键），于是导入歌单同步时
 * 在线列表里的原曲与本地对不上，全部被判成新增重新插一遍。
 * 这里给每次换源保留一份原始身份，同步时用「自己的键 ∪ 锚点键」做精确匹配。
 *
 * 老数据的锚点为空（之前换过源的歌补不上，那批由第一次同步时的内容比对兜底，
 * 见 `LibraryRepository.syncPlaylist`），因此 `anchors_ported` 默认 0。
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `playlist_song` ADD COLUMN `origin_platform` TEXT")
        connection.execSQL("ALTER TABLE `playlist_song` ADD COLUMN `origin_song_id` TEXT")
        connection.execSQL("ALTER TABLE `playlist` ADD COLUMN `anchors_ported` INTEGER NOT NULL DEFAULT 0")
    }
}
