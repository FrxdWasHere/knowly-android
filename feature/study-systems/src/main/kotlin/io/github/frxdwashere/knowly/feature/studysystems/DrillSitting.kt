package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.gradeExamQuestionFraction
import io.github.frxdwashere.knowly.core.domain.xpForAnswer
import io.github.frxdwashere.knowly.core.model.SrsGrade

/**
 * Heterogeneous sitting: one queue over the whole deck pool
 * (native nine-type cards + preserved exam-grade twenty-type
 * questions, as [QuestionBankEntry] rows). REPAIR is the drill
 * behind the Repair queue, Leeches, Weak Spots, Tag Explorer and
 * Learning Path nodes; EXAM / CRAM / ARENA / FOCUS run their mode
 * rules over the same queue (drafts/flag/jump/deadline/submit,
 * bounded miss re-queue, lives/per-question clock/combo score,
 * pomodoro breaks) instead of grading a native subset.
 * Design: `docs/HETEROGENEOUS-DRILL-SITTING.md`.
 *
 * Grading reuses the existing cores, inventing no new rules:
 * native answers go through core `grade()`, exam-grade answers
 * through `gradeExamQuestionFraction()` (partial credit per part,
 * as on Proper Exam papers). Correct-for-SRS mirrors deck
 * practice: auto-graded needs full marks (fraction >= 0.999, the
 * paper `item.correct` rule), self-marked needs at least half.
 * Self-marked exam types never auto-pass: Check parks the given
 * answer in [DrillPhase.SELF_MARK] until the learner marks it
 * against the answer key / rubric. Skip is blank: no SRS, no XP
 * (web #109).
 *
 * XP: native answers earn `xpForAnswer` with the running combo, as
 * in the native sitting. Exam-grade answers earn combo-0 XP
 * because `commitExamGradeAnswer` recomputes XP that way in the
 * data layer — the drill promises exactly what the commit pays.
 * Combo still counts consecutive correct across both pools.
 *
 * Idempotency: first attempts carry
 * `sessionId:deckId:questionId:first`; replayed event ids and
 * double-taps are no-ops, and both commit paths are replay-safe
 * by event id in the data layer.
 */
enum class DrillPhase { ANSWERING, SELF_MARK, FEEDBACK, BREAK, COMPLETE }

/** One learner submission, shaped by the current entry's pool. */
sealed interface DrillSubmission {
    data class Native(val submission: AnswerSubmission) : DrillSubmission
    data class Exam(val given: String) : DrillSubmission
    data object Skipped : DrillSubmission
}

data class DrillAttempt(
    val entryKey: String,
    val deckId: String,
    val questionId: String,
    val examGrade: Boolean,
    /** Marks fraction earned, 0..1 (native answers are 0 or 1). */
    val fraction: Double,
    /** Correct-for-SRS verdict (full marks auto, half self-marked). */
    val correct: Boolean,
    val skipped: Boolean,
    val selfMarked: Boolean,
    val xpEarned: Int,
    val eventId: String,
    /** Cram re-presentations are history only: no XP/SRS/combo. */
    val firstAttempt: Boolean = true,
    val timedOut: Boolean = false,
)

