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
import top.cyixlq.cymusic.model.bean.Song

class MyPlaylistDetailViewModel(private val playlistId: Long) : ViewModel() {

    private val library = AppContainer.library()

    private val _name = MutableStateFlow<String?>(null)
    val name: StateFlow<String?> = _name

    private val _cover = MutableStateFlow<String?>(null)
    val cover: StateFlow<String?> = _cover

    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error

    val songs: StateFlow<List<Song>?> = library.observeSongs(playlistId)
        .catch { throwable ->
            _error.value = throwable
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            runCatching {
                library.observePlaylistName(playlistId).collect { name ->
                    _name.value = name
                }
            }.onFailure { _error.value = it }
        }
        viewModelScope.launch {
            runCatching {
                library.observePlaylistCover(playlistId).collect { cover ->
                    _cover.value = cover
                }
            }.onFailure { _error.value = it }
        }
    }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { library.renamePlaylist(playlistId, trimmed) }
                .onFailure { _error.value = it }
        }
    }

    fun remove(song: Song) {
        viewModelScope.launch {
            runCatching { library.removeSong(playlistId, song) }
                .onFailure { _error.value = it }
        }
    }

    fun removeAll(songs: List<Song>) {
        viewModelScope.launch {
            runCatching { songs.forEach { library.removeSong(playlistId, it) } }
                .onFailure { _error.value = it }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            runCatching { library.deletePlaylist(playlistId) }
                .onSuccess { onDeleted() }
                .onFailure { _error.value = it }
        }
    }
}
