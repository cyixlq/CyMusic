package top.cyixlq.cymusic.desktop.playback

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackCoordinator
import top.cyixlq.cymusic.playback.PlaybackSnapshotStore
import top.cyixlq.cymusic.playback.PlayerEngine
import top.cyixlq.cymusic.source.PlayUrlResult
import top.cyixlq.cymusic.source.PlayUrlSource
import top.cyixlq.cymusic.source.SourceEngine
import top.cyixlq.cymusic.source.SourcePlatform
import top.cyixlq.cymusic.source.buildMusicInfo
import top.cyixlq.cymusic.utils.CLog

/**
 * 桌面端的播放宿主：把「音源解析 → 编排层 → VLC」这三段串起来。
 *
 * 与 Android 的 [top.cyixlq.cymusic.playback.PlaybackCoordinator] 关系完全对称，
 * 区别只在两个切口：
 *
 * 1. **没有 `cymusic://` 协议层**。Android 把 `cymusic://平台/ID?q=音质` 交给
 *    `ResolvingDataSource`，在真正加载时才解析；桌面没有 Media3 这一层，
 *    [PlayerEngine]（VLCJ）需要**真实地址**。所以这里注入
 *    `playUri = { song, quality -> 解析结果 }`，在入队时就解析。
 * 2. **解析是同步阻塞的**（[SourceEngine.resolve] 最长 30s）。因此 [playSong]
 *    把整条链路扔到 IO 线程，UI 线程只做「点一下」。
 *
 * 代价（阶段 6 再处理）：`PlaybackCoordinator` 里凡是「一次构造多条 [PlayerEngine.Item]」
 * 的方法（`playSongs` / `addSongs` / `restoreFromSnapshot`）在桌面端都会**逐首同步解析**，
 * 一个 100 首的歌单要几分钟。所以本类**不**暴露这些入口，也不做队列恢复——
 * 恢复一条 100 首的快照同样要解析 100 次。真正解法是「惰性解析 / 预解析下一首」，
 * 那要改 `playUri` 的契约（从「同步返回地址」变成「异步可等待」），超出本任务范围。
 */
