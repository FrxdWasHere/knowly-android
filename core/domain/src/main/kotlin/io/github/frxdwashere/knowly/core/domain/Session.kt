package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.AnswerRecord
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsConfig
import io.github.frxdwashere.knowly.core.model.SrsGrade

/**
 * Study / review / quiz session state machine.
 *
 * Flow per question: PRESENTING --Answer/Skip--> FEEDBACK --Next-->
 * PRESENTING (next question) or COMPLETE (after the last). The reducer is
 * pure: time is injected, and every answer commit carries a caller-chosen
 * [SessionEvent.Answer.eventId]. Replaying an already-committed event id —
 * or answering again while in FEEDBACK/COMPLETE — returns the state
 * unchanged, so double taps and process-death replays cannot double-count
 * XP, combo or SRS.
 *
 * First attempt only (P0-02 §13.6): when the same question is presented
 * again in one session (study retry, re-entry over committed answers),
 * the repeat is recorded for feedback/history but earns no XP, does not
 * move the combo, and never re-grades the SRS card — a correct-then-
 * wrong repeat cannot overwrite a GOOD schedule with AGAIN, and repeats
 * cannot farm XP/combo. Session totals likewise count first attempts
 * only. [SessionState.sessionId] is the idempotency token carried into
 * [Progress.applySession]; callers must give each real session a fresh
 * id and reuse it verbatim on retry/replay.
 */

enum class SessionMode { STUDY, REVIEW, QUIZ }

enum class SessionPhase { PRESENTING, FEEDBACK, COMPLETE }

/** One committed answer, with everything needed to persist its effects. */
data class CommittedAnswer(
    val eventId: String,
    val questionId: QuestionId,
    val type: QuestionType,
    val difficulty: Difficulty,
    val concept: String? = null,
    val correct: Boolean,
    val skipped: Boolean,
    val xpEarned: Int,
    /** SRS grade applied for this answer; null when not scheduled (skip/retry cap). */
    val srsGrade: SrsGrade? = null,
    val comboAfter: Int = 0,
    val timeMs: Long = 0L,
    val hintUsed: Boolean = false,
    /**
     * False for a repeat presentation of an already-attempted question:
     * recorded, but xpEarned is 0, srsGrade is null and the combo is
     * untouched. Persistence must not fold repeats into progress totals.
     */
    val firstAttempt: Boolean = true,
    /** Session idempotency token; blank only for legacy callers. */
    val sessionId: String = "",
    /**
     * True after an "I was actually right" amend (web Feature 125): the
     * miss was corrected in place — SRS restored via [amendSrsGrade],
     * not stacked — and cannot be amended twice.
     */
    val amended: Boolean = false,
) {
    fun toAnswerRecord(deckId: DeckId? = null): AnswerRecord = AnswerRecord(
        questionId = questionId,
        deckId = deckId,
        type = type,
        difficulty = difficulty,
        concept = concept,
        correct = correct,
        skipped = skipped,
        timeMs = timeMs,
        hintUsed = hintUsed,
    )
}

sealed interface SessionEvent {
    /**
     * Commit an answer for the currently presented question.
     * [selfGrade] is the review-mode Again/Hard/Good/Easy grade; when set in
     * REVIEW mode it decides correctness (again = incorrect), XP (review
     * table) and scheduling directly. In other modes it is ignored and the
     * grade is derived from the outcome.
     */
    data class Answer(
        val eventId: String,
        val submission: AnswerSubmission,
        val timeMs: Long = 0L,
        val hintUsed: Boolean = false,
        val selfGrade: SrsGrade? = null,
    ) : SessionEvent

    /** Skip the currently presented question (idempotent by [eventId]). */
    data class Skip(val eventId: String, val timeMs: Long = 0L) : SessionEvent

    /** Advance from FEEDBACK to the next question or COMPLETE. */
    data object Next : SessionEvent

