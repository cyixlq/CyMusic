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
import top.cyixlq.cymusic.data.repository.LocalPlaylist
import top.cyixlq.cymusic.data.repository.PlaylistImporter
import top.cyixlq.cymusic.data.repository.PlaylistLinkParser
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.resources.Res
import top.cyixlq.cymusic.resources.import_done
import top.cyixlq.cymusic.resources.import_playlist_failed
import top.cyixlq.cymusic.resources.import_playlist_invalid
import top.cyixlq.cymusic.ui.NoopToaster
import top.cyixlq.cymusic.ui.Toaster

class MineViewModel(
    private val library: LibraryStore,
    private val importer: PlaylistImporter,
    private val toaster: Toaster = NoopToaster,
) : ViewModel() {

    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error

    /** 本地 Room 列表：省略首屏 loading，直接渲染（UI 规格 v1.3 localVariant）。 */
    val playlists: StateFlow<List<LocalPlaylist>?> = library.observePlaylists()
        .catch { throwable ->
            _error.value = throwable
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun create(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching { library.createPlaylist(trimmed) }
                .onFailure { _error.value = it }
        }
    }

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    /**
     * 导入在线歌单为本地歌单。
     *
     * 平台从链接域名推断；只贴纯数字 ID 时用设置里的当前音源平台。
     * 导入完成后回调本地歌单 ID，由调用方决定是否直接进详情页。
     */
    fun importPlaylist(link: String, onDone: (Long?) -> Unit) {
        if (_importing.value) return
        val parsed = PlaylistLinkParser.parse(link)
            ?: PlaylistLinkParser.idOnly(link)?.let { id ->
                PlaylistLinkParser.Parsed(SettingsStore(PreferenceStringStore).platform(), id)
            }
        if (parsed == null) {
            toaster.showRes(Res.string.import_playlist_invalid)
            onDone(null)
            return
        }
        viewModelScope.launch {
            _importing.value = true
            try {
                val songs = runCatching {
                    importer.fetchAllSongs(parsed.platform, parsed.playlistId)
                }.getOrNull()
                if (songs.isNullOrEmpty()) {
                    // 空歌单也算失败：多半是链接无效或平台拒绝，落库只会是个空壳。
                    toaster.showRes(Res.string.import_playlist_failed)
                    onDone(null)
                    return@launch
                }
                val playlistId = runCatching {
                    library.importPlaylist(
                        // 优先用在线歌单的原名；取不到（链接失效、平台拒绝）时回退到「平台名 · 曲目数」。
                        name = importer.playlistName(parsed.platform, parsed.playlistId)
                            ?: defaultName(parsed.platform, songs.size),
                        cover = importer.coverOf(songs),
                        platform = parsed.platform,
                        sourcePlaylistId = parsed.playlistId,
                        songs = songs,
                    )
                }.getOrNull()
                if (playlistId == null) {
                    toaster.showRes(Res.string.import_playlist_failed)
                } else {
                    toaster.showRes(Res.string.import_done, songs.size)
                }
                onDone(playlistId)
            } finally {
                _importing.value = false
            }
        }
    }

    /** 歌单名默认取平台名 + 曲目数，用户可以在详情页重命名。 */
    private fun defaultName(platform: Platform, count: Int): String =
        "${platform.id.uppercase()} 歌单 · $count 首"
}
