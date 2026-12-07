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

kotlin {
    jvm("desktop")

    sourceSets {
        val desktopMain = getByName("desktopMain") {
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

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe)
            packageName = "CyMusic"
            packageVersion = "2.0.0"
        }
    }
}
