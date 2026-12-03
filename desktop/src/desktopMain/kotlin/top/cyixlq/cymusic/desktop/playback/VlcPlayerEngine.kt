package top.cyixlq.cymusic.desktop.playback

import top.cyixlq.cymusic.playback.PlayerEngine
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import com.sun.jna.NativeLibrary
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * 基于 VLCJ 的桌面播放引擎。
 *
 * 为什么是 VLCJ：格式支持最全（flac / ape / m4a / 各家 CDN 的流都能放），
 * 而 JavaFX Media 只认 mp3/aac/wav，与项目 320k/flac 的定位冲突。
 *
 * 依赖：需要本机安装 VLC（libVLC）。找不到时会抛
 * [IllegalStateException] 并在消息里说明如何解决，不静默失败。
 *
 * 线程模型：VLC 的事件在它自己的 native 回调线程上触发，这里统一切到
 * 单线程调度器再回调 [listener]，调用方无需关心线程。
 */
class VlcPlayerEngine(
    private val onFatalError: (String) -> Unit = {},
) : PlayerEngine {

    private val callbackExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vlc-callback").apply { isDaemon = true }
    }

    private var factory: MediaPlayerFactory? = null
    private var player: EmbeddedMediaPlayer? = null

    private var listener: PlayerEngine.Listener? = null

    private val items = mutableListOf<PlayerEngine.Item>()
    private var current = -1
    private var mode = PlayerEngine.Mode.SEQUENTIAL

    /** 播放模式为 SHUFFLE 时的随机顺序；null 表示按原序。 */
    private var shuffleOrder: IntArray? = null

    private var progressTask: ScheduledFuture<*>? = null
    private var lastSnapshot = PlayerEngine.Snapshot()

    /** 最近一次 play() 的意图；paused() 时清除。用于近似 Media3 的 playWhenReady。 */
    @Volatile
    private var pendingPlay = false

    @Synchronized
    fun ensureInitialized() {
        if (player != null) return
        try {
            // 优先用随包分发的运行时；找不到再退回系统安装的 VLC。
            val runtimeDir = VlcRuntime.ensure()
            if (runtimeDir != null) {
                // libVLC 的 dll 必须能被 loader 找到：临时把运行时目录放到
                // java.library.path 最前面，同时显式指定 plugins 路径。
                NativeLibrary.addSearchPath("libvlc", runtimeDir.absolutePath)
                NativeLibrary.addSearchPath("libvlccore", runtimeDir.absolutePath)
                System.setProperty(
                    "jna.library.path",
                    runtimeDir.absolutePath + File.pathSeparator +
                        (System.getProperty("jna.library.path") ?: ""),
                )
            }
            val f = if (runtimeDir != null) {
                MediaPlayerFactory(
                    "--plugin-path=${File(runtimeDir, "plugins").absolutePath}",
                )
            } else {
                MediaPlayerFactory()
            }
            factory = f
            player = f.mediaPlayers().newEmbeddedMediaPlayer().apply {
                events().addMediaPlayerEventListener(eventAdapter)
            }
        } catch (e: Throwable) {
            val msg = buildString {
                append("无法加载 libVLC，桌面播放不可用。")
                append("\n原因: ").append(e.message ?: e::class.java.simpleName)
                append("\n解决: 安装 VLC（https://www.videolan.org/），或设置系统环境变量 ")
                append("VLCJ_LIBVLC_PATH 指向 libvlc 所在目录。")
            }
            onFatalError(msg)
            throw IllegalStateException(msg, e)
        }
    }

    private val eventAdapter = object : MediaPlayerEventAdapter() {
        override fun mediaChanged(mediaPlayer: MediaPlayer, media: uk.co.caprica.vlcj.media.MediaRef) {
            post { listener?.onQueueChanged() }
        }

        override fun playing(mediaPlayer: MediaPlayer) {
            emitSnapshot()
        }

        override fun paused(mediaPlayer: MediaPlayer) {
            emitSnapshot()
        }

        override fun stopped(mediaPlayer: MediaPlayer) {
            emitSnapshot()
        }

        override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
            emitSnapshot()
        }

        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
            emitSnapshot()
        }

        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
            emitSnapshot()
        }

        override fun finished(mediaPlayer: MediaPlayer) {
            post {
                if (mode == PlayerEngine.Mode.REPEAT_ONE) {
                    player?.controls()?.play()
                } else if (!advanceInternal(autoPlay = true)) {
                    // 队列自然播完：不再有「要播放」的意图，否则 togglePlayPause()
                    // 会误判为暂停态而去调 pause()（旧实现按 status().isPlaying 是对的）。
                    pendingPlay = false
                    emitSnapshot()
                }
            }
        }

        override fun error(mediaPlayer: MediaPlayer) {
            val message = "VLC 播放失败"
            pendingPlay = false
            post { listener?.onError(message) }
        }
    }

    override fun setListener(listener: PlayerEngine.Listener) {
        this.listener = listener
    }

    override fun setQueue(items: List<PlayerEngine.Item>, startIndex: Int, playWhenReady: Boolean) {
        ensureInitialized()
        synchronized(this) {
            this.items.clear()
            this.items.addAll(items)
            skipShuffleOrder()
            current = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        }
        post { listener?.onQueueChanged() }
        playCurrent(playWhenReady)
    }

    override fun replaceItem(index: Int, item: PlayerEngine.Item) {
        ensureInitialized()
        val wasCurrent: Boolean
        synchronized(this) {
            if (index !in items.indices) return
            items[index] = item
            wasCurrent = index == current
        }
        if (wasCurrent) playCurrent(playWhenReady = true) else post { listener?.onQueueChanged() }
    }

    override fun append(items: List<PlayerEngine.Item>) {
        synchronized(this) { this.items.addAll(items) }
        post { listener?.onQueueChanged() }
    }

    override fun insertAfter(index: Int, item: PlayerEngine.Item) {
        synchronized(this) {
            val target = (index + 1).coerceIn(0, this.items.size)
            this.items.add(target, item)
        }
        post { listener?.onQueueChanged() }
    }

    override fun remove(index: Int) {
        val removedCurrent: Boolean
        synchronized(this) {
            if (index !in items.indices) return
            items.removeAt(index)
            removedCurrent = index == current
            if (index < current) current--
            if (current >= items.size) current = items.size - 1
        }
        if (removedCurrent) {
            if (items.isEmpty()) stopInternal() else playCurrent(playWhenReady = true)
        }
        post { listener?.onQueueChanged() }
    }

    override fun clear() {
        synchronized(this) {
            items.clear()
            current = -1
            skipShuffleOrder()
        }
        stopInternal()
        post { listener?.onQueueChanged() }
    }

    override fun togglePlayPause() {
        // 与旧的 status().isPlaying 判断等价：稳定态下二者同真同假；差异只在
        // 「已请求播放但尚未真正起播」的窗口（VLC 的 OPENING/BUFFERING），
        // 此时按用户的播放意图处理，视为「要播放」。
        if (playWhenReady()) pause() else play()
    }

    override fun play() {
        pendingPlay = true
        player?.controls()?.play()
    }

    override fun pause() {
        pendingPlay = false
        player?.controls()?.pause()
    }

    override fun seekTo(positionMs: Long) {
        player?.controls()?.setTime(positionMs)
    }

    override fun skipToNext(): Boolean = advanceInternal(autoPlay = true)

    override fun skipToPrevious(): Boolean {
        synchronized(this) {
            if (items.isEmpty()) return false
            current = if (current <= 0) items.lastIndex else current - 1
        }
        playCurrent(playWhenReady = true)
        return true
    }

    override fun skipToIndex(index: Int) {
        synchronized(this) {
            if (index !in items.indices) return
            current = index
        }
        playCurrent(playWhenReady = true)
    }

    override fun setMode(mode: PlayerEngine.Mode) {
        synchronized(this) {
            this.mode = mode
            if (mode == PlayerEngine.Mode.SHUFFLE) rebuildShuffleOrder() else skipShuffleOrder()
        }
    }

    override fun snapshot(): PlayerEngine.Snapshot = lastSnapshot

    override fun itemCount(): Int = synchronized(this) { items.size }

    override fun currentIndex(): Int = synchronized(this) { current }

    override fun itemAt(index: Int): PlayerEngine.Item? = synchronized(this) {
        items.getOrNull(index)
    }

    override fun currentItem(): PlayerEngine.Item? = synchronized(this) {
        items.getOrNull(current)
    }

    override fun playWhenReady(): Boolean = synchronized(this) {
        // VLCJ 没有独立于播放状态的「意图」位；用 lastSnapshot + 上次 play 调用近似。
        lastSnapshot.isPlaying || pendingPlay
    }

    override fun release() {
        progressTask?.cancel(false)
        progressTask = null
        try {
            player?.release()
            factory?.release()
        } catch (_: Throwable) {
        }
        player = null
        factory = null
        callbackExecutor.shutdownNow()
    }

    // ---- 内部 ----

    private fun playCurrent(playWhenReady: Boolean) {
        val item: PlayerEngine.Item?
        synchronized(this) { item = items.getOrNull(current) }
        val p = player ?: return
        if (item == null) {
            p.controls().stop()
            return
        }
        p.media().prepare(item.uri)
        // 队列内部换源也必须维护意图位，否则 playWhenReady() 与实际不符。
        pendingPlay = playWhenReady
        if (playWhenReady) p.controls().play() else p.controls().pause()
        post { listener?.onTrackChanged(current) }
        startProgressUpdates()
    }

    /** 前进一项；返回是否有下一项。 */
    private fun advanceInternal(autoPlay: Boolean): Boolean {
        val changed: Boolean
        synchronized(this) {
            if (items.isEmpty()) return false
            val next = when (mode) {
                PlayerEngine.Mode.REPEAT_ONE -> current
                PlayerEngine.Mode.SHUFFLE -> nextShuffleIndex()
                PlayerEngine.Mode.REPEAT_ALL -> (current + 1) % items.size
                PlayerEngine.Mode.SEQUENTIAL -> current + 1
            }
            if (next >= items.size) return false
            current = next
            changed = true
        }
        if (changed) playCurrent(playWhenReady = autoPlay)
        return changed
    }

    private fun stopInternal() {
        // 停止即放弃播放意图，与 Media3 侧 stop() 后 playWhenReady 归位一致。
        pendingPlay = false
        try {
            player?.controls()?.stop()
        } catch (_: Throwable) {
        }
    }

    private fun nextShuffleIndex(): Int {
        val order = shuffleOrder ?: return (current + 1) % items.size
        val pos = order.indexOf(current)
        return order.getOrNull(pos + 1) ?: order.firstOrNull() ?: current
    }

    private fun rebuildShuffleOrder() {
        val indices = items.indices.shuffled().toIntArray()
        // 当前项排最前，避免切模式瞬间跳到别的歌。
        val pos = indices.indexOf(current)
        if (pos > 0) {
            indices[pos] = indices[0]
            indices[0] = current
        }
        shuffleOrder = indices
    }

    private fun skipShuffleOrder() {
        shuffleOrder = null
    }

    private fun startProgressUpdates() {
        progressTask?.cancel(false)
        progressTask = progressExecutor.scheduleAtFixedRate(
            { emitSnapshot() }, 0, 500, TimeUnit.MILLISECONDS,
        )
    }

    private val progressExecutor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "vlc-progress").apply { isDaemon = true }
    }

    private fun emitSnapshot() {
        val p = player ?: return
        val status = try {
            when (p.status().state()) {
                uk.co.caprica.vlcj.player.base.State.PLAYING,
                uk.co.caprica.vlcj.player.base.State.PAUSED -> PlayerEngine.PlaybackStatus.READY
                uk.co.caprica.vlcj.player.base.State.BUFFERING,
                uk.co.caprica.vlcj.player.base.State.OPENING -> PlayerEngine.PlaybackStatus.BUFFERING
                uk.co.caprica.vlcj.player.base.State.ENDED -> PlayerEngine.PlaybackStatus.ENDED
                else -> PlayerEngine.PlaybackStatus.IDLE
            }
        } catch (_: Throwable) {
            PlayerEngine.PlaybackStatus.IDLE
        }
        val snap = PlayerEngine.Snapshot(
            isPlaying = runCatching { p.status().isPlaying }.getOrDefault(false),
            playbackState = status,
            positionMs = runCatching { p.status().time() }.getOrDefault(0L).coerceAtLeast(0L),
            durationMs = runCatching { p.status().length() }.getOrDefault(0L).coerceAtLeast(0L),
            // VLC 自己没有「模式」概念，值是本类持有的；照样随快照上报，
            // 保证编排层的 playMode 与引擎实际行为始终一致（单曲循环靠它）。
            mode = synchronized(this) { mode },
        )
        lastSnapshot = snap
        post { listener?.onSnapshot(snap) }
    }

    private fun post(block: () -> Unit) {
        if (callbackExecutor.isShutdown) return
        callbackExecutor.execute { runCatching(block) }
    }
}
