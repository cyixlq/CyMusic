package top.cyixlq.cymusic.desktop.playback

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.PreferenceStringStore
import top.cyixlq.cymusic.data.settings.SettingsStore
import top.cyixlq.cymusic.desktop.cache.DesktopMediaCache
import top.cyixlq.cymusic.desktop.cache.MediaCacheKey
import top.cyixlq.cymusic.model.bean.AVAILABLE_QUALITIES
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackCoordinator
import top.cyixlq.cymusic.playback.PlaybackSnapshotStore
import top.cyixlq.cymusic.playback.PlayerEngine
import top.cyixlq.cymusic.source.PlayCacheKeys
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
 * 区别只在解析的时机：
 *
 * - 编排层**不再传 `playUri`**，用的是默认的 `cymusic://平台/ID?q=音质`；
 * - [VlcPlayerEngine] 拿到 `cymusic://` 条目时**才**回调 [resolveItemUrl] 去解析真实地址，
 *   解析在引擎自己的单线程执行器上跑（见 `VlcPlayerEngine.playCurrent`）。
 *
 * 这就是「懒解析」（阶段 9 §5.7）：入队只构造条目、不联网，所以 100 首的歌单
 * 点「全部播放」是瞬时的，只有真正要播的那一首会被解析。
 *
 * 本地文件（`file://`）与已下载文件根本走不到 [resolveItemUrl]：编排层在 `buildItem`
 * 里就把 `localUri` 写进了 `item.uri`，引擎对非 `cymusic://` 的地址原样交给 libVLC。
 */
