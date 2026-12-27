plugins { id("com.android.application") version "9.5.3" }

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
        versionName = "0.0.1-m0"
        ndk { abiFilters += "arm64-v8a" }
    }
    // Produced by scripts/build-core-android.sh
    sourceSets["main"].jniLibs.directories.add(rootProject.file("build/rust/jniLibs").path)
    sourceSets["main"].kotlin.directories.add(rootProject.file("build/rust/kotlin").path)
}

dependencies {
    implementation("org.maplibre.gl:android-sdk-opengl:13.8.1")
    implementation("io.github.rallista:valhalla-mobile:0.6.6")
    // Already pulled in by valhalla-mobile, but only at runtime scope; we need it to compile.
    implementation("io.github.rallista:valhalla-models-config:0.6.0")
    implementation("net.java.dev.jna:jna:5.19.1@aar")
}
