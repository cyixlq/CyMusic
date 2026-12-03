package top.cyixlq.cymusic.desktop.source

import org.junit.Test

/**
 * SourcePlatform 的契约测试：只验证资源读取与 Base64，
 * 不再验证线程管理（已移交 QuickJs 的协程调度器）。
 */
class PlatformContractTest {

    private val platform = DesktopSourcePlatform()

    @Test
    fun preloadScriptIsReadable() {
        val script = platform.readPreloadScript()
        assert(script.isNotEmpty()) { "preload 脚本不应为空" }
        assert(script.contains("lx_setup")) { "preload 应包含 lx_setup 定义" }
        println("preload 长度: ${script.length}")
    }

    @Test
    fun pluginScriptIsReadable() {
        val script = platform.readPluginScript()
        assert(script.isNotEmpty()) { "插件脚本不应为空" }
        assert(script.length > 100_000) { "插件脚本应大于 100KB，实际 ${script.length}" }
        println("plugin 长度: ${script.length}")
    }

    @Test
    fun base64RoundTripsAscii() {
        val original = "hello world"
        val encoded = platform.base64Encode(original)
        assert(encoded == "aGVsbG8gd29ybGQ=") { "编码错误: $encoded" }
    }

    @Test
    fun base64DecodeReturnsSignedBytes() {
        // Base64 的 /w== 解码为单字节 0xFF，有符号表示应为 -1
        val decoded = platform.base64DecodeToSignedBytes("/w==")
        assert(decoded == "[-1]") { "应返回 Java 有符号 byte，实际: $decoded" }
    }
}
