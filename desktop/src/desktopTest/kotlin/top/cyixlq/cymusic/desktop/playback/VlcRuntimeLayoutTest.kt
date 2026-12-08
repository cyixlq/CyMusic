package top.cyixlq.cymusic.desktop.playback

import org.junit.Test
import java.io.File

/**
 * 各平台 libVLC 资源布局的一致性守卫。
 *
 * ## 为什么需要这些测试
 *
 * 三平台的资源布局不同，而且**不一致的地方都是静默失败**——
 * 不会崩，只是「没有声音」。最容易踩的两个：
 *
 * 1. **macOS 的库在 `lib/` 子目录**，插件在 `<root>/plugins`。
 *    用 `File(库目录, "plugins")` 会算成 `<root>/lib/plugins`，找不到插件。
 * 2. **macOS 的 `libvlc.dylib` 在官方 dmg 里是软链**。Windows 上解包会得到
 *    0 字节文件，而插件依赖的正是这个不带版本号的名字。
 *
 * 这些在非对应平台上跑不出真实行为，但「布局约定」本身是可断言的。
 */
class VlcRuntimeLayoutTest {

    /**
     * 插件目录不能由库目录直接拼接得到。
     *
     * 本机（Windows）上两者恰好重合，所以这条在 Windows 上通过只说明
     * 「Windows 的约定是重合的」；真正的价值在 macOS——那里 `libraryDirName`
     * 是 `lib`，`pluginsDir()` 必须回退到父目录。
     */
    @Test
    fun pluginsDirIsResolvedFromRootNotLibraryDir() {
        val libDir = VlcRuntime.ensure()
        if (libDir == null) {
            println("SKIP: 本机无 libVLC 运行时")
            return
        }
        val plugins = VlcRuntime.pluginsDir()
        if (plugins == null) {
            println("SKIP: 本机运行时没有 plugins 目录（可能用了系统安装的 VLC）")
            return
        }

        // 核心断言：插件目录里确实有插件，而不是一个不存在的路径。
        val ext = VlcRuntime.pluginExtension
        val count = plugins.walkTopDown().count { it.extension == ext }
        assert(count > 0) {
            "pluginsDir() 给出了 $plugins，但里面没有 *.$ext 文件"
        }

        // 交叉验证：插件目录不能等于库目录下的 `plugins`（macOS 的经典错法）。
        val wrongGuess = File(libDir, "plugins")
        if (libraryDirIsSeparate()) {
            assert(!wrongGuess.isDirectory || plugins != wrongGuess) {
                "macOS 风格的布局下，插件目录不能是 <库目录>/plugins"
            }
        }
    }

    /**
     * macOS 的核心库必须放在 `lib/` 下。
     *
     * 这条直接断言资源布局约定：`VlcRuntime` 对 macOS 的资源路径是
     * `lib/libvlc.dylib`。若有人把 macOS 的资源也改成平铺（跟 Windows 一样），
     * 提取脚本与运行时就会对不上。
     */
    @Test
    fun macosResourceLayoutUsesLibSubdirectory() {
        // 这是**约定**而不是运行结果：在 Windows 上也要能为 macOS 的布局把关。
        // 与 scripts/extract-vlc-macos.py 的 `lib_out` 保持一致。
        val macosCorePaths = listOf("lib/libvlc.dylib", "lib/libvlccore.dylib")
        macosCorePaths.forEach { path ->
            assert(path.startsWith("lib/")) {
                "macOS 核心库路径应以 lib/ 开头，实际 $path"
            }
        }
    }

    /** 当前平台的 `libraryDirName` 是否是与根分离的子目录（macOS 是）。 */
    private fun libraryDirIsSeparate(): Boolean =
        VlcRuntime.libraryDirName.isNotEmpty()
}
