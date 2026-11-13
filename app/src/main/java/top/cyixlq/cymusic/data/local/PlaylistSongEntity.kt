package top.cyixlq.cymusic.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity

@Entity(
    tableName = "playlist_song",
    primaryKeys = ["playlist_id", "platform", "song_id"],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlist_id"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
    ],
)
data class PlaylistSongEntity(
    @ColumnInfo(name = "playlist_id") val playlistId: Long,
    @ColumnInfo(name = "platform") val platform: String,
    @ColumnInfo(name = "song_id") val songId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "artist") val artist: String,
    @ColumnInfo(name = "album") val album: String?,
    @ColumnInfo(name = "duration_sec") val durationSec: Long?,
    @ColumnInfo(name = "cover_url") val coverUrl: String?,
    @ColumnInfo(name = "qualities") val qualities: String,
    @ColumnInfo(name = "extra_json") val extraJson: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "position") val position: Int,
    /**
     * 本地文件的播放地址（MediaStore `content://`），在线歌曲为 null。
     *
     * 没有这一列时，本地歌收藏进歌单后只剩元信息、播放不了；
     * 有了它歌单里的本地歌可以直读本地文件，不必再走音源插件。
     */
    @ColumnInfo(name = "local_uri") val localUri: String? = null,
)
