package top.cyixlq.cymusic.desktop.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import org.junit.After
import org.junit.Before
import org.junit.Test
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.desktop.cache.MediaCacheKey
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 每个用例一份独立的内存偏好存储。
 *
 * 曾经是一个全局 `object`：所有用例共用一份快照。现在宿主在 `init` 里会
 * `restoreFromSnapshot()`，共用存储会让上一个用例留下的队列恢复进下一个用例，
 * 「点一首歌」变成「插到恢复出来的队列里」——断言随执行顺序漂移。
 */
private fun memoryStore(): StringStore = object : StringStore {
    private val m = HashMap<String, String>()
    override fun getString(key: String): String? = m[key]
    override fun putString(key: String, value: String) { m[key] = value }
}

/**
 * 记录式假引擎：只关心「编排层到底给引擎下达了什么」，不做真实播放。
 *
 * 与 `PlaybackCoordinatorTest` 里的假引擎目的不同——那个测编排层语义，
 * 这个测「Host 把懒解析回调接进了引擎、且入队时不解析」。
 *
 * 它**模拟** [VlcPlayerEngine] 的懒解析：`cymusic://` 条目在后台线程上调用 Host 注入的
 * [resolveUrl]，`file://` 等其它地址原样当作可播放地址。这样既能断言「入队瞬时完成」，
 * 又能断言「解析结果最终交到了引擎」。
 */
