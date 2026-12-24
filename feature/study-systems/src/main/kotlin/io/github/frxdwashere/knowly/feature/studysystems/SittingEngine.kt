package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.gradeFromOutcome
import io.github.frxdwashere.knowly.core.domain.AnswerOutcome
import io.github.frxdwashere.knowly.core.domain.present
import io.github.frxdwashere.knowly.core.domain.schedule
import io.github.frxdwashere.knowly.core.domain.xpForAnswer
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsConfig
import io.github.frxdwashere.knowly.core.model.SrsGrade

/**
 * One sitting state machine for Exam, Cram, Arena, Focus and Repair.
 *
 * Mode rules (web parity where the web has the mode):
 * - EXAM: a real sitting. Draft answers can be changed, questions can
 *   be flagged and revisited in any order, no feedback until submit,
 *   optional hard deadline auto-submits, unanswered = skipped. SRS
 *   dates are NOT moved by an exam.
 * - CRAM: schedule-free blitz. Immediate feedback, misses re-queue
 *   (bounded), SRS dates never change (web Cram copy, verbatim rule).
 * - ARENA: 30s per question, 3 lives, combo multiplier on score;
 *   timeout = miss + lost life. SRS is graded (it is a review duel).
 * - FOCUS: pomodoro work/break cycles over a due-first queue;
 *   answering is blocked during breaks. SRS is graded.
 * - REPAIR: immediate feedback over the repair queue; SRS graded.
 *
 * Idempotency: every first attempt carries a deterministic event id
 * `sessionId:deckId:questionId:first`; repeats earn 0 XP, never
 * re-grade SRS and never move the combo. Re-submitting an exam, or
 * replaying an answer event, returns the state unchanged. XP comes
 * only from core `xpForAnswer`, so totals match the rest of Knowly.
 * Presentation order always goes through core `present()` (seeded
 * shuffle; options/items/matching/word-bank never authored order).
 */
enum class SittingMode { EXAM, CRAM, ARENA, FOCUS, REPAIR }
enum class SittingPhase { ANSWERING, FEEDBACK, BREAK, COMPLETE }

data class SittingConfig(
    val mode: SittingMode,
    val seed: Int = 0,
    val xpEnabled: Boolean = true,
    /** Exam hard deadline / overall cap; null = untimed. */
    val timeLimitMs: Long? = null,
    /** Arena per-question limit (web ROUND_SECONDS = 30). */
    val perQuestionMs: Long = 30_000L,
    /** Arena lives (web START_LIVES = 3). */
    val lives: Int = 3,
    /** Cram: max presentations of one card before it is left missed. */
    val cramMaxPresentations: Int = 3,
    val focusWorkMs: Long = 25 * 60_000L,
    val focusBreakMs: Long = 5 * 60_000L,
    val focusLongBreakMs: Long = 15 * 60_000L,
    val focusRoundsBeforeLongBreak: Int = 4,
    val srsConfig: SrsConfig = SrsConfig.DEFAULT,
) {
    val gradesSrs: Boolean get() = mode == SittingMode.ARENA ||
        mode == SittingMode.FOCUS || mode == SittingMode.REPAIR
    val immediateFeedback: Boolean get() = mode != SittingMode.EXAM
}

data class SittingAttempt(
    val cardKey: String,
    val deckId: String,
    val questionId: String,
    val correct: Boolean,
    val skipped: Boolean,
    val firstAttempt: Boolean,
    val xpEarned: Int,
    val eventId: String,
    val timeMs: Long = 0L,
    val hintUsed: Boolean = false,
    val timedOut: Boolean = false,
)

