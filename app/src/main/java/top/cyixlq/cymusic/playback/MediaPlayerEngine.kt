package top.cyixlq.cymusic.playback

import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import top.cyixlq.cymusic.model.bean.PlayListItemInfo

/**
 * `MediaItem` → 业务条目。
 *
 * 与 `Media3PlayerEngine` 内部的 `toEngineItem()` 取的是同一份 extras，但走 shared 的
 * 对称解码（[toPlayListItemInfo]）：失败降级要拿到「这首歌的哪一档音质」，
 * 而引擎条目的 `extras` 是裸 map，业务字段的语义在 shared 那一对函数里。
 *
 * 缺平台/ID 时返回 null（与原实现一致），调用方据此跳过这条曲目。
 */
internal fun MediaItem.toPlaylistItemInfo(): PlayListItemInfo? {
    val extras = mediaMetadata.extras ?: return null
    val map = buildMap {
        extras.keySet().forEach { key -> extras.getString(key)?.let { put(key, it) } }
    }
    return map.toPlayListItemInfo(mediaId)
}

/**
 * 把 Media3 的 [MediaController] 适配成跨平台的 [PlayerEngine]。
 *
 * 这一层是「业务语义 → Media3 API」的翻译：
 * - [PlayerEngine.PlaybackStatus] ↔ `Player.STATE_*`
 * - [PlayerEngine.Mode] ↔ `Player.REPEAT_MODE_*` + shuffle
 * - [PlayerEngine.Item] ↔ `MediaItem`（元数据放 `MediaMetadata.extras`）
 *
 * 之所以能抽得这么薄，是因为仓库层的队列、快照、音质降级、歌词加载
 * 都不依赖 Media3 类型——它们只操作 [PlayerEngine.Item] 与索引。
 */
