package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.AnswerRecord
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.SrsGrade
import kotlin.math.floor
import kotlin.math.pow

/**
 * XP and levels (web `gamification.ts`), ported against the golden vectors
 * in `fixtures/golden-vectors.json`.
 */

const val XP_PER_ANSWER: Int = 2
const val XP_PER_CORRECT: Int = 8

/** Combo multiplier tiers: ≥3 → 1.5, ≥5 → 2, ≥10 → 2.5, ≥15 → 3. */
fun comboMultiplier(combo: Int): Double = when {
    combo >= 15 -> 3.0
    combo >= 10 -> 2.5
    combo >= 5 -> 2.0
    combo >= 3 -> 1.5
    else -> 1.0
}

private fun roundHalfUpToInt(value: Double): Int = floor(value + 0.5).toInt()

/**
 * XP for one answer. Correct = base 10 (2 + 8) + difficulty bonus
 * (medium +2, hard +4), times the combo multiplier, rounded half up.
 * Wrong or skipped earns 0. [combo] is the combo *before* this answer
 * (consecutive correct answers so far), matching the web replay order.
 */
fun xpForAnswer(correct: Boolean, skipped: Boolean, difficulty: Difficulty, combo: Int): Int {
    if (skipped || !correct) return 0
    val difficultyBonus = when (difficulty) {
        Difficulty.HARD -> 4
        Difficulty.MEDIUM -> 2
        Difficulty.EASY -> 0
    }
    val base = XP_PER_ANSWER + XP_PER_CORRECT + difficultyBonus
    return roundHalfUpToInt(base * comboMultiplier(combo))
}

/** [xpForAnswer] for a recorded answer. */
fun xpForAnswer(record: AnswerRecord, combo: Int): Int =
    xpForAnswer(record.correct, record.skipped, record.difficulty, combo)

/**
 * Daily Review XP by self-grade: again 0, hard half the base (rounded),
 * good the base, easy base + 2. Combo does not apply (combo 0 base).
 */
fun xpForReviewGrade(grade: SrsGrade, difficulty: Difficulty): Int {
    if (grade == SrsGrade.AGAIN) return 0
    val base = xpForAnswer(correct = true, skipped = false, difficulty = difficulty, combo = 0)
    return when (grade) {
        SrsGrade.AGAIN -> 0
        SrsGrade.HARD -> roundHalfUpToInt(base / 2.0)
        SrsGrade.GOOD -> base
        SrsGrade.EASY -> base + 2
    }
}

/** [xpForReviewGrade] for a recorded answer; a wrong/skipped record earns via its base. */
fun xpForReviewGrade(grade: SrsGrade, record: AnswerRecord): Int {
    if (grade == SrsGrade.AGAIN) return 0
    val base = xpForAnswer(record, combo = 0)
    return when (grade) {
        SrsGrade.AGAIN -> 0
        SrsGrade.HARD -> roundHalfUpToInt(base / 2.0)
        SrsGrade.GOOD -> base
        SrsGrade.EASY -> base + 2
    }
}

/** Level position derived from cumulative XP. */
data class LevelInfo(
    val level: Int,
    /** XP earned inside the current level. */
    val intoLevel: Long,
    /** XP needed to finish the current level. */
    val needed: Long,
    /** Progress through the current level, 0–100. */
    val pct: Double,
)

/**
 * Level curve: level 1 needs 100 XP; each following level n needs
 * `round(100 * n^1.35)` XP (L2 at 100 cumulative, L3 at 355).
 *
 * Hostile XP is sanitised: negative reads as 0, and the input saturates
 * at [MAX_LEVEL_XP] so a damaged/hostile XP near Long.MAX_VALUE cannot
 * turn this into a billions-of-iterations loop on the UI thread (the
 * saturated loop is ~10^5 iterations; legitimate XP never nears it).
 */
const val MAX_LEVEL_XP: Long = 1_000_000_000_000_000L

fun levelFromXp(xp: Long): LevelInfo {
    var level = 1
    var required = 100L
    var remaining = xp.coerceIn(0L, MAX_LEVEL_XP)
    while (remaining >= required) {
        remaining -= required
        level += 1
        required = roundHalfUpToInt(100.0 * level.toDouble().pow(1.35)).toLong()
    }
    return LevelInfo(
        level = level,
        intoLevel = remaining,
        needed = required,
        pct = remaining.toDouble() / required.toDouble() * 100.0,
    )
}

/** Longest run of consecutive correct, non-skipped answers. */
fun bestComboOfAnswers(answers: List<AnswerRecord>): Int {
    var best = 0
    var combo = 0
    for (answer in answers) {
        combo = if (answer.correct && !answer.skipped) combo + 1 else 0
        if (combo > best) best = combo
    }
    return best
}

/**
 * One record per question, decided by the first attempt (study retries of
 * the same card do not double-count in session totals).
 */
fun firstAttemptPerQuestion(answers: List<AnswerRecord>): List<AnswerRecord> {
    val firstByQuestion = LinkedHashMap<io.github.frxdwashere.knowly.core.model.QuestionId, AnswerRecord>()
    for (answer in answers) {
        if (answer.questionId !in firstByQuestion) {
            firstByQuestion[answer.questionId] = answer
        }
    }
    return firstByQuestion.values.toList()
}
