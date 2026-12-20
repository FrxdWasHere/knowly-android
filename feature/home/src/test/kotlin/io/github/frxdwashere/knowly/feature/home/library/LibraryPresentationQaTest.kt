package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA control proof (CONTROL-QA-MATRIX §3.1-3.3, §4.1): boundary cases
 * behind Home HO-04/HO-05, Review RV-01/RV-02, Library LI-04/LI-05/LI-08
 * and deck-detail counts. Row rendering/tapping remains UI-untested.
 */
class LibraryPresentationQaTest {

    private fun state(due: Int, new: Int) = LibraryState(
        profile = AppProfile.LOCAL,
        isDemo = false,
        dueCount = due,
        newCount = new,
    )

    private fun summary(
        id: String,
        title: String = id,
        subject: String = "General",
        due: Int = 0,
        new: Int = 0,
        favorite: Boolean = false,
    ) = DeckSummary(
        id = DeckId(id),
        title = title,
        cardCount = 10,
        dueCount = due,
        subject = subject,
        favorite = favorite,
        newCount = new,
    )

    @Test fun reviewCapBoundaryIsExact() {
        // Exactly at the cap: everything included, nothing "capped".
        val atCap = reviewSummary(state(due = 0, new = DAILY_NEW_CARD_CAP))
        assertEquals(DAILY_NEW_CARD_CAP, atCap.newIncluded)
        assertFalse(atCap.newCapped)
        // One over: exactly one card waits, Start Daily Review still shows.
        val over = reviewSummary(state(due = 0, new = DAILY_NEW_CARD_CAP + 1))
        assertEquals(DAILY_NEW_CARD_CAP, over.newIncluded)
        assertTrue(over.newCapped)
        assertTrue(over.hasWork)
        // Zero cap (defensive): due work alone still enables review.
        val noNew = reviewSummary(state(due = 3, new = 9), newCap = 0)
        assertEquals(0, noNew.newIncluded)
        assertEquals(3, noNew.total)
        assertTrue(noNew.hasWork)
    }

    @Test fun workCountClampsNegativesPerComponent() {
        assertEquals(5, summary("a", due = 5, new = -2).workCount())
        assertEquals(5, summary("a", due = -2, new = 5).workCount())
        assertEquals(0, summary("a", due = -1, new = -1).workCount())
    }

    @Test fun decksWithWorkUsesClampedCounts() {
        val decks = listOf(
            summary("none", due = 0, new = 0),
            summary("negative", due = -3, new = 0),
            summary("due", due = 1),
            summary("new", new = 1),
        )
        assertEquals(listOf("due", "new"), decksWithWork(decks).map { it.id.value }.sorted())
    }

    @Test fun continueOrderIsDeterministicOnFullTies() {
        // Identical due/new/favourite/title: id breaks the tie so rows
        // never swap between visits (HO-05/RV-02 stability).
        val decks = listOf(
            summary("b-id", title = "Same", due = 2, new = 1),
            summary("a-id", title = "Same", due = 2, new = 1),
            summary("c-id", title = "same", due = 2, new = 1),
        )
        assertEquals(
            listOf("a-id", "b-id", "c-id"),
            continueDecks(decks).map { it.id.value },
        )
        // Input order must not matter.
        assertEquals(
            continueDecks(decks).map { it.id.value },
            continueDecks(decks.reversed()).map { it.id.value },
        )
    }

    @Test fun libraryOrderSubjectAndTitleAreCaseInsensitive() {
        val decks = listOf(
            summary("1", title = "Zoology", subject = "biology"),
            summary("2", title = "Algebra", subject = "Biology"),
            summary("3", title = "Cells", subject = "ANATOMY"),
        )
        assertEquals(listOf("3", "2", "1"), libraryDecks(decks).map { it.id.value })
    }

    @Test fun searchGroupsKeepFirstHitAndInputOrder() {
        fun hit(deck: String, question: String?, title: String) =
            SearchResult(deckId = deck, deckTitle = deck, questionId = question, title = title)
        val groups = groupSearchResults(
            listOf(
                hit("d2", "q1", "first card"),
                hit("d1", null, "deck one"),
                hit("d2", "q1", "duplicate card, dropped"),
                hit("d1", null, "duplicate deck, dropped"),
                hit("d1", "q9", "second card"),
            ),
        )
        assertEquals(listOf("deck one"), groups.deckHits.map { it.title })
        assertEquals(listOf("first card", "second card"), groups.questionHits.map { it.title })
        assertEquals(3, groups.total)
        assertFalse(groups.isEmpty)
    }

    @Test fun emptyDeckDetailCountsAreAllZero() {
        // DD-02 (Study this deck) gates on active > 0; an empty deck
        // must report zero across the header, stale ids included.
        val counts = deckDetailCounts(
            Deck(id = DeckId("empty"), title = "Empty"),
        )
        assertEquals(DeckDetailCounts(0, 0, 0, 0, 0), counts)
    }
}
