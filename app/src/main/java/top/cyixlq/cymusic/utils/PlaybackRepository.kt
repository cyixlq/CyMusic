package top.cyixlq.cymusic.utils

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.net.Uri
import androidx.annotation.Keep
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
import com.google.gson.annotations.SerializedName
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import top.cyixlq.cymusic.MusicPlayerService
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformRegistry

/** Application-scoped facade for the MediaSession owned by [MusicPlayerService]. */
object PlaybackRepository {
    private const val TAG = "PlaybackRepository"
    private const val EXTRA_PLATFORM = "top.cyixlq.cymusic.extra.PLATFORM"
    private const val EXTRA_SONG_ID = "top.cyixlq.cymusic.extra.SONG_ID"
    private const val EXTRA_QUALITY = "top.cyixlq.cymusic.extra.QUALITY"
    private const val EXTRA_NAME = "top.cyixlq.cymusic.extra.NAME"
    private const val EXTRA_ARTIST = "top.cyixlq.cymusic.extra.ARTIST"
    private const val EXTRA_COVER = "top.cyixlq.cymusic.extra.COVER"
    private const val EXTRA_AVAILABLE_QUALITIES = "top.cyixlq.cymusic.extra.AVAILABLE_QUALITIES"
    private const val EXTRA_PLATFORM_EXTRA = "top.cyixlq.cymusic.extra.PLATFORM_EXTRA"
    private const val EXTRA_LOCAL_URI = "top.cyixlq.cymusic.extra.LOCAL_URI"
    private const val POSITION_UPDATE_INTERVAL_MS = 500L
    private const val SNAPSHOT_SAVE_INTERVAL_MS = 5_000L
    private const val SKIP_AFTER_FAILURE_MILLIS = 5_000L
    private const val PLAYBACK_SNAPSHOT_KEY = "playback_snapshot_v2"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lyricsBySongKey = ConcurrentHashMap<String, String>()
    private val lyricLoadsInFlight = ConcurrentHashMap.newKeySet<String>()
    private val songMetadataByKey = ConcurrentHashMap<String, Song>()

    fun songMetadata(platform: String, songId: String): Song? =
        songMetadataByKey["$platform:$songId"]
    private val snapshotVersion = AtomicLong()
    private val snapshotPersistenceLock = Any()
    private val pendingCommands = ArrayDeque<(MediaController) -> Unit>()
    private var cachedPersistedSongs: List<PersistedSong>? = null

    private var lastSnapshotSavedAt = 0L

    private var appContext: Context? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _queueState = MutableStateFlow(PlaybackQueueState())
    val queueState: StateFlow<PlaybackQueueState> = _queueState.asStateFlow()

    private val positionUpdater = object : Runnable {
        override fun run() {
            val controller = mediaController
            if (controller?.isPlaying == true) {
                _state.update { it.copy(position = controller.currentPosition.coerceAtLeast(0L)) }
                if (SystemClock.elapsedRealtime() - lastSnapshotSavedAt >= SNAPSHOT_SAVE_INTERVAL_MS) {
                    persistSnapshot(controller)
                }
                mainHandler.postDelayed(this, POSITION_UPDATE_INTERVAL_MS)
            }
        }
    }

