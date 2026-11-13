package top.cyixlq.cymusic.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity

/**
 * 本地音乐（v5 新增）。
 *
 * 扫描结果落库，界面只读这张表：进程重启不再重新扫一遍媒体库，
 * 只有用户主动点「扫描歌曲」才刷新。扫描时已把文件内嵌标签（歌名/歌手/专辑/封面）
 * 合并进来，因此列表展示不依赖 MediaStore 的索引质量。
 *
 * 主键用 MediaStore 的音频 ID：同一首歌重复扫描是覆盖而不是新增；
 * 文件被移出媒体库后，下次扫描会因没有对应条目而被清掉。
 */
@Entity(tableName = "local_song", primaryKeys = ["song_id"])
data class LocalSongEntity(
    @ColumnInfo(name = "song_id") val songId: String,
    @ColumnInfo(name = "name") val name: String,
    @ColumnInfo(name = "artist") val artist: String,
    @ColumnInfo(name = "album") val album: String?,
    @ColumnInfo(name = "duration") val duration: Long = 0L,
    /** 封面：优先是内嵌封面落盘后的 `file://`，否则是媒体库专辑封面。 */
    @ColumnInfo(name = "cover") val cover: String? = null,
    /** 播放地址（MediaStore 的 `content://`）。 */
    @ColumnInfo(name = "local_uri") val localUri: String,
    @ColumnInfo(name = "scanned_at") val scannedAt: Long = 0L,
)
