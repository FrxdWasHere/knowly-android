package io.github.frxdwashere.knowly.core.model

/** Correct/total tally for one concept tag. */
data class ConceptStat(
    val correct: Int = 0,
    val total: Int = 0,
)

/**
 * Lifetime XP / streak / totals (web `Progress`).
 *
 * [lastStudyDay] and [studyDays] keys are local-calendar day keys
 * (`YYYY-MM-DD`) in the device timezone; the domain layer receives them
 * from an injected clock/day provider and never reads the wall clock.
 */
data class Progress(
    val xp: Long = 0L,
    val lifetimeXp: Long = 0L,
    val totalAnswered: Int = 0,
    val totalCorrect: Int = 0,
    val totalIncorrect: Int = 0,
    val totalSkipped: Int = 0,
    val studyTimeMs: Long = 0L,
    val streak: Int = 0,
    val longestStreak: Int = 0,
    val lastStudyDay: String? = null,
    /** Answered count per local day key (`YYYY-MM-DD`). */
    val studyDays: Map<String, Int> = emptyMap(),
    val nightOwl: Boolean = false,
    val earlyBird: Boolean = false,
    val unlockedAchievements: List<String> = emptyList(),
    val perfectQuizzes: Int = 0,
    val quizzesCompleted: Int = 0,
    val bestAccuracy: Double = 0.0,
    val bestCombo: Int = 0,
    val conceptStats: Map<String, ConceptStat> = emptyMap(),
    /**
     * Idempotency ledger: session ids whose totals have already been
     * folded into this progress (most recent last, bounded by the domain
     * layer). Re-applying one of these sessions is a no-op, so a
     * process-death replay of "finish" cannot double-grant XP/totals.
     * Persistence must round-trip this field with the rest of Progress.
     */
    val appliedSessionIds: List<String> = emptyList(),
)

/**
 * One answered (or skipped) question in a session, as recorded for XP,
 * results and history (web `AnswerRecord`). [given] is the learner's flat
 * response text for display only; grading never reads it back.
 */
data class AnswerRecord(
    val questionId: QuestionId,
    val deckId: DeckId? = null,
    val type: QuestionType,
    val difficulty: Difficulty = Difficulty.MEDIUM,
    val concept: String? = null,
    val correct: Boolean = false,
    val skipped: Boolean = false,
    val timeMs: Long = 0L,
    val hintUsed: Boolean = false,
    val given: String? = null,
    val overridden: Boolean = false,
)
