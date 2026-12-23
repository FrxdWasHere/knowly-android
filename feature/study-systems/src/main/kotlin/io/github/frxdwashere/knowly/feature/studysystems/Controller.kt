package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.AnswerSubmission
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.AppProfile
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Stateful glue the shell binds to: loads the real library, starts
 * sittings from the engines, persists a restore snapshot on every
 * transition, and commits completed sittings exactly once (the
 * commit itself is replay-safe in the data layer; [committed]
 * additionally guards this process). Clock/day keys are injected
 * by the caller so behaviour stays testable and timezone-correct.
 */
class StudySystemsController(
    private val repository: StudySystemsRepository,
    private val profile: AppProfile,
) {
    private val _library = MutableStateFlow<StudyLibrary?>(null)
    val library: StateFlow<StudyLibrary?> = _library.asStateFlow()

    private val _sitting = MutableStateFlow<SittingState?>(null)
    val sitting: StateFlow<SittingState?> = _sitting.asStateFlow()

    private var committedSessionId: String? = null
    private var eventCounter: Long = 0L

    /**
     * Serialises every sitting transition (#104 double-fire): two
     * taps in one tick used to both compute from the same state and
     * race their snapshot saves, so an older snapshot could land
     * last. Transitions now apply one at a time against fresh state.
     */
    private val transitionMutex = Mutex()

    suspend fun load(): StudyLibrary {
        val loaded = repository.loadLibrary(profile)
        _library.value = loaded
        return loaded
    }

    /** Restore an interrupted sitting against the live library, if any. */
    suspend fun restoreSitting(): SittingState? {
        val library = _library.value ?: load()
        val snapshot = repository.store.loadSnapshot(profile) ?: return null
        val restored = decodeSnapshot(snapshot, library.cards) ?: run {
            repository.store.clearSnapshot(profile)
            return null
        }
        _sitting.value = restored
        return restored
    }

    suspend fun startExam(
        blueprint: ExamBlueprint, nowMs: Long,
        timeLimitMs: Long? = null, sessionId: String = newSessionId(),
    ): SittingState {
        val library = _library.value ?: load()
        val queue = assembleExam(library.cards, blueprint)
        return begin(
            sessionId,
            SittingConfig(SittingMode.EXAM, seed = blueprint.seed, timeLimitMs = timeLimitMs),
            queue, nowMs,
        )
    }

    suspend fun startCram(
        order: CramOrder = CramOrder.RANDOM, count: Int = 20,
        deckIds: Set<String> = emptySet(), seed: Int, nowMs: Long,
        sessionId: String = newSessionId(),
    ): SittingState {
        val library = _library.value ?: load()
        val pool = library.cards.filter { deckIds.isEmpty() || it.deckId.value in deckIds }
        return begin(sessionId, SittingConfig(SittingMode.CRAM, seed = seed),
            cramQueue(pool, order, count, seed), nowMs)
    }

    suspend fun startArena(
        count: Int = 20, deckIds: Set<String> = emptySet(),
        seed: Int, nowMs: Long, sessionId: String = newSessionId(),
    ): SittingState {
        val library = _library.value ?: load()
        val pool = library.cards.filter { deckIds.isEmpty() || it.deckId.value in deckIds }
        return begin(sessionId, SittingConfig(SittingMode.ARENA, seed = seed),
            arenaQueue(pool, nowMs, count, seed), nowMs)
    }

    suspend fun startFocus(
        count: Int = 50, seed: Int, nowMs: Long,
        config: SittingConfig = SittingConfig(SittingMode.FOCUS, seed = seed),
        sessionId: String = newSessionId(),
    ): SittingState {
        val library = _library.value ?: load()
        return begin(sessionId, config, focusQueue(library.cards, nowMs, count), nowMs)
    }

    suspend fun startRepair(
        limit: Int = 30, seed: Int, nowMs: Long,
        sessionId: String = newSessionId(),
    ): SittingState {
        val library = _library.value ?: load()
        val queue = repairQueue(library.cards, library.progress, nowMs, limit)
            .map { it.card }
        return begin(sessionId, SittingConfig(SittingMode.REPAIR, seed = seed), queue, nowMs)
    }

    /** Drill an explicit card set (leeches, a concept, a tag, a path node). */
    suspend fun startDrill(
        cards: List<StudyCard>, seed: Int, nowMs: Long,
        sessionId: String = newSessionId(),
    ): SittingState = begin(
        sessionId, SittingConfig(SittingMode.REPAIR, seed = seed),
        cards.filter { !it.suspended }, nowMs,
    )

    private suspend fun begin(
        sessionId: String, config: SittingConfig,
        queue: List<StudyCard>, nowMs: Long,
    ): SittingState = transitionMutex.withLock {
        val state = startSitting(sessionId, config, queue, nowMs)
        committedSessionId = null
        publish(state)
    }

    private suspend fun publish(state: SittingState): SittingState {
        // No-op transitions return the current instance (recordDraft
        // unchanged, flag/skip/goTo guards, tick): publishing them
        // re-encoded and re-saved the whole snapshot for nothing.
        if (state === _sitting.value) return state
        _sitting.value = state
        if (state.isComplete) repository.store.clearSnapshot(profile)
        else repository.store.saveSnapshot(profile, state.encodeSnapshot())
        return state
    }

    private fun nextEventId(): String = "ui:${++eventCounter}:${UUID.randomUUID()}"

    suspend fun draft(submission: AnswerSubmission): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.recordDraft(submission)) }
        }

    suspend fun answer(
        submission: AnswerSubmission, nowMs: Long, timeMs: Long = 0L,
    ): SittingState? = transitionMutex.withLock {
        _sitting.value?.let {
            publish(it.answerCurrent(submission, nowMs, nextEventId(), timeMs))
        }
    }

    suspend fun skip(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.skipCurrent(nowMs, nextEventId())) }
        }

    suspend fun next(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.next(nowMs)) }
        }

    suspend fun flag(): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.toggleFlag()) }
        }

    suspend fun goTo(index: Int, nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.goTo(index, nowMs)) }
        }

    suspend fun tick(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { current ->
                val ticked = current.tick(nowMs)
                if (ticked == current) current else publish(ticked)
            }
        }

    suspend fun submitExam(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.submitExam(nowMs)) }
        }

    suspend fun finishEarly(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.finishEarly(nowMs)) }
        }

    suspend fun resumeBreak(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.resumeFromBreak(nowMs)) }
        }

    /**
     * Commit the completed sitting once in this process (and
     * idempotently in the data layer across processes), then record
     * any newly earned achievements. Returns updated progress.
     */
    suspend fun commitCompleted(
        todayKey: String, yesterdayKey: String, nowMs: Long,
    ): Progress? = transitionMutex.withLock {
        val state = _sitting.value ?: return@withLock null
        if (!state.isComplete || committedSessionId == state.sessionId) {
            return@withLock null
        }
        val progress = repository.commitSitting(
            profile, state, todayKey, yesterdayKey, nowMs,
        )
        committedSessionId = state.sessionId
        val library = load()
        val fresh = newlyUnlocked(progress, library.decks, library.examGrade)
        if (fresh.isNotEmpty()) {
            repository.store.recordAchievementUnlocks(profile, fresh, nowMs)
        }
        progress
    }

    suspend fun toggleBookmarked(card: StudyCard) {
        repository.setBookmarked(profile, card, !card.bookmarked)
        load()
    }

    suspend fun toggleSuspended(card: StudyCard) {
        repository.setSuspended(profile, card, !card.suspended)
        load()
    }

    /** Question Bank rows, native or exam-grade (id-keyed flags). */
    suspend fun toggleBookmarked(entry: QuestionBankEntry) {
        repository.setBookmarked(
            profile, entry.deckId, entry.questionId, !entry.bookmarked,
        )
        load()
    }

    suspend fun toggleSuspended(entry: QuestionBankEntry) {
        repository.setSuspended(
            profile, entry.deckId, entry.questionId, !entry.suspended,
        )
        load()
    }

    companion object {
        fun newSessionId(): String = "ss-" + UUID.randomUUID().toString()
    }
}
