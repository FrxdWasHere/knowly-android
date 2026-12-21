package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.data.library.DeckSummary

/**
 * Pure multi-select state for the Library deck list (web PR #97 parity).
 * No Compose, no Android: every rule here is JVM-testable. Selection is
 * keyed by deck id so reordering (favourites first) never loses picks.
 */
data class LibrarySelection(
    val active: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
) {
    val count: Int get() = selectedIds.size
    val hasSelection: Boolean get() = selectedIds.isNotEmpty()

    fun isSelected(deckId: String): Boolean = deckId in selectedIds

    /** Enter selection mode with an empty pick set. */
    fun enter(): LibrarySelection = LibrarySelection(active = true)

    /** Leave selection mode; picks never survive leaving. */
    fun exit(): LibrarySelection = LibrarySelection()

    /** Toggle one deck. A no-op outside selection mode. */
    fun toggle(deckId: String): LibrarySelection {
        if (!active) return this
        return copy(
            selectedIds = if (deckId in selectedIds) {
                selectedIds - deckId
            } else {
                selectedIds + deckId
            },
        )
    }

    /** Select every deck currently listed (the visible deck list). */
    fun selectAll(deckIds: Collection<String>): LibrarySelection =
        if (active) copy(selectedIds = deckIds.toSet()) else this

    /** Clear picks but stay in selection mode. */
    fun clear(): LibrarySelection =
        if (active) copy(selectedIds = emptySet()) else this

    /**
     * Drop picks whose decks no longer exist (deleted elsewhere, profile
     * switch, duplicate/import refresh). Exits the mode entirely when
     * the library becomes empty, so a toolbar never floats over nothing.
     */
    fun prune(validDeckIds: Collection<String>): LibrarySelection {
        if (!active) return this
        if (validDeckIds.isEmpty()) return exit()
        val valid = validDeckIds.toSet()
        return copy(selectedIds = selectedIds intersect valid)
    }

    fun allSelected(deckIds: Collection<String>): Boolean =
        deckIds.isNotEmpty() && selectedIds.containsAll(deckIds)
}

/**
 * What the bulk favourite action should do: favourite the picks unless
 * every pick is already a favourite, in which case it un-favourites
 * them. One button, label follows this value.
 */
fun bulkFavoriteTarget(selected: List<DeckSummary>): Boolean =
    selected.any { !it.favorite }

/** Longest tag the bulk tag action accepts; longer input is refused. */
const val MAX_BULK_TAG_LENGTH: Int = 40

/**
 * Normalise a user-typed bulk tag: trim, collapse internal whitespace,
 * refuse blank/over-long input and commas (a comma reads as two tags;
 * refusing beats silently splitting or storing a confusing tag).
 * Returns null when the input cannot become a tag.
 */
fun normalizeBulkTag(raw: String): String? {
    val tag = raw.trim().replace(Regex("\\s+"), " ")
    if (tag.isEmpty() || tag.length > MAX_BULK_TAG_LENGTH) return null
    if (',' in tag) return null
    return tag
}

/** True when [deckTags] already carries [tag], ignoring case. */
fun deckHasTag(deckTags: List<String>, tag: String): Boolean =
    deckTags.any { it.equals(tag, ignoreCase = true) }