data class DrillSittingState(
    val sessionId: String,
    val seed: Int = 0,
    val queue: List<QuestionBankEntry>,
    val index: Int = 0,
    val phase: DrillPhase = DrillPhase.ANSWERING,
    val attempts: List<DrillAttempt> = emptyList(),
    /** Given answer parked while a self-marked item is marked. */
    val pendingGiven: String? = null,
    val combo: Int = 0,
    val bestCombo: Int = 0,
    val xpEarned: Int = 0,
    val startedAtMs: Long = 0L,
    val completedAtMs: Long? = null,
    val mode: SittingMode = SittingMode.REPAIR,
    /** Exam drafts, encoded submissions keyed by entry key. */
    val drafts: Map<String, String> = emptyMap(),
    val flagged: Set<String> = emptySet(),
    val livesLeft: Int = 3,
    val score: Int = 0,
    /** Presentations per entry key (Cram re-queue bound). */
    val presentations: Map<String, Int> = emptyMap(),
    val deadlineMs: Long? = null,
    val questionStartedAtMs: Long = 0L,
    val perQuestionMs: Long = 30_000L,
    val cramMaxPresentations: Int = 3,
    val focusRound: Int = 1,
    /** Work blocks finished naturally; a skipped block earns none. */
    val focusRoundsCompleted: Int = 0,
    val focusPhaseEndsAtMs: Long? = null,
    val focusWorkMsTotal: Long = 0L,
    val focusWorkMs: Long = 25 * 60_000L,
    val focusBreakMs: Long = 5 * 60_000L,
    val focusLongBreakMs: Long = 15 * 60_000L,
    val focusRoundsBeforeLongBreak: Int = 4,
    val submitted: Boolean = false,
    /** Exam self-marked entries awaiting a mark after submit. */
    val pendingSelfMarkKeys: List<String> = emptyList(),
) {
    val current: QuestionBankEntry? get() =
        if (phase == DrillPhase.COMPLETE) null else queue.getOrNull(index)
    val isComplete: Boolean get() = phase == DrillPhase.COMPLETE
    /** Distinct entries; Cram re-queues never inflate the total. */
    val total: Int get() = queue.map { it.key }.toSet().size
    val answeredCount: Int get() =
        attempts.count { it.firstAttempt && !it.skipped }
    val correctCount: Int get() =
        attempts.count { it.firstAttempt && it.correct && !it.skipped }
    val lastAttempt: DrillAttempt? get() = attempts.lastOrNull()
    /** Exam/Cram never move SRS dates (native sitting rule). */
    val gradesSrs: Boolean get() = mode == SittingMode.ARENA ||
        mode == SittingMode.FOCUS || mode == SittingMode.REPAIR
    val unansweredCount: Int get() = total -
        attempts.filter { it.firstAttempt }.map { it.entryKey }.toSet().size -
        if (mode == SittingMode.EXAM) {
            drafts.keys.count { key ->
                attempts.none { it.firstAttempt && it.entryKey == key }
            }
        } else 0
    val passed: Boolean? get() = if (mode == SittingMode.EXAM) {
        accuracyPercent >= 60.0
    } else null
    fun remainingMs(nowMs: Long): Long? =
        deadlineMs?.let { maxOf(0L, it - nowMs) }
    fun questionRemainingMs(nowMs: Long): Long? =
        if (mode == SittingMode.ARENA && phase == DrillPhase.ANSWERING) {
            maxOf(0L, questionStartedAtMs + perQuestionMs - nowMs)
        } else null

    /** Full-marks correct over total, as the native result divides. */
    val accuracyPercent: Double
        get() = if (total == 0) 0.0 else correctCount * 100.0 / total
    val durationMs: Long
        get() = maxOf(0L, (completedAtMs ?: startedAtMs) - startedAtMs)
}

fun startDrillSitting(
    sessionId: String,
    seed: Int,
    queue: List<QuestionBankEntry>,
    nowMs: Long,
    mode: SittingMode = SittingMode.REPAIR,
    timeLimitMs: Long? = null,
    config: SittingConfig? = null,
): DrillSittingState {
    require(sessionId.isNotBlank()) {
        "sessionId is the idempotency token; it must not be blank"
    }
    val cfg = config ?: SittingConfig(mode, seed = seed)
    require(cfg.mode == mode) { "config mode ${cfg.mode} != $mode" }
    // Suspended never sits; duplicates never double-count.
    val distinct = queue.filter { !it.suspended }.distinctBy { it.key }
    return DrillSittingState(
        sessionId = sessionId, seed = seed, queue = distinct,
        phase = if (distinct.isEmpty()) DrillPhase.COMPLETE
        else DrillPhase.ANSWERING,
        startedAtMs = nowMs,
        completedAtMs = if (distinct.isEmpty()) nowMs else null,
        mode = mode,
        livesLeft = cfg.lives.coerceAtLeast(1),
        presentations = distinct.firstOrNull()
            ?.let { mapOf(it.key to 1) } ?: emptyMap(),
        deadlineMs = (timeLimitMs ?: cfg.timeLimitMs)
            ?.let { nowMs + it.coerceAtLeast(0L) },
        questionStartedAtMs = nowMs,
        perQuestionMs = cfg.perQuestionMs,
        cramMaxPresentations = cfg.cramMaxPresentations,
        focusPhaseEndsAtMs = if (mode == SittingMode.FOCUS) {
            nowMs + cfg.focusWorkMs.coerceAtLeast(1L)
        } else null,
        focusWorkMs = cfg.focusWorkMs,
        focusBreakMs = cfg.focusBreakMs,
        focusLongBreakMs = cfg.focusLongBreakMs,
        focusRoundsBeforeLongBreak = cfg.focusRoundsBeforeLongBreak,
        submitted = distinct.isEmpty(),
    )
}

// ------------------------------------------------------- draft codec
// Exam drafts persist as strings: N|<native codec>, E|<given>, K.

fun encodeDrillDraft(submission: DrillSubmission): String =
    when (submission) {
        is DrillSubmission.Native ->
            "N|" + encodeSubmission(submission.submission)
        is DrillSubmission.Exam -> "E|" + submission.given
        DrillSubmission.Skipped -> "K|"
    }

