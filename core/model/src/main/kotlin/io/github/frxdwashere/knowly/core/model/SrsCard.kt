package io.github.frxdwashere.knowly.core.model

/** Self-grade for a spaced-repetition review, wire names as in web `srs.ts`. */
enum class SrsGrade(val wireName: String) {
    AGAIN("again"),
    HARD("hard"),
    GOOD("good"),
    EASY("easy"),
    ;

    companion object {
        fun fromWireName(name: String): SrsGrade? =
            entries.firstOrNull { it.wireName == name }
    }
}

/**
 * Scheduling state for one question (web `SrsCard`, stored per deck keyed by
 * question id). An absent card means brand new and always due.
 *
 * Numbers keep web fidelity: [ease] is clamped to 1.3–3.0 at 2 decimal
 * places by the scheduler, [intervalDays] is 0 while relearning today.
 * Timestamps are epoch milliseconds; [lastReviewedMs] is 0 for a new card.
 */
data class SrsCard(
    val ease: Double = 2.5,
    val intervalDays: Double = 0.0,
    val dueMs: Long = 0L,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewedMs: Long = 0L,
    val streak: Int = 0,
)

/**
 * Tunable scheduler knobs (web `settings.srs`). Values are clamped on every
 * use by the domain scheduler, so a damaged backup cannot collapse every
 * interval; see `clampSrsConfig` in `:core:domain`.
 */
data class SrsConfig(
    /** Minutes a forgotten card waits before it comes back (clamped 1–60). */
    val learningStepMinutes: Double = 10.0,
    /** Multiplier applied to the interval on an "easy" grade (clamped 1–1.6). */
    val easyBonus: Double = 1.25,
    /** Global multiplier applied to every scheduled interval (clamped 0.5–2). */
    val intervalModifier: Double = 1.0,
    /** Hard ceiling so intervals never explode (clamped 30–730). */
    val maxIntervalDays: Double = 365.0,
    /** New cards one Daily Review session introduces (clamped 0–100). */
    val dailyNewCardCap: Int = 20,
) {
    companion object {
        val DEFAULT: SrsConfig = SrsConfig()
    }
}

/** Coarse maturity bucket of a card, derived from reps/interval. */
enum class SrsStage(val wireName: String) {
    NEW("new"),
    LEARNING("learning"),
    YOUNG("young"),
    MATURE("mature"),
}
