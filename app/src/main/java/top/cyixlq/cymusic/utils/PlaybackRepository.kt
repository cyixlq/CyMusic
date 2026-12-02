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
import top.cyixlq.cymusic.playback.Media3PlayerEngine
import top.cyixlq.cymusic.playback.PlayerEngine
import top.cyixlq.cymusic.playback.PlayerEngineHolder
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.data.repository.EmbeddedLyricReader
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.repository.shouldReplaceQueueEntry
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.model.bean.isLocalFile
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
                    // 把 Media3 控制器包装成跨平台引擎，供共享层与后续 UI 复用。
                    PlayerEngineHolder.install(Media3PlayerEngine(controller))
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
            PlayerEngineHolder.install(null)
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
            // 本地文件被删：换音质也没用，直接提示并跳到下一首。
            if (controller != null && reportMissingLocalFile(controller, error)) return
            // 优先降级：只要能再降一档就继续试，不判失败、不切歌。
            if (controller != null && retryWithLowerQuality(controller)) return
            // 所有音质都拿不到有效地址：判播放失败，提示后切下一首。
            reportPlaybackFailure(controller, error)
        }
    }

    /**
     * 当前音质解析失败时，按 [DOWNGRADE_ORDER] 逐级降级重试。
     *
     * 每首歌失败后都要把降级顺序走完才算失败：平台声明的 `availableQualities` 并不可靠
     * （曾出现声明 320k 但解析不出地址），因此没有更低的**已声明**档位时仍会兜底尝试
     * 更低档，不能凭声明集合提前放弃。替换的是当前媒体项本身，返回 true 表示已发起重试。
     *
     * 本地文件不走这条路：音质是平台概念，本地文件只有一个源，降级没有意义。
     */
    private fun retryWithLowerQuality(player: Player): Boolean {
        val current = player.currentMediaItem ?: return false
        val info = current.toPlaylistItemInfo() ?: return false
        if (info.song.isLocalFile) return false
        val currentQuality = info.quality?.let { id -> Quality.entries.firstOrNull { it.id == id } } ?: return false
        val next = nextLowerQuality(currentQuality, info.song.availableQualities)
        if (next == null) {
            CLog.w(TAG, "playback failed at ${currentQuality.id}; all qualities exhausted for ${info.songKey}")
            return false
        }
        CLog.i(TAG, "playback failed at ${currentQuality.id}; retry ${info.songKey} at ${next.id}")
        val index = player.currentMediaItemIndex
        player.replaceMediaItem(index, buildMediaItem(info.song, next))
        player.prepare()
        player.play()
        return true
    }

    /**
     * 本地音频文件已被删除（用户在文件管理里删了、或从下载列表勾选「同时删除本地文件」）。
     *
     * 与「网络/解析失败」区分开：音质降级对本地文件毫无意义，
     * 提示文案也要明确说文件被删除。处理方式与播放失败一致——
     * 队列里还有歌就自动跳下一首，没有就停下（不再无限重试同一个不存在的文件）。
     *
     * @return true 表示本次错误已由这里处理（调用方不要再走降级/通用失败分支）。
     */
    private fun reportMissingLocalFile(controller: Player, error: PlaybackException): Boolean {
        val info = controller.currentMediaItem?.toPlaylistItemInfo() ?: return false
        if (!info.song.isLocalFile) return false
        // 只有「找不到文件 / 无法读取」才算被删除；其他错误（如格式损坏）仍走通用失败。
        val missing = error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            error.causeChain().any { it is java.io.FileNotFoundException }
        if (!missing) return false
        CLog.w(TAG, "local file missing for ${info.songKey}: ${info.song.localUri}")
        val context = appContext
        val canSkip = shouldSkipAfterFailure(
            repeatMode = controller.repeatMode,
            mediaItemCount = controller.mediaItemCount,
            hasNextMediaItem = controller.hasNextMediaItem(),
        )
        val message = when {
            context == null -> info.song.name
            canSkip -> context.getString(R.string.play_error_file_removed_skip, info.song.name)
            else -> context.getString(R.string.play_error_file_removed, info.song.name)
        }
        _state.update { it.copy(errorMessage = message) }
        message.toastShort()
        if (!canSkip) {
            controller.pause()
            return true
        }
        val failedItemId = controller.currentMediaItem?.mediaId
        controller.seekToNextMediaItem()
        // STATE_IDLE 时 seek 只换索引不加载，必须补 prepare 才会真的播下一首。
        if (needsPrepareAfterSeek(controller.playbackState)) controller.prepare()
        controller.play()
        CLog.i(TAG, "skip to next after missing file: from ${failedItemId?.take(8)}")
        return true
    }

    /** 沿 cause 链遍历异常，用于识别被包装过的 FileNotFoundException。 */
    private fun Throwable.causeChain(): Sequence<Throwable> = generateSequence(this) { it.cause }

    /** 降级到最低档仍失败：提示播放失败，再切下一首（单曲 / 单曲循环时暂停，避免死循环）。 */
    private fun reportPlaybackFailure(controller: Player?, error: PlaybackException) {
        val currentItem = controller?.currentMediaItem
        val songName = currentItem?.toPlaylistItemInfo()?.song?.name.orEmpty()
        val failedItemId = currentItem?.mediaId
        // 失败瞬间的状态与播放意图都在这里取：延迟期间播放器状态会变，事后再读不可靠。
        // 播放失败后 `playWhenReady` 可能已被重置，不能直接拿来当"用户想继续播"的依据。
        val failedState = controller?.playbackState ?: Player.STATE_IDLE
        val shouldKeepPlaying = controller?.playWhenReady == true ||
            controller?.playbackState == Player.STATE_BUFFERING ||
            controller?.playbackState == Player.STATE_READY
        val canSkip = controller != null && shouldSkipAfterFailure(
            repeatMode = controller.repeatMode,
            mediaItemCount = controller.mediaItemCount,
            hasNextMediaItem = controller.hasNextMediaItem(),
        )
        val context = appContext
        val message = when {
            context == null -> error.message.orEmpty()
            songName.isBlank() -> context.getString(R.string.play_error)
            canSkip -> context.getString(R.string.play_error_quality_skip, songName)
            else -> context.getString(R.string.play_error_quality, songName)
        }
        CLog.w(TAG, "playback failed after downgrade: song=$songName, canSkip=$canSkip, reason=${error.errorCodeName}")
        _state.update { it.copy(errorMessage = message) }
        message.toastShort()
        if (!canSkip) {
            controller?.pause()
            return
        }
        mainHandler.postDelayed({
            // 这几秒里用户可能已经自己切歌或重试，只在仍停留在失败曲目时才自动跳过。
            if (controller.currentMediaItem?.mediaId != failedItemId) return@postDelayed
            if (!controller.hasNextMediaItem()) return@postDelayed
            CLog.i(TAG, "skip to next after failure: from ${failedItemId?.take(8)}, state=$failedState, keepPlaying=$shouldKeepPlaying")
            controller.seekToNextMediaItem()
            // 失败后播放器停在 STATE_IDLE，seekToNextMediaItem 只换索引不会加载新曲目；
            // 不显式 prepare 的话下一首既不出声也不会再报错，表现为卡住不再自动跳过。
            if (needsPrepareAfterSeek(failedState) || needsPrepareAfterSeek(controller.playbackState)) {
                controller.prepare()
            }
            if (shouldKeepPlaying) controller.play()
        }, SKIP_AFTER_FAILURE_MILLIS)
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
                playbackState = player.playbackState.toPlaybackStatus(),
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

    /**
     * 换源：把队列中与 [origin] 相同的条目替换成 [target]。
     *
     * 只替换当前正在播放的那一条。队列里其它位置即使也是同一首歌也不动——
     * 用户可能故意排了两份，全换会改变他排好的顺序。
     * 替换后保持播放状态：原本在放的继续放，原本暂停的保持暂停。
     *
     * @return true 表示确实替换了条目（调用方据此决定是否还要做歌单层的替换）。
     */
    fun switchSource(origin: Song, target: Song, quality: Quality = defaultQuality()): Boolean {
        val controller = mediaController ?: return false
        if (controller.mediaItemCount == 0) return false
        // 优先替换当前正在放的那一条；否则在队列里找同一首歌（用户可能从歌单点了菜单，
        // 而那首歌排在队列后面）。两者都找不到说明这首歌还没入队，由调用方处理。
        val currentIndex = controller.currentMediaItemIndex
        val currentMatches = controller.currentMediaItem?.toPlaylistItemInfo()
            ?.let { shouldReplaceQueueEntry(it.song, origin) } == true
        val index = if (currentMatches) {
            currentIndex
        } else {
            (0 until controller.mediaItemCount).firstOrNull { candidateIndex ->
                controller.getMediaItemAt(candidateIndex).toPlaylistItemInfo()
                    ?.let { shouldReplaceQueueEntry(it.song, origin) } == true
            } ?: return false
        }
        if (index !in 0 until controller.mediaItemCount) return false

        val isCurrent = index == currentIndex
        val position = if (isCurrent) controller.currentPosition.coerceAtLeast(0L) else 0L
        val wasPlaying = controller.isPlaying || controller.playWhenReady
        controller.replaceMediaItem(index, buildMediaItem(target, quality))
        if (!isCurrent) {
            // 非当前曲目：只换条目，不能动播放位置。
            CLog.i(TAG, "source switched (queued): ${origin.platform.id}:${origin.id} -> ${target.platform.id}:${target.id}")
            return true
        }
        // replaceMediaItem 会重置播放位置，换源后从原来的位置接着放。
        controller.seekTo(index, position)
        controller.prepare()
        if (wasPlaying) controller.play() else controller.pause()

        // 换源后歌词也要跟着换：旧歌词属于旧平台，继续显示会与音频对不上。
        ensureLyricLoaded(target)
        CLog.i(TAG, "source switched: ${origin.platform.id}:${origin.id} -> ${target.platform.id}:${target.id}")
        return true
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
        // 本地文件没有平台歌词接口，改读文件内嵌的歌词（ID3 USLT / FLAC LYRICS）。
        // 放在播放层按需读取而不是扫描时预置：重启后从队列恢复、或从歌单直接播放本地歌时同样生效。
        val localUri = song.localUri?.takeIf { it.isNotBlank() }
        if (localUri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val context = appContext ?: return@launch
                    val lrc = context.contentResolver.openInputStream(localUri.toUri())
                        ?.use(EmbeddedLyricReader::read)
                    lrc?.let { addLrc(songKey, it) }
                } catch (_: Exception) {
                    // 读不到内嵌歌词是常态（多数在线歌曲没有），静默即可。
                } finally {
                    lyricLoadsInFlight.remove(songKey)
                }
            }
            return
        }
        // 本地歌必然带 localUri，走到这里说明是平台歌曲。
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
    val playbackState: PlayerEngine.PlaybackStatus = PlayerEngine.PlaybackStatus.IDLE,
    val playMode: Int = PlayMode.SEQUENTIAL_ORDER,
    val errorMessage: String? = null
)

