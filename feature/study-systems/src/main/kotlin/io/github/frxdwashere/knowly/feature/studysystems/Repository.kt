package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.schedule
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import kotlinx.coroutines.flow.first

/**
 * Persistence boundary for study systems.
 *
 * What the existing data layer already provides is used for real:
 * decks/progress reads, idempotent `commitAnswer` (SRS + history +
 * progress projection in one transaction, replay-safe by eventId),
 * `finishSession`, bookmark/suspend. What it does NOT provide yet —
 * sitting snapshots, exam attempt history, persisted learning
 * paths, achievement unlock timestamps, focus history — goes
 * through [StudySystemsStore]. The only implementation in this
 * module is in-memory (tests / preview); it is NOT shipped
 * persistence and must not be presented as such. INTEGRATION.md
 * carries the exact Room spec for the data owner.
 */
data class StudyLibrary(
    val decks: List<Deck>,
    val progress: Progress,
    /**
     * Preserved exam-grade deck questions (identity plus parsed
     * content when loaded; state joins by question id — see
     * [ExamGradeCardRef]). Stats and achievements must receive
     * these or their counts are native-only while the library
     * summaries include the pool; the Question Bank browses and
     * searches the parsed content.
     */
    val examGrade: List<ExamGradeCardRef> = emptyList(),
) {
    /**
     * Native cards, derived once per library instance. This was a
     * getter: every access re-joined every deck question with its
     * SRS/flag state, and the shell + controller read it several
     * times per surface (drill filters, path repair, snapshot
     * decode). Decks are immutable, so the join cannot go stale
     * inside one instance; a reload mints a new [StudyLibrary].
     */
    val cards: List<StudyCard> by lazy { decks.toStudyCards() }
}

data class ExamAttemptRecord(
    val sessionId: String,
    val deckIds: List<String>,
    val total: Int,
    val correct: Int,
    val accuracyPercent: Double,
    val passed: Boolean,
    val durationMs: Long,
    val finishedAtMs: Long,
)

interface StudySystemsStore {
    suspend fun saveSnapshot(profile: AppProfile, snapshot: String)
    suspend fun loadSnapshot(profile: AppProfile): String?
    suspend fun clearSnapshot(profile: AppProfile)
    suspend fun recordExamAttempt(profile: AppProfile, attempt: ExamAttemptRecord)
    suspend fun examAttempts(profile: AppProfile): List<ExamAttemptRecord>
    suspend fun savePath(profile: AppProfile, path: LearningPath)
    suspend fun loadPaths(profile: AppProfile): List<LearningPath>
    /** Returns only the ids that were newly recorded (idempotent). */
    suspend fun recordAchievementUnlocks(
        profile: AppProfile, ids: List<String>, unlockedAtMs: Long,
    ): List<String>
    suspend fun achievementUnlocks(profile: AppProfile): Map<String, Long>
    suspend fun recordFocusBlock(profile: AppProfile, workMs: Long, finishedAtMs: Long)
    suspend fun focusWorkMsTotal(profile: AppProfile): Long
}

/** Test/preview store. Process death loses everything — by design. */
class InMemoryStudySystemsStore : StudySystemsStore {
    private val snapshots = mutableMapOf<AppProfile, String>()
    private val attempts = mutableMapOf<AppProfile, MutableList<ExamAttemptRecord>>()
    private val paths = mutableMapOf<AppProfile, MutableMap<String, LearningPath>>()
    private val unlocks = mutableMapOf<AppProfile, MutableMap<String, Long>>()
    private val focusMs = mutableMapOf<AppProfile, Long>()