fun decodeDrillDraft(encoded: String): DrillSubmission? =
    when (encoded.substringBefore('|')) {
        "N" -> decodeSubmission(encoded.substringAfter('|', ""))
            ?.let { DrillSubmission.Native(it) }
        "E" -> DrillSubmission.Exam(encoded.substringAfter('|', ""))
        "K" -> DrillSubmission.Skipped
        else -> null
    }

/** Exam only: store/change a draft. No grading, no XP, no feedback. */
fun DrillSittingState.recordDrillDraft(
    submission: DrillSubmission,
): DrillSittingState {
    if (mode != SittingMode.EXAM || phase != DrillPhase.ANSWERING) {
        return this
    }
    val entry = current ?: return this
    // A submission shaped for the wrong pool is a no-op.
    when (submission) {
        is DrillSubmission.Native ->
            if (entry.nativeCard == null) return this
        is DrillSubmission.Exam ->
            if (entry.examQuestion == null) return this
        DrillSubmission.Skipped -> Unit
    }
    val encoded = encodeDrillDraft(submission)
    if (drafts[entry.key] == encoded) return this
    return copy(drafts = drafts + (entry.key to encoded))
}

fun DrillSittingState.toggleDrillFlag(): DrillSittingState {
    val entry = current ?: return this
    if (mode != SittingMode.EXAM || isComplete) return this
    return copy(
        flagged = if (entry.key in flagged) {
            flagged - entry.key
        } else {
            flagged + entry.key
        },
    )
}

/** Exam navigation: jump to any question (flagged review). */
fun DrillSittingState.goToDrill(
    targetIndex: Int, nowMs: Long,
): DrillSittingState {
    if (mode != SittingMode.EXAM || phase != DrillPhase.ANSWERING) {
        return this
    }
    if (targetIndex !in queue.indices) return this
    return copy(index = targetIndex, questionStartedAtMs = nowMs)
}

fun drillFirstAttemptEventId(
    sessionId: String,
    entry: QuestionBankEntry,
): String = "$sessionId:${entry.deckId.value}:${entry.questionId.value}:first"

/**
 * Answer the current entry. A self-marked exam-grade answer parks
 * in SELF_MARK (no attempt yet); everything else grades into
 * FEEDBACK. A submission shaped for the wrong pool, a blank exam
 * given, or a replayed [eventId] is a no-op — never a silent miss.
 */
fun DrillSittingState.answerDrill(
    submission: DrillSubmission,
    nowMs: Long,
    eventId: String,
): DrillSittingState {
    if (phase != DrillPhase.ANSWERING || eventId.isBlank()) return this
    if (attempts.any { it.eventId == eventId }) return this
    val entry = current ?: return this
    if (mode == SittingMode.EXAM) {
        val drafted = recordDrillDraft(submission)
        return if (drafted === this) {
            this
        } else if (index + 1 < queue.size) {
            drafted.copy(
                index = index + 1, questionStartedAtMs = nowMs,
            )
        } else {
            drafted
        }
    }
    // Cram re-presentations answer again; every other mode's
    // first attempt is final.
    if (mode != SittingMode.CRAM &&
        attempts.any { it.entryKey == entry.key && it.firstAttempt }
    ) return this
    return when (submission) {
        DrillSubmission.Skipped -> commitDrill(
            entry, fraction = 0.0, correct = false, skipped = true,
            selfMarked = false,
        )
        is DrillSubmission.Native -> {
            val card = entry.nativeCard ?: return this
            if (submission.submission is AnswerSubmission.Skipped) {
                return commitDrill(
                    entry, 0.0, correct = false, skipped = true,
                    selfMarked = false,
                )
            }
            val correct = grade(card.question, submission.submission).correct
            commitDrill(
                entry, fraction = if (correct) 1.0 else 0.0,
                correct = correct, skipped = false,
                selfMarked = false,
            )
        }
        is DrillSubmission.Exam -> {
            val question = entry.examQuestion ?: return this
            if (submission.given.isBlank()) return this
            if (question.isSelfMarked) {
                copy(phase = DrillPhase.SELF_MARK, pendingGiven = submission.given)
            } else {
                val fraction = gradeExamQuestionFraction(
                    question, submission.given,
                ).coerceIn(0.0, 1.0)
                commitDrill(
                    entry, fraction = fraction,
                    correct = fraction >= 0.999, skipped = false,
                    selfMarked = false,
                )
            }
        }
    }
}

/** Mark the parked self-marked answer (1 / 0.5 / 0 from the UI). */
fun DrillSittingState.selfMarkDrill(
    markFraction: Double,
    nowMs: Long,
    eventId: String,
): DrillSittingState {
    if (phase != DrillPhase.SELF_MARK || eventId.isBlank()) return this
    if (attempts.any { it.eventId == eventId }) return this
    val entry = current ?: return this
    val question = entry.examQuestion ?: return this
    val given = pendingGiven ?: return this
    if (attempts.any { it.entryKey == entry.key && it.firstAttempt }) {
        return this
    }
    val fraction = gradeExamQuestionFraction(
        question, given, markFraction.coerceIn(0.0, 1.0),
    ).coerceIn(0.0, 1.0)
    return commitDrill(
        entry, fraction = fraction, correct = fraction >= 0.5,
        skipped = false, selfMarked = true,
    )
}

