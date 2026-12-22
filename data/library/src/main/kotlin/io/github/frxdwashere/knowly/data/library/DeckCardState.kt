package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.db.SrsCardEntity
import io.github.frxdwashere.knowly.data.library.mapping.isFlagOnlySrs

/**
 * Per-question study state projected onto a loaded deck: SRS
 * schedule plus mastered/bookmark/suspended flags and notes, all
 * keyed by question id.
 *
 * A deck's question pool is its native nine-type questions plus
 * its preserved exam-grade questions (which live in the opaque
 * preserved-questions blob, not the questions table). Card rows
 * exist for both halves — reviewQueue schedules pool questions
 * and flag writes key rows by question id — so the projection
 * must admit native ∪ preserved ids for the deck. Rows for
 * neither (orphans of removed questions) stay excluded from the
 * loaded deck, exactly as before; they are retained in storage
 * for backup/preservation, just not surfaced as deck state.
 */
internal data class DeckCardState(
    val masteredIds: Set<QuestionId>,
    val bookmarks: Set<QuestionId>,
    val suspended: Set<QuestionId>,
    val notes: Map<QuestionId, String>,
    val srs: Map<QuestionId, SrsCard>,
)

/**
 * Ids of [deckId]'s preserved exam-grade pool. Entries for other
 * containers (lesson/module/assessment) or other decks never
 * widen this deck's known-id set.
 */
internal fun preservedDeckQuestionIds(
    preserved: List<PreservedExamQuestion>,
    deckId: String,
): Set<String> = preserved
    .filter { it.container == "deck" && it.containerId == deckId }
    .mapTo(HashSet()) { it.question.id }

/**
 * Project [cards] (the deck's stored rows) onto deck state,
 * keeping only rows whose question is in the deck's pool:
 * [nativeQuestionIds] ∪ [preservedQuestionIds].
 */
internal fun deckCardState(
    cards: List<SrsCardEntity>,
    nativeQuestionIds: Set<String>,
    preservedQuestionIds: Set<String>,
): DeckCardState {
    val knownIds = nativeQuestionIds + preservedQuestionIds
    val rows = cards.filter { it.questionId in knownIds }
    return DeckCardState(
        masteredIds = rows.filter { it.mastered }
            .map { QuestionId(it.questionId) }.toSet(),
        bookmarks = rows.filter { it.bookmarked }
            .map { QuestionId(it.questionId) }.toSet(),
        suspended = rows.filter { it.suspended }
            .map { QuestionId(it.questionId) }.toSet(),
        notes = rows.mapNotNull { row ->
            row.note?.let { QuestionId(row.questionId) to it }
        }.toMap(),
        srs = rows.filter { !it.isFlagOnly() }.associate { row ->
            QuestionId(row.questionId) to row.toSrsCard()
        },
    )
}

/**
 * Write gate for per-question flag/note rows: a question is
 * writable when it is a native question of the deck
 * ([nativeExists]) or a preserved exam-grade question of this
 * deck. Bogus ids and pool ids of other decks/containers are
 * refused, so no orphan flag rows are created (M7) — while pool
 * questions of the deck itself can be bookmarked, suspended, and
 * noted exactly like native ones.
 */
internal fun isKnownDeckQuestion(
    questionId: String,
    deckId: String,
    nativeExists: Boolean,
    preserved: List<PreservedExamQuestion>,
): Boolean = nativeExists ||
    questionId in preservedDeckQuestionIds(preserved, deckId)

/**
 * Fresh flag-only row (never reviewed) carrying a bookmark /
 * suspend / note for a question with no SRS row yet.
 */
internal fun newFlagCardEntity(
    generationId: String,
    deckId: String,
    questionId: String,
): SrsCardEntity = SrsCardEntity(
    generationId = generationId,
    deckId = deckId,
    questionId = questionId,
    ease = 2.5,
    intervalDays = 0.0,
    dueAtMs = 0L,
    reps = 0,
    lapses = 0,
    lastReviewedAtMs = 0L,
    streak = 0,
    suspended = false,
    bookmarked = false,
    mastered = false,
    note = null,
)

internal fun SrsCardEntity.isFlagOnly(): Boolean =
    isFlagOnlySrs(reps, lastReviewedAtMs, intervalDays)

internal fun SrsCardEntity.toSrsCard(): SrsCard = SrsCard(
    ease = ease,
    intervalDays = intervalDays,
    dueMs = dueAtMs,
    reps = reps,
    lapses = lapses,
    lastReviewedMs = lastReviewedAtMs,
    streak = streak,
)
