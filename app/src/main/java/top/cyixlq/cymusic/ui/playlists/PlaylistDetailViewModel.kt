package top.cyixlq.cymusic.ui.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Song

data class PlaylistDetailUiState(
    val summary: PlaylistSummary? = null,
    val songs: List<Song> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
)

class PlaylistDetailViewModel(
    private val platform: Platform,
    private val playlistId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(PlaylistDetailUiState())
    val state: StateFlow<PlaylistDetailUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val repository = AppContainer.platform()
            val summaryResult = runCatching { repository.api(platform).playlistInfo(playlistId) }
            val pageResult = runCatching { repository.playlistSongs(platform, playlistId, 1) }
            val error = summaryResult.exceptionOrNull() ?: pageResult.exceptionOrNull()
            _state.value = PlaylistDetailUiState(
                summary = summaryResult.getOrNull(),
                songs = pageResult.getOrNull()?.items.orEmpty(),
                nextPage = pageResult.getOrNull()?.nextPage,
                loading = false,
                error = error,
            )
        }
    }

    fun loadMore() {
        val current = _state.value
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        _state.value = current.copy(loadingMore = true)
        viewModelScope.launch {
            runCatching { AppContainer.platform().playlistSongs(platform, playlistId, next) }
                .onSuccess { page ->
                    _state.value = _state.value.copy(
                        songs = (_state.value.songs + page.items).distinctBy { "${it.platform.id}:${it.id}" },
                        nextPage = page.nextPage,
                        loadingMore = false,
                    )
                }
                .onFailure { error -> _state.value = _state.value.copy(loadingMore = false, error = error) }
        }
    }
}
