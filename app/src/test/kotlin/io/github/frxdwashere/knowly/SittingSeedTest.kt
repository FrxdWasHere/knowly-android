package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.feature.studysystems.ui.StudySurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * Sitting-seed selection in Wave2Screens.kt: the DEMO profile
 * (seeded sample content, and the profile the QA crawl / study
 * smoke drive) must deal the identical queue on every visit and
 * run so the 11-exam-sitting pixel frame is reproducible, while
 * a real profile keeps the wall-clock seed so each visit still
 * shuffles fresh. Pure function, JVM only.
 */
class SittingSeedTest {

    @Test fun demoSeedIgnoresWallClock() {
        val early = sittingSeed(AppProfile.DEMO, StudySurface.EXAM, nowMs = 1_000L)
        val late = sittingSeed(
            AppProfile.DEMO, StudySurface.EXAM, nowMs = 1_767_225_600_000L,
        )
        assertEquals(early, late)
        // EXAM is ordinal 0, so its demo seed is the bare constant.
        assertEquals(DEMO_SITTING_SEED, early)
    }

    @Test fun demoSeedIsSaltedPerSurface() {
        val seeds = StudySurface.entries.map { surface ->
            sittingSeed(AppProfile.DEMO, surface, nowMs = 42L)
        }
        assertEquals(seeds.size, seeds.toSet().size)
        assertNotEquals(
            sittingSeed(AppProfile.DEMO, StudySurface.EXAM, nowMs = 42L),
            sittingSeed(AppProfile.DEMO, StudySurface.CRAM, nowMs = 42L),
        )
    }

    @Test fun demoExamSeedIgnoresWallClockAndIsSaltedPerSite() {
        val seeds = ExamSeedSite.entries.map { site ->
            val early = examSeed(AppProfile.DEMO, site, nowMs = 1_000L)
            val late = examSeed(
                AppProfile.DEMO, site, nowMs = 1_767_225_600_000L,
            )
            assertEquals(early, late)
            early
        }
        // Build / paper / practice / daily-review and each retake
        // deal different presentation shuffles of a shared pool.
        assertEquals(seeds.size, seeds.toSet().size)
        // BUILD is ordinal 0 over the EXAM surface (also ordinal
        // 0), so its demo seed is the bare constant.
        assertEquals(
            DEMO_SITTING_SEED,
            examSeed(AppProfile.DEMO, ExamSeedSite.BUILD, nowMs = 42L),
        )
    }

    @Test fun realExamSeedIsBitIdenticalToOldMaskedWallClock() {
        // The pre-pin ExamsScreens sites all minted
        // (now and 0x7fffffff).toInt(); every site must still do
        // exactly that for a real profile, salt-free.
        for (nowMs in listOf(1_000L, 1_767_225_600_000L, Long.MAX_VALUE)) {
            for (site in ExamSeedSite.entries) {
                assertEquals(
                    (nowMs and 0x7fffffff).toInt(),
                    examSeed(AppProfile.LOCAL, site, nowMs = nowMs),
                )
            }
        }
    }

    @Test fun demoStudySessionSeedIsFixedAndDistinct() {
        // MainActivity's study-session site: DEMO deals
        // sittingSeed under the QUESTION_BANK salt namespace,
        // real profiles keep Random.nextInt() (not asserted here;
        // that branch is inline and unchanged).
        val seed = sittingSeed(
            AppProfile.DEMO, StudySurface.QUESTION_BANK, nowMs = 1_000L,
        )
        assertEquals(
            seed,
            sittingSeed(
                AppProfile.DEMO,
                StudySurface.QUESTION_BANK,
                nowMs = 1_767_225_600_000L,
            ),
        )
        assertNotEquals(
            seed,
            sittingSeed(AppProfile.DEMO, StudySurface.EXAM, nowMs = 1_000L),
        )
    }

    @Test fun realProfileKeepsWallClockSeed() {
        assertEquals(
            1_767_225_600_000L.toInt(),
            sittingSeed(AppProfile.LOCAL, StudySurface.EXAM, nowMs = 1_767_225_600_000L),
        )
        assertNotEquals(
            sittingSeed(AppProfile.LOCAL, StudySurface.EXAM, nowMs = 1_000L),
            sittingSeed(AppProfile.LOCAL, StudySurface.EXAM, nowMs = 2_000L),
        )
        // No per-surface salt for real profiles: same instant, same
        // seed, exactly as the old currentTimeMillis().toInt() sites.
        assertEquals(
            sittingSeed(AppProfile.LOCAL, StudySurface.EXAM, nowMs = 7_000L),
            sittingSeed(AppProfile.LOCAL, StudySurface.ARENA, nowMs = 7_000L),
        )
    }
}
