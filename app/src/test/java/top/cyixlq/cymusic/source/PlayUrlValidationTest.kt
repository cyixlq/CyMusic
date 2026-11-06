package top.cyixlq.cymusic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayUrlValidationTest {

    @Test
    fun acceptsHttpsUrl() {
        val result = validatePlayUrl("https://example.com/a.mp3")
        assertEquals(PlayUrlResult.Success("https://example.com/a.mp3"), result)
    }

    @Test
    fun acceptsHttpUrl() {
        assertTrue(validatePlayUrl("http://example.com/a.mp3") is PlayUrlResult.Success)
    }

    @Test
    fun rejectsNull() {
        assertTrue(validatePlayUrl(null) is PlayUrlResult.Failed)
    }

    @Test
    fun rejectsBlank() {
        assertTrue(validatePlayUrl("   ") is PlayUrlResult.Failed)
    }

    @Test
    fun rejectsNonHttpScheme() {
        assertTrue(validatePlayUrl("file:///sdcard/a.mp3") is PlayUrlResult.Failed)
        assertTrue(validatePlayUrl("javascript:alert(1)") is PlayUrlResult.Failed)
    }

    @Test
    fun rejectsUrlOverLengthLimit() {
        val tooLong = "https://example.com/" + "a".repeat(2048)
        assertTrue(validatePlayUrl(tooLong) is PlayUrlResult.Failed)
    }

    @Test
    fun acceptsUrlAtLengthLimit() {
        val atLimit = "https://e.co/" + "a".repeat(2048 - "https://e.co/".length)
        assertEquals(2048, atLimit.length)
        assertTrue(validatePlayUrl(atLimit) is PlayUrlResult.Success)
    }
}
