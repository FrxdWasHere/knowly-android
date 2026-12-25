package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.deckQuestionPool
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion

/**
 * Assemble one deck's unified 29-type pool from its two storage
 * halves: [native] questions in authored order and the preserved
 * exam-grade side-channel entries. Only `deck`-container entries
 * owned by [deckId] join the pool — other decks' and other
 * containers' (lesson/module/assessment) entries never widen it —
 * and the merge is [deckQuestionPool]'s authored-position
 * interleave (legacy unpositioned entries append, native-typed
 * preserved entries drop).
 *
 * This is the pure half of the `deckQuestions()` read seam: the
 * repository reads both halves from one snapshot (Room: a single
 * transaction) and assembles here, so every caller sees the same
 * pool shape instead of re-deriving the filter + merge after two
 * separate reads that could skew across a concurrent write.
 */
internal fun assembleDeckQuestions(
    native: List<Question>,
    preserved: List<PreservedExamQuestion>,
    deckId: String,
): List<DeckQuestion> = deckQuestionPool(
    native = native,
    preserved = preserved
        .filter { it.container == "deck" && it.containerId == deckId }
        .map { it.position to it.question },
)

/**
 * Assemble the wider [DeckPoolSnapshot] for [deck] from a
 * preserved-entries read, however wide that read was: the whole
 * blob, one container, or one deck's pre-grouped entries all
 * converge here. [DeckPoolSnapshot.preserved] is exactly the
 * preserved half of [DeckPoolSnapshot.questions] — this deck's
 * `deck`-container, exam-grade entries, in read order, verbatim
 * `rawJson`/position intact. Other decks'/containers' entries
 * and native-typed entries (which the Room blob parse already
 * drops, and [assembleDeckQuestions] drops from the pool) never
 * surface in `preserved` either, so editor-draft / print-save /
 * mastered-count consumers cannot resurrect an entry the pool
 * itself excluded.
 *
 * This is the one snapshot builder every `deckPool()` /
 * `deckPools()` implementation feeds — interface default, Room
 * single, Room batch — so the three cannot drift apart, and a
 * future shadow-row read (deck storage P3) only has to produce
 * the same two halves to inherit the seam's exact shape.
 */
internal fun assembleDeckPool(
    deck: Deck,
    preserved: List<PreservedExamQuestion>,
): DeckPoolSnapshot {
    val own = preserved.filter {
        it.container == "deck" &&
            it.containerId == deck.id.value &&
            it.question.type.examGrade
    }
    return DeckPoolSnapshot(
        deck = deck,
        questions = assembleDeckQuestions(
            native = deck.questions,
            preserved = own,
            deckId = deck.id.value,
        ),
        preserved = own,
    )
}

/**
 * Ids of [deckId]'s preserved exam-grade pool: exactly the
 * preserved half of [assembleDeckQuestions] for the same inputs,
 * as a set (duplicate entries collapse). Other decks' and other
 * containers' entries never widen it, and native-typed entries
 * drop — the Room blob parse already drops those, so filtering
 * here too keeps every read path (one-shot pool, live
 * `observeDeckExamGradeIds`) on the identical set.
 */
internal fun examGradeIdsOf(
    preserved: List<PreservedExamQuestion>,
    deckId: String,
): Set<QuestionId> = preserved
    .filter {
        it.container == "deck" &&
            it.containerId == deckId &&
            it.question.type.examGrade
    }
    .mapTo(HashSet()) { QuestionId(it.question.id) }
