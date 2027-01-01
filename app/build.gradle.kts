plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Reuse the exact image installed by os/build.py, including local artwork edits.
abstract class LockWallpaper : DefaultTask() {
    @get:InputFile abstract val image: RegularFileProperty
    @get:OutputDirectory abstract val resources: DirectoryProperty

    @TaskAction fun copyImage() {
        image.get().asFile.copyTo(resources.file("drawable-nodpi/puppy_lock.png").get().asFile, overwrite = true)
    }
}

androidComponents.onVariants { variant ->
    val wallpaper = tasks.register<LockWallpaper>("copy${variant.name.replaceFirstChar { it.uppercase() }}LockWallpaper") {
        image.set(rootProject.layout.projectDirectory.file("os/lock.png"))
    }
    variant.sources.res?.addGeneratedSourceDirectory(wallpaper, LockWallpaper::resources)
}

android {
    namespace = "dev.puppyos.home"
    compileSdk { version = release(36) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "dev.puppyos.home"
        minSdk = 29
        targetSdk = 36
        versionCode = 30
        versionName = "1.12.0"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        create("puppy") {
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
