package top.cyixlq.cymusic

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import top.cyixlq.cymusic.model.PLAYBACK_NOTIFICATION_CHANNEL_ID
import top.cyixlq.cymusic.model.PLATFORM
import top.cyixlq.cymusic.model.UA
import top.cyixlq.cymusic.model.USER_AGENT
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.cache.PlayCacheKeyFactory
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.source.PlayCacheKeys
import top.cyixlq.cymusic.source.PlayUrlResult
import top.cyixlq.cymusic.source.AndroidSourcePlatform
import top.cyixlq.cymusic.source.SourceEngine
import top.cyixlq.cymusic.source.buildMusicInfo
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.PlaybackRepository

class MusicPlayerService : MediaSessionService() {

    companion object {
        private const val TAG = "MusicPlayerService"
        private const val PLAYBACK_NOTIFICATION_ID = 1
        private const val PLAY_URL_TIMEOUT_MILLIS = 15_000L
        private const val PLAY_URI_SCHEME = "cymusic"
        private const val PLAY_URI_QUALITY_PARAM = "q"

        fun playCacheKey(uri: Uri): String? {
            if (uri.scheme != PLAY_URI_SCHEME) return null
            val platform = uri.host ?: return null
            val songId = uri.lastPathSegment ?: return null
            val quality = uri.getQueryParameter(PLAY_URI_QUALITY_PARAM) ?: return null
            return PlayCacheKeys.format(platform, songId, quality)
        }
    }

    private var sourceEngine: SourceEngine? = null

