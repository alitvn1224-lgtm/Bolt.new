plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.rahgozar"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.rahgozar"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "0.4.1"

        // libbox publishes x86 libraries too; keep phone APKs ARM-only.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // Build per-ABI APKs and a Gradle-generated universal APK.
    // The universal APK contains both supported Android phone ABIs.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = false
        }
    }

    // Compress native libbox binaries inside the APK to reduce download size.
    // Android extracts JNI libraries during installation on supported devices.
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    sourceSets {
        getByName("main").java.srcDirs("src/main/kotlin")
        getByName("test").java.srcDirs("src/test/kotlin")
        getByName("debug").java.srcDirs("src/debug/kotlin")
    }
}

dependencies {
    implementation("androidx.annotation:annotation:1.8.2")
    implementation("com.github.singbox-android:libbox:1.14.7")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
