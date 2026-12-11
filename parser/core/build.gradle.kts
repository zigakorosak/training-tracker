// Shared parser and analysis. Common code only (no java.*), so the Android app,
// the desktop CLI and a later Kotlin/JS Obsidian plugin can all use it.
plugins { kotlin("multiplatform") }

kotlin {
    jvmToolchain(21)
    jvm()
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
