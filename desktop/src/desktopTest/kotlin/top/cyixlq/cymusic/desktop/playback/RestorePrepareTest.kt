package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import top.cyixlq.cymusic.playback.PlayerEngine
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * 快照恢复时**必须先 play 再 pause**，否则 VLC 不解析时长。
 *
 * 实测（bundled libVLC 3.0.24）：
 * ```
 * prepare -> pause                                  length = -1     state = STOPPED
 * prepare -> play（等 length 就绪）-> pause -> seek  length = 175529 state = PAUSED
 * ```
 * 前者就是「恢复后 01:34/00:00、进度条画满」的成因：媒体根本没加载，duration 恒为 0。
 *
 * 本测试用可控的假播放器复现这个时序，断言：
 * 1. 恢复路径调了 play（不是直接 pause）；
 * 2. seek 发生在 pause **之后**（VLC 在媒体就绪前会丢弃 setTime）；
 * 3. 正常播放路径不受影响（仍然直接 play）。
 */
class RestorePrepareTest {

    /** 复现 VLC 的真实行为：prepare 后不 play 就没有时长；play 之后才有。 */
    private class ModelingHandle : VlcMediaHandle {
        val calls = CopyOnWriteArrayList<String>()
        val setTimes = CopyOnWriteArrayList<Long>()
        private val playing = AtomicBoolean(false)
        private val prepared = AtomicBoolean(false)
        private val length = AtomicLong(0L)

        override fun prepare(uri: String) {
            calls += "prepare"
            prepared.set(true)
            length.set(0L)          // 未 play 前没有时长
        }

        override fun resetMedia() { calls += "reset" }

        override fun play() {
            calls += "play"
            playing.set(true)
            // 模拟：play 之后媒体才被解析出时长
            length.set(175_529L)
        }

        override fun pause() {
            calls += "pause"
            playing.set(false)
        }

        override fun stop() { calls += "stop"; playing.set(false) }

        override fun setTime(positionMs: Long) {
            calls += "setTime($positionMs)"
            setTimes += positionMs
        }

        override fun playbackStatus(): PlayerEngine.PlaybackStatus =
            if (playing.get()) PlayerEngine.PlaybackStatus.READY else PlayerEngine.PlaybackStatus.IDLE

        override fun isPlaying(): Boolean = playing.get()
        override fun time(): Long = if (prepared.get()) 1L else 0L
        override fun length(): Long = length.get()
    }

    private fun engineWith(handle: ModelingHandle): VlcPlayerEngine =
        VlcPlayerEngine().also { it.attachTestHandle(handle) }

    private fun item() = PlayerEngine.Item(
        key = "kw:1:320k",
        uri = "file:///D:/Music/a.flac",
        title = "a", artist = "", album = null, cover = null,
    )

    /**
     * 恢复路径（playWhenReady = false）：必须 play 拉起媒体，再 pause，再 seek。
     */
    @Test
    fun restorePlaysFirstSoDurationLoadsThenPausesAndSeeks() {
        val handle = ModelingHandle()
        val engine = engineWith(handle)
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = false)
            // 时序与 `PlaybackCoordinator.restoreFromSnapshot` 一致：
            // setQueue 先跑完恢复流程（play → 等时长 → pause），随后才 seek。
            engine.seekTo(94_000L)

            Thread.sleep(600)

            check(handle.calls.contains("play")) {
                "恢复路径必须先 play 把媒体拉起来，实际调用序列：${handle.calls}"
            }
            val pauseAt = handle.calls.indexOf("pause")
            check(pauseAt >= 0) { "恢复路径必须 pause，实际：${handle.calls}" }
            val seekAt = handle.calls.indexOfFirst { it.startsWith("setTime") }
            check(seekAt >= 0) { "恢复后必须应用 seek，实际：${handle.calls}" }
            check(seekAt > pauseAt) {
                "seek 必须在 pause 之后（媒体就绪前 VLC 会丢弃 setTime），实际：${handle.calls}"
            }
            check(handle.setTimes.single() == 94_000L) {
                "seek 应落在快照位置 94000，实际：${handle.setTimes}"
            }
            check(handle.length() > 0L) {
                "媒体应已加载出时长，实际 length=${handle.length()}"
            }
        } finally {
            engine.release()
        }
    }

    /**
     * 正常播放（playWhenReady = true）：保持原行为，直接 play，不额外 pause。
     */
    @Test
    fun normalPlayDoesNotPauseAfterPlaying() {
        val handle = ModelingHandle()
        val engine = engineWith(handle)
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = true)
            Thread.sleep(400)

            check(handle.calls.contains("play")) { "正常播必须 play，实际：${handle.calls}" }
            check(handle.calls.none { it == "pause" }) {
                "正常播放不应额外 pause，实际：${handle.calls}"
            }
        } finally {
            engine.release()
        }
    }
}
