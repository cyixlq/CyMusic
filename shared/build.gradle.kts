import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.compose)
}

/**
 * 三端共享层：数据 + UI。
 *
 * 版本基线（三者必须同时满足，否则 DAG 校验会报 `requires compileSdk 37.1`）：
 * - AGP >= 9.5（9.0 的上限是 compileSdk 36）
 * - Gradle >= 9.6（AGP 9.5 的最低要求）
 * - compileSdk = 37.2（Compose 1.13 要求 37.1；37.2 是 AGP 9.5 推荐上限）
 *
 * Android 目标由 JetBrains Compose 插件自动切回 AndroidX 实现，
 * 因此 Android 侧不会重复打包 JetBrains 的 Compose 运行时。
 */
kotlin {
    androidLibrary {
        namespace = "top.cyixlq.cymusic.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    jvm("desktop") {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.core)
            implementation(libs.okhttp)
            api(libs.gson)
            api(libs.org.json)
            // 音源插件运行时：自带 Windows/macOS/Linux/Android 原生库
            api(libs.quickjs.kt)

            // Compose Multiplatform
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            // @Preview 注解：共享 widget 的预览函数写在 commonMain，需要这个轻量注解包
            implementation(libs.compose.multiplatform.ui.tooling.preview)

            // Navigation 3 与 ViewModel 的多平台实现
            implementation(libs.navigation3.multiplatform.ui)
            implementation(libs.lifecycle.multiplatform.viewmodel.compose)
            implementation(libs.lifecycle.multiplatform.runtime.compose)
            implementation(libs.lifecycle.multiplatform.viewmodel.navigation3)

            // Material3 Adaptive：SceneStrategy 多窗格 + NavigationSuiteScaffold
            implementation(libs.adaptive.navigation3)
            implementation(libs.adaptive.layout)

            // 图片加载：coil3 是 KMP 库，共享 UI 的封面/头像都用它
            implementation(libs.coil)
            implementation(libs.coil.network.okhttp)

            // 液态玻璃：2.x 起提供 jvm（桌面）与 android 变体，迷你播放器的
            // backdrop 效果因此可以放进 commonMain，两端用同一份实现。
            implementation(libs.backdrop)

            // 跨平台取色：kmpalette 是 androidx.palette 的 KMP 移植，
            // 核心 API 接收 Compose 的 ImageBitmap，两端都能用。
            implementation(libs.kmpalette.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            // 迁入的测试沿用 JUnit4 写法；Android 与 desktop 的 JVM target 都支持。
            implementation(libs.junit)
        }
    }
}

