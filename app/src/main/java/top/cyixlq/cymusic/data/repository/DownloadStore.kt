package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import top.cyixlq.cymusic.data.DownloadStoreApi
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskDao
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 下载管理存储（v3 起为 `download_task`）。
 *
 * 阶段 6 起实现共享接口 [DownloadStoreApi]：对外一律收发 [DownloadTask]，
 * 只在读写数据库的边界上做 `entity ↔ DTO` 转换。实体本身仍留在 `:app`（带 Room 注解），
 * 阶段 7 才处理。
 *
 * 下载列表与其它歌曲列表同构：可由 [DownloadTask.toSong] 转成公用实体直接渲染与播放，
 * 播放地址用 `media_uri`（本地），不需要再经过插件解析。
 */
class DownloadStore(private val dao: DownloadTaskDao) : DownloadStoreApi {

    override fun observeAll(): Flow<List<DownloadTask>> =
        dao.observeAll().map { rows -> rows.map { it.toTask() } }

    override fun observeBySong(song: Song): Flow<List<DownloadTask>> =
        dao.observeBySong(song.platform.id, song.id).map { rows -> rows.map { it.toTask() } }

    override suspend fun find(song: Song, quality: Quality): DownloadTask? =
        dao.find(song.platform.id, song.id, quality.id)?.toTask()

    override suspend fun isDownloaded(song: Song, quality: Quality): Boolean =
        dao.existsDone(song.platform.id, song.id, quality.id)

    override suspend fun isDownloadedAnyQuality(song: Song): Boolean =
        dao.existsAnyDone(song.platform.id, song.id)

    /** 入队：覆盖同键的旧任务（重新下载同一音质时重置进度）。 */
    override suspend fun enqueue(song: Song, quality: Quality, fileName: String, createdAt: Long) {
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

    override suspend fun updateProgress(
        song: Song,
        quality: Quality,
        status: String,
        progress: Int,
        error: String?,
    ) {
        dao.updateProgress(song.platform.id, song.id, quality.id, status, progress, error)
    }

    override suspend fun complete(song: Song, quality: Quality, mediaUri: String, sizeBytes: Long) {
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

    override suspend fun fail(song: Song, quality: Quality, reason: String) {
        dao.updateProgress(song.platform.id, song.id, quality.id, DownloadStatus.FAILED, 0, reason)
    }

    override suspend fun delete(song: Song, quality: Quality) = dao.delete(song.platform.id, song.id, quality.id)

    override suspend fun deleteBySong(song: Song) = dao.deleteBySong(song.platform.id, song.id)
}

/**
 * 实体 → 共享 DTO。
 *
 * 字段逐个搬运而不是用 Gson 反射：转换是热路径（每次列表刷新都要跑），
 * 反射序列化既慢又会被 R8 改名影响。
 */
internal fun DownloadTaskEntity.toTask(): DownloadTask = DownloadTask(
    platform = platform,
    songId = songId,
    quality = quality,
    songName = songName,
    artist = artist,
    album = album,
    cover = cover,
    duration = duration,
    status = status,
    progress = progress,
    fileName = fileName,
    mediaUri = mediaUri,
    sizeBytes = sizeBytes,
    extraJson = extraJson,
    error = error,
    createdAt = createdAt,
)
