package top.cyixlq.cymusic.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.HotSearchRepository
import top.cyixlq.cymusic.data.repository.SearchHistoryStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.SearchSuggestion
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.network.ResponseError
import top.cyixlq.cymusic.platform.PlatformRegistry

/** 搜索结果页签。 */
enum class SearchTab { SONG, PLAYLIST }

@OptIn(FlowPreview::class)
@ExperimentalCoroutinesApi
class SearchViewModel(
    /** 联想数据来源；默认走当前平台的 API，测试可注入替身。 */
    private val suggestionsProvider: suspend (String) -> List<SearchSuggestion> = { keyword ->
        val platform = SettingsStore(PreferenceStringStore).platform()
        PlatformRegistry.find(platform)?.searchSuggestions(keyword).orEmpty()
    },
    /** 热搜词来源；与平台无关（需求指定统一走酷我热词接口），测试可注入替身。 */
    private val hotWordsProvider: suspend () -> List<String> = { HotSearchRepository().hotWords() },
    /** 搜索历史存储；默认走 SharedPreferences，测试可注入内存实现。 */
    historyStore: SearchHistoryStore = SearchHistoryStore(PreferenceStringStore),
    /** 单曲搜索来源；默认走当前平台 API，测试可注入替身以避开真实网络。 */
    private val songsProvider: suspend (String, Int) -> PageResult<Song> = { kw, page ->
        searchSongsOnPlatform(kw, page)
    },
    /** 歌单搜索来源；同上。 */
    private val playlistsProvider: suspend (String, Int) -> PageResult<PlaylistSummary> = { kw, page ->
        searchPlaylistsOnPlatform(kw, page)
    },
) : ViewModel() {

    private var keyword = ""

    private val _tab = MutableStateFlow(SearchTab.SONG)
    val tab = _tab.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    private val _error: MutableStateFlow<ResponseError?> = MutableStateFlow(null)
    val error = _error.asStateFlow()

    private val _searchResult = MutableStateFlow(emptyList<Song>())
    val searchResult = _searchResult

    /** 单曲搜索是否正在加载下一页（列表底部转圈）。 */
    private val _loadingMoreSongs = MutableStateFlow(false)
    val loadingMoreSongs = _loadingMoreSongs.asStateFlow()

    /** 单曲搜索的下一页页码；null 表示已到末页。 */
    private val _songsNextPage = MutableStateFlow<Int?>(null)
    val songsNextPage = _songsNextPage.asStateFlow()

    private val _playlistResult = MutableStateFlow(emptyList<PlaylistSummary>())
    val playlistResult = _playlistResult

    private val _playlistLoading = MutableStateFlow(false)
    val playlistLoading = _playlistLoading.asStateFlow()

    private val _playlistError: MutableStateFlow<ResponseError?> = MutableStateFlow(null)
    val playlistError = _playlistError.asStateFlow()

    private val _loadingMorePlaylists = MutableStateFlow(false)
    val loadingMorePlaylists = _loadingMorePlaylists.asStateFlow()

    private val _playlistNextPage = MutableStateFlow<Int?>(null)
    val playlistNextPage = _playlistNextPage.asStateFlow()

    /** 记录当前关键词下歌单是否已加载，切换页签时避免重复请求。 */
    private var playlistLoadedFor = ""

    private val historyStore = historyStore

    private val _history = MutableStateFlow(historyStore.read())
    val history = _history.asStateFlow()

    /** 搜索框文字。放在 ViewModel 而不是 Composable 的 remember：
     *  进入歌单详情再返回时页面会重组，remember 里的文字会丢。 */
    private val _query = MutableStateFlow("")
    val query = _query.asStateFlow()

    /** 是否有过搜索（决定显示历史面板还是结果列表）。 */
    private val _hasSearched = MutableStateFlow(false)
    val hasSearched = _hasSearched.asStateFlow()

    /** 输入联想候选；输入过程中展示在搜索框下方。 */
    private val _suggestions = MutableStateFlow(emptyList<SearchSuggestion>())
    val suggestions = _suggestions.asStateFlow()

    /** 热门搜索词；与音源平台无关，搜索页历史记录下方展示。 */
    private val _hotWords = MutableStateFlow(emptyList<String>())
    val hotWords = _hotWords.asStateFlow()

    private var hotWordsRequested = false

    /**
     * 联想请求的防抖任务与序号。
     *
     * 输入很快时每敲一个字都会触发一次；用序号丢弃过期回包，
     * 避免先发的「七」覆盖后发的「七里香」。
     */
    private var suggestJob: Job? = null
    private var suggestSeq = 0

    /**
     * 输入框内容变化时调用：延迟 [SUGGEST_DEBOUNCE_MILLIS] 再请求联想，
     * 空串直接清空候选。
     */
    fun onQueryChanged(query: String) {
        _query.value = query
        suggestJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            _suggestions.value = emptyList()
            return
        }
        // 有搜索结果后继续输入时也要能出联想：这里把「已搜索」态收回，
        // 让界面重新显示联想/历史面板，否则搜索结果会一直占着列表区。
        if (_hasSearched.value) _hasSearched.value = false
        suggestSeq++
        val seq = suggestSeq
        suggestJob = viewModelScope.launch {
            delay(SUGGEST_DEBOUNCE_MILLIS)
            val result = runCatching { fetchSuggestions(trimmed) }.getOrDefault(emptyList())
            // 过期回包（期间又敲了字或已经发起搜索）直接丢弃。
            if (seq != suggestSeq) return@launch
            _suggestions.value = result
        }
    }

    /** 用户点了某个候选词或直接搜索：收起联想列表。 */
    fun clearSuggestions() {
        suggestJob?.cancel()
        suggestSeq++
        _suggestions.value = emptyList()
    }

    /**
     * 首次进入搜索页时拉取热搜词；只请求一次，失败不阻塞界面。
     *
     * 热搜与平台无关，换平台不需要重新拉。
     */
    fun ensureHotWords() {
        if (hotWordsRequested || _hotWords.value.isNotEmpty()) return
        hotWordsRequested = true
        viewModelScope.launch {
            val words = runCatching { hotWordsProvider() }.getOrDefault(emptyList())
            _hotWords.value = words
        }
    }

    private suspend fun fetchSuggestions(keyword: String): List<SearchSuggestion> = try {
        suggestionsProvider(keyword)
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        // 联想失败不影响正常搜索，静默忽略。
        emptyList()
    }

    fun selectTab(tab: SearchTab) {
        if (_tab.value == tab) return
        _tab.value = tab
        // 切到歌单页签时，若该关键词还没查过则补一次请求。
        if (tab == SearchTab.PLAYLIST && keyword.isNotBlank() && playlistLoadedFor != keyword) {
            searchPlaylist(keyword)
        }
    }

    fun searchSong(keyword: String = this.keyword) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        // 搜索一旦发起，联想列表就该收起，避免盖住结果。
        clearSuggestions()
        this.keyword = trimmed
        // 从历史/联想点进来时输入框也要显示对应文字。
        _query.value = trimmed
        _hasSearched.value = true
        _history.value = historyStore.add(trimmed)
        playlistLoadedFor = ""
        _songsNextPage.value = null
        viewModelScope.launch {
            flow {
                val page = searchPage(1)
                emit(page)
            }.onStart {
                _isLoading.value = true
            }.onCompletion {
                _isLoading.value = false
            }.catch {
                _error.value = it as? ResponseError
                _searchResult.value = emptyList()
                _songsNextPage.value = null
            }.collectLatest { page ->
                _error.value = null
                _searchResult.value = page.items
                _songsNextPage.value = page.nextPage
            }
        }
        // 歌单结果与单曲同时刷新，切换页签时不用再等。
        searchPlaylist(keyword)
    }

    /**
     * 加载单曲搜索的下一页。
     *
     * 关键词在加载过程中被改掉时丢弃结果，避免把旧关键词的歌追加到新列表里。
     */
    fun loadMoreSongs() {
        val next = _songsNextPage.value ?: return
        if (_isLoading.value || _loadingMoreSongs.value) return
        val requestKeyword = keyword
        _loadingMoreSongs.value = true
        viewModelScope.launch {
            runCatching { searchPage(next) }
                .onSuccess { page ->
                    if (keyword != requestKeyword) return@onSuccess
                    _searchResult.value = (_searchResult.value + page.items)
                        .distinctBy { "${it.platform.id}:${it.id}" }
                    _songsNextPage.value = page.nextPage
                }
                .onFailure { /* 翻页失败保留已有结果，用户可再滚动重试 */ }
            _loadingMoreSongs.value = false
        }
    }

    /** 按当前平台搜索一页歌曲（默认实现；测试走注入的 [songsProvider]）。 */
    private suspend fun searchPage(page: Int): PageResult<Song> = songsProvider(keyword, page)

    /** 按当前平台搜索一页歌单（默认实现；测试走注入的 [playlistsProvider]）。 */
    private suspend fun searchPlaylistPage(page: Int): PageResult<PlaylistSummary> =
        playlistsProvider(keyword, page)

    fun removeHistory(keyword: String) {
        _history.value = historyStore.remove(keyword)
    }

    fun clearHistory() {
        _history.value = historyStore.clear()
    }

    /** 清空搜索框并回到初始态，显示搜索历史面板。 */
    fun resetToHistory() {
        _query.value = ""
        _hasSearched.value = false
        clearSuggestions()
    }

    fun searchPlaylist(keyword: String = this.keyword) {
        this.keyword = keyword
        playlistLoadedFor = keyword
        _playlistNextPage.value = null
        viewModelScope.launch {
            flow {
                emit(searchPlaylistPage(1))
            }.onStart {
                _playlistLoading.value = true
            }.onCompletion {
                _playlistLoading.value = false
            }.catch {
                _playlistError.value = it as? ResponseError
                _playlistResult.value = emptyList()
                _playlistNextPage.value = null
            }.collectLatest { page ->
                _playlistError.value = null
                _playlistResult.value = page.items
                _playlistNextPage.value = page.nextPage
            }
        }
    }

    /** 加载歌单搜索的下一页；关键词已变则丢弃结果。 */
    fun loadMorePlaylists() {
        val next = _playlistNextPage.value ?: return
        if (_playlistLoading.value || _loadingMorePlaylists.value) return
        val requestKeyword = keyword
        _loadingMorePlaylists.value = true
        viewModelScope.launch {
            runCatching { searchPlaylistPage(next) }
                .onSuccess { page ->
                    if (keyword != requestKeyword) return@onSuccess
                    _playlistResult.value = (_playlistResult.value + page.items)
                        .distinctBy { "${it.platform.id}:${it.id}" }
                    _playlistNextPage.value = page.nextPage
                }
            _loadingMorePlaylists.value = false
        }
    }

    // internal 而非 private：防抖时长是行为契约的一部分，回归测试需要引用它
    // （否则测试只能硬编码 250，实现一改两边就漂移）。
    internal companion object {
        /** 输入防抖：停止输入这么久之后才请求联想，避免每敲一个字都打一次网络。 */
        const val SUGGEST_DEBOUNCE_MILLIS = 250L
    }
}

/** 默认歌曲搜索：按当前平台（Q6）。做成顶层函数，便于在构造函数默认参数里引用。 */
private suspend fun searchSongsOnPlatform(keyword: String, page: Int): PageResult<Song> {
    val platform = SettingsStore(PreferenceStringStore).platform()
    val api = PlatformRegistry.find(platform) ?: throw ResponseError(0, "platform unavailable")
    return try {
        api.searchSongs(keyword, page)
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        throw ResponseError(0, error.message.orEmpty())
    }
}

/** 默认歌单搜索：按当前平台。 */
private suspend fun searchPlaylistsOnPlatform(keyword: String, page: Int): PageResult<PlaylistSummary> {
    val platform = SettingsStore(PreferenceStringStore).platform()
    val api = PlatformRegistry.find(platform) ?: throw ResponseError(0, "platform unavailable")
    return try {
        api.searchPlaylists(keyword, page)
    } catch (cancellation: kotlinx.coroutines.CancellationException) {
        throw cancellation
    } catch (error: Exception) {
        throw ResponseError(0, error.message.orEmpty())
    }
}
