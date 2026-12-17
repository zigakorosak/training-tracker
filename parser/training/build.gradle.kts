// The training parser and analysis (programs, logs, progression, volume), on top of :common.
// Common code only (no java.*), so the Android app, the desktop CLI and the Obsidian plugin can all use it.
plugins { kotlin("multiplatform") }

kotlin {
    jvmToolchain(21)
    jvm {
        // bytecode the Android app can use as well
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    // JavaScript for the Obsidian plugin (../../obsidian): an ES module library with an exported API in jsMain.
    js {
        outputModuleName = "training-core"
        nodejs()
        binaries.library()
        useEsModules()
        generateTypeScriptDefinitions()
        compilerOptions { target.set("es2015") }
    }
    sourceSets {
        commonMain.dependencies { api(project(":common")) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

// Multiplatform names its test task allTests; make `./gradlew test` run it too.
tasks.register("test") { dependsOn("allTests") }
