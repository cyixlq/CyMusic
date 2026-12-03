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
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.PlayListItemInfo
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformRegistry
import top.cyixlq.cymusic.source.PlayCacheKeys

/**
 * 播放编排层：引擎无关的播放业务规则。
 *
 * 存在的理由：Android 的 `PlaybackRepository` 里混着三件事——
 * ① 业务编排（状态流、歌词、队列、快照）② Media3 `MediaController` 的连接与调度
 * ③ Android 专有的文件读取。只有 ① 是两端共用的，所以按 ① 抽到这里，
 * ② 留在 `AndroidPlaybackHost`，③ 走 [LocalLyricReader] 这类切口。
 *
 * 分期落地（见 `docs/superpowers/plans/2026-12-03-phase5-desktop-playback.md`）：
 * - 第一期（本文件现状）：状态流 + 歌词缓存 + 歌词加载
 * - 第二期：队列操作（`playSong` / `playSongs` / …）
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
     * 第一期只消费与歌词相关的部分：
     * - [PlayerEngine.Listener.onSnapshot] → 播放/暂停、进度、时长
     * - [PlayerEngine.Listener.onTrackChanged] → 切歌后换歌词
     *
     * 队列结构（[PlaybackQueueState]）要靠「引擎条目 → `Song`」的 extras 编解码，
     * 那是第二期（队列操作）的活，届时在这里补 `onQueueChanged`。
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
            refreshCurrentLrc()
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
}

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
