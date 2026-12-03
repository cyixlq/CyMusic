package top.cyixlq.cymusic.data.local

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * v8 → v9：`playlist_song` 增加 `origin_keys`（换源身份全集）。
 *
 * v8 的锚点只有 `origin_platform` / `origin_song_id` 一对列，因此一行只能记住**一首**
 * 原始歌。在线歌单自己就可能重复收录（真机上 QQ 音乐歌单里有两首同名的《外婆》），
 * 批量换源把这两行换到同一个目标后会合并成一行，第二首的原始身份直接丢失——
 * 下次同步它被当成「本地没有」，又插回来一首。
 *
 * 新列存全部身份（`平台:ID` 换行分隔）。老数据的单锚点原样保留，
 * 读取时与全集取并集（见 `originIdentities`），不需要搬迁。
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `playlist_song` ADD COLUMN `origin_keys` TEXT")
        // 老数据的单锚点补进全集，让「一行多身份」在升级后立即可用；
        // 没有锚点的行（没换过源）保持 NULL。
        connection.execSQL(
            "UPDATE `playlist_song` SET `origin_keys` = `origin_platform` || ':' || `origin_song_id` " +
                "WHERE `origin_platform` IS NOT NULL AND `origin_song_id` IS NOT NULL",
        )
    }
}
