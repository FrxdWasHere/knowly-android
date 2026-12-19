package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsConfig
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.core.model.SrsStage
import kotlin.math.floor

/**
 * Spaced repetition: the web SM-2 variant (`srs.ts`), ported against the
 * golden vectors in `fixtures/golden-vectors.json`. All functions are pure;
 * `nowMs` is injected epoch milliseconds.
 */

const val DAY_MS: Long = 86_400_000L

/** A brand-new card: ease 2.5, interval 0, due now, no reps/lapses/streak. */
fun newSrsCard(nowMs: Long): SrsCard = SrsCard(
    ease = 2.5,
    intervalDays = 0.0,
    dueMs = nowMs,
    reps = 0,
    lapses = 0,
    lastReviewedMs = 0L,
    streak = 0,
)

private fun clampNumber(value: Double, min: Double, max: Double, fallback: Double): Double {
    val n = if (value.isFinite()) value else fallback
    return minOf(max, maxOf(min, n))
}

/**
 * Clamp every scheduler knob to its web range; non-finite values fall back
 * to the default for that knob. Applied on every scheduler use so imported
 * or damaged configs cannot collapse intervals.
 */
fun clampSrsConfig(config: SrsConfig = SrsConfig.DEFAULT): SrsConfig {
    val d = SrsConfig.DEFAULT
    return SrsConfig(
        learningStepMinutes = clampNumber(config.learningStepMinutes, 1.0, 60.0, d.learningStepMinutes),
        easyBonus = clampNumber(config.easyBonus, 1.0, 1.6, d.easyBonus),
        intervalModifier = clampNumber(config.intervalModifier, 0.5, 2.0, d.intervalModifier),
        maxIntervalDays = clampNumber(config.maxIntervalDays, 30.0, 730.0, d.maxIntervalDays),
        dailyNewCardCap = config.dailyNewCardCap.coerceIn(0, 100),
    )
}

/** Round half up (JS `Math.round` for the non-negative values used here). */
private fun roundHalfUp(value: Double): Double = floor(value + 0.5)

private fun clampEase(ease: Double): Double =
    minOf(3.0, maxOf(1.3, roundHalfUp(ease * 100.0) / 100.0))

/**
 * Interval in days [grade] would produce for [card] (null = new card),
 * without mutating anything. Again is always 0 (relearning step instead).
 */
fun previewIntervalDays(
    card: SrsCard?,
    grade: SrsGrade,
    config: SrsConfig = SrsConfig.DEFAULT,
): Double {
    val cfg = clampSrsConfig(config)
    val c = card ?: newSrsCard(0L)
    fun clamp(days: Double): Double = minOf(cfg.maxIntervalDays, maxOf(0.0, days))
    return when (grade) {
        SrsGrade.AGAIN -> 0.0
        SrsGrade.HARD -> clamp(
            if (c.reps == 0) 1.0
            else maxOf(1.0, roundHalfUp(c.intervalDays * 1.2 * cfg.intervalModifier)),
        )
        SrsGrade.GOOD -> when {
            c.reps == 0 -> clamp(1.0)
            c.intervalDays <= 1.0 -> clamp(3.0)
            else -> clamp(maxOf(1.0, roundHalfUp(c.intervalDays * c.ease * cfg.intervalModifier)))
        }
        SrsGrade.EASY -> when {
            c.reps == 0 -> clamp(3.0)
            c.intervalDays <= 1.0 -> clamp(5.0)
            else -> clamp(
                maxOf(
                    2.0,
                    roundHalfUp(c.intervalDays * c.ease * cfg.easyBonus * cfg.intervalModifier),
                ),
            )
        }
    }
}

/**
 * Apply a review [grade] at [nowMs] and return the next card.
 * Again: due in the learning step (default 10 min), ease −0.2, lapse +1,
 * streak 0. Hard: ease −0.15. Good: ease unchanged. Easy: ease +0.12.
 * Ease is clamped to 1.3–3.0 at 2dp; reps always increment.
 */
fun schedule(
    card: SrsCard?,
    grade: SrsGrade,
    nowMs: Long,
    config: SrsConfig = SrsConfig.DEFAULT,
): SrsCard {
    val cfg = clampSrsConfig(config)
    val c = card ?: newSrsCard(nowMs)
    val interval = previewIntervalDays(c, grade, cfg)
    val easeDelta = when (grade) {
        SrsGrade.AGAIN -> -0.2
        SrsGrade.HARD -> -0.15
        SrsGrade.GOOD -> 0.0
        SrsGrade.EASY -> 0.12
    }
    val dueMs = if (grade == SrsGrade.AGAIN) {
        nowMs + roundHalfUp(cfg.learningStepMinutes * 60_000.0).toLong()
    } else {
        nowMs + roundHalfUp(interval * DAY_MS.toDouble()).toLong()
    }
    return SrsCard(
        ease = clampEase(c.ease + easeDelta),
        intervalDays = interval,
        dueMs = dueMs,
        reps = c.reps + 1,
        lapses = c.lapses + if (grade == SrsGrade.AGAIN) 1 else 0,
        lastReviewedMs = nowMs,
        streak = if (grade == SrsGrade.AGAIN) 0 else c.streak + 1,
    )
}

/** Maturity bucket: new (no card / 0 reps), learning (<1d), young (<21d), mature (≥21d). */
fun cardStage(card: SrsCard?): SrsStage = when {
    card == null || card.reps == 0 -> SrsStage.NEW
    card.intervalDays < 1.0 -> SrsStage.LEARNING
    card.intervalDays < 21.0 -> SrsStage.YOUNG
    else -> SrsStage.MATURE
}

/** Due at or before [nowMs]; a missing card is always due. */
fun isDue(card: SrsCard?, nowMs: Long): Boolean = card == null || card.dueMs <= nowMs

/** Outcome of one answered question, for deriving an SRS grade. */
enum class AnswerOutcome { CORRECT, INCORRECT, SKIP }

/**
 * Derive the SRS grade from an answer outcome (web `gradeFromOutcome`):
 * skip → null (do not schedule), incorrect → again, correct → easy only for
 * fast (<6000 ms), hint-free flashcard/short-answer recall, otherwise good.
 */
fun gradeFromOutcome(
    outcome: AnswerOutcome,
    timeMs: Long? = null,
    type: QuestionType? = null,
    hintUsed: Boolean = false,
): SrsGrade? = when (outcome) {
    AnswerOutcome.SKIP -> null
    AnswerOutcome.INCORRECT -> SrsGrade.AGAIN
    AnswerOutcome.CORRECT -> {
        val fastRecall = timeMs != null && timeMs < 6_000L && !hintUsed &&
            (type == QuestionType.FLASHCARD || type == QuestionType.SHORT_ANSWER)
        if (fastRecall) SrsGrade.EASY else SrsGrade.GOOD
    }
}

/**
 * In-round retry cap: a card already graded "again" this round must not be
 * re-graded on its retry, or a correct retry would erase the relearning
 * step. Returns null when the retry must not be graded at all.
 */
fun capRetryGrade(grade: SrsGrade, gradedAgainThisRound: Boolean): SrsGrade? =
    if (gradedAgainThisRound) null else grade
