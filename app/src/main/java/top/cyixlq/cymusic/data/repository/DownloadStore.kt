package top.cyixlq.cymusic.data.repository

import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.Flow
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskDao
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 下载管理存储（v3 起为 `download_task`）。
 *
 * 下载列表与其它歌曲列表同构：可由 [DownloadTaskEntity.toSong] 转成公用实体直接渲染与播放，
 * 播放地址用 `media_uri`（本地），不需要再经过插件解析。
 */
class DownloadStore(private val dao: DownloadTaskDao) {

    fun observeAll(): Flow<List<DownloadTaskEntity>> = dao.observeAll()

    fun observeBySong(song: Song): Flow<List<DownloadTaskEntity>> =
        dao.observeBySong(song.platform.id, song.id)

    suspend fun find(song: Song, quality: Quality): DownloadTaskEntity? =
        dao.find(song.platform.id, song.id, quality.id)

    suspend fun isDownloaded(song: Song, quality: Quality): Boolean =
        dao.existsDone(song.platform.id, song.id, quality.id)

    suspend fun isDownloadedAnyQuality(song: Song): Boolean =
        dao.existsAnyDone(song.platform.id, song.id)

    /** 入队：覆盖同键的旧任务（重新下载同一音质时重置进度）。 */
    suspend fun enqueue(song: Song, quality: Quality, fileName: String, createdAt: Long) {
        dao.upsert(
            DownloadTaskEntity(
                platform = song.platform.id,
                songId = song.id,
                quality = quality.id,
                songName = song.name,
                artist = song.artist,
                album = song.album,
                cover = song.cover,
                duration = song.duration,
                status = DownloadStatus.QUEUED,
                progress = 0,
                fileName = fileName,
                createdAt = createdAt,
                // 歌词接口依赖平台附加字段（如 kg 的 hash），必须随任务一起落库。
                extraJson = GsonUtil.toJson(song.extra),
            ),
        )
    }

    suspend fun updateProgress(song: Song, quality: Quality, status: String, progress: Int, error: String? = null) {
        dao.updateProgress(song.platform.id, song.id, quality.id, status, progress, error)
    }

    suspend fun complete(song: Song, quality: Quality, mediaUri: String, sizeBytes: Long) {
        val existing = dao.find(song.platform.id, song.id, quality.id) ?: return
        dao.upsert(
            existing.copy(
                status = DownloadStatus.DONE,
                progress = 100,
                mediaUri = mediaUri,
                sizeBytes = sizeBytes,
                error = null,
            ),
        )
    }

    suspend fun fail(song: Song, quality: Quality, reason: String) {
        dao.updateProgress(song.platform.id, song.id, quality.id, DownloadStatus.FAILED, 0, reason)
    }

    suspend fun delete(song: Song, quality: Quality) = dao.delete(song.platform.id, song.id, quality.id)

    suspend fun deleteBySong(song: Song) = dao.deleteBySong(song.platform.id, song.id)
}

/** 任务 → 公用歌曲实体；`cover` 等元数据在旧记录迁移后可能为空。 */
fun DownloadTaskEntity.toSong(): Song = Song(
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
