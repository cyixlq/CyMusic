import com.android.build.api.variant.impl.VariantOutputImpl
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile
import org.gradle.api.artifacts.VersionCatalogsExtension

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.ksp)
    // Baseline Profile：让 ART 在安装时 AOT 编译启动与关键交互路径。
    alias(libs.plugins.androidx.baselineprofile)
}

/**
 * 版本号从版本目录读取（`gradle/libs.versions.toml` 的 `appVersionName` / `appVersionCode`）。
 *
 * 两端（app 与 desktop）必须用同一份，否则检查更新时对「有更新」的判断会不一致。
 * 用版本目录而不是各自写死：`libs.versions.toml` 已经是本项目版本的单一来源。
 *
 * 注意 `libs` 在 Kotlin DSL 里是**类型化访问器**（只含你声明过的库/插件），
 * 不是 `VersionCatalog` 实例，所以取不到纯版本条目——要走
 * `VersionCatalogsExtension.named("libs")`。
 *
 * 三段格式是硬约束——jpackage 打包只接受 `MAJOR.MINOR.PATCH`，
 * 四段会在配置期直接抛 `Illegal version for 'Dmg'`。
 */
val versionCatalog = extensions.getByType<VersionCatalogsExtension>().named("libs")
val appVersionCode: Int = versionCatalog.findVersion("appVersionCode").get().requiredVersion.toInt()
val appVersionName: String = versionCatalog.findVersion("appVersionName").get().requiredVersion

/**
 * 签名配置从仓库根目录的 `signing.properties` 读取，该文件**不入库**（见 `.gitignore`）。
 *
 * 密钥路径、密码、别名一律不写进构建脚本——仓库历史上曾把它们明文提交，现已移出版本控制。
 * `storeFile` 相对仓库根目录。文件缺失或字段不全时**不配置签名**：测试与日常开发照常进行，
 * 只有出正式包时才需要在本地补齐该文件与密钥。
 */
val signingPropertiesFile = rootProject.file("signing.properties")
val signingProperties = Properties().apply {
    if (signingPropertiesFile.exists()) {
        signingPropertiesFile.inputStream().use { load(it) }
    }
}
val signingPropertyKeys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
val missingSigningKeys = signingPropertyKeys.filter { signingProperties.getProperty(it).isNullOrBlank() }
val hasSigningConfig = signingPropertiesFile.exists() && missingSigningKeys.isEmpty()
if (!hasSigningConfig) {
    logger.warn(
        if (signingPropertiesFile.exists()) {
            "signing.properties 缺少字段：${missingSigningKeys.joinToString()}，本次构建不签名。"
        } else {
            "未找到 signing.properties，本次构建不签名。" +
                "打正式包请按 AGENTS.md「签名」一节在仓库根目录补齐该文件与密钥。"
        }
    )
}

