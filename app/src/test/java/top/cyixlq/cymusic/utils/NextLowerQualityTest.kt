package top.cyixlq.cymusic.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Quality

class NextLowerQualityTest {

    @Test
    fun downgradesFromFlacToNextAvailableLowerQuality() {
        val available = listOf(Quality.FLAC, Quality.K320, Quality.K128)
        assertEquals(Quality.K320, nextLowerQuality(Quality.FLAC, available))
        assertEquals(Quality.K128, nextLowerQuality(Quality.K320, available))
    }

    @Test
    fun skipsUnavailableMiddleQuality() {
        val available = listOf(Quality.FLAC, Quality.K128)
        assertEquals(Quality.K128, nextLowerQuality(Quality.FLAC, available))
    }

    @Test
    fun neverUpgrades() {
        val available = listOf(Quality.FLAC, Quality.K320, Quality.K128)
        assertNull(nextLowerQuality(Quality.K128, available))
    }

    /**
     * 平台声明的音质集合不可靠：实测出现过「声明 320k 但解析不出地址」。
     * 声明里没有更低档时仍要兜底降级，不能凭声明直接判失败。
     */
    @Test
    fun stillDowngradesWhenDeclarationOmitsLowerQuality() {
        assertEquals(Quality.K320, nextLowerQuality(Quality.FLAC, listOf(Quality.FLAC)))
        assertEquals(Quality.K128, nextLowerQuality(Quality.K320, listOf(Quality.K320)))
        // 声明为空时仍按降级顺序走下一档（FLAC → 320k → 128k），每档失败后再继续降。
        assertEquals(Quality.K320, nextLowerQuality(Quality.FLAC, emptyList()))
    }

    @Test
    fun flac24bitIsNotPartOfDowngrade() {
        val available = listOf(Quality.FLAC24, Quality.FLAC, Quality.K320)
        assertNull(nextLowerQuality(Quality.FLAC24, available))
        assertEquals(Quality.K320, nextLowerQuality(Quality.FLAC, available))
    }
}