    /**
     * "I was actually right" (web Feature 125): in FEEDBACK, correct the
     * just-committed miss in place. The SRS card is restored with
     * [amendSrsGrade] (lapse/ease/rep undone, then [newGrade] applied),
     * the answer flips to correct with its XP/combo recomputed, and the
     * caller persists the amended answer through the repository amend
     * path — never as a second commit. No-op unless the last answer is
     * a first-attempt, non-skip miss graded AGAIN that is not yet amended.
     */
    data class AmendLast(val newGrade: SrsGrade = SrsGrade.GOOD) : SessionEvent
}

data class SessionState(
    val mode: SessionMode,
    val questions: List<Question>,
    val index: Int = 0,
    val phase: SessionPhase = SessionPhase.PRESENTING,
    val answers: List<CommittedAnswer> = emptyList(),
    /** Consecutive correct answers right now. */
    val combo: Int = 0,
    val bestCombo: Int = 0,
    val xpEarned: Int = 0,
    val xpEnabled: Boolean = true,
    /** Seed for presentation shuffling; per-question seed is seed + index. */
    val seed: Int = 0,
    /** Scheduling state as updated by this session, keyed by question id. */
    val srsCards: Map<QuestionId, SrsCard> = emptyMap(),
    val srsConfig: SrsConfig = SrsConfig.DEFAULT,
    val startedAtMs: Long = 0L,
    val completedAtMs: Long? = null,
    /** Idempotency token for [Progress.applySession]; fresh per session. */
    val sessionId: String = "",
) {
    val currentQuestion: Question?
        get() = if (phase == SessionPhase.COMPLETE) null else questions.getOrNull(index)

    /** Presentation of the current question, or null when complete. */
    fun currentPresentation(): PresentedQuestion? =
        currentQuestion?.let { question ->
            // Mix seed, position and question identity so a forgotten/
            // default seed still varies per question instead of dealing
            // every question the identical shuffle.
            val mixed = seed xor ((index + 1) * -1640531527) xor
                question.id.value.hashCode()
            present(question, mixed)
        }

    val isComplete: Boolean get() = phase == SessionPhase.COMPLETE
}

/** Start a session; an empty question list completes immediately. */
fun startSession(
    mode: SessionMode,
    questions: List<Question>,
    seed: Int = 0,
    xpEnabled: Boolean = true,
    srsCards: Map<QuestionId, SrsCard> = emptyMap(),
    srsConfig: SrsConfig = SrsConfig.DEFAULT,
    nowMs: Long = 0L,
    sessionId: String = "",
): SessionState = SessionState(
    mode = mode,
    questions = questions,
    sessionId = sessionId,
    phase = if (questions.isEmpty()) SessionPhase.COMPLETE else SessionPhase.PRESENTING,
    xpEnabled = xpEnabled,
    seed = seed,
    srsCards = srsCards,
    srsConfig = srsConfig,
    startedAtMs = nowMs,
    completedAtMs = if (questions.isEmpty()) nowMs else null,
)

/** Reduce one [event] into [state] at [nowMs]. Invalid/idempotent events return [state]. */
fun reduceSession(state: SessionState, event: SessionEvent, nowMs: Long): SessionState =
    when (event) {
        is SessionEvent.Next -> advance(state, nowMs)
        is SessionEvent.AmendLast -> amendLast(state, event.newGrade, nowMs)
        is SessionEvent.Skip -> commit(
            state,
            eventId = event.eventId,
            submission = AnswerSubmission.Skipped,
            timeMs = event.timeMs,
            hintUsed = false,
            selfGrade = null,
            nowMs = nowMs,
        )
        is SessionEvent.Answer -> commit(
            state,
            eventId = event.eventId,
            submission = event.submission,
            timeMs = event.timeMs,
            hintUsed = event.hintUsed,
            selfGrade = event.selfGrade,
            nowMs = nowMs,
        )
    }

private fun advance(state: SessionState, nowMs: Long): SessionState {
    if (state.phase != SessionPhase.FEEDBACK) return state
    val nextIndex = state.index + 1
    return if (nextIndex >= state.questions.size) {
        state.copy(index = nextIndex, phase = SessionPhase.COMPLETE, completedAtMs = nowMs)
    } else {
        state.copy(index = nextIndex, phase = SessionPhase.PRESENTING)
    }
}

