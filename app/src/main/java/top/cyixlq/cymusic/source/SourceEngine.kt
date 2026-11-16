package top.cyixlq.cymusic.source

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.JSCallFunction
import com.whl.quickjs.wrapper.QuickJSContext
import org.json.JSONObject
import top.cyixlq.cymusic.utils.CLog
import java.net.URLDecoder
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SourceEngine(private val context: Context) : PlayUrlSource {

    private val thread = HandlerThread("SourceEngineThread").apply { start() }
    private val handler = Handler(thread.looper)
    private val key = UUID.randomUUID().toString()
    private val pendingMusicUrl = HashMap<String, (PlayUrlResult) -> Unit>()
    private val http = SourceHttp { requestKey, response -> postResponse(requestKey, response) }

    private var ctx: QuickJSContext? = null
    private val initLatch = CountDownLatch(1)
    private val ready = java.util.concurrent.atomic.AtomicInteger(READY_PENDING)
    @Volatile private var initPayload: JSONObject? = null

    @Volatile var sources: JSONObject? = null
        private set

    fun start(): Boolean {
        handler.post {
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
        handler.post {
            ctx?.destroy()
            ctx = null
        }
        thread.quitSafely()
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
            handler.post { pendingMusicUrl.remove(requestKey) }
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
        handler.post {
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
            ctx?.getGlobalObject()?.getJSFunction("__lx_native__")
                ?.callVoid(key, "request", payload.toString())
        }
        return requestKey
    }

    private fun boot() {
        QuickJSLoader.init()
        val js = QuickJSContext.create()
        js.setConsole(EngineConsole())
        ctx = js
        registerNatives(js)
        val preload = context.assets.open("script/user-api-preload.js").bufferedReader().use { it.readText() }
        js.evaluate(preload)
        val plugin = context.resources.openRawResource(top.cyixlq.cymusic.R.raw.lx_music_source_fish)
            .bufferedReader().use { it.readText() }
        val header = PluginHeader.parse(plugin)
        CLog.i(TAG, "boot: calling lx_setup, pluginBytes=${plugin.length}")
        js.getGlobalObject().getJSFunction("lx_setup").callVoid(
            key,
            "cymusic_user_api",
            header.name,
            header.description,
            header.version,
            header.author,
            header.homepage,
            plugin,
        )
        CLog.i(TAG, "boot: lx_setup returned")
        try {
            js.evaluate(plugin, "lx_music_source_fish.js")
            CLog.i(TAG, "boot: plugin evaluated")
        } catch (error: Exception) {
            // 对标在脚本求值异常时回调 __run_error__，让预加载脚本把状态标记为已初始化，
            // 否则后续 request 会一直等待。这里保持一致，并记录真实原因。
            CLog.e(TAG, "boot: plugin evaluate failed", error)
            runCatching {
                js.getGlobalObject().getJSFunction("__lx_native__")?.callVoid(key, "__run_error__")
            }
            finishInit(succeeded = false)
        }
    }

    private fun registerNatives(js: QuickJSContext) {
        val global = js.getGlobalObject()
        global.setProperty("__lx_native_call__", JSCallFunction { args ->
            if (args[0] == key) handleNative(args[1] as String, args[2] as String)
            null
        })
        global.setProperty("__lx_native_call__utils_str2b64", JSCallFunction { args ->
            Base64.encodeToString((args[0] as String).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        })
        global.setProperty("__lx_native_call__utils_b642buf", JSCallFunction { args ->
            // 对标返回 Java 的有符号 byte（-128..127），不去掉符号位（QuickJS.java 的 utils_b642buf）。
            Base64.decode((args[0] as String).toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                .joinToString(prefix = "[", postfix = "]") { it.toString() }
        })
        global.setProperty("__lx_native_call__utils_str2md5", JSCallFunction { args ->
            // 对标先做 URL 解码再求 MD5（crypto/QuickJS.java 的 utils_str2md5）。
            val decoded = runCatching { URLDecoder.decode(args[0] as String, "UTF-8") }
                .getOrDefault(args[0] as String)
            MessageDigest.getInstance("MD5")
                .digest(decoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        })
        global.setProperty("__lx_native_call__utils_aes_encrypt", JSCallFunction { args ->
            LxCrypto.aesEncrypt(args[0] as String, args[1] as String, args[2] as String, args[3] as String)
        })
        global.setProperty("__lx_native_call__utils_rsa_encrypt", JSCallFunction { args ->
            LxCrypto.rsaEncrypt(args[0] as String, args[1] as String, args[2] as String)
        })
        global.setProperty("__lx_native_call__set_timeout", JSCallFunction { args ->
            val id = args[0]
            val delay = (args[1] as Number).toLong()
            handler.postDelayed({
                ctx?.getGlobalObject()?.getJSFunction("__lx_native__")?.callVoid(key, "__set_timeout__", id)
            }, delay)
            null
        })
    }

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
            // 保留后端给出的失败原因，避免上游只看到 "empty url" 这类笼统信息。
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
        handler.post {
            ctx?.getGlobalObject()?.getJSFunction("__lx_native__")?.callVoid(
                key,
                "response",
                JSONObject().put("requestKey", requestKey).put("error", JSONObject.NULL).put("response", response).toString(),
            )
        }
    }

    companion object {
        private const val TAG = "SourceEngine"
        private const val INIT_TIMEOUT_SECONDS = 10L
        private const val READY_PENDING = 0
        private const val READY_OK = 1
        private const val READY_FAILED = -1
    }

    private inner class EngineConsole : QuickJSContext.Console {
        override fun log(info: String) = CLog.d(TAG, "js log: ${info.take(300)}")
        override fun info(info: String) = CLog.i(TAG, "js info: ${info.take(300)}")
        override fun warn(info: String) = CLog.w(TAG, "js warn: ${info.take(300)}")
        override fun error(info: String) = CLog.e(TAG, "js error: ${info.take(300)}")
    }
}
