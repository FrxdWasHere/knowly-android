package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionTest {
    private fun mc(id: String, answer: String = "H2O", difficulty: Difficulty = Difficulty.EASY) =
        Question(
            id = QuestionId(id),
            type = QuestionType.MULTIPLE_CHOICE,
            question = "Synthetic",
            answer = answer,
            difficulty = difficulty,
            options = listOf("H2O", "CO2"),
            concept = "chemistry",
        )

    @Test fun studyFlowPresentAnswerGradeNextComplete() {
        var state = startSession(SessionMode.STUDY, listOf(mc("q1"), mc("q2")), nowMs = 1_000L)
        assertEquals(SessionPhase.PRESENTING, state.phase)
        assertEquals(QuestionId("q1"), state.currentQuestion?.id)

        state = reduceSession(
            state,
            SessionEvent.Answer("e1", AnswerSubmission.Text("H2O"), timeMs = 2_000L),
            nowMs = 3_000L,
        )
        assertEquals(SessionPhase.FEEDBACK, state.phase)
        assertEquals(1, state.answers.size)
        assertTrue(state.answers[0].correct)
        assertEquals(10, state.xpEarned)
        assertEquals(1, state.combo)
        // Correct MC is never "easy" from outcome; scheduled good -> 1 day.
        assertEquals(SrsGrade.GOOD, state.answers[0].srsGrade)
        assertEquals(1.0, state.srsCards.getValue(QuestionId("q1")).intervalDays, 1e-9)

        state = reduceSession(state, SessionEvent.Next, nowMs = 4_000L)
        assertEquals(SessionPhase.PRESENTING, state.phase)
        assertEquals(QuestionId("q2"), state.currentQuestion?.id)

        state = reduceSession(
            state,
            SessionEvent.Answer("e2", AnswerSubmission.Text("CO2"), timeMs = 2_000L),
            nowMs = 6_000L,
        )
        assertEquals(0, state.combo)
        assertEquals(10, state.xpEarned)
        assertEquals(SrsGrade.AGAIN, state.answers[1].srsGrade)
        // Again: due in the 10-minute learning step, ease 2.5 -> 2.3.
        val againCard = state.srsCards.getValue(QuestionId("q2"))
        assertEquals(6_000L + 600_000L, againCard.dueMs)
        assertEquals(2.3, againCard.ease, 1e-9)

        state = reduceSession(state, SessionEvent.Next, nowMs = 7_000L)
        assertEquals(SessionPhase.COMPLETE, state.phase)
        assertNull(state.currentQuestion)
        val summary = state.summary()
        assertEquals(2, summary.total)
        assertEquals(2, summary.answered)
        assertEquals(1, summary.correct)
        assertEquals(1, summary.incorrect)
        assertEquals(50.0, summary.accuracyPercent, 1e-9)
        assertEquals(6_000L, summary.durationMs)
    }

    @Test fun answerCommitIsIdempotent() {
        var state = startSession(SessionMode.QUIZ, listOf(mc("q1"), mc("q2")), nowMs = 0L)
        val event = SessionEvent.Answer("e1", AnswerSubmission.Text("H2O"))
        state = reduceSession(state, event, nowMs = 100L)
        // Replay of the same event, and a different event in FEEDBACK: no-ops.
        assertEquals(state, reduceSession(state, event, nowMs = 200L))
        assertEquals(
            state,
            reduceSession(state, SessionEvent.Answer("e-other", AnswerSubmission.Text("CO2")), 200L),
        )
        assertEquals(10, state.xpEarned)
        assertEquals(1, state.answers.size)
    }

    @Test fun skipResetsComboAndDoesNotSchedule() {
        var state = startSession(SessionMode.STUDY, listOf(mc("q1"), mc("q2")), nowMs = 0L)
        state = reduceSession(state, SessionEvent.Answer("e1", AnswerSubmission.Text("H2O")), 100L)
        state = reduceSession(state, SessionEvent.Next, 200L)
        state = reduceSession(state, SessionEvent.Skip("e2"), 300L)
        assertEquals(0, state.combo)
        assertTrue(state.answers[1].skipped)
        assertNull(state.answers[1].srsGrade)
        assertTrue(QuestionId("q2") !in state.srsCards)
        state = reduceSession(state, SessionEvent.Next, 400L)
        val summary = state.summary()
        assertEquals(1, summary.answered)
        assertEquals(1, summary.skipped)
        // #109: skip is a blank — 1 correct of 2 asked scores 50%.
        assertEquals(50.0, summary.accuracyPercent, 1e-9)
    }

    @Test fun comboMultiplierAppliesFromPreAnswerCombo() {
        val questions = (1..4).map { mc("q$it") }
        var state = startSession(SessionMode.QUIZ, questions, nowMs = 0L)
        for (i in 1..4) {
            state = reduceSession(
                state,
                SessionEvent.Answer("e$i", AnswerSubmission.Text("H2O")),
                nowMs = i * 100L,
            )
            state = reduceSession(state, SessionEvent.Next, nowMs = i * 100L + 50L)
        }
        // Combos before each answer: 0,1,2,3 -> 10+10+10+15.
        assertEquals(45, state.xpEarned)
        assertEquals(4, state.bestCombo)
        assertTrue(state.isComplete)
    }

    @Test fun reviewSelfGradeDrivesCorrectnessXpAndSchedule() {
        val card = Question(
            id = QuestionId("q1"),
            type = QuestionType.FLASHCARD,
            question = "Capital?",
            answer = "Maynila",
            difficulty = Difficulty.HARD,
        )
        var state = startSession(SessionMode.REVIEW, listOf(card), nowMs = 0L)
        state = reduceSession(
            state,
            SessionEvent.Answer(
                "e1",
                AnswerSubmission.SelfGrade(remembered = true),
                selfGrade = SrsGrade.HARD,
            ),
            nowMs = 1_000L,
        )
        assertTrue(state.answers[0].correct)
        // Review hard on a hard card: round(14 / 2) = 7.
        assertEquals(7, state.xpEarned)
        assertEquals(SrsGrade.HARD, state.answers[0].srsGrade)
        assertEquals(2.35, state.srsCards.getValue(QuestionId("q1")).ease, 1e-9)
    }

    @Test fun flashcardTypedAnswerNeverPassesInSession() {
        val card = Question(
            id = QuestionId("q1"),
            type = QuestionType.FLASHCARD,
            question = "Capital?",
            answer = "Maynila",
        )
        var state = startSession(SessionMode.STUDY, listOf(card), nowMs = 0L)
        state = reduceSession(
            state,
            SessionEvent.Answer("e1", AnswerSubmission.Text("Maynila"), timeMs = 100L),
            nowMs = 100L,
        )
        assertEquals(false, state.answers[0].correct)
        assertEquals(0, state.xpEarned)
    }

    @Test fun emptySessionCompletesImmediatelyAndNextIsNoOp() {
        val state = startSession(SessionMode.STUDY, emptyList(), nowMs = 42L)
        assertTrue(state.isComplete)
        assertEquals(42L, state.completedAtMs)
        assertEquals(state, reduceSession(state, SessionEvent.Next, 99L))
        assertEquals(
            state,
            reduceSession(state, SessionEvent.Answer("e1", AnswerSubmission.Text("x")), 99L),
        )
    }

    @Test fun retryOfAgainCardIsNotRegraded() {
        // Same question presented twice (study retry): the second, correct
        // attempt must not promote the card out of its relearning step.
        val question = mc("q1")
        var state = startSession(SessionMode.STUDY, listOf(question, question), nowMs = 0L)
        state = reduceSession(state, SessionEvent.Answer("e1", AnswerSubmission.Text("CO2")), 100L)
        val afterAgain = state.srsCards.getValue(QuestionId("q1"))
        state = reduceSession(state, SessionEvent.Next, 200L)
        state = reduceSession(state, SessionEvent.Answer("e2", AnswerSubmission.Text("H2O")), 300L)
        assertTrue(state.answers[1].correct)
        assertNull(state.answers[1].srsGrade)
        assertEquals(afterAgain, state.srsCards.getValue(QuestionId("q1")))
    }

    @Test fun structuredTypesGradeThroughSession() {
        val matching = Question(
            id = QuestionId("q1"),
            type = QuestionType.MATCHING,
            question = "Match",
            answer = "H => Hydrogen | O => Oxygen",
            pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen")),
        )
        var state = startSession(SessionMode.STUDY, listOf(matching), nowMs = 0L)
        state = reduceSession(
            state,
            SessionEvent.Answer(
                "e1",
                AnswerSubmission.Pairs(
                    listOf(MatchPair("O", "Oxygen"), MatchPair("H", "Hydrogen")),
                ),
            ),
            nowMs = 100L,
        )
        assertTrue(state.answers[0].correct)
    }
}
