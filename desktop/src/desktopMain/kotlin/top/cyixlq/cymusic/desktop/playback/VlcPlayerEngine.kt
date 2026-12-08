package top.cyixlq.cymusic.desktop.playback

import top.cyixlq.cymusic.playback.PlayerEngine
import top.cyixlq.cymusic.desktop.normalizeLocalFileUri
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.base.State
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import com.sun.jna.NativeLibrary
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * [VlcPlayerEngine] 用到的播放器能力。
 *
 * 存在的理由只有一个：**懒解析的时序**（解析期间 pause / seek / 切歌）必须能用假替身测，
 * 而那些用例真正要断言的正是「prepare / setTime / play 在什么时候被调用了几次」。
 * 直接依赖 `EmbeddedMediaPlayer` 就只能装真 libVLC 才能测，等于没测。
 *
 * 刻意只开这一小撮方法：多开一个，假替身与真实现就多一处可以走样的地方。
 */
internal interface VlcMediaHandle {
    fun prepare(uri: String)

    /**
     * 启动媒体但**保持暂停**：VLC 会加载并解析出时长，状态停在 `PAUSED`，
     * 不会进入播放。这是 vlcj 为「预加载」提供的原生能力
     * （`MediaApi.startPaused`），比 `prepare` 强——后者不会解析时长。
     */
    fun preparePaused(uri: String): Boolean

    fun resetMedia()
    fun play()
    fun pause()
    fun stop()
    fun setTime(positionMs: Long)
    fun playbackStatus(): PlayerEngine.PlaybackStatus
    fun isPlaying(): Boolean
    fun time(): Long
    fun length(): Long
}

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
 *
 * **懒解析**（阶段 9 §5.7）：`cymusic://` 地址要联网才能换成 CDN 直链，而队列动辄上百首。
 * 入队时逐首同步解析会让「播放全部」卡几分钟，所以解析推迟到**真正要播这一首**时进行，
 * 在独立的单线程执行器 [resolverExecutor] 里跑；解析期间的 seek / play / pause 先记下来，
 * prepare 之后一并应用（VLC 在 prepare 之前会丢弃 setTime）。
 *
 * **只有 `cymusic://` 需要解析**：本地文件（`file://`）、已下载文件与直链必须原样交给
 * libVLC。用「uri 是否为空」当判据会把每一首本地歌都送去解析成空地址，
 * 表现为「本地歌全放不出来」。
 */
