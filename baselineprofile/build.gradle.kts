plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
}

/**
 * Baseline Profile 生成模块。
 *
 * ## 它做什么
 *
 * 在真机/模拟器上跑一段脚本化的用户旅程（冷启动 → 四个页签各切一次并滚一屏），
 * 记录实际执行的代码路径，产出 `baseline-prof.txt` 交给 ART 在**安装时** AOT 编译。
 * 官方数据：冷启动与滚动可提升约 30%。
 *
 * 具体覆盖哪些路径、为什么刻意不点播放，见 `BaselineProfileGenerator` 的 KDoc。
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
 * 也可以用 Android Studio 的 Gradle 面板双击同名 task，或在 Build Variants 里
 * 把本模块切成 `proNonMinifiedRelease` 后点测试类左侧的 ▷。
 *
 * 产物写入 `app/src/<variant>/generated/baselineProfiles/`
 * （如 `app/src/proRelease/generated/baselineProfiles/baseline-prof.txt`），
 * 该文件**纳入版本库**，随后正常打包即可。
 *
 * ## 采集用非混淆变体，但最终 APK 是混淆的——OAT 还能成吗？
 *
 * 能，而且这是官方设计。三件事要分开看：
 *
 * **1. 采集阶段（`nonMinifiedRelease`）**
 *
 * 跑在设备上的是**未混淆**变体，profile 里记的是完整原名，如
 * `Ltop/cyixlq/cymusic/...;->method()V`。为什么不直接采混淆版：
 * R8 会内联、内联后再改名，采样本身就会失真（跑到的方法和源码对应不上，
 * 排查 profile 为什么缺条目会变成猜谜）。所以采集必须用原名。
 *
 * **2. 打包阶段（`release`，`isMinifyEnabled = true`）**
 *
 * AGP 把 profile 和代码**一起喂给 R8**。R8 在混淆/压缩/优化的同时拿到
 * 「原名 → 混淆后名」的映射，并用这张表**逐行重写** profile 的类名与方法名。
 * 因此最终 APK 里的 `assets/dexopt/baseline.prof` 与 dex 名字是一致的——
 * 一致性由 R8 的映射保证，不需要人干预。
 *
 * 构建目录里能看到这一步的痕迹：
 * ```
 * merged_art_profile/proRelease/.../baseline-prof.txt        # R8 之前
 * r8_art_profile/proRelease/expandProReleaseArtProfileWildcards/...   # R8 重写 + 通配符展开之后
 * ```
 * 混淆版与非混淆版最后打出来的 `baseline.prof` 字节数不同，正是重写发生过的证据。
 *
 * **3. 安装阶段（ART）**
 *
 * ART 按「同名字符串」把 profile 条目匹配到当前 dex。名字对不上时**只忽略那一行**：
 * 既不会报错、也不会崩溃，最差结果只是「这部分没被预编译」。所以就算 profile 完全
 * 对不上，也只是没有优化收益，绝不影响安装与运行。
 *
 * ### 唯一可能让 profile 打偏的情况
 *
 * 大幅改动 `app/proguard-rules.pro` 的 `-keep` 规则，或改变 R8 的优化配置，
 * 会让映射关系变化——旧 profile 里有一部分条目可能匹配不到新名字。
 * 同样不会报错，只是收益打折。要彻底对齐就重新生成一次即可。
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
