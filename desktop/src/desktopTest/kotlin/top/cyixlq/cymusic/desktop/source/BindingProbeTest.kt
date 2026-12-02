package top.cyixlq.cymusic.desktop.source

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * 验证阶段 4 需要用到的全部绑定能力：
 * 全局函数注册、JS 回调 Java、Java 回调 JS。
 */
class BindingProbeTest {

    @Test
    fun globalFunctionBinding() = runBlocking {
        QuickJs.create(Dispatchers.Default).use { qjs ->
            val calls = mutableListOf<String>()
            // 注册全局函数 __lx_native_call__
            qjs.function("__lx_native_call__") { args ->
                calls += args.joinToString(",") { it?.toString() ?: "null" }
                "ok"
            }
            val r = qjs.evaluate<String>("""__lx_native_call__('key1', 'request', '{"a":1}')""")
            println("JS 调用结果: $r, 记录: $calls")
            assert(r == "ok") { "返回值错误: $r" }
            assert(calls.size == 1) { "调用次数错误: $calls" }
            assert(calls[0].contains("request")) { "参数错误: ${calls[0]}" }
        }
    }

    @Test
    fun javaCanCallBackIntoJs() = runBlocking {
        QuickJs.create(Dispatchers.Default).use { qjs ->
            // 先把一个 JS 函数挂到全局
            qjs.evaluate<Any?>("""
                globalThis.__lx_native__ = function(key, action, data) {
                    globalThis.__captured = action + ':' + data;
                };
            """.trimIndent())
            // Java 侧主动调用它
            qjs.evaluate<Any?>("""__lx_native__('k', 'response', 'hello')""")
            val captured = qjs.evaluate<String>("globalThis.__captured")
            println("Java 回调 JS 后捕获: $captured")
            assert(captured == "response:hello") { "回调失败: $captured" }
        }
    }

    @Test
    fun jsFunctionInvokableViaGlobalName() = runBlocking {
        // 关键约束：evaluate 的返回类型只支持基础类型/集合，
        // 不能直接把 JS 函数对象转成 Kotlin 类型。
        // Java 侧要调 JS 函数，必须先把它挂在 globalThis 上，再按名字调用。
        QuickJs.create(Dispatchers.Default).use { qjs ->
            qjs.evaluate<Any?>("""
                globalThis.__lx_native__ = function(key, action, payload) {
                    globalThis.__lastCall = action + '/' + payload;
                    return 0;
                };
            """.trimIndent())
            qjs.evaluate<Any?>("""__lx_native__('k', 'response', 'hello')""")
            val last = qjs.evaluate<String>("globalThis.__lastCall")
            println("通过 globalThis 调用 JS 函数: $last")
            assert(last == "response/hello") { "调用失败: $last" }
        }
    }
}
