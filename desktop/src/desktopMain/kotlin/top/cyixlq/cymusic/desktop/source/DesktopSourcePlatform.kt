package top.cyixlq.cymusic.desktop.source

import top.cyixlq.cymusic.source.SourcePlatform
import java.util.Base64
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 桌面侧的插件运行时平台实现。
 *
 * 与 Android 的差异：
 * - QuickJS 用 `wrapper-java`，无需 `QuickJSLoader.init()`（原生库随依赖加载）
 * - 线程用单线程 [ExecutorService] 代替 `HandlerThread`
 * - 资源从 classpath 读（构建时把 `assets/script` 与 `res/raw` 打进了 resources）
 */
class DesktopSourcePlatform : SourcePlatform {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "SourceEngineThread").apply { isDaemon = true }
    }

    override fun initQuickJs() {
        // wrapper-java 的 QuickJS 原生库由 JNA 在首次调用时加载，无需显式初始化。
    }

    override fun base64Encode(text: String): String =
        Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    override fun base64DecodeToSignedBytes(text: String): String =
        Base64.getDecoder().decode(text.toByteArray(Charsets.UTF_8))
            .joinToString(prefix = "[", postfix = "]") { it.toString() }

    override fun readPreloadScript(): String = readResource("script/user-api-preload.js")

    override fun readPluginScript(): String = readResource("lx_music_source_fish.js")

    override fun runOnEngineThread(block: () -> Unit): Boolean {
        if (executor.isShutdown) return false
        executor.execute { runCatching(block) }
        return true
    }

    override fun shutdownEngineThread() {
        executor.shutdownNow()
    }

    private fun readResource(path: String): String =
        javaClass.classLoader.getResourceAsStream(path)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("缺少随包资源: $path")
}
