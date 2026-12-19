package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Progress

/**
 * Streak and lifetime-progress updates (web store `recordSession` formula).
 * Day keys are local-calendar `YYYY-MM-DD` strings supplied by the caller
 * from the device timezone; this layer never reads the wall clock.
 */

/**
 * Streak after studying on [today]: same day as [lastStudyDay] keeps the
 * streak, yesterday increments it, anything else (gap, first ever, or a
 * future last day from clock rollback) resets to 1.
 */
fun nextStreak(lastStudyDay: String?, today: String, yesterday: String, streakBefore: Int): Int =
    when (lastStudyDay) {
        today -> streakBefore
        yesterday -> streakBefore + 1
        else -> 1
    }

/** Totals of one finished session, as folded into [Progress]. */
data class SessionTotals(
    /** Non-skipped answers. */
    val answered: Int,
    val correct: Int,
    val skipped: Int,
    val xpEarned: Int,
    val durationMs: Long = 0L,
    val bestCombo: Int = 0,
    /** 0–100, correct over answered. */
    val accuracyPercent: Double = 0.0,
    val isQuiz: Boolean = false,
    val conceptStats: Map<String, ConceptStat> = emptyMap(),
)

/**
 * Fold a finished session into lifetime [Progress]: XP, totals, streak,
 * study-day counts, night-owl (hour < 4) / early-bird (4 ≤ hour < 7)
 * flags, quiz counters and concept stats. With [xpOnly], only XP is
 * granted — no history, streak or totals change (web `xpOnly` sessions).
 */
fun Progress.applySession(
    totals: SessionTotals,
    today: String,
    yesterday: String,
    hourOfDay: Int,
    xpOnly: Boolean = false,
): Progress {
    if (xpOnly) {
        return copy(
            xp = xp + totals.xpEarned,
            lifetimeXp = lifetimeXp + totals.xpEarned,
        )
    }
    val streakAfter = nextStreak(lastStudyDay, today, yesterday, streak)
    val mergedConcepts = conceptStats.toMutableMap()
    for ((concept, stat) in totals.conceptStats) {
        val previous = mergedConcepts[concept] ?: ConceptStat()
        mergedConcepts[concept] = ConceptStat(
            correct = previous.correct + stat.correct,
            total = previous.total + stat.total,
        )
    }
    return copy(
        xp = xp + totals.xpEarned,
        lifetimeXp = lifetimeXp + totals.xpEarned,
        totalAnswered = totalAnswered + totals.answered,
        totalCorrect = totalCorrect + totals.correct,
        totalIncorrect = totalIncorrect + (totals.answered - totals.correct),
        totalSkipped = totalSkipped + totals.skipped,
        studyTimeMs = studyTimeMs + totals.durationMs,
        streak = streakAfter,
        longestStreak = maxOf(longestStreak, streakAfter),
        lastStudyDay = today,
        studyDays = studyDays + (today to ((studyDays[today] ?: 0) + totals.answered)),
        nightOwl = nightOwl || hourOfDay < 4,
        earlyBird = earlyBird || (hourOfDay >= 4 && hourOfDay < 7),
        perfectQuizzes = perfectQuizzes +
            if (totals.isQuiz && totals.answered > 0 && totals.correct == totals.answered) 1 else 0,
        quizzesCompleted = quizzesCompleted + if (totals.isQuiz) 1 else 0,
        bestAccuracy = maxOf(bestAccuracy, totals.accuracyPercent),
        bestCombo = maxOf(bestCombo, totals.bestCombo),
        conceptStats = mergedConcepts,
    )
}
