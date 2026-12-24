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

    private val _drill = MutableStateFlow<DrillSittingState?>(null)
    val drill: StateFlow<DrillSittingState?> = _drill.asStateFlow()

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

    /**
     * Restore an interrupted sitting against the live library, if
     * any. A `drill`-prefixed snapshot restores into [drill]
     * instead and returns null here; the shell checks both flows.
     * One sitting at a time: starting either replaces the other.
     */
    suspend fun restoreSitting(): SittingState? {
        val library = _library.value ?: load()
        val snapshot = repository.store.loadSnapshot(profile) ?: return null
        if (isDrillSnapshot(snapshot)) {
            val restoredDrill = decodeDrillSnapshot(
                snapshot,
                library.questionBankEntries(includeSearchHaystack = false),
            )
            if (restoredDrill == null) {
                repository.store.clearSnapshot(profile)
            } else {
                _drill.value = restoredDrill
            }
            return null
        }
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
    ): DrillSittingState {
        val library = _library.value ?: load()
        // Assembly spans the whole pool and the sitting grades the
        // whole assembled paper, native + exam-grade alike.
        val queue = poolAssembleExam(library.poolEntries(), blueprint)
        return startModeEntries(
            SittingMode.EXAM, queue, blueprint.seed, nowMs,
            timeLimitMs = timeLimitMs, sessionId = sessionId,
        )
    }

    /**
     * Whole-pool entries for queue selection (haystack-free: queues
     * never search), optionally scoped to [deckIds]. Exam assembly
     * and Cram / Arena / Focus / Repair select over native +
     * preserved exam-grade questions, matching hub counts and
     * their preview screens, and every mode sitting grades the
     * whole selected queue.
     */
    private fun StudyLibrary.poolEntries(
        deckIds: Set<String> = emptySet(),
    ): List<QuestionBankEntry> =
        questionBankEntries(includeSearchHaystack = false)
            .filter { deckIds.isEmpty() || it.deckId.value in deckIds }

    suspend fun startCram(
        order: CramOrder = CramOrder.RANDOM, count: Int = 20,
        deckIds: Set<String> = emptySet(), seed: Int, nowMs: Long,
        sessionId: String = newSessionId(),
    ): DrillSittingState {
        val library = _library.value ?: load()
        val queue = poolCramQueue(
            library.poolEntries(deckIds), order, count, seed,
        )
        return startModeEntries(
            SittingMode.CRAM, queue, seed, nowMs,
            sessionId = sessionId,
        )
    }

    suspend fun startArena(
        count: Int = 20, deckIds: Set<String> = emptySet(),
        seed: Int, nowMs: Long, sessionId: String = newSessionId(),
    ): DrillSittingState {
        val library = _library.value ?: load()
        val queue = poolArenaQueue(
            library.poolEntries(deckIds), nowMs, count, seed,
        )
        return startModeEntries(
            SittingMode.ARENA, queue, seed, nowMs,
            sessionId = sessionId,
        )
    }

    suspend fun startFocus(
        count: Int = 50, seed: Int, nowMs: Long,
        config: SittingConfig = SittingConfig(SittingMode.FOCUS, seed = seed),
        sessionId: String = newSessionId(),
    ): DrillSittingState {
        val library = _library.value ?: load()
        val queue = poolFocusQueue(library.poolEntries(), nowMs, count)
        return startModeEntries(
            SittingMode.FOCUS, queue, seed, nowMs,
            config = config, sessionId = sessionId,
        )
    }

    /** Repair drill over the whole pool, ranked together. */
    suspend fun startRepair(
        limit: Int = 30, seed: Int, nowMs: Long,
        sessionId: String = newSessionId(),
    ): DrillSittingState {
        val library = _library.value ?: load()
        val queue = poolRepairQueue(
            library.poolEntries(), library.progress, nowMs, limit,
        ).map { it.entry }
        return startDrillEntries(queue, seed, nowMs, sessionId)
    }

    /**
     * Start Exam / Cram / Arena / Focus from the explicit
     * whole-pool queue its preview screen selected and showed, so
     * the sitting is exactly the queue the learner saw (no
     * recompute against a moved clock or seed), exam-grade
     * questions included.
     */
    suspend fun startModeEntries(
        mode: SittingMode, entries: List<QuestionBankEntry>,
        seed: Int, nowMs: Long,
        timeLimitMs: Long? = null,
        config: SittingConfig? = null,
        sessionId: String = newSessionId(),
    ): DrillSittingState {
        require(
            mode == SittingMode.EXAM || mode == SittingMode.CRAM ||
                mode == SittingMode.ARENA || mode == SittingMode.FOCUS,
        ) { "startModeEntries is for Exam/Cram/Arena/Focus, not $mode" }
        return transitionMutex.withLock {
            val state = startDrillSitting(
                sessionId, seed, entries, nowMs, mode = mode,
                timeLimitMs = timeLimitMs, config = config,
            )
            committedSessionId = null
            _sitting.value = null
            publishDrill(state)
        }
    }

    /** Drill an explicit native card set (legacy callers/tests). */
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
        _drill.value = null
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
            _drill.value?.let { current ->
                val ticked = current.tickDrill(nowMs)
                if (ticked != current) publishDrill(ticked)
            }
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

    suspend fun skipFocusPhase(nowMs: Long): SittingState? =
        transitionMutex.withLock {
            _sitting.value?.let { publish(it.skipFocusPhase(nowMs)) }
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

    /**
     * Start a heterogeneous drill over whole-pool [entries]
     * (Repair queue, leeches, a concept, a tag, a path node):
     * native and exam-grade questions grade in one sitting.
     * Suspended entries are dropped by the engine.
     */
    suspend fun startDrillEntries(
        entries: List<QuestionBankEntry>, seed: Int, nowMs: Long,
        sessionId: String = newSessionId(),
    ): DrillSittingState = transitionMutex.withLock {
        val state = startDrillSitting(sessionId, seed, entries, nowMs)
        committedSessionId = null
        _sitting.value = null
        publishDrill(state)
    }

    private suspend fun publishDrill(
        state: DrillSittingState,
    ): DrillSittingState {
        if (state === _drill.value) return state
        _drill.value = state
        if (state.isComplete) repository.store.clearSnapshot(profile)
        else repository.store.saveSnapshot(
            profile, state.encodeDrillSnapshot(),
        )
        return state
    }

    suspend fun answerDrill(
        submission: DrillSubmission, nowMs: Long,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let {
            publishDrill(it.answerDrill(submission, nowMs, nextEventId()))
        }
    }

    suspend fun skipDrill(nowMs: Long): DrillSittingState? =
        answerDrill(DrillSubmission.Skipped, nowMs)

    suspend fun draftDrill(
        submission: DrillSubmission,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let { publishDrill(it.recordDrillDraft(submission)) }
    }

    suspend fun flagDrill(): DrillSittingState? =
        transitionMutex.withLock {
            _drill.value?.let { publishDrill(it.toggleDrillFlag()) }
        }

    suspend fun goToDrill(
        index: Int, nowMs: Long,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let { publishDrill(it.goToDrill(index, nowMs)) }
    }

    suspend fun submitDrillExam(
        nowMs: Long,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let { publishDrill(it.submitDrillExam(nowMs)) }
    }

    suspend fun resumeDrillBreak(
        nowMs: Long,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let {
            publishDrill(it.resumeDrillFromBreak(nowMs))
        }
    }

    suspend fun skipDrillFocusPhase(
        nowMs: Long,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let {
            publishDrill(it.skipDrillFocusPhase(nowMs))
        }
    }

    suspend fun selfMarkDrill(
        markFraction: Double, nowMs: Long,
    ): DrillSittingState? = transitionMutex.withLock {
        _drill.value?.let {
            publishDrill(it.selfMarkDrill(markFraction, nowMs, nextEventId()))
        }
    }

    suspend fun nextDrill(nowMs: Long): DrillSittingState? =
        transitionMutex.withLock {
            _drill.value?.let { publishDrill(it.nextDrill(nowMs)) }
        }

    suspend fun finishDrillEarly(nowMs: Long): DrillSittingState? =
        transitionMutex.withLock {
            _drill.value?.let { publishDrill(it.finishDrillEarly(nowMs)) }
        }

    /** Commit the completed drill once, like [commitCompleted]. */
    suspend fun commitCompletedDrill(
        todayKey: String, yesterdayKey: String, nowMs: Long,
    ): Progress? = transitionMutex.withLock {
        val state = _drill.value ?: return@withLock null
        if (!state.isComplete || committedSessionId == state.sessionId) {
            return@withLock null
        }
        val progress = repository.commitDrillSitting(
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
