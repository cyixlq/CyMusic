package top.cyixlq.cymusic.desktop.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.desktop.source.DesktopSourcePlatform
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.playback.PlaybackSnapshotStore
import top.cyixlq.cymusic.playback.PlayerEngine
import top.cyixlq.cymusic.source.PlayUrlResult
import top.cyixlq.cymusic.source.PlayUrlSource
import top.cyixlq.cymusic.source.SourceEngine
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private object MemoryStore : StringStore {
    private val m = HashMap<String, String>()
    override fun getString(key: String): String? = m[key]
    override fun putString(key: String, value: String) { m[key] = value }
}

/**
 * 记录式假引擎：只关心「编排层到底给引擎下达了什么」，不做真实播放。
 *
 * 与 `PlaybackCoordinatorTest` 里的假引擎目的不同——那个测编排层语义，
 * 这个测「Host 把解析结果原样交到了引擎队列里」，所以额外记录 `Item.uri`。
 */
private class RecordingEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    private var playing = false
    private var mode = PlayerEngine.Mode.SEQUENTIAL

    /** 每个条目被设置时收到的 uri，用于断言「引擎拿到的是解析出来的真实地址」。 */
    val setQueueUris = mutableListOf<List<String>>()
    val titlesQueued = mutableListOf<List<String>>()

    @Volatile
    var initialized: Boolean = false

    var listener: PlayerEngine.Listener? = null
        private set

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(items: List<PlayerEngine.Item>, startIndex: Int, playWhenReady: Boolean) {
        setQueueUris += items.map { it.uri }
        titlesQueued += items.map { it.title }
        this.items.clear()
        this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        playing = playWhenReady
        listener?.onTrackChanged(index)
        listener?.onSnapshot(snapshot())
    }

    override fun replaceItem(index: Int, item: PlayerEngine.Item) {
        if (index in items.indices) items[index] = item
    }

    override fun append(items: List<PlayerEngine.Item>) {
        this.items.addAll(items)
    }

    override fun insertAfter(index: Int, item: PlayerEngine.Item) {
        items.add((index + 1).coerceIn(0, items.size), item)
    }

    override fun remove(index: Int) {
        if (index !in items.indices) return
        items.removeAt(index)
        if (index < this.index) this.index--
        if (this.index >= items.size) this.index = items.size - 1
    }

    override fun clear() {
        items.clear()
        index = -1
    }

    override fun togglePlayPause() { playing = !playing }
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun seekTo(positionMs: Long) = Unit
    override fun skipToNext(): Boolean = false
    override fun skipToPrevious(): Boolean = false
    override fun skipToIndex(index: Int) { this.index = index }
    override fun setMode(mode: PlayerEngine.Mode) { this.mode = mode }

    override fun snapshot(): PlayerEngine.Snapshot = PlayerEngine.Snapshot(
        isPlaying = playing,
        playbackState = if (items.isEmpty()) PlayerEngine.PlaybackStatus.IDLE else PlayerEngine.PlaybackStatus.READY,
        positionMs = 0L,
        durationMs = 180_000L,
        mode = mode,
    )

    override fun itemCount(): Int = items.size
    override fun currentIndex(): Int = index
    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)
    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)
    override fun playWhenReady(): Boolean = playing
    override fun release() = Unit
}

/** 固定结果的假解析器；[calls] 用来断言「Host 确实走了 SourceEngine 这条路」。 */
private class StubSource(
    private val result: PlayUrlResult,
    private val onResolve: (() -> Unit)? = null,
) : PlayUrlSource {
    val calls = AtomicInteger()
    val lastQuality = java.util.concurrent.atomic.AtomicReference<String>()

    override fun resolve(platform: String, quality: String, musicInfo: JSONObject, timeoutMillis: Long): PlayUrlResult {
        calls.incrementAndGet()
        lastQuality.set(quality)
        onResolve?.invoke()
        return result
    }
}

private val TestSong = Song(
    platform = Platform.KW,
    id = "228908",
    name = "测试曲目",
    artist = "测试歌手",
    album = null,
    duration = 180_000L,
    cover = null,
    availableQualities = listOf(Quality.FLAC, Quality.K320),
)

