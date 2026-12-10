package top.cyixlq.cymusic.source

import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class PluginHeader(
    val name: String,
    val description: String,
    val version: String,
    val author: String,
    val homepage: String,
) {
    companion object {
        private val HEADER_BLOCK = Regex("^/\\*[\\S\\s]+?\\*/")
        private val LINE = Regex("^\\s?\\*\\s?@(\\w+)\\s(.+)$")
        private val LIMITS = mapOf("name" to 24, "description" to 36, "author" to 56, "homepage" to 1024, "version" to 36)

        fun parse(script: String): PluginHeader {
            val fields = mutableMapOf<String, String>()
            val block = HEADER_BLOCK.find(script)?.value.orEmpty()
            for (line in block.split(Regex("\\r?\\n"))) {
                val match = LINE.find(line) ?: continue
                val key = match.groupValues[1]
                val limit = LIMITS[key] ?: continue
                fields[key] = match.groupValues[2].trim().let { if (it.length > limit) it.take(limit) + "..." else it }
            }
            return PluginHeader(
                name = fields["name"].orEmpty(),
                description = fields["description"].orEmpty(),
                version = fields["version"].orEmpty(),
                author = fields["author"].orEmpty(),
                homepage = fields["homepage"].orEmpty(),
            )
        }
    }
}

class SourceHttp(private val respond: (requestKey: String, response: JSONObject) -> Unit) {

    companion object {
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.100 Safari/537.36"

        /** 插件自行设置 Accept-Encoding 时 OkHttp 不做透明解压，需要原生补解压。 */
        fun needsManualGunzip(options: JSONObject?, contentEncoding: String?): Boolean {
            if (!contentEncoding.equals("gzip", ignoreCase = true)) return false
            val headers = options?.optJSONObject("headers") ?: return false
            return headers.keys().asSequence().any { it.equals("Accept-Encoding", ignoreCase = true) }
        }
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val calls = ConcurrentHashMap<String, Call>()

    fun execute(request: JSONObject) {
        val requestKey = request.optString("requestKey")
        val url = request.optString("url")
        val options = request.optJSONObject("options")
        val okRequest = runCatching { buildRequest(url, options) }.getOrElse {
            respond(requestKey, failure(it))
            return
        }
        val call = client.newCall(okRequest)
        calls[requestKey] = call
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                calls.remove(requestKey)
                respond(requestKey, failure(e))
            }

            override fun onResponse(call: Call, response: Response) {
                calls.remove(requestKey)
                response.use { respond(requestKey, success(it, options)) }
            }
        })
    }

    fun cancel(requestKey: String) {
        calls.remove(requestKey)?.cancel()
    }

    private fun buildRequest(url: String, options: JSONObject?): Request {
        val scheme = url.toHttpUrlOrNull()?.scheme
        require(scheme == "http" || scheme == "https") { "unsupported scheme" }
        val method = (options?.optString("method") ?: "get").uppercase()
        val builder = Request.Builder().url(url)
        builder.header("User-Agent", DEFAULT_USER_AGENT)
        builder.header("Accept", "application/json")
        options?.optJSONObject("headers")?.let { headers ->
            headers.keys().forEach { builder.header(it, headers.optString(it)) }
        }
        val body: RequestBody? = when {
            method == "GET" || method == "HEAD" -> null
            options?.has("form") == true -> {
                val form = options.optJSONObject("form") ?: JSONObject()
                val fb = FormBody.Builder()
                form.keys().forEach { fb.add(it, form.optString(it)) }
                fb.build()
            }
            options?.has("body") == true -> {
                // `opt` 在键不存在时返回 null，但上面的 `has("body")` 已经保证键存在。
                // 插件仍可能显式写 `"body": null`，那种情况按空串处理。
                val raw: Any? = options.opt("body")
                val type = options.optJSONObject("headers")?.optString("Content-Type")?.takeIf { it.isNotBlank() }
                    ?: "application/json"
                (raw?.toString() ?: "").toRequestBody(type.toMediaType())
            }
            else -> "".toRequestBody(null)
        }
        return builder.method(method, body).build()
    }

    private fun success(response: Response, options: JSONObject?): JSONObject {
        // OkHttp 5 起 `Response.body` 非空，不再需要 elvis 兜底。
        val raw = response.body.bytes()
        val pluginSetEncoding = needsManualGunzip(options, response.header("Content-Encoding"))
        val bytes = if (pluginSetEncoding) gunzip(raw) else raw
        val binary = options?.optBoolean("binary") == true
        val headers = JSONObject()
        response.headers.names().forEach { name ->
            if (pluginSetEncoding && name.equals("Content-Encoding", ignoreCase = true)) return@forEach
            headers.put(name.lowercase(), response.headers[name])
        }
        val text = String(bytes, Charsets.UTF_8)
        val body: Any = if (binary) text else parseBody(text)
        return JSONObject()
            .put("statusCode", response.code)
            .put("statusMessage", response.message)
            .put("headers", headers)
            .put("binary", binary)
            .put("bodyBytes", bytes.size)
            .put("body", body)
    }

    private fun gunzip(data: ByteArray): ByteArray = runCatching {
        java.util.zip.GZIPInputStream(data.inputStream()).use { it.readBytes() }
    }.getOrElse { data }

    private fun parseBody(text: String): Any = runCatching { JSONObject(text) }
        .recoverCatching { JSONArray(text) }
        .getOrElse { text }

    private fun failure(e: Throwable): JSONObject = JSONObject()
        .put("statusCode", 0)
        .put("statusMessage", "")
        .put("headers", JSONObject())
        .put("body", JSONObject.NULL)
        .put("networkError", e.javaClass.simpleName + ": " + (e.message ?: ""))
}
