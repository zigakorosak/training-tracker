pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "training"
include(":core", ":cli", ":shared")
// screens and session logic shared by the Android and iPhone apps
project(":shared").projectDir = file("../shared")

// The Android app builds only where an Android SDK is set up (local.properties sdk.dir or ANDROID_HOME),
// so the parser and CLI build anywhere.
val hasAndroidSdk = file("local.properties").let { f -> f.exists() && f.readText().contains("sdk.dir") } ||
    System.getenv("ANDROID_HOME") != null || System.getenv("ANDROID_SDK_ROOT") != null
if (hasAndroidSdk) {
    include(":app")
    project(":app").projectDir = file("../app")
}