    /** Connect once for the lifetime of the application; the service remains the player owner. */
    fun initialize(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { initialize(context) }
            return
        }
        appContext = context.applicationContext
    }

    fun connect() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { connect() }
            return
        }
        connectIfNeeded()
    }

    fun persistBeforeServiceStops(player: Player) {
        persistSnapshot(player, refreshSongs = true, commitImmediately = true)
    }

    private fun connectIfNeeded() {
        if (mediaController != null || controllerFuture != null) return
        val context = appContext ?: return
        val token = SessionToken(context, ComponentName(context, MusicPlayerService::class.java))
        val future = try {
            MediaController.Builder(context, token)
                .setListener(controllerListener)
                .buildAsync()
        } catch (exception: Exception) {
            CLog.e(TAG, "Unable to connect to playback service", exception)
            return
        }
        controllerFuture = future
        future.addListener({
            scope.launch {
                if (controllerFuture !== future) return@launch
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    if (controller.mediaItemCount == 0) restoreSnapshot(controller)
                    syncState(controller)
                    if (controller.isPlaying) startPositionUpdates()
                    while (pendingCommands.isNotEmpty()) {
                        pendingCommands.removeFirst().invoke(controller)
                    }
                } catch (exception: Exception) {
                    CLog.e(TAG, "Playback service connection failed", exception)
                    controllerFuture = null
                    pendingCommands.clear()
                }
            }
        }, MoreExecutors.directExecutor())
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (mediaController !== controller) return
            mediaController = null
            controllerFuture = null
            mainHandler.removeCallbacks(positionUpdater)
            _state.value = PlaybackState()
            _queueState.value = PlaybackQueueState()
            cachedPersistedSongs = null
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState(player)
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                val currentItem = player.currentMediaItem?.toPlaylistItemInfo()
                currentItem?.song?.let(::ensureLyricLoaded)
                // 缓存淘汰时跳过当前播放的歌曲（技术方案 8.3）。
                MediaCache.protectCurrentSong(currentItem?.cacheKey)
            }
            val timelineChanged = events.contains(Player.EVENT_TIMELINE_CHANGED)
            persistSnapshot(
                player,
                refreshSongs = timelineChanged,
                commitImmediately = timelineChanged ||
                    events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)
            )
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startPositionUpdates()
            } else {
                mainHandler.removeCallbacks(positionUpdater)
            }
            mediaController?.let {
                syncState(it)
                persistSnapshot(it, commitImmediately = !isPlaying)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val controller = mediaController
            if (controller != null && retryWithLowerQuality(controller)) return
            val message = appContext?.getString(R.string.play_error) ?: error.message
            _state.update { it.copy(errorMessage = message) }
            message?.toastShort()
            controller?.let(::skipAfterFailedPlayback)
        }
    }

    /**
     * 当前音质解析失败时，按 [DOWNGRADE_ORDER] 逐级降级重试：只尝试歌曲真实可用、且低于当前音质的档位。
     * 替换的是当前媒体项本身，因此返回 true 表示已发起重试，调用方不再报错。
     */
    private fun retryWithLowerQuality(player: Player): Boolean {
        val current = player.currentMediaItem ?: return false
        val info = current.toPlaylistItemInfo() ?: return false
        val currentQuality = info.quality?.let { id -> Quality.entries.firstOrNull { it.id == id } } ?: return false
        val next = nextLowerQuality(currentQuality, info.song.availableQualities)
        if (next == null) {
            CLog.w(TAG, "playback failed at ${currentQuality.id}; no lower quality left for ${info.songKey}")
            return false
        }
        CLog.i(TAG, "playback failed at ${currentQuality.id}; retry ${info.songKey} at ${next.id}")
        val index = player.currentMediaItemIndex
        player.replaceMediaItem(index, buildMediaItem(info.song, next))
        player.prepare()
        player.play()
        return true
    }

    /** 全部音质失败后：有下一首则 5 秒后切过去，否则暂停，避免一直报错循环。 */
    private fun skipAfterFailedPlayback(controller: Player) {
        if (controller.hasNextMediaItem()) {
            mainHandler.postDelayed({
                if (controller.hasNextMediaItem()) controller.seekToNextMediaItem()
            }, SKIP_AFTER_FAILURE_MILLIS)
        } else {
            controller.pause()
        }
    }

    private fun startPositionUpdates() {
        mainHandler.removeCallbacks(positionUpdater)
        mainHandler.post(positionUpdater)
    }

    private fun syncState(player: Player) {
        val playlist = (0 until player.mediaItemCount).mapNotNull { index ->
            player.getMediaItemAt(index).toPlaylistItemInfo()
        }
        val currentItem = player.currentMediaItem?.toPlaylistItemInfo()
        val duration = player.duration.takeUnless { it == C.TIME_UNSET }?.coerceAtLeast(0L) ?: 0L
        val playMode = when {
            player.shuffleModeEnabled -> PlayMode.SHUFFLE_ORDER
            else -> player.repeatMode
        }
        _queueState.value = PlaybackQueueState(
            currentPlayInfo = currentItem,
            playlist = playlist
        )
        _state.update {
            it.copy(
                currentPlayInfo = currentItem,
                currentLrc = currentItem?.let { item -> lyricsBySongKey[item.songKey] }.orEmpty(),
                playlist = playlist,
                isPlaying = player.isPlaying,
                position = player.currentPosition.coerceAtLeast(0L),
                duration = duration,
                playbackState = player.playbackState,
                playMode = playMode,
                errorMessage = null
            )
        }
    }

    private fun persistSnapshot(
        player: Player,
        refreshSongs: Boolean = false,
        commitImmediately: Boolean = false,
        allowEmptySnapshot: Boolean = false
    ) {
        val mediaItemCount = player.mediaItemCount
        if (mediaItemCount == 0 && !allowEmptySnapshot && hasSavedSongs()) {
            CLog.w(TAG, "persistSnapshot: ignored empty player timeline; preserving saved playlist")
            return
        }

        val currentIndex = player.currentMediaItemIndex
        val cachedSongs = cachedPersistedSongs
        val songs = if (!refreshSongs && cachedSongs != null) {
            cachedSongs
        } else {
            val refreshedSongs = (0 until mediaItemCount).mapNotNull { index ->
                player.getMediaItemAt(index).toPlaylistItemInfo()?.let { item ->
                    val song = item.song
                    PersistedSong(
                        platform = song.platform.id,
                        id = song.id,
                        quality = item.quality.orEmpty(),
                        name = song.name,
                        artist = song.artist,
                        cover = song.cover.orEmpty(),
                        availableQualities = song.availableQualities.map { it.id },
                        extra = song.extra,
                        localUri = song.localUri.orEmpty(),
                    )
                }
            }
            if (mediaItemCount > 0 && refreshedSongs.size != mediaItemCount) {
                CLog.e(
                    TAG,
                    "persistSnapshot: skipped because song metadata is missing for $mediaItemCount media items"
                )
                return
            }
            refreshedSongs.also { cachedPersistedSongs = it }
        }
        if (mediaItemCount > 0 && songs.size != mediaItemCount) {
            CLog.e(
                TAG,
                "persistSnapshot: skipped because cached songs=${songs.size}, mediaItems=$mediaItemCount"
            )
            return
        }

        val snapshot = PlaybackSnapshot(
            songs = songs,
            currentIndex = if (mediaItemCount == 0) 0 else currentIndex.coerceIn(0, mediaItemCount - 1),
            position = if (mediaItemCount == 0) 0L else player.currentPosition.coerceAtLeast(0L),
            repeatMode = player.repeatMode,
            shuffleEnabled = player.shuffleModeEnabled
        )
        lastSnapshotSavedAt = SystemClock.elapsedRealtime()
        val version = snapshotVersion.incrementAndGet()
        val writeSnapshot = {
            val json = GsonUtil.toJson(snapshot)
            synchronized(snapshotPersistenceLock) {
                if (snapshotVersion.get() == version) {
                    if (PreferenceManager.putStringSync(PLAYBACK_SNAPSHOT_KEY, json)) {
                        if (commitImmediately) {
                            CLog.d(
                                TAG,
                                "persistSnapshot: committed songs=${songs.size}, currentIndex=${snapshot.currentIndex}, positionMs=${snapshot.position}"
                            )
                        }
                    } else {
                        CLog.e(TAG, "persistSnapshot: SharedPreferences commit failed")
                    }
                }
            }
        }
        if (commitImmediately) {
            writeSnapshot()
        } else {
            scope.launch(Dispatchers.IO) { writeSnapshot() }
        }
    }

    private fun hasSavedSongs(): Boolean {
        if (!cachedPersistedSongs.isNullOrEmpty()) return true
        val json = PreferenceManager.getString(PLAYBACK_SNAPSHOT_KEY, "")
        if (json.isBlank()) return false
        return GsonUtil.fromJson<PlaybackSnapshot>(json)?.songs?.isNotEmpty() == true
    }

    private fun restoreSnapshot(player: MediaController) {
        val json = PreferenceManager.getString(PLAYBACK_SNAPSHOT_KEY, "")
        if (json.isBlank()) {
            CLog.w(TAG, "restoreSnapshot: no saved playback snapshot")
            return
        }
        val snapshot = GsonUtil.fromJson<PlaybackSnapshot>(json) ?: run {
            CLog.e(TAG, "restoreSnapshot: saved playback snapshot is invalid")
            return
        }

        player.repeatMode = snapshot.repeatMode.takeIf {
            it == Player.REPEAT_MODE_OFF || it == Player.REPEAT_MODE_ONE || it == Player.REPEAT_MODE_ALL
        } ?: Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = snapshot.shuffleEnabled
        if (snapshot.songs.isEmpty()) {
            CLog.d(TAG, "restoreSnapshot: saved playlist is empty")
            return
        }

        val restorable = snapshot.songs.mapIndexedNotNull { index, persisted ->
            val platform = Platform.entries.firstOrNull { it.id == persisted.platform } ?: return@mapIndexedNotNull null
            val quality = Quality.entries.firstOrNull { it.id == persisted.quality } ?: return@mapIndexedNotNull null
            index to buildMediaItem(
                Song(
                    platform = platform,
                    id = persisted.id,
                    name = persisted.name,
                    artist = persisted.artist,
                    album = null,
                    duration = 0L,
                    cover = persisted.cover.takeIf { it.isNotBlank() },
                    availableQualities = persisted.availableQualities.mapNotNull { id ->
                        Quality.entries.firstOrNull { it.id == id }
                    },
                    extra = persisted.extra,
                    localUri = persisted.localUri.takeIf { it.isNotBlank() },
                ),
                quality,
            )
        }
        if (restorable.isEmpty()) {
            CLog.w(TAG, "restoreSnapshot: no restorable songs after validation")
            return
        }
        val savedIndex = snapshot.currentIndex.coerceIn(0, snapshot.songs.lastIndex)
        val restoredIndex = restorable.indexOfFirst { (originalIndex, _) -> originalIndex >= savedIndex }
            .takeIf { it >= 0 } ?: restorable.lastIndex
        val mediaItems = restorable.map { it.second }
        CLog.d(
            TAG,
            "restoreSnapshot: restored=${mediaItems.size}/${snapshot.songs.size}, currentIndex=$restoredIndex, positionMs=${snapshot.position}, preparePaused=true"
        )
        player.setMediaItems(mediaItems, restoredIndex, snapshot.position.coerceAtLeast(0L))
        player.pause()
        // 恢复后预加载当前歌曲以获取时长，但保持暂停，不自动播放。
        player.prepare()
        player.pause()
        persistSnapshot(player, refreshSongs = true, commitImmediately = true)
    }

    private fun MediaItem.toPlaylistItemInfo(): PlayListItemInfo? {
        val extras = mediaMetadata.extras ?: return null
        val platform = extras.getString(EXTRA_PLATFORM)?.let { id -> Platform.entries.firstOrNull { it.id == id } } ?: return null
        val songId = extras.getString(EXTRA_SONG_ID) ?: return null
        val song = Song(
            platform = platform,
            id = songId,
            name = extras.getString(EXTRA_NAME).orEmpty(),
            artist = extras.getString(EXTRA_ARTIST).orEmpty(),
            album = null,
            duration = 0L,
            cover = extras.getString(EXTRA_COVER)?.takeIf { it.isNotBlank() },
            availableQualities = extras.getString(EXTRA_AVAILABLE_QUALITIES).qualitiesOf(),
            extra = extras.getString(EXTRA_PLATFORM_EXTRA).extraOf(),
            localUri = extras.getString(EXTRA_LOCAL_URI)?.takeIf { it.isNotBlank() },
        )
        return PlayListItemInfo(
            key = mediaId,
            song = song,
            quality = extras.getString(EXTRA_QUALITY),
        )
    }

    private fun String?.qualitiesOf(): List<Quality> {
        if (isNullOrBlank()) return emptyList()
        val ids = GsonUtil.fromJsonByToken<List<String>>(this).orEmpty()
        return ids.mapNotNull { id -> Quality.entries.firstOrNull { it.id == id } }
    }

    private fun String?.extraOf(): Map<String, String> {
        if (isNullOrBlank()) return emptyMap()
        return GsonUtil.fromJsonByToken<Map<String, String>>(this).orEmpty()
    }

    private fun playUri(song: Song, quality: Quality) =
        Uri.Builder()
            .scheme("cymusic")
            .authority(song.platform.id)
            .appendPath(song.id)
            .appendQueryParameter("q", quality.id)
            .build()

    private fun buildMediaItem(song: Song, quality: Quality): MediaItem {
        songMetadataByKey["${song.platform.id}:${song.id}"] = song
        val extras = Bundle().apply {
            putString(EXTRA_PLATFORM, song.platform.id)
            putString(EXTRA_SONG_ID, song.id)
            putString(EXTRA_QUALITY, quality.id)
            putString(EXTRA_NAME, song.name)
            putString(EXTRA_ARTIST, song.artist)
            putString(EXTRA_COVER, song.cover.orEmpty())
            putString(EXTRA_AVAILABLE_QUALITIES, GsonUtil.toJson(song.availableQualities.map { it.id }))
            putString(EXTRA_PLATFORM_EXTRA, GsonUtil.toJson(song.extra))
            putString(EXTRA_LOCAL_URI, song.localUri.orEmpty())
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(song.name)
            .setArtist(song.artist)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setArtworkUri(song.cover?.toUri())
            .setExtras(extras)
            .build()
        val uri = song.localUri?.toUri() ?: playUri(song, quality)
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaId(UUID.randomUUID().toString())
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun dispatch(command: (MediaController) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { dispatch(command) }
            return
        }
        val controller = mediaController
        if (controller != null) {
            command(controller)
        } else {
            pendingCommands.addLast(command)
            connectIfNeeded()
        }
    }

    fun defaultQuality(): Quality = SettingsStore(PreferenceStringStore).quality()

    fun playSong(song: Song) = playSong(song, defaultQuality())

    fun playSongs(songs: List<Song>) = playSongs(songs, defaultQuality())

    fun addSongs(songs: List<Song>) = addSongs(songs, defaultQuality())

    fun playNext(song: Song) = playNext(song, defaultQuality())

    fun playSong(song: Song, quality: Quality) {
        if (state.value.currentPlayInfo?.songKey == "${song.platform.id}:${song.id}") return
        val mediaItem = buildMediaItem(song, quality)
        dispatch { player ->
            val insertIndex = if (player.mediaItemCount > 0) {
                (player.currentMediaItemIndex + 1).coerceAtLeast(0)
            } else {
                0
            }
            player.addMediaItem(insertIndex, mediaItem)
            player.seekTo(insertIndex, 0L)
            player.prepare()
            player.play()
        }
    }

    fun playSongs(songs: List<Song>, quality: Quality) {
        val mediaItems = songs.map { buildMediaItem(it, quality) }
        dispatch { player ->
            player.setMediaItems(mediaItems)
            if (mediaItems.isNotEmpty()) {
                player.prepare()
                player.play()
            } else {
                persistSnapshot(
                    player,
                    refreshSongs = true,
                    commitImmediately = true,
                    allowEmptySnapshot = true
                )
            }
        }
    }

    fun addSongs(songs: List<Song>, quality: Quality) {
        if (songs.isEmpty()) return
        val mediaItems = songs.map { buildMediaItem(it, quality) }
        dispatch { player ->
            player.addMediaItems(mediaItems)
        }
    }

    fun playNext(song: Song, quality: Quality) {
        val mediaItem = buildMediaItem(song, quality)
        dispatch { player ->
            val wasEmpty = player.mediaItemCount == 0
            val insertIndex = if (wasEmpty) {
                0
            } else {
                (player.currentMediaItemIndex + 1).coerceAtLeast(0)
            }
            player.addMediaItem(insertIndex, mediaItem)
            if (wasEmpty) {
                player.prepare()
                player.play()
            }
        }
    }

    fun replaceSong(index: Int) {
        dispatch { player ->
            if (index in 0 until player.mediaItemCount) player.seekTo(index, 0L)
        }
    }

    fun removeSong(index: Int) {
        dispatch { player ->
            if (index in 0 until player.mediaItemCount) {
                val removesLastSong = player.mediaItemCount == 1
                player.removeMediaItem(index)
                if (removesLastSong) {
                    persistSnapshot(
                        player,
                        refreshSongs = true,
                        commitImmediately = true,
                        allowEmptySnapshot = true
                    )
                }
            }
        }
    }

    fun clearPlaylist() {
        dispatch { player ->
            player.pause()
            player.clearMediaItems()
            persistSnapshot(
                player,
                refreshSongs = true,
                commitImmediately = true,
                allowEmptySnapshot = true
            )
        }
    }

    fun togglePlayState() {
        dispatch { player ->
            if (player.playWhenReady) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                    player.prepare()
                }
                player.play()
            }
        }
    }

    fun seekTo(position: Long) {
        val targetPosition = position.coerceAtLeast(0L)
        val songKey = state.value.currentPlayInfo?.songKey ?: "unknown"
        CLog.d(TAG, "seekTo requested: songKey=$songKey, positionMs=$targetPosition")
        dispatch { player -> player.seekTo(targetPosition) }
    }

    fun skipToPrevious() {
        dispatch { it.seekToPrevious() }
    }

    fun skipToNext() {
        dispatch { it.seekToNextMediaItem() }
    }

    fun togglePlaybackMode() {
        dispatch { player ->
            when {
                player.shuffleModeEnabled -> {
                    player.repeatMode = Player.REPEAT_MODE_OFF
                    player.shuffleModeEnabled = false
                }
                player.repeatMode == Player.REPEAT_MODE_OFF -> {
                    player.repeatMode = Player.REPEAT_MODE_ALL
                }
                player.repeatMode == Player.REPEAT_MODE_ALL -> {
                    player.repeatMode = Player.REPEAT_MODE_ONE
                }
                else -> {
                    player.repeatMode = Player.REPEAT_MODE_ALL
                    player.shuffleModeEnabled = true
                }
            }
        }
    }

    private fun ensureLyricLoaded(song: Song) {
        val songKey = "${song.platform.id}:${song.id}"
        if (lyricsBySongKey.containsKey(songKey)) return
        if (!lyricLoadsInFlight.add(songKey)) return
        scope.launch(Dispatchers.IO) {
            try {
                val api = PlatformRegistry.find(song.platform) ?: return@launch
                api.lyric(song)?.let { lrc -> addLrc(songKey, lrc) }
            } catch (_: Exception) {
                // 歌词缺失不影响播放，下次切回该歌曲时会重试。
            } finally {
                lyricLoadsInFlight.remove(songKey)
            }
        }
    }

    fun addLrc(songKey: String, lrc: String) {
        lyricsBySongKey[songKey] = lrc
        scope.launch {
            val current = _state.value.currentPlayInfo
            if (current?.songKey == songKey) {
                _state.update { it.copy(currentLrc = lrc) }
            }
        }
    }
}

