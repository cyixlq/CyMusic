package top.cyixlq.cymusic.data.repository

import top.cyixlq.cymusic.model.bean.Platform

/**
 * 从歌单分享链接里解析出「平台 + 歌单 ID」。
 *
 * 各平台链接格式与对标项目 `musicSdk[source]/songList.js` 的 `listDetailLink` 一致：
 *
 * - 酷我 `https://www.kuwo.cn/playlist_detail/2886046289`、`https://m.kuwo.cn/h5app/playlist/2736267853?t=...`
 * - 酷狗 `https://www.kugou.com/yy/special/single/1067062.html`
 * - QQ   `https://y.qq.com/n/yqq/playlist/7217720898.html`、`.../taoge.html?...&id=7217720898`
 * - 网易 `https://music.163.com/playlist?id=123`、`.../playlist/123/1/...`
 * - 咪咕 `https://music.migu.cn/v3/music/playlist/161044573?page=1`
 *
 * 解析只做字符串匹配，不发网络请求：短链需要跳转的场景交给平台接口报错，
 * 不在本地猜。
 */
object PlaylistLinkParser {

    data class Parsed(val platform: Platform, val playlistId: String)

    /** 依次尝试各平台；无法识别返回 null。 */
    fun parse(rawLink: String): Parsed? {
        val link = rawLink.trim()
        if (link.isEmpty()) return null
        // 先按域名收敛平台，避免把 QQ 的 id 当成网易的。
        val host = hostOf(link)
        return when {
            host.contains("kuwo") -> matchKw(link)?.let { Parsed(Platform.KW, it) }
            host.contains("kugou") -> matchKg(link)?.let { Parsed(Platform.KG, it) }
            host.contains("qq.com") -> matchTx(link)?.let { Parsed(Platform.TX, it) }
            host.contains("163.com") -> matchWy(link)?.let { Parsed(Platform.WY, it) }
            host.contains("migu") -> matchMg(link)?.let { Parsed(Platform.MG, it) }
            // 认不出域名时不做猜测：猜错平台拉到的会是别人的歌单。
            else -> null
        }
    }

    /**
     * 纯数字视为「当前平台的歌单 ID」。
     *
     * 用户常常直接粘贴 ID 而不是完整链接，这时平台由设置里的当前音源决定，
     * 因此这里只返回 ID，平台留给调用方补。
     */
    fun idOnly(rawLink: String): String? =
        rawLink.trim().takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

    private fun hostOf(link: String): String {
        val withoutScheme = link.substringAfter("://", link).substringBefore('/')
        return withoutScheme.lowercase()
    }

    /** 酷我：`/playlist_detail/123` 或 `/playlist/123`。 */
    private fun matchKw(link: String): String? =
        Regex("""/(?:playlist_detail|playlist)/(\d+)""").find(link)?.groupValues?.get(1)

    /** 酷狗：`/special/single/123.html` 或其它 `.../123.html`。 */
    private fun matchKg(link: String): String? =
        Regex("""/(\d+)\.html""").find(link)?.groupValues?.get(1)

    /** QQ：`/playlist/123` 优先，其次是 `?...&id=123`。 */
    private fun matchTx(link: String): String? =
        Regex("""/playlist/(\d+)""").find(link)?.groupValues?.get(1)
            ?: Regex("""[?&]id=(\d+)""").find(link)?.groupValues?.get(1)

    /** 网易：`/playlist/123/1/..` 优先，其次是 `?id=123`。 */
    private fun matchWy(link: String): String? =
        Regex("""/playlist/(\d+)""").find(link)?.groupValues?.get(1)
            ?: Regex("""[?&]id=(\d+)""").find(link)?.groupValues?.get(1)

    /** 咪咕：`/music/playlist/123` 或 `?playlistId=123`。 */
    private fun matchMg(link: String): String? =
        Regex("""/playlist/(\d+)""").find(link)?.groupValues?.get(1)
            ?: Regex("""[?&](?:playlistId|id)=(\d+)""").find(link)?.groupValues?.get(1)
}