private fun DrillSittingState.commitDrill(
    entry: QuestionBankEntry,
    fraction: Double,
    correct: Boolean,
    skipped: Boolean,
    selfMarked: Boolean,
    timedOut: Boolean = false,
    eventIdOverride: String? = null,
): DrillSittingState {
    val firstAttempt = attempts.none {
        it.entryKey == entry.key && it.firstAttempt
    }
    val xp = when {
        !firstAttempt || skipped || !correct -> 0
        entry.examGrade -> xpForAnswer(
            correct = true, skipped = false,
            difficulty = entry.difficulty, combo = 0,
        )
        else -> xpForAnswer(
            correct = true, skipped = false,
            difficulty = entry.difficulty, combo = combo,
        )
    }
    val comboAfter = when {
        !firstAttempt -> combo
        correct && !skipped -> combo + 1
        else -> 0
    }
    // Arena score: base 100, combo multiplier 1 + min(combo,5)*0.25
    // (web, as the native sitting).
    val scoreGain = if (mode == SittingMode.ARENA && correct &&
        firstAttempt
    ) {
        (100.0 * (1.0 + minOf(combo, 5) * 0.25)).toInt()
    } else 0
    val livesAfter = if (mode == SittingMode.ARENA && !correct &&
        !skipped
    ) {
        maxOf(0, livesLeft - 1)
    } else livesLeft
    val attempt = DrillAttempt(
        entryKey = entry.key,
        deckId = entry.deckId.value,
        questionId = entry.questionId.value,
        examGrade = entry.examGrade,
        fraction = fraction, correct = correct, skipped = skipped,
        selfMarked = selfMarked, xpEarned = xp,
        eventId = if (firstAttempt) {
            drillFirstAttemptEventId(sessionId, entry)
        } else {
            eventIdOverride
                ?: "$sessionId:${entry.key}:repeat:${attempts.size}"
        },
        firstAttempt = firstAttempt, timedOut = timedOut,
    )
    return copy(
        phase = DrillPhase.FEEDBACK,
        attempts = attempts + attempt,
        pendingGiven = null,
        combo = comboAfter, bestCombo = maxOf(bestCombo, comboAfter),
        xpEarned = xpEarned + xp,
        livesLeft = livesAfter, score = score + scoreGain,
    )
}

/**
 * Submit an exam sitting: grade every draft once in paper order
 * (combo/XP as the native exam), unanswered = skipped, then park
 * self-marked exam-grade items for honest marking — they never
 * auto-pass. Idempotent: submitting again returns the same state.
 * Exam attempts never move SRS (commit honours [gradesSrs]).
 */
fun DrillSittingState.submitDrillExam(nowMs: Long): DrillSittingState {
    if (mode != SittingMode.EXAM || submitted || isComplete) return this
    var state = copy(phase = DrillPhase.ANSWERING, submitted = true)
    val pending = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    for ((position, entry) in queue.withIndex()) {
        if (!seen.add(entry.key)) continue
        val draft = drafts[entry.key]?.let { decodeDrillDraft(it) }
        val question = entry.examQuestion
        state = when {
            draft == null || draft is DrillSubmission.Skipped ||
                (draft is DrillSubmission.Native &&
                    draft.submission is AnswerSubmission.Skipped) ||
                (draft is DrillSubmission.Exam &&
                    draft.given.isBlank()) ->
                state.copy(index = position).commitDrill(
                    entry, 0.0, correct = false, skipped = true,
                    selfMarked = false,
                )
            draft is DrillSubmission.Native -> {
                val card = entry.nativeCard
                if (card == null) {
                    state.copy(index = position).commitDrill(
                        entry, 0.0, correct = false, skipped = true,
                        selfMarked = false,
                    )
                } else {
                    val correct = grade(card.question, draft.submission)
                        .correct
                    state.copy(index = position).commitDrill(
                        entry, if (correct) 1.0 else 0.0,
                        correct = correct, skipped = false,
                        selfMarked = false,
                    )
                }
            }
            draft is DrillSubmission.Exam && question != null &&
                question.isSelfMarked -> {
                pending += entry.key
                state
            }
            draft is DrillSubmission.Exam && question != null -> {
                val fraction = gradeExamQuestionFraction(
                    question, draft.given,
                ).coerceIn(0.0, 1.0)
                state.copy(index = position).commitDrill(
                    entry, fraction, correct = fraction >= 0.999,
                    skipped = false, selfMarked = false,
                )
            }
            else -> state.copy(index = position).commitDrill(
                entry, 0.0, correct = false, skipped = true,
                selfMarked = false,
            )
        }
    }
    if (pending.isEmpty()) {
        return state.copy(
            index = queue.size, phase = DrillPhase.COMPLETE,
            completedAtMs = nowMs, pendingGiven = null,
            pendingSelfMarkKeys = emptyList(),
        )
    }
    val firstKey = pending.first()
    val firstIndex = queue.indexOfFirst { it.key == firstKey }
    val given = (drafts[firstKey]?.let { decodeDrillDraft(it) }
        as? DrillSubmission.Exam)?.given
    return state.copy(
        index = firstIndex, phase = DrillPhase.SELF_MARK,
        pendingGiven = given, pendingSelfMarkKeys = pending,
    )
}