/** 播放失败时的降级顺序（高到低）；`flac24bit` 全平台不可用，不参与。 */
private val DOWNGRADE_ORDER = listOf(Quality.FLAC, Quality.K320, Quality.K128)

/**
 * 在降级顺序中，取比 [current] 更低的一档；没有则返回 null。
 *
 * 优先取歌曲**声明可用**的档位，声明集合里没有更低档时仍会返回更低档：
 * 平台的 `availableQualities` 只是元信息，实测出现过「声明 320k 但解析不出地址」，
 * 若在这里凭声明就放弃，会让一次本可降级成功的播放直接判失败并切歌。
 * 不会回升到更高音质；当前音质不在降级顺序中（如 `flac24bit`）时返回 null。
 */
internal fun nextLowerQuality(current: Quality, available: List<Quality>): Quality? {
    val lower = DOWNGRADE_ORDER
        .dropWhile { it != current }
        .drop(1)
    return lower.firstOrNull { it in available } ?: lower.firstOrNull()
}

/**
 * 所有音质都失败后是否还能切下一首。
 *
 * 单曲循环或队列只有一首时不能切：`hasNextMediaItem()` 在 `REPEAT_MODE_ONE` 下仍为真，
 * 切过去还是同一首，会变成每 5 秒一次的失败循环，因此这两种情况直接暂停。
 */
