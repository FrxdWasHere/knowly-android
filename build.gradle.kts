// Plugin aliases only, apply false. Versions live in gradle/libs.versions.toml.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baseline.profile) apply false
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

// Lint baseline ratchet (Track AF, 2026-12-28).
//
// Fresh lintDebug across the Android library modules (app/social
// excluded while that track's WIP string broke resource merging)
// reported 84 warnings; the top category by far was
// PluralsCandidate (48 of 84, in :feature:home/:feature:create/
// :feature:notebooks/:feature:print). Most are false positives or
// invariant forms lint cannot tell apart from real plural bugs:
// ordinal locator labels ("Branch %1$d label"), "%1$d due/new"
// adjective counts, "%1$d of %2$d correct", percent/per-page. A
// minority are real ("In %1$d days", "%1$d pages", "%1$d sources")
// and need <plurals> + pluralStringResource conversions in their
// owning feature modules, with Filipino quantity forms.
//
// Until those conversions land, the existing PluralsCandidate
// warnings are recorded in each affected module's
// lint-baseline.xml (pruned to that one check; every other warning
// category stays visible and unbaselined). The baseline is a
// ratchet, not a mute: a NEW PluralsCandidate warning is not in
// the baseline and reports normally, and converting a baselined
// string to <plurals> should delete its baseline entry in the
// same change. Do not regenerate baselines wholesale
// (updateLintBaseline) without re-pruning to PluralsCandidate and
// reviewing the diff; that would silently baseline every other
// category too.
subprojects {
    val baselineFile = file("lint-baseline.xml")
    if (!baselineFile.exists()) {
        return@subprojects
    }
    pluginManager.withPlugin("com.android.application") {
        extensions.configure<com.android.build.api.dsl.ApplicationExtension> {
            lint {
                baseline = baselineFile
            }
        }
    }
    pluginManager.withPlugin("com.android.library") {
        extensions.configure<com.android.build.api.dsl.LibraryExtension> {
            lint {
                baseline = baselineFile
            }
        }
    }
    pluginManager.withPlugin("com.android.test") {
        extensions.configure<com.android.build.api.dsl.TestExtension> {
            lint {
                baseline = baselineFile
            }
        }
    }
}
