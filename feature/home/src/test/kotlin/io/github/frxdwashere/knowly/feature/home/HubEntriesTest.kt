package io.github.frxdwashere.knowly.feature.home

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import org.junit.Assert.assertEquals
import org.junit.Test

class HubEntriesTest {
    private fun question(id: String) = Question(
        id = QuestionId(id),
        type = QuestionType.FLASHCARD,
        question = "Q$id",
        answer = "A$id",
    )

    @Test fun entriesAreBookmarkedOrNotedInDeckOrder() {
        val deckA = Deck(
            id = DeckId("a"),
            title = "Alpha",
            questions = listOf(question("1"), question("2"), question("3")),
            bookmarks = setOf(QuestionId("2")),
            notes = mapOf(QuestionId("3") to "remember this"),
        )
        val deckB = Deck(
            id = DeckId("b"),
            title = "Beta",
            questions = listOf(question("1")),
            bookmarks = setOf(QuestionId("1")),
            notes = mapOf(QuestionId("1") to "both"),
        )
        val entries = bookmarkEntries(listOf(deckA, deckB))
        assertEquals(listOf("a:2", "a:3", "b:1"), entries.map { it.key })
        assertEquals(listOf(true, false, true), entries.map { it.bookmarked })
        assertEquals("remember this", entries[1].note)
    }

    @Test fun examGradeBookmarkedOrNotedEntriesSurface() {
        val deck = Deck(
            id = DeckId("a"),
            title = "Alpha",
            questions = listOf(question("1")),
            bookmarks = setOf(QuestionId("1"), QuestionId("eq2")),
            notes = mapOf(QuestionId("eq1") to "essay note"),
        )
        fun preserved(
            id: String, position: Int?, containerId: String = "a",
            container: String = "deck",
        ) = PreservedExamQuestion(
            container = container, containerId = containerId,
            question = ExamQuestion(
                id = id, type = ExamQuestionType.ESSAY,
                question = "Prompt $id",
                rubric = listOf(RubricCriterion("Clear thesis", 5.0)),
            ),
            position = position,
        )
        val entries = bookmarkEntries(
            listOf(deck),
            listOf(
                // Out of authored order; position sorts. Duplicate,
                // native collision, other container and unknown deck
                // must never double-list or leak in.
                preserved("eq2", position = 5),
                preserved("eq1", position = 2),
                preserved("eq1", position = 3),
                preserved("1", position = 1),
                preserved("eq9", position = 0, containerId = "gone"),
                preserved("eq8", position = 0, container = "lesson"),
                preserved("eq3", position = 6),
            ),
        )
        assertEquals(listOf("a:1", "a:eq1", "a:eq2"), entries.map { it.key })
        assertEquals(listOf(false, true, true), entries.map { it.examGrade })
        assertEquals("essay note", entries[1].note)
        assertEquals(true, entries[2].bookmarked)
        // Self-marked with no canonical answer: rubric is the answer.
        assertEquals("Clear thesis", entries[1].answer)
    }

    @Test fun blankNotesAndNoBookmarksYieldEmpty() {
        val deck = Deck(
            id = DeckId("a"),
            title = "Alpha",
            questions = listOf(question("1")),
            notes = mapOf(QuestionId("1") to "   "),
        )
        assertEquals(emptyList<BookmarkEntry>(), bookmarkEntries(listOf(deck)))
        assertEquals(emptyList<BookmarkEntry>(), bookmarkEntries(emptyList()))
    }

    @Test fun minuteBoundaryDelayWakesOnTheMinute() {
        // Exactly on a boundary: wait the full minute, never 0
        // (a 0 delay would busy-loop the timetable clock leaf).
        assertEquals(60_000L, minuteBoundaryDelayMs(0L))
        assertEquals(60_000L, minuteBoundaryDelayMs(120_000L))
        assertEquals(59_999L, minuteBoundaryDelayMs(1L))
        assertEquals(30_000L, minuteBoundaryDelayMs(90_000L))
        assertEquals(1L, minuteBoundaryDelayMs(59_999L))
        // Pre-epoch timestamps still land in (0, 60_000].
        assertEquals(1L, minuteBoundaryDelayMs(-1L))
        assertEquals(60_000L, minuteBoundaryDelayMs(-60_000L))
    }
}
