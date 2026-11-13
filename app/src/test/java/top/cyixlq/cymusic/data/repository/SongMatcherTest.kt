package top.cyixlq.cymusic.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Song

/**
 * 换源候选匹配。
 *
 * 换源最核心的风险是「换到同名的其它版本」，这里把两道闸门与九档排序固定住。
 */
class SongMatcherTest {

    private fun song(
        id: String,
        name: String = "晴天",
        artist: String = "周杰伦",
        album: String? = "叶惠美",
        durationSec: Long = 269L,
        platform: Platform = Platform.KG,
        qualities: List<top.cyixlq.cymusic.model.bean.Quality> = listOf(top.cyixlq.cymusic.model.bean.Quality.K320),
    ) = Song(
        platform = platform,
        id = id,
        name = name,
        artist = artist,
        album = album,
        duration = durationSec * 1000,
        cover = null,
        availableQualities = qualities,
    )

    private val origin = song("1", platform = Platform.KW)

    @Test
    fun exactMatchRanksFirst() {
        val exact = song("10")
        val other = song("11", name = "晴天 (Live)")

        val ranked = SongMatcher.rank(origin, listOf(other, exact))

        assertEquals("完全匹配的排第一", "10", ranked.first().id)
    }

    /** 时长差超过 5 秒的候选直接排除：这是区分不同版本最可靠的信号。 */
    @Test
    fun rejectsCandidatesWithDifferentDuration() {
        val tooShort = song("10", durationSec = 200L)

        assertTrue(SongMatcher.rank(origin, listOf(tooShort)).isEmpty())
    }

    /** 边界：正好差 5 秒仍然保留。 */
    @Test
    fun keepsCandidateAtToleranceBoundary() {
        val boundary = song("10", durationSec = 264L)

        assertEquals(1, SongMatcher.rank(origin, listOf(boundary)).size)
    }

    /**
     * 版本标记闸门：原曲是录音室版，候选是 Live 版 —— 即使歌名与时长都接近也要排除。
     */
    @Test
    fun rejectsLiveVersionWhenOriginIsStudio() {
        val live = song("10", name = "晴天 (Live)")

        assertTrue(SongMatcher.rank(origin, listOf(live)).isEmpty())
    }

    /** 反过来：原曲本身就是 Live 版时，不能换到录音室版。 */
    @Test
    fun rejectsStudioVersionWhenOriginIsLive() {
        val liveOrigin = song("1", name = "晴天 (Live)", platform = Platform.KW)
        val studio = song("10", name = "晴天")

        assertTrue(SongMatcher.rank(liveOrigin, listOf(studio)).isEmpty())
    }

    /** 两边都是 Live 时应当互相认。 */
    @Test
    fun matchesWhenBothSidesShareVersionTag() {
        val liveOrigin = song("1", name = "晴天 (Live)", platform = Platform.KW)
        val live = song("10", name = "晴天 live 版")

        assertEquals(1, SongMatcher.rank(liveOrigin, listOf(live)).size)
    }

    /** 伴奏版同样被拦。 */
    @Test
    fun rejectsInstrumentalVersion() {
        val karaoke = song("10", name = "晴天 (伴奏)")

        assertTrue(SongMatcher.rank(origin, listOf(karaoke)).isEmpty())
    }

    /** 歌手写法顺序不同（多歌手）应视为同一批人。 */
    @Test
    fun singerOrderDoesNotMatter() {
        val multiOrigin = song("1", artist = "周杰伦、方文山", platform = Platform.KW)
        val reversed = song("10", artist = "方文山、周杰伦")

        val ranked = SongMatcher.rank(multiOrigin, listOf(reversed))

        assertEquals(1, ranked.size)
    }

    /** 标点与括号差异不应影响识别。 */
    @Test
    fun punctuationIsIgnored() {
        val punctuated = song("10", name = "《晴天》")

        assertEquals(1, SongMatcher.rank(origin, listOf(punctuated)).size)
    }

    /** 歌名与歌手都对上、但专辑不同的，排在专辑也对上的后面。 */
    @Test
    fun sameAlbumRanksHigherThanDifferentAlbum() {
        val sameAlbum = song("10", album = "叶惠美")
        val otherAlbum = song("11", album = "我很忙")

        val ranked = SongMatcher.rank(origin, listOf(otherAlbum, sameAlbum))

        assertEquals("10", ranked.first().id)
    }

    /** 原曲时长未知时不应用时长闸门把结果全部滤掉（否则无法换源到任何平台）。 */
    @Test
    fun unknownOriginDurationDoesNotFilterEverything() {
        val noDurationOrigin = song("1", durationSec = 0L, platform = Platform.KW)
        val candidate = song("10", durationSec = 269L)

        assertEquals(1, SongMatcher.rank(noDurationOrigin, listOf(candidate)).size)
    }

    /** 完全不同名的歌即使时长一致也要排除（真机遇到过：4:33 的《偷情》配到《一生所爱》）。 */
    @Test
    fun differentNameWithSameDurationIsRejected() {
        val otherSong = song("10", name = "一生所爱", artist = "卢冠廷&莫文蔚", album = null)

        assertTrue(SongMatcher.rank(origin, listOf(otherSong)).isEmpty())
    }

    /** 歌名互相包含视为同一首：各平台常带后缀（「晴天 伴奏版」「晴天 - 周杰伦」）。 */
    @Test
    fun nameContainmentCountsAsMatch() {
        val suffixed = song("10", name = "晴天 电影版")

        assertEquals(1, SongMatcher.rank(origin, listOf(suffixed)).size)
    }

    /** 歌手不同但歌名对得上：仍作为备选展示，由用户判断。 */
    @Test
    fun differentSingerWithSameNameIsKept() {
        val differentSinger = song("10", artist = "某翻唱者", album = "别的专辑")

        val ranked = SongMatcher.rank(origin, listOf(differentSinger))

        assertEquals(1, ranked.size)
    }

    /** 原曲歌名为空时不能把所有候选都滤掉。 */
    @Test
    fun blankOriginNameDoesNotFilterEverything() {
        val blankOrigin = song("1", name = "", platform = Platform.KW)

        assertEquals(1, SongMatcher.rank(blankOrigin, listOf(song("10", name = "随便"))).size)
    }

    /** 分隔符统一成顿号并按字符序排序：两种写法必须归一成同一个串。 */
    @Test
    fun sortSingersNormalizesSeparators() {
        assertEquals(
            "同一批歌手的不同写法要归一成同一个串",
            SongMatcher.sortSingers("方文山 & 周杰伦"),
            SongMatcher.sortSingers("周杰伦、方文山"),
        )
        assertEquals("周杰伦、方文山", SongMatcher.sortSingers("周杰伦、方文山"))
    }

    @Test
    fun normalizeStripsPunctuationAndCase() {
        assertEquals("晴天live", SongMatcher.normalize("《晴天》 (Live)"))
        assertEquals("abcde", SongMatcher.normalize("A B-C.D.E"))
    }

    /** 空候选集不应抛异常。 */
    @Test
    fun emptyCandidatesReturnEmpty() {
        assertTrue(SongMatcher.rank(origin, emptyList()).isEmpty())
    }

    /** 排序必须是稳定的：不能因为重复调用而改变顺序。 */
    @Test
    fun rankingIsStableAcrossCalls() {
        val candidates = listOf(song("10"), song("11"), song("12"))

        val first = SongMatcher.rank(origin, candidates).map { it.id }
        val second = SongMatcher.rank(origin, candidates).map { it.id }

        assertEquals(first, second)
        assertFalse(first.isEmpty())
    }
}
