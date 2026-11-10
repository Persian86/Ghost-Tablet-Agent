plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.adam.ghosttablet"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.adam.ghosttablet"
        minSdk = 26          // Android 8+
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        buildConfigField("String", "DEFAULT_SERVER",
            "\"${(project.findProperty("ghost.server") as String? ?: "").trim()}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the debug key like your other apps, so it installs straight from Android Studio.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.biometric:biometric:1.1.0")      // app lock: fingerprint / face / phone PIN
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    // Ghost's camera (section 4)
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    // Spotting faces for presence wake / Visual ID: Google ML Kit, model bundled in the app (works offline)
    implementation("com.google.mlkit:face-detection:16.1.7")
    // sherpa-onnx 2.0.1 (Apache-2.0) for the on-device "Hey Ghost" wake word — ARM builds only
    implementation(files("libs/sherpa-onnx-2.0.1.aar"))
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}



