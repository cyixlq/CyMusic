package top.cyixlq.cymusic.ui.mylist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.model.bean.Song

class PlaylistPickerViewModel(private val songs: List<Song>) : ViewModel() {

    private val library = AppContainer.library()

    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error

    val playlists: StateFlow<List<LocalPlaylist>?> = library.observePlaylists()
        .catch { throwable ->
            _error.value = throwable
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 仅单首时有意义：包含该歌曲的歌单 id 集合，勾选为只读指示（UI 规格 v1.3）。 */
    val membership: StateFlow<Set<Long>> = songs.singleOrNull()
        ?.let { song ->
            library.observeMembership(song)
                .catch { emit(emptySet()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
        }
        ?: MutableStateFlow(emptySet())

    /** 回调参数为实际新增的歌曲数，0 表示全部已在该歌单中。 */
    fun addTo(playlistId: Long, onResult: (Int) -> Unit) {
        viewModelScope.launch {
            runCatching { addAll(playlistId) }
                .onSuccess(onResult)
                .onFailure { _error.value = it }
        }
    }

    fun createAndAdd(name: String, onResult: (Int) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                val playlistId = library.createPlaylist(trimmed)
                addAll(playlistId)
            }.onSuccess(onResult)
                .onFailure { _error.value = it }
        }
    }

    private suspend fun addAll(playlistId: Long): Int =
        songs.count { library.addSong(playlistId, it) }
}