    override suspend fun saveSnapshot(profile: AppProfile, snapshot: String) {
        snapshots[profile] = snapshot
    }
    override suspend fun loadSnapshot(profile: AppProfile): String? = snapshots[profile]
    override suspend fun clearSnapshot(profile: AppProfile) { snapshots.remove(profile) }
    override suspend fun recordExamAttempt(profile: AppProfile, attempt: ExamAttemptRecord) {
        val list = attempts.getOrPut(profile) { mutableListOf() }
        if (list.none { it.sessionId == attempt.sessionId }) list += attempt
    }
    override suspend fun examAttempts(profile: AppProfile): List<ExamAttemptRecord> =
        attempts[profile].orEmpty().toList()
    override suspend fun savePath(profile: AppProfile, path: LearningPath) {
        paths.getOrPut(profile) { mutableMapOf() }[path.id] = path
    }
    override suspend fun loadPaths(profile: AppProfile): List<LearningPath> =
        paths[profile].orEmpty().values.toList()
    override suspend fun recordAchievementUnlocks(
        profile: AppProfile, ids: List<String>, unlockedAtMs: Long,
    ): List<String> {
        val map = unlocks.getOrPut(profile) { mutableMapOf() }
        val fresh = ids.filter { it !in map }
        fresh.forEach { map[it] = unlockedAtMs }
        return fresh
    }
    override suspend fun achievementUnlocks(profile: AppProfile): Map<String, Long> =
        unlocks[profile].orEmpty().toMap()
    override suspend fun recordFocusBlock(profile: AppProfile, workMs: Long, finishedAtMs: Long) {
        focusMs[profile] = (focusMs[profile] ?: 0L) + workMs.coerceAtLeast(0L)
    }
    override suspend fun focusWorkMsTotal(profile: AppProfile): Long = focusMs[profile] ?: 0L
}

interface StudySystemsRepository {
    suspend fun loadLibrary(profile: AppProfile): StudyLibrary
    /**
     * Commit a completed sitting: each first attempt through the
     * data layer's idempotent commit, then finishSession. Safe to
     * retry wholesale after a crash — event ids are deterministic.
     * Returns the updated progress from the last commit (or the
     * library progress when there was nothing to commit).
     */
    suspend fun commitSitting(
        profile: AppProfile,
        state: SittingState,
        todayKey: String,
        yesterdayKey: String,
        nowMs: Long,
    ): Progress
    /**
     * Commit a completed heterogeneous sitting (drill or Exam /
     * Cram / Arena / Focus): first attempts only, native through
     * `commitAnswer`, exam-grade through `commitExamGradeAnswer`,
     * then one `finishSession` with the mixed totals. SRS is
     * scheduled only when the mode grades it (Arena / Focus /
     * Repair); Exam and Cram record history/XP without moving
     * SRS dates. Replay-safe by first-attempt event id in both
     * paths; skipped attempts schedule nothing.
     */
    suspend fun commitDrillSitting(
        profile: AppProfile,
        state: DrillSittingState,
        todayKey: String,
        yesterdayKey: String,
        nowMs: Long,
    ): Progress
    suspend fun setBookmarked(profile: AppProfile, card: StudyCard, bookmarked: Boolean)
    suspend fun setSuspended(profile: AppProfile, card: StudyCard, suspended: Boolean)
    /**
     * Id-keyed toggles for Question Bank rows: an exam-grade row has
     * no native [StudyCard], but its flags live in the same deck
     * sets keyed by question id.
     */
    suspend fun setBookmarked(
        profile: AppProfile, deckId: DeckId, questionId: QuestionId,
        bookmarked: Boolean,
    )
    suspend fun setSuspended(
        profile: AppProfile, deckId: DeckId, questionId: QuestionId,
        suspended: Boolean,
    )
    val store: StudySystemsStore
}