data class SittingState(
    val sessionId: String,
    val config: SittingConfig,
    val queue: List<StudyCard>,
    val index: Int = 0,
    val phase: SittingPhase = SittingPhase.ANSWERING,
    /** Exam drafts, encoded submissions keyed by card key. */
    val drafts: Map<String, String> = emptyMap(),
    val flagged: Set<String> = emptySet(),
    val attempts: List<SittingAttempt> = emptyList(),
    val combo: Int = 0,
    val bestCombo: Int = 0,
    val livesLeft: Int = 3,
    val score: Int = 0,
    val xpEarned: Int = 0,
    val startedAtMs: Long = 0L,
    val deadlineMs: Long? = null,
    val questionStartedAtMs: Long = 0L,
    val completedAtMs: Long? = null,
    val submitted: Boolean = false,
    val focusRound: Int = 1,
    /** Work blocks finished naturally; a skipped block earns none. */
    val focusRoundsCompleted: Int = 0,
    val focusPhaseEndsAtMs: Long? = null,
    val focusWorkMsTotal: Long = 0L,
    /** Presentations per card key (Cram re-queue bound). */
    val presentations: Map<String, Int> = emptyMap(),
    /** Updated SRS cards produced by this sitting, by card key. */
    val updatedSrs: Map<String, SrsCard> = emptyMap(),
) {
    val current: StudyCard? get() =
        if (phase == SittingPhase.COMPLETE) null else queue.getOrNull(index)
    val isComplete: Boolean get() = phase == SittingPhase.COMPLETE
    val answeredCount: Int get() = attempts.count { it.firstAttempt && !it.skipped }
    val correctCount: Int get() = attempts.count { it.firstAttempt && it.correct && !it.skipped }
    val unansweredCount: Int get() =
        queue.map { it.key }.toSet().size -
            attempts.filter { it.firstAttempt }.map { it.cardKey }.toSet().size -
            if (config.mode == SittingMode.EXAM) drafts.keys.size else 0
    fun remainingMs(nowMs: Long): Long? = deadlineMs?.let { maxOf(0L, it - nowMs) }
    fun questionRemainingMs(nowMs: Long): Long? =
        if (config.mode == SittingMode.ARENA && phase == SittingPhase.ANSWERING)
            maxOf(0L, questionStartedAtMs + config.perQuestionMs - nowMs) else null

    /** Shuffled presentation of the current question (core `present`). */
    fun currentPresentation(): PresentedQuestion? = current?.let { card ->
        val mixed = config.seed xor ((index + 1) * -1640531527) xor card.key.hashCode()
        present(card.question, mixed)
    }
}

fun startSitting(
    sessionId: String,
    config: SittingConfig,
    queue: List<StudyCard>,
    nowMs: Long,
): SittingState {
    require(sessionId.isNotBlank()) { "sessionId is the idempotency token; it must not be blank" }
    val distinct = queue.distinctBy { it.key }
    return SittingState(
        sessionId = sessionId, config = config, queue = distinct,
        phase = if (distinct.isEmpty()) SittingPhase.COMPLETE else SittingPhase.ANSWERING,
        livesLeft = config.lives.coerceAtLeast(1),
        startedAtMs = nowMs,
        deadlineMs = config.timeLimitMs?.let { nowMs + it.coerceAtLeast(0L) },
        questionStartedAtMs = nowMs,
        completedAtMs = if (distinct.isEmpty()) nowMs else null,
        submitted = distinct.isEmpty(),
        focusPhaseEndsAtMs = if (config.mode == SittingMode.FOCUS)
            nowMs + config.focusWorkMs.coerceAtLeast(1L) else null,
        presentations = distinct.firstOrNull()?.let { mapOf(it.key to 1) } ?: emptyMap(),
    )
}

// ------------------------------------------------------- submission codec
// Drafts and snapshots persist submissions as strings. Format is
// module-private and versioned; values are percent-escaped so any
// authored text round-trips.

private fun esc(value: String): String = buildString {
    for (ch in value) when (ch) {
        '%', '|', '\n', '\r', '\t', ',' -> append('%')
            .append(ch.code.toString(16).uppercase().padStart(2, '0'))
        else -> append(ch)
    }
}

private fun unesc(value: String): String {
    val out = StringBuilder(); var i = 0
    while (i < value.length) {
        if (value[i] == '%' && i + 2 < value.length) {
            val hex = value.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) { out.append(hex.toChar()); i += 3; continue }
        }
        out.append(value[i]); i++
    }
    return out.toString()
}

fun encodeSubmission(submission: AnswerSubmission): String = when (submission) {
    is AnswerSubmission.Text -> "T|" + esc(submission.value)
    is AnswerSubmission.Selection -> "S|" + submission.values.joinToString(",") { esc(it) }
    is AnswerSubmission.Sequence -> "Q|" + submission.values.joinToString(",") { esc(it) }
    is AnswerSubmission.Pairs -> "P|" + submission.values
        .joinToString(",") { esc(it.left) + "\t" + esc(it.right) }
    is AnswerSubmission.SelfGrade -> "G|" + if (submission.remembered) "1" else "0"
    AnswerSubmission.Skipped -> "K|"
}

