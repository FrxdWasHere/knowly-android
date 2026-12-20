package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.cardStage
import io.github.frxdwashere.knowly.core.domain.isDue
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsStage

/**
 * One question joined with its deck identity and per-card study state.
 * This is the unit every study-systems engine works on; it is derived
 * from real [Deck] data only — there is no sample/fake card anywhere
 * in this module.
 */
data class StudyCard(
    val deckId: DeckId,
    val deckTitle: String,
    val subject: String,
    val question: Question,
    val srs: SrsCard? = null,
    val bookmarked: Boolean = false,
    val suspended: Boolean = false,
    val mastered: Boolean = false,
    val note: String? = null,
    val deckTags: List<String> = emptyList(),
) {
    /** Stable cross-deck identity: question ids are only unique per deck. */
    val key: String get() = "${deckId.value}\u0001${question.id.value}"
    val stage: SrsStage get() = cardStage(srs)
    val isNew: Boolean get() = srs == null || srs.reps <= 0
    fun isDueAt(nowMs: Long): Boolean = !suspended && isDue(srs, nowMs)
    /** Question tags plus deck tags, de-duplicated, authored order kept. */
    val allTags: List<String> get() = (question.tags + deckTags).distinct()
}

fun Deck.toStudyCards(): List<StudyCard> = questions.map { q ->
    StudyCard(
        deckId = id, deckTitle = title, subject = subject, question = q,
        srs = srs[q.id], bookmarked = q.id in bookmarks,
        suspended = q.id in suspended, mastered = q.id in masteredIds,
        note = notes[q.id], deckTags = tags,
    )
}

fun List<Deck>.toStudyCards(): List<StudyCard> = flatMap { it.toStudyCards() }

/** Web `weakness()` (srs.ts): higher = shakier. Unseen cards score 0. */
fun weakness(card: SrsCard?): Double {
    if (card == null || card.reps <= 0) return 0.0
    val ease = if (card.ease.isFinite()) card.ease else 2.5
    return card.lapses.coerceAtLeast(0) * 3.0 +
        maxOf(0.0, 2.5 - ease) * 4.0 - minOf(card.streak.coerceAtLeast(0), 5)
}

/** Web `isWeak()`: seen, and lapsed / low ease / no streak. */
fun isWeak(card: SrsCard?): Boolean {
    if (card == null || card.reps <= 0) return false
    val ease = if (card.ease.isFinite()) card.ease else 2.5
    return card.lapses > 0 || ease < 2.4 || card.streak <= 0
}

/** Web `LEECH_THRESHOLD`: lapses at which a card is a leech. */
const val LEECH_THRESHOLD: Int = 3
