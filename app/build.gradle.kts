plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Set release credentials outside source control. Debug builds remain installable.
val ghostStore=providers.gradleProperty("ghost.keystore").orNull ?: System.getenv("GHOST_KEYSTORE")
val ghostStorePass=System.getenv("GHOST_KEYSTORE_PASSWORD")
val ghostAlias=System.getenv("GHOST_KEY_ALIAS")
val ghostKeyPass=System.getenv("GHOST_KEY_PASSWORD")
val ghostSigned=listOf(ghostStore,ghostStorePass,ghostAlias,ghostKeyPass).all{!it.isNullOrBlank()}
val ghostLocalRevision=try {
    if(!rootProject.file(".git").exists())null else providers.exec { workingDir(rootProject.projectDir);commandLine("git","rev-parse","--short=12","HEAD");isIgnoreExitValue=true }.standardOutput.asText.get().trim().takeIf{it.matches(Regex("[0-9a-fA-F]{7,40}"))}
}catch(_:Exception){null}
val ghostRevision=(providers.gradleProperty("ghost.revision").orNull ?: System.getenv("GITHUB_SHA") ?: ghostLocalRevision ?: "local").replace(Regex("[^A-Za-z0-9._-]"),"").take(40)

android {
    namespace = "com.adam.ghosttablet"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.adam.ghosttablet"
        minSdk = 26          // Android 8+
        targetSdk = 35
        versionCode = (project.findProperty("ghost.versionCode") as String?)?.toInt() ?: (System.currentTimeMillis()/60000).toInt()
        versionName = "0.2.0"
        buildConfigField("String", "REVISION", "\"$ghostRevision\"")
        buildConfigField("String", "DEFAULT_SERVER",
            "\"${(project.findProperty("ghost.server") as String? ?: "").trim()}\"")
    }

    signingConfigs {
        if(ghostSigned)create("ghostRelease") {
            storeFile=file(ghostStore!!);storePassword=ghostStorePass;keyAlias=ghostAlias;keyPassword=ghostKeyPass
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("ghostRelease")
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
    testImplementation("org.json:json:20240303")       // real org.json for JVM unit tests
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





tasks.configureEach {
    if(name=="packageRelease" || name=="bundleRelease")doFirst {
        check(ghostSigned){"Release signing requires GHOST_KEYSTORE, GHOST_KEYSTORE_PASSWORD, GHOST_KEY_ALIAS and GHOST_KEY_PASSWORD. Use assembleDebug for a development build."}
    }
}