fun decodeSubmission(encoded: String): AnswerSubmission? {
    val kind = encoded.substringBefore('|')
    val rest = encoded.substringAfter('|', "")
    fun list() = if (rest.isEmpty()) emptyList() else rest.split(',').map { unesc(it) }
    return when (kind) {
        "T" -> AnswerSubmission.Text(unesc(rest))
        "S" -> AnswerSubmission.Selection(list())
        "Q" -> AnswerSubmission.Sequence(list())
        "P" -> AnswerSubmission.Pairs(
            if (rest.isEmpty()) emptyList() else rest.split(',').map { pair ->
                MatchPair(unesc(pair.substringBefore('\t')), unesc(pair.substringAfter('\t', "")))
            })
        "G" -> AnswerSubmission.SelfGrade(rest == "1")
        "K" -> AnswerSubmission.Skipped
        else -> null
    }
}

// ----------------------------------------------------------------- events

/** Exam only: store/change a draft. No grading, no XP, no feedback. */
fun SittingState.recordDraft(submission: AnswerSubmission): SittingState {
    if (config.mode != SittingMode.EXAM || phase != SittingPhase.ANSWERING) return this
    val card = current ?: return this
    val encoded = encodeSubmission(submission)
    // Unchanged draft: return this so callers can skip the snapshot
    // encode+save every transition otherwise pays for.
    if (drafts[card.key] == encoded) return this
    return copy(drafts = drafts + (card.key to encoded))
}

fun SittingState.toggleFlag(): SittingState {
    val card = current ?: return this
    if (config.mode != SittingMode.EXAM || isComplete) return this
    return copy(flagged = if (card.key in flagged) flagged - card.key else flagged + card.key)
}

/** Exam navigation: jump to any question (flagged/unanswered review). */
fun SittingState.goTo(targetIndex: Int, nowMs: Long): SittingState {
    if (config.mode != SittingMode.EXAM || phase != SittingPhase.ANSWERING) return this
    if (targetIndex !in queue.indices) return this
    return copy(index = targetIndex, questionStartedAtMs = nowMs)
}

/**
 * Answer the current question. Exam mode records a draft and
 * advances; other modes grade immediately into FEEDBACK.
 * [eventId] replay is a no-op (double-tap / process-death safe).
 */
fun SittingState.answerCurrent(
    submission: AnswerSubmission,
    nowMs: Long,
    eventId: String,
    timeMs: Long = 0L,
    hintUsed: Boolean = false,
): SittingState {
    if (phase != SittingPhase.ANSWERING || eventId.isBlank()) return this
    if (attempts.any { it.eventId == eventId }) return this
    val card = current ?: return this
    if (config.mode == SittingMode.EXAM) {
        val drafted = recordDraft(submission)
        return if (index + 1 < queue.size) drafted.copy(index = index + 1, questionStartedAtMs = nowMs)
        else drafted
    }
    return commitAnswer(card, submission, nowMs, eventId, timeMs, hintUsed, timedOut = false)
}

fun SittingState.skipCurrent(nowMs: Long, eventId: String): SittingState =
    answerCurrent(AnswerSubmission.Skipped, nowMs, eventId)

