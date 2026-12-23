package io.github.frxdwashere.knowly.feature.print.builders

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSelectionMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSubset
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions

/**
 * Flashcard print pool + selection — Android mirror of web
 * `flashcardSelectionPool` / `normalizeFlashcardSelection` /
 * `selectFlashcardQuestions` (knowly #113, merged in web main
 * 7c39406). The pool is the active cards passing the subset and
 * question-type filters, in deck order; selection then takes all of
 * them, N randomly drawn under the persisted seed, or the inclusive
 * 1-based range. Range positions count into the filtered pool.
 */
object FlashcardSelection {

    /** A selection with every number validated against its pool. */
    data class Normalized(
        val mode: FlashcardSelectionMode,
        val count: Int,
        val start: Int,
        val end: Int,
        val seed: String,
    )

    /**
     * The pool a selection draws from. Due mirrors core `isDue`
     * (no SRS entry = brand new = due); missed = lapsed at least
     * once; bookmarked = in the deck's bookmark set. Suspended
     * cards never print.
     */
    fun pool(
        deck: Deck,
        subset: FlashcardSubset = FlashcardSubset.ALL,
        typeFilter: ExamQuestionType? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): List<Question> = deck.activeQuestions
        .filter {
            typeFilter == null || it.type.wireName == typeFilter.wireName
        }
        .filter { question ->
            when (subset) {
                FlashcardSubset.ALL -> true
                FlashcardSubset.BOOKMARKED -> question.id in deck.bookmarks
                FlashcardSubset.DUE -> {
                    val card = deck.srs[question.id]
                    card == null || card.dueMs <= nowMs
                }
                FlashcardSubset.MISSED ->
                    (deck.srs[question.id]?.lapses ?: 0) > 0
            }
        }

    fun pool(deck: Deck, options: PrintOptions, nowMs: Long): List<Question> =
        pool(deck, options.flashcardSubset, options.flashcardTypeFilter, nowMs)

    /**
     * The deck's preserved exam-grade questions passing the same
     * subset filters as [pool]: suspended never print, and
     * bookmarked / due / missed read the deck's per-question state
     * by question id, exactly as for native cards. The type filter
     * spans all 29 deck-wire types: a native filter excludes the
     * exam-grade pool, an exam-grade filter selects exactly that
     * type from it, and "all types" includes everything.
     */
    fun examPool(
        deck: Deck,
        examGradePool: List<ExamQuestion>,
        options: PrintOptions,
        nowMs: Long,
    ): List<ExamQuestion> = examGradePool.filter {
        examQuestionPasses(deck, it, options, nowMs)
    }

    /**
     * [examPool] over positioned entries: the subset/type
     * filters read the question, the authored position rides
     * along so the surviving pool interleaves in authored
     * order before selection.
     */
    @JvmName("examPoolEntries")
    fun examPool(
        deck: Deck,
        examGradeEntries: List<PreservedPrintQuestion>,
        options: PrintOptions,
        nowMs: Long,
    ): List<PreservedPrintQuestion> = examGradeEntries.filter {
        examQuestionPasses(deck, it.question, options, nowMs)
    }

    private fun examQuestionPasses(
        deck: Deck,
        question: ExamQuestion,
        options: PrintOptions,
        nowMs: Long,
    ): Boolean {
        val typeFilter = options.flashcardTypeFilter
        if (typeFilter != null && question.type != typeFilter) {
            return false
        }
        val id = QuestionId(question.id)
        return id !in deck.suspended && when (options.flashcardSubset) {
            FlashcardSubset.ALL -> true
            FlashcardSubset.BOOKMARKED -> id in deck.bookmarks
            FlashcardSubset.DUE -> {
                val card = deck.srs[id]
                card == null || card.dueMs <= nowMs
            }
            FlashcardSubset.MISSED ->
                (deck.srs[id]?.lapses ?: 0) > 0
        }
    }

    private fun clampValue(value: Int, fallback: Int, max: Int): Int {
        val raw = if (value == Int.MIN_VALUE) fallback else value
        return raw.coerceIn(1, maxOf(1, max))
    }

    /**
     * Counts and positions clamp into 1..poolSize; a backwards range
     * (From 10, To 5) reads as the same span forwards instead of
     * printing nothing. A blank seed falls back to the web default.
     */
    fun normalize(options: PrintOptions, poolSize: Int): Normalized {
        val from = clampValue(options.flashcardSelectionStart, 1, poolSize)
        val to = clampValue(options.flashcardSelectionEnd, 20, poolSize)
        return Normalized(
            mode = options.flashcardSelectionMode,
            count = clampValue(options.flashcardSelectionCount, 20, poolSize),
            start = minOf(from, to),
            end = maxOf(from, to),
            seed = options.flashcardSelectionSeed
                .takeIf { it.isNotEmpty() }
                ?: PrintOptions.DEFAULT_FLASHCARD_SEED,
        )
    }

    /**
     * Apply the selection to the filtered pool. Random draws without
     * replacement under the seed (same seed, same cards, same order
     * on every surface); range takes positions start..end in deck
     * order. The pool is never mutated.
     */
    fun <T> select(pool: List<T>, options: PrintOptions): List<T> {
        if (pool.isEmpty()) return emptyList()
        val normalized = normalize(options, pool.size)
        return when (normalized.mode) {
            FlashcardSelectionMode.RANDOM ->
                seededShuffle(pool, normalized.seed).take(normalized.count)
            FlashcardSelectionMode.RANGE ->
                pool.subList(normalized.start - 1, normalized.end)
            FlashcardSelectionMode.ALL -> pool.toList()
        }
    }

    /**
     * Web `seededShuffle`: FNV-1a hash of the seed string driving
     * mulberry32 Fisher-Yates. Identical algorithm, so the same
     * seed draws the same cards in the same order as web.
     */
    fun <T> seededShuffle(items: List<T>, seed: String): List<T> {
        val copy = items.toMutableList()
        var hash = 0x811c9dc5.toInt()
        for (ch in seed) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        var state = hash
        fun random(): Double {
            state += 0x6d2b79f5.toInt()
            var t = (state xor (state ushr 15)) * (1 or state)
            t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
            return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() /
                4294967296.0
        }
        for (i in copy.lastIndex downTo 1) {
            val j = (random() * (i + 1)).toInt().coerceIn(0, i)
            val tmp = copy[i]
            copy[i] = copy[j]
            copy[j] = tmp
        }
        return copy
    }
}
