import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.baseline.profile)
}

// Release signing without secrets in the repo (docs/RELEASING.md).
// Credentials come from environment variables (CI) or a gitignored
// keystore.properties at the repo root (local release builds):
//   KNOWLY_KEYSTORE_PATH / storeFile
//   KNOWLY_KEYSTORE_PASSWORD / storePassword
//   KNOWLY_KEY_ALIAS / keyAlias
//   KNOWLY_KEY_PASSWORD / keyPassword
// When NO piece is present the release build is left unsigned so CI
// can still prove R8/resource shrinking; the release workflow refuses
// to publish an unsigned APK. A PARTIAL set is always a mistake (a
// mistyped secret/property name) and fails configuration below
// instead of silently producing an unsigned "release" APK that only
// the publish step would catch. Never commit a keystore or password:
// .gitignore covers *.keystore, *.jks, and keystore.properties.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
fun signingValue(envName: String, propName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propName)?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("KNOWLY_KEYSTORE_PATH", "storeFile")
val releaseStorePassword =
    signingValue("KNOWLY_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("KNOWLY_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("KNOWLY_KEY_PASSWORD", "keyPassword")
val releaseSigningPieces = listOf(
    "KNOWLY_KEYSTORE_PATH/storeFile" to releaseStoreFile,
    "KNOWLY_KEYSTORE_PASSWORD/storePassword" to releaseStorePassword,
    "KNOWLY_KEY_ALIAS/keyAlias" to releaseKeyAlias,
    "KNOWLY_KEY_PASSWORD/keyPassword" to releaseKeyPassword,
)
val hasReleaseSigning = releaseSigningPieces.all { it.second != null }
if (!hasReleaseSigning && releaseSigningPieces.any { it.second != null }) {
    // Names only, never values.
    val missing = releaseSigningPieces
        .filter { it.second == null }
        .joinToString(", ") { it.first }
    throw GradleException(
        "Partial release signing config: missing $missing. Supply " +
            "all four pieces for a signed release, or none for the " +
            "unsigned CI R8 proof (docs/RELEASING.md).",
    )
}
if (hasReleaseSigning && !file(releaseStoreFile!!).isFile) {
    throw GradleException(
        "Release keystore file does not exist: $releaseStoreFile " +
            "(KNOWLY_KEYSTORE_PATH/storeFile).",
    )
}

// Supabase public client config for optional account login
// (docs/SUPABASE-AUTH.md). Only the project URL + publishable/anon key
// belong here: they ship in every client and authorization is the
// server's job (RLS). A secret/service-role key must NEVER be supplied
// — CloudConfig rejects one at runtime and the app boots local-only.
// Nothing is hardcoded or committed; values come from, in order:
//   1. environment variables SUPABASE_URL / SUPABASE_PUBLISHABLE_KEY
//      (CI passes GitHub Actions *variables* of the same names);
//   2. gradle properties knowly.supabaseUrl /
//      knowly.supabasePublishableKey (e.g. in ~/.gradle/gradle.properties
//      or -P flags — never in the repo's gradle.properties).
// Absent/blank values compile in as empty strings and login stays
// fail-closed. Values are never printed by the build.
fun supabaseValue(envName: String, propName: String): String =
    System.getenv(envName)?.trim()?.takeIf { it.isNotEmpty() }
        ?: providers.gradleProperty(propName).orNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        ?: providers.gradleProperty(envName).orNull?.trim()
            ?.takeIf { it.isNotEmpty() }
        ?: ""

fun javaStringLiteral(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
        .replace("\n", "").replace("\r", "") + "\""

val supabaseUrl = supabaseValue("SUPABASE_URL", "knowly.supabaseUrl")
val supabasePublishableKey =
    supabaseValue("SUPABASE_PUBLISHABLE_KEY", "knowly.supabasePublishableKey")
// Both absent = local-only by design. Exactly one present is always
// a misconfiguration (e.g. one Actions variable renamed): fail
// configuration instead of silently shipping a login-disabled build
// that looks configured. Names only, never values.
if (supabaseUrl.isEmpty() != supabasePublishableKey.isEmpty()) {
    val missing = if (supabaseUrl.isEmpty()) {
        "SUPABASE_URL/knowly.supabaseUrl"
    } else {
        "SUPABASE_PUBLISHABLE_KEY/knowly.supabasePublishableKey"
    }
    throw GradleException(
        "Partial Supabase config: missing $missing. Supply both " +
            "values for account login, or neither for a local-only " +
            "build (docs/SUPABASE-AUTH.md).",
    )
}

android {
    namespace = "io.github.frxdwashere.knowly"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "io.github.frxdwashere.knowly"
        minSdk = 26
        targetSdk = 37
        // Single source of truth: gradle.properties (docs/RELEASING.md).
        versionCode = providers.gradleProperty("knowly.versionCode")
            .get().toInt()
        versionName = providers.gradleProperty("knowly.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // APK size (Track AF): the app ships exactly two locales
        // (default English + values-fil; every module follows the
        // same pair). Without this, AAPT packages every locale the
        // library dependencies carry (Compose/Material ship dozens)
        // into resources.arsc even though no Knowly string exists
        // for them and the shell resolves language to en/fil only.
        // A device set to any other locale already fell back to the
        // default resources, so stripping the rest changes size,
        // not behaviour. Adding a locale means adding it here and
        // in every module's values-<locale> in the same change.
        resourceConfigurations += listOf("en", "fil")
        buildConfigField("String", "SUPABASE_URL", javaStringLiteral(supabaseUrl))
        buildConfigField(
            "String",
            "SUPABASE_PUBLISHABLE_KEY",
            javaStringLiteral(supabasePublishableKey),
        )
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                // v1 (JAR) signing is only needed below API 24; minSdk
                // is 26, so v2+ is enough and avoids the v1 digest
                // surface. Keep v3/v4 for key rotation / incremental
                // install support.
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
                enableV4Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // R8 runtime proof + profiling build, no secrets needed.
        // Identical to release (minify, resource shrinking, same
        // proguard files, non-debuggable, <profileable> in the
        // manifest) except it is debug-signed so CI and Fred can
        // actually install and run the minified code on the API 26
        // emulator / Infinix. Before this, the release APK was only
        // ever assembled, never executed, in CI: an R8-only failure
        // (missing serializer, Room schema, Hilt binding) would
        // first surface on a tester's phone. The CI
        // release-profile-api26 job installs this APK, launches it
        // past loading, and drives the demo review to feedback.
        // It is NOT a release: debug signature, "-r8profile"
        // version suffix, never published, cannot upgrade a signed
        // install (docs/RELEASING.md, docs/PERFORMANCE.md).
        create("releaseProfile") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-r8profile"
            // Library modules ship only debug/release variants.
            matchingFallbacks += listOf("release")
        }
    }

    lint {
        // Release lint is a gate, not advice: a11y/i18n errors
        // (MissingTranslation, ContentDescription, ...) fail the build.
        checkReleaseBuilds = true
        abortOnError = true
        warningsAsErrors = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Native libs (Track AF size audit): the only .so files are
        // androidx.graphics.path + datastore_shared_counter, ~66 KB
        // across all four ABIs combined. The APK is sideloaded
        // directly (no Play split delivery), so ABI splits would
        // save ~45 KB at the cost of a wrong-APK install failure
        // mode; the universal APK stays. useLegacyPackaging=false
        // keeps the libs stored uncompressed and page-aligned in
        // the APK (no extraction copy on install, direct mmap).
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

// Baseline Profile consumer config (Track AF). Generation is an
// explicit, Fred-gated device session, never part of a normal build:
// automaticGenerationDuringBuild stays off so assembleRelease in CI
// cannot try to generate a profile on an emulator (fake evidence)
// or fail for lack of a device. When Fred runs
//   ./gradlew :app:generateBaselineProfile
// with the Infinix connected, the profile is written to
// app/src/main/generated/baselineProfiles/ and committed like any
// other source; profileinstaller (below) installs it at runtime on
// API 28+ and is a no-op on API 26-27. Until that session there is
// deliberately no committed profile. See docs/PERFORMANCE.md.
baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
    mergeIntoMain = true
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        // Hilt 2.61's kotlin-metadata-jvm supports metadata <= 2.4;
        // Kotlin 2.5 default metadata breaks hiltJavaCompile on CI.
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_4)
    }
}

dependencies {
    implementation(project(":core:designsystem"))
    implementation(project(":core:navigation"))
    implementation(project(":core:model"))
    implementation(project(":core:contracts"))
    implementation(project(":core:domain"))
    implementation(project(":data:library"))
    implementation(project(":feature:home"))
    implementation(project(":core:identity"))
    implementation(project(":core:sync"))
    implementation(project(":feature:reader"))
    implementation(project(":feature:create"))
    implementation(project(":feature:study-systems"))
    implementation(project(":feature:social"))
    implementation(project(":feature:notebooks"))
    implementation(project(":feature:print"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.hilt.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.savedstate.compose)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // Baseline Profile runtime installer (Track AF): installs the
    // generated profile (once Fred's device session produces one)
    // on API 28+; no-op below and while no profile is committed.
    implementation(libs.androidx.profileinstaller)
    // Producer module for generate*BaselineProfile tasks. Test-only
    // harness; contributes nothing to the app APK.
    baselineProfile(project(":benchmark"))
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
