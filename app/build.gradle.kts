plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.btkb"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.btkb"
        minSdk = 28 // BluetoothHidDevice arrived in Android 9
        targetSdk = 36
        versionCode = 11
        versionName = "1.10"
    }
    buildFeatures.buildConfig = true

    // Updates install only when signed with the same key, which is never in this repository.
    val keystore = System.getenv("BTKB_KEYSTORE")
    if (keystore != null) {
        signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    buildTypes.named("release") {
        signingConfig = signingConfigs.findByName("release")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

dependencies {
    implementation("com.google.zxing:core:3.5.4") // reads the QR code
    testImplementation("junit:junit:4.13.2")
}