private fun SittingState.commitAnswer(
    card: StudyCard,
    submission: AnswerSubmission,
    nowMs: Long,
    eventId: String,
    timeMs: Long,
    hintUsed: Boolean,
    timedOut: Boolean,
): SittingState {
    val skipped = submission is AnswerSubmission.Skipped
    val correct = !skipped && grade(card.question, submission).correct
    val firstAttempt = attempts.none { it.cardKey == card.key && it.firstAttempt }
    val xp = if (firstAttempt && config.xpEnabled && !skipped)
        xpForAnswer(correct, skipped = false, card.question.difficulty, combo) else 0
    val comboAfter = when {
        !firstAttempt -> combo
        correct -> combo + 1
        else -> 0
    }
    // Arena score: base 100, combo multiplier 1 + min(combo,5)*0.25 (web).
    val scoreGain = if (config.mode == SittingMode.ARENA && correct && firstAttempt)
        (100.0 * (1.0 + minOf(combo, 5) * 0.25)).toInt() else 0
    val livesAfter = if (config.mode == SittingMode.ARENA && !correct && !skipped)
        maxOf(0, livesLeft - 1) else livesLeft
    val attempt = SittingAttempt(
        cardKey = card.key, deckId = card.deckId.value, questionId = card.question.id.value,
        correct = correct, skipped = skipped, firstAttempt = firstAttempt,
        xpEarned = xp,
        // First attempts get the deterministic id the repository
        // commits by; repeats are local-only history.
        eventId = if (firstAttempt) firstAttemptEventId(sessionId, card) else eventId,
        timeMs = timeMs.coerceAtLeast(0L), hintUsed = hintUsed, timedOut = timedOut,
    )
    val srsAfter = if (config.gradesSrs && firstAttempt && !skipped) {
        val derived = gradeFromOutcome(
            if (correct) AnswerOutcome.CORRECT else AnswerOutcome.INCORRECT,
            timeMs = timeMs, type = card.question.type, hintUsed = hintUsed,
        )
        if (derived == null) updatedSrs
        else updatedSrs + (card.key to schedule(card.srs, derived, nowMs, config.srsConfig))
    } else updatedSrs
    return copy(
        phase = SittingPhase.FEEDBACK,
        attempts = attempts + attempt,
        combo = comboAfter, bestCombo = maxOf(bestCombo, comboAfter),
        livesLeft = livesAfter, score = score + scoreGain,
        xpEarned = xpEarned + xp, updatedSrs = srsAfter,
    )
}

fun firstAttemptEventId(sessionId: String, card: StudyCard): String =
    "$sessionId:${card.deckId.value}:${card.question.id.value}:first"

/** Advance from FEEDBACK. Cram re-queues misses (bounded); Arena ends at 0 lives. */
fun SittingState.next(nowMs: Long): SittingState {
    if (phase != SittingPhase.FEEDBACK) return this
    if (config.mode == SittingMode.ARENA && livesLeft <= 0) return complete(nowMs)
    var nextQueue = queue
    val card = queue.getOrNull(index)
    val lastAttempt = attempts.lastOrNull()
    if (config.mode == SittingMode.CRAM && card != null && lastAttempt != null &&
        !lastAttempt.correct && !lastAttempt.skipped &&
        (presentations[card.key] ?: 1) < config.cramMaxPresentations.coerceAtLeast(1)
    ) {
        nextQueue = queue + card
    }
    val nextIndex = index + 1
    if (nextIndex >= nextQueue.size) return copy(queue = nextQueue).complete(nowMs)
    val nextCard = nextQueue[nextIndex]
    return copy(
        queue = nextQueue, index = nextIndex, phase = SittingPhase.ANSWERING,
        questionStartedAtMs = nowMs,
        presentations = presentations + (nextCard.key to ((presentations[nextCard.key] ?: 0) + 1)),
    )
}

private fun SittingState.complete(nowMs: Long): SittingState = copy(
    phase = SittingPhase.COMPLETE, completedAtMs = nowMs, submitted = true,
)

/**
 * Submit an exam sitting: grade every draft once, unanswered =
 * skipped, XP from first attempts in paper order (combo applies).
 * Idempotent: submitting again returns the same state.
 */
fun SittingState.submitExam(nowMs: Long): SittingState {
    if (config.mode != SittingMode.EXAM || submitted || isComplete) return this
    var state = copy(phase = SittingPhase.ANSWERING)
    val seen = mutableSetOf<String>()
    for ((position, card) in queue.withIndex()) {
        if (!seen.add(card.key)) continue
        val draft = drafts[card.key]?.let { decodeSubmission(it) }
            ?: AnswerSubmission.Skipped
        state = state.copy(index = position)
            .commitAnswer(card, draft, nowMs, "submit:$position", 0L, false, timedOut = false)
            .copy(phase = SittingPhase.ANSWERING)
    }
    return state.copy(index = queue.size).complete(nowMs)
}

/**
 * Clock tick: exam deadline auto-submits, Arena per-question timeout
 * commits a miss, Focus work/break phases roll over. Pure — the UI
 * supplies `nowMs` from its timer; tests supply it directly.
 */
