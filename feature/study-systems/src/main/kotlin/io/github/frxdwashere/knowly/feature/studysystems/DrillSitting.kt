package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.gradeExamQuestionFraction
import io.github.frxdwashere.knowly.core.domain.xpForAnswer
import io.github.frxdwashere.knowly.core.model.SrsGrade

/**
 * Heterogeneous drill sitting: one queue over the whole deck pool
 * (native nine-type cards + preserved exam-grade twenty-type
 * questions, as [QuestionBankEntry] rows), graded with immediate
 * feedback and SRS — the REPAIR-semantics drill behind the Repair
 * queue, Leeches, Weak Spots, Tag Explorer and Learning Path nodes.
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
enum class DrillPhase { ANSWERING, SELF_MARK, FEEDBACK, COMPLETE }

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
) {
    val current: QuestionBankEntry? get() =
        if (phase == DrillPhase.COMPLETE) null else queue.getOrNull(index)
    val isComplete: Boolean get() = phase == DrillPhase.COMPLETE
    val total: Int get() = queue.size
    val answeredCount: Int get() = attempts.count { !it.skipped }
    val correctCount: Int get() = attempts.count { it.correct && !it.skipped }
    val lastAttempt: DrillAttempt? get() = attempts.lastOrNull()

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
): DrillSittingState {
    require(sessionId.isNotBlank()) {
        "sessionId is the idempotency token; it must not be blank"
    }
    // Suspended never drills; duplicates never double-count.
    val distinct = queue.filter { !it.suspended }.distinctBy { it.key }
    return DrillSittingState(
        sessionId = sessionId, seed = seed, queue = distinct,
        phase = if (distinct.isEmpty()) DrillPhase.COMPLETE
        else DrillPhase.ANSWERING,
        startedAtMs = nowMs,
        completedAtMs = if (distinct.isEmpty()) nowMs else null,
    )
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
    if (attempts.any { it.entryKey == entry.key }) return this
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
    if (attempts.any { it.entryKey == entry.key }) return this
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
): DrillSittingState {
    val xp = when {
        skipped || !correct -> 0
        entry.examGrade -> xpForAnswer(
            correct = true, skipped = false,
            difficulty = entry.difficulty, combo = 0,
        )
        else -> xpForAnswer(
            correct = true, skipped = false,
            difficulty = entry.difficulty, combo = combo,
        )
    }
    val comboAfter = if (correct && !skipped) combo + 1 else 0
    val attempt = DrillAttempt(
        entryKey = entry.key,
        deckId = entry.deckId.value,
        questionId = entry.questionId.value,
        examGrade = entry.examGrade,
        fraction = fraction, correct = correct, skipped = skipped,
        selfMarked = selfMarked, xpEarned = xp,
        eventId = drillFirstAttemptEventId(sessionId, entry),
    )
    return copy(
        phase = DrillPhase.FEEDBACK,
        attempts = attempts + attempt,
        pendingGiven = null,
        combo = comboAfter, bestCombo = maxOf(bestCombo, comboAfter),
        xpEarned = xpEarned + xp,
    )
}

/** Advance from FEEDBACK; completing after the last entry. */
fun DrillSittingState.nextDrill(nowMs: Long): DrillSittingState {
    if (phase != DrillPhase.FEEDBACK) return this
    val nextIndex = index + 1
    return if (nextIndex >= queue.size) {
        copy(
            index = queue.size, phase = DrillPhase.COMPLETE,
            completedAtMs = nowMs, pendingGiven = null,
        )
    } else {
        copy(index = nextIndex, phase = DrillPhase.ANSWERING)
    }
}

/** End early; committed attempts stand, the rest are unasked. */
fun DrillSittingState.finishDrillEarly(nowMs: Long): DrillSittingState =
    if (isComplete) this else copy(
        phase = DrillPhase.COMPLETE, completedAtMs = nowMs,
        pendingGiven = null,
    )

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

const val DRILL_SNAPSHOT_VERSION: Int = 1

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
    for (line in encoded.lines().drop(1)) {
        val name = line.substringBefore('=')
        val value = line.substringAfter('=', "")
        when (name) {
            "entry" -> entryKeys += drillUnesc(value)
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
                    )
                }
            }
            else -> fields[name] = value
        }
    }
    if (fields["v"]?.toIntOrNull() != DRILL_SNAPSHOT_VERSION) return null
    val byKey = pool.associateBy { it.key }
    val queue = entryKeys.mapNotNull { byKey[it] }
        .filter { !it.suspended }
        .distinctBy { it.key }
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
    )
}
