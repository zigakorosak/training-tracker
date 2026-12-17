// Code both parsers share: dates, diagnostics, the YAML preamble, the body log. Common code only (no java.*),
// so the Android app, the command line tool and the Obsidian plugin (Kotlin/JS) can all use it.
// Never depends on training or nutrition.
plugins { kotlin("multiplatform") }

kotlin {
    jvmToolchain(21)
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    js {
        nodejs()
        useEsModules()
        compilerOptions { target.set("es2015") }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.register("test") { dependsOn("allTests") }
