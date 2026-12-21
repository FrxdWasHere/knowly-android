package io.github.frxdwashere.knowly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamTest {

    @Test
    fun `registry holds original nine plus twenty exam-grade types`() {
        assertEquals(29, ExamQuestionType.entries.size)
        assertEquals(20, ExamQuestionType.examGradeTypes.size)
        assertEquals(
            listOf(
                "passage-set", "cloze-passage", "table-interpretation", "chart-reading",
                "multi-part", "computation", "error-spotting", "sentence-correction",
                "assertion-reason", "case-set", "source-analysis", "diagram-labelling",
                "odd-one-out", "ranking", "two-tier", "confidence-mc", "grid-selection",
                "short-response", "essay", "practical-task",
            ),
            ExamQuestionType.examGradeTypes.map { it.wireName },
        )
        // Self-marked types are never auto-graded.
        assertEquals(
            setOf("flashcard", "short-response", "essay", "practical-task"),
            ExamQuestionType.entries.filter { !it.autoGraded }.map { it.wireName }.toSet(),
        )
        assertEquals(35, EXAM_THEME_IDS.size)
        assertEquals(5, ASSERTION_REASON_VERDICTS.size)
    }

    private fun paper(
        title: String = "Paper",
        answer: String = "Mars",
        points: Double = 1.0,
        explanation: String? = null,
        type: ExamQuestionType = ExamQuestionType.MULTIPLE_CHOICE,
    ) = Exam(
        id = "exam-1",
        title = title,
        passingScore = 60.0,
        sections = listOf(
            ExamSection(
                id = "s1",
                title = "Section A",
                questions = listOf(
                    ExamQuestion(
                        id = "q1",
                        type = type,
                        question = "Which?",
                        answer = answer,
                        options = listOf("Venus", "Mars"),
                        points = points,
                        explanation = explanation,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `fingerprint matches web cyrb53 vector for a normalised paper`() {
        // Computed with web examPaperFingerprint's canonical JSON + hash
        // (PR #95) in Node for exactly this paper.
        assertEquals("d992265b3b154d67f57d7ec4e1022e2b", examPaperFingerprint(paper()))
        assertTrue(isExamPaperFingerprint(examPaperFingerprint(paper())))
    }

    @Test
    fun `fingerprint ignores cosmetic fields but binds grading fields`() {
        val base = examPaperFingerprint(paper())
        assertEquals(base, examPaperFingerprint(paper(title = "Retitled")))
        assertEquals(base, examPaperFingerprint(paper(explanation = "Because.")))
        assertNotEquals(base, examPaperFingerprint(paper(answer = "Venus")))
        assertNotEquals(base, examPaperFingerprint(paper(points = 2.0)))
        // Odd-one-out explanation is a grading input (model justification).
        val oddA = paper(type = ExamQuestionType.ODD_ONE_OUT, explanation = "Fruit.")
        val oddB = paper(type = ExamQuestionType.ODD_ONE_OUT, explanation = "Vegetable.")
        assertNotEquals(examPaperFingerprint(oddA), examPaperFingerprint(oddB))
    }

    @Test
    fun `best score counts only attempts for this paper revision`() {
        val exam = paper()
        fun attempt(id: String, fingerprint: String?, percentage: Double) = ExamAttempt(
            id = id,
            examId = exam.id,
            paperFingerprint = fingerprint,
            startedAt = 0,
            submittedAt = 1,
            durationMs = 1,
            items = emptyList(),
            score = percentage,
            total = 100.0,
            percentage = percentage,
            passed = percentage >= 60,
        )
        val attempts = listOf(
            attempt("a1", examPaperFingerprint(exam), 80.0),
            attempt("a2", "0".repeat(32), 100.0), // different paper revision
            attempt("a3", null, 70.0), // legacy unstamped keeps counting
        )
        assertEquals(80.0, examBestPercentage(exam, attempts)!!, 0.0)
        assertNull(examBestPercentage(exam, listOf(attempt("a2", "0".repeat(32), 100.0))))
        assertTrue(examAttemptCountsForPaper(attempts[2], exam))
    }
}
