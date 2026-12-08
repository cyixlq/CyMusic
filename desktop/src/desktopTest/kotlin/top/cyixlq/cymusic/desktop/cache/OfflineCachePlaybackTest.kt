package top.cyixlq.cymusic.desktop.cache

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.cyixlq.cymusic.desktop.playback.VlcPlayerEngine
import top.cyixlq.cymusic.playback.PlayerEngine
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * 「断网也能播缓存过的歌」的端到端验证。
 *
 * 前面 `DesktopMediaCacheTest` 与 `DesktopPlaybackHostTest` 分别钉住了
 * 「代理能离线供字节」和「缓存命中时不去解析」，但那两条都停在字符串与状态层面：
 * 谁也没有证明 **libVLC 真的能从 `http://127.0.0.1:<port>` 拉起一首歌**。
 *
 * 这条用例把两端接起来：
 *
 * ```
 * 预置缓存字节 → localUrlIfCached() → VlcPlayerEngine → libVLC 起播
 * ```
 *
 * 全程**不存在任何上游**（连假 CDN 都不起），所以它一旦变绿，就说明
 * 「播不出来」不可能再是缓存链路的问题。
 *
 * ## 为什么用 mp3 夹具而不是 WAV
 *
 * 实测（同字节、同 libVLC、同为回环 HTTP，只变 `Content-Type`）：
 *
 * | 响应类型 | 结果 |
 * |---|---|
 * | `audio/wav` + WAV 字节 | READY ✅ |
 * | `audio/mpeg` + WAV 字节 | **error → ENDED** ❌ |
 *
 * 也就是说 libVLC **信任 `Content-Type` 远胜过嗅探文件头**。生产链路的类型由
 * 缓存键的音质决定（`DownloadCore.mimeTypeOf`：flac → `audio/flac`，其余 →
 * `audio/mpeg`），而 MP3 正好落在「非 flac → `audio/mpeg`」这一档，所以拿一段
 * 真实的 MP3 字节做夹具，与生产里的类型推断完全一致，测的才是真链路。
 *
 * 用 WAV 配 `320k` 的键会构造出一个生产里不存在的错配（类型与字节不符），
 * 测出来的失败不是代码的问题。
 */
class OfflineCachePlaybackTest {

    @get:Rule
    val temp = TemporaryFolder()

    /**
     * 缓存里的字节被 libVLC 当作真实音频播起来。
     *
     * 断言的是「进入 READY 且报出了时长」而不是「停在某一帧」：起播需要网络以外的
     * 任何条件（解析、代理、Range、内容类型）全部正确，任一处坏了都到不了这一步。
     */
    @Test
    fun libVlcPlaysFromCacheWithNoUpstream() {
        val cacheDir = temp.root.resolve("media").apply { mkdirs() }
        val cacheKey = MediaCacheKey.of("kw", "offline-probe", "320k")
        // 文件名必须是缓存键的 sha1，代理据此路由；内容是真实 MP3 帧。
        writeSilentMp3(File(cacheDir, MediaCacheKey.fileName(cacheKey)))

        DesktopMediaCache(cacheDir = cacheDir).use { cache ->
            val url = cache.localUrlIfCached(cacheKey)
                ?: error("盘上有整首字节，localUrlIfCached 却给了 null")

            val engine = VlcPlayerEngine()
            val errors = CopyOnWriteArrayList<String>()
            try {
                val ready = runCatching {
                    engine.setListener(object : PlayerEngine.Listener {
                        override fun onError(message: String, errorCode: Int) { errors += message }
                    })
                    engine.setQueue(
                        listOf(
                            PlayerEngine.Item(
                                key = cacheKey,
                                uri = url,
                                title = "离线探针",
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
                    println("SKIP: 本机不可用 libVLC，跳过离线缓存起播用例")
                    return
                }

                // 等到「READY 且有时长」再断言：只看状态会在 BUFFERING 上误判成功，
                // 而类型错配那种失败会先 BUFFERING 再 ENDED，读早了就漏掉。
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                var snap = engine.snapshot()
                while (System.nanoTime() < deadline) {
                    snap = engine.snapshot()
                    if (snap.playbackState == PlayerEngine.PlaybackStatus.READY &&
                        snap.durationMs > 0L
                    ) {
                        break
                    }
                    Thread.sleep(25)
                }

                assert(errors.isEmpty()) { "离线缓存起播不应报错，实际：$errors" }
                assert(snap.playbackState == PlayerEngine.PlaybackStatus.READY) {
                    "libVLC 应从代理地址进入 READY，实际 ${snap.playbackState}" +
                        "（时长 ${snap.durationMs}ms，错误 $errors）"
                }
                assert(snap.durationMs > 0L) { "应从真实音频里读出时长，实际 ${snap.durationMs}ms" }
            } finally {
                engine.release()
            }
        }
    }

    /**
     * 一段可解码的 MP3：44.1kHz 单声道静音。
     *
     * 不写裸的假字节——libVLC 会因为找不到可解码的帧而报错，那样即使代理链路是对的
     * 用例也会红，等于测不出东西。这里用固定的 MPEG-1 Layer III 帧头 + 静音载荷。
     */
    private fun writeSilentMp3(target: File) {
        DataOutputStream(FileOutputStream(target)).use { out ->
            // MPEG-1 Layer III, 128kbps, 44.1kHz, 单声道 → 帧长 417 字节（含填充 0）。
            // 帧头 0xFF 0xFB 0x90 0x00（无 CRC、无填充、非私有）。
            val frameSize = 417
            val payload = ByteArray(frameSize - 4)
            repeat(MIN_MP3_FRAMES) {
                out.write(0xFF)
                out.write(0xFB) // MPEG1 Layer3, no CRC
                out.write(0x90) // 128kbps, 44.1kHz
                out.write(0x00) // mono, no padding
                out.write(payload)
            }
        }
    }

    private companion object {
        /**
         * 只放几帧，够 libVLC 解出时长并进入 READY 即可。
         *
         * 128kbps / 44.1kHz 时每帧约 26ms，40 帧 ≈ 1 秒——对「能不能起播」这个
         * 问题足够，也避免用例变慢。
         */
        const val MIN_MP3_FRAMES = 40
    }
}
