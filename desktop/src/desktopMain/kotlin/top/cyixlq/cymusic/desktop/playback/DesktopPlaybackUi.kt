package top.cyixlq.cymusic.desktop.playback

import kotlinx.coroutines.flow.StateFlow
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackQueueState
import top.cyixlq.cymusic.playback.PlaybackState
import top.cyixlq.cymusic.ui.PlaybackUi

/**
 * 桌面端的 [PlaybackUi]：直接转发给 `PlaybackCoordinator`。
 *
 * Android 那侧有一层「服务是否已连接」的排队逻辑，桌面没有这个概念——
 * VLCJ 引擎在进程启动时就建好了，编排层从第一帧起就可用。
 */
class DesktopPlaybackUi(private val host: DesktopPlaybackHost) : PlaybackUi {

    private val coordinator get() = host.coordinator

    override val state: StateFlow<PlaybackState> get() = coordinator.state
    override val queueState: StateFlow<PlaybackQueueState> get() = coordinator.queueState

    // 凡是「构造队列条目」的入口都必须走 host 的 IO 包装。
    //
    // 这些方法内部会逐首调用 `playUri`（桌面上是阻塞式的 QuickJS 解析，30s 超时）。
    // 直接在 UI 线程调用，点「全部播放」会分出几十上百次串行解析，整个窗口卡死；
    // 单曲点击也会卡顿一下。播放控制（暂停/上一首等）不解析地址，留在原地即可。
    override fun playSong(song: Song) = host.playSong(song)
    override fun playSongs(songs: List<Song>) = host.playSongs(songs)
    override fun addSongs(songs: List<Song>) = host.addSongs(songs)
    override fun playNext(song: Song) = host.playNext(song)

    override fun replaceSong(index: Int) = coordinator.replaceSong(index)
    override fun removeSong(index: Int) = coordinator.removeSong(index)
    override fun clearPlaylist() = coordinator.clearPlaylist()
    override fun togglePlayState() = coordinator.togglePlayState()
    override fun seekTo(position: Long) = coordinator.seekTo(position)
    override fun skipToPrevious() = coordinator.skipToPrevious()
    override fun skipToNext() = coordinator.skipToNext()
    override fun togglePlaybackMode() = coordinator.togglePlaybackMode()
    override fun switchSource(origin: Song, target: Song): Boolean =
        coordinator.switchSource(origin, target)
}
