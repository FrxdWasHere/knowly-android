package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.core.model.SrsStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4 Slice B regressions: H6 first-attempt XP/totals + applySession
 * idempotency, M10 hostile XP/ease/time, M13 shuffle derangement and
 * slot distribution, M9 TF presentation.
 */
class SessionHardeningTest {

    private fun mc(id: String, difficulty: Difficulty = Difficulty.EASY) = Question(
        id = QuestionId(id),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "Synthetic $id",
        answer = "H2O",
        difficulty = difficulty,
        options = listOf("H2O", "CO2", "O2", "NaCl"),
        concept = "chemistry",
    )

    private fun answer(
        state: SessionState,
        eventId: String,
        text: String,
        nowMs: Long,
    ): SessionState {
        val feedback = reduceSession(
            state,
            SessionEvent.Answer(eventId, AnswerSubmission.Text(text), timeMs = 2_000L),
            nowMs = nowMs,
        )
        return reduceSession(feedback, SessionEvent.Next, nowMs = nowMs + 1)
    }

    // ------------------------------------------------------------ H6 session

    @Test fun repeatCorrectCannotFarmXpOrCombo() {
        val question = mc("q1")
        var state = startSession(
            SessionMode.STUDY, listOf(question, question, question),
            sessionId = "s-1", nowMs = 0L,
        )
        state = answer(state, "e1", "H2O", 100L)
        assertEquals(10, state.xpEarned)
        assertEquals(1, state.combo)
        state = answer(state, "e2", "H2O", 200L)
        state = answer(state, "e3", "H2O", 300L)
        // Repeats recorded, but no XP/combo farming.
        assertEquals(3, state.answers.size)
        assertEquals(10, state.xpEarned)
        assertEquals(1, state.combo)
        assertEquals(1, state.bestCombo)
        assertFalse(state.answers[1].firstAttempt)
        assertEquals(0, state.answers[1].xpEarned)
        assertNull(state.answers[1].srsGrade)
        val summary = state.summary()
        assertEquals(1, summary.answered)
        assertEquals(1, summary.correct)
        assertEquals(10, summary.xpEarned)
        val totals = state.totals()
        assertEquals(1, totals.answered)
        assertEquals("s-1", totals.sessionId)
        assertEquals(1, totals.conceptStats.getValue("chemistry").total)
    }

    @Test fun correctThenWrongRepeatCannotOverwriteSchedule() {
        val question = mc("q1")
        var state = startSession(SessionMode.STUDY, listOf(question, question), nowMs = 0L)
        state = answer(state, "e1", "H2O", 100L)
        val goodCard = state.srsCards.getValue(QuestionId("q1"))
        assertEquals(SrsGrade.GOOD, state.answers[0].srsGrade)
        assertEquals(1.0, goodCard.intervalDays, 1e-9)

        state = answer(state, "e2", "CO2", 200L)
        assertFalse(state.answers[1].correct)
        assertNull(state.answers[1].srsGrade)
        // Schedule untouched: no AGAIN overwrite, no ease drop, no lapse.
        assertEquals(goodCard, state.srsCards.getValue(QuestionId("q1")))
        // Combo neither farmed nor broken by the repeat.
        assertEquals(1, state.combo)
        val summary = state.summary()
        assertEquals(1, summary.answered)
        assertEquals(0, summary.incorrect)
    }

    @Test fun wrongThenCorrectRetryEarnsNothingAndKeepsAgain() {
        val question = mc("q1")
        var state = startSession(SessionMode.STUDY, listOf(question, question), nowMs = 0L)
        state = answer(state, "e1", "CO2", 100L)
        val againCard = state.srsCards.getValue(QuestionId("q1"))
        state = answer(state, "e2", "H2O", 200L)
        assertTrue(state.answers[1].correct)
        assertEquals(0, state.xpEarned)
        assertEquals(againCard, state.srsCards.getValue(QuestionId("q1")))
    }

    @Test fun blankEventIdIsRejected() {
        val state = startSession(SessionMode.STUDY, listOf(mc("q1")), nowMs = 0L)
        assertEquals(
            state,
            reduceSession(
                state,
                SessionEvent.Answer("", AnswerSubmission.Text("H2O")),
                nowMs = 100L,
            ),
        )
    }

    // ------------------------------------------------------------ H6 applySession

