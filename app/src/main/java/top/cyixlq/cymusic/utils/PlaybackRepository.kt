package top.cyixlq.cymusic.utils

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.SongInfo

/** Application-scoped facade for the MediaSession owned by [MusicPlayerService]. */
object PlaybackRepository {
    private const val TAG = "PlaybackRepository"
    private const val EXTRA_RID = "top.cyixlq.cymusic.extra.RID"
    private const val EXTRA_NAME = "top.cyixlq.cymusic.extra.NAME"
    private const val EXTRA_ARTIST = "top.cyixlq.cymusic.extra.ARTIST"
    private const val EXTRA_PIC = "top.cyixlq.cymusic.extra.PIC"
    private const val EXTRA_SRC = "top.cyixlq.cymusic.extra.SRC"
    private const val EXTRA_DOWNLOAD_URLS = "top.cyixlq.cymusic.extra.DOWNLOAD_URLS"
    private const val POSITION_UPDATE_INTERVAL_MS = 500L
    private const val SNAPSHOT_SAVE_INTERVAL_MS = 5_000L
    private const val PLAYBACK_SNAPSHOT_KEY = "playback_snapshot"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lyricsByRid = ConcurrentHashMap<String, String>()
    private val snapshotVersion = AtomicLong()
    private val snapshotPersistenceLock = Any()
    private val pendingCommands = ArrayDeque<(MediaController) -> Unit>()
    private var cachedPersistedSongs: List<PersistedSongInfo>? = null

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
            val message = appContext?.getString(R.string.play_error) ?: error.message
            _state.update { it.copy(errorMessage = message) }
            message?.toastShort()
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
                currentLrc = currentItem?.let { item -> lyricsByRid[item.rid] }.orEmpty(),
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
                player.getMediaItemAt(index).toPlaylistItemInfo()?.songInfo?.let { song ->
                    PersistedSongInfo(
                        rid = song.rid,
                        name = song.name,
                        artist = song.artist,
                        pic = song.pic,
                        src = song.src,
                        downurl = song.downurl.toList()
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

        val mediaItems = snapshot.songs.map { buildMediaItem(it.toSongInfo()) }
        val currentIndex = snapshot.currentIndex.coerceIn(0, mediaItems.lastIndex)
        CLog.d(
            TAG,
            "restoreSnapshot: rid=${snapshot.songs[currentIndex].rid}, positionMs=${snapshot.position}, preparePaused=true"
        )
        player.setMediaItems(mediaItems, currentIndex, snapshot.position.coerceAtLeast(0L))
        player.pause()
        // 恢复后预加载当前歌曲以获取时长，但保持暂停，不自动播放。
        player.prepare()
        player.pause()
        persistSnapshot(player, refreshSongs = true, commitImmediately = true)
    }

    private fun MediaItem.toPlaylistItemInfo(): PlayListItemInfo? {
        val extras = mediaMetadata.extras ?: return null
        val rid = extras.getString(EXTRA_RID) ?: return null
        val songInfo = SongInfo(
            rid = rid,
            name = extras.getString(EXTRA_NAME).orEmpty(),
            artist = extras.getString(EXTRA_ARTIST).orEmpty(),
            pic = extras.getString(EXTRA_PIC).orEmpty(),
            src = extras.getString(EXTRA_SRC).orEmpty(),
            downurl = extras.getStringArrayList(EXTRA_DOWNLOAD_URLS).orEmpty()
        )
        return PlayListItemInfo(key = mediaId, rid = rid, songInfo = songInfo)
    }

    private fun buildMediaItem(songInfo: SongInfo): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_RID, songInfo.rid)
            putString(EXTRA_NAME, songInfo.name)
            putString(EXTRA_ARTIST, songInfo.artist)
            putString(EXTRA_PIC, songInfo.pic)
            putString(EXTRA_SRC, songInfo.src)
            putStringArrayList(EXTRA_DOWNLOAD_URLS, ArrayList(songInfo.downurl))
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(songInfo.name)
            .setArtist(songInfo.artist)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setArtworkUri(songInfo.pic.toUri())
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setUri(songInfo.rid)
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

    fun playSong(songInfo: SongInfo) {
        if (state.value.currentPlayInfo?.rid == songInfo.rid) return
        val mediaItem = buildMediaItem(songInfo)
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

    fun playSongs(songs: List<SongInfo>) {
        val mediaItems = songs.map(::buildMediaItem)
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

    fun addSongs(songs: List<SongInfo>) {
        if (songs.isEmpty()) return
        val mediaItems = songs.map(::buildMediaItem)
        dispatch { player ->
            player.addMediaItems(mediaItems)
            player.prepare()
            player.play()
        }
    }

    fun playNext(songInfo: SongInfo) {
        val mediaItem = buildMediaItem(songInfo)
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
        val rid = state.value.currentPlayInfo?.rid ?: "unknown"
        CLog.d(TAG, "seekTo requested: rid=$rid, positionMs=$targetPosition")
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

    fun addLrc(rid: String, lrc: String) {
        lyricsByRid[rid] = lrc
        scope.launch {
            val current = _state.value.currentPlayInfo
            if (current?.rid == rid) {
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

@Keep
private data class PlaybackSnapshot(
    @SerializedName(value = "songs", alternate = ["a"])
    val songs: List<PersistedSongInfo> = emptyList(),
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
private data class PersistedSongInfo(
    @SerializedName(value = "rid", alternate = ["a"])
    val rid: String = "",
    @SerializedName(value = "name", alternate = ["b"])
    val name: String = "",
    @SerializedName(value = "artist", alternate = ["c"])
    val artist: String = "",
    @SerializedName(value = "pic", alternate = ["d"])
    val pic: String = "",
    @SerializedName(value = "src", alternate = ["e"])
    val src: String = "",
    @SerializedName(value = "downurl", alternate = ["f"])
    val downurl: List<String> = emptyList()
) {
    fun toSongInfo() = SongInfo(rid, name, artist, pic, src, downurl)
}
