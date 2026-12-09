import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
}

android {
    namespace = "com.hesabe.sdk.ui"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        minSdk = 24
        // What an app must compile against: the sheet's manifest entry names
        // configuration changes that exist from API 34. Without this line the floor
        // would be this module's own compileSdk.
        aarMetadata {
            minCompileSdk = 34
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
        optIn.add("com.hesabe.sdk.InternalHesabeApi")
    }
}

dependencies {
    // Sessions, lookups and results. An app that uses the checkout sheet uses these too.
    api(project(":hesabe"))

    // The Activity Result contract the checkout is presented through, and the back
    // dispatcher that makes system Back act as Cancel.
    api(libs.androidx.activity)
    // A web view profile of the SDK's own, so a payment's cookies and storage are deleted
    // with it and the app's own web views are untouched.
    implementation(libs.androidx.webkit)
    // The checkout runs as one coroutine on the main thread.
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "hesabe-ui"
            afterEvaluate { from(components["release"]) }
            pom {
                name = "Hesabe Android SDK: checkout sheet"
                description = "The Hesabe checkout sheet: KNET, cards and saved cards with no merchant keys in the app."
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
