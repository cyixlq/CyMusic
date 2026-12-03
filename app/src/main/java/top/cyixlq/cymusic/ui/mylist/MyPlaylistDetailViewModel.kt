package top.cyixlq.cymusic.ui.mylist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

class MyPlaylistDetailViewModel(
    private val playlistId: Long,
    private val library: LibraryStore,
    private val importer: PlaylistImporter,
) : ViewModel() {

    private val _name = MutableStateFlow<String?>(null)
    val name: StateFlow<String?> = _name

    private val _cover = MutableStateFlow<String?>(null)
    val cover: StateFlow<String?> = _cover

    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error

    /** 是否为导入的在线歌单副本：决定菜单里是否出现「同步歌单」。 */
    var isImported: Boolean = false
        private set

    private var sourcePlatform: Platform? = null
    private var sourcePlaylistId: String? = null

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    val songs: StateFlow<List<Song>?> = library.observeSongs(playlistId)
        .catch { throwable ->
            _error.value = throwable
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            // 读一次歌单元信息，确定它是手动新建还是从在线歌单导入的。
            // `findPlaylist` 返回共享的 LocalPlaylist（阶段 6 起不再暴露 Room 实体），
            // 来源平台已经解析成枚举，`isImported` 的判定也随类型一起搬进了共享层。
            runCatching { library.findPlaylist(playlistId) }.getOrNull()?.let { playlist ->
                sourcePlatform = playlist.sourcePlatform
                sourcePlaylistId = playlist.sourcePlaylistId
                isImported = playlist.isImported
            }
        }
        viewModelScope.launch {
            runCatching {
                library.observePlaylistName(playlistId).collect { name ->
                    _name.value = name
                }
            }.onFailure { _error.value = it }
        }
        viewModelScope.launch {
            runCatching {
                library.observePlaylistCover(playlistId).collect { cover ->
                    _cover.value = cover
                }
            }.onFailure { _error.value = it }
        }
    }

    fun rename(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { library.renamePlaylist(playlistId, trimmed) }
                .onFailure { _error.value = it }
        }
    }

    fun remove(song: Song) {
        viewModelScope.launch {
            runCatching { library.removeSong(playlistId, song) }
                .onFailure { _error.value = it }
        }
    }

    /**
     * 同步歌单：重新拉在线列表，只补本地没有的歌，不删本地多出来的。
     *
     * @param onResult 返回本次新增数量；-1 表示失败。
     */
    fun sync(onResult: (Int) -> Unit) {
        val platform = sourcePlatform
        val onlineId = sourcePlaylistId
        if (_syncing.value || platform == null || onlineId.isNullOrBlank()) {
            onResult(-1)
            return
        }
        viewModelScope.launch {
            _syncing.value = true
            try {
                val online = runCatching {
                    importer.fetchAllSongs(platform, onlineId)
                }.getOrNull()
                if (online == null) {
                    onResult(-1)
                    return@launch
                }
                val added = runCatching { library.syncPlaylist(playlistId, online) }
                    .getOrDefault(-1)
                onResult(added)
            } finally {
                _syncing.value = false
            }
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            runCatching { library.deletePlaylist(playlistId) }
                .onSuccess { onDeleted() }
                .onFailure { _error.value = it }
        }
    }
}
