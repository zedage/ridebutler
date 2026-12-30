plugins {
    id("com.android.application")
    kotlin("plugin.compose")
}

android {
    namespace = "io.github.zedage.ridebutler.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "io.github.zedage.ridebutler"
        minSdk = 29
        targetSdk = 37
        versionCode = 24
        versionName = "0.15.3"
        // Phones, and the emulator for tests
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed by scripts/release.sh, the key is never inside the repository
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // Libraries bring many more. Without this a phone with Spanish and then German would get English instead of German.
    androidResources { localeFilters += listOf("en", "de", "fr", "it") }
    // Without internet Google Play cannot load a language after the phone was changed to it
    bundle { language { enableSplit = false } }
    lint {
        abortOnError = true
        error += listOf("MissingTranslation", "ExtraTranslation", "HardcodedText", "UnusedResources")
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("org.maplibre.gl:android-sdk:13.8.1")
    // Same version as MapLibre uses
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
