package top.cyixlq.cymusic.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.define
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
 * 是阻塞式，所以内部起一个专用的单线程 `jsExecutor` 承载全部 JS 操作：
 * 异步路径直接 `jsScope.launch`；阻塞式入口（`start()` / `resolve()`）用
 * `CountDownLatch.await(超时)` 在调用线程上做**有界等待**，`shutdown()` 则用
 * `Future.get(超时)` 等 close 完成。任何等待都有上限，绝不会无限期阻塞调用方。
 */
class SourceEngine(private val host: SourcePlatform) : PlayUrlResolver {

    private val key = UUID.randomUUID().toString()
    private val pendingMusicUrl = HashMap<String, (PlayUrlResult) -> Unit>()
    private val http = SourceHttp { requestKey, response -> postResponse(requestKey, response) }

    /**
     * 标记「当前线程就是 JS 线程」。
     *
     * 用于 [shutdown] 判断调用方是否已在 JS 线程上：`ExecutorCoroutineDispatcher`
     * 不覆写 `isDispatchNeeded`（恒为 true），在 JS 线程上等待该调度器会永久卡死。
     */
    private val jsThreadMarker = ThreadLocal<Boolean>()

    /**
     * JS 引擎专用**单线程**执行器。
     *
     * ## 为什么这里必须保留专用线程，不能换成协程调度器
     *
     * QuickJS 的 native runtime/context 与创建它的线程**绑定**，跨线程访问会直接崩溃。
     * 协程里表达「单线程」的常用写法 `Dispatchers.IO.limitedParallelism(1)`
     * 只保证**并发数为 1**，不保证**线程固定**——线程池会在不同调用间换线程，
     * 对 QuickJS 是致命的。
     *
     * 另外 [shutdown] 需要「投递 close 并等它完成，超时就放弃」这种精确控制，
     * 依赖 `ExecutorService.submit` 返回的 `Future`。协程的 `join` 没有对应的超时放弃语义
     * （`withTimeout` 会取消任务，而 close 必须被执行）。
     *
     * 真正被协程取代的是**定时器**（`set_timeout` 改成了 `jsScope.launch { delay() }`）
     * 和桌面端播放器的三个执行器——那些没有线程绑定的约束。
     */
    private val jsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(
            {
                jsThreadMarker.set(true)
                try {
                    r.run()
                } finally {
                    jsThreadMarker.remove()
                }
            },
            JS_THREAD_NAME,
        ).apply { isDaemon = true }
    }
    private val jsDispatcher = jsExecutor.asCoroutineDispatcher()

    /**
     * 兜底异常处理器：任何漏网的协程异常只记录，不落到线程默认 uncaught handler
     * （在 Android 上那等于进程崩溃）。
     */
    private val jsExceptionHandler = CoroutineExceptionHandler { _, error ->
        CLog.e(TAG, "unhandled coroutine error on JS thread", error)
    }
    private val jsScope = CoroutineScope(SupervisorJob() + jsDispatcher + jsExceptionHandler)

    private var quickJs: QuickJs? = null

    /**
     * `QuickJs.close()` 是否已**成功**执行（而不是「尝试过」）。
     *
     * 仅供测试观测：`close()` 是释放 QuickJS native runtime/context 的唯一入口，
     * 一旦被 `shutdownNow()` 从队列里丢弃就再也补不回来（无 finalizer），
     * 所以这条必须有测试守着。生产逻辑不读它。
     *
     * 注意：`quickJs` 本来就是 null（引擎从未启动成功）时不置位 —— 那种情况
     * 没有 native 资源可释放。
     */
    @Volatile
    internal var nativeClosed: Boolean = false
        private set

    private val initLatch = CountDownLatch(1)
    private val ready = java.util.concurrent.atomic.AtomicInteger(READY_PENDING)
    @Volatile private var initPayload: JSONObject? = null

    /**
     * 是否已经投递过 boot。
     *
     * `start()` 必须幂等（下载器每次下载前都会调它），而 `boot()` 会 `QuickJs.create`
     * 一个新的 native runtime。只看 [initLatch] 是不够的：latch 放行后每次再调
     * `start()` 都还会再 `launch` 一次 boot，等于把插件重新初始化一遍、旧的
     * runtime 没人 close（全仓无 finalizer）。
     */
    private val bootStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile var sources: JSONObject? = null
        private set

    /**
     * 启动引擎，返回是否就绪（见 [PlayUrlResolver.start]）。
     *
     * 幂等：只有第一次调用真正投递 [boot]，后续调用直接等同一个 [initLatch] 并
     * 返回既有状态。初始化进行中并发调用也不会起第二条 boot。
     */
    override fun start(): Boolean {
        if (bootStarted.compareAndSet(false, true)) {
            jsScope.launch {
                runCatching { boot() }.onFailure {
                    CLog.e(TAG, "engine boot failed", it)
                    finishInit(succeeded = false)
                }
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

    /**
     * 关闭引擎。
     *
     * 三条硬性约束：
     * 1. 不能阻塞调用方太久（`MusicPlayerService.onDestroy()` 在主线程调用）。
     * 2. 不能在 JS 线程上等待 JS 线程（`ExecutorCoroutineDispatcher` 恒需要调度，
     *    等自己就是死锁）。
     * 3. **正常路径下 `close()` 必须真的被执行** —— 它是释放 QuickJS native
     *    runtime/context 的唯一入口，全仓没有 finalizer，GC 回收不了这些指针。
     *
     * 因此只用 `shutdownNow()`（会 drainQueue 丢弃排队任务）兜底「投递被拒绝」
     * 这一种情况；其余路径一律用 `shutdown()`（温和关闭，先执行完已提交的任务）。
     */
    fun shutdown() {
        // 先摘掉协程与未决的 init，避免 close 之后还有新的 evaluate 投递进来
        // （那样的评估会撞上 ensureNotClosed 抛 "Already closed."）。
        // 顺带叫醒可能仍在 start() 里等 latch 的调用方。
        finishInit(succeeded = false)
        // `jsScope.cancel()` 会连带作废所有待触发的 set_timeout 定时器
        // （它们现在是该作用域上的 `launch { delay(...) }`），
        // 不再需要单独的定时器执行器。
        jsScope.cancel()

        val close = Runnable {
            val js = quickJs
            quickJs = null
            if (js != null) {
                runCatching { js.close() }
                    .onSuccess { nativeClosed = true }
                    .onFailure { CLog.w(TAG, "shutdown: QuickJs.close() failed", it) }
            }
        }

        if (jsThreadMarker.get() == true) {
            // 已在 JS 线程：等自己就是死锁，只能异步投递后立即返回。
            // 注意不能 shutdownNow()——那会把刚投递的 close 从队列里丢弃。
            // shutdown() 只标记「不再接受新任务」，当前任务结束后 close 照常执行，
            // 线程随后自行退出。
            runCatching { jsExecutor.execute(close) }
                .onFailure { CLog.w(TAG, "shutdown: could not enqueue close from js thread", it) }
            jsExecutor.shutdown()
            return
        }

        // 调用方在别的线程：最多等 SHUTDOWN_TIMEOUT_SECONDS，绝不无限期阻塞。
        val pending = runCatching { jsExecutor.submit(close) }.getOrNull()
        if (pending == null) {
            // 被拒绝说明执行器状态 >= SHUTDOWN（RejectedExecutionException），
            // 但线程可能仍在运行、队列可能非空 —— 例如前一次 shutdown() 超时返回时，
            // 那条 close 还排在队列里。此时若 shutdownNow() 会把它 drain 掉造成泄漏，
            // 所以这里同样只能温和 shutdown()（状态已是 SHUTDOWN 时是 no-op）。
            CLog.w(TAG, "shutdown: js executor already shutdown, close not enqueued")
            jsExecutor.shutdown()
            return
        }
        runCatching { pending.get(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
            .onFailure { CLog.w(TAG, "shutdown: close did not finish in ${SHUTDOWN_TIMEOUT_SECONDS}s", it) }
        // 超时也走温和关闭：close 仍在队列里，让它排到就执行，换成 shutdownNow 就泄漏了。
        // JS 线程是 daemon，卡住的 evaluate 不会拖住 JVM 退出。
        jsExecutor.shutdown()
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
            jsScope.launch {
                // 纯内存操作，不会碰 JS；这里启动不了协程也没有影响。
                pendingMusicUrl.remove(requestKey)
            }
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
            // 与 shutdown() 竞态时 callJsNative 会抛 "Already closed."；
            // 旧实现是 executor.execute { runCatching(block) }（吞异常），保持一致，
            // 否则异常会落到线程默认 uncaught handler，在 Android 上等于进程崩溃。
            try {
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
            } catch (error: CancellationException) {
                // 协程取消不属于失败，必须原样抛出让结构化并发正常收尾。
                throw error
            } catch (error: Throwable) {
                CLog.w(TAG, "musicUrl: failed to dispatch request $requestKey", error)
                pendingMusicUrl.remove(requestKey)
            }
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
            // `try/catch` 而非 `runCatching`：见类注释，2.5 起丢弃 Result 会警告。
            // 回调失败必须吞掉——后面还要 finishInit，否则插件永远停在未初始化。
            try {
                callJsNative("__run_error__", "null")
            } catch (error: Throwable) {
                CLog.w(TAG, "__run_error__ callback failed", error)
            }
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
            val delayMillis = (args[1] as Number).toLong()
            // 直接在这个 JS 作用域上 `launch { delay(...) }`：
            // - 超时回调天然回到 JS 线程，保证 QuickJS 的单线程所有权；
            // - 不需要额外的定时器线程池，也不需要持有/管理 `ScheduledFuture`；
            // - `shutdown()` 里 `jsScope.cancel()` 会把所有待触发的定时器一起作废，
            //   不会出现「引擎已停但定时器还在排队」的窗口。
            runCatching {
                jsScope.launch {
                    delay(delayMillis)
                    try {
                        callJsNative("__set_timeout__", id.toString())
                    } catch (error: Throwable) {
                        CLog.w(TAG, "__set_timeout__ callback failed", error)
                    }
                }
            }.onFailure { CLog.w(TAG, "set_timeout: schedule failed", it) }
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
            "cancelRequest" -> http.cancel(unquoteJsonString(data))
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
            // 回包投递给 JS 失败不能抛出：这是引擎内部的后台任务，
            // 抛出只会变成未捕获异常，插件侧永远收不到 response。
            try {
                callJsNative(
                    action = "response",
                    data = JSONObject()
                        .put("requestKey", requestKey)
                        .put("error", JSONObject.NULL)
                        .put("response", response)
                        .toString(),
                )
            } catch (error: Throwable) {
                CLog.w(TAG, "postResponse failed", error)
            }
        }
    }

    /**
     * 去掉 preload `nativeCall` 给字符串参数加的那层 JSON 引号。
     *
     * `nativeCall(action, data)` 会先 `JSON.stringify(data)`，所以 `requestKey` 这类
     * 纯字符串到 Java 侧时是 `"0.123..."`（带双引号）。`http.cancel` 要的是裸 key，
     * 不还原就永远匹配不上，插件的 `requestInfo.abort()` 会静默失效。
     */
    internal fun unquoteJsonString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.length < 2 || trimmed.first() != '"' || trimmed.last() != '"') return raw
        return runCatching { JSONObject("""{"k":$trimmed}""").optString("k") }
            .getOrElse { raw }
    }

    companion object {
        private const val TAG = "SourceEngine"

        /** 传给 `lx_setup` 的脚本 id，沿用对标（lx-music-mobile）的用户 API 标识。 */
        private const val PLUGIN_ID = "cymusic_user_api"
        private const val INIT_TIMEOUT_SECONDS = 10L

        /** shutdown 等待 JS 线程完成 close 的上限；超时也不阻塞调用方。 */
        private const val SHUTDOWN_TIMEOUT_SECONDS = 2L
        private const val JS_THREAD_NAME = "SourceEngine-JS"
        private const val READY_PENDING = 0
        private const val READY_OK = 1
        private const val READY_FAILED = -1
    }
}
