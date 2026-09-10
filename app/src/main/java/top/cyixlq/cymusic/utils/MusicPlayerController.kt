package top.cyixlq.cymusic.utils

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import top.cyixlq.cymusic.CyMusicApp
import top.cyixlq.cymusic.MusicPlayerService
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.SongInfo

object MusicPlayerController {

    private var sessionToken: SessionToken? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _position = MutableStateFlow(0L)
    val position = _position.asStateFlow()

    private val _duration = MutableStateFlow(1L)
    val duration = _duration.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying = _isPlaying.asStateFlow()

    private val _currentPlayInfo: MutableStateFlow<PlayListItemInfo?> = MutableStateFlow(null)
    val currentPlayInfo = _currentPlayInfo.asStateFlow()

    private val mLrcMap = mutableMapOf<String, String>()
    private val _currentLrc: MutableStateFlow<String> = MutableStateFlow("")
    val currentLrc = _currentLrc.asStateFlow()

    private val _playList = MutableStateFlow<List<PlayListItemInfo>>(emptyList())
    val playlist = _playList.asStateFlow()

    private val _playMode = MutableStateFlow(PlayMode.SEQUENTIAL_ORDER)
    val playMode = _playMode.asStateFlow()

    private val progressUpdateCallbacks: MutableList<(Long) -> Unit> = mutableListOf()

    private val loopHandler: Handler = Handler(Looper.getMainLooper())
    private val timerRunnable = object : Runnable {
        override fun run() {
            _position.value = mediaController?.currentPosition ?: 0L
            for (callback in progressUpdateCallbacks) {
                callback(_position.value)
            }
            loopHandler.postDelayed(this, 100L)
        }
    }

