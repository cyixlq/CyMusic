package top.cyixlq.cymusic.playback

import java.util.concurrent.ConcurrentHashMap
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
 * - 第二期（本文件现状）：队列操作（`playSong` / `playSongs` / …）+ 队列状态同步
 * - 第三期：快照持久化与恢复
 *
 * 线程模型：协程作用域与 IO 调度器都由构造方注入——shared 里没有 Main dispatcher
 * 的保证（Android 是 `Dispatchers.Main.immediate`，桌面是 Swing/Default）。
 * 引擎回调线程由各端 [PlayerEngine] 实现负责（两端都保证在主线程/回调线程上触发），
 * 这里只在回调里更新 [StateFlow]，不假设自己跑在哪个线程。
 */
class PlaybackCoordinator(
    private val engine: PlayerEngine,
    private val localLyricReader: LocalLyricReader,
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
            _state.update {
                it.copy(
                    isPlaying = snapshot.isPlaying,
                    position = snapshot.positionMs,
                    duration = snapshot.durationMs,
                    playbackState = snapshot.playbackState,
                )
            }
        }

        override fun onTrackChanged(index: Int) {
            // 换歌先清空/重对齐歌词：当前曲目往往还没有歌词（异步加载），
            // 此时必须清空而不是留着上一首的——继续显示会与音频对不上。
            //
            // 这里**不**发起 `ensureLyricLoaded`：引擎回调可能在任何切歌路径上触发
            // （包括一首放完自动前进），在里面发起网络请求会把播放回调拖住；
            // 切歌后的歌词预取由平台入口在播放回调里显式调用（Android 原本就在
            // `playerListener.onEvents` 里做，Task 4 保留这条路径）。
            refreshCurrentLrc()
            syncQueueState()
        }

        override fun onQueueChanged() {
            syncQueueState()
        }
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
    }

    /** 用 [songs] 整体替换队列并从第一首开始播；空列表等价于清空队列。 */
    fun playSongs(songs: List<Song>, quality: Quality = qualityProvider()) {
        val items = songs.map { buildItem(it, quality) }
        if (items.isEmpty()) {
            engine.clear()
            syncQueueState()
            return
        }
        engine.setQueue(items, 0, playWhenReady = true)
        syncQueueState()
    }

    /** 队尾追加，不改动当前播放项。 */
    fun addSongs(songs: List<Song>, quality: Quality = qualityProvider()) {
        if (songs.isEmpty()) return
        engine.append(songs.map { buildItem(it, quality) })
        syncQueueState()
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
    }

    /** 直接跳到队列第 [index] 项（从头开始放）。越界忽略。 */
    fun replaceSong(index: Int) {
        if (index !in 0 until engine.itemCount()) return
        engine.skipToIndex(index)
        syncQueueState()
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
        engine.replaceItem(index, buildItem(target, quality))
        if (!isCurrent) {
            // 非当前曲目：只换条目，不能动播放位置。
            CLog.i(TAG, "source switched (queued): ${origin.platform.id}:${origin.id} -> ${target.platform.id}:${target.id}")
            syncQueueState()
            return true
        }
        // 换源后从原来的位置接着放；播放意图也要恢复，否则暂停换源会变成自动播放（反之亦然）。
        engine.skipToIndex(index)
        engine.seekTo(position)
        if (wasPlaying) engine.play() else engine.pause()

        // 换源后歌词也要跟着换：旧歌词属于旧平台，继续显示会与音频对不上。
        ensureLyricLoaded(target)
        CLog.i(TAG, "source switched: ${origin.platform.id}:${origin.id} -> ${target.platform.id}:${target.id}")
        syncQueueState()
        return true
    }

    /** 移除第 [index] 项。越界忽略。移除当前项时由引擎负责接着播下一首。 */
    fun removeSong(index: Int) {
        if (index !in 0 until engine.itemCount()) return
        engine.remove(index)
        syncQueueState()
    }

    /** 暂停并清空队列。 */
    fun clearPlaylist() {
        engine.pause()
        engine.clear()
        syncQueueState()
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
    }

    /** 跳转到指定位置（毫秒）。负数夹到 0。 */
    fun seekTo(position: Long) {
        val target = position.coerceAtLeast(0L)
        CLog.d(TAG, "seekTo requested: songKey=${state.value.currentPlayInfo?.songKey ?: "unknown"}, positionMs=$target")
        engine.seekTo(target)
    }

    fun skipToPrevious() {
        engine.skipToPrevious()
        syncQueueState()
    }

    fun skipToNext() {
        engine.skipToNext()
        syncQueueState()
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
        val count = engine.itemCount()
        val playlist = (0 until count).mapNotNull { index ->
            engine.itemAt(index)?.let { item -> item.toPlayListItemInfo(entryKeyOf(index, item)) }
        }
        val currentIndex = engine.currentIndex()
        val current = engine.currentItem()?.let { item ->
            item.toPlayListItemInfo(entryKeyOf(currentIndex, item))
        }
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
    val errorMessage: String? = null
)

/** 队列页读的状态。字段名/类型从 `PlaybackRepository` 原样搬来。 */
data class PlaybackQueueState(
    val currentPlayInfo: PlayListItemInfo? = null,
    val playlist: List<PlayListItemInfo> = emptyList()
)