class VlcPlayerEngine(
    private val onFatalError: (String) -> Unit = {},
    /**
     * `PlayerEngine.Item` → 真实播放地址；返回空串表示解析失败。
     *
     * 只在 `item.uri` 是 `cymusic://` 时被调用（见 [playCurrent]）。解析在
     * [resolverExecutor] 上执行，**绝不**在调用 [setQueue] / [skipToIndex] 的线程上跑：
     * 那些调用来自 UI 线程。
     */
    private val resolveUrl: ((PlayerEngine.Item) -> String)? = null,
) : PlayerEngine {

    /**
     * 回调线程：libVLC 的事件回调不能直接在 VLC 的原生线程上碰应用状态
     * （那里的调用约定不受我们控制），必须切回一个我们自己的单线程。
     *
     * 用协程 `limitedParallelism(1)` 而不是 `newSingleThreadExecutor`：
     * 语义同样是「串行、先进先出」，但取消是**结构化**的——
     * 释放时 `cancel()` 一次就把整个作用域连同在途任务一起作废，
     * 不需要再逐个 `shutdownNow()` 并担心漏掉哪个执行器。
     */
    private val callbackScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + CoroutineName("vlc-callback"),
    )

    /**
     * 解析专用串行作用域。
     *
     * 为什么必须串行：解析要跑 QuickJS 插件，而插件运行时本身是单线程的；并发提交
     * 只会在它内部排队，反而多一层不可控的堆积。串行还让「先点 A 后点 B」的顺序稳定。
     */
    private val resolverScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO.limitedParallelism(1) + CoroutineName("vlc-resolver"),
    )

    private var factory: MediaPlayerFactory? = null
    private var player: EmbeddedMediaPlayer? = null

    /** 真正执行播放动作的句柄；测试可注入假实现绕过 libVLC，见 [attachTestHandle]。 */
    private var handle: VlcMediaHandle? = null

    private var listener: PlayerEngine.Listener? = null

    private val items = mutableListOf<PlayerEngine.Item>()
    private var current = -1
    private var mode = PlayerEngine.Mode.SEQUENTIAL

    /** 播放模式为 SHUFFLE 时的随机顺序；null 表示按原序。 */
    private var shuffleOrder: IntArray? = null

    private var progressJob: Job? = null
    private var lastSnapshot = PlayerEngine.Snapshot()

    /**
     * 最近一次 play() 的意图；paused() 时清除。用于近似 Media3 的 playWhenReady。
     *
     * 懒解析期间它同时充当「解析完成后该不该起播」的答案：`pause()` 在地址还没回来时
     * 到达，只把这一位置 false；`applyPrepared` 读它决定 play 还是 pause。
     * 刻意与播放状态分开成一个字段——用「解析期间的临时变量」另存一份会让两个真值位
     * 各走各的（空地址分支清了其中一个、另一个还亮着，`playWhenReady()` 就会骗人）。
     */
    @Volatile
    private var pendingPlay = false

    /**
     * 解析代数。每次发起一次异步解析就自增，回调据此判断「我的结果是不是已经过期」。
     *
     * 用户点了第 5 首后，第 1 首的地址晚到会通过它被丢弃；否则晚到的 prepare 会把
     * 用户刚点的那首顶掉。由 `synchronized(this)` 保护。
     */
    private var resolveSeq = 0

    /**
     * 解析期间收到的 seek 位置，prepare 之后立即应用。
     *
     * VLC 的 `setTime` 在 prepare 之前会被直接丢弃，所以换源保持位置、恢复播放进度
     * 这两条链路都靠它。只对「正在解析的那一首」有效：每次 [playCurrent] 开始都会清空。
     * 由 `synchronized(this)` 保护。
     */
    private var pendingSeekMs: Long? = null

    /**
     * 当前项的媒体是否已经 prepare 进 VLC。
     *
     * `false` 期间 `play()` / `pause()` 只改意图、不碰播放器（否则会把还挂着的上一首
     * 放出来或暂停掉），`seekTo` 只记 [pendingSeekMs]。由 `synchronized(this)` 保护。
     */
    private var prepared = false

    /**
     * 「起播后立刻暂停」——**只用于快照恢复**。
     *
     * 为什么不能直接 `pause()`：VLC 在 `prepare` 之后、真正开始播放之前不会加载媒体，
     * 此时 `pause()` 得到的是 `STOPPED` + `length = -1`，时长永远是 0，进度也无从 seek。
     * 实测（bundled VLC 3.0.24）：
     *
     * ```
     * prepare -> pause                    length=-1  state=STOPPED   ← 媒体没加载
     * prepare -> play（等 length 就绪）-> pause   length=175529 state=PAUSED  ← 正常
     * ```
     *
     * 因此恢复路径要先 `play()` 把媒体拉起来，等 `length` 有效后 `pause()`，
     * 等到状态真的变成暂停，再 `seek` 到快照里的位置。
     * 由 `synchronized(this)` 保护。
     */
    private var pauseAfterReady = false

    /**
     * 已经「处理完」的那一项：prepare 成功或走了空地址分支。
     *
     * 与 [switchEchoItem] 配合，用来识别「换源时同一条目被请求了两次」的第二次：
     * 那时位置已经应用过，再 prepare 一次会**把位置重置回 0**。
     */
    private var handledItem: PlayerEngine.Item? = null

    /**
     * 刚被 [replaceItem] 换进来的当前条目，等随后那一次 [skipToIndex] 来「回显」。
     *
     * `PlaybackCoordinator.switchSource` 的顺序是 `replaceItem` → `skipToIndex(同一位置)`
     * → `seekTo(原位置)`（以 `PlaybackCoordinator.kt:599-600` 为准）：两次都会走到 [playCurrent]。第二次若当成全新的一首，会重新
     * 解析并清掉 `pendingSeekMs`——**用户原来的位置就丢了**，而且 `autoAdvanceOnBlank`
     * 会回到默认的 true，换源再失败一次就把用户甩到下一首。
     *
     * [switchEchoArmed] 区分这两次调用：`replaceItem` 自己那次是**首次**（正常起播，
     * 只是把开关拨到「已就绪」），紧随其后的 `skipToIndex` 才是回显（只合并意图，不重来）。
     */
    private var switchEchoItem: PlayerEngine.Item? = null
    private var switchEchoArmed = false

    /**
     * 是否有一项正在异步解析，以及解析的是哪一项（按**引用**比较）。
     *
     * 两个用途：
     * 1. **去重**：`switchSource` 会先 `replaceItem` 再 `skipToIndex`，两次都调到
     *    [playCurrent]。不合并的话同一首要解析两遍（第二遍还要排在单线程执行器里
     *    等第一遍跑完），换源出声要多等一倍，且第一遍的结果注定作废。
     *    合并时**保留第一次的 `autoAdvanceOnBlank`**（换源那次是 false），
     *    round-3 修的「换源失败不自动前进」因此才守得住。
     * 2. **屏蔽过期事件**：解析期间 VLC 里还挂着上一首的媒体，它的 `finished` /
     *    `error` 不该被当成「当前这一首」的事件处理（见 [staleMediaEvent]）。
     *
     * 由 `synchronized(this)` 保护。
     */
    private var resolving = false
    private var resolvingItem: PlayerEngine.Item? = null

    /**
     * 正在解析的那一次是否允许「空地址时自动前进」。
     *
     * 取「更保守」的那个：`switchSource` 先 `replaceItem`（false）再 `skipToIndex`（true），
     * 合并成一次解析时必须保留 false，否则换源失败会把用户甩到下一首。
     */
    private var resolvingAutoAdvanceOnBlank = true

    /**
     * 连续跳过多少个空地址条目。
     *
     * 空地址（解析失败）不交给 libVLC，但要越过它继续往后放——否则「播放全部」里
     * 有一首解析不出来，整个队列就停在那儿。封顶 [items] 长度，避免整队都是空地址
     * （尤其 REPEAT_ALL / REPEAT_ONE 会原地绕圈）时无限互相推进。
     */
    private var blankSkips = 0

    @Synchronized
    fun ensureInitialized() {
        // 已有句柄就说明初始化过了（或测试注入了假播放器），不要再去碰 libVLC。
        if (handle != null) return
        try {
            // 优先用随包分发的运行时；找不到再退回系统安装的 VLC。
            val runtimeDir = VlcRuntime.ensure()
            if (runtimeDir != null) {
                // libVLC 的库必须能被 loader 找到：临时把运行时目录放到
                // java.library.path 最前面，同时显式指定 plugins 路径。
                //
                // 名字用**不带平台后缀**的基名（`libvlc` / `libvlccore`），
                // JNA 会按当前平台自动补 `.dll` / `.dylib` / `.so`——
                // 写死 `libvlc.dll` 在 macOS/Linux 上必然找不到。
                NativeLibrary.addSearchPath("libvlc", runtimeDir.absolutePath)
                NativeLibrary.addSearchPath("libvlccore", runtimeDir.absolutePath)
                System.setProperty(
                    "jna.library.path",
                    runtimeDir.absolutePath + File.pathSeparator +
                        (System.getProperty("jna.library.path") ?: ""),
                )
            }
            // plugins 目录由 `VlcRuntime` 给出，不从库目录推：macOS 的库在 `<root>/lib`、
            // 插件在 `<root>/plugins`，两者不是兄弟关系。
            //
            // 只有插件目录存在才传 `--plugin-path`：Linux 依赖系统装的 VLC 时，
            // 它的插件在系统路径下，多传一个空目录反而会覆盖掉那边的搜索。
            val pluginsDir = VlcRuntime.pluginsDir()
            val f = if (pluginsDir != null) {
                MediaPlayerFactory("--plugin-path=${pluginsDir.absolutePath}")
            } else {
                MediaPlayerFactory()
            }
            factory = f
            val created = f.mediaPlayers().newEmbeddedMediaPlayer().apply {
                events().addMediaPlayerEventListener(eventAdapter)
            }
            player = created
            handle = EmbeddedMediaHandle(created)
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

    /**
     * 测试专用：注入假播放器，跳过 libVLC 初始化。
     *
     * 必须在任何 [setQueue] 之前调用（`ensureInitialized` 见到句柄就不再加载 libVLC）。
     */
    internal fun attachTestHandle(testHandle: VlcMediaHandle) {
        synchronized(this) { handle = testHandle }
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
                // 解析期间 VLC 里挂着的是**上一首**的媒体。它恰好在此刻放完时，
                // `finished` 属于旧媒体，不该替还没起播的新歌推进队列（会白跳一首）。
                if (staleMediaEvent()) return@post
                if (mode == PlayerEngine.Mode.REPEAT_ONE) {
                    handle?.play()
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
            // 同上：解析期间报错的是上一首的媒体，那不是「当前这一首」的失败。
            if (staleMediaEvent()) return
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
            blankSkips = 0
            // 「设置队列但不起播」只有快照恢复这一条路径。此时必须先 play 把媒体拉起来，
            // 否则 VLC 不解析时长（见 [pauseAfterReady]）。
            pauseAfterReady = !playWhenReady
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
            // 换进来的若是当前项，记下来等 `skipToIndex` 的回显（见 [switchEchoItem]）。
            switchEchoItem = if (wasCurrent) item else null
            switchEchoArmed = false
        }
        // 替换当前项（换源 / 降级音质）时不要因为新地址为空就自动前进：
        // 失败应停在原地并保留解析侧的文案，而不是把用户甩到下一首。
        if (wasCurrent) {
            playCurrent(playWhenReady = true, autoAdvanceOnBlank = false)
        } else {
            post { listener?.onQueueChanged() }
        }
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
        // 懒解析期间只记意图：此刻 VLC 里还挂着上一首，直接 play() 会把上一首放出来。
        // 已 prepare 的稳定态行为不变。
        val p = synchronized(this) {
            pendingPlay = true
            if (prepared) handle else null
        }
        p?.play()
    }

    override fun pause() {
        // 同上：解析期间只把意图置 false，解析完成后 applyPrepared 看到的就是它。
        val p = synchronized(this) {
            pendingPlay = false
            if (prepared) handle else null
        }
        p?.pause()
    }

    override fun seekTo(positionMs: Long) {
        synchronized(this) {
            // 解析未完成时 VLC 会丢弃 setTime：记下来，prepare 之后立即应用。
            // （恢复快照的进度、换源保持位置都走这条。）
            //
            // 媒体还没 prepare（解析中 / 队列刚切换）：VLC 会丢弃 setTime，先缓冲。
            // 准备完成的那一刻 `prepared` 才归 true，因此 `prepare()` 期间到达的 seek
            // 仍会被缓冲并在随后应用——先清标志再 prepare 会让 seek 打到旧媒体上，直接丢掉。
            if (!prepared) {
                pendingSeekMs = positionMs
                return
            }
        }
        handle?.setTime(positionMs)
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
            // 用户显式点了一首：连续跳过计数重来，否则「整队空地址」的封顶会
            // 记住上一轮的数，下一次点歌还没试就被判定放弃。
            blankSkips = 0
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
        progressJob?.cancel()
        progressJob = null
        // 解析线程可能正卡在一次网络请求里；shutdownNow 只是打断它，结果一律作废
        // （回调里还会再查一次 callbackExecutor 是否已关闭）。
        synchronized(this) {
            resolveSeq += 1
            pendingSeekMs = null
            prepared = false
            resolving = false
            resolvingItem = null
        }
        // 取消两个作用域：结构化取消会连带丢弃排队中的任务，
        // 与旧实现 `shutdownNow()` 的语义一致（在途的网络解析被打断、结果作废）。
        resolverScope.cancel()
        try {
            player?.release()
            factory?.release()
        } catch (_: Throwable) {
        }
        player = null
        factory = null
        handle = null
        callbackScope.cancel()
    }

    // ---- 内部 ----

    /**
     * 播放当前项。
     *
     * 分两条路：
     * - `uri` 不是 `cymusic://`（本地文件 / 已下载文件 / 直链 / 空串）→ **同步**走原来的逻辑，
     *   地址原样交给 libVLC；
     * - `uri` 是 `cymusic://` → 交给 [resolveUrl] 在 [resolverExecutor] 上异步解析，
     *   结果回来时校验「还是同一首、还是同一次解析」再 prepare。
     *
     * @param autoAdvanceOnBlank 空地址时是否自动越过这一项。
     *
     * 队列自然前进 / 用户点「下一首」时为 `true`：一首解析不出来不该把后面的歌一起赔进去。
     * **替换当前项时应为 `false`**（见 [replaceItem]）：换源失败时若自动前进，
     * 用户会莫名其妙跳到下一首，而且 `PlaybackCoordinator.switchSource` 随后还会再调
     * 一次 [skipToIndex]，导致连跳两首。替换的场景应该停在原地、保留失败文案。
     */
    private fun playCurrent(playWhenReady: Boolean, autoAdvanceOnBlank: Boolean = true) {
        val item: PlayerEngine.Item?
        val index: Int
        synchronized(this) {
            item = items.getOrNull(current)
            index = current
        }
        val p = handle ?: return
        if (item == null) {
            // 队列空了：也要作废在途的解析，否则它的结果回来时还会去 prepare 一首
            // 已经不在队列里的歌。
            synchronized(this) {
                resolveSeq += 1
                resolving = false
                resolvingItem = null
            }
            p.stop()
            return
        }

        // 同一次换源被请求两次：`switchSource` 的顺序是 `replaceItem` → `skipToIndex` →
        // `skipToIndex`，两次都到这儿。第二次必须当成「同一次」而不是新的一首：
        // - 重新解析纯属浪费（前一次的解析还在进行或已完成）；
        // - 更糟的是它会清掉 `pendingSeekMs`（用户原来的位置）并让 `autoAdvanceOnBlank`
        //   回到默认的 true——换源再失败一次就会把用户甩到下一首。
        synchronized(this) {
            // 换源序列之外的任何一次切歌都让「回显」标记失效：否则用户切走、过一会儿
            // 又点回这一首时，会被误当成同一次换源（表现为「点了不从头播」）。
            if (switchEchoItem != null && switchEchoItem !== item) {
                switchEchoItem = null
                switchEchoArmed = false
            }
            if (switchEchoItem != null && switchEchoItem === item) {
                if (!switchEchoArmed) {
                    // 换源自己那一次（replaceItem 直接调过来的）：正常起播，
                    // 只是把开关拨到「下一次是回显」。
                    switchEchoArmed = true
                } else {
                    switchEchoItem = null
                    switchEchoArmed = false
                    pendingPlay = playWhenReady
                    // 合并时取更保守的值：换源那次传的是 false，不能被后一次默认的 true 覆盖。
                    resolvingAutoAdvanceOnBlank = resolvingAutoAdvanceOnBlank && autoAdvanceOnBlank
                    when {
                        // 已经在解析：什么都不用做，结果回来时会应用最新的意图。
                        resolving && resolvingItem === item -> return
                        // 这一项已经处理完：**不能**再 prepare 一次，否则位置会被重置回 0。
                        // 只把意图写回去。
                        handledItem === item -> {
                            if (prepared) {
                                val h = handle
                                if (playWhenReady) h?.play() else h?.pause()
                            }
                            return
                        }
                        // 解析已作废（比如中途被 stop）：落到下面重新发起。
                        else -> Unit
                    }
                }
            }
        }

        val mySeq: Int
        synchronized(this) {
            // 每一项开始都清掉「已 prepare」与待应用的 seek：pendingSeekMs 只属于
            // 正在解析的那一首，留着会被应用到下一首上（表现为莫名跳到中间）。
            prepared = false
            pendingSeekMs = null
            pendingPlay = playWhenReady
            resolving = false
            resolvingItem = null
            // 代数每一次「开始播一项」就自增：在途的解析结果一律作废，
            // 不管它属于哪一首（同步路径也要能作废上一首的异步结果）。
            resolveSeq += 1
            mySeq = resolveSeq
        }
        if (!item.uri.startsWith(PLAY_URI_SCHEME)) {
            if (item.uri.isBlank()) {
                synchronized(this) { handledItem = item }
                handleBlankItem(p, index, playWhenReady, autoAdvanceOnBlank)
            } else {
                // 交给 libVLC 之前统一规范化 `file:` 地址：数据库里的旧记录
                // （修复前扫描写入的）仍是未编码的中文路径，libVLC 会直接报错。
                // 见 `normalizeLocalFileUri` 的说明。
                applyPrepared(p, index, item, item.uri.normalizeLocalFileUri())
            }
            return
        }
        val resolve = resolveUrl
        if (resolve == null) {
            // 没注入解析器：`cymusic://` 没人能解，按空地址处理（与解析失败同一条路）。
            handleBlankItem(p, index, playWhenReady, autoAdvanceOnBlank)
            return
        }
        synchronized(this) {
            resolving = true
            resolvingItem = item
            resolvingAutoAdvanceOnBlank = autoAdvanceOnBlank
        }
        // 解析期间先把上一首停掉：不停的话用户点了第 5 首，第 1 首还在响，而 UI 已经
        // 显示第 5 首；解析失败时这一幕会一直挂着（用户以为自己在听第 5 首）。
        // 不走 stopInternal：那会把上面刚设好的 pendingPlay 清掉。
        runCatching { p.stop() }
        // 先把「切到这首了」报上去：解析要联网，期间 UI 必须已经显示这一首而不是上一首。
        post { listener?.onTrackChanged(index) }
        emitSnapshot()
        resolverScope.launch {
            // 排队期间用户可能已经连点了几首：那些任务在这里就作废，别真的去联网解析。
            // 解析最长 30s，一条过期任务就会把它后面所有点歌一起拖住。
            val stillWanted = synchronized(this@VlcPlayerEngine) { mySeq == resolveSeq }
            if (!stillWanted) return@launch
            val url = runCatching { resolve(item) }.getOrNull().orEmpty()
            // 切到回调作用域执行 prepare。`isActive` 让「作用域已取消」这条早退
            // 与旧实现的 `callbackExecutor.isShutdown` 等价。
            if (!callbackScope.coroutineContext.isActive) return@launch
            withContext(callbackScope.coroutineContext) {
                // 结果回来时用户可能已经切歌：只有「还是同一次解析、且队列里这一项
                // 没被换掉」才允许 prepare。否则晚到的地址会把用户刚点的那首顶掉。
                val stillMine = synchronized(this@VlcPlayerEngine) {
                    if (mySeq == resolveSeq && items.getOrNull(current) === item) {
                        resolving = false
                        resolvingItem = null
                        true
                    } else {
                        false
                    }
                }
                if (!stillMine) return@withContext
                val ap = handle ?: return@withContext
                val idx: Int
                val intent: Boolean
                val advanceOnBlank: Boolean
                synchronized(this@VlcPlayerEngine) {
                    idx = current
                    intent = pendingPlay
                    advanceOnBlank = resolvingAutoAdvanceOnBlank
                }
                if (url.isBlank()) {
                    // 解析侧已经用 `reportError` 记过文案与失败次数，这里只负责不交给 libVLC。
                    synchronized(this@VlcPlayerEngine) { handledItem = item }
                    handleBlankItem(ap, idx, intent, advanceOnBlank)
                    return@withContext
                }
                applyPrepared(ap, idx, item, url)
            }
        }
    }

    /**
     * 把地址 prepare 进 VLC 并起播 / 暂停——同步路径与异步解析完成共用这一段。
     *
     * `pendingSeekMs` 必须在 prepare **之后**应用：VLC 在 prepare 之前收到的
     * `setTime` 会被直接丢弃（恢复快照的进度、换源保持位置都依赖这一步）。
     */
    private fun applyPrepared(p: VlcMediaHandle, index: Int, item: PlayerEngine.Item, url: String) {
        val restorePaused = synchronized(this) {
            blankSkips = 0
            handledItem = item
            val restore = pauseAfterReady
            pauseAfterReady = false
            restore
        }
        val seek = synchronized(this) { pendingSeekMs.also { pendingSeekMs = null } }

        if (restorePaused) {
            // 快照恢复：用 `startPaused` —— vlcj 原生的「启动但暂停」。
            //
            // 这是唯一正确的做法，实测（bundled libVLC 3.0.24）三种方式对比：
            //
            // | 方式 | 时长 | 状态 | 备注 |
            // |------|------|------|------|
            // | prepare + pause | -1 | STOPPED | 媒体没加载 |
            // | parse()（本地） | ✅ 282ms | NOTHING_SPECIAL | 网络流拿不到（10s 仍 -1）|
            // | **startPaused** | ✅ 282ms 本地 / 2s 网络 | **PAUSED, playing=false** | 两种地址都行 |
            //
            // 它既拿到了时长，又**从不进入播放态**，播放按钮不会闪。
            p.preparePaused(url)
            awaitLength(p, RESTORE_READY_TIMEOUT_MS)
            // 此时状态是 PAUSED，setTime 直接生效。
            //
            // 位置要按**实际时长**截断：快照里的进度可能比当前媒体还长
            // （本地文件被替换成更短的版本、在线歌换了音质导致时长不同）。
            // 越界的位置会让进度条溢出、也可能让 `setTime` 行为不确定。
            if (seek != null) {
                val total = p.length()
                val clamped = if (total > 0L) seek.coerceIn(0L, total) else seek.coerceAtLeast(0L)
                p.setTime(clamped)
            }
            synchronized(this) {
                prepared = true
                pendingSeekMs = null
                pendingPlay = false
            }
            emitSnapshot()
        } else {
            p.prepare(url)
            if (seek != null) p.setTime(seek)
            // 意图可能在解析期间被 pause()/play() 改过，以此刻的值为准。
            // 队列内部换源也必须维护意图位，否则 playWhenReady() 与实际不符。
            val shouldPlay = synchronized(this) {
                prepared = true
                pendingPlay
            }
            if (shouldPlay) p.play() else p.pause()
        }
        post { listener?.onTrackChanged(index) }
        startProgressUpdates()
    }

    /** 轮询等待媒体时长就绪（恢复路径专用）。超时后照常继续，不阻塞调用方。 */
    /** 轮询等到播放器报出有效时长（`play` 之后才有）。 */
    private fun awaitLength(p: VlcMediaHandle, timeoutMs: Long) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (System.nanoTime() < deadline) {
            if (p.length() > 0L) return
            Thread.sleep(AWAIT_POLL_MS)
        }
    }

    /**
     * 空地址：不交给 libVLC，按 [autoAdvanceOnBlank] 决定是否越过这一项。
     */
    private fun handleBlankItem(
        p: VlcMediaHandle,
        index: Int,
        playWhenReady: Boolean,
        autoAdvanceOnBlank: Boolean,
    ) {
        // 空地址 = 上游解析失败：`DesktopPlaybackHost.resolveItemUrl` 已经用
        // `reportError` 写好了文案（歌名 + 超时/被拒原因）、并且**计过一次失败**。
        // 这里绝不能再把它交给 libVLC：
        //
        // 实测随包分发的 VLC 3.0.24（headless / embedded 两种播放器一致，正是本类
        // 的用法）：vlcj 的 `prepare("")` 走 `libvlc_media_new_path`（空串不匹配它
        // 那条 `.+://.*` 的 location 判据），libVLC 把空路径当成**当前工作目录**，
        // prepare 返回 true，然后"播放"这个目录：
        // - 目录是空的（如临时目录）→ 静默走完 OPENING → PLAYING → finished，
        //   `error` **一次都不发**；
        // - 目录里有内容（如从项目根目录启动）→ 递归播目录里的东西：同一个探针
        //   在 6 秒内报出 149 次 `finished`，对应的 gradle 测试跑 500 秒都没结束。
        //
        // 也就是说「解析失败 → 空地址 → 引擎报错」这条链**不可靠**，行为取决于
        // 进程的工作目录。指望它替解析失败的歌兜底计数，轻则用户一条提示都看不到，
        // 重则播放器去扫整个目录。所以空地址在引擎这一层直接挡掉：
        // 不准备媒体、不发 `error`，失败提示完全由解析侧那一条承担。
        p.resetMedia()
        stopInternal()
        post { listener?.onTrackChanged(index) }
        emitSnapshot()
        // 但别让队列卡死在这里：「播放全部」里有一首解析不出来，不该把后面的歌
        // 一起赔进去。这里异步越过这一项（与 `finished` 的处理同构），并用
        // `blankSkips` 封顶——整队都是空地址时（REPEAT_ALL / REPEAT_ONE 会原地
        // 绕圈）必须停下来。计数在后续成功的那一项上归零。
        val skip = synchronized(this) {
            blankSkips += 1
            blankSkips < items.size
        }
        if (playWhenReady && skip && autoAdvanceOnBlank) {
            post {
                if (!advanceInternal(autoPlay = true)) {
                    pendingPlay = false
                    emitSnapshot()
                }
            }
        } else {
            pendingPlay = false
        }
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
        synchronized(this) {
            prepared = false
            pendingSeekMs = null
            // 停止即放弃这一项，在途的解析结果不再有资格 prepare。
            resolving = false
            resolvingItem = null
        }
        try {
            handle?.stop()
        } catch (_: Throwable) {
        }
    }

    /**
     * 当前这条事件是不是**上一首**的媒体发出来的。
     *
     * 懒解析期间（[resolving]）VLC 里还挂着上一首的媒体：它的 `finished` / `error`
     * 会在解析结果回来之前到达。把它们当成当前这一首的事件处理有两个坏处——
     * `finished` 会白跳一首，`error` 会给一首**还没开始解析完**的歌弹失败提示。
     */
    private fun staleMediaEvent(): Boolean = synchronized(this) { resolving }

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

    /**
     * 起一个 500ms 的进度心跳，替换上一轮。
     *
     * 用协程循环 + `delay` 而不是 `scheduleAtFixedRate`：取消就是 `cancel()` 一下，
     * 不需要持有并管理 `ScheduledFuture`。放在 [callbackScope] 上还有一个好处——
     * 释放时它随作用域一起停，不会出现「引擎已释放但心跳还在跑」的窗口。
     */
    private fun startProgressUpdates() {
        progressJob?.cancel()
        progressJob = callbackScope.launch {
            while (isActive) {
                emitSnapshot()
                delay(PROGRESS_INTERVAL_MS)
            }
        }
    }

    private fun emitSnapshot() {
        val p = handle ?: return
        val status = try {
            p.playbackStatus()
        } catch (_: Throwable) {
            PlayerEngine.PlaybackStatus.IDLE
        }
        val snap = PlayerEngine.Snapshot(
            isPlaying = runCatching { p.isPlaying() }.getOrDefault(false),
            playbackState = status,
            positionMs = runCatching { p.time() }.getOrDefault(0L).coerceAtLeast(0L),
            durationMs = runCatching { p.length() }.getOrDefault(0L).coerceAtLeast(0L),
            // VLC 自己没有「模式」概念，值是本类持有的；照样随快照上报，
            // 保证编排层的 playMode 与引擎实际行为始终一致（单曲循环靠它）。
            mode = synchronized(this) { mode },
        )
        lastSnapshot = snap
        post { listener?.onSnapshot(snap) }
    }

    private fun post(block: () -> Unit) {
        // 作用域取消后 `launch` 会直接丢弃（不再执行），与旧的 `isShutdown` 早退等价，
        // 但少了「先查状态再投递」这段本身就有竞态的两步。
        callbackScope.launch { runCatching(block) }
    }

    private companion object {
        /** 需要懒解析的自定义协议前缀；其余地址一律原样交给 libVLC。 */
        const val PLAY_URI_SCHEME = "cymusic://"

        /** 恢复时等待 `startPaused` 完成加载（报出时长）的上限。 */
        private const val RESTORE_READY_TIMEOUT_MS = 8_000L

        /** 轮询间隔：足够细以尽快推进，又不至于空转。 */
        private const val AWAIT_POLL_MS = 50L

        /** 进度心跳间隔：UI 进度条与歌词都按它刷新。 */
        private const val PROGRESS_INTERVAL_MS = 500L
    }
}

