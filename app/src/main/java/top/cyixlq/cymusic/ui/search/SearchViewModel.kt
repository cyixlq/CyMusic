package top.cyixlq.cymusic.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.SearchHistoryStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.network.ResponseError
import top.cyixlq.cymusic.platform.PlatformRegistry

/** 搜索结果页签。 */
enum class SearchTab { SONG, PLAYLIST }

@OptIn(FlowPreview::class)
@ExperimentalCoroutinesApi
class SearchViewModel : ViewModel() {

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

    private val historyStore = SearchHistoryStore(PreferenceStringStore)

    private val _history = MutableStateFlow(historyStore.read())
    val history = _history.asStateFlow()

    /** 是否有过搜索（决定显示历史面板还是结果列表）。 */
    private val _hasSearched = MutableStateFlow(false)
    val hasSearched = _hasSearched.asStateFlow()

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
        this.keyword = trimmed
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

    /** 按当前平台搜索一页歌曲。 */
    private suspend fun searchPage(page: Int): PageResult<Song> {
        // 搜索随当前平台（Q6）。
        val platform = SettingsStore(PreferenceStringStore).platform()
        val api = PlatformRegistry.find(platform)
            ?: throw ResponseError(0, "platform unavailable")
        return try {
            api.searchSongs(keyword, page)
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            throw ResponseError(0, error.message.orEmpty())
        }
    }

    fun removeHistory(keyword: String) {
        _history.value = historyStore.remove(keyword)
    }

    fun clearHistory() {
        _history.value = historyStore.clear()
    }

    /** 回到初始态（搜索框被清空时），显示搜索历史面板。 */
    fun resetToHistory() {
        _hasSearched.value = false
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

    private suspend fun searchPlaylistPage(page: Int): PageResult<PlaylistSummary> {
        val platform = SettingsStore(PreferenceStringStore).platform()
        val api = PlatformRegistry.find(platform)
            ?: throw ResponseError(0, "platform unavailable")
        return try {
            api.searchPlaylists(keyword, page)
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Exception) {
            throw ResponseError(0, error.message.orEmpty())
        }
    }
}