    /**
     * 服务级协程作用域。
     *
     * `SourceEngine.start()` 是**阻塞**的（最长等 10s 初始化），不能在主线程跑；
     * 之前用裸 `Thread { }.start()`，换成协程后：
     * - `onDestroy` 里 `cancel()` 一次即可，不需要再管理 Thread 引用；
     * - 服务销毁时未完成的启动会被结构化取消。
     */
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineName("MusicPlayerService"),
    )
    private var mediaSession: MediaSession? = null
    private var player: Player? = null
    private val resolvedPlayUrlByRid = ConcurrentHashMap<String, String>()

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        val engine = SourceEngine(AndroidSourcePlatform(applicationContext))
        sourceEngine = engine
        // 启动音源引擎（阻塞，最长 10s）：必须离开主线程。
        serviceScope.launch {
            // 引擎启动失败只是「拿不到播放地址」，不能让服务本身崩掉。
            // `try/catch` 而非 `runCatching`：Kotlin 2.5 起丢弃 Result 会告警。
            try {
                engine.start()
            } catch (error: Throwable) {
                CLog.w("MusicPlayerService", "source engine start failed", error)
            }
        }
        val httpDataSource = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setDefaultRequestProperties(
                mapOf(
                    "Sec-Ch-Ua" to UA,
                    "Sec-Ch-Ua-Platform" to PLATFORM
                )
            )
        val dataSourceFactory = ResolvingDataSource.Factory(httpDataSource, object : ResolvingDataSource.Resolver {
            override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
                val uri = dataSpec.uri
                val cacheKey = playCacheKey(uri) ?: return dataSpec
                CLog.d(
                    TAG,
                    "resolveDataSpec: key=$cacheKey, position=${dataSpec.position}, length=${dataSpec.length}"
                )
                val playUri = getCachedMusicPlayUrl(cacheKey)?.toUri() ?: return dataSpec
                CLog.d(TAG, "resolved DataSpec: key=$cacheKey, position=${dataSpec.position}, host=${playUri.host}")
                return dataSpec.withUri(playUri)
            }
        })
        // 缓存链（技术方案 7.4）：CacheDataSource 在外层，命中缓存时不进入解析器。
        val settingsStore = SettingsStore(PreferenceStringStore)
        val cache = MediaCache.get(applicationContext, settingsStore.effectiveCacheBytes())
        val writeEnabled = settingsStore.cacheWritesEnabled()
        val cachedDataSourceFactory = CacheDataSource.Factory()
            .setCache(cache)
            .setCacheKeyFactory(PlayCacheKeyFactory)
            .setUpstreamDataSourceFactory(dataSourceFactory)
            .setCacheWriteDataSinkFactory(
                if (writeEnabled) CacheDataSink.Factory().setCache(cache) else null,
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val localAwareDataSourceFactory = DataSource.Factory {
            LocalAwareDataSource(
                local = DefaultDataSource.Factory(applicationContext).createDataSource(),
                remote = cachedDataSourceFactory.createDataSource(),
            )
        }
        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                // 播放地址没解析出来时（URI 还是 cymusic:// 占位），重试多少次都是同一个结果。
                // 这里直接放弃重试，把错误交给 PlaybackRepository 立刻降级音质，避免白等约 5 秒。
                val unresolvedUri = generateSequence(loadErrorInfo.exception as Throwable?) { it.cause }
                    .filterIsInstance<HttpDataSource.HttpDataSourceException>()
                    .map { it.dataSpec.uri }
                    .firstOrNull { it.scheme == PLAY_URI_SCHEME }
                if (unresolvedUri != null) {
                    CLog.w(
                        TAG,
                        "Play URL unresolved for ${unresolvedUri.lastPathSegment}; skip retry and downgrade immediately"
                    )
                    return C.TIME_UNSET
                }
                val goneResponseException = generateSequence(loadErrorInfo.exception as Throwable?) { it.cause }
                    .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                    .firstOrNull { it.responseCode == 410 }
                if (goneResponseException != null) {
                    val failedUri = goneResponseException.dataSpec.uri.toString()
                    val failedHost = goneResponseException.dataSpec.uri.host
                    val invalidatedRids = invalidateCachedPlayUrls(failedUri)
                    return if (loadErrorInfo.errorCount == 1) {
                        CLog.w(
                            TAG,
                            "Playback HTTP 410: host=$failedHost, invalidatedRids=${invalidatedRids.joinToString().ifEmpty { "none" }}; retrying once"
                        )
                        0L
                    } else {
                        CLog.e(
                            TAG,
                            "Playback HTTP 410 persists after URL refresh: host=$failedHost, rid=${invalidatedRids.joinToString().ifEmpty { "unknown" }}; stop retrying"
                        )
                        C.TIME_UNSET
                    }
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }
        val exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(localAwareDataSourceFactory)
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

    private fun invalidateCachedPlayUrls(failedUri: String): List<String> {
        val matchingRids = resolvedPlayUrlByRid.entries
            .filter { it.key == failedUri || it.value == failedUri }
            .map { it.key }
        val ridsToRemove = when {
            matchingRids.isNotEmpty() -> matchingRids
            resolvedPlayUrlByRid.size == 1 -> resolvedPlayUrlByRid.keys.toList()
            else -> emptyList()
        }
        ridsToRemove.forEach { rid -> resolvedPlayUrlByRid.remove(rid) }
        if (ridsToRemove.isEmpty()) {
            CLog.w(
                TAG,
                "Could not match HTTP 410 URL to cached rid: host=${failedUri.toUri().host}, cachedCount=${resolvedPlayUrlByRid.size}"
            )
        }
        return ridsToRemove
    }

    private fun getCachedMusicPlayUrl(cacheKey: String): String? {
        resolvedPlayUrlByRid[cacheKey]?.let {
            CLog.d(TAG, "play URL cache hit: key=$cacheKey")
            return it
        }

        var resolvedByThisCall = false
        val playUrl = resolvedPlayUrlByRid.computeIfAbsent(cacheKey) { key ->
            resolvedByThisCall = true
            CLog.d(TAG, "play URL cache miss: key=$key")
            getMusicPlayUrl(key) ?: ""
        }
        if (!resolvedByThisCall) {
            CLog.d(TAG, "play URL cache populated by another resolver: key=$cacheKey")
        }
        if (playUrl.isBlank()) {
            resolvedPlayUrlByRid.remove(cacheKey, playUrl)
            return null
        }
        return playUrl
    }

    private fun getMusicPlayUrl(cacheKey: String): String? {
        val (platform, songId, quality) = PlayCacheKeys.parse(cacheKey) ?: return null
        val engine = sourceEngine ?: return null
        val song = PlaybackRepository.songMetadata(platform, songId) ?: run {
            CLog.w(TAG, "play URL skipped, song metadata missing: key=$cacheKey")
            return null
        }
        CLog.d(TAG, "resolve play URL via source engine: key=$cacheKey")
        val result = engine.resolve(platform, quality, buildMusicInfo(song), PLAY_URL_TIMEOUT_MILLIS)
        return when (result) {
            is PlayUrlResult.Success -> result.url
            PlayUrlResult.Timeout -> {
                CLog.w(TAG, "play URL timed out: key=$cacheKey")
                null
            }
            is PlayUrlResult.Failed -> {
                CLog.w(TAG, "play URL failed: key=$cacheKey, reason=${result.reason}")
                null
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
        mediaSession?.player?.let { PlaybackRepository.persistBeforeServiceStops(it) }
        super.onTaskRemoved(rootIntent)
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        sourceEngine?.shutdown()
        sourceEngine = null
        resolvedPlayUrlByRid.clear()
        mediaSession?.run {
            PlaybackRepository.persistBeforeServiceStops(player)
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
