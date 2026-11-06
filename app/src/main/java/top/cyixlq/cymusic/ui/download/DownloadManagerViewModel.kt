package top.cyixlq.cymusic.ui.download

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.data.repository.toSong
import top.cyixlq.cymusic.download.DownloadFileRemover
import top.cyixlq.cymusic.download.DownloadScheduler
import top.cyixlq.cymusic.model.bean.Quality

/**
 * 下载管理（需求 3）。
 *
 * 列表直接观察 `download_task`：排队/下载中显示进度，完成显示标识，失败显示原因并可重试。
 */
class DownloadManagerViewModel(private val app: Context) : ViewModel() {

    private val store = AppContainer.download()

    val tasks: StateFlow<List<DownloadTaskEntity>?> = store.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        // 列表首次可见时核对一次“排队中/下载中”的任务在 WorkManager 里是否还活着：
        // 进程被杀或任务被系统丢弃后，数据库记录会永远停在排队中，需要转成失败并给出提示。
        // 只在首次检查，避免进度更新时反复查询；WorkManager 的 get() 是阻塞调用，放到 IO 线程。
        viewModelScope.launch {
            // 等到第一份真实列表（初始值是 null，数据库返回后才继续）。
            val list = tasks.filterNotNull().first()
            val active = list.filter {
                it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.RUNNING
            }
            if (active.isEmpty()) return@launch
            val timeout = app.getString(R.string.download_status_timeout)
            withContext(Dispatchers.IO) {
                active.forEach { task ->
                    if (DownloadScheduler.isWorkAlive(app, task)) return@forEach
                    val quality = Quality.entries.firstOrNull { it.id == task.quality } ?: return@forEach
                    runCatching { store.fail(task.toSong(), quality, timeout) }
                }
            }
        }
    }

    fun retry(task: DownloadTaskEntity) {
        viewModelScope.launch { runCatching { DownloadScheduler.retry(app, task) } }
    }

    fun delete(task: DownloadTaskEntity) {
        viewModelScope.launch {
            val quality = Quality.entries.firstOrNull { it.id == task.quality } ?: return@launch
            runCatching { store.delete(task.toSong(), quality) }
        }
    }

    fun deleteFromDevice(task: DownloadTaskEntity, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val quality = Quality.entries.firstOrNull { it.id == task.quality }
            val removed = task.mediaUri?.let { DownloadFileRemover.remove(app, it) } ?: true
            if (quality != null) runCatching { store.delete(task.toSong(), quality) }
            onDone(removed)
        }
    }

    fun isActive(task: DownloadTaskEntity): Boolean =
        task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.RUNNING
}
