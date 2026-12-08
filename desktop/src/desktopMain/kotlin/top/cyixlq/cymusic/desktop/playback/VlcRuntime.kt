package top.cyixlq.cymusic.desktop.playback

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 随包分发的 libVLC 运行时。
 *
 * ## 三平台的核心库与插件形态
 *
 * | 平台 | 核心库 | 插件扩展名 | 官方分发形式 |
 * |---|---|---|---|
 * | Windows x64 | `libvlc.dll` / `libvlccore.dll` | `.dll` | `vlc-<ver>-win64.zip` |
 * | macOS | `libvlc.dylib` / `libvlccore.dylib` | `.dylib` | `vlc-<ver>-<arch>.dmg` |
 * | Linux x64 | `libvlc.so.5`（另有 `libvlc.so` 软链） | `.so` | deb / snap（无 tarball）|
 *
 * 资源目录里的文件名**保持官方原名**，不做重命名——改名会让 libVLC 内部的
 * 互相依赖（`libvlccore` 被各插件 `dlopen`）找不到目标。
 *
 * ## 为什么按平台过滤
 *
 * jpackage 只能给**当前平台**打包，所以构建时只需要（也只应该）包含当前平台的
 * 运行时。把三份二进制都打进同一个包既浪费 100MB+，也可能让 loader 选错库。
 * 过滤在 Gradle 侧完成（`desktop/build.gradle.kts` 的 `vlcRuntimePlatform`），
 * 这里只负责在运行时认得出这三种形态。
 */
object VlcRuntime {

    private const val RESOURCE_ROOT = "vlc"
    private const val RUNTIME_VERSION = "3.0.24"

    /** 当前平台。判定用 `os.name`，与 Gradle 的 `org.gradle.internal.os.OperatingSystem` 同源。 */
    private val platform: Platform = detectPlatform()

    private enum class Platform(val isWindows: Boolean, val isMac: Boolean, val isLinux: Boolean) {
        WINDOWS(true, false, false),
        MACOS(false, true, false),
        LINUX(false, false, true),
        /** 未识别的平台：三个标志全 false，`ensure()` 直接返回 null。 */
        UNKNOWN(false, false, false),
    }

