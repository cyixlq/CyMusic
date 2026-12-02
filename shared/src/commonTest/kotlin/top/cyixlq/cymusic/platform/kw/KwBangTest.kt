package top.cyixlq.cymusic.platform.kw

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform
import top.cyixlq.cymusic.model.bean.Quality

/**
 * 榜单详情（Q22 已解除暂缓）的离线测试。
 *
 * 覆盖 DTO 解析与歌曲映射；加密链路需要真实服务端，放在 `LiveSmokeTest`。
 */
class KwBangTest {

    private val gson = Gson()

    private val fixture = """
        {"code":200,"data":{"total":"299","name":"酷我飙升榜","musiclist":[
          {"id":"662785439","name":"说好再见却再也不见","artist":"迟嘉良","album":"说好再见",
           "duration":"223","pic300":"http://img1.kuwo.cn/a.jpg",
           "n_minfo":"level:h,bitrate:128,format:mp3,size:3.42Mb;level:p,bitrate:192,format:ogg,size:4.71Mb"}
        ]}}
    """.trimIndent()

    @Test
    fun parsesBangResponse() {
        val body = gson.fromJson(fixture, KwBangResponse::class.java)
        assertEquals(200, body.code)
        val data = body.data
        assertNotNull(data)
        assertEquals("299", data!!.total)
        assertEquals("酷我飙升榜", data.name)
        assertEquals(1, data.musiclist.size)
    }

    @Test
    fun mapsSongWithQualitiesAndHttpsCover() {
        val body = gson.fromJson(fixture, KwBangResponse::class.java)
        val song = body.data!!.musiclist.first().toSong()
        assertEquals(Platform.KW, song.platform)
        assertEquals("662785439", song.id)
        assertEquals("说好再见却再也不见", song.name)
        assertEquals("迟嘉良", song.artist)
        assertEquals("说好再见", song.album)
        // duration 单位是秒，实体统一毫秒
        assertEquals(223_000L, song.duration)
        // n_minfo 里的 128k 与 192k(ogg) 只保留项目支持的档位
        assertEquals(listOf(Quality.K128), song.availableQualities)
        assertTrue("封面必须为 https", song.cover!!.startsWith("https://"))
    }

    @Test
    fun missingOptionalFieldsDoNotThrow() {
        val minimal = """
            {"code":200,"data":{"total":"0","musiclist":[
              {"id":"1","name":"x","artist":"y"}
            ]}}
        """.trimIndent()
        val song = gson.fromJson(minimal, KwBangResponse::class.java).data!!.musiclist.first().toSong()
        assertEquals("1", song.id)
        assertEquals(0L, song.duration)
        assertEquals(null, song.cover)
        assertTrue(song.availableQualities.isEmpty())
    }
}
