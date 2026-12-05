package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import top.cyixlq.cymusic.playback.PlayerEngine

/**
 * VLCJ 引擎的行为测试。
 *
 * 大部分用例**不依赖 libVLC 是否安装**：
 * - 缺 libVLC 时，[VlcPlayerEngine.ensureInitialized] 必须抛出带指引的异常，而不是崩溃或静默。
 * - 队列操作的纯逻辑（增删、模式推进）通过反射/局部状态验证。
 *
 * 例外：空地址跳过的两个用例需要真实 libVLC（要验证 prepare 是否被调用）。
 * 缺 libVLC 时它们打印 SKIP 并返回，不算失败——随包运行时被 .gitignore 排除，
 * 所以纯净的 CI 环境会走 SKIP 分支。
 */
class VlcPlayerEngineTest {

    @Test
    fun missingLibVlcProducesActionableError() {
        var captured: String? = null
        val engine = VlcPlayerEngine(onFatalError = { captured = it })

        val error = runCatching { engine.ensureInitialized() }.exceptionOrNull()

        if (error == null) {
            // 本机装了 VLC：这条分支也说明初始化成功，属于通过。
            engine.release()
            return
        }
        val message = error.message.orEmpty()
        assert(message.contains("libVLC")) { "错误信息应说明缺的是 libVLC，实际: $message" }
        assert(message.contains("VLC")) { "错误信息应给出解决指引，实际: $message" }
        assert(captured == message) { "onFatalError 应收到同一条信息" }
    }

    @Test
    fun engineStartsInIdleWithNoQueue() {
        val engine = VlcPlayerEngine()
        try {
            assert(engine.itemCount() == 0) { "新引擎队列应为空" }
            assert(engine.currentIndex() == -1) { "无队列时当前索引应为 -1" }
            assert(engine.snapshot().playbackState == PlayerEngine.PlaybackStatus.IDLE)
        } finally {
            engine.release()
        }
    }

    /**
     * 整队都是空地址（解析失败）时：**不交给 libVLC、不报错、且能自己停下来**。
     *
     * 钉住一个实测出来的 libVLC 行为：`prepare("")` 在随包的 VLC 3.0.24 上不会失败——
     * vlcj 把空串交给 `libvlc_media_new_path`（它不匹配 `.+://.*` 那条 location 判据），
     * libVLC 把空路径当成**当前工作目录**去播放。空目录时静默走完 OPENING →
     * PLAYING → finished 且 `error` 一次不发；有内容的目录则递归播放（实测从项目
     * 根目录跑出 149 次 `finished`，把测试进程拖到超时）。
     *
     * 所以空地址必须在引擎层挡掉，断言三件事：
     * - 不发 `error`（失败提示只由解析侧那一条承担，否则就是两条）；
     * - 不在 libVLC 里“播放”（`isPlaying` 不会变真）；
     * - 连续跳过有封顶：整队空地址时最终停下，而不是 REPEAT_ALL 式无限绕圈。
     *
     * 缺 libVLC 时 `setQueue` 会抛（`ensureInitialized` 的指引异常），与
     * [missingLibVlcProducesActionableError] 一样按“环境不具备”跳过。
     */
    @Test
    fun blankUriQueueIsNotHandedToLibVlcAndTerminates() {
        val engine = VlcPlayerEngine()
        val errors = java.util.concurrent.CopyOnWriteArrayList<String>()
        val trackChanges = java.util.concurrent.CopyOnWriteArrayList<Int>()
        try {
            val ready = runCatching {
                engine.setListener(object : PlayerEngine.Listener {
                    override fun onError(message: String, errorCode: Int) { errors += message }
                    override fun onTrackChanged(index: Int) { trackChanges += index }
                })
                engine.setQueue(
                    listOf(
                        PlayerEngine.Item(key = "kw:1:320", uri = "", title = "空 1", artist = "", album = null, cover = null),
                        PlayerEngine.Item(key = "kw:2:320", uri = "", title = "空 2", artist = "", album = null, cover = null),
                        PlayerEngine.Item(key = "kw:3:320", uri = "", title = "空 3", artist = "", album = null, cover = null),
                    ),
                    startIndex = 0,
                    playWhenReady = true,
                )
            }.isSuccess
            if (!ready) {
                println("SKIP: 本机不可用 libVLC，跳过空地址守卫用例")
                return
            }
            // 留足时间：守卫失效时 libVLC 会真的去播目录，这里必须能观察到那种失控。
            Thread.sleep(2_000)

            assert(errors.isEmpty()) { "空地址不该让引擎报错（解析侧已经报过），实际：$errors" }
            assert(!engine.snapshot().isPlaying) { "空地址不该被 libVLC 当成可播放内容" }
            assert(trackChanges.size <= 3) {
                "跳过应在一个队列长度内收敛，实际切了 ${trackChanges.size} 次：$trackChanges"
            }
            assert(!engine.playWhenReady()) { "整队都放不出来时不该留下“要播放”的意图" }
        } finally {
            engine.release()
        }
    }