android {
    namespace = "top.cyixlq.cymusic"
    compileSdk {
        // Compose 1.13 的 AAR 元数据要求 minCompileSdk=37.1。
        // 37.2 同时是 AGP 9.5 的 MAX_RECOMMENDED_COMPILE_SDK_VERSION，取它可避免升级警告。
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "top.cyixlq.cymusic"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            //noinspection ChromeOsAbiSupport
            abiFilters += "arm64-v8a"
        }
    }
    /**
     * 渠道（Std / Pro）。
     *
     * 两个渠道共用同一 applicationId，互相覆盖安装、数据共享——它们是同一应用的两种能力档位，
     * 不是两个独立应用。差异只有一个：Std 关闭下载能力（下载、批量下载、下载列表等入口隐藏），
     * 由 `BuildConfig.DOWNLOADS_ENABLED` 驱动，业务侧统一读 [ChannelConfig]。
     */
    flavorDimensions += "channel"
    productFlavors {
        create("std") {
            dimension = "channel"
            // 版本名带上渠道，界面（我的 / 关于）直接显示，便于用户区分装的是哪一档。
            versionNameSuffix = "_Std"
            buildConfigField("boolean", "DOWNLOADS_ENABLED", "false")
        }
        create("pro") {
            dimension = "channel"
            versionNameSuffix = "_Pro"
            buildConfigField("boolean", "DOWNLOADS_ENABLED", "true")
        }
    }
    signingConfigs {
        if (hasSigningConfig) {
            create("release") {
                storeFile = rootProject.file(signingProperties.getProperty("storeFile"))
                storePassword = signingProperties.getProperty("storePassword")
                keyAlias = signingProperties.getProperty("keyAlias")
                keyPassword = signingProperties.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        debug {
            isMinifyEnabled = false
            if (hasSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasSigningConfig) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

/**
 * 截图基线纳入版本控制（M13）。
 *
 * 录制：`.\gradlew.bat recordRoborazziDebug`；校验：`verifyRoborazziDebug`（不覆盖基线）。
 * 基线存放在 `app/src/test/screenshots/`，随代码提交。
 */
roborazzi {
    outputDir = file("src/test/screenshots")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

/**
 * APK 文件名：`Cy音乐助手_{versionName}_{buildType}.apk`。
 *
 * 用 `androidComponents.onVariants`（AGP 9 的新 API）。旧的
 * `applicationVariants.all { outputs.all { ... } }` 已被标记 obsolete，
 * 且在没有 `android.newDsl=false` 时 `AppExtension` 强转会直接抛 ClassCastException。
 *
 * versionName 本身已含渠道后缀（如 "2.0.0.0_Std"），文件名不再重复拼 flavor。
 */
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val impl = output as? VariantOutputImpl ?: return@forEach
            // versionName 在 variant 级不暴露，要从 output 上取（Property，可能未设置）。
            val versionName = output.versionName.orNull ?: return@forEach
            impl.outputFileName.set("Cy音乐助手_${versionName}_${variant.buildType}.apk")
        }
    }
}

dependencies {
    // Baseline Profile 生成模块（instrumented test，产物写入本模块的
    // src/<variant>/generated/baselineProfiles/）。
    baselineProfile(project(":baselineprofile"))
    // 让 `androidx.profileinstaller` 在 API 24–27 上也能装 profile
    // （API 28+ 由 Play / 系统在安装时处理）。
    implementation(libs.androidx.profileinstaller)
    implementation(project(":shared"))
    implementation(libs.androidx.core.ktx)
    // lifecycle-runtime-ktx 已移除：app 侧 0 引用。collectAsStateWithLifecycle
    // 来自 shared 传递的 lifecycle-runtime-compose，不需要这个。
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    // DownloadWorker 直接用 OkHttp；此前靠 coil-network-okhttp 传递提供，属隐式依赖，显式声明。
    implementation(libs.okhttp)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.database)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    testImplementation(libs.junit)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

val releasePluginSource = file("src/main/res/raw/lx_music_source_fish.js")

/**
 * release APK 可能出现的位置。
 *
 * - `app/build/outputs/apk/{std,pro}Release`：命令行 `assembleStdRelease` / `assembleProRelease`
 *   的输出目录（渠道化后每个 flavor 一个子目录）。
 * - `app/release`：Android Studio 的 Build > Generate Signed App Bundle or APK 的输出目录。
 *
 * 两个入口都要校验，否则从 AS 打包时会因为找不到 APK 而把整个构建判为失败
 * （APK 本身其实已经生成成功了）。
 */
val releaseApkDirectories = listOf(
    layout.buildDirectory.dir("outputs/apk").get().asFile,
    layout.projectDirectory.dir("release").asFile,
)

val verifyReleasePlugin = tasks.register("verifyReleasePlugin") {
    description = "verify js plugin source"
    doLast {
        val expected = sha256(releasePluginSource.readBytes())
        val apk = releaseApkDirectories
            .flatMap { dir ->
                // outputs/apk 下按 flavor 分子目录；用 walkTopDown 覆盖 stdRelease / proRelease。
                dir.walkTopDown()
                    .filter { it.isFile && it.extension == "apk" && it.parentFile.name.contains("Release", ignoreCase = true) }
                    .toList()
            }
            .maxByOrNull { it.lastModified() }
            ?: throw GradleException("未找到 release APK：${releaseApkDirectories.joinToString()}")
        val packaged = ZipFile(apk).use { zip ->
            zip.entries().toList()
                .filter { !it.isDirectory && it.name.startsWith("res/") }
                .any { entry -> sha256(zip.getInputStream(entry).use { it.readBytes() }) == expected }
        }
        if (!packaged) {
            throw GradleException(
                "release APK 缺少插件资源 lx_music_source_fish.js（字节需与源文件一致）。" +
                    "请检查 app/src/main/res/raw/keep.xml（技术方案 5.8）。"
            )
        }
    }
}

// 只在产出 APK 的任务之后校验；打 AAB（bundleRelease）时没有 APK，不应触发。
tasks.matching { it.name == "assembleStdRelease" || it.name == "assembleProRelease" }.configureEach {
    finalizedBy(verifyReleasePlugin)
}

fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