    private fun totals(sessionId: String) = SessionTotals(
        answered = 4, correct = 3, skipped = 1, xpEarned = 40,
        durationMs = 60_000L, bestCombo = 3, accuracyPercent = 75.0,
        isQuiz = true, sessionId = sessionId,
    )

    @Test fun applySessionReplayIsNoOp() {
        val before = Progress(xp = 90, lifetimeXp = 90, streak = 3, lastStudyDay = "2026-12-18")
        val once = before.applySession(totals("sess-1"), "2026-12-19", "2026-12-18", hourOfDay = 10)
        assertEquals(130L, once.xp)
        assertEquals(4, once.streak)
        assertEquals(1, once.quizzesCompleted)
        // Process-death replay of the same finish: identical progress.
        val twice = once.applySession(totals("sess-1"), "2026-12-19", "2026-12-18", hourOfDay = 10)
        assertEquals(once, twice)
        // A genuinely new session still applies.
        val thrice = twice.applySession(totals("sess-2"), "2026-12-19", "2026-12-18", hourOfDay = 10)
        assertEquals(170L, thrice.xp)
        assertEquals(2, thrice.quizzesCompleted)
        assertEquals(4, thrice.streak)
    }

    @Test fun emptyAndAllSkippedSessionsEarnNoStreakOrQuizCredit() {
        val before = Progress(xp = 10, lifetimeXp = 10, streak = 2, lastStudyDay = "2026-12-18")
        val empty = before.applySession(
            SessionTotals(
                answered = 0, correct = 0, skipped = 0, xpEarned = 0,
                isQuiz = true, sessionId = "empty-1",
            ),
            "2026-12-19", "2026-12-18", hourOfDay = 2,
        )
        assertEquals(2, empty.streak)
        assertEquals("2026-12-18", empty.lastStudyDay)
        assertEquals(0, empty.quizzesCompleted)
        assertFalse(empty.nightOwl)
        assertTrue(empty.studyDays.isEmpty())
        // Token recorded: replaying the empty finish is also a no-op.
        assertEquals(
            empty,
            empty.applySession(
                SessionTotals(0, 0, 0, 0, isQuiz = true, sessionId = "empty-1"),
                "2026-12-19", "2026-12-18", hourOfDay = 2,
            ),
        )

        val allSkipped = before.applySession(
            SessionTotals(
                answered = 0, correct = 0, skipped = 5, xpEarned = 0,
                isQuiz = true, sessionId = "skip-1",
            ),
            "2026-12-19", "2026-12-18", hourOfDay = 5,
        )
        assertEquals(2, allSkipped.streak)
        assertEquals(0, allSkipped.quizzesCompleted)
        assertEquals(0, allSkipped.perfectQuizzes)
        assertFalse(allSkipped.earlyBird)
    }

    @Test fun hostileTotalsAndProgressAreSanitised() {
        val before = Progress(
            xp = -500, lifetimeXp = Long.MAX_VALUE - 10, streak = -3,
            bestAccuracy = Double.NaN,
        )
        val after = before.applySession(
            SessionTotals(
                answered = 2, correct = 99, skipped = -1, xpEarned = 40,
                durationMs = -5L, bestCombo = -2, accuracyPercent = Double.NaN,
                sessionId = "hostile-1",
            ),
            "2026-12-19", "2026-12-18", hourOfDay = 99,
        )
        assertEquals(40L, after.xp)
        assertEquals(Long.MAX_VALUE, after.lifetimeXp)
        assertEquals(2, after.totalCorrect)
        assertEquals(0, after.totalIncorrect)
        assertEquals(0, after.totalSkipped)
        assertEquals(0L, after.studyTimeMs)
        assertEquals(0.0, after.bestAccuracy, 1e-9)
        assertEquals(1, after.streak)
    }

    // ------------------------------------------------------------ M10

    @Test fun levelFromXpSaturatesAndSanitises() {
        assertEquals(1, levelFromXp(-1_000L).level)
        assertEquals(0L, levelFromXp(-1_000L).intoLevel)
        // Hostile XP returns promptly with a sane level (structure, no timing).
        val huge = levelFromXp(Long.MAX_VALUE)
        assertTrue(huge.level > 1)
        assertTrue(huge.pct in 0.0..100.0)
        assertEquals(levelFromXp(MAX_LEVEL_XP).level, huge.level)
        // Golden curve untouched for legitimate XP.
        assertEquals(2, levelFromXp(100L).level)
        assertEquals(3, levelFromXp(355L).level)
    }

