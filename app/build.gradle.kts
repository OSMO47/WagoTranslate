plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.cake.screentranslate"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.cake.screentranslate"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.5"
    }

    // คีย์เซ็นแอปคงที่ (SHA-1 ลงทะเบียนไว้กับ Google OAuth แล้ว) ใช้ได้ทั้ง CI และเครื่องตัวเอง
    signingConfigs {
        getByName("debug") {
            storeFile = file("wago-debug.keystore")
            storePassword = "android"
            keyAlias = "wago"
            keyPassword = "android"
        }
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
    buildFeatures {
        compose = true
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}", "/META-INF/DEPENDENCIES", "/META-INF/*.md",
            "/META-INF/LICENSE*", "/META-INF/NOTICE*"
        )
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
    // OCR ภาษาญี่ปุ่น (โมเดลฝังในแอป ใช้ออฟไลน์ได้)
    implementation("com.google.mlkit:text-recognition-japanese:16.0.1")
    // แปลภาษาออฟไลน์ (โหลดโมเดล ja/th ครั้งแรกครั้งเดียว)
    implementation("com.google.mlkit:translate:17.0.3")
    // ตัดคำ + คำอ่านภาษาญี่ปุ่น (พจนานุกรม IPADIC ฝังในแอป)
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")
    // Gemini Nano ในเครื่อง (ML Kit GenAI Prompt API)
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // ล็อกอิน Google (ขอสิทธิ์ Drive แบบ drive.file)
    implementation("com.google.android.gms:play-services-auth:21.3.0")
}
