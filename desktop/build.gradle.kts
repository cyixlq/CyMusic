// 这三个必须显式 import：脚本里有 `java { }` 扩展，`java.io.File` 这种全限定名会被
// 解析成「取 java 扩展的 io 属性」而报 Unresolved reference 'io'。
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.compose)
}


/**
 * 插件脚本从 Android 源同步，不再维护手工副本。
 *
 * `user-api-preload.js` 与 `lx_music_source_fish.js` 的规范位置在 `:app`
 * （Android 运行时要读 assets/R.raw）。桌面端需要同一份字节，
 * 之前是手工复制到 `desktop/src/desktopMain/resources/`，两份副本会漂移。
 * 这里在打包资源时从源目录复制，源文件只有一处。
 */
val syncPluginAssets = tasks.register<Copy>("syncPluginAssets") {
    from(rootProject.layout.projectDirectory.file("app/src/main/assets/script/user-api-preload.js")) {
        into("script")
    }
    from(rootProject.layout.projectDirectory.file("app/src/main/res/raw/lx_music_source_fish.js"))
    into(layout.buildDirectory.dir("generated/pluginAssets"))
}

// 用 matching + configureEach 延迟绑定：KMP 的 processResources 任务在配置后期才创建
tasks.matching { it.name == "desktopProcessResources" }.configureEach {
    dependsOn(syncPluginAssets)
}

/**
 * 渠道（Std / Pro）：`-Pchannel=std|pro`，不传默认 `pro`。
 *
 * 桌面是纯 JVM KMP 目标，没有 `BuildConfig`，所以渠道只能靠**源码生成**写死。
 * 为什么不直接用 `-Pchannel` 做运行时开关：同一次 Gradle 调用里跑两遍 `packageMsi`
 * 会共用同一份编译产物（`build/classes` 只有一份），后一次会把前一次的常量覆盖掉，
 * 两个包里必然有一个是错的。因此每个渠道必须由**独立的 Gradle 进程**产出，
 * 见 `scripts/package-desktop.ps1`。
 */
val channel: String = providers.gradleProperty("channel").getOrElse("pro")
if (channel != "std" && channel != "pro") {
    throw GradleException("未知渠道 \"$channel\"：-Pchannel 只接受 std 或 pro（不传默认 pro）。")
}

/**
 * 版本号与版本名：**从版本目录读取，与 Android 完全同源**。
 *
 * 两端共用 `gradle/libs.versions.toml` 里的 `appVersionCode` / `appVersionName`，
 * 因此不可能出现「Android 说有更新、桌面说没有」这类不一致。
 * 桌面是纯 JVM、没有 `PackageManager`，只能编译期写死，这是它唯一的特殊之处。
 *
 * 注意 `libs` 在 Kotlin DSL 里是**类型化访问器**（只含已声明的库/插件），
 * 不是 `VersionCatalog` 实例，取纯版本条目要走 `VersionCatalogsExtension`。
 *
 * 版本名统一三段（`MAJOR.MINOR.PATCH`）：jpackage 对 DMG/PKG/EXE/MSI
 * 都有格式约束，四段会在配置期直接抛 `Illegal version for 'Dmg'`。
 */
val versionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val desktopVersionCode: Int = versionCatalog.findVersion("appVersionCode").get().requiredVersion.toInt()
val desktopVersionName: String = versionCatalog.findVersion("appVersionName").get().requiredVersion

/**
 * 生成 `DesktopChannel.kt`。
 *
 * 声明成可增量检查（`inputs.property` + `outputs.dir`）：渠道没变就不重写文件，
 * 否则每次编译都会把 `.kt` 的时间戳刷新，`compileKotlinDesktop` 永远不是 up-to-date。
 */
