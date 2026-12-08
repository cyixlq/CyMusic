package top.cyixlq.cymusic.ui.mylist

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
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
import top.cyixlq.cymusic.ui.UiMessage

class MineViewModel(
    private val library: LibraryStore,
    private val importer: PlaylistImporter,
) : ViewModel() {

    private val _error = MutableStateFlow<Throwable?>(null)
    val error: StateFlow<Throwable?> = _error

    private val _messages = MutableStateFlow<List<UiMessage>>(emptyList())

    /**
     * 待展示的提示。UI 层订阅后交给 Sonner，展示完回调 [consumeMessage]。
     *
     * ViewModel 不直接弹提示：`StringResource` 是普通对象，可以安全持有，
     * 真正的解析（`getString` 是挂起函数）与展示由 UI 层完成。
     */
    val messages: StateFlow<List<UiMessage>> = _messages.asStateFlow()

    /**
     * 下一条消息的 id。
     *
     * 用自增而不是时间戳：Sonner 按 id 去重与 dismiss，重复 id 会让新消息覆盖旧消息；
     * 时间戳在快速连续发送时可能撞号（毫秒粒度）。只在 `viewModelScope` 内被读到，
     * 单线程（Main），不需要原子类型——shared 是 KMP，commonMain 本来也没有 `AtomicLong`。
     */
    private var nextId = 0L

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
            postMessage(Res.string.import_playlist_invalid)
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
                    postMessage(Res.string.import_playlist_failed)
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
                    postMessage(Res.string.import_playlist_failed)
                } else {
                    postMessage(Res.string.import_done, songs.size)
                }
                onDone(playlistId)
            } finally {
                _importing.value = false
            }
        }
    }

    /**
     * 歌单名默认取平台名 + 曲目数，用户可以在详情页重命名。
     *
     * **这里刻意保留中文硬编码**，不走 `Res.string`：
     * 这个名字会**落库**成为用户的歌单名，是一份持久数据，不是即时渲染的界面文案。
     * 若改成按当前语言生成，同一份歌单在切换语言后再导入会得到不同名字，
     * 而且已存的旧名字不会跟着变——两种语言混杂在同一个列表里更糟。
     *
     * 用户随时可以在详情页重命名，所以「生成时用什么语言」不影响可用性。
     * 这与 `platformTagLabel` 里保留 `kw`/`kg` 缩写是同一个道理：不随语言变化的东西
     * 就不该塞进资源。
     */
    private fun defaultName(platform: Platform, count: Int): String =
        "${platform.id.uppercase()} 歌单 · $count 首"

    /**
     * 追加一条待展示的提示。
     *
     * id 由 [nextId] 自增得到：两条**文案相同**的提示也各有 id，因此是两条而非一条
     * （Sonner 按 id 去重，重复文案不该被吞掉）。
     *
     * id 在 `update` **外面**取：`update` 是 CAS 循环，闭包可能被执行多次，
     * 在里面自增会白白跳号（不影响正确性，但「id 连续」就没法断言了）。
     * 只在 `viewModelScope` 内调用——单线程（Main），不需要原子类型。
     *
     * 名字不叫 `emit`：`playlists` 的 `.catch { }` 里有一个 `FlowCollector.emit`，
     * 同名会让读者以为那里调的是本函数。
     */
    private fun postMessage(res: StringResource, vararg args: Any) {
        nextId += 1
        val message = UiMessage(id = nextId, res = res, args = args.toList())
        _messages.update { it + message }
    }

    /** 移走一条已经展示过的提示。UI 层在交给 Sonner 之后回调。 */
    fun consumeMessage(id: Long) {
        _messages.update { list -> list.filterNot { it.id == id } }
    }
}
