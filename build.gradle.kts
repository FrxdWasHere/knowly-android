// Plugin aliases only, apply false. Versions live in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.room) apply false
}

// CI resolves savedstate-compose 1.3.1 in some configurations; its
// .module artifacts are absent from verification-metadata.xml (only
// 1.3.0/1.4.0/1.5.0 were generated). Pin the savedstate family to
// 1.4.0, which is fully verified, until metadata is regenerated.
allprojects {
    configurations.configureEach {
        resolutionStrategy {
            force(
                "androidx.savedstate:savedstate:1.4.0",
                "androidx.savedstate:savedstate-android:1.4.0",
                "androidx.savedstate:savedstate-compose:1.4.0",
                "androidx.savedstate:savedstate-compose-android:1.4.0",
                "androidx.savedstate:savedstate-ktx:1.4.0",
            )
        }
    }
}
