package top.cyixlq.cymusic.desktop.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openani.mediamp.MediaStatus
import org.openani.mediamp.MediampPlayer
import org.openani.mediamp.PlaybackEvent
import org.openani.mediamp.mpv.MpvMediampPlayer
import org.openani.mediamp.source.MediaExtraFiles
import org.openani.mediamp.source.UriMediaData
import top.cyixlq.cymusic.playback.PlayerEngine
import top.cyixlq.cymusic.utils.CLog

/**
 * 用 mediamp（MPV 后端）实现 [PlayerEngine]。
 *
 * ## 与旧 [VlcPlayerEngine] 的关系
 *
 * `PlayerEngine` 是一套**同步**接口（`setQueue` / `play` / `seekTo` 直接返回），
 * 而 mediamp 的 `setMediaData` 是 `suspend`，且 `play/pause/seekTo` **必须在主线程**调用
 * （`MediampPlayer` 的 KDoc 明确：违反会抛 `IllegalStateException`）。
 *
 * 因此本类是**双向适配**：
 * - 对外暴露同步接口：内部用 [scope] 起协程、必要时 `runBlocking` 等结果；
 * - 对内把播控调用切到 mediamp 的 `mainDispatcher`（这里是 Swing EDT）。
 *
 * 队列语义（当前项、上一首/下一首、播放模式、shuffle）**不交给 mediamp**——
 * 它只负责「播一个地址」，队列仍由本类持有。这与旧引擎一致，也避免 mediamp 的单文件
 * 模型与我们的队列语义冲突（见设计文档 §8.5.6）。
 */
