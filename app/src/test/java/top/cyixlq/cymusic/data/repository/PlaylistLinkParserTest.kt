package top.cyixlq.cymusic.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.cyixlq.cymusic.model.bean.Platform

/**
 * 歌单链接解析。
 *
 * 格式与对标项目 `musicSdk[source]/songList.js` 的 `listDetailLink` 一致。
 * 解析错平台会拉到别人歌单，因此按域名收敛、认不出时不猜。
 */
class PlaylistLinkParserTest {

    @Test
    fun parsesKuwoLinks() {
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.KW, "2886046289"),
            PlaylistLinkParser.parse("https://www.kuwo.cn/playlist_detail/2886046289"),
        )
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.KW, "2736267853"),
            PlaylistLinkParser.parse("https://m.kuwo.cn/h5app/playlist/2736267853?t=qqfriend"),
        )
    }

    @Test
    fun parsesKugouLinks() {
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.KG, "1067062"),
            PlaylistLinkParser.parse("https://www.kugou.com/yy/special/single/1067062.html"),
        )
    }

    @Test
    fun parsesQqLinks() {
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.TX, "7217720898"),
            PlaylistLinkParser.parse("https://y.qq.com/n/yqq/playlist/7217720898.html"),
        )
        // 分享页把 ID 放在查询参数里。
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.TX, "7217720898"),
            PlaylistLinkParser.parse(
                "https://i.y.qq.com/n2/m/share/details/taoge.html?platform=11&id=7217720898&ADTAG=qfshare",
            ),
        )
    }

    @Test
    fun parsesNetEaseLinks() {
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.WY, "123456"),
            PlaylistLinkParser.parse("https://music.163.com/playlist?id=123456"),
        )
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.WY, "123456"),
            PlaylistLinkParser.parse("https://music.163.com/playlist/123456/1/"),
        )
    }

    @Test
    fun parsesMiguLinks() {
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.MG, "161044573"),
            PlaylistLinkParser.parse("https://music.migu.cn/v3/music/playlist/161044573?page=1"),
        )
    }

    /** 同一段路径在不同域名下要归属不同平台，不能串味。 */
    @Test
    fun samePathOnDifferentHostsMapsToDifferentPlatforms() {
        val kw = PlaylistLinkParser.parse("https://www.kuwo.cn/playlist/111")
        val wy = PlaylistLinkParser.parse("https://music.163.com/playlist/111")

        assertEquals(Platform.KW, kw?.platform)
        assertEquals(Platform.WY, wy?.platform)
    }

    @Test
    fun unknownHostIsNotGuessed() {
        assertNull(PlaylistLinkParser.parse("https://example.com/playlist/123"))
        assertNull(PlaylistLinkParser.parse("随便一段文字"))
        assertNull(PlaylistLinkParser.parse(""))
    }

    /** 纯数字是「当前平台歌单 ID」，平台由调用方补。 */
    @Test
    fun plainNumberIsTreatedAsId() {
        assertEquals("123456", PlaylistLinkParser.idOnly("123456"))
        assertEquals("123456", PlaylistLinkParser.idOnly("  123456  "))
        assertNull("带字母的不算纯 ID", PlaylistLinkParser.idOnly("12a456"))
        assertNull(PlaylistLinkParser.idOnly("https://www.kuwo.cn/playlist_detail/1"))
    }

    /** 首尾空白与大小写域名不影响解析。 */
    @Test
    fun trimsWhitespaceAndIgnoresHostCase() {
        assertEquals(
            PlaylistLinkParser.Parsed(Platform.KW, "42"),
            PlaylistLinkParser.parse("  https://WWW.KUWO.CN/playlist_detail/42  "),
        )
    }
}