class KnowlyStudySystemsRepository(
    private val repository: KnowlyRepository,
    override val store: StudySystemsStore,
) : StudySystemsRepository {

    override suspend fun loadLibrary(profile: AppProfile): StudyLibrary {
        val library = repository.observeLibrary(profile).first()
        // Batch deckPools() seam: every deck + its exam-grade
        // pool from one snapshot, instead of N deck reads plus
        // a separate preserved read that could skew across a
        // concurrent import/editor save.
        val pools = repository.deckPools(
            profile,
            library.decks.map { it.id.value },
        )
        val decks = library.decks.mapNotNull {
            pools[it.id.value]?.deck
        }
        val examGrade = decks.flatMap { deck ->
            pools[deck.id.value]?.preserved.orEmpty().map {
                ExamGradeCardRef(
                    DeckId(it.containerId),
                    QuestionId(it.question.id),
                    question = it.question,
                    position = it.position,
                )
            }
        }
        return StudyLibrary(decks, library.progress, examGrade)
    }

    override suspend fun commitSitting(
        profile: AppProfile,
        state: SittingState,
        todayKey: String,
        yesterdayKey: String,
        nowMs: Long,
    ): Progress {
        require(state.isComplete) { "only a completed sitting can be committed" }
        var progress: Progress? = null
        for ((card, answer) in state.committedAnswers()) {
            progress = repository.commitAnswer(
                profile = profile,
                deckId = card.deckId.value,
                answer = answer,
                updatedSrs = state.updatedSrs[card.key],
                nowMs = nowMs, todayKey = todayKey, yesterdayKey = yesterdayKey,
            )
        }
        val result = state.result()
        repository.finishSession(
            profile = profile,
            sessionId = state.sessionId,
            mode = when (state.config.mode) {
                SittingMode.EXAM, SittingMode.ARENA -> SessionMode.QUIZ
                SittingMode.REPAIR, SittingMode.FOCUS -> SessionMode.REVIEW
                SittingMode.CRAM -> SessionMode.STUDY
            },
            deckId = state.queue.map { it.deckId.value }.distinct()
                .singleOrNull(),
            summary = SessionSummary(
                total = result.total, answered = result.answered,
                correct = result.correct, incorrect = result.incorrect,
                skipped = result.skipped, xpEarned = result.xpEarned,
                bestCombo = result.bestCombo,
                // Score over asked, skips are blanks (#109) — the
                // sitting result already divides by total.
                accuracyPercent = result.accuracyPercent,
                durationMs = result.durationMs,
            ),
            startedAtMs = state.startedAtMs,
            endedAtMs = state.completedAtMs ?: nowMs,
        )
        if (state.config.mode == SittingMode.EXAM) {
            store.recordExamAttempt(
                profile,
                ExamAttemptRecord(
                    sessionId = state.sessionId,
                    deckIds = state.queue.map { it.deckId.value }.distinct(),
                    total = result.total, correct = result.correct,
                    accuracyPercent = result.accuracyPercent,
                    passed = result.passed ?: false,
                    durationMs = result.durationMs,
                    finishedAtMs = state.completedAtMs ?: nowMs,
                ),
            )
        }
        if (state.config.mode == SittingMode.FOCUS && state.focusWorkMsTotal > 0) {
            store.recordFocusBlock(profile, state.focusWorkMsTotal, nowMs)
        }
        store.clearSnapshot(profile)
        return progress ?: loadLibrary(profile).progress
    }

    override suspend fun commitDrillSitting(
        profile: AppProfile,
        state: DrillSittingState,
        todayKey: String,
        yesterdayKey: String,
        nowMs: Long,
    ): Progress {
        require(state.isComplete) { "only a completed drill can be committed" }
        val byKey = state.queue.associateBy { it.key }
        var progress: Progress? = null
        var comboAfter = 0
        for (attempt in state.attempts.filter { it.firstAttempt }) {
            val entry = byKey[attempt.entryKey] ?: continue
            comboAfter = if (attempt.correct && !attempt.skipped) {
                comboAfter + 1
            } else {
                0
            }
            val grade = if (state.gradesSrs) attempt.srsGrade() else null
            val card = entry.nativeCard
            val question = entry.examQuestion
            when {
                card != null -> progress = repository.commitAnswer(
                    profile = profile,
                    deckId = entry.deckId.value,
                    answer = CommittedAnswer(
                        eventId = attempt.eventId,
                        questionId = card.question.id,
                        type = card.question.type,
                        difficulty = card.question.difficulty,
                        concept = card.question.concept,
                        correct = attempt.correct,
                        skipped = attempt.skipped,
                        xpEarned = attempt.xpEarned,
                        srsGrade = grade,
                        comboAfter = comboAfter,
                        firstAttempt = true,
                        sessionId = state.sessionId,
                    ),
                    updatedSrs = grade?.let {
                        schedule(entry.srs, it, nowMs)
                    },
                    nowMs = nowMs, todayKey = todayKey,
                    yesterdayKey = yesterdayKey,
                )
                question != null && !attempt.skipped ->
                    repository.commitExamGradeAnswer(
                        profile = profile,
                        deckId = entry.deckId.value,
                        question = question,
                        correct = attempt.correct,
                        grade = attempt.srsGrade()
                            ?: io.github.frxdwashere.knowly.core.model
                                .SrsGrade.AGAIN,
                        eventId = attempt.eventId,
                        nowMs = nowMs, todayKey = todayKey,
                        yesterdayKey = yesterdayKey,
                        scheduleSrs = grade != null,
                    )
                // Exam-grade skip: blank schedules nothing (#109).
                else -> Unit
            }
        }
        repository.finishSession(
            profile = profile,
            sessionId = state.sessionId,
            mode = when (state.mode) {
                SittingMode.EXAM, SittingMode.ARENA -> SessionMode.QUIZ
                SittingMode.REPAIR, SittingMode.FOCUS ->
                    SessionMode.REVIEW
                SittingMode.CRAM -> SessionMode.STUDY
            },
            deckId = state.queue.map { it.deckId.value }.distinct()
                .singleOrNull(),
            summary = SessionSummary(
                total = state.total,
                answered = state.answeredCount,
                correct = state.correctCount,
                incorrect = state.answeredCount - state.correctCount,
                skipped = state.attempts.count {
                    it.firstAttempt && it.skipped
                },
                xpEarned = state.xpEarned,
                bestCombo = state.bestCombo,
                accuracyPercent = state.accuracyPercent,
                durationMs = state.durationMs,
            ),
            startedAtMs = state.startedAtMs,
            endedAtMs = state.completedAtMs ?: nowMs,
        )
        if (state.mode == SittingMode.EXAM) {
            store.recordExamAttempt(
                profile,
                ExamAttemptRecord(
                    sessionId = state.sessionId,
                    deckIds = state.queue.map { it.deckId.value }
                        .distinct(),
                    total = state.total, correct = state.correctCount,
                    accuracyPercent = state.accuracyPercent,
                    passed = state.passed ?: false,
                    durationMs = state.durationMs,
                    finishedAtMs = state.completedAtMs ?: nowMs,
                ),
            )
        }
        if (state.mode == SittingMode.FOCUS &&
            state.focusWorkMsTotal > 0
        ) {
            store.recordFocusBlock(
                profile, state.focusWorkMsTotal, nowMs,
            )
        }
        store.clearSnapshot(profile)
        return progress ?: loadLibrary(profile).progress
    }

    override suspend fun setBookmarked(
        profile: AppProfile, card: StudyCard, bookmarked: Boolean,
    ) = repository.setBookmarked(profile, card.deckId.value, card.question.id, bookmarked)

    override suspend fun setSuspended(
        profile: AppProfile, card: StudyCard, suspended: Boolean,
    ) = repository.setSuspended(profile, card.deckId.value, card.question.id, suspended)

    override suspend fun setBookmarked(
        profile: AppProfile, deckId: DeckId, questionId: QuestionId,
        bookmarked: Boolean,
    ) = repository.setBookmarked(profile, deckId.value, questionId, bookmarked)

    override suspend fun setSuspended(
        profile: AppProfile, deckId: DeckId, questionId: QuestionId,
        suspended: Boolean,
    ) = repository.setSuspended(profile, deckId.value, questionId, suspended)
}
