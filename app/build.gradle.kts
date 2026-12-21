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
        versionCode = 33
        versionName = "1.1.0"
    }

    // CI builds use the persistent keystore stored in GitHub Actions secrets.
    // Local builds remain possible with the standard Android debug signing key.
    val daliKeystoreFile = System.getenv("DALI_KEYSTORE_FILE")
    val daliStorePassword = System.getenv("DALI_STORE_PASSWORD")
    val daliKeyAlias = System.getenv("DALI_KEY_ALIAS")
    val daliKeyPassword = System.getenv("DALI_KEY_PASSWORD")

    val persistentDebugSigning = if (
        !daliKeystoreFile.isNullOrBlank() &&
        !daliStorePassword.isNullOrBlank() &&
        !daliKeyAlias.isNullOrBlank() &&
        !daliKeyPassword.isNullOrBlank()
    ) {
        signingConfigs.create("persistentDebug") {
            storeFile = file(daliKeystoreFile)
            storePassword = daliStorePassword
            keyAlias = daliKeyAlias
            keyPassword = daliKeyPassword
            storeType = "JKS"
        }
    } else {
        null
    }

    buildTypes {
        getByName("debug") {
            if (persistentDebugSigning != null) {
                signingConfig = persistentDebugSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
