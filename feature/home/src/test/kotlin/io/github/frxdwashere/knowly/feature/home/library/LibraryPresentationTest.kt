package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPresentationTest {

    private fun state(due: Int, new: Int, decks: List<DeckSummary> = emptyList()) =
        LibraryState(
            profile = AppProfile.LOCAL,
            isDemo = false,
            decks = decks,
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

    @Test
    fun `due cards are uncapped and new cards are capped at twenty`() {
        val summary = reviewSummary(state(due = 137, new = 55))
        assertEquals(137, summary.due)
        assertEquals(55, summary.newAvailable)
        assertEquals(20, summary.newIncluded)
        assertEquals(157, summary.total)
        assertTrue(summary.newCapped)
        assertTrue(summary.hasWork)
    }

    @Test
    fun `new cards under the cap are all included`() {
        val summary = reviewSummary(state(due = 0, new = 7))
        assertEquals(7, summary.newIncluded)
        assertFalse(summary.newCapped)
        assertTrue(summary.hasWork)
    }

    @Test
    fun `nothing due and nothing new means no work`() {
        val summary = reviewSummary(state(due = 0, new = 0))
        assertEquals(0, summary.total)
        assertFalse(summary.hasWork)
    }

    @Test
    fun `negative counts and caps are clamped`() {
        val summary = reviewSummary(state(due = -3, new = -1), newCap = -5)
        assertEquals(0, summary.due)
        assertEquals(0, summary.newAvailable)
        assertEquals(0, summary.newIncluded)
        assertEquals(0, summary.newCap)
    }

    @Test
    fun `continue decks sort by due then new then favourite then title`() {
        val decks = listOf(
            summary("a", title = "Alpha", due = 2, new = 9),
            summary("b", title = "Beta", due = 5, new = 0),
            summary("c", title = "gamma", due = 2, new = 9, favorite = true),
            summary("d", title = "Delta", due = 2, new = 1),
        )
        assertEquals(
            listOf("b", "c", "a", "d"),
            continueDecks(decks).map { it.id.value },
        )
    }

    @Test
    fun `decks with work excludes decks with nothing due or new`() {
        val decks = listOf(
            summary("idle", due = 0, new = 0),
            summary("new-only", due = 0, new = 3),
            summary("due-only", due = 4, new = 0),
        )
        assertEquals(
            listOf("due-only", "new-only"),
            decksWithWork(decks).map { it.id.value },
        )
    }

    @Test
    fun `library decks sort favourites first then subject then title`() {
        val decks = listOf(
            summary("1", title = "Zoology", subject = "Science"),
            summary("2", title = "Algebra", subject = "Math", favorite = true),
            summary("3", title = "Biology", subject = "Science"),
            summary("4", title = "Arithmetic", subject = "Math"),
        )
        assertEquals(
            listOf("2", "4", "3", "1"),
            libraryDecks(decks).map { it.id.value },
        )
    }

    @Test
    fun `search results split into deck and card hits and deduplicate`() {
        val deckHit = SearchResult(
            deckId = "d1",
            deckTitle = "Biology",
            questionId = null,
            title = "Biology",
        )
        val cardHit = SearchResult(
            deckId = "d1",
            deckTitle = "Biology",
            questionId = "q1",
            title = "What is a cell?",
        )
        val otherCard = cardHit.copy(questionId = "q2", title = "What is DNA?")
        val groups = groupSearchResults(listOf(cardHit, deckHit, cardHit, otherCard))
        assertEquals(listOf(deckHit), groups.deckHits)
        assertEquals(listOf(cardHit, otherCard), groups.questionHits)
        assertEquals(3, groups.total)
        assertFalse(groups.isEmpty)
        assertTrue(groupSearchResults(emptyList()).isEmpty)
    }

    @Test
    fun `deck detail counts prune stale state ids`() {
        fun question(id: String) = Question(
            id = QuestionId(id),
            type = QuestionType.FLASHCARD,
            question = "Q$id",
            answer = "A$id",
        )
        val deck = Deck(
            id = DeckId("d1"),
            title = "Biology",
            questions = listOf(question("q1"), question("q2"), question("q3")),
            masteredIds = setOf(QuestionId("q1"), QuestionId("gone")),
            bookmarks = setOf(QuestionId("q2")),
            suspended = setOf(QuestionId("q3"), QuestionId("also-gone")),
        )
        val counts = deckDetailCounts(deck)
        assertEquals(3, counts.total)
        assertEquals(2, counts.active)
        assertEquals(1, counts.bookmarked)
        assertEquals(1, counts.suspended)
        assertEquals(1, counts.mastered)
    }

    @Test
    fun `deck detail counts include preserved exam-grade questions`() {
        fun question(id: String) = Question(
            id = QuestionId(id),
            type = QuestionType.FLASHCARD,
            question = "Q$id",
            answer = "A$id",
        )
        val deck = Deck(
            id = DeckId("d1"),
            title = "Biology",
            questions = listOf(question("q1"), question("q2")),
            masteredIds = setOf(QuestionId("eq1")),
            bookmarks = setOf(QuestionId("eq2"), QuestionId("gone")),
            suspended = setOf(QuestionId("q2"), QuestionId("eq2")),
        )
        val counts = deckDetailCounts(
            deck,
            examGradeIds = setOf(QuestionId("eq1"), QuestionId("eq2")),
        )
        // Total and flag tallies cover both pools; active stays
        // native-only (it gates the native study session).
        assertEquals(4, counts.total)
        assertEquals(1, counts.active)
        assertEquals(1, counts.bookmarked)
        assertEquals(2, counts.suspended)
        assertEquals(1, counts.mastered)
    }
}
