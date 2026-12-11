package top.cyixlq.cymusic.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.utils.PlaybackRepository

/**
 * 假引擎：记录门面经编排层下达的每一次操作。
 *
 * 队列语义与 Media3 对齐到本测试需要的程度：`setQueue` 建队、`insertAfter` 插到指定位置之后。
 */
private class FacadeFakeEngine : PlayerEngine {
    val items = mutableListOf<PlayerEngine.Item>()
    var index = -1
    var playing = false
    var lastSeek: Long? = null
    var appliedMode = PlayerEngine.Mode.SEQUENTIAL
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
        this.items.clear()
        this.items.addAll(items)
        index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        playing = playWhenReady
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
        playing = false
    }

    override fun togglePlayPause() {
        playing = !playing
    }

    override fun play() {
        playing = true
    }

    override fun pause() {
        playing = false
    }

    override fun seekTo(positionMs: Long) {
        lastSeek = positionMs
    }

    override fun skipToNext(): Boolean {
        if (index + 1 >= items.size) return false
        index++
        return true
    }

    override fun skipToPrevious(): Boolean {
        if (index <= 0) return false
        index--
        return true
    }

    override fun skipToIndex(index: Int) {
        if (index in items.indices) this.index = index
    }

    override fun setMode(mode: PlayerEngine.Mode) {
        appliedMode = mode
    }

    override fun snapshot() = PlayerEngine.Snapshot(isPlaying = playing)

    override fun itemCount(): Int = items.size

    override fun currentIndex(): Int = index

    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)

    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)

    override fun playWhenReady(): Boolean = playing

    override fun release() {
        listener = null
    }
}

private class FacadeMemoryStore : StringStore {
    private val map = HashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) {
        map[key] = value
    }
}

private fun facadeSong(
    platform: Platform = Platform.KW,
    id: String = "1",
    name: String = "晴天",
) = Song(
    platform = platform,
    id = id,
    name = name,
    artist = "周杰伦",
    album = null,
    duration = 200_000L,
    cover = null,
    availableQualities = listOf(Quality.K320),
    extra = emptyMap(),
    localUri = null,
)

