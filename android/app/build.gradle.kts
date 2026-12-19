plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ro.audiotransfer"
    compileSdk = 35

    defaultConfig {
        applicationId = "ro.audiotransfer"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // semnat cu cheia de debug, ca APK-ul din CI să se poată instala direct
            signingConfig = signingConfigs.getByName("debug")
        }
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
    // Opus în Java pur (fără NDK)
    implementation("io.github.jaredmdobson:concentus:1.0.2")
}
