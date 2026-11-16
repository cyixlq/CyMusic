import com.android.build.gradle.AppExtension
import com.android.build.gradle.api.ApkVariantOutput
import org.gradle.api.Action
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.ksp)
}

android {
    namespace = "top.cyixlq.cymusic"
    compileSdk {
        version = release(36)
    }

    defaultConfig {
        applicationId = "top.cyixlq.cymusic"
        minSdk = 24
        targetSdk = 36
        versionCode = 20000
        versionName = "2.0.0.0 alpha"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }
    signingConfigs {
        create("release") {
            storeFile = file("../CyMusic.jks")
            storePassword = "123456"
            keyAlias = "cymusicuu"
            keyPassword = "123456"
        }
    }
    buildTypes {
        debug {
            buildConfigField("boolean", "CLOG_ENABLED", "true")
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        release {
            buildConfigField("boolean", "CLOG_ENABLED", "false")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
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

extensions.configure<AppExtension>("android") {
    applicationVariants.all(Action {
        val variant = this
        outputs.all(Action {
            (this as ApkVariantOutput).outputFileName =
                "Cy音乐助手_${variant.versionName}_${variant.buildType.name}.apk"
        })
    })
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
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
    implementation(libs.androidx.media)
    implementation(libs.retrofit2)
    implementation(libs.retrofit2.converter.gson)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.palette)
    implementation(libs.backdrop)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.datasource)
    implementation(libs.androidx.media3.database)
    implementation(libs.quickjs.wrapper.android)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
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
    androidTestImplementation(libs.quickjs.wrapper.android)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

val releasePluginSource = file("src/main/res/raw/lx_music_source_fish.js")

/**
 * release APK 可能出现的位置。
 *
 * - `app/build/outputs/apk/release`：命令行 `assembleRelease` 的输出目录。
 * - `app/release`：Android Studio 的 Build > Generate Signed App Bundle or APK 的输出目录。
 *
 * 两个入口都要校验，否则从 AS 打包时会因为找不到 APK 而把整个构建判为失败
 * （APK 本身其实已经生成成功了）。
 */
val releaseApkDirectories = listOf(
    layout.buildDirectory.dir("outputs/apk/release").get().asFile,
    layout.projectDirectory.dir("release").asFile,
)

val verifyReleasePlugin by tasks.registering {
    doLast {
        val expected = sha256(releasePluginSource.readBytes())
        val apk = releaseApkDirectories
            .flatMap { dir -> dir.listFiles { file: File -> file.extension == "apk" }?.toList().orEmpty() }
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
tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy(verifyReleasePlugin)
}

fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
