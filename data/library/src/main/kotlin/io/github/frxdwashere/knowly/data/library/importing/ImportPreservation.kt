package io.github.frxdwashere.knowly.data.library.importing

/**
 * Re-import preservation rules (Wave 4 slice A, C1).
 *
 * Replacing a deck's content must never silently delete the study state
 * attached to it: SRS schedule, bookmarks, suspended/mastered flags and
 * notes survive by stable question id; deck favourite, created-at,
 * last-studied and sort position survive on the deck row. Cards whose
 * question disappears from the new deck version are retained as orphans
 * (invisible to review/export, which join through questions) so that
 * re-adding the question later resurrects its state instead of
 * resetting it. Pure functions; the Room applier executes them.
 */

/** Existing deck identity/state snapshot used for preview impact. */
data class ExistingDeckState(
    val deckId: String,
    val title: String,
    val questionIds: Set<String> = emptySet(),
    val cards: List<StagedSrsCard> = emptyList(),
)

/** What confirming a deck import will do to the current library. */
enum class DeckImportDisposition {
    /** No existing deck shares the id or the normalized title. */
    NEW_DECK,

    /** Same content-hash id: content replaced, study state preserved. */
    REPLACE_PRESERVING_STUDY_STATE,

    /**
     * Same normalized title but different content/id: the incoming deck
     * is kept alongside the existing one; nothing is replaced. The UI
     * may offer an explicit replace/merge choice on top of this.
     */
    KEEP_BOTH_SAME_TITLE,

    /** Backup restore: whole library generation is swapped. */
    REPLACE_LIBRARY,
}

/** Preview-time disclosure of preservation/collision outcome (C1). */
data class ImportImpact(
    val disposition: DeckImportDisposition,
    /** Existing deck ids whose content will be replaced. */
    val replacedDeckIds: List<String> = emptyList(),
    /** Existing deck ids sharing the normalized title (kept, untouched). */
    val sameTitleDeckIds: List<String> = emptyList(),
    /** SRS/flag rows that survive onto questions in the incoming deck. */
    val preservedCardCount: Int = 0,
    val preservedBookmarkCount: Int = 0,
    val preservedNoteCount: Int = 0,
    /** Cards retained for questions absent from the incoming deck. */
    val retainedOrphanCardCount: Int = 0,
    /** Answer-history events carried by the incoming import. */
    val answerHistoryEventCount: Int = 0,
    /** True when a backup restore would replace a non-empty library
     *  with an empty one; the UI must warn explicitly (M7). */
    val replacesNonEmptyLibraryWithEmpty: Boolean = false,
)

/** Title comparison key for collision detection: case/space/punct-insensitive. */
fun normalizedDeckTitle(title: String): String =
    title.lowercase()
        .map { ch -> if (ch.isLetterOrDigit()) ch else ' ' }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .trim()

/**
 * Compute the preview impact of [staged] against the active library.
 * For backup restores ([replacesLibrary]) every existing deck is
 * replaced by the generation swap, so preservation counts describe the
 * incoming study state instead.
 */
