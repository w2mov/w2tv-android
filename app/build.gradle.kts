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
        versionCode = 18
        versionName = "0.18-beta"
        // Chave da YouTube Data API v3: vem do segredo YT_API_KEY do GitHub (vazia = sem API).
        val ytKey = (System.getenv("YT_API_KEY") ?: "").trim()
        buildConfigField("String", "YT_API_KEY", "\"" + ytKey + "\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
