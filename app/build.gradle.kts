plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "io.github.alamingamer15_ig"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.alamingamer15_ig"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    // Produce one debug APK per supported ABI so CI can publish each
    // architecture independently, plus a universal APK for convenience.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Keep real-device ARM ABIs to cut WebRTC native library size.
            // Release builds intentionally remain ARM-only.
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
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

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.version",
                "META-INF/DEPENDENCIES",
                "kotlin/**"
            )
        }
    }
}

dependencies {
    // Minimal 2-dependency setup (no Compose, no AppCompat, no Coroutines, no icon pack)
    implementation(libs.androidx.core.ktx)
    implementation(libs.webrtc.android)
}