fun SittingState.tick(nowMs: Long): SittingState {
    if (isComplete) return this
    if (config.mode == SittingMode.EXAM && deadlineMs != null && nowMs >= deadlineMs) {
        return submitExam(nowMs)
    }
    if (config.mode == SittingMode.ARENA && phase == SittingPhase.ANSWERING &&
        nowMs >= questionStartedAtMs + config.perQuestionMs
    ) {
        val card = current ?: return this
        return commitAnswer(
            card, AnswerSubmission.Text(""), nowMs,
            eventId = "$sessionId:timeout:${card.key}:${attempts.size}",
            timeMs = config.perQuestionMs, hintUsed = false, timedOut = true,
        )
    }
    if (config.mode == SittingMode.FOCUS) {
        val endsAt = focusPhaseEndsAtMs ?: return this
        if (nowMs < endsAt) return this
        return if (phase == SittingPhase.BREAK) {
            copy(
                phase = SittingPhase.ANSWERING,
                focusRound = focusRoundsCompleted + 1,
                focusPhaseEndsAtMs = nowMs + config.focusWorkMs.coerceAtLeast(1L),
                questionStartedAtMs = nowMs,
            )
        } else {
            val completed = focusRoundsCompleted + 1
            val longBreak = completed %
                config.focusRoundsBeforeLongBreak.coerceAtLeast(1) == 0
            copy(
                phase = SittingPhase.BREAK,
                focusRoundsCompleted = completed,
                focusWorkMsTotal = focusWorkMsTotal + config.focusWorkMs.coerceAtLeast(0L),
                focusPhaseEndsAtMs = nowMs +
                    (if (longBreak) config.focusLongBreakMs else config.focusBreakMs)
                        .coerceAtLeast(1L),
            )
        }
    }
    if (deadlineMs != null && nowMs >= deadlineMs && phase == SittingPhase.ANSWERING) {
        return complete(nowMs)
    }
    return this
}

/** End a Focus break early and start the next work round now. */
fun SittingState.resumeFromBreak(nowMs: Long): SittingState =
    if (phase != SittingPhase.BREAK || isComplete) {
        this
    } else {
        copy(
            phase = SittingPhase.ANSWERING,
            focusRound = focusRoundsCompleted + 1,
            focusPhaseEndsAtMs = nowMs + config.focusWorkMs.coerceAtLeast(1L),
            questionStartedAtMs = nowMs,
        )
    }

/**
 * Skip the current Focus phase (web `advance(false)`): skipping a
 * work block goes to a short break with no round credit and no
 * long break earned; skipping a break starts the next work block.
 */
fun SittingState.skipFocusPhase(nowMs: Long): SittingState = when {
    config.mode != SittingMode.FOCUS || isComplete -> this
    phase == SittingPhase.BREAK -> resumeFromBreak(nowMs)
    else -> copy(
        phase = SittingPhase.BREAK,
        focusPhaseEndsAtMs = nowMs +
            config.focusBreakMs.coerceAtLeast(1L),
    )
}

/** End a Focus/Cram/Repair sitting early; committed attempts stand. */
fun SittingState.finishEarly(nowMs: Long): SittingState = when {
    isComplete -> this
    config.mode == SittingMode.EXAM -> submitExam(nowMs)
    else -> complete(nowMs)
}

// ----------------------------------------------------------------- result

data class SittingResult(
    val sessionId: String,
    val mode: SittingMode,
    val total: Int,
    val answered: Int,
    val correct: Int,
    val incorrect: Int,
    val skipped: Int,
    val xpEarned: Int,
    val bestCombo: Int,
    val score: Int,
    val accuracyPercent: Double,
    val durationMs: Long,
    val passed: Boolean? = null,
)

fun SittingState.result(passingPercent: Double = 60.0): SittingResult {
    val first = attempts.filter { it.firstAttempt }
    val answered = first.count { !it.skipped }
    val correct = first.count { it.correct && !it.skipped }
    val total = queue.map { it.key }.toSet().size
    val accuracy = if (total == 0) 0.0 else correct * 100.0 / total
    return SittingResult(
        sessionId = sessionId, mode = config.mode, total = total,
        answered = answered, correct = correct,
        incorrect = answered - correct, skipped = first.count { it.skipped },
        xpEarned = xpEarned, bestCombo = bestCombo, score = score,
        accuracyPercent = accuracy,
        durationMs = maxOf(0L, (completedAtMs ?: startedAtMs) - startedAtMs),
        passed = if (config.mode == SittingMode.EXAM) accuracy >= passingPercent else null,
    )
}

/**
 * First attempts as core [CommittedAnswer]s for
 * `KnowlyRepository.commitAnswer` (idempotent by eventId there too),
 * paired with the updated SRS card when this mode grades SRS.
 */
