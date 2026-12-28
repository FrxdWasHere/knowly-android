package io.github.frxdwashere.knowly.benchmark

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold/warm startup Macrobenchmarks (Track AF scaffold).
 *
 * DEVICE RUN IS FRED-GATED: these tests only produce evidence on a
 * physical device (his Infinix Note 50 Pro) against the
 * releaseProfile build. CI compiles/packages this module only;
 * emulator numbers are skipped by build config
 * (`skipBenchmarksOnEmulator`) and must never be quoted as device
 * feel. See docs/PERFORMANCE.md for the gated session runbook.
 *
 * CompilationMode.None vs BaselineProfile is the A/B that proves a
 * generated profile actually helps once one exists; until then the
 * BaselineProfile variant measures the (empty) shipped profile and
 * is expected to match None within noise.
 */
@RunWith(AndroidJUnit4::class)
class StartupBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartupNoCompilation() = startup(
        compilationMode = CompilationMode.None(),
        startupMode = StartupMode.COLD,
    )

    @Test
    fun coldStartupBaselineProfile() = startup(
        compilationMode = CompilationMode.Partial(
            baselineProfileMode = BaselineProfileMode.UseIfAvailable,
        ),
        startupMode = StartupMode.COLD,
    )

    @Test
    fun warmStartupNoCompilation() = startup(
        compilationMode = CompilationMode.None(),
        startupMode = StartupMode.WARM,
    )

    private fun startup(
        compilationMode: CompilationMode,
        startupMode: StartupMode,
    ) {
        benchmarkRule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = STARTUP_METRICS,
            compilationMode = compilationMode,
            startupMode = startupMode,
            iterations = 5,
            setupBlock = {
                // Start from the launcher every iteration so the
                // measurement is process start, not task resume.
                pressHome()
            },
        ) {
            startActivityAndWait()
            // The shell shows a branded loading surface until
            // settings/profile/library have loaded; idle alone can
            // fire between frames of that surface. Wait for the
            // window to settle so time-to-initial-display covers
            // the first real content, not just the splash frame.
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    private companion object {
        const val IDLE_TIMEOUT_MS = 5_000L
    }
}
