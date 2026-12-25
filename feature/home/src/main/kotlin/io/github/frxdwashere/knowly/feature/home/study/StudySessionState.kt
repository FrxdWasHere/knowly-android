package io.github.frxdwashere.knowly.feature.home.study

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.PresentedQuestion
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionPhase
import io.github.frxdwashere.knowly.core.domain.SessionState
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import java.time.LocalDate

/**
 * Pure (Compose-free, Android-free) state helpers for the study session UI.
 *
 * Everything here is JVM-unit-testable: per-question draft transitions for
 * the interactive types (multiple-select, ordering, matching, word-bank)
 * and the process-death save/restore codec.
 *
 * Restore approach (see also StudySessionScreen): the UI snapshot —
 * session id, reducer state (index/phase/answers/combo/XP), current draft
 * (selections, typed text, ordering, pairs, filled blanks, reveal/hint,
 * and a not-yet-committed review submission), streak, finish-sent flag,
 * in-session bookmark/suspend state, and the ids of answers not yet
 * persisted — is encoded compactly (Wave 4 H10) and chunked into the
 * ViewModel's SavedStateHandle. The question list itself is referenced,
 * not embedded: count + a hash of the ids must match the supplied list,
 * answer type/difficulty are re-derived from their questions, and only
 * SRS cards for answered questions are stored (the rest come back from
 * the caller-supplied initial cards). A large deck therefore cannot blow
 * the saved-state transaction the way the Wave 3 whole-snapshot String
 * could. On mismatch/corruption the snapshot is discarded and a fresh
 * session starts (never a half-restored session over different
 * questions). Answers already committed before death were persisted
 * through the repository under their stable event ids, so even if a
 * commit is replayed after restore it is an idempotent no-op there;
 * answers whose persist had not landed are listed as unpersisted and
 * retried after restore. The only approximation: the per-question timer
 * restarts at restore, so time spent dead is not counted.
 */

/** In-progress response for the currently presented question. */
data class StudyDraft(
    /** Chosen option for multiple-choice / true-false (kept for feedback). */
    val selected: String? = null,
    /** Chosen options for multiple-select, in tap order. */
    val multiSelected: List<String> = emptyList(),
    /** Typed text for fill-blank / short-answer. */
    val text: String = "",
    val hintShown: Boolean = false,
    /** Flashcard back revealed. */
    val revealed: Boolean = false,
    /** Learner's current ordering (starts as the presented shuffle). */
    val ordering: List<String> = emptyList(),
    /** Matching: left item awaiting a right partner, if any. */
    val matchSelectedLeft: String? = null,
    /** Matching: pairs made so far. */
    val matchPairs: List<MatchPair> = emptyList(),
    /** Word-bank: one slot per blank, null while unfilled. */
    val wordFilled: List<String?> = emptyList(),
    /**
     * Review mode only: an answered-but-not-yet-committed submission.
     * The learner answers first, sees the result, then picks an
     * Again/Hard/Good/Easy self-grade, which is what commits.
     */
    val pending: AnswerSubmission? = null,
)

/** Fresh draft for [presented]; ordering/word-bank start from presentation. */
fun draftFor(presented: PresentedQuestion): StudyDraft = StudyDraft(
    ordering = presented.items,
    wordFilled = List(presented.question.blanks.size) { null },
)

/** Whole restorable UI state for one session. */
data class StudyUiSnapshot(
    val sessionId: String,
    val session: SessionState,
    val draft: StudyDraft,
    /** Lifetime streak from the last repository progress, once known. */
    val streak: Int? = null,
    /** finishSession has completed for this session; never send it twice. */
    val finishSent: Boolean = false,
    /** When the current question was presented (for answer timeMs). */
    val questionStartedAtMs: Long = 0L,
    /** Cards bookmarked/suspended in this session (H12 in-session flags). */
    val bookmarkedIds: Set<QuestionId> = emptySet(),
    val suspendedIds: Set<QuestionId> = emptySet(),
    /**
     * Event ids of committed answers whose repository persist has not yet
     * succeeded. The session must not advance past a failed persist (H10);
     * these are retried in-session and after process-death restore.
     */
    val unpersistedEventIds: List<String> = emptyList(),
)

/** Stable, idempotent commit id: same session + position + question. */
fun studyEventId(sessionId: String, index: Int, questionId: QuestionId): String =
    "$sessionId:$index:${questionId.value}"

