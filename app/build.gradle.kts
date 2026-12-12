plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.w2tv.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "br.com.w2tv.app"
        minSdk = 23
        targetSdk = 35
        versionCode = 4
        versionName = "0.4-beta"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
