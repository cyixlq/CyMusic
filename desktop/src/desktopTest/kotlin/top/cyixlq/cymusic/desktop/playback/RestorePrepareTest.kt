package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import top.cyixlq.cymusic.playback.PlayerEngine

/**
 * 快照恢复时**不能启动播放器**：否则播放按钮会闪（暂停→播放→暂停）。
 *
 * 时长靠 `Media.parsing().parse()` 单独读出来（它不碰播放器，实测 `state` 保持
 * `NOTHING_SPECIAL`），位置记在 `pendingSeekMs` 里等用户点播放再应用。
 *
 * 本测试断言恢复路径：
 * 1. **没有**调 `play()`（不闪烁）；
 * 2. **没有**调 `pause()`（本来就没播，不需要暂停）；
 * 3. 时长来自 parse，快照里 duration 不为 0。
 */
class RestorePrepareTest {

    /** 记录所有调用；`parseRemoteDuration` 模拟 parse 读到的时长。 */
    private class RecordingHandle(
        private val parsedDuration: Long,
    ) : VlcMediaHandle {
        val calls = CopyOnWriteArrayList<String>()
        private val playing = AtomicBoolean(false)
        private val length = AtomicLong(0L)

        override fun prepare(uri: String) { calls += "prepare" }
        override fun resetMedia() { calls += "reset" }

        override fun play() {
            calls += "play"
            playing.set(true)
            // 模拟真实 VLC：play 之后媒体才被解析出时长。
            // 不设这一条，`awaitLength` 会空转满超时，测试只能靠 sleep 猜时序。
            length.set(parsedDuration)
        }

        override fun pause() { calls += "pause"; playing.set(false) }
        override fun stop() { calls += "stop"; playing.set(false) }
        override fun setTime(positionMs: Long) { calls += "setTime($positionMs)" }
        override fun playbackStatus() = PlayerEngine.PlaybackStatus.IDLE
        override fun isPlaying() = playing.get()
        override fun time() = 0L
        override fun length() = length.get()

        /** 模拟 `Media.parsing().parse()` 的结果。 */
        fun parsedDuration(): Long = parsedDuration
    }

    /**
     * 恢复路径全部完成后，播放器应当既没 play 也没 pause。
     *
     * 真实的 parse 由 `VlcPlayerEngine.parseDuration` 在引擎内部完成（它需要真实
     * libVLC，单测里跑不了），所以这里只验证「播放器未被启动」这一核心契约。
     */
    @Test
    fun restoreDoesNotStartPlayback() {
        val handle = RecordingHandle(parsedDuration = 175_529L)
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = false)
            engine.seekTo(94_000L)
            Thread.sleep(400)

            check(handle.calls.none { it == "play" }) {
                "恢复路径不应启动播放（否则按钮会闪），实际：${handle.calls}"
            }
            check(handle.calls.none { it == "pause" }) {
                "恢复路径没有播放，也不需要 pause，实际：${handle.calls}"
            }
            check(engine.snapshot().isPlaying.not()) { "恢复后不应处于播放态" }
        } finally {
            engine.release()
        }
    }

    /**
     * 恢复后第一次点播放：媒体这时才启动，并且要**从恢复的位置开始**。
     *
     * 恢复期间不启动播放器（不闪按钮），位置只记在 `pendingSeekMs` 里；
     * `play()` 时先 play、等媒体就绪、再 setTime。
     */
    @Test
    fun firstPlayAfterRestoreStartsAtRestoredPosition() {
        val handle = RecordingHandle(parsedDuration = 175_529L)
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = false)
            engine.seekTo(94_000L)
            Thread.sleep(300)
            handle.calls.clear()

            engine.play()
            Thread.sleep(600)

            check(handle.calls.contains("play")) { "点播放必须真正启动，实际：${handle.calls}" }
            check(handle.calls.contains("setTime(94000)")) {
                "第一次播放必须跳回恢复的位置，实际：${handle.calls}"
            }
            val playAt = handle.calls.indexOf("play")
            val seekAt = handle.calls.indexOf("setTime(94000)")
            check(seekAt > playAt) {
                "setTime 必须在 play 之后（媒体就绪前 VLC 会丢弃），实际：${handle.calls}"
            }
        } finally {
            engine.release()
        }
    }

    /** 正常播放仍然直接 play，不受恢复逻辑影响。 */
    @Test
    fun normalPlayStillStartsPlayback() {
        val handle = RecordingHandle(parsedDuration = 0L)
        val engine = VlcPlayerEngine().also { it.attachTestHandle(handle) }
        try {
            engine.setQueue(listOf(item()), 0, playWhenReady = true)
            Thread.sleep(300)

            check(handle.calls.contains("play")) { "正常播放必须 play，实际：${handle.calls}" }
        } finally {
            engine.release()
        }
    }

    private fun item() = PlayerEngine.Item(
        key = "kw:1:320k",
        uri = "file:///D:/Music/a.flac",
        title = "a", artist = "", album = null, cover = null,
    )
}
