package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SittingEngineTest {
    private val cards = listOf(deck(questions = listOf(mc("a"), mc("b"), mc("c"))))
        .toStudyCards()
    private fun right(card: StudyCard) = AnswerSubmission.Text(card.question.answer)
    private val wrong = AnswerSubmission.Text("nope")

    @Test fun examDraftFlagRevisitSubmitIdempotent() {
        var state = startSitting("exam-1", SittingConfig(SittingMode.EXAM, seed = 5,
            timeLimitMs = 60_000), cards, nowMs = 0)
        state = state.answerCurrent(right(cards[0]), 1_000, "e1") // draft + advance
        assertEquals(1, state.index)
        assertTrue(state.attempts.isEmpty()) // no grading before submit
        state = state.toggleFlag()
        assertTrue(cards[1].key in state.flagged)
        state = state.goTo(0, 2_000).recordDraft(wrong) // change mind
        state = state.goTo(2, 3_000).recordDraft(right(cards[2]))
        val submitted = state.submitExam(4_000)
        assertTrue(submitted.isComplete)
        val result = submitted.result()
        assertEquals(3, result.total)
        assertEquals(1, result.correct)
        assertEquals(1, result.skipped) // b unanswered
        assertEquals(false, result.passed)
        // Re-submit and replay are no-ops; XP counted once.
        assertEquals(submitted, submitted.submitExam(5_000))
        assertEquals(result.xpEarned, submitted.xpEarned)
        assertTrue(result.xpEarned > 0)
        // Exam never moves SRS.
        assertTrue(submitted.updatedSrs.isEmpty())
        assertTrue(submitted.committedAnswers().all { it.second.srsGrade == null })
    }

    @Test fun unchangedDraftIsIdentityNoOp() {
        var state = startSitting("exam-draft", SittingConfig(SittingMode.EXAM),
            cards, nowMs = 0)
        state = state.recordDraft(right(cards[0]))
        // Same draft again: same instance, so the controller can skip
        // re-encoding/saving the snapshot.
        assertSame(state, state.recordDraft(right(cards[0])))
        assertTrue(state.recordDraft(wrong) !== state)
    }

    @Test fun examDeadlineAutoSubmits() {
        var state = startSitting("exam-2", SittingConfig(SittingMode.EXAM,
            timeLimitMs = 10_000), cards, nowMs = 0)
        state = state.recordDraft(right(cards[0]))
        assertFalse(state.tick(9_999).isComplete)
        val done = state.tick(10_000)
        assertTrue(done.isComplete)
        assertEquals(1, done.result().correct)
    }

    @Test fun answersAreShuffledNotAuthoredOrder() {
        val state = startSitting("cram-1", SittingConfig(SittingMode.CRAM, seed = 123),
            cards, nowMs = 0)
        val presented = state.currentPresentation()!!
        assertEquals(cards[0].question.options.toSet(), presented.options.toSet())
        assertNotEquals(cards[0].question.options, presented.options)
    }

    @Test fun cramRequeuesMissesWithoutXpOrSrsFarming() {
        var state = startSitting("cram-2", SittingConfig(SittingMode.CRAM, seed = 1),
            cards.take(1), nowMs = 0)
        state = state.answerCurrent(wrong, 1_000, "e1")
        assertEquals(SittingPhase.FEEDBACK, state.phase)
        state = state.next(2_000)
        assertEquals(SittingPhase.ANSWERING, state.phase) // re-queued
        state = state.answerCurrent(right(cards[0]), 3_000, "e2")
        assertEquals(0, state.xpEarned) // repeat earns nothing
        assertTrue(state.updatedSrs.isEmpty()) // cram never moves SRS
        state = state.next(4_000)
        assertTrue(state.isComplete)
        assertEquals(0, state.result().correct) // first attempt decides
        // Event replay is a no-op.
        val replay = state.answerCurrent(right(cards[0]), 5_000, "e2")
        assertEquals(state.attempts.size, replay.attempts.size)
    }

    @Test fun arenaTimeoutLivesComboAndScore() {
        var state = startSitting("arena-1", SittingConfig(SittingMode.ARENA, seed = 2),
            cards, nowMs = 0)
        state = state.answerCurrent(right(cards[0]), 1_000, "e1", timeMs = 1_000)
        assertEquals(100, state.score)
        assertEquals(1, state.combo)
        state = state.next(2_000)
        state = state.tick(2_000 + 30_000) // per-question timeout
        assertEquals(SittingPhase.FEEDBACK, state.phase)
        assertEquals(2, state.livesLeft)
        assertEquals(0, state.combo)
        assertTrue(state.attempts.last().timedOut)
        // Arena grades SRS for first attempts.
        assertEquals(2, state.updatedSrs.size)
    }

    @Test fun arenaEndsAtZeroLives() {
        var state = startSitting("arena-2",
            SittingConfig(SittingMode.ARENA, seed = 2, lives = 1), cards, nowMs = 0)
        state = state.answerCurrent(wrong, 1_000, "e1").next(2_000)
        assertTrue(state.isComplete)
    }

    @Test fun focusBreakBlocksAnswersAndRollsRounds() {
        val config = SittingConfig(SittingMode.FOCUS, seed = 3,
            focusWorkMs = 60_000, focusBreakMs = 10_000,
            focusLongBreakMs = 30_000, focusRoundsBeforeLongBreak = 2)
        var state = startSitting("focus-1", config, cards, nowMs = 0)
        state = state.tick(60_000)
        assertEquals(SittingPhase.BREAK, state.phase)
        val blocked = state.answerCurrent(right(cards[0]), 61_000, "e1")
        assertTrue(blocked.attempts.isEmpty())
        state = state.tick(70_000)
        assertEquals(SittingPhase.ANSWERING, state.phase)
        assertEquals(2, state.focusRound)
        state = state.tick(130_000) // round 2 ends -> long break
        assertEquals(SittingPhase.BREAK, state.phase)
        assertEquals(160_000L, state.focusPhaseEndsAtMs)
        assertEquals(120_000L, state.focusWorkMsTotal)
    }

    @Test fun focusSkipWork_noCreditAndLengthsSurviveSnapshot() {
        val config = SittingConfig(SittingMode.FOCUS, seed = 3,
            focusWorkMs = 60_000, focusBreakMs = 10_000,
            focusLongBreakMs = 30_000, focusRoundsBeforeLongBreak = 1)
        var state = startSitting("focus-skip", config, cards, nowMs = 0)
        state = state.skipFocusPhase(20_000)
        assertEquals(SittingPhase.BREAK, state.phase)
        // Short break despite roundsBeforeLongBreak = 1.
        assertEquals(30_000L, state.focusPhaseEndsAtMs)
        assertEquals(0, state.focusRoundsCompleted)
        assertEquals(0L, state.focusWorkMsTotal)
        // Custom lengths + completed count survive a snapshot
        // (lengths previously reverted to 25/5/15/4 on restore).
        val restored = decodeSnapshot(state.encodeSnapshot(), cards)!!
        assertEquals(60_000L, restored.config.focusWorkMs)
        assertEquals(10_000L, restored.config.focusBreakMs)
        assertEquals(30_000L, restored.config.focusLongBreakMs)
        assertEquals(1, restored.config.focusRoundsBeforeLongBreak)
        assertEquals(0, restored.focusRoundsCompleted)
        state = state.skipFocusPhase(25_000)
        assertEquals(SittingPhase.ANSWERING, state.phase)
        assertEquals(1, state.focusRound)
        state = state.tick(85_000)
        assertEquals(1, state.focusRoundsCompleted)
        assertEquals(115_000L, state.focusPhaseEndsAtMs)
    }

    @Test fun snapshotRestoreRoundTripsAndDropsDeletedCards() {
        var state = startSitting("exam-3", SittingConfig(SittingMode.EXAM, seed = 9,
            timeLimitMs = 120_000), cards, nowMs = 1_000)
        state = state.recordDraft(AnswerSubmission.Text("right-a | tricky, %text"))
            .toggleFlag().goTo(1, 2_000)
        val restored = decodeSnapshot(state.encodeSnapshot(), cards)!!
        assertEquals(state.sessionId, restored.sessionId)
        assertEquals(state.drafts, restored.drafts)
        assertEquals(state.flagged, restored.flagged)
        assertEquals(1, restored.index)
        assertEquals(state.deadlineMs, restored.deadlineMs)
        // Card deleted from library: dropped, sitting still restores.
        val shrunk = decodeSnapshot(state.encodeSnapshot(), cards.drop(1))!!
        assertEquals(2, shrunk.queue.size)
        assertTrue(shrunk.drafts.isEmpty())
        assertNull(decodeSnapshot("v=99", cards))
        assertNull(decodeSnapshot(state.encodeSnapshot(), emptyList()))
    }

    @Test fun submissionCodecRoundTripsAllKinds() {
        val submissions = listOf(
            AnswerSubmission.Text("a|b,c%d\te"),
            AnswerSubmission.Selection(listOf("x|1", "y,2")),
            AnswerSubmission.Sequence(listOf("one", "two|")),
            AnswerSubmission.Pairs(listOf(MatchPair("L|1", "R,1"), MatchPair("L2", "R2"))),
            AnswerSubmission.SelfGrade(true),
            AnswerSubmission.Skipped,
        )
        for (submission in submissions) {
            assertEquals(submission, decodeSubmission(encodeSubmission(submission)))
        }
    }

    @Test fun structuredTypesGradeThroughSitting() {
        val matching = Question(
            id = QuestionId("m1"), type = QuestionType.MATCHING,
            question = "Match", answer = "a => 1 | b => 2",
            pairs = listOf(MatchPair("a", "1"), MatchPair("b", "2")),
        )
        val ordering = Question(
            id = QuestionId("o1"), type = QuestionType.ORDERING,
            question = "Order", answer = "x | y", items = listOf("x", "y"),
        )
        val structured = listOf(deck(questions = listOf(matching, ordering))).toStudyCards()
        var state = startSitting("repair-1", SittingConfig(SittingMode.REPAIR, seed = 4),
            structured, nowMs = 0)
        // Matching presentation never aligns a correct pair in a row.
        val presented = state.currentPresentation()!!
        presented.matchingLefts.indices.forEach { i ->
            assertNotEquals(
                matching.pairs.first { it.left == presented.matchingLefts[i] }.right,
                presented.matchingRights[i],
            )
        }
        state = state.answerCurrent(
            AnswerSubmission.Pairs(listOf(MatchPair("b", "2"), MatchPair("a", "1"))),
            1_000, "e1",
        )
        assertTrue(state.attempts.last().correct)
        state = state.next(2_000)
            .answerCurrent(AnswerSubmission.Sequence(listOf("y", "x")), 3_000, "e2")
        assertFalse(state.attempts.last().correct)
    }

    @Test fun committedAnswersCarryDeterministicEventIds() {
        var state = startSitting("repair-2", SittingConfig(SittingMode.REPAIR, seed = 1),
            cards.take(2), nowMs = 0)
        state = state.answerCurrent(right(cards[0]), 1_000, "ui-1").next(2_000)
        state = state.answerCurrent(wrong, 3_000, "ui-2").next(4_000)
        val committed = state.committedAnswers()
        assertEquals(2, committed.size)
        assertEquals("repair-2:deck-1:a:first", committed[0].second.eventId)
        assertTrue(committed.all { it.second.firstAttempt })
        assertTrue(committed[0].second.xpEarned > 0)
        assertEquals(0, committed[1].second.xpEarned)
    }
}