private fun commit(
    state: SessionState,
    eventId: String,
    submission: AnswerSubmission,
    timeMs: Long,
    hintUsed: Boolean,
    selfGrade: SrsGrade?,
    nowMs: Long,
): SessionState {
    if (state.phase != SessionPhase.PRESENTING) return state
    // Replay identity is the trimmed id: a padded retry of the
    // same event must not double-count XP/combo/SRS.
    val trimmedEventId = eventId.trim()
    if (trimmedEventId.isEmpty()) return state
    if (state.answers.any { it.eventId.trim() == trimmedEventId }) {
        return state
    }
    val question = state.questions.getOrNull(state.index) ?: return state
    val firstAttempt = state.answers.none { it.questionId == question.id }
    val safeTimeMs = timeMs.coerceAtLeast(0L)

    val skipped = submission is AnswerSubmission.Skipped
    val reviewGrade = if (state.mode == SessionMode.REVIEW && !skipped) selfGrade else null
    val correct = when {
        skipped -> false
        reviewGrade != null -> reviewGrade != SrsGrade.AGAIN
        else -> grade(question, submission).correct
    }

    val xp = when {
        !firstAttempt || !state.xpEnabled || skipped -> 0
        reviewGrade != null -> xpForReviewGrade(reviewGrade, question.difficulty)
        else -> xpForAnswer(correct, skipped = false, question.difficulty, state.combo)
    }
    // Repeats neither farm nor break the combo. Corrupt combo/XP
    // values saturate instead of wrapping negative.
    val comboBefore = state.combo.coerceAtLeast(0)
    val comboAfter = when {
        !firstAttempt -> comboBefore
        correct && !skipped ->
            if (comboBefore == Int.MAX_VALUE) comboBefore else comboBefore + 1
        else -> 0
    }

    val outcome = when {
        skipped -> AnswerOutcome.SKIP
        correct -> AnswerOutcome.CORRECT
        else -> AnswerOutcome.INCORRECT
    }
    val derivedGrade = reviewGrade ?: gradeFromOutcome(
        outcome = outcome,
        timeMs = safeTimeMs,
        type = question.type,
        hintUsed = hintUsed,
    )
    // First attempt only: a repeat never re-grades the card, so a
    // correct-then-wrong repeat cannot overwrite GOOD with AGAIN (and a
    // wrong-then-correct retry cannot erase the relearning step).
    val appliedGrade = if (firstAttempt) derivedGrade else null
    val updatedCards = if (appliedGrade != null) {
        state.srsCards + (question.id to schedule(
            card = state.srsCards[question.id],
            grade = appliedGrade,
            nowMs = nowMs,
            config = state.srsConfig,
        ))
    } else {
        state.srsCards
    }

    val committed = CommittedAnswer(
        eventId = trimmedEventId,
        questionId = question.id,
        type = question.type,
        difficulty = question.difficulty,
        concept = question.concept,
        correct = correct,
        skipped = skipped,
        xpEarned = xp,
        srsGrade = appliedGrade,
        comboAfter = comboAfter,
        timeMs = safeTimeMs,
        hintUsed = hintUsed,
        firstAttempt = firstAttempt,
        sessionId = state.sessionId,
    )
    return state.copy(
        phase = SessionPhase.FEEDBACK,
        answers = state.answers + committed,
        combo = comboAfter,
        bestCombo = maxOf(state.bestCombo.coerceAtLeast(0), comboAfter),
        xpEarned = saturatingXpAdd(state.xpEarned, xp),
        srsCards = updatedCards,
    )
}

private fun saturatingXpAdd(current: Int, delta: Int): Int {
    val base = current.coerceAtLeast(0)
    return if (delta > 0 && base > Int.MAX_VALUE - delta) {
        Int.MAX_VALUE
    } else {
        maxOf(0, base + delta)
    }
}

/** Session tallies for the completion screen and [Progress.applySession]. */
data class SessionSummary(
    val total: Int,
    /** Non-skipped answers. */
    val answered: Int,
    val correct: Int,
    val incorrect: Int,
    val skipped: Int,
    val xpEarned: Int,
    val bestCombo: Int,
    /**
     * 0–100 score over every question asked: skips are blanks (#109),
     * so a skip-heavy session cannot read as 100%. (Field name kept
     * for wire/UI compatibility; it is the session score.)
     */
    val accuracyPercent: Double,
    val durationMs: Long,
)

