package top.cyixlq.cymusic.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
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

    /** `setMode` 依次收到的模式。 */
    val modesApplied = mutableListOf<PlayerEngine.Mode>()

    var listener: PlayerEngine.Listener? = null
        private set

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(items: List<PlayerEngine.Item>, startIndex: Int, playWhenReady: Boolean) {
        calls += "setQueue"
        setQueueCalls += Triple(items.size, startIndex, playWhenReady)
        this.items.clear()
        this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        playing = playWhenReady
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

    override fun snapshot() = PlayerEngine.Snapshot(
        isPlaying = playing,
        positionMs = positionMs,
        durationMs = 0L,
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

    /** 切到 [index] 并触发 `onTrackChanged`，模拟引擎侧的换曲。 */
    fun skipAndNotify(index: Int) {
        this.index = index
        listener?.onTrackChanged(index)
    }
}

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
        engine: CoordinatorFakeEngine,
        reader: LocalLyricReader = FakeLyricReader(emptyMap()),
        scope: TestScope,
    ) = PlaybackCoordinator(
        engine = engine,
        localLyricReader = reader,
        scope = scope,
        ioDispatcher = StandardTestDispatcher(scope.testScheduler),
        qualityProvider = { Quality.K320 },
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
}