    @Test fun hostileSrsCardValuesDoNotPropagate() {
        val hostile = SrsCard(
            ease = Double.NaN, intervalDays = Double.NaN, dueMs = 0L,
            reps = 5, lapses = -1, lastReviewedMs = 0L, streak = -2,
        )
        val scheduled = schedule(hostile, SrsGrade.GOOD, nowMs = 1_000L)
        assertTrue(scheduled.ease.isFinite())
        assertTrue(scheduled.ease in 1.3..3.0)
        assertTrue(scheduled.intervalDays.isFinite())
        assertTrue(scheduled.intervalDays >= 0.0)
        assertEquals(0, scheduled.lapses)
        assertEquals(1, scheduled.streak)
        assertEquals(SrsStage.LEARNING, cardStage(hostile))
        val preview = previewIntervalDays(
            hostile.copy(ease = Double.POSITIVE_INFINITY, intervalDays = 1e308),
            SrsGrade.EASY,
        )
        assertTrue(preview.isFinite())
        assertTrue(preview <= 365.0)
    }

    @Test fun unknownAnswerTimeIsNotInstantRecall() {
        assertEquals(
            SrsGrade.GOOD,
            gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 0L, type = QuestionType.FLASHCARD),
        )
        assertEquals(
            SrsGrade.GOOD,
            gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = -100L, type = QuestionType.FLASHCARD),
        )
        assertEquals(
            SrsGrade.EASY,
            gradeFromOutcome(AnswerOutcome.CORRECT, timeMs = 100L, type = QuestionType.FLASHCARD),
        )
    }

    // ------------------------------------------------------------ M13 / M9

    @Test fun orderingAndMatchingAreDerangedAcrossSeeds() {
        val ordering = mc("q1").copy(
            type = QuestionType.ORDERING,
            items = listOf("first", "second"),
        )
        for (seed in 0 until 200) {
            assertEquals(
                "seed=$seed",
                listOf("second", "first"),
                present(ordering, seed).items,
            )
        }
        val matching = mc("q1").copy(
            type = QuestionType.MATCHING,
            pairs = listOf(
                MatchPair("H", "Hydrogen"),
                MatchPair("O", "Oxygen"),
            ),
        )
        for (seed in 0 until 200) {
            val presented = present(matching, seed)
            val correctRight = matching.pairs.associate { it.left to it.right }
            presented.matchingLefts.forEachIndexed { i, left ->
                assertTrue(
                    "seed=$seed aligned row",
                    presented.matchingRights[i] != correctRight[left],
                )
            }
            assertEquals(listOf("H", "O"), presented.matchingLefts.sorted())
            assertEquals(
                listOf("Hydrogen", "Oxygen"),
                presented.matchingRights.sorted(),
            )
        }
    }

    @Test fun mcCorrectAnswerSlotDistributionIsBalanced() {
        val question = mc("q1")
        val slots = IntArray(4)
        val trials = 4_000
        for (seed in 0 until trials) {
            val presented = present(question, seed)
            slots[presented.options.indexOf("H2O")]++
        }
        // ~25% per slot (identity-avoidance shifts this only slightly).
        slots.forEachIndexed { slot, count ->
            val share = count.toDouble() / trials
            assertTrue("slot $slot share $share", share in 0.20..0.30)
        }
    }

    @Test fun trueFalsePresentationIgnoresAuthoredOptions() {
        val tf = mc("q1").copy(
            type = QuestionType.TRUE_FALSE,
            answer = "true",
            options = listOf("yes", "no"),
        )
        assertEquals(listOf("true", "false"), present(tf, seed = 42).options)
    }

    @Test fun defaultSeedStillVariesPerQuestion() {
        val questions = (1..8).map { mc("q$it") }
        var state = startSession(SessionMode.STUDY, questions, nowMs = 0L)
        val presentations = mutableListOf<List<String>>()
        repeat(questions.size) { i ->
            presentations += state.currentPresentation()!!.options
            state = answer(state, "e$i", "H2O", nowMs = i * 100L)
        }
        // Not every question dealt the identical shuffle.
        assertTrue(presentations.distinct().size > 1)
    }
}
