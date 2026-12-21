package io.github.frxdwashere.knowly.feature.home.study

import io.github.frxdwashere.knowly.core.model.Question

/**
 * Save-path performance for the study session snapshot (evening perf
 * slice, audit: snapshot encode/hash on every recomposition/keystroke).
 *
 * Before this file, every draft change — each typed character, tap,
 * ordering move — synchronously re-encoded the whole snapshot on the
 * main thread in [StudySessionViewModel.apply]: the FNV hash over every
 * question id, every committed answer, every answered SRS card, the
 * bookmark/suspend/unpersisted flags, then chunking into
 * SavedStateHandle. [StudySessionScreen] additionally re-hashed the
 * question list on every recomposition just to build the ViewModel key.
 * Encode cost therefore grew with session length and was paid per
 * keystroke, exactly when the learner is typing.
 *
 * The fix splits durability by what a change means:
 *  - Committed answers, the review pending submission, persist
 *    ack/failure, advance, finish, and bookmark/suspend changes are
 *    written synchronously, before anything else happens, so process
 *    death can never lose an answer (unchanged from before).
 *  - Draft-only changes (typing, selection, ordering, matching,
 *    word-bank, hint/reveal) are coalesced by [SnapshotSaveCoalescer]:
 *    one encode after a short quiet period, with a hard max delay so
 *    continuous typing still flushes regularly. The screen also
 *    flushes on ON_PAUSE, which precedes saved-state capture on every
 *    API level, so backgrounding/process death after backgrounding
 *    still restores the latest draft exactly. The only loss window is
 *    an abrupt foreground kill inside the debounce interval, and even
 *    then only uncommitted draft edits from that interval are lost —
 *    never a committed or pending answer.
 *  - [StudySnapshotEncoder] caches the draft-independent prefix of the
 *    encoding (header, question reference, answers, cards, flags), so
 *    a draft-only flush encodes only the draft section, and
 *    [QuestionListHashCache] makes the screen's ViewModel key O(1)
 *    after the first composition for a given list instance.
 *
 * All three helpers assume snapshots and question lists are treated as
 * immutable once handed over, which is how the ViewModel and screen
 * already use them (every change is a `copy`, never an in-place edit).
 */

/**
 * Identity-keyed cache for [questionListHash]. The screen recomposes on
 * every snapshot change; hashing every question id each time is O(deck)
 * for a value that only changes when a different list instance arrives.
 * Identity (not `equals`) is the key on purpose: `List.equals` would
 * walk every [Question] data class on every recomposition, which is
 * more expensive than the hash it would save.
 */
class QuestionListHashCache {
    private var cachedQuestions: List<Question>? = null
    private var cachedHash: Long = 0L

    /** Number of times the hash was actually computed (test/diagnostic). */
    internal var computations: Int = 0
        private set

    fun hashFor(questions: List<Question>): Long {
        if (questions === cachedQuestions) return cachedHash
        val hash = questionListHash(questions)
        cachedQuestions = questions
        cachedHash = hash
        computations++
        return hash
    }
}

/**
 * Pure debounce-with-max-delay schedule for draft-only snapshot saves.
 * Time is passed in so the policy is unit-testable without coroutines
 * or a clock. Not thread-safe: the ViewModel drives it from the main
 * dispatcher only.
 */
