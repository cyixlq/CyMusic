import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.jetbrains.compose)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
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
    // `androidLibrary { }` 在 AGP 9 已废弃，改为 `android { }`。
    android {
        namespace = "top.cyixlq.cymusic.shared"
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        minSdk = 26
        // Compose Resources 要在 Android 目标可用，必须显式开启；
        // 默认关闭时生成的 Res 只在 commonMainResourceAccessors，Android 目标解析不到。
        androidResources {
            enable = true
        }
        // `commonTest` 里的测试都是 JVM 单元测试（含 `java.io.File` 读固定样本），
        // 需要在 Android 侧的 host test（JVM，不装设备）里跑。
        // 不开这个开关时 AGP 会警告 `commonTest` 目录存在但 host test 未启用，
        // 那批测试实际上只跑在 desktop 目标上，Android 侧等于没覆盖。
        //
        // **必须 `isReturnDefaultValues = true`**：这批测试不跑 Robolectric
        // （`:shared` 不引它，只为测试引一个 4.x 大依赖不划算），而 OkHttp 在
        // Android 上的平台探测会调 `android.util.Log.isLoggable`。默认行为是
        // 「未 mock 的 android.jar 方法直接抛」，于是 `SourceHttp` 一构造就炸，
        // `SourceEngine` 的 5 条测试全红。改成返回默认值后这些调用退化为 no-op，
        // 正是非 Robolectric host test 想要的效果。
        withHostTest {
            isReturnDefaultValues = true
        }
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

            // Compose Multiplatform。
            // 不用 `compose.runtime` 等 DSL：它们已废弃，且 `compose.material3`
            // 固定在 1.9.0，会与 runtime 1.13.0 跨版本混用。显式写坐标，版本统一在 toml。
            implementation(libs.compose.multiplatform.runtime)
            implementation(libs.compose.multiplatform.foundation)
            implementation(libs.compose.multiplatform.material3)
            implementation(libs.compose.multiplatform.ui)
            // api 而非 implementation：`:app` 与桌面模块要直接引用生成的
            // `Res` / `StringResource` 类型，必须能从 shared 传递看到。
            api(libs.compose.multiplatform.components.resources)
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
            // NavigationSuiteScaffold 单独一个制品：手机底部栏 / 平板侧栏 / 桌面常驻
            implementation(libs.material3.adaptive.navigation.suite)

            // 图片加载：coil3 是 KMP 库，共享 UI 的封面/头像都用它
            implementation(libs.coil)
            implementation(libs.coil.network.okhttp)

            // 液态玻璃：2.x 起提供 jvm（桌面）与 android 变体，迷你播放器的
            // backdrop 效果因此可以放进 commonMain，两端用同一份实现。
            implementation(libs.backdrop)

            // 跨平台取色：kmpalette 是 androidx.palette 的 KMP 移植，
            // 核心 API 接收 Compose 的 ImageBitmap，两端都能用。
            implementation(libs.kmpalette.core)

            // 轻提示：compose-sonner 是 KMP 库，Android 与桌面共用同一份 Toaster。
            // 版本锁在 0.3.9（0.4.0+ 由 Kotlin 2.4.x 编译，与项目 2.3.10 有元数据兼容风险）。
            implementation(libs.sonner)

            // Room 的 KMP 版：实体、DAO、数据库定义都在 commonMain，
            // 各端只负责提供 SQLite 驱动（Android 用系统自带的，桌面用 sqlite-jdbc）。
            // api：各端要自己搭 RoomDatabase.Builder，必须能直接看到 Room 与 driver 类型
            api(libs.androidx.room.runtime)
            // 只要 SQLite 的**接口**，不要 bundled 实现——两端各自有驱动，
            // bundled 只会多带 3.6MB（而且缺 osx_x64，Intel Mac 上跑不起来）。
            api(libs.androidx.sqlite.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            // 迁入的测试沿用 JUnit4 写法；Android 与 desktop 的 JVM target 都支持。
            implementation(libs.junit)
        }
        // 桌面端截图测试：走真实 Compose Desktop（Skiko）渲染，
        // 与 app 侧 Robolectric 模拟 Android 尺寸是两条不同的渲染路径，
        // 两者都测才算覆盖了 CMP 的两个平台。
        //
        // `desktopTest` 之前不存在（测试都写在 commonTest），这里首次创建，
        // 所以必须用 getByName 而不是 `val desktopTest by ...`。
        getByName("desktopTest").dependencies {
            implementation(libs.roborazzi.compose.desktop)
            // 与 :desktop 同理，不用已弃用的 `compose.desktop.currentOs`。
            implementation(libs.compose.desktop)
            implementation(libs.compose.multiplatform.ui.test.junit4)
        }
    }
}

/**
 * Room 的 KSP 处理器。
 *
 * KMP 项目里 KSP 以「目标组 + 源集名」命名配置：
 * - `kspCommonMainMetadata` 让处理器扫到 commonMain 里的 @Entity / @Dao；
 * - 每个编译目标还要再挂一次 `ksp<Target>`，产物才会进入对应的编译单元。
 *
 * schema 输出目录与 Android 侧共用同一个 `app/schemas`，保证两端看到的是同一份
 * 表结构快照——迁移测试依赖它。
 */
dependencies {
    add("kspCommonMainMetadata", libs.androidx.room.compiler)
    add("kspAndroid", libs.androidx.room.compiler)
    add("kspDesktop", libs.androidx.room.compiler)
}

ksp {
    arg("room.schemaLocation", "${rootProject.projectDir}/app/schemas")
}

/**
 * Compose Resources 的生成类配置。
 *
 * 默认 `Res` 是 `internal`，`internal` 跨模块不可见——所以 `:app` 读不到
 * `Res.string.xxx`，历史上才被迫在两边各手写一份 250+ 条的 key→资源 映射表。
 *
 * 这里把它放开为 public 并指定固定包名，`:app` 就能像官方示例那样
 * 直接 `stringResource(Res.string.tab_playlists)`，IDE 也能跳转到定义。
 */
compose.resources {
    publicResClass = true
    packageOfResClass = "top.cyixlq.cymusic.resources"
    generateResClass = auto
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
