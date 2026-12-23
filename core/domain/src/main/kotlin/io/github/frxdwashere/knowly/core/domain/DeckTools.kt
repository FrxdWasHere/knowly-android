package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import kotlin.math.floor

/**
 * Deck merge/split (web `deck-tools` route, `merge-decks.ts` /
 * `split-decks.ts`, with the web #122 semantics): pure builders over
 * the domain [Deck] model; the repository wires them to storage and
 * replaces the source decks with the result, exactly like web.
 *
 * Merge: questions dedupe by id (first deck wins, so a deck and its
 * remix contribute each shared card once); the SRS maps merge per
 * question id keeping the more advanced card; mastered/bookmarks/
 * suspended union; learner notes merge first-wins (#122 — the old
 * web merge dropped notes entirely); tags/labels/linked modules
 * union in first-seen order. Every id-keyed state set is pruned to
 * questions that survived the merge. The merged deck is fresh: not
 * a favourite, no description, no learning path (Android derives
 * paths, so nothing stale can ride along).
 *
 * Split: groups partition the deck **by position** (#122) — every
 * question position lands in exactly one piece, so two positions
 * sharing a question id are both kept instead of the second being
 * swallowed by an id-keyed assigned set. Tag splits send a question
 * carrying two picked tags to its first picked tag only; questions
 * matching no picked tag form an "other" group. Size splits chunk
 * in authored order with the size floored, clamped to 1..200, and
 * NaN read as 1 (#122).
 */

/** Web `DECK_COLORS` tokens, in web order. */
val DECK_TOOL_COLORS: List<String> = listOf(
    "var(--deck-1)",
    "var(--deck-2)",
    "var(--deck-3)",
    "var(--deck-4)",
    "var(--deck-5)",
    "var(--deck-6)",
)

/** Colour for a merged deck: web cycles by current deck count. */
fun mergeDeckColor(deckCount: Int): String =
    DECK_TOOL_COLORS[Math.floorMod(deckCount, DECK_TOOL_COLORS.size)]

/**
 * Colour for split piece [index]: web advances from the original
 * deck's slot in [DECK_TOOL_COLORS]; an unknown original colour
 * starts the cycle at the first token.
 */
fun splitPieceColor(originalColor: String, index: Int): String {
    val sequence = DECK_TOOL_COLORS.indexOf(originalColor)
    return DECK_TOOL_COLORS[
        Math.floorMod(sequence + index + 1, DECK_TOOL_COLORS.size)
    ]
}

/**
 * The more advanced of two scheduling cards for the same question:
 * more reviews wins, then the longer interval, then the later due
 * date — the card further along the schedule (web
 * `isMoreAdvancedSrsCard`).
 */
fun isMoreAdvancedSrsCard(a: SrsCard, b: SrsCard): Boolean {
    if (a.reps != b.reps) return a.reps > b.reps
    if (a.intervalDays != b.intervalDays) return a.intervalDays > b.intervalDays
    return a.dueMs > b.dueMs
}

/** A scheduling card is usable for a merge when its numbers are sane. */
private fun SrsCard.isMergeable(): Boolean =
    ease.isFinite() && intervalDays.isFinite() && reps >= 0

/**
 * Fuse two or more decks into one new deck, or null when fewer than
 * two decks are given. [newId]/[color]/[nowMs] are injected so the
 * builder stays pure and testable; the caller mints the id.
 */
fun mergeDecks(
    decks: List<Deck>,
    newId: DeckId,
    title: String,
    subject: String,
    color: String,
    nowMs: Long,
): Deck? {
    if (decks.size < 2) return null

    val seen = HashSet<QuestionId>()
    val questions = mutableListOf<Question>()
    for (deck in decks) {
        for (question in deck.questions) {
            if (seen.add(question.id)) questions += question
        }
    }

    val srs = LinkedHashMap<QuestionId, SrsCard>()
    for (deck in decks) {
        for ((id, card) in deck.srs) {
            if (id !in seen || !card.isMergeable()) continue
            val existing = srs[id]
            if (existing == null || isMoreAdvancedSrsCard(card, existing)) {
                srs[id] = card
            }
        }
    }

    // Notes first-wins (#122): the first deck carrying a note for a
    // surviving question keeps it; later decks never overwrite.
    val notes = LinkedHashMap<QuestionId, String>()
    for (deck in decks) {
        for ((id, note) in deck.notes) {
            if (id in seen && id !in notes) notes[id] = note
        }
    }

    fun unionIds(pick: (Deck) -> Set<QuestionId>): Set<QuestionId> =
        decks.flatMapTo(LinkedHashSet()) { pick(it) }
            .filterTo(LinkedHashSet()) { it in seen }

    fun unionStrings(pick: (Deck) -> List<String>): List<String> =
        decks.flatMapTo(LinkedHashSet()) { pick(it) }.toList()

    return Deck(
        id = newId,
        title = title,
        subject = subject,
        description = null,
        color = color,
        tags = unionStrings { it.tags },
        createdAtMs = nowMs,
        lastStudiedAtMs = null,
        favorite = false,
        questions = questions,
        masteredIds = unionIds { it.masteredIds },
        bookmarks = unionIds { it.bookmarks },
        suspended = unionIds { it.suspended },
        notes = notes,
        srs = srs,
        labelIds = unionStrings { it.labelIds },
        linkedModuleIds = unionStrings { it.linkedModuleIds },
    )
}

