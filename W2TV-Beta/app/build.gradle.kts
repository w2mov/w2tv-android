plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.w2tv.beta"
    compileSdk = 35
    defaultConfig {
        applicationId = "br.com.w2tv.beta"
        minSdk = 23
        targetSdk = 28
        versionCode = 2
        versionName = "0.2-beta"
    }
}
