package top.cyixlq.cymusic.desktop.playback

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 验证随包分发的 libVLC 能被解压并真正加载。
 *
 * 这是「开箱即用」承诺的守门测试：若资源没打进 jar、
 * 或插件清单与文件不一致，这里会先失败。
 *
 * ## 三平台的差异
 *
 * 核心库名与插件扩展名随平台变化（`.dll` / `.dylib` / `.so`），
 * 断言用 [VlcRuntime.pluginExtension] 推导，不再写死 `dll`——
 * 写死会让这个测试在 macOS/Linux 上永远红，从而被顺手跳过。
 */
class VlcRuntimeTest {

    @Test
    fun bundledRuntimeExtractsAndLoads() {
        val dir = VlcRuntime.ensure()
        assumeTrue(
            "本机没有可用的 libVLC 运行时（Linux 需先 apt install vlc，" +
                "macOS 需先跑 scripts/fetch-vlc.sh），跳过",
            dir != null,
        )
        dir!!

        // 平台对应的核心库必须存在。名字按当前平台推导，
        // 与 VlcRuntime 内部用的是同一套判据。
        val expectedCore = expectedCoreNames()
        val missing = expectedCore.filter { !File(dir, it).isFile }
        assert(missing.isEmpty()) {
            "缺少核心库 $missing（目录 $dir）；实际内容：${dir.list()?.take(10)}"
        }

        // 插件目录**必须**通过 `pluginsDir()` 取，不能从库目录推：
        // macOS 的库在 `<root>/lib`、插件在 `<root>/plugins`，不是兄弟关系。
        val plugins = VlcRuntime.pluginsDir()
        assert(plugins != null) { "缺少 plugins 目录（库目录 $dir）" }
        plugins!!
        val ext = VlcRuntime.pluginExtension
        val pluginCount = plugins.walkTopDown().count { it.extension == ext }
        assert(pluginCount > 30) {
            "插件数量异常，只有 $pluginCount 个 *.$ext（目录 $plugins）"
        }

        // 真正创建引擎：libVLC 能加载才算通过。
        val engine = VlcPlayerEngine()
        try {
            engine.ensureInitialized()
            assert(engine.itemCount() == 0)
        } finally {
            engine.release()
        }
    }

    /** 当前平台应有的核心库文件名；与 `VlcRuntime` 的 `coreFiles` 保持一致。 */
    private fun expectedCoreNames(): List<String> {
        val os = System.getProperty("os.name").lowercase()
        return when {
            os.contains("win") -> listOf("libvlc.dll", "libvlccore.dll")
            os.contains("mac") || os.contains("darwin") -> listOf("libvlc.dylib", "libvlccore.dylib")
            else -> listOf("libvlc.so.5", "libvlccore.so.9")
        }
    }
}
