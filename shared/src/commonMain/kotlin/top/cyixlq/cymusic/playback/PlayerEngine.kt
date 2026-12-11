package top.cyixlq.cymusic.playback

/**
 * 播放引擎的抽象。
 *
 * 存在的理由：Android 用 Media3/ExoPlayer（`MediaSessionService`），
 * 桌面端用 VLCJ。两者的**业务语义**（播放队列、当前曲目、播放/暂停、进度、
 * 播放模式）是一致的，差异只在底层解码与状态回调。
 *
 * 设计原则：
 * - 只暴露业务需要的语义，不泄漏任何 Media3 / VLCJ 类型。
 * - 索引与队列由引擎持有（两端都有「当前项 + 列表」的概念），
 *   仓库层只做快照持久化与业务规则。
 * - 回调统一走 [Listener]，由仓库转换为 `StateFlow`。
 */
interface PlayerEngine {

    /** 引擎当前状态快照。字段语义与两端对齐。 */
    data class Snapshot(
        val isPlaying: Boolean = false,
        val playbackState: PlaybackStatus = PlaybackStatus.IDLE,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        /**
         * 当前播放模式；引擎不知道时返回 null（默认）。
         *
         * 必须随每次快照一起上报，而不是只在连接时读一次：模式也会**不经过编排层**而变
         * （Android 13+ 系统媒体控件、Android Auto、AVRCP），那些变化只体现为一次
         * `onEvents`。不跟着走的话播放页图标会停在旧值，用户点循环也会从错误起点推进，
         * 落盘时还会把旧模式写回去。
         */
        val mode: Mode? = null,
    )

    /** 播放状态。替代 Media3 的 `Player.STATE_*` 常量。 */
    enum class PlaybackStatus {
        /** 无媒体或已停止。 */
        IDLE,

        /** 正在缓冲。 */
        BUFFERING,

        /** 可播放（含暂停）。 */
        READY,

        /** 已播放完毕。 */
        ENDED,
    }

    /** 播放模式。数值与 [top.cyixlq.cymusic.model.PlayMode] 一致。 */
    enum class Mode {
        SEQUENTIAL, REPEAT_ONE, REPEAT_ALL, SHUFFLE,
    }

    /** 引擎状态变化回调。所有回调都在主线程触发。 */
    interface Listener {
        /** 状态更新（播放/暂停、缓冲、进度）。 */
        fun onSnapshot(snapshot: Snapshot) {}

        /** 当前曲目切换。 */
        fun onTrackChanged(index: Int) {}

        /** 队列结构变化（增删、重排）。 */
        fun onQueueChanged() {}

        /** 播放失败。 */
        fun onError(message: String, errorCode: Int = 0) {}
    }

    /** 已加入队列的条目，由仓库构造后交给引擎。 */
    data class Item(
        /** 稳定标识：`平台:ID:音质`，用于失败重试时定位。 */
        val key: String,
        /** 实际播放地址。Android 用 `cymusic://` 自定义协议交给解析器；桌面用直链或本地文件路径。 */
        val uri: String,
        /** 展示用元数据。 */
        val title: String,
        val artist: String,
        val album: String?,
        val cover: String?,
        /** 业务侧透传的附加键值（平台、歌曲 ID、音质等）。 */
        val extras: Map<String, String> = emptyMap(),
    )

    /** 挂接回调。重复调用以最后一次为准。 */
    fun setListener(listener: Listener)

    /**
     * 一次性设置队列，并从第 [startIndex] 项的 [startPositionMs] 处开始。
     *
     * 起始位置**必须**走这个参数，不能由调用方在 `setQueue` 之后补一次 [seekTo]：
     * Media3 的 `MediaController.seekTo()` 在 `COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM`
     * 不可用时直接静默返回，而该命令要等会话侧真实播放器装载完新时间线才会下发
     * （`setMediaItems` 之后的那一刻它还是不可用的）。恢复播放进度就是这个时序，
     * 曾经表现为「重启后进度条显示正确、一点播放却从头开始」。
     * `setMediaItems(items, index, positionMs)` 由 Media3 自己把首位置与时间线放在同一次操作里。
     */
    fun setQueue(
        items: List<Item>,
        startIndex: Int,
        playWhenReady: Boolean = true,
        startPositionMs: Long = 0L,
    )

    /** 替换队列中的某一项（音质切换用），保持播放位置。 */
    fun replaceItem(index: Int, item: Item)

    /** 在队尾追加。 */
    fun append(items: List<Item>)

    /** 在 [index] 之后插入。 */
    fun insertAfter(index: Int, item: Item)

    /** 移除某一项。 */
    fun remove(index: Int)

    /** 清空队列。 */
    fun clear()

    /** 播放 / 暂停切换。 */
    fun togglePlayPause()

    fun play()

    fun pause()

    /** 跳转到指定位置。 */
    fun seekTo(positionMs: Long)

    /** 切到下一项。返回是否成功（队尾且非循环时为 false）。 */
    fun skipToNext(): Boolean

    /** 切到上一项。 */
    fun skipToPrevious(): Boolean

    /** 直接跳到指定索引。 */
    fun skipToIndex(index: Int)

    /** 设置播放模式。 */
    fun setMode(mode: Mode)

    /** 当前快照。用于状态同步的兜底读取。 */
    fun snapshot(): Snapshot

    /** 队列长度。 */
    fun itemCount(): Int

    /** 当前索引；无队列时为 -1。 */
    fun currentIndex(): Int

    /** 读取指定索引的条目；越界返回 null。 */
    fun itemAt(index: Int): Item?

    /** 当前条目；队列为空时返回 null。 */
    fun currentItem(): Item?

    /**
     * 是否处于「要播放」的意图状态。
     *
     * 与 [snapshot] 的 `isPlaying` 区别：暂停态下 `playWhenReady` 可能仍为 true
     * （例如刚 setQueue 但尚未起播）。换源时需要据此决定是否恢复播放。
     */
    fun playWhenReady(): Boolean

    /** 释放资源。 */
    fun release()
}
