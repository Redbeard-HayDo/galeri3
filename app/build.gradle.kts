plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.example.fotografduzenleyici"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.fotografduzenleyici"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "0.8"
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
    buildFeatures {
        compose = true
    }
    // .tflite dosyası sıkıştırılmadan paketlensin (belleğe doğrudan map edilir)
    androidResources {
        noCompress += "tflite"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Fotoğraf küçük resimleri
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Yüz algılama (model uygulamanın içinde, internet gerekmez)
    implementation("com.google.mlkit:face-detection:16.1.7")
    // Fotoğraf türünü anlamak için: genel nesne/sahne etiketleme ve yazı tanıma (OCR)
    implementation("com.google.mlkit:image-labeling:17.0.9")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Fotoğrafın yönünü (EXIF) okumak için
    implementation("androidx.exifinterface:exifinterface:1.3.7")

    // Yüz embedding modeli (MobileFaceNet) için
    implementation("org.tensorflow:tensorflow-lite:2.16.1")

    // Arka plan taraması
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Veritabanı
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
}
