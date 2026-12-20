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
        versionCode = 20
        versionName = "1.0.5"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
