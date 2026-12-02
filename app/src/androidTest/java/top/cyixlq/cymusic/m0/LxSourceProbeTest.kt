package top.cyixlq.cymusic.m0

import android.util.Base64
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

/**
 * M0 探针：直接驱动 QuickJS + 预加载脚本 + 内置音源插件，把插件行为落盘成报告。
 *
 * Task 3 把运行时从 `wang.harlon.quickjs` 换成了 `quickjs-kt`，两者 API 差异：
 * - `QuickJSLoader.init()` + `QuickJSContext.create()` → `QuickJs.create(dispatcher)`
 * - `ctx.evaluate(code)` → `suspend js.evaluate<Any?>(code)`，必须跑在协程里
 * - `global.setProperty(name, JSCallFunction)` → `js.function(name) { args -> ... }`
 * - `ctx.setConsole(console)` → `js.define("console") { function("log") { ... } }`
 * - `ctx.getGlobalObject().getJSFunction(name).callVoid(...)` →
 *   `js.evaluate("globalThis.name(...)")`
 *
 * 探针保留原有的「独立 JS 线程 + 外部线程有界等待」结构：JS 调用集中在单线程
 * 调度器 `jsDispatcher` 上（`onJs` 负责投递与超时），插件回调（HTTP 响应回投）走
 * `jsScope.launch`，测试线程只用 `CountDownLatch.await(超时)` 等结果。
 */
@RunWith(AndroidJUnit4::class)
class LxSourceProbeTest {

    private val lines = mutableListOf<String>()

    private fun record(line: String) {
        synchronized(lines) { lines += line }
        Log.i(TAG, line)
    }

