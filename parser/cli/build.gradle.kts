plugins {
    kotlin("jvm")
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":core"))
    testImplementation(kotlin("test"))
}

application {
    mainClass.set("training.cli.MainKt")
    applicationName = "trening"
}

tasks.test {
    // corpus test reads the example data folder
    systemProperty("corpus", rootProject.projectDir.parentFile.resolve("examples").absolutePath)
}
