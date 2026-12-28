package io.github.frxdwashere.knowly.benchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.Metric
import androidx.benchmark.macro.StartupTimingMetric

/**
 * Shared benchmark constants (Track AF). [TARGET_PACKAGE] must match
 * `applicationId` in app/build.gradle.kts and `targetPackageId` in
 * benchmark/build.gradle.kts; there is no compile-time link between
 * the test harness and the app, so a rename must update all three.
 */
const val TARGET_PACKAGE: String = "io.github.frxdwashere.knowly"

/**
 * Startup metrics for every journey: time to initial/full display
 * plus frame timing for the first frames after launch. Memory and
 * power metrics are deliberately absent — they need longer, noisier
 * device sessions and are not part of the first gated run.
 */
val STARTUP_METRICS: List<Metric> = listOf(
    StartupTimingMetric(),
    FrameTimingMetric(),
)
