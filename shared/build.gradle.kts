// Code shared by the Android app and the iPhone app (Kotlin Multiplatform). commonMain is plain Kotlin only: no
// Android, Java or OkHttp classes. The plugins come from the versions in the top build.gradle.kts (no version here).
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// iPhone targets only on a Mac (Apple's tools); on Linux this module is a plain Android library, as before.
val isMac = System.getProperty("os.name").startsWith("Mac")

kotlin {
    androidTarget {
        compilations.all { kotlinOptions { jvmTarget = "17" } }
    }
    if (isMac) {
        iosArm64()
        iosSimulatorArm64()
    }
    sourceSets {
        commonMain.dependencies {
            // Same version as the Android app uses.
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.2")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

android {
    namespace = "com.example.streamnest.shared"
    compileSdk = 35
    defaultConfig { minSdk = 24 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
