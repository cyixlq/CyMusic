package top.cyixlq.cymusic.source

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LxResponseTest {

    private val gson = Gson()

    /** 真实响应体（doc/[3] response_88.lxmusic.中国_message.txt）。 */
    private val realBody =
        """{"code":0,"msg":"success","data":"http:\/\/car-er.kuwo.cn\/22b04ce814c4044b945fefd0b5f9346f\/6ae93f7d\/resource\/30106\/trackmedia\/M500000bYDlc2XxKLs.mp3","extra":{"cache":false,"quality":{"target":"128k","result":"128k"},"expire":{"time":1793674637,"canExpire":true}}}"""

    @Test
    fun parsesRealSuccessBody() {
        val body = gson.fromJson(realBody, MusicUrlResponse::class.java)
        assertEquals(0, body.code)
        assertEquals("success", body.msg)
        assertEquals(
            "http://car-er.kuwo.cn/22b04ce814c4044b945fefd0b5f9346f/6ae93f7d/resource/30106/trackmedia/M500000bYDlc2XxKLs.mp3",
            body.data,
        )
        assertEquals("128k", body.extra?.quality?.target)
        assertEquals("128k", body.extra?.quality?.result)
        assertEquals(1793674637L, body.extra?.expire?.time)
        assertEquals(true, body.extra?.expire?.canExpire)
        assertEquals(false, body.extra?.cache)
    }

    @Test
    fun parsesErrorBodyWithoutData() {
        val body = gson.fromJson("""{"code":1,"msg":"block ip"}""", MusicUrlResponse::class.java)
        assertEquals(1, body.code)
        assertEquals("block ip", body.msg)
        assertNull(body.data)
    }

    @Test
    fun pluginReplyExtractsStringData() {
        val reply = gson.fromJson(
            """{"requestKey":"k","status":true,"result":{"data":"http://a/b.mp3","type":"128k"}}""",
            PluginReply::class.java,
        )
        assertTrue(reply.status)
        assertEquals("http://a/b.mp3", reply.result?.extractUrl())
    }

    @Test
    fun pluginReplyExtractsObjectDataWithUrlField() {
        val reply = gson.fromJson(
            """{"requestKey":"k","status":true,"result":{"data":{"url":"http://c/d.mp3"}}}""",
            PluginReply::class.java,
        )
        assertEquals("http://c/d.mp3", reply.result?.extractUrl())
    }

    @Test
    fun urlFromPayloadHandlesRealSuccessShape() {
        val payload = """{"requestKey":"k","status":true,"result":{"data":"http:\/\/car-er.kuwo.cn\/22b04ce8\/6ae93f7d\/resource\/trackmedia\/M500.mp3","type":"128k"}}"""
        assertEquals(
            "http://car-er.kuwo.cn/22b04ce8/6ae93f7d/resource/trackmedia/M500.mp3",
            PluginMusicUrlResult.urlFromPayload(payload),
        )
    }

    @Test
    fun urlFromPayloadReturnsNullWhenStatusIsFalse() {
        val payload = """{"requestKey":"k","status":false,"errorMessage":"block ip"}"""
        assertNull(PluginMusicUrlResult.urlFromPayload(payload))
    }

    @Test
    fun urlFromPayloadReturnsNullOnMalformedJson() {
        assertNull(PluginMusicUrlResult.urlFromPayload("not json"))
    }

    @Test
    fun pluginReplyWithoutUsableDataYieldsNull() {
        val nullData = gson.fromJson("""{"status":true,"result":{"data":null}}""", PluginReply::class.java)
        assertNull(nullData.result?.extractUrl())

        val objectWithoutUrl = gson.fromJson("""{"status":true,"result":{"data":{"x":1}}}""", PluginReply::class.java)
        assertNull(objectWithoutUrl.result?.extractUrl())

        val noResult = gson.fromJson("""{"status":false,"errorMessage":"block ip"}""", PluginReply::class.java)
        assertNull(noResult.result?.extractUrl())
    }
}
