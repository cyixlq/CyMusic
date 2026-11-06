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
import top.cyixlq.cymusic.data.settings.SettingsStore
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

    private val _playlistResult = MutableStateFlow(emptyList<PlaylistSummary>())
    val playlistResult = _playlistResult

    private val _playlistLoading = MutableStateFlow(false)
    val playlistLoading = _playlistLoading.asStateFlow()

    private val _playlistError: MutableStateFlow<ResponseError?> = MutableStateFlow(null)
    val playlistError = _playlistError.asStateFlow()

    /** 记录当前关键词下歌单是否已加载，切换页签时避免重复请求。 */
    private var playlistLoadedFor = ""

    fun selectTab(tab: SearchTab) {
        if (_tab.value == tab) return
        _tab.value = tab
        // 切到歌单页签时，若该关键词还没查过则补一次请求。
        if (tab == SearchTab.PLAYLIST && keyword.isNotBlank() && playlistLoadedFor != keyword) {
            searchPlaylist(keyword)
        }
    }

    fun searchSong(keyword: String = this.keyword) {
        this.keyword = keyword
        playlistLoadedFor = ""
        viewModelScope.launch {
            flow {
                // 搜索随当前平台（Q6）。
                val platform = SettingsStore(PreferenceStringStore).platform()
                val api = PlatformRegistry.find(platform)
                    ?: throw ResponseError(0, "platform unavailable")
                val page = try {
                    api.searchSongs(keyword, 1)
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    throw ResponseError(0, error.message.orEmpty())
                }
                emit(page.items)
            }.onStart {
                _isLoading.value = true
            }.onCompletion {
                _isLoading.value = false
            }.catch {
                _error.value = it as? ResponseError
                _searchResult.value = emptyList()
            }.collectLatest {
                _error.value = null
                _searchResult.value = it
            }
        }
        // 歌单结果与单曲同时刷新，切换页签时不用再等。
        searchPlaylist(keyword)
    }

    fun searchPlaylist(keyword: String = this.keyword) {
        this.keyword = keyword
        playlistLoadedFor = keyword
        viewModelScope.launch {
            flow {
                val platform = SettingsStore(PreferenceStringStore).platform()
                val api = PlatformRegistry.find(platform)
                    ?: throw ResponseError(0, "platform unavailable")
                val page = try {
                    api.searchPlaylists(keyword, 1)
                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                    throw cancellation
                } catch (error: Exception) {
                    throw ResponseError(0, error.message.orEmpty())
                }
                emit(page.items)
            }.onStart {
                _playlistLoading.value = true
            }.onCompletion {
                _playlistLoading.value = false
            }.catch {
                _playlistError.value = it as? ResponseError
                _playlistResult.value = emptyList()
            }.collectLatest {
                _playlistError.value = null
                _playlistResult.value = it
            }
        }
    }
}