    /**
     * 队列里**只有前一首**是空地址时，必须越过它去放下一首。
     *
     * 这是「播放全部」最常见的样子：一首解析失败不该让后面的歌陪葬。
     * 第二项用真实存在的本地文件（项目里没有音频夹具，运行时写一个极小的 WAV 到临时目录）。
     *
     * 同时反向确认：成功播起来的这一项**不会**被空地址守卫误伤——
     * 若守卫写成「曾经出现过空地址就一直停」，这条会红。
     */
    @Test
    fun blankUriEntryIsSkippedWhenNextEntryIsPlayable() {
        val wav = java.io.File.createTempFile("cymusic-engine-probe", ".wav").apply {
            deleteOnExit()
            // 8kHz / 单声道 / 16bit 的 0.5s 静音，44 字节头 + 8000 个采样点。
            val frames = 8_000
            val dataBytes = frames * 2
            java.io.DataOutputStream(java.io.FileOutputStream(this)).use { out ->
                fun le16(v: Int) { out.write(v and 0xFF); out.write((v shr 8) and 0xFF) }
                fun le32(v: Int) { le16(v and 0xFFFF); le16((v shr 16) and 0xFFFF) }
                out.writeBytes("RIFF"); le32(36 + dataBytes); out.writeBytes("WAVE")
                out.writeBytes("fmt "); le32(16); le16(1); le16(1); le32(8_000); le32(16_000)
                le16(2); le16(16)
                out.writeBytes("data"); le32(dataBytes)
                repeat(frames) { le16(0) }
            }
        }

        val engine = VlcPlayerEngine()
        val errors = java.util.concurrent.CopyOnWriteArrayList<String>()
        val trackChanges = java.util.concurrent.CopyOnWriteArrayList<Int>()
        try {
            val ready = runCatching {
                engine.setListener(object : PlayerEngine.Listener {
                    override fun onError(message: String, errorCode: Int) { errors += message }
                    override fun onTrackChanged(index: Int) { trackChanges += index }
                })
                engine.setQueue(
                    listOf(
                        PlayerEngine.Item(key = "kw:1:320", uri = "", title = "空", artist = "", album = null, cover = null),
                        PlayerEngine.Item(
                            key = "local:2:320",
                            uri = wav.absolutePath,
                            title = "可播放",
                            artist = "",
                            album = null,
                            cover = null,
                        ),
                    ),
                    startIndex = 0,
                    playWhenReady = true,
                )
            }.isSuccess
            if (!ready) {
                println("SKIP: 本机不可用 libVLC，跳过空地址跳过用例")
                return
            }
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
            while (engine.currentIndex() != 1 && System.nanoTime() < deadline) Thread.sleep(25)

            assert(engine.currentIndex() == 1) {
                "应越过空地址播下一首，实际停在 ${engine.currentIndex()}（切歌记录 $trackChanges）"
            }
            assert(errors.isEmpty()) { "空地址不该产生引擎错误，可播放的那首也不该报错，实际：$errors" }
        } finally {
            engine.release()
        }
    }
}
