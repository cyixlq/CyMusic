package top.cyixlq.cymusic.playback

import kotlinx.coroutines.flow.StateFlow
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.ui.PlaybackUi
import top.cyixlq.cymusic.utils.PlaybackRepository

/**
 * [PlaybackUi] 的 Android 实现：状态直接读宿主的桥接流（服务连接前也可用），
 * 动作转发给 `PlaybackRepository`（内部经 `withCoordinator` 排队）。
 */
object AndroidPlaybackUi : PlaybackUi {
    override val state: StateFlow<PlaybackState> get() = PlaybackRepository.state
    override val queueState: StateFlow<PlaybackQueueState> get() = PlaybackRepository.queueState

    override fun playSong(song: Song) = PlaybackRepository.playSong(song)
    override fun playSongs(songs: List<Song>) = PlaybackRepository.playSongs(songs)
    override fun addSongs(songs: List<Song>) = PlaybackRepository.addSongs(songs)
    override fun playNext(song: Song) = PlaybackRepository.playNext(song)
    override fun replaceSong(index: Int) = PlaybackRepository.replaceSong(index)
    override fun removeSong(index: Int) = PlaybackRepository.removeSong(index)
    override fun clearPlaylist() = PlaybackRepository.clearPlaylist()
    override fun togglePlayState() = PlaybackRepository.togglePlayState()
    override fun seekTo(position: Long) = PlaybackRepository.seekTo(position)
    override fun skipToPrevious() = PlaybackRepository.skipToPrevious()
    override fun skipToNext() = PlaybackRepository.skipToNext()
    override fun togglePlaybackMode() = PlaybackRepository.togglePlaybackMode()
    override fun switchSource(origin: Song, target: Song, quality: Quality): Boolean =
        PlaybackRepository.switchSource(origin, target, quality)
}
