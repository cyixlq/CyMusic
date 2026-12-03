package top.cyixlq.cymusic.ui.platform

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.DownloadTask
import top.cyixlq.cymusic.download.DownloadFileRemover
import top.cyixlq.cymusic.download.DownloadScheduler
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.DownloadPlatform

/** 下载调度的 Android 实现：WorkManager 入队 + 本地文件删除。 */
class AndroidDownloadPlatform(context: Context) : DownloadPlatform {

    private val app = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun enqueue(song: Song, quality: Quality) {
        // enqueue 是 suspend，在 UI 线程不能阻塞等它；交给应用级作用域跑。
        appScope.launch { DownloadScheduler.enqueue(app, song, quality) }
    }

    override suspend fun deleteFile(song: Song): Boolean = false

    override suspend fun retry(task: DownloadTask) = DownloadScheduler.retry(app, task)

    override suspend fun isTaskAlive(task: DownloadTask): Boolean =
        DownloadScheduler.isWorkAlive(app, task)

    override suspend fun removeDownloadedFile(mediaUri: String?): Boolean =
        mediaUri?.let { DownloadFileRemover.remove(app, it) } ?: true
}
