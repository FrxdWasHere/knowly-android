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
    fun `malformed fingerprint and non-finite marks never bind`() {
        // Web PR #95: 32-hex allowlist at every boundary. A stamp
        // that cannot be a fingerprint reads back as legacy-null,
        // and 1e400-style non-finite marks sanitise to zero.
        val json = """{"id":"a1","examId":"exam-1",
            "paperFingerprint":"not-a-fingerprint",
            "startedAt":1,"submittedAt":2,"durationMs":1,
            "score":1e400,"total":1,"percentage":1e400,
            "passed":false,"items":[{"questionId":"q-1",
            "given":"Mars","earned":1e400,"possible":1,
            "correct":true,"selfMarked":false}]}"""
        val back = examAttemptFromJson(json)
        assertNotNull(back)
        assertNull(back!!.paperFingerprint)
        assertEquals(0.0, back.score, 0.0)
        assertEquals(0.0, back.percentage, 0.0)
        assertEquals(0.0, back.items.single().earned, 0.0)
        // Writing a malformed stamp omits it entirely.
        val attempt = back.copy(paperFingerprint = "XYZ")
        assertFalse(examAttemptToJson(attempt).contains("paperFingerprint"))
        assertNull(attempt.toProperExamAttemptEntity("LOCAL").fingerprint)
        // A well-formed stamp round-trips untouched.
        val stamp = examPaperFingerprint(exam)
        val bound = back.copy(paperFingerprint = stamp)
        assertEquals(stamp, examAttemptFromJson(examAttemptToJson(bound))!!.paperFingerprint)
        assertEquals(stamp, bound.toProperExamAttemptEntity("LOCAL").fingerprint)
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
