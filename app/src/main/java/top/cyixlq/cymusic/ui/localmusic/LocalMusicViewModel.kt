package top.cyixlq.cymusic.ui.localmusic

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.local.DownloadStatus
import top.cyixlq.cymusic.data.local.DownloadTaskEntity
import top.cyixlq.cymusic.data.repository.LocalMusicRepository
import top.cyixlq.cymusic.data.repository.LocalMusicStore
import top.cyixlq.cymusic.data.repository.toSong
import top.cyixlq.cymusic.download.DownloadFileRemover
import top.cyixlq.cymusic.download.DownloadScheduler
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 「本地 / 下载」二级页。
 *
 * 两个页签共用这一个 ViewModel：页签切换只换列表，不重建状态。
 *
 * **本地列表只读数据库**（v5 起为 `local_song`）：进入页面不触发扫描，
 * 只有用户点「扫描歌曲」才重新扫媒体库并覆盖表内容。
 * 这样进程重启、来回切页都不会反复扫盘。
 */
class LocalMusicViewModel(
    private val app: Context,
    private val localMusic: LocalMusicRepository = LocalMusicRepository(app),
    private val localStore: LocalMusicStore = AppContainer.localMusic(),
) : ViewModel() {

    private val store = AppContainer.download()

    /** 下载任务（含排队/下载中/已完成/失败），与下载页签同源。 */
    val tasks: StateFlow<List<DownloadTaskEntity>?> = store.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 本地扫描结果；来自数据库，null 表示数据库还没返回。 */
    val songs: StateFlow<List<Song>?> = localStore.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /**
     * 已完成的下载转成歌曲，供下载页签播放全部与批量操作使用。
     *
     * 只取 [DownloadStatus.DONE]：未完成的任务没有本地文件，进队列只会立刻失败。
     */
    val downloadedSongs: StateFlow<List<Song>> = tasks.map { list ->
        // 同一首歌可能下了多个音质，列表里各占一行；播放全部时按歌曲去重，
        // 否则队列里会出现连续两遍同一首歌。
        list.orEmpty()
            .filter { it.status == DownloadStatus.DONE }
            .distinctBy { "${it.platform}:${it.songId}" }
            .map { it.toSong() }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // 列表首次可见时核对一次“排队中/下载中”的任务在 WorkManager 里是否还活着：
        // 进程被杀或任务被系统丢弃后，数据库记录会永远停在排队中，需要转成失败并给出提示。
        viewModelScope.launch {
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

    fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return app.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    /** 扫描本地音乐并写入数据库；[onDone] 带回本次扫到的数量，用于给出结果提示。 */
    fun scan(onDone: (Int) -> Unit = {}) {
        if (_scanning.value) return
        viewModelScope.launch {
            _scanning.value = true
            try {
                val scanned = runCatching { localMusic.scan() }.getOrDefault(emptyList())
                localStore.replaceAll(scanned)
                onDone(scanned.size)
            } finally {
                _scanning.value = false
            }
        }
    }

    /**
     * 删除本地歌曲。
     *
     * [deleteFile] 为 false 时只从列表里移除记录（媒体库仍保留，下次扫描会再出现）；
     * 为 true 时连文件一起删除——文件已不存在，下次扫描自然也不会再出现。
     */
    fun deleteLocal(song: Song, deleteFile: Boolean, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val fileRemoved = if (deleteFile) {
                runCatching { localMusic.deleteFromDevice(song, deleteFile = true) }.getOrDefault(false)
            } else {
                true
            }
            localStore.delete(song)
            onDone(fileRemoved)
        }
    }

    fun retry(task: DownloadTaskEntity) {
        viewModelScope.launch { runCatching { DownloadScheduler.retry(app, task) } }
    }

    /**
     * 删除下载任务；[deleteFile] 为 true 时连设备上的音乐文件一起删。
     *
     * 合并了原先的「删除记录」与「从设备删除」两个入口——是否删文件由确认框里的勾选项决定。
     */
    fun deleteDownload(task: DownloadTaskEntity, deleteFile: Boolean, onDone: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val quality = Quality.entries.firstOrNull { it.id == task.quality }
            val fileRemoved = if (deleteFile) {
                task.mediaUri?.let { DownloadFileRemover.remove(app, it) } ?: true
            } else {
                true
            }
            if (quality != null) runCatching { store.delete(task.toSong(), quality) }
            onDone(fileRemoved)
        }
    }
}