private class RecordingEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    private var playing = false
    private var mode = PlayerEngine.Mode.SEQUENTIAL

    /** Host 注入的懒解析回调（生产环境里是 `DesktopPlaybackHost.resolveItemUrl`）。 */
    var resolveUrl: ((PlayerEngine.Item) -> String)? = null

    /** 每次入队时收到的 uri 原样记录；懒解析下这里应是 `cymusic://` / `file://`。 */
    val setQueueUris = CopyOnWriteArrayList<List<String>>()
    val titlesQueued = CopyOnWriteArrayList<List<String>>()

    /** 懒解析的结果；只记录「引擎认为可以直接播的地址」。 */
    val resolvedUris = CopyOnWriteArrayList<String>()

    var listener: PlayerEngine.Listener? = null
        private set

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(
        items: List<PlayerEngine.Item>,
        startIndex: Int,
        playWhenReady: Boolean,
        startPositionMs: Long,
    ) {
        setQueueUris += items.map { it.uri }
        titlesQueued += items.map { it.title }
        this.items.clear()
        this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        playing = playWhenReady
        listener?.onTrackChanged(index)
        listener?.onSnapshot(snapshot())
        resolveCurrentAsync()
    }

    /**
     * 模拟引擎的异步解析：后台线程调用 Host 的回调，把结果记下来。
     *
     * **两种地址都要回调 `onTrackChanged`**：真实 `VlcPlayerEngine.playCurrent`
     * 无论同步路径（本地 `file://`、直接可用的地址）还是异步路径，都会
     * `post { listener?.onTrackChanged(...) }`。替身只对 `cymusic://` 回调，
     * 会让「本地文件切歌」这条链在测试里永不触发切歌观察者——缓存保护、
     * 歌词加载这类依赖观察者的逻辑就会静默失效，而测试却「通过」。
     */
    private fun resolveCurrentAsync() {
        val item = items.getOrNull(index) ?: return
        val resolve = resolveUrl
        if (!item.uri.startsWith("cymusic://") || resolve == null) {
            // 非 cymusic:// 的地址（含本地文件）原样就是播放地址，不经过解析。
            resolvedUris += item.uri
            // 与真实引擎一致：同步路径也要报切歌（引擎在主线程 post，这里直接调）。
            listener?.onTrackChanged(index)
            listener?.onSnapshot(snapshot())
            return
        }
        Thread {
            val url = runCatching { resolve(item) }.getOrNull().orEmpty()
            resolvedUris += url
            if (url.isBlank()) return@Thread
            listener?.onTrackChanged(index)
            listener?.onSnapshot(snapshot())
        }.apply { isDaemon = true }.start()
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
    override fun skipToIndex(index: Int) {
        this.index = index
        resolveCurrentAsync()
    }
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

/**
 * 把假引擎接成 `engineProvider`：宿主会把真正的懒解析回调传进来，假引擎存下来备用。
 *
 * 不接这一步的话假引擎的 `resolveUrl` 是 null，「按需解析」那半条链就测不到。
 */
private fun providerFor(engine: RecordingEngine): ((PlayerEngine.Item) -> String) -> PlayerEngine =
    { resolve -> engine.apply { resolveUrl = resolve } }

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

/** 已下载到本地的一首歌：`localUri` 非空，`buildItem` 会把它直接写进 `item.uri`。 */
private val LocalSong = TestSong.copy(id = "loc-1", localUri = "file:///C:/Music/loc-1.flac")

/**
 * `DesktopPlaybackHost` 的编排链路测试（懒解析版）。
 *
 * 覆盖：
 * 1. 构造 host 不崩（[hostConstructsAndCleansUp]）；
 * 2. 入队是瞬时且**不解析**的，解析推迟到引擎要播这一首时（[playSongEnqueuesLazilyAndResolvesOnDemand]）；
 * 3. 解析失败 → `state.errorMessage` 有值（[resolveFailureSurfacesError]）；
 * 4. 本地文件根本不会被解析（[localSongSkipsResolution]）；
 * 5. 100 首歌单入队不解析任何一首（[playSongsEnqueuesWithoutResolving]）。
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
            engineProvider = { _ -> RecordingEngine() },
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(memoryStore()),
        )
        // 构造时不解析任何地址：那是引擎要播某一首时才发生的事。
        assert(source.calls.get() == 0) { "构造 host 不应触发地址解析，实际 ${source.calls.get()} 次" }
        assert(host.coordinator.state.value.currentPlayInfo == null) { "新 host 不应有当前曲目" }

        // shutdown 之后重复调用安全。
        host.shutdown()
        host.shutdown()
    }

    /**
     * 2. 点歌是瞬时的（入队只写 `cymusic://`），解析在引擎要播时异步发生，
     *    结果最终是真实地址。
     */
    @Test
    fun playSongEnqueuesLazilyAndResolvesOnDemand() = runBlocking {
        val resolvedUrl = "https://cdn.example.com/song-228908.flac"
        val engine = RecordingEngine()
        val source = StubSource(PlayUrlResult.Success(resolvedUrl))
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = providerFor(engine),
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(memoryStore()),
        )
        try {
            host.playSong(TestSong)
            // 等**状态**而不是等引擎记录：`setQueue` 之后编排层才 `syncQueueState`，
            // 只等引擎记录会在两者之间插队，读到还没填好的 currentPlayInfo（曾因此偶发红）。
            awaitUntil("当前曲目变成刚点的这首") {
                host.coordinator.state.value.currentPlayInfo?.song?.id == TestSong.id
            }

            // 入队时写进去的必须是自定义协议，不能是解析结果——那正是「懒」的含义。
            assert(engine.setQueueUris.single() == listOf("cymusic://kw/228908?q=flac")) {
                "入队应只写 cymusic:// 协议地址，实际 ${engine.setQueueUris.single()}"
            }
            assert(engine.titlesQueued.single() == listOf(TestSong.name)) { "队列元数据应为曲名" }

            // 解析由引擎按需触发，结果必须是真实地址。
            val resolved = awaitUntilValue("引擎拿到解析结果") {
                engine.resolvedUris.firstOrNull()
            }
            assert(resolved == resolvedUrl) { "引擎最终应拿到真实地址，实际 $resolved" }
            assert(source.calls.get() == 1) { "应解析一次地址，实际 ${source.calls.get()} 次" }
            // 音质按「这首歌声明可用的最高档」选——FLAC 在前，不该用默认的 320k。
            assert(source.lastQuality.get() == Quality.FLAC.id) {
                "应优先用声明可用的最高音质 flac，实际 ${source.lastQuality.get()}"
            }

            // 播放栏读的就是这条状态。
            assert(host.coordinator.state.value.errorMessage == null) {
                "成功路径不应有错误文案，实际 ${host.coordinator.state.value.errorMessage}"
            }
        } finally {
            host.shutdown()
        }
    }

    /**
     * 3. 解析失败：把原因写进 `state.errorMessage`，并返回空地址。
     *    引擎对空地址**不再自己报错**（见 `VlcPlayerEngine.playCurrent`：空串会被
     *    libVLC 当成当前工作目录去播放），失败文案完全由解析侧这一条承担。
     */
    @Test
    fun resolveFailureSurfacesError() = runBlocking {
        val engine = RecordingEngine()
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = providerFor(engine),
            playUrlSource = StubSource(PlayUrlResult.Failed("block ip")),
            snapshots = PlaybackSnapshotStore(memoryStore()),
        )
        try {
            host.playSong(TestSong)

            val message = awaitUntilValue("错误文案出现在状态里") {
                host.coordinator.state.value.errorMessage
            }
            assert(message.contains(TestSong.name)) { "错误文案应带上曲名便于定位，实际：$message" }
            assert(message.contains("block ip")) { "应保留解析器给出的原因，实际：$message" }
            val resolved = awaitUntilValue("引擎拿到（空的）解析结果") {
                engine.resolvedUris.firstOrNull()
            }
            assert(resolved.isEmpty()) { "解析失败时应返回空地址（引擎会跳过它、不交给 libVLC），实际 '$resolved'" }
        } finally {
            host.shutdown()
        }
    }

    /** 超时同样归类为失败，且文案要区分「超时」与「被拒」，否则用户无法判断是不是网络问题。 */
    @Test
    fun resolveTimeoutSurfacesDistinctError() = runBlocking {
        // 必须用 providerFor 把懒解析回调接上：否则假引擎根本不知道怎么解析，
        // 也就永远走不到 Host 的失败分支，这条用例会白等 10 秒后超时。
        val engine = RecordingEngine()
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = providerFor(engine),
            playUrlSource = StubSource(PlayUrlResult.Timeout),
            snapshots = PlaybackSnapshotStore(memoryStore()),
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
     * 4. 已下载的本地歌（`localUri` 非空）：条目里就是 `file://`，解析器**一次都不该被调**。
     *
     * 这条钉住懒解析最容易犯的错：把「uri 是否为空」当解析判据会把本地歌也送去解析，
     * 解析出一个空地址，表现为「本地歌全放不出来」。
     */
    @Test
    fun localSongSkipsResolution() = runBlocking {
        val engine = RecordingEngine()
        val source = StubSource(PlayUrlResult.Success("https://cdn.example.com/should-not-happen.flac"))
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = providerFor(engine),
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(memoryStore()),
        )
        try {
            host.playSong(LocalSong)
            val resolved = awaitUntilValue("引擎拿到本地地址") {
                engine.resolvedUris.firstOrNull()
            }
            assert(resolved == "file:///C:/Music/loc-1.flac") { "本地地址应原样交给引擎，实际 $resolved" }
            assert(source.calls.get() == 0) { "本地文件不该走解析，实际 ${source.calls.get()} 次" }
            assert(host.coordinator.state.value.errorMessage == null) {
                "本地歌播放不应产生错误文案，实际 ${host.coordinator.state.value.errorMessage}"
            }
        } finally {
            host.shutdown()
        }
    }

    /**
     * 5. 100 首的歌单：`playSongs` 返回时队列已经建好，且**整队只解析要播的那一首**。
     *
     * 这条是懒解析的核心验收（spec §5.7）：「100 首点全部播放 1 秒内起播」。
     * 旧实现在这里会串行解析 100 次。
     */
    @Test
    fun playSongsEnqueuesWithoutResolving() = runBlocking {
        val songs = (1..100).map { i -> TestSong.copy(id = "song-$i", name = "曲目 $i") }
        val engine = RecordingEngine()
        val source = StubSource(PlayUrlResult.Success("https://cdn.example.com/x.flac"))
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = providerFor(engine),
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(memoryStore()),
        )
        try {
            val startedAt = System.nanoTime()
            host.playSongs(songs)
            val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

            assert(engine.setQueueUris.single().size == 100) {
                "应一次入队 100 首，实际 ${engine.setQueueUris.single().size}"
            }
            assert(elapsedMs < 1_000) { "入队 100 首应是瞬时的（不解析），实际 ${elapsedMs}ms" }
            assert(engine.setQueueUris.single().all { it.startsWith("cymusic://") }) {
                "入队时每一项都应是 cymusic:// 协议地址，实际 ${engine.setQueueUris.single().take(3)}"
            }
            // 只解析当前那一首；解析器按需触发，不会因为队列有 100 首就跑 100 次。
            awaitUntil("当前那一首解析完成") { engine.resolvedUris.isNotEmpty() }
            Thread.sleep(300)
            assert(source.calls.get() == 1) {
                "只该解析正在播的那一首，实际 ${source.calls.get()} 次"
            }
        } finally {
            host.shutdown()
        }
    }

    /**
     * 6. 启动时恢复上次的队列与进度：`restoreFromSnapshot()` + `syncFromEngine()` 接通了。
     *
     * 懒解析之前桌面端**完全不做恢复**（恢复 100 首要解析 100 次）。现在恢复只是构造
     * `cymusic://` 条目，代价与入队一样低。这里断言三件事：
     * - 队列被恢复、当前下标落到快照里那一首；
     * - 状态流（`currentPlayInfo`）已经同步过一次，UI 不是空的；
     * - 恢复完成后**只解析恢复出来的那一首**，而不是整队。
     */
    @Test
    fun restoresSnapshotOnStartupAndResolvesOnlyCurrent() = runBlocking {
        val store = memoryStore()
        // 先写一份两首歌的快照：当前在第 2 首、停在 42 秒。
        PlaybackSnapshotStore(store).write(
            top.cyixlq.cymusic.playback.PlaybackSnapshot(
                songs = listOf(
                    top.cyixlq.cymusic.playback.PersistedSong(
                        platform = Platform.KW.id, id = "a1", quality = Quality.K320.id,
                        name = "旧曲目 1", artist = "旧歌手",
                    ),
                    top.cyixlq.cymusic.playback.PersistedSong(
                        platform = Platform.KW.id, id = "a2", quality = Quality.K320.id,
                        name = "旧曲目 2", artist = "旧歌手",
                    ),
                ),
                currentIndex = 1,
                position = 42_000L,
            ),
        )

        val engine = RecordingEngine()
        val source = StubSource(PlayUrlResult.Success("https://cdn.example.com/a2.flac"))
        val host = DesktopPlaybackHost(
            sourceHost = DesktopSourcePlatform(),
            scope = scope,
            engineProvider = providerFor(engine),
            playUrlSource = source,
            snapshots = PlaybackSnapshotStore(store),
        )
        try {
            awaitUntil("队列被恢复") { host.coordinator.queueState.value.playlist.size == 2 }
            // 状态流也同步过一次：UI 的首帧就该显示恢复出来的曲目。
            val current = awaitUntilValue("当前曲目已同步") {
                host.coordinator.state.value.currentPlayInfo
            }
            assert(current.song.id == "a2") { "应恢复到第 2 首，实际 ${current.song.id}" }

            // 只解析恢复出来的那一首；队列里另外那首不会被解析。
            awaitUntil("当前那一首解析完成") { engine.resolvedUris.isNotEmpty() }
            Thread.sleep(300)
            assert(source.calls.get() == 1) {
                "恢复后只该解析当前那一首，实际 ${source.calls.get()} 次"
            }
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
            val repo = PlatformRepository(cache = ListCache(memoryStore()))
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
            engineProvider = providerFor(engine),
            // 用真实 SourceEngine：这条用例要验证的正是「插件 → 真实 CDN 地址」这一段。
            playUrlSource = SourceEngine(sourceHost),
            snapshots = PlaybackSnapshotStore(memoryStore()),
        )
        try {
            host.playSong(song)
            val resolved = runCatching {
                awaitUntilValue("引擎收到真实地址", timeoutMs = 40_000L) {
                    engine.resolvedUris.firstOrNull()?.takeIf { it.startsWith("http") }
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

    /**
     * 7. 缓存开启时，解析结果被改写成回环代理地址；关闭时原样交给引擎。
     *
     * 两条断言合起来钉住「开关语义」：代理必须**只**在用户开了缓存时介入。
     * 代理本身不在这里测（见 `DesktopMediaCacheTest`），这里只验接线。
     */
    @Test
    fun proxiesResolvedUrlOnlyWhenCacheEnabled() = runBlocking {
        val realUrl = "https://cdn.example.com/song-228908.flac"
        val cacheDir = java.nio.file.Files.createTempDirectory("cymusic-cache").toFile()
        try {
            top.cyixlq.cymusic.desktop.cache.DesktopMediaCache(cacheDir = cacheDir).use { cache ->
                assert(cache.baseUrl != null) { "测试环境下代理应能绑上随机端口" }

                val enabledEngine = RecordingEngine()
                val enabledHost = DesktopPlaybackHost(
                    sourceHost = DesktopSourcePlatform(),
                    scope = scope,
                    engineProvider = providerFor(enabledEngine),
                    playUrlSource = StubSource(PlayUrlResult.Success(realUrl)),
                    snapshots = PlaybackSnapshotStore(memoryStore()),
                    mediaCache = cache,
                    cacheEnabledProvider = { true },
                )
                try {
                    enabledHost.playSong(TestSong)
                    val proxied = awaitUntilValue("引擎拿到代理地址") {
                        enabledEngine.resolvedUris.firstOrNull()
                    }
                    assert(proxied.startsWith("http://127.0.0.1:")) {
                        "缓存开启时应交给回环代理，实际 $proxied"
                    }
                    // 地址里只有 hash，绝不能出现真实 CDN 地址（避免日志 / 曝光）。
                    assert(!proxied.contains("cdn.example.com")) { "代理地址不该暴露真实地址，实际 $proxied" }
                    assert(proxied.endsWith("/media/" + top.cyixlq.cymusic.desktop.cache.MediaCacheKey.fileName(
                        top.cyixlq.cymusic.desktop.cache.MediaCacheKey.of(
                            TestSong.platform.id, TestSong.id, Quality.FLAC.id,
                        ),
                    ))) {
                        "地址里的键应是 平台:ID:音质 的 sha1，实际 $proxied"
                    }
                } finally {
                    enabledHost.shutdown()
                }

                val disabledEngine = RecordingEngine()
                val disabledHost = DesktopPlaybackHost(
                    sourceHost = DesktopSourcePlatform(),
                    scope = scope,
                    engineProvider = providerFor(disabledEngine),
                    playUrlSource = StubSource(PlayUrlResult.Success(realUrl)),
                    snapshots = PlaybackSnapshotStore(memoryStore()),
                    mediaCache = cache,
                    cacheEnabledProvider = { false },
                )
                try {
                    disabledHost.playSong(TestSong)
                    val direct = awaitUntilValue("引擎拿到真实地址") {
                        disabledEngine.resolvedUris.firstOrNull()
                    }
                    assert(direct == realUrl) { "缓存关闭时应原样使用真实地址，实际 $direct" }
                } finally {
                    disabledHost.shutdown()
                }
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    /**
     * 7b. **断网也能播缓存过的歌**：盘上有整首时，解析器一次都不该被调用。
     *
     * 回归的是「缓存看起来生效、断网却放不出来」这个 bug。旧实现先 `resolve()` 再
     * `proxyUrlOr()`，解析要联网、失败就返回空串，于是缓存**从头到尾没被问过**。
     * Android 的 `CacheDataSource` 在数据源层介入，天然是「先缓存后解析」，桌面端
     * 的代理必须显式把这个顺序补上。
     *
     * 断言三点：引擎拿到回环地址、解析器 0 次调用、没有错误文案。
     */
    @Test
    fun cachedSongPlaysWhenResolutionFails() = runBlocking {
        val cacheDir = java.nio.file.Files.createTempDirectory("cymusic-cache").toFile()
        // 预置整首字节，模拟「上次联网时缓存过」。
        val cacheKey = MediaCacheKey.of(TestSong.platform.id, TestSong.id, Quality.FLAC.id)
        File(cacheDir, MediaCacheKey.fileName(cacheKey)).writeBytes(ByteArray(4096) { it.toByte() })
        try {
            top.cyixlq.cymusic.desktop.cache.DesktopMediaCache(cacheDir = cacheDir).use { cache ->
                val engine = RecordingEngine()
                // 断网：解析一律失败。缓存命中时这个解析器根本不该被调用。
                val source = StubSource(PlayUrlResult.Failed("network unreachable"))
                val host = DesktopPlaybackHost(
                    sourceHost = DesktopSourcePlatform(),
                    scope = scope,
                    engineProvider = providerFor(engine),
                    playUrlSource = source,
                    snapshots = PlaybackSnapshotStore(memoryStore()),
                    mediaCache = cache,
                    cacheEnabledProvider = { true },
                )
                try {
                    host.playSong(TestSong)
                    val resolved = awaitUntilValue("引擎拿到缓存代理地址") {
                        engine.resolvedUris.firstOrNull()
                    }
                    assert(resolved.startsWith("http://127.0.0.1:")) {
                        "缓存命中时应直接交给回环代理，实际 $resolved"
                    }
                    assert(source.calls.get() == 0) {
                        "缓存命中时不该联网解析，实际被调用 ${source.calls.get()} 次"
                    }
                    assert(host.coordinator.state.value.errorMessage == null) {
                        "离线命中不应产生错误文案，实际 ${host.coordinator.state.value.errorMessage}"
                    }
                } finally {
                    host.shutdown()
                }
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    /**
     * 7c. 缓存里没有这一首时，仍走正常解析——不能因为加了缓存查询就吞掉解析路径。
     *
     * 与 7b 配对：两条合起来才说明「缓存优先」而非「缓存替代」。
     */
    @Test
    fun cacheMissStillResolvesNormally() = runBlocking {
        val cacheDir = java.nio.file.Files.createTempDirectory("cymusic-cache").toFile()
        val realUrl = "https://cdn.example.com/song-228908.flac"
        try {
            top.cyixlq.cymusic.desktop.cache.DesktopMediaCache(cacheDir = cacheDir).use { cache ->
                val engine = RecordingEngine()
                val source = StubSource(PlayUrlResult.Success(realUrl))
                val host = DesktopPlaybackHost(
                    sourceHost = DesktopSourcePlatform(),
                    scope = scope,
                    engineProvider = providerFor(engine),
                    playUrlSource = source,
                    snapshots = PlaybackSnapshotStore(memoryStore()),
                    mediaCache = cache,
                    cacheEnabledProvider = { true },
                )
                try {
                    host.playSong(TestSong)
                    val resolved = awaitUntilValue("引擎拿到代理地址") {
                        engine.resolvedUris.firstOrNull()
                    }
                    assert(source.calls.get() == 1) {
                        "缓存未命中时应该解析一次，实际 ${source.calls.get()} 次"
                    }
                    assert(resolved.startsWith("http://127.0.0.1:")) {
                        "解析成功后仍应改写成代理地址（由它负责落盘），实际 $resolved"
                    }
                } finally {
                    host.shutdown()
                }
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    /**
     * 8. 切歌观察者把当前播放的缓存键交给淘汰器：调低上限后，正在播的那一首不被删。
     *
     * 缓存文件由测试直接按 sha1 命名预置（`DesktopMediaCache` 启动时会扫盘收录），
     * 不需要真的回源——这条用例测的是「谁被保护」，不是「字节怎么来」。
     */
    @Test
    fun currentTrackSurvivesEviction() = runBlocking {
        val cacheDir = java.nio.file.Files.createTempDirectory("cymusic-cache").toFile()
        val songA = TestSong.copy(id = "evict-a")
        val songB = TestSong.copy(id = "evict-b")
        // 两首大小相同（100 字节），上限设成 150 → 只装得下一首。
        fun hashOf(song: Song) = top.cyixlq.cymusic.desktop.cache.MediaCacheKey.fileName(
            top.cyixlq.cymusic.desktop.cache.MediaCacheKey.of(
                song.platform.id, song.id, Quality.FLAC.id,
            ),
        )
        val fileA = File(cacheDir, hashOf(songA)).apply {
            writeBytes(ByteArray(100))
            // 明确拉开先后：A 更旧，按 LRU 该先出局。
            setLastModified(1_000_000L)
        }
        val fileB = File(cacheDir, hashOf(songB)).apply {
            writeBytes(ByteArray(100))
            setLastModified(2_000_000L)
        }
        try {
            top.cyixlq.cymusic.desktop.cache.DesktopMediaCache(cacheDir = cacheDir).use { cache ->
                assert(cache.sizeBytes() == 200L) { "启动时应收录预置的两首，实际 ${cache.sizeBytes()}" }

                val engine = RecordingEngine()
                val host = DesktopPlaybackHost(
                    sourceHost = DesktopSourcePlatform(),
                    scope = scope,
                    engineProvider = providerFor(engine),
                    // 每首歌解析出的地址不同，方便看出「当前到底是谁」。
                    playUrlSource = object : PlayUrlSource {
                        override fun resolve(
                            platform: String,
                            quality: String,
                            musicInfo: JSONObject,
                            timeoutMillis: Long,
                        ): PlayUrlResult = PlayUrlResult.Success("https://cdn.example.com/${musicInfo.optString("id")}.flac")
                    },
                    snapshots = PlaybackSnapshotStore(memoryStore()),
                    mediaCache = cache,
                    cacheEnabledProvider = { true },
                )
                try {
                    host.playSong(songA)
                    awaitUntil("A 成为当前曲目") {
                        host.coordinator.state.value.currentPlayInfo?.song?.id == songA.id
                    }
                    host.playSong(songB)
                    awaitUntil("B 成为当前曲目") {
                        host.coordinator.state.value.currentPlayInfo?.song?.id == songB.id
                    }
                    // 先把「当前曲目 = B」这件事等实：保护键由切歌观察者写入，
                    // 观察者是异步 post 过来的，不能假设它与 currentPlayInfo 同帧生效。
                    awaitUntil("B 成为受保护的当前缓存键") {
                        // `protectedKeyForTest()` 给的是 sha1 文件名，与 `fileName()` 对齐比较。
                        cache.protectedKeyForTest() == MediaCacheKey.fileName(
                            MediaCacheKey.of(songB.platform.id, songB.id, Quality.FLAC.id),
                        )
                    }

                    cache.applyLimit(150L)

                    // 前置条件：B 必须以**登记在缓存里**的形式存在，否则这条断言什么都证明不了
                    // （B 从未落盘时「B 没被删」恒真）。
                    assert(
                        cache.containsKeyForTest(
                            MediaCacheKey.of(songB.platform.id, songB.id, Quality.FLAC.id),
                        ),
                    ) { "前置条件不成立：B 没有登记进缓存，" +
                        "「未被淘汰」的断言此时没有意义，实际登记=${cache.registeredKeysForTest()}" }
                    assert(fileB.isFile) { "正在播放的 B 不该被淘汰" }
                    assert(!fileA.exists()) { "更旧的 A 应被淘汰" }
                } finally {
                    host.shutdown()
                }
            }
        } finally {
            cacheDir.deleteRecursively()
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
