// Screens and session logic shared by the Android app (../app) and the iPhone app (../ios).
// Platform parts (files, settings, timers, notifications) are behind the Platform interface.
plugins {
    kotlin("multiplatform")
    id("com.android.kotlin.multiplatform.library") apply false
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

// The Android target builds only where an Android SDK is set up, so a Mac builds the iPhone app without one.
val hasAndroidSdk = rootProject.file("local.properties").let { f -> f.exists() && f.readText().contains("sdk.dir") } ||
    System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null
if (hasAndroidSdk) apply(plugin = "com.android.kotlin.multiplatform.library")

val composeVersion = "1.13.0"

kotlin {
    jvmToolchain(21)
    if (hasAndroidSdk) {
        (this as ExtensionAware).extensions.configure<com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget>("android") {
            namespace = "training.shared"
            compileSdk { version = release(37) { minorApiLevel = 1 } }
            minSdk = 30
        }
    }
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    compilerOptions {
        // BackHandler and some Material 3 parts are marked experimental in Compose Multiplatform
        optIn.addAll("androidx.compose.ui.ExperimentalComposeUiApi", "androidx.compose.material3.ExperimentalMaterial3Api")
    }
    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api("org.jetbrains.compose.runtime:runtime:$composeVersion")
            api("org.jetbrains.compose.foundation:foundation:$composeVersion")
            api("org.jetbrains.compose.ui:ui:$composeVersion")
            api("org.jetbrains.compose.material3:material3:$composeVersion")
            api("org.jetbrains.compose.material:material-icons-core:1.7.3")
            api("org.jetbrains.compose.ui:ui-backhandler:$composeVersion")
            api("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
            api("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
        }
    }
}
