package top.cyixlq.cymusic.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.PlayMode
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 假引擎：在内存里模拟队列语义，并记录编排层下达的每一次操作。
 *
 * 队列行为对齐 Media3：`remove` 当前项时后一项补到当前下标（移除最后一项则退到新的末项），
 * `remove` 当前项之前的下标时当前下标前移——编排层的断言依赖这条。
 *
 * `listener` 由测试触发，用来模拟「引擎切歌了」这个外部事件。
 */
private class CoordinatorFakeEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    private var playing = false
    private var mode = PlayerEngine.Mode.SEQUENTIAL
    private var positionMs = 0L

    /** 按调用顺序记录操作名，用于断言「调了哪个、按什么顺序、调了几次」。 */
    val calls = mutableListOf<String>()

    /** `setQueue` 的入参记录：(条目数, startIndex, playWhenReady)。 */
    val setQueueCalls = mutableListOf<Triple<Int, Int, Boolean>>()

    /** `setQueue` 收到的起始位置。起始位置必须走这个参数，不能事后补 `seekTo`。 */
    val setQueueStartPositions = mutableListOf<Long>()

    /** `setMode` 依次收到的模式。 */
    val modesApplied = mutableListOf<PlayerEngine.Mode>()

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
        calls += "setQueue"
        setQueueCalls += Triple(items.size, startIndex, playWhenReady)
        setQueueStartPositions += startPositionMs
        this.items.clear()
        this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        playing = playWhenReady
        positionMs = startPositionMs.coerceAtLeast(0L)
    }

    override fun replaceItem(index: Int, item: PlayerEngine.Item) {
        calls += "replaceItem($index)"
        if (index in items.indices) items[index] = item
    }

    override fun append(items: List<PlayerEngine.Item>) {
        calls += "append(${items.size})"
        this.items.addAll(items)
    }

    override fun insertAfter(index: Int, item: PlayerEngine.Item) {
        calls += "insertAfter($index)"
        this.items.add((index + 1).coerceIn(0, this.items.size), item)
    }

    override fun remove(index: Int) {
        calls += "remove($index)"
        if (index !in items.indices) return
        items.removeAt(index)
        if (index < this.index) this.index--
        if (this.index >= items.size) this.index = items.size - 1
    }

    override fun clear() {
        calls += "clear"
        items.clear()
        index = -1
    }

    override fun togglePlayPause() {
        calls += "togglePlayPause"
        playing = !playing
    }

    override fun play() {
        calls += "play"
        playing = true
    }

    override fun pause() {
        calls += "pause"
        playing = false
    }

    override fun seekTo(positionMs: Long) {
        calls += "seekTo($positionMs)"
        this.positionMs = positionMs
    }

    override fun skipToNext(): Boolean = false

    override fun skipToPrevious(): Boolean = false

    override fun skipToIndex(index: Int) {
        calls += "skipToIndex($index)"
        skipAndNotify(index)
    }

    override fun setMode(mode: PlayerEngine.Mode) {
        calls += "setMode(${mode.name})"
        this.mode = mode
        modesApplied += mode
    }

    /** 置 false 后模拟「引擎报不出模式」（`Snapshot.mode == null`）。 */
    var modeReadable = true

    /** 模拟引擎失去模式上报能力；见 [syncFromEngineKeepsKnownPlayModeWhenEngineCannotReport]。 */
    fun hideMode() {
        modeReadable = false
    }

    override fun snapshot() = PlayerEngine.Snapshot(
        isPlaying = playing,
        positionMs = positionMs,
        durationMs = 0L,
        // 与两端适配器一致：模式随每次快照上报；`modeReadable = false` 时模拟引擎报不出。
        mode = if (modeReadable) mode else null,
    )

    override fun itemCount(): Int = items.size

    override fun currentIndex(): Int = index

    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)

    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)

    override fun playWhenReady(): Boolean = playing

    override fun release() {}

    /** 只在测试组装阶段用：直接摆好队列与播放位置，不经过编排层、不记 calls。 */
    fun seed(items: List<PlayerEngine.Item>, startIndex: Int) {
        this.items.clear()
        this.items.addAll(items)
        index = startIndex
    }

    fun setPosition(ms: Long) {
        positionMs = ms
        playing = true
    }

    /**
     * 模拟引擎主动上报一次快照（播放/暂停、进度）。
     *
     * 与 [setPosition] 的区别：这里会**触发** `onSnapshot` 回调，过一遍编排层的
     * [PlaybackCoordinator.applySnapshot]；`setPosition` 只改字段，用来模拟
     * 「位置在后台前进但还没回调」的间隙。
     */
    fun emitSnapshot(isPlaying: Boolean, positionMs: Long = 0L) {
        playing = isPlaying
        this.positionMs = positionMs
        listener?.onSnapshot(snapshot())
    }

    /**
     * 模拟「模式被外部改掉」：直接改字段并触发一次快照回调，不经过 `setMode`。
     *
     * 对应 Android 13+ 系统媒体控件 / Android Auto / AVRCP 改 repeatMode 与 shuffle
     * 的情形——那些路径拿不到编排层的 `setMode` 调用，只会在引擎上体现为一次状态变化。
     */
    fun externallyChangeMode(newMode: PlayerEngine.Mode) {
        mode = newMode
        listener?.onSnapshot(snapshot())
    }

    /** 切到 [index] 并触发 `onTrackChanged`，模拟引擎侧的换曲。 */
    fun skipAndNotify(index: Int) {
        this.index = index
        listener?.onTrackChanged(index)
    }
}

/**
 * 带完整业务 extras 的条目：编排层要从 extras 反解 `Song` 才能把它报给观察者
 * 或换音质重试。裸 key 的条目能过大部分队列测试，但过不了「反解」这条路径。
 */
private fun decodableItem(
    key: String,
    songId: String,
    quality: Quality = Quality.K320,
) = PlayerEngine.Item(
    key = key,
    uri = "http://x/$songId",
    title = "歌$songId",
    artist = "歌手",
    album = null,
    cover = null,
    extras = coordinatorSong(id = songId).toExtras(quality),
)

private fun coordinatorItem(key: String) = PlayerEngine.Item(
    key = key,
    uri = "http://x/$key",
    title = key,
    artist = "",
    album = null,
    cover = null,
)

private fun coordinatorSong(
    platform: Platform = Platform.KW,
    id: String = "1",
    localUri: String? = null,
) = Song(
    platform = platform,
    id = id,
    name = "歌$id",
    artist = "歌手",
    album = null,
    duration = 200_000L,
    cover = null,
    availableQualities = listOf(Quality.K320),
    extra = emptyMap(),
    localUri = localUri,
)

/** 带全部可填字段的歌曲，用于往返测试（字段少一个就测不出丢字段）。 */
private fun richSong() = Song(
    platform = Platform.KG,
    id = "abc123",
    name = "晴天",
    artist = "周杰伦",
    album = "叶惠美",
    duration = 269_000L,
    cover = "https://img.example/cover.jpg",
    availableQualities = listOf(Quality.FLAC, Quality.K320, Quality.K128),
    extra = mapOf("hash" to "H4SH", "albumId" to "42"),
    localUri = "content://media/external/audio/media/7",
)

/** 假切口：记录调用次数，按 URI 返回预置歌词。 */
private class FakeLyricReader(private val lyrics: Map<String, String>) : LocalLyricReader {
    val calls = mutableListOf<String>()
    override fun read(localUri: String): String? {
        calls += localUri
        return lyrics[localUri]
    }
}

/** 内存版偏好存储，供快照读写使用。 */
private class MemoryStringStore : StringStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) {
        map[key] = value
    }

    fun raw(key: String = PlaybackSnapshotStore.DEFAULT_KEY): String? = map[key]
}

/** 计数型存储：断言「写了几次盘」。快照写盘收紧后，写盘次数本身就是被锁定的行为。 */
private class CountingStringStore : StringStore {
    private val map = HashMap<String, String>()
    var writes = 0
        private set

    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) {
        writes++
        map[key] = value
    }
}

/**
 * PlaybackCoordinator 第一期（状态流 + 歌词）的行为。
 *
 * 覆盖两条最容易回归的语义：
 * 1. 歌词只对**当前播放曲目**生效（异步到达时也要对上 key，不能串台）；
 * 2. 本地歌词必须经 [LocalLyricReader] 切口读取，shared 里不再有 ContentResolver。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackCoordinatorTest {

    private fun coordinator(
        engine: PlayerEngine,
        reader: LocalLyricReader = FakeLyricReader(emptyMap()),
        scope: TestScope,
        snapshots: PlaybackSnapshotStore = PlaybackSnapshotStore(MemoryStringStore()),
        /** 歌曲 → 播放地址。返回空串表示「解析失败」，用于覆盖空地址分支。 */
        playUri: (Song, Quality) -> String = ::defaultPlayUri,
    ) = PlaybackCoordinator(
        engine = engine,
        localLyricReader = reader,
        snapshots = snapshots,
        scope = scope,
        ioDispatcher = StandardTestDispatcher(scope.testScheduler),
        qualityProvider = { Quality.K320 },
        playUri = playUri,
    )

    @Test
    fun addLrcUpdatesCurrentLrcWhenKeyMatchesCurrentItem() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(coordinatorItem("kw:1"), coordinatorItem("kw:2")), 0)
        }
        val coordinator = coordinator(engine, scope = this)

        coordinator.addLrc("kw:1", "[00:01.00]第一句")
        advanceUntilIdle()

        assertEquals("[00:01.00]第一句", coordinator.state.value.currentLrc)
    }

    /**
     * 真实引擎的 `Item.key` 是 `平台:ID:音质`，而歌词按 `平台:ID` 缓存。
     *
     * 这两者不归一化就永远匹配不上——歌词会静默地一直显示不出来。
     * 单测里的裸 key（`kw:1`）覆盖不到这条，必须显式断言。
     */
    @Test
    fun matchesSongKeyAgainstQualitySuffixedItemKey() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(coordinatorItem("kw:1:320k")), 0)
        }
        val coordinator = coordinator(engine, scope = this)

        coordinator.addLrc("kw:1", "[00:01.00]带音质的 key")
        advanceUntilIdle()

        assertEquals("[00:01.00]带音质的 key", coordinator.state.value.currentLrc)
    }

    @Test
    fun addLrcForOtherSongOnlyCaches() = runTest {
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this)

        coordinator.addLrc("kw:2", "[00:01.00]别人的歌词")
        advanceUntilIdle()

        assertEquals("", coordinator.state.value.currentLrc, "非当前曲目的歌词不能显示")
    }

    @Test
    fun cachedLrcIsPickedUpOnTrackChange() = runTest {
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("kw:1"), coordinatorItem("kw:2")), 0) }
        val coordinator = coordinator(engine, scope = this)

        // 先缓存第二首的歌词（例如从播放页预取），此时它还不是当前曲目。
        coordinator.addLrc("kw:2", "[00:02.00]第二首")
        advanceUntilIdle()
        assertEquals("", coordinator.state.value.currentLrc)

        engine.skipAndNotify(1)

        assertEquals("[00:02.00]第二首", coordinator.state.value.currentLrc)
    }

    @Test
    fun trackChangeWithoutCachedLrcClearsPreviousLrc() = runTest {
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("kw:1"), coordinatorItem("kw:2")), 0) }
        val coordinator = coordinator(engine, scope = this)
        coordinator.addLrc("kw:1", "[00:01.00]第一首")
        advanceUntilIdle()
        assertEquals("[00:01.00]第一首", coordinator.state.value.currentLrc)

        engine.skipAndNotify(1)

        // 换到没歌词的歌时必须清空，否则旧歌词会与新音频对不上。
        assertEquals("", coordinator.state.value.currentLrc)
    }

    @Test
    fun ensureLyricLoadedReadsLocalFileThroughContract() = runTest {
        val uri = "file:///music/a.flac"
        val reader = FakeLyricReader(mapOf(uri to "[00:01.00]本地歌词"))
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("local:1")), 0) }
        val coordinator = coordinator(engine, reader, this)

        coordinator.ensureLyricLoaded(coordinatorSong(Platform.LOCAL, "1", localUri = uri))
        advanceUntilIdle()

        assertEquals(listOf(uri), reader.calls)
        assertEquals("[00:01.00]本地歌词", coordinator.state.value.currentLrc)
    }

    @Test
    fun ensureLyricLoadedSkipsAlreadyLoadedSong() = runTest {
        val uri = "file:///music/a.flac"
        val reader = FakeLyricReader(mapOf(uri to "[00:01.00]本地歌词"))
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("local:1")), 0) }
        val coordinator = coordinator(engine, reader, this)
        val local = coordinatorSong(Platform.LOCAL, "1", localUri = uri)

        coordinator.ensureLyricLoaded(local)
        advanceUntilIdle()
        coordinator.ensureLyricLoaded(local)
        advanceUntilIdle()

        assertEquals(1, reader.calls.size, "命中缓存后不应重复读文件")
    }

    @Test
    fun ensureLyricLoadedToleratesMissingEmbeddedLyric() = runTest {
        // 切口返回 null（绝大多数没有内嵌歌词的文件）不能让状态变脏或抛异常。
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("local:1")), 0) }
        val coordinator = coordinator(engine, FakeLyricReader(emptyMap()), this)

        coordinator.ensureLyricLoaded(coordinatorSong(Platform.LOCAL, "1", localUri = "file:///music/none.mp3"))
        advanceUntilIdle()

        assertEquals("", coordinator.state.value.currentLrc)
    }

    @Test
    fun snapshotUpdatesPlaybackFields() = runTest {
        val engine = CoordinatorFakeEngine().apply { setQueue(listOf(coordinatorItem("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this)

        engine.listener?.onSnapshot(
            PlayerEngine.Snapshot(
                isPlaying = true,
                playbackState = PlayerEngine.PlaybackStatus.READY,
                positionMs = 12_000L,
                durationMs = 200_000L,
            ),
        )

        val state = coordinator.state.value
        assertEquals(true, state.isPlaying)
        assertEquals(PlayerEngine.PlaybackStatus.READY, state.playbackState)
        assertEquals(12_000L, state.position)
        assertEquals(200_000L, state.duration)
    }

    @Test
    fun songMetadataRoundTripsByPlatformAndId() = runTest {
        val coordinator = coordinator(CoordinatorFakeEngine(), scope = this)
        val local = coordinatorSong(Platform.KW, "42")

        coordinator.rememberSong(local)

        assertEquals(local, coordinator.songMetadata("kw", "42"))
        assertEquals(null, coordinator.songMetadata("kw", "43"))
    }

    // ---- 队列操作（第二期） ----

    /** 1. 空队列点歌：应当用 setQueue 起一个只有一首的队列，startIndex=0。 */
    @Test
    fun playSongOnEmptyQueueCallsSetQueueOnce() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        coordinator.playSong(coordinatorSong(id = "1"))

        assertEquals(1, engine.setQueueCalls.size, "空队列只应 setQueue 一次")
        assertEquals(Triple(1, 0, true), engine.setQueueCalls.single())
        assertEquals(1, engine.itemCount())
        assertEquals("kw:1:320k", engine.currentItem()?.key)
    }

    /**
     * 2. 非空队列点歌：插在当前曲目**之后**并切过去，不是替换队列。
     *
     * 这是本期最容易搬错的一条——换成 setQueue 就变成「点一首歌清空整个队列」。
     */
    @Test
    fun playSongOnNonEmptyQueueInsertsAfterCurrent() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            seed(listOf(coordinatorItem("kw:1:320k"), coordinatorItem("kw:2:320k")), startIndex = 0)
        }
        val coordinator = coordinator(engine, scope = this)

        coordinator.playSong(coordinatorSong(id = "9"))

        assertEquals(3, engine.itemCount(), "原有队列必须保留")
        assertEquals("kw:9:320k", engine.itemAt(1)?.key, "新歌应插在当前曲目之后")
        assertEquals("kw:2:320k", engine.itemAt(2)?.key, "后面的歌顺延")
        assertEquals(1, engine.currentIndex(), "切到刚插入的那一首")
        assertEquals(false, engine.calls.contains("setQueue"), "非空队列不能走 setQueue")
        assertEquals(true, engine.calls.contains("play"), "点歌必须起播")
    }

    /** 3. playSongs：整体替换队列并 playWhenReady=true。 */
    @Test
    fun playSongsReplacesQueueAndPlays() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        coordinator.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))

        assertEquals(Triple(2, 0, true), engine.setQueueCalls.single())
        assertEquals(2, engine.itemCount())
        assertEquals("kw:1:320k", engine.currentItem()?.key)
    }

    /** 4. addSongs：只 append，不动当前曲目。 */
    @Test
    fun addSongsAppendsWithoutTouchingCurrent() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            seed(listOf(coordinatorItem("kw:1:320k")), startIndex = 0)
        }
        val coordinator = coordinator(engine, scope = this)

        coordinator.addSongs(listOf(coordinatorSong(id = "2"), coordinatorSong(id = "3")))

        assertEquals(listOf("append(2)"), engine.calls)
        assertEquals(3, engine.itemCount())
        assertEquals(0, engine.currentIndex())
    }

    @Test
    fun addSongsWithEmptyListDoesNothing() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        coordinator.addSongs(emptyList())

        assertEquals(emptyList(), engine.calls)
    }

    /**
     * 5. removeSong：移除当前曲目时，引擎把后一首补到当前下标，状态要跟着走。
     *
     * 这里断言的是编排层把移除如实转给引擎，并且同步后的 currentPlayInfo
     * 对应的是「补位上来的那一首」，不是被删掉的那一首。
     */
    @Test
    fun removeSongRemovesEntryAndUpdatesCurrent() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        engine.calls.clear()

        coordinator.removeSong(0)

        assertEquals(listOf("remove(0)"), engine.calls)
        assertEquals(1, engine.itemCount())
        assertEquals("kw:2:320k", engine.currentItem()?.key)
        assertEquals("2", coordinator.queueState.value.currentPlayInfo?.song?.id)
    }

    @Test
    fun removeSongIgnoresOutOfBoundsIndex() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        engine.calls.clear()

        coordinator.removeSong(5)
        coordinator.removeSong(-1)

        assertEquals(emptyList(), engine.calls)
    }

    /** 6. clearPlaylist：先 pause 再 clear，状态清空。 */
    @Test
    fun clearPlaylistPausesThenClears() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        engine.calls.clear()

        coordinator.clearPlaylist()

        assertEquals(listOf("pause", "clear"), engine.calls)
        assertEquals(0, engine.itemCount())
        assertEquals(null, coordinator.state.value.currentPlayInfo)
        assertEquals(emptyList(), coordinator.queueState.value.playlist)
    }

    /**
     * 7. togglePlaybackMode：四次循环回到原点。
     *
     * 顺序：SEQUENTIAL → REPEAT_ALL → REPEAT_ONE → SHUFFLE → SEQUENTIAL。
     * 断言下发的是**名字**序列，而不是数值序列——数值恰好一致，但它不是契约。
     */
    @Test
    fun togglePlaybackModeCyclesThroughAllFourModes() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        repeat(4) { coordinator.togglePlaybackMode() }

        assertEquals(
            listOf(
                PlayerEngine.Mode.REPEAT_ALL,
                PlayerEngine.Mode.REPEAT_ONE,
                PlayerEngine.Mode.SHUFFLE,
                PlayerEngine.Mode.SEQUENTIAL,
            ),
            engine.modesApplied,
        )
        assertEquals(PlayMode.SEQUENTIAL_ORDER, coordinator.state.value.playMode, "转一圈必须回到起点")
    }

    /**
     * 7b. 名字映射：状态里存的是 `PlayMode.*_ORDER` 数值，读回来要映射成正确的模式名。
     *
     * 逐个模式手工摆好状态再切换一次，覆盖「不是从 SEQUENTIAL 起步」的路径。
     * 用名字断言，ordinal 相等时这条测试同样能通过——但若有人把它改成按数值强转，
     * 而某一侧调整了顺序，这里会先红。
     */
    @Test
    fun togglePlaybackModeMapsNamesNotOrdinals() = runTest {
        // 一路点下去，四次转换都从「非初始」状态出发，覆盖完整推进链。
        // 断言的是模式**名**（`setMode(REPEAT_ALL)`），不是 0/1/2/3：
        // 两者的数值目前相同，但契约是名字。
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        val seenCalls = mutableListOf<String>()
        val seenPlayModes = mutableListOf<Int>()
        repeat(4) {
            coordinator.togglePlaybackMode()
            seenCalls += engine.calls.last()
            seenPlayModes += coordinator.state.value.playMode
        }

        assertEquals(
            listOf("setMode(REPEAT_ALL)", "setMode(REPEAT_ONE)", "setMode(SHUFFLE)", "setMode(SEQUENTIAL)"),
            seenCalls,
        )
        assertEquals(
            listOf(
                PlayMode.REPEAT_ALL_ORDER,
                PlayMode.REPEAT_ONE_ORDER,
                PlayMode.SHUFFLE_ORDER,
                PlayMode.SEQUENTIAL_ORDER,
            ),
            seenPlayModes,
        )
    }

    /**
     * 8. switchSource 非当前曲目：只 replaceItem，绝不 seek/skip。
     *
     * 一旦 seek 就会把正在播的那首歌跳走——用户换的是队列里后面那首的源。
     */
    @Test
    fun switchSourceOnQueuedSongOnlyReplacesItem() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        val first = coordinatorSong(id = "1")
        val second = coordinatorSong(id = "2")
        coordinator.playSongs(listOf(first, second))
        engine.calls.clear()

        val replaced = coordinator.switchSource(
            origin = second,
            target = coordinatorSong(platform = Platform.TX, id = "2"),
        )

        assertEquals(true, replaced)
        assertEquals(listOf("replaceItem(1)"), engine.calls, "非当前曲目不能 seek / skip / play")
        assertEquals("tx:2:320k", engine.itemAt(1)?.key)
    }

    /**
     * 8b. switchSource 当前曲目：保留播放位置与播放意图。
     *
     * `replaceItem` 会重置位置，所以必须 seek 回去；顺序是先 skipToIndex 再 seekTo。
     */
    @Test
    fun switchSourceOnCurrentSongKeepsPositionAndKeepsPlaying() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        val origin = coordinatorSong(id = "1")
        coordinator.playSongs(listOf(origin, coordinatorSong(id = "2")))
        engine.setPosition(42_000L)
        engine.calls.clear()

        val replaced = coordinator.switchSource(
            origin = origin,
            target = coordinatorSong(platform = Platform.TX, id = "1"),
        )

        assertEquals(true, replaced)
        assertEquals(
            listOf("replaceItem(0)", "skipToIndex(0)", "seekTo(42000)", "play"),
            engine.calls,
            "当前曲目换源：换条目 → 回到原位置 → 恢复播放",
        )
        assertEquals("tx:1:320k", engine.currentItem()?.key)
    }

    /**
     * 8d. 换源目标同样解析失败（空地址）：原地停住，不 `skipToIndex`。
     *
     * 若这里照常 `skipToIndex`，引擎的空地址分支会按默认参数自动前进一首，
     * 用户就在换源失败后被甩到下一首。正确行为是保留 `replaceItem` 写好的失败文案、
     * 把当前项停在这一条上。
     */
    @Test
    fun switchSourceWithBlankReplacementStaysOnTheSameItem() = runTest {
        val engine = CoordinatorFakeEngine()
        val origin = coordinatorSong(id = "1")
        // 换源目标解析为空地址；其余歌曲正常。
        val coordinator = coordinator(
            engine,
            scope = this,
            playUri = { song, _ -> if (song.platform == Platform.TX) "" else "https://example.test/${song.id}" },
        )
        coordinator.playSongs(listOf(origin, coordinatorSong(id = "2")))
        engine.calls.clear()

        coordinator.switchSource(origin = origin, target = coordinatorSong(platform = Platform.TX, id = "1"))

        assertEquals(
            listOf("replaceItem(0)"),
            engine.calls,
            "目标地址为空时只换条目：不 skipToIndex、不 seek、不改播放意图",
        )
        assertEquals(0, engine.currentIndex(), "必须停在原条目上，不能被甩到下一首")
        assertEquals(2, engine.itemCount(), "后续歌曲仍在队列里")
    }

    /** 8c. 换源前处于暂停态：换完必须保持暂停，不能自动播。 */
    @Test
    fun switchSourceOnPausedCurrentSongStaysPaused() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        val origin = coordinatorSong(id = "1")
        coordinator.playSongs(listOf(origin, coordinatorSong(id = "2")))
        engine.pause()
        engine.calls.clear()

        coordinator.switchSource(origin = origin, target = coordinatorSong(platform = Platform.TX, id = "1"))

        assertEquals(listOf("replaceItem(0)", "skipToIndex(0)", "seekTo(0)", "pause"), engine.calls)
    }

    @Test
    fun switchSourceReturnsFalseWhenSongNotQueued() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        engine.calls.clear()

        val replaced = coordinator.switchSource(
            origin = coordinatorSong(id = "999"),
            target = coordinatorSong(platform = Platform.TX, id = "999"),
        )

        assertEquals(false, replaced)
        assertEquals(emptyList(), engine.calls)
    }

    /**
     * 9. `Song → toExtras → toPlayListItemInfo` 全字段相等。
     *
     * 这是数据保真的关键路径：少编码一个字段，快照恢复后歌曲信息就丢了，
     * 而丢的往往是「能放出声但不完整」的那种，命令行/UI 上都看不出来。
     */
    @Test
    fun songExtrasRoundTripPreservesAllFields() {
        val quality = Quality.FLAC
        val song = richSong()

        val info = song.toExtras(quality).toPlayListItemInfo(mediaId = "kg:abc123:flac")
            ?: error("往返必须还原出条目")

        assertEquals("kg:abc123:flac", info.key)
        assertEquals("flac", info.quality)
        assertEquals(song.platform, info.song.platform)
        assertEquals(song.id, info.song.id)
        assertEquals(song.name, info.song.name)
        assertEquals(song.artist, info.song.artist)
        assertEquals(song.cover, info.song.cover)
        assertEquals(song.availableQualities, info.song.availableQualities)
        assertEquals(song.extra, info.song.extra)
        assertEquals(song.localUri, info.song.localUri)
        assertEquals("kg:abc123", info.songKey)
    }

    /** 可空字段落空时的形态：两边都应是「没有」，不能是一边空串一边 null。 */
    @Test
    fun songExtrasRoundTripWithAbsentOptionals() {
        val song = coordinatorSong(Platform.KW, "7")

        val info = song.toExtras(Quality.K320).toPlayListItemInfo(mediaId = "kw:7:320k")
            ?: error("往返必须还原出条目")

        assertEquals(null, info.song.cover)
        assertEquals(null, info.song.localUri)
        assertEquals(emptyMap(), info.song.extra)
    }

    /** 缺平台或歌曲 ID 时返回 null，不构造半成品——半成品会让快照写出一首无法恢复的歌。 */
    @Test
    fun extrasMissingRequiredFieldsReturnNull() {
        val complete = richSong().toExtras(Quality.K320)

        assertNull((complete - "top.cyixlq.cymusic.extra.PLATFORM").toPlayListItemInfo("k"))
        assertNull((complete - "top.cyixlq.cymusic.extra.SONG_ID").toPlayListItemInfo("k"))
        assertNull(mapOf("top.cyixlq.cymusic.extra.PLATFORM" to "nope").toPlayListItemInfo("k"))
    }

    /** 队列状态要能反解出来：`queueState.playlist` 是队列页的唯一数据源。 */
    @Test
    fun playSongsPopulatesQueueState() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        coordinator.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2"), coordinatorSong(id = "3")))

        val queue = coordinator.queueState.value
        assertEquals(3, queue.playlist.size)
        assertEquals(listOf("1", "2", "3"), queue.playlist.map { it.song.id })
        assertEquals("1", queue.currentPlayInfo?.song?.id)
        assertEquals(queue.playlist, coordinator.state.value.playlist)
    }

    /** 播放地址：Android 默认走 `cymusic://` 协议，本地文件直接用 localUri。 */
    @Test
    fun buildItemUsesProtocolUriOrLocalUri() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        coordinator.playSongs(
            listOf(
                coordinatorSong(Platform.KW, "1"),
                coordinatorSong(Platform.LOCAL, "2", localUri = "content://media/2"),
            ),
        )

        assertEquals("cymusic://kw/1?q=320k", engine.itemAt(0)?.uri)
        assertEquals("content://media/2", engine.itemAt(1)?.uri)
    }

    /** 已经在播同一首歌时点歌：直接返回，不重复入队。 */
    @Test
    fun playSongIgnoresSongAlreadyPlaying() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        engine.calls.clear()

        coordinator.playSong(coordinatorSong(id = "1"))

        assertEquals(emptyList(), engine.calls)
        assertEquals(1, engine.itemCount())
    }

    /**
     * 队列里同一首歌排两份时，两个条目的 key 必须不同。
     *
     * `PlayListItemInfo.key` 被 `PlayListSheet` 直接用作 `LazyColumn(key = …)`，
     * 重复键会让 Compose 抛异常。原实现的 key 是每条随机 UUID；这里退化成
     * 「索引 + 引擎键」，同样保证唯一。
     */
    @Test
    fun duplicateSongsInQueueGetDistinctUiKeys() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        val song = coordinatorSong(id = "1")

        coordinator.playSongs(listOf(song, song))

        val keys = coordinator.queueState.value.playlist.map { it.key }
        assertEquals(2, keys.size)
        assertEquals(keys.distinct(), keys, "同一首歌排两份也不能撞键")
    }

    /** 队列在外围变化（系统通知栏切歌）时，状态要跟着走。 */
    @Test
    fun queueChangedCallbackRefreshesState() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        // 模拟引擎内部变化：不经过编排层（例如系统通知栏点了「下一首」）。
        val external = coordinatorSong(id = "5")
        engine.seed(
            listOf(
                PlayerEngine.Item(
                    key = "kw:5:320k",
                    uri = "http://x/5",
                    title = external.name,
                    artist = external.artist,
                    album = null,
                    cover = null,
                    extras = external.toExtras(Quality.K320),
                ),
            ),
            startIndex = 0,
        )

        engine.listener?.onQueueChanged()

        assertEquals(1, coordinator.queueState.value.playlist.size)
        assertEquals("5", coordinator.queueState.value.currentPlayInfo?.song?.id)
    }

    // ---- 快照持久化与恢复（第三期） ----

    /**
     * 1. 写快照 → 用同一 store 新建 Coordinator → `restoreFromSnapshot()` → 队列恢复。
     *
     * 这是整个恢复链路的端到端断言：队列内容、当前下标、播放位置都要回到上次的状态。
     * 只断言「有几首」不够——下标错了用户重启后听到的就是另一首。
     */
    @Test
    fun snapshotRoundTripsIntoRestoredQueue() = runTest {
        val backend = MemoryStringStore()
        // 第一台引擎：排三首、播到第二首的第 42 秒。
        val originalEngine = CoordinatorFakeEngine()
        val original = coordinator(
            originalEngine,
            scope = this,
            snapshots = PlaybackSnapshotStore(backend),
        )
        original.playSongs(
            listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2"), coordinatorSong(id = "3")),
        )
        original.replaceSong(1)
        originalEngine.setPosition(42_000L)
        // 位置不属于「关键节点」，要靠一次立即落盘的调用把它一起写下去；
        // 顺手把播放模式从 SEQUENTIAL 推到 REPEAT_ONE，一并验证模式能恢复。
        original.togglePlaybackMode()
        original.togglePlaybackMode()

        // 第二台引擎：同一个 store 新建 Coordinator，模拟进程重启。
        val restoredEngine = CoordinatorFakeEngine()
        val restored = coordinator(
            restoredEngine,
            scope = this,
            snapshots = PlaybackSnapshotStore(backend),
        )

        assertTrue(restored.restoreFromSnapshot(), "有快照时应当恢复成功")
        assertEquals(3, restoredEngine.itemCount(), "三首都应恢复")
        assertEquals(
            listOf("kw:1:320k", "kw:2:320k", "kw:3:320k"),
            (0 until restoredEngine.itemCount()).map { restoredEngine.itemAt(it)?.key },
        )
        assertEquals("kw:2:320k", restoredEngine.currentItem()?.key, "当前下标要回到上次那一首")
        assertEquals(42_000L, restoredEngine.snapshot().positionMs, "播放位置要恢复")
        assertEquals(false, restoredEngine.playWhenReady(), "恢复后必须保持暂停，不能一启动就出声")
        assertEquals(PlayMode.REPEAT_ONE_ORDER, restored.state.value.playMode, "播放模式也要恢复")
    }

    /** 没有快照时恢复返回 false，且不碰引擎。 */
    @Test
    fun restoreWithoutSnapshotReturnsFalse() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        assertFalse(coordinator.restoreFromSnapshot())
        assertEquals(0, engine.itemCount())
        assertEquals(emptyList(), engine.calls)
    }

    /** 引擎里已经有队列（用户先点了歌）时不能恢复，否则会顶掉用户刚排的队列。 */
    @Test
    fun restoreDoesNotOverrideExistingQueue() = runTest {
        val backend = MemoryStringStore()
        PlaybackSnapshotStore(backend).write(
            PlaybackSnapshot(songs = listOf(persistedSong("9")), currentIndex = 0),
        )
        val engine = CoordinatorFakeEngine().apply {
            seed(listOf(coordinatorItem("kw:1:320k")), startIndex = 0)
        }
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(backend))

        assertFalse(coordinator.restoreFromSnapshot())
        assertEquals(1, engine.itemCount(), "原有队列不能被快照顶掉")
        assertEquals("kw:1:320k", engine.currentItem()?.key)
    }

    /** 2. 空队列 + `allowEmptySnapshot = true`：必须存出空快照，表示用户主动清空了。 */
    @Test
    fun clearPlaylistPersistsEmptySnapshot() = runTest {
        val backend = MemoryStringStore()
        val coordinator = coordinator(
            CoordinatorFakeEngine(),
            scope = this,
            snapshots = PlaybackSnapshotStore(backend),
        )
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        assertEquals(1, PlaybackSnapshotStore(backend).read()?.songs?.size)

        coordinator.clearPlaylist()

        assertEquals(
            0,
            PlaybackSnapshotStore(backend).read()?.songs?.size,
            "清空队列必须存出空快照，否则下次启动会恢复出旧队列",
        )
    }

    /**
     * 3. 空队列 + `allowEmptySnapshot = false`：**不**覆盖已有快照。
     *
     * 场景：引擎在重连/换源瞬间时间线短暂为空，此时写一个空快照会把用户的队列清掉。
     * 只有「用户主动清空」那条路径才带 `allowEmptySnapshot = true`。
     */
    @Test
    fun emptyQueueWithoutAllowEmptyPreservesSavedSnapshot() = runTest {
        val backend = MemoryStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(backend))
        coordinator.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        assertEquals(2, PlaybackSnapshotStore(backend).read()?.songs?.size)

        // 模拟「引擎侧时间线短暂变空」（重连、换源、服务重建）：清空引擎后触发队列变化回调。
        // 这条回调带 refreshSongs = true，如果没有空队列保护就会写出一份空快照。
        engine.clear()
        engine.listener?.onQueueChanged()

        assertEquals(
            2,
            PlaybackSnapshotStore(backend).read()?.songs?.size,
            "空队列的普通写盘不能覆盖已有快照",
        )
    }

    /**
     * 4. 快照里有当前版本已下线的 platform / quality：跳过该条，其余正常恢复。
     *
     * 老版本快照可能含已移除的平台插件或已改名的音质档位。不过滤会拿不存在的音质
     * 去解析地址，表现为整队恢复失败或播放器直接报错。同时验证当前下标在跳过条目后
     * 仍落在「正确的那一首」上，而不是错位。
     */
    @Test
    fun restoreSkipsUnavailablePlatformAndQuality() = runTest {
        val backend = MemoryStringStore()
        PlaybackSnapshotStore(backend).write(
            PlaybackSnapshot(
                songs = listOf(
                    PersistedSong(platform = "kw", id = "1", quality = "320k", name = "正常一"),
                    PersistedSong(platform = "gone", id = "2", quality = "320k", name = "平台已下线"),
                    PersistedSong(platform = "kw", id = "3", quality = "gone", name = "音质已下线"),
                    PersistedSong(platform = "kw", id = "4", quality = "128k", name = "正常二"),
                ),
                currentIndex = 2,
                position = 0L,
            ),
        )
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(backend))

        assertTrue(coordinator.restoreFromSnapshot())
        assertEquals(
            listOf("kw:1:320k", "kw:4:128k"),
            (0 until engine.itemCount()).map { engine.itemAt(it)?.key },
            "不可用的两条必须被跳过，其余照常恢复",
        )
        assertEquals(
            "kw:4:128k",
            engine.currentItem()?.key,
            "保存的下标指向被跳过的条目时，落到其后第一条可播放的",
        )
    }

    /** 全部条目都不可用时不恢复（并返回 false），不能让播放器停在半残状态。 */
    @Test
    fun restoreWithAllSongsUnavailableReturnsFalse() = runTest {
        val backend = MemoryStringStore()
        PlaybackSnapshotStore(backend).write(
            PlaybackSnapshot(
                songs = listOf(
                    PersistedSong(platform = "gone", id = "1", quality = "320k", name = "x"),
                    PersistedSong(platform = "kw", id = "2", quality = "gone", name = "y"),
                ),
            ),
        )
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(backend))

        assertFalse(coordinator.restoreFromSnapshot())
        assertEquals(0, engine.itemCount())
    }

    // ---- 快照的三个写盘点（§5.11） ----

    /**
     * 写盘点一：拖进度条**不落盘**。
     *
     * 防抖删掉之后这是必须锁住的行为——否则每次当前位置回调都会整份重写偏好文件，
     * 桌面端 500ms 一次的心跳会变成持续的同步 IO。断言的是「写了几次」，不是最终内容：
     * 内容看起来对不代表没在白写。
     */
    @Test
    fun seekDoesNotPersistSnapshot() = runTest {
        val counter = CountingStringStore()
        val coordinator = coordinator(
            CoordinatorFakeEngine(),
            scope = this,
            snapshots = PlaybackSnapshotStore(counter),
        )
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()
        assertEquals(1, counter.writes, "playSongs 是关键节点，应写一次盘")

        repeat(10) { index ->
            coordinator.seekTo(index * 1_000L)
            advanceUntilIdle()
        }

        assertEquals(1, counter.writes, "位置变化必须一次都不落盘")
    }

    /** 写盘点二：切歌（`onTrackChanged`）落盘恰好一次。 */
    @Test
    fun trackChangePersistsExactlyOnce() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine().apply {
            setQueue(
                listOf(decodableItem("kw:1:320k", "1"), decodableItem("kw:2:320k", "2")),
                0,
            )
        }
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        advanceUntilIdle()
        val before = counter.writes

        engine.skipAndNotify(1)
        advanceUntilIdle()

        assertEquals(before + 1, counter.writes, "切歌必须且只落盘一次")
    }

    /** 写盘点三：播放→暂停转折落盘恰好一次（位置心跳不额外触发写）。 */
    @Test
    fun pauseTransitionPersistsExactlyOnce() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()
        val before = counter.writes

        // 第一次快照只用来建立「上一刻在放」的基线，没有转折就不该写。
        engine.emitSnapshot(isPlaying = true, positionMs = 1_000L)
        advanceUntilIdle()
        assertEquals(before, counter.writes, "同状态的快照不是转折，不能落盘")

        // 转折：在放 → 暂停。
        engine.emitSnapshot(isPlaying = false, positionMs = 2_000L)
        advanceUntilIdle()

        assertEquals(before + 1, counter.writes, "播放→暂停必须且只落盘一次")
        assertEquals(2_000L, PlaybackSnapshotStore(counter).read()?.position, "暂停时要把当前位置存下来")
    }

    /** 暂停→播放转折也落盘一次：播放意图 + 位置都要存下来。 */
    @Test
    fun resumeTransitionPersistsExactlyOnce() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()
        val before = counter.writes

        // 建立「暂停」基线：第一次快照只是初始值，不算转折。
        engine.emitSnapshot(isPlaying = false, positionMs = 1_000L)
        advanceUntilIdle()
        assertEquals(before, counter.writes, "初始快照不是转折，不能落盘")

        engine.emitSnapshot(isPlaying = true, positionMs = 1_000L)
        advanceUntilIdle()

        assertEquals(before + 1, counter.writes, "暂停→播放必须且只落盘一次")
    }

    /** 退出写盘点：`persistNow()` 恰好写一次，且带上只有内存里有的最新位置。 */
    @Test
    fun persistNowWritesExactlyOnce() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()
        val afterPlay = counter.writes

        // 位置只在内存里前进，一次都没写盘。
        engine.setPosition(30_000L)
        coordinator.seekTo(30_000L)
        advanceUntilIdle()
        assertEquals(afterPlay, counter.writes)
        assertEquals(0L, PlaybackSnapshotStore(counter).read()?.position)

        coordinator.persistNow()

        assertEquals(afterPlay + 1, counter.writes, "退出必须且只落盘一次")
        assertEquals(30_000L, PlaybackSnapshotStore(counter).read()?.position, "销毁前必须把最新进度写下去")
    }

    /**
     * 退出写盘带上会话侧播放器的**精确**位置时，必须压过引擎读到的估算值。
     *
     * Android 的 `MediaController.getCurrentPosition()` 是估算（3s 周期刷新 +
     * setPlayWhenReady 后的冻结窗口），杀进程时可能比会话侧播放器的 `currentPosition`
     * 旧几秒——正是「播放到 2:10、杀进程后恢复成 2:05」的来源。
     */
    @Test
    fun persistNowWithExactPositionOverridesEngineEstimate() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()

        // 引擎（MediaController 估算）停在 2:05，但会话侧播放器报的是 2:10。
        engine.setPosition(125_000L)
        coordinator.persistNow(positionMs = 130_000L)

        assertEquals(130_000L, PlaybackSnapshotStore(counter).read()?.position, "退出写盘要用会话侧的精确位置")
    }

    /**
     * 退出写盘之后，teardown 过程中的播放→暂停转折写盘不能再用引擎估算值回写。
     *
     * `onTaskRemoved` 会先 persistNow，再 `pauseAllPlayersAndStopSelf()`；那次暂停
     * 触发的转折写盘若读到旧的估算位置，会把刚写准的进度又改旧几秒。进程马上要消失，
     * 退出位置就是最终位置。
     */
    @Test
    fun teardownTransitionWriteKeepsExitPosition() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()
        engine.emitSnapshot(isPlaying = true, positionMs = 130_000L)
        advanceUntilIdle()

        coordinator.persistNow(positionMs = 130_000L)

        // pauseAllPlayersAndStopSelf → 播放→暂停转折，引擎（估算）只报到 2:05。
        engine.emitSnapshot(isPlaying = false, positionMs = 125_000L)
        advanceUntilIdle()

        assertEquals(130_000L, PlaybackSnapshotStore(counter).read()?.position, "转折写盘不能把退出位置改旧")
    }

    /**
     * 队列变更类操作保留自己的写盘次数，不能被「收紧写盘」误伤。
     *
     * `addSongs` 一次、`skipToNext` 一次：这两个方法的落盘与写盘点无关，
     * 它们代表「队列结构变了」，漏写会让下次启动恢复出旧队列。
     */
    @Test
    fun queueOperationsKeepTheirOwnWriteCount() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        advanceUntilIdle()
        val afterPlay = counter.writes

        coordinator.addSongs(listOf(coordinatorSong(id = "3")))
        advanceUntilIdle()
        assertEquals(afterPlay + 1, counter.writes, "addSongs 必须写一次")

        coordinator.skipToNext()
        advanceUntilIdle()
        assertEquals(afterPlay + 2, counter.writes, "skipToNext 只写它自己那一次")
    }

    /**
     * 版本号：异步写盘期间出现了更新的快照时，旧写必须被丢弃。
     *
     * 收紧后仍有一次异步写盘——[PlaybackCoordinator.togglePlayState] 的起播方向。
     * 它排在 IO 上还没跑时，用户又改了播放模式（同步写），那次旧写必须自行放弃，
     * 否则盘上会留下旧数据。
     */
    @Test
    fun staleAsyncWriteDoesNotOverwriteNewerSnapshot() = runTest {
        val counter = CountingStringStore()
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(counter))
        coordinator.playSongs(listOf(coordinatorSong(id = "1")))
        advanceUntilIdle()
        assertEquals(1, counter.writes)

        // 先暂停（同步写），再从暂停起播——起播方向走异步写。
        coordinator.togglePlayState()
        assertEquals(2, counter.writes, "暂停同步落盘")
        engine.seekTo(2_000L)
        coordinator.togglePlayState()
        assertEquals(2, counter.writes, "起播的异步写应排在 IO 上，尚未落盘")

        // 异步写还没跑，紧接着一次关键节点写（同步），版本号推进。
        coordinator.togglePlaybackMode()
        assertEquals(3, counter.writes, "关键节点同步写盘")

        // 现在让那次排队的旧写跑起来：版本号已过期，它必须自行放弃。
        advanceUntilIdle()

        assertEquals(3, counter.writes, "过期的异步写不能再落盘")
        assertEquals(
            PlayMode.REPEAT_ALL_ORDER,
            PlaybackSnapshotStore(counter).read()?.mode,
            "盘上必须是新模式，不能被旧写覆盖",
        )
    }

    // ---- 平台入口的切口（Task 4） ----

    /**
     * C2：切歌观察者在引擎换曲时收到当前曲目。
     *
     * Android 靠它保留「切歌自动加载歌词」与「缓存保护当前歌曲」两条端到端行为。
     * `PlayerEngine.setListener` 是单槽位、已被编排层占用，所以平台入口只能走这条缝；
     * 这条测试就是那条缝的契约——没有它，Android 切歌不再出歌词，而所有单测仍然绿。
     */
    @Test
    fun trackChangeObserverReceivesCurrentItem() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(
                listOf(decodableItem("kw:1:320k", "1"), decodableItem("kw:2:320k", "2")),
                0,
            )
        }
        val coordinator = coordinator(engine, scope = this)
        val seen = mutableListOf<String?>()
        coordinator.addTrackChangeObserver { seen += it?.songKey }

        engine.skipAndNotify(1)

        assertEquals(listOf<String?>("kw:2"), seen, "观察者要拿到换过去的那首，不是原来的")
    }

    /**
     * 观察者抛异常不能连累引擎回调，也不能影响其它观察者。
     *
     * 回调发生在引擎线程上，抛出去会把 Media3 的 `onEvents` 打断，
     * 后面的状态同步与落盘全部丢掉。
     */
    @Test
    fun failingTrackChangeObserverDoesNotBreakOthers() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(coordinatorItem("kw:1:320k"), coordinatorItem("kw:2:320k")), 0)
        }
        val coordinator = coordinator(engine, scope = this)
        var secondCalled = false
        coordinator.addTrackChangeObserver { error("boom") }
        coordinator.addTrackChangeObserver { secondCalled = true }

        engine.skipAndNotify(1)

        assertTrue(secondCalled, "一个观察者炸了，后面的仍要执行")
    }

    /**
     * 降级重试：把**当前**条目换成更低音质，从 0 重新起播。
     *
     * 位置不保留是刻意的：原音质已经放不出声，续播上一档的位置没有意义。
     */
    @Test
    fun retryCurrentAtLowerQualityReplacesCurrentItemAndPlays() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(
                listOf(decodableItem("kw:1:flac", "1", Quality.FLAC), decodableItem("kw:2:flac", "2", Quality.FLAC)),
                0,
            )
        }
        val coordinator = coordinator(engine, scope = this)

        val retried = coordinator.retryCurrentAtLowerQuality(Quality.K320)

        assertTrue(retried)
        assertEquals("kw:1:320k", engine.itemAt(0)?.key, "只换当前那一条")
        assertEquals("kw:2:flac", engine.itemAt(1)?.key, "别的条目不动")
        assertEquals(listOf("play"), engine.calls.takeLast(1), "降级后必须自己起播")
    }

    @Test
    fun retryCurrentAtLowerQualityIsFalseWithoutCurrentItem() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(engine, scope = this)

        assertFalse(coordinator.retryCurrentAtLowerQuality(Quality.K320))
    }

    /** 错误文案只进状态，不改播放：降级/跳歌由平台入口决定。 */
    @Test
    fun reportErrorOnlyUpdatesMessage() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(coordinatorItem("kw:1:320k")), 0)
        }
        val coordinator = coordinator(engine, scope = this)
        coordinator.playSong(coordinatorSong())
        val playingBefore = engine.playWhenReady()

        coordinator.reportError("播放失败")

        assertEquals("播放失败", coordinator.state.value.errorMessage)
        assertEquals(playingBefore, engine.playWhenReady(), "不能替调用方暂停")
    }

    /**
     * `refreshProgress` 把引擎的当前快照并进状态。
     *
     * Android 的进度心跳走它：Media3 的 `onEvents` 只在事件发生时回调，
     * 不会每 500ms 报一次位置，没有这条路径进度条会在两次事件之间冻住。
     */
    @Test
    fun refreshProgressPicksUpEnginePosition() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(coordinatorItem("kw:1:320k")), 0)
            setPosition(42_000L)
        }
        val coordinator = coordinator(engine, scope = this)

        coordinator.refreshProgress()

        assertEquals(42_000L, coordinator.state.value.position)
        assertTrue(coordinator.state.value.isPlaying)
    }

    /**
     * 重连到一个「引擎里已有内容」的服务：`syncFromEngine` 必须把队列、当前曲目、
     * 播放模式全部补齐。
     *
     * 这条路径只在重连时出现——引擎不会主动把「已经存在的东西」报给新挂上来的监听者
     * （事件只在**变化**时产生）。没有它，用户杀掉 UI 再打开会看到空播放页，而歌还在放。
     */
    @Test
    fun syncFromEngineRebuildsStateOnReconnect() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(
                listOf(decodableItem("kw:1:320k", "1"), decodableItem("kw:2:320k", "2")),
                startIndex = 1,
            )
            setMode(PlayerEngine.Mode.REPEAT_ONE)
            setPosition(30_000L)
        }
        val coordinator = coordinator(engine, scope = this)

        coordinator.syncFromEngine()

        assertEquals("2", coordinator.state.value.currentPlayInfo?.song?.id, "重连后当前曲目要对上")
        assertEquals(2, coordinator.state.value.playlist.size)
        assertEquals(2, coordinator.queueState.value.playlist.size)
        assertEquals(30_000L, coordinator.state.value.position)
        assertEquals(PlayMode.REPEAT_ONE_ORDER, coordinator.state.value.playMode, "模式也要对齐，否则点一下从错误的起点推进")
    }

    /**
     * 引擎报不出模式时（默认实现返回 null）保留编排层自己记的值，不猜。
     */
    @Test
    fun syncFromEngineKeepsKnownPlayModeWhenEngineCannotReport() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(decodableItem("kw:1:320k", "1")), 0)
            setMode(PlayerEngine.Mode.REPEAT_ALL)
        }
        val coordinator = coordinator(engine, scope = this)
        coordinator.togglePlaybackMode()
        val remembered = coordinator.state.value.playMode

        // 假引擎在这里开始报不出模式。
        engine.hideMode()
        coordinator.syncFromEngine()

        assertEquals(remembered, coordinator.state.value.playMode, "引擎不知道就别改，否则会在错误的起点上推进")
    }

    /**
     * I-2：模式被外部改掉后，`state.playMode` 必须跟着变。
     *
     * 系统媒体控件 / Android Auto / AVRCP 改 `repeatMode` 与 `shuffle` 时，编排层收不到
     * `setMode` 调用，只有一次快照回调。不跟的话播放页图标错、用户点循环从错误起点推进、
     * 落盘时还会把旧模式写回去——而 UI 单测只渲染固定状态，覆盖不到这条。
     */
    @Test
    fun playModeFollowsExternalModeChange() = runTest {
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(decodableItem("kw:1:320k", "1")), 0)
        }
        val coordinator = coordinator(engine, scope = this)
        assertEquals(PlayMode.SEQUENTIAL_ORDER, coordinator.state.value.playMode)

        engine.externallyChangeMode(PlayerEngine.Mode.SHUFFLE)

        assertEquals(PlayMode.SHUFFLE_ORDER, coordinator.state.value.playMode, "外部改的模式必须同步进状态")
    }

    /**
     * 落盘也要用外部改后的模式：否则重启后用户的随机模式又变回顺序。
     */
    @Test
    fun externalModeChangeIsPersisted() = runTest {
        val store = MemoryStringStore()
        val engine = CoordinatorFakeEngine().apply {
            setQueue(listOf(decodableItem("kw:1:320k", "1")), 0)
        }
        val coordinator = coordinator(engine, scope = this, snapshots = PlaybackSnapshotStore(store))

        engine.externallyChangeMode(PlayerEngine.Mode.REPEAT_ONE)
        coordinator.persistNow()

        val saved = PlaybackSnapshotStore(store).read()
        assertEquals(PlayMode.REPEAT_ONE_ORDER, saved?.mode, "写盘的模式必须是外部改后的值")
        assertEquals(false, saved?.shuffleEnabled)
    }

    private fun persistedSong(id: String) = PersistedSong(
        platform = "kw",
        id = id,
        quality = "320k",
        name = "歌$id",
        artist = "歌手",
    )

    /**
     * 9e. 恢复快照时引擎的 seek 还没落地（位置读到 0），**不能**把恢复值写回成 0。
     *
     * 这是「重启后记不住播放进度」的根因：`restoreFromSnapshot` 里 `seekTo` 之后
     * 立刻 `persistSnapshot`，真实引擎那一刻 `time()` 还是 0，于是 280s 被固化成 0。
     * 用 [AsyncSeekEngine] 复现这个时序。
     */
    @Test
    fun restoreDoesNotOverwritePositionWithZeroBeforeSeekLands() = runTest {
        val store = PlaybackSnapshotStore(MemoryStringStore())
        // 先造一份「播到第 2 首、42 秒」的快照。
        val seedEngine = AsyncSeekEngine()
        val seed = coordinator(seedEngine, scope = this, snapshots = store)
        seed.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        // 位置要在写盘之前就位：`playSongs` 自己会 persist 一次（那时是 0），
        // 这里补一次「播到 42 秒」的状态与写盘。
        seedEngine.setRealPosition(42_000L)
        seedEngine.listener?.onTrackChanged(seedEngine.currentIndex())
        seedEngine.listener?.onSnapshot(seedEngine.snapshot())
        seed.persistNow()

        // 新会话恢复：引擎的 seek 要等外部放行才生效。
        val engine = AsyncSeekEngine()
        val restored = coordinator(engine, scope = this, snapshots = store)
        assertTrue(restored.restoreFromSnapshot(), "应能恢复")

        // 关键断言 1：恢复后写回盘里的位置不能被清零。
        val persisted = store.read()
        assertEquals(42_000L, persisted?.position, "恢复时的写盘不能把 42s 覆盖成 0")
        // 关键断言 2：状态里的位置也保持恢复值（播放页进度条不从 0 开始）。
        assertEquals(42_000L, restored.state.value.position, "恢复后状态位置应为 42s")

        // 用户点播放、seek 落地后，引擎报出真实位置，兜底值作废。
        engine.finishSeek()
        engine.listener?.onSnapshot(engine.snapshot())
        assertEquals(42_000L, restored.state.value.position, "seek 落地后应为真实位置")
    }

    /**
     * 9h. 恢复进度必须走 `setQueue(startPositionMs=...)`，**不能**在 `setQueue` 之后补 `seekTo`。
     *
     * 这是 Android 端「重启后进度条显示正确、一点播放却从头开始」的直接根因：
     * `MediaController.seekTo()` 在 `COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM` 不可用时
     * 静默返回，而这条命令要等会话侧播放器装好新时间线才下发——`setMediaItems`
     * 刚发出时它还没到，seek 被丢掉，真实位置停在 0。
     * 桌面 mediamp 侧的 `seekTo` 同样只在 Ready/Ended 生效，落在打开窗口里也会丢。
     *
     * 断言两件事：起始位置进了 `setQueue` 参数；之后**不再**补发 `seekTo`。
     */
    @Test
    fun restorePassesStartPositionToSetQueueInsteadOfSeek() = runTest {
        val store = PlaybackSnapshotStore(MemoryStringStore())
        val seedEngine = AsyncSeekEngine()
        val seed = coordinator(seedEngine, scope = this, snapshots = store)
        seed.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        seedEngine.setRealPosition(154_567L)
        seedEngine.listener?.onSnapshot(seedEngine.snapshot())
        seed.persistNow()

        val engine = CoordinatorFakeEngine()
        val restored = coordinator(engine, scope = this, snapshots = store)
        assertTrue(restored.restoreFromSnapshot(), "应能恢复")

        assertEquals(
            listOf(154_567L),
            engine.setQueueStartPositions,
            "恢复位置必须作为 setQueue 的起始位置下发",
        )
        assertFalse(
            engine.calls.any { it.startsWith("seekTo(") },
            "不要再补发 seekTo——它会在引擎装载媒体之前被静默丢弃",
        )
    }

    /**
     * 9f. 切歌后恢复兜底值必须作废，否则下一首的进度会停在上一首恢复出来的秒数。
     */
    @Test
    fun restoredPositionGuardSurvivesTheInitialTrackChange() = runTest {
        val store = PlaybackSnapshotStore(MemoryStringStore())
        val seedEngine = AsyncSeekEngine()
        val seed = coordinator(seedEngine, scope = this, snapshots = store)
        seed.playSongs(listOf(coordinatorSong(id = "1"), coordinatorSong(id = "2")))
        seedEngine.setRealPosition(42_000L)
        seedEngine.listener?.onSnapshot(seedEngine.snapshot())
        seed.persistNow()

        val engine = AsyncSeekEngine()
        val restored = coordinator(engine, scope = this, snapshots = store)
        restored.restoreFromSnapshot()

        // 恢复时引擎会先报 onTrackChanged（setQueue），紧跟着写盘一次。
        // 此刻 seek 还没落地、引擎报 0——**不能**因此把 42s 写丢。
        // 这正是「重启后进度不恢复」的直接原因（实测日志里
        // positionMs=154567 紧跟着 positionMs=0）。
        engine.listener?.onTrackChanged(0)
        engine.listener?.onSnapshot(engine.snapshot())
        assertEquals(42_000L, restored.state.value.position, "seek 未落地时仍应显示恢复值")

        // 引擎真正报出位置之后，兜底值才作废；此时跟随后者是正确行为。
        engine.finishSeek()
        engine.listener?.onSnapshot(engine.snapshot())
        assertEquals(42_000L, restored.state.value.position, "seek 落地后应与引擎一致")

        // 再切一首（用户主动换歌）：此时应显示新歌的真实位置，而不是旧的兜底值。
        engine.setQueue(listOf(PlayerEngine.Item("kw:3:320k", "cymusic://kw/3", "歌3", "", null, null)), 0, true)
        engine.listener?.onTrackChanged(0)
        engine.listener?.onSnapshot(engine.snapshot())
        assertEquals(0L, restored.state.value.position, "主动切歌后不应残留上一首的恢复值")
    }
    /**
     * 本地歌必须把 `localUri` 原样写进引擎条目，不能走 `playUri` 解析。
     *
     * 回归背景：桌面端播放本地歌报「VLC 播放失败」。排查时先要确认的是
     * 引擎拿到的到底是不是 `file://` 地址——如果 `buildItem` 走了 `playUri`
     * （`cymusic://`），libVLC 根本放不出来，而错误看起来就像「本地歌坏了」。
     */
    @Test
    fun localSongUsesLocalUriInsteadOfResolver() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(
            engine,
            scope = this,
            // 解析器被调用就意味着走错了路：本地歌不该进这里。
            playUri = { _, _ -> "cymusic://should-not-be-used" },
        )
        val local = coordinatorSong(
            platform = Platform.LOCAL,
            id = "abc",
            localUri = "file:///D:/Music/%E5%9C%B0%E6%96%B9.flac",
        )

        coordinator.playSong(local)

        assertEquals(
            "file:///D:/Music/%E5%9C%B0%E6%96%B9.flac",
            engine.currentItem()?.uri,
            "本地歌的命中地址必须是 localUri",
        )
    }

    /** 平台歌没有 localUri 时才走 playUri。对照组，防止上一条被『总是用 localUri』蒙混过去。 */
    @Test
    fun platformSongWithoutLocalUriUsesResolver() = runTest {
        val engine = CoordinatorFakeEngine()
        val coordinator = coordinator(
            engine,
            scope = this,
            playUri = { song, q -> "cymusic://${song.platform.id}/${song.id}?q=${q.id}" },
        )

        coordinator.playSong(coordinatorSong())

        assertEquals(
            "cymusic://kw/1?q=320k",
            engine.currentItem()?.uri,
            "没有 localUri 时必须走解析",
        )
    }
}

