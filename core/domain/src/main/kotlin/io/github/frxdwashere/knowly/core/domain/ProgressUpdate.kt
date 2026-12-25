package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Progress
import kotlin.math.floor

/**
 * Streak and lifetime-progress updates (web store `recordSession` formula).
 * Day keys are local-calendar `YYYY-MM-DD` strings supplied by the caller
 * from the device timezone; this layer never reads the wall clock.
 *
 * Replay safety: [SessionTotals.sessionId] is the idempotency token.
 * Applying totals whose session id is already in
 * [Progress.appliedSessionIds] returns the progress unchanged, so a
 * process-death replay of "finish" cannot double-grant XP, totals,
 * streak or quiz credit. Callers must supply a stable, unique session id
 * (the same id on retry, a fresh id per real session) and persist
 * [Progress.appliedSessionIds] with the rest of progress. A blank id
 * keeps legacy behaviour (always applies) and is NOT replay-safe.
 */

/**
 * Streak after studying on [today]: same day as [lastStudyDay] keeps the
 * streak, yesterday increments it, anything else (gap, first ever, or a
 * future last day from clock rollback) resets to 1. Hostile streak values
 * are sanitised (negative reads as 0, increments saturate).
 */
fun nextStreak(lastStudyDay: String?, today: String, yesterday: String, streakBefore: Int): Int {
    val before = streakBefore.coerceIn(0, MAX_STREAK)
    return when (lastStudyDay) {
        today -> before
        yesterday -> minOf(MAX_STREAK, before + 1)
        else -> 1
    }
}

/**
 * Score percentage over every question ASKED (web #109): a skip is a
 * blank, so 1 correct + 29 skips scores 3%, never 100% / perfect.
 * Accuracy among answered is a different, separately labelled stat.
 */
fun quizScorePercentage(correct: Int, totalAsked: Int): Int =
    if (totalAsked > 0) {
        // Half-up like JS Math.round (1/8 = 12.5% reads 13, not the
        // 12 that Kotlin round's ties-to-even would give).
        floor(correct.coerceIn(0, totalAsked) * 100.0 / totalAsked + 0.5).toInt()
    } else {
        0
    }

/**
 * The streak as it stands today (web #109): the stored streak only
 * updates when a session is recorded, so a month-old streak must not
 * display as current. Studied today or yesterday = alive; else 0.
 * Day keys are caller-supplied local-calendar `YYYY-MM-DD`.
 */
fun currentStreak(progress: Progress, today: String, yesterday: String): Int =
    if (progress.streak <= 0) {
        0
    } else if (progress.lastStudyDay == today || progress.lastStudyDay == yesterday) {
        progress.streak.coerceAtMost(MAX_STREAK)
    } else {
        0
    }

private const val MAX_STREAK = 100_000
private const val MAX_APPLIED_SESSION_IDS = 512

/** Totals of one finished session, as folded into [Progress]. */
data class SessionTotals(
    /** Non-skipped first-attempt answers. */
    val answered: Int,
    val correct: Int,
    val skipped: Int,
    val xpEarned: Int,
    val durationMs: Long = 0L,
    val bestCombo: Int = 0,
    /** 0–100 score over asked (skips are blanks, #109). */
    val accuracyPercent: Double = 0.0,
    val isQuiz: Boolean = false,
    val conceptStats: Map<String, ConceptStat> = emptyMap(),
    /** Idempotency token; see file doc. Blank = legacy, not replay-safe. */
    val sessionId: String = "",
)

private fun saturatingAdd(a: Long, b: Long): Long =
    if (b > 0 && a > Long.MAX_VALUE - b) Long.MAX_VALUE else a + b

private fun saturatingAdd(a: Int, b: Int): Int =
    if (b > 0 && a > Int.MAX_VALUE - b) Int.MAX_VALUE else a + b

/**
 * Fold a finished session into lifetime [Progress]: XP, totals, streak,
 * study-day counts, night-owl (hour < 4) / early-bird (4 ≤ hour < 7)
 * flags, quiz counters and concept stats. With [xpOnly], only XP is
 * granted — no history, streak or totals change (web `xpOnly` sessions).
 *
 * Empty / all-skipped sessions earn no streak, study-day, quiz or
 * accuracy credit (only the idempotency token is recorded). Hostile
 * totals/progress values (negative, NaN, overflowing) are sanitised
 * instead of propagating.
 */
