package top.cyixlq.cymusic.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * PlayerEngine 契约测试：用假引擎验证接口语义，不依赖具体实现。
 *
 * 重点覆盖阶段 5 新增的三个读取方法——它们是 PlaybackCoordinator
 * 不依赖 Media3/VLCJ 的前提。
 */
private class FakeEngine : PlayerEngine {
    private val items = mutableListOf<PlayerEngine.Item>()
    private var index = -1
    private var playing = false

    override fun setListener(listener: PlayerEngine.Listener) {}
    override fun setQueue(
        items: List<PlayerEngine.Item>,
        startIndex: Int,
        playWhenReady: Boolean,
        startPositionMs: Long,
    ) {
        this.items.clear(); this.items.addAll(items)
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
    override fun skipToIndex(index: Int) { this.index = index }
    override fun setMode(mode: PlayerEngine.Mode) {}
    override fun snapshot() = PlayerEngine.Snapshot(isPlaying = playing)
    override fun itemCount(): Int = items.size
    override fun currentIndex(): Int = index
    override fun release() {}

    override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)
    override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)
    override fun playWhenReady(): Boolean = playing
}

private fun item(key: String) = PlayerEngine.Item(
    key = key, uri = "http://x/$key", title = key, artist = "", album = null, cover = null,
)

class PlayerEngineContractTest {

    @Test
    fun itemAtReturnsNullOutOfBounds() {
        val e = FakeEngine()
        e.setQueue(listOf(item("a")), 0)
        assertEquals("a", e.itemAt(0)?.key)
        assertNull(e.itemAt(1))
        assertNull(e.itemAt(-1))
    }

    @Test
    fun currentItemFollowsIndex() {
        val e = FakeEngine()
        e.setQueue(listOf(item("a"), item("b")), 1)
        assertEquals("b", e.currentItem()?.key)
        e.skipToIndex(0)
        assertEquals("a", e.currentItem()?.key)
    }

    @Test
    fun currentItemIsNullOnEmptyQueue() {
        val e = FakeEngine()
        assertNull(e.currentItem())
        assertNull(e.itemAt(0))
    }

    @Test
    fun playWhenReadyReflectsPlayState() {
        val e = FakeEngine()
        e.setQueue(listOf(item("a")), 0, playWhenReady = false)
        assertEquals(false, e.playWhenReady())
        e.play()
        assertEquals(true, e.playWhenReady())
        e.pause()
        assertEquals(false, e.playWhenReady())
    }
}
