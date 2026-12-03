package top.cyixlq.cymusic.data

import com.google.gson.reflect.TypeToken
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 下载任务（共享 DTO）。
 *
 * 与 Android 侧的 Room 实体 `DownloadTaskEntity` **字段名逐一对齐**：
 * 界面（下载列表、本地页）直接读 `status` / `progress` / `mediaUri` / `error` 等字段，
 * 改名就得同步改 UI 与已有的 Roborazzi 用例；而阶段 6 的目标是把 UI 搬进 shared，
 * 不该在搬运的同时做字段重命名。
 *
 * 真正的实体留在 `:app`（带 `@Entity`/`@ColumnInfo`，阶段 7 才迁）；
 * `DownloadStore` 在读写数据库时做一次 `entity ↔ DTO` 转换。
 */
data class DownloadTask(
    /** 平台 id（`Platform.id`），与实体同名列一致。 */
    val platform: String,
    val songId: String,
    val quality: String,
    val songName: String,
    val artist: String,
    val album: String? = null,
    val cover: String? = null,
    val duration: Long = 0L,
    /** 见 [DownloadStatus]。 */
    val status: String = DownloadStatus.QUEUED,
    /** 0..100；未知时保持 0。 */
    val progress: Int = 0,
    val fileName: String = "",
    /** 完成后的 MediaStore uri；未完成时为空。 */
    val mediaUri: String? = null,
    val sizeBytes: Long = 0L,
    /**
     * 平台解析播放地址/歌词所需的附加字段（如 kg 的 `hash`），JSON 序列化的 Map。
     *
     * 下载完成后从列表播放时不再经过平台接口，但歌词仍要按 `hash` 拉取。
     */
    val extraJson: String? = null,
    /** 失败原因（可读文案），成功时为空。 */
    val error: String? = null,
    val createdAt: Long = 0L,
)

/**
 * 任务 → 公用歌曲实体；`cover` 等元数据在旧记录迁移后可能为空。
 *
 * 与 Android 侧原 `DownloadTaskEntity.toSong()` 的语义完全一致（含 `localUri` 只在
 * `DONE` 时给出这条规则，否则未完成的项会被当成可播放的本地文件）。
 */
fun DownloadTask.toSong(): Song = Song(
    platform = Platform.entries.firstOrNull { it.id == platform } ?: Platform.KW,
    id = songId,
    name = songName.ifBlank { "未知歌曲" },
    artist = artist.ifBlank { "未知艺术家" },
    album = album,
    duration = duration,
    cover = cover,
    availableQualities = Quality.entries.filter { it.id == quality },
    // 恢复平台附加字段，否则下载列表播放时歌词接口拿不到 hash 等参数。
    extra = extraJson.toExtraMap(),
    localUri = mediaUri?.takeIf { status == DownloadStatus.DONE },
)

/** 空串/非法 JSON 回退为空 Map，避免单条脏数据影响整个列表渲染。 */
private fun String?.toExtraMap(): Map<String, String> {
    if (isNullOrBlank()) return emptyMap()
    return runCatching {
        GsonUtil.getGson().fromJson<Map<String, String>>(
            this,
            object : TypeToken<Map<String, String>>() {}.type,
        )
    }.getOrDefault(emptyMap())
}
