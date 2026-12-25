package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * QuestionType unification step 3, study surfaces: StudyStrings
 * type-label maps, Question Bank type-filter chips, and the
 * deck→exam type mapping now derive from the registry capability
 * flags / deck-wire route instead of hardcoded native-nine lists.
 * Exact contents and order are pinned to what each surface showed
 * before the conversion.
 */
class UnificationStep3StudySurfaceTest {

    @Test
    fun `EN type labels are the native nine in QuestionType order`() {
        assertEquals(
            listOf(
                "multiple-choice" to "Multiple choice",
                "multiple-select" to "Multiple select",
                "true-false" to "True or false",
                "fill-blank" to "Fill in the blank",
                "short-answer" to "Short answer",
                "flashcard" to "Flashcard",
                "matching" to "Matching",
                "ordering" to "Ordering",
                "word-bank" to "Word bank",
            ),
            StudyStrings.EN.typeLabels.entries.map { it.key to it.value },
        )
    }

    @Test
    fun `FIL type labels are the native nine in registry order`() {
        assertEquals(
            listOf(
                "flashcard", "multiple-choice", "multiple-select",
                "true-false", "fill-blank", "short-answer",
                "ordering", "matching", "word-bank",
            ),
            StudyStrings.FIL.typeLabels.keys.toList(),
        )
        assertEquals("Totoo o mali", StudyStrings.FIL.typeLabels["true-false"])
        assertEquals("Pagtutugma", StudyStrings.FIL.typeLabels["matching"])
    }

    @Test
    fun `question bank filters are native nine plus present exam-grade`() {
        // Empty bank: the native nine always, in registry order.
        assertEquals(
            listOf(
                "flashcard", "multiple-choice", "multiple-select",
                "true-false", "fill-blank", "short-answer",
                "ordering", "matching", "word-bank",
            ),
            questionBankTypeFilters(emptyList()),
        )
        // Present exam-grade types join in registry order (not
        // entry order); absent ones stay out.
        val entries = listOf("essay", "computation", "essay").mapIndexed {
                index, wire ->
            QuestionBankEntry(
                deckId = DeckId("d"),
                deckTitle = "D",
                subject = "S",
                questionId = QuestionId("q$index"),
                wireType = wire,
                difficulty = Difficulty.MEDIUM,
                prompt = "P",
            )
        }
        val filters = questionBankTypeFilters(entries)
        assertEquals(11, filters.size)
        assertEquals(listOf("computation", "essay"), filters.takeLast(2))
    }

    @Test
    fun `deck to exam mapping keeps every native wire name`() {
        for (type in QuestionType.entries) {
            val exam = Question(
                id = QuestionId("q-${type.wireName}"),
                type = type,
                question = "Q",
                answer = "A",
            ).toExamQuestion()
            assertEquals(type.wireName, exam.type.wireName)
        }
    }
}
