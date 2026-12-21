package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProperExamMappingTest {

    private val exam = Exam(
        id = "exam-1",
        title = "Science — Term Exam",
        subject = "Science",
        instructions = "Answer every question.",
        timeLimitMinutes = 60.0,
        passingScore = 60.0,
        sections = listOf(
            ExamSection(
                id = "sec-1",
                title = "Section A",
                questions = listOf(
                    ExamQuestion(
                        id = "q-1",
                        type = ExamQuestionType.MULTIPLE_CHOICE,
                        question = "Red planet?",
                        answer = "Mars",
                        options = listOf("Mars", "Venus"),
                        points = 1.0,
                    ),
                ),
            ),
        ),
        createdAt = 1000L,
        updatedAt = 2000L,
    )

    @Test
    fun `exam entity round-trips with identity and fingerprint`() {
        val entity = exam.toProperExamEntity("LOCAL")
        assertEquals(examPaperFingerprint(exam), entity.fingerprint)
        assertFalse(entity.payloadJson.contains("null"))
        val back = entity.toExam()
        assertNotNull(back)
        assertEquals(exam.id, back!!.id)
        assertEquals(exam.title, back.title)
        assertEquals(listOf("q-1"), back.questions.map { it.id })
        assertEquals(entity.fingerprint, examPaperFingerprint(back))
    }

    @Test
    fun `attempt codec round-trips and omits null fingerprint`() {
        val attempt = ExamAttempt(
            id = "attempt-1",
            examId = "exam-1",
            paperFingerprint = null,
            startedAt = 100L,
            submittedAt = 200L,
            durationMs = 100L,
            items = listOf(
                ExamAttemptItem(
                    questionId = "q-1",
                    given = "Mars",
                    earned = 1.0,
                    possible = 1.0,
                    correct = true,
                ),
            ),
            score = 1.0,
            total = 1.0,
            percentage = 100.0,
            passed = true,
        )
        val json = examAttemptToJson(attempt)
        assertFalse(json.contains("paperFingerprint"))
        assertFalse(json.contains("null"))
        assertEquals(attempt, examAttemptFromJson(json))
        val entity = attempt.toProperExamAttemptEntity("LOCAL")
        assertNull(entity.fingerprint)
        assertEquals(attempt, entity.toExamAttempt())
    }

    @Test
    fun `migration 5 to 6 is additive proper exam tables only`() {
        val statements = KnowlyDatabaseFactory.MIGRATION_5_6_STATEMENTS
        assertTrue(statements.isNotEmpty())
        assertTrue(
            statements.all {
                it.startsWith("CREATE TABLE IF NOT EXISTS") ||
                    it.startsWith("CREATE INDEX IF NOT EXISTS")
            },
        )
        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("`proper_exam`"))
        assertTrue(joined.contains("`proper_exam_attempt`"))
        assertFalse(joined.contains("DROP"))
        assertFalse(joined.contains("ALTER"))
    }
}
