package top.cyixlq.cymusic.ui.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.platform.PlatformRegistry

/** 单个排序页签的列表状态；每个页签独立加载，横滑切换时互不影响。 */
data class PlaylistSortState(
    val items: List<PlaylistSummary> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
    val loaded: Boolean = false,
)

data class PlaylistsUiState(
    /** 当前平台支持的排序（D1：kw/kg/tx 两种，wy 仅最热，mg 仅推荐）。 */
    val sorts: List<PlaylistSort> = listOf(PlaylistSort.NEW, PlaylistSort.HOT),
    val sortStates: Map<PlaylistSort, PlaylistSortState> = emptyMap(),
) {
    fun stateOf(sort: PlaylistSort): PlaylistSortState = sortStates[sort] ?: PlaylistSortState()
}

class PlaylistsViewModel(
    /** 为空时每次刷新都读取设置中的当前平台（Q5：切平台后列表随之刷新）。 */
    private val fixedPlatform: top.cyixlq.cymusic.model.bean.Platform? = null,
) : ViewModel() {

    private var platform = fixedPlatform ?: SettingsStore(PreferenceStringStore).platform()

    private val _state = MutableStateFlow(PlaylistsUiState())
    val state: StateFlow<PlaylistsUiState> = _state.asStateFlow()

    init {
        applyPlatformCapabilities()
    }

    /** 首次进入某个页签时加载；已加载过的页签直接复用，横滑不会重复请求。 */
    fun ensureLoaded(sort: PlaylistSort) {
        val current = _state.value.stateOf(sort)
        if (!current.loaded && !current.loading) refresh(sort)
    }

    /**
     * 页面恢复时调用：设置页可能已经切换平台。
     * 平台或排序能力变化时清空各页签并重载，否则只补加载尚未成功加载的页签。
     */
    fun syncPlatform() {
        if (fixedPlatform != null) return
        val stored = SettingsStore(PreferenceStringStore).platform()
        if (stored == platform) {
            _state.value.sorts.forEach { sort ->
                val s = _state.value.stateOf(sort)
                if (s.items.isEmpty() && !s.loading) refresh(sort)
            }
            return
        }
        platform = stored
        applyPlatformCapabilities()
        _state.value = _state.value.copy(sortStates = emptyMap())
        _state.value.sorts.forEach { refresh(it) }
    }

    private fun applyPlatformCapabilities() {
        val sorts = PlatformRegistry.find(platform)?.playlistSorts?.toList().orEmpty()
        val ordered = PlaylistSort.entries.filter { it in sorts }
        _state.value = _state.value.copy(sorts = ordered.ifEmpty { listOf(PlaylistSort.NEW) })
    }

    fun refresh(sort: PlaylistSort) {
        val current = _state.value.stateOf(sort)
        if (current.loading) return
        putSortState(sort, current.copy(loading = true, error = null))
        viewModelScope.launch {
            runCatching { AppContainer.platform().playlists(platform, sort, 1) }
                .onSuccess { page ->
                    putSortState(
                        sort,
                        _state.value.stateOf(sort).copy(
                            items = page.items.distinctBy { it.id },
                            nextPage = page.nextPage,
                            loading = false,
                            loaded = true,
                        ),
                    )
                }
                .onFailure { error ->
                    putSortState(sort, _state.value.stateOf(sort).copy(loading = false, error = error))
                }
        }
    }

    fun loadMore(sort: PlaylistSort) {
        val current = _state.value.stateOf(sort)
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        putSortState(sort, current.copy(loadingMore = true))
        viewModelScope.launch {
            runCatching { AppContainer.platform().playlists(platform, sort, next) }
                .onSuccess { page ->
                    val latest = _state.value.stateOf(sort)
                    putSortState(
                        sort,
                        latest.copy(
                            items = (latest.items + page.items).distinctBy { it.id },
                            nextPage = page.nextPage,
                            loadingMore = false,
                        ),
                    )
                }
                .onFailure { error ->
                    putSortState(sort, _state.value.stateOf(sort).copy(loadingMore = false, error = error))
                }
        }
    }

    private fun putSortState(sort: PlaylistSort, value: PlaylistSortState) {
        _state.value = _state.value.copy(sortStates = _state.value.sortStates + (sort to value))
    }
}