/**
 * 位置恢复用例专用：`seekTo` **不立即生效**，模拟 Media3 `currentPosition` 与
 * VLC `time()` 都要等一次 seek 完成才更新。
 *
 * 真实引擎在「恢复快照」这一刻读到的就是 0，这正是被复现的缺陷条件。
 */
private class AsyncSeekEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    var listener: PlayerEngine.Listener? = null
        private set
    private var reportedPosition = 0L
    private var realPosition = 0L

    override fun setListener(listener: PlayerEngine.Listener) { this.listener = listener }
    override fun setQueue(
        items: List<PlayerEngine.Item>,
        startIndex: Int,
        playWhenReady: Boolean,
        startPositionMs: Long,
    ) {
        this.items.clear(); this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        // 换队列 = 从新歌开头起播，位置必须归零。
        // 不重置会让上一条用例留下的位置串到这一首上。
        reportedPosition = 0L
        // 起始位置来自 `setQueue` 的参数：装载是异步的，目标先记下、上报值仍是 0——
        // 这正是被复现的缺陷条件（真实引擎在恢复那一刻读到的也是 0）。
        realPosition = startPositionMs.coerceAtLeast(0L)
    }
    override fun replaceItem(index: Int, item: PlayerEngine.Item) { if (index in items.indices) items[index] = item }
    override fun append(items: List<PlayerEngine.Item>) { this.items.addAll(items) }
    override fun insertAfter(index: Int, item: PlayerEngine.Item) {
        items.add((index + 1).coerceIn(0, items.size), item)
    }
    override fun remove(index: Int) { if (index in items.indices) items.removeAt(index) }
    override fun clear() { items.clear(); index = -1 }
    override fun togglePlayPause() = Unit
    override fun play() = Unit
    override fun pause() = Unit
    /** 只记下目标位置，不更新上报值——这就是缺陷的触发条件。 */
    override fun seekTo(positionMs: Long) { realPosition = positionMs }
    override fun skipToNext(): Boolean = false
    override fun skipToPrevious(): Boolean = false
    override fun skipToIndex(index: Int) { this.index = index.coerceIn(0, (items.size - 1).coerceAtLeast(0)) }
    override fun setMode(mode: PlayerEngine.Mode) = Unit
    override fun snapshot(): PlayerEngine.Snapshot = PlayerEngine.Snapshot(
        isPlaying = false,
        playbackState = if (items.isEmpty()) PlayerEngine.PlaybackStatus.IDLE else PlayerEngine.PlaybackStatus.READY,
        positionMs = reportedPosition,
        durationMs = 180_000L,
    )
    override fun itemCount(): Int = items.size
    override fun currentIndex(): Int = index
    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)
    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)
    override fun playWhenReady(): Boolean = false
    override fun release() = Unit

    /** 模拟 seek 完成。 */
    fun finishSeek() { reportedPosition = realPosition }
    fun setRealPosition(ms: Long) { reportedPosition = ms }

}
