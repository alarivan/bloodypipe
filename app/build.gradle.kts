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
    buildTypes {
        release {
            // Only what is used of Media3; signed with the debug key until there is another.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
}