fun Progress.applySession(
    totals: SessionTotals,
    today: String,
    yesterday: String,
    hourOfDay: Int,
    xpOnly: Boolean = false,
): Progress {
    val token = totals.sessionId.trim()
    // A ledger restored from a damaged backup may carry padded,
    // blank or duplicate tokens; normalize before the replay check
    // or a padded stored token fails to block a double grant.
    val ledger = appliedSessionIds
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .takeLast(MAX_APPLIED_SESSION_IDS)
    if (token.isNotEmpty() && token in ledger) {
        return if (ledger == appliedSessionIds) {
            this
        } else {
            copy(appliedSessionIds = ledger)
        }
    }
    val recordedIds = if (token.isEmpty()) {
        ledger
    } else {
        (ledger + token).takeLast(MAX_APPLIED_SESSION_IDS)
    }

    val answered = totals.answered.coerceAtLeast(0)
    val correct = totals.correct.coerceIn(0, answered)
    val skipped = totals.skipped.coerceAtLeast(0)
    val xpGain = totals.xpEarned.coerceAtLeast(0).toLong()
    val baseXp = xp.coerceAtLeast(0)
    val baseLifetimeXp = lifetimeXp.coerceAtLeast(0)

    if (xpOnly) {
        return copy(
            xp = saturatingAdd(baseXp, xpGain),
            lifetimeXp = saturatingAdd(baseLifetimeXp, xpGain),
            appliedSessionIds = recordedIds,
        )
    }
    if (answered == 0) {
        // No streak/quiz/accuracy credit for empty or all-skipped
        // sessions; record only the token so a replay stays a no-op.
        return copy(appliedSessionIds = recordedIds)
    }

    val streakAfter = nextStreak(lastStudyDay, today, yesterday, streak)
    val mergedConcepts = conceptStats.toMutableMap()
    for ((concept, stat) in totals.conceptStats) {
        val previous = mergedConcepts[concept] ?: ConceptStat()
        val statTotal = stat.total.coerceAtLeast(0)
        val statCorrect = stat.correct.coerceIn(0, statTotal)
        val previousTotal = previous.total.coerceAtLeast(0)
        mergedConcepts[concept] = ConceptStat(
            // A corrupt stored tally (correct > total) is repaired,
            // not carried forward past 100% concept accuracy.
            correct = saturatingAdd(
                previous.correct.coerceIn(0, previousTotal),
                statCorrect,
            ),
            total = saturatingAdd(previousTotal, statTotal),
        )
    }
    val accuracy = if (totals.accuracyPercent.isFinite()) {
        totals.accuracyPercent.coerceIn(0.0, 100.0)
    } else {
        0.0
    }
    val hour = hourOfDay.coerceIn(0, 23)
    return copy(
        xp = saturatingAdd(baseXp, xpGain),
        lifetimeXp = saturatingAdd(baseLifetimeXp, xpGain),
        totalAnswered = saturatingAdd(totalAnswered.coerceAtLeast(0), answered),
        totalCorrect = saturatingAdd(totalCorrect.coerceAtLeast(0), correct),
        totalIncorrect = saturatingAdd(
            totalIncorrect.coerceAtLeast(0), answered - correct,
        ),
        totalSkipped = saturatingAdd(totalSkipped.coerceAtLeast(0), skipped),
        studyTimeMs = saturatingAdd(
            studyTimeMs.coerceAtLeast(0), totals.durationMs.coerceAtLeast(0),
        ),
        streak = streakAfter,
        longestStreak = maxOf(longestStreak.coerceAtLeast(0), streakAfter),
        lastStudyDay = today,
        studyDays = studyDays + (today to saturatingAdd(
            (studyDays[today] ?: 0).coerceAtLeast(0), answered,
        )),
        nightOwl = nightOwl || hour < 4,
        earlyBird = earlyBird || (hour >= 4 && hour < 7),
        perfectQuizzes = saturatingAdd(
            perfectQuizzes.coerceAtLeast(0),
            if (totals.isQuiz && skipped == 0 && correct == answered) 1 else 0,
        ),
        quizzesCompleted = saturatingAdd(
            quizzesCompleted.coerceAtLeast(0), if (totals.isQuiz) 1 else 0,
        ),
        bestAccuracy = maxOf(
            if (bestAccuracy.isFinite()) bestAccuracy.coerceIn(0.0, 100.0) else 0.0,
            accuracy,
        ),
        bestCombo = maxOf(bestCombo.coerceAtLeast(0), totals.bestCombo.coerceAtLeast(0)),
        conceptStats = mergedConcepts,
        appliedSessionIds = recordedIds,
    )
}
