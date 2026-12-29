// The Android app: thin Java around the Blood library that `../build.sh` puts in `build/blood`.
import java.util.Properties

plugins { id("com.android.application") }

// The key of the releases is kept outside the repository; without it a build is signed for trying out only.
val signing = Properties().apply {
    val kept = File(System.getProperty("user.home"), ".local/share/bloodypipe/signing.properties")
    if (kept.exists()) kept.inputStream().use { load(it) }
}

android {
    namespace = "app.bloodypipe"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.bloodypipe"
        minSdk = 30
        targetSdk = 36
        versionCode = 13
        versionName = "1.10-beta1"
        ndk { abiFilters += "arm64-v8a" }
    }
    sourceSets["main"].apply {
        manifest.srcFile("AndroidManifest.xml")
        java.srcDirs("java")
        res.srcDirs("res")
        jniLibs.srcDirs("build/blood")
    }
    if (!signing.isEmpty) signingConfigs.create("release") {
        storeFile = file(signing.getProperty("storeFile"))
        storePassword = signing.getProperty("storePassword")
        keyAlias = signing.getProperty("keyAlias")
        keyPassword = signing.getProperty("keyPassword")
    }
    buildTypes {
        release {
            // Only what is used of Media3.
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard.pro")
            signingConfig = signingConfigs.getByName(if (signing.isEmpty) "debug" else "release")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

dependencies {
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
}
