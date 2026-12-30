plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// A companion app with no screen. Android lets only apps built for Android 9 or older switch Wi-Fi and
// Bluetooth and save a Wi-Fi network; bunnyOS itself targets a newer Android, so it asks this one to.
android {
    namespace = "com.bunnyos.helper"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bunnyos.helper"
        minSdk = 30
        //noinspection ExpiredTargetSdkVersion
        targetSdk = 28
        versionCode = 1
        versionName = "0.1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint { disable += "ExpiredTargetSdkVersion" }

    buildTypes {
        // signed like the app: the helper answers only a caller with its own signature
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}
