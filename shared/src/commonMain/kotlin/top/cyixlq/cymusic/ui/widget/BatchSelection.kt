package top.cyixlq.cymusic.ui.widget

import androidx.compose.runtime.mutableStateMapOf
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