data class PlaybackQueueState(
    val currentPlayInfo: PlayListItemInfo? = null,
    val playlist: List<PlayListItemInfo> = emptyList()
)

data class PlaybackState(
    val currentPlayInfo: PlayListItemInfo? = null,
    val currentLrc: String = "",
    val playlist: List<PlayListItemInfo> = emptyList(),
    val isPlaying: Boolean = false,
    val position: Long = 0L,
    val duration: Long = 0L,
    val playbackState: Int = Player.STATE_IDLE,
    val playMode: Int = PlayMode.SEQUENTIAL_ORDER,
    val errorMessage: String? = null
)

/** 播放失败时的降级顺序（高到低）；`flac24bit` 全平台不可用，不参与。 */
private val DOWNGRADE_ORDER = listOf(Quality.FLAC, Quality.K320, Quality.K128)

/**
 * 在降级顺序中，取比 [current] 更低且歌曲实际可用的第一个音质；没有则返回 null。
 * 不会回升到更高音质，当前音质不在降级顺序中时同样返回 null。
 */
internal fun nextLowerQuality(current: Quality, available: List<Quality>): Quality? =
    DOWNGRADE_ORDER
        .dropWhile { it != current }
        .drop(1)
        .firstOrNull { it in available }

@Keep
private data class PlaybackSnapshot(
    @SerializedName(value = "songs", alternate = ["a"])
    val songs: List<PersistedSong> = emptyList(),
    @SerializedName(value = "currentIndex", alternate = ["b"])
    val currentIndex: Int = 0,
    @SerializedName(value = "position", alternate = ["c"])
    val position: Long = 0L,
    @SerializedName(value = "repeatMode", alternate = ["d"])
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    @SerializedName(value = "shuffleEnabled", alternate = ["e"])
    val shuffleEnabled: Boolean = false
)

@Keep
private data class PersistedSong(
    @SerializedName(value = "platform")
    val platform: String = "",
    @SerializedName(value = "id")
    val id: String = "",
    @SerializedName(value = "quality")
    val quality: String = "",
    @SerializedName(value = "name")
    val name: String = "",
    @SerializedName(value = "artist")
    val artist: String = "",
    @SerializedName(value = "cover")
    val cover: String = "",
    @SerializedName(value = "availableQualities")
    val availableQualities: List<String> = emptyList(),
    @SerializedName(value = "extra")
    val extra: Map<String, String> = emptyMap(),
    @SerializedName(value = "localUri")
    val localUri: String = "",
)
