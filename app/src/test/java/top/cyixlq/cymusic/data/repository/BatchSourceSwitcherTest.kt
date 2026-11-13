package top.cyixlq.cymusic.data.repository

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality
import top.cyixlq.cymusic.model.bean.Song

/**
 * 批量换源的可信度门槛与汇总。
 *
 * 批量模式没有「用户看一眼再确认」这一层，所以匹配必须比单曲模式更严：
 * 只接受「歌名+歌手全同」或「时长完全一致+歌名互含」。弱匹配宁可不换——
 * 换错会把歌单里一首正常的歌替换成别人的同名作品，比换不动严重得多。
 */
class BatchSourceSwitcherTest {

    private fun song(
        id: String,
        name: String = "晴天",
        artist: String = "周杰伦",
        durationSec: Long = 269L,
        platform: Platform = Platform.KW,
        localUri: String? = null,
    ) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = artist,
        album = "叶惠美",
        duration = durationSec * 1000,
        cover = null,
        availableQualities = listOf(Quality.K320),
        localUri = localUri,
    )

    private val switcher = BatchSourceSwitcher(
        SongSourceSwitcher(PlatformRepository(registry = { null }, cache = ListCache(object : StringStore {
            override fun getString(key: String): String? = null
            override fun putString(key: String, value: String) = Unit
        }))),
    )

    private val origin = song("1")

    /** 歌名与歌手完全一致 —— 最强证据，允许自动替换。 */
    @Test
    fun exactNameAndSingerIsConfident() {
        assertTrue(switcher.isConfidentMatch(origin, song("10", platform = Platform.KG)))
    }

    /** 歌名一致但歌手不同：不自动换（可能是翻唱或同名不同曲）。 */
    @Test
    fun sameNameDifferentSingerIsNotConfident() {
        assertFalse(
            switcher.isConfidentMatch(origin, song("10", artist = "某翻唱者", platform = Platform.KG)),
        )
    }

    /** 只有时长一致、歌名完全不同：这正是真机上《偷情》配到《一生所爱》的情况。 */
    @Test
    fun sameDurationDifferentNameIsNotConfident() {
        assertFalse(
            switcher.isConfidentMatch(origin, song("10", name = "一生所爱", artist = "卢冠廷", platform = Platform.KG)),
        )
    }

    /** 时长完全一致 + 歌名互含（各平台常见后缀）+ 歌手对得上，算可信。 */
    @Test
    fun exactDurationWithContainedNameIsConfident() {
        assertTrue(
            switcher.isConfidentMatch(origin, song("10", name = "晴天 电影版", platform = Platform.KG)),
        )
    }

    /** 歌手写法多了合作者（互含）时仍算可信，不能因为写法差异漏换。 */
    @Test
    fun singerContainmentIsEnough() {
        val withFeat = song("10", artist = "周杰伦、方文山", platform = Platform.KG)

        assertTrue(switcher.isConfidentMatch(origin, withFeat))
    }

    /** 时长差 1 秒就不算「完全一致」，只剩歌名互含，不足以自动换。 */
    @Test
    fun nearDurationIsNotEnoughAlone() {
        assertFalse(
            switcher.isConfidentMatch(origin, song("10", name = "晴天 电影版", durationSec = 270L, platform = Platform.KG)),
        )
    }

    /** 换成自己（同平台同 ID）不算有效换源。 */
    @Test
    fun sameSongIsNotConfident() {
        assertFalse(switcher.isConfidentMatch(origin, origin))
    }

    /** 原曲歌名为空时不能靠空串匹配到任何歌。 */
    @Test
    fun blankOriginNameNeverMatches() {
        assertFalse(
            switcher.isConfidentMatch(song("1", name = ""), song("10", name = "", platform = Platform.KG)),
        )
    }

    /** 多歌手顺序不同视为同一批人。 */
    @Test
    fun singerOrderDoesNotBreakMatch() {
        val multi = song("1", artist = "周杰伦、方文山")

        assertTrue(
            switcher.isConfidentMatch(multi, song("10", artist = "方文山、周杰伦", platform = Platform.KG)),
        )
    }

    /** 本地文件跳过：磁盘上只有一份，换源没有意义。 */
    @Test
    fun localFilesAreSkipped() = runBlocking {
        val local = song("2", localUri = "file:///sdcard/a.mp3")

        val summary = switcher.switchAll(listOf(local))

        assertEquals(1, summary.skipped.size)
        assertEquals(0, summary.processed - 1)
        assertTrue(summary.switched.isEmpty())
    }

    /** 进度要覆盖跳过的本地文件：界面显示的「已完成」不能比实际少。 */
    @Test
    fun progressCountsSkippedFiles() = runBlocking {
        val calls = mutableListOf<Pair<Int, Int>>()

        switcher.switchAll(
            songs = listOf(song("1", localUri = "file:///a.mp3"), song("2", localUri = "file:///b.mp3")),
            onProgress = { p, t -> calls += p to t },
        )

        assertEquals("两个本地文件处理完应报 2/2", 2 to 2, calls.last())
    }

    /** 全空输入不应抛异常。 */
    @Test
    fun emptyInputReturnsEmptySummary() = runBlocking {
        val summary = switcher.switchAll(emptyList())

        assertTrue(summary.switched.isEmpty())
        assertTrue(summary.notFound.isEmpty())
        assertTrue(summary.skipped.isEmpty())
    }
}
