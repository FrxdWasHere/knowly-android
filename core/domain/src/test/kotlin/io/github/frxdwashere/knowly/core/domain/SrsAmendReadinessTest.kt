package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsGrade
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Amend-grade restoration + exam-readiness planner (web F125/F128, #109). */
class SrsAmendReadinessTest {

    private val zone: ZoneId = ZoneId.of("Asia/Manila")
    private fun ms(date: LocalDate): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun amendAgainToGoodRestoresLapseEaseAndReps() {
        // Card as stored AFTER an again: ease 2.3, interval 0, lapse in.
        val afterMiss = SrsCard(
            ease = 2.3, intervalDays = 0.0, dueMs = 1_000L, reps = 4,
            lapses = 2, lastReviewedMs = 0L, streak = 0,
        )
        val amended = amendSrsGrade(afterMiss, SrsGrade.AGAIN, SrsGrade.GOOD, nowMs = 10_000L)
        // Ease delta reversed (2.3 + 0.2), lapse removed, reps not stacked:
        // restored reps 3, re-grade makes 4 — same as before the amend.
        assertEquals(2.5, amended.ease, 1e-9)
        assertEquals(1, amended.lapses)
        assertEquals(4, amended.reps)
        // Phase 11: restored interval 1 -> Good takes the 3d learning step,
        // not the 1d just-lapsed graduation a real lapse would get.
        assertEquals(3.0, amended.intervalDays, 1e-9)
        assertEquals(10_000L + 3 * DAY_MS, amended.dueMs)
        // Streak cannot be restored exactly; stays honest (0 + this grade).
        assertEquals(1, amended.streak)
    }

    @Test fun amendEasyToHardReversesEaseBonus() {
        val afterEasy = SrsCard(
            ease = 2.62, intervalDays = 5.0, dueMs = 0L, reps = 2,
            lapses = 0, lastReviewedMs = 0L, streak = 2,
        )
        val amended = amendSrsGrade(afterEasy, SrsGrade.EASY, SrsGrade.HARD, nowMs = 0L)
        // Restored ease 2.5, Hard -0.15 -> 2.35; reps 2 (not 3).
        assertEquals(2.35, amended.ease, 1e-9)
        assertEquals(2, amended.reps)
        assertEquals(0, amended.lapses)
    }

    @Test fun amendNeverGoesNegative() {
        val card = SrsCard(ease = 1.3, intervalDays = 0.0, reps = 0, lapses = 0, streak = 0)
        val amended = amendSrsGrade(card, SrsGrade.AGAIN, SrsGrade.GOOD, nowMs = 0L)
        assertTrue(amended.reps >= 0)
        assertEquals(0, amended.lapses)
        assertTrue(amended.ease in 1.3..3.0)
    }

    @Test fun readinessCountsDueBeforeExamAndNewCards() {
        val today = LocalDate.of(2026, 12, 22)
        val exam = today.plusDays(4)
        val items = listOf(
            // new (due now)
            ReadinessItem("d1", "Bio", concept = "Cells"),
            // due before exam, weak
            ReadinessItem("d1", "Bio", concept = "Cells", dueMs = ms(today.plusDays(2)), weak = true),
            // due after exam: not workload
            ReadinessItem("d1", "Bio", dueMs = ms(today.plusDays(9))),
            // suspended: excluded even though due
            ReadinessItem("d1", "Bio", dueMs = ms(today), suspended = true),
            ReadinessItem("d2", "Chem", concept = "Bonds", dueMs = ms(today), weak = true),
        )
        val plan = examReadiness(items, ms(exam), ms(today), dailyCapacity = 30, zoneId = zone)
        assertEquals(4, plan.daysLeft)
        assertEquals(3, plan.workload)
        assertEquals(1, plan.cardsPerDay) // ceil(3 / 5)
        assertTrue(plan.onTrack)
        assertEquals("d1", plan.perDeck.first().deckId)
        assertEquals(2, plan.perDeck.first().workload)
        assertEquals(listOf("Cells" to 1), plan.perDeck.first().draggingConcepts)
    }

    @Test fun readinessCapacityIsOneSharedBudget() {
        // Phase 11: two 30-card decks at 30/day, exam today. Each deck
        // alone fits; the learner owes 60 in a day, so NOT on track.
        val today = LocalDate.of(2026, 12, 22)
        val items = (1..30).map { ReadinessItem("d1", "Bio") } +
            (1..30).map { ReadinessItem("d2", "Chem") }
        val plan = examReadiness(items, ms(today), ms(today), dailyCapacity = 30, zoneId = zone)
        assertEquals(0, plan.daysLeft)
        assertEquals(60, plan.workload)
        assertEquals(60, plan.cardsPerDay)
        assertFalse(plan.onTrack)
        assertEquals(ms(today.plusDays(1)), plan.readyOnMs)
        // Per-deck pace still shows each deck clearing today alone.
        assertTrue(plan.perDeck.all { it.onTrack })
    }

    @Test fun readinessPastExamBehavesLikeTodayAndEmptyIsReady() {
        val today = LocalDate.of(2026, 12, 22)
        val plan = examReadiness(
            listOf(ReadinessItem("d1", "Bio")),
            ms(today.minusDays(3)), ms(today), dailyCapacity = 30, zoneId = zone,
        )
        assertEquals(0, plan.daysLeft)
        assertEquals(1, plan.workload)
        val empty = examReadiness(emptyList(), ms(today.plusDays(2)), ms(today), zoneId = zone)
        assertEquals(0, empty.workload)
        assertEquals(0, empty.cardsPerDay)
        assertTrue(empty.onTrack)
    }

    @Test fun weakCardMatchesWeb() {
        assertFalse(isWeakCard(null))
        assertFalse(isWeakCard(SrsCard(reps = 0, lapses = 3)))
        assertTrue(isWeakCard(SrsCard(reps = 1, lapses = 1, ease = 2.5, streak = 1)))
        assertTrue(isWeakCard(SrsCard(reps = 1, lapses = 0, ease = 2.39, streak = 1)))
        assertTrue(isWeakCard(SrsCard(reps = 1, lapses = 0, ease = 2.5, streak = 0)))
        assertFalse(isWeakCard(SrsCard(reps = 1, lapses = 0, ease = 2.5, streak = 1)))
    }

    @Test fun sessionAmendFlipsMissWithoutStacking() {
        val q = Question(
            id = QuestionId("q1"), type = QuestionType.MULTIPLE_CHOICE,
            question = "Synthetic", answer = "H2O",
            difficulty = Difficulty.EASY, options = listOf("H2O", "CO2"),
            concept = "chemistry",
        )
        var state = startSession(SessionMode.STUDY, listOf(q), nowMs = 0L)
        state = reduceSession(
            state,
            SessionEvent.Answer("e1", AnswerSubmission.Text("CO2")),
            nowMs = 1_000L,
        )
        assertFalse(state.answers[0].correct)
        assertEquals(SrsGrade.AGAIN, state.answers[0].srsGrade)
        assertEquals(1, state.srsCards.getValue(QuestionId("q1")).lapses)

        state = reduceSession(state, SessionEvent.AmendLast(), nowMs = 2_000L)
        val answer = state.answers[0]
        assertTrue(answer.correct)
        assertTrue(answer.amended)
        assertEquals(SrsGrade.GOOD, answer.srsGrade)
        assertEquals(10, answer.xpEarned)
        assertEquals(10, state.xpEarned)
        assertEquals(1, state.combo)
        val card = state.srsCards.getValue(QuestionId("q1"))
        assertEquals(0, card.lapses)
        assertEquals(1, card.reps) // amended, not stacked to 2
        assertEquals(2.5, card.ease, 1e-9)
        // Restored reps 0: Good graduates a new card to 1d (web schedule
        // checks reps==0 before the interval-1 learning step).
        assertEquals(1.0, card.intervalDays, 1e-9)
        // Second amend is a no-op; summary counts it correct.
        assertEquals(state, reduceSession(state, SessionEvent.AmendLast(), nowMs = 3_000L))
        val summary = reduceSession(state, SessionEvent.Next, nowMs = 4_000L).summary()
        assertEquals(1, summary.correct)
        assertEquals(0, summary.incorrect)
    }

    @Test fun sessionAmendRefusesSkipAndCorrect() {
        val q = Question(
            id = QuestionId("q1"), type = QuestionType.MULTIPLE_CHOICE,
            question = "Synthetic", answer = "H2O",
            options = listOf("H2O", "CO2"),
        )
        var skipped = startSession(SessionMode.STUDY, listOf(q), nowMs = 0L)
        skipped = reduceSession(
            skipped, SessionEvent.Skip("e1"), nowMs = 1_000L,
        )
        assertEquals(
            skipped,
            reduceSession(skipped, SessionEvent.AmendLast(), nowMs = 2_000L),
        )
        var correct = startSession(SessionMode.STUDY, listOf(q), nowMs = 0L)
        correct = reduceSession(
            correct,
            SessionEvent.Answer("e1", AnswerSubmission.Text("H2O")),
            nowMs = 1_000L,
        )
        assertEquals(
            correct,
            reduceSession(correct, SessionEvent.AmendLast(), nowMs = 2_000L),
        )
    }
}