    /**
     * JS 运行时只能串行访问，全部 JS 操作固定在这条线程上。
     *
     * `isDaemon = true` 与生产 `SourceEngine` 一致：探针的超时语义是「调用方返回、
     * 那次求值自行跑完」，一个卡死的 `evaluate` 会长期占住这条线程，而
     * `jsDispatcher.close()` 也等不到它——非 daemon 的话 instrumentation 进程收尾
     * 会被拖住，而那恰恰是探针要诊断的场景。
     */
    private val jsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "JavaScriptThread").apply { isDaemon = true }
    }
    private val jsDispatcher = jsExecutor.asCoroutineDispatcher()
    private val jsScope = CoroutineScope(SupervisorJob() + jsDispatcher)

    /** `set_timeout` 的定时器：daemon 线程，探针结束不阻塞 JVM。 */
    private val jsScheduler = java.util.Timer("JavaScriptTimers", true)

    /** 只在 JS 线程上访问。 */
    private lateinit var js: QuickJs
    /** `js` 是否真的创建成功；boot 失败时 shutdownJs 不能碰未初始化的 lateinit。 */
    @Volatile private var jsCreated = false
    private val key = UUID.randomUUID().toString()
    private val initLatch = CountDownLatch(1)
    @Volatile private var initPayload: String? = null
    @Volatile private var musicUrlLatch = CountDownLatch(1)
    @Volatile private var musicUrlPayload: String? = null

    /**
     * 把一段 JS 操作投到专用 JS 线程并**有界**等待结果。
     *
     * 两条约束：
     * 1. **求值必须经 `jsDispatcher` 投递**。裸 `runBlocking { js.evaluate(…) }`
     *    （brief 原文那种写法）会在**调用线程**上就地执行，与 `jsScope` 里的回调
     *    并发踩同一个 `QuickJs` 实例——`QuickJs` 的所有权是「一条线程一个实例」。
     *    （`runBlocking(jsDispatcher) { … }` 因为 `ExecutorCoroutineDispatcher` 的
     *    `isDispatchNeeded` 恒为 true，确实会把 block dispatch 出去，那样也是安全的；
     *    这里统一走 `jsScope` 只是为了和回调共用同一条队列与同一个作用域。）
     * 2. **超时只能加在等待侧**：`QuickJs.evaluate` 是 native 调用、不可中断，
     *    所以 `withTimeout` 只能取消「等待」，取消不了那次求值。超时语义因此是
     *    「调用方返回、JS 线程上的求值自行跑完」，与原探针 handler+latch 一致。
     *
     * 两个等待点都带边界，避免任一处永久阻塞。
     *
     * @return 求值结果；超时返回 null 并记一行日志；求值抛异常时原样抛出。
     */
    private fun <T> onJs(timeoutSeconds: Long = 30, block: suspend () -> T): T? {
        val result = java.util.concurrent.CompletableFuture<T>()
        val job = jsScope.launch {
            try {
                result.complete(block())
            } catch (t: Throwable) {
                // 不能让它冒泡成 root coroutine 的未捕获异常（Android 上等于进程崩溃）。
                result.completeExceptionally(t)
            }
        }
        val finished = runCatching {
            runBlocking { withTimeout(TimeUnit.SECONDS.toMillis(timeoutSeconds)) { job.join() } }
        }
        if (finished.isFailure) {
            record("js_timeout after ${timeoutSeconds}s")
            return null
        }
        return try {
            // job 已完成时 result 严格来说也已经完成（complete 在 job 返回前调用），
            // 但 jsExecutor 被 shutdown 后 dispatch 会回落到 Dispatchers.IO 并取消 job，
            // 那时 join 正常返回而 result 可能永不完成——所以这里同样要有超时，
            // 否则就是本任务正在防的那类无界等待。
            result.get(COMPLETION_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        } catch (e: java.util.concurrent.TimeoutException) {
            record("js_result_missing after ${COMPLETION_TIMEOUT_SECONDS}s")
            null
        }
    }

    @Test
    fun probe() {
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        val pluginId = appContext.resources.getIdentifier("lx_music_source_fish", "raw", appContext.packageName)
        val pluginSource = appContext.resources.openRawResource(pluginId).bufferedReader().use { it.readText() }
        val preload = InstrumentationRegistry.getInstrumentation().context.assets
            .open("script/user-api-preload.js").bufferedReader().use { it.readText() }

        try {
            if (boot(preload, pluginSource) && probePluginInfo(pluginSource)) {
                probeMusicUrl()
            }
        } finally {
            shutdownJs()
            writeReport()
        }
    }

    /** 预加载脚本 + `lx_setup`。两者必须一次投递到 JS 线程，避免中间被别的评估插队。 */
    private fun boot(preload: String, pluginSource: String): Boolean {
        val attempt = runCatching {
            // 60s 只兜住病态卡死（预加载脚本很大，正常在 1s 量级）。
            // onJs 超时返回 null，因此用「块内返回 true」区分超时与完成。
            onJs(60) {
                js = QuickJs.create(jsDispatcher)
                jsCreated = true
                registerConsole()
                registerNativeFunctions()

                val setupStart = System.nanoTime()
                js.evaluate<Any?>(preload)
                val header = parseScriptHeader(pluginSource)
                record("header_fields=${header.keys.joinToString(",")} name=${header["name"]} version=${header["version"]} author_len=${header["author"]?.length ?: 0} homepage_len=${header["homepage"]?.length ?: 0}")
                js.evaluate<Any?>(
                    """
                    lx_setup(
                      ${quote(key)},
                      ${quote("user_api_m0_probe")},
                      ${quote(header["name"].orEmpty())},
                      ${quote(header["description"].orEmpty())},
                      ${quote(header["version"].orEmpty())},
                      ${quote(header["author"].orEmpty())},
                      ${quote(header["homepage"].orEmpty())},
                      ${quote(pluginSource)}
                    );
                    """.trimIndent()
                )
                record("setup_ms=${(System.nanoTime() - setupStart) / 1_000_000} plugin_bytes=${pluginSource.length}")
                true
            }
        }
        if (attempt.isFailure) {
            record("setup=FAILED ${attempt.exceptionOrNull()?.message?.take(300)}")
            return false
        }
        // onJs 超时会返回 null（而不是抛），那种情况同样视为 boot 失败。
        return attempt.getOrNull() == true
    }

    /** 求值插件脚本并回收 `init` 事件；插件初始化失败也要落进报告，不中断探针。 */
    private fun probePluginInfo(pluginSource: String): Boolean {
        // 插件体求值的异常由预加载脚本的 __run_error__ 回调兜住，这里只把原因记下来。
        val evalAttempt = runCatching {
            // 插件本体 639KB，30s 是宽松上限；超时返回 null。
            onJs(30) {
                val evalStart = System.nanoTime()
                js.evaluate<Any?>(pluginSource, "lx_music_source_fish.js")
                record("evaluate=ok elapsed_ms=${(System.nanoTime() - evalStart) / 1_000_000}")
            }
        }
        evalAttempt.exceptionOrNull()?.let { record("evaluate=FAILED ${it.message?.take(300)}") }

        // 求值可能同步触发 init，所以放到求值之后再等；已 countDown 时立即返回。
        val initOk = initLatch.await(15, TimeUnit.SECONDS)
        record("init_received=$initOk")
        runCatching {
            onJs {
                record("lx_probe=${js.evaluate<String>("JSON.stringify({env: lx.env, version: lx.version, hasNative: typeof __lx_native_call__, lxKeys: Object.keys(lx).sort()})")}")
            }
        }.onFailure { record("lx_probe=FAILED ${it.message?.take(300)}") }

        val init = initPayload?.let { JSONObject(it) }
        record("init_status=${init?.optBoolean("status")} init_error=${init?.optString("errorMessage")?.take(200)}")
        init?.optJSONObject("info")?.optJSONObject("sources")?.let { sources ->
            sources.keys().forEach { src ->
                val s = sources.getJSONObject(src)
                record("source=$src type=${s.optString("type")} actions=${s.optJSONArray("actions")} qualitys=${s.optJSONArray("qualitys")}")
            }
        }
        return initOk && init?.optBoolean("status") == true
    }

    private fun probeMusicUrl() {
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

    /**
     * AES 加密，与 `LxCrypto.aesEncrypt` 行为对标：输入输出都是 Base64，
     * `iv` 为空走 ECB，否则补齐/截断到 16 字节，异常时回空串。
     *
     * 用 `android.util.Base64` 而非生产侧的 `java.util.Base64`：后者是 **API 26+**，
     * 而 minSdk 是 24 且本工程未开 core library desugaring——探针不该在 24/25 的
     * 设备上因为这一处引入 `NoClassDefFoundError`。两者对合法 Base64 输入等价。
     */
    private fun aesEncrypt(data: String, key: String, iv: String, mode: String): String = try {
        val cipher = javax.crypto.Cipher.getInstance(mode)
        val keySpec = javax.crypto.spec.SecretKeySpec(b64Decode(key), "AES")
        if (iv.isEmpty()) {
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec)
        } else {
            val finalIv = ByteArray(16)
            val raw = b64Decode(iv)
            System.arraycopy(raw, 0, finalIv, 0, minOf(raw.size, 16))
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec, javax.crypto.spec.IvParameterSpec(finalIv))
        }
        Base64.encodeToString(cipher.doFinal(b64Decode(data)), Base64.NO_WRAP)
    } catch (error: Exception) {
        ""
    }

    /** RSA 公钥加密（Base64 输入输出），与 `LxCrypto.rsaEncrypt` 行为对标。 */
    private fun rsaEncrypt(data: String, publicKey: String, padding: String): String = try {
        val keyFactory = java.security.KeyFactory.getInstance("RSA")
        val spec = java.security.spec.X509EncodedKeySpec(b64Decode(publicKey.trim()))
        val cipher = javax.crypto.Cipher.getInstance(padding)
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keyFactory.generatePublic(spec))
        Base64.encodeToString(cipher.doFinal(b64Decode(data)), Base64.NO_WRAP)
    } catch (error: Exception) {
        ""
    }

    private fun b64Decode(text: String): ByteArray =
        Base64.decode(text.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    /** 释放 QuickJs native 资源并停下 JS 线程；每条退出路径都要走到。 */
    private fun shutdownJs() {
        if (jsCreated) {
            runCatching { onJs(10) { js.close() } }
                .onFailure { record("close=FAILED ${it.message?.take(200)}") }
        }
        jsScheduler.cancel()
        jsDispatcher.close()
    }

    private fun registerConsole() {
        // quickjs-kt 不自带 console；预加载脚本结尾会 console.log('Preload finished.')。
        js.define("console") {
            listOf("log", "info", "warn", "error").forEach { level ->
                function<Any?>(level) { args ->
                    record("console.$level=${args.joinToString(" ") { it?.toString() ?: "null" }.take(300)}")
                    null
                }
            }
        }
    }

    private fun registerNativeFunctions() {
        js.function<Any?>("__lx_native_call__") { args ->
            if (args[0] == key) handleNative(args[1] as String, args[2] as String)
            null
        }
        js.function<Any?>("__lx_native_call__utils_str2b64") { args ->
            Base64.encodeToString((args[0] as String).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }
        js.function<Any?>("__lx_native_call__utils_b642buf") { args ->
            // 与 AndroidSourcePlatform 一致：返回**有符号** byte（-128..127），不要 and 0xFF。
            Base64.decode((args[0] as String).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                .joinToString(prefix = "[", postfix = "]") { it.toString() }
        }
        js.function<Any?>("__lx_native_call__utils_str2md5") { args ->
            val decoded = URLDecoder.decode(args[0] as String, "UTF-8")
            MessageDigest.getInstance("MD5").digest(decoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
        // 探针必须与 SourceEngine.registerNatives 的函数集合一致，否则插件一旦走
        // `lx.utils.crypto.*` 就会撞上 "not a function"，被误判成插件/引擎不支持。
        // LxCrypto 是 shared 模块 internal，这里照抄 SourceEngine.kt 的实现。
        js.function<Any?>("__lx_native_call__utils_aes_encrypt") { args ->
            aesEncrypt(
                data = args[0] as String,
                key = args[1] as String,
                iv = args[2] as String,
                mode = args[3] as String,
            )
        }
        js.function<Any?>("__lx_native_call__utils_rsa_encrypt") { args ->
            rsaEncrypt(
                data = args[0] as String,
                publicKey = args[1] as String,
                padding = args[2] as String,
            )
        }
        js.function<Any?>("__lx_native_call__set_timeout") { args ->
            // 预加载脚本之后会 `JSON.parse(data)`，所以这里传裸数字 id（与旧实现一致）。
            val id = args[0].toString()
            val delay = (args[1] as Number).toLong()
            jsScheduler.schedule(object : java.util.TimerTask() {
                override fun run() {
                    jsScope.launch {
                        runCatching {
                            js.evaluate<Any?>(
                                "globalThis.__lx_native__?.(${quote(key)}, ${quote("__set_timeout__")}, $id);"
                            )
                        }.onFailure { record("set_timeout=FAILED id=$id ${it.message?.take(200)}") }
                    }
                }
            }, delay)
            null
        }
    }

    private fun requestMusicUrl(source: String, quality: String, musicInfo: JSONObject) {
        val payload = JSONObject()
            .put("requestKey", "probe-${UUID.randomUUID()}")
            .put("data", JSONObject()
                .put("source", source)
                .put("action", "musicUrl")
                .put("info", JSONObject().put("type", quality).put("musicInfo", musicInfo)))
        jsScope.launch {
            runCatching {
                js.evaluate<Any?>(
                    "globalThis.__lx_native__?.(${quote(key)}, ${quote("request")}, ${quote(payload.toString())});"
                )
            }.onFailure { record("request=FAILED ${it.message?.take(200)}") }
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
                jsScope.launch {
                    runCatching {
                        js.evaluate<Any?>(
                            "globalThis.__lx_native__?.(${quote(key)}, ${quote("response")}, " +
                                quote(
                                    JSONObject()
                                        .put("requestKey", requestKey)
                                        .put("error", JSONObject.NULL)
                                        .put("response", response).toString()
                                ) + ");"
                        )
                    }.onFailure { record("response=FAILED ${it.message?.take(200)}") }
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

    /** JSON 字符串 → JS 字面量。 */
    private fun quote(value: String): String = JSONObject.quote(value)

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
                    // opt() 可能返回 JSONObject.NULL，此时 raw.toString() 走 Any?.toString() 的扩展重载。
                    val text = if (raw is String) raw else raw?.toString().orEmpty()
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

    private fun writeReport() {
        val dir = InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null)
        val file = File(dir, "m0-report.txt")
        synchronized(lines) { file.writeText(lines.joinToString("\n")) }
        Log.i(TAG, "report=${file.absolutePath}")
    }

    companion object {
        private const val TAG = "M0Probe"

        /** `result.get()` 的兜底上限；正常路径下 job 结束时 result 已就绪，不会等这么久。 */
        private const val COMPLETION_TIMEOUT_SECONDS = 5L
    }
}
