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

    /**
     * 选标签后拿到的必须是**另一份**列表，而不是不筛选时的那份。
     *
     * 这条守卫标签是否真的生效：如果接口把标签参数吞掉，页面上会看到
     * 「分类」页签和不筛选的页签内容一样，用户很容易误以为是缓存问题。
     */
    @Test
    fun taggedListDiffersFromUnfilteredList() = runBlocking {
        assumeTrue(live)
        for ((name, api) in apis) {
            val sort = api.playlistSorts.first()
            val tag = api.playlistTags(sort).first()
            val plain = api.playlists(sort, 1).items.map { it.id }.toSet()
            val tagged = api.playlists(sort, tag, 1).items.map { it.id }
            assertTrue("$name 标签「${tag.name}」没有过滤效果：与不筛选的列表完全相同", tagged.any { it !in plain })
        }
    }

    /**
     * 记录各平台「标签 + 排序」的真实能力，供页面设计取舍。
     *
     * 酷我（`getTagPlayList` 不认 order）与 QQ 音乐（`titleid` 与标签互斥）选定标签后
     * 只有一份数据；酷狗（`getSpecial?c=标签&t=6/7`）能分出最新与最热。
     * 因此分类做成独立页签，而不是挂在「最新 / 最热」下面。
     */
    @Test
    fun documentingWhichPlatformsSortInsideATag() = runBlocking {
        assumeTrue(live)
        val tagMaintainingSort = buildMap {
            for ((name, api) in apis) {
                if (api.playlistSorts.size < 2) continue
                val tag = api.playlistTags(api.playlistSorts.first()).first()
                val lists = api.playlistSorts.map { api.playlists(it, tag, 1).items.map { item -> item.id } }
                put(name, lists.toSet().size > 1)
            }
        }
        println("选标签后仍区分排序的平台: $tagMaintainingSort")
        assertTrue("酷我在标签下不应区分排序", tagMaintainingSort["kw"] == false)
        assertTrue("QQ 音乐在标签下不应区分排序", tagMaintainingSort["tx"] == false)
    }
}
