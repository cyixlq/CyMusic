package top.cyixlq.cymusic.ui.playlists

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.AppContainer
import top.cyixlq.cymusic.data.repository.PlaylistTagStore
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.platform.PlatformRegistry

/** 单个排序页签的列表状态；每个页签独立加载，横滑切换时互不影响。 */
data class PlaylistSortState(
    val items: List<PlaylistSummary> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
    val loaded: Boolean = false,
    /** 当前选中的分类标签；null 表示不筛选（该页签显示「最新 / 最热」全量列表）。 */
    val tag: PlaylistTag? = null,
)

data class PlaylistsUiState(
    /** 当前平台支持的排序（D1：kw/kg/tx 两种，wy 仅最热，mg 仅推荐）。 */
    val sorts: List<PlaylistSort> = listOf(PlaylistSort.NEW, PlaylistSort.HOT),
    val sortStates: Map<PlaylistSort, PlaylistSortState> = emptyMap(),
    /** 各排序可用的分类标签；平台不支持时为空列表（浮窗显示「暂无分类」）。 */
    val tags: Map<PlaylistSort, List<PlaylistTag>> = emptyMap(),
    /** 正在拉取标签的排序页签；浮窗据此显示加载中。 */
    val tagsLoading: Set<PlaylistSort> = emptySet(),
) {
    fun stateOf(sort: PlaylistSort): PlaylistSortState = sortStates[sort] ?: PlaylistSortState()

    fun tagsOf(sort: PlaylistSort): List<PlaylistTag> = tags[sort].orEmpty()

    fun tagsLoaded(sort: PlaylistSort): Boolean = tags.containsKey(sort)
}

