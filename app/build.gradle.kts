plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fastios.keyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fastios.keyboard"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "1.6.0"

        vectorDrawables {
            useSupportLibrary = false
        }
    }

    // Keep binary dictionary uncompressed in APK so Android can mmap() it directly with ~0 heap copy
    androidResources {
        noCompress += listOf("bin")
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val relSigning = signingConfigs.findByName("release")
            signingConfig = if (relSigning?.storeFile != null) relSigning else signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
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

dependencies {
    // Ultra-lean dependencies only: zero Compose/Material bloat for minimum RAM & APK size
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.autofill:autofill:1.1.0")
}
