package top.cyixlq.cymusic.desktop.source

import com.dokar.quickjs.QuickJs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test

/**
 * 验证 quickjs-kt 开箱即用：原生库自带、现代 JS 可跑、能执行我们的插件脚本。
 */
class QuickJsKtProbeTest {

    @Test
    fun nativeLibraryLoadsAndRunsJs() = runBlocking {
        QuickJs.create(Dispatchers.Default).use { quickJs ->
            val r = quickJs.evaluate<Int>("1 + 1")
            println("eval 1+1 = $r")
            assert(r == 2) { "基础求值失败: $r" }
        }
    }

    @Test
    fun modernJsFeatures() = runBlocking {
        QuickJs.create(Dispatchers.Default).use { quickJs ->
            val out = quickJs.evaluate<String>(
                """
                (function() {
                  const parts = [];
                  const m = new Map([['a', 1]]);
                  parts.push('map:' + m.get('a'));
                  const arr = [...[1,2,3]];
                  parts.push('spread:' + arr.length);
                  parts.push('tmpl:v=' + 42);
                  parts.push('json:' + JSON.stringify({a:1}));
                  parts.push('regex:' + 'abc123'.replace(/\d+/, 'X'));
                  return parts.join('|');
                })()
                """.trimIndent()
            )
            println("现代 JS: $out")
            assert(out.contains("map:1")) { "Map 不支持: $out" }
            assert(out.contains("spread:3")) { "展开不支持: $out" }
            assert(out.contains("regex:abcX")) { "正则不支持: $out" }
        }
    }

    @Test
    fun runsRealPreloadScript() = runBlocking {
        val host = DesktopSourcePlatform()
        val preload = host.readPreloadScript()
        println("preload 长度: ${preload.length}")
        QuickJs.create(Dispatchers.Default).use { quickJs ->
            // 只验证 preload 能被引擎解析执行（它内部会注册 lx API 与原生函数桩）
            val ok = runCatching {
                quickJs.evaluate<Any?>(preload)
            }
            println("preload 执行结果: ${ok.getOrNull() ?: ok.exceptionOrNull()?.message}")
            // 能执行完不抛语法错误即为通过
            assert(ok.isSuccess || ok.exceptionOrNull()?.message?.contains("is not defined") == true) {
                "preload 执行失败: ${ok.exceptionOrNull()}"
            }
        }
    }
}
