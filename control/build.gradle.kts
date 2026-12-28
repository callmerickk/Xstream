// 0.9.58: the small add-on that lets a friend control the phone in an Xconnect call. It is an app of its own because
// Android's accessibility permission must not be in Xstream itself: Google blocks such apps when they are installed from a
// browser or a chat (India, since 2024), and most people never need it. No internet, no libraries, no data.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    lint { abortOnError = false; checkReleaseBuilds = false }
    namespace = "com.example.xcontrol"
    compileSdk = 35
    defaultConfig { applicationId = "com.example.xstream.control"; minSdk = 26; targetSdk = 34; versionCode = 1; versionName = "1.0" }
    signingConfigs { create("fixed") { storeFile = rootProject.file("app/streamnest.keystore"); storePassword = "streamnest"; keyAlias = "streamnest"; keyPassword = "streamnest" } }
    buildTypes { release { signingConfig = signingConfigs.getByName("fixed"); isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt")) } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isReturnDefaultValues = true }
}
