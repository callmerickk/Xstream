pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "Xstream"
include(":app")
// iPhone version, phase 1: code shared by the Android app and the iPhone app (Kotlin Multiplatform).
include(":shared")
// The iPhone screens (Compose Multiplatform) only build on a Mac, so Android builds never load this module.
if (System.getProperty("os.name").startsWith("Mac")) include(":iosUi")
