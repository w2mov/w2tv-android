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
        versionCode = 40
        versionName = "0.40-beta"
        // Chave da YouTube Data API v3: vem do segredo YT_API_KEY do GitHub (vazia = sem API).
        val ytKey = (System.getenv("YT_API_KEY") ?: "").trim()
        buildConfigField("String", "YT_API_KEY", "\"" + ytKey + "\"")
    }

    buildFeatures {
        buildConfig = true
    }

    // Chave fixa de assinatura: todos os builds ficam com a mesma "assinatura" e o Android
    // aceita instalar por cima do app antigo (sem ela, cada build do GitHub sai com uma chave nova).
    signingConfigs {
        create("w2tv") {
            storeFile = file("w2tv-debug.p12")
            storePassword = "w2tv1234"
            keyAlias = "w2tv"
            keyPassword = "w2tv1234"
            storeType = "pkcs12"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("w2tv")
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