/** Local day keys (`YYYY-MM-DD`) the repository needs for streak math. */
fun studyDayKeys(today: LocalDate): Pair<String, String> =
    today.toString() to today.minusDays(1).toString()

/**
 * Pure persist-retry queue (Wave 4 H10). An answer is enqueued when it is
 * committed in-session, acked when the repository persist lands, and
 * marked failed (but kept) when it throws. While anything is pending or
 * failed the UI must not advance/lose the answer; retry re-attempts the
 * same stable event ids, which the repository treats idempotently.
 */
data class PersistQueue(
    val pendingEventIds: List<String> = emptyList(),
    val failedEventIds: Set<String> = emptySet(),
) {
    val hasUnpersisted: Boolean get() = pendingEventIds.isNotEmpty()
    val hasFailure: Boolean get() = failedEventIds.isNotEmpty()

    fun enqueue(eventId: String): PersistQueue =
        if (eventId in pendingEventIds) this
        else copy(pendingEventIds = pendingEventIds + eventId)

    fun ack(eventId: String): PersistQueue = copy(
        pendingEventIds = pendingEventIds - eventId,
        failedEventIds = failedEventIds - eventId,
    )

    fun fail(eventId: String): PersistQueue = copy(
        pendingEventIds = if (eventId in pendingEventIds) {
            pendingEventIds
        } else {
            pendingEventIds + eventId
        },
        failedEventIds = failedEventIds + eventId,
    )

    /** A retry attempt clears failure marks; ids stay pending until ack. */
    fun beginRetry(): PersistQueue = copy(failedEventIds = emptySet())
}

/** FNV-1a 64-bit hash of the ordered question ids (reference, not embed). */
fun questionListHash(questions: List<Question>): Long {
    var hash = -3750763034362895579L // FNV offset basis
    for (question in questions) {
        for (ch in question.id.value) {
            hash = hash xor ch.code.toLong()
            hash *= 1099511628211L // FNV prime
        }
        hash = hash xor 0x1FL
        hash *= 1099511628211L
    }
    return hash
}

/** Largest chunk stored under one saved-state key (chars). */
const val MAX_SAVEABLE_CHUNK_CHARS: Int = 24_000

/**
 * Split an encoded snapshot into bounded chunks for SavedStateHandle /
 * rememberSaveable, so no single saved-state value is huge. Joining is
 * exact; a missing/blank chunk list decodes to null (fresh session).
 */
fun splitSaveableChunks(
    text: String,
    maxChunkChars: Int = MAX_SAVEABLE_CHUNK_CHARS,
): List<String> {
    require(maxChunkChars > 0) { "maxChunkChars must be positive" }
    if (text.isEmpty()) return emptyList()
    return text.chunked(maxChunkChars)
}

fun joinSaveableChunks(chunks: List<String>?): String? =
    chunks?.takeIf { it.isNotEmpty() && it.none { chunk -> chunk.isEmpty() } }
        ?.joinToString("")

// ---------------------------------------------------------------------------
// Pure draft transitions
// ---------------------------------------------------------------------------

/** Toggle one multiple-select option, preserving tap order of the rest. */
fun toggleMultiSelected(selected: List<String>, option: String): List<String> =
    if (option in selected) selected - option else selected + option

/**
 * Move the item at [index] by [delta] (-1 up, +1 down). Out-of-range moves
 * return the list unchanged, so the up button on the first item and the
 * down button on the last item are harmless no-ops.
 */
fun moveOrderingItem(items: List<String>, index: Int, delta: Int): List<String> {
    val target = index + delta
    if (index !in items.indices || target !in items.indices) return items
    val copy = items.toMutableList()
    val moved = copy.removeAt(index)
    copy.add(target, moved)
    return copy
}

/** Select (or re-select) the left matching item awaiting a partner. */
fun matchingSelectLeft(draft: StudyDraft, left: String): StudyDraft =
    draft.copy(matchSelectedLeft = if (draft.matchSelectedLeft == left) null else left)

/**
 * Pair the selected left item with [right]. Any existing pair using that
 * left or that right is replaced, so re-pairing never duplicates a side.
 * With no left selected this is a no-op (left-first flow).
 */
fun matchingPairWithRight(draft: StudyDraft, right: String): StudyDraft {
    val left = draft.matchSelectedLeft ?: return draft
    val kept = draft.matchPairs.filter { it.left != left && it.right != right }
    return draft.copy(
        matchSelectedLeft = null,
        matchPairs = kept + MatchPair(left, right),
    )
}

