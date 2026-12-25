package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.ui.PRINT_EXAM_GRADE_TYPES
import io.github.frxdwashere.knowly.feature.print.ui.PRINT_NATIVE_TYPE_LABEL_RES
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * QuestionType unification step 3, print surface: the flashcard
 * type-filter chips derive from the registry PRINT capability
 * flags split by deck-wire route instead of a hardcoded
 * native-nine list. Exact contents and order are pinned to what
 * the studio showed before the conversion.
 */
class PrintTypeFilterSurfaceTest {

    @Test
    fun `native chips are the nine in QuestionType order with resources`() {
        assertEquals(
            listOf(
                "multiple-choice" to R.string.pr_type_mc,
                "multiple-select" to R.string.pr_type_ms,
                "true-false" to R.string.pr_type_tf,
                "fill-blank" to R.string.pr_type_fill,
                "short-answer" to R.string.pr_type_short,
                "flashcard" to R.string.pr_type_flashcard,
                "matching" to R.string.pr_type_matching,
                "ordering" to R.string.pr_type_ordering,
                "word-bank" to R.string.pr_type_wordbank,
            ),
            PRINT_NATIVE_TYPE_LABEL_RES.map {
                it.first.wireName to it.second
            },
        )
    }

    @Test
    fun `exam-grade chips are the twenty in registry order`() {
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
            PRINT_EXAM_GRADE_TYPES.map { it.wireName },
        )
    }

    @Test
    fun `chips together span all 29 types exactly once`() {
        val wires = PRINT_NATIVE_TYPE_LABEL_RES.map { it.first.wireName } +
            PRINT_EXAM_GRADE_TYPES.map { it.wireName }
        assertEquals(29, wires.size)
        assertEquals(29, wires.toSet().size)
    }
}
