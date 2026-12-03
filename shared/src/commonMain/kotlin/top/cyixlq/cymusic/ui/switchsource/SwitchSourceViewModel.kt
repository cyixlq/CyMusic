package top.cyixlq.cymusic.ui.switchsource

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.LibraryStore
import top.cyixlq.cymusic.data.repository.SongSourceSwitcher
import top.cyixlq.cymusic.data.repository.SourceGroup
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.EmptyPlaybackUiForServices
import top.cyixlq.cymusic.ui.PlaybackUi

data class SwitchSourceUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val groups: List<SourceGroup> = emptyList(),
    /** 当前页签（平台）；为空表示还没有可选平台。 */
    val selected: Platform? = null,
    /** 用户选中的候选；默认选中当前页签的第一首（对标项目的行为）。 */
    val picked: Song? = null,
)

/**
 * 换源弹窗：按平台并发搜索同一首歌，让用户挑一个替代音源。
 *
 * 搜索逻辑全在 [top.cyixlq.cymusic.data.repository.SongSourceSwitcher] 里，
 * 这里只负责界面状态与「选中即预览」的交互。
 */
class SwitchSourceViewModel(
    private val origin: Song,
    /** 从自建歌单进入时带上歌单 ID，换源后歌单里的那一条也要换。 */
    private val playlistId: Long?,
    private val switcher: SongSourceSwitcher,
    /** 落库入口：歌单里也要换掉那一条（[playlistId] 为空时用不到）。 */
    private val library: LibraryStore,
    private val playback: PlaybackUi = EmptyPlaybackUiForServices,
) : ViewModel() {

    private val _state = MutableStateFlow(SwitchSourceUiState())
    val state: StateFlow<SwitchSourceUiState> = _state

    init {
        load()
    }

    fun load(refresh: Boolean = false) {
        _state.value = _state.value.copy(loading = true, error = false)
        viewModelScope.launch {
            val found = runCatching {
                if (refresh) switcher.refresh(origin) else switcher.findAlternatives(origin)
            }.getOrNull()
            if (found == null) {
                _state.value = SwitchSourceUiState(loading = false, error = true)
                return@launch
            }
            val groups = found.map { (platform, songs) -> SourceGroup(platform, songs) }
            val first = groups.firstOrNull()
            _state.value = SwitchSourceUiState(
                loading = false,
                error = groups.isEmpty(),
                groups = groups,
                selected = first?.platform,
                picked = first?.songs?.firstOrNull(),
            )
        }
    }

    fun selectPlatform(platform: Platform) {
        val group = _state.value.groups.firstOrNull { it.platform == platform } ?: return
        _state.value = _state.value.copy(selected = platform, picked = group.songs.firstOrNull())
    }

    fun pick(song: Song) {
        _state.value = _state.value.copy(picked = song)
    }

    /**
     * 确认换源。
     *
     * 替换顺序：
     * 1. 队列里有这首歌就换掉那一条（否则暂停再播又回到坏链接）；
     * 2. 从自建歌单进来时，歌单里那一条也换（否则下次从歌单点进去还是旧的）；
     * 3. 两者都没有（典型场景：从只读的在线歌单点换源），就直接播放替代音源——
     *    换源的目的是「把这首放不出来的歌放出来」，此时没有可改写的列表，
     *    播放替代音源是唯一有意义的落点，不该报失败让用户干瞪眼。
     */
    fun confirm(onDone: (Boolean) -> Unit) {
        val target = _state.value.picked ?: return onDone(false)
        val switched = playback.switchSource(origin, target)
        val id = playlistId
        if (id == null) {
            if (!switched) playback.playSong(target)
            return onDone(true)
        }
        viewModelScope.launch {
            val replaced = runCatching { library.replaceSong(id, origin, target) }
                .getOrDefault(false)
            if (!switched && !replaced) {
                playback.playSong(target)
            }
            onDone(true)
        }
    }
}