/** Remove the pair for [left], if any. */
fun matchingClearPair(draft: StudyDraft, left: String): StudyDraft = draft.copy(
    matchPairs = draft.matchPairs.filter { it.left != left },
    matchSelectedLeft = if (draft.matchSelectedLeft == left) null else draft.matchSelectedLeft,
)

/** Remove every pair and any pending left selection. */
fun matchingClearAll(draft: StudyDraft): StudyDraft =
    draft.copy(matchPairs = emptyList(), matchSelectedLeft = null)

/** Fill the first empty blank with [word]; no-op when every blank is full. */
fun wordBankFillNext(filled: List<String?>, word: String): List<String?> {
    val index = filled.indexOfFirst { it == null }
    if (index < 0) return filled
    return filled.mapIndexed { i, value -> if (i == index) word else value }
}

/** Empty the blank at [index] (tapping a filled blank removes its word). */
fun wordBankRemoveAt(filled: List<String?>, index: Int): List<String?> {
    if (index !in filled.indices) return filled
    return filled.mapIndexed { i, value -> if (i == index) null else value }
}

/**
 * Pool words still available to tap: the presented pool minus the words
 * already placed, counted with multiplicity so duplicate words in the pool
 * stay available until every copy is placed.
 */
fun wordBankAvailable(pool: List<String>, filled: List<String?>): List<String> {
    val placed = filled.filterNotNull().groupingBy { it }.eachCount().toMutableMap()
    return pool.filter { word ->
        val remaining = placed[word] ?: 0
        if (remaining > 0) {
            placed[word] = remaining - 1
            false
        } else {
            true
        }
    }
}

// ---------------------------------------------------------------------------
// Saveable codec: one String, delimiter-escaped, no JSON dependency.
// Fields are percent-escaped for %, |, ;, ,, ~ and newlines, so arbitrary
// question/answer text (including the delimiters themselves) round-trips.
// ---------------------------------------------------------------------------

private const val SECTION = "|"

/** Section separator, shared with the prefix-caching encoder. */
internal const val SECTION_SEPARATOR: String = SECTION
private const val RECORD = ";"
private const val FIELD = ","
private const val NULL_TOKEN = "~"
private const val CODEC_VERSION = "w3s1"

private fun esc(value: String): String {
    // Fast path: most ids/answers contain no delimiter, so return the
    // string itself instead of allocating a copy on every encode.
    if (value.none { it == '%' || it == '|' || it == ';' || it == ',' || it == '~' || it == '\n' || it == '\r' }) {
        return value
    }
    return buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '%' -> append("%25")
                '|' -> append("%7C")
                ';' -> append("%3B")
                ',' -> append("%2C")
                '~' -> append("%7E")
                '\n' -> append("%0A")
                '\r' -> append("%0D")
                else -> append(ch)
            }
        }
    }
}

private fun unesc(value: String): String {
    if ('%' !in value) return value
    val out = StringBuilder(value.length)
    var i = 0
    while (i < value.length) {
        if (value[i] == '%' && i + 2 < value.length + 1 && i + 2 <= value.lastIndex) {
            val code = value.substring(i + 1, i + 3).toIntOrNull(16)
            if (code != null) {
                out.append(code.toChar())
                i += 3
                continue
            }
        }
        out.append(value[i])
        i++
    }
    return out.toString()
}

private fun escNullable(value: String?): String = value?.let(::esc) ?: NULL_TOKEN

private fun unescNullable(value: String): String? =
    if (value == NULL_TOKEN) null else unesc(value)

private fun escList(values: List<String>): String = values.joinToString(FIELD, transform = ::esc)

private fun unescList(value: String): List<String> =
    if (value.isEmpty()) emptyList() else value.split(FIELD).map(::unesc)

private fun encodeSubmission(submission: AnswerSubmission?): String = when (submission) {
    null -> NULL_TOKEN
    is AnswerSubmission.Text -> "T" + FIELD + esc(submission.value)
    is AnswerSubmission.Selection -> "S" + FIELD + escList(submission.values)
    is AnswerSubmission.Sequence -> "Q" + FIELD + escList(submission.values)
    is AnswerSubmission.Pairs ->
        "P" + FIELD + submission.values.joinToString(RECORD) { esc(it.left) + FIELD + esc(it.right) }
    is AnswerSubmission.SelfGrade -> "G" + FIELD + if (submission.remembered) "1" else "0"
    AnswerSubmission.Skipped -> "K"
}