class DesktopPlaybackHost(
    sourceHost: SourcePlatform,
    private val scope: CoroutineScope,
    /**
     * 播放引擎的构造器。
     *
     * 默认构造 [VlcPlayerEngine]（构造本身不加载 libVLC，不会抛），并把 [resolveItemUrl]
     * 接进去；测试注入假引擎，就能在不起 VLC、不联网的前提下验证「点歌 → 入队」这条链。
     */
    private val engineProvider: (resolveUrl: (PlayerEngine.Item) -> String) -> PlayerEngine =
        { resolve -> VlcPlayerEngine(resolveUrl = resolve) },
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
    /**
     * 媒体缓存代理（阶段 9 §5.7.1）。
     *
     * 为 null（测试、或缓存根本没起来）时解析结果原样交给引擎，
     * 与加入缓存之前的行为完全一致。
     */
    private val mediaCache: DesktopMediaCache? = null,
    /**
     * 现在是否该走缓存。每次解析现读，改完设置立即生效。
     *
     * 判据用的是共享的 `SettingsStore.cacheWritesEnabled()`（开关 + 上限档位），
     * 与 Android 的 `MusicPlayerService` 完全一致，而不是问缓存实例——
     * 实例只负责存字节，不了解用户的开关。
     */
    private val cacheEnabledProvider: () -> Boolean = {
        SettingsStore(PreferenceStringStore).cacheWritesEnabled()
    },
) {

    private val engine: PlayerEngine = engineProvider(::resolveItemUrl)

    /** 编排层。UI 只读它的 [PlaybackCoordinator.state] / [PlaybackCoordinator.queueState]。 */
    val coordinator: PlaybackCoordinator = PlaybackCoordinator(
        engine = engine,
        localLyricReader = DesktopLocalLyricReader,
        snapshots = snapshots,
        scope = scope,
        ioDispatcher = ioDispatcher,
        qualityProvider = qualityProvider,
    )

    @Volatile
    private var released = false

    init {
        // 先把 libVLC 加载起来（几百毫秒），**再**恢复快照。两步必须在同一个协程里串行：
        // `restoreFromSnapshot` 要往引擎里 `setQueue`，而 `setQueue` 会 `ensureInitialized`；
        // 并发跑的话恢复那次可能撞上还没加载完的 libVLC，直接抛异常把恢复吞掉。
        //
        // 失败只记录、不抛：用户照样能浏览歌单，只有点歌时才会看到「VLC 不可用」。
        scope.launch(ioDispatcher) {
            val initialized = runCatching { (engine as? VlcPlayerEngine)?.ensureInitialized() }
                .onFailure {
                    CLog.e(TAG, "libVLC init failed", it)
                    // 走**同一条**失败通道（`reportError` 会推进 `errorSeq`）而不是自己
                    // 再维护一条 `startupError` 流：
                    // - 提示层只需要观察一个判据，「启动错一次 + 单曲失败若干」都走它；
                    // - 少一条流就少一份「谁先谁后、要不要去重」的规则。
                    // 文案自带「桌面播放不可用」，整场会话都成立的含义写在这里。
                    coordinator.reportError(it.message ?: "libVLC 加载失败，桌面播放不可用")
                }
                .isSuccess
            if (initialized) {
                // 恢复上次的队列、进度与播放模式。顺序与 Android 的 `onEngineReady` 一致：
                // 先恢复，再从引擎全量同步一次（引擎里已有的队列/当前曲目/模式不会主动
                // 发事件，不主动读一次 UI 就是空的）。
                //
                // 懒解析让这一步变得廉价：恢复 100 首只是构造 100 个 `cymusic://` 条目，
                // 只有当前那一首会真的去解析地址（而且是异步的，不阻塞启动）。
                runCatching { coordinator.restoreFromSnapshot() }
                    .onFailure { CLog.w(TAG, "restoreFromSnapshot failed", it) }
                coordinator.syncFromEngine()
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
            // 缓存淘汰跳过当前播放的这首（与 Android 的 `MediaCache.protectCurrentSong` 对齐）。
            // `current.cacheKey` 是 `平台:ID:音质`，与 [resolveItemUrl] 登记映射时用的键同源。
            // 音质未知时是 null——缓存实例收到 null 即清空保护。
            mediaCache?.protectCurrent(current?.cacheKey)
        }
    }

    /**
     * 播放一首歌。
     *
     * 「插到当前曲目之后并立刻播放」的语义由 [PlaybackCoordinator.playSong] 负责。
     * 这里不再需要 IO 线程：构造条目是纯内存操作，解析已经推迟到引擎侧。
     */
    fun playSong(song: Song, quality: Quality = qualityFor(song)) {
        CLog.i(
            TAG,
            "playSong: ${song.platform.id}:${song.id} ${song.name} quality=${quality.id} " +
                "localUri=${song.localUri ?: "<null>"}",
        )
        if (released) return
        runCatching { coordinator.playSong(song, quality) }
            .onFailure {
                CLog.e(TAG, "playSong failed", it)
                coordinator.reportError(
                    "播放失败：${song.name}（${it.message ?: it::class.java.simpleName}）",
                )
            }
    }

    /** 整体替换队列并播放。入队不解析地址，100 首也是一瞬间的事。 */
    fun playSongs(songs: List<Song>?) {
        if (released || songs == null) return
        val quality = songs.firstOrNull()?.let(::qualityFor) ?: qualityProvider()
        CLog.i(TAG, "playSongs: ${songs.size} songs quality=${quality.id}")
        runCatching { coordinator.playSongs(songs, quality) }
            .onFailure {
                CLog.e(TAG, "playSongs failed", it)
                coordinator.reportError("播放失败：${it.message ?: it::class.java.simpleName}")
            }
    }

    /** 队尾追加。 */
    fun addSongs(songs: List<Song>?) {
        if (released || songs.isNullOrEmpty()) return
        val quality = songs.first().let(::qualityFor)
        runCatching { coordinator.addSongs(songs, quality) }
            .onFailure { CLog.e(TAG, "addSongs failed", it) }
    }

    /** 下一首播放。 */
    fun playNext(song: Song) {
        if (released) return
        val quality = qualityFor(song)
        runCatching { coordinator.playNext(song, quality) }
            .onFailure { CLog.e(TAG, "playNext failed", it) }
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
     * 引擎条目 → 真实播放地址。由 [VlcPlayerEngine] 在**真正要播这一项**时调用，
     * 跑在引擎的 `vlc-resolver` 单线程上（不是 UI 线程）。
     *
     * 只处理 `cymusic://` 条目；本地文件根本不会到这里（引擎按 uri 前缀分流）。
     *
     * **失败返回空串，并且由这里 `reportError` 计数**——两件事必须一起发生：
     * 用户可见的失败只有这一次，文案也只有这里能给（曲名 + 解析原因）。
     * 换成「只写文案不计数、让引擎报错去计」是不行的：实测随包分发的 VLC 3.0.24
     * 对空地址**不会**发 `error`（它把空路径当成当前工作目录，播一个空目录，
     * 走完 finished 就停），那条链上没有任何人会计数，提示会彻底消失。
     * 所以 `VlcPlayerEngine` 反过来加了守卫：空地址不交给 libVLC，见
     * `VlcPlayerEngine.playCurrent`。
     */
    private fun resolveItemUrl(item: PlayerEngine.Item): String {
        // 平台 / ID / 音质从条目 key 里取，而不是直接读 extras：`extras` 的键名是
        // `SongExtras` 的私有 schema（唯一一份编解码），在外面按字面量拼键名等于抄一份、
        // 迟早漂移。key 由 `PlaybackCoordinator.buildItem` 用同一个 `PlayCacheKeys.format`
        // 写成，parse 回来的三段与 extras 里的三个字段严格同源。
        val (platform, songId, qualityId) = PlayCacheKeys.parse(item.key) ?: run {
            val message = "解析播放地址失败：${item.title}（队列条目缺少平台或歌曲信息）"
            CLog.w(TAG, message)
            coordinator.reportError(message)
            return ""
        }
        // 条目是 `PlaybackCoordinator.buildItem` 造的，那一步必然 `rememberSong` 过，
        // 所以这里正常都能查到；查不到只可能是外部直接往引擎里塞了手写条目。
        val song = coordinator.songFor(item.key) ?: run {
            val message = "解析播放地址失败：${item.title}（找不到歌曲元数据）"
            CLog.w(TAG, message)
            coordinator.reportError(message)
            return ""
        }
        // 先查缓存，**再**解析。
        //
        // 顺序是这里唯一要紧的事：断网时 `resolve()` 必定失败（插件要走网络拿最终地址），
        // 而缓存命中根本不需要上游地址。Android 的 `CacheDataSource` 在数据源层介入，
        // 天然就是「先缓存后解析」；桌面的代理却要在解析之后才拿到地址，
        // 于是断网必挂——即使整首字节就躺在盘上。
        //
        // 缓存键与 `proxyUrlOr` 用同一个函数构造，两条路径命中同一份文件。
        val cacheKey = MediaCacheKey.of(platform, songId, qualityId)
        mediaCache?.localUrlIfCached(cacheKey)?.let { cached ->
            CLog.i(TAG, "cache hit, play offline: $platform:$songId at $qualityId")
            return cached
        }
        // 地址解析要用 `Song` 而不是条目里的 `extras`：插件要读平台的 `extra` 字段
        // （kg 的 hash、tx 的 songmid 等），那部分只在原始 Song 上。
        val result = runCatching {
            playUrlSource.resolve(
                platform = platform,
                quality = qualityId,
                musicInfo = buildMusicInfo(song),
                timeoutMillis = RESOLVE_TIMEOUT_MS,
            )
        }.getOrElse { error ->
            PlayUrlResult.Failed(error.message ?: error::class.java.simpleName)
        }
        return when (result) {
            is PlayUrlResult.Success -> {
                CLog.i(TAG, "resolved $platform:$songId at $qualityId: ${result.url.take(100)}")
                proxyUrlOr(result.url, cacheKey)
            }
            PlayUrlResult.Timeout -> {
                val message = "解析播放地址超时：${item.title}（音质 $qualityId）"
                CLog.w(TAG, message)
                coordinator.reportError(message)
                ""
            }
            is PlayUrlResult.Failed -> {
                val message = "解析播放地址失败：${item.title}（${result.reason}）"
                CLog.w(TAG, message)
                coordinator.reportError(message)
                ""
            }
        }
    }

    /** 这首歌优先用哪一档音质：声明可用的最高档，没有声明时用默认。 */
    private fun qualityFor(song: Song): Quality =
        song.availableQualities.firstOrNull { it in AVAILABLE_QUALITIES } ?: qualityProvider()

    /**
     * 把真实地址换成缓存代理地址（阶段 9 §5.7.1），并登记「键 → 地址」映射。
     *
     * 这条链路是否走代理由三条共同决定，任一条不成立都**原样返回真实地址**：
     * - 用户开了缓存（[cacheEnabledProvider]，读共享设置）；
     * - 缓存实例存在且 `baseUrl != null`（端口绑定失败时为 null）；
     * - [DesktopMediaCache.register] 认下了这次登记。
     *
     * 也就是说，代理挂掉只会「没有缓存」，绝不至于「没有声音」。
     */
    private fun proxyUrlOr(cdnUrl: String, cacheKey: String): String {
        val cache = mediaCache ?: return cdnUrl
        if (cache.baseUrl == null) return cdnUrl
        if (!runCatching { cacheEnabledProvider() }.getOrDefault(false)) return cdnUrl
        return runCatching { cache.register(cacheKey, cdnUrl) }.getOrNull() ?: cdnUrl
    }

    private companion object {
        private const val TAG = "DesktopPlaybackHost"

        /** 与 Android 侧 `SourceEngine.resolve` 的调用点保持一致。 */
        private const val RESOLVE_TIMEOUT_MS = 30_000L
    }
}
