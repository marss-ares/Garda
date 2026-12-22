import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    // nu publicăm în Google Play: targetSdk 28 e ales intenționat (vezi defaultConfig)
    lint { disable += "ExpiredTargetSdkVersion" }

    namespace = "ro.garda"
    compileSdk = 35

    defaultConfig {
        applicationId = "ro.garda"
        minSdk = 26
        // 28 intenționat: doar așa Android mai lasă o aplicație să oprească/pornească direct
        // Wi-Fi-ul (≤28) și Bluetooth-ul (≤32) dintr-o atingere. Aplicația merge pe Android 8–15.
        targetSdk = 28
        // Fiecare build din GitHub Actions primește un număr mai mare -> se instalează ca update
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = build
        versionName = "0.1.$build"
    }

    // Aceeași cheie la fiecare build: update-urile se instalează peste aplicația existentă.
    // Cheia e în android/keystore/ (repo privat!). NU o pierde și NU face repo-ul public cu ea înăuntru.
    val signing = rootProject.file("keystore/signing.properties")
    signingConfigs {
        create("release") {
            val p = Properties().apply { signing.inputStream().use { load(it) } }
            storeFile = rootProject.file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    // Opus în Java pur (fără NDK)
    implementation("io.github.jaredmdobson:concentus:1.0.2")

    // teste: widget-ul se încarcă la fel ca în launcher (Robolectric rulează codul Android real)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