/**
 * Clock tick: exam deadline auto-submits, Arena per-question
 * timeout commits a miss + lost life, Focus work/break rolls
 * over. Pure — the UI supplies `nowMs`.
 */
fun DrillSittingState.tickDrill(nowMs: Long): DrillSittingState {
    if (isComplete) return this
    if (mode == SittingMode.EXAM && deadlineMs != null &&
        nowMs >= deadlineMs && phase == DrillPhase.ANSWERING
    ) {
        return submitDrillExam(nowMs)
    }
    if (mode == SittingMode.ARENA && phase == DrillPhase.ANSWERING &&
        nowMs >= questionStartedAtMs + perQuestionMs
    ) {
        val entry = current ?: return this
        return commitDrill(
            entry, 0.0, correct = false, skipped = false,
            selfMarked = false, timedOut = true,
            eventIdOverride =
                "$sessionId:timeout:${entry.key}:${attempts.size}",
        )
    }
    if (mode == SittingMode.FOCUS) {
        val endsAt = focusPhaseEndsAtMs ?: return this
        if (nowMs < endsAt) return this
        return if (phase == DrillPhase.BREAK) {
            copy(
                phase = DrillPhase.ANSWERING,
                focusRound = focusRoundsCompleted + 1,
                focusPhaseEndsAtMs = nowMs + focusWorkMs.coerceAtLeast(1L),
                questionStartedAtMs = nowMs,
            )
        } else if (phase == DrillPhase.ANSWERING ||
            phase == DrillPhase.FEEDBACK || phase == DrillPhase.SELF_MARK
        ) {
            val completed = focusRoundsCompleted + 1
            val longBreak = completed %
                focusRoundsBeforeLongBreak.coerceAtLeast(1) == 0
            copy(
                phase = DrillPhase.BREAK,
                focusRoundsCompleted = completed,
                focusWorkMsTotal = focusWorkMsTotal +
                    focusWorkMs.coerceAtLeast(0L),
                focusPhaseEndsAtMs = nowMs + (if (longBreak) {
                    focusLongBreakMs
                } else {
                    focusBreakMs
                }).coerceAtLeast(1L),
            )
        } else {
            this
        }
    }
    if (deadlineMs != null && nowMs >= deadlineMs &&
        phase == DrillPhase.ANSWERING
    ) {
        return finishDrillEarly(nowMs)
    }
    return this
}

/** End a Focus break early and start the next work round now. */
fun DrillSittingState.resumeDrillFromBreak(
    nowMs: Long,
): DrillSittingState =
    if (phase != DrillPhase.BREAK || isComplete) {
        this
    } else {
        copy(
            phase = DrillPhase.ANSWERING,
            focusRound = focusRoundsCompleted + 1,
            focusPhaseEndsAtMs = nowMs + focusWorkMs.coerceAtLeast(1L),
            questionStartedAtMs = nowMs,
        )
    }

/**
 * Skip the current Focus phase (web `advance(false)`): skipping a
 * work block goes to a short break with no round credit and no
 * long break earned, however late in the cycle; skipping a break
 * starts the next work block. No chime — the UI chimes only on a
 * natural tick rollover, like web.
 */
fun DrillSittingState.skipDrillFocusPhase(
    nowMs: Long,
): DrillSittingState = when {
    mode != SittingMode.FOCUS || isComplete -> this
    phase == DrillPhase.BREAK -> resumeDrillFromBreak(nowMs)
    phase == DrillPhase.ANSWERING || phase == DrillPhase.FEEDBACK ||
        phase == DrillPhase.SELF_MARK -> copy(
        phase = DrillPhase.BREAK,
        focusPhaseEndsAtMs = nowMs + focusBreakMs.coerceAtLeast(1L),
    )
    else -> this
}

/**
 * Advance from FEEDBACK. Cram re-queues misses (bounded, repeats
 * are history only); Arena ends at 0 lives; an exam self-mark
 * advances to the next parked item, then completes.
 */
