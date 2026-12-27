package io.github.frxdwashere.knowly.feature.create.ui

import androidx.compose.runtime.mutableStateOf
import io.github.frxdwashere.knowly.feature.create.BlockDraft
import io.github.frxdwashere.knowly.feature.create.ExamQuestionDraft
import io.github.frxdwashere.knowly.feature.create.QuestionDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stability wrappers for editor rows (perf): row skipping rests
 * on wrapper equality being exactly draft equality — same
 * instance (untouched row) and equal copy skip, an edited draft
 * does not. The pool transforms behind the stable callbacks
 * keep the captured-snapshot semantics they replaced.
 */
class StableDraftsTest {

    @Test
    fun `question wrapper equality is draft equality`() {
        val draft = QuestionDraft(question = "2 + 2?")
        assertEquals(StableQuestionDraft(draft), StableQuestionDraft(draft))
        assertEquals(
            StableQuestionDraft(draft),
            StableQuestionDraft(draft.copy()),
        )
        assertEquals(
            StableQuestionDraft(draft).hashCode(),
            StableQuestionDraft(draft.copy()).hashCode(),
        )
        assertNotEquals(
            StableQuestionDraft(draft),
            StableQuestionDraft(draft.copy(question = "3 + 3?")),
        )
        // A list-field edit must not compare equal either.
        assertNotEquals(
            StableQuestionDraft(draft),
            StableQuestionDraft(
                draft.copy(options = listOf("4", "", "", "")),
            ),
        )
    }

    @Test
    fun `exam and block wrapper equality is draft equality`() {
        val exam = ExamQuestionDraft(question = "Odd one out")
        assertEquals(
            StableExamQuestionDraft(exam),
            StableExamQuestionDraft(exam.copy()),
        )
        assertNotEquals(
            StableExamQuestionDraft(exam),
            StableExamQuestionDraft(exam.copy(points = "2")),
        )
        val block = BlockDraft(markdown = "Notes")
        assertEquals(
            StableBlockDraft(block),
            StableBlockDraft(block.copy()),
        )
        assertNotEquals(
            StableBlockDraft(block),
            StableBlockDraft(block.copy(markdown = "More notes")),
        )
    }

    @Test
    fun `stable list equality is list equality`() {
        assertEquals(
            StableList(listOf("a", "b")),
            StableList(listOf("a", "b")),
        )
        assertEquals(
            StableList(listOf("a", "b")).hashCode(),
            StableList(listOf("a", "b")).hashCode(),
        )
        assertNotEquals(
            StableList(listOf("a", "b")),
            StableList(listOf("a", "c")),
        )
        assertEquals(
            StableList(emptyList<String>()),
            StableList(emptyList<String>()),
        )
    }

    @Test
    fun `duplicate inserts a fresh-id copy after the original`() {
        val first = QuestionDraft(question = "One")
        val second = QuestionDraft(question = "Two")
        val result = duplicateQuestionAt(listOf(first, second), 0)
        assertEquals(3, result.size)
        assertEquals(first, result[0])
        assertEquals("One", result[1].question)
        assertNotEquals(first.id, result[1].id)
        assertEquals(second, result[2])
        // Stale index no-ops instead of crashing.
        assertEquals(
            listOf(first, second),
            duplicateQuestionAt(listOf(first, second), 5),
        )
    }

    @Test
    fun `add exam question appends a seeded payload to latest pool`() {
        val existing = ExamQuestionDraft(question = "Kept")
        val questionsState = mutableStateOf(listOf(existing))
        var emitted: List<ExamQuestionDraft>? = null
        val onChangeState = mutableStateOf<(List<ExamQuestionDraft>) -> Unit>(
            { emitted = it },
        )
        addExamQuestion(questionsState, onChangeState)
        val result = emitted!!
        assertEquals(2, result.size)
        assertEquals(existing, result[0])
        assertTrue(result[1].payloadLoaded)
        assertEquals("odd-one-out", result[1].type)
        assertTrue(result[1].options.isNotEmpty())
    }

    @Test
    fun `pool transforms keep row semantics`() {
        val a = QuestionDraft(question = "A")
        val b = QuestionDraft(question = "B")
        val c = QuestionDraft(question = "C")
        val pool = listOf(a, b, c)
        // Untouched elements keep identity through replace/move,
        // which is what lets their rows skip.
        val replaced = pool.replaced(1, b.copy(question = "B2"))
        assertTrue(replaced[0] === a && replaced[2] === c)
        val moved = pool.moved(0, 1)
        assertEquals(listOf(b, a, c), moved)
        assertTrue(moved[0] === b && moved[1] === a)
        // Out-of-range moves are the unchanged pool.
        assertEquals(pool, pool.moved(0, -1))
        assertEquals(pool, pool.moved(2, 3))
    }
}