class MpvPlayerEngine(
    /**
     * 把条目 URI 变成真实可播地址。
     *
     * `cymusic://` 条目要先解析（联网），而 mediamp 的 `setMediaData` 会阻塞到媒体真正
     * 打开为止——解析绝不能在那个协程里同步跑，否则会把主线程卡住。
     * 因此解析放在 [resolverScope]（IO）上做，拿到地址再交给 mediamp。
     */
    private val resolveUrl: ((PlayerEngine.Item) -> String)? = null,
) : PlayerEngine {

    /**
     * 引擎自己的协程作用域。
     *
     * 用 `Dispatchers.Default` 起，但**所有 mediamp 播控调用都会切到 [mainDispatcher]**。
     * 分开是为了让队列维护（纯内存）不被主线程串行化。
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineName("mpv-engine"))

    /** 解析专用串行作用域：解析要跑 QuickJS 插件，本身是单线程的。 */
    private val resolverScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + kotlinx.coroutines.CoroutineName("mpv-resolver"),
    )

    /** 当前打开操作的代号；每次切歌自增，用于作废在途的解析/打开结果。 */
    private var loadSeq = 0

    /** 队列。纯内存，只在锁内访问。 */
    private val items = mutableListOf<PlayerEngine.Item>()
    private var current = -1
    private var mode = PlayerEngine.Mode.SEQUENTIAL

    /** 播放意图。与 mediamp 的 `playWhenReady` 双写，但以这里为准做队列决策。 */
    @Volatile
    private var intentPlay = false

    private var listener: PlayerEngine.Listener? = null

    @Volatile
    private var released = false

    /** 最近一次快照。`snapshot()` 直接返回它，不阻塞。 */
    @Volatile
    private var lastSnapshot = PlayerEngine.Snapshot()

    /** 上一次上报的曲目下标，用于判断是否要发 `onTrackChanged`。 */
    private var lastReportedIndex = -1

    /**
     * 正在打开媒体（`setMediaData` 尚未返回）。
     *
     * 这期间 mediamp 的 `seekTo` 会被忽略（只在 Ready/Ended 下生效），
     * 所以要先缓冲，打开完成后再应用。快照恢复的「setQueue 后立刻 seek」正是这条路径。
     */
    private var opening = false

    /**
     * 打开期间收到的 seek，完成后立刻应用。
     *
     * `internal` 只为让回归测试能观测「这次 seek 到底是被缓冲了还是被丢掉了」——
     * 生产逻辑只在类内读写。用 mediamp 真机验证这件事需要 GUI 会话，而这条
     * 时序缺陷（`#17` 快照恢复后点播放从头开始）恰恰是纯状态机问题，必须能在
     * 无 GUI 的测试里守住。
     */
    internal var pendingSeekMs: Long? = null
        private set

    private val lock = Any()

    /**
     * mediamp 播放器。**懒创建**：它的构造会加载 libmpv 原生库（几十 MB），
     * 失败时不该让整个应用起不来——与旧引擎「构造不抛、首次使用才初始化」一致。
     */
    // 保留 `Lazy` 实例本身，而不是只留一个 `by lazy` 属性：
    // `release()` 需要判断「播放器到底构造过没有」，否则会在关闭时意外加载 libmpv。
    // 旧的写法用 `this::player.getDelegate() as Lazy<*>` 拿委托，那是反射 API，
    // 编译器会警告缺少 kotlin-reflect（且真会抛）。直接持有引用即可，零成本。
    private val playerDelegate: Lazy<MediampPlayer> = lazy {
        // **构造必须在后台线程**：`MpvMediampPlayer` 的 init 会加载 libmpv 原生库
        // （几十 MB）并 `mpv_initialize()`，在 Windows 上实测要几百毫秒。
        // 而 `by lazy` 的首次求值原先发生在 `loadMedia` 的 `withContext(Dispatchers.Swing)`
        // 里面——那正好是 UI 线程，于是「首次点歌时整个界面卡一下」。
        //
        // 这里显式用 `runBlocking(Dispatchers.IO)`：lazy 的求值本身是同步的，
        // 但首次取值的调用方（`loadMedia`）在 IO 线程上，所以阻塞的是 IO 而不是 UI。
        // 真正的保证由 [prewarm] 提供——它在应用启动时就先把它建好。
        MpvMediampPlayer(
            context = Unit,
            parentCoroutineContext = scope.coroutineContext,
            mainDispatcher = Dispatchers.Swing,
        ).also { bindPlayer(it) }
    }

    private val player: MediampPlayer by playerDelegate

    /**
     * 预热：在后台把播放器建出来，避免首次点歌时才付出初始化代价。
     *
     * 由 [top.cyixlq.cymusic.desktop.playback.DesktopPlaybackHost] 在启动阶段调用。
     * 幂等——`lazy` 保证只构造一次。
     *
     * 失败只记日志：初始化失败不该让应用起不来，用户点歌时会看到具体错误。
     */
    fun prewarm() {
        if (released) return
        scope.launch {
            runCatching { player }
                .onSuccess { CLog.i(TAG, "MPV player prewarmed") }
                .onFailure { CLog.w(TAG, "MPV prewarm failed", it) }
        }
    }

    private fun bindPlayer(mp: MediampPlayer) {
        // 状态：mediamp 的 PlayerState 是权威，转成我们的 Snapshot。
        scope.launch {
            mp.state.collect { st ->
                val snap = PlayerEngine.Snapshot(
                    isPlaying = st.isPlaying,
                    playbackState = when (st.mediaStatus) {
                        is MediaStatus.Idle, is MediaStatus.Released -> PlayerEngine.PlaybackStatus.IDLE
                        is MediaStatus.Opening -> PlayerEngine.PlaybackStatus.BUFFERING
                        is MediaStatus.Ready -> if (st.isBuffering) {
                            PlayerEngine.PlaybackStatus.BUFFERING
                        } else {
                            PlayerEngine.PlaybackStatus.READY
                        }
                        is MediaStatus.Ended -> PlayerEngine.PlaybackStatus.ENDED
                        is MediaStatus.Error -> PlayerEngine.PlaybackStatus.IDLE
                    },
                    positionMs = mp.currentPositionMillis.value.coerceAtLeast(0L),
                    durationMs = mp.mediaProperties.value?.durationMillis?.coerceAtLeast(0L) ?: 0L,
                    mode = synchronized(lock) { mode },
                )
                lastSnapshot = snap
                listener?.onSnapshot(snap)
                checkTrackChanged()
            }
        }
        // 进度：mediamp 的 currentPositionMillis 是 StateFlow，但只在变化时发；
        // 与状态分开收集，保证歌词/进度条刷新粒度足够。
        // 位置单独收集并**只覆盖 position 字段**，其余（isPlaying / playbackState / mode）
        // 沿用 `state` 那条流算出来的值。
        //
        // 两条流分开是因为刷新频率不同：状态只在切换时变，位置每 ~0.1s 变一次；
        // 若都从 `state` 算，进度条会以状态变化频率刷新（几乎不动）。
        // 反过来若位置流覆盖整个快照，又会在状态切换的瞬间把 isPlaying 写回旧值。
        // 因此这里只 `copy(positionMs = ...)`。
        scope.launch {
            mp.currentPositionMillis.collect { pos ->
                val base = lastSnapshot
                val snap = base.copy(positionMs = pos.coerceAtLeast(0L))
                lastSnapshot = snap
                listener?.onSnapshot(snap)
            }
        }

        // 时长：MPV 在容器解析后才有 `duration`，单独观察它，避免进度条在时长未知时
        // 显示 `--:--` 直到下一次状态变化。
        scope.launch {
            mp.mediaProperties.collect { props ->
                val duration = props?.durationMillis?.coerceAtLeast(0L) ?: 0L
                if (duration != lastSnapshot.durationMs) {
                    val snap = lastSnapshot.copy(durationMs = duration)
                    lastSnapshot = snap
                    listener?.onSnapshot(snap)
                }
            }
        }
        // 自然播完：**必须用事件**，不能只看 state。
        // mediamp 的 `events` 没有 replay，订阅早于任何命令，否则会漏掉。
        scope.launch {
            mp.events.filterIsInstance<PlaybackEvent.MediaEnded>().collect {
                if (released) return@collect
                when (synchronized(lock) { mode }) {
                    // 单曲循环：**原地重播**，不重新 setMediaData（否则会再走一遍音源解析）。
                    PlayerEngine.Mode.REPEAT_ONE -> {
                        scope.launch { withMain { mp.seekTo(0L); mp.play() } }
                    }
                    else -> if (!advanceInternal(autoPlay = true)) {
                        intentPlay = false
                        lastSnapshot = lastSnapshot.copy(isPlaying = false)
                        listener?.onSnapshot(lastSnapshot)
                    }
                }
            }
        }
        scope.launch {
            mp.events.filterIsInstance<PlaybackEvent.ErrorOccurred>().collect { ev ->
                if (released) return@collect
                val msg = ev.error.message ?: "播放失败"
                listener?.onError(msg)
            }
        }
    }

    /** 曲目变化上报。mediamp 不管队列，所以由我们自己比对下标。 */
    private fun checkTrackChanged() {
        val idx = synchronized(lock) { current }
        if (idx != lastReportedIndex && idx >= 0) {
            lastReportedIndex = idx
            listener?.onTrackChanged(idx)
        }
    }

    /**
     * 切到主线程执行 mediamp 调用（它们有硬性的主线程约束）。
     *
     * `block` 里**不要写 `player`**——`by lazy` 首次求值要加载 libmpv（几百毫秒），
     * 在 Swing 上做就是界面卡顿。用 [onMain] 拿到的实例。
     */
    private suspend fun withMain(block: suspend (MediampPlayer) -> Unit) {
        // 先在 IO 上取实例（兜底 prewarm 没跑的情况），再切主线程。
        val mp = withContext(Dispatchers.IO) { player }
        withContext(Dispatchers.Swing) { block(mp) }
    }

    /**
     * 同 [withMain]，但吞掉异常并记日志。
     *
     * 用在驱动接口里那些没有返回值的调用（play / pause / seekTo / stopPlayback）：
     * 播放器已在 Released 状态时 mediamp 会抛，但那属于「用户已经切走/关掉」的正常竞态，
     * 不该变成未捕获异常。用 `try/catch` 而不是 `runCatching { }.getOrNull()`——
     * Kotlin 2.5 起丢弃 `Result` 本身是一条警告，`.getOrNull()` 只是把警告换到它头上。
     */
    private suspend fun withMainQuietly(action: String, block: suspend (MediampPlayer) -> Unit) {
        try {
            withMain(block)
        } catch (error: Throwable) {
            CLog.w(TAG, "$action failed: ${error.message}")
        }
    }

    /** 取消协程作用域并吞掉异常（已取消的作用域上 `cancel()` 是幂等的）。 */
    private fun cancelQuietly(target: CoroutineScope) {
        try {
            target.cancel()
        } catch (error: Throwable) {
            CLog.w(TAG, "cancel scope failed: ${error.message}")
        }
    }

    // ---- PlayerEngine ----

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(
        items: List<PlayerEngine.Item>,
        startIndex: Int,
        playWhenReady: Boolean,
        startPositionMs: Long,
    ) {
        if (released) return
        val idx: Int
        val changedQueue: Boolean
        synchronized(lock) {
            this.items.clear()
            this.items.addAll(items)
            idx = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
            current = idx
            if (mode == PlayerEngine.Mode.SHUFFLE) rebuildShuffleOrder() else shuffleOrder = null
            lastReportedIndex = -1
            changedQueue = true
        }
        intentPlay = playWhenReady
        if (changedQueue) listener?.onQueueChanged()
        // 起始位置随这次打开一起下发。`openCurrent` 会把它交给
        // `setMediaData(startPositionMillis = ...)`，mediamp 在打开媒体时一次到位；
        // 让调用方在 `setQueue` 之后补 `seekTo` 会在 mediamp 的 Idle 阶段被丢弃
        // （`seekTo` 只在 Ready/Ended 生效），恢复进度就变成了「显示 42s、实际 0s」。
        openCurrent(playWhenReady, startPositionMs.coerceAtLeast(0L))
    }

    override fun replaceItem(index: Int, item: PlayerEngine.Item) {
        val isCurrent: Boolean
        synchronized(lock) {
            if (index !in items.indices) return
            items[index] = item
            isCurrent = index == current
        }
        listener?.onQueueChanged()
        // 换的是当前项（换源）：保持位置重开。
        if (isCurrent) {
            val pos = lastSnapshot.positionMs
            openCurrent(intentPlay, startPositionMs = pos)
        }
    }

    override fun append(items: List<PlayerEngine.Item>) {
        synchronized(lock) { this.items.addAll(items) }
        listener?.onQueueChanged()
    }

    override fun insertAfter(index: Int, item: PlayerEngine.Item) {
        synchronized(lock) {
            val at = (index + 1).coerceIn(0, items.size)
            items.add(at, item)
            if (at <= current) current++
        }
        listener?.onQueueChanged()
    }

    override fun remove(index: Int) {
        synchronized(lock) {
            if (index !in items.indices) return
            items.removeAt(index)
            if (index < current) current--
            if (current >= items.size) current = items.size - 1
        }
        listener?.onQueueChanged()
    }

    override fun clear() {
        synchronized(lock) {
            items.clear()
            current = -1
            lastReportedIndex = -1
        }
        intentPlay = false
        scope.launch { withMainQuietly("stopPlayback") { it.stopPlayback() } }
        listener?.onQueueChanged()
    }

    override fun togglePlayPause() {
        if (intentPlay) pause() else play()
    }

    override fun play() {
        intentPlay = true
        // 打开期间不直接调 `player.play()`（mediamp 在 Idle/Opening 早期会 no-op）。
        // `loadMedia` 会在 `setMediaData` 时读**当时最新**的 `intentPlay`，
        // 所以这里只设意图就够——打开完成时自然会以 playWhenReady=true 起播。
        val isLoading = synchronized(lock) { opening }
        if (isLoading) return
        scope.launch { withMainQuietly("play") { it.play() } }
    }

    override fun pause() {
        intentPlay = false
        // mediamp 的 pause 永不被丢弃（包括 buffering / opening 期间），可直接调。
        scope.launch { withMainQuietly("pause") { it.pause() } }
    }

    override fun seekTo(positionMs: Long) {
        // 媒体还没打开时（`setMediaData` 尚未完成），`seekTo` 会被 mediamp 忽略
        // （它只在 Ready / Ended 下生效）。快照恢复的路径正是这样：
        // `setQueue(...)` 异步打开媒体 → 紧接着 `seekTo(恢复位置)`。
        // 不缓冲的话这次 seek 直接丢失，重启后进度回到 0。
        //
        // 因此打开期间先记下来，`setMediaData` 完成后立刻应用。
        synchronized(lock) {
            if (opening) {
                pendingSeekMs = positionMs
                return
            }
        }
        scope.launch { withMainQuietly("seekTo($positionMs)") { it.seekTo(positionMs) } }
    }

    override fun skipToNext(): Boolean = advanceInternal(autoPlay = intentPlay)

    override fun skipToPrevious(): Boolean {
        val target: Int
        synchronized(lock) {
            if (items.isEmpty()) return false
            target = when (mode) {
                PlayerEngine.Mode.SHUFFLE -> previousShuffleIndex()
                PlayerEngine.Mode.SEQUENTIAL -> current - 1
                else -> (current - 1 + items.size) % items.size
            }
            if (target < 0) return false
            current = target
        }
        openCurrent(intentPlay)
        return true
    }

    override fun skipToIndex(index: Int) {
        synchronized(lock) {
            if (index !in items.indices) return
            current = index
        }
        openCurrent(intentPlay)
    }

    override fun setMode(mode: PlayerEngine.Mode) {
        synchronized(lock) {
            this.mode = mode
            if (mode == PlayerEngine.Mode.SHUFFLE) rebuildShuffleOrder() else shuffleOrder = null
        }
        lastSnapshot = lastSnapshot.copy(mode = mode)
    }

    override fun snapshot(): PlayerEngine.Snapshot = lastSnapshot

    override fun itemCount(): Int = synchronized(lock) { items.size }

    override fun currentIndex(): Int = synchronized(lock) { current }

    override fun itemAt(index: Int): PlayerEngine.Item? = synchronized(lock) { items.getOrNull(index) }

    override fun currentItem(): PlayerEngine.Item? = synchronized(lock) { items.getOrNull(current) }

    override fun playWhenReady(): Boolean = intentPlay

    override fun release() {
        if (released) return
        released = true
        synchronized(lock) { loadSeq += 1 }
        cancelQuietly(resolverScope)
        cancelQuietly(scope)
        // close 可以从任意线程调、且幂等，但构造过才需要关——
        // 没构造过就取 `player` 会触发 lazy，白白加载一次 libmpv。
        if (isPlayerCreated()) {
            try {
                player.close()
            } catch (error: Throwable) {
                CLog.w(TAG, "close player failed: ${error.message}")
            }
        }
    }

    // ---- 内部 ----

    /**
     * 打开当前项。
     *
     * `cymusic://` 条目先在 [resolverScope] 上解析成真实地址，再交给 mediamp。
     * 解析期间用户可能已经切歌，用 [loadSeq] 作废在途结果。
     */
    private fun openCurrent(playWhenReady: Boolean, startPositionMs: Long = 0L) {
        if (released) return
        val seq: Int
        val item: PlayerEngine.Item
        synchronized(lock) {
            loadSeq += 1
            seq = loadSeq
            item = items.getOrNull(current) ?: return
            // **`opening` 必须在这里置位，不能等 `loadMedia`**。
            //
            // `openCurrent` → 解析协程 → `loadMedia` 之间有一个窗口：解析要走网络，
            // 可能几十到几百毫秒。协调层恢复快照的顺序是 `setQueue(...)` 之后**立刻**
            // `seekTo(恢复位置)`，落在这个窗口里时若 `opening == false`，seek 会直接
            // 透传给 mediamp；而此时媒体仍处于 Idle，mediamp 的 `seekTo` 只在
            // Ready/Ended 生效，于是**静默丢弃**——进度条显示的是协调层写进 state 的
            // 快照值（正确），但真实媒体位置是 0，一点播放就从头开始。
            //
            // 置位放在持锁的这里还有第二个好处：清空 `pendingSeekMs` 与递增
            // `loadSeq` 是同一把锁下的原子动作，晚到的 seek 一定会被这次打开捕获。
            opening = true
            pendingSeekMs = null
        }
        // **不要在这里写 `intentPlay`**：它由调用方（play/pause/setQueue）决定。
        // 协调层的 `skipToIndex(i)` → `play()` 顺序里，后者在打开真正开始前就把意图设成
        // true 并同步返回；这里若用旧值（false）覆盖回去，就表现为
        // 「点了播放但 playWhenReady 始终是 false」——实测踩到过。

        resolverScope.launch {
            val url = if (item.uri.startsWith("cymusic://")) {
                // 没有解析器就等于解析失败，同样要走收尾，否则 `opening` 会永远为 true，
                // 之后所有 `seekTo` 都被当「打开期间」无限缓冲。
                val resolve = resolveUrl
                if (resolve == null) "" else runCatching { resolve(item) }.getOrNull().orEmpty()
            } else {
                item.uri
            }
            if (url.isBlank()) {
                // 解析失败：解析侧已用 reportError 计过失败，这里不再重复报。
                // 但必须退出「打开中」状态，否则 seek/play 的缓冲逻辑再也不会解冻。
                synchronized(lock) {
                    if (seq == loadSeq) {
                        opening = false
                        pendingSeekMs = null
                    }
                }
                return@launch
            }
            // 排队期间用户可能已经切歌。
            if (synchronized(lock) { seq != loadSeq }) return@launch
            loadMedia(url, playWhenReady, startPositionMs)
        }
    }

    private suspend fun loadMedia(url: String, requestedPlay: Boolean, startPositionMs: Long) {
        // `opening` 已由 [openCurrent] 在持锁时置位；这里不再重复设置，
        // 但仍写一次是为了覆盖「本函数被其它路径直接调用」的未来改动。
        synchronized(lock) { opening = true }
        try {
            // 用**调用时最新的意图**，而不是发起打开时捕获的那份。
            //
            // 协调层的顺序是 `skipToIndex(i)` → `play()`：后者在打开真正开始前就执行了，
            // 而 `skipToIndex` 传下来的 `playWhenReady` 还是旧值（通常是 false）。
            // 用捕获值会让「点歌必须出声」这条语义失效。这里读 `intentPlay` 兜住。
            val shouldPlay = intentPlay || requestedPlay
            CLog.d(TAG, "setMediaData: playWhenReady=$shouldPlay start=${startPositionMs}ms")
            // **先在 IO 上取 `player`**：`by lazy` 首次求值会加载 libmpv 原生库 +
            // `mpv_initialize()`（几百毫秒）。若这一步发生在下面的 `Dispatchers.Swing`
            // 里，就是「首次点歌时整个界面卡一下」。
            // 正常路径下 [prewarm] 已经建好了，这里只是兜底。
            val mp = withContext(Dispatchers.IO) { player }
            withContext(Dispatchers.Swing) {
                mp.setMediaData(
                    data = UriMediaData(url, emptyMap(), MediaExtraFiles()),
                    playWhenReady = shouldPlay,
                    startPositionMillis = startPositionMs,
                )
            }
            CLog.i(TAG, "opened: ${url.take(80)}")
            // 打开完成：把打开期间缓冲的 seek 应用上去。
            val pending = synchronized(lock) {
                opening = false
                pendingSeekMs.also { pendingSeekMs = null }
            }
            if (pending != null) {
                CLog.d(TAG, "applying pending seek: ${pending}ms")
                withContext(Dispatchers.Swing) { runCatching { mp.seekTo(pending) } }
            }
            // 打开期间用户可能已经点了播放：`play()` 见 `opening == true` 会**直接返回**，
            // 只把 `intentPlay` 置真；而上面的 `shouldPlay` 是在 `setMediaData` 之前读的，
            // 那时还是 false（快照恢复固定 playWhenReady=false）。不在这里补一次，
            // 恢复后点播放就会「没反应」——媒体其实已经带着正确位置打开了，只是没人去播。
            if (intentPlay && !shouldPlay) {
                CLog.d(TAG, "play intent arrived during opening; resuming")
                withContext(Dispatchers.Swing) { runCatching { mp.play() } }
            }
        } catch (e: org.openani.mediamp.MediaLoadCancellationException) {
            synchronized(lock) { opening = false; pendingSeekMs = null }
            // **正常路径**：被更新的 setMediaData 取代（用户快速切歌）。
            // mediamp 用异常表达「这次加载被取代」，不是错误。按 KDoc 的要求先 ensureActive。
            CLog.d(TAG, "load superseded: $url")
        } catch (e: org.openani.mediamp.PlaybackException) {
            synchronized(lock) { opening = false; pendingSeekMs = null }
            CLog.w(TAG, "load failed: $url", e)
            listener?.onError(e.message ?: "播放失败")
        } catch (e: Throwable) {
            synchronized(lock) { opening = false; pendingSeekMs = null }
            CLog.w(TAG, "load failed unexpectedly: $url", e)
            listener?.onError(e.message ?: "播放失败")
        }
    }

    private fun advanceInternal(autoPlay: Boolean): Boolean {
        val target: Int
        synchronized(lock) {
            if (items.isEmpty()) return false
            target = when (mode) {
                PlayerEngine.Mode.REPEAT_ONE -> current
                PlayerEngine.Mode.SHUFFLE -> nextShuffleIndex()
                PlayerEngine.Mode.REPEAT_ALL -> (current + 1) % items.size
                PlayerEngine.Mode.SEQUENTIAL -> current + 1
            }
            if (target >= items.size) return false
            current = target
        }
        openCurrent(autoPlay)
        return true
    }

    // ---- shuffle ----

    private var shuffleOrder: IntArray? = null

    private fun rebuildShuffleOrder() {
        val order = items.indices.shuffled().toIntArray()
        val pos = order.indexOf(current)
        if (pos > 0) {
            order[pos] = order[0]
            order[0] = current
        }
        shuffleOrder = order
    }

    private fun nextShuffleIndex(): Int {
        val order = shuffleOrder ?: run { rebuildShuffleOrder(); shuffleOrder!! }
        val pos = order.indexOf(current)
        return order.getOrNull(pos + 1) ?: order.firstOrNull() ?: current
    }

    private fun previousShuffleIndex(): Int {
        val order = shuffleOrder ?: run { rebuildShuffleOrder(); shuffleOrder!! }
        val pos = order.indexOf(current)
        return if (pos > 0) order[pos - 1] else order.lastOrNull() ?: current
    }

    /** `player` 是否已经被真实构造过（`by lazy` 一旦取值就会加载原生库，不能随便触发）。 */
    private fun isPlayerCreated(): Boolean = playerDelegate.isInitialized()

    private companion object {
        const val TAG = "MpvPlayerEngine"
    }
}
