plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "dev.airtv.launcher"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.airtv.launcher"
        minSdk = 26
        targetSdk = 32
        versionCode = 38
        versionName = "0.6.28"
    }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation("androidx.core:core-ktx:1.15.0"); implementation("com.google.zxing:core:3.5.3") }
