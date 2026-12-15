plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.spotlock.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.spotlock.app"
        minSdk = 26
        targetSdk = 35
        // CI sets SPOTLOCK_VERSION_CODE to the workflow run number, so every
        // new APK has a higher version and installs over the old app.
        // A local build without the variable stays on 2.
        versionCode = (System.getenv("SPOTLOCK_VERSION_CODE") ?: "2").toIntOrNull()?.coerceAtLeast(2) ?: 2
        versionName = "1.1.1"
    }

    // One fixed key for every build, so a new APK installs over the old one.
    // The key is in the repository on purpose: this app is not on a store.
    signingConfigs {
        create("fixed") {
            storeFile = file("../signing/spotlock.jks")
            storePassword = "spotlock"
            keyAlias = "spotlock"
            keyPassword = "spotlock"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("fixed")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }

    buildFeatures {
        compose = true
    }

    // Mock location is the whole point of this app, so the release lint check
    // that forbids it must not stop the build.
    lint {
        disable += "MockLocation"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
