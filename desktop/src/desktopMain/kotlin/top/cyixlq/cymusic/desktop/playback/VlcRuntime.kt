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
     * 各平台的资源布局不同，这一点必须与提取脚本产出的结构严格一致：
     *
     * | 平台 | 资源内路径 |
     * |---|---|
     * | Windows | `vlc/libvlc.dll`（放在根） |
     * | macOS | `vlc/lib/libvlc.dylib`（放 `lib/` 子目录） |
     * | Linux | `vlc/libvlc.so.5`（放在根） |
     *
     * macOS 用 `lib/` 是因为官方 VLC.app 就是这个布局，且 `install_name_tool`
     * 把依赖改成了 `@loader_path/...`——它按**加载者自身所在目录**解析，
     * 所以核心库与插件必须保持提取时的相对关系。
     *
     * Linux 的 `libvlc.so.5` 是 soname，`libvlc.so` 通常是指向它的软链；
     * 两者都要带上——loader 找 soname，而部分插件按不带版本的名字找。
     * 缺失的条目会被 [copyResource] 跳过，不会让整个解压失败。
     */
    private val coreFiles: List<String> = when (platform) {
        Platform.WINDOWS -> listOf("libvlc.dll", "libvlccore.dll")
        Platform.MACOS -> listOf("lib/libvlc.dylib", "lib/libvlccore.dylib")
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

    /** 主核心库**相对资源根**的路径（存在性判据）。 */
    private val primaryCore: String = when (platform) {
        Platform.WINDOWS -> "libvlc.dll"
        Platform.MACOS -> "lib/libvlc.dylib"
        Platform.LINUX -> "libvlc.so.5"
        Platform.UNKNOWN -> ""
    }

    /**
     * 动态库实际所在目录（相对解压根）。
     *
     * `NativeLibrary.addSearchPath` 与 `jna.library.path` 都要指向**库所在的**
     * 那个目录，而不是解压根：macOS 的库在 `lib/` 下，指到根会找不到。
     */
    internal val libraryDirName: String = if (platform == Platform.MACOS) "lib" else ""

    @Volatile
    private var installedDir: File? = null

    /**
     * 插件目录；不存在时返回 null。
     *
     * **必须由这里给出，不能让调用方从库目录推**：macOS 的库在 `<root>/lib`、
     * 插件在 `<root>/plugins`，两者不是兄弟关系，用 `File(库目录, "plugins")`
     * 会算成 `<root>/lib/plugins`（不存在），表现为「能加载 libVLC 但解不出音频」。
     */
    fun pluginsDir(): File? {
        val libDir = ensure() ?: return null
        // 解压根 = 库目录去掉 `lib/` 那一层（macOS），其余平台就是库目录本身。
        val root = if (libraryDirName.isEmpty()) libDir else libDir.parentFile ?: return null
        return File(root, "plugins").takeIf { it.isDirectory }
    }

    /**
     * 确保运行时可用，返回**库文件所在目录**；失败返回 null。
     *
     * 返回的目录直接用于 `NativeLibrary.addSearchPath` 与 `jna.library.path`，
     * 因此必须是「`libvlc` 就在这一层」的目录：
     * - Windows / Linux：解压根（`vlc/`）
     * - macOS：解压根下的 `lib/`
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
        libDirOf(target)?.let {
            installedDir = it
            return it
        }

        // 2. 环境变量覆盖（开发机已装 VLC 时省去解压）。
        //    这里给的是**库目录本身**（用户按 `VLCJ_LIBVLC_PATH` 的惯例指向库所在处）。
        System.getenv("VLCJ_LIBVLC_PATH")?.takeIf { it.isNotBlank() }?.let { path ->
            val dir = File(path)
            if (File(dir, libFileName).isFile) {
                installedDir = dir
                return dir
            }
        }

        // 3. 从 classpath 解压
        runCatching { extract(target) }.getOrNull()?.let { extracted ->
            libDirOf(extracted)?.let {
                installedDir = it
                return it
            }
        }

        // 4. 系统安装的 VLC
        return systemVlcDir()?.also { installedDir = it }
    }

    /** 库文件名（不带目录）。 */
    private val libFileName: String = primaryCore.substringAfterLast('/')

    /**
     * 解压根 → 库所在目录；该目录里没有核心库时返回 null。
     *
     * macOS 的库在 `lib/` 子目录，其余平台直接在根。
     */
    private fun libDirOf(root: File): File? {
        val dir = if (libraryDirName.isEmpty()) root else File(root, libraryDirName)
        return dir.takeIf { File(it, libFileName).isFile }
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
        // 解压根下还没有核心库时才解压（`libDirOf` 处理 macOS 的 lib/ 子目录）。
        if (libDirOf(target) == null) {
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
            .firstOrNull { File(it, libFileName).isFile }
    }
}
