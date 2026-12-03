package top.cyixlq.cymusic.ui.widget

import android.content.Context
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.download.DownloadScheduler
import top.cyixlq.cymusic.model.bean.Song

/**
 * 批量下载：按设置里的“批量下载优先音质”入队，允许逐级降级（技术方案 9.x）。
 *
 * 留在 app：音质读取与下载调度器都是 Android 侧实现。`BatchSelectionState`
 * 已迁到 shared，包名未变，调用点无需改动。
 */
suspend fun enqueueBatchDownload(context: Context, songs: List<Song>) {
    val quality = SettingsStore(PreferenceStringStore).batchQuality()
    songs.forEach {
        DownloadScheduler.enqueue(context.applicationContext, it, quality, allowDowngrade = true)
    }
}
