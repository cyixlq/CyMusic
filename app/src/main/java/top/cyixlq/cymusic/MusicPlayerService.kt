package top.cyixlq.cymusic

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.util.Random
import kotlinx.coroutines.runBlocking
import top.cyixlq.cymusic.model.BASE_URL
import top.cyixlq.cymusic.model.CODE_OK
import top.cyixlq.cymusic.model.PLAYBACK_NOTIFICATION_CHANNEL_ID
import top.cyixlq.cymusic.model.PLATFORM
import top.cyixlq.cymusic.model.UA
import top.cyixlq.cymusic.model.USER_AGENT
import top.cyixlq.cymusic.model.network.ApiManager
import top.cyixlq.cymusic.utils.PlaybackRepository

class MusicPlayerService : MediaSessionService() {

    companion object {
        private const val PLAYBACK_NOTIFICATION_ID = 1
    }

    private var mediaSession: MediaSession? = null
    private var player: Player? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val httpDataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to BASE_URL,
                    "Sec-Ch-Ua" to UA,
                    "Sec-Ch-Ua-Platform" to PLATFORM
                )
            )
        val dataSourceFactory = ResolvingDataSource.Factory(httpDataSource, object : ResolvingDataSource.Resolver {
            override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                val rid = dataSpec.uri.toString()
                val playUri = getMusicPlayUrl(rid).toUri()
                return dataSpec.withUri(playUri)
            }
        })
        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val isGoneResponse = generateSequence(loadErrorInfo.exception as Throwable?) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                    .any { it.responseCode == 410 }
                // 410 表示临时播放地址已失效；重试会再次通过 Resolver 获取新地址。
                return if (isGoneResponse && loadErrorInfo.errorCount == 1) {
                    0L
                } else {
                    super.getRetryDelayMsFor(loadErrorInfo)
                }
            }
        }
        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(dataSourceFactory)
                    .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
            )
            .build()
        val forwardingPlayer = object : ForwardingPlayer(exoPlayer) {
            override fun addMediaItem(index: Int, mediaItem: MediaItem) {
                val currentIndex = exoPlayer.currentMediaItemIndex
                super.addMediaItem(index, mediaItem)
                prioritizeInsertedItem(currentIndex, index)
            }

            override fun addMediaItems(index: Int, mediaItems: List<MediaItem>) {
                val currentIndex = exoPlayer.currentMediaItemIndex
                super.addMediaItems(index, mediaItems)
                if (mediaItems.isNotEmpty()) {
                    prioritizeInsertedItem(currentIndex, index)
                }
            }

            private fun prioritizeInsertedItem(currentIndex: Int, insertIndex: Int) {
                if (
                    exoPlayer.shuffleModeEnabled &&
                    currentIndex != C.INDEX_UNSET &&
                    insertIndex == currentIndex + 1
                ) {
                    this@MusicPlayerService.prioritizeNextInShuffleOrder(
                        exoPlayer = exoPlayer,
                        currentIndex = currentIndex,
                        nextIndex = insertIndex
                    )
                }
            }

            override fun seekToPrevious() {
                // 强制调用跳转到上一个媒体项，忽略 3 秒规则
                if (hasPreviousMediaItem()) {
                    seekToPreviousMediaItem()
                } else {
                    super.seekToPrevious()
                }
            }
        }
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()
        exoPlayer.setAudioAttributes(audioAttributes, true)

        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            // 如果需要，可以添加 flags 确保 Activity 启动行为符合预期
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE // Android 12+ 强制要求
        )
        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(pendingIntent)
            .build()
        this.player = forwardingPlayer
        setupMediaNotificationProvider()
    }

    @OptIn(UnstableApi::class)
    private fun prioritizeNextInShuffleOrder(
        exoPlayer: ExoPlayer,
        currentIndex: Int,
        nextIndex: Int
    ) {
        val timeline = exoPlayer.currentTimeline
        if (timeline.windowCount <= 1) return

        val shuffledIndices = ArrayList<Int>(timeline.windowCount)
        var windowIndex = timeline.getFirstWindowIndex(true)
        while (windowIndex != C.INDEX_UNSET) {
            shuffledIndices.add(windowIndex)
            windowIndex = timeline.getNextWindowIndex(
                windowIndex,
                Player.REPEAT_MODE_OFF,
                true
            )
        }
        if (shuffledIndices.size != timeline.windowCount) return

        val updatedOrder = moveNextIndexAfterCurrent(
            shuffledIndices = shuffledIndices,
            currentIndex = currentIndex,
            nextIndex = nextIndex
        )
        if (updatedOrder != shuffledIndices) {
            exoPlayer.setShuffleOrder(
                ShuffleOrder.DefaultShuffleOrder(
                    updatedOrder.toIntArray(),
                    Random().nextLong()
                )
            )
        }
    }

    private fun getMusicPlayUrl(rid: String): String {
        return runBlocking {
            try {
                val response = ApiManager.getApiService().getSongPlayInfo(rid)
                if (response.code == CODE_OK && response.data != null) {
                    PlaybackRepository.addLrc(rid, response.data.lrc)
                    return@runBlocking response.data.url
                }
                return@runBlocking ""
            } catch (_: Exception) {
                return@runBlocking ""
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun setupMediaNotificationProvider() {
        val notificationProvider = DefaultMediaNotificationProvider.Builder(applicationContext)
            .setNotificationId(PLAYBACK_NOTIFICATION_ID)
            .setChannelId(PLAYBACK_NOTIFICATION_CHANNEL_ID)
            .setChannelName(R.string.app_name)
            .build().apply {
                setSmallIcon(R.mipmap.ic_launcher_round)
            }
        setMediaNotificationProvider(notificationProvider)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    @OptIn(UnstableApi::class)
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        super.onDestroy()
    }
}

internal fun moveNextIndexAfterCurrent(
    shuffledIndices: List<Int>,
    currentIndex: Int,
    nextIndex: Int
): List<Int> {
    val currentPosition = shuffledIndices.indexOf(currentIndex)
    val nextPosition = shuffledIndices.indexOf(nextIndex)
    if (
        currentIndex == nextIndex ||
        currentPosition == -1 ||
        nextPosition == -1 ||
        nextPosition == currentPosition + 1
    ) {
        return shuffledIndices
    }

    val updatedOrder = shuffledIndices.toMutableList().apply {
        removeAt(nextPosition)
        add(indexOf(currentIndex) + 1, nextIndex)
    }
    return updatedOrder
}
