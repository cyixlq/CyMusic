package top.cyixlq.cymusic.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 假引擎：只实现播放协调层第一期用到的读取能力，其余方法空实现。
 *
 * `listener` 由测试触发，用来模拟「引擎切歌了」这个外部事件。
 */
private class CoordinatorFakeEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    private var playing = false

    var listener: PlayerEngine.Listener? = null
        private set

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(items: List<PlayerEngine.Item>, startIndex: Int, playWhenReady: Boolean) {
        this.items.clear()
        this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    }

    override fun replaceItem(index: Int, item: PlayerEngine.Item) { this.items[index] = item }
    override fun append(items: List<PlayerEngine.Item>) { this.items.addAll(items) }
    override fun insertAfter(index: Int, item: PlayerEngine.Item) { this.items.add(index + 1, item) }
    override fun remove(index: Int) { items.removeAt(index) }
    override fun clear() { items.clear(); index = -1 }
    override fun togglePlayPause() { playing = !playing }
    override fun play() { playing = true }
    override fun pause() { playing = false }
    override fun seekTo(positionMs: Long) {}
    override fun skipToNext(): Boolean = false
    override fun skipToPrevious(): Boolean = false
    override fun skipToIndex(index: Int) = skipAndNotify(index)
    override fun setMode(mode: PlayerEngine.Mode) {}
    override fun snapshot() = PlayerEngine.Snapshot(isPlaying = playing)
    override fun itemCount(): Int = items.size
    override fun currentIndex(): Int = index
    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)
    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)
    override fun playWhenReady(): Boolean = playing
    override fun release() {}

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
}
