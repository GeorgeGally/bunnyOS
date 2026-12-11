plugins {
    id("com.android.application")
}

// The bunnyOS clock as a Watch Face Format face: resources only, no code.
// Layers in res/drawable-nodpi are exported from the app's ClockDial; see tools/export-watchface-assets.sh.
android {
    namespace = "com.bunnyos.watchface"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.bunnyos.watchface"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}
