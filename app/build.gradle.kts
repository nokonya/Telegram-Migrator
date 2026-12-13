plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.telegrammigrator"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.telegrammigrator.standalone"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.4.1-dev"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("io.github.tdlib-android:core:0.1.4")
    implementation("io.github.tdlib-android:ktx:0.1.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

// When the repository has a persistent signing key configured in Actions secrets,
// use it for debug APKs too. This keeps the Android package signature stable
// between CI builds, so Android can install updates without clearing app data.
val persistentKeystorePath = System.getenv("MIGRATOR_KEYSTORE_PATH")
if (!persistentKeystorePath.isNullOrBlank()) {
    android.signingConfigs.create("persistent") {
        storeFile = file(persistentKeystorePath)
        storePassword = System.getenv("MIGRATOR_KEYSTORE_PASSWORD")
        keyAlias = System.getenv("MIGRATOR_KEY_ALIAS")
        keyPassword = System.getenv("MIGRATOR_KEY_PASSWORD")
    }
    android.buildTypes.getByName("debug").signingConfig =
        android.signingConfigs.getByName("persistent")
}