/** 真实实现：把 [VlcMediaHandle] 映射到 vlcj 的 embedded player。 */
private class EmbeddedMediaHandle(private val player: EmbeddedMediaPlayer) : VlcMediaHandle {
    override fun prepare(uri: String) {
        player.media().prepare(uri)
    }

    override fun preparePaused(uri: String): Boolean =
        player.media().startPaused(uri)

    override fun resetMedia() {
        player.media().reset()
    }

    override fun play() {
        player.controls().play()
    }

    override fun pause() {
        player.controls().pause()
    }

    override fun stop() {
        player.controls().stop()
    }

    override fun setTime(positionMs: Long) {
        player.controls().setTime(positionMs)
    }

    override fun playbackStatus(): PlayerEngine.PlaybackStatus = when (player.status().state()) {
        State.PLAYING, State.PAUSED -> PlayerEngine.PlaybackStatus.READY
        State.BUFFERING, State.OPENING -> PlayerEngine.PlaybackStatus.BUFFERING
        State.ENDED -> PlayerEngine.PlaybackStatus.ENDED
        else -> PlayerEngine.PlaybackStatus.IDLE
    }

    override fun isPlaying(): Boolean = player.status().isPlaying

    override fun time(): Long = player.status().time()

    override fun length(): Long = player.status().length()
}
