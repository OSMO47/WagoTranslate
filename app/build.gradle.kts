plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.cake.screentranslate"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cake.screentranslate"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    // OCR ภาษาญี่ปุ่น (โมเดลฝังในแอป ใช้ออฟไลน์ได้)
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    // แปลภาษาออฟไลน์ (โหลดโมเดล ja/th ครั้งแรกครั้งเดียว)
    implementation("com.google.mlkit:translate:17.0.3")
}
