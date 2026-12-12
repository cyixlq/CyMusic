package top.cyixlq.cymusic.playback

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.MusicPlayerService
import top.cyixlq.cymusic.R
import top.cyixlq.cymusic.cache.MediaCache
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.isLocalFile
import top.cyixlq.cymusic.utils.CLog
import top.cyixlq.cymusic.utils.needsPrepareAfterSeek
import top.cyixlq.cymusic.utils.nextLowerQuality
import top.cyixlq.cymusic.utils.shouldSkipAfterFailure

/**
 * Android 端的播放宿主：唯一持有 Media3 `MediaController` 的地方。
 *
 * 职责边界（阶段 5 的分层）：
 * - **这里**：连接 `MusicPlayerService`、把 `MediaController` 包成 [PlayerEngine]、
 *   建 [PlaybackCoordinator]、播放失败时的音质降级与自动跳歌、缓存保护、进度心跳。
 * - **[PlaybackCoordinator]**：状态流、歌词、队列语义、快照——与引擎无关的业务规则。
 * - **[top.cyixlq.cymusic.utils.PlaybackRepository]**：纯门面，调用点一行不改。
 *
 * 为什么失败处理留在这里：它要读 `PlaybackException` 的错误码、异常链、Media3 的
 * `STATE_*`，还要读字符串资源——全是 Android 专有的东西。编排层只提供
 * [PlaybackCoordinator.retryCurrentAtLowerQuality] 与 [PlaybackCoordinator.reportError]
 * 这两个平台无关的落点。
 *
 * 提示不在这一层弹：确认放弃时只调 [PlaybackCoordinator.reportError]（推进
 * `PlaybackState.errorSeq`），由壳层的 `PlaybackErrorToasts` 统一走 Sonner。
 *
 * 线程模型：所有公开方法都在主线程上工作；非主线程调用会被投递回主线程。
 */
object AndroidPlaybackHost {

    private const val TAG = "AndroidPlaybackHost"
    private const val POSITION_UPDATE_INTERVAL_MS = 500L
    private const val SKIP_AFTER_FAILURE_MILLIS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var appContext: Context? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    /**
     * 当前编排层。引擎就绪时构造，断开时置空。
     *
     * 不在启动时就建一个空实例：构造要注入引擎，而引擎来自异步的服务连接。
     * 门面在未就绪时读到 null，拿到的是自己那份空状态——那正是「还没连上」该有的样子。
     */
    @Volatile
    private var playbackCoordinator: PlaybackCoordinator? = null

    /** 当前引擎，断开时释放（摘掉 Media3 监听，避免旧引擎继续持有回调）。 */
    private var activeEngine: Media3PlayerEngine? = null

    /** 引擎就绪前的待执行动作；连接成功后按入队顺序执行。 */
    private val pendingActions = ArrayDeque<(PlaybackCoordinator) -> Unit>()

    /**
     * 门面向 UI 暴露的状态流。
     *
     * 必须是**跨重连稳定的同一个对象**：Compose 的 `collectAsStateWithLifecycle`
     * 会把流本身放进 `remember`，重连时换一个新实例等于订阅丢了一半。
     * 编排层实例却会随重连重建，所以这里把每次新建的编排层状态转发进来。
     */
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _queueState = MutableStateFlow(PlaybackQueueState())
    val queueState: StateFlow<PlaybackQueueState> = _queueState.asStateFlow()

    /** 状态转发任务；重连时先取消旧任务，避免旧编排层继续覆盖新状态。 */
    private var stateBridgeJob: Job? = null
    private var queueBridgeJob: Job? = null

    /** 当前编排层；未连接时为 null。 */
    val coordinator: PlaybackCoordinator?
        get() = playbackCoordinator

    // ---- 连接 ----