    private fun initIfNeed(context: Context, callback: (MediaController) -> Unit) {
        var token = sessionToken
        if (token == null) {
            token = SessionToken(context, ComponentName(context, MusicPlayerService::class.java))
            sessionToken = token
        }
        if (controllerFuture == null) {
            controllerFuture = MediaController.Builder(context, token).buildAsync()
            controllerFuture?.addListener({
                // MediaController is available here with controllerFuture.get()
                mediaController = controllerFuture?.get()
                mediaController?.let {
                    it.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            _isPlaying.value = isPlaying
                            if (isPlaying) {
                                loopHandler.post(timerRunnable)
                            } else {
                                loopHandler.removeCallbacks(timerRunnable)
                            }
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_READY) {
                                _duration.value = it.duration
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            context.getString(R.string.play_error).toastShort()
                        }

                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            val playIndex = it.currentMediaItemIndex
                            if (_playList.value.isEmpty()) {
                                _currentPlayInfo.value = null
                                _currentLrc.value = ""
                            } else {
                                _currentPlayInfo.value = _playList.value[playIndex]
                                _currentLrc.value = mLrcMap[_currentPlayInfo.value?.rid] ?: ""
                            }
                            val duration = it.duration
                            if (duration > 0) {
                                _duration.value = duration
                            }
                        }

                        override fun onRepeatModeChanged(repeatMode: Int) {
                            if (!it.shuffleModeEnabled) {
                                _playMode.value = repeatMode
                            } else {
                                _playMode.value = PlayMode.SHUFFLE_ORDER
                            }
                        }

                        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                            if (shuffleModeEnabled) {
                                _playMode.value = PlayMode.SHUFFLE_ORDER
                            } else {
                                _playMode.value = it.repeatMode
                            }
                        }
                    })
                    callback(it)
                }
            }, MoreExecutors.directExecutor())
        }
    }

    private fun buildMediaItem(songInfo: SongInfo): MediaItem {
        val mediaMetadata = MediaMetadata.Builder()
            // 核心基础元数据（Media3内置标准键）
            .setTitle(songInfo.name) // 媒体标题
            .setArtist(songInfo.artist) // 歌手/艺术家
            .setIsPlayable(true) // 是否可播放
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC) // 媒体类型（音频/视频）
            .setArtworkUri(songInfo.pic.toUri())
            .build()
        val mediaItem = MediaItem.Builder()
            .setUri(songInfo.rid)
            .setMediaId(songInfo.rid)
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaMetadata(mediaMetadata)
            .build()
        return mediaItem
    }

    private fun controlMedia(callback: (MediaController) -> Unit) {
        val controller = mediaController
        if (controller != null) {
            callback(controller)
        } else {
            initIfNeed(CyMusicApp.instance) {
                callback(it)
            }
        }
    }

    fun playSong(songInfo: SongInfo) {
        if (_currentPlayInfo.value?.songInfo == songInfo) {
            return
        }

        controlMedia { player ->
            val mediaItem = buildMediaItem(songInfo)

            // 1. 确定插入位置：如果有正在播放的，插在下一首；否则插在开头(0)
            val currentIndex = player.currentMediaItemIndex
            val insertIndex = if (player.mediaItemCount > 0) currentIndex + 1 else 0

            // 2. 更新内存中的播放列表数据 (保持 UI 同步)
            _playList.value = _playList.value.toMutableList().apply {
                add(insertIndex, PlayListItemInfo.create(songInfo))
            }

            // 3. 操作播放器：插入、切换、准备、播放
            player.addMediaItem(insertIndex, mediaItem)
            player.seekTo(insertIndex, 0L) // 切换到刚插入的那一首
            player.prepare()
            player.play()

            _position.value = 0L
        }
    }

    fun playSongs(songs: List<SongInfo>) {
        _playList.value = songs.map {
            PlayListItemInfo.create(it)
        }.toList()
        val mediaItems = songs.map {
            buildMediaItem(it)
        }.toList()
        controlMedia {
            it.setMediaItems(mediaItems)
            it.prepare()
            it.play()
            _position.value = 0L
        }
    }

    fun addSongs(songs: List<SongInfo>) {
        _playList.value += songs.map {
            PlayListItemInfo.create(it)
        }.toList()
        val mediaItems = songs.map {
            buildMediaItem(it)
        }.toList()
        controlMedia {
            it.addMediaItems(mediaItems)
            it.prepare()
            it.play()
        }
    }

    fun replaceSong(index: Int) {
        controlMedia {
            it.seekTo(index, 0L)
        }
    }

    fun removeSong(index: Int) {
        controlMedia {
            it.removeMediaItem(index)
            _playList.value = _playList.value.filterIndexed { i, _ -> i != index }
        }
    }

    fun togglePlayState() {
        controlMedia {
            if (isPlaying.value) {
                it.pause()
            } else {
                it.play()
            }
        }
    }

    fun seekTo(progress: Long) {
        controlMedia {
            it.seekTo(progress)
        }
    }

    fun skipToPrevious() {
        controlMedia {
            it.seekToPreviousMediaItem()
        }
    }

    fun skipToNext() {
        controlMedia {
            it.seekToNextMediaItem()
        }
    }

    fun addProgressUpdateCallback(callback: (Long) -> Unit) {
        progressUpdateCallbacks.add(callback)
    }

    fun removeProgressUpdateCallback(callback: (Long) -> Unit) {
        progressUpdateCallbacks.remove(callback)
    }

    fun addLrc(rid: String, lrc: String) {
        if (!mLrcMap.contains(rid)) {
            mLrcMap[rid] = lrc
        }
        if (_currentPlayInfo.value?.rid == rid) {
            _currentLrc.value = lrc
        }
    }

    // 切换播放模式
    fun togglePlaybackMode() {
        controlMedia {
            val currentRepeatMode = it.repeatMode
            val isShuffleEnabled = it.shuffleModeEnabled
            when (currentRepeatMode) {
                // 当前是顺序播放 -> 切换到 列表循环
                Player.REPEAT_MODE_OFF if !isShuffleEnabled -> {
                    it.repeatMode = Player.REPEAT_MODE_ALL
                    it.shuffleModeEnabled = false
                }
                // 当前是列表循环 -> 切换到 单曲循环
                Player.REPEAT_MODE_ALL if !isShuffleEnabled -> {
                    it.repeatMode = Player.REPEAT_MODE_ONE
                    it.shuffleModeEnabled = false
                }
                // 当前是单曲循环 -> 切换到 随机播放
                Player.REPEAT_MODE_ONE -> {
                    it.repeatMode = Player.REPEAT_MODE_ALL
                    it.shuffleModeEnabled = true
                }
                // 当前是随机播放 -> 切换回 顺序播放
                else -> {
                    it.repeatMode = Player.REPEAT_MODE_OFF
                    it.shuffleModeEnabled = false
                }
            }
        }
    }

    fun release() {
        loopHandler.removeCallbacks(timerRunnable)
        progressUpdateCallbacks.clear()
    }
}