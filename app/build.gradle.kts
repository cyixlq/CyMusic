import com.android.build.api.artifact.SingleArtifact
import org.gradle.api.tasks.Copy

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.jetbrains.kotlin.serialization)
    alias(libs.plugins.roborazzi)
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
        versionCode = 11000
        versionName = "1.1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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

androidComponents {
    onVariants { variant ->
        val variantSuffix = variant.name.replaceFirstChar { it.uppercase() }
        val apkFileName =
            "Cy音乐助手_${variant.outputs.first().versionName.get()}_${variant.buildType}.apk"
        val copyNamedApk = tasks.register<Copy>("copy${variantSuffix}NamedApk") {
            from(variant.artifacts.get(SingleArtifact.APK)) {
                include("*.apk")
                rename { apkFileName }
            }
            into(layout.buildDirectory.dir("outputs/named-apk/${variant.name}"))
        }
        tasks.matching { it.name == "assemble$variantSuffix" }.configureEach {
            finalizedBy(copyNamedApk)
        }
    }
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
    testImplementation(libs.junit)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}