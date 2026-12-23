package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web #109 Phase 11 clause pass, Android equivalents. */
class Phase11ClauseTest {

    @Test fun lapsedCardGraduatesBelowNewCard() {
        val lapsed = SrsCard(
            ease = 2.3, intervalDays = 0.0, dueMs = 0L, reps = 3,
            lapses = 1, lastReviewedMs = 0L, streak = 0,
        )
        assertEquals(1.0, previewIntervalDays(lapsed, SrsGrade.GOOD), 1e-9)
        assertEquals(2.0, previewIntervalDays(lapsed, SrsGrade.EASY), 1e-9)
        // Interval-1 learning card keeps the old 3/5 step.
        val learning = lapsed.copy(intervalDays = 1.0)
        assertEquals(3.0, previewIntervalDays(learning, SrsGrade.GOOD), 1e-9)
        assertEquals(5.0, previewIntervalDays(learning, SrsGrade.EASY), 1e-9)
    }

    @Test fun fractionAnswerIsItsValue() {
        assertEquals(0.5, parseNumericAnswer("1/2"), 1e-9)
        assertEquals(0.5, parseNumericAnswer(" 2 / 4 "), 1e-9)
        assertEquals(-0.25, parseNumericAnswer("-1/4"), 1e-9)
        assertEquals(72.0, parseNumericAnswer("72 km/h"), 1e-9)
        assertEquals(1.0, parseNumericAnswer("1/0"), 1e-9)
    }

    @Test fun skipsAreBlanksInScoreAndPerfect() {
        assertEquals(3, quizScorePercentage(1, 30))
        // 12.5% tie rounds half-up (web Math.round), not to even.
        assertEquals(13, quizScorePercentage(1, 8))
        assertEquals(100, quizScorePercentage(30, 30))
        assertEquals(0, quizScorePercentage(0, 0))
        val progress = Progress().applySession(
            SessionTotals(
                answered = 1, correct = 1, skipped = 29, xpEarned = 10,
                accuracyPercent = quizScorePercentage(1, 30).toDouble(),
                isQuiz = true, sessionId = "phase11-skip",
            ),
            today = "2026-12-22", yesterday = "2026-12-21", hourOfDay = 12,
        )
        assertEquals(0, progress.perfectQuizzes)
        assertEquals(1, progress.quizzesCompleted)
    }

    @Test fun streakDecaysOnDisplay() {
        val stale = Progress(streak = 30, lastStudyDay = "2026-11-01")
        assertEquals(0, currentStreak(stale, "2026-12-22", "2026-12-21"))
        val yesterday = Progress(streak = 30, lastStudyDay = "2026-12-21")
        assertEquals(30, currentStreak(yesterday, "2026-12-22", "2026-12-21"))
        assertEquals(
            0,
            currentStreak(Progress(streak = 5), "2026-12-22", "2026-12-21"),
        )
    }

    @Test fun intervalLabelUsesConfiguredLearningStep() {
        assertEquals("25m", formatInterval(0.0, 25.0))
        assertEquals("10m", formatInterval(0.0))
        assertEquals("1d", formatInterval(1.0, 25.0))
        assertTrue(formatInterval(90.0).endsWith("mo"))
    }
}
