package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.SearchResult

/**
 * Pure presentation logic for Home / Library / Review / deck detail.
 * No Compose, no Android: every rule here is JVM-testable.
 */

/**
 * New cards one Daily Review introduces. Matches the frozen repository
 * default (`reviewQueue(newCap = 20)`) and `SrsConfig.DEFAULT`.
 * Due cards are never capped.
 */
const val DAILY_NEW_CARD_CAP: Int = 20

/** Counts behind the Daily Review summary card. */
data class ReviewSummary(
    /** Overdue/due cards, uncapped. */
    val due: Int,
    /** New cards waiting in the library. */
    val newAvailable: Int,
    /** New cards this review will actually introduce (capped). */
    val newIncluded: Int,
    val newCap: Int,
) {
    val total: Int get() = due + newIncluded
    val hasWork: Boolean get() = total > 0

    /** True when some new cards stay for a later day because of the cap. */
    val newCapped: Boolean get() = newAvailable > newIncluded
}

fun reviewSummary(state: LibraryState, newCap: Int = DAILY_NEW_CARD_CAP): ReviewSummary {
    val cap = newCap.coerceAtLeast(0)
    val due = state.dueCount.coerceAtLeast(0)
    val newAvailable = state.newCount.coerceAtLeast(0)
    return ReviewSummary(
        due = due,
        newAvailable = newAvailable,
        newIncluded = minOf(newAvailable, cap),
        newCap = cap,
    )
}

/** Work waiting in one deck: due first, then new. */
fun DeckSummary.workCount(): Int = dueCount.coerceAtLeast(0) + newCount.coerceAtLeast(0)

/**
 * "Continue studying" / per-deck review order: most due first, then most
 * new, favourites ahead of equals, then title (case-insensitive) so the
 * order is stable between visits.
 */
fun continueDecks(decks: List<DeckSummary>): List<DeckSummary> =
    decks.sortedWith(
        compareByDescending<DeckSummary> { it.dueCount.coerceAtLeast(0) }
            .thenByDescending { it.newCount.coerceAtLeast(0) }
            .thenByDescending { it.favorite }
            .thenBy { it.title.lowercase() }
            .thenBy { it.id.value },
    )

/** Decks that actually have review work, in [continueDecks] order. */
fun decksWithWork(decks: List<DeckSummary>): List<DeckSummary> =
    continueDecks(decks.filter { it.workCount() > 0 })

/** Library order: favourites first, then subject, then title. */
fun libraryDecks(decks: List<DeckSummary>): List<DeckSummary> =
    decks.sortedWith(
        compareByDescending<DeckSummary> { it.favorite }
            .thenBy { it.subject.lowercase() }
            .thenBy { it.title.lowercase() }
            .thenBy { it.id.value },
    )

/** Search hits split for display: whole decks first, then single cards. */
data class SearchGroups(
    val deckHits: List<SearchResult>,
    val questionHits: List<SearchResult>,
) {
    val isEmpty: Boolean get() = deckHits.isEmpty() && questionHits.isEmpty()
    val total: Int get() = deckHits.size + questionHits.size
}

/**
 * A hit with no question id is a deck hit; anything else is a card inside
 * [SearchResult.deckId]. Exact duplicates (same deck + question) collapse,
 * keeping the first — FTS can surface the same card via several terms.
 */
fun groupSearchResults(results: List<SearchResult>): SearchGroups {
    val seen = HashSet<Pair<String, String?>>()
    val deckHits = mutableListOf<SearchResult>()
    val questionHits = mutableListOf<SearchResult>()
    for (result in results) {
        if (!seen.add(result.deckId to result.questionId)) continue
        if (result.questionId == null) deckHits += result else questionHits += result
    }
    return SearchGroups(deckHits = deckHits, questionHits = questionHits)
}

/** Counts shown on the deck-detail header. */
data class DeckDetailCounts(
    val total: Int,
    val active: Int,
    val bookmarked: Int,
    val suspended: Int,
    val mastered: Int,
)

/**
 * [examGradeIds] are the deck's preserved exam-grade questions,
 * which live outside [Deck.questions]: they count toward the total
 * and the bookmarked/suspended/mastered tallies (their flag state
 * rides in the same deck sets), but not [DeckDetailCounts.active],
 * which gates the native-type study session — exam-grade practice
 * is its own entry point.
 */
fun deckDetailCounts(
    deck: Deck,
    examGradeIds: Set<QuestionId> = emptySet(),
): DeckDetailCounts {
    val ids = deck.questions.mapTo(HashSet()) { it.id } + examGradeIds
    return DeckDetailCounts(
        total = ids.size,
        active = deck.activeQuestions.size,
        // Prune defensively: state sets should already be pruned by the
        // data layer, but a stale id must not inflate the header counts.
        bookmarked = deck.bookmarks.count { it in ids },
        suspended = deck.suspended.count { it in ids },
        mastered = deck.masteredIds.count { it in ids },
    )
}