fun SittingState.committedAnswers(): List<Pair<StudyCard, CommittedAnswer>> {
    val byKey = queue.associateBy { it.key }
    var comboBefore = 0
    return attempts.filter { it.firstAttempt }.mapNotNull { attempt ->
        val card = byKey[attempt.cardKey] ?: return@mapNotNull null
        val grade: SrsGrade? = if (config.gradesSrs && !attempt.skipped)
            gradeFromOutcome(
                if (attempt.correct) AnswerOutcome.CORRECT else AnswerOutcome.INCORRECT,
                timeMs = attempt.timeMs, type = card.question.type,
                hintUsed = attempt.hintUsed,
            ) else null
        comboBefore = if (attempt.correct && !attempt.skipped) comboBefore + 1 else 0
        card to CommittedAnswer(
            eventId = attempt.eventId, questionId = card.question.id,
            type = card.question.type, difficulty = card.question.difficulty,
            concept = card.question.concept, correct = attempt.correct,
            skipped = attempt.skipped, xpEarned = attempt.xpEarned,
            srsGrade = grade, comboAfter = comboBefore,
            timeMs = attempt.timeMs, hintUsed = attempt.hintUsed,
            firstAttempt = true, sessionId = sessionId,
        )
    }
}

// --------------------------------------------------------------- snapshot
// Session restore after process death. The snapshot stores identity
// and progress, never question bodies: restore re-joins against the
// live library, so edited/deleted cards cannot resurrect stale text.
// Cards that no longer exist are dropped and indices re-based.

const val SNAPSHOT_VERSION: Int = 1

fun SittingState.encodeSnapshot(): String {
    val lines = mutableListOf<String>()
    lines += "v=$SNAPSHOT_VERSION"
    lines += "session=" + esc(sessionId)
    lines += "mode=" + config.mode.name
    lines += "seed=" + config.seed
    lines += "xp=" + if (config.xpEnabled) "1" else "0"
    lines += "limit=" + (config.timeLimitMs?.toString() ?: "")
    lines += "perQ=" + config.perQuestionMs
    lines += "livesCfg=" + config.lives
    lines += "index=" + index
    lines += "phase=" + phase.name
    lines += "combo=" + combo; lines += "bestCombo=" + bestCombo
    lines += "livesLeft=" + livesLeft; lines += "score=" + score
    lines += "xpEarned=" + xpEarned
    lines += "started=" + startedAtMs
    lines += "deadline=" + (deadlineMs?.toString() ?: "")
    lines += "qStarted=" + questionStartedAtMs
    lines += "submitted=" + if (submitted) "1" else "0"
    lines += "focusRound=" + focusRound
    lines += "focusCompleted=" + focusRoundsCompleted
    lines += "focusWorkCfg=" + config.focusWorkMs
    lines += "focusBreakCfg=" + config.focusBreakMs
    lines += "focusLongCfg=" + config.focusLongBreakMs
    lines += "focusRoundsCfg=" + config.focusRoundsBeforeLongBreak
    lines += "focusEnds=" + (focusPhaseEndsAtMs?.toString() ?: "")
    lines += "focusWork=" + focusWorkMsTotal
    for (card in queue) lines += "card=" + esc(card.key)
    for ((key, draft) in drafts) lines += "draft=" + esc(key) + "|" + esc(draft)
    for (key in flagged) lines += "flag=" + esc(key)
    for ((key, count) in presentations) lines += "pres=" + esc(key) + "|" + count
    for (a in attempts) lines += "attempt=" + listOf(
        esc(a.cardKey), if (a.correct) "1" else "0", if (a.skipped) "1" else "0",
        if (a.firstAttempt) "1" else "0", a.xpEarned.toString(), esc(a.eventId),
        a.timeMs.toString(), if (a.hintUsed) "1" else "0",
        if (a.timedOut) "1" else "0",
    ).joinToString("|")
    return lines.joinToString("\n")
}

