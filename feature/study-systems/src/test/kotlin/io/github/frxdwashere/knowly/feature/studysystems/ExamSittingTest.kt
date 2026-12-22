package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.encodeCompoundAnswer
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamSourceKind
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamSittingTest {

    @Test
    fun `sample paper sits, submits with partial credit, self-marks and retakes`() {
        val exam = buildSampleExam(nowMs = 0)
        var state = ExamSittingState(exam, seed = 42, startedAt = 0)
        assertEquals(6, exam.questions.size)
        assertEquals(14.0, exam.totalPoints, 0.0)

        state = state
            .answer("exam-sample-q1", "Mitochondrion")
            .answer("exam-sample-q2", "false")
            .answer("exam-sample-q3", "72.4")
            .answer("exam-sample-q4", "Force => newton | Energy => joule | Power => watt")
            .answer(
                "exam-sample-q5",
                encodeCompoundAnswer(listOf("Molecule", "Atom", "Cell", "Organ")),
            )
            .answer("exam-sample-q6", "Mitochondria respire to make ATP.")
        assertEquals(6, state.answeredCount)

        state = state.submit(nowMs = 60_000, attemptId = "exa-1")
        val attempt = state.submitted!!
        // 1 + 0 + 2 + 3 + ranking(5/6 pairs × 2) + essay 0 before self-mark.
        assertEquals(1.0 + 0.0 + 2.0 + 3.0 + 2.0 * 5 / 6, attempt.score, 1e-6)
        assertFalse(attempt.passed) // 7.67/14 ≈ 55% < 60% pass mark
        assertEquals(60_000L, attempt.durationMs)

        // Rubric self-mark re-grades the stored attempt live.
        state = state.selfMark("exam-sample-q6", 1.0)
        assertEquals(attempt.score + 5.0, state.submitted!!.score, 1e-6)
        assertTrue(state.submitted.passed)
        assertTrue(state.submitted.items.last().selfMarked)

        // Submit is once-only; retake clears and reshuffles.
        assertEquals(state, state.submit(nowMs = 120_000, attemptId = "exa-2"))
        val retake = state.retake(nowMs = 180_000, newSeed = 7)
        assertEquals(0, retake.answeredCount)
        assertFalse(retake.isSubmitted)
    }

    @Test
    fun `timer expiry and remaining time`() {
        val exam = buildSampleExam(nowMs = 0) // 20 minutes
        val state = ExamSittingState(exam, seed = 1, startedAt = 0)
        assertEquals(20 * 60_000L, state.remainingMs(0))
        assertFalse(state.isExpired(19 * 60_000L))
        assertTrue(state.isExpired(20 * 60_000L))
        val submitted = state.submit(nowMs = 20 * 60_000L, attemptId = "exa-t")
        assertEquals(null, submitted.remainingMs(21 * 60_000L))
    }

    @Test
    fun `presentation shuffles options and items but never authored order`() {
        val exam = buildSampleExam(nowMs = 0)
        val state = ExamSittingState(exam, seed = 99, startedAt = 0)
        val mc = exam.questions.first { it.type == ExamQuestionType.MULTIPLE_CHOICE }
        val presented = state.presentedOptions(mc)
        assertEquals(mc.options.sorted(), presented.sorted())
        assertNotEquals(mc.options, presented)
        // Deterministic per seed.
        assertEquals(presented, ExamSittingState(exam, 99, 0).presentedOptions(mc))
        // Memoised per sitting: the 1s timer tick must not reshuffle.
        assertSame(presented, state.presentedOptions(mc))

        val ranking = exam.questions.first { it.type == ExamQuestionType.RANKING }
        val items = state.presentedItems(ranking)
        assertEquals(ranking.items.sorted(), items.sorted())
        assertTrue(items.indices.none { items[it] == ranking.items[it] })

        val matching = exam.questions.first { it.type == ExamQuestionType.MATCHING }
        val (lefts, rights) = state.presentedMatching(matching)
        val correct = matching.pairs.associate { it.left to it.right }
        assertTrue(lefts.indices.none { rights[it] == correct[lefts[it]] })
        assertSame(lefts, state.presentedMatching(matching).first)
    }

    @Test
    fun `review goes stale when the paper changes under it`() {
        val exam = buildSampleExam(nowMs = 0)
        var state = ExamSittingState(exam, seed = 1, startedAt = 0)
            .answer("exam-sample-q6", "writing")
            .submit(nowMs = 1000, attemptId = "exa-1")
        assertTrue(state.reviewMatches(exam))
        assertTrue(state.reviewMatches(exam.copy(title = "Retitled")))

        val changed = exam.copy(
            sections = exam.sections.map { section ->
                section.copy(
                    questions = section.questions.map { q ->
                        if (q.id == "exam-sample-q1") q.copy(answer = "Nucleus") else q
                    },
                )
            },
        )
        assertFalse(state.reviewMatches(changed))
        // Self-mark against the changed paper is refused, answers kept.
        state = state.copy(exam = changed).selfMark("exam-sample-q6", 1.0)
        assertTrue(state.reviewStale)
        assertEquals("writing", state.answers["exam-sample-q6"])
    }

    @Test
    fun `deck builder picks N filtered questions with fresh ids`() {
        val pool = (1..10).map { i ->
            ExamQuestion(
                id = "deck-q$i",
                type = if (i % 2 == 0) {
                    ExamQuestionType.MULTIPLE_CHOICE
                } else {
                    ExamQuestionType.RANKING
                },
                question = "Q$i?",
                answer = "a",
                options = listOf("a", "b"),
                items = listOf("a", "b", "c"),
            )
        }
        val exam = buildExamFromQuestions(
            title = "Deck — Exam",
            subject = "General",
            pool = pool,
            count = 3,
            seed = 5,
            types = setOf(ExamQuestionType.MULTIPLE_CHOICE),
            examId = "exam-built",
            sectionId = "exs-built",
            questionIdFactory = { "built-q$it" },
        )
        assertEquals(3, exam.questions.size)
        assertTrue(exam.questions.all { it.type == ExamQuestionType.MULTIPLE_CHOICE })
        assertEquals(listOf("built-q0", "built-q1", "built-q2"), exam.questions.map { it.id })
    }

    @Test
    fun `build exam from deck picks active questions with source`() {
        val deck = Deck(
            id = DeckId("deck-1"),
            title = "Biology",
            subject = "Science",
            questions = (1..5).map { i ->
                Question(
                    id = QuestionId("q$i"),
                    type = QuestionType.MULTIPLE_CHOICE,
                    question = "Q$i?",
                    answer = "a",
                    options = listOf("a", "b"),
                )
            },
            suspended = setOf(QuestionId("q5")),
        )
        val exam = buildExamFromDeck(
            deck = deck,
            count = 20,
            seed = 7,
            examId = "exam-deck",
            nowMs = 100,
        )!!
        assertEquals(4, exam.questions.size)
        assertEquals("Biology — Exam", exam.title)
        assertEquals(ExamSourceKind.DECK, exam.source!!.kind)
        assertEquals("deck-1", exam.source!!.id)
        assertTrue(
            exam.questions.all {
                it.type == ExamQuestionType.MULTIPLE_CHOICE
            },
        )
        val empty = buildExamFromDeck(
            deck = deck.copy(questions = emptyList()),
            seed = 7,
            examId = "exam-empty",
        )
        assertEquals(null, empty)
    }
}
