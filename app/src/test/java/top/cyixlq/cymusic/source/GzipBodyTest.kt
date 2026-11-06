package top.cyixlq.cymusic.source

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GzipBodyTest {

    private fun optionsWith(vararg headerNames: String): JSONObject {
        val headers = JSONObject()
        headerNames.forEach { headers.put(it, "gzip") }
        return JSONObject().put("headers", headers)
    }

    @Test
    fun needsGunzipWhenPluginSetAcceptEncodingAndResponseIsGzip() {
        assertTrue(SourceHttp.needsManualGunzip(optionsWith("Accept-Encoding"), "gzip"))
        assertTrue(SourceHttp.needsManualGunzip(optionsWith("accept-encoding"), "GZIP"))
    }

    @Test
    fun noGunzipWhenPluginDidNotSetAcceptEncoding() {
        assertFalse(SourceHttp.needsManualGunzip(optionsWith("Content-Type"), "gzip"))
        assertFalse(SourceHttp.needsManualGunzip(null, "gzip"))
        assertFalse(SourceHttp.needsManualGunzip(JSONObject(), "gzip"))
    }

    @Test
    fun noGunzipWhenResponseIsNotGzip() {
        assertFalse(SourceHttp.needsManualGunzip(optionsWith("Accept-Encoding"), null))
        assertFalse(SourceHttp.needsManualGunzip(optionsWith("Accept-Encoding"), "br"))
    }
}
