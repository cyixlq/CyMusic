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

    @Test
    fun returnsNullWhenNoLowerQualityAvailable() {
        assertNull(nextLowerQuality(Quality.FLAC, listOf(Quality.FLAC)))
    }

    @Test
    fun flac24bitIsNotPartOfDowngrade() {
        val available = listOf(Quality.FLAC24, Quality.FLAC, Quality.K320)
        assertNull(nextLowerQuality(Quality.FLAC24, available))
        assertEquals(Quality.K320, nextLowerQuality(Quality.FLAC, available))
    }
}
