plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.pettyos.home"
    compileSdk { version = release(36) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.pettyos.home"
        minSdk = 29
        targetSdk = 36
        versionCode = 15
        versionName = "1.12.0"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        create("petty") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-system"
            ndk { abiFilters += "arm64-v8a" }
        }
    }
    androidResources { noCompress += "glb" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.datastore:datastore-preferences:1.1.4")
    implementation("com.google.android.filament:filament-utils-android:1.71.6")
    testImplementation("junit:junit:4.13.2")
}
