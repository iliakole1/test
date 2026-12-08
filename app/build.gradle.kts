// A WebView shell in plain Java. The notebook itself is the web app in
// src/main/assets/www. Libraries: FileProvider (camera photos) and ML Kit's
// on-device text recognition (reading scanned notes, offline).
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.iliakole.notebook"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.iliakole.notebook"
        minSdk = 29
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0"
    }

    // One fixed debug key, checked in, so each CI build installs over the last.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("androidx.core:core:1.13.1")
    // The bundled model: works offline, no Play Services download.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // Document scanner (crop, straighten, clean up), via Google Play services.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
}
