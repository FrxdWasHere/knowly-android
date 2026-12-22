package io.github.frxdwashere.knowly.feature.home.study

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionEvent
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.reduceSession
import io.github.frxdwashere.knowly.core.domain.startSession
import io.github.frxdwashere.knowly.core.domain.summary
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Study session state holder (Wave 4 H10/H12).
 *
 * A ViewModel (activity-scoped, keyed by session identity in the screen)
 * so rotation and navigating away/back neither cancel in-flight commits
 * nor lose the session. The compact snapshot is mirrored in bounded
 * chunks into [SavedStateHandle] for process death; answers whose
 * persist had not landed are restored as unpersisted and retried
 * automatically, then manually from the banner if they fail again.
 * The session does not advance past a failed persist: Next is gated on
 * [PersistQueue.hasFailure] by the screen, and the answer stays in the
 * snapshot until the repository acks its stable event id.
 *
 * Save durability is split by change kind (see StudySnapshotSave.kt):
 * anything that commits, pendings, acks/fails, advances, finishes, or
 * flags an answer is encoded into [SavedStateHandle] synchronously, so
 * process death cannot lose it. Draft-only edits are coalesced
 * (debounced with a max delay, flushed by the screen on ON_PAUSE
 * before saved-state capture), so typing no longer re-encodes every
 * committed answer and card on every keystroke.
 */
