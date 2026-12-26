plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.w2tv.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "br.com.w2tv.app"
        minSdk = 23
        targetSdk = 36
        versionCode = 88
        versionName = "0.88-beta"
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
        // Chave PRIVADA da Play Store: vem dos segredos do GitHub (nunca fica no repositório).
        val relFile = System.getenv("RELEASE_KEYSTORE_FILE") ?: ""
        if (relFile.isNotEmpty() && file(relFile).exists()) {
            create("release") {
                storeFile = file(relFile)
                storePassword = System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
                storeType = "pkcs12"
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("w2tv")
        }
        // versão oficial (Play Store): menor e mais rápida
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfigs.findByName("release")?.let { signingConfig = it }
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

// Nome da versão na Play Store. A beta do GitHub continua com o versionName lá de cima.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.forEach { it.versionName.set("1.0") }
    }
}
