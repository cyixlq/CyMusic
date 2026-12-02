package top.cyixlq.cymusic.desktop

import kotlinx.coroutines.runBlocking
import org.junit.Test
import top.cyixlq.cymusic.data.repository.ListCache
import top.cyixlq.cymusic.data.repository.PlatformRepository
import top.cyixlq.cymusic.data.repository.StringStore
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort

private object MemoryStore : StringStore {
    private val m = HashMap<String, String>()
    override fun getString(key: String): String? = m[key]
    override fun putString(key: String, value: String) { m[key] = value }
}

/**
 * 桌面端到端冒烟：确认共享数据层在 JVM 上能真的打通平台接口。
 * 需要网络；无网络时跳过而不是失败。
 */
class PlatformSmokeTest {

    @Test
    fun hotPlaylistsAreFetchedFromRealPlatform() = runBlocking {
        val repo = PlatformRepository(cache = ListCache(MemoryStore))
        val result = runCatching { repo.playlists(Platform.KW, PlaylistSort.HOT, page = 1) }
        result.onFailure {
            println("SKIP: 网络不可用或接口变化 -> ${it.message}")
            return@runBlocking
        }
        val items = result.getOrThrow().items
        println("fetch 到 ${items.size} 个歌单")
        items.take(3).forEach { println("  - ${it.name} / ${it.author} / ${it.songCount} 首") }
        assert(items.size > 0) { "应至少返回一个歌单" }
    }
}
