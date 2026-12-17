plugins {
    kotlin("jvm")
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":training"))
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("training.cli.MainKt")
    applicationName = "trening"
}

tasks.test {
    // corpus test reads a data folder: ../examples by default, or ./gradlew test -Pcorpus=/path/to/data
    systemProperty("corpus", (findProperty("corpus") as String?) ?: rootProject.projectDir.parentFile.resolve("examples").absolutePath)
}
