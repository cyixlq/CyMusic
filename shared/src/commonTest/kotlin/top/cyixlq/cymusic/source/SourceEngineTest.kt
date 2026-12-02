package top.cyixlq.cymusic.source

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SourceEngine 的行为测试。
 *
 * 用假的 SourcePlatform 提供最小可执行脚本，验证引擎的启动/失败/原生函数注册。
 * 不依赖真实插件（那需要网络），真实解析由 desktop 的端到端测试覆盖。
 */
private class FakePlatform(
    private val preload: String,
    private val plugin: String,
) : SourcePlatform {
    val nativeCalls = mutableListOf<String>()

    override fun readPreloadScript(): String = preload
    override fun readPluginScript(): String = plugin
    override fun base64Encode(text: String): String = java.util.Base64.getEncoder().encodeToString(text.toByteArray())
    override fun base64DecodeToSignedBytes(text: String): String =
        java.util.Base64.getDecoder().decode(text.toByteArray()).joinToString(prefix = "[", postfix = "]") { it.toString() }
}

/** 最小可用的 preload：定义 lx_setup 与 __lx_native__，模拟对标行为。 */
private val MINIMAL_PRELOAD = """
    globalThis.__lx_native__ = function(key, action, data) {
        __lx_native_call__(key, action, data);
    };
    globalThis.lx_setup = function(key, name, description, version, author, homepage, script) {
        __lx_native__(key, 'init', JSON.stringify({ status: true, info: { sources: {} } }));
    };
""".trimIndent()

/** 最小插件：只调用一次 lx_setup 所需的全局函数。 */
private val MINIMAL_PLUGIN = """
    // 模拟插件主体，不抛错即可
    1 + 1;
""".trimIndent()

class SourceEngineTest {

    @Test
    fun engineStartsWithMinimalPlugin() {
        val host = FakePlatform(MINIMAL_PRELOAD, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertTrue(ok, "引擎应启动成功，实际状态: $ok")
        } finally {
            engine.shutdown()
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
                var results = [];
                results.push(__lx_native_call__utils_str2b64('test'));
                results.push(__lx_native_call__utils_str2md5('a%20b'));
                __lx_native__(key, 'init', JSON.stringify({ status: true, info: { sources: {}, probe: results } }));
            };
        """.trimIndent()
        val host = FakePlatform(probePreload, MINIMAL_PLUGIN)
        val engine = SourceEngine(host)
        try {
            val ok = engine.start()
            assertTrue(ok, "登记者齐全时引擎应启动成功")
        } finally {
            engine.shutdown()
        }
    }
}
