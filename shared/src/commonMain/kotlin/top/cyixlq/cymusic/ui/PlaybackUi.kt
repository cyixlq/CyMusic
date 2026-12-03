package top.cyixlq.cymusic.ui

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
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

/**
 * 默认实现：状态恒为空、动作全为空操作。
 *
 * 存在的意义是让共享组件能在预览与测试里独立渲染（大量截图测试直接 setContent，
 * 不会注入应用级依赖）。生产环境由 AppNav 覆盖成真实实现，缺注入不会静默降级——
 * 只有「什么都没在播」这一种中性表现。
 */
private object EmptyPlaybackUi : PlaybackUi {
    override val state: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
    override val queueState: StateFlow<PlaybackQueueState> = MutableStateFlow(PlaybackQueueState())

    override fun playSong(song: Song) = Unit
    override fun playSongs(songs: List<Song>) = Unit
    override fun addSongs(songs: List<Song>) = Unit
    override fun playNext(song: Song) = Unit
    override fun replaceSong(index: Int) = Unit
    override fun removeSong(index: Int) = Unit
    override fun clearPlaylist() = Unit
    override fun togglePlayState() = Unit
    override fun seekTo(position: Long) = Unit
    override fun skipToPrevious() = Unit
    override fun skipToNext() = Unit
    override fun togglePlaybackMode() = Unit
    override fun switchSource(origin: Song, target: Song, quality: Quality): Boolean = false
}

val LocalPlaybackUi = staticCompositionLocalOf<PlaybackUi> { EmptyPlaybackUi }
