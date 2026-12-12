// The iPhone app's screens (Compose Multiplatform). Built only on a Mac: settings.gradle.kts includes this module there.
// It becomes the XstreamKit framework that the Swift shell in iosApp/ shows.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose") version "1.7.0"
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { t ->
        t.binaries.framework {
            baseName = "XstreamKit"
            isStatic = true
        }
    }
    sourceSets {
        iosMain.dependencies {
            implementation(project(":shared"))
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.2")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            // Addons over HTTP (Apple's networking underneath) and poster images.
            implementation("io.ktor:ktor-client-core:3.0.1")
            implementation("io.ktor:ktor-client-darwin:3.0.1")
            implementation("io.coil-kt.coil3:coil-compose:3.0.4")
            implementation("io.coil-kt.coil3:coil-network-ktor3:3.0.4")
        }
        iosTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
