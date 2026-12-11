package top.cyixlq.cymusic.playback

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.ui.PlaybackErrorToasts

/**
 * [PlaybackState.errorSeq] 的语义：**每发生一次用户可见的失败 +1**。
 *
 * 这是「一首歌失败只弹一次；自动切歌后下一首仍失败再弹一次；播放成功不弹」
 * 能精确实现的唯一判据。UI 侧的消费者是 [PlaybackErrorToasts]，
 * 它只看代数是否前进，因此这里只要把「什么时候推进」钉死就够了。
 *
 * 三条规则：
 * 1. [PlaybackCoordinator.reportError] 每次都推进 —— 它代表平台入口**确认放弃**；
 * 2. 引擎 `onError` 在 `engineErrorsAreFinal = true`（桌面）时推进，
 *    `false`（Android，失败可能被降级救回来）时不推进；
 * 3. 播放成功的路径（快照、切歌、队列同步）**不碰**计数器 —— 「成功就不弹」
 *    因此不需要额外的重置逻辑。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackErrorSeqTest {

    /** 最小引擎桩：只实现本测试用到的队列与回调入口。 */
    private class StubEngine : PlayerEngine {
        private val items = mutableListOf<PlayerEngine.Item>()
        private var index = -1
        private var listener: PlayerEngine.Listener? = null

        override fun setListener(listener: PlayerEngine.Listener) { this.listener = listener }
        override fun setQueue(
            items: List<PlayerEngine.Item>,
            startIndex: Int,
            playWhenReady: Boolean,
            startPositionMs: Long,
        ) {
            this.items.clear()
            this.items.addAll(items)
            index = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        }
        override fun replaceItem(index: Int, item: PlayerEngine.Item) { if (index in items.indices) items[index] = item }
        override fun append(items: List<PlayerEngine.Item>) { this.items.addAll(items) }
        override fun insertAfter(index: Int, item: PlayerEngine.Item) {
            items.add((index + 1).coerceIn(0, items.size), item)
        }
        override fun remove(index: Int) {
            if (index !in items.indices) return
            items.removeAt(index)
            if (index < this.index) this.index--
            if (this.index >= items.size) this.index = items.size - 1
        }
        override fun clear() { items.clear(); index = -1 }
        override fun togglePlayPause() = Unit
        override fun play() = Unit
        override fun pause() = Unit
        override fun seekTo(positionMs: Long) = Unit
        override fun skipToNext(): Boolean = false
        override fun skipToPrevious(): Boolean = false
        override fun skipToIndex(index: Int) { this.index = index }
        override fun setMode(mode: PlayerEngine.Mode) = Unit
        override fun snapshot() = PlayerEngine.Snapshot()
        override fun itemCount(): Int = items.size
        /** 按 key/uri 造条目用；只有空地址那条用例需要曲目真的在队列里。 */
        fun queue(vararg entries: PlayerEngine.Item) {
            items.clear(); items.addAll(entries); index = 0
        }
        override fun currentIndex(): Int = index
        override fun itemAt(index: Int): PlayerEngine.Item? = items.getOrNull(index)
        override fun currentItem(): PlayerEngine.Item? = items.getOrNull(index)
        override fun playWhenReady(): Boolean = false
        override fun release() = Unit

        /** 模拟引擎报错（VLC 的 `error` 回调）。 */
        fun emitError(message: String) = listener?.onError(message)

        /** 模拟引擎切歌。 */
        fun emitTrackChanged(index: Int) = listener?.onTrackChanged(index)

        /** 模拟播放/暂停等普通快照。 */
        fun emitSnapshot(snapshot: PlayerEngine.Snapshot) = listener?.onSnapshot(snapshot)
    }

    private fun item(key: String) = PlayerEngine.Item(
        key = key,
        uri = "http://x/$key",
        title = key,
        artist = "",
        album = null,
        cover = null,
    )

    /** 快照存储只需要「读不到、写不炸」，内存实现即可（同 `PlaybackCoordinatorTest`）。 */
    private object EmptyStore : StringStore {
        override fun getString(key: String): String? = null
        override fun putString(key: String, value: String) = Unit
    }

    private fun coordinator(
        engine: StubEngine,
        scope: TestScope,
        engineErrorsAreFinal: Boolean = true,
    ) = PlaybackCoordinator(
        engine = engine,
        localLyricReader = LocalLyricReader { null },
        snapshots = PlaybackSnapshotStore(EmptyStore),
        scope = scope,
        ioDispatcher = StandardTestDispatcher(scope.testScheduler),
        qualityProvider = { Quality.K320 },
        engineErrorsAreFinal = engineErrorsAreFinal,
    )

    // ---- 规则 1：reportError 每次都推进 ----

    /**
     * 用户要求的核心场景：**连续两首坏流、错误文案完全相同**时，必须是两次不同的事件。
     *
     * 这正是 `PlaybackErrorDedupe`（按文案去重）修不好的那一类：VLC 对所有失败都发
     * `VLC 播放失败`，按文案去重会把第二首吞掉。计数器与文案无关，每次失败都变。
     */
    @Test
    fun sameMessageTwiceAdvancesSeqTwice() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this)
        val start = coordinator.state.value.errorSeq

        // 第一首失败。
        coordinator.reportError("VLC 播放失败")
        val afterFirst = coordinator.state.value.errorSeq
        // 自动切到下一首，它也失败了——文案**一模一样**。
        coordinator.reportError("VLC 播放失败")
        val afterSecond = coordinator.state.value.errorSeq

        assertEquals(start + 1, afterFirst, "第一次失败必须推进代数")
        assertEquals(start + 2, afterSecond, "文案相同也必须推进：连续两首坏流要弹两次")
    }

    /**
     * 同一首歌重试再失败也是新的一次：用户确实又经历了一次失败。
     *
     * 判据是「引擎是否自己报过最终失败」而不是「是不是同一首歌」：
     * 重试路径会重新走一遍引擎，`reportError` 每次都是平台入口确认放弃。
     */
    @Test
    fun reportErrorOnRetryAdvancesAgain() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this)

        coordinator.reportError("VLC 播放失败")
        val afterFirst = coordinator.state.value.errorSeq
        coordinator.reportError("VLC 播放失败")
        val afterRetry = coordinator.state.value.errorSeq

        assertEquals(afterFirst + 1, afterRetry)
    }

    /**
     * 引擎报过一次之后，平台入口再 `reportError` 仍算一次新的失败。
     *
     * 桌面：VLC 的 `error` 已经计过一次，但用户又点了一次播放、仍然放不出来——
     * 那次 `playSong` 失败会被宿主包成 `reportError`。两次都是用户可见的独立失败。
     * `reportError` 会归零本曲目的引擎标记，保证后续引擎错误还有资格计数。
     */
    @Test
    fun reportErrorAfterEngineErrorCountsAsNewFailure() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = true)
        val start = coordinator.state.value.errorSeq

        engine.emitError("VLC 播放失败")
        coordinator.reportError("播放失败：歌1（重试仍失败）")
        val afterBoth = coordinator.state.value.errorSeq

        assertEquals(start + 2, afterBoth, "引擎失败一次 + 宿主确认失败一次 = 两次提示")
    }

    // ---- 规则 2：引擎回调按 engineErrorsAreFinal 决定 ----

    /**
     * 桌面（`engineErrorsAreFinal = true`）：引擎 `onError` 就是最终失败。
     *
     * VLC 没有降级链路，这条路径必须推进，否则「自动切歌后第二首坏流」无法观察。
     *
     * **但同一次播放尝试只计一次**：libVLC 对一个坏媒体可能连发多次 `error`
     * （解析、解码各报一次），它们属于同一个失败。旧的 `PlaybackErrorDedupe`
     * 靠文案把这种情况吸收了，换成计数器后由 `engineErrorCountedForCurrentTrack` 表达。
     */
    @Test
    fun repeatedEngineErrorsForOneTrackCountOnce() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = true)
        val start = coordinator.state.value.errorSeq

        engine.emitError("VLC 播放失败")
        val afterFirst = coordinator.state.value.errorSeq
        engine.emitError("VLC 播放失败")
        engine.emitError("VLC 播放失败")
        val afterRepeats = coordinator.state.value.errorSeq

        assertEquals(start + 1, afterFirst)
        assertEquals(afterFirst, afterRepeats, "同一次播放尝试的重复 error 不该重复计数")
        assertEquals("VLC 播放失败", coordinator.state.value.errorMessage)
    }

    /**
     * **核心场景**：一首失败 → 提示；自动切歌后下一首也失败 → 再提示一次。
     *
     * 两首歌的失败文案完全相同（VLC 的常量文案），只靠计数器区分。
     * 切歌会把「本曲目已计数」标记归零，所以下一首的 error 是新的一次。
     */
    @Test
    fun nextTrackFailureCountsAsNewEvent() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1"), item("kw:2")), 0) }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = true)
        val start = coordinator.state.value.errorSeq

        engine.emitError("VLC 播放失败")
        val afterFirstSong = coordinator.state.value.errorSeq
        // 引擎自动前进到下一首（`finished` → `advanceInternal` → `onTrackChanged`）。
        engine.emitTrackChanged(1)
        // 下一首同样是坏流，文案一模一样。
        engine.emitError("VLC 播放失败")
        val afterSecondSong = coordinator.state.value.errorSeq

        assertEquals(start + 1, afterFirstSong, "第一首失败：一次")
        assertEquals(start + 2, afterSecondSong, "切歌后的第二首失败：又一次，不能被合并")
    }

    /**
     * Android（`engineErrorsAreFinal = false`）：引擎错误**可能被降级救回来**，
     * 不该计入代数——否则用户会看到「其实播出来了」却闪了一条失败提示。
     */
    @Test
    fun engineErrorDoesNotAdvanceSeqWhenPlatformHandlesFailures() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = false)
        val start = coordinator.state.value.errorSeq

        engine.emitError("Source error")
        engine.emitError("Source error")

        assertEquals(start, coordinator.state.value.errorSeq, "平台会兜底，中间失败不弹提示")
        // 文案仍然落进状态：平台入口与日志读它。
        assertEquals("Source error", coordinator.state.value.errorMessage)
    }

    /** 降级救不回来时，平台入口调 `reportError` 表达「最终失败」，这次才计数。 */
    @Test
    fun finalFailureAfterPlatformRetriesAdvancesOnce() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1")), 0) }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = false)
        val start = coordinator.state.value.errorSeq

        // 引擎报了三次错（320k → 128k → 放弃），中途都只写文案。
        engine.emitError("Source error")
        engine.emitError("Source error")
        engine.emitError("Source error")
        assertEquals(start, coordinator.state.value.errorSeq, "中途不计数")

        // 全部音质失败，平台入口确认放弃。
        coordinator.reportError("播放失败：歌1（所有音质都拿不到地址）")

        assertEquals(start + 1, coordinator.state.value.errorSeq, "最终失败恰好计一次，不叠加上途的三次")
    }

    // ---- 规则 3：成功的路径不碰计数器 ----

    /**
     * 「播放成功就不弹」：快照、切歌、队列变化都不推进代数。
     *
     * 这条同时保证了「成功会重置」这件事**不需要实现**——计数器不倒退，
     * 下一次失败自然又是一个新值。
     */
    @Test
    fun successfulPlaybackPathsDoNotAdvanceSeq() = runTest {
        val engine = StubEngine().apply { setQueue(listOf(item("kw:1"), item("kw:2")), 0) }
        val coordinator = coordinator(engine, scope = this)
        coordinator.reportError("VLC 播放失败")
        val afterFailure = coordinator.state.value.errorSeq

        engine.emitSnapshot(PlayerEngine.Snapshot(isPlaying = true, positionMs = 1_000L))
        engine.emitTrackChanged(1)
        engine.emitSnapshot(PlayerEngine.Snapshot(isPlaying = true, positionMs = 2_000L))
        coordinator.syncFromEngine()

        assertEquals(afterFailure, coordinator.state.value.errorSeq, "播放成功的路径不该动计数器")
    }

    /** 初始值为 0：一帧都没失败过时，提示层不会凭空弹一条。 */
    @Test
    fun freshStateStartsWithZeroSeq() = runTest {
        val engine = StubEngine()
        val coordinator = coordinator(engine, scope = this)

        assertEquals(0L, coordinator.state.value.errorSeq)
        assertNull(coordinator.state.value.errorMessage)
    }

    // ---- 规则 4：一次失败两处上报，只算一次 ----

    /**
     * **解析失败 → 空地址 → 引擎报错**：一道歌只失败了一次，用户只该看到**一条**提示，
     * 而且要是信息更全的那条（解析原因），不是引擎的常量文案。
     *
     * 这是桌面最常见的失败路径：`DesktopPlaybackHost.resolveItemUrl` 超时/被拒时
     * 返回空串；引擎收到空串后不交给 libVLC、也不报错。若解析侧与引擎侧各自计数，`errorSeq` 会前进两次，
     * 用户先看到「解析播放地址超时：歌名（音质）」，紧接着又闪一条没用的
     * 「VLC 播放失败」。
     *
     * 两条链的约定：
     * - 解析侧 `reportError(message)` **计数并写文案**（只有它知道曲名与原因）；
     * - 引擎对**空地址**曲目的 error 是同一件事的重复上报，编排层直接丢弃。
     */
    @Test
    fun engineErrorOnBlankUriDoesNotCountTwice() = runTest {
        val engine = StubEngine().apply {
            queue(
                PlayerEngine.Item(
                    key = "kw:1:320",
                    uri = "",
                    title = "测试曲目",
                    artist = "",
                    album = null,
                    cover = null,
                ),
            )
        }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = true)
        val start = coordinator.state.value.errorSeq

        // 解析失败：平台入口确认这一次失败（文案带曲名与原因）。
        coordinator.reportError("解析播放地址超时：测试曲目（音质 320k）")
        val afterResolve = coordinator.state.value.errorSeq
        // 引擎随后对同一个空地址报错——桌面 `engineErrorsAreFinal = true`，
        // 但这是同一次失败的第二次上报，不该再计数。
        engine.emitError("VLC 播放失败")
        val afterEngineError = coordinator.state.value.errorSeq

        assertEquals(start + 1, afterResolve, "解析失败本身要计一次")
        assertEquals(afterResolve, afterEngineError, "同一首歌的引擎错误不该让提示再闪一条")
        assertEquals(
            "解析播放地址超时：测试曲目（音质 320k）",
            coordinator.state.value.errorMessage,
            "保留解析侧那条——它带曲名与原因，引擎那句「VLC 播放失败」没有任何诊断价值",
        )
    }

    /**
     * 上一条的**反向守卫**：非空地址的引擎错误照常计数。
     *
     * 空地址的丢弃规则不能顺手把「真正的解码失败」也吞掉，否则桌面上
     * 「自动切歌后第二首坏流再弹一次」就没法观察了。
     */
    @Test
    fun engineErrorOnResolvedUriStillCounts() = runTest {
        val engine = StubEngine().apply {
            queue(
                PlayerEngine.Item(
                    key = "kw:2:320",
                    uri = "https://cdn.example.com/b.flac",
                    title = "另一首",
                    artist = "",
                    album = null,
                    cover = null,
                ),
            )
        }
        val coordinator = coordinator(engine, scope = this, engineErrorsAreFinal = true)
        val start = coordinator.state.value.errorSeq

        engine.emitError("VLC 播放失败")

        assertEquals(start + 1, coordinator.state.value.errorSeq)
        assertEquals("VLC 播放失败", coordinator.state.value.errorMessage)
    }
}