    private fun detectPlatform(): Platform {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.contains("win") -> Platform.WINDOWS
            os.contains("mac") || os.contains("darwin") -> Platform.MACOS
            os.contains("nux") || os.contains("nix") -> Platform.LINUX
            else -> Platform.UNKNOWN
        }
    }

    /**
     * 核心库文件（相对资源根）。
     *
     * Linux 的 `libvlc.so.5` 是 soname，`libvlc.so` 通常是指向它的软链；
     * 两者都要带上——loader 找 soname，而部分插件按不带版本的名字找。
     * 缺失的条目会被 [copyResource] 跳过，不会让整个解压失败。
     */
    private val coreFiles: List<String> = when (platform) {
        Platform.WINDOWS -> listOf("libvlc.dll", "libvlccore.dll")
        Platform.MACOS -> listOf("libvlc.dylib", "libvlccore.dylib")
        // Linux 的 .so 版本号随 VLC 版本变（3.0.x 均为 .so.5），两种名字都试。
        Platform.LINUX -> listOf("libvlc.so.5", "libvlc.so", "libvlccore.so.9", "libvlccore.so")
        Platform.UNKNOWN -> emptyList()
    }

    /** 插件文件扩展名，用于 `VlcRuntimeTest` 统计与日志。 */
    internal val pluginExtension: String = when (platform) {
        Platform.WINDOWS -> "dll"
        Platform.MACOS -> "dylib"
        Platform.LINUX -> "so"
        Platform.UNKNOWN -> ""
    }

    /** 主核心库名（存在性判据）。 */
    private val primaryCore: String = when (platform) {
        Platform.WINDOWS -> "libvlc.dll"
        Platform.MACOS -> "libvlc.dylib"
        Platform.LINUX -> "libvlc.so.5"
        Platform.UNKNOWN -> ""
    }

    @Volatile
    private var installedDir: File? = null

    /**
     * 确保运行时可用，返回含核心库的目录；失败返回 null。
     *
     * 查找顺序：
     * 1. 已解压过的版本化目录（复用）
     * 2. 系统环境变量 `VLCJ_LIBVLC_PATH`
     * 3. 从 classpath 解压随包资源
     * 4. **系统已安装的 VLC**（Linux 常见：`/usr/lib/x86_64-linux-gnu`、
     *    macOS：`/Applications/VLC.app/Contents/MacOS/lib`）
     *
     * 第 4 步是 Linux 的关键兜底：VLC 官方不提供 Linux tarball，
     * 发行版装的 VLC 往往才是用户机器上唯一的 .so 来源。
     */
    fun ensure(): File? {
        installedDir?.let { if (it.isDirectory) return it }
        if (platform == Platform.UNKNOWN) return null

        // 1. 复用已解压的
        val target = installDir()
        if (File(target, primaryCore).isFile) {
            installedDir = target
            return target
        }

        // 2. 环境变量覆盖（开发机已装 VLC 时省去解压）
        System.getenv("VLCJ_LIBVLC_PATH")?.takeIf { it.isNotBlank() }?.let { path ->
            val dir = File(path)
            if (File(dir, primaryCore).isFile) {
                installedDir = dir
                return dir
            }
        }

        // 3. 从 classpath 解压
        runCatching { extract(target) }.getOrNull()?.let { extracted ->
            if (File(extracted, primaryCore).isFile) {
                installedDir = extracted
                return extracted
            }
        }

        // 4. 系统安装的 VLC
        return systemVlcDir()?.also { installedDir = it }
    }

    /** 解压目标目录。Windows 放 `%LOCALAPPDATA%`，其他平台放 `~/.cache`。 */
    private fun installDir(): File {
        val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let(::File)
            ?: File(System.getProperty("user.home"), ".cache")
        // 目录名带平台：同一台机器上换平台（几乎不可能，但测试环境会仿真）
        // 不会读到另一套二进制。
        return File(base, "cymusic/vlc-$RUNTIME_VERSION-${platform.name.lowercase()}")
    }

    private fun extract(target: File): File {
        target.mkdirs()
        if (!File(target, primaryCore).isFile) {
            coreFiles.forEach { copyResource(it, File(target, it)) }
            copyPlugins(target)
        }
        return target
    }

    /** 复制一个资源；资源不存在时静默跳过（Linux 的软链名可能不在包里）。 */
    private fun copyResource(name: String, dest: File) {
        val stream = javaClass.classLoader.getResourceAsStream("$RESOURCE_ROOT/$name") ?: return
        stream.use { input ->
            dest.parentFile?.mkdirs()
            Files.copy(input, dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /**
     * 解压 plugins。
     *
     * jar 里无法枚举子目录，因此从清单文件读取——
     * 构建时由 `scripts/fetch-vlc.*` 生成。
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

    /**
     * 系统已安装的 VLC 的库目录。
     *
     * - macOS：`/Applications/VLC.app/Contents/MacOS/lib`（官方 app 包的固定结构）
     * - Linux：常见发行版路径；`libvlc.so` 通常在 `/usr/lib` 或其多架构子目录下
     *
     * 找不到返回 null。这个兜底对 Linux 尤其重要——VLC 官方不给 Linux tarball，
     * 用户机器上唯一的 .so 往往来自 `apt install vlc`。
     */
    private fun systemVlcDir(): File? {
        val candidates = when (platform) {
            Platform.MACOS -> listOf(
                "/Applications/VLC.app/Contents/MacOS/lib",
                "${System.getProperty("user.home")}/Applications/VLC.app/Contents/MacOS/lib",
            )
            Platform.LINUX -> listOf(
                "/usr/lib/x86_64-linux-gnu",
                "/usr/lib64",
                "/usr/lib",
                "/usr/local/lib",
            )
            else -> emptyList()
        }
        return candidates
            .map(::File)
            .firstOrNull { File(it, primaryCore).isFile }
    }
}
