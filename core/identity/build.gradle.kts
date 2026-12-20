// Wave 2 account/identity slice. Android library because session keys
// live in the Android Keystore; all policy/domain code is plain Kotlin
// and unit-tested on the JVM. No INTERNET permission is declared here
// or in the app manifest: live paths stay gated (see CloudGate.kt and
// feature/social/INTEGRATION.md). INTEGRATION: settings.gradle.kts must
// add include(":core:identity") — deliberately not edited by this slice.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.frxdwashere.knowly.core.identity"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
    }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
