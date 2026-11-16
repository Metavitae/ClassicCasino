plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.classiccasino.dresslab"
    compileSdk = 34
    defaultConfig {
        // Dress Lab is its own test app, kept apart from the game that comes later
        applicationId = "com.metavitae.classiccasino.dresslab"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }
    // Test-only key (not a release key) kept in the repo so every CI build installs over the last one.
    signingConfigs {
        getByName("debug") {
            storeFile = file("casino-debug.jks")
            storePassword = "android"
            keyAlias = "casino"
            keyPassword = "android"
        }
    }
    buildTypes { getByName("debug") { signingConfig = signingConfigs.getByName("debug") } }
    // MediaPipe reads its models straight from the APK, so they must not be compressed
    androidResources { noCompress += listOf("task", "tflite") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.mediapipe:tasks-vision:0.10.14")
}
