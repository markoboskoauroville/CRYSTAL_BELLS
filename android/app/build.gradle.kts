plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = (project.findProperty("appVersion") as String? ?: "1").trim().toInt()

android {
    namespace = "com.mantra.crystalbells"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mantra.crystalbells"
        minSdk = 28
        targetSdk = 35
        versionCode = appVersion
        versionName = appVersion.toString()
        // v26: GeckoView is built for one processor family here (arm64: the Pixel 7, and the emulator on the Mac)
        ndk { abiFilters += listOf("arm64-v8a") }
    }
    // v26: the native libraries compressed in the APK (GeckoView's are large); Android unpacks them at install
    packaging { jniLibs { useLegacyPackaging = true } }

    // v19: the released APK is not debuggable: a debuggable app's code runs several times slower on the phone, which
    // the sound can hear. (Still the debug build type, so the name and the signing key stay as they were.)
    buildTypes { getByName("debug") { isDebuggable = false } }

    // The GitHub build signs with the saved key (secret ANDROID_DEBUG_KEYSTORE_B64 → $DEBUG_KEYSTORE), so every
    // version installs over the one before it (MANTRA_MANIFEST workflows/README.md, updatable.md).
    System.getenv("DEBUG_KEYSTORE")?.let { ks ->
        signingConfigs.getByName("debug") {
            storeFile = file(ks); storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    // the build names the APK from the one number (versioning.md §2, §6): 1-crystal-bells-v1.apk
    applicationVariants.all {
        outputs.all {
            (this as com.android.build.gradle.internal.api.BaseVariantOutputImpl).outputFileName = "$appVersion-crystal-bells-v$appVersion.apk"
        }
    }
    androidResources { noCompress += listOf("ogg", "wav", "flac", "mp4", "m4a") }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":theme"))
    implementation(project(":analyzer"))
    implementation(project(":player"))
    implementation(project(":instrument-crystalbells"))
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    // v26: the films in a small Firefox-engine browser (Mozilla GeckoView, MPL 2.0, stable channel), with WebExtensions. 153 is the newest that builds with
    // compileSdk 35 and AGP 8.7.3: from 154 GeckoView requires compileSdk 37.1 (a newer Android Gradle plugin; a later version)
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:153.0.20260810162159")
}

// GeckoView 153 asks for newer AndroidX, Kotlin and Media3 than this build (AGP 8.7.3, Kotlin 2.0.21, compileSdk 35) takes:
// keep the versions the app is built with (ASANA_GUIDE does the same with GeckoView 150)
configurations.all {
    resolutionStrategy {
        force("androidx.core:core:1.15.0", "androidx.core:core-ktx:1.15.0",
            "org.jetbrains.kotlin:kotlin-stdlib:2.0.21", "org.jetbrains.kotlin:kotlin-stdlib-jdk7:2.0.21", "org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.0.21",
            "androidx.annotation:annotation-experimental:1.4.1")
        eachDependency {
            if (requested.group == "androidx.media3") useVersion("1.5.1")
            if (requested.group == "androidx.lifecycle") useVersion("2.8.7")
        }
    }
}
