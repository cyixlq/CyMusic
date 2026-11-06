package top.cyixlq.cymusic.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity

/** 下载任务状态。 */
object DownloadStatus {
    const val QUEUED = "queued"
    const val RUNNING = "running"
    const val DONE = "done"
    const val FAILED = "failed"
}

/**
 * 下载任务（v3 起唯一来源，替代 v2 的 `download_record` 只存已完成项）。
 *
 * 主键与旧表一致（平台 + 歌曲 + 音质），因此迁移可以直接沿用。
 * 歌曲元数据（名称/歌手/封面/时长）随任务一起落库，
 * 使下载列表无需重新请求即可渲染，也便于播放时构造 [top.cyixlq.cymusic.model.bean.Song]。
 */
@Entity(
    tableName = "download_task",
    primaryKeys = ["platform", "song_id", "quality"],
)
data class DownloadTaskEntity(
    @ColumnInfo(name = "platform") val platform: String,
    @ColumnInfo(name = "song_id") val songId: String,
    @ColumnInfo(name = "quality") val quality: String,
    @ColumnInfo(name = "song_name") val songName: String,
    @ColumnInfo(name = "artist") val artist: String,
    @ColumnInfo(name = "album") val album: String? = null,
    @ColumnInfo(name = "cover") val cover: String? = null,
    @ColumnInfo(name = "duration") val duration: Long = 0L,
    /** 见 [DownloadStatus]。 */
    @ColumnInfo(name = "status") val status: String = DownloadStatus.QUEUED,
    /** 0..100；未知时保持 0。 */
    @ColumnInfo(name = "progress") val progress: Int = 0,
    @ColumnInfo(name = "file_name") val fileName: String = "",
    /** 完成后的 MediaStore uri；未完成时为空。 */
    @ColumnInfo(name = "media_uri") val mediaUri: String? = null,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long = 0L,
    /**
     * 平台解析播放地址/歌词所需的附加字段（如 kg 的 `hash`），JSON 序列化的 Map。
     *
     * 下载完成后从列表播放时不再经过平台接口，但歌词仍要按 `hash` 拉取；
     * 缺了它 kg 等平台的歌词会直接返回 null。
     */
    @ColumnInfo(name = "extra") val extraJson: String? = null,
    /** 失败原因（可读文案），成功时为空。 */
    @ColumnInfo(name = "error") val error: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long = 0L,
)