private fun decodeSubmission(value: String): AnswerSubmission? {
    if (value == NULL_TOKEN) return null
    val kind = value.substringBefore(FIELD)
    val rest = value.substringAfter(FIELD, "")
    return when (kind) {
        "T" -> AnswerSubmission.Text(unesc(rest))
        "S" -> AnswerSubmission.Selection(unescList(rest))
        "Q" -> AnswerSubmission.Sequence(unescList(rest))
        "P" -> AnswerSubmission.Pairs(
            if (rest.isEmpty()) {
                emptyList()
            } else {
                rest.split(RECORD).map { record ->
                    val parts = record.split(FIELD)
                    MatchPair(unesc(parts.getOrElse(0) { "" }), unesc(parts.getOrElse(1) { "" }))
                }
            },
        )
        "G" -> AnswerSubmission.SelfGrade(rest == "1")
        "K" -> AnswerSubmission.Skipped
        else -> null
    }
}

private fun encodeAnswer(answer: CommittedAnswer): String = listOf(
    esc(answer.eventId),
    esc(answer.questionId.value),
    answer.type.wireName,
    answer.difficulty.wireName,
    escNullable(answer.concept),
    if (answer.correct) "1" else "0",
    if (answer.skipped) "1" else "0",
    answer.xpEarned.toString(),
    answer.srsGrade?.wireName ?: NULL_TOKEN,
    answer.comboAfter.toString(),
    answer.timeMs.toString(),
    if (answer.hintUsed) "1" else "0",
).joinToString(FIELD)

private fun decodeAnswer(record: String): CommittedAnswer? {
    val parts = record.split(FIELD)
    if (parts.size != 12) return null
    val type = QuestionTypeRegistry.nativeFromWireName(parts[2]) ?: return null
    val difficulty = Difficulty.fromWireName(parts[3]) ?: return null
    return CommittedAnswer(
        eventId = unesc(parts[0]),
        questionId = QuestionId(unesc(parts[1])),
        type = type,
        difficulty = difficulty,
        concept = unescNullable(parts[4]),
        correct = parts[5] == "1",
        skipped = parts[6] == "1",
        xpEarned = parts[7].toIntOrNull() ?: return null,
        srsGrade = if (parts[8] == NULL_TOKEN) null else SrsGrade.fromWireName(parts[8]),
        comboAfter = parts[9].toIntOrNull() ?: return null,
        timeMs = parts[10].toLongOrNull() ?: return null,
        hintUsed = parts[11] == "1",
    )
}

private fun encodeCard(id: QuestionId, card: SrsCard): String = listOf(
    esc(id.value),
    card.ease.toString(),
    card.intervalDays.toString(),
    card.dueMs.toString(),
    card.reps.toString(),
    card.lapses.toString(),
    card.lastReviewedMs.toString(),
    card.streak.toString(),
).joinToString(FIELD)

private fun decodeCard(record: String): Pair<QuestionId, SrsCard>? {
    val parts = record.split(FIELD)
    if (parts.size != 8) return null
    return QuestionId(unesc(parts[0])) to SrsCard(
        ease = parts[1].toDoubleOrNull() ?: return null,
        intervalDays = parts[2].toDoubleOrNull() ?: return null,
        dueMs = parts[3].toLongOrNull() ?: return null,
        reps = parts[4].toIntOrNull() ?: return null,
        lapses = parts[5].toIntOrNull() ?: return null,
        lastReviewedMs = parts[6].toLongOrNull() ?: return null,
        streak = parts[7].toIntOrNull() ?: return null,
    )
}

private const val CODEC_VERSION_V2 = "w4s2"

/** Compact answer record: type/difficulty are re-derived from the question. */
private fun encodeAnswerCompact(answer: CommittedAnswer): String = listOf(
    esc(answer.eventId),
    esc(answer.questionId.value),
    escNullable(answer.concept),
    if (answer.correct) "1" else "0",
    if (answer.skipped) "1" else "0",
    answer.xpEarned.toString(),
    answer.srsGrade?.wireName ?: NULL_TOKEN,
    answer.comboAfter.toString(),
    answer.timeMs.toString(),
    if (answer.hintUsed) "1" else "0",
    if (answer.firstAttempt) "1" else "0",
    answer.type.wireName,
    answer.difficulty.wireName,
    esc(answer.sessionId),
    if (answer.amended) "1" else "0",
).joinToString(FIELD)

