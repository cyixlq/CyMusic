package top.cyixlq.cymusic

import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import top.cyixlq.cymusic.model.CODE_OK
import top.cyixlq.cymusic.model.PLAYBACK_NOTIFICATION_CHANNEL_ID
import top.cyixlq.cymusic.model.network.ApiManager
import top.cyixlq.cymusic.utils.MusicPlayerController

class MusicPlayerService : MediaSessionService() {

    companion object {
        private const val TAG = "MusicPlayerService"
        private const val PLAYBACK_NOTIFICATION_ID = 1
    }

    private var mediaSession: MediaSession? = null
    private var player: Player? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val httpDataSource = DefaultHttpDataSource.Factory()
        val dataSourceFactory = ResolvingDataSource.Factory(httpDataSource, object : ResolvingDataSource.Resolver {
            override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                val rid = dataSpec.uri.toString()
                Log.d(TAG, "resolveDataSpec: $rid")
                val playUri = getMusicPlayUrl(rid).toUri()
                return dataSpec.withUri(playUri)
            }
        })
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSourceFactory))
            .build()
        val forwardingPlayer = object : ForwardingPlayer(player) {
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
        player.setAudioAttributes(audioAttributes, true)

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

    private fun getMusicPlayUrl(rid: String): String {
        return runBlocking {
            try {
                val response = ApiManager.getApiService().getSongPlayInfo(rid)
                if (response.code == CODE_OK && response.data != null) {
                    MusicPlayerController.addLrc(rid, response.data.lrc)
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
        MusicPlayerController.release()
        super.onDestroy()
    }
}
