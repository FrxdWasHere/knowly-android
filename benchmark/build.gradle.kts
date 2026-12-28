// Macrobenchmark + Baseline Profile producer module (Track AF,
// 2026-12-28). This module is a test-only APK that drives the real
// app from outside the process; it ships nothing to users.
//
// Device runs are Fred-gated (docs/PERFORMANCE.md): generating a
// baseline profile or measuring startup needs his Infinix (or another
// physical API 28+ device), never the CI API 26 emulator, whose
// numbers would be fake evidence. CI therefore only compiles and
// packages this module (:benchmark:assembleBenchmarkReleaseProfile) so the
// journeys cannot rot unnoticed between profiling sessions.
plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baseline.profile)
}

android {
    namespace = "io.github.frxdwashere.knowly.benchmark"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        // Baseline Profile generation needs API 28+ (profile
        // installer / ART profile capture floor); the app itself
        // still supports API 26. Macrobenchmark startup runs would
        // work lower, but one floor keeps the gated device session
        // honest about what it proves.
        minSdk = 28
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // The app under test is :app via targetProjectPath below;
        // journeys address it by applicationId via TARGET_PACKAGE
        // (BenchmarkConfig.kt). Keep the two in sync on a rename.
    }

    // The app variant under test is releaseProfile: release-identical
    // (R8, resource shrinking, non-debuggable, <profileable>) except
    // debug-signed, so it can be installed and profiled without
    // signing secrets. The test APK itself stays debuggable, which
    // Macrobenchmark/Baseline Profile generation require of the
    // harness, not of the target.
    buildTypes {
        create("releaseProfile") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("releaseProfile", "release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The journeys live in src/main (test-module convention), not
    // androidTest: this whole module is the test harness.
    @Suppress("UnstableApiUsage")
    targetProjectPath = ":app"
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // Same metadata pin as every other module (Hilt 2.61).
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
    }
}

baselineProfile {
    // No managed devices are configured and CI must never try to
    // generate a profile on an emulator. Generation is an explicit,
    // Fred-gated device session (docs/PERFORMANCE.md):
    //   ./gradlew :app:generateBaselineProfile
    // with the Infinix connected (no factory reset, ever).
    useConnectedDevices = true
    // If someone runs the benchmark tests on an emulator anyway,
    // skip instead of recording meaningless numbers.
    skipBenchmarksOnEmulator = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    // Explicit pin (see gradle/libs.versions.toml): forces the
    // verification-metadata-covered 2.4.0 over the transitive
    // 2.3.0 some configurations resolve.
    implementation(libs.androidx.test.uiautomator)
    implementation(libs.androidx.tracing.ktx)
    implementation(libs.androidx.tracing.perfetto.handshake)
    implementation(libs.okio)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.runner)
}
