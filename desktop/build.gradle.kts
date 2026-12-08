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
 * 桌面端 JVM 的默认字符集必须是 GBK（中文 Windows 的 ANSI 代码页）。
 *
 * 具体原因见 `compose.desktop.application.jvmArgs` 处的注释：JBR 25 在
 * `file.encoding=UTF-8` 下把 AWT **原生菜单**的字符串转成 Windows ANSI 时会出错，
 * 托盘右键菜单全部变成方框。实测 UTF-8 → 方框、GBK → 正常。
 *
 * 这必须同时作用于两处，缺一处就会出现「打包正常、开发时不正常」或反过来的漂移：
 *
 * 1. **打包产物**：`compose.desktop.application.jvmArgs` 写进 jpackage 的 `--java-options`；
 * 2. **测试与 `gradlew run`**：这两个不走 jpackage，需要单独给 JVM 参数。
 *
 * 不能改成在 `main()` 里 `System.setProperty`：`file.encoding` 只在 JVM 启动时
 * 读取一次，运行时修改对已建立的原生转换缓存无效（实测仍然显示方框）。
 */
val desktopJvmArgs = listOf("-Dfile.encoding=GBK")

tasks.matching { it.name == "desktopTest" }.configureEach {
    this as org.gradle.api.tasks.testing.Test
    jvmArgs(desktopJvmArgs)
}

// `gradlew :desktop:run` 也是开发时最常用的入口，同样要带上。
tasks.matching { it.name == "run" }.configureEach {
    this as org.gradle.api.tasks.JavaExec
    jvmArgs(desktopJvmArgs)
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
                implementation(libs.vlcj)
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
         * 默认编码跟随 Windows 的 ANSI 代码页（中文系统上是 GBK），**不要**改成 UTF-8。
         *
         * 这不是编码洁癖的问题，而是一个具体的渲染 bug：JBR 25 在
         * `file.encoding=UTF-8` 下把 AWT **原生菜单**的字符串转成 Windows ANSI 时
         * 会出错，菜单文字全部变成方框。同一份中文实测：
         *
         * | `file.encoding` | 托盘菜单文字 |
         * |---|---|
         * | UTF-8 | 方框 ❌ |
         * | **GBK** | 正常 ✅ |
         *
         * 字体本身没问题（系统菜单字体就是 `Microsoft YaHei UI`，`canDisplay` 为真，
         * java2d 也能正常画），`sun.jnu.encoding` 单独设成 GBK 同样无效——
         * 只有 `file.encoding` 影响 AWT 的那条转换路径。
         *
         * 显式写 `-Dfile.encoding=GBK` 而不是「什么都不设」：打包产物的默认值
         * 取决于构建机/运行时，写死才能保证在任何机器上都是同一个行为。
         * 项目里没有代码依赖默认字符集：文件读写要么显式 UTF-8，要么走
         * `Properties`（它按 ISO-8859-1 规范处理，与 `file.encoding` 无关）。
         */
        jvmArgs(*desktopJvmArgs.toTypedArray())

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe)
            // 渠道后缀进包名：两个包能并存在同一台机器上区分「我装的是哪一档」
            // （与 Android 的 versionName 后缀 "_Std"/"_Pro" 呼应）。
            packageName = "CyMusic-$channelLabel"
            packageVersion = "2.0.0"
        }
    }
}