private fun decodeAnswerCompact(
    record: String,
    questionsById: Map<QuestionId, Question>,
): CommittedAnswer? {
    val parts = record.split(FIELD)
    if (parts.size != 10 && parts.size != 11 && parts.size != 14 && parts.size != 15) return null
    val questionId = QuestionId(unesc(parts[1]))
    val question = questionsById[questionId]
    return CommittedAnswer(
        eventId = unesc(parts[0]),
        questionId = questionId,
        type = parts.getOrNull(11)?.let { QuestionTypeRegistry.nativeFromWireName(it) }
            ?: question?.type ?: QuestionType.MULTIPLE_CHOICE,
        difficulty = parts.getOrNull(12)?.let { Difficulty.fromWireName(it) }
            ?: question?.difficulty ?: Difficulty.MEDIUM,
        concept = unescNullable(parts[2]),
        correct = parts[3] == "1",
        skipped = parts[4] == "1",
        xpEarned = parts[5].toIntOrNull() ?: return null,
        srsGrade = if (parts[6] == NULL_TOKEN) null else SrsGrade.fromWireName(parts[6]),
        comboAfter = parts[7].toIntOrNull() ?: return null,
        timeMs = parts[8].toLongOrNull() ?: return null,
        hintUsed = parts[9] == "1",
        firstAttempt = parts.getOrNull(10) != "0",
        sessionId = parts.getOrNull(13)?.let(::unesc) ?: "",
        amended = parts.getOrNull(14) == "1",
    )
}

/** Draft section of the encoding; the only part a draft edit changes. */
internal fun encodeStudyDraft(draft: StudyDraft): String = listOf(
    escNullable(draft.selected),
    escList(draft.multiSelected),
    esc(draft.text),
    if (draft.hintShown) "1" else "0",
    if (draft.revealed) "1" else "0",
    escList(draft.ordering),
    escNullable(draft.matchSelectedLeft),
    draft.matchPairs.joinToString(RECORD) { esc(it.left) + FIELD + esc(it.right) },
    draft.wordFilled.joinToString(FIELD) { escNullable(it) },
    encodeSubmission(draft.pending),
).joinToString(SECTION)

private fun decodeDraft(draftParts: List<String>): StudyDraft? {
    if (draftParts.size != 10) return null
    return StudyDraft(
        selected = unescNullable(draftParts[0]),
        multiSelected = unescList(draftParts[1]),
        text = unesc(draftParts[2]),
        hintShown = draftParts[3] == "1",
        revealed = draftParts[4] == "1",
        ordering = unescList(draftParts[5]),
        matchSelectedLeft = unescNullable(draftParts[6]),
        matchPairs = if (draftParts[7].isEmpty()) {
            emptyList()
        } else {
            draftParts[7].split(RECORD).map { record ->
                val parts = record.split(FIELD)
                MatchPair(unesc(parts.getOrElse(0) { "" }), unesc(parts.getOrElse(1) { "" }))
            }
        },
        wordFilled = if (draftParts[8].isEmpty()) {
            emptyList()
        } else {
            draftParts[8].split(FIELD).map(::unescNullable)
        },
        pending = decodeSubmission(draftParts[9]),
    )
}

/**
 * Encode [snapshot] compactly (v2, Wave 4 H10). The question list is
 * referenced by count + [questionListHash]; only SRS cards for answered
 * questions are stored. Callers chunk the result with
 * [splitSaveableChunks] before putting it in saved state.
 * [questionHash] lets a caller that already hashed the session's
 * question list (see [StudySnapshotEncoder]) avoid re-hashing it on
 * every save; it must be `questionListHash(snapshot.session.questions)`.
 */
fun encodeStudySnapshot(
    snapshot: StudyUiSnapshot,
    questionHash: Long = questionListHash(snapshot.session.questions),
): String =
    encodeStudySnapshotPrefix(snapshot, questionHash) +
        SECTION + encodeStudyDraft(snapshot.draft)

/**
 * Everything in the encoding except the draft section: header, question
 * reference, committed answers, answered SRS cards, flags. Split out so
 * [StudySnapshotEncoder] can cache it across draft-only edits, which
 * never change any of it.
 */
