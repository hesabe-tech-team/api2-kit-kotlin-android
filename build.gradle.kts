plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// jitpack.yml builds a tag with `-Pgroup=com.github.<owner>.<repository> -Pversion=<tag>`,
// and those two become the coordinates. The values in gradle.properties are for local builds.
allprojects {
    group = providers.gradleProperty("group").get()
    version = providers.gradleProperty("version").get()
}