fun computeImportImpact(
    staged: StagedImport,
    existing: List<ExistingDeckState>,
    replacesLibrary: Boolean,
): ImportImpact {
    if (replacesLibrary) {
        return ImportImpact(
            disposition = DeckImportDisposition.REPLACE_LIBRARY,
            replacedDeckIds = existing.map { it.deckId },
            preservedCardCount = staged.srsCards.size,
            preservedBookmarkCount = staged.srsCards.count { it.bookmarked },
            preservedNoteCount = staged.srsCards.count { it.note != null },
            answerHistoryEventCount = staged.answerHistory.size,
            replacesNonEmptyLibraryWithEmpty =
                staged.decks.isEmpty() && existing.isNotEmpty(),
        )
    }
    val existingById = existing.associateBy { it.deckId }
    val replaced = staged.decks.mapNotNull { existingById[it.deckId] }
    val replacedIds = replaced.map { it.deckId }.toSet()
    val incomingTitles = staged.decks.map { normalizedDeckTitle(it.title) }.toSet()
    val sameTitle = existing.filter { deck ->
        deck.deckId !in replacedIds &&
            normalizedDeckTitle(deck.title) in incomingTitles
    }
    val incomingQuestionIds = staged.questions
        .groupBy({ it.deckId }, { it.questionId })
        .mapValues { it.value.toSet() }
    var preserved = 0
    var bookmarks = 0
    var notes = 0
    var orphans = 0
    for (deck in replaced) {
        val incoming = incomingQuestionIds[deck.deckId].orEmpty()
        for (card in deck.cards) {
            if (card.questionId in incoming) {
                preserved++
                if (card.bookmarked) bookmarks++
                if (card.note != null) notes++
            } else {
                orphans++
            }
        }
    }
    val disposition = when {
        replaced.isNotEmpty() -> DeckImportDisposition.REPLACE_PRESERVING_STUDY_STATE
        sameTitle.isNotEmpty() -> DeckImportDisposition.KEEP_BOTH_SAME_TITLE
        else -> DeckImportDisposition.NEW_DECK
    }
    return ImportImpact(
        disposition = disposition,
        replacedDeckIds = replaced.map { it.deckId },
        sameTitleDeckIds = sameTitle.map { it.deckId },
        preservedCardCount = preserved,
        preservedBookmarkCount = bookmarks,
        preservedNoteCount = notes,
        retainedOrphanCardCount = orphans,
        answerHistoryEventCount = staged.answerHistory.size,
    )
}

/**
 * Deck row after a content replace: incoming content fields win, but
 * user state the authored format does not carry (colour, favourite,
 * created-at, last-studied, sort position) is preserved from the
 * existing row when the incoming deck does not carry it. Payload-level
 * preservation (label ids, linked module ids, learning path, unknown
 * fields) is layered on top by the mapping merge the applier runs;
 * see `mergeStagedDeckPreservingState`.
 */
fun mergeDeckPreservingState(existing: StagedDeck, incoming: StagedDeck): StagedDeck =
    incoming.copy(
        colorToken = incoming.colorToken ?: existing.colorToken,
        favorite = existing.favorite || incoming.favorite,
        createdAtMs = when {
            existing.createdAtMs > 0L && incoming.createdAtMs > 0L ->
                minOf(existing.createdAtMs, incoming.createdAtMs)
            existing.createdAtMs > 0L -> existing.createdAtMs
            else -> incoming.createdAtMs
        },
        lastStudiedAtMs = listOfNotNull(existing.lastStudiedAtMs, incoming.lastStudiedAtMs)
            .maxOrNull(),
        sortIndex = existing.sortIndex,
    )

/**
 * Merge one existing card with an incoming card for the same question.
 * The schedule with more review history wins (reps, then
 * last-reviewed); flags are OR-ed and an existing note is never
 * overwritten by an absent/blank incoming note.
 */
fun mergeSrsCard(existing: StagedSrsCard, incoming: StagedSrsCard): StagedSrsCard {
    val base = when {
        incoming.reps > existing.reps -> incoming
        incoming.reps == existing.reps &&
            incoming.lastReviewedAtMs > existing.lastReviewedAtMs -> incoming
        else -> existing
    }
    return base.copy(
        suspended = existing.suspended || incoming.suspended,
        bookmarked = existing.bookmarked || incoming.bookmarked,
        mastered = existing.mastered || incoming.mastered,
        note = existing.note?.takeIf { it.isNotBlank() } ?: incoming.note,
        payloadJson = existing.payloadJson ?: incoming.payloadJson,
    )
}

/**
 * All cards that must exist after replacing a deck: every existing card
 * (including orphans for removed questions), merged with any incoming
 * cards by question id. Nothing is dropped.
 */
fun mergeSrsCardsPreserving(
    existing: List<StagedSrsCard>,
    incoming: List<StagedSrsCard>,
): List<StagedSrsCard> {
    val byQuestion = LinkedHashMap<String, StagedSrsCard>()
    for (card in existing) byQuestion[card.questionId] = card
    for (card in incoming) {
        val prior = byQuestion[card.questionId]
        byQuestion[card.questionId] =
            if (prior == null) card else mergeSrsCard(prior, card)
    }
    return byQuestion.values.toList()
}
