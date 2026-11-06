package top.cyixlq.cymusic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayCacheKeysTest {

    @Test
    fun parseReversesFormatForPlainIds() {
        assertEquals(Triple("kw", "228908", "320k"), PlayCacheKeys.parse("kw:228908:320k"))
    }

    @Test
    fun parseKeepsColonsInsideSongId() {
        assertEquals(Triple("mg", "a:b:c", "flac"), PlayCacheKeys.parse("mg:a:b:c:flac"))
    }

    @Test
    fun parseRejectsMalformedKeys() {
        assertNull(PlayCacheKeys.parse("kw:228908"))
        assertNull(PlayCacheKeys.parse(":228908:320k"))
        assertNull(PlayCacheKeys.parse("kw"))
    }

    @Test
    fun formatThenParseRoundTripsForColonFreeIds() {
        val key = PlayCacheKeys.format("kw", "228908", "flac")
        assertEquals(Triple("kw", "228908", "flac"), PlayCacheKeys.parse(key))
    }
}