fun DrillSittingState.nextDrill(nowMs: Long): DrillSittingState {
    if (phase != DrillPhase.FEEDBACK) return this
    if (mode == SittingMode.EXAM) {
        val remaining = pendingSelfMarkKeys.filter { key ->
            attempts.none { it.entryKey == key && it.firstAttempt }
        }
        if (remaining.isEmpty()) {
            return copy(
                index = queue.size, phase = DrillPhase.COMPLETE,
                completedAtMs = nowMs, pendingGiven = null,
                pendingSelfMarkKeys = emptyList(),
            )
        }
        val key = remaining.first()
        val given = (drafts[key]?.let { decodeDrillDraft(it) }
            as? DrillSubmission.Exam)?.given
        return copy(
            index = queue.indexOfFirst { it.key == key },
            phase = DrillPhase.SELF_MARK, pendingGiven = given,
            pendingSelfMarkKeys = remaining,
        )
    }
    if (mode == SittingMode.ARENA && livesLeft <= 0) {
        return copy(
            phase = DrillPhase.COMPLETE, completedAtMs = nowMs,
            pendingGiven = null,
        )
    }
    var nextQueue = queue
    val entry = queue.getOrNull(index)
    val lastAttempt = attempts.lastOrNull()
    if (mode == SittingMode.CRAM && entry != null &&
        lastAttempt != null && !lastAttempt.correct &&
        !lastAttempt.skipped &&
        (presentations[entry.key] ?: 1) <
        cramMaxPresentations.coerceAtLeast(1)
    ) {
        nextQueue = queue + entry
    }
    val nextIndex = index + 1
    if (nextIndex >= nextQueue.size) {
        return copy(
            queue = nextQueue, index = nextQueue.size,
            phase = DrillPhase.COMPLETE, completedAtMs = nowMs,
            pendingGiven = null,
        )
    }
    val nextEntry = nextQueue[nextIndex]
    return copy(
        queue = nextQueue, index = nextIndex,
        phase = DrillPhase.ANSWERING, questionStartedAtMs = nowMs,
        presentations = presentations + (nextEntry.key to
            ((presentations[nextEntry.key] ?: 0) + 1)),
    )
}

/** End early; committed attempts stand, the rest are unasked. */
fun DrillSittingState.finishDrillEarly(nowMs: Long): DrillSittingState =
    when {
        isComplete -> this
        mode == SittingMode.EXAM && !submitted ->
            submitDrillExam(nowMs)
        else -> copy(
            phase = DrillPhase.COMPLETE, completedAtMs = nowMs,
            pendingGiven = null,
        )
    }

/** SRS grade a drill attempt commits (skip never schedules). */
fun DrillAttempt.srsGrade(): SrsGrade? = when {
    skipped -> null
    correct -> SrsGrade.GOOD
    else -> SrsGrade.AGAIN
}

// ------------------------------------------------------ pool drill queues

/**
 * Tag drill queue over the whole pool: non-suspended matches,
 * trimmed both sides, case-insensitive — the [tagStats] membership,
 * so a counted exam-grade tag drills instead of sitting inert.
 */
fun tagDrillEntries(
    entries: List<QuestionBankEntry>,
    tag: String,
): List<QuestionBankEntry> {
    val target = tag.trim()
    if (target.isEmpty()) return emptyList()
    return entries.filter { entry ->
        !entry.suspended &&
            entry.tags.any { it.trim().equals(target, ignoreCase = true) }
    }
}

/**
 * Weak-spot drill queue over the whole pool: non-suspended,
 * trimmed concept match, case-sensitive row identity — the
 * [poolWeakSpots] grouping, exam-grade concepts included.
 */
fun conceptDrillEntries(
    entries: List<QuestionBankEntry>,
    concept: String,
): List<QuestionBankEntry> {
    val target = concept.trim()
    if (target.isEmpty()) return emptyList()
    return entries.filter {
        !it.suspended && it.concept?.trim() == target
    }
}

/** Trimmed, lower-cased tags with at least one drillable pool entry. */
fun poolDrillableTagKeys(entries: List<QuestionBankEntry>): Set<String> =
    entries.filter { !it.suspended }
        .flatMap { it.tags }
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

/** Trimmed concepts with at least one drillable pool entry. */
fun poolDrillableConcepts(entries: List<QuestionBankEntry>): Set<String> =
    entries.filter { !it.suspended }
        .mapNotNull { it.concept?.trim()?.takeIf { c -> c.isNotEmpty() } }
        .toSet()

// --------------------------------------------------------------- snapshot
// Identity + progress only, never question bodies: restore
// re-joins against the live pool, so edited/deleted questions
// cannot resurrect stale text. The `drill` first line keeps this
// apart from the native sitting snapshot in the same store slot.

