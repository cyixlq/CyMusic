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

class MineViewModel : ViewModel() {

    private val library = AppContainer.library()

    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error

    /** 本地 Room 列表：省略首屏 loading，直接渲染（UI 规格 v1.3 localVariant）。 */
    val playlists: StateFlow<List<LocalPlaylist>?> = library.observePlaylists()
        .catch { throwable ->
            _error.value = throwable
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun create(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { library.createPlaylist(trimmed) }
                .onFailure { _error.value = it }
        }
    }
}
