package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import top.cyixlq.cymusic.model.bean.PageResult
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.PlaylistSort
import top.cyixlq.cymusic.model.bean.PlaylistSummary
import top.cyixlq.cymusic.model.bean.PlaylistTag
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song
import top.cyixlq.cymusic.platform.PlatformApi

/**
 * 换源的整体流程：并发搜索各平台、单平台失败不影响其它平台、结果缓存。
 *
 * 用假的 [PlatformApi] 而不是真接口：换源的核心风险在「并发 + 失败隔离 + 匹配」，
 * 这些都能在本地确定性地验证，不应该依赖各平台接口当天是否正常。
 *
 * 跑在 Robolectric 上：失败分支会走 CLog，而纯 JVM 下 `android.util.Log` 未实现会抛异常。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SongSourceSwitcherTest {

    private fun song(
        id: String,
        platform: Platform,
        name: String = "晴天",
        artist: String = "周杰伦",
        durationSec: Long = 269L,
    ) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = artist,
        album = "叶惠美",
        duration = durationSec * 1000,
        cover = null,
        availableQualities = listOf(Quality.K320),
    )

    /** 可配置行为的假平台：返回固定歌曲、抛异常、或记录调用次数。 */
    private class FakeApi(
        override val platform: Platform,
        private val result: List<Song> = emptyList(),
        private val failure: Boolean = false,
        private val failOnPage: Int? = null,
    ) : PlatformApi {
        var calls = 0
            private set

        override val playlistSorts: Set<PlaylistSort> get() = emptySet()

        override suspend fun playlists(sort: PlaylistSort, page: Int): PageResult<PlaylistSummary> =
            PageResult(emptyList(), null)

        override suspend fun playlistTags(sort: PlaylistSort): List<PlaylistTag> = emptyList()

        override suspend fun playlistInfo(id: String): PlaylistSummary = error("not used")

        override suspend fun playlistSongs(id: String, page: Int): PageResult<Song> = PageResult(emptyList(), null)

        override suspend fun boards() = emptyList<top.cyixlq.cymusic.model.bean.Board>()

        override suspend fun boardSongs(id: String, page: Int): PageResult<Song> = PageResult(emptyList(), null)

        override suspend fun searchSongs(keyword: String, page: Int): PageResult<Song> {
            calls++
            if (failure || (failOnPage != null && page == failOnPage)) throw IllegalStateException("boom")
            return PageResult(result, null)
        }

        override suspend fun searchPlaylists(keyword: String, page: Int): PageResult<PlaylistSummary> =
            PageResult(emptyList(), null)

        override suspend fun lyric(song: Song): String? = null

        override suspend fun comments(
            song: Song,
            kind: top.cyixlq.cymusic.model.bean.CommentKind,
            page: Int,
        ): PageResult<top.cyixlq.cymusic.model.bean.Comment> = PageResult(emptyList(), null)
    }

    /**
     * 列表缓存置空：这里验证的是换源自带的结果缓存，
     * 若让列表缓存也生效，「第二次调用不请求」的断言就分不清是谁命中了。
     */
    private object EmptyStore : StringStore {
        override fun getString(key: String): String? = null
        override fun putString(key: String, value: String) = Unit
    }

    private fun switcher(vararg apis: FakeApi): SongSourceSwitcher {
        val byPlatform = apis.associateBy { it.platform }
        return SongSourceSwitcher(
            PlatformRepository(registry = { platform -> byPlatform[platform] }, cache = ListCache(EmptyStore)),
        )
    }

    /** 只在别的平台上找：原平台不参与换源。 */
    @Test
    fun excludesOriginPlatform() = runBlocking {
        val kg = FakeApi(Platform.KG, listOf(song("10", Platform.KG)))
        val kw = FakeApi(Platform.KW, listOf(song("1", Platform.KW)))
        val switcher = switcher(kg, kw)

        val result = switcher.findAlternatives(song("1", Platform.KW))

        assertTrue("结果里不应出现原平台", Platform.KW !in result)
        assertEquals(1, result[Platform.KG]?.size)
        assertEquals("原平台不该被搜索", 0, kw.calls)
    }

    /**
     * 单平台失败必须隔离：网易云挂了不能导致整个换源失败。
     *
     * 这里只验证「其它平台照常返回」——结果里不应因为一个平台抛异常就整体为空。
     */
    @Test
    fun singlePlatformFailureDoesNotBreakOthers() = runBlocking {
        val kg = FakeApi(Platform.KG, listOf(song("10", Platform.KG)))
        val tx = FakeApi(Platform.TX, failure = true)
        val switcher = switcher(kg, tx)

        val result = switcher.findAlternatives(song("1", Platform.KW))

        assertEquals(1, result[Platform.KG]?.size)
        assertTrue("失败平台不出现在结果里", Platform.TX !in result)
    }

    /** 没有任何候选时返回空 Map，界面据此展示「没有找到其它音源」。 */
    @Test
    fun allEmptyReturnsEmptyMap() = runBlocking {
        val switcher = switcher(
            FakeApi(Platform.KG, emptyList()),
            FakeApi(Platform.TX, emptyList()),
        )

        assertTrue(switcher.findAlternatives(song("1", Platform.KW)).isEmpty())
    }

    /** 结果要按匹配度排序：完全匹配的那首排在该平台第一位。 */
    @Test
    fun resultsAreRankedPerPlatform() = runBlocking {
        val wrongVersion = song("11", Platform.KG, name = "晴天 (Live)")
        val exact = song("10", Platform.KG)
        val switcher = switcher(FakeApi(Platform.KG, listOf(wrongVersion, exact)))

        val result = switcher.findAlternatives(song("1", Platform.KW))

        assertEquals("10", result[Platform.KG]?.first()?.id)
    }

    /** 同一首歌第二次换源应当命中缓存，不再打搜索接口。 */
    @Test
    fun secondCallUsesCache() = runBlocking {
        val kg = FakeApi(Platform.KG, listOf(song("10", Platform.KG)))
        val switcher = switcher(kg)
        val origin = song("1", Platform.KW)

        switcher.findAlternatives(origin)
        val callsAfterFirst = kg.calls
        switcher.findAlternatives(origin)

        assertEquals(callsAfterFirst, kg.calls)
    }

    /** 手动刷新要绕过缓存重新搜。 */
    @Test
    fun refreshBypassesCache() = runBlocking {
        val kg = FakeApi(Platform.KG, listOf(song("10", Platform.KG)))
        val switcher = switcher(kg)
        val origin = song("1", Platform.KW)

        switcher.findAlternatives(origin)
        val callsAfterFirst = kg.calls
        switcher.refresh(origin)

        assertTrue("刷新应重新请求", kg.calls > callsAfterFirst)
    }
}
