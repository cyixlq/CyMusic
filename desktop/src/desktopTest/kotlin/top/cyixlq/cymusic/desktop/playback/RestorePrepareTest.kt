package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import top.cyixlq.cymusic.playback.PlayerEngine

/**
 * 快照恢复用 `startPaused`：加载出时长、停在暂停态、**从不进入播放**。
 *
 * 这是 vlcj 的原生「预加载」能力（`MediaApi.startPaused`）。实测三种方式：
 *
 * | 方式 | 本地 file:// | 网络 http(s):// | 状态 |
 * |------|-------------|----------------|------|
 * | prepare + pause | length=-1 | length=-1 | STOPPED，媒体没加载 |
 * | parse() | ✅ 282ms | ❌ 10s 仍 -1 | NOTHING_SPECIAL |
 * | **startPaused** | ✅ 282ms | ✅ 2s | **PAUSED, playing=false** |
 *
 * 所以恢复路径既拿得到时长，又不会让播放按钮闪。
 */
class RestorePrepareTest {

    /** 记录调用；`startPaused` 成功后媒体即可用（模拟真实行为）。 */
    private class RecordingHandle : VlcMediaHandle {
        val calls = CopyOnWriteArrayList<String>()
        private val playing = AtomicBoolean(false)
        private val length = AtomicLong(0L)

        override fun prepare(uri: String) { calls += "prepare" }

        override fun preparePaused(uri: String): Boolean {
            calls += "preparePaused"
            // 真实 VLC：startPaused 之后媒体已加载，时长可用，但仍处于暂停。
            length.set(175_529L)
            playing.set(false)
            return true
        }

        override fun resetMedia() { calls += "reset" }
        override fun play() { calls += "play"; playing.set(true) }
        override fun pause() { calls += "pause"; playing.set(false) }
        override fun stop() { calls += "stop"; playing.set(false) }
        override fun setTime(positionMs: Long) { calls += "setTime($positionMs)" }
        override fun playbackStatus() = PlayerEngine.PlaybackStatus.IDLE
        override fun isPlaying() = playing.get()
        override fun time() = 0L
        override fun length() = length.get()
    }

    private fun item() = PlayerEngine.Item(
        key = "kw:1:320k",
        uri = "file:///D:/Music/a.flac",
        title = "a", artist = "", album = null, cover = null,
    )

    /**
     * 恢复：走 `preparePaused`（不是 `prepare`），且**不调 play / pause**。
     */
    @Test
    fun restoreUsesStartPausedAndNeverPlays() {
        val handle = RecordingHandle()
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = false)
            Thread.sleep(300)

            check(handle.calls.contains("preparePaused")) {
                "恢复必须用 startPaused 才能既拿到时长又不播放，实际：${handle.calls}"
            }
            check(handle.calls.none { it == "prepare" }) {
                "恢复不该走普通的 prepare（它不解析时长），实际：${handle.calls}"
            }
            check(handle.calls.none { it == "play" }) {
                "恢复不能启动播放（否则按钮会闪），实际：${handle.calls}"
            }
            check(handle.calls.none { it == "pause" }) {
                "恢复没有播放，也不需要 pause，实际：${handle.calls}"
            }
        } finally {
            engine.release()
        }
    }

    /** 恢复后的快照必须带出真实时长，UI 才不会显示 00:00。 */
    @Test
    fun restoreReportsDuration() {
        val handle = RecordingHandle()
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = false)
            Thread.sleep(300)

            check(engine.snapshot().durationMs == 175_529L) {
                "恢复后快照必须有时长，实际 ${engine.snapshot().durationMs}"
            }
            check(!engine.snapshot().isPlaying) { "恢复后不能处于播放态" }
        } finally {
            engine.release()
        }
    }

    /** 恢复的位置要落到播放器上（此时已 PAUSED，setTime 直接生效）。 */
    @Test
    fun restoreSeeksToSavedPosition() {
        val handle = RecordingHandle()
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = false)
            engine.seekTo(94_000L)
            Thread.sleep(400)

            check(handle.calls.contains("setTime(94000)")) {
                "恢复位置必须下发到播放器，实际：${handle.calls}"
            }
        } finally {
            engine.release()
        }
    }

    /** 正常播放仍然走 `prepare` + `play`，不受恢复逻辑影响。 */
    @Test
    fun normalPlayStillUsesPrepareAndPlay() {
        val handle = RecordingHandle()
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = true)
            Thread.sleep(300)

            check(handle.calls.contains("prepare")) { "正常播放用 prepare，实际：${handle.calls}" }
            check(handle.calls.contains("play")) { "正常播放必须 play，实际：${handle.calls}" }
            check(handle.calls.none { it == "preparePaused" }) {
                "正常播放不该用 startPaused，实际：${handle.calls}"
            }
        } finally {
            engine.release()
        }
    }
}