fun decodeSnapshot(encoded: String, library: List<StudyCard>): SittingState? {
    val fields = mutableMapOf<String, String>()
    val cardKeys = mutableListOf<String>()
    val drafts = mutableMapOf<String, String>()
    val flagged = mutableSetOf<String>()
    val presentations = mutableMapOf<String, Int>()
    val attempts = mutableListOf<SittingAttempt>()
    for (line in encoded.lines()) {
        val name = line.substringBefore('=')
        val value = line.substringAfter('=', "")
        when (name) {
            "card" -> cardKeys += unesc(value)
            "draft" -> drafts[unesc(value.substringBefore('|'))] =
                unesc(value.substringAfter('|', ""))
            "flag" -> flagged += unesc(value)
            "pres" -> presentations[unesc(value.substringBefore('|'))] =
                value.substringAfter('|', "0").toIntOrNull() ?: 0
            "attempt" -> {
                val p = value.split('|')
                if (p.size >= 9) {
                    val key = unesc(p[0])
                    attempts += SittingAttempt(
                        cardKey = key,
                        deckId = key.substringBefore('\u0001'),
                        questionId = key.substringAfter('\u0001', ""),
                        correct = p[1] == "1", skipped = p[2] == "1",
                        firstAttempt = p[3] == "1",
                        xpEarned = p[4].toIntOrNull() ?: 0,
                        eventId = unesc(p[5]),
                        timeMs = p[6].toLongOrNull() ?: 0L,
                        hintUsed = p[7] == "1", timedOut = p[8] == "1",
                    )
                }
            }
            else -> fields[name] = value
        }
    }
    if (fields["v"]?.toIntOrNull() != SNAPSHOT_VERSION) return null
    val mode = SittingMode.entries.firstOrNull { it.name == fields["mode"] } ?: return null
    val byKey = library.associateBy { it.key }
    val queue = cardKeys.mapNotNull { byKey[it] }
    if (queue.isEmpty() && cardKeys.isNotEmpty()) return null
    val config = SittingConfig(
        mode = mode,
        seed = fields["seed"]?.toIntOrNull() ?: 0,
        xpEnabled = fields["xp"] != "0",
        timeLimitMs = fields["limit"]?.toLongOrNull(),
        perQuestionMs = fields["perQ"]?.toLongOrNull() ?: 30_000L,
        lives = fields["livesCfg"]?.toIntOrNull() ?: 3,
        focusWorkMs = fields["focusWorkCfg"]?.toLongOrNull()
            ?: 25 * 60_000L,
        focusBreakMs = fields["focusBreakCfg"]?.toLongOrNull()
            ?: 5 * 60_000L,
        focusLongBreakMs = fields["focusLongCfg"]?.toLongOrNull()
            ?: 15 * 60_000L,
        focusRoundsBeforeLongBreak =
            fields["focusRoundsCfg"]?.toIntOrNull() ?: 4,
    )
    val phase = SittingPhase.entries.firstOrNull { it.name == fields["phase"] }
        ?: SittingPhase.ANSWERING
    val validKeys = queue.map { it.key }.toSet()
    return SittingState(
        sessionId = unesc(fields["session"].orEmpty()).ifBlank { return null },
        config = config, queue = queue,
        index = (fields["index"]?.toIntOrNull() ?: 0).coerceIn(0, maxOf(0, queue.size - 1)),
        phase = if (queue.isEmpty()) SittingPhase.COMPLETE else phase,
        drafts = drafts.filterKeys { it in validKeys },
        flagged = flagged.intersect(validKeys),
        attempts = attempts.filter { it.cardKey in validKeys },
        combo = fields["combo"]?.toIntOrNull() ?: 0,
        bestCombo = fields["bestCombo"]?.toIntOrNull() ?: 0,
        livesLeft = fields["livesLeft"]?.toIntOrNull() ?: config.lives,
        score = fields["score"]?.toIntOrNull() ?: 0,
        xpEarned = fields["xpEarned"]?.toIntOrNull() ?: 0,
        startedAtMs = fields["started"]?.toLongOrNull() ?: 0L,
        deadlineMs = fields["deadline"]?.toLongOrNull(),
        questionStartedAtMs = fields["qStarted"]?.toLongOrNull() ?: 0L,
        submitted = fields["submitted"] == "1",
        focusRound = fields["focusRound"]?.toIntOrNull() ?: 1,
        focusRoundsCompleted = fields["focusCompleted"]?.toIntOrNull()
            ?.coerceAtLeast(0)
            ?: ((fields["focusRound"]?.toIntOrNull() ?: 1) - 1 +
                if (phase == SittingPhase.BREAK) 1 else 0)
                .coerceAtLeast(0),
        focusPhaseEndsAtMs = fields["focusEnds"]?.toLongOrNull(),
        focusWorkMsTotal = fields["focusWork"]?.toLongOrNull() ?: 0L,
        presentations = presentations.filterKeys { it in validKeys },
    )
}
