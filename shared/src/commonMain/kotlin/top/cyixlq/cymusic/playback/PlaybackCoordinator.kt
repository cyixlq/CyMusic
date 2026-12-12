package top.cyixlq.cymusic.playback

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.cyixlq.cymusic.data.repository.shouldReplaceQueueEntry
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformRegistry
import top.cyixlq.cymusic.source.PlayCacheKeys
import top.cyixlq.cymusic.utils.CLog

/**
 * 播放编排层：引擎无关的播放业务规则。
 *
 * 存在的理由：Android 的 `PlaybackRepository` 里混着三件事——
 * ① 业务编排（状态流、歌词、队列、快照）② Media3 `MediaController` 的连接与调度
 * ③ Android 专有的文件读取。只有 ① 是两端共用的，所以按 ① 抽到这里，
 * ② 留在 `AndroidPlaybackHost`，③ 走 [LocalLyricReader] 这类切口。
 *
 * 分期落地（见 `docs/superpowers/plans/2026-12-03-phase5-desktop-playback.md`）：
 * - 第一期：状态流 + 歌词缓存 + 歌词加载
 * - 第二期：队列操作（`playSong` / `playSongs` / …）+ 队列状态同步
 * - 第三期：快照持久化与恢复（本文件现状，三期已全部落地）
 *
 * 线程模型：协程作用域与 IO 调度器都由构造方注入——shared 里没有 Main dispatcher
 * 的保证（Android 是 `Dispatchers.Main.immediate`，桌面是 Swing/Default）。
 * 引擎回调线程由各端 [PlayerEngine] 实现负责（两端都保证在主线程/回调线程上触发），
 * 这里只在回调里更新 [StateFlow]，不假设自己跑在哪个线程。
 */