class DesktopPlaybackHost(
    sourceHost: SourcePlatform,
    private val scope: CoroutineScope,
    /**
     * 播放引擎的构造器。
     *
     * 默认构造 [VlcPlayerEngine]（构造本身不加载 libVLC，不会抛）；测试注入假引擎，
     * 就能在不起 VLC、不联网的前提下验证「点歌 → 入队」这条链。
     */
    private val engineProvider: () -> PlayerEngine = { VlcPlayerEngine() },
    /**
     * 播放地址解析。
     *
     * 默认用真实的 [SourceEngine]（QuickJS 跑 lx 音源插件）；测试注入假实现。
     * 注意：[SourceEngine] 的 `start()` 是阻塞的（最长 10s），本类只在后台线程调用它，
     * 且 `resolve()` 自己会等 init 完成，所以「用户抢在引擎就绪前点歌」不会丢。
     */
    private val playUrlSource: PlayUrlSource = SourceEngine(sourceHost),

    /**
     * 下载用的引擎实例。
     *
     * 与 [playUrlSource] 分开：下载是低频操作，共用同一个引擎实例会与播放抢
     * 同一把 JS 线程锁；独立实例的代价只是多一次插件初始化（与 Android 的
     * `DownloadWorker` 做法一致）。
     */
    val downloadEngine: SourceEngine = SourceEngine(sourceHost),
    snapshots: PlaybackSnapshotStore = PlaybackSnapshotStore(PreferenceStringStore),
    private val qualityProvider: () -> Quality = { Quality.K320 },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private val engine: PlayerEngine = engineProvider()

    /** 编排层。UI 只读它的 [PlaybackCoordinator.state] / [PlaybackCoordinator.queueState]。 */
    val coordinator: PlaybackCoordinator = PlaybackCoordinator(
        engine = engine,
        localLyricReader = DesktopLocalLyricReader,
        snapshots = snapshots,
        scope = scope,
        ioDispatcher = ioDispatcher,
        qualityProvider = qualityProvider,
        playUri = ::resolvePlayUri,
    )

    /**
     * 串行化「解析 + 入队」。
     *
     * 解析最长 30s，用户很可能在等待期间连点几首。不加锁的话两个 `playSong` 会同时读到
     * 「队列为空」然后各自 `setQueue`，后完成的那个把先点的挤掉，表现为「点了两首只放一首」。
     */
    private val playGate = Mutex()

    @Volatile
    private var released = false

    init {
        // 先把 libVLC 加载起来（几百毫秒）。失败只记录、不抛：
        // 用户照样能浏览歌单，只有点歌时才会看到「VLC 不可用」。
        scope.launch(ioDispatcher) {
            runCatching { (engine as? VlcPlayerEngine)?.ensureInitialized() }
                .onFailure {
                    CLog.e(TAG, "libVLC init failed", it)
                    // 走**同一条**失败通道（`reportError` 会推进 `errorSeq`）而不是自己
                    // 再维护一条 `startupError` 流：
                    // - 提示层只需要观察一个判据，「启动错一次 + 单曲失败若干」都走它；
                    // - 少一条流就少一份「谁先谁后、要不要去重」的规则。
                    // 文案自带「桌面播放不可用」，整场会话都成立的含义写在这里。
                    coordinator.reportError(it.message ?: "libVLC 加载失败，桌面播放不可用")
                }
        }
        // 音源引擎同步启动：它要跑完 preload + 插件初始化，越早开始，第一下点歌越快。
        (playUrlSource as? SourceEngine)?.let { source ->
            scope.launch(ioDispatcher) {
                val started = runCatching { source.start() }.getOrDefault(false)
                if (!started) CLog.w(TAG, "source engine not ready; play url resolution will fail")
            }
        }
        // 切歌后自动加载歌词。Android 侧一直是靠这条观察者拿歌词的
        // （见 AndroidPlaybackHost），桌面端此前漏了这一步，表现为「歌词永远是空的」。
        // 观察者在引擎回调线程上同步触发，`ensureLyricLoaded` 内部只做缓存查表 + 起协程，
        // 不会阻塞播放，符合观察者「必须非阻塞」的约束。
        coordinator.addTrackChangeObserver { current ->
            current?.song?.let(coordinator::ensureLyricLoaded)
        }
    }

    /**
     * 播放一首歌。
     *
     * 「插到当前曲目之后并立刻播放」的语义由 [PlaybackCoordinator.playSong] 负责，
     * 这里只负责**不阻塞 UI**：解析地址要联网，最长 30s。
     *
     * @param quality 省略时取这首歌声明可用的最高档（过滤掉本期不可用的 `flac24bit`），
     *   一首歌都没有声明时退回 [qualityProvider]（默认 320k）。
     */
    fun playSong(song: Song, quality: Quality = qualityFor(song)) {
        CLog.i(TAG, "playSong: ${song.platform.id}:${song.id} ${song.name} quality=${quality.id}")
        if (released) return
        scope.launch(ioDispatcher) {
            playGate.withLock {
                // 等锁期间宿主可能已经被关掉（窗口关闭）。
                if (released) return@withLock
                runCatching { coordinator.playSong(song, quality) }
                    .onFailure {
                        CLog.e(TAG, "playSong failed", it)
                        coordinator.reportError(
                            "播放失败：${song.name}（${it.message ?: it::class.java.simpleName}）",
                        )
                    }
            }
        }
    }

    /**
     * 整体替换队列并播放。与 [playSong] 同理，解析地址必须离开 UI 线程。
     *
     * 这个方法**逐首**同步解析，100 首的歌单会花很久——但至少界面不卡死，
     * 用户能看到「正在准备」。真正的解法是惰性解析下一首，那要改 `playUri` 契约
     * （同步返回 → 异步可等待），属于后续重构。
     */
    fun playSongs(songs: List<Song>?) {
        if (released || songs == null) return
        val quality = songs.firstOrNull()?.let(::qualityFor) ?: qualityProvider()
        CLog.i(TAG, "playSongs: ${songs.size} songs quality=${quality.id}")
        scope.launch(ioDispatcher) {
            playGate.withLock {
                if (released) return@withLock
                runCatching { coordinator.playSongs(songs, quality) }
                    .onFailure {
                        CLog.e(TAG, "playSongs failed", it)
                        coordinator.reportError("播放失败：${it.message ?: it::class.java.simpleName}")
                    }
            }
        }
    }

    /** 队尾追加；同样要把逐首解析挪出 UI 线程。 */
    fun addSongs(songs: List<Song>?) {
        if (released || songs.isNullOrEmpty()) return
        val quality = songs.first().let(::qualityFor)
        scope.launch(ioDispatcher) {
            playGate.withLock {
                if (released) return@withLock
                runCatching { coordinator.addSongs(songs, quality) }
                    .onFailure { CLog.e(TAG, "addSongs failed", it) }
            }
        }
    }

    /** 下一首播放；`playNext` 在非空队列上也要构造条目，同样走 IO。 */
    fun playNext(song: Song) {
        if (released) return
        val quality = qualityFor(song)
        scope.launch(ioDispatcher) {
            playGate.withLock {
                if (released) return@withLock
                runCatching { coordinator.playNext(song, quality) }
                    .onFailure { CLog.e(TAG, "playNext failed", it) }
            }
        }
    }

    /**
     * 停止播放并释放资源。窗口关闭时调用；重复调用安全。
     *
     * 落盘放在释放引擎**之前**：`persistNow` 要从引擎读当前队列与位置，先 release 就读不到了。
     */
    fun shutdown() {
        if (released) return
        released = true
        runCatching { coordinator.persistNow() }
            .onFailure { CLog.w(TAG, "persistNow on shutdown failed", it) }
        runCatching { engine.release() }
            .onFailure { CLog.w(TAG, "engine release failed", it) }
        (playUrlSource as? SourceEngine)?.let { source ->
            runCatching { source.shutdown() }
                .onFailure { CLog.w(TAG, "source engine shutdown failed", it) }
        }
        // 下载引擎是独立实例，不释放会让 QuickJS 线程留着不退出。
        runCatching { downloadEngine.shutdown() }
            .onFailure { CLog.w(TAG, "download engine shutdown failed", it) }
    }

    // ---- 内部 ----

    /**
     * 歌曲 → 真实播放地址。由 [PlaybackCoordinator] 在构造队列条目时同步调用。
     *
     * 本地文件走不到这里（编排层在 `buildItem` 里优先用 `localUri`）。
     *
     * **失败返回空串，并且由这里 `reportError` 计数**——两件事必须一起发生：
     * 用户可见的失败只有这一次，文案也只有这里能给（曲名 + 解析原因）。
     * 换成「只写文案不计数、让引擎报错去计」是不行的：实测随包分发的 VLC 3.0.24
     * 对空地址**不会**发 `error`（它把空路径当成当前工作目录，播一个空目录，
     * 走完 finished 就停），那条链上没有任何人会计数，提示会彻底消失。
     * 所以 `VlcPlayerEngine` 反过来加了守卫：空地址不交给 libVLC，见
     * `VlcPlayerEngine.playCurrent`。
     */
    private fun resolvePlayUri(song: Song, quality: Quality): String {
        val result = runCatching {
            playUrlSource.resolve(
                platform = song.platform.id,
                quality = quality.id,
                musicInfo = buildMusicInfo(song),
                timeoutMillis = RESOLVE_TIMEOUT_MS,
            )
        }.getOrElse { error ->
            PlayUrlResult.Failed(error.message ?: error::class.java.simpleName)
        }
        return when (result) {
            is PlayUrlResult.Success -> {
                CLog.i(TAG, "resolved ${song.platform.id}:${song.id} at ${quality.id}: ${result.url.take(100)}")
                result.url
            }
            PlayUrlResult.Timeout -> {
                val message = "解析播放地址超时：${song.name}（音质 ${quality.id}）"
                CLog.w(TAG, message)
                coordinator.reportError(message)
                ""
            }
            is PlayUrlResult.Failed -> {
                val message = "解析播放地址失败：${song.name}（${result.reason}）"
                CLog.w(TAG, message)
                coordinator.reportError(message)
                ""
            }
        }
    }

    /** 这首歌优先用哪一档音质：声明可用的最高档，没有声明时用默认。 */
    private fun qualityFor(song: Song): Quality =
        song.availableQualities.firstOrNull { it in AVAILABLE_QUALITIES } ?: qualityProvider()

    private companion object {
        private const val TAG = "DesktopPlaybackHost"

        /** 与 Android 侧 `SourceEngine.resolve` 的调用点保持一致。 */
        private const val RESOLVE_TIMEOUT_MS = 30_000L
    }
}
