package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.feature.create.ui.QUESTION_TYPE_WIRES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QuestionType unification step 3, first surfaces (editor type
 * lists + Forge prompt unions): the lists now derive from the
 * registry capability flags instead of hardcoded wires, with the
 * exact contents and order every surface showed before.
 */
class UnificationStep3SurfaceTest {

    @Test
    fun `native editor list is the nine in editor order`() {
        assertEquals(
            listOf(
                "multiple-choice", "multiple-select", "true-false",
                "fill-blank", "short-answer", "flashcard", "matching",
                "ordering", "word-bank",
            ),
            QUESTION_TYPE_WIRES,
        )
    }

    @Test
    fun `exam-grade editor list is the twenty in registry order`() {
        assertEquals(
            listOf(
                "passage-set", "cloze-passage", "table-interpretation",
                "chart-reading", "multi-part", "computation",
                "error-spotting", "sentence-correction",
                "assertion-reason", "case-set", "source-analysis",
                "diagram-labelling", "odd-one-out", "ranking",
                "two-tier", "confidence-mc", "grid-selection",
                "short-response", "essay", "practical-task",
            ),
            EXAM_GRADE_TYPE_WIRES,
        )
    }

    @Test
    fun `paper editor list is all 29 in registry order`() {
        assertEquals(29, EXAM_ALL_TYPE_WIRES.size)
        assertEquals("flashcard", EXAM_ALL_TYPE_WIRES.first())
        assertEquals("practical-task", EXAM_ALL_TYPE_WIRES.last())
        assertEquals(
            EXAM_ALL_TYPE_WIRES.toSet(),
            (QUESTION_TYPE_WIRES + EXAM_GRADE_TYPE_WIRES).toSet(),
        )
    }

    @Test
    fun `forge deck prompt union is unchanged`() {
        val prompt = ForgePromptBuilder.build(
            ForgeRequest(kind = ArtifactKind.DECK),
        )
        assertTrue(
            prompt.contains(
                "\"type\": \"multiple-choice | multiple-select | " +
                    "true-false | fill-blank | short-answer | " +
                    "flashcard | matching | ordering | word-bank\"",
            ),
        )
    }

    @Test
    fun `forge exam prompt union is unchanged`() {
        val prompt = ForgePromptBuilder.build(
            ForgeRequest(kind = ArtifactKind.EXAM),
        )
        assertTrue(
            prompt.contains(
                "\"type\": \"flashcard | multiple-choice | " +
                    "multiple-select | true-false | fill-blank | " +
                    "short-answer | ordering | matching | word-bank | " +
                    "passage-set | cloze-passage | " +
                    "table-interpretation | chart-reading | " +
                    "multi-part | computation | error-spotting | " +
                    "sentence-correction | assertion-reason | " +
                    "case-set | source-analysis | " +
                    "diagram-labelling | odd-one-out | ranking | " +
                    "two-tier | confidence-mc | grid-selection | " +
                    "short-response | essay | practical-task\"",
            ),
        )
    }
}