const val DRILL_SNAPSHOT_VERSION: Int = 2

private fun drillEsc(value: String): String = buildString {
    for (ch in value) when (ch) {
        '%', '|', '\n', '\r', '\t', '=' -> append('%')
            .append(ch.code.toString(16).uppercase().padStart(2, '0'))
        else -> append(ch)
    }
}

private fun drillUnesc(value: String): String {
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

fun DrillSittingState.encodeDrillSnapshot(): String {
    val lines = mutableListOf<String>()
    lines += "drill"
    lines += "v=$DRILL_SNAPSHOT_VERSION"
    lines += "session=" + drillEsc(sessionId)
    lines += "seed=$seed"
    lines += "index=$index"
    lines += "phase=" + phase.name
    lines += "combo=$combo"; lines += "bestCombo=$bestCombo"
    lines += "xpEarned=$xpEarned"
    lines += "started=$startedAtMs"
    lines += "pending=" + drillEsc(pendingGiven.orEmpty())
    lines += "mode=" + mode.name
    lines += "livesLeft=$livesLeft"; lines += "score=$score"
    lines += "deadline=" + (deadlineMs?.toString() ?: "")
    lines += "qStarted=$questionStartedAtMs"
    lines += "perQ=$perQuestionMs"
    lines += "cramMax=$cramMaxPresentations"
    lines += "focusRound=$focusRound"
    lines += "focusCompleted=$focusRoundsCompleted"
    lines += "focusEnds=" + (focusPhaseEndsAtMs?.toString() ?: "")
    lines += "focusWorkTotal=$focusWorkMsTotal"
    lines += "focusWork=$focusWorkMs"
    lines += "focusBreak=$focusBreakMs"
    lines += "focusLongBreak=$focusLongBreakMs"
    lines += "focusRounds=$focusRoundsBeforeLongBreak"
    lines += "submitted=" + if (submitted) "1" else "0"
    for (key in pendingSelfMarkKeys) {
        lines += "pendingKey=" + drillEsc(key)
    }
    for ((key, draft) in drafts) {
        lines += "draft=" + drillEsc(key) + "|" + drillEsc(draft)
    }
    for (key in flagged) lines += "flag=" + drillEsc(key)
    for ((key, count) in presentations) {
        lines += "pres=" + drillEsc(key) + "|" + count
    }
    for (entry in queue) lines += "entry=" + drillEsc(entry.key)
    for (a in attempts) lines += "attempt=" + listOf(
        drillEsc(a.entryKey),
        if (a.examGrade) "1" else "0",
        a.fraction.toString(),
        if (a.correct) "1" else "0",
        if (a.skipped) "1" else "0",
        if (a.selfMarked) "1" else "0",
        a.xpEarned.toString(),
        drillEsc(a.eventId),
        if (a.firstAttempt) "1" else "0",
        if (a.timedOut) "1" else "0",
    ).joinToString("|")
    return lines.joinToString("\n")
}

fun isDrillSnapshot(encoded: String): Boolean =
    encoded.lineSequence().firstOrNull() == "drill"

fun decodeDrillSnapshot(
    encoded: String,
    pool: List<QuestionBankEntry>,
): DrillSittingState? {
    if (!isDrillSnapshot(encoded)) return null
    val fields = mutableMapOf<String, String>()
    val entryKeys = mutableListOf<String>()
    val attempts = mutableListOf<DrillAttempt>()
    val drafts = mutableMapOf<String, String>()
    val flagged = mutableSetOf<String>()
    val presentations = mutableMapOf<String, Int>()
    val pendingKeys = mutableListOf<String>()
    for (line in encoded.lines().drop(1)) {
        val name = line.substringBefore('=')
        val value = line.substringAfter('=', "")
        when (name) {
            "entry" -> entryKeys += drillUnesc(value)
            "draft" -> drafts[drillUnesc(value.substringBefore('|'))] =
                drillUnesc(value.substringAfter('|', ""))
            "flag" -> flagged += drillUnesc(value)
            "pres" -> presentations[
                drillUnesc(value.substringBefore('|'))
            ] = value.substringAfter('|', "0").toIntOrNull() ?: 0
            "pendingKey" -> pendingKeys += drillUnesc(value)
            "attempt" -> {
                val p = value.split('|')
                if (p.size >= 8) {
                    val key = drillUnesc(p[0])
                    attempts += DrillAttempt(
                        entryKey = key,
                        deckId = key.substringBefore('\u0001'),
                        questionId = key.substringAfter('\u0001', ""),
                        examGrade = p[1] == "1",
                        fraction = (p[2].toDoubleOrNull() ?: 0.0)
                            .coerceIn(0.0, 1.0),
                        correct = p[3] == "1", skipped = p[4] == "1",
                        selfMarked = p[5] == "1",
                        xpEarned = (p[6].toIntOrNull() ?: 0).coerceAtLeast(0),
                        eventId = drillUnesc(p[7]),
                        firstAttempt = p.getOrNull(8) != "0",
                        timedOut = p.getOrNull(9) == "1",
                    )
                }
            }
            else -> fields[name] = value
        }
    }
    val version = fields["v"]?.toIntOrNull() ?: return null
    if (version !in 1..DRILL_SNAPSHOT_VERSION) return null
    val byKey = pool.associateBy { it.key }
    // Cram queues legitimately repeat an entry; keep repeats.
    val queue = entryKeys.mapNotNull { byKey[it] }
        .filter { !it.suspended }
    if (queue.isEmpty() && entryKeys.isNotEmpty()) return null
    val validKeys = queue.map { it.key }.toSet()
    val keptAttempts = attempts.filter { it.entryKey in validKeys }
    var phase = DrillPhase.entries.firstOrNull { it.name == fields["phase"] }
        ?: DrillPhase.ANSWERING
    val pending = drillUnesc(fields["pending"].orEmpty())
        .takeIf { it.isNotEmpty() }
    // A parked self-mark whose entry vanished or cannot self-mark
    // restores as plain answering, never a stuck phase.
    val index = (fields["index"]?.toIntOrNull() ?: 0)
        .coerceIn(0, maxOf(0, queue.size - 1))
    if (phase == DrillPhase.SELF_MARK &&
        (pending == null ||
            queue.getOrNull(index)?.examQuestion?.isSelfMarked != true)
    ) {
        phase = DrillPhase.ANSWERING
    }
    if (phase == DrillPhase.FEEDBACK && keptAttempts.isEmpty()) {
        phase = DrillPhase.ANSWERING
    }
    val mode = SittingMode.entries
        .firstOrNull { it.name == fields["mode"] }
        ?: SittingMode.REPAIR
    return DrillSittingState(
        sessionId = drillUnesc(fields["session"].orEmpty())
            .ifBlank { return null },
        seed = fields["seed"]?.toIntOrNull() ?: 0,
        queue = queue, index = index,
        phase = if (queue.isEmpty()) DrillPhase.COMPLETE else phase,
        attempts = keptAttempts,
        pendingGiven = if (phase == DrillPhase.SELF_MARK) pending else null,
        combo = (fields["combo"]?.toIntOrNull() ?: 0).coerceAtLeast(0),
        bestCombo = (fields["bestCombo"]?.toIntOrNull() ?: 0)
            .coerceAtLeast(0),
        xpEarned = (fields["xpEarned"]?.toIntOrNull() ?: 0)
            .coerceAtLeast(0),
        startedAtMs = fields["started"]?.toLongOrNull() ?: 0L,
        mode = mode,
        drafts = drafts.filterKeys { it in validKeys },
        flagged = flagged.intersect(validKeys),
        livesLeft = (fields["livesLeft"]?.toIntOrNull() ?: 3)
            .coerceAtLeast(0),
        score = (fields["score"]?.toIntOrNull() ?: 0).coerceAtLeast(0),
        presentations = presentations.filterKeys { it in validKeys },
        deadlineMs = fields["deadline"]?.toLongOrNull(),
        questionStartedAtMs = fields["qStarted"]?.toLongOrNull() ?: 0L,
        perQuestionMs = fields["perQ"]?.toLongOrNull() ?: 30_000L,
        cramMaxPresentations = fields["cramMax"]?.toIntOrNull() ?: 3,
        focusRound = fields["focusRound"]?.toIntOrNull() ?: 1,
        // Pre-skip snapshots carry no count: derive it from the
        // round (a break after round N means N blocks finished).
        focusRoundsCompleted = fields["focusCompleted"]?.toIntOrNull()
            ?.coerceAtLeast(0)
            ?: ((fields["focusRound"]?.toIntOrNull() ?: 1) - 1 +
                if (phase == DrillPhase.BREAK) 1 else 0)
                .coerceAtLeast(0),
        focusPhaseEndsAtMs = fields["focusEnds"]?.toLongOrNull(),
        focusWorkMsTotal = fields["focusWorkTotal"]?.toLongOrNull() ?: 0L,
        focusWorkMs = fields["focusWork"]?.toLongOrNull()
            ?: 25 * 60_000L,
        focusBreakMs = fields["focusBreak"]?.toLongOrNull()
            ?: 5 * 60_000L,
        focusLongBreakMs = fields["focusLongBreak"]?.toLongOrNull()
            ?: 15 * 60_000L,
        focusRoundsBeforeLongBreak =
            fields["focusRounds"]?.toIntOrNull() ?: 4,
        submitted = fields["submitted"] == "1",
        pendingSelfMarkKeys = pendingKeys.filter { it in validKeys },
    )
}
