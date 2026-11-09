package top.cyixlq.cymusic.ui.widget

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.download.DownloadScheduler
import top.cyixlq.cymusic.model.bean.Song

/** 批量选择状态，以 `平台:ID` 为键，跨列表项稳定。 */
class BatchSelectionState {
    private val selected = mutableStateMapOf<String, Song>()

    val count: Int get() = selected.size
    val songs: List<Song> get() = selected.values.toList()

    fun keyOf(song: Song): String = "${song.platform.id}:${song.id}"

    fun isSelected(song: Song): Boolean = selected.containsKey(keyOf(song))

    fun toggle(song: Song) {
        val key = keyOf(song)
        if (selected.containsKey(key)) selected.remove(key) else selected[key] = song
    }

    fun selectAll(songs: List<Song>) {
        songs.forEach { selected[keyOf(it)] = it }
    }

    fun clear() = selected.clear()
}

/**
 * 批量下载：按设置里的“批量下载优先音质”入队，允许逐级降级（技术方案 9.x）。
 */
suspend fun enqueueBatchDownload(context: Context, songs: List<Song>) {
    val quality = SettingsStore(PreferenceStringStore).batchQuality()
    songs.forEach {
        DownloadScheduler.enqueue(context.applicationContext, it, quality, allowDowngrade = true)
    }
}
