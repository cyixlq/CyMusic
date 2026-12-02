package top.cyixlq.cymusic.desktop.source

import org.junit.Test

/** 定位 QuickJS 在 JVM 上的失败原因。 */
class QuickJsProbeTest {

    @Test
    fun canCreateJsContext() {
        val errors = mutableListOf<String>()
        try {
            val host = DesktopSourcePlatform()
            println("preload 长度: ${host.readPreloadScript().length}")
            println("plugin 长度: ${host.readPluginScript().length}")

            host.initQuickJs()
            val js = com.whl.quickjs.wrapper.QuickJSContext.create()
            println("QuickJSContext 创建成功")
            val r = js.evaluate("1+1")
            println("eval 1+1 = $r")
            js.destroy()
        } catch (t: Throwable) {
            errors += t.toString()
            println("失败: ${t::class.java.name}: ${t.message}")
            t.stackTrace.take(6).forEach { println("  at $it") }
        }
        assert(errors.isEmpty()) { errors.joinToString() }
    }
}
