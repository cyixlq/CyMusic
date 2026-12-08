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

/** 渠道名的展示写法，用于产物名与安装包名：`std` → `Std`。 */
val channelLabel: String = if (channel == "std") "Std" else "Pro"

/**
 * 生成 `DesktopChannel.kt`。
 *
 * 声明成可增量检查（`inputs.property` + `outputs.dir`）：渠道没变就不重写文件，
 * 否则每次编译都会把 `.kt` 的时间戳刷新，`compileKotlinDesktop` 永远不是 up-to-date。
 */
val generateChannelSource = tasks.register("generateChannelSource") {
    val channelName = channel
    val downloadsEnabled = channelName == "pro"
    val outputDir = layout.buildDirectory.dir("generated/channel")

    inputs.property("channel", channelName)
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

/**
 * 只把**当前平台**的 libVLC 资源打进 jar。
 *
 * ## 为什么按平台过滤
 *
 * jpackage 只能打当前平台的包（Windows 打不出 DMG），所以产物里放别的平台的
 * 原生库纯属浪费：三份加起来 100MB+，而其中两份永远用不到。
 * 更糟的是 `libvlc.dylib` 与 `libvlc.so` 同时存在时，loader 的搜索可能选中错的。
 *
 * ## 资源布局约定
 *
 * `desktop/src/desktopMain/resources/vlc/` 是**已经准备好的当前平台运行时**，
 * 由 `scripts/fetch-vlc.ps1`（Windows）或 `scripts/fetch-vlc.sh`（macOS/Linux）
 * 生成。这里只做校验，不做提取——提取需要平台专有工具（`hdiutil` / `dpkg-deb`），
 * 放在构建脚本里跑不通跨平台。
 *
 * 校验的意义：漏跑脚本时立刻失败，而不是打出一个「装上去没声音」的包。
 */
val vlcResourceDir = layout.projectDirectory.dir("src/desktopMain/resources/vlc")

/** 当前平台应有的核心库文件名。 */
val expectedVlcCore: List<String> = when {
    System.getProperty("os.name").lowercase().contains("win") ->
        listOf("libvlc.dll", "libvlccore.dll")

    System.getProperty("os.name").lowercase().let { it.contains("mac") || it.contains("darwin") } ->
        listOf("libvlc.dylib", "libvlccore.dylib")

    else -> listOf("libvlc.so.5", "libvlccore.so.9")
}

val verifyVlcRuntime = tasks.register("verifyVlcRuntime") {
    group = "verification"
    description = "校验随包 libVLC 运行时是否与当前平台匹配"

    val dir = vlcResourceDir.asFile
    val expected = expectedVlcCore
    inputs.files(vlcResourceDir)

    doLast {
        val missing = expected.filter { !File(dir, it).isFile }
        if (missing.isNotEmpty()) {
            throw GradleException(
                buildString {
                    appendLine("随包 libVLC 缺少当前平台的核心库：${missing.joinToString()}")
                    appendLine("目录：${dir.absolutePath}")
                    appendLine("请先运行对应平台的资源准备脚本：")
                    appendLine("  Windows : pwsh scripts/fetch-vlc.ps1")
                    appendLine("  macOS   : sh scripts/fetch-vlc.sh")
                    appendLine("  Linux   : sh scripts/fetch-vlc.sh")
                },
            )
        }
        val listed = System.getProperty("os.name").lowercase().contains("win")
        // plugins.list 是解压清单；没有它运行时解不出插件，等于没有编解码器。
        if (!File(dir, "plugins.list").isFile) {
            throw GradleException("随包 libVLC 缺少 plugins.list（$dir）。请重新运行资源准备脚本。")
        }
        logger.lifecycle(
            "libVLC 运行时校验通过：" + expected.joinToString() +
                if (listed) "" else "",
        )
    }
}

// 打包/运行时校验：任何「要用 libVLC」的入口都先过这道关。
tasks.matching {
    it.name == "desktopProcessResources" ||
        it.name == "createDistributable" ||
        it.name == "run"
}.configureEach {
    dependsOn(verifyVlcRuntime)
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
                implementation(compose.desktop.currentOs)
                // 不用 `compose.material3` / `compose.components.resources`：
                // 这两个 DSL 已废弃，且 material3 会锁在 1.9.0。显式写坐标。
                implementation(libs.compose.multiplatform.material3)
                implementation(libs.compose.multiplatform.components.resources)
                implementation(libs.kotlinx.coroutines.swing)
                // 跨平台播放器抽象：Android 用 ExoPlayer 后端，桌面用 MPV 后端。
                // 取代了原先自己封装的 vlcj + 随包 libVLC（那套要处理 dmg 软链、@rpath、
                // .so 依赖闭包等平台差异，维护成本高）。
                implementation(libs.mediamp.all)
                // 窗口点击穿透 / 全局媒体键要直接调 Win32。原本随 vlcj 传递引入，
                // 删掉 vlcj 后必须显式声明（否则 ClickThrough / MediaKeyHandler 编不过）。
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
            // 渠道后缀进包名：两个包能并存在同一台机器上区分「我装的是哪一档」
            // （与 Android 的 versionName 后缀 "_Std"/"_Pro" 呼应）。
            packageName = "CyMusic-$channelLabel"
            packageVersion = "2.0.0"
        }
    }
}
