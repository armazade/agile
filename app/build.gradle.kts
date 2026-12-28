plugins {
    id("com.android.application") version "9.5.3"
    // Must equal the Kotlin version built into the Android plugin.
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
}

android {
    namespace = "dev.offlinemaps"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "29.0.14206865" // strips the native libraries (valhalla: 133 MB -> ~8 MB)
    defaultConfig {
        applicationId = "dev.offlinemaps"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.4-m4"
        ndk { abiFilters += "arm64-v8a" }
    }
    // Produced by scripts/build-core-android.sh
    sourceSets["main"].jniLibs.directories.add(rootProject.file("build/rust/jniLibs").path)
    sourceSets["main"].kotlin.directories.add(rootProject.file("build/rust/kotlin").path)
}

dependencies {
    // Compose 1.11.4 and Material 3 1.4.0, the newest that build against Android 36.
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    implementation("net.java.dev.jna:jna:5.19.1@aar")
    testImplementation("junit:junit:4.13.2") // laptop tests only, not in the APK
}
