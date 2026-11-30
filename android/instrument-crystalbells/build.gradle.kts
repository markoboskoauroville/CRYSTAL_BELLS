plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// One instrument, described by data: assets/crystalbells/instrument.json names the photo, the hit regions,
// the samples and the clips. The next instrument of the series is a new module like this one, not a rewrite.
android {
    namespace = "com.mantra.instrument.crystalbells"
    compileSdk = 35
    defaultConfig { minSdk = 28 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":player"))
}
