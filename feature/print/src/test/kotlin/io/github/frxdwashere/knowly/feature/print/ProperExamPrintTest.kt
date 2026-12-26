package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.StimulusTable
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exam Print studio builder: sections, marks, key toggle. */
class ProperExamPrintTest {

    private fun paper() = Exam(
        id = "exam-1",
        title = "Biology Paper",
        subject = "Science",
        instructions = "Answer every question.",
        timeLimitMinutes = 45.0,
        sections = listOf(
            ExamSection(
                id = "s1",
                title = "Section A",
                stimulus = "Read the table.",
                questions = listOf(
                    ExamQuestion(
                        id = "q1",
                        type = ExamQuestionType.TABLE_INTERPRETATION,
                        question = "Which row is largest?",
                        answer = "B",
                        options = listOf("A", "B", "C"),
                        stimulusTable = StimulusTable(
                            columns = listOf("Row", "Value"),
                            rows = listOf(listOf("A", "1"), listOf("B", "9")),
                        ),
                        points = 2.0,
                    ),
                    ExamQuestion(
                        id = "q2",
                        type = ExamQuestionType.COMPUTATION,
                        question = "6 * 7?",
                        answer = "42",
                        numeric = NumericAnswer(42.0, tolerance = 0.5),
                        points = 3.0,
                    ),
                    ExamQuestion(
                        id = "q3",
                        type = ExamQuestionType.ESSAY,
                        question = "Discuss cells.",
                        answer = "Model answer",
                        rubric = listOf(RubricCriterion("Accuracy", 5.0)),
                        points = 5.0,
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `proper exam prints sections marks stimulus and separate key`() {
        val doc = PrintDocumentBuilders.properExam(
            paper(),
            PrintOptions(includeAnswerKey = true),
        )
        assertEquals(PrintDocumentKind.EXAM, doc.kind)
        assertEquals(10.0, doc.examHeader!!.totalPoints!!, 0.0)
        assertEquals(45.0, doc.examHeader!!.timeLimitMinutes!!, 0.0)
        assertEquals(
            "Answer every question.",
            doc.examHeader!!.instructions,
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(listOf(1, 2, 3), questions.map { it.number })
        assertEquals(listOf(2.0, 3.0, 5.0), questions.map { it.points })
        // Essay gets ruled lines; computation gets answer lines.
        assertEquals(14, questions[2].answerLines)
        assertTrue(questions[1].answerLines > 0)
        assertTrue(doc.blocks.any { it is PrintBlock.Table })
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(3, key.size)
        assertEquals("42 (±0.5)", key[1].answer.plainText)
        assertTrue(
            doc.blocks.any {
                it is PrintBlock.Bullet && it.text.plainText.contains("Rubric:")
            },
        )
        // Answer key is a separate page.
        assertTrue(doc.blocks.any { it is PrintBlock.PageBreak })
    }

    @Test
    fun `answer key toggle off prints no key`() {
        val doc = PrintDocumentBuilders.properExam(
            paper(),
            PrintOptions(includeAnswerKey = false),
        )
        assertFalse(
            doc.blocks.any { it is PrintBlock.AnswerKeyEntry },
        )
        assertFalse(doc.blocks.any { it is PrintBlock.PageBreak })
    }
}