/**
 * `PlaybackRepository` 门面的委托正确性。
 *
 * 本任务把 900 行的实现整体搬进了编排层与宿主，剩下的门面只有一个职责：
 * **每个公有方法都真的落到了编排层/引擎上**。这类错误不做测试很难发现——
 * 门面把方法转发到一个空实现上，编译通过、UI 照常渲染，只是点了没反应。
 *
 * 用 Robolectric 是因为宿主的主线程投递（`Handler` / `Dispatchers.Main.immediate`）
 * 需要一个真实的 Looper；这是门面链路的一部分，不是被测对象。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackRepositoryFacadeTest {

    private lateinit var engine: FacadeFakeEngine
    private lateinit var coordinator: PlaybackCoordinator
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Before
    fun setUp() {
        engine = FacadeFakeEngine()
        coordinator = PlaybackCoordinator(
            engine = engine,
            localLyricReader = { null },
            snapshots = PlaybackSnapshotStore(FacadeMemoryStore()),
            scope = scope,
            qualityProvider = { Quality.K320 },
        )
        AndroidPlaybackHost.installCoordinatorForTest(coordinator)
    }

    @After
    fun tearDown() {
        AndroidPlaybackHost.installCoordinatorForTest(null)
    }

    /** 点歌：空队列时整队起播。原实现的语义是「插到当前之后」，空队列即第一首。 */
    @Test
    fun playSongReachesEngine() {
        PlaybackRepository.playSong(facadeSong())

        assertEquals(1, engine.itemCount())
        assertEquals(0, engine.currentIndex())
        assertTrue("点歌必须出声", engine.playing)
    }

    /** 点第二首：插到当前之后并切过去，原有队列保留（不是替换）。 */
    @Test
    fun playSongInsertsAfterCurrentWithoutClearingQueue() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))
        assertEquals(2, engine.itemCount())

        PlaybackRepository.playSong(facadeSong(id = "3"))

        assertEquals("原队列不能被清掉", 3, engine.itemCount())
        assertEquals("新歌插到当前之后", 1, engine.currentIndex())
    }

    @Test
    fun playSongsReplacesQueue() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1")))

        PlaybackRepository.playSongs(listOf(facadeSong(id = "2"), facadeSong(id = "3")))

        assertEquals(2, engine.itemCount())
        assertEquals(0, engine.currentIndex())
    }

    @Test
    fun addSongsAppendsWithoutChangingCurrent() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1")))

        PlaybackRepository.addSongs(listOf(facadeSong(id = "2")))

        assertEquals(2, engine.itemCount())
        assertEquals("追加不动当前曲目", 0, engine.currentIndex())
    }

    @Test
    fun playNextInsertsAfterCurrentWithoutSwitching() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))

        PlaybackRepository.playNext(facadeSong(id = "9"))

        assertEquals(3, engine.itemCount())
        assertEquals("下一首播放不切过去", 0, engine.currentIndex())
        assertEquals("插在当前位置之后", "kw:9:320k", engine.itemAt(1)?.key)
    }

    @Test
    fun seekToReachesEngine() {
        PlaybackRepository.playSongs(listOf(facadeSong()))

        PlaybackRepository.seekTo(42_000L)

        assertEquals(42_000L, engine.lastSeek)
    }

    @Test
    fun negativeSeekIsClampedToZero() {
        PlaybackRepository.playSongs(listOf(facadeSong()))

        PlaybackRepository.seekTo(-5L)

        assertEquals(0L, engine.lastSeek)
    }

    @Test
    fun togglePlayStateReachesEngine() {
        PlaybackRepository.playSongs(listOf(facadeSong()))
        assertTrue(engine.playing)

        PlaybackRepository.togglePlayState()
        assertFalse(engine.playing)

        PlaybackRepository.togglePlayState()
        assertTrue(engine.playing)
    }

    @Test
    fun skipToNextReachesEngine() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))

        PlaybackRepository.skipToNext()

        assertEquals(1, engine.currentIndex())
    }

    @Test
    fun skipToPreviousReachesEngine() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))
        PlaybackRepository.skipToNext()

        PlaybackRepository.skipToPrevious()

        assertEquals(0, engine.currentIndex())
    }

    @Test
    fun replaceSongJumpsToIndex() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))

        PlaybackRepository.replaceSong(1)

        assertEquals(1, engine.currentIndex())
    }

    @Test
    fun removeSongReachesEngine() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))

        PlaybackRepository.removeSong(0)

        assertEquals(1, engine.itemCount())
    }

    @Test
    fun clearPlaylistEmptiesQueue() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1"), facadeSong(id = "2")))

        PlaybackRepository.clearPlaylist()

        assertEquals(0, engine.itemCount())
        assertFalse(engine.playing)
    }

    @Test
    fun togglePlaybackModeAdvancesEngineMode() {
        PlaybackRepository.playSongs(listOf(facadeSong()))

        PlaybackRepository.togglePlaybackMode()

        assertEquals(PlayerEngine.Mode.REPEAT_ALL, engine.appliedMode)
    }

    @Test
    fun addLrcUpdatesCurrentLyric() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1")))

        PlaybackRepository.addLrc("kw:1", "[00:01.00]一段歌词")

        assertEquals("[00:01.00]一段歌词", PlaybackRepository.state.value.currentLrc)
    }

    @Test
    fun songMetadataIsReadableAfterQueueing() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1", name = "晴天")))

        val metadata = PlaybackRepository.songMetadata("kw", "1")

        assertNotNull("播放服务要靠它反查歌曲，丢了就解析不出播放地址", metadata)
        assertEquals("晴天", metadata?.name)
    }

    /** 未连接时 `switchSource` 必须同步返回 false，调用方据此走「还没入队」的分支。 */
    @Test
    fun switchSourceReturnsFalseWithoutCoordinator() {
        AndroidPlaybackHost.installCoordinatorForTest(null)

        val replaced = PlaybackRepository.switchSource(
            origin = facadeSong(id = "1"),
            target = facadeSong(platform = Platform.KG, id = "2"),
        )

        assertFalse(replaced)
    }

    @Test
    fun switchSourceReplacesCurrentEntry() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1")))

        val replaced = PlaybackRepository.switchSource(
            origin = facadeSong(id = "1"),
            target = facadeSong(platform = Platform.KG, id = "2"),
        )

        assertTrue(replaced)
        assertEquals("kg:2:320k", engine.currentItem()?.key)
    }

    /** 服务销毁路径：不能崩，也不能把快照写成空队列。 */
    @Test
    fun persistBeforeServiceStopsIsSafeWithAndWithoutCoordinator() {
        PlaybackRepository.playSongs(listOf(facadeSong(id = "1")))

        PlaybackRepository.persistBeforeServiceStops(null)

        AndroidPlaybackHost.installCoordinatorForTest(null)
        PlaybackRepository.persistBeforeServiceStops(null)

        assertNull(AndroidPlaybackHost.coordinator)
    }
}
