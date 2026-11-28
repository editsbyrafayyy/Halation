import java.util.Properties

plugins {
    id("com.android.application")
    kotlin("android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing, from environment variables (CI) or keystore.properties (your
// machine; gitignored). Neither present: release builds come out unsigned.
// The keystore itself is never committed.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use(::load)
}
fun signing(env: String, prop: String): String? = System.getenv(env) ?: keystoreProps.getProperty(prop)
val releaseStore = signing("HALATION_KEYSTORE", "storeFile")

android {
    namespace = "dev.halation"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.halation"
        minSdk = 33 // AGSL RuntimeShader needs Android 13
        targetSdk = 35
        // CI passes these from the release tag (v0.2 -> 0.2) and the run number.
        versionCode = (project.findProperty("versionCode") as String?)?.toInt() ?: 1
        versionName = (project.findProperty("versionName") as String?) ?: "0.1"
    }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = file(releaseStore)
            storePassword = signing("HALATION_KEYSTORE_PASSWORD", "storePassword")
            keyAlias = signing("HALATION_KEY_ALIAS", "keyAlias")
            keyPassword = signing("HALATION_KEY_PASSWORD", "keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseStore != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.palette:palette-ktx:1.0.0")
    // Installs Compose's built-in startup/scroll profiles when sideloaded (no Play Store),
    // so the hot code is compiled ahead of time instead of interpreted at first.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    testImplementation("junit:junit:4.13.2")
}
