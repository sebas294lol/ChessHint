plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.chavix.chesshint"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.chavix.chesshint"
        minSdk = 26
        targetSdk = 34
        versionCode = 8
        versionName = "0.8"
        ndk { abiFilters += "arm64-v8a" }
    }

    // Fixed debug key (committed on purpose, personal app): every CI build is signed alike, so updates install over
    // the previous version instead of needing an uninstall.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    // libstockfish.so is an executable, not a JNI library: it must be extracted to nativeLibraryDir.
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
