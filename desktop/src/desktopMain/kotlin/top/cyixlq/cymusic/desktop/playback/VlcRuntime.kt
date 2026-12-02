package top.cyixlq.cymusic.desktop.playback

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 随包分发的 libVLC 运行时。
 *
 * 打包方式：`src/desktopMain/resources/vlc/` 里放了 Windows 64 位的
 * `libvlc.dll`、`libvlccore.dll` 与音频所需的 plugins，随 jar 一起分发。
 *
 * 运行方式：libVLC 只接受**真实的文件系统路径**（不能从 jar 里直接加载），
 * 因此首次使用时把资源解压到用户目录下的版本化目录，之后复用。
 *
 * 版本化目录（`vlc-3.0.24`）的意义：升级 VLC 时自然换目录，
 * 不需要判断哪些文件该覆盖。
 */
object VlcRuntime {

    private const val RESOURCE_ROOT = "vlc"
    private const val RUNTIME_VERSION = "3.0.24"

    /** 解压清单：jet 打包后资源以 jar 条目存在，无法枚举目录，因此显式列出。 */
    private val CORE_FILES = listOf(
        "libvlc.dll",
        "libvlccore.dll",
    )

    @Volatile
    private var installedDir: File? = null

    /**
     * 确保运行时可用，返回含 `libvlc.dll` 的目录；失败返回 null。
     *
     * 查找顺序：
     * 1. 已解压过的版本化目录（复用）
     * 2. 系统环境变量 `VLCJ_LIBVLC_PATH`
     * 3. 从 classpath 解压随包资源
     */
    fun ensure(): File? {
        installedDir?.let { if (it.isDirectory) return it }

        // 1. 复用已解压的
        val target = installDir()
        if (File(target, "libvlc.dll").isFile) {
            installedDir = target
            return target
        }

        // 2. 环境变量覆盖（开发机已装 VLC 时省去解压）
        System.getenv("VLCJ_LIBVLC_PATH")?.takeIf { it.isNotBlank() }?.let { path ->
            val dir = File(path)
            if (File(dir, "libvlc.dll").isFile) {
                installedDir = dir
                return dir
            }
        }

        // 3. 从 classpath 解压
        return runCatching { extract(target) }.getOrNull()?.let {
            installedDir = it
            it
        }
    }

    /** 解压目标目录。Windows 放 `%LOCALAPPDATA%`，其他平台放 `~/.cache`。 */
    private fun installDir(): File {
        val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(System.getProperty("user.home"), ".cache")
        return File(base, "cymusic/vlc-$RUNTIME_VERSION")
    }

    private fun extract(target: File): File {
        target.mkdirs()
        if (!File(target, "libvlc.dll").isFile) {
            CORE_FILES.forEach { copyResource(it, File(target, it)) }
            copyPlugins(target)
        }
        return target
    }

    private fun copyResource(name: String, dest: File) {
        val stream = javaClass.classLoader.getResourceAsStream("$RESOURCE_ROOT/$name")
            ?: error("随包资源缺失: $RESOURCE_ROOT/$name")
        stream.use { input ->
            dest.parentFile?.mkdirs()
            Files.copy(input, dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * 解压 plugins。
     *
     * jar 里无法枚举子目录，因此从清单文件读取——
     * 构建时由 `desktop/build.gradle.kts` 的 `generateVlcPluginManifest` 任务生成。
     */
    private fun copyPlugins(target: File) {
        val manifest = javaClass.classLoader
            .getResourceAsStream("$RESOURCE_ROOT/plugins.list")
            ?.bufferedReader()
            ?.readLines()
            ?.filter { it.isNotBlank() }
            ?: return

        manifest.forEach { relative ->
            val dest = File(target, "plugins/$relative")
            if (dest.isFile) return@forEach
            val stream: InputStream = javaClass.classLoader
                .getResourceAsStream("$RESOURCE_ROOT/plugins/$relative")
                ?: return@forEach
            stream.use { input ->
                dest.parentFile?.mkdirs()
                Files.copy(input, dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
