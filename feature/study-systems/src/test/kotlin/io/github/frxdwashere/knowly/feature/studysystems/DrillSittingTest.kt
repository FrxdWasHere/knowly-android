package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.encodeCompoundAnswer
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsGrade
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Heterogeneous drill: native + exam-grade in one queue, partial
 * credit, self-mark phase, skip, XP rules, snapshot restore, and
 * the pool tag/concept drill queues.
 */
class DrillSittingTest {

    private fun library(): StudyLibrary {
        val deck = deck(
            questions = listOf(
                mc("native-1", concept = "Cells", tags = listOf(" bio ")),
            ),
            suspended = setOf("eq-paused"),
            tags = listOf("deck-tag"),
        )
        return StudyLibrary(
            decks = listOf(deck),
            progress = Progress(),
            examGrade = listOf(
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-cloze"),
                    question = ExamQuestion(
                        id = "eq-cloze",
                        type = ExamQuestionType.CLOZE_PASSAGE,
                        question = "The ___ is the ___ of the cell.",
                        blanks = listOf("mitochondrion", "powerhouse"),
                        concept = "Cells", tags = listOf("bio"),
                    ),
                    position = 1,
                ),
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-essay"),
                    question = ExamQuestion(
                        id = "eq-essay", type = ExamQuestionType.ESSAY,
                        question = "Discuss cells.", concept = "Cells",
                        tags = listOf("bio"),
                    ),
                    position = 2,
                ),
                ExamGradeCardRef(
                    DeckId("deck-1"), QuestionId("eq-paused"),
                    question = ExamQuestion(
                        id = "eq-paused", type = ExamQuestionType.ESSAY,
                        question = "Paused.", concept = "Cells",
                        tags = listOf("bio"),
                    ),
                    position = 3,
                ),
            ),
        )
    }

    private fun entries() =
        library().questionBankEntries(includeSearchHaystack = false)

    private fun entry(id: String) =
        entries().single { it.questionId.value == id }

    @Test fun mixedQueue_gradesBothPoolsSuspendedDropped() {
        var state = startDrillSitting(
            "drill-1", seed = 7,
            queue = listOf(
                entry("native-1"), entry("eq-cloze"),
                entry("eq-essay"), entry("eq-paused"),
                entry("native-1"), // duplicate never double-counts
            ),
            nowMs = 0,
        )
        assertEquals(3, state.total)

        // Native correct: combo XP (medium, combo 0 -> 12).
        state = state.answerDrill(
            DrillSubmission.Native(AnswerSubmission.Text("right-native-1")),
            nowMs = 1_000, eventId = "e1",
        )
        assertEquals(DrillPhase.FEEDBACK, state.phase)
        assertTrue(state.lastAttempt!!.correct)
        assertEquals(12, state.lastAttempt!!.xpEarned)
        assertEquals(SrsGrade.GOOD, state.lastAttempt!!.srsGrade())
        // Replay / double-tap in FEEDBACK is a no-op.
        assertSame(
            state,
            state.answerDrill(
                DrillSubmission.Native(AnswerSubmission.Text("right-native-1")),
                nowMs = 1_100, eventId = "e1",
            ),
        )
        state = state.nextDrill(2_000)

        // Exam-grade partial: 1 of 2 blanks = 0.5, not correct for
        // SRS (full-marks rule), no XP, combo resets.
        state = state.answerDrill(
            DrillSubmission.Exam(
                encodeCompoundAnswer(listOf("mitochondrion", "wrong")),
            ),
            nowMs = 3_000, eventId = "e2",
        )
        assertEquals(0.5, state.lastAttempt!!.fraction, 0.001)
        assertFalse(state.lastAttempt!!.correct)
        assertEquals(0, state.lastAttempt!!.xpEarned)
        assertEquals(SrsGrade.AGAIN, state.lastAttempt!!.srsGrade())
        assertEquals(0, state.combo)
        state = state.nextDrill(4_000)

        // Self-marked essay: Check parks, never auto-passes.
        state = state.answerDrill(
            DrillSubmission.Exam("Cells are units of life."),
            nowMs = 5_000, eventId = "e3",
        )
        assertEquals(DrillPhase.SELF_MARK, state.phase)
        assertEquals(2, state.attempts.size)
        state = state.selfMarkDrill(0.5, nowMs = 6_000, eventId = "e4")
        assertEquals(DrillPhase.FEEDBACK, state.phase)
        assertTrue(state.lastAttempt!!.selfMarked)
        // Half marks self-marked counts correct (deck-practice rule);
        // exam XP is combo-0 medium = 12, what the commit pays.
        assertTrue(state.lastAttempt!!.correct)
        assertEquals(12, state.lastAttempt!!.xpEarned)

        state = state.nextDrill(7_000)
        assertTrue(state.isComplete)
        assertEquals(3, state.answeredCount)
        assertEquals(2, state.correctCount)
        assertEquals(24, state.xpEarned)
        assertEquals(2.0 / 3.0 * 100.0, state.accuracyPercent, 0.001)
        // Deterministic first-attempt event ids, both pools.
        assertEquals(
            listOf(
                "drill-1:deck-1:native-1:first",
                "drill-1:deck-1:eq-cloze:first",
                "drill-1:deck-1:eq-essay:first",
            ),
            state.attempts.map { it.eventId },
        )
    }

    @Test fun skipAndWrongPoolSubmission_neverGrade() {
        var state = startDrillSitting(
            "drill-2", seed = 1,
            queue = listOf(entry("eq-cloze"), entry("native-1")),
            nowMs = 0,
        )
        // Native-shaped submission on an exam entry: no-op.
        assertSame(
            state,
            state.answerDrill(
                DrillSubmission.Native(AnswerSubmission.Text("x")),
                nowMs = 1, eventId = "w1",
            ),
        )
        // Blank exam given: no-op, not a silent miss.
        assertSame(
            state,
            state.answerDrill(
                DrillSubmission.Exam("  "), nowMs = 1, eventId = "w2",
            ),
        )
        state = state.answerDrill(
            DrillSubmission.Skipped, nowMs = 2, eventId = "s1",
        )
        assertTrue(state.lastAttempt!!.skipped)
        assertNull(state.lastAttempt!!.srsGrade())
        assertEquals(0, state.xpEarned)
        state = state.nextDrill(3)
        // Exam-shaped submission on a native entry: no-op.
        assertSame(
            state,
            state.answerDrill(
                DrillSubmission.Exam("right-native-1"),
                nowMs = 4, eventId = "w3",
            ),
        )
        state = state.finishDrillEarly(5)
        assertTrue(state.isComplete)
        assertEquals(1, state.attempts.size)
    }

    @Test fun snapshot_roundTripsSelfMarkAndAttempts() {
        var state = startDrillSitting(
            "drill-3", seed = 9,
            queue = listOf(entry("native-1"), entry("eq-essay")),
            nowMs = 100,
        )
        state = state.answerDrill(
            DrillSubmission.Native(AnswerSubmission.Text("nope")),
            nowMs = 200, eventId = "e1",
        ).nextDrill(300)
        state = state.answerDrill(
            DrillSubmission.Exam("An essay | with = pipes\nand lines"),
            nowMs = 400, eventId = "e2",
        )
        assertEquals(DrillPhase.SELF_MARK, state.phase)

        val encoded = state.encodeDrillSnapshot()
        assertTrue(isDrillSnapshot(encoded))
        val restored = decodeDrillSnapshot(encoded, entries())!!
        assertEquals(state.sessionId, restored.sessionId)
        assertEquals(state.queue.map { it.key }, restored.queue.map { it.key })
        assertEquals(1, restored.index)
        assertEquals(DrillPhase.SELF_MARK, restored.phase)
        assertEquals(state.pendingGiven, restored.pendingGiven)
        assertEquals(state.attempts, restored.attempts)
        assertEquals(state.xpEarned, restored.xpEarned)

        // A native sitting snapshot is not a drill snapshot, and a
        // drill whose queue vanished restores to null (cleared).
        assertNull(decodeDrillSnapshot("v=1\nsession=x", entries()))
        assertNull(decodeDrillSnapshot(encoded, emptyList()))
        // Self-mark survives restore and still commits once.
        val marked = restored.selfMarkDrill(1.0, nowMs = 500, eventId = "e3")
        assertEquals(2, marked.attempts.size)
        assertTrue(marked.lastAttempt!!.correct)
    }

    @Test fun poolTagAndConceptQueues_includeExamGrade() {
        val pool = entries()
        // " bio " native + "bio" exam-grade, suspended excluded,
        // trimmed/case-insensitive tag match like tagStats.
        assertEquals(
            listOf("native-1", "eq-cloze", "eq-essay"),
            tagDrillEntries(pool, "BIO").map { it.questionId.value },
        )
        assertEquals(
            listOf("native-1", "eq-cloze", "eq-essay"),
            conceptDrillEntries(pool, " Cells ")
                .map { it.questionId.value },
        )
        // Case-sensitive concept identity, as weak-spot rows.
        assertTrue(conceptDrillEntries(pool, "cells").isEmpty())
        assertTrue("bio" in poolDrillableTagKeys(pool))
        assertTrue("deck-tag" in poolDrillableTagKeys(pool))
        assertEquals(setOf("Cells"), poolDrillableConcepts(pool))
    }
}
