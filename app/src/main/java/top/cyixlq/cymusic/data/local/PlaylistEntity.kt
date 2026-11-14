package top.cyixlq.cymusic.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "playlist")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "cover_url") val coverUrl: String?,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    /**
     * 导入歌单的来源平台（`Platform.id`），手动新建的为 null。
     *
     * 有值时这个歌单是「在线歌单的本地副本」：详情页多出「同步歌单」，
     * 列表项也要显示平台标识。
     */
    @ColumnInfo(name = "source_platform") val sourcePlatform: String? = null,
    /** 来源平台上的歌单 ID，同步时用它重新拉取在线列表。 */
    @ColumnInfo(name = "source_playlist_id") val sourcePlaylistId: String? = null,
    /**
     * 是否已完成「历史换源记录回填」（0 = 未做，1 = 已做）。
     *
     * 换源锚点（`PlaylistSongEntity.origin*`）是后加的：升级前换过源的歌没有锚点，
     * 光靠精确匹配仍然会被同步判成新增。所以第一次同步时跑一次内容比对把锚点补上，
     * 补完就置 1，之后彻底走精确匹配，不再做模糊判断。
     */
    @ColumnInfo(name = "anchors_ported", defaultValue = "0") val anchorsPorted: Boolean = false,
)