/** How a deck split groups its questions (web `SplitMode`). */
enum class DeckSplitMode { TAGS, SIZE }

/** One split piece before it becomes a deck: title, tags, questions. */
data class DeckSplitGroup(
    val title: String,
    val tags: List<String>,
    val questions: List<Question>,
)

/**
 * Normalise a requested split size (web #122): NaN reads as 1, the
 * value is floored, then clamped to 1..200. Infinity clamps to 200.
 */
fun normalizeSplitSize(size: Double): Int = when {
    size.isNaN() -> 1
    size == Double.POSITIVE_INFINITY -> 200
    size == Double.NEGATIVE_INFINITY -> 1
    else -> floor(size).toInt().coerceIn(1, 200)
}

/**
 * Group [deck]'s questions for splitting, partitioning by position
 * so duplicate question ids are each kept exactly once. Tag mode
 * returns one group per picked tag (possibly empty — the caller
 * filters, as web does) plus an "other" group when anything is
 * left over; size mode chunks in order. Group titles follow web:
 * `Title — tag`, `Title — other`, `Title (n)`.
 */
fun splitDeckGroups(
    deck: Deck,
    mode: DeckSplitMode,
    size: Double,
    pickedTags: List<String>,
): List<DeckSplitGroup> = when (mode) {
    DeckSplitMode.TAGS -> {
        val byTag = pickedTags.associateWith { mutableListOf<Question>() }
        val other = mutableListOf<Question>()
        // Position partition: iterate positions, never an id set, so
        // a repeated id is assigned per occurrence.
        for (question in deck.questions) {
            val tag = pickedTags.firstOrNull { it in question.tags }
            if (tag == null) other += question else byTag.getValue(tag) += question
        }
        val groups = pickedTags.map { tag ->
            DeckSplitGroup(
                title = "${deck.title} — $tag",
                tags = listOf(tag),
                questions = byTag.getValue(tag),
            )
        }
        if (other.isEmpty()) {
            groups
        } else {
            groups + DeckSplitGroup(
                title = "${deck.title} — other",
                tags = emptyList(),
                questions = other,
            )
        }
    }
    DeckSplitMode.SIZE -> {
        val perDeck = normalizeSplitSize(size)
        deck.questions.chunked(perDeck).mapIndexed { index, chunk ->
            DeckSplitGroup(
                title = "${deck.title} (${index + 1})",
                tags = deck.tags,
                questions = chunk,
            )
        }
    }
}

/**
 * Build one split piece from [original]: fresh id/title/tags/colour,
 * its own questions only, and per-question state (SRS, mastered,
 * bookmarks, suspended, notes) filtered to those question ids.
 * Everything else — subject, description, favourite, STEM flags,
 * labels, linked modules, created/last-studied — carries over,
 * matching web's spread of the original deck. No learning path is
 * carried: Android derives paths from the piece's own cards.
 */
fun buildSplitDeckPiece(
    original: Deck,
    group: DeckSplitGroup,
    newId: DeckId,
    color: String,
): Deck {
    val ids = group.questions.mapTo(HashSet()) { it.id }
    return original.copy(
        id = newId,
        title = group.title,
        color = color,
        tags = group.tags,
        questions = group.questions,
        masteredIds = original.masteredIds.filterTo(LinkedHashSet()) { it in ids },
        bookmarks = original.bookmarks.filterTo(LinkedHashSet()) { it in ids },
        suspended = original.suspended.filterTo(LinkedHashSet()) { it in ids },
        notes = original.notes.filterKeys { it in ids },
        srs = original.srs.filterKeys { it in ids },
    )
}