class SnapshotSaveCoalescer(
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val maxDelayMs: Long = DEFAULT_MAX_DELAY_MS,
) {
    private var firstPendingAtMs: Long? = null
    private var lastChangeAtMs: Long = 0L

    val hasPending: Boolean get() = firstPendingAtMs != null

    /**
     * Record a draft change at [nowMs]; returns how long from [nowMs]
     * until the coalesced save is due. A burst keeps pushing the due
     * time out by [debounceMs] from the latest change, but never past
     * [maxDelayMs] from the first change in the burst, so a learner
     * typing continuously still gets a flush (and a bounded loss
     * window) instead of an ever-receding one.
     */
    fun onChange(nowMs: Long): Long {
        if (firstPendingAtMs == null) firstPendingAtMs = nowMs
        lastChangeAtMs = nowMs
        return (dueAtMs() - nowMs).coerceAtLeast(0L)
    }

    /**
     * If a save is pending and due at [nowMs], consume it and return
     * true. Consuming is one-shot: a second call without an intervening
     * [onChange] returns false, so a stale timer can never rewrite.
     */
    fun consumeIfDue(nowMs: Long): Boolean {
        if (!hasPending || nowMs < dueAtMs()) return false
        clear()
        return true
    }

    /** Milliseconds from [nowMs] until the pending save is due (0 if none). */
    fun remainingMs(nowMs: Long): Long =
        if (hasPending) (dueAtMs() - nowMs).coerceAtLeast(0L) else 0L

    /** Drop any pending save (an immediate save superseded it). */
    fun clear() {
        firstPendingAtMs = null
    }

    private fun dueAtMs(): Long {
        val first = firstPendingAtMs ?: return Long.MAX_VALUE
        return minOf(lastChangeAtMs + debounceMs, first + maxDelayMs)
    }

    companion object {
        /** Quiet period after the last draft change before saving. */
        const val DEFAULT_DEBOUNCE_MS: Long = 350L

        /** Hard cap from the first change of a burst to its save. */
        const val DEFAULT_MAX_DELAY_MS: Long = 2_000L
    }
}

/**
 * Snapshot encoder with a cached draft-independent prefix.
 *
 * The encoding is `prefix|draft` where the prefix (header, question
 * reference incl. the question-list hash, committed answers, answered
 * SRS cards, flags) only changes when the session/flags/streak change —
 * never on a draft edit, because draft edits `copy` the snapshot and
 * keep the very same session and flag-collection instances. Cache hits
 * are therefore decided by identity for the collections/session plus
 * equality for the few header scalars, and a draft-only flush costs
 * O(draft) instead of O(answers + cards + questions).
 *
 * [questions] is the session's question list; its hash is computed once
 * here. If a snapshot over a different list instance ever arrives, the
 * encoder falls back to the plain full encode rather than risk writing
 * a wrong question reference.
 */
class StudySnapshotEncoder(private val questions: List<Question>) {

    private val questionHash: Long = questionListHash(questions)

    private var cachedPrefix: String? = null
    private var cachedSession: Any? = null
    private var cachedSessionId: String? = null
    private var cachedStreak: Int? = null
    private var cachedFinishSent: Boolean = false
    private var cachedQuestionStartedAtMs: Long = 0L
    private var cachedBookmarkedIds: Any? = null
    private var cachedSuspendedIds: Any? = null
    private var cachedUnpersistedEventIds: Any? = null

    /** Number of times the prefix was actually encoded (test/diagnostic). */
    internal var prefixEncodes: Int = 0
        private set

    fun encode(snapshot: StudyUiSnapshot): String {
        if (snapshot.session.questions !== questions) {
            return encodeStudySnapshot(snapshot)
        }
        val prefix = cachedPrefix?.takeIf { prefixStillValidFor(snapshot) }
            ?: encodeStudySnapshotPrefix(snapshot, questionHash).also { encoded ->
                cachedPrefix = encoded
                cachedSession = snapshot.session
                cachedSessionId = snapshot.sessionId
                cachedStreak = snapshot.streak
                cachedFinishSent = snapshot.finishSent
                cachedQuestionStartedAtMs = snapshot.questionStartedAtMs
                cachedBookmarkedIds = snapshot.bookmarkedIds
                cachedSuspendedIds = snapshot.suspendedIds
                cachedUnpersistedEventIds = snapshot.unpersistedEventIds
                prefixEncodes++
            }
        return prefix + SECTION_SEPARATOR + encodeStudyDraft(snapshot.draft)
    }

    private fun prefixStillValidFor(snapshot: StudyUiSnapshot): Boolean =
        snapshot.session === cachedSession &&
            snapshot.sessionId == cachedSessionId &&
            snapshot.streak == cachedStreak &&
            snapshot.finishSent == cachedFinishSent &&
            snapshot.questionStartedAtMs == cachedQuestionStartedAtMs &&
            snapshot.bookmarkedIds === cachedBookmarkedIds &&
            snapshot.suspendedIds === cachedSuspendedIds &&
            snapshot.unpersistedEventIds === cachedUnpersistedEventIds
}
