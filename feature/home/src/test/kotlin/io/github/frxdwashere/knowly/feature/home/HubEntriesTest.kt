package io.github.frxdwashere.knowly.feature.home

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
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
}