internal fun encodeStudySnapshotPrefix(
    snapshot: StudyUiSnapshot,
    questionHash: Long,
): String {
    val session = snapshot.session
    val header = listOf(
        CODEC_VERSION_V2,
        esc(snapshot.sessionId),
        session.mode.name,
        session.index.toString(),
        session.phase.name,
        session.combo.toString(),
        session.bestCombo.toString(),
        session.xpEarned.toString(),
        session.seed.toString(),
        session.startedAtMs.toString(),
        session.completedAtMs?.toString() ?: NULL_TOKEN,
        snapshot.streak?.toString() ?: NULL_TOKEN,
        if (snapshot.finishSent) "1" else "0",
        snapshot.questionStartedAtMs.toString(),
        esc(session.sessionId),
        if (session.xpEnabled) "1" else "0",
        session.srsConfig.learningStepMinutes.toString(),
        session.srsConfig.easyBonus.toString(),
        session.srsConfig.intervalModifier.toString(),
        session.srsConfig.maxIntervalDays.toString(),
        session.srsConfig.dailyNewCardCap.toString(),
    ).joinToString(FIELD)
    val questionRef = listOf(
        session.questions.size.toString(),
        questionHash.toString(),
    ).joinToString(FIELD)
    val answers = session.answers.joinToString(RECORD, transform = ::encodeAnswerCompact)
    val answeredIds = session.answers.map { it.questionId }.toSet()
    val cards = session.srsCards.entries
        .filter { (id, _) -> id in answeredIds }
        .joinToString(RECORD) { (id, card) -> encodeCard(id, card) }
    val flags = listOf(
        escList(snapshot.bookmarkedIds.map { it.value }),
        escList(snapshot.suspendedIds.map { it.value }),
        escList(snapshot.unpersistedEventIds),
    ).joinToString(RECORD)
    return listOf(header, questionRef, answers, cards, flags)
        .joinToString(SECTION)
}

/**
 * Decode a snapshot over the coordinator-supplied [questions]. Returns null
 * (caller starts fresh) when the text is absent/corrupt, the mode or seed
 * differ, or the question reference does not match exactly. [initialSrs]
 * supplies cards for unanswered questions (v2 stores only answered ones).
 * [nowMs] restarts the per-question timer so process-death time is not
 * counted. Wave 3 v1 snapshots still decode.
 */
fun decodeStudySnapshot(
    encoded: String?,
    mode: SessionMode,
    questions: List<Question>,
    seed: Int,
    nowMs: Long,
    initialSrs: Map<QuestionId, SrsCard> = emptyMap(),
): StudyUiSnapshot? {
    if (encoded.isNullOrEmpty()) return null
    return if (encoded.startsWith(CODEC_VERSION_V2)) {
        decodeStudySnapshotV2(encoded, mode, questions, seed, nowMs, initialSrs)
    } else {
        decodeStudySnapshotV1(encoded, mode, questions, seed, nowMs)
    }
}

