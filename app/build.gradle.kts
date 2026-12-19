// Android app: reads and writes the data folder (logs/, programs/, body/) the same way the CLI does.
plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

android {
    namespace = "training.app"
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "training.app"
        minSdk = 30
        targetSdk = 37
        // bump both for every release (scripts/release-app.sh reads versionName)
        versionCode = 24
        versionName = "0.13.1"
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Release signing: the key stays outside the repo. Set trainingStoreFile and trainingStorePassword
    // in ~/.gradle/gradle.properties (see scripts/release-app.sh); without them only debug builds work.
    val storeFile = providers.gradleProperty("trainingStoreFile").orNull
    val storePassword = providers.gradleProperty("trainingStorePassword").orNull
    if (storeFile != null && storePassword != null) {
        signingConfigs.create("release") {
            this.storeFile = file(storeFile)
            this.storePassword = storePassword
            keyAlias = "training"
            keyPassword = storePassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":shared"))
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.core:core-ktx:1.18.0")
}