class Media3PlayerEngine(
    private val controller: MediaController,
) : PlayerEngine {

    private var listener: PlayerEngine.Listener? = null

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val l = listener ?: return
            l.onSnapshot(player.toSnapshot())
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                l.onTrackChanged(player.currentMediaItemIndex)
            }
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                l.onQueueChanged()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            listener?.onError(
                message = error.message ?: "播放失败",
                errorCode = error.errorCode,
            )
        }
    }

    init {
        controller.addListener(playerListener)
    }

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(
        items: List<PlayerEngine.Item>,
        startIndex: Int,
        playWhenReady: Boolean,
        startPositionMs: Long,
    ) {
        val mediaItems = items.map { it.toMediaItem() }
        // 起始位置必须随 `setMediaItems` 一起下发。紧接着再调 `controller.seekTo()`
        // 是不可靠的：`MediaControllerImplBase.seekTo` 先查
        // `COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM`，而这条命令来自**会话侧**播放器的
        // availableCommands，要等新时间线真正装进播放器之后才下发；`setMediaItems`
        // 刚发出时它还没到，seek 于是被静默丢弃（只留一行 log），位置停在 0。
        // 恢复播放进度踩的就是这个窗口：UI 显示快照里的位置，一点播放却从头开始。
        controller.setMediaItems(
            mediaItems,
            startIndex.coerceIn(0, (mediaItems.size - 1).coerceAtLeast(0)),
            startPositionMs.coerceAtLeast(0L),
        )
        controller.prepare()
        controller.playWhenReady = playWhenReady
    }

    override fun replaceItem(index: Int, item: PlayerEngine.Item) {
        if (index !in 0 until controller.mediaItemCount) return
        controller.replaceMediaItem(index, item.toMediaItem())
    }

    override fun append(items: List<PlayerEngine.Item>) {
        controller.addMediaItems(items.map { it.toMediaItem() })
    }

    override fun insertAfter(index: Int, item: PlayerEngine.Item) {
        val target = (index + 1).coerceIn(0, controller.mediaItemCount)
        controller.addMediaItem(target, item.toMediaItem())
    }

    override fun remove(index: Int) {
        if (index !in 0 until controller.mediaItemCount) return
        controller.removeMediaItem(index)
    }

    override fun clear() {
        controller.clearMediaItems()
        controller.stop()
    }

    override fun togglePlayPause() {
        if (controller.isPlaying) controller.pause() else controller.play()
    }

    override fun play() {
        // 失败/播完后播放器停在 STATE_IDLE / STATE_ENDED，此时 play() 只置 playWhenReady，
        // 不会重新加载曲目——不补 prepare 就是「点了播放没反应」。原 `PlaybackRepository.togglePlayState`
        // 在调用侧做了这一步；正确的位置是引擎自己：调用方不该知道 Media3 的加载状态机。
        if (controller.playbackState == Player.STATE_IDLE || controller.playbackState == Player.STATE_ENDED) {
            controller.prepare()
        }
        controller.play()
    }

    override fun pause() {
        controller.pause()
    }

    override fun seekTo(positionMs: Long) {
        controller.seekTo(positionMs)
    }

    override fun skipToNext(): Boolean {
        if (!controller.hasNextMediaItem()) return false
        controller.seekToNextMediaItem()
        return true
    }

    override fun skipToPrevious(): Boolean {
        if (!controller.hasPreviousMediaItem()) {
            controller.seekTo(0)
            return true
        }
        controller.seekToPreviousMediaItem()
        return true
    }

    override fun skipToIndex(index: Int) {
        if (index in 0 until controller.mediaItemCount) controller.seekToDefaultPosition(index)
    }

    override fun setMode(mode: PlayerEngine.Mode) {
        when (mode) {
            PlayerEngine.Mode.SEQUENTIAL -> {
                controller.shuffleModeEnabled = false
                controller.repeatMode = Player.REPEAT_MODE_OFF
            }
            PlayerEngine.Mode.REPEAT_ONE -> {
                controller.shuffleModeEnabled = false
                controller.repeatMode = Player.REPEAT_MODE_ONE
            }
            PlayerEngine.Mode.REPEAT_ALL -> {
                controller.shuffleModeEnabled = false
                controller.repeatMode = Player.REPEAT_MODE_ALL
            }
            PlayerEngine.Mode.SHUFFLE -> {
                controller.repeatMode = Player.REPEAT_MODE_ALL
                controller.shuffleModeEnabled = true
            }
        }
    }

    /**
     * Media3 的 `repeatMode` + `shuffleModeEnabled` → 跨平台模式。
     *
     * 每次快照都重算，不缓存：系统媒体控件 / Android Auto / AVRCP 改的是 controller 上的
     * 这两个属性，本类收不到 `setMode` 调用，只能靠每次读取反映出来。
     */
    private fun currentMode(): PlayerEngine.Mode = when {
        controller.shuffleModeEnabled -> PlayerEngine.Mode.SHUFFLE
        controller.repeatMode == Player.REPEAT_MODE_ONE -> PlayerEngine.Mode.REPEAT_ONE
        controller.repeatMode == Player.REPEAT_MODE_ALL -> PlayerEngine.Mode.REPEAT_ALL
        else -> PlayerEngine.Mode.SEQUENTIAL
    }

    override fun snapshot(): PlayerEngine.Snapshot = controller.toSnapshot()

    override fun itemCount(): Int = controller.mediaItemCount

    override fun currentIndex(): Int = controller.currentMediaItemIndex

    override fun itemAt(index: Int): PlayerEngine.Item? =
        if (index in 0 until controller.mediaItemCount) {
            controller.getMediaItemAt(index).toEngineItem()
        } else {
            null
        }

    override fun currentItem(): PlayerEngine.Item? =
        controller.currentMediaItem?.toEngineItem()

    override fun playWhenReady(): Boolean = controller.playWhenReady

    override fun release() {
        controller.removeListener(playerListener)
        listener = null
    }

    private fun Player.toSnapshot(): PlayerEngine.Snapshot {
        val position = runCatching { currentPosition }.getOrDefault(0L)
        val duration = runCatching { duration }
            .getOrDefault(C.TIME_UNSET)
            .takeUnless { it == C.TIME_UNSET }
            ?.coerceAtLeast(0L)
            ?: 0L
        return PlayerEngine.Snapshot(
            isPlaying = isPlaying,
            playbackState = when (playbackState) {
                Player.STATE_BUFFERING -> PlayerEngine.PlaybackStatus.BUFFERING
                Player.STATE_READY -> PlayerEngine.PlaybackStatus.READY
                Player.STATE_ENDED -> PlayerEngine.PlaybackStatus.ENDED
                else -> PlayerEngine.PlaybackStatus.IDLE
            },
            positionMs = position.coerceAtLeast(0L),
            durationMs = duration,
            // 每次快照都带上模式：系统媒体控件 / Android Auto 改 repeatMode 时
            // 只有 onEvents 会来，不随快照上报就会被漏掉。
            mode = currentMode(),
        )
    }

    private fun PlayerEngine.Item.toMediaItem(): MediaItem {
        val extras = android.os.Bundle().apply {
            this@toMediaItem.extras.forEach { (k, v) -> putString(k, v) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .apply { cover?.let { setArtworkUri(it.toUri()) } }
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setUri(uri)
            .setMediaId(key)
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .setMediaMetadata(metadata)
            .build()
    }

    /**
     * `MediaItem` 反解为引擎条目。
     *
     * `MediaItem` 的 extras 里存着构造时的原始字段，这里逐项还原——
     * 播放列表快照依赖它，缺一个字段会导致恢复播放后信息丢失。
     */
    private fun MediaItem.toEngineItem(): PlayerEngine.Item {
        val extras = mediaMetadata.extras
        val map = buildMap {
            extras?.keySet()?.forEach { k -> extras.getString(k)?.let { put(k, it) } }
        }
        return PlayerEngine.Item(
            key = mediaId,
            uri = localConfiguration?.uri?.toString().orEmpty(),
            title = mediaMetadata.title?.toString().orEmpty(),
            artist = mediaMetadata.artist?.toString().orEmpty(),
            album = mediaMetadata.albumTitle?.toString(),
            cover = mediaMetadata.artworkUri?.toString(),
            extras = map,
        )
    }
}
