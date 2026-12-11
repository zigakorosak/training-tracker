// Shared parser and analysis. Common code only (no java.*), so the Android app,
// the desktop CLI and a later Kotlin/JS Obsidian plugin can all use it.
plugins { kotlin("multiplatform") }

kotlin {
    jvmToolchain(21)
    jvm {
        // bytecode the Android app can use as well
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// Multiplatform names its test task allTests; make `./gradlew test` run it too.
tasks.register("test") { dependsOn("allTests") }
