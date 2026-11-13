package top.cyixlq.cymusic.data.repository

import top.cyixlq.cymusic.platform.PlatformHttp
import top.cyixlq.cymusic.utils.GsonUtil

/**
 * 热门搜索词。
 *
 * 与音源平台无关：不管当前选中哪个平台，热搜都走同一个酷我热词接口
 * （这是需求方指定的数据来源）。接口只需要少量公共参数，不需要设备指纹。
 */
class HotSearchRepository(
    private val http: PlatformHttp = PlatformHttp(),
) {

    /**
     * 取热搜词，按接口给的顺序返回（已是按热度排序）。
     *
     * 失败时返回空列表：热搜只是搜索页的辅助内容，拿不到不该挡住用户输入。
     */
    suspend fun hotWords(): List<String> {
        val text = try {
            http.fetchText(HOT_WORD_URL, HEADERS)
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (_: Exception) {
            return emptyList()
        }
        val body = GsonUtil.fromJson<HotWordResponse>(text) ?: return emptyList()
        if (body.status != "ok") return emptyList()
        return body.tagValue
            .mapNotNull { it.key?.trim()?.takeIf { key -> key.isNotEmpty() } }
            .distinct()
    }

    private data class HotWordResponse(
        @com.google.gson.annotations.SerializedName("status") val status: String? = null,
        @com.google.gson.annotations.SerializedName("tagvalue") val tagValue: List<HotWordItem> = emptyList(),
    )

    private data class HotWordItem(
        @com.google.gson.annotations.SerializedName("key") val key: String? = null,
    )

    companion object {
        /**
         * 酷我热词接口。只保留 `rformat/encoding/neworder/tabid` 这几个公共参数：
         * 抓包里那些 `user/android_id/devid/encvCookies` 属于设备标识，不需要也不应带进应用。
         */
        private const val HOT_WORD_URL =
            "http://hotword.kuwo.cn/hotword.s?corp=kuwo&plat=kwplayer_ar" +
                "&rformat=json&encoding=utf8&neworder=1&tabid=1"

        private val HEADERS = mapOf(
            "User-Agent" to "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36",
        )
    }
}
