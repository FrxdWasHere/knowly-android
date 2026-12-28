package io.github.frxdwashere.knowly.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile generation journey (Track AF scaffold).
 *
 * DEVICE RUN IS FRED-GATED: generation needs a physical API 28+
 * device (his Infinix; no factory reset, ever) and is driven by
 *   ./gradlew :app:generateBaselineProfile
 * which installs the releaseProfile app + this harness, runs this
 * journey, and writes the profile into app/src/main/generated/
 * baselineProfiles/ (saveInSrc). Until that session happens there
 * is deliberately NO committed profile: a hand-written or empty
 * profile would be fake evidence (docs/PERFORMANCE.md).
 *
 * The journey covers the startup critical path only: process start,
 * Application/MainActivity onCreate (trace sections in
 * StartupTrace.kt), first composition, and the shell settling past
 * loading. It deliberately does not sign in, tap through
 * onboarding, or open user data: the profile must be generatable on
 * a fresh install with no account and no network, and must not
 * depend on Fred's library contents. Scroll/study journeys can be
 * added once a first profile exists and the A/B startup benchmark
 * shows what it bought.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val baselineProfileRule = BaselineProfileRule()

    @Test
    fun generate() {
        baselineProfileRule.collect(
            packageName = TARGET_PACKAGE,
            // Include the app's own classes; library classes that
            // run during startup (Compose, Hilt, Room) are captured
            // by the same run and filtered by the plugin defaults.
            includeInStartupProfile = true,
        ) {
            pressHome()
            startActivityAndWait()
            device.waitForIdle(IDLE_TIMEOUT_MS)
            // One scroll gesture over the first surface so lazy-list
            // and paper-background draw paths that only run once
            // content is on screen are part of the profile. The
            // gesture is content-agnostic (login, onboarding, or
            // Home all tolerate it) and needs no account.
            val width = device.displayWidth
            val height = device.displayHeight
            device.swipe(
                width / 2,
                (height * 3) / 4,
                width / 2,
                height / 4,
                SWIPE_STEPS,
            )
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    private companion object {
        const val IDLE_TIMEOUT_MS = 5_000L
        const val SWIPE_STEPS = 10
    }
}
