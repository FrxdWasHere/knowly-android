package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.DeckId

/** Summary row for the library list; full deck shapes live in contracts. */
data class DeckSummary(
    val id: DeckId,
    val title: String,
    val cardCount: Int,
    val dueCount: Int,
    val subject: String = "",
    val description: String? = null,
    val favorite: Boolean = false,
    val newCount: Int = 0,
    /** Binder labels stuck on this deck (web `labelIds`). */
    val labelIds: List<String> = emptyList(),
)

/**
 * Library boundary consumed by features. Implementations (Room-backed,
 * import/export orchestration) land with the data-layer PRs; features depend
 * on this interface only, never on DAOs or files.
 */
interface LibraryRepository {
    suspend fun deckSummaries(): List<DeckSummary>
}
