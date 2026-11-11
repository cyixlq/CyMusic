package top.cyixlq.cymusic.platform

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.platform.kg.KgPlatformApi
import top.cyixlq.cymusic.platform.kw.KwPlatformApi
import top.cyixlq.cymusic.platform.mg.MgPlatformApi
import top.cyixlq.cymusic.platform.tx.TxPlatformApi
import top.cyixlq.cymusic.platform.wy.WyPlatformApi

/**
 * 歌单分类标签的实网冒烟测试。
 *
 * 与其余实网测试一样默认跳过，需要显式开启：
 * `LIVE_SMOKE=1 ./gradlew.bat test --tests "...PlaylistTagLiveSmokeTest"`。
 */
class PlaylistTagLiveSmokeTest {

    private val live = System.getenv("LIVE_SMOKE") == "1"

    private val apis = listOf("kw" to KwPlatformApi(), "kg" to KgPlatformApi(), "tx" to TxPlatformApi(), "mg" to MgPlatformApi(), "wy" to WyPlatformApi())

    @Test
    fun everyPlatformReturnsGroupedTags() = runBlocking {
        assumeTrue(live)
        for ((name, api) in apis) {
            val tags = api.playlistTags(api.playlistSorts.first())
            assertTrue("$name 应返回标签", tags.isNotEmpty())
            assertTrue("$name 的标签必须有 id 与名称", tags.all { it.id.isNotBlank() && it.name.isNotBlank() })
            assertTrue("$name 的标签应带分组", tags.all { !it.group.isNullOrBlank() })
        }
    }

    @Test
    fun everyPlatformReturnsTaggedPlaylists() = runBlocking {
        assumeTrue(live)
        for ((name, api) in apis) {
            val sort = api.playlistSorts.first()
            val tag = api.playlistTags(sort).first()
            val page = api.playlists(sort, tag, 1)
            assertTrue("$name 标签「${tag.name}」应返回歌单", page.items.isNotEmpty())
            assertTrue("$name 的歌单必须有 id 与标题", page.items.all { it.id.isNotBlank() && it.name.isNotBlank() })
        }
    }
}
