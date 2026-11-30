plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.mantra.player"
    compileSdk = 35
    defaultConfig {
        minSdk = 28
        // v24: the spaces' convolution (src/main/cpp: HiFi-LoFi's FFTConvolver, MIT)
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static") } }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    // the runner's own NDK (GitHub's ubuntu image sets ANDROID_NDK_HOME); never built on the Mac
    System.getenv("ANDROID_NDK_HOME")?.let { ndkPath = it; ndkVersion = File(it).name }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}

dependencies {
    implementation(project(":theme"))
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    // the optional video layer (idle_loop.mp4, strike_N.mp4), only used when the clips are in the instrument's assets
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    testImplementation("junit:junit:4.13.2")
    // the real org.json for the JVM tests (android.jar's is a stub that throws)
    testImplementation("org.json:json:20240303")
    testImplementation(project(":analyzer"))
}

tasks.withType<Test>().configureEach {
    // v24: the same convolver for the JVM tests, built for the runner by the workflow (cmake … -B native-host)
    systemProperty("java.library.path", rootProject.file("native-host").absolutePath)
    testLogging { showStandardStreams = true; events("passed", "failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