class PlaybackCoordinator(
    private val engine: PlayerEngine,
    private val localLyricReader: LocalLyricReader,
    /**
     * 快照的读写。
     *
     * 由平台入口注入（两端共用同一份持久化格式）：Android 用 `PreferenceStringStore`，
     * 桌面用自己的偏好文件，测试用内存实现。做成必填而不是默认读全局 store——
     * 单测之间不会互相污染快照，也不会在没注入平台实现时静默写进进程内存。
     */
    private val snapshots: PlaybackSnapshotStore,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /**
     * 未显式指定音质时用的默认音质（读用户在设置里选的那一档）。
     *
     * 做成注入而不是直接读 `SettingsStore`：测试不该被全局偏好影响，
     * 平台入口也能按自己的时机决定何时快照偏好值。
     */
    private val qualityProvider: () -> Quality = { Quality.K320 },
    /**
     * 歌曲 → 引擎条目的播放地址。
     *
     * Android 传默认实现（`cymusic://平台/ID?q=音质`，由 `ResolvingDataSource` 在播放时解析）；
     * 桌面端没有这套协议，[top.cyixlq.cymusic.playback.PlayerEngine] 需要真实 URL，
     * 由平台入口注入自己的解析结果。本地文件两端都直接用 `localUri`。
     */
    private val playUri: (Song, Quality) -> String = ::defaultPlayUri,
    /**
     * 引擎的 `onError` 回调是否代表「最终失败」。
     *
     * 决定 [PlaybackState.errorSeq] 在引擎回调里是否自增，也就决定了「要不要提示」：
     * - **桌面传 true**：VLC 的 `error` 回调没有降级链路，它自己就是终点；
     * - **Android 传 false**：Media3 的错误先在平台入口里按音质逐级降级，
     *   中途的失败**可能被救回来**。把它也计入代数，用户会看到「其实播出来了」
     *   却闪一条失败提示。Android 的最终失败由平台入口调 [reportError] 表达。
     */
    private val engineErrorsAreFinal: Boolean = true,
) {

    /** 已解析到的歌词，按 `平台:ID` 缓存；命中后不再请求。 */
    private val lyricsBySongKey = ConcurrentHashMap<String, String>()

    /** 正在加载中的歌词键，用于去重（切歌来回切时不重复请求）。 */
    private val lyricLoadsInFlight = ConcurrentHashMap.newKeySet<String>()

    /**
     * 歌曲元数据缓存，按 `平台:ID` 索引。
     *
     * 播放服务收到 `cymusic://` 地址时要反查歌曲（音源插件解析需要 `extra` 字段），
     * 但那个回调里拿不到 UI 侧的对象，只能从这里取。
     */
    private val songMetadataByKey = ConcurrentHashMap<String, Song>()

    // ---- 快照持久化状态（第三期） ----

    /**
     * 快照版本号。异步写盘时用来判断「写盘期间有没有更新的快照」。
     *
     * 没有它的话：位置更新触发的一次 IO 写盘可能晚于切歌触发的那次写完，
     * 把旧队列覆盖回去——用户重启后看到的是上一首的队列。每次 [persistSnapshot]
     * 都自增，写盘闭包里比对自己那一份，过期就丢弃。不是可省的性能优化，是正确性保证。
     */
    private val snapshotVersion = AtomicLong()

    /** 串行化真实的落盘动作；`snapshots.write` 可能被多个 IO 协程同时调用。 */
    private val snapshotPersistenceLock = Any()

    /**
     * 上次构建快照时从引擎读出的歌曲列表。
     *
     * 播放位置每秒都在变，但队列结构没变——重建这个列表要做「条目反解 + 字段映射」，
     * 只是写一个位置没必要重算。队列变化（[refreshSongs]）与恢复后才重建。
     */
    private var cachedPersistedSongs: List<PersistedSong>? = null

    /** 上一次回调里的播放状态；null 表示还没收到过回调。用于识别「播放/暂停」的转折点。 */
    private var lastIsPlaying: Boolean? = null

    /**
     * 刚恢复出来、但引擎还没 seek 到的位置。
     *
     * `restoreFromSnapshot` 里 `seekTo` 是异步的，紧随其后的 `syncFromEngine` 会读到一个
     * 0 并写进 state（播放页进度条从 0 开始）。这里暂存恢复值，让 `syncFromEngine`
     * 覆盖回来后能再盖回去；引擎第一次报出非 0 位置或发生切歌时清空。
     */
    private var pendingRestoredPositionMs: Long? = null

    /**
     * [pendingRestoredPositionMs] 属于哪一条（引擎条目的 `key`）。
     *
     * 用它区分两种切歌：**恢复自身**导致的条目切换（setQueue 后引擎先报
     * onTrackChanged、位置还是 0）必须继续兜住；而用户主动换到别的歌时，
     * 旧兜底值立刻作废，否则新歌会显示上一首恢复出来的秒数。
     */
    private var pendingRestoredItemKey: String? = null

    /**
     * 退出写盘点拿到的**精确**位置（会话侧播放器的 `currentPosition`），null 表示还没退出过。
     *
     * 退出路径上还会再来几次写盘（`pauseAllPlayersAndStopSelf` 触发的播放→暂停转折、
     * 服务二次销毁）：那些写盘读的是 `MediaController` 的估算位置（3s 周期刷新 +
     * `setPlayWhenReady` 后的冻结窗口），会把已经写准的位置又改旧几秒。进程马上要消失，
     * 退出位置就是最终位置——记下来让后续写盘沿用，不让估算值回写。只由 [persistNow] 设置。
     */
    private var exitPositionMs: Long? = null

    /**
     * 当前这条曲目的引擎失败是否已经计过数。
     *
     * libVLC 对同一个坏媒体可能连发多次 `error`（解析一次、解码一次），
     * 它们是**同一次**失败。切歌与 `reportError` 时归零。
     */
    private var engineErrorCountedForCurrentTrack = false

    private val _state = MutableStateFlow(PlaybackState())

    /** 播放页读的完整状态。 */
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _queueState = MutableStateFlow(PlaybackQueueState())

    /** 队列页读的状态。 */
    val queueState: StateFlow<PlaybackQueueState> = _queueState.asStateFlow()

    /**
     * 引擎回调。
     *
     * - [PlayerEngine.Listener.onSnapshot] → 播放/暂停、进度、时长
     * - [PlayerEngine.Listener.onTrackChanged] → 切歌后换歌词、刷新当前曲目
     * - [PlayerEngine.Listener.onQueueChanged] → 队列结构变化后刷新队列状态
     *
     * 队列状态的填充不能只依赖自己的方法体：队列也会**不经过本类**而变
     * （系统通知栏切歌、一首放完自动前进），所以引擎回调是必要的同步源。
     */
    private val engineListener = object : PlayerEngine.Listener {
        override fun onSnapshot(snapshot: PlayerEngine.Snapshot) {
            applySnapshot(snapshot)
        }
        override fun onTrackChanged(index: Int) {
            // **不要在这里清 `pendingRestoredPositionMs`**。
            //
            // 恢复快照时引擎会先报一次 `onTrackChanged`（setQueue），随后才 `seekTo`；
            // 而 seek 是异步的，这一刻引擎报的位置还是 0。若在这里作废兜底值，
            // 紧接着的写盘就会把「恢复出来的 154567」覆盖成 0——重启后进度就丢了。
            // 兜底值由 `applySnapshot` 在引擎报出**非零**位置时清除，那才是真的到位了。
            // 换歌先清空/重对齐歌词：当前曲目往往还没有歌词（异步加载），
            // 此时必须清空而不是留着上一首的——继续显示会与音频对不上。
            //
            // 这里**不**直接发起 `ensureLyricLoaded`：引擎回调可能在任何切歌路径上触发
            // （包括一首放完自动前进），编排层不该假定平台愿意在回调里做额外工作。
            // 平台需要的后续动作（Android 的歌词预取 + 缓存保护）通过
            // [addTrackChangeObserver] 注册，在这里以**非阻塞**方式回调——
            // 观察者内部只做「缓存查表 + 启动协程」，不会拖住引擎回调。
            refreshCurrentLrc()
            syncQueueState()
            notifyTrackChanged()
            // 换了一首 = 新的一次播放尝试，引擎的失败去重标记归零。
            engineErrorCountedForCurrentTrack = false
            // 写盘点之一（切歌）：用户此时关掉应用，重启后该恢复的就是这一首。
            persistSnapshot(commitImmediately = true)
        }

        override fun onQueueChanged() {
            syncQueueState()
            // 队列结构变了，缓存的歌曲列表必须重建，否则会写出「旧队列 + 新下标」；
            // 与切歌同理，这类变化本身就是关键节点，必须立即落盘。
            persistSnapshot(refreshSongs = true, commitImmediately = true)
        }

        override fun onError(message: String, errorCode: Int) {
            // 只记文案，不改播放状态：出错后降级/跳下一首是平台入口的决策
            // （要读 Media3 的错误码与异常链），编排层不替它做主。
            //
            // errorSeq 是否推进取决于 [engineErrorsAreFinal]：桌面（VLC 无降级）每次都是
            // 最终失败、必须计数，否则「连续两首坏流」只会提示一次；Android 的失败可能
            // 被降级重试救回来，由平台入口在真正放弃时调 [reportError] 计数。
            //
            // **同一次播放尝试只计一次**：libVLC 对一个坏媒体可能连发多次 `error`
            // （解析失败、解码失败各报一次）。它们属于同一次失败，用户只该看到一条提示。
            // 旧的 `PlaybackErrorDedupe` 恰好靠文案把这种情况吸收了；换成计数器后
            // 必须显式表达，否则一次失败会弹两三条。标记在切歌时归零。
            //
            // **空地址的引擎错误是「解析失败」的重复上报**：桌面端的 `playUri` 解析不出
            // 地址时，平台入口已经用 [reportError] 记过文案、计过一次失败（那条链上只有
            // 它能给出「歌名 + 原因」的诊断信息）。引擎若对同一个空地址再报一次
            // 「VLC 播放失败」，那是同一件事的第二条提示，而且文案更差。
            // 所以这里直接丢弃，保留解析侧那条。
            if (engine.currentItem()?.uri?.isBlank() == true) {
                CLog.i(TAG, "engine error ignored: current item has no uri (already reported by resolve)")
                return
            }
            val count = engineErrorsAreFinal && !engineErrorCountedForCurrentTrack
            if (count) engineErrorCountedForCurrentTrack = true
            recordError(message, countAsFailure = count)
        }
    }

    /** 切歌观察者；见 [addTrackChangeObserver]。 */
    private val trackChangeObservers = CopyOnWriteArrayList<(PlayListItemInfo?) -> Unit>()

    /**
     * 注册「切歌时」的回调，供平台入口做引擎回调里允许的轻量工作。
     *
     * Android 用它保留两条**不能丢**的端到端行为：
     * - `ensureLyricLoaded(current.song)`：切歌后自动出歌词（单测覆盖不到这条路径）；
     * - `MediaCache.protectCurrentSong(current.cacheKey)`：缓存淘汰时跳过当前播放的歌曲。
     *
     * 为什么是观察者而不是直接写进 [engineListener]：`PlayerEngine.setListener` 是单一槽位，
     * 已被本类占用；平台入口无法再挂自己的 listener。观察者在编排层的回调里同步触发，
     * 但实现必须是**非阻塞**的——回调发生在引擎线程上，里面做网络请求会拖住播放。
     *
     * 与引擎 listener 不同，这里允许多个观察者：将来桌面也能挂自己的切歌动作。
     */
    fun addTrackChangeObserver(observer: (PlayListItemInfo?) -> Unit) {
        trackChangeObservers += observer
    }

    /** 把当前曲目广播给观察者。反解不出业务条目时传 null（与原实现的 `currentItem?.song` 一致）。 */
    private fun notifyTrackChanged() {
        val current = engine.currentItem()?.toPlayListItemInfo()
        trackChangeObservers.forEach { observer ->
            // 单个观察者抛异常不能连累其它观察者，更不能让引擎回调炸掉。
            // 用 `try/catch` 而不是 `runCatching`：Kotlin 2.5 起「丢弃 runCatching 的
            // 返回值」是一条警告，而 `.getOrNull()` 只是把警告换个位置，并不会消失。
            try {
                observer(current)
            } catch (error: Throwable) {
                CLog.w(TAG, "trackChange observer failed", error)
            }
        }
    }

    /**
     * 把一份引擎快照并进 [state]，并按「播放/暂停转折点」决定写盘时机。
     *
     * 两条来源共用它：引擎主动回调（[engineListener.onSnapshot]）与平台入口的进度心跳
     * （[refreshProgress]）。两条都走同一个入口，否则位置更新与暂停落盘会各写一份逻辑。
     *
     * 写盘点之一：**播放→暂停转折**。另一个方向（暂停→播放）也写——用户在暂停态改了
     * 进度、随即点播放并退出时，只有这次写能把「我要接着听这首」的意图与位置一起存下。
     */
    private fun applySnapshot(snapshot: PlayerEngine.Snapshot) {
        // 恢复快照后引擎的 seek 还没落地，它报的位置是 0。在引擎真正报出位置之前，
        // 用恢复值兜住，避免进度条从 0 开始、也避免心跳把它写回快照。
        // 只有当引擎当前条目**仍是恢复的那一条**时，兜底值才有效。
        // 用户切到别的歌（条目变了）就立即作废。
        if (pendingRestoredPositionMs != null &&
            pendingRestoredItemKey != engine.currentItem()?.key
        ) {
            pendingRestoredPositionMs = null
            pendingRestoredItemKey = null
        }
        val restored = pendingRestoredPositionMs
        val effectivePosition = if (restored != null && snapshot.positionMs <= 0L) {
            restored
        } else {
            // 引擎报出非零位置 = seek 已落地，兜底值功成身退。
            if (restored != null) {
                pendingRestoredPositionMs = null
                pendingRestoredItemKey = null
            }
            snapshot.positionMs
        }
        _state.update {
            it.copy(
                isPlaying = snapshot.isPlaying,
                position = effectivePosition,
                duration = snapshot.durationMs,
                playbackState = snapshot.playbackState,
                // 模式跟着每次快照走：系统媒体控件 / Android Auto / AVRCP 改 repeatMode
                // 与 shuffle 时只有 `onEvents` 会来，不同步就会一直停在旧值。
                // 引擎报 null（不知道）时保留自己记忆的值，不猜。
                playMode = snapshot.mode?.let(::playModeOrderOf) ?: it.playMode,
            )
        }
        // 只有「播放/暂停转折」才落盘。位置变化（进度心跳）不再触发写盘：
        // 每秒几十次的回调都进 persistSnapshot 只会白白整份重写偏好文件。
        // 三个写盘点见 [persistSnapshot] 的文档：切歌、播放/暂停转折、退出。
        val wasPlaying = lastIsPlaying
        lastIsPlaying = snapshot.isPlaying
        if (wasPlaying != null && wasPlaying != snapshot.isPlaying) {
            persistSnapshot(commitImmediately = true)
        }
    }

    /**
     * 读一次引擎当前快照并并进状态。由平台入口的进度心跳调用。
     *
     * 为什么需要它：Media3 的 `onEvents` 只在**事件**发生时回调（切歌、状态切换、
     * 拖进度），不会每 500ms 报一次位置。没有这条心跳，播放页的进度条会在两次事件
     * 之间冻住。桌面端由 VLCJ 的定时器主动回调，不需要外部驱动。
     */
    fun refreshProgress() {
        applySnapshot(engine.snapshot())
    }

    /**
     * 从当前引擎状态全量重建 [state] / [queueState]。
     *
     * 用于「引擎里已经有内容、但本类还没见过」的时刻——最典型的是重连到一个仍在播放的
     * 后台服务：那时队列、当前曲目、播放模式都已在引擎里，却不会有任何事件把它们报过来
     * （事件只在**变化**时产生）。原实现在连接成功回调里同样是主动 `syncState` 一次。
     *
     * 与 [refreshProgress] 的区别：这里连队列与模式一起重算，代价更高，只在连接/恢复后调。
     */
    fun syncFromEngine() {
        // applySnapshot 已经把快照里的 mode 一并写进 state（引擎报 null 时保留旧值），
        // 并且会用 `pendingRestoredPositionMs` 兜住「刚恢复、引擎还没 seek 到」的那段。
        applySnapshot(engine.snapshot())
        syncQueueState()
        refreshCurrentLrc()
    }

    init {
        // 引擎只保留一个业务监听者；`PlaybackRepository` 瘦身后这里就是唯一入口。
        engine.setListener(engineListener)
    }

    /** 当前引擎条目的业务标识（`平台:ID`）；队列为空时为 null。 */
    private fun currentSongKey(): String? =
        engine.currentItem()?.key?.let(::songKeyOf)?.takeIf { it.isNotBlank() }

    /**
     * `Item.key` → 歌词缓存键。
     *
     * `Item.key` 的约定是 `平台:ID:音质`（[PlayCacheKeys.format]），歌词按 `平台:ID`
     * 缓存，所以要把音质段去掉。数据不够三段时（如测试里的裸 key）原样返回：
     * 宁可匹配不上，也不要把 key 截错。
     */
    private fun songKeyOf(itemKey: String): String =
        PlayCacheKeys.parse(itemKey)?.let { (platform, songId, _) -> "$platform:$songId" } ?: itemKey

    /**
     * 引擎条目 → 业务条目。extras 里缺平台/ID 时返回 null。
     *
     * [entryKey] 是写进 [PlayListItemInfo.key] 的 UI 键（见 [entryKeyOf]）；省略时用引擎键，
     * 给「换源匹配」这类只关心 `song` 的调用方用。
     */
    private fun PlayerEngine.Item.toPlayListItemInfo(
        entryKey: String = key,
    ): PlayListItemInfo? = extras.toPlayListItemInfo(entryKey)

    /**
     * 把 [currentLrc] 重新对齐到当前曲目。
     *
     * 切歌时当前曲目往往还没有歌词（歌词是异步加载的），此时要**清空**而不是
     * 保留上一首的歌词——继续显示会与音频对不上。
     */
    private fun refreshCurrentLrc() {
        val lrc = currentSongKey()?.let { lyricsBySongKey[it] }.orEmpty()
        _state.update { it.copy(currentLrc = lrc) }
    }

    /**
     * 按需加载 [song] 的歌词。
     *
     * 两种来源：
     * - 本地文件（带 `localUri`）：读文件内嵌歌词，走 [LocalLyricReader] 切口；
     * - 平台歌曲：走 `PlatformRegistry` 的歌词接口。
     *
     * 放在播放层按需加载而不是扫描时预置：重启后从队列恢复、或从歌单直接播放
     * 本地歌时同样生效。读不到是常态（多数在线歌曲没有），静默即可。
     */
    fun ensureLyricLoaded(song: Song) {
        val songKey = "${song.platform.id}:${song.id}"
        if (lyricsBySongKey.containsKey(songKey)) return
        // 同一首歌正在加载时不重复发起；加载完成后由 finally 移除。
        if (!lyricLoadsInFlight.add(songKey)) return

        val localUri = song.localUri?.takeIf { it.isNotBlank() }
        if (localUri != null) {
            scope.launch(ioDispatcher) {
                try {
                    // 读文件是阻塞 IO，必须在 IO 调度器上；切口实现自身不抛异常，这里再兜一层。
                    localLyricReader.read(localUri)?.let { addLrc(songKey, it) }
                } catch (_: Exception) {
                    // 内嵌歌词缺失是常态，不影响播放。
                } finally {
                    lyricLoadsInFlight.remove(songKey)
                }
            }
            return
        }

        // 本地歌必然带 localUri，走到这里说明是平台歌曲。
        scope.launch(ioDispatcher) {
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

    /**
     * 写入歌词（外部来源，如平台接口预先拿到、或用户手动导入）。
     *
     * 只更新 [PlaybackState.currentLrc] 当这首歌就是当前播放曲目；
     * 否则仅进缓存，等切到它时由 [refreshCurrentLrc] 取出来。
     */
    fun addLrc(songKey: String, lrc: String) {
        lyricsBySongKey[songKey] = lrc
        scope.launch {
            if (currentSongKey() == songKey) {
                _state.update { it.copy(currentLrc = lrc) }
            }
        }
    }

    /** 记录歌曲元数据，供播放服务按 `平台:ID` 反查。同一首歌以最后一次为准。 */
    fun rememberSong(song: Song) {
        songMetadataByKey["${song.platform.id}:${song.id}"] = song
    }

    /** 按 `平台:ID` 查歌曲元数据；未记录过时返回 null。 */
    fun songMetadata(platform: String, songId: String): Song? =
        songMetadataByKey["$platform:$songId"]

    /**
     * 按引擎条目的 `key`（`平台:ID:音质`）查歌曲元数据；查不到返回 null。
     *
     * 给桌面端懒解析用：`VlcPlayerEngine` 拿到的只有 [PlayerEngine.Item]，而音源插件
     * 解析地址需要完整的 `Song`（`extra` 里带着平台特有的字段）。条目是 [buildItem]
     * 造的，那一步已经 [rememberSong] 过，所以这里必然查得到。
     */
    fun songFor(itemKey: String): Song? =
        PlayCacheKeys.parse(itemKey)?.let { (platform, songId, _) -> songMetadata(platform, songId) }

    // ---- 队列操作 ----

    /**
     * 点歌播放。
     *
     * 语义是「**插到当前曲目之后并立刻播放**」，不是「替换整个队列」：
     * 用户从歌单点一首歌时，已排好的队列要保留，新歌只挤到下一首的位置。
     * 队列为空时直接成为第一项。搬错这一条会变成「点一首就清空队列」。
     *
     * 已经在放同一首歌时直接返回（在下方判断），避免重复插入。
     */
    fun playSong(song: Song, quality: Quality = qualityProvider()) {
        // 与状态的填充时机无关：问引擎要当前条目，不依赖 `currentPlayInfo` 是否已同步。
        if (currentSongKey() == "${song.platform.id}:${song.id}") return
        val item = buildItem(song, quality)
        if (engine.itemCount() == 0) {
            engine.setQueue(listOf(item), 0, playWhenReady = true)
        } else {
            // 与原作者算式一致：`currentIndex + 1` 即「当前项之后」，无当前项（-1）时落回 0。
            val insertIndex = (engine.currentIndex() + 1).coerceAtLeast(0)
            engine.insertAfter(insertIndex - 1, item)
            engine.skipToIndex(insertIndex)
            // 原实现是 seekTo + prepare + play：点歌必须出声，即使当时处于暂停态。
            engine.play()
        }
        syncQueueState()
        persistSnapshot(refreshSongs = true, commitImmediately = true)
    }

    /** 用 [songs] 整体替换队列并从第一首开始播；空列表等价于清空队列。 */
    fun playSongs(songs: List<Song>, quality: Quality = qualityProvider()) {
        val items = songs.map { buildItem(it, quality) }
        if (items.isEmpty()) {
            engine.clear()
            syncQueueState()
            // 空列表是「用户主动清空」：必须写入空快照，否则下次启动会把旧队列恢复回来。
            persistSnapshot(refreshSongs = true, commitImmediately = true, allowEmptySnapshot = true)
            return
        }
        engine.setQueue(items, 0, playWhenReady = true)
        syncQueueState()
        persistSnapshot(refreshSongs = true, commitImmediately = true)
    }

    /** 队尾追加，不改动当前播放项。 */
    fun addSongs(songs: List<Song>, quality: Quality = qualityProvider()) {
        if (songs.isEmpty()) return
        engine.append(songs.map { buildItem(it, quality) })
        syncQueueState()
        persistSnapshot(refreshSongs = true, commitImmediately = true)
    }

    /**
     * 下一首播放：插到当前曲目之后，但**不切过去**。
     *
     * 与 [playSong] 的区别只在最后一步——用户想排队而不是现在听。
     * 队列为空时这一项就是第一首，此时要起播（否则「下一首播放」会静默什么都不做）。
     */
    fun playNext(song: Song, quality: Quality = qualityProvider()) {
        val item = buildItem(song, quality)
        if (engine.itemCount() == 0) {
            engine.setQueue(listOf(item), 0, playWhenReady = true)
        } else {
            engine.insertAfter(engine.currentIndex().coerceAtLeast(0), item)
        }
        syncQueueState()
        // 注：非空队列时**不**切过去也不 play——这正是 [playNext] 与 [playSong] 的唯一差别。
        persistSnapshot(refreshSongs = true, commitImmediately = true)
    }

    /** 直接跳到队列第 [index] 项（从头开始放）。越界忽略。 */
    fun replaceSong(index: Int) {
        if (index !in 0 until engine.itemCount()) return
        engine.skipToIndex(index)
        syncQueueState()
        // 只换了当前下标，队列结构未变——不必重建歌曲列表，但这个下标要立刻落盘。
        persistSnapshot(commitImmediately = true)
    }

    /**
     * 播放失败降级：把**当前**条目换成同一首歌的 [quality] 档，并从 0 重新起播。
     *
     * 与 [switchSource] 的区别在语义而不是实现：换的是音质不是音源，位置也不保留——
     * 原音质已经放不出声，接着上一档的位置续播没有意义。
     * 「该降到哪一档」「是否值得降」由调用方（平台入口）判断：那是 Media3 错误码
     * 与平台音质声明的事，编排层不参与。
     *
     * @return true 表示已发起重试；队列为空或下标无效时返回 false。
     */
    fun retryCurrentAtLowerQuality(quality: Quality): Boolean {
        val index = engine.currentIndex()
        if (index !in 0 until engine.itemCount()) return false
        // 从当前条目反解歌曲：换的是同一首歌，不能靠外部再传一份 Song 进来对不上。
        val current = engine.currentItem()?.toPlayListItemInfo() ?: return false
        CLog.i(TAG, "retry ${current.songKey} at ${quality.id}")
        engine.replaceItem(index, buildItem(current.song, quality))
        // 失败后播放器通常停在 IDLE，引擎的 play() 会自己补 prepare。
        engine.play()
        persistSnapshot(refreshSongs = true, commitImmediately = true)
        return true
    }

    /**
     * 记录一条播放错误信息供 UI 展示。
     *
     * 只改 [PlaybackState.errorMessage] 并推进 [PlaybackState.errorSeq]，
     * 不碰播放状态：错误文案本身就带着「已跳下一首 / 已暂停」的含义，
     * 编排层不该替调用方决定后续动作。
     *
     * **这是一次「用户可见的失败」**：每次调用都会让 `errorSeq` 变，所以提示层
     * 每次都能观察到——哪怕文案与上一首完全相同（VLC 对所有失败都发同一句）。
     */
    fun reportError(message: String) {
        // 平台入口确认了一次失败：它可能是在同一首曲目上又放弃了一次（重试用尽），
        // 因此把引擎失败标记归零，让该曲目之后的引擎错误仍有资格计数。
        engineErrorCountedForCurrentTrack = false
        recordError(message, countAsFailure = true)
    }

    /**
     * 写入错误文案；[countAsFailure] 决定这次失败是否推进代数。
     *
     * 分两种：平台入口确认放弃的最终失败（[reportError]）一定计数；
     * 引擎回调则要看 [engineErrorsAreFinal]——Android 的中间失败不该弹提示。
     */
    private fun recordError(message: String, countAsFailure: Boolean) {
        _state.update {
            it.copy(
                errorMessage = message,
                errorSeq = if (countAsFailure) it.errorSeq + 1 else it.errorSeq,
            )
        }
    }

    /**
     * 换源：把队列中与 [origin] 相同的条目替换成 [target]。
     *
     * 只替换当前正在播放的那一条。队列里其它位置即使也是同一首歌也不动——
     * 用户可能故意排了两份，全换会改变他排好的顺序。
     * 替换后保持播放状态：原本在放的继续放，原本暂停的保持暂停。
     *
     * 两条分支的差别是本方法最易搬错的地方：
     * - **当前曲目**：`replaceItem` 会把播放位置重置为 0，必须 `seekTo` 回到原位置，
     *   并按换源前的播放意图恢复 play/pause；
     * - **非当前曲目**：只换条目，绝不能 seek——否则会把正在播的那首歌跳走。
     *
     * @return true 表示确实替换了条目（调用方据此决定是否还要做歌单层的替换）。
     */
    fun switchSource(origin: Song, target: Song, quality: Quality = qualityProvider()): Boolean {
        if (engine.itemCount() == 0) return false
        // 优先替换当前正在放的那一条；否则在队列里找同一首歌（用户可能从歌单点了菜单，
        // 而那首歌排在队列后面）。两者都找不到说明这首歌还没入队，由调用方处理。
        val currentIndex = engine.currentIndex()
        val currentMatches = engine.currentItem()?.toPlayListItemInfo()?.let { entry ->
            shouldReplaceQueueEntry(entry.song, origin)
        } == true
        val index = if (currentMatches) {
            currentIndex
        } else {
            (0 until engine.itemCount()).firstOrNull { candidateIndex ->
                engine.itemAt(candidateIndex)?.toPlayListItemInfo()
                    ?.let { shouldReplaceQueueEntry(it.song, origin) } == true
            } ?: return false
        }

        if (index !in 0 until engine.itemCount()) return false

        val isCurrent = index == currentIndex
        val position = if (isCurrent) engine.snapshot().positionMs.coerceAtLeast(0L) else 0L
        val wasPlaying = engine.snapshot().isPlaying || engine.playWhenReady()
        val replacement = buildItem(target, quality)
        engine.replaceItem(index, replacement)
        if (!isCurrent) {
            // 非当前曲目：只换条目，不能动播放位置。
            CLog.i(TAG, "source switched (queued): ${origin.platform.id}:${origin.id} -> ${target.platform.id}:${target.id}")
            syncQueueState()
            // 队列内容变了（换成了另一个平台的同一首歌），缓存列表必须重建。
            persistSnapshot(refreshSongs = true, commitImmediately = true)
            return true
        }
        // 换源后从原来的位置接着放；播放意图也要恢复，否则暂停换源会变成自动播放（反之亦然）。
        //
        // **替换后的地址为空时不能 `skipToIndex`**：目标源同样解析失败时，
        // `skipToIndex` 会再走一次「空地址」分支并（按默认参数）自动前进一首，
        // 用户就会在换源失败后被莫名其妙地甩到下一首。此时原地停住，
        // 保留 `replaceItem` 已经写好的失败文案即可。
        if (replacement.uri.isNotBlank()) {
            engine.skipToIndex(index)
            engine.seekTo(position)
            if (wasPlaying) engine.play() else engine.pause()
        } else {
            // 空地址：连 play/pause 也不发。引擎里那一项从来没有被 prepare 过，
            // 对它调 play() 只会把「要播放」的意图挂在一条放不出来的条目上，
            // 用户看到的是卡在原曲目、没有任何反应。停在原地、保留失败文案即可。
            CLog.w(TAG, "source switched to an unresolvable url; staying put")
        }

        // 换源后歌词也要跟着换：旧歌词属于旧平台，继续显示会与音频对不上。
        ensureLyricLoaded(target)
        CLog.i(TAG, "source switched: ${origin.platform.id}:${origin.id} -> ${target.platform.id}:${target.id}")
        syncQueueState()
        persistSnapshot(refreshSongs = true, commitImmediately = true)
        return true
    }

    /** 移除第 [index] 项。越界忽略。移除当前项时由引擎负责接着播下一首。 */
    fun removeSong(index: Int) {
        if (index !in 0 until engine.itemCount()) return
        val removesLastItem = engine.itemCount() == 1
        engine.remove(index)
        syncQueueState()
        // 删掉最后一首 = 用户主动清空，必须写入空快照（否则下次启动复活旧队列）；
        // 其余情况只是队列变短，写正常快照即可。
        persistSnapshot(refreshSongs = true, commitImmediately = true, allowEmptySnapshot = removesLastItem)
    }

    /** 暂停并清空队列。 */
    fun clearPlaylist() {
        engine.pause()
        engine.clear()
        syncQueueState()
        // 主动清空：存空快照，下次启动不该恢复出旧队列。
        persistSnapshot(refreshSongs = true, commitImmediately = true, allowEmptySnapshot = true)
    }

    /**
     * 播放/暂停切换。
     *
     * 判据是 `playWhenReady` 而不是 `isPlaying`：刚 `setQueue` 尚未起播、
     * 或播放失败后停在 IDLE 时，`isPlaying` 为假但用户意图是「在放」，
     * 按 `isPlaying` 判断会在这些瞬间把「暂停」的动作做反。
     */
    fun togglePlayState() {
        if (engine.playWhenReady()) {
            engine.pause()
        } else {
            // 停在 IDLE/ENDED 时直接 play() 不一定起播，Media3 侧由引擎实现自己补 prepare。
            engine.play()
        }
        // 暂停瞬间立即落盘：用户按下暂停后往往就退出应用，异步排队的那次写可能写不上。
        // 起播方向可以异步（它不紧接着退出），但同样要写——播放意图本身要存下来。
        persistSnapshot(commitImmediately = !engine.playWhenReady())
    }

    /** 跳转到指定位置（毫秒）。负数夹到 0。 */
    fun seekTo(position: Long) {
        val target = position.coerceAtLeast(0L)
        CLog.d(TAG, "seekTo requested: songKey=${state.value.currentPlayInfo?.songKey ?: "unknown"}, positionMs=$target")
        engine.seekTo(target)
        // 位置变化**刻意不落盘**：拖动进度条会连发几十次，写盘只会让偏好文件成为播放
        // 热路径上的同步 IO。进度由三个写盘点兜住——切歌、播放→暂停转折、退出。
        // 代价是「播放中直接杀进程」会丢掉这次拖动的位置；这是有意的取舍（§5.11）。
    }

    fun skipToPrevious() {
        engine.skipToPrevious()
        syncQueueState()
        persistSnapshot(commitImmediately = true)
    }

    fun skipToNext() {
        engine.skipToNext()
        syncQueueState()
        persistSnapshot(commitImmediately = true)
    }

    /**
     * 循环切换播放模式：顺序 → 列表循环 → 单曲循环 → 随机 → 顺序。
     *
     * 映射**按名字**而不是 ordinal：`PlayMode.*_ORDER` 与 [PlayerEngine.Mode] 的声明顺序
     * 目前恰好都是 SEQUENTIAL / REPEAT_ONE / REPEAT_ALL / SHUFFLE（数值 0/1/2/3），
     * 但那是两份独立定义的隐式耦合，任一侧调整顺序就会静默错位（用户点两下变成随机）。
     */
    fun togglePlaybackMode() {
        val next = when (engineModeOf(state.value.playMode)) {
            PlayerEngine.Mode.SEQUENTIAL -> PlayerEngine.Mode.REPEAT_ALL
            PlayerEngine.Mode.REPEAT_ALL -> PlayerEngine.Mode.REPEAT_ONE
            PlayerEngine.Mode.REPEAT_ONE -> PlayerEngine.Mode.SHUFFLE
            PlayerEngine.Mode.SHUFFLE -> PlayerEngine.Mode.SEQUENTIAL
        }
        engine.setMode(next)
        _state.update { it.copy(playMode = playModeOrderOf(next)) }
        // 播放模式是用户偏好，重启后必须保持；立即落盘。
        persistSnapshot(commitImmediately = true)
    }

    // ---- 快照持久化与恢复（第三期） ----

    /**
     * 恢复上次的播放队列、进度与播放模式。由平台入口在引擎就绪后调用一次。
     *
     * **只在引擎队列为空时恢复**：这个方法是二段式启动的最后一步，调用时机可能晚于
     * 用户已经点了歌（例如连接慢时用户先点了播放）。此时再 setQueue 会把刚排好的队列
     * 顶掉——宁可放弃一次恢复，也不能吃掉用户的操作。
     *
     * 恢复后保持**暂停**：启动即出声是惊吓，不是功能。只 `prepare` 以便拿到时长、
     * 让播放页有正确的总长度。
     *
     * @return true 表示确实恢复了队列；没有快照 / 快照损坏 / 全部条目在当前版本不可用
     * （或只有模式变更）时返回 false。调用方可据此决定是否走「空队列」的初始 UI。
     */
    fun restoreFromSnapshot(): Boolean {
        if (engine.itemCount() > 0) {
            CLog.w(TAG, "restoreFromSnapshot: engine queue is not empty, skip restore")
            return false
        }
        val snapshot = snapshots.read()
        if (snapshot == null) {
            CLog.w(TAG, "restoreFromSnapshot: no usable playback snapshot")
            return false
        }

        // 播放模式与队列无关，先算出来：即使用户上次的队列一首都不可用，
        // 他选的「列表循环 / 单曲循环」也该保留下来。
        val mode = engineModeOfSnapshot(snapshot)

        if (snapshot.songs.isEmpty()) {
            CLog.d(TAG, "restoreFromSnapshot: saved playlist is empty")
            // 空队列也要落模式：用户可能清空了队列但换了循环方式。
            applyMode(mode)
            return false
        }

        // 老版本快照里可能出现**当前版本已下线**的平台/音质（平台插件被移除、
        // 音质档位改名）。这类条目无法构造播放地址，跳过它们并把其余条目的下标
        // 重新映射——不跳过就会在启动时拿一个不存在的音质去解析地址，表现为
        // 整个队列恢复失败或播放器直接报错。原实现同样在此处过滤。
        val restorable = snapshot.songs.mapIndexedNotNull { index, persisted ->
            val platform = Platform.entries.firstOrNull { it.id == persisted.platform } ?: return@mapIndexedNotNull null
            val quality = Quality.entries.firstOrNull { it.id == persisted.quality } ?: return@mapIndexedNotNull null
            index to buildItem(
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
            CLog.w(TAG, "restoreFromSnapshot: no restorable songs after validation")
            applyMode(mode)
            return false
        }
        applyMode(mode)

        // 当前下标要落到「原下标 >= 保存下标」的第一条上：被跳过的是它前面的条目时，
        // 保持原来的下标会跳到别的歌；找不到就落到末项。
        val savedIndex = snapshot.currentIndex.coerceIn(0, snapshot.songs.lastIndex)
        val restoredIndex = restorable.indexOfFirst { (originalIndex, _) -> originalIndex >= savedIndex }
            .takeIf { it >= 0 } ?: restorable.lastIndex
        CLog.d(
            TAG,
            "restoreFromSnapshot: restored=${restorable.size}/${snapshot.songs.size}, " +
                "currentIndex=$restoredIndex, positionMs=${snapshot.position}, playWhenReady=false",
        )
        val restoredPosition = snapshot.position.coerceAtLeast(0L)
        // **起始位置必须随 `setQueue` 一起下发，不能再补一次 `seekTo`**。
        //
        // Android 侧：`MediaController.seekTo()` 先查
        // `COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM`，而这条命令来自会话侧真实播放器的
        // availableCommands —— `setMediaItems` 刚发出、新时间线还没装进播放器时它
        // **不可用**，seek 被静默丢弃。桌面侧：mediamp 的 `seekTo` 只在 Ready/Ended
        // 生效，同样会丢掉打开期间的 seek。两头都会表现为「重启后进度条显示 42 秒、
        // 一点播放却从头开始」。`setQueue(..., startPositionMs)` 让引擎把首位置与
        // 时间线放进同一次操作，就没有这个窗口。
        engine.setQueue(
            restorable.map { it.second },
            restoredIndex,
            playWhenReady = false,
            startPositionMs = restoredPosition,
        )
        // 找回的位置先写进状态：`setQueue` 的装载是异步的（Media3 的 `currentPosition`、
        // mpv 的 `time()` 都要等一次加载完成才更新），紧接着的 `syncFromEngine()` 会把
        // 引擎此刻读到的 0 覆盖上来，播放页进度条于是从 0 开始。
        pendingRestoredPositionMs = restoredPosition
        pendingRestoredItemKey = engine.currentItem()?.key
        // 状态里也要立刻落位：`syncQueueState` 只更新队列字段，不会带上位置；
        // 不在这里写的话，播放页进度条会一直停在 0 直到引擎报出真实位置。
        //
        // 时长同理：旧快照没有这个字段（反序列化为 0），此时不写，等引擎报。
        _state.update {
            it.copy(
                position = restoredPosition,
                duration = snapshot.duration.takeIf { d -> d > 0L } ?: it.duration,
            )
        }
        syncQueueState()
        // 立即落盘：恢复过程会因过滤而改变队列，写回的快照要反映「当前真实可播的队列」，
        // 否则下次启动还要再过滤一遍。
        //
        // **但位置必须沿用刚恢复的值**：此刻引擎还没 seek 完，读出来是 0。
        // 若让它从引擎重新取位置，这次写盘就会把「恢复出来的 280s」固化成 0——
        // 正是「重启后记不住播放进度」的根因。队列沿用 `cachedPersistedSongs`
        // 之外的刷新结果没有影响，位置单独兜住即可。
        persistSnapshot(
            refreshSongs = true,
            commitImmediately = true,
            positionOverrideMs = restoredPosition,
        )
        return true
    }

    /**
     * 立即把当前队列/进度/模式写到盘上。
     *
     * 给平台入口在「进程即将消失」的时刻调用：Android 是 `MusicPlayerService`
     * 的 `onTaskRemoved` / `onDestroy`（原 `persistBeforeServiceStops`），桌面是窗口关闭。
     * 这是**第三个也是最后一个写盘点**：位置变化本身不落盘，所以「播放中拖动进度条后
     * 直接退出」只能靠这次写把最新位置存下来。方法返回时快照必须已经在盘上。
     *
     * @param positionMs 调用方拿到的**精确**位置（Android 是会话侧 `player.currentPosition`）。
     *   给了就以它为准并记进 [exitPositionMs]：teardown 过程中还会有播放→暂停转折
     *   触发的写盘，不能让 `MediaController` 的估算值把已写准的位置改旧几秒。
     *   null 时退回引擎读取。
     */
    fun persistNow(positionMs: Long? = null) {
        val exact = positionMs?.coerceAtLeast(0L)
        if (exact != null) exitPositionMs = exact
        persistSnapshot(
            refreshSongs = true,
            commitImmediately = true,
            positionOverrideMs = exact ?: exitPositionMs,
        )
    }

    /** 把模式下发给引擎并同步到状态；恢复路径上不单独落盘，由调用方统一写。 */
    private fun applyMode(mode: PlayerEngine.Mode) {
        engine.setMode(mode)
        _state.update { it.copy(playMode = playModeOrderOf(mode)) }
    }

    /**
     * 把当前队列写进快照。
     *
     * **写盘点只有三个**（§5.11）：切歌、播放→暂停转折、退出。位置变化不再触发写盘——
     * 拖动进度条会连发几十次，每次都整份重写偏好文件只会让播放热路径上多出一串同步 IO。
     * 用户主动改队列的方法（[playSongs] / [addSongs] / [clearPlaylist] / [skipToNext] …）
     * 另有各自的写盘，它们本身就是「队列变了」的关键节点。
     *
     * 三个参数各有不可替代的作用，改签名/语义前先读这里：
     * - [refreshSongs]：忽略 [cachedPersistedSongs] 重建歌曲列表。队列结构变化后必须为 true，
     *   否则写出的是「新下标 + 旧列表」。
     * - [commitImmediately]：**同步**落盘，方法返回时快照已经在盘上。切歌、暂停、退出这些
     *   时刻用户最可能直接杀进程，异步排队的那次写会随进程消失。为 false 时交给
     *   [ioDispatcher] 异步写——目前只有 [togglePlayState] 的「起播」方向用它
     *   （用户刚点播放，紧接着退出属于极少见情形，不值得在回调线程上做一次同步 IO）。
     * - [allowEmptySnapshot]：允许写入空队列。用户主动清空时要存一个空快照，
     *   否则下次启动会把「他刚删掉的队列」恢复回来。
     * - [positionOverrideMs]：用给定位置代替从引擎读到的位置。**只在**
     *   [restoreFromSnapshot] 里用：那一刻 `seekTo` 还没生效，引擎报 0，
     *   直接读会把恢复出来的进度写成 0（重启后进度丢失的根因）。
     *
     * [snapshotVersion] 用于作废「计算快照期间已被更新的一份取代」的那次写，
     * 异步写与并发调用都需要它兜底，避免旧位置/旧队列覆盖新数据。
     */
    private fun persistSnapshot(
        refreshSongs: Boolean = false,
        commitImmediately: Boolean,
        allowEmptySnapshot: Boolean = false,
        positionOverrideMs: Long? = null,
    ) {
        val itemCount = engine.itemCount()
        if (itemCount == 0 && !allowEmptySnapshot && hasSavedSongs()) {
            CLog.w(TAG, "persistSnapshot: ignored empty queue; preserving saved playlist")
            return
        }

        // 版本号先自增再组装快照：组装要读引擎（可能有并发调用），谁算得晚谁就代表更新的状态。
        val version = snapshotVersion.incrementAndGet()

        val cachedSongs = cachedPersistedSongs
        val songs = if (!refreshSongs && cachedSongs != null) {
            cachedSongs
        } else {
            val refreshed = (0 until itemCount).mapNotNull { index ->
                engine.itemAt(index)?.toSnapshotSong()
            }
            // 有条目反解失败（extras 缺平台/ID）：宁可不写，也不要把残缺队列写进快照——
            // 写下去就是把「一首歌凭空消失」固化到下次启动。
            if (itemCount > 0 && refreshed.size != itemCount) {
                CLog.e(TAG, "persistSnapshot: skipped, metadata missing for $itemCount queue items")
                return
            }
            refreshed.also { cachedPersistedSongs = it }
        }
        if (itemCount > 0 && songs.size != itemCount) {
            CLog.e(TAG, "persistSnapshot: skipped, cached songs=${songs.size}, queue=$itemCount")
            return
        }

        val snapshot = PlaybackSnapshot(
            songs = songs,
            currentIndex = if (itemCount == 0) 0 else engine.currentIndex().coerceIn(0, itemCount - 1),
            position = positionOverrideMs
                // 退出写盘记下的精确位置优先于引擎估算：teardown 过程中还会有播放→暂停
                // 转折触发的写盘，不能让 MediaController 的估算值把已写准的位置改旧几秒。
                ?: exitPositionMs
                // 恢复后引擎还没 seek 到位（报 0）时，用恢复值兜住，别把 0 写进快照。
                // 只在当前条目仍是「恢复的那一条」时生效：用户切歌后不该再沿用。
                ?: pendingRestoredPositionMs?.takeIf { pendingRestoredItemKey == engine.currentItem()?.key }
                ?: if (itemCount == 0) 0L else engine.snapshot().positionMs.coerceAtLeast(0L),
            // 时长也存下来：恢复瞬间 UI 可以直接画出正确的比例与时长文字，
            // 不用先显示 00:00 再跳一下。引擎没报出时长时沿用状态里的值。
            duration = if (itemCount == 0) 0L else engine.snapshot().durationMs.coerceAtLeast(0L)
                .takeIf { it > 0L } ?: state.value.duration.coerceAtLeast(0L),
            mode = persistedModeOf(state.value.playMode),
            shuffleEnabled = state.value.playMode == PlayMode.SHUFFLE_ORDER,
        )

        val write = {
            synchronized(snapshotPersistenceLock) {
                // 写盘期间若已有更新的快照（版本号变了），这次写的就是过期数据，直接丢弃。
                if (snapshotVersion.get() == version) {
                    snapshots.write(snapshot)
                    CLog.d(
                        TAG,
                        "persistSnapshot: committed songs=${songs.size}, " +
                            "currentIndex=${snapshot.currentIndex}, positionMs=${snapshot.position}",
                    )
                }
            }
        }
        if (commitImmediately) {
            // 关键节点同步写：调用方（切歌回调、暂停、服务销毁）返回后快照必须已经在盘上。
            write()
        } else {
            scope.launch(ioDispatcher) { write() }
        }
    }

    /**
     * 快照里是否存着非空队列。
     *
     * 只用来回答「空队列的这次 persist 会不会覆盖掉有用的旧快照」，因此空快照
     * （用户主动清空留下的）按「没有歌曲」处理——那本就该被后续的真实快照覆盖。
     */
    private fun hasSavedSongs(): Boolean {
        if (!cachedPersistedSongs.isNullOrEmpty()) return true
        return snapshots.read()?.songs?.isNotEmpty() == true
    }

    /** 引擎条目 → 快照条目；extras 缺平台/ID 时返回 null（条目不可恢复，不能落盘）。 */
    private fun PlayerEngine.Item.toSnapshotSong(): PersistedSong? =
        toPlayListItemInfo()?.let { item ->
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

    // ---- 内部 ----

    /**
     * 构造引擎条目。
     *
     * `key` 用 `平台:ID:音质`（[PlayCacheKeys.format]）：它是播放缓存键（[top.cyixlq.cymusic.source.PlayCacheKeys]）
     * 的业务标识，也是错误定位的依据。UI 用的队列键另加索引前缀，见 [entryKeyOf]。
     * extras 的 9 个业务字段由 [toExtras] 统一填写——缺一个，快照恢复就丢信息。
     */
    private fun buildItem(song: Song, quality: Quality): PlayerEngine.Item {
        rememberSong(song)
        return PlayerEngine.Item(
            key = PlayCacheKeys.format(song.platform.id, song.id, quality.id),
            uri = song.localUri?.takeIf { it.isNotBlank() } ?: playUri(song, quality),
            title = song.name,
            artist = song.artist,
            album = song.album,
            cover = song.cover,
            extras = song.toExtras(quality),
        )
    }

    /**
     * 把引擎队列同步到 [state] / [queueState]（[PlaybackQueueState]）。
     *
     * 引擎回调的 `onQueueChanged` 也会走到这里：用户从系统通知栏切歌、
     * 队列自然播完自动前进时，UI 都要跟着变。
     *
     * 反解失败（extras 缺平台或 ID）的条目在 [PlaybackState.playlist] 里被跳过，
     * 但索引仍是引擎索引——所以这里不做索引重映射，保持两边下标一致。
     */
    private fun syncQueueState() {
        // 一次性把队列读进本地列表，再在外面做映射。
        //
        // 引擎的 `itemCount()` / `itemAt()` / `currentItem()` 在桌面端（[VlcPlayerEngine]）
        // 是 `synchronized(this)` 的，而 `playCurrent`、事件回调也持有同一把锁。
        // 逐项调用会在切歌瞬间和引擎线程抢锁 2N+2 次（100 首就是 200 多次），
        // 偶发表现为「点下一曲卡一下」。这里改成「少量加锁 + 纯内存映射」。
        //
        // 注意：这不能完全消除竞争（引擎接口没有批量读取），但把加锁次数从
        // O(N) 降到 O(1)，且不再在循环里长时间持锁。
        val count = engine.itemCount()
        val rawItems = ArrayList<PlayerEngine.Item?>(count)
        for (index in 0 until count) rawItems.add(engine.itemAt(index))
        val currentIndex = engine.currentIndex()
        val rawCurrent = rawItems.getOrNull(currentIndex)

        val playlist = rawItems.mapIndexedNotNull { index, item ->
            item?.toPlayListItemInfo(entryKeyOf(index, item))
        }
        val current = rawCurrent?.toPlayListItemInfo(entryKeyOf(currentIndex, rawCurrent))
        _queueState.value = PlaybackQueueState(currentPlayInfo = current, playlist = playlist)
        _state.update { it.copy(currentPlayInfo = current, playlist = playlist) }
        // 歌词在这里不重算：它由 [refreshCurrentLrc] 按 `平台:ID` 单独维护，
        // 那条路径不依赖 extras 能否反解（缺字段时仍能按 key 对上已缓存的歌词）。
    }

    /**
     * 队列项在 UI 里的唯一键。
     *
     * 不能直接用引擎键：`平台:ID:音质` 只标识「哪首歌的哪档音质」，同一首歌可以在队列里
     * 排两份（原实现的 `mediaId` 是每条随机 UUID，正是为此）。而这个键会被
     * `LazyColumn(key = …)` 直接使用，重复即崩溃。加索引前缀后与队列条目一一对应。
     */
    private fun entryKeyOf(index: Int, item: PlayerEngine.Item): String = "$index:${item.key}"
}

/**
 * `PlayMode.*_ORDER` → 引擎模式。
 *
 * **按名字显式对应，不用 ordinal / valueOf**：两侧目前数值恰好一致
 * （0/1/2/3 且声明顺序相同），但那是两份独立定义的隐式耦合——
 * 任一侧将来插入一个模式或调整顺序，按数值转换会静默错位。
 * 无法识别的数值回退到顺序播放（等同 Media3 的 REPEAT_MODE_OFF）。
 */
private fun engineModeOf(playMode: Int): PlayerEngine.Mode = when (playMode) {
    PlayMode.SEQUENTIAL_ORDER -> PlayerEngine.Mode.SEQUENTIAL
    PlayMode.REPEAT_ONE_ORDER -> PlayerEngine.Mode.REPEAT_ONE
    PlayMode.REPEAT_ALL_ORDER -> PlayerEngine.Mode.REPEAT_ALL
    PlayMode.SHUFFLE_ORDER -> PlayerEngine.Mode.SHUFFLE
    else -> PlayerEngine.Mode.SEQUENTIAL
}

/** [PlayerEngine.Mode] → `PlayMode.*_ORDER`（写进 [PlaybackState.playMode] 的数值）。 */
private fun playModeOrderOf(mode: PlayerEngine.Mode): Int = when (mode) {
    PlayerEngine.Mode.SEQUENTIAL -> PlayMode.SEQUENTIAL_ORDER
    PlayerEngine.Mode.REPEAT_ONE -> PlayMode.REPEAT_ONE_ORDER
    PlayerEngine.Mode.REPEAT_ALL -> PlayMode.REPEAT_ALL_ORDER
    PlayerEngine.Mode.SHUFFLE -> PlayMode.SHUFFLE_ORDER
}

/**
 * [PlaybackState.playMode] → 快照里的 `mode` 字段（磁盘键名仍是 `repeatMode`）。
 *
 * SHUFFLE 落成 `REPEAT_ALL_ORDER` 而不是 3：旧实现存的是 Media3 的
 * `Player.repeatMode`（只有 0/1/2），随机播放在那份数据里是「repeat=ALL + shuffle=true」。
 * 写成 3 会让回退到旧版本的用户读到不认识的重复模式；保持 0/1/2 + 独立的 shuffle 位，
 * 新旧格式就能互认。
 */
private fun persistedModeOf(playMode: Int): Int = when (playMode) {
    PlayMode.REPEAT_ONE_ORDER -> PlayMode.REPEAT_ONE_ORDER
    PlayMode.REPEAT_ALL_ORDER, PlayMode.SHUFFLE_ORDER -> PlayMode.REPEAT_ALL_ORDER
    else -> PlayMode.SEQUENTIAL_ORDER
}

/**
 * 快照 → 引擎模式。
 *
 * 先看 `shuffleEnabled`：旧格式里随机 = `repeatMode=ALL` + `shuffleEnabled=true`，
 * 单看 repeat 值会把它恢复成「列表循环」——用户的随机模式就丢了。
 * 也接受 `mode=3`（[PlayMode.SHUFFLE_ORDER]，共享格式自己写出的形态）。
 */
private fun engineModeOfSnapshot(snapshot: PlaybackSnapshot): PlayerEngine.Mode = when {
    snapshot.shuffleEnabled -> PlayerEngine.Mode.SHUFFLE
    snapshot.mode == PlayMode.SHUFFLE_ORDER -> PlayerEngine.Mode.SHUFFLE
    else -> engineModeOf(snapshot.mode)
}

/**
 * 默认播放地址：`cymusic://平台/ID?q=音质`。
 *
 * Android 侧由 `MusicPlayerService` 的 `ResolvingDataSource` 在真正加载时换成 CDN 直链
 * （解析要联网，放不进入队路径）。桌面端没有这层，必须自己注入真实地址。
 */
internal fun defaultPlayUri(song: Song, quality: Quality): String =
    "cymusic://${song.platform.id}/${song.id}?q=${quality.id}"

private const val TAG = "PlaybackCoordinator"

/**
 * 播放页读的完整状态。
 *
 * 字段名/类型从 `PlaybackRepository` 原样搬来（阶段 3 已把 `playbackState` 换成
 * [PlayerEngine.PlaybackStatus]），不要在这里引入 Media3 / VLCJ 类型。
 */
data class PlaybackState(
    val currentPlayInfo: PlayListItemInfo? = null,
    val currentLrc: String = "",
    val playlist: List<PlayListItemInfo> = emptyList(),
    val isPlaying: Boolean = false,
    val position: Long = 0L,
    val duration: Long = 0L,
    val playbackState: PlayerEngine.PlaybackStatus = PlayerEngine.PlaybackStatus.IDLE,
    val playMode: Int = PlayMode.SEQUENTIAL_ORDER,
    val errorMessage: String? = null,
    /**
     * 播放失败代数：**每发生一次用户可见的失败就 +1**。
     *
     * 存在的理由：提示层要「一首歌失败弹一次」。只盯 [errorMessage] 做不到——
     * 它是 `StateFlow` 的值，同一条文案重复写入不会发射（两次相同失败只看得见第一次），
     * 而按文案去重又会把「连续两首坏流」压成一条（VLC 对所有失败都发同一句
     * `VLC 播放失败`）。计数器与文案无关，每次都变，因此每次失败都能被观察到。
     *
     * **只有 [PlaybackCoordinator.reportError] 与平台不接管的引擎错误才推进它**，
     * 一个「已经被平台降级重试救回来」的失败不计数（见 `engineErrorsAreFinal`）。
     */
    val errorSeq: Long = 0L,
)

/** 队列页读的状态。字段名/类型从 `PlaybackRepository` 原样搬来。 */
data class PlaybackQueueState(
    val currentPlayInfo: PlayListItemInfo? = null,
    val playlist: List<PlayListItemInfo> = emptyList()
)
