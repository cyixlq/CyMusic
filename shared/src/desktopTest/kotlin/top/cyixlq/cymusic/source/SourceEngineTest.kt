package top.cyixlq.cymusic.source

import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * SourceEngine 的行为测试。
 *
 * 用假的 SourcePlatform 提供最小可执行脚本，验证引擎的启动/失败/原生函数注册。
 * 不依赖真实插件（那需要网络），真实解析由 desktop 的端到端测试覆盖。
 *
 * **为什么这个文件在 `desktopTest` 而不是 `commonTest`**：
 * `SourceEngine` 依赖 quickjs-kt 的**原生库**（`libquickjs.so`）。Android 变体
 * （`quickjs-kt-android` 的 AAR）只带 Android NDK 目标（bionic libc）的 arm64/armv7/x86/x86_64
 * 二进制，桌面 JVM 无法 `System.load` 它们——即使套上 Robolectric 也不行，因为
 * Robolectric 同样跑在桌面 JVM 上、同样加载不了 bionic 的 .so。
 * 因此这些用例只能在桌面 JVM 上跑（那里的 quickjs-kt-jvm 带 Windows/macOS/Linux 原生库），
 * 而 Android 侧的 host test 不覆盖这块——这是平台限制，不是覆盖疏漏。
 * 插件加载链路本身由 Android 的仪器化测试与真机验证覆盖。
 */
private class FakePlatform(
    private val preload: String,
    private val plugin: String,
) : SourcePlatform {
    val nativeCalls = mutableListOf<String>()

    /** boot 的次数：每次 boot 都会读一遍插件脚本。 */
    val pluginReads = java.util.concurrent.atomic.AtomicInteger()

    override fun readPreloadScript(): String = preload
    override fun readPluginScript(): String {
        pluginReads.incrementAndGet()
        return plugin
    }
    override fun base64Encode(text: String): String = java.util.Base64.getEncoder().encodeToString(text.toByteArray())
    override fun base64DecodeToSignedBytes(text: String): String =
        java.util.Base64.getDecoder().decode(text.toByteArray()).joinToString(prefix = "[", postfix = "]") { it.toString() }
}

/**
 * 最小可用的 preload，刻意复刻真实 preload 的两个关键特征（各自对应一个已修复的真 bug）：
 *
 * 1. `lx_setup` 函数体内调用 `console.log`。真实 preload 最后一行就是
 *    `console.log('Preload finished.')`，quickjs-kt 不自带 console，
 *    引擎若不补 console 就会抛 ReferenceError 导致整个 lx_setup 失败。
 * 2. `lx_setup` 声明 **8 个参数** `(key, id, name, description, version, author, homepage, script)`。
 *    参数个数必须与真实 preload 一致，少传 `id` 会让 `name` 落进 `id` 的位置 ——
 *    这里把 `id` 记进 init payload，测试读回来校验它确实落在第 2 位。
 */
private val MINIMAL_PRELOAD = """
    globalThis.__lx_native__ = function(key, action, data) {
        __lx_native_call__(key, action, data);
    };
    globalThis.lx_setup = function(key, id, name, description, version, author, homepage, script) {
        console.log('preload finished');
        __lx_native__(key, 'init', JSON.stringify({
            status: true,
            info: { sources: { scriptId: id, scriptName: name } }
        }));
    };
""".trimIndent()

/** 最小插件：只调用一次 lx_setup 所需的全局函数。 */
private val MINIMAL_PLUGIN = """
    // 模拟插件主体，不抛错即可
    1 + 1;
""".trimIndent()

/**
 * 会对 `request` 立即回一个成功响应的 preload。
 *
 * `request` 完全在 JS 侧消化、不转给 Java，这样响应会经由
 * `__lx_native__` → 原生回调 → `deliverMusicUrl` 走完，
 * 从而在 **JS 线程**上触发 `musicUrl` 的 `onResult` 回调。
 */
