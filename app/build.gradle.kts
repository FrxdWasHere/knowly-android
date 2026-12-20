import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// Release signing without secrets in the repo (docs/RELEASING.md).
// Credentials come from environment variables (CI) or a gitignored
// keystore.properties at the repo root (local release builds):
//   KNOWLY_KEYSTORE_PATH / storeFile
//   KNOWLY_KEYSTORE_PASSWORD / storePassword
//   KNOWLY_KEY_ALIAS / keyAlias
//   KNOWLY_KEY_PASSWORD / keyPassword
// When any piece is missing the release build is left unsigned so CI
// can still prove R8/resource shrinking; the release workflow refuses
// to publish an unsigned APK. Never commit a keystore or password:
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
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword,
).all { it != null }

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

    buildFeatures { compose = true }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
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
    testImplementation(libs.junit)
}
