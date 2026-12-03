import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "com.hesabe.sdk"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Android 7.0. The web view callbacks the SDK relies on, which carry the request
        // and say whether it is a redirect, start at this level.
        minSdk = 24
        // The core uses no API newer than its minSdk, so an app may compile against any
        // level. Without this line the floor would be this module's own compileSdk.
        aarMetadata {
            minCompileSdk = 24
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    explicitApi()
    // The standard library the published library asks for. An app brings its own, newer one.
    coreLibrariesVersion = "2.2.20"
    compilerOptions {
        // An app built with an older Kotlin compiler, as React Native and Flutter apps
        // often are, can still read the library.
        languageVersion = KotlinVersion.KOTLIN_2_2
        apiVersion = KotlinVersion.KOTLIN_2_2
        freeCompilerArgs.add("-Xsuppress-version-warnings")
    }
}

dependencies {
    // `suspend` calls that wait and that leave the main thread. No other dependency:
    // the requests use the platform's HttpURLConnection and the JSON is read here.
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "hesabe"
            afterEvaluate { from(components["release"]) }
            pom {
                name = "Hesabe Android SDK"
                description = "Sessions, lookups and results for Hesabe payments, with no UI and no merchant keys."
                url = "https://github.com/hesabe-tech-team/api2-kit-kotlin-android"
                licenses {
                    license {
                        name = "MIT License"
                        url = "https://opensource.org/licenses/MIT"
                    }
                }
                developers {
                    developer {
                        name = "the hesabe SDK authors"
                    }
                }
            }
        }
    }
}
