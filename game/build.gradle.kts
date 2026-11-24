plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.metavitae.classiccasino"
    compileSdk = 34
    defaultConfig {
        // The game itself (Dress Lab stays its own parked test app in app/)
        applicationId = "com.metavitae.classiccasino"
        minSdk = 29
        targetSdk = 34
        versionCode = 10
        versionName = "0.9.0"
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
    // The Blackjack rules are plain Java, shared with the computer checks and the in-app Lab.
    sourceSets["main"].java.srcDirs("src/main/java", "../engine/src/main/java")
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":kithe-link"))
    // QR codes: the host shows its table, a friend scans it (same library as Six Suns GP's watch link)
    implementation("com.google.zxing:core:3.5.3")
    implementation("com.google.ar:core:1.44.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
}
