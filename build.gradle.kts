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

// SavedState family alignment (Wave A Check-crash fix, 2026-12-20).
//
// The previous resolutionStrategy.force pinned the family to 1.4.0.
// That was a downgrade: compose runtime-saveable 1.13.1 (via the
// 2026.12.00 BOM) requires savedstate-compose 1.5.0, while lifecycle
// 2.11.1 and navigation3 1.2.2 require 1.4.0 and compose-ui alone
// asks for savedstate-compose 1.3.0 / savedstate-ktx 1.3.1. Forcing
// 1.4.0 ran Compose's saveable/feedback composition against an older
// SavedState than it was built for.
//
// Align instead of forcing: constraints raise any family member that
// enters a graph to the catalog version (1.5.0, the highest version
// any consumer requires) without adding the dependency where it is
// absent and without overriding a future higher requirement.
// savedstate-ktx is included because its pre-1.4 artifacts contain
// classes that moved into savedstate-android; leaving ktx at 1.3.1
// beside savedstate 1.5.0 would duplicate them.
val savedstateVersion = libs.versions.savedstate.get()
subprojects {
    afterEvaluate {
        // Container projects (:core, :data, :feature) have no
        // implementation configuration to constrain.
        if (configurations.findByName("implementation") == null) {
            return@afterEvaluate
        }
        dependencies.constraints {
            listOf(
                "androidx.savedstate:savedstate",
                "androidx.savedstate:savedstate-android",
                "androidx.savedstate:savedstate-compose",
                "androidx.savedstate:savedstate-compose-android",
                "androidx.savedstate:savedstate-ktx",
            ).forEach { module ->
                add("implementation", "$module:$savedstateVersion") {
                    because(
                        "Align the SavedState family on the version " +
                            "compose 1.13.1 requires; see root build file",
                    )
                }
            }
        }
    }
}
