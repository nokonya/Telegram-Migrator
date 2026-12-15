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
        versionCode = 11
        versionName = "0.7.0"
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

// A stable signing key is required so every CI build can be installed as an
// update without uninstalling the app or losing its local TDLib session.
val persistentKeystorePath = System.getenv("MIGRATOR_KEYSTORE_PATH")
require(!persistentKeystorePath.isNullOrBlank()) {
    "MIGRATOR_KEYSTORE_PATH is missing; configure the persistent signing secrets in GitHub Actions."
}
android.signingConfigs.create("persistent") {
    storeFile = file(persistentKeystorePath)
    storePassword = System.getenv("MIGRATOR_KEYSTORE_PASSWORD")
    keyAlias = System.getenv("MIGRATOR_KEY_ALIAS")
    keyPassword = System.getenv("MIGRATOR_KEY_PASSWORD")
}
android.buildTypes.getByName("debug").signingConfig =
    android.signingConfigs.getByName("persistent")
