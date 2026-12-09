plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

/**
 * Baseline Profile 生成模块。
 *
 * ## 它做什么
 *
 * 在真机/模拟器上跑一段脚本化的用户旅程（冷启动 → 切页签 → 滚动列表 → 打开播放页），
 * 记录实际执行的代码路径，产出 `baseline-prof.txt` 交给 ART 在**安装时** AOT 编译。
 * 官方数据：冷启动与滚动可提升约 30%。
 *
 * ## 为什么单独一个模块
 *
 * `BaselineProfileRule` 是 instrumented test，需要一个独立的应用 id 与
 * `targetProjectPath` 指向被测应用——不能放进 `:app` 自己的 androidTest
 * （与 `:app` 自身进程冲突）。
 *
 * ## 怎么用
 *
 * ```
 * ./gradlew :app:generateProReleaseBaselineProfile    # 需要连接设备（API 33+ 或 root）
 * ```
 *
 * 产物写入 `app/src/proRelease/generated/baselineProfiles/`，随后正常打包即可。
 */
android {
    namespace = "top.cyixlq.cymusic.baselineprofile"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    defaultConfig {
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    // 指向被测应用。插件据此把 app 的 release 变体挂进来。
    targetProjectPath = ":app"
    /**
     * 必须与 `:app` 的 flavor 维度一致，否则 Gradle 无法在被测应用的多个变体间选择：
     *
     * ```
     * Cannot choose between proNonMinifiedReleaseRuntimeElements
     *                        and stdNonMinifiedReleaseRuntimeElements
     * ```
     *
     * 生成本模块的每个 flavor 变体，就能与 app 的同名变体一一配对。
     * 两个渠道的 profile 内容一致（差异只在是否注入下载器），各生成一份即可。
     */
    flavorDimensions += "channel"
    productFlavors {
        create("std") { dimension = "channel" }
        create("pro") { dimension = "channel" }
    }
}

dependencies {
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.benchmark.macro.junit4)
}

/**
 * Baseline Profile 插件配置。
 *
 * `useConnectedDevices = true`（默认）：用连着的真机/模拟器跑。
 * 设备须为 **API 33+** 或已 root——生成 profile 需要能关闭 ART 的
 * `force-compile` 限制（官方文档明确要求）。
 */
baselineProfile {
    useConnectedDevices = true
}