internal fun shouldSkipAfterFailure(
    repeatMode: Int,
    mediaItemCount: Int,
    hasNextMediaItem: Boolean,
): Boolean = repeatMode != Player.REPEAT_MODE_ONE && mediaItemCount > 1 && hasNextMediaItem

/**
 * 切换媒体项后是否需要显式 `prepare()`。
 *
 * 播放失败时播放器停在 `STATE_IDLE`，此时 `seekToNextMediaItem()` 只换索引、不会加载新曲目：
 * 不补 `prepare()` 的话下一首既不出声也不会再报错，表现为「第一首自动跳过，第二首卡住」。
 * `STATE_ENDED` 同样不会自动重新加载，一并覆盖。
 */
internal fun needsPrepareAfterSeek(playbackState: Int): Boolean =
    playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED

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

/** Media3 的 `Player.STATE_*` 常量 → 跨平台的状态枚举。 */
private fun Int.toPlaybackStatus(): PlayerEngine.PlaybackStatus = when (this) {
    Player.STATE_BUFFERING -> PlayerEngine.PlaybackStatus.BUFFERING
    Player.STATE_READY -> PlayerEngine.PlaybackStatus.READY
    Player.STATE_ENDED -> PlayerEngine.PlaybackStatus.ENDED
    else -> PlayerEngine.PlaybackStatus.IDLE
}
