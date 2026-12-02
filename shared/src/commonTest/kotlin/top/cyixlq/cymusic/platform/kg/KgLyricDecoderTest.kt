package top.cyixlq.cymusic.platform.kg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KgLyricDecoderTest {

    @Test
    fun stripWordTagsRemovesAngleBracketWordTimes() {
        val input = "<0,0,0>录<0,50,0>混：<50,51,0>候<101,0,0>春"
        assertEquals("录混：候春", KgLyricDecoder.stripWordTags(input))
    }

    @Test
    fun toLrcKeepsLineStartAndDropsWordTags() {
        val krc = "[12345,2000]<0,500,0>你<500,500,0>好"
        assertEquals("[00:12.345]你好", KgLyricDecoder.toLrc(krc))
    }

    @Test
    fun toLrcSkipsLinesWithoutLineTime() {
        val krc = "<0,0,0>录<0,50,0>混\n[1000,500]<0,500,0>测试"
        assertEquals("[00:01.000]测试", KgLyricDecoder.toLrc(krc))
    }

    @Test
    fun toLrcReturnsNullWhenNoTimedLine() {
        assertNull(KgLyricDecoder.toLrc("<0,0,0>录<0,50,0>混"))
    }
}