/**
 * `DesktopPlaybackHost` 的编排链路测试。
 *
 * 覆盖 brief 要求的三条：
 * 1. 构造 host 不崩（[hostConstructsAndCleansUp]）；
 * 2. `playSong` → 引擎收到 `setQueue`（[playSongPutsResolvedUrlIntoEngine]）；
 * 3. 解析失败 → `state.errorMessage` 有值（[resolveFailureSurfacesError]）。
 *
 * 第 1 条的守门语义与 `DesktopPlayUrlTest` 一致：音源插件启动失败（读不到 preload/插件、
 * 缺原生函数）不碰网络，**必须 fail 而不是 SKIP**——否则引擎坏掉时这里会静默变绿。
 *
 * 网络相关的用例（真实的「酷我 FLAC 解析」）在 [realSourceEngineResolvesKwSong]，
 * 取歌单失败时打印 SKIP；解析器本身启动不了则 fail。
 */
class DesktopPlaybackHostTest {

    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    /** 1. 构造 host 不崩；`shutdown()` 幂等，且不需要有任何播放发生。 */
    @Test
    fun hostConstructsAndCleansUp() {
        val source = StubSource(PlayUrlResult.Success("https://cdn.example.com/a.flac"))
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = { RecordingEngine() },
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(MemoryStore),
        )
        // 构造时不解析任何地址：那是 playSong 的事。
        assert(source.calls.get() == 0) { "构造 host 不应触发地址解析，实际 ${source.calls.get()} 次" }
        assert(host.coordinator.state.value.currentPlayInfo == null) { "新 host 不应有当前曲目" }

