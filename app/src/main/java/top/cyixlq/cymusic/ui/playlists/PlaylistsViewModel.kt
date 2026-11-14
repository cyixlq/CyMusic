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

/**
 * 一个页签的列表状态；每页签独立加载，横滑切换时互不影响。
 *
 * 排序页签与分类页签共用一个结构，靠 [tag] 区分：
 * 分类页签上它永远是选中的那个标签（null 表示「全部」）。
 */
data class PlaylistTabState(
    val items: List<PlaylistSummary> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    val nextPage: Int? = 1,
    val loaded: Boolean = false,
    /** 分类页签用的标签；排序页签恒为 null。 */
    val tag: PlaylistTag? = null,
)

data class PlaylistsUiState(
    /** 页面上的页签序列：平台支持的排序 + 可选的分类页签。 */
    val tabs: List<PlaylistTab> = listOf(PlaylistTab.Sort(PlaylistSort.NEW), PlaylistTab.Sort(PlaylistSort.HOT)),
    val tabStates: Map<PlaylistTab, PlaylistTabState> = emptyMap(),
    /** 分类标签全集（切到分类页签时拉取一次）。 */
    val tags: List<PlaylistTag> = emptyList(),
    val tagsLoaded: Boolean = false,
    /** 正在拉取标签列表。 */
    val tagsLoading: Boolean = false,
    /** 标签列表拉取失败：界面提示重试，而不是一直显示「加载中」。 */
    val tagsError: Throwable? = null,
) {
    fun stateOf(tab: PlaylistTab): PlaylistTabState = tabStates[tab] ?: PlaylistTabState()

    /** 是否有分类页签（平台不支持标签时整块隐藏）。 */
    val hasTagsTab: Boolean get() = tabs.any { it is PlaylistTab.Tags }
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
    /** 标签选择的持久化；重启后要回到「分类-运动」而不是「分类-全部」。 */
    private val tagStore: PlaylistTagStore = PlaylistTagStore(PreferenceStringStore),
) : ViewModel() {

    private var platform = fixedPlatform ?: SettingsStore(PreferenceStringStore).platform()

    private val _state = MutableStateFlow(PlaylistsUiState())
    val state: StateFlow<PlaylistsUiState> = _state.asStateFlow()

    /**
     * 每个页签的请求序号。换标签会立刻发起新请求，旧请求的回包必须丢弃，
     * 否则先发的列表可能覆盖后发的分类列表。
     */
    private val requestSeq = mutableMapOf<PlaylistTab, Int>()

    init {
        applyPlatformCapabilities()
        restoreSavedTag()
    }

    /**
     * 恢复上次选的分类标签，让页签文字和列表筛选在重启后保持一致。
     *
     * 标签 ID 是平台私有格式，只恢复当前平台自己的记录。
     */
    private fun restoreSavedTag() {
        val restored = tagStore.read(platform) ?: return
        if (PlaylistTab.Tags !in _state.value.tabs) return
        putTabState(PlaylistTab.Tags, PlaylistTabState(tag = restored))
    }

    /** 首次进入某个页签时加载；已加载过的页签直接复用，横滑不会重复请求。 */
    fun ensureLoaded(tab: PlaylistTab) {
        // 分类页签要先有分类才能拉列表：先取标签，取到后会自动选中默认分类。
        if (tab is PlaylistTab.Tags && !_state.value.tagsLoaded) {
            ensureTags()
            return
        }
        val current = _state.value.stateOf(tab)
        if (isEmptyTagsTab(tab, current)) return
        if (!current.loaded && !current.loading) refresh(tab)
    }

    /** 分类页签在还没定下分类时没有自己的数据（标签仍在加载或该平台没有标签）。 */
    private fun isEmptyTagsTab(tab: PlaylistTab, s: PlaylistTabState): Boolean =
        tab is PlaylistTab.Tags && s.tag == null

    /**
     * 拉取分类标签列表。
     *
     * 成功后写入缓存并确定分类页签的分类；失败只记录错误，下次进入页签重试。
     */
    fun ensureTags() {
        if (_state.value.tagsLoaded || _state.value.tagsLoading) return
        _state.value = _state.value.copy(tagsLoading = true, tagsError = null)
        viewModelScope.launch {
            runCatching { tagsProvider(platform, sortQuery()) }
                .onSuccess { tags ->
                    _state.value = _state.value.copy(
                        tags = tags,
                        tagsLoaded = true,
                        tagsLoading = false,
                        tagsError = null,
                    )
                    adoptDefaultTag(tags)
                }
                .onFailure { error ->
                    _state.value = _state.value.copy(tagsLoading = false, tagsError = error)
                }
        }
    }

    /**
     * 标签到手后保证分类页签有一个可用分类。
     *
     * 分类页签不提供「全部」：不筛选的列表与「最新」页签是同一份数据（接口层面就是这样），
     * 摆一个点进去和别处一样的入口没有意义。因此默认选中第一个分类，直接就有歌单可看；
     * 记忆里的分类若已不在列表里（平台调整过分类），同样退回第一个。
     */
    private fun adoptDefaultTag(tags: List<PlaylistTag>) {
        if (tags.isEmpty()) return
        val current = _state.value.stateOf(PlaylistTab.Tags)
        val target = current.tag?.let { saved -> tags.firstOrNull { it.id == saved.id } }
            ?: tags.first()
        if (current.tag?.id == target.id) {
            if (!current.loaded && !current.loading) refresh(PlaylistTab.Tags)
            return
        }
        tagStore.put(platform, target)
        requestSeq[PlaylistTab.Tags] = (requestSeq[PlaylistTab.Tags] ?: 0) + 1
        putTabState(PlaylistTab.Tags, PlaylistTabState(tag = target))
        refresh(PlaylistTab.Tags)
    }

    /**
     * 选择分类标签。
     *
     * 分类页签是独立一份列表，换标签就是把该页签清空后从第一页重拉；
     * 不动排序页签的数据。
     */
    fun selectTag(tag: PlaylistTag) {
        val current = _state.value.stateOf(PlaylistTab.Tags)
        if (current.tag?.id == tag.id) return
        // 先落盘再刷新：进程随时可能被杀，标签选择要能跟着活到下次启动。
        tagStore.put(platform, tag)
        requestSeq[PlaylistTab.Tags] = (requestSeq[PlaylistTab.Tags] ?: 0) + 1
        putTabState(PlaylistTab.Tags, PlaylistTabState(tag = tag))
        refresh(PlaylistTab.Tags)
    }

    /**
     * 页面恢复时调用：设置页可能已经切换平台。
     * 平台或排序能力变化时清空各页签并重载，否则只补加载尚未成功加载的页签。
     */
    fun syncPlatform() {
        if (fixedPlatform != null) return
        val stored = SettingsStore(PreferenceStringStore).platform()
        if (stored == platform) {
            _state.value.tabs.forEach { tab ->
                // 分类页签不在页面打开时预加载：标签列表要等用户真的切过去再拉，
                // 否则会顺带为看不见的页签多发一次列表请求。
                if (tab is PlaylistTab.Tags) return@forEach
                val s = _state.value.stateOf(tab)
                if (s.items.isEmpty() && !s.loading) refresh(tab)
            }
            return
        }
        platform = stored
        applyPlatformCapabilities()
        requestSeq.clear()
        _state.value = _state.value.copy(
            tabStates = emptyMap(),
            tags = emptyList(),
            tagsLoaded = false,
            tagsLoading = false,
            tagsError = null,
        )
        // 标签 ID 是平台私有格式，换平台不能沿用旧标签，改用该平台自己的记忆。
        restoreSavedTag()
        _state.value.tabs.forEach { tab ->
            // 分类页签同理：等 ensureLoaded 在用户切过去时再拉，避免白跑一次。
            if (tab is PlaylistTab.Sort) refresh(tab)
        }
    }

    private fun applyPlatformCapabilities() {
        val sorts = sortsProvider(platform)
        val ordered = PlaylistSort.entries.filter { it in sorts }
        val sortTabs = (ordered.ifEmpty { listOf(PlaylistSort.NEW) }).map { PlaylistTab.Sort(it) }
        // 分类页签固定放最后：它是一份独立数据，不参与排序轴的排列。
        // 当前五个平台的标签接口都有返回，因此不按「标签是否为空」动态隐藏——
        // 页签数量一旦变化，Pager 的页码与已加载状态都会错位。
        _state.value = _state.value.copy(tabs = sortTabs + PlaylistTab.Tags)
    }

    fun refresh(tab: PlaylistTab) {
        val current = _state.value.stateOf(tab)
        if (current.loading) return
        // 分类页签没有分类时不要退化成不筛选的列表（那会和「最新」重复）。
        if (isEmptyTagsTab(tab, current)) return
        val seq = seqOf(tab)
        putTabState(tab, current.copy(loading = true, error = null))
        viewModelScope.launch {
            runCatching { playlistsProvider(platform, sortQueryOf(tab), current.tag, 1) }
                .onSuccess { page ->
                    if (seqOf(tab) != seq) return@onSuccess
                    putTabState(
                        tab,
                        _state.value.stateOf(tab).copy(
                            items = page.items.distinctBy { it.id },
                            nextPage = page.nextPage,
                            loading = false,
                            loaded = true,
                        ),
                    )
                }
                .onFailure { error ->
                    if (seqOf(tab) != seq) return@onFailure
                    putTabState(tab, _state.value.stateOf(tab).copy(loading = false, error = error))
                }
        }
    }

    fun loadMore(tab: PlaylistTab) {
        val current = _state.value.stateOf(tab)
        // 未选分类的分类页签没有列表，界面上是个提示而不是网格；
        // 网格的「滚到底」判定在空列表时恒为真，不挡住这里就会补拉一份
        // 不带标签的列表（与「最新」一模一样），看起来像分类没生效。
        if (isEmptyTagsTab(tab, current)) return
        val next = current.nextPage ?: return
        if (current.loading || current.loadingMore) return
        val seq = seqOf(tab)
        putTabState(tab, current.copy(loadingMore = true))
        viewModelScope.launch {
            runCatching { playlistsProvider(platform, sortQueryOf(tab), current.tag, next) }
                .onSuccess { page ->
                    if (seqOf(tab) != seq) return@onSuccess
                    val latest = _state.value.stateOf(tab)
                    putTabState(
                        tab,
                        latest.copy(
                            items = (latest.items + page.items).distinctBy { it.id },
                            nextPage = page.nextPage,
                            loadingMore = false,
                        ),
                    )
                }
                .onFailure { error ->
                    if (seqOf(tab) != seq) return@onFailure
                    putTabState(tab, _state.value.stateOf(tab).copy(loadingMore = false, error = error))
                }
        }
    }

    /**
     * 分类页签要向数据层传哪个排序。
     *
     * 只有酷狗在选定标签后仍区分最新/最热；其余平台忽略该参数，传 NEW 即可。
     * 这里固定传 NEW，保证同一份分类列表在不同平台上的请求形状一致、可缓存。
     */
    private fun sortQueryOf(tab: PlaylistTab): PlaylistSort = when (tab) {
        is PlaylistTab.Sort -> tab.sort
        PlaylistTab.Tags -> PlaylistSort.NEW
    }

    /**
     * 拉分类标签时传哪个排序。
     *
     * 标签在概念上与排序无关，但接口签名要求一个排序；传页面上的第一个排序页签，
     * 与用户当前看到的顺序一致（当前五个平台都忽略这个参数）。
     */
    private fun sortQuery(): PlaylistSort =
        _state.value.tabs.filterIsInstance<PlaylistTab.Sort>().firstOrNull()?.sort ?: PlaylistSort.NEW

    /** 没有登记过序号的页签视为 0，避免用 null 与 0 比较得出「已过期」。 */
    private fun seqOf(tab: PlaylistTab): Int = requestSeq[tab] ?: 0

    private fun putTabState(tab: PlaylistTab, value: PlaylistTabState) {
        _state.value = _state.value.copy(tabStates = _state.value.tabStates + (tab to value))
    }
}
