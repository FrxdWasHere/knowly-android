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

private fun clampEase(ease: Double): Double {
    val finite = if (ease.isFinite()) ease else 2.5
    return minOf(3.0, maxOf(1.3, roundHalfUp(finite * 100.0) / 100.0))
}

/**
 * Sanitise a stored card before scheduling/preview: NaN/infinite ease or
 * interval (damaged backup) must not propagate into NaN intervals,
 * due=now, stage=MATURE. Ease falls back to 2.5, interval to 0, counts
 * clamp at 0 and cannot overflow on increment.
 */
private fun sanitizeCard(card: SrsCard): SrsCard = card.copy(
    ease = clampEase(card.ease),
    intervalDays = if (card.intervalDays.isFinite()) {
        card.intervalDays.coerceIn(0.0, 36_500.0)
    } else {
        0.0
    },
    reps = card.reps.coerceIn(0, Int.MAX_VALUE - 1),
    lapses = card.lapses.coerceIn(0, Int.MAX_VALUE - 1),
    streak = card.streak.coerceIn(0, Int.MAX_VALUE - 1),
)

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
    val c = sanitizeCard(card ?: newSrsCard(0L))
    fun clamp(days: Double): Double =
        if (days.isFinite()) minOf(cfg.maxIntervalDays, maxOf(0.0, days)) else 0.0
    return when (grade) {
        SrsGrade.AGAIN -> 0.0
        SrsGrade.HARD -> clamp(
            if (c.reps == 0) 1.0
            else maxOf(1.0, roundHalfUp(c.intervalDays * 1.2 * cfg.intervalModifier)),
        )
        SrsGrade.GOOD -> when {
            c.reps == 0 -> clamp(1.0)
            // Relearning (interval 0 after an "again"): graduate to
            // 1 day, never past a brand-new card graded Good (#109).
            c.intervalDays == 0.0 -> clamp(1.0)
            c.intervalDays <= 1.0 -> clamp(3.0)
            else -> clamp(maxOf(1.0, roundHalfUp(c.intervalDays * c.ease * cfg.intervalModifier)))
        }
        SrsGrade.EASY -> when {
            c.reps == 0 -> clamp(3.0)
            c.intervalDays == 0.0 -> clamp(2.0)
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
    val c = sanitizeCard(card ?: newSrsCard(nowMs))
    val interval = previewIntervalDays(c, grade, cfg)
    val easeDelta = when (grade) {
        SrsGrade.AGAIN -> -0.2
        SrsGrade.HARD -> -0.15
        SrsGrade.GOOD -> 0.0
        SrsGrade.EASY -> 0.12
    }
    val offsetMs = if (grade == SrsGrade.AGAIN) {
        roundHalfUp(cfg.learningStepMinutes * 60_000.0).toLong()
    } else {
        roundHalfUp(interval * DAY_MS.toDouble()).toLong()
    }
    val dueMs = if (nowMs > Long.MAX_VALUE - offsetMs) Long.MAX_VALUE else nowMs + offsetMs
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
fun cardStage(card: SrsCard?): SrsStage {
    if (card == null || card.reps <= 0) return SrsStage.NEW
    val interval = if (card.intervalDays.isFinite()) card.intervalDays else 0.0
    return when {
        interval < 1.0 -> SrsStage.LEARNING
        interval < 21.0 -> SrsStage.YOUNG
        else -> SrsStage.MATURE
    }
}

/** Due at or before [nowMs]; a missing card is always due. */
fun isDue(card: SrsCard?, nowMs: Long): Boolean = card == null || card.dueMs <= nowMs

/** Outcome of one answered question, for deriving an SRS grade. */
enum class AnswerOutcome { CORRECT, INCORRECT, SKIP }

/**
 * Derive the SRS grade from an answer outcome (web `gradeFromOutcome`):
 * skip → null (do not schedule), incorrect → again, correct → easy only for
 * fast (1..5999 ms), hint-free flashcard/short-answer recall, otherwise
 * good. Unknown answer time (null, 0 or negative — the default when a
 * caller does not measure) is never "instant recall".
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
        val fastRecall = timeMs != null && timeMs in 1L until 6_000L && !hintUsed &&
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

/**
 * Interval label for grade buttons (web `formatInterval`, #109):
 * interval 0 means "back in the learning step", labelled with the
 * configured step — never a hardcoded 10m the learner may have changed.
 */
fun formatInterval(days: Double, learningStepMinutes: Double = 10.0): String {
    val step = if (learningStepMinutes.isFinite()) {
        learningStepMinutes.coerceIn(1.0, 60.0)
    } else {
        10.0
    }
    return when {
        !days.isFinite() || days <= 0.0 ->
            if (step == step.toLong().toDouble()) "${step.toLong()}m" else "${step}m"
        days == 1.0 -> "1d"
        days < 30.0 ->
            if (days == days.toLong().toDouble()) "${days.toLong()}d" else "${days}d"
        else -> "${roundHalfUp(days / 30.0).toLong()}mo"
    }
}

/**
 * Amend, don't stack (web `amendSrsGrade`, Feature 125 + Phase 11):
 * recompute [card] — the state stored AFTER [previousGrade] was applied —
 * as if that grade had never happened, then apply [newGrade] to the
 * restored state. One fewer rep, the lapse back when the previous grade
 * was again, the ease delta reversed. The pre-miss interval is
 * unrecoverable (again zeroes it); Phase 11 restores it to 1 day, not 0,
 * so the corrected re-grade does not take the just-lapsed graduation
 * step a real lapse gets. The streak likewise cannot be restored
 * exactly after again (it was zeroed without recording the old value),
 * so it stays 0 — the safe side. Shared by the "I was actually right"
 * override and retry-incorrect correction: a corrected answer corrects
 * the record instead of stacking a second rep on the miss.
 */
fun amendSrsGrade(
    card: SrsCard,
    previousGrade: SrsGrade,
    newGrade: SrsGrade,
    nowMs: Long,
    config: SrsConfig = SrsConfig.DEFAULT,
): SrsCard {
    val c = sanitizeCard(card)
    val easeDelta = when (previousGrade) {
        SrsGrade.AGAIN -> -0.2
        SrsGrade.HARD -> -0.15
        SrsGrade.GOOD -> 0.0
        SrsGrade.EASY -> 0.12
    }
    val restored = c.copy(
        ease = clampEase(c.ease - easeDelta),
        intervalDays = if (previousGrade == SrsGrade.AGAIN) 1.0 else c.intervalDays,
        reps = maxOf(0, c.reps - 1),
        lapses = maxOf(0, c.lapses - if (previousGrade == SrsGrade.AGAIN) 1 else 0),
        streak = if (previousGrade == SrsGrade.AGAIN) 0 else maxOf(0, c.streak - 1),
    )
    return schedule(restored, newGrade, nowMs, config)
}

/** Web `isWeak`: a seen card that lapsed, lost ease, or has no streak. */
fun isWeakCard(card: SrsCard?): Boolean {
    if (card == null || card.reps <= 0) return false
    return card.lapses > 0 || card.ease < 2.4 || card.streak == 0
}

/**
 * One card as the exam-readiness planner sees it. Deck questions and
 * preserved exam-grade deck questions both project onto this shape, so
 * the 29 types plan together (full-unification slice): [dueMs] null =
 * brand new (due now), [suspended] cards are excluded entirely.
 */
data class ReadinessItem(
    val deckId: String,
    val deckTitle: String,
    val concept: String? = null,
    val dueMs: Long? = null,
    val weak: Boolean = false,
    val suspended: Boolean = false,
)

data class ExamReadinessDeck(
    val deckId: String,
    val deckTitle: String,
    /** Cards that must be seen before the exam: due now + due before it. */
    val workload: Int,
    /** Cards per day needed, spread evenly over the days left. */
    val cardsPerDay: Int,
    /** Local date (epoch ms, day start) the deck clears at planned pace. */
    val readyOnMs: Long,
    /** True when the planned pace clears this deck by exam day alone. */
    val onTrack: Boolean,
    /** Concepts dragging readiness: most weak cards first, top 3. */
    val draggingConcepts: List<Pair<String, Int>>,
)

data class ExamReadiness(
    /** Whole days left until the exam (0 = today). */
    val daysLeft: Int,
    val workload: Int,
    val cardsPerDay: Int,
    /** Local date (epoch ms, day start) the whole workload clears. */
    val readyOnMs: Long,
    /** True when the shared daily budget clears everything by exam day. */
    val onTrack: Boolean,
    /** Per-deck plans, heaviest workload first. */
    val perDeck: List<ExamReadinessDeck>,
)

/**
 * Exam-readiness planner (web `examReadiness`, Feature 128 + Phase 11):
 * "Am I ready for my exam on Friday, and what do I do each day?" The
 * workload is every active card due on or before exam day (new cards
 * count — they are due now), spread over the days left. Phase 11:
 * [dailyCapacity] is the learner's ONE daily budget shared across
 * decks, not a fresh budget per deck — the overall ready-on/on-track
 * verdict uses the total workload; per-deck ready-on still shows each
 * deck's own pace. Day math is local-calendar (DST-safe), unlike the
 * web DAY_MS arithmetic. A past exam date behaves like today.
 */
fun examReadiness(
    items: List<ReadinessItem>,
    examDateMs: Long,
    nowMs: Long,
    dailyCapacity: Int = 30,
    zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault(),
): ExamReadiness {
    // Corrupt/extreme epoch values clamp to a representable range
    // instead of throwing out of the planner.
    val clampedNowMs = nowMs.coerceIn(-62_167_219_200_000L, 253_402_300_799_999L)
    val clampedExamMs =
        examDateMs.coerceIn(-62_167_219_200_000L, 253_402_300_799_999L)
    val today = java.time.Instant.ofEpochMilli(clampedNowMs).atZone(zoneId).toLocalDate()
    val examDay = java.time.Instant.ofEpochMilli(clampedExamMs).atZone(zoneId).toLocalDate()
    val daysLeft = maxOf(0L, java.time.temporal.ChronoUnit.DAYS.between(today, examDay)).toInt()
    val capacity = maxOf(1, dailyCapacity)
    val span = daysLeft + 1 // today counts as a study day
    val examEndMs = examDay.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1

    fun ceilDiv(a: Int, b: Int): Int = if (a == 0) 0 else (a + b - 1) / b
    fun readyOn(workload: Int): java.time.LocalDate =
        today.plusDays(maxOf(0, ceilDiv(workload, capacity) - 1).toLong())

    val perDeck = items.groupBy { it.deckId }.map { (deckId, deckItems) ->
        var workload = 0
        val weakByConcept = mutableMapOf<String, Int>()
        for (item in deckItems) {
            if (item.suspended) continue
            if (item.dueMs == null || item.dueMs <= examEndMs) workload += 1
            if (item.weak) {
                val concept = item.concept?.trim()?.takeIf { it.isNotEmpty() } ?: "General"
                weakByConcept[concept] = (weakByConcept[concept] ?: 0) + 1
            }
        }
        val deckReady = readyOn(workload)
        ExamReadinessDeck(
            deckId = deckId,
            deckTitle = deckItems.first().deckTitle,
            workload = workload,
            cardsPerDay = ceilDiv(workload, span),
            readyOnMs = deckReady.atStartOfDay(zoneId).toInstant().toEpochMilli(),
            onTrack = !deckReady.isAfter(examDay),
            draggingConcepts = weakByConcept.entries
                .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(3)
                .map { it.key to it.value },
        )
    }.sortedWith(compareByDescending<ExamReadinessDeck> { it.workload }.thenBy { it.deckTitle })

    val workload = perDeck.sumOf { it.workload }
    val ready = readyOn(workload)
    return ExamReadiness(
        daysLeft = daysLeft,
        workload = workload,
        cardsPerDay = ceilDiv(workload, span),
        readyOnMs = ready.atStartOfDay(zoneId).toInstant().toEpochMilli(),
        onTrack = !ready.isAfter(examDay),
        perDeck = perDeck,
    )
}
