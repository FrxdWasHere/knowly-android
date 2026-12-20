// Wave 2 chunked CAS sync slice. Depends on core:identity for the
// fail-closed NetworkPolicy; every engine entry point checks policy
// before touching a transport, so demo/local profiles record zero
// requests. INTEGRATION: settings.gradle.kts must add
// include(":core:sync") — deliberately not edited by this slice.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.frxdwashere.knowly.core.sync"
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
    api(project(":core:identity"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
