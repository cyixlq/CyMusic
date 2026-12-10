package top.cyixlq.cymusic.platform

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import top.cyixlq.cymusic.utils.GsonUtil
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 平台数据层统一异常：响应不符合预期时抛出，界面按可读错误展示（R2 验收）。 */
class PlatformParseException(message: String) : IOException(message)

/**
 * 平台 HTTP 执行器（技术方案 6）。wy、tx、mg、kg 共用。
 *
 * 与 kw 的 `KwFetcher` 保持相同的调用形态：`getJson` / `postForm` / `postJson` / `fetchText`。
 * 独立 OkHttp 客户端，不挂载任何站点专属拦截器。
 */
class PlatformHttp(
    private val gson: Gson = GsonUtil.getGson(),
) {

    suspend fun <T> getJson(url: String, type: Class<T>, headers: Map<String, String> = emptyMap()): T {
        val text = fetchText(url, headers)
        return gson.fromJson(text, type) ?: throw PlatformParseException("empty body: ${url.substringBefore('?')}")
    }

    suspend fun <T> postForm(
        url: String,
        form: Map<String, String>,
        type: Class<T>,
        headers: Map<String, String> = emptyMap(),
    ): T = withContext(Dispatchers.IO) {
        val builder = FormBody.Builder()
        form.forEach { (key, value) -> builder.add(key, value) }
        val requestBuilder = Request.Builder().url(url).post(builder.build())
        headers.forEach { (key, value) -> requestBuilder.header(key, value) }
        val text = execute(requestBuilder.build())
        gson.fromJson(text, type) ?: throw PlatformParseException("empty body: ${url.substringBefore('?')}")
    }

    suspend fun <T> postJson(
        url: String,
        body: String,
        type: Class<T>,
        headers: Map<String, String> = emptyMap(),
    ): T {
        val text = fetchText(url, headers, postBody = body)
        return gson.fromJson(text, type) ?: throw PlatformParseException("empty body: ${url.substringBefore('?')}")
    }

    suspend fun fetchText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        postBody: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val parsedUrl = url.toHttpUrlOrNull() ?: throw PlatformParseException("invalid url")
        val builder = Request.Builder().url(parsedUrl)
        headers.forEach { (key, value) -> builder.header(key, value) }
        if (postBody != null) {
            builder.post(postBody.toRequestBody(JSON_MEDIA_TYPE))
        }
        execute(builder.build())
    }

    private fun execute(request: Request): String {
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            // OkHttp 5 起 `Response.body` 是非空类型（旧版可空），不需要再判空。
            return response.body.string()
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .build()
        }
    }
}

/** 把 `//host/path`、`http://host/path` 统一改写成 https，避免 targetSdk 36 的明文限制。 */
internal fun String.forceHttps(): String = when {
    startsWith("//") -> "https:$this"
    startsWith("http://") -> "https://" + removePrefix("http://")
    else -> this
}
