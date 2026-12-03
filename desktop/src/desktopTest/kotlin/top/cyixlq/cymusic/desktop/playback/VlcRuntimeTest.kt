package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import java.io.File

/**
 * 验证随包分发的 libVLC 能被解压并真正加载。
 *
 * 这是「开箱即用」承诺的守门测试：若资源没打进 jar、
 * 或插件清单与文件不一致，这里会先失败。
 */
class VlcRuntimeTest {

    @Test
    fun bundledRuntimeExtractsAndLoads() {
        val dir = VlcRuntime.ensure()
        assert(dir != null) { "应能从随包资源解压出 VLC 运行时" }
        assert(File(dir, "libvlc.dll").isFile) { "缺少 libvlc.dll" }
        assert(File(dir, "libvlccore.dll").isFile) { "缺少 libvlccore.dll" }

        val plugins = File(dir, "plugins")
        assert(plugins.isDirectory) { "缺少 plugins 目录" }
        val pluginCount = plugins.walkTopDown().count { it.extension == "dll" }
        assert(pluginCount > 50) { "插件数量异常，只有 $pluginCount 个" }

        // 真正创建引擎：libVLC 能加载才算通过。
        val engine = VlcPlayerEngine()
        try {
            engine.ensureInitialized()
            assert(engine.itemCount() == 0)
        } finally {
            engine.release()
        }
    }
}
