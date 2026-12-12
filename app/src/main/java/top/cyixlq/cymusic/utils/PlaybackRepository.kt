package top.cyixlq.cymusic.utils

import android.content.Context
import androidx.media3.common.Player
import kotlinx.coroutines.flow.StateFlow
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.AndroidPlaybackHost
import top.cyixlq.cymusic.playback.PlaybackQueueState
import top.cyixlq.cymusic.playback.PlaybackState

/**
 * 播放层的门面：应用级唯一入口，被 UI / 服务 / 后台任务共 20 余处调用。
 *
 * 阶段 5 把实现整体搬走了，这里只剩转发：
 * - 业务编排（状态流、歌词、队列、快照）→ [top.cyixlq.cymusic.playback.PlaybackCoordinator]
 * - Media3 连接与失败降级 → [AndroidPlaybackHost]
 *
 * **公有 API 一个签名都没变**，所以所有调用点一行未改。这不是图省事：
 * 那些调用点散在 20 多个文件里，改签名会把一次重构变成一场跨文件的连锁修改，
 * 而真正需要变的只有实现归属。
 */
object PlaybackRepository {

    /** 应用级状态流；跨重连保持同一个 flow 实例（Compose 的订阅依赖这一点）。 */
    val state: StateFlow<PlaybackState> get() = AndroidPlaybackHost.state

    /** 队列页读的状态。 */
    val queueState: StateFlow<PlaybackQueueState> get() = AndroidPlaybackHost.queueState

    /** 记录 Application Context。Android 上由 `CyMusicApp.onCreate` 调一次。 */
    fun initialize(context: Context) = AndroidPlaybackHost.initialize(context)

    /** 连接播放服务（幂等）。 */
    fun connect() = AndroidPlaybackHost.connect()

    /**
     * 服务即将消失时立即落盘。
     *
     * [player] 是会话侧的真实播放器（`MediaSession.getPlayer()`），它的
     * `currentPosition` 是**精确**位置。快照默认从 `MediaController` 读位置，那是
     * 估算值（Media3 会话侧 3s 周期刷新 + `setPlayWhenReady` 后的冻结窗口），杀进程
     * 时会比真实位置旧几秒——表现为「播放到 2:10、杀进程后恢复成 2:05」。所以退出写盘
     * 必须用会话侧这个值。传 null 时退回引擎读取。
     */
    fun persistBeforeServiceStops(player: Player?) {
        val exact = player?.let { p ->
            runCatching { p.currentPosition }.getOrNull()?.takeIf { it >= 0L }
        }
        AndroidPlaybackHost.persistNow(positionMs = exact)
    }

    /** 用户设置里选的那一档音质。 */
    fun defaultQuality(): Quality = SettingsStore(PreferenceStringStore).quality()

    /** 歌曲元数据（`平台:ID` → Song），供播放服务解析地址时反查。任意线程可读。 */
    fun songMetadata(platform: String, songId: String): Song? =
        AndroidPlaybackHost.coordinator?.songMetadata(platform, songId)

    // ---- 以下全部转发给编排层 ----

    fun playSong(song: Song) = playSong(song, defaultQuality())

    fun playSongs(songs: List<Song>) = playSongs(songs, defaultQuality())

    fun addSongs(songs: List<Song>) = addSongs(songs, defaultQuality())

    fun playNext(song: Song) = playNext(song, defaultQuality())

    fun playSong(song: Song, quality: Quality) {
        AndroidPlaybackHost.withCoordinator { it.playSong(song, quality) }
    }

    fun playSongs(songs: List<Song>, quality: Quality) {
        AndroidPlaybackHost.withCoordinator { it.playSongs(songs, quality) }
    }

    fun addSongs(songs: List<Song>, quality: Quality) {
        AndroidPlaybackHost.withCoordinator { it.addSongs(songs, quality) }
    }

    fun playNext(song: Song, quality: Quality) {
        AndroidPlaybackHost.withCoordinator { it.playNext(song, quality) }
    }

    fun replaceSong(index: Int) {
        AndroidPlaybackHost.withCoordinator { it.replaceSong(index) }
    }

    /**
     * 换源：把队列中与 [origin] 相同的条目替换成 [target]。
     *
     * @return true 表示确实替换了条目。**必须同步返回**（调用方据此决定是否还要做
     * 歌单层的替换），所以这里不能走 [AndroidPlaybackHost.withCoordinator]——那会
     * 把动作排进队再返回。未连接时与原实现一致：返回 false，由调用方按「未入队」处理。
     */
    fun switchSource(
        origin: Song,
        target: Song,
        quality: Quality = defaultQuality(),
    ): Boolean = AndroidPlaybackHost.coordinator?.switchSource(origin, target, quality) ?: false

    fun removeSong(index: Int) {
        AndroidPlaybackHost.withCoordinator { it.removeSong(index) }
    }

    fun clearPlaylist() {
        AndroidPlaybackHost.withCoordinator { it.clearPlaylist() }
    }

    fun togglePlayState() {
        AndroidPlaybackHost.withCoordinator { it.togglePlayState() }
    }

    fun seekTo(position: Long) {
        AndroidPlaybackHost.withCoordinator { it.seekTo(position) }
    }

    fun skipToPrevious() {
        AndroidPlaybackHost.withCoordinator { it.skipToPrevious() }
    }

    fun skipToNext() {
        AndroidPlaybackHost.withCoordinator { it.skipToNext() }
    }

    fun togglePlaybackMode() {
        AndroidPlaybackHost.withCoordinator { it.togglePlaybackMode() }
    }

    /** 写入歌词（平台接口预先拿到、或用户手动导入）。 */
    fun addLrc(songKey: String, lrc: String) {
        AndroidPlaybackHost.withCoordinator { it.addLrc(songKey, lrc) }
    }
}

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