fun SessionState.summary(nowMs: Long? = null): SessionSummary {
    // Totals count first attempts only (P0-02 §13.6); repeats are
    // feedback/history, never score.
    val firstAttempts = answers.filter { it.firstAttempt }
    val answered = firstAttempts.count { !it.skipped }
    val correct = firstAttempts.count { it.correct && !it.skipped }
    val endMs = completedAtMs ?: nowMs ?: startedAtMs
    return SessionSummary(
        total = questions.size,
        answered = answered,
        correct = correct,
        incorrect = answered - correct,
        skipped = firstAttempts.count { it.skipped },
        xpEarned = xpEarned,
        bestCombo = bestCombo,
        accuracyPercent = quizScorePercentage(
            correct, answered + firstAttempts.count { it.skipped },
        ).toDouble(),
        durationMs = maxOf(0L, endMs - startedAtMs),
    )
}

/** [SessionTotals] view of this session, ready for [Progress.applySession]. */
fun SessionState.totals(nowMs: Long? = null): SessionTotals {
    val summary = summary(nowMs)
    val concepts = mutableMapOf<String, ConceptStat>()
    for (answer in answers) {
        if (!answer.firstAttempt) continue
        val concept = answer.concept ?: continue
        if (answer.skipped) continue
        val previous = concepts[concept] ?: ConceptStat()
        concepts[concept] = ConceptStat(
            correct = previous.correct + if (answer.correct) 1 else 0,
            total = previous.total + 1,
        )
    }
    return SessionTotals(
        answered = summary.answered,
        correct = summary.correct,
        skipped = summary.skipped,
        xpEarned = summary.xpEarned,
        durationMs = summary.durationMs,
        bestCombo = summary.bestCombo,
        accuracyPercent = summary.accuracyPercent,
        isQuiz = mode == SessionMode.QUIZ,
        conceptStats = concepts,
        sessionId = sessionId,
    )
}

private fun amendLast(state: SessionState, newGrade: SrsGrade, nowMs: Long): SessionState {
    if (state.phase != SessionPhase.FEEDBACK) return state
    if (newGrade == SrsGrade.AGAIN) return state
    val last = state.answers.lastOrNull() ?: return state
    if (!last.firstAttempt || last.correct || last.skipped || last.amended) return state
    if (last.srsGrade != SrsGrade.AGAIN) return state
    val card = state.srsCards[last.questionId] ?: return state
    // Combo before the miss: the previous first attempt's comboAfter
    // when it was correct, else 0 (a miss/skip had already zeroed it).
    val previous = state.answers.dropLast(1).lastOrNull { it.firstAttempt }
    val comboBefore = if (previous != null && previous.correct && !previous.skipped) {
        previous.comboAfter.coerceAtLeast(0)
    } else {
        0
    }
    val xp = if (state.xpEnabled) {
        xpForAnswer(correct = true, skipped = false, last.difficulty, comboBefore)
    } else {
        0
    }
    val comboAfter =
        if (comboBefore == Int.MAX_VALUE) comboBefore else comboBefore + 1
    val amended = last.copy(
        correct = true,
        xpEarned = xp,
        srsGrade = newGrade,
        comboAfter = comboAfter,
        amended = true,
    )
    return state.copy(
        answers = state.answers.dropLast(1) + amended,
        combo = comboAfter,
        bestCombo = maxOf(state.bestCombo.coerceAtLeast(0), comboAfter),
        // A miss earns 0; a hostile negative stored XP must not
        // inflate the amended total when it is backed out.
        xpEarned = saturatingXpAdd(
            state.xpEarned.coerceAtLeast(0) -
                last.xpEarned.coerceAtLeast(0),
            xp,
        ),
        srsCards = state.srsCards + (last.questionId to amendSrsGrade(
            card = card,
            previousGrade = SrsGrade.AGAIN,
            newGrade = newGrade,
            nowMs = nowMs,
            config = state.srsConfig,
        )),
    )
}
