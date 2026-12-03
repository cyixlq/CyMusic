package top.cyixlq.cymusic.ui.boards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

data class BoardDetailUiState(
    val songs: List<Song> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
)

/**
 * 榜单详情（Q22 已解除暂缓）。
 *
 * 榜单名与更新说明由导航参数直接带过来（列表页已有），不必再请求；
 * 歌曲由各平台 `boardSongs` 分页获取。
 */
class BoardDetailViewModel(
    private val repository: PlatformRepository,
    private val platform: Platform,
    private val boardId: String,
) : ViewModel() {

    private val _state = MutableStateFlow(BoardDetailUiState())
    val state: StateFlow<BoardDetailUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repository.boardSongs(platform, boardId, 1) }
                .onSuccess { page ->
                    _state.value = _state.value.copy(
                        songs = page.items,
                        nextPage = page.nextPage,
                        loading = false,
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(loading = false, error = error)
                }
        }
    }

    fun loadMore() {
        val current = _state.value
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        _state.value = current.copy(loadingMore = true)
        viewModelScope.launch {
            runCatching { repository.boardSongs(platform, boardId, next) }
                .onSuccess { page ->
                    _state.value = _state.value.copy(
                        songs = (_state.value.songs + page.items).distinctBy { "${it.platform.id}:${it.id}" },
                        nextPage = page.nextPage,
                        loadingMore = false,
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(loadingMore = false, error = error)
                }
        }
    }
}
