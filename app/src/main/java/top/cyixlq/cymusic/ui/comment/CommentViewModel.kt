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

/** 单个评论页签（热门或最新）的独立状态。 */
data class CommentKindState(
    val comments: List<Comment> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
)

/**
 * 评论面板状态。
 *
 * 「热门」与「最新」各持一份独立状态：面板用 Tab + HorizontalPager 同时存在两页，
 * 任一侧的加载、翻页、失败都不影响另一侧，切页时也不会丢掉已加载的内容。
 */
data class CommentUiState(
    val kind: CommentKind = CommentKind.HOT,
    val hot: CommentKindState = CommentKindState(),
    val latest: CommentKindState = CommentKindState(),
) {
    val current: CommentKindState
        get() = if (kind == CommentKind.HOT) hot else latest

    val comments: List<Comment> get() = current.comments
    val loading: Boolean get() = current.loading
    val loadingMore: Boolean get() = current.loadingMore
    val error: Throwable? get() = current.error
    val nextPage: Int? get() = current.nextPage

    fun of(kind: CommentKind): CommentKindState =
        if (kind == CommentKind.HOT) hot else latest

    fun with(kind: CommentKind, value: CommentKindState): CommentUiState =
        if (kind == CommentKind.HOT) copy(hot = value) else copy(latest = value)
}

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

    private val jobs = mutableMapOf<CommentKind, Job>()

    init {
        load(CommentKind.HOT)
    }

    fun selectKind(kind: CommentKind) {
        if (_state.value.kind == kind) return
        _state.value = _state.value.copy(kind = kind)
        // Pager 预加载对页时可能已经拉过，这里只补一次缺口。
        if (_state.value.of(kind).comments.isEmpty() && _state.value.of(kind).error == null) {
            ensureLoaded(kind)
        }
    }

    /** Pager 滑到某页时确保该页已加载（已加载或正在加载则跳过）。 */
    fun ensureLoaded(kind: CommentKind) {
        val current = _state.value.of(kind)
        if (current.loading || current.comments.isNotEmpty() || current.error != null) return
        load(kind)
    }

    fun retry() = load(_state.value.kind)

    fun retry(kind: CommentKind) = load(kind)

    fun loadMore(kind: CommentKind = _state.value.kind) {
        val current = _state.value.of(kind)
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        _state.value = _state.value.with(kind, current.copy(loadingMore = true))
        viewModelScope.launch {
            runCatching { fetch(kind, next) }
                .onSuccess { page ->
                    val latest = _state.value.of(kind)
                    _state.value = _state.value.with(
                        kind,
                        latest.copy(
                            comments = latest.comments + page.first,
                            nextPage = page.second,
                            loadingMore = false,
                        ),
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.with(
                        kind,
                        _state.value.of(kind).copy(loadingMore = false, error = error),
                    )
                }
        }
    }

    private fun load(kind: CommentKind) {
        jobs[kind]?.cancel()
        _state.value = _state.value.with(kind, _state.value.of(kind).copy(loading = true, error = null))
        jobs[kind] = viewModelScope.launch {
            runCatching { fetch(kind, 1) }
                .onSuccess { page ->
                    _state.value = _state.value.with(
                        kind,
                        _state.value.of(kind).copy(
                            comments = page.first,
                            nextPage = page.second,
                            loading = false,
                        ),
                    )
                }
                .onFailure { error ->
                    _state.value = _state.value.with(
                        kind,
                        _state.value.of(kind).copy(loading = false, error = error),
                    )
                }
        }
    }

    private suspend fun fetch(kind: CommentKind, page: Int): Pair<List<Comment>, Int?> {
        val result = apiProvider(song).comments(song, kind, page)
        return result.items to result.nextPage
    }
}