class StudySessionViewModel(
    private val savedStateHandle: SavedStateHandle,
    private val repository: KnowlyRepository,
    private val profile: AppProfile,
    private val deckId: String?,
    private val questionDeckIds: Map<QuestionId, String>,
    private val mode: SessionMode,
    private val questions: List<Question>,
    initialSrs: Map<QuestionId, SrsCard>,
    private val seed: Int,
    initialBookmarks: Set<QuestionId> = emptySet(),
    initialSuspended: Set<QuestionId> = emptySet(),
    mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : ViewModel() {

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    /** Prefix-caching encoder; question hash computed once, not per save. */
    private val snapshotEncoder = StudySnapshotEncoder(questions)

    /** Debounce schedule for draft-only saves; main-dispatcher only. */
    private val saveCoalescer = SnapshotSaveCoalescer()
    private var pendingSaveJob: Job? = null

    /** Last encoding written to saved state, to skip identical rewrites. */
    private var lastWrittenEncoded: String? = null

    var snapshot by mutableStateOf<StudyUiSnapshot>(freshSnapshot(initialBookmarks, initialSuspended))
        private set
    var persistQueue by mutableStateOf(PersistQueue())
        private set
    var finishFailed by mutableStateOf(false)
        private set
    var flagFailed by mutableStateOf(false)
        private set
    /** Amend ("I was actually right") persist failed; retryable. */
    var amendFailed by mutableStateOf(false)
        private set
    private var pendingAmendEventId: String? = null
    private var finishInFlight = false
    private var cleared = false

    init {
        val restored = decodeStudySnapshot(
            encoded = joinSaveableChunks(
                savedStateHandle.get<ArrayList<String>>(KEY_SNAPSHOT_CHUNKS),
            ),
            mode = mode,
            questions = questions,
            seed = seed,
            nowMs = System.currentTimeMillis(),
            initialSrs = initialSrs,
        )
        if (restored != null) {
            snapshot = restored
            if (restored.unpersistedEventIds.isNotEmpty()) {
                persistQueue = PersistQueue(
                    pendingEventIds = restored.unpersistedEventIds,
                    failedEventIds = restored.unpersistedEventIds.toSet(),
                )
                retryPersist()
            }
        }
    }

    private fun freshSnapshot(
        bookmarks: Set<QuestionId>,
        suspended: Set<QuestionId>,
    ): StudyUiSnapshot {
        val now = System.currentTimeMillis()
        val sessionId = "study-$now-$seed"
        val session = startSession(
            mode = mode,
            questions = questions,
            seed = seed,
            srsCards = emptyMap(),
            nowMs = now,
            sessionId = sessionId,
        )
        return StudyUiSnapshot(
            sessionId = sessionId,
            session = session,
            draft = session.currentPresentation()?.let(::draftFor) ?: StudyDraft(),
            questionStartedAtMs = now,
            bookmarkedIds = bookmarks,
            suspendedIds = suspended,
        )
    }

    /** Start over with the caller-supplied initial SRS (fresh sessions). */
    fun seedInitialSrs(initialSrs: Map<QuestionId, SrsCard>) {
        if (snapshot.session.answers.isEmpty() && !cleared) {
            val now = System.currentTimeMillis()
            val session = startSession(
                mode = mode,
                questions = questions,
                seed = seed,
                srsCards = initialSrs,
                nowMs = now,
                sessionId = snapshot.sessionId,
            )
            // Keep the original session id/draft if this is the same fresh
            // session; only the SRS cards were missing at construction.
            if (snapshot.session.srsCards.isEmpty() && initialSrs.isNotEmpty()) {
                apply(
                    snapshot.copy(
                        session = session.copy(
                            index = snapshot.session.index,
                            phase = snapshot.session.phase,
                            startedAtMs = snapshot.session.startedAtMs,
                        ),
                    ),
                )
            }
        }
    }

    /**
     * Apply a new snapshot. With [immediate] (the default, and every
     * caller except draft edits) the snapshot is encoded into saved
     * state synchronously, superseding any coalesced draft save, so a
     * committed/pending answer is process-death-safe before this
     * returns. Draft-only changes pass `immediate = false` and are
     * coalesced instead; see [flushPendingSnapshotSave].
     */
    private fun apply(newSnapshot: StudyUiSnapshot, immediate: Boolean = true) {
        snapshot = newSnapshot
        if (immediate) {
            cancelPendingSave()
            writeSnapshot(newSnapshot)
        } else {
            scheduleCoalescedSave()
        }
    }

    private fun writeSnapshot(snapshotToWrite: StudyUiSnapshot) {
        val encoded = snapshotEncoder.encode(snapshotToWrite)
        if (encoded == lastWrittenEncoded) return
        lastWrittenEncoded = encoded
        if (encoded.length <= MAX_SNAPSHOT_CHARS) {
            savedStateHandle[KEY_SNAPSHOT_CHUNKS] =
                ArrayList(splitSaveableChunks(encoded))
        } else {
            // Extremely long session: keep state in the ViewModel only
            // rather than risking the saved-state transaction (H10).
            savedStateHandle.remove<ArrayList<String>>(KEY_SNAPSHOT_CHUNKS)
        }
    }

    private fun scheduleCoalescedSave() {
        val delayMs = saveCoalescer.onChange(System.currentTimeMillis())
        pendingSaveJob?.cancel()
        pendingSaveJob = scope.launch {
            var waitMs = delayMs
            while (true) {
                delay(waitMs)
                if (saveCoalescer.consumeIfDue(System.currentTimeMillis())) {
                    writeSnapshot(snapshot)
                    break
                }
                // Timer fired but the wall clock says not due yet
                // (clock adjustment): wait out the remainder instead
                // of dropping the pending save.
                if (!saveCoalescer.hasPending) break
                waitMs = saveCoalescer.remainingMs(System.currentTimeMillis())
            }
        }
    }

    private fun cancelPendingSave() {
        pendingSaveJob?.cancel()
        pendingSaveJob = null
        saveCoalescer.clear()
    }

    /**
     * Write any coalesced draft save now. The screen calls this on
     * ON_PAUSE (which precedes saved-state capture on every API level)
     * and when it leaves composition, so the draft restored after
     * background process death is the latest one, not the last
     * debounce tick. No-op when nothing is pending.
     */
    fun flushPendingSnapshotSave() {
        if (!saveCoalescer.hasPending) return
        cancelPendingSave()
        writeSnapshot(snapshot)
    }

    fun onDraftChange(draft: StudyDraft) {
        // No-op transitions (e.g. matching right-first, re-tapping the
        // selected option) must not recompose or schedule a save.
        if (draft == snapshot.draft) return
        apply(snapshot.copy(draft = draft), immediate = false)
    }

    /** Answer-first entry point; review (non-flashcard) waits for self-grade. */
    fun submit(submission: AnswerSubmission) {
        val question = snapshot.session.currentQuestion ?: return
        if (mode == SessionMode.REVIEW && question.type != QuestionType.FLASHCARD) {
            apply(snapshot.copy(draft = snapshot.draft.copy(pending = submission)))
        } else {
            commit(submission, selfGrade = null)
        }
    }

    fun skip() = commit(AnswerSubmission.Skipped, selfGrade = null)

    fun gradeRow(grade: SrsGrade) {
        val question = snapshot.session.currentQuestion ?: return
        if (question.type == QuestionType.FLASHCARD) {
            commit(
                AnswerSubmission.SelfGrade(remembered = grade != SrsGrade.AGAIN),
                selfGrade = grade,
            )
        } else {
            val pending = snapshot.draft.pending ?: return
            commit(pending, selfGrade = grade)
        }
    }

    private fun commit(submission: AnswerSubmission, selfGrade: SrsGrade?) {
        val question = snapshot.session.currentQuestion ?: return
        val now = System.currentTimeMillis()
        val eventId = studyEventId(snapshot.sessionId, snapshot.session.index, question.id)
        val timeMs = (now - snapshot.questionStartedAtMs).coerceAtLeast(0L)
        val event = if (submission is AnswerSubmission.Skipped) {
            SessionEvent.Skip(eventId = eventId, timeMs = timeMs)
        } else {
            SessionEvent.Answer(
                eventId = eventId,
                submission = submission,
                timeMs = timeMs,
                hintUsed = snapshot.draft.hintShown,
                selfGrade = selfGrade,
            )
        }
        val newSession = reduceSession(snapshot.session, event, now)
        if (newSession == snapshot.session) return
        val committed = newSession.answers.lastOrNull { it.eventId == eventId } ?: return
        val resolvedDeckId = questionDeckIds[question.id] ?: deckId
        persistQueue = persistQueue.enqueue(eventId)
        apply(
            snapshot.copy(
                session = newSession,
                draft = snapshot.draft.copy(pending = null),
                unpersistedEventIds = persistQueue.pendingEventIds,
            ),
        )
        if (resolvedDeckId == null) {
            // No deck to persist against (coordinator contract violation):
            // keep the answer visible as unpersisted instead of dropping it.
            persistQueue = persistQueue.fail(eventId)
            return
        }
        persistAnswer(committed, resolvedDeckId, newSession.srsCards[question.id], now)
    }

    private fun persistAnswer(
        answer: CommittedAnswer,
        resolvedDeckId: String,
        updatedSrs: SrsCard?,
        nowMs: Long,
    ) {
        scope.launch {
            try {
                val (todayKey, yesterdayKey) = studyDayKeys(LocalDate.now())
                val progress = repository.commitAnswer(
                    profile = profile,
                    deckId = resolvedDeckId,
                    answer = answer,
                    updatedSrs = updatedSrs,
                    nowMs = nowMs,
                    todayKey = todayKey,
                    yesterdayKey = yesterdayKey,
                )
                persistQueue = persistQueue.ack(answer.eventId)
                apply(
                    snapshot.copy(
                        streak = progress.streak,
                        unpersistedEventIds = persistQueue.pendingEventIds,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                persistQueue = persistQueue.fail(answer.eventId)
                apply(snapshot.copy(unpersistedEventIds = persistQueue.pendingEventIds))
            }
        }
    }

    /** Retry every unpersisted answer under its stable, idempotent event id. */
    fun retryPersist() {
        if (amendFailed) {
            val eventId = pendingAmendEventId
            val answer = eventId?.let { id ->
                snapshot.session.answers.firstOrNull { it.eventId == id }
            }
            val resolvedDeckId = answer?.let {
                questionDeckIds[it.questionId] ?: deckId
            }
            val card = answer?.let { snapshot.session.srsCards[it.questionId] }
            if (answer != null && resolvedDeckId != null && card != null) {
                persistAmend(answer, resolvedDeckId, card)
                return
            }
        }
        if (!persistQueue.hasUnpersisted) return
        persistQueue = persistQueue.beginRetry()
        val now = System.currentTimeMillis()
        for (eventId in persistQueue.pendingEventIds) {
            val answer = snapshot.session.answers.firstOrNull { it.eventId == eventId }
            val resolvedDeckId = answer?.let {
                questionDeckIds[it.questionId] ?: deckId
            }
            if (answer == null || resolvedDeckId == null) {
                persistQueue = persistQueue.fail(eventId)
            } else {
                persistAnswer(
                    answer,
                    resolvedDeckId,
                    snapshot.session.srsCards[answer.questionId],
                    now,
                )
            }
        }
    }

    /**
     * "I was actually right" (web Feature 125): amend the just-committed
     * miss in place. Refused while the original commit is still
     * unpersisted (the repository amend needs the stored miss; the
     * learner can tap again once it lands) and in demo (read-only).
     */
    fun amendLast() {
        val last = snapshot.session.answers.lastOrNull() ?: return
        if (last.eventId in persistQueue.pendingEventIds) return
        val now = System.currentTimeMillis()
        val newSession = reduceSession(
            snapshot.session, SessionEvent.AmendLast(), now,
        )
        if (newSession == snapshot.session) return
        val amended = newSession.answers.lastOrNull() ?: return
        val resolvedDeckId = questionDeckIds[amended.questionId] ?: deckId
        val card = newSession.srsCards[amended.questionId]
        apply(snapshot.copy(session = newSession))
        if (resolvedDeckId == null || card == null) {
            amendFailed = true
            pendingAmendEventId = amended.eventId
            return
        }
        persistAmend(amended, resolvedDeckId, card)
    }

    private fun persistAmend(
        amended: CommittedAnswer,
        resolvedDeckId: String,
        card: SrsCard,
    ) {
        pendingAmendEventId = amended.eventId
        scope.launch {
            try {
                val progress = repository.amendAnswer(
                    profile = profile,
                    deckId = resolvedDeckId,
                    amended = amended,
                    updatedSrs = card,
                    nowMs = System.currentTimeMillis(),
                )
                if (progress == null) {
                    amendFailed = true
                } else {
                    amendFailed = false
                    pendingAmendEventId = null
                    apply(snapshot.copy(streak = progress.streak))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                amendFailed = true
            }
        }
    }

    /** Advance only when no persist has failed; the answer is never lost. */
    fun next(): Boolean {
        if (persistQueue.hasFailure || amendFailed) return false
        val now = System.currentTimeMillis()
        val newSession = reduceSession(snapshot.session, SessionEvent.Next, now)
        if (newSession == snapshot.session) return false
        apply(
            snapshot.copy(
                session = newSession,
                draft = newSession.currentPresentation()?.let(::draftFor) ?: StudyDraft(),
                questionStartedAtMs = now,
            ),
        )
        return true
    }

    /**
     * finishSession exactly once per completed session; failure is
     * retryable from the summary instead of being silently dropped (H10).
     */
    fun finishIfComplete() {
        if (questions.isEmpty() || !snapshot.session.isComplete) return
        if (snapshot.finishSent || finishInFlight) return
        finishInFlight = true
        finishFailed = false
        scope.launch {
            try {
                repository.finishSession(
                    profile = profile,
                    sessionId = snapshot.sessionId,
                    mode = mode,
                    deckId = deckId,
                    summary = snapshot.session.summary(),
                    startedAtMs = snapshot.session.startedAtMs,
                    endedAtMs = snapshot.session.completedAtMs
                        ?: System.currentTimeMillis(),
                )
                finishInFlight = false
                apply(snapshot.copy(finishSent = true))
            } catch (e: CancellationException) {
                finishInFlight = false
                throw e
            } catch (e: Exception) {
                finishInFlight = false
                finishFailed = true
            }
        }
    }

    fun toggleBookmarked(questionId: QuestionId) {
        val nowBookmarked = questionId !in snapshot.bookmarkedIds
        val resolvedDeckId = questionDeckIds[questionId] ?: deckId
        if (resolvedDeckId == null) {
            flagFailed = true
            return
        }
        flagFailed = false
        apply(
            snapshot.copy(
                bookmarkedIds = if (nowBookmarked) {
                    snapshot.bookmarkedIds + questionId
                } else {
                    snapshot.bookmarkedIds - questionId
                },
            ),
        )
        scope.launch {
            try {
                repository.setBookmarked(profile, resolvedDeckId, questionId, nowBookmarked)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                flagFailed = true
                apply(
                    snapshot.copy(
                        bookmarkedIds = if (nowBookmarked) {
                            snapshot.bookmarkedIds - questionId
                        } else {
                            snapshot.bookmarkedIds + questionId
                        },
                    ),
                )
            }
        }
    }

    fun toggleSuspended(questionId: QuestionId) {
        val nowSuspended = questionId !in snapshot.suspendedIds
        val resolvedDeckId = questionDeckIds[questionId] ?: deckId
        if (resolvedDeckId == null) {
            flagFailed = true
            return
        }
        flagFailed = false
        apply(
            snapshot.copy(
                suspendedIds = if (nowSuspended) {
                    snapshot.suspendedIds + questionId
                } else {
                    snapshot.suspendedIds - questionId
                },
            ),
        )
        scope.launch {
            try {
                repository.setSuspended(profile, resolvedDeckId, questionId, nowSuspended)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                flagFailed = true
                apply(
                    snapshot.copy(
                        suspendedIds = if (nowSuspended) {
                            snapshot.suspendedIds - questionId
                        } else {
                            snapshot.suspendedIds + questionId
                        },
                    ),
                )
            }
        }
    }

    /** Leaving needs confirmation only when progress would be abandoned. */
    val leaveNeedsConfirmation: Boolean
        get() = persistQueue.hasFailure || finishFailed ||
            (!snapshot.session.isComplete && snapshot.session.answers.isNotEmpty())

    /**
     * Clear after Done/back from a finished session so re-entering the
     * same deck starts a genuinely new session instead of the old summary.
     */
    fun clearFinishedSession(
        bookmarks: Set<QuestionId> = emptySet(),
        suspended: Set<QuestionId> = emptySet(),
    ) {
        cleared = true
        persistQueue = PersistQueue()
        finishFailed = false
        // A coalesced draft save must not resurrect the finished
        // session after this clear, and the next session's first save
        // must not be skipped as "identical" to the cleared one.
        cancelPendingSave()
        lastWrittenEncoded = null
        savedStateHandle.remove<ArrayList<String>>(KEY_SNAPSHOT_CHUNKS)
        snapshot = freshSnapshot(bookmarks, suspended)
    }

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }

    companion object {
        private const val KEY_SNAPSHOT_CHUNKS = "studySnapshotChunks"

        /** ~512k chars of compact snapshot; beyond this, VM-only state. */
        private const val MAX_SNAPSHOT_CHARS = 512_000
    }
}
