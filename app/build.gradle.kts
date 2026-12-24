// The Android app: thin Java around the Blood library that `../build.sh` puts in `build/blood`.
plugins { id("com.android.application") }

android {
    namespace = "app.bloodpipe"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.bloodpipe"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1"
        ndk { abiFilters += "arm64-v8a" }
    }
    sourceSets["main"].apply {
        manifest.srcFile("AndroidManifest.xml")
        java.srcDirs("java")
        res.srcDirs("res")
        jniLibs.srcDirs("build/blood")
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
