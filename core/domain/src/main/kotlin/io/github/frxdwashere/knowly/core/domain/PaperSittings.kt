package io.github.frxdwashere.knowly.core.domain

import kotlin.math.floor

/**
 * Past-paper sitting rules (web `src/lib/papers.ts` +
 * `validateSittingInput` in the `/papers` route): a sitting is
 * one attempt at a printed paper, scored by hand against the
 * answer key. Score is a whole number within the paper's
 * question count; minutes is optional but, when given, a whole
 * number >= 0. Percentages round half-up like web `Math.round`.
 */
enum class PaperSittingInputError { SCORE, MINUTES }

object PaperSittingLogic {

    /**
     * The first input error, or null when the sitting is valid.
     * Raw text in, exactly as typed: blank score, fractions,
     * negatives, non-numeric text and scores above [total] all
     * fail; blank minutes means "not timed".
     */
    fun validate(
        score: String,
        minutes: String,
        total: Int,
    ): PaperSittingInputError? {
        val parsedScore = score.trim().toIntOrNull()
        if (parsedScore == null || parsedScore < 0 ||
            parsedScore > total
        ) {
            return PaperSittingInputError.SCORE
        }
        if (minutes.isNotBlank()) {
            val parsedMinutes = minutes.trim().toIntOrNull()
            if (parsedMinutes == null || parsedMinutes < 0) {
                return PaperSittingInputError.MINUTES
            }
        }
        return null
    }

    /** Web percentage: half-up, 0 for an empty paper. */
    fun percentage(score: Int, total: Int): Int =
        if (total <= 0) {
            0
        } else {
            floor(
                score.coerceIn(0, total).toDouble() / total * 100 + 0.5,
            ).toInt()
        }

    /**
     * Web `averagePercentage`: mean of every sitting percentage
     * across papers, half-up; null when nothing was ever sat.
     * Non-finite entries (corrupt blob values) are ignored.
     */
    fun averagePercentage(percentages: List<Double>): Int? {
        val finite = percentages.filter { it.isFinite() }
        if (finite.isEmpty()) return null
        return floor(finite.sum() / finite.size + 0.5).toInt()
    }
}