val generateChannelSource = tasks.register("generateChannelSource") {
    val channelName = channel
    val downloadsEnabled = channelName == "pro"
    val versionNameSuffix = if (channelName == "pro") "_Pro" else "_Std"
    val outputDir = layout.buildDirectory.dir("generated/channel")

    inputs.property("channel", channelName)
    inputs.property("versionCode", desktopVersionCode)
    outputs.dir(outputDir)

    doLast {
        val file = outputDir.get().asFile.resolve("DesktopChannel.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            package top.cyixlq.cymusic.desktop

            // 由 Gradle 生成，请勿手改。渠道在编译期写死：同一次 Gradle 调用里跑两个
            // packageMsi 会共用同一份编译产物，运行时切换必然有一个包的常量是错的。
            object DesktopChannel {
                /** 渠道名：`std` / `pro`，与 `-Pchannel` 一致。 */
                const val NAME = "$channelName"

                /** 是否开放下载能力。只有 pro 为 true，Std 包连下载器都不注入。 */
                const val DOWNLOADS_ENABLED = $downloadsEnabled

                /** 与版本清单的 `code` 比较用。发版时需与 app 的 versionCode 同步递增。 */
                const val VERSION_CODE = $desktopVersionCode
                
                const val VERSION_NAME = "$desktopVersionName$versionNameSuffix"
            }
            """.trimIndent() + "\n",
        )
    }
}

// 编译任务在配置后期才创建，同样用 matching + configureEach 延迟绑定。
tasks.matching { it.name == "compileKotlinDesktop" }.configureEach {
    dependsOn(generateChannelSource)
}

/**
 * 桌面端 JVM 参数。**只有 Windows 需要额外设置**，其余平台保持 JVM 默认。
 *
 * ## Windows：`-Dfile.encoding=GBK`
 *
 * JBR 25 在 `file.encoding=UTF-8` 下把 AWT **原生菜单**的字符串转成 Windows ANSI
 * 时会出错，托盘右键菜单全部变成方框。实测 UTF-8 → 方框、GBK → 正常。
 * 详见 `desktop/build.gradle.kts` 里 `compose.desktop.application.jvmArgs` 的注释。
 *
 * ## macOS / Linux：**不要**加 GBK
 *
 * 那边没有这个 AWT 菜单缺陷（Cocoa / GTK 绘制，不走 ANSI 转换），
 * 而强制 GBK 会让文件读写、终端输出、`properties` 解析全部按 GBK 解释，
 * 在非中文环境里直接是乱码。
 *
 * ## 为什么必须同时覆盖三处
 *
 * `jvmArgs` 只在打包产物里生效，`desktopTest` 与 `run` 不走 jpackage。
 * 缺一处就会出现「打包正常、开发时不正常」的漂移。
 *
 * 不能改成在 `main()` 里 `System.setProperty`：`file.encoding` 只在 JVM 启动时
 * 读取一次，运行时修改对已建立的原生转换缓存无效（实测仍然显示方框）。
 */
val hostIsWindows: Boolean =
    System.getProperty("os.name").lowercase().let { it.contains("win") }

val desktopJvmArgs: List<String> =
    if (hostIsWindows) listOf("-Dfile.encoding=GBK") else emptyList()

if (desktopJvmArgs.isNotEmpty()) {
    tasks.matching { it.name == "desktopTest" }.configureEach {
        this as org.gradle.api.tasks.testing.Test
        jvmArgs(desktopJvmArgs)
    }

    // `gradlew :desktop:run` 也是开发时最常用的入口，同样要带上。
    tasks.matching { it.name == "run" }.configureEach {
        this as org.gradle.api.tasks.JavaExec
        jvmArgs(desktopJvmArgs)
    }
}

kotlin {
    jvm("desktop")

    sourceSets {
        val desktopMain = getByName("desktopMain") {
            // 渠道常量（DesktopChannel.kt）由 generateChannelSource 生成，不在版本库里。
            kotlin.srcDir(generateChannelSource.map { it.outputs.files })
            // 把同步产物并入桌面资源，替代手工副本
            resources.srcDir(layout.buildDirectory.dir("generated/pluginAssets"))
            dependencies {
                implementation(project(":shared"))
                // 不用 `compose.desktop.currentOs`：该 DSL 已弃用，且它按构建机 OS 挑一个
                // `desktop-jvm-<os>-<arch>` 产物——1.13.0 起那些产物只是一个转发 POM，
                // 实际内容全在 `desktop-jvm` 里，选平台已经没有意义，只会在别的机器上
                // 解析出不存在/不匹配的坐标。改用聚合坐标，打包时由 Compose 剔除
                // 非目标平台的原生库。
                implementation(libs.compose.desktop)
                // 不用 `compose.material3` / `compose.components.resources`：
                // 这两个 DSL 已废弃，且 material3 会锁在 1.9.0。显式写坐标。
                implementation(libs.compose.multiplatform.material3)
                implementation(libs.compose.multiplatform.components.resources)
                implementation(libs.kotlinx.coroutines.swing)
                // 跨平台播放器抽象，桌面端用它的 MPV 后端。
                implementation(libs.mediamp.all)
                // 窗口点击穿透 / 全局媒体键要直接调 Win32。它原本是 vlcj 的传递依赖，
                // 现在必须显式声明。
                implementation(libs.jna)
                implementation(libs.jna.platform)
                // libmpv 原生运行时：**按平台选择**，不引聚合包。
                // 聚合包 `mediamp-mpv-runtime` 会带上 Linux 的 GPL-3.0 版本，
                // 那会把整个产物变成 GPL——Windows/macOS 包不该受此约束。
                // 构建机是什么平台，就打哪个平台的运行时（jpackage 本来也只能打当前平台）。
                val osName = System.getProperty("os.name").lowercase()
                val osArch = System.getProperty("os.arch").lowercase()
                when {
                    osName.contains("win") -> runtimeOnly(libs.mediamp.mpv.runtime.windows.x64)
                    osName.contains("mac") && (osArch.contains("aarch64") || osArch.contains("arm")) ->
                        runtimeOnly(libs.mediamp.mpv.runtime.macos.arm64)
                    osName.contains("mac") -> runtimeOnly(libs.mediamp.mpv.runtime.macos.x64)
                    // Linux 运行时是 GPL-3.0：只在 Linux 构建时才引入，
                    // 且该产物需按 GPLv3 分发（见 NOTICE）。
                    else -> runtimeOnly(libs.mediamp.mpv.runtime.linux.x64)
                }
                // 本地扫描读 ID3/FLAC 标签与内嵌封面（Android 侧走 MediaMetadataRetriever，
                // 桌面没有等价物）。LGPL-2.1，只在这一处引入。
                implementation(libs.jaudiotagger)
                // 下载直写文件系统：与 Android 共用同一套请求头与 OkHttp 版本
                implementation(libs.okhttp)
                implementation(libs.quickjs.kt)
                // 桌面端的 SQLite 实现。**不要换回 androidx 的 BundledSQLiteDriver**：
                // 它的 sqlite-bundled-jvm 没有 osx_x64 原生库，Intel Mac 上 Room
                // 直接建不出库（本地歌单、导入、扫描会一起失效）。见版本目录里的说明。
                implementation(libs.sqlite.jdbc)
                // 全局播放条要能打开播放页，需要往导航栈里压路由。
                implementation(libs.navigation3.multiplatform.ui)
                // 提示：经 :shared 传递进来（api/implementation 链），不需要重复声明。
                //
                // sonner-desktop 0.3.9 的 POM 里硬写了一个 macOS 专用 Compose 产物
                // （`desktop-jvm-macos-arm64`），会把 `skiko-awt-runtime-macos-arm64`
                // 带进桌面运行时 classpath。**不加 exclude**：Compose 1.13 的打包器会
                // 在 `createDistributable` / `packageMsi` 阶段自动剔除与目标平台不符的
                // 原生二进制（见 Gradle 对 `compose.desktop.currentOs` 的弃用提示：
                // "During packaging, binaries for non-target operating systems are
                // automatically removed"）。手写 exclude 反而会在 macOS 上误删所需产物。
            }
        }
        val desktopTest = getByName("desktopTest") {
            dependencies {
                implementation(libs.junit)
                implementation(libs.kotlinx.coroutines.test)
            }
        }
    }
}

// 减包：`material-icons-extended` 36MB，而它在本项目里**一次都没用过**。
//
// 它不是我们声明的，是 `org.openani.mediamp`（mpv 库）传递进来的——mediamp 的
// api-desktop / mpv-desktop 两个 jar 共 293 个 class，常量池里对
// `androidx/compose/material/icons` 的引用数是 0，声明了却没用。项目所有图标走
// `painterResource(Res.drawable.*)`，`Icons.` 的引用数同样是 0。
//
// exclude 整个模块而不是某个平台变体：common 的 `material-icons-extended` 与
// desktop 的 `material-icons-extended-desktop` 是同一条链上的两个节点，漏一个
// 都还会把 36MB 带回来。
configurations.all {
    exclude(group = "org.jetbrains.compose.material", module = "material-icons-extended")
    exclude(group = "org.jetbrains.compose.material", module = "material-icons-extended-desktop")
}

/**
 * 打包前把 `sqlite-jdbc-*.jar` 里用不上的平台原生库删掉（12.2MB → 约 2MB）。
 *
 * 该 jar 把 23 个平台的原生库全塞在一起，解压后 22MB、打包后 12.2MB，而**每个
 * 安装包只跑在它被打出来的那台架构上**（jpackage 不交叉编译，CI 的 x64 runner
 * 打的就是 x64 包），其余全是死重。
 *
 * 挂在 `createDistributable` 的 `doLast` 上：它在 app 目录生成之后、`package*`
 * 之前执行，三个平台的打包任务都经过这里。判据是「打包机的架构」——宿主架构
 * 就是目标架构，两者永远一致；认不出的平台不裁，宁可多带也不能让包起不来。
 *
 * `os.arch` 的取值随平台漂移：Linux/macOS x64 是 `amd64`（不是 `x86_64`），
 * arm 是 `aarch64`，所以两种写法都要认。
 *
 * **这段逻辑必须内联在 doLast 里**：抽成顶层 `fun` 会让 compose 插件的
 * `application` 扩展静默失效（`packageDmg` / `run` 全部消失，且没有任何编译
 * 错误），根因未查明，先按内联写。
 */
tasks.matching { it.name == "createDistributable" }.configureEach {
    doLast {
        val arch = System.getProperty("os.arch").lowercase()
        val os = System.getProperty("os.name").lowercase()
        val archDir = when {
            arch.contains("aarch64") || arch.contains("arm64") -> "aarch64"
            arch.contains("amd64") || arch.contains("x86_64") -> "x86_64"
            else -> null
        }
        val osDir = when {
            os.contains("mac") -> "Mac"
            os.contains("win") -> "Windows"
            os.contains("linux") -> "Linux"
            else -> null
        }
        if (archDir == null || osDir == null) {
            logger.lifecycle("sqlite-jdbc 不裁剪：认不出当前平台 $os/$arch")
            return@doLast
        }
        val keepPrefix = "org/sqlite/native/$osDir/$archDir/"

        val appRoot = layout.buildDirectory.dir("compose/binaries/main/app").get().asFile
        val targets = appRoot.walkTopDown()
            .filter { it.isFile && it.extension == "jar" && it.name.startsWith("sqlite-jdbc-") }
            .toList()
        if (targets.isEmpty()) {
            logger.warn("sqlite-jdbc 不裁剪：$appRoot 下没找到 sqlite-jdbc-*.jar")
            return@doLast
        }

        targets.forEach { jar ->
            val before = jar.length()
            val tmp = File(jar.parentFile, jar.name + ".trimming")
            var kept = 0
            var dropped = 0
            ZipFile(jar).use { input ->
                ZipOutputStream(tmp.outputStream().buffered()).use { output ->
                    val entries = input.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val name = entry.name
                        if (name.startsWith("org/sqlite/native/") && !name.startsWith(keepPrefix)) {
                            dropped++
                            continue
                        }
                        kept++
                        output.putNextEntry(ZipEntry(name))
                        if (!entry.isDirectory) {
                            input.getInputStream(entry).use { it.copyTo(output) }
                        }
                        output.closeEntry()
                    }
                }
            }
            if (jar.exists() && !jar.delete()) {
                tmp.delete()
                error("无法覆盖 $jar")
            }
            if (!tmp.renameTo(jar)) {
                tmp.copyTo(jar, overwrite = true)
                tmp.delete()
            }
            // Gradle 的 logger 走 SLF4J，只认 `{}` 占位符，`%s` 会被原样打印。
            val mb = { bytes: Long -> "%.1f".format(bytes / 1048576.0) }
            logger.lifecycle(
                "sqlite-jdbc 裁剪 ${jar.name}：${mb(before)}MB → ${mb(jar.length())}MB" +
                    "（保留 $kept 条，丢弃 $dropped 条，" +
                    "只留 ${keepPrefix.removePrefix("org/sqlite/native/")}）",
            )
        }
    }
}

compose.desktop {
    application {
        mainClass = "top.cyixlq.cymusic.desktop.MainKt"

        /**
         * 只有 Windows 需要 `-Dfile.encoding=GBK`（详见上方 `desktopJvmArgs` 的说明）。
         *
         * macOS / Linux 保持 JVM 默认（UTF-8），强制 GBK 会让文件读写与终端输出乱码。
         */
        if (desktopJvmArgs.isNotEmpty()) {
            jvmArgs(*desktopJvmArgs.toTypedArray())
        }

        nativeDistributions {
            // 只声明当前平台能产出的格式：jpackage 打不了别的平台，
            // 声明一堆不兼容的格式只会在构建时报错。
            targetFormats(
                TargetFormat.Msi,
                TargetFormat.Exe,
                TargetFormat.Dmg,
                TargetFormat.Pkg,
                TargetFormat.AppImage,
                TargetFormat.Deb,
            )
            // 应用名与 Android 的 `app_name` 同源。原来写成 "CyMusic-$channelLabel"，
            // 装出来叫 CyMusic-Std——渠道后缀不该出现在用户看到的名字里。
            //
            // 只改 macOS { packageName } 是没用的：那个走 `--mac-package-name`，
            // 实测不改 .app 名；真正决定 .app / 可执行文件名的是 `--name`，
            // 也就是这里的全局 packageName。
            //
            // **Windows 必须是 ASCII 的 `CyMusic`**：WiX 3 的 `light.exe` 用 ANSI API
            // 处理路径，中文塌成 `?`（CI 日志里是 `Cy????-2.1.0.msi`），与磁盘上真实
            // 目录对不上，`exited with 311`。macOS 的 hdiutil、Linux 的 dpkg 都吃
            // UTF-8；`windows { }` DSL 没有覆盖显示名的选项，只能改全局值。
            // 代价是 Windows 上 exe / 安装目录 / 开始菜单叫 CyMusic，与另两端不一致。
            //
            // Std / Pro 同名、不能并存安装。产物区分交给打包脚本，它会把 DMG
            // 改名成 `CyMusic-Std-2.1.0.dmg`。
            packageName = if (hostIsWindows) "CyMusic" else "Cy音乐助手"
            // 三段格式由版本目录保证（见文件顶部的说明）。
            packageVersion = desktopVersionName

            // jlink 是按依赖分析挑模块的，分析不到的必须显式补，否则**打包能过、
            // 装上一启动就崩**。实测两处都漏过：
            //
            // - `jdk.httpserver`：DesktopMediaCache 用 `com.sun.net.httpserver.HttpServer`
            //   做媒体缓存代理 → NoClassDefFoundError。
            // - `java.sql`：`JdbcSQLiteDriver` 直接用 `java.sql.DriverManager` /
            //   `Connection` / `PreparedStatement`，而分析没把它算进去 → 打出来的包
            //   一打开数据库就崩，本地歌单 / 导入 / 扫描全废。
            // - `jdk.unsupported`：Gson 反射实例化 data class（如 `VersionInfo`，没有
            //   无参构造器）靠 `sun.misc.Unsafe.allocateInstance`，而 Unsafe 在这个
            //   模块里 → 缺它时网络请求成功也会炸在解析，检查更新**必失败**
            //   （`Usage of JDK sun.misc.Unsafe is enabled, but it could not be used`）。
            //
            // 加完必须用 `jimage list <app>/Contents/runtime/Contents/Home/lib/modules`
            // 复核一遍，别只看 BUILD SUCCESSFUL。
            modules("jdk.httpserver", "java.sql", "jdk.unsupported")

            linux {
                // deb 包名只允许 `[a-z0-9+.-]`，中文会被 dpkg 直接拒掉，
                // 所以 Linux 单独覆盖成 ASCII。传给 `--linux-package-name`，
                // 只影响 .deb 的包标识，**不影响**显示名——显示名仍来自全局
                // packageName（--name），即 .desktop 里的 Name=Cy音乐助手。
                packageName = "cymusic"
                iconFile = project.file("icons/CyMusic.png")
            }

            windows {
                iconFile = project.file("icons/CyMusic.ico")
            }

            macOS {
                iconFile = project.file("icons/CyMusic.icns")
            }

            // 三平台图标同源：仓库根目录的 ic_launcher_round.webp（768×768，带 alpha），
            // 用 `sips -s format png` 转尺寸后分别拼成 icns（iconutil）/ ico（PNG 条目）/ png。
            // sips 直接 `--out x.png` 会报 "Unsupported output format webp"，必须显式
            // `-s format png`。换图标时三份一起重新生成，别只更一个平台。
        }
    }
}