        // shutdown 之后重复调用安全。
        host.shutdown()
        host.shutdown()
    }

    /** 2. `playSong` 解析出地址后，引擎收到的队列条目里就是那个真实地址。 */
    @Test
    fun playSongPutsResolvedUrlIntoEngine() = runBlocking {
        val resolvedUrl = "https://cdn.example.com/song-228908.flac"
        val engine = RecordingEngine()
        val source = StubSource(PlayUrlResult.Success(resolvedUrl))
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = { engine },
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(MemoryStore),
        )
        try {
            host.playSong(TestSong)
            // 等**状态**而不是等引擎记录：`setQueue` 之后编排层才 `syncQueueState`，
            // 只等引擎记录会在两者之间插队，读到还没填好的 currentPlayInfo（曾因此偶发红）。
            awaitUntil("当前曲目变成刚点的这首") {
                host.coordinator.state.value.currentPlayInfo?.song?.id == TestSong.id
            }

            assert(source.calls.get() == 1) { "应解析一次地址，实际 ${source.calls.get()} 次" }
            // 音质按「这首歌声明可用的最高档」选——FLAC 在前，不该用默认的 320k。
            assert(source.lastQuality.get() == Quality.FLAC.id) {
                "应优先用声明可用的最高音质 flac，实际 ${source.lastQuality.get()}"
            }

            val uris = engine.setQueueUris.single()
            assert(uris == listOf(resolvedUrl)) {
                "引擎队列里应是解析出来的真实地址（桌面没有 cymusic:// 协议层），实际 $uris"
            }
            assert(engine.titlesQueued.single() == listOf(TestSong.name)) { "队列元数据应为曲名" }

            // 播放栏读的就是这条状态。
            assert(host.coordinator.state.value.errorMessage == null) {
                "成功路径不应有错误文案，实际 ${host.coordinator.state.value.errorMessage}"
            }
        } finally {
            host.shutdown()
        }
    }

    /**
 * 3. 解析失败：把原因写进 `state.errorMessage` 并把空地址传给引擎。
 *    引擎对空地址**不再自己报错**（见 `VlcPlayerEngine.playCurrent`：空串会被
 *    libVLC 当成当前工作目录去播放），失败文案完全由解析侧这一条承担。
 */
    @Test
    fun resolveFailureSurfacesError() = runBlocking {
        val engine = RecordingEngine()
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = { engine },
            playUrlSource = StubSource(PlayUrlResult.Failed("block ip")),
            snapshots = PlaybackSnapshotStore(MemoryStore),
        )
        try {
            host.playSong(TestSong)

            val message = awaitUntilValue("错误文案出现在状态里") {
                host.coordinator.state.value.errorMessage
            }
            assert(message.contains(TestSong.name)) { "错误文案应带上曲名便于定位，实际：$message" }
            assert(message.contains("block ip")) { "应保留解析器给出的原因，实际：$message" }
            if (engine.setQueueUris.isNotEmpty()) {
                assert(engine.setQueueUris.single() == listOf("")) {
                    "解析失败时引擎应拿到空地址（引擎会跳过它、不交给 libVLC），实际 ${engine.setQueueUris.single()}"
                }
            }
        } finally {
            host.shutdown()
        }
    }

    /** 超时同样归类为失败，且文案要区分「超时」与「被拒」，否则用户无法判断是不是网络问题。 */
    @Test
    fun resolveTimeoutSurfacesDistinctError() = runBlocking {
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = { RecordingEngine() },
            playUrlSource = StubSource(PlayUrlResult.Timeout),
            snapshots = PlaybackSnapshotStore(MemoryStore),
        )
        try {
            host.playSong(TestSong)
            val message = awaitUntilValue("超时文案") { host.coordinator.state.value.errorMessage }
            assert(message.contains("超时")) { "超时文案应写明超时，实际：$message" }
        } finally {
            host.shutdown()
        }
    }

    /**
     * 真实音源引擎的端到端验证：`SourceEngine` 能启动并解析出一首酷我歌的播放地址，
     * 且 Host 把它原样交给引擎。
     *
     * 分两段判定：
     * - `SourceEngine.start()` 失败 → **fail**：启动只读 classpath 资源 + 本地 evaluate，
     *   不碰网络，失败必然是实现问题（缺 preload / 插件 / 原生函数）。
     * - 取歌单或解析失败 → 打印 SKIP：这两步要联网，离线环境下不该判红。
     */
    @Test
    fun realSourceEngineResolvesKwSong() = runBlocking {
        val sourceHost = DesktopSourcePlatform()
        val probe = SourceEngine(sourceHost)
        try {
            if (!probe.start()) {
                throw AssertionError("插件启动失败：SourceEngine.start() 返回 false（见 SourceEngine 日志）")
            }
        } finally {
            probe.shutdown()
        }

        // 拿一首有可用音质的歌。取不到说明是网络/接口问题，跳过。
        val song = runCatching {
            val repo = PlatformRepository(cache = ListCache(MemoryStore))
            runBlocking { repo.playlistSongs(Platform.KW, PLAYLIST_ID, 1).items }
        }.getOrElse {
            println("SKIP: 取歌单失败 -> ${it.message}")
            return@runBlocking
        }.firstOrNull { it.availableQualities.isNotEmpty() }
        if (song == null) {
            println("SKIP: 歌单里没有声明可用音质的歌曲")
            return@runBlocking
        }

        val engine = RecordingEngine()
        val host = DesktopPlaybackHost(
            sourceHost = sourceHost,
            scope = scope,
            engineProvider = { engine },
            // 用真实 SourceEngine：这条用例要验证的正是「插件 → 真实 CDN 地址」这一段。
            playUrlSource = SourceEngine(sourceHost),
            snapshots = PlaybackSnapshotStore(MemoryStore),
        )
        try {
            host.playSong(song)
            val resolved = runCatching {
                awaitUntilValue("引擎收到真实地址", timeoutMs = 40_000L) {
                    engine.setQueueUris.firstOrNull()?.firstOrNull()?.takeIf { it.startsWith("http") }
                }
            }.getOrElse {
                // 解析失败（超时、被拒）属于网络/接口问题。
                println("SKIP: 解析播放地址失败 -> ${host.coordinator.state.value.errorMessage}")
                return@runBlocking
            }
            println("解析成功: ${song.name} / ${song.artist} -> ${resolved.take(100)}...")
            assert(!resolved.startsWith("cymusic://")) { "桌面必须拿到真实地址，不能是 Android 的自定义协议" }
        } finally {
            host.shutdown()
        }
    }

    // ---- 轮询辅助 ----

    /** 轮询直到 [predicate] 为真；超时抛 AssertionError（而不是静默通过）。 */
    private fun awaitUntil(
        what: String,
        timeoutMs: Long = 10_000L,
        predicate: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (predicate()) return
            Thread.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("等待超时（${timeoutMs}ms）：$what")
    }

    /** 轮询直到 [producer] 返回非空；超时抛 AssertionError。 */
    private fun <T : Any> awaitUntilValue(
        what: String,
        timeoutMs: Long = 10_000L,
        producer: () -> T?,
    ): T {
        var value: T? = null
        awaitUntil(what, timeoutMs) {
            value = producer()
            value != null
        }
        @Suppress("UNCHECKED_CAST")
        return value as T
    }

    private companion object {
        /** 与 `DesktopPlayUrlTest` 同一个歌单，已被验证可稳定取到歌曲。 */
        const val PLAYLIST_ID = "927216081"
        const val POLL_INTERVAL_MS = 25L
    }
}
