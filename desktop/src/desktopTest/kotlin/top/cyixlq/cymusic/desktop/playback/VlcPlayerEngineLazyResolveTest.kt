package top.cyixlq.cymusic.desktop.playback

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import top.cyixlq.cymusic.playback.PlayerEngine

/**
 * 懒解析（阶段 9 §5.7）的时序测试。
 *
 * **完全不碰 libVLC**：引擎的播放动作收敛在 [VlcMediaHandle] 上，这里注入一个只记录
 * 调用的替身（[RecordingHandle]），于是「prepare / setTime / play 在什么时候被调用了几次」
 * 可以精确断言。真 libVLC 只能验证「放得出来」，验证不了时序。
 *
 * 每条用例都对应一个已知会出错的地方：
 * 1. 解析期间 `pause()` → 解析完成后不能自动播（用户按了暂停还出声）；
 * 2. 解析期间 `seekTo()` → prepare 之后要落在目标位置（恢复快照/换源保持位置）；
 * 3. 解析结果晚到、用户已切歌 → 旧结果必须丢弃（否则顶掉刚点的那首）；
 * 4. 解析返回空串 → 不交给 libVLC（它会把空 MRL 当工作目录播），按策略前进；
 * 5. 本地 `file://` → 根本不调解析器（调了就会解析成空地址 = 本地歌全放不出来）。
 */
class VlcPlayerEngineLazyResolveTest {

    /** 只记录调用、不做任何播放的假播放器。 */
    private class RecordingHandle : VlcMediaHandle {
        val preparedUris = CopyOnWriteArrayList<String>()
        val setTimes = CopyOnWriteArrayList<Long>()
        val plays = AtomicInteger()
        val pauses = AtomicInteger()
        val resets = AtomicInteger()

        override fun prepare(uri: String) {
            preparedUris += uri
        }

        override fun preparePaused(uri: String): Boolean {
            preparedUris += uri
            return true
        }

        override fun resetMedia() {
            resets.incrementAndGet()
        }

        override fun play() {
            plays.incrementAndGet()
        }

        override fun pause() {
            pauses.incrementAndGet()
        }

        override fun stop() = Unit

        override fun setTime(positionMs: Long) {
            setTimes += positionMs
        }

        override fun playbackStatus(): PlayerEngine.PlaybackStatus = PlayerEngine.PlaybackStatus.IDLE
        override fun isPlaying(): Boolean = false
        override fun time(): Long = 0L
        override fun length(): Long = 0L
    }

    /**
     * 可控的解析器：进入后立刻放行 [invoked]，然后阻塞到 [gate] 打开才返回。
     *
     * 这样就有一个确定的「解析已发起、结果还没回来」的窗口，pause / seek / 切歌
     * 都能精确落在这个窗口里，而不是靠 sleep 猜。
     */
    private class GatedResolver(private val url: String) {
        val calls = AtomicInteger()
        val gate = CountDownLatch(1)
        val invoked = CountDownLatch(1)

        fun resolve(@Suppress("UNUSED_PARAMETER") item: PlayerEngine.Item): String {
            calls.incrementAndGet()
            invoked.countDown()
            gate.await(10, TimeUnit.SECONDS)
            return url
        }
    }

    private fun item(key: String, uri: String, title: String = key): PlayerEngine.Item =
        PlayerEngine.Item(
            key = key,
            uri = uri,
            title = title,
            artist = "",
            album = null,
            cover = null,
            // key 用 `平台:ID:音质`，与 PlaybackCoordinator.buildItem 一致；
            // 解析器读的是 extras，这里给一份完整的，贴近真实。
            extras = mapOf(
                "top.cyixlq.cymusic.extra.PLATFORM" to key.substringBefore(':'),
                "top.cyixlq.cymusic.extra.SONG_ID" to key.split(':').getOrElse(1) { "0" },
                "top.cyixlq.cymusic.extra.QUALITY" to key.substringAfterLast(':', "320k"),
            ),
        )

