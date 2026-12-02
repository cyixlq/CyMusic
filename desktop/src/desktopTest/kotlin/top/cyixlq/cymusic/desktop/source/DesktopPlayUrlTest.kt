package top.cyixlq.cymusic.desktop.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Test
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.source.PlayUrlResult
import top.cyixlq.cymusic.source.SourceEngine
import top.cyixlq.cymusic.source.buildMusicInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private object MemStore : StringStore {
    private val m = HashMap<String, String>()
    override fun getString(key: String): String? = m[key]
    override fun putString(key: String, value: String) { m[key] = value }
}

/**
 * 桌面端播放地址解析的端到端验证。
 *
 * 这是「桌面能出声」的前置条件：QuickJS 插件能在 JVM 上启动、
 * 接受 `musicInfo`、返回真实可播放的 URL。
 * 需要网络；无网时打印 SKIP 而不失败。
 */
class DesktopPlayUrlTest {

    @Test
    fun quickJsPluginResolvesRealPlayUrl() {
        val host = DesktopSourcePlatform()
        val engine = SourceEngine(host)
        try {
            if (!engine.start()) {
                // 启动全程只读 classpath 资源 + 本地 evaluate，不碰网络：
                // 失败必然是实现问题（preload/插件/原生函数/console 缺失），必须 fail 而不是打印后跳过，
                // 否则引擎坏掉时这个测试会静默变绿。
                fail("插件启动失败：engine.start() 返回 false（见 SourceEngine 日志）")
            }

            val repo = PlatformRepository(cache = ListCache(MemStore))
            val songs = runCatching {
                runBlocking { repo.playlistSongs(Platform.KW, "927216081", 1).items }
            }.getOrElse { println("SKIP: 取歌曲失败 -> ${it.message}"); return }

            val song = songs.firstOrNull { it.availableQualities.isNotEmpty() }
            if (song == null) { println("SKIP: 无可用歌曲"); return }
            println("歌曲: ${song.name} / ${song.artist}，音质: ${song.availableQualities.map { it.id }}")

            val latch = CountDownLatch(1)
            var result: PlayUrlResult? = null
            engine.musicUrl(Platform.KW.id, song.availableQualities.first().id, buildMusicInfo(song)) {
                result = it
                latch.countDown()
            }
            latch.await(30, TimeUnit.SECONDS)

            val r = result
            println("解析结果: $r")
            assert(r != null) { "插件应在 30s 内返回结果" }
            assert(r is PlayUrlResult.Success) { "应解析成功，实际: $r" }
            println("播放地址: ${(r as PlayUrlResult.Success).url.take(120)}...")
        } finally {
            engine.shutdown()
        }
    }
}
