plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ru.dalicontrol"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.dalicontrol"
        minSdk = 26
        targetSdk = 35
        versionCode = 25
        versionName = "1.0.10"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
