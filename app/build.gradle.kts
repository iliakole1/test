// A WebView shell in plain Java: no Kotlin, no libraries. The notebook itself
// is the web app in src/main/assets/www.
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
        versionCode = 1
        versionName = "0.1.0"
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
