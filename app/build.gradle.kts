plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.amitytv"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.amitytv"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // One fixed key for every build, so new APKs install OVER the old one and keep all saved data.
    signingConfigs {
        create("amity") {
            storeFile = file("amitytv.jks")
            storePassword = "amitytv123"
            keyAlias = "amitytv"
            keyPassword = "amitytv123"
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("amity")
        }
        getByName("debug") {
            signingConfig = signingConfigs.getByName("amity")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