class PlaylistsViewModel(
    /** 为空时每次刷新都读取设置中的当前平台（Q5：切平台后列表随之刷新）。 */
    private val fixedPlatform: top.cyixlq.cymusic.model.bean.Platform? = null,
    /** 测试注入用；默认走 [AppContainer]（与 CommentViewModel 的 apiProvider 同一写法）。 */
    private val playlistsProvider: suspend (
        top.cyixlq.cymusic.model.bean.Platform,
        PlaylistSort,
        PlaylistTag?,
        Int,
    ) -> PageResult<PlaylistSummary> = { p, s, t, page ->
        AppContainer.platform().playlists(p, s, t, page)
    },
    private val tagsProvider: suspend (
        top.cyixlq.cymusic.model.bean.Platform,
        PlaylistSort,
    ) -> List<PlaylistTag> = { p, s -> AppContainer.platform().playlistTags(p, s) },
    /** 平台能力来源；测试可覆盖，避免依赖注册表全局状态。 */
    private val sortsProvider: (top.cyixlq.cymusic.model.bean.Platform) -> List<PlaylistSort> = { p ->
        PlatformRegistry.find(p)?.playlistSorts?.toList().orEmpty()
    },
    /** 标签选择的持久化；重启后要恢复「最新-跑步」，而不是回到「最新」。 */
    private val tagStore: PlaylistTagStore = PlaylistTagStore(PreferenceStringStore),
) : ViewModel() {

    private var platform = fixedPlatform ?: SettingsStore(PreferenceStringStore).platform()

    private val _state = MutableStateFlow(PlaylistsUiState())
    val state: StateFlow<PlaylistsUiState> = _state.asStateFlow()

    /**
     * 每个页签的请求序号。换标签会立刻发起新请求，旧请求的回包必须丢弃，
     * 否则先发的全量列表可能覆盖后发的标签列表。
     */
    private val requestSeq = mutableMapOf<PlaylistSort, Int>()

    init {
        applyPlatformCapabilities()
        restoreSavedTags()
    }

    /**
     * 恢复上次选择的标签，让页签文字和列表筛选在重启后保持一致。
     *
     * 只恢复当前平台实际支持的排序页签；历史遗留的无效记录直接忽略。
     */
    private fun restoreSavedTags() {
        val restored = _state.value.sorts.mapNotNull { sort ->
            tagStore.read(platform, sort)?.let { sort to it }
        }.toMap()
        if (restored.isEmpty()) return
        _state.value = _state.value.copy(
            sortStates = restored.mapValues { (_, tag) -> PlaylistSortState(tag = tag) },
        )
    }

    /** 首次进入某个页签时加载；已加载过的页签直接复用，横滑不会重复请求。 */
    fun ensureLoaded(sort: PlaylistSort) {
        val current = _state.value.stateOf(sort)
        if (!current.loaded && !current.loading) refresh(sort)
    }

    /**
     * 拉取该页签的分类标签。
     *
     * 成功后写入缓存（第二次展开不再请求）；失败不写入，下次展开重试。
     */
    fun ensureTags(sort: PlaylistSort) {
        if (_state.value.tags.containsKey(sort) || sort in _state.value.tagsLoading) return
        _state.value = _state.value.copy(tagsLoading = _state.value.tagsLoading + sort)
        viewModelScope.launch {
            runCatching { tagsProvider(platform, sort) }
                .onSuccess { tags ->
                    _state.value = _state.value.copy(
                        tags = _state.value.tags + (sort to tags),
                        tagsLoading = _state.value.tagsLoading - sort,
                    )
                }
                .onFailure {
                    _state.value = _state.value.copy(tagsLoading = _state.value.tagsLoading - sort)
                }
        }
    }

    /**
     * 选择分类标签（[tag] 为 null 表示回到「全部」）。
     *
     * 列表需要换一套数据，所以清空当前页签并重新从第一页拉取。
     */
    fun selectTag(sort: PlaylistSort, tag: PlaylistTag?) {
        val current = _state.value.stateOf(sort)
        if (current.tag?.id == tag?.id) return
        // 先落盘再刷新：进程随时可能被杀，标签选择要能跟着活到下次启动。
        tagStore.put(platform, sort, tag)
        requestSeq[sort] = (requestSeq[sort] ?: 0) + 1
        putSortState(sort, PlaylistSortState(tag = tag))
        refresh(sort)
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
        requestSeq.clear()
        _state.value = _state.value.copy(
            sortStates = emptyMap(),
            tags = emptyMap(),
            tagsLoading = emptySet(),
        )
        // 标签 ID 是平台私有格式，换平台不能沿用旧标签，改用该平台自己的记忆。
        restoreSavedTags()
        _state.value.sorts.forEach { refresh(it) }
    }

    private fun applyPlatformCapabilities() {
        val sorts = sortsProvider(platform)
        val ordered = PlaylistSort.entries.filter { it in sorts }
        _state.value = _state.value.copy(sorts = ordered.ifEmpty { listOf(PlaylistSort.NEW) })
    }

    fun refresh(sort: PlaylistSort) {
        val current = _state.value.stateOf(sort)
        if (current.loading) return
        val seq = seqOf(sort)
        putSortState(sort, current.copy(loading = true, error = null))
        viewModelScope.launch {
            runCatching { playlistsProvider(platform, sort, current.tag, 1) }
                .onSuccess { page ->
                    if (seqOf(sort) != seq) return@onSuccess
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
                    if (seqOf(sort) != seq) return@onFailure
                    putSortState(sort, _state.value.stateOf(sort).copy(loading = false, error = error))
                }
        }
    }

    fun loadMore(sort: PlaylistSort) {
        val current = _state.value.stateOf(sort)
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        val seq = seqOf(sort)
        putSortState(sort, current.copy(loadingMore = true))
        viewModelScope.launch {
            runCatching { playlistsProvider(platform, sort, current.tag, next) }
                .onSuccess { page ->
                    if (seqOf(sort) != seq) return@onSuccess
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
                    if (seqOf(sort) != seq) return@onFailure
                    putSortState(sort, _state.value.stateOf(sort).copy(loadingMore = false, error = error))
                }
        }
    }

    /** 没有登记过序号的页签视为 0，避免用 null 与 0 比较得出「已过期」。 */
    private fun seqOf(sort: PlaylistSort): Int = requestSeq[sort] ?: 0

    private fun putSortState(sort: PlaylistSort, value: PlaylistSortState) {
        _state.value = _state.value.copy(sortStates = _state.value.sortStates + (sort to value))
    }
}