private fun decodeStudySnapshotV2(
    encoded: String,
    mode: SessionMode,
    questions: List<Question>,
    seed: Int,
    nowMs: Long,
    initialSrs: Map<QuestionId, SrsCard>,
): StudyUiSnapshot? {
    // Header/questionRef/answers/cards/flags are the first five sections;
    // the draft itself contains SECTION separators, so split with a limit.
    val sections = encoded.split(SECTION, limit = 6)
    if (sections.size != 6) return null
    val header = sections[0].split(FIELD)
    if ((header.size != 14 && header.size != 21) || header[0] != CODEC_VERSION_V2) return null
    if (header[2] != mode.name) return null
    val savedSeed = header[8].toIntOrNull() ?: return null
    // Caller seed is for fresh sessions only; a restored snapshot keeps
    // its own seed so each new entry can deal a fresh shuffle (H6).
    val questionRef = sections[1].split(FIELD)
    if (questionRef.size != 2) return null
    if (questionRef[0].toIntOrNull() != questions.size) return null
    if (questionRef[1].toLongOrNull() != questionListHash(questions)) return null
    val questionsById = questions.associateBy { it.id }
    val answers = if (sections[2].isEmpty()) {
        emptyList()
    } else {
        sections[2].split(RECORD).map { decodeAnswerCompact(it, questionsById) ?: return null }
    }
    val storedCards = if (sections[3].isEmpty()) {
        emptyMap()
    } else {
        sections[3].split(RECORD).map { decodeCard(it) ?: return null }.toMap()
    }
    val flagParts = sections[4].split(RECORD)
    if (flagParts.size != 3) return null
    val draft = decodeDraft(sections[5].split(SECTION)) ?: return null
    val index = header[3].toIntOrNull() ?: return null
    if (index < 0 || index > questions.size) return null
    val phase = SessionPhase.entries.firstOrNull { it.name == header[4] } ?: return null
    val session = SessionState(
        mode = mode,
        questions = questions,
        index = index,
        phase = phase,
        answers = answers,
        combo = header[5].toIntOrNull() ?: return null,
        bestCombo = header[6].toIntOrNull() ?: return null,
        xpEarned = header[7].toIntOrNull() ?: return null,
        seed = savedSeed,
        srsCards = initialSrs + storedCards,
        startedAtMs = header[9].toLongOrNull() ?: return null,
        completedAtMs = if (header[10] == NULL_TOKEN) null else header[10].toLongOrNull(),
        sessionId = header.getOrNull(14)?.let(::unesc) ?: unesc(header[1]),
        xpEnabled = header.getOrNull(15) != "0",
        srsConfig = if (header.size == 21) {
            io.github.frxdwashere.knowly.core.model.SrsConfig(
                learningStepMinutes = header[16].toDoubleOrNull() ?: return null,
                easyBonus = header[17].toDoubleOrNull() ?: return null,
                intervalModifier = header[18].toDoubleOrNull() ?: return null,
                maxIntervalDays = header[19].toDoubleOrNull() ?: return null,
                dailyNewCardCap = header[20].toIntOrNull() ?: return null,
            )
        } else {
            io.github.frxdwashere.knowly.core.model.SrsConfig.DEFAULT
        },
    )
    return StudyUiSnapshot(
        sessionId = unesc(header[1]),
        session = session,
        draft = draft,
        streak = if (header[11] == NULL_TOKEN) null else header[11].toIntOrNull(),
        finishSent = header[12] == "1",
        questionStartedAtMs = nowMs,
        bookmarkedIds = unescList(flagParts[0]).map(::QuestionId).toSet(),
        suspendedIds = unescList(flagParts[1]).map(::QuestionId).toSet(),
        unpersistedEventIds = unescList(flagParts[2]),
    )
}

private fun decodeStudySnapshotV1(
    encoded: String,
    mode: SessionMode,
    questions: List<Question>,
    seed: Int,
    nowMs: Long,
): StudyUiSnapshot? {
    val sections = encoded.split(SECTION, limit = 5)
    if (sections.size != 5) return null
    val header = sections[0].split(FIELD)
    if (header.size != 14 || header[0] != CODEC_VERSION) return null
    if (header[2] != mode.name) return null
    val savedSeed = header[8].toIntOrNull() ?: return null
    // Caller seed is for fresh sessions only; a restored snapshot keeps
    // its own seed so each new entry can deal a fresh shuffle (H6).
    if (unescList(sections[1]) != questions.map { it.id.value }) return null
    val phase = SessionPhase.entries.firstOrNull { it.name == header[4] } ?: return null
    val answers = if (sections[2].isEmpty()) {
        emptyList()
    } else {
        sections[2].split(RECORD).map { decodeAnswer(it) ?: return null }
    }
    val cards = if (sections[3].isEmpty()) {
        emptyMap()
    } else {
        sections[3].split(RECORD).map { decodeCard(it) ?: return null }.toMap()
    }
    val draft = decodeDraft(sections[4].split(SECTION)) ?: return null
    val index = header[3].toIntOrNull() ?: return null
    if (index < 0 || index > questions.size) return null
    val session = SessionState(
        mode = mode,
        questions = questions,
        index = index,
        phase = phase,
        answers = answers,
        combo = header[5].toIntOrNull() ?: return null,
        bestCombo = header[6].toIntOrNull() ?: return null,
        xpEarned = header[7].toIntOrNull() ?: return null,
        seed = savedSeed,
        srsCards = cards,
        startedAtMs = header[9].toLongOrNull() ?: return null,
        completedAtMs = if (header[10] == NULL_TOKEN) null else header[10].toLongOrNull(),
        sessionId = unesc(header[1]),
    )
    return StudyUiSnapshot(
        sessionId = unesc(header[1]),
        session = session,
        draft = draft,
        streak = if (header[11] == NULL_TOKEN) null else header[11].toIntOrNull(),
        finishSent = header[12] == "1",
        questionStartedAtMs = nowMs,
    )
}
