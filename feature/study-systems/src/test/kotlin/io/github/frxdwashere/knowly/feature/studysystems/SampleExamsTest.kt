package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.examBestPercentage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web `sample-exams.ts` in Android terms: one paper per demo deck. */
class SampleExamsTest {

    private fun deck(id: String, title: String): Deck = Deck(
        id = DeckId(id),
        title = title,
        subject = "Science",
        questions = listOf(
            Question(
                id = QuestionId("$id-q1"),
                type = QuestionType.MULTIPLE_CHOICE,
                question = "Which organelle makes ATP?",
                options = listOf("Nucleus", "Mitochondrion"),
                answer = "Mitochondrion",
            ),
            Question(
                id = QuestionId("$id-q2"),
                type = QuestionType.MULTIPLE_SELECT,
                question = "Which are prime?",
                answer = "",
                options = listOf("2", "3", "4"),
                answer = "[\"2\",\"3\"]",
                correctOptions = listOf("2", "3"),
            ),
            Question(
                id = QuestionId("$id-q3"),
                type = QuestionType.TRUE_FALSE,
                question = "Water is wet.",
                answer = "true",
            ),
            Question(
                id = QuestionId("$id-q4"),
                type = QuestionType.MATCHING,
                question = "Match the unit.",
                answer = "",
                answer = "Force => newton",
                pairs = listOf(MatchPair("Force", "newton")),
            ),
            Question(
                id = QuestionId("$id-q5"),
                type = QuestionType.ORDERING,
                question = "Order by size.",
                answer = "",
                answer = "Atom | Cell",
                items = listOf("Atom", "Cell"),
            ),
            Question(
                id = QuestionId("$id-q6"),
                type = QuestionType.SHORT_ANSWER,
                question = "Why is the sky blue?",
                answer = "Rayleigh scattering",
            ),
            // Flashcards are study cards, never exam items.
            Question(
                id = QuestionId("$id-q7"),
                type = QuestionType.FLASHCARD,
                question = "Front",
                answer = "Back",
            ),
            // Duplicate prompt never repeats on the same paper.
            Question(
                id = QuestionId("$id-q8"),
                type = QuestionType.MULTIPLE_CHOICE,
                question = "which organelle makes atp?",
                options = listOf("Nucleus", "Mitochondrion"),
                answer = "Mitochondrion",
            ),
        ),
    )

    @Test fun oneSectionedPaperPerDeckFromItsOwnQuestions() {
        val exams = buildSampleExams(
            listOf(deck("demo-a", "Demo A"), deck("demo-b", "Demo B")),
            nowMs = 10 * 86_400_000L,
        )
        assertEquals(2, exams.size)
        val exam = exams.first()
        assertEquals("demo-exam-demo-a", exam.id)
        assertEquals("Demo A — Practice Exam", exam.title)
        assertEquals(6, exam.questions.size)
        assertEquals(
            listOf(
                ExamQuestionType.MULTIPLE_CHOICE,
                ExamQuestionType.MULTIPLE_SELECT,
            ),
            exam.sections[0].questions.map { it.type },
        )
        assertEquals(3, exam.sections[1].questions.size)
        assertEquals(
            listOf(ExamQuestionType.SHORT_ANSWER),
            exam.sections[2].questions.map { it.type },
        )
        // Web points: MC 1, MS 2, TF 1, matching 2, ordering 2, SA 3.
        assertEquals(11.0, exam.totalPoints, 0.0)
        assertEquals(90.0, exam.timeLimitMinutes!!, 0.0)
        assertTrue(exam.favorite)
    }

    @Test fun emptyDeckSeedsNoPaper() {
        val empty = Deck(id = DeckId("demo-empty"), title = "Empty")
        assertTrue(buildSampleExams(listOf(empty), nowMs = 0).isEmpty())
    }

    @Test fun attemptsAreGradedAndCountTowardBestScore() {
        val exams = buildSampleExams(
            listOf(deck("demo-a", "Demo A")),
            nowMs = 10 * 86_400_000L,
        )
        val attempts = buildSampleExamAttempts(exams, nowMs = 10 * 86_400_000L)
        assertEquals(1, attempts.size)
        val attempt = attempts.single()
        assertEquals(exams.single().id, attempt.examId)
        assertEquals(6, attempt.items.size)
        assertEquals(examBestPercentage(exams.single(), attempts), attempt.percentage)
        assertTrue(attempt.percentage in 0.0..100.0)
        assertTrue(attempt.submittedAt > attempt.startedAt)
    }
}
