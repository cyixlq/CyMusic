package top.cyixlq.cymusic.m0

import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LxSourceProbeTest {

    private val lines = mutableListOf<String>()

    private fun record(line: String) {
        synchronized(lines) { lines += line }
        Log.i(TAG, line)
    }

    private lateinit var ctx: QuickJSContext
    private lateinit var jsThread: HandlerThread
    private lateinit var jsHandler: Handler
    private val key = UUID.randomUUID().toString()
    private val initLatch = CountDownLatch(1)
    @Volatile private var initPayload: String? = null
    @Volatile private var musicUrlLatch = CountDownLatch(1)
    @Volatile private var musicUrlPayload: String? = null

    private fun onJs(block: () -> Unit) {
        jsHandler.post(block)
    }

    @Test
    fun probe() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val pluginId = appContext.resources.getIdentifier("lx_music_source_fish", "raw", appContext.packageName)
        val pluginSource = appContext.resources.openRawResource(pluginId).bufferedReader().use { it.readText() }
        val preload = InstrumentationRegistry.getInstrumentation().context.assets
            .open("script/user-api-preload.js").bufferedReader().use { it.readText() }

        jsThread = HandlerThread("JavaScriptThread").apply { start() }
        jsHandler = Handler(jsThread.looper)

        val setupDone = CountDownLatch(1)
        onJs {
            QuickJSLoader.init()
            ctx = QuickJSContext.create()
            ctx.setConsole(ProbeConsole())
            registerNativeFunctions()
            val setupStart = System.nanoTime()
            ctx.evaluate(preload)
            val header = parseScriptHeader(pluginSource)
            record("header_fields=${header.keys.joinToString(",")} name=${header["name"]} version=${header["version"]} author_len=${header["author"]?.length ?: 0} homepage_len=${header["homepage"]?.length ?: 0}")
            ctx.getGlobalObject().getJSFunction("lx_setup").callVoid(
                key,
                "user_api_m0_probe",
                header["name"].orEmpty(),
                header["description"].orEmpty(),
                header["version"].orEmpty(),
                header["author"].orEmpty(),
                header["homepage"].orEmpty(),
                pluginSource,
            )
            record("setup_ms=${(System.nanoTime() - setupStart) / 1_000_000} plugin_bytes=${pluginSource.length}")
            setupDone.countDown()
        }
        setupDone.await(20, TimeUnit.SECONDS)

        val evalDone = CountDownLatch(1)
        onJs {
            val evalStart = System.nanoTime()
            try {
                ctx.evaluate(pluginSource, "lx_music_source_fish.js")
                record("evaluate=ok elapsed_ms=${(System.nanoTime() - evalStart) / 1_000_000}")
            } catch (e: Exception) {
                record("evaluate=FAILED ${e.message?.take(300)}")
            }
            evalDone.countDown()
        }
        evalDone.await(30, TimeUnit.SECONDS)

        val initOk = initLatch.await(15, TimeUnit.SECONDS)
        record("init_received=$initOk")
        val envDone = CountDownLatch(1)
        onJs {
            val env = ctx.evaluate("JSON.stringify({env: lx.env, version: lx.version, hasNative: typeof __lx_native_call__, lxKeys: Object.keys(lx).sort()})")
            record("lx_probe=$env")
            envDone.countDown()
        }
        envDone.await(10, TimeUnit.SECONDS)
        val init = initPayload?.let { JSONObject(it) }
        record("init_status=${init?.optBoolean("status")} init_error=${init?.optString("errorMessage")?.take(200)}")
        val sources = init?.optJSONObject("info")?.optJSONObject("sources")
        if (sources != null) {
            sources.keys().forEach { src ->
                val s = sources.getJSONObject(src)
                record("source=$src type=${s.optString("type")} actions=${s.optJSONArray("actions")} qualitys=${s.optJSONArray("qualitys")}")
            }
        }

        if (initOk && init?.optBoolean("status") == true) {
            val sample = JSONObject()
                .put("id", "kw-probe-sample")
                .put("name", "稻香")
                .put("singer", "周杰伦")
                .put("source", "kw")
                .put("interval", "03:43")
                .put("songmid", "7201115")
            for (quality in listOf("128k", "320k", "flac", "flac24bit")) {
                musicUrlLatch = CountDownLatch(1)
                musicUrlPayload = null
                record("calling musicUrl quality=$quality")
                requestMusicUrl("kw", quality, sample)
                val got = musicUrlLatch.await(20, TimeUnit.SECONDS)
                val payload = musicUrlPayload?.let { JSONObject(it) }
                val ok = payload?.optBoolean("status") == true
                val url = payload?.optJSONObject("result")?.optJSONObject("data")?.optString("url").orEmpty()
                record("musicUrl quality=$quality received=$got status=$ok url_scheme=${url.substringBefore("://", "none")} url_host=${hostOf(url)} url_len=${url.length} error=${payload?.optString("errorMessage")}")
            }

            for (attempt in 1..3) {
                musicUrlLatch = CountDownLatch(1)
                musicUrlPayload = null
                requestMusicUrl("kw", "flac24bit", sample)
                val got = musicUrlLatch.await(20, TimeUnit.SECONDS)
                val payload = musicUrlPayload?.let { JSONObject(it) }
                record("retry flac24bit attempt=$attempt received=$got status=${payload?.optBoolean("status")} error=${payload?.optString("errorMessage")}")
            }

            val other = JSONObject()
                .put("id", "kw-probe-sample-2")
                .put("name", "晴天")
                .put("singer", "周杰伦")
                .put("source", "kw")
                .put("interval", "04:29")
                .put("songmid", "228908")
            musicUrlLatch = CountDownLatch(1)
            musicUrlPayload = null
            requestMusicUrl("kw", "flac24bit", other)
            val gotOther = musicUrlLatch.await(20, TimeUnit.SECONDS)
            val otherPayload = musicUrlPayload?.let { JSONObject(it) }
            record("control flac24bit other_song received=$gotOther status=${otherPayload?.optBoolean("status")} error=${otherPayload?.optString("errorMessage")}")
        }

        onJs { ctx.destroy() }
        jsThread.quitSafely()
        writeReport()
    }

    private fun registerNativeFunctions() {
        val global = ctx.getGlobalObject()
        global.setProperty("__lx_native_call__", JSCallFunction { args ->
            if (args[0] == key) handleNative(args[1] as String, args[2] as String)
            null
        })
        global.setProperty("__lx_native_call__utils_str2b64", JSCallFunction { args ->
            Base64.encodeToString((args[0] as String).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        })
        global.setProperty("__lx_native_call__utils_b642buf", JSCallFunction { args ->
            Base64.decode((args[0] as String).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                .joinToString(prefix = "[", postfix = "]") { (it.toInt() and 0xFF).toString() }
        })
        global.setProperty("__lx_native_call__utils_str2md5", JSCallFunction { args ->
            val decoded = URLDecoder.decode(args[0] as String, "UTF-8")
            MessageDigest.getInstance("MD5").digest(decoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        })
        global.setProperty("__lx_native_call__set_timeout", JSCallFunction { args ->
            val id = args[0]
            val delay = (args[1] as Number).toLong()
            jsHandler.postDelayed({
                ctx.getGlobalObject().getJSFunction("__lx_native__").callVoid(key, "__set_timeout__", id)
            }, delay)
            null
        })
    }

    private fun requestMusicUrl(source: String, quality: String, musicInfo: JSONObject) {
        val payload = JSONObject()
            .put("requestKey", "probe-${UUID.randomUUID()}")
            .put("data", JSONObject()
                .put("source", source)
                .put("action", "musicUrl")
                .put("info", JSONObject().put("type", quality).put("musicInfo", musicInfo)))
        onJs {
            ctx.getGlobalObject().getJSFunction("__lx_native__")
                .callVoid(key, "request", payload.toString())
        }
    }

    private fun handleNative(action: String, data: String) {
        when (action) {
            "init" -> {
                initPayload = data
                initLatch.countDown()
            }
            "request" -> {
                val req = JSONObject(data)
                val options = req.optJSONObject("options")
                val url = req.optString("url")
                val requestKey = req.optString("requestKey")
                record("js_http_request host=${hostOf(url)} path=${pathOf(url)} query_keys=${queryKeysOf(url)} method=${options?.optString("method")} option_keys=${options?.keys()?.asSequence()?.toList()} headers=${options?.optJSONObject("headers")?.keys()?.asSequence()?.toList()} binary=${options?.optBoolean("binary")}")
                record("js_http_fp_matches_plugin_config=${fpMatchesPluginConfig(url, pluginConfigFingerprint)}")
                val response = executeHttp(url, options)
                record("js_http_response status=${response.optInt("statusCode")} bytes=${response.optInt("bodyBytes")} content_type=${response.optJSONObject("headers")?.optString("content-type")} body_kind=${bodyKind(response.opt("body"))} body_keys=${bodyKeys(response.opt("body"))} network_error=${response.optString("networkError", "none")} body_preview=${previewBody(response.opt("body"))}")
                record("js_http_response_shape ${shapeOf(response.opt("body"))}")
                jsHandler.post {
                    ctx.getGlobalObject().getJSFunction("__lx_native__").callVoid(
                        key, "response", JSONObject()
                            .put("requestKey", requestKey)
                            .put("error", JSONObject.NULL)
                            .put("response", response).toString()
                    )
                }
            }
            "response" -> {
                musicUrlPayload = data
                musicUrlLatch.countDown()
            }
            "cancelRequest" -> record("js_cancel_request")
            "log" -> record("js_log=${data.take(200)}")
            "showUpdateAlert" -> record("js_update_alert=${data.take(120)}")
            else -> record("unknown_action=$action")
        }
    }

    private fun shapeOf(value: Any?, depth: Int = 0): String {
        if (depth > 3) return "..."
        return when (value) {
            null, JSONObject.NULL -> "null"
            is JSONObject -> "{" + value.keys().asSequence().toList().joinToString(",") { k ->
                "$k:" + shapeOf(value.opt(k), depth + 1)
            } + "}"
            is org.json.JSONArray -> "[" + (if (value.length() > 0) shapeOf(value.opt(0), depth + 1) else "") + "]x${value.length()}"
            is String -> "str(${value.length})"
            is Number -> "num"
            is Boolean -> "bool"
            else -> value.javaClass.simpleName
        }
    }

    private fun previewBody(body: Any?): String = when (body) {
        is String -> body.take(120)
        is JSONObject -> body.toString().take(120)
        else -> "-"
    }

    private fun bodyKind(body: Any?): String = when (body) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> "object"
        is org.json.JSONArray -> "array"
        is String -> "string(${body.length})"
        else -> body.javaClass.simpleName
    }

    private fun bodyKeys(body: Any?): String = when (body) {
        is JSONObject -> body.keys().asSequence().toList().joinToString(",")
        else -> "-"
    }

    private fun parseScriptHeader(script: String): Map<String, String> {
        val header = Regex("^/\\*[\\S\\s]+?\\*/").find(script)?.value
            ?: return emptyMap()
        val rxp = Regex("^\\s?\\*\\s?@(\\w+)\\s(.+)$")
        val limits = mapOf("name" to 24, "description" to 36, "author" to 56, "homepage" to 1024, "version" to 36)
        val out = mutableMapOf<String, String>()
        for (line in header.split(Regex("\\r?\\n"))) {
            val match = rxp.find(line) ?: continue
            val key = match.groupValues[1]
            val limit = limits[key] ?: continue
            out[key] = match.groupValues[2].trim().let { if (it.length > limit) it.substring(0, limit) + "..." else it }
        }
        for (key in limits.keys) out.putIfAbsent(key, "")
        return out
    }

    private fun pluginConfigFingerprint(): String {
        val source = InstrumentationRegistry.getInstrumentation().targetContext.resources
            .openRawResource(
                InstrumentationRegistry.getInstrumentation().targetContext.resources
                    .getIdentifier("lx_music_source_fish", "raw", InstrumentationRegistry.getInstrumentation().targetContext.packageName)
            ).bufferedReader().use { it.readText() }
        return Regex("\"fingerprint\"\\s*:\\s*\"([^\"]+)\"").find(source)?.groupValues?.get(1) ?: ""
    }

    private val pluginConfigFingerprint: String by lazy { pluginConfigFingerprint() }

    private fun fpMatchesPluginConfig(url: String, expected: String): String {
        if (expected.isEmpty()) return "config_missing"
        val fp = try {
            URI(url).rawQuery?.split("&")?.firstOrNull { it.startsWith("fp=") }?.substringAfter("=")
        } catch (_: Exception) {
            null
        } ?: return "fp_absent"
        return if (fp == expected) "match" else "mismatch"
    }

    private fun queryKeysOf(url: String): String = try {
        URI(url).rawQuery?.split("&")?.map { it.substringBefore("=") }?.joinToString(",") ?: "none"
    } catch (_: Exception) {
        "invalid"
    }

    private fun pathOf(url: String): String = try {
        URI(url).path ?: "/"
    } catch (_: Exception) {
        "invalid"
    }

    private fun hostOf(url: String): String = try {
        URI(url).host ?: "none"
    } catch (_: Exception) {
        "invalid"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun executeHttp(url: String, options: JSONObject?): JSONObject {
        val result = JSONObject()
        try {
            val method = (options?.optString("method") ?: "get").uppercase()
            val timeoutMs = options?.optLong("timeout", 0L) ?: 0L
            val client = if (timeoutMs > 0) {
                http.newBuilder().callTimeout(minOf(timeoutMs, 60_000L), TimeUnit.MILLISECONDS).build()
            } else {
                http
            }
            val headersJson = options?.optJSONObject("headers")
            val reqBuilder = Request.Builder().url(url)
            headersJson?.keys()?.forEach { name ->
                reqBuilder.header(name, headersJson.optString(name))
            }

            val body: RequestBody? = when {
                method == "GET" || method == "HEAD" -> null
                options?.has("form") == true -> {
                    val form = options.optJSONObject("form") ?: JSONObject()
                    val builder = FormBody.Builder()
                    form.keys().forEach { builder.add(it, form.optString(it)) }
                    builder.build()
                }
                options?.has("body") == true -> {
                    val raw = options.opt("body")
                    val text = if (raw is String) raw else raw.toString()
                    val type = headersJson?.optString("Content-Type")?.takeIf { it.isNotBlank() }
                        ?: "application/json"
                    text.toRequestBody(type.toMediaType())
                }
                else -> "".toRequestBody(null)
            }
            reqBuilder.method(method, body)

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                val binary = options?.optBoolean("binary") == true
                val headers = JSONObject()
                resp.headers.names().forEach { headers.put(it.lowercase(), resp.headers[it]) }
                val text = String(bytes, Charsets.UTF_8)
                val parsedBody: Any = if (binary) {
                    "<binary ${bytes.size} bytes>"
                } else {
                    try {
                        JSONObject(text)
                    } catch (_: Exception) {
                        try {
                            org.json.JSONArray(text)
                        } catch (_: Exception) {
                            text
                        }
                    }
                }
                result.put("statusCode", resp.code)
                result.put("statusMessage", resp.message)
                result.put("headers", headers)
                result.put("binary", binary)
                result.put("bodyBytes", bytes.size)
                result.put("body", parsedBody)
            }
        } catch (e: Exception) {
            result.put("statusCode", 0)
            result.put("statusMessage", "")
            result.put("headers", JSONObject())
            result.put("body", JSONObject.NULL)
            result.put("networkError", e.javaClass.simpleName + ": " + (e.message ?: ""))
        }
        return result
    }

    private inner class ProbeConsole : QuickJSContext.Console {
        override fun log(info: String) = record("console.log=${info.take(300)}")
        override fun info(info: String) = record("console.info=${info.take(300)}")
        override fun warn(info: String) = record("console.warn=${info.take(300)}")
        override fun error(info: String) = record("console.error=${info.take(300)}")
    }

    private fun writeReport() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        val file = File(dir, "m0-report.txt")
        synchronized(lines) { file.writeText(lines.joinToString("\n")) }
        Log.i(TAG, "report=${file.absolutePath}")
    }

    companion object {
        private const val TAG = "M0Probe"
    }
}
