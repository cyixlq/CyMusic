package top.cyixlq.cymusic.ui.download

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.bean.availableQualitiesOf

/**
 * 下载音质菜单（M4 只做入口与选择；实际下载在 M6）。
 *
 * 候选音质 = 歌曲声明 ∩ 本期可用（技术方案 4.3）。
 * 歌曲未声明任何可用音质时，退回"本期可用"全集，避免菜单为空——
 * 歌曲能否解析某音质只能在请求时得知（R4 需求 3），因此不在此处做最终判定。
 */
class DownloadQualityViewModel(private val song: Song) : ViewModel() {

    val qualities: List<Quality> =
        availableQualitiesOf(song.availableQualities).ifEmpty {
            Quality.entries.filter { it in AVAILABLE_QUALITIES }
        }

    private val _state = MutableStateFlow<DownloadUiState>(DownloadUiState.Idle)
    val state: StateFlow<DownloadUiState> = _state

    /** M6 接入真实下载；当前只记录用户的选择并保持在"待实现"状态。 */
    fun select(quality: Quality) {
        _state.value = DownloadUiState.PendingImplementation(quality)
    }

    fun clear() {
        _state.value = DownloadUiState.Idle
    }
}

sealed interface DownloadUiState {
    data object Idle : DownloadUiState
    data class PendingImplementation(val quality: Quality) : DownloadUiState
}
