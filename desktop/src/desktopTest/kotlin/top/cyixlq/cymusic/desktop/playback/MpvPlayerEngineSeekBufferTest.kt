package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import top.cyixlq.cymusic.playback.PlayerEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 回归守卫：`#17 播放快照恢复后点播放从头开始`。
 *
 * ## 缺陷形态
 *
 * 协调层恢复快照的顺序是 `setQueue(items, index, playWhenReady = false)` 之后**立刻**
 * `seekTo(恢复位置)`。而 `MpvPlayerEngine` 的 `setQueue` → `openCurrent` 只是**投递**
 * 一个解析协程（`cymusic://` 要走网络），`setMediaData` 尚未开始。
 *
 * 修复前 `opening` 标志是在 `loadMedia()` 里才置位的，于是这个窗口内进来的 `seekTo`
 * 看到 `opening == false`，直接透传给 mediamp；而此时媒体仍是 Idle，mediamp 只在
 * Ready/Ended 下接受 seek，于是**静默丢弃**。表现精确对应 QA 描述：
 * 界面显示正确的快照进度（那是协调层写进 state 的值），但真实媒体位置是 0，
 * 一点播放就从头开始。
 *
 * ## 为什么不用真实 mediamp
 *
 * 真实验证需要 GUI 会话（见 [MpvPlayerEngineTest] 的说明）。这条缺陷是纯状态机时序，
 * 用「解析被刻意卡住」的解析器就能稳定复现，且能在 CI 里永远跑。
 */
class MpvPlayerEngineSeekBufferTest {

    @Test
    fun seekWhileResolvingIsBufferedInsteadOfDropped() {
        val resolveStarted = CountDownLatch(1)
        val releaseResolve = CountDownLatch(1)
        val engine = MpvPlayerEngine(
            resolveUrl = { item ->
                // 卡住解析，精确模拟「setQueue 已返回、setMediaData 还没开始」的窗口。
                resolveStarted.countDown()
                releaseResolve.await(5, TimeUnit.SECONDS)
                "file:///nonexistent/${item.key}"
            },
        )
        try {
            engine.setQueue(
                listOf(
                    PlayerEngine.Item(
                        key = "kw:1:320k",
                        uri = "cymusic://kw/1?q=320k",
                        title = "快照恢复探针",
                        artist = "",
                        album = null,
                        cover = null,
                    ),
                ),
                startIndex = 0,
                playWhenReady = false,
            )

            // 等解析协程真的启动，此时 setMediaData 一定还没开始 —— 正是缺陷窗口。
            assert(resolveStarted.await(5, TimeUnit.SECONDS)) { "解析器未被调用" }

            // 协调层紧接着就会做的这一次 seek，必须被缓冲。
            engine.seekTo(93_000L)

            // 断言的核心：这次 seek 没有丢。
            assert(engine.pendingSeekMs == 93_000L) {
                "解析窗口内的 seek 必须被缓冲（修复前这里是 null，seek 被 mediamp 静默丢弃）。" +
                    "实际 pendingSeekMs=${engine.pendingSeekMs}"
            }

            // 放行解析，让引擎走完收尾，避免测试结束时留下悬挂协程。
            releaseResolve.countDown()
        } finally {
            releaseResolve.countDown()
            engine.release()
        }
    }

    @Test
    fun seekAfterResolveFailureDoesNotStayStuckInOpening() {
        // 解析失败时必须退出「打开中」。否则 `opening` 永远为 true，
        // 之后所有 seek 都被当「打开期间」无限缓冲，play() 也永远提前返回。
        val engine = MpvPlayerEngine(resolveUrl = { "" })
        try {
            engine.setQueue(
                listOf(
                    PlayerEngine.Item(
                        key = "kw:2:320k",
                        uri = "cymusic://kw/2?q=320k",
                        title = "解析失败探针",
                        artist = "",
                        album = null,
                        cover = null,
                    ),
                ),
                startIndex = 0,
                playWhenReady = false,
            )
            // 等解析失败走完收尾。
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (System.nanoTime() < deadline) {
                engine.seekTo(1_000L)
                // 失败路径会把 seek 立即透传（opening == false），不会进缓冲。
                if (engine.pendingSeekMs == null) return
                Thread.sleep(50)
            }
            throw AssertionError("解析失败后仍停留在「打开中」，seek 被无限缓冲")
        } finally {
            engine.release()
        }
    }
}