    /** 记录 Application Context；重复调用以最后一次为准。 */
    fun initialize(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { initialize(context) }
            return
        }
        appContext = context.applicationContext
    }

    /** 连接播放服务（幂等）。 */
    fun connect() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { connect() }
            return
        }
        connectIfNeeded()
    }

    /**
     * 确保编排层就绪后执行 [block]。
     *
     * 未连接时把动作排进队列并触发连接——原 `PlaybackRepository.dispatch` 的语义，
     * 保证「用户点了播放但服务还没连上」这一常见启动顺序不会静默丢操作。
     */
    fun withCoordinator(block: (PlaybackCoordinator) -> Unit) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { withCoordinator(block) }
            return
        }
        val ready = playbackCoordinator
        if (ready != null) {
            block(ready)
        } else {
            pendingActions.addLast(block)
            connectIfNeeded()
        }
    }

    /**
     * 立即把快照写盘；给 `MusicPlayerService` 的销毁路径用。
     *
     * @param positionMs 调用方拿到的精确位置（会话侧 `player.currentPosition`）。
     *   优先于 `MediaController` 的估算值写进快照——杀进程时估算值可能比真实位置
     *   旧几秒。null 时退回引擎读取。
     */
    fun persistNow(positionMs: Long? = null) {
        playbackCoordinator?.persistNow(positionMs)
    }

    /**
     * 测试用：直接装入一个编排层，跳过 Media3 连接。
     *
     * 存在的理由：门面的正确性（「每个公有方法最终都落到引擎上」）只能在有引擎时验证，
     * 而真实引擎要连 `MusicPlayerService`。这个缝让测试用假引擎跑同一条门面链路——
     * 测的是**转发本身**，不是 Media3。
     *
     * 生产代码不调用它。
     */
    @VisibleForTesting
    internal fun installCoordinatorForTest(coordinator: PlaybackCoordinator?) {
        playbackCoordinator = coordinator
        if (coordinator != null) {
            // 与生产路径保持一致：门面的 `state` / `queueState` 由转发任务填充，
            // 测试跳过连接时也必须接上，否则测的是「永远为空的流」而不是转发逻辑。
            bridgeState(coordinator)
        } else {
            stateBridgeJob?.cancel()
            queueBridgeJob?.cancel()
            stateBridgeJob = null
            queueBridgeJob = null
            _state.value = PlaybackState()
            _queueState.value = PlaybackQueueState()
        }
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
        // `addListener` 的第二个参数是 Guava 的 `Executor`（`ListenableFuture` 接口要求），
        // 不能换成协程调度器。这里用「立即在当前线程执行」的 lambda——
        // 真正的线程切换靠里面的 `scope.launch`，所以不需要 Guava 的 `directExecutor()`。
        future.addListener({
            scope.launch {
                if (controllerFuture !== future) return@launch
                try {
                    val controller = future.get()
                    mediaController = controller
                    onEngineReady(controller)
                } catch (exception: Exception) {
                    CLog.e(TAG, "Playback service connection failed", exception)
                    controllerFuture = null
                    pendingActions.clear()
                }
            }
        }, Runnable::run)
    }

    /**
     * 引擎就绪：建编排层、恢复快照、补执行排队动作。
     *
     * **C1（listener 单槽位）的落点**：给 [Media3PlayerEngine] 设 `PlayerEngine.Listener`
     * 的只有 [PlaybackCoordinator]（构造时）。Host 自己**不**调 `engine.setListener`——
     * 它需要的那两条切歌动作走 `coordinator.addTrackChangeObserver`。
     *
     * 这里挂的 [Player.Listener] 是 **Media3 的**接口，和 `PlayerEngine.Listener` 是两个
     * 不同的槽位，不违反 C1。
     */
    private fun onEngineReady(controller: MediaController) {
        val engine = Media3PlayerEngine(controller)
        controller.addListener(playerListener)
        // 引擎装上之后再建编排层：它的构造里就会 setListener。
        val coordinator = newCoordinator(engine)
        activeEngine = engine
        PlayerEngineHolder.install(engine)
        playbackCoordinator = coordinator
        bridgeState(coordinator)

        // 恢复快照：编排层内部保证「队列非空就不恢复」，用户先点了歌也不会被顶掉。
        coordinator.restoreFromSnapshot()
        // 恢复之后（或重连到一个已在播放的服务时）从引擎全量同步一次：
        // 队列、当前曲目、播放模式都已在引擎里，但没有事件会把这些报过来。
        coordinator.syncFromEngine()
        if (controller.isPlaying) startPositionUpdates()

        while (pendingActions.isNotEmpty()) {
            // 单个动作失败不能连累后面的；编排层已就绪，后面的动作仍然有效。
            runCatching { pendingActions.removeFirst().invoke(coordinator) }
                .onFailure { CLog.e(TAG, "pending playback action failed", it) }
        }
    }

    /**
     * 构造编排层。
     *
     * Android 侧注入：
     * - `qualityProvider`：每次现读用户设置，改完设置立即生效；
     * - `playUri`：默认的 `cymusic://` 协议，由服务的 `ResolvingDataSource` 在加载时解析；
     * - `scope`：主线程作用域，与 Media3 的回调线程一致。
     */
    private fun newCoordinator(engine: PlayerEngine): PlaybackCoordinator {
        val context = appContext ?: error("AndroidPlaybackHost.initialize() not called")
        val coordinator = PlaybackCoordinator(
            engine = engine,
            localLyricReader = AndroidLocalLyricReader(context),
            snapshots = PlaybackSnapshotStore(PreferenceStringStore),
            scope = scope,
            qualityProvider = { SettingsStore(PreferenceStringStore).quality() },
            // Media3 的错误先在下面的 `onPlaybackError` 里逐级降质重试，途中失败
            // 很可能被救回来。引擎回调若也推进 errorSeq，用户会看到「其实播出来了」
            // 却又闪一条失败提示——所以只让平台入口确认放弃时的 `reportError` 计数。
            engineErrorsAreFinal = false,
        )
        // **C2**：切歌后自动加载歌词 + 保护当前歌曲不被缓存淘汰。
        // 挂在编排层的切歌回调上而不是自己再挂一个引擎 listener——引擎 listener
        // 单槽位已被编排层占用（C1）。观察者内部只做「查缓存 + 起协程」，不阻塞回调。
        coordinator.addTrackChangeObserver { current ->
            current?.song?.let(coordinator::ensureLyricLoaded)
            MediaCache.protectCurrentSong(current?.cacheKey)
        }
        return coordinator
    }

    /** 把编排层的状态转发到门面用的固定流上；重连时先取消旧的转发任务。 */
    private fun bridgeState(coordinator: PlaybackCoordinator) {
        stateBridgeJob?.cancel()
        queueBridgeJob?.cancel()
        stateBridgeJob = scope.launch {
            coordinator.state.collect { _state.value = it }
        }
        queueBridgeJob = scope.launch {
            coordinator.queueState.collect { _queueState.value = it }
        }
    }

    // ---- 监听 ----

    /**
     * 服务连接层监听。只有它属于 Host 自己。
     *
     * `MediaController.Listener` 与 `Media3PlayerEngine` 内部的 `Player.Listener`
     * 是互不相干的两个接口，各自有独立槽位。
     */
    private val controllerListener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            if (mediaController !== controller) return
            // 断开前先落盘一次：这个时刻之后再也读不到引擎，攒在防抖窗口里的位置更新会丢。
            // 与 `persistBeforeServiceStops` 是同一条语义，但那个只覆盖服务主动销毁的路径。
            playbackCoordinator?.persistNow()
            controller.removeListener(playerListener)
            // 摘掉引擎自己的 Media3 监听：否则旧引擎（以及它持有的 controller）
            // 会一直挂在回调上，重连后两条链同时改状态。
            activeEngine?.release()
            activeEngine = null
            mediaController = null
            controllerFuture = null
            playbackCoordinator = null
            PlayerEngineHolder.install(null)
            mainHandler.removeCallbacks(positionUpdater)
            pendingActions.clear()
            stateBridgeJob?.cancel()
            queueBridgeJob?.cancel()
            stateBridgeJob = null
            queueBridgeJob = null
            // 断开即回到空状态：否则 UI 会一直显示「上一个会话的最后一首歌」。
            _state.value = PlaybackState()
            _queueState.value = PlaybackQueueState()
        }
    }

    /**
     * Media3 层监听：只负责播放/暂停的心跳启停与失败处理。
     *
     * 状态同步**不在这里**——状态由 [Media3PlayerEngine] 的 `onEvents` 经
     * `PlayerEngine.Listener` 上报给编排层。重复在这里同步会让两条路径互相覆盖。
     */
    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startPositionUpdates()
            } else {
                mainHandler.removeCallbacks(positionUpdater)
                // 暂停瞬间补一次：暂停位置就是下次启动要恢复的位置。
                playbackCoordinator?.refreshProgress()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            onPlaybackError(error)
        }
    }

    /**
     * 进度心跳。
     *
     * Media3 的 `onEvents` 只在事件发生时回调，不会每 500ms 报一次位置；
     * 没有这条心跳，播放页进度条会在两次事件之间冻住。原实现同样靠这个 Runnable
     * 更新 `_state.position`，这里改成经编排层的 [PlaybackCoordinator.refreshProgress]，
     * 顺带复用它的快照防抖。
     */
    private val positionUpdater = object : Runnable {
        override fun run() {
            val controller = mediaController
            if (controller?.isPlaying != true) return
            playbackCoordinator?.refreshProgress()
            mainHandler.postDelayed(this, POSITION_UPDATE_INTERVAL_MS)
        }
    }

    private fun startPositionUpdates() {
        mainHandler.removeCallbacks(positionUpdater)
        mainHandler.post(positionUpdater)
    }

    // ---- 失败处理（Android 专有：Media3 错误码 + 音质降级） ----

    private fun onPlaybackError(error: PlaybackException) {
        val controller = mediaController ?: run {
            reportPlaybackFailure(null, error)
            return
        }
        // 本地文件被删：换音质也没用，直接提示并跳到下一首。
        if (reportMissingLocalFile(controller, error)) return
        // 优先降级：只要能再降一档就继续试，不判失败、不切歌。
        if (retryWithLowerQuality(controller)) return
        // 所有音质都拿不到有效地址：判播放失败，提示后切下一首。
        reportPlaybackFailure(controller, error)
    }

    /**
     * 当前音质解析失败时，按 [nextLowerQuality] 逐级降级重试。
     *
     * 每首歌失败后都要把降级顺序走完才算失败：平台声明的 `availableQualities` 并不可靠
     * （曾出现声明 320k 但解析不出地址），因此没有更低的**已声明**档位时仍会兜底尝试
     * 更低档，不能凭声明集合提前放弃。
     *
     * 本地文件不走这条路：音质是平台概念，本地文件只有一个源，降级没有意义。
     */
    private fun retryWithLowerQuality(controller: MediaController): Boolean {
        val info = controller.currentMediaItem?.toPlaylistItemInfo() ?: return false
        if (info.song.isLocalFile) return false
        val currentQuality = info.quality?.let { id -> Quality.entries.firstOrNull { it.id == id } } ?: return false
        val next = nextLowerQuality(currentQuality, info.song.availableQualities)
        if (next == null) {
            CLog.w(TAG, "playback failed at ${currentQuality.id}; all qualities exhausted for ${info.songKey}")
            return false
        }
        val coordinator = playbackCoordinator ?: return false
        CLog.i(TAG, "playback failed at ${currentQuality.id}; retry ${info.songKey} at ${next.id}")
        return coordinator.retryCurrentAtLowerQuality(next)
    }

    /**
     * 本地音频文件已被删除（用户在文件管理里删了、或从下载列表勾选「同时删除本地文件」）。
     *
     * 与「网络/解析失败」区分开：音质降级对本地文件毫无意义，提示文案也要明确说文件被删除。
     * 处理方式与播放失败一致——队列里还有歌就自动跳下一首，没有就停下。
     *
     * @return true 表示本次错误已由这里处理（调用方不要再走降级/通用失败分支）。
     */
    private fun reportMissingLocalFile(controller: MediaController, error: PlaybackException): Boolean {
        val info = controller.currentMediaItem?.toPlaylistItemInfo() ?: return false
        if (!info.song.isLocalFile) return false
        // 只有「找不到文件 / 无法读取」才算被删除；其他错误（如格式损坏）仍走通用失败。
        val missing = error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ||
            error.causeChain().any { it is java.io.FileNotFoundException }
        if (!missing) return false
        CLog.w(TAG, "local file missing for ${info.songKey}: ${info.song.localUri}")
        val canSkip = shouldSkipAfterFailure(
            repeatMode = controller.repeatMode,
            mediaItemCount = controller.mediaItemCount,
            hasNextMediaItem = controller.hasNextMediaItem(),
        )
        val context = appContext
        val message = when {
            context == null -> info.song.name
            canSkip -> context.getString(R.string.play_error_file_removed_skip, info.song.name)
            else -> context.getString(R.string.play_error_file_removed, info.song.name)
        }
        // 只走 `reportError` 这一条：它会推进 `PlaybackState.errorSeq`，由壳层的
        // `PlaybackErrorToasts` 弹 Sonner。这里**不再** `message.toastShort()`——
        // 否则同一个失败会同时出系统 Toast 与 Sonner 两条，而且系统 Toast 不受
        // 「一首歌一次」的约束。
        playbackCoordinator?.reportError(message)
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
    private fun reportPlaybackFailure(controller: MediaController?, error: PlaybackException) {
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
        // 同 `reportMissingLocalFile`：提示统一由 `errorSeq` → Sonner 走，
        // 不再额外弹一条系统 Toast（两条同现、且系统 Toast 不受去重约束）。
        playbackCoordinator?.reportError(message)
        if (!canSkip) {
            controller?.pause()
            return
        }
        // canSkip 为真蕴含 controller 非空，这里取成 val 是为了让 lambda 里也有非空类型。
        val target = controller
        mainHandler.postDelayed({
            // 这几秒里用户可能已经自己切歌或重试，只在仍停留在失败曲目时才自动跳过。
            if (target.currentMediaItem?.mediaId != failedItemId) return@postDelayed
            if (!target.hasNextMediaItem()) return@postDelayed
            CLog.i(TAG, "skip to next after failure: from ${failedItemId?.take(8)}, state=$failedState, keepPlaying=$shouldKeepPlaying")
            target.seekToNextMediaItem()
            // 失败后播放器停在 STATE_IDLE，seekToNextMediaItem 只换索引不会加载新曲目；
            // 不显式 prepare 的话下一首既不出声也不会再报错，表现为卡住不再自动跳过。
            if (needsPrepareAfterSeek(failedState) || needsPrepareAfterSeek(target.playbackState)) {
                target.prepare()
            }
            if (shouldKeepPlaying) target.play()
        }, SKIP_AFTER_FAILURE_MILLIS)
    }
}
