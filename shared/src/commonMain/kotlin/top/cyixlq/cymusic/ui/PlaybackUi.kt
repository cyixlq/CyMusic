package top.cyixlq.cymusic.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.StateFlow
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackQueueState
import top.cyixlq.cymusic.playback.PlaybackState

/**
 * 共享 UI 对播放层的全部需求。
 *
 * 为什么不直接注入 `PlaybackCoordinator`：编排层在播放服务连上之后才存在，而
 * `state` / `queueState` 在连接前就要可读（宿主自己维护一份桥接流）。用这个接口
 * 把「状态源始终可用」与「动作需要编排层」分开，Android 侧适配器内部继续用
 * `withCoordinator { }` 排队。
 */
interface PlaybackUi {
    val state: StateFlow<PlaybackState>
    val queueState: StateFlow<PlaybackQueueState>

    fun playSong(song: Song)
    fun playSongs(songs: List<Song>)
    fun addSongs(songs: List<Song>)
    fun playNext(song: Song)
    fun replaceSong(index: Int)
    fun removeSong(index: Int)
    fun clearPlaylist()
    fun togglePlayState()
    fun seekTo(position: Long)
    fun skipToPrevious()
    fun skipToNext()
    fun togglePlaybackMode()
    fun switchSource(origin: Song, target: Song, quality: Quality): Boolean
}

val LocalPlaybackUi = staticCompositionLocalOf<PlaybackUi> {
    error("未提供 PlaybackUi：请在上层 CompositionLocalProvider 注入")
}