    private fun newEngine(
        handle: RecordingHandle,
        resolver: ((PlayerEngine.Item) -> String)?,
    ): VlcPlayerEngine = VlcPlayerEngine(resolveUrl = resolver).also { it.attachTestHandle(handle) }

    private fun awaitTrue(what: String, timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            if (predicate()) return
            Thread.sleep(10)
        }
        throw AssertionError("等待超时（${timeoutMs}ms）：$what")
    }

    /** 1. 解析期间 pause() → 解析完成后不 play()，并且落在暂停态。 */
    @Test
    fun pauseDuringResolutionSuppressesPlayAfterPrepare() {
        val handle = RecordingHandle()
        val resolver = GatedResolver("https://cdn.example.com/a.flac")
        val engine = newEngine(handle, resolver::resolve)
        try {
            engine.setQueue(listOf(item("kw:1:320", "cymusic://kw/1?q=320k")), 0, playWhenReady = true)
            // 解析已经开始（进了解析线程），但结果还没回来。
            assert(resolver.invoked.await(5, TimeUnit.SECONDS)) { "解析应在解析线程上发起" }
            assert(handle.preparedUris.isEmpty()) { "解析完成前不该 prepare" }

            engine.pause()
            resolver.gate.countDown()

            awaitTrue("prepare 完成") { handle.preparedUris.isNotEmpty() }
            // 给后续的 play/pause 一点时间落定（applyPrepared 里只有一次判断）。
            Thread.sleep(150)
            assert(handle.plays.get() == 0) {
                "解析期间已 pause，完成后不该 play()，实际 play ${handle.plays.get()} 次"
            }
            assert(handle.pauses.get() >= 1) {
                "应明确落到暂停态（prepare 后 pause），实际 ${handle.pauses.get()} 次"
            }
            assert(!engine.playWhenReady()) { "暂停意图不该被解析完成覆盖" }
        } finally {
            resolver.gate.countDown()
            engine.release()
        }
    }

    /** 2. 解析期间 seekTo(30_000) → prepare 之后 setTime(30_000) 恰好一次。 */
    @Test
    fun seekDuringResolutionIsAppliedAfterPrepareOnce() {
        val handle = RecordingHandle()
        val resolver = GatedResolver("https://cdn.example.com/a.flac")
        val engine = newEngine(handle, resolver::resolve)
        try {
            engine.setQueue(listOf(item("kw:1:320", "cymusic://kw/1?q=320k")), 0, playWhenReady = true)
            assert(resolver.invoked.await(5, TimeUnit.SECONDS)) { "解析应在解析线程上发起" }

            // 这一条来自恢复快照：prepare 之前 VLC 会丢弃 setTime，必须先记下。
            engine.seekTo(30_000)
            assert(handle.setTimes.isEmpty()) { "解析完成前不该把 setTime 打到还没换掉的媒体上" }

            resolver.gate.countDown()
            awaitTrue("prepare 完成") { handle.preparedUris.isNotEmpty() }
            awaitTrue("setTime 被调用") { handle.setTimes.isNotEmpty() }
            Thread.sleep(150)
            assert(handle.setTimes.toList() == listOf(30_000L)) {
                "prepare 后应恰好应用一次 seek(30_000)，实际 ${handle.setTimes}"
            }
            assert(handle.preparedUris.single() == "https://cdn.example.com/a.flac") {
                "prepare 的应是解析出来的地址，实际 ${handle.preparedUris}"
            }
        } finally {
            resolver.gate.countDown()
            engine.release()
        }
    }

    /** 3. 解析结果晚到、用户已切到另一项 → A 的地址永不 prepare。 */
    @Test
    fun staleResultIsDroppedWhenUserSwitchesTrack() {
        val handle = RecordingHandle()
        val firstGate = CountDownLatch(1)
        val firstStarted = CountDownLatch(1)
        // A 会一直卡住直到我们放行；B 立即返回。
        val resolver: (PlayerEngine.Item) -> String = { it ->
            when (it.key) {
                "kw:1:320" -> {
                    firstStarted.countDown()
                    firstGate.await(10, TimeUnit.SECONDS)
                    "https://cdn.example.com/STALE.flac"
                }
                else -> "https://cdn.example.com/b.flac"
            }
        }
        val engine = newEngine(handle, resolver)
        try {
            engine.setQueue(
                listOf(
                    item("kw:1:320", "cymusic://kw/1?q=320k"),
                    item("kw:2:320", "cymusic://kw/2?q=320k"),
                ),
                0,
                playWhenReady = true,
            )
            assert(firstStarted.await(5, TimeUnit.SECONDS)) { "第一首的解析应已开始" }

            // 用户点了第 2 首：它的解析立刻完成（同一单线程执行器，排在 A 之后）。
            engine.skipToIndex(1)
            // B 的任务排在同一单线程执行器里、在 A 之后：先放行 A，B 才能跑起来。
            // （A 的结果此时已被 resolveSeq 判废，不会 prepare。）
            firstGate.countDown()
            awaitTrue("第二首 prepare 完成") { handle.preparedUris.isNotEmpty() }
            Thread.sleep(300)

            val uris = handle.preparedUris.toList()
            assert(uris.none { it.contains("STALE") }) { "过期的解析结果不该被 prepare，实际 $uris" }
            assert(uris.single() == "https://cdn.example.com/b.flac") {
                "只该 prepare 用户真正切到的那一首，实际 $uris"
            }
        } finally {
            firstGate.countDown()
            engine.release()
        }
    }

    /** 4. 解析返回空串 → 不 prepare，走空地址分支；允许前进时越到下一项。 */
    @Test
    fun resolvedToBlankNeverPreparesAndAdvancesWhenAllowed() {
        val handle = RecordingHandle()
        val resolver: (PlayerEngine.Item) -> String = { "" }
        val engine = newEngine(handle, resolver)
        val trackChanges = CopyOnWriteArrayList<Int>()
        try {
            engine.setListener(object : PlayerEngine.Listener {
                override fun onTrackChanged(index: Int) { trackChanges += index }
            })
            engine.setQueue(
                listOf(
                    item("kw:1:320", "cymusic://kw/1?q=320k"),
                    item("kw:2:320", "cymusic://kw/2?q=320k"),
                ),
                0,
                playWhenReady = true,
            )
            // 两项都解析成空串：应各自走空地址分支、越过对方，最终停下。
            awaitTrue("越过空地址（当前项应已推进）") {
                trackChanges.contains(1) && !engine.playWhenReady()
            }
            Thread.sleep(200)
            assert(handle.preparedUris.isEmpty()) {
                "空地址绝不交给 libVLC（它会把空 MRL 当工作目录播），实际 prepare 了 ${handle.preparedUris}"
            }
            assert(handle.plays.get() == 0) { "空地址不该起播，实际 play ${handle.plays.get()} 次" }
            assert(handle.resets.get() >= 1) { "空地址分支要 reset 掉上一条媒体" }
            assert(!engine.playWhenReady()) { "整队都解析不出来时不该留下播放意图" }
        } finally {
            engine.release()
        }
    }

    /**
     * 4b. 解析返回空串但**不允许**前进（换源失败）→ 停在原地。
     *
     * `switchSource` 的语义是「换源失败停在原地、保留失败文案」，不能把用户甩到下一首。
     */
    @Test
    fun resolvedToBlankStaysPutWhenAdvanceNotAllowed() {
        val handle = RecordingHandle()
        val engine = newEngine(handle) { "" }
        try {
            engine.setQueue(
                listOf(
                    item("kw:1:320", "cymusic://kw/1?q=320k"),
                    item("kw:2:320", "cymusic://kw/2?q=320k"),
                ),
                0,
                playWhenReady = true,
            )
            // 模拟换源：替换当前项（引擎内部以 autoAdvanceOnBlank=false 重播），
            // 紧接着协调层还会 skipToIndex 一次——两者都要停在原地。
            engine.replaceItem(0, item("tx:1:320", "cymusic://tx/1?q=320k"))
            engine.skipToIndex(0)
            Thread.sleep(400)
            assert(engine.currentIndex() == 0) { "换源失败必须停在原地，实际到 ${engine.currentIndex()}" }
            assert(handle.preparedUris.isEmpty()) { "空地址不该交给 libVLC，实际 ${handle.preparedUris}" }
        } finally {
            engine.release()
        }
    }

    /**
     * 4c. 换源保持位置：`replaceItem` → `seekTo(原位置)` → `skipToIndex` 只解析一次、
     *     prepare 一次，并且位置落在原处。
     *
     * 这是 `PlaybackCoordinator.switchSource` 的实际调用序列。懒解析下它有个坑：
     * 后一次 `skipToIndex` 若当成全新的一首，会清掉 `pendingSeekMs`（位置丢了）
     * 并把 `autoAdvanceOnBlank` 恢复成默认的 true。这条用例把「位置不丢」钉住。
     */
    @Test
    fun switchSourceKeepsPositionAndResolvesOnce() {
        val handle = RecordingHandle()
        val calls = AtomicInteger()
        val resolver: (PlayerEngine.Item) -> String = {
            calls.incrementAndGet()
            "https://cdn.example.com/switched.flac"
        }
        val engine = newEngine(handle, resolver)
        try {
            // 起播原来的那一首（本地文件，不解析，直接 prepare），再拖到 42 秒。
            engine.setQueue(listOf(item("kw:1:320", "file:///C:/Music/a.flac")), 0, playWhenReady = true)
            engine.seekTo(42_000)
            awaitTrue("原曲目 prepare 完成") { handle.preparedUris.isNotEmpty() }

            val replacement = item("tx:1:320", "cymusic://tx/1?q=320k")
            // 与 switchSource 完全同序：replaceItem → skipToIndex → seekTo。
            engine.replaceItem(0, replacement)
            engine.seekTo(42_000)
            engine.skipToIndex(0)

            awaitTrue("换源后 prepare 完成") { handle.preparedUris.size >= 2 }
            Thread.sleep(200)

            assert(calls.get() == 1) { "同一首只该解析一次，实际 ${calls.get()} 次" }
            assert(handle.preparedUris.toList() ==
                listOf("file:///C:/Music/a.flac", "https://cdn.example.com/switched.flac")) {
                "每首歌只该 prepare 一次（skipToIndex 不能把换源那一首再 prepare 一遍），" +
                    "实际 ${handle.preparedUris}"
            }
            // setTime 只在换源后的新媒体上应用一次，位置是用户原来那处。
            assert(handle.setTimes.filter { it == 42_000L }.size == 2) {
                "换源前后都应有 42 秒的 seek（原曲目一次、换源后一次），实际 ${handle.setTimes}"
            }
            assert(engine.currentIndex() == 0) { "换源应停在原地，实际 ${engine.currentIndex()}" }
        } finally {
            engine.release()
        }
    }

    /** 5. 本地 `file://` 从不进解析器，原样交给 libVLC。 */
    @Test
    fun localFileIsNeverResolved() {
        val handle = RecordingHandle()
        val calls = AtomicInteger()
        val engine = newEngine(handle) {
            calls.incrementAndGet()
            "https://cdn.example.com/should-not-happen.flac"
        }
        try {
            engine.setQueue(
                listOf(item("local:3:320", "file:///C:/Music/a.flac")),
                0,
                playWhenReady = true,
            )
            awaitTrue("本地文件被 prepare") { handle.preparedUris.isNotEmpty() }
            Thread.sleep(150)
            assert(calls.get() == 0) { "本地文件不该走解析，实际调了 ${calls.get()} 次" }
            assert(handle.preparedUris.single() == "file:///C:/Music/a.flac") {
                "file:// 必须原样交给 libVLC，实际 ${handle.preparedUris}"
            }
        } finally {
            engine.release()
        }
    }
}
