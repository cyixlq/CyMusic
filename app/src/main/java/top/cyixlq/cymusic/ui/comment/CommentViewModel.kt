package top.cyixlq.cymusic.ui.comment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.model.bean.Comment
import top.cyixlq.cymusic.model.bean.CommentKind
import top.cyixlq.cymusic.model.bean.Song

data class CommentUiState(
    val kind: CommentKind = CommentKind.HOT,
    val comments: List<Comment> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
)

/**
 * 评论面板（R6 / 技术方案 6.4）。
 *
 * 切换页签或歌曲都会重置状态，避免出现上一首歌的评论（R6 验收 3）。
 */
class CommentViewModel(
    private val song: Song,
    private val apiProvider: (Song) -> top.cyixlq.cymusic.platform.PlatformApi = { target ->
        AppContainer.platform().api(target.platform)
    },
) : ViewModel() {

    private val _state = MutableStateFlow(CommentUiState())
    val state: StateFlow<CommentUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        load(CommentKind.HOT)
    }

    fun selectKind(kind: CommentKind) {
        if (_state.value.kind == kind) return
        _state.value = CommentUiState(kind = kind)
        load(kind)
    }

    fun retry() = load(_state.value.kind)

    fun loadMore() {
        val current = _state.value
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        _state.value = current.copy(loadingMore = true)
        viewModelScope.launch {
            runCatching { fetch(current.kind, next) }
                .onSuccess { page ->
                    _state.value = _state.value.copy(
                        comments = _state.value.comments + page.first,
                        nextPage = page.second,
                        loadingMore = false,
                    )
                }
                .onFailure { error -> _state.value = _state.value.copy(loadingMore = false, error = error) }
        }
    }

    private fun load(kind: CommentKind) {
        loadJob?.cancel()
        _state.value = _state.value.copy(loading = true, error = null)
        loadJob = viewModelScope.launch {
            runCatching { fetch(kind, 1) }
                .onSuccess { page ->
                    _state.value = _state.value.copy(
                        comments = page.first,
                        nextPage = page.second,
                        loading = false,
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(loading = false, error = error)
                }
        }
    }

    private suspend fun fetch(kind: CommentKind, page: Int): Pair<List<Comment>, Int?> {
        val result = apiProvider(song).comments(song, kind, page)
        return result.items to result.nextPage
    }
}
