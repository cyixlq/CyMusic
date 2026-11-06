package top.cyixlq.cymusic.platform.kw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class KwLyricDecoderTest {

    private fun fixture(): ByteArray =
        File("src/test/resources/kw/lyric_lrcx0_228908.bin").readBytes()

    @Test
    fun decodesRealSampleToTimestampedLrc() {
        val lrc = KwLyricDecoder.decode(fixture())
        val lines = lrc.split(Regex("\r?\n")).filter { Regex("^\\[\\d{2}:\\d{2}").containsMatchIn(it) }
        assertEquals(63, lines.size)
        assertEquals("[00:00.00]晴天 - 周杰伦 (Jay Chou)", lines.first())
    }

    @Test
    fun rejectsResponseWithoutMagicHeader() {
        val bogus = "NOTLYRIC\r\n\r\nxxxx".toByteArray(Charsets.US_ASCII)
        assertThrows(IllegalArgumentException::class.java) { KwLyricDecoder.decode(bogus) }
    }

    @Test
    fun rejectsResponseWithoutBodySeparator() {
        val noSeparator = "TP=content".toByteArray(Charsets.US_ASCII)
        assertThrows(IllegalArgumentException::class.java) { KwLyricDecoder.decode(noSeparator) }
    }

    @Test
    fun decodedLyricContainsNoBinaryNoise() {
        val lrc = KwLyricDecoder.decode(fixture())
        assertTrue(lrc.none { it.code < 0x20 && it != '\n' && it != '\r' && it != '\t' })
    }
}
