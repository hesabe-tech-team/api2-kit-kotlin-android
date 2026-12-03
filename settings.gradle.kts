pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "hesabe-android"

// The SDK: sessions, lookups and results with no UI.
include(":hesabe")
// The SDK: the checkout sheet. It includes `hesabe`.
include(":hesabe-ui")
// The demo app. It is not published.
include(":demo")
