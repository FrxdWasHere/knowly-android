package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.Question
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
