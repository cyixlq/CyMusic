package top.cyixlq.cymusic.ui.boards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.Board
import top.cyixlq.cymusic.model.bean.Platform

data class BoardsUiState(
    val groups: List<BoardGroup> = emptyList(),
    val loading: Boolean = false,
    val error: Throwable? = null,
)

data class BoardGroup(val name: String?, val boards: List<Board>)

class BoardsViewModel(
    private val repository: PlatformRepository,
    private val fixedPlatform: Platform? = null,
) : ViewModel() {

    private var platform: Platform = fixedPlatform ?: SettingsStore(PreferenceStringStore).platform()

    private val _state = MutableStateFlow(BoardsUiState())
    val state: StateFlow<BoardsUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    /** 页面恢复时调用：设置页可能已切换平台（Q5、R3 验收 3）。 */
    fun syncPlatform() {
        if (fixedPlatform != null) return
        val stored = SettingsStore(PreferenceStringStore).platform()
        if (stored == platform) {
            if (_state.value.groups.isEmpty() && !_state.value.loading) refresh()
            return
        }
        platform = stored
        _state.value = BoardsUiState()
        refresh()
    }

    fun refresh() {
        if (_state.value.loading) return
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            runCatching { repository.boards(platform) }
                .onSuccess { boards ->
                    _state.value = BoardsUiState(
                        groups = boards.groupBy { it.group }
                            .map { (group, list) -> BoardGroup(group, list) },
                        loading = false,
                    )
                }
                .onFailure { error -> _state.value = _state.value.copy(loading = false, error = error) }
        }
    }
}
