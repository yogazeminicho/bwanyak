plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.bwanyak"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.bwanyak"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "0.7.0"
    }

    // Kunci tanda tangan TETAP (dari GitHub Secrets) supaya setiap versi baru bisa menimpa yang lama
    // tanpa uninstall, jadi login/tautan akun tidak hilang. Tanpa secrets (build lokal) pakai debug key.
    val ksFile = System.getenv("KEYSTORE_FILE")
    val hasReleaseKey = ksFile != null && file(ksFile).exists()
    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(ksFile!!)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
}