private val RESPONDING_PRELOAD = """
    globalThis.__lx_native__ = function(key, action, data) {
        if (action === 'request') {
            var req = JSON.parse(data);
            __lx_native_call__(key, 'response', JSON.stringify({
                requestKey: req.requestKey,
                status: true,
                result: { data: 'https://example.com/test.mp3' }
            }));
            return;
        }
        __lx_native_call__(key, action, data);
    };
    globalThis.lx_setup = function(key, id, name, description, version, author, homepage, script) {
        console.log('preload finished');
        __lx_native__(key, 'init', JSON.stringify({ status: true, info: { sources: {} } }));
    };
""".trimIndent()

class SourceEngineTest {

    @Test
    fun engineStartsWithMinimalPlugin() {
        val host = FakePlatform(MINIMAL_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            // MINIMAL_PRELOAD 的 lx_setup 会调 console.log；引擎没补 console 时
            // 这里会抛 ReferenceError 而失败，这条断言同时守护 console 补丁。
            assertTrue(ok, "引擎应启动成功，实际状态: $ok")
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun lxSetupReceivesIdAsSecondArgument() {
        // 守护 lx_setup 的参数顺序：真实签名是 (key, id, name, description, ...)。
        // 引擎若退回 7 参（漏掉 id），name 会顶替 id —— 但这里 name 是空串，
        // 所以断言会看到 scriptId 变成 ""，从而失败。
        val host = FakePlatform(MINIMAL_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            assertTrue(engine.start(), "引擎应启动成功")
            val sources = engine.sources
            assertNotNull(sources, "应能读到 init payload 里的 sources")
            assertEquals("cymusic_user_api", sources?.optString("scriptId"), "第 2 个参数必须是插件 id")
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun shutdownFromCallbackDoesNotBlockOrThrowAndStillClosesNative() {
        // 回归守护，覆盖两个曾经真实存在过的 bug：
        // 1. 旧实现 runBlocking(jsDispatcher) 在 JS 线程上等自己 → 死锁。
        // 2. 改成 execute(close) 后紧接 shutdownNow()，会把刚排进队列的 close
        //    直接 drainQueue 丢弃 → QuickJs.close() 永不执行，native 资源泄漏
        //    （全仓无 finalizer，GC 回收不了）。
        // 因此断言三件事：不阻塞、不抛异常、close 最终真的执行了。
        val host = FakePlatform(RESPONDING_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        var callbackThread: String? = null
        var callbackError: Throwable? = null
        val done = CountDownLatch(1)
        try {
            assertTrue(engine.start(), "引擎应启动成功")

            engine.musicUrl("kw", "128k", JSONObject()) { _ ->
                callbackThread = Thread.currentThread().name
                try {
                    // 关键：在 JS 线程上调用必须立即返回（不阻塞）且不抛异常。
                    engine.shutdown()
                } catch (error: Throwable) {
                    callbackError = error
                } finally {
                    done.countDown()
                }
            }

            assertTrue(
                done.await(10, TimeUnit.SECONDS),
                "回调应在 10s 内被触发（实际超时说明 request 未送达 JS）",
            )
            assertNull(callbackError, "在回调里调 shutdown() 不应抛异常，实际: $callbackError")
            // kotlinx 会给名字追加 " @coroutine#N"，按前缀判断即可。
            assertTrue(
                callbackThread?.startsWith("SourceEngine-JS") == true,
                "回调应运行在 JS 线程上，否则本用例没测到目标路径；实际: $callbackThread",
            )

            // close 是异步执行的（当前 JS 任务结束后才轮到它），轮询等待。
            // 只要走了 shutdownNow() 丢弃队列，这个标记就永远是 false。
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (!engine.nativeClosed && System.nanoTime() < deadline) {
                Thread.sleep(20)
            }
            assertTrue(
                engine.nativeClosed,
                "QuickJs.close() 必须真的执行，否则 native runtime/context 永不释放（资源泄漏）",
            )
        } finally {
            runCatching { engine.shutdown() }
        }
    }

    @Test
    fun engineFailsWhenPreloadIsBroken() {
        val host = FakePlatform("this is not valid javascript {{{", MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertFalse(ok, "preload 语法错误时引擎应启动失败")
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun udfNativeFunctionsAreRegistered() {
        // 验证六个必需的原生函数都能被 JS 调用（否则会抛 undefined is not a function）
        val probePreload = """
            globalThis.__lx_native__ = function(key, action, data) {
                __lx_native_call__(key, action, data);
            };
            globalThis.lx_setup = function(key) {
                var names = [
                    '__lx_native_call__set_timeout',
                    '__lx_native_call__utils_str2b64',
                    '__lx_native_call__utils_b642buf',
                    '__lx_native_call__utils_str2md5',
                    '__lx_native_call__utils_aes_encrypt',
                    '__lx_native_call__utils_rsa_encrypt',
                ];
                var missing = names.filter(function(n) { return typeof globalThis[n] !== 'function'; });
                if (missing.length > 0) {
                    __lx_native__(key, 'log', JSON.stringify({ missing: missing }));
                    return;
                }
                // 把两个原生函数的真实返回值塞进 sources，让测试能把结果取回来断言。
                // 只断言「启动成功」是不够的：那样把 str2b64 改成返回常量、
                // 或把 str2md5 的 URLDecoder.decode 删掉，测试都不会变红。
                var results = [];
                results.push(__lx_native_call__utils_str2b64('test'));
                results.push(__lx_native_call__utils_str2md5('a%20b'));
                results.push(__lx_native_call__utils_b642buf('/w=='));
                __lx_native__(key, 'init', JSON.stringify({
                    status: true,
                    info: { sources: { b64: results[0], md5: results[1], buf: results[2] } }
                }));
            };
        """.trimIndent()
        val host = FakePlatform(probePreload, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertTrue(ok, "登记者齐全时引擎应启动成功")
            val sources = engine.sources
            assertNotNull(sources, "应能读到 init payload 里的 sources")

            // str2b64('test') === 'dGVzdA=='
            assertEquals("dGVzdA==", sources.optString("b64"), "str2b64 应返回标准 Base64")

            // 输入是 'a%20b'：先 URL 解码成 'a b' 再求 MD5。
            // 若删掉 URLDecoder.decode，得到的是 md5("a%20b")=4c85f5eb...，与本值不同。
            assertEquals(
                "0cc9cd4dd26c5137b675a0d819cb9ab0",
                sources.optString("md5"),
                "str2md5 应先 URL 解码再求 MD5（md5(\"a b\")）",
            )

            // b642buf('/w==') 解码为单字节 0xFF；必须保留 Java 有符号表示 -1。
            // 若把实现改成 `and 0xFF` 就会得到 255，这条会失败。
            assertEquals(
                "[-1]",
                sources.optString("buf"),
                "b642buf 应返回有符号字节（0xFF -> -1），不能去掉符号位",
            )
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun startIsIdempotentAndBootsOnlyOnce() {
        // 幂等是下载链路的硬要求：桌面 `DesktopDownloader` 每次下载前都调 `start()`。
        // 旧实现每次都 `launch(boot())`，等于每次下载都把插件重新初始化一遍，
        // 而且 `QuickJs.create` 的旧 runtime 没人 close（全仓无 finalizer）——泄漏。
        val host = FakePlatform(MINIMAL_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            assertTrue(engine.start(), "首次启动应成功")
            assertTrue(engine.start(), "再次启动应直接返回既有状态")
            assertTrue(engine.start(), "第三次仍应成功")
            assertEquals(1, host.pluginReads.get(), "boot 只应执行一次")
        } finally {
            engine.shutdown()
        }
    }

    @Test
    fun cancelRequestKeyIsUnquoted() {
        // preload 的 nativeCall 会 JSON.stringify 字符串，requestKey 到 Java 侧是带引号的
        // （"0.123"）。不还原的话 http.cancel 永远匹配不上，插件的 abort() 静默失效。
        val host = FakePlatform(MINIMAL_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            assertEquals("0.123", engine.unquoteJsonString("\"0.123\""))
            assertEquals("abc", engine.unquoteJsonString("\"abc\""))
            // 非字符串（对象/数字/已裸的字符串）原样返回
            assertEquals("{\"a\":1}", engine.unquoteJsonString("{\"a\":1}"))
            assertEquals("123", engine.unquoteJsonString("123"))
            assertEquals("plain", engine.unquoteJsonString("plain"))
            // 含转义字符的要能正确还原
            assertEquals("a\"b", engine.unquoteJsonString("\"a\\\"b\""))
        } finally {
            engine.shutdown()
        }
    }

}
