package top.cyixlq.cymusic.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import top.cyixlq.cymusic.utils.CLog
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 音源插件运行时。
 *
 * 引擎从 `wang.harlon.quickjs`（Android 专用）迁到 `quickjs-kt`（KMP），
 * 两者 API 差异集中在三处：
 * 1. `QuickJSContext.create()` → `QuickJs.create(dispatcher)`，后者需要协程调度器
 * 2. `js.evaluate(String)` → `suspend evaluate<T>(String)`，必须跑在协程里
 * 3. `global.setProperty(name, JSCallFunction)` → `quickJs.function(name) { args -> ... }`
 *
 * 因为 `evaluate` 是 suspend，而调用方（`MusicPlayerService` / `DownloadWorker`）
 * 是阻塞式，所以这里用「专用单线程调度器 + runBlocking 桥接」保持对外接口不变。
 */
class SourceEngine(private val host: SourcePlatform) : PlayUrlSource {

    private val key = UUID.randomUUID().toString()
    private val pendingMusicUrl = HashMap<String, (PlayUrlResult) -> Unit>()
    private val http = SourceHttp { requestKey, response -> postResponse(requestKey, response) }

    /** JS 引擎专用单线程调度器：JS 对象不能跨线程访问。 */
    private val jsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SourceEngine-JS").apply { isDaemon = true }
    }
    private val jsDispatcher = jsExecutor.asCoroutineDispatcher()
    private val jsScope = CoroutineScope(SupervisorJob() + jsDispatcher)

    private var quickJs: QuickJs? = null
    private val initLatch = CountDownLatch(1)
    private val ready = java.util.concurrent.atomic.AtomicInteger(READY_PENDING)
    @Volatile private var initPayload: JSONObject? = null

    @Volatile var sources: JSONObject? = null
        private set

    fun start(): Boolean {
        jsScope.launch {
            runCatching { boot() }.onFailure {
                CLog.e(TAG, "engine boot failed", it)
                finishInit(succeeded = false)
            }
        }
        val initialized = initLatch.await(INIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        if (!initialized) finishInit(succeeded = false)
        CLog.i(TAG, "start: initialized=$initialized, status=${initPayload?.optBoolean("status")}")
        return ready.get() == READY_OK
    }

    private fun finishInit(succeeded: Boolean) {
        if (ready.compareAndSet(READY_PENDING, if (succeeded) READY_OK else READY_FAILED)) {
            initLatch.countDown()
        }
    }

    fun shutdown() {
        runCatching {
            runBlocking(jsDispatcher) {
                quickJs?.close()
                quickJs = null
            }
        }
        jsScope.cancel()
        jsExecutor.shutdownNow()
    }

    override fun resolve(platform: String, quality: String, musicInfo: JSONObject, timeoutMillis: Long): PlayUrlResult {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        if (!initLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)) return PlayUrlResult.Timeout
        if (ready.get() != READY_OK) return PlayUrlResult.Failed("engine not ready")
        val reply = java.util.concurrent.atomic.AtomicReference<PlayUrlResult?>()
        val done = CountDownLatch(1)
        val requestKey = musicUrl(platform, quality, musicInfo) { result ->
            reply.set(result)
            done.countDown()
        }
        val remaining = deadline - System.nanoTime()
        if (remaining <= 0 || !done.await(remaining, TimeUnit.NANOSECONDS)) {
            jsScope.launch { pendingMusicUrl.remove(requestKey) }
            return PlayUrlResult.Timeout
        }
        return reply.get() ?: PlayUrlResult.Failed("no reply")
    }

    fun musicUrl(
        platform: String,
        quality: String,
        musicInfo: JSONObject,
        onResult: (PlayUrlResult) -> Unit,
    ): String {
        val requestKey = "music_${UUID.randomUUID()}"
        jsScope.launch {
            val payload = JSONObject()
                .put("requestKey", requestKey)
                .put(
                    "data",
                    JSONObject()
                        .put("source", platform)
                        .put("action", "musicUrl")
                        .put("info", JSONObject().put("type", quality).put("musicInfo", musicInfo)),
                )
            pendingMusicUrl[requestKey] = onResult
            callJsNative("request", payload.toString())
        }
        return requestKey
    }

    private suspend fun boot() {
        val js = QuickJs.create(jsDispatcher)
        quickJs = js
        registerNatives(js)

        val preload = host.readPreloadScript()
        js.evaluate<Any?>(preload)

        val plugin = host.readPluginScript()
        val header = PluginHeader.parse(plugin)
        CLog.i(TAG, "boot: calling lx_setup, pluginBytes=${plugin.length}")

        // lx_setup 的签名是 (key, id, name, description, version, author, homepage, rawScript)，
        // 共 8 个参数。第二个 `id` 是插件标识，对标 lx-music-mobile 的脚本 id；
        // 漏掉它会让后面 6 个参数整体前移一位，currentScriptInfo 全部错位。
        // 用 JS 包装层传参比逐参数绑定更稳。
        js.evaluate<Any?>(
            """
            globalThis.__cymusic_setup__ = function(p) {
                lx_setup(p.key, p.id, p.name, p.description, p.version, p.author, p.homepage, p.script);
            };
            """.trimIndent()
        )
        js.evaluate<Any?>(
            """
            __cymusic_setup__({
                key: ${quote(key)},
                id: ${quote(PLUGIN_ID)},
                name: ${quote(header.name)},
                description: ${quote(header.description)},
                version: ${quote(header.version)},
                author: ${quote(header.author)},
                homepage: ${quote(header.homepage)},
                script: ${quote(plugin)}
            });
            """.trimIndent()
        )
        CLog.i(TAG, "boot: lx_setup returned")

        try {
            js.evaluate<Any?>(plugin, "lx_music_source_fish.js")
            CLog.i(TAG, "boot: plugin evaluated")
        } catch (error: Throwable) {
            // 对标在脚本求值异常时回调 __run_error__，让预加载脚本把状态标记为已初始化，
            // 否则后续 request 会一直等待。这里保持一致，并记录真实原因。
            CLog.e(TAG, "boot: plugin evaluate failed", error)
            runCatching { callJsNative("__run_error__", "null") }
            finishInit(succeeded = false)
        }
    }

    /**
     * 注册六个必需的原生函数。
     *
     * 缺任一个，预加载脚本开头的 delete 遍历后会在 lx_setup 阶段抛
     * `undefined is not a function`，表现为插件永不 init、musicUrl 一直超时。
     */
    private fun registerNatives(js: QuickJs) {
        // quickjs-kt 不自带 console（旧 wrapper 用 `js.setConsole`）。
        // 预加载脚本结束时必须调 console.log('Preload finished.')，
        // 缺了它 lx_setup 会抛 ReferenceError，引擎永远 init 不了。
        js.define("console") {
            listOf("log", "info", "warn", "error", "debug").forEach { level ->
                function<Any?>(level) { args ->
                    val text = args.joinToString(" ") { it?.toString() ?: "null" }.take(300)
                    when (level) {
                        "error" -> CLog.e(TAG, "js $level: $text")
                        "warn" -> CLog.w(TAG, "js $level: $text")
                        "info" -> CLog.i(TAG, "js $level: $text")
                        else -> CLog.d(TAG, "js $level: $text")
                    }
                    null
                }
            }
        }

        js.function("__lx_native_call__") { args ->
            if (args.size >= 3 && args[0] == key) {
                handleNative(args[1] as String, args[2] as String)
            }
            null
        }
        js.function("__lx_native_call__utils_str2b64") { args ->
            host.base64Encode(args[0] as String)
        }
        js.function("__lx_native_call__utils_b642buf") { args ->
            // 对标返回 Java 的有符号 byte（-128..127），不去掉符号位。
            host.base64DecodeToSignedBytes(args[0] as String)
        }
        js.function("__lx_native_call__utils_str2md5") { args ->
            // 对标先做 URL 解码再求 MD5。
            val decoded = runCatching { URLDecoder.decode(args[0] as String, "UTF-8") }
                .getOrDefault(args[0] as String)
            MessageDigest.getInstance("MD5")
                .digest(decoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
        js.function("__lx_native_call__utils_aes_encrypt") { args ->
            LxCrypto.aesEncrypt(args[0] as String, args[1] as String, args[2] as String, args[3] as String)
        }
        js.function("__lx_native_call__utils_rsa_encrypt") { args ->
            LxCrypto.rsaEncrypt(args[0] as String, args[1] as String, args[2] as String)
        }
        js.function("__lx_native_call__set_timeout") { args ->
            val id = args[0]
            val delay = (args[1] as Number).toLong()
            val timer = java.util.Timer(true)
            timer.schedule(object : java.util.TimerTask() {
                override fun run() {
                    jsScope.launch {
                        runCatching { callJsNative("__set_timeout__", id.toString()) }
                    }
                }
            }, delay)
            null
        }
    }

    /** 从 Java 侧调用 JS 的 `__lx_native__(key, action, data)`。 */
    private suspend fun callJsNative(action: String, data: String) {
        val js = quickJs ?: return
        js.evaluate<Any?>(
            """globalThis.__lx_native__?.(${quote(key)}, ${quote(action)}, ${quote(data)});"""
        )
    }

    /** JSON 字符串 → JS 字符串字面量。 */
    private fun quote(value: String): String = JSONObject.quote(value)

    private fun handleNative(action: String, data: String) {
        when (action) {
            "init" -> {
                initPayload = JSONObject(data)
                sources = initPayload?.optJSONObject("info")?.optJSONObject("sources")
                finishInit(succeeded = initPayload?.optBoolean("status") == true)
            }
            "request" -> http.execute(JSONObject(data))
            "response" -> deliverMusicUrl(JSONObject(data))
            "cancelRequest" -> http.cancel(data)
            "log" -> CLog.d(TAG, "plugin log: ${data.take(200)}")
            else -> CLog.w(TAG, "unhandled native action: $action")
        }
    }

    private fun deliverMusicUrl(payload: JSONObject) {
        val requestKey = payload.optString("requestKey")
        CLog.i(TAG, "musicUrl reply: keyKnown=${pendingMusicUrl.containsKey(requestKey)} status=${payload.opt("status")} shape=${shapeOf(payload)} error=${payload.optString("errorMessage").take(160)}")
        val callback = pendingMusicUrl.remove(requestKey) ?: return
        if (!payload.optBoolean("status")) {
            val reason = payload.optString("errorMessage").takeIf { it.isNotBlank() } ?: "plugin rejected request"
            callback(PlayUrlResult.Failed(reason))
            return
        }
        callback(validatePlayUrl(extractMusicUrl(payload.toString())))
    }

    internal fun extractMusicUrl(payloadJson: String): String? =
        PluginMusicUrlResult.urlFromPayload(payloadJson)

    private fun shapeOf(payload: JSONObject): String =
        payload.keys().asSequence().joinToString(",") { key ->
            val value = payload.opt(key)
            key + ":" + when (value) {
                is JSONObject -> "{" + value.keys().asSequence().joinToString(",") + "}"
                else -> value?.javaClass?.simpleName ?: "null"
            }
        }

    private fun postResponse(requestKey: String, response: JSONObject) {
        jsScope.launch {
            runCatching {
                callJsNative(
                    action = "response",
                    data = JSONObject()
                        .put("requestKey", requestKey)
                        .put("error", JSONObject.NULL)
                        .put("response", response)
                        .toString(),
                )
            }
        }
    }

    companion object {
        private const val TAG = "SourceEngine"

        /** 传给 `lx_setup` 的脚本 id，沿用对标（lx-music-mobile）的用户 API 标识。 */
        private const val PLUGIN_ID = "cymusic_user_api"
        private const val INIT_TIMEOUT_SECONDS = 10L
        private const val READY_PENDING = 0
        private const val READY_OK = 1
        private const val READY_FAILED = -1
    }
}
