plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "info.vsecurity.carlauncher"
    compileSdk = 36

    defaultConfig {
        applicationId = "info.vsecurity.carlauncher"
        minSdk = 28
        targetSdk = 31
        versionCode = 22
        versionName = "0.6.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Sideloaded only. Updates install over the old version only while this key
            // (~/.android/debug.keystore) stays the same, so keep a backup of it.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources {
        noCompress += "map" // The map is read in place, not unpacked (see MapData).
    }
    lint {
        // Never goes to the Play Store; the target matches the head unit's Android 12.
        disable += "ExpiredTargetSdkVersion"
    }
}

dependencies {
    testImplementation(libs.junit)
}
