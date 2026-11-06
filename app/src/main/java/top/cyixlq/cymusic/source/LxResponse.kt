package top.cyixlq.cymusic.source

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName

/**
 * 解析播放地址后端 `/v4s/url/{source}/{id}/{quality}` 的响应体。
 * 样例：{"code":0,"msg":"success","data":"http://...","extra":{"cache":false,
 * "quality":{"target":"128k","result":"128k"},"expire":{"time":1793674637,"canExpire":true}}}
 */
data class MusicUrlResponse(
    @SerializedName("code") val code: Int = -1,
    @SerializedName("msg") val msg: String? = null,
    /** 播放地址；样例中为字符串。 */
    @SerializedName("data") val data: String? = null,
    @SerializedName("extra") val extra: MusicUrlExtra? = null,
)

data class MusicUrlExtra(
    @SerializedName("cache") val cache: Boolean? = null,
    @SerializedName("quality") val quality: MusicUrlQuality? = null,
    @SerializedName("expire") val expire: MusicUrlExpire? = null,
)

data class MusicUrlQuality(
    /** 请求的音质。 */
    @SerializedName("target") val target: String? = null,
    /** 实际返回的音质，可能低于请求值。 */
    @SerializedName("result") val result: String? = null,
)

data class MusicUrlExpire(
    @SerializedName("time") val time: Long? = null,
    @SerializedName("canExpire") val canExpire: Boolean? = null,
)

/** 插件经 `lx` 协议回传的 `musicUrl` 结果。 */
data class PluginReply(
    @SerializedName("requestKey") val requestKey: String? = null,
    @SerializedName("status") val status: Boolean = false,
    @SerializedName("result") val result: PluginMusicUrlResult? = null,
    @SerializedName("errorMessage") val errorMessage: String? = null,
)

data class PluginMusicUrlResult(
    /** 可能是字符串形式的地址，也可能是 `{ "url": ... }` 对象，见 [extractUrl]。 */
    @SerializedName("data") val data: JsonElement? = null,
    @SerializedName("type") val type: String? = null,
) {
    fun extractUrl(): String? {
        val element = data ?: return null
        if (element.isJsonNull) return null
        if (element.isJsonPrimitive) {
            return element.asString.takeIf { it.isNotBlank() }
        }
        if (element.isJsonObject) {
            val url = element.asJsonObject.get("url") ?: return null
            if (!url.isJsonPrimitive) return null
            return url.asString.takeIf { it.isNotBlank() }
        }
        return null
    }

    companion object {
        /** 从插件回传的完整 payload 中取出播放地址；任何异常或格式错误返回 null。 */
        fun urlFromPayload(payloadJson: String): String? = runCatching {
            val reply = com.google.gson.Gson().fromJson(payloadJson, PluginReply::class.java) ?: return null
            if (!reply.status) return null
            reply.result?.extractUrl()
        }.getOrNull()
    }
}
