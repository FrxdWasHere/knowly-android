package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Adversarial data-integrity regressions (wave slice E): corrupt
 * ledgers/counters restored from a damaged backup must not break
 * replay idempotency, wrap counters negative, or crash planners.
 */
class DataIntegrityAdversarialTest {

    private fun mc(id: String) = Question(
        id = QuestionId(id),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "Synthetic $id",
        answer = "H2O",
        difficulty = Difficulty.EASY,
        options = listOf("H2O", "CO2"),
        concept = "chemistry",
    )

    @Test fun paddedLedgerTokenStillBlocksSessionReplay() {
        val before = Progress(
            xp = 100,
            lifetimeXp = 100,
            appliedSessionIds = listOf(" s1 ", "", "s1"),
        )
        val after = before.applySession(
            SessionTotals(
                answered = 1, correct = 1, skipped = 0, xpEarned = 50,
                sessionId = "s1",
            ),
            today = "2026-12-25", yesterday = "2026-12-24", hourOfDay = 10,
        )
        assertEquals(100L, after.xp)
        assertEquals(listOf("s1"), after.appliedSessionIds)
    }

    @Test fun corruptConceptTallyIsRepairedNotCarriedPast100() {
        val before = Progress(
            conceptStats = mapOf("cells" to ConceptStat(correct = 9, total = 4)),
        )
        val after = before.applySession(
            SessionTotals(
                answered = 1, correct = 1, skipped = 0, xpEarned = 0,
                conceptStats = mapOf("cells" to ConceptStat(1, 1)),
                sessionId = "s2",
            ),
            today = "2026-12-25", yesterday = "2026-12-24", hourOfDay = 10,
        )
        assertEquals(ConceptStat(correct = 5, total = 5), after.conceptStats["cells"])
    }

    @Test fun paddedEventIdReplayDoesNotDoubleCount() {
        var state = startSession(
            SessionMode.STUDY, listOf(mc("q1"), mc("q2")),
            sessionId = "s-1", nowMs = 0L,
        )
        state = reduceSession(
            state,
            SessionEvent.Answer("e1", AnswerSubmission.Text("H2O")),
            nowMs = 100L,
        )
        state = reduceSession(state, SessionEvent.Next, nowMs = 101L)
        val replayed = reduceSession(
            state,
            SessionEvent.Answer(" e1 ", AnswerSubmission.Text("H2O")),
            nowMs = 200L,
        )
        assertEquals(state, replayed)
        assertEquals(1, replayed.answers.size)
    }

    @Test fun corruptComboAndXpSaturateInsteadOfWrapping() {
        val state = startSession(
            SessionMode.STUDY, listOf(mc("q1")), sessionId = "s-1", nowMs = 0L,
        ).copy(combo = Int.MAX_VALUE, xpEarned = Int.MAX_VALUE)
        val after = reduceSession(
            state,
            SessionEvent.Answer("e1", AnswerSubmission.Text("H2O")),
            nowMs = 100L,
        )
        assertEquals(Int.MAX_VALUE, after.combo)
        assertEquals(Int.MAX_VALUE, after.xpEarned)
        assertTrue(after.bestCombo >= 0)
    }

    @Test fun amendDoesNotInflateXpFromHostileNegativeStoredXp() {
        var state = startSession(
            SessionMode.STUDY, listOf(mc("q1"), mc("q2")),
            sessionId = "s-1", nowMs = 0L,
        )
        state = reduceSession(
            state,
            SessionEvent.Answer("e1", AnswerSubmission.Text("H2O")),
            nowMs = 100L,
        )
        state = reduceSession(state, SessionEvent.Next, nowMs = 101L)
        state = reduceSession(
            state,
            SessionEvent.Answer("e2", AnswerSubmission.Text("CO2")),
            nowMs = 200L,
        )
        // Corrupt the stored miss as a damaged restore could.
        state = state.copy(
            answers = state.answers.dropLast(1) +
                state.answers.last().copy(xpEarned = -1_000),
        )
        val amended = reduceSession(state, SessionEvent.AmendLast(), nowMs = 300L)
        // 10 (q1) + 10 (amended q2 at combo 1); never 1010+.
        assertEquals(20, amended.xpEarned)
        assertTrue(amended.answers.last().amended)
        // Amending again is a no-op (idempotent).
        assertEquals(
            amended,
            reduceSession(amended, SessionEvent.AmendLast(), nowMs = 400L),
        )
    }

    @Test fun amendCorruptCardStaysFiniteAndNonNegative() {
        val amended = amendSrsGrade(
            card = SrsCard(
                ease = Double.NaN,
                intervalDays = Double.POSITIVE_INFINITY,
                dueMs = 0L,
                reps = -5,
                lapses = -1,
                lastReviewedMs = 0L,
                streak = -2,
            ),
            previousGrade = SrsGrade.AGAIN,
            newGrade = SrsGrade.GOOD,
            nowMs = 0L,
        )
        assertTrue(amended.ease.isFinite() && amended.ease in 1.3..3.0)
        assertTrue(amended.intervalDays.isFinite() && amended.intervalDays >= 0.0)
        assertTrue(amended.reps >= 0 && amended.lapses >= 0 && amended.streak >= 0)
    }

    @Test fun examReadinessSurvivesExtremeEpochValues() {
        val items = listOf(ReadinessItem(deckId = "d", deckTitle = "D"))
        val future = examReadiness(
            items, examDateMs = Long.MAX_VALUE, nowMs = Long.MAX_VALUE,
        )
        assertEquals(0, future.daysLeft)
        assertEquals(1, future.workload)
        val past = examReadiness(
            items, examDateMs = Long.MIN_VALUE, nowMs = Long.MIN_VALUE,
        )
        assertEquals(0, past.daysLeft)
        assertEquals(1, past.workload)
    }
}
