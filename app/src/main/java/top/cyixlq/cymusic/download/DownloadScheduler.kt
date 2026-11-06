package top.cyixlq.cymusic.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.repository.toSong
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.GsonUtil
import java.util.concurrent.TimeUnit

/** 下载调度入口（技术方案 9.1：唯一键为 `(platform, songId, quality)`）。 */
object DownloadScheduler {

    /**
     * 入队一首歌。[allowDowngrade] 为真时按“优先音质 → 更低音质”降级（批量下载）。
     *
     * 入队前先落库一条 `queued` 任务，使下载管理页立即出现该项；
     * Worker 启动后把状态推进到 `running` 并写进度。
     */
    suspend fun enqueue(
        context: Context,
        song: Song,
        quality: Quality,
        allowDowngrade: Boolean = false,
    ) {
        val store = AppContainer.download()
        val fileName = DownloadFileNames.fileName(song, quality)
        store.enqueue(song, quality, fileName, System.currentTimeMillis())
        store.updateProgress(song, quality, DownloadStatus.QUEUED, 0)
        enqueueWork(context, song, quality, allowDowngrade)
    }

    /** 重试一个失败任务：按存档记录重建 [Song] 后重新入队。 */
    suspend fun retry(context: Context, task: top.cyixlq.cymusic.data.local.DownloadTaskEntity) {
        val quality = Quality.entries.firstOrNull { it.id == task.quality } ?: return
        enqueue(context, task.toSong(), quality, allowDowngrade = false)
    }

    private fun enqueueWork(context: Context, song: Song, quality: Quality, allowDowngrade: Boolean) {
        val data = workDataOf(
            DownloadWorker.KEY_PLATFORM to song.platform.id,
            DownloadWorker.KEY_SONG_ID to song.id,
            DownloadWorker.KEY_QUALITY to quality.id,
            DownloadWorker.KEY_SONG to GsonUtil.toJson(song),
            DownloadWorker.KEY_ALLOW_DOWNGRADE to allowDowngrade,
        )
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(data)
            // 排队等待联网，避免离线时任务停在“排队中”却无人推进。
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            // 指数退避有上限，避免重试间隔越拉越长。
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            workName(song.platform.id, song.id, quality.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /**
     * 该任务在 WorkManager 里是否还活着（排队或运行）。
     *
     * 进程被杀、任务被系统丢弃后查不到任何 WorkInfo，此时数据库里的 `queued/running`
     * 记录再也不会被推进，需要由界面侧标记为超时失败。
     */
    suspend fun isWorkAlive(context: Context, task: top.cyixlq.cymusic.data.local.DownloadTaskEntity): Boolean {
        val name = workName(task.platform, task.songId, task.quality)
        return runCatching {
            val infos = WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()
            infos.orEmpty().any { info ->
                info.state == WorkInfo.State.ENQUEUED ||
                    info.state == WorkInfo.State.RUNNING ||
                    info.state == WorkInfo.State.BLOCKED
            }
        }.getOrDefault(false)
    }

    /** WorkManager 唯一任务名；`REPLACE` 允许对同一键重新下载。 */
    fun workName(platform: String, songId: String, quality: String): String =
        "download_${platform}_${songId}_$quality"
}
