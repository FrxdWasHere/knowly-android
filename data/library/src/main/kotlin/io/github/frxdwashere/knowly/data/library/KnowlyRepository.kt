package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.contracts.RepairSummary
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.DeckSplitMode
import io.github.frxdwashere.knowly.core.domain.ReadinessItem
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.TimetableSlot
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.generation.GenerationInfo
import io.github.frxdwashere.knowly.data.library.importing.ImportImpact
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Wave 3 shared contract (coordinator-frozen before fan-out).
 *
 * Features depend on this interface only: never DAOs, files, or Context.
 * The demo profile is isolated by construction — its generations live
 * under [AppProfile.DEMO], export returns null for it, and there is no
 * network type anywhere in 0.1 to construct. Device settings (theme,
 * language, Potato) are device-local via [DeviceSettingsStore] and are
 * never part of import/export payloads.
 */

enum class AppProfile { LOCAL, DEMO }

data class DeviceSettings(
    /** "system" | "light" | "dark" */
    val theme: String = "system",
    /** "system" | "en" | "fil" */
    val languageTag: String = "system",
    /** Device-local only. Never exported, synced, or backed up. */
    val potatoMode: Boolean = false,
    /** Which profile the shell opens in; persisted so exit-demo sticks. */
    val activeProfile: AppProfile = AppProfile.DEMO,
    /**
     * Entry choice made on the login page (Fred's flow ruling):
     * "" = no choice yet (login page first), "new_account" /
     * "local" / "demo" = onboarding, then dashboard;
     * "existing_account" = straight to dashboard. Device-local only.
     */
    val entryChoice: String = "",
    // Onboarding study plan (device-local, never exported).
    val onboardingDone: Boolean = false,
    val studyGoal: String = "",
    val subjects: String = "",
    val studyLevel: String = "",
    val dailyMinutes: Int = 0,
    val examDate: String = "",
    val preferredMode: String = "",
    val notificationsWanted: Boolean = false,
    // Exam-readiness planner (web knowly.exam-readiness.v1): device-local.
    val examPlanDate: String = "",
    val examPlanCapacity: Int = 30,
)

interface DeviceSettingsStore {
    val settings: Flow<DeviceSettings>
    suspend fun setTheme(theme: String)
    suspend fun setLanguageTag(tag: String)
    suspend fun setPotatoMode(enabled: Boolean)
    suspend fun setActiveProfile(profile: AppProfile)
    suspend fun saveOnboarding(goal: String, subjects: String, level: String, dailyMinutes: Int, examDate: String, preferredMode: String, notificationsWanted: Boolean) {}
    suspend fun setOnboardingDone(done: Boolean) {}

    /** Persist the exam-readiness plan (date ISO yyyy-MM-dd, cards/day 1..200). */
    suspend fun saveExamPlan(date: String, capacity: Int) {}

    /**
     * Commit a login-page entry choice atomically with the profile it
     * opens in, so the shell never observes a choice pointing at the
     * wrong profile. [onboardingDone] is only written when non-null
     * (existing-account sign-in marks the plan done; new/local/demo
     * leave it for the onboarding flow to finish).
     */
    suspend fun setEntryChoice(
        choice: String,
        profile: AppProfile,
        onboardingDone: Boolean? = null,
    ) {}
}

/**
 * One recorded session summary (web history entry). [total] counts
 * every question asked, [answered] excludes skips; [percentage] is
 * the stored session score when the payload carried one, and
 * [passingScore] the stored quiz passing score when recorded.
 */
data class SessionHistoryEntry(
    val sessionId: String,
    val deckId: String?,
    val mode: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val total: Int,
    val answered: Int,
    val correct: Int,
    val xpEarned: Int,
    val durationMs: Long,
    val percentage: Double? = null,
    val passingScore: Int? = null,
)

data class LibraryState(
    val profile: AppProfile,
    val isDemo: Boolean,
    val decks: List<DeckSummary> = emptyList(),
    val progress: Progress = Progress(),
    val dueCount: Int = 0,
    val newCount: Int = 0,
    val totalQuestions: Int = 0,
) {
    val isEmpty: Boolean get() = decks.isEmpty()
}

/**
 * One Daily Review card: either an original-nine deck [question] or
 * a preserved exam-grade deck [examQuestion] (29-type unification).
 * Exactly one of the two is non-null.
 */
data class ReviewItem(
    val deckId: String,
    val deckTitle: String,
    val question: Question? = null,
    val examQuestion: ExamQuestion? = null,
    val srs: SrsCard? = null,
    val isNew: Boolean = false,
) {
    init {
        require((question == null) != (examQuestion == null)) {
            "ReviewItem needs exactly one of question / examQuestion"
        }
    }

    val questionId: String
        get() = question?.id?.value ?: examQuestion!!.id
}

data class SearchResult(
    val deckId: String,
    val deckTitle: String,
    val questionId: String? = null,
    val title: String,
    val subtitle: String? = null,
)

enum class ImportSourceKind { DECK_JSON, BACKUP_V2, UNKNOWN }

/**
 * Staged import preview: exact counts, duplicate deck ids that would be
 * replaced, validation errors/warnings with JSON paths, and backup repair
 * counts. Nothing is written until [KnowlyRepository.confirmImport].
 */
data class ImportPreview(
    val id: String,
    val kind: ImportSourceKind,
    val title: String,
    val deckCount: Int = 0,
    val questionCount: Int = 0,
    /** Structured kind when the file is a course/module/cheat sheet. */
    val structuredKind: StructuredKind? = null,
    val courseCount: Int = 0,
    val moduleCount: Int = 0,
    val cheatSheetCount: Int = 0,
    /** Proper Exam papers in this preview (0 or 1 today). */
    val examCount: Int = 0,
    val duplicateDeckIds: List<String> = emptyList(),
    val report: ValidationReport = ValidationReport(),
    val repairs: RepairSummary? = null,
    /** Backup restore replaces the whole library generation. */
    val replacesLibrary: Boolean = false,
    /**
     * Preservation/collision disclosure (C1): whether confirming
     * replaces a deck preserving study state, keeps both same-title
     * decks, or replaces the library; preserved bookmark/note/card
     * counts; answer-history events carried. Null for previews that
     * cannot be confirmed. UI must surface this before confirm.
     */
    val impact: ImportImpact? = null,
    /** Backup-section counts (study/journal/notebooks); 0 otherwise. */
    val examAttemptCount: Int = 0,
    val learningPathCount: Int = 0,
    val achievementUnlockCount: Int = 0,
    val focusBlockCount: Int = 0,
    val journalEntryCount: Int = 0,
    val notebookCount: Int = 0,
    val notebookPageCount: Int = 0,
    /** Damaged backup-section entries tolerant parsing will drop. */
    val droppedBackupEntries: Int = 0,
    /** False for web/pre-Wave-3 backups: study history restores empty. */
    val studySystemsPresent: Boolean = false,
    /** Proper Exam attempts in a backup preview (state v10). */
    val properExamAttemptCount: Int = 0,
    /** False for pre-v10 backups: papers/attempts restore empty. */
    val properExamsPresent: Boolean = false,
) {
    val canConfirm: Boolean get() = report.isValid && kind != ImportSourceKind.UNKNOWN
}

data class ImportOutcome(
    val success: Boolean,
    val addedDecks: Int = 0,
    val replacedDecks: Int = 0,
    val addedQuestions: Int = 0,
    val addedCourses: Int = 0,
    val addedModules: Int = 0,
    val addedCheatSheets: Int = 0,
    val addedExams: Int = 0,
    val problems: List<String> = emptyList(),
    /** Study-state rows preserved across the replace (C1). */
    val preservedCards: Int = 0,
    /** Cards retained for questions removed by the incoming deck. */
    val retainedOrphanCards: Int = 0,
    /** Pre-import library generation kept as the recovery point. */
    val recoveryGenerationId: String? = null,
    /**
     * True when the preview was consumed but rejected because the
     * library changed after preview (C2). The import did not apply;
     * the user must preview again. Distinct from an apply failure.
     */
    val stalePreview: Boolean = false,
    /** Backup-section counts actually restored. */
    val restoredExamAttempts: Int = 0,
    val restoredProperExams: Int = 0,
    val restoredProperExamAttempts: Int = 0,
    val restoredJournalEntries: Int = 0,
    val restoredNotebooks: Int = 0,
    val droppedBackupEntries: Int = 0,
)

data class ExportPayload(
    val fileName: String,
    val jsonText: String,
    val deckCount: Int,
    val questionCount: Int,
    val courseCount: Int = 0,
    val moduleCount: Int = 0,
    val cheatSheetCount: Int = 0,
    /** Proper Exam papers included in a backup export. */
    val examCount: Int = 0,
    val properExamAttemptCount: Int = 0,
    /** Backup-section counts included in a backup export. */
    val examAttemptCount: Int = 0,
    val journalEntryCount: Int = 0,
    val notebookCount: Int = 0,
    val notebookPageCount: Int = 0,
)

/**
 * The editable content of an existing deck — everything the deck
 * editor owns. Deliberately narrower than [Deck]: colour, label ids,
 * linked module ids, favourite, created/last-studied, sort position,
 * the learning path / length preset, unknown stored payload fields,
 * and every per-question study-state row (SRS schedule, bookmarks,
 * mastered/suspended flags, learner notes — including orphan rows for
 * questions the edit removes) are NOT part of the update, so
 * [KnowlyRepository.updateDeck] preserves them from the stored deck
 * by construction instead of trusting the caller to carry them.
 * Question identity is by [Question.id]: a kept id keeps its study
 * state, a new id starts fresh, a removed id's state is retained as
 * an orphan and resurrects if the id returns.
 */
data class DeckContentUpdate(
    val title: String,
    val subject: String = "General",
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val isSTEM: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val questions: List<Question> = emptyList(),
)

/** Outcome of [KnowlyRepository.updateDeck]; never optimistic. */
sealed interface DeckUpdateResult {
    /**
     * The edit applied transactionally (recovery generation kept).
     * [deck] is the stored deck after the update, preserved fields
     * included; [preservedCards] counts study-state rows now attached
     * to questions in the deck, [retainedOrphanCards] rows retained
     * for questions the edit removed.
     */
    data class Updated(
        val deck: Deck,
        val preservedCards: Int = 0,
        val retainedOrphanCards: Int = 0,
        val recoveryGenerationId: String? = null,
    ) : DeckUpdateResult

    /** No deck with that id in the profile's active generation. */
    data object NotFound : DeckUpdateResult

    /** The demo profile is read-only. */
    data object DemoReadOnly : DeckUpdateResult

    /** Validation refused the update; nothing was written. */
    data class Invalid(val problems: List<String>) : DeckUpdateResult

    /** The transactional apply failed; the library is unchanged. */
    data class Failed(val problems: List<String>) : DeckUpdateResult
}

/** Outcome of a deck merge/split; never optimistic. */
sealed interface DeckToolsResult {
    /**
     * The source decks were replaced by [newDeckIds] in one
     * transactional generation swap; [recoveryGenerationId] holds
     * the pre-merge/split library.
     */
    data class Done(
        val newDeckIds: List<String>,
        val recoveryGenerationId: String? = null,
    ) : DeckToolsResult

    /** No (or not enough) source deck in the active generation. */
    data object NotFound : DeckToolsResult

    /** The demo profile is read-only. */
    data object DemoReadOnly : DeckToolsResult

    /** The request cannot produce a valid result; nothing written. */
    data class Invalid(val problems: List<String>) : DeckToolsResult

    /** The transactional apply failed; the library is unchanged. */
    data class Failed(val problems: List<String>) : DeckToolsResult
}

/**
 * Wider deck-pool snapshot: deck metadata + card state, the
 * unified authored-order pool, and this deck's preserved
 * exam-grade entries with verbatim `rawJson`/position intact.
 * Callers that need raw preserved JSON (editor draft, print
 * save-to-shelf) or mastered state read this instead of
 * composing `deck()` + `preservedExamQuestions()` by hand,
 * whose two reads could skew across a concurrent write.
 * [preserved] is exactly the preserved half of [questions]
 * (this deck's exam-grade entries only); every implementation
 * builds the snapshot through the one assembly in
 * `DeckQuestions.kt`, so the halves cannot diverge.
 */
data class DeckPoolSnapshot(
    val deck: Deck,
    val questions: List<DeckQuestion>,
    val preserved: List<PreservedExamQuestion>,
)

interface KnowlyRepository {
    fun observeLibrary(profile: AppProfile): Flow<LibraryState>

    /**
     * Idempotent bootstrap. For DEMO, [demoSeedJson] (bundled asset text)
     * seeds the demo generations exactly once; local starts empty.
     */
    suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String? = null)

    suspend fun deck(profile: AppProfile, deckId: String): Deck?
    fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?>

    /**
     * The deck's unified 29-type question pool in authored order:
     * native nine-type questions interleaved with the preserved
     * exam-grade side-channel at their authored positions (legacy
     * unpositioned entries append). Null when the deck (or profile
     * generation) does not exist; an existing empty deck reads as
     * an empty list.
     *
     * This is the one read seam for the split pool: implementations
     * must read both storage halves from a single snapshot, so a
     * concurrent import/editor save can never surface native
     * questions from one state beside preserved questions from
     * another (the two-read skew of `deck()` +
     * [preservedExamQuestions] composed by hand). The default
     * composes those two reads for test doubles; the Room
     * implementation overrides it with a single transaction.
     */
    suspend fun deckQuestions(
        profile: AppProfile,
        deckId: String,
    ): List<DeckQuestion>? {
        val deck = deck(profile, deckId) ?: return null
        return assembleDeckQuestions(
            native = deck.questions,
            preserved = preservedExamQuestions(
                profile,
                container = "deck",
                containerId = deckId,
            ),
            deckId = deckId,
        )
    }

    /**
     * Wider single-deck seam: [DeckPoolSnapshot] from one
     * snapshot. Null when the deck does not exist. The default
     * composes the two reads for test doubles; Room overrides
     * with a single transaction.
     */
    suspend fun deckPool(
        profile: AppProfile,
        deckId: String,
    ): DeckPoolSnapshot? {
        val deck = deck(profile, deckId) ?: return null
        return assembleDeckPool(
            deck = deck,
            preserved = preservedExamQuestions(
                profile, container = "deck", containerId = deckId,
            ),
        )
    }

    /**
     * Batch form of [deckPool] for all-decks callers (mastered
     * count, bookmarks hub, study-systems library load):
     * snapshots keyed by deck id, missing decks omitted,
     * duplicate ids collapsed. Implementations must read every
     * deck from one snapshot (Room: one transaction, preserved
     * blob parsed once) instead of fanning out per deck. The
     * default loops [deckPool] for test doubles.
     */
    suspend fun deckPools(
        profile: AppProfile,
        deckIds: Collection<String>,
    ): Map<String, DeckPoolSnapshot> = buildMap {
        for (deckId in deckIds.distinct()) {
            deckPool(profile, deckId)?.let { put(deckId, it) }
        }
    }

    /**
     * Live set of [deckId]'s preserved exam-grade question ids —
     * exactly the preserved half of [deckQuestions], as ids.
     * Emits the current set on subscription and again whenever
     * that set changes (deck edited/replaced/split/merged or a
     * generation swap while a reader such as deck detail stays
     * open); a missing deck (or profile generation) reads as the
     * empty set, never an error, matching the one-shot seam.
     * Equal consecutive sets are suppressed.
     *
     * This must NOT be derived from [observeDeck] alone in a real
     * implementation: a preserved-only edit can leave the [Deck]
     * value equal, so its distinct-suppressed flow may never
     * re-emit even though the exam-grade pool changed. The
     * default below re-reads [deckQuestions] on each
     * [observeDeck] emission for test doubles (whose deck flow
     * reflects their writes); Room overrides it by tracking the
     * deck row and the preserved-questions blob directly.
     */
    fun observeDeckExamGradeIds(
        profile: AppProfile,
        deckId: String,
    ): Flow<Set<QuestionId>> =
        observeDeck(profile, deckId)
            .map { deck ->
                if (deck == null) {
                    emptySet()
                } else {
                    deckQuestions(profile, deckId)
                        ?.mapNotNull { it.preserved }
                        ?.mapTo(HashSet()) { QuestionId(it.id) }
                        ?: emptySet()
                }
            }
            .distinctUntilChanged()

    /**
     * Replace an existing deck's editable content in place (same id),
     * losslessly: stored colour, labels, linked modules, favourite,
     * learning path, unknown payload fields and all study state
     * (SRS/bookmarks/mastered/suspended/notes, orphans included)
     * survive — see [DeckContentUpdate]. Validated to the same bar as
     * a lenient deck import before anything is written; the apply is
     * transactional with a recovery generation, like a deck replace
     * import. This is the deck editor's save path; creating a brand
     * new deck still goes through preview/confirm import.
     */
    suspend fun updateDeck(
        profile: AppProfile,
        deckId: String,
        update: DeckContentUpdate,
    ): DeckUpdateResult = DeckUpdateResult.Failed(
        listOf("updateDeck is not implemented by this repository."),
    )

    /**
     * Merge two or more decks into one new deck (web deck-tools),
     * replacing the sources: questions dedupe by id first-wins,
     * SRS keeps the more advanced card per question, flags union,
     * notes merge first-wins, preserved exam-grade questions
     * follow the same rule. Blank [title] reads "Merged deck";
     * blank [subject] keeps the first deck's. Transactional with a
     * recovery generation, like a deck replace import.
     */
    suspend fun mergeDecks(
        profile: AppProfile,
        deckIds: List<String>,
        title: String,
        subject: String,
    ): DeckToolsResult = DeckToolsResult.Failed(
        listOf("mergeDecks is not implemented by this repository."),
    )

    /**
     * Split one deck into smaller decks (web deck-tools), replacing
     * the original: tag mode partitions by first picked tag (empty
     * [pickedTags] means every card tag), size mode chunks in
     * authored order with [size] floored/clamped (NaN reads as 1).
     * Per-question state and preserved exam-grade questions follow
     * their cards. Refused when fewer than two non-empty pieces
     * would result. Transactional with a recovery generation.
     */
    suspend fun splitDeck(
        profile: AppProfile,
        deckId: String,
        mode: DeckSplitMode,
        size: Double,
        pickedTags: List<String>,
    ): DeckToolsResult = DeckToolsResult.Failed(
        listOf("splitDeck is not implemented by this repository."),
    )

    /**
     * Daily Review queue: overdue cards first (uncapped, oldest due
     * first), then new cards up to [newCap]. Suspended excluded.
     */
    suspend fun reviewQueue(
        profile: AppProfile,
        nowMs: Long,
        newCap: Int = 20,
    ): List<ReviewItem>

    /** FTS4 shadow-text search over the active generation. */
    suspend fun search(profile: AppProfile, query: String): List<SearchResult>

    /** Parse + validate only; writes nothing. */
    suspend fun previewImport(
        profile: AppProfile,
        fileName: String,
        text: String,
    ): ImportPreview

    /** Transactional apply of a previously previewed import. */
    suspend fun confirmImport(previewId: String): ImportOutcome
    suspend fun cancelImport(previewId: String)

    /** Drop every staged preview (e.g. on profile switch, H9). */
    suspend fun cancelAllImports() {}

    /**
     * Confirm a deck import explicitly replacing [replaceDeckId]
     * (the keep-both same-title collision choice, C1): the incoming
     * deck adopts that deck's id, so its study state is preserved by
     * question id exactly like an exact re-import. Still single-use
     * and bound to the previewed library state.
     */
    suspend fun confirmImportReplacing(
        previewId: String,
        replaceDeckId: String,
    ): ImportOutcome = confirmImport(previewId)

    /**
     * Recovery generations for [profile] (active, previous, pinned),
     * newest first. Empty for the demo profile.
     */
    suspend fun recoveryGenerations(profile: AppProfile): List<GenerationInfo> =
        emptyList()

    /** Pin/unpin a generation as a manual restore point (never pruned). */
    suspend fun setGenerationPinned(
        profile: AppProfile,
        generationId: String,
        pinned: Boolean,
    ): Boolean = false

    /**
     * Restore a previous/pinned generation as active. The generation
     * being replaced becomes the new previous (recovery) generation,
     * so restore is itself reversible. Study-systems history and
     * participant sections revert from the recovery snapshot stored
     * against that generation when one exists. False when not
     * restorable.
     */
    suspend fun restoreGeneration(
        profile: AppProfile,
        generationId: String,
    ): Boolean = false

    /** Prune generations beyond retention; returns pruned ids. */
    suspend fun pruneGenerations(profile: AppProfile): List<String> = emptyList()

    /**
     * Erase every local copy of [profile]'s library on this device
     * (#101): all generations including pinned restore points,
     * structured content, proper exams, study-systems history and
     * snapshots. Notebooks (separate file store) and device settings
     * (theme/language/Potato/print base) are preserved, matching the
     * web erase promise. Demo is never erasable. This is device-only:
     * it makes no cloud claim. False when refused or unverifiable —
     * callers must not report success on false.
     */
    suspend fun eraseLocalProfile(profile: AppProfile): Boolean = false

    // -- Structured content (courses/modules/cheat sheets) ---------------
    // Default empty/no-op implementations keep test doubles compiling;
    // RoomKnowlyRepository overrides all of them. Demo profile reads are
    // allowed (seeded demo content), writes/exports return false/null.

    /** Live structured library for reader home/library screens. */
    fun observeStructuredLibrary(
        profile: AppProfile,
    ): Flow<StructuredLibraryState> = flowOf(StructuredLibraryState())

    suspend fun structuredLibrary(profile: AppProfile): StructuredLibraryState =
        StructuredLibraryState()

    suspend fun course(profile: AppProfile, courseId: CourseId): Course? = null

    suspend fun studyModule(
        profile: AppProfile,
        moduleId: ModuleId,
    ): StudyModule? = null

    suspend fun cheatSheet(
        profile: AppProfile,
        sheetId: CheatSheetId,
    ): CheatSheet? = null

    suspend fun courseProgress(
        profile: AppProfile,
        courseId: CourseId,
    ): CourseProgress? = null

    suspend fun moduleProgress(
        profile: AppProfile,
        moduleId: ModuleId,
    ): ModuleProgress? = null

    /** Persist reader progress (lesson states, bookmarks, notes, SRS). */
    suspend fun saveCourseProgress(
        profile: AppProfile,
        progress: CourseProgress,
    ): Boolean = false

    suspend fun saveModuleProgress(
        profile: AppProfile,
        progress: ModuleProgress,
    ): Boolean = false

    /**
     * Record one checkpoint answer in a course lesson: question stat +
     * SM-2 checkpoint SRS (grade derived from [correct] unless given).
     */
    suspend fun recordCourseCheckpointAnswer(
        profile: AppProfile,
        courseId: CourseId,
        lessonId: LessonId,
        questionId: QuestionId,
        correct: Boolean,
        grade: SrsGrade? = null,
    ): CourseProgress? = null

    /**
     * Record one checkpoint answer in a module: question stat +
     * SM-2 checkpoint SRS (grade derived from [correct] unless
     * given). Exam-grade checkpoint questions commit here too.
     */
    suspend fun recordModuleCheckpointAnswer(
        profile: AppProfile,
        moduleId: ModuleId,
        questionId: QuestionId,
        correct: Boolean,
        grade: SrsGrade? = null,
    ): ModuleProgress? = null

    /** Append an assessment attempt result (web append-only history). */
    suspend fun recordAssessmentResult(
        profile: AppProfile,
        courseId: CourseId,
        assessmentId: String,
        score: Double,
        total: Double,
    ): CourseProgress? = null

    suspend fun setCourseFavorite(
        profile: AppProfile,
        courseId: CourseId,
        favorite: Boolean,
    ): Boolean = false

    suspend fun setModuleFavorite(
        profile: AppProfile,
        moduleId: ModuleId,
        favorite: Boolean,
    ): Boolean = false

    suspend fun deleteCourse(profile: AppProfile, courseId: CourseId): Boolean =
        false

    suspend fun deleteModule(profile: AppProfile, moduleId: ModuleId): Boolean =
        false

    suspend fun deleteCheatSheet(
        profile: AppProfile,
        sheetId: CheatSheetId,
    ): Boolean = false

    /** Single-file exports (authored shape; re-importable leniently). */
    suspend fun exportCourse(
        profile: AppProfile,
        courseId: CourseId,
    ): ExportPayload? = null

    suspend fun exportModule(
        profile: AppProfile,
        moduleId: ModuleId,
    ): ExportPayload? = null

    suspend fun exportCheatSheet(
        profile: AppProfile,
        sheetId: CheatSheetId,
    ): ExportPayload? = null

    // ------------------------------------------------ Proper Exams
    // Web PR #94/#95 papers, profile-scoped outside the generation
    // swap. Demo may sit its seeded sample but never import/export.

    /** All stored papers for [profile], newest-updated first. */
    suspend fun exams(profile: AppProfile): List<Exam> = emptyList()

    suspend fun exam(profile: AppProfile, examId: String): Exam? = null

    /**
     * Upsert a paper (demo sample seeding, future exam builder).
     * Import goes through preview/confirm, never this path.
     */
    suspend fun saveExam(profile: AppProfile, exam: Exam): Boolean = false

    /** Submitted sittings of one paper, oldest first. */
    suspend fun examAttempts(
        profile: AppProfile,
        examId: String,
    ): List<ExamAttempt> = emptyList()

    /** Every attempt for [profile] in one query (list screens). */
    suspend fun allExamAttempts(
        profile: AppProfile,
    ): List<ExamAttempt> = emptyList()

    /**
     * Persist a submitted attempt (upsert by attempt id, so rubric
     * self-marking updates the same row). Demo attempts stay in the
     * demo profile and are never exported. False when the paper
     * does not exist for [profile].
     */
    suspend fun recordExamAttempt(
        profile: AppProfile,
        attempt: ExamAttempt,
    ): Boolean = false

    /** Delete a paper and its attempts. False for demo/missing. */
    suspend fun deleteExam(profile: AppProfile, examId: String): Boolean =
        false

    /** Single-paper export in the exact web wire shape; null demo/missing. */
    suspend fun exportExam(
        profile: AppProfile,
        examId: String,
    ): ExportPayload? = null

    /**
     * Exam-grade questions preserved in the web side channel
     * (`__knowlyPreservedExamQuestions`), parsed into sit-able
     * 29-type questions. Optionally filtered to one container
     * (`deck` | `lesson` | `module` | `assessment`) / owner id.
     * Empty when none are stored; malformed entries are dropped.
     */
    suspend fun preservedExamQuestions(
        profile: AppProfile,
        container: String? = null,
        containerId: String? = null,
    ): List<PreservedExamQuestion> = emptyList()

    /**
     * Preserved exam-grade questions for several containers in one
     * read (course detail needs lesson + assessment counts).
     * Containers outside [containers] are never strict-parsed, so
     * the deck pool stays out of reader loads. The default fans
     * out per container; Room parses the blob once.
     */
    suspend fun preservedExamQuestionsInContainers(
        profile: AppProfile,
        containers: Set<String>,
    ): List<PreservedExamQuestion> = buildList {
        for (container in containers) {
            addAll(preservedExamQuestions(profile, container))
        }
    }

    /**
     * Editor save: replace one container's preserved exam-grade
     * questions with [rawQuestions] (verbatim question JSON).
     * Validated to the sitting bar before anything is written;
     * other containers are untouched. False for demo, a missing
     * deck container, or any invalid/duplicate question.
     */
    suspend fun replacePreservedExamQuestions(
        profile: AppProfile,
        container: String,
        containerId: String,
        rawQuestions: List<String>,
    ): Boolean = false

    /** Search courses/modules/lessons/cheat sheets/blocks. */
    suspend fun searchStructured(
        profile: AppProfile,
        query: String,
    ): List<StructuredSearchHit> = emptyList()

    /**
     * Lossless backup-v2 export incl. per-answer history (additive
     * envelope `answerHistory`), study-systems history (additive
     * `studySystems`), productivity goal/journal and notebooks/media
     * via registered backup participants; null for demo (never
     * exported, participants not called) and null when the
     * generation pointer is dangling, rather than emitting an empty
     * backup that could overwrite a real one (M3).
     */
    suspend fun exportBackup(profile: AppProfile): ExportPayload?

    /** Lossless single-deck JSON export; null for demo/missing deck. */
    suspend fun exportDeck(profile: AppProfile, deckId: String): ExportPayload?

    /**
     * Persist one committed answer idempotently by eventId: SRS card,
     * answer history, and progress projection in one transaction.
     * Returns the updated progress. Replaying an eventId is a no-op.
     */
    suspend fun commitAnswer(
        profile: AppProfile,
        deckId: String,
        answer: CommittedAnswer,
        updatedSrs: SrsCard?,
        nowMs: Long,
        todayKey: String,
        yesterdayKey: String,
    ): Progress

    /**
     * Every card the exam-readiness planner counts: deck questions plus
     * preserved exam-grade deck questions (29-type unification), each
     * with due/weak/suspended state. Empty for a missing profile.
     */
    suspend fun readinessItems(profile: AppProfile): List<ReadinessItem> = emptyList()

    /**
     * Amend a committed miss in place ("I was actually right", web
     * Feature 125): [amended] is the corrected answer (same eventId,
     * correct, new grade/XP) and [updatedSrs] the card restored by
     * `amendSrsGrade`. History, SRS and progress totals move by the
     * exact delta in one transaction; replaying an already-amended
     * event is a no-op. Returns updated progress, null when the stored
     * event is not an amendable miss (missing, already correct, demo).
     */
    suspend fun amendAnswer(
        profile: AppProfile,
        deckId: String,
        amended: CommittedAnswer,
        updatedSrs: SrsCard,
        nowMs: Long,
    ): Progress? = null

    /**
     * Commit one preserved exam-grade deck question as a first-class
     * SRS card (29-type unification): schedules [grade] on the deck's
     * card row for [question], records answer history under the
     * question's real type, and folds progress — idempotent by
     * [eventId]. False when the question is not a preserved exam-grade
     * question of that deck (orphan guard), or for demo.
     * [scheduleSrs] false (Exam / Cram sittings) records history/XP
     * without moving SRS dates, mirroring a native commit with a
     * null SRS grade.
     */
    suspend fun commitExamGradeAnswer(
        profile: AppProfile,
        deckId: String,
        question: ExamQuestion,
        correct: Boolean,
        grade: SrsGrade,
        eventId: String,
        nowMs: Long,
        todayKey: String,
        yesterdayKey: String,
        scheduleSrs: Boolean = true,
    ): Boolean = false

    suspend fun finishSession(
        profile: AppProfile,
        sessionId: String,
        mode: SessionMode,
        deckId: String?,
        summary: SessionSummary,
        startedAtMs: Long,
        endedAtMs: Long,
    )

    /**
     * Recorded session history for [profile]'s active generation,
     * oldest first — the read side of [finishSession] plus imported
     * web `state.history`. Feeds the Gradebook (web `/gradebook`)
     * and Progress Report (web `/report`) rollups; nothing new is
     * tracked. Default empty keeps test doubles honest.
     */
    suspend fun sessionHistory(
        profile: AppProfile,
    ): List<SessionHistoryEntry> = emptyList()

    /**
     * Fold [amount] XP into lifetime progress exactly once per
     * [source] + [idempotencyKey] (Track AA): finished live-room
     * XP, the duel win bonus, and other awards per-answer commits
     * cannot pay because their questions are not local deck rows
     * (the orphan guard). Transactional with the progress row;
     * only `xp`/`lifetimeXp` move — no answered/correct totals,
     * streak, or study days are fabricated. Replaying the same
     * source+key is [XpGrantResult.AlreadyGranted] and changes
     * nothing, across process death and backup restore (the
     * ledger rides the progress payload). Demo, negative
     * amounts, and blank/malformed source or key are
     * [XpGrantResult.Rejected]. A zero amount records its key
     * and reports [XpGrantResult.Granted] once, so callers can
     * gate one-shot side effects (activity events) on it.
     * Default refuses: a fake must never fake a grant.
     */
    suspend fun grantXp(
        profile: AppProfile,
        amount: Int,
        source: String,
        idempotencyKey: String,
        nowMs: Long,
    ): XpGrantResult = XpGrantResult.Rejected(Progress())

    suspend fun setBookmarked(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        bookmarked: Boolean,
    )

    suspend fun setSuspended(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        suspended: Boolean,
    )

    /** Set/clear deck favourite. False for demo/missing deck. */
    suspend fun setDeckFavorite(
        profile: AppProfile,
        deckId: String,
        favorite: Boolean,
    ): Boolean = false

    /**
     * Set/clear the learner note on one deck question. Blank/null clears.
     * False for demo/missing deck/question. Note lives on the SRS row
     * (web shape) and round-trips through backup `notes`.
     */
    suspend fun setQuestionNote(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        note: String?,
    ): Boolean = false

    /**
     * Weekly timetable slots (web `/timetable`). Stored in the same
     * `state:timetable` opaque blob backup import/export already
     * round-trips, so a web backup's timetable shows up here and
     * Android edits export back in web shape. Corrupt entries are
     * dropped on read, never crash the surface.
     */
    suspend fun timetableSlots(profile: AppProfile): List<TimetableSlot> =
        emptyList()

    /**
     * Replace the whole timetable (web upsert/delete semantics are
     * applied by the caller on the loaded list). False for demo.
     */
    suspend fun saveTimetableSlots(
        profile: AppProfile,
        slots: List<TimetableSlot>,
    ): Boolean = false

    /**
     * Binder labels (web `/labels`). Stored in the same
     * `state:labels` opaque blob backup import/export already
     * round-trips, so a web backup's labels show up here and
     * Android edits export back in web shape. Corrupt entries are
     * dropped on read (web `normalizeLabel`), never crash.
     */
    suspend fun binderLabels(profile: AppProfile): List<BinderLabel> =
        emptyList()

    /**
     * Replace the whole label list (web upsert semantics are
     * applied by the caller on the loaded list). False for demo.
     * Deletion goes through [deleteBinderLabel] so the label is
     * peeled off everything it was stuck to, like web.
     */
    suspend fun saveBinderLabels(
        profile: AppProfile,
        labels: List<BinderLabel>,
    ): Boolean = false

    /**
     * Remove one label and peel it off every deck, course, module
     * and paper carrying it (web `deleteLabel`), in one
     * transaction. False for demo or a missing label.
     */
    suspend fun deleteBinderLabel(
        profile: AppProfile,
        labelId: String,
    ): Boolean = false

    /**
     * Set the labels stuck on one deck (web label picker on deck
     * detail). Ids are stored verbatim in the deck payload's
     * `labelIds`; an empty list removes the key, matching web's
     * optional-field shape. False for demo/missing deck.
     */
    suspend fun setDeckLabelIds(
        profile: AppProfile,
        deckId: String,
        labelIds: List<String>,
    ): Boolean = false

    /**
     * Set the labels stuck on one course (web course-edit label
     * picker). Stored in `label_ids_json`, exported back as the
     * course's `labelIds`. False for demo/missing course.
     */
    suspend fun setCourseLabelIds(
        profile: AppProfile,
        courseId: String,
        labelIds: List<String>,
    ): Boolean = false

    /**
     * Set the labels stuck on one standalone module (web modules
     * index filter; Android picker on the module reader). Stored
     * in `label_ids_json`, exported as `labelIds`. False for
     * demo/missing module.
     */
    suspend fun setModuleLabelIds(
        profile: AppProfile,
        moduleId: String,
        labelIds: List<String>,
    ): Boolean = false

    /**
     * Past-paper shelf summaries (web `/papers`): projected from
     * the opaque `state:papers` blob, newest first. The blob
     * itself is never remodelled, so papers round-trip to web
     * exactly; corrupt entries are skipped, never crash.
     */
    suspend fun paperSummaries(
        profile: AppProfile,
    ): List<PaperSummary> = emptyList()

    /**
     * Set the labels stuck on one past paper (web papers label
     * picker), rewriting only that paper's `labelIds` in the
     * `state:papers` blob. False for demo, a missing paper, or a
     * corrupt (non-array) blob, which is left untouched.
     */
    suspend fun setPaperLabelIds(
        profile: AppProfile,
        paperId: String,
        labelIds: List<String>,
    ): Boolean = false

    /**
     * Log one sitting (attempt) on a past paper (web
     * `addPaperSitting`): appends `{id, takenAt, score, total,
     * percentage, minutes?, notes?}` to that paper's `sittings`
     * in the `state:papers` blob, preserving every other field.
     * [total] is the paper's snapshotted question count, read
     * from the blob, never caller-supplied. False for demo, a
     * missing paper, a corrupt blob, or a score outside
     * `0..total` / negative minutes — nothing is written then.
     */
    suspend fun addPaperSitting(
        profile: AppProfile,
        paperId: String,
        score: Int,
        minutes: Int?,
        notes: String?,
    ): Boolean = false

    /**
     * Remove one logged sitting from a past paper (web sitting
     * history trash). False for demo, a missing paper/sitting,
     * or a corrupt blob, which is left untouched.
     */
    suspend fun removePaperSitting(
        profile: AppProfile,
        paperId: String,
        sittingId: String,
    ): Boolean = false

    /**
     * Take a past paper off the shelf (web `deletePaper`): the
     * record and its sittings go, decks are untouched. False
     * for demo, a missing paper, or a corrupt blob.
     */
    suspend fun deletePaper(
        profile: AppProfile,
        paperId: String,
    ): Boolean = false

    /**
     * One past paper's full snapshot for reprinting (web
     * `/print?paper=<id>`): title, print configuration and the
     * snapshotted questions exactly as saved, native nine-type
     * and exam-grade alike. Null for a missing paper, a corrupt
     * blob, or any snapshotted question that no longer decodes —
     * a reprint never silently drops a question.
     */
    suspend fun paperReprint(
        profile: AppProfile,
        paperId: String,
    ): PaperReprint? = null

    /**
     * Save a printed exam configuration to the paper shelf
     * (web "Save to paper shelf"): appends a PaperRecord
     * `{id, title, createdAt, options, questions, deckIds?,
     * sittings: []}` to the `state:papers` blob, snapshotting
     * [questions] plus any exam-grade [examGrade] entries at
     * their authored positions so the paper reprints exactly
     * as it was even if the decks change later. Returns the
     * new paper id, or null for demo, an empty question pool,
     * or a corrupt (non-array) blob, which is left untouched.
     */
    suspend fun savePaperToShelf(
        profile: AppProfile,
        title: String,
        config: PaperPrintConfig,
        questions: List<Question>,
        examGrade: List<PaperExamGradeQuestion> = emptyList(),
        deckIds: List<String> = emptyList(),
    ): String? = null
}

/** Which structured top-level kind an import/export carries. */
enum class StructuredKind { COURSE, MODULE, CHEAT_SHEET }

data class CourseSummary(
    val id: CourseId,
    val title: String,
    val subject: String = "",
    val description: String? = null,
    val level: String? = null,
    val color: String? = null,
    val emoji: String? = null,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val labelIds: List<String> = emptyList(),
    val lessonCount: Int = 0,
    val checkpointCount: Int = 0,
    val completionFraction: Double = 0.0,
    val updatedAtMs: Long? = null,
)

data class ModuleSummary(
    val id: ModuleId,
    val title: String,
    val subject: String = "",
    val description: String? = null,
    val color: String? = null,
    val emoji: String? = null,
    val favorite: Boolean = false,
    val archived: Boolean = false,
    val labelIds: List<String> = emptyList(),
    val blockCount: Int = 0,
    val checkpointCount: Int = 0,
    val completionFraction: Double = 0.0,
    val updatedAtMs: Long? = null,
)

data class CheatSheetSummary(
    val id: CheatSheetId,
    val title: String,
    val subject: String = "",
    val color: String? = null,
    val sectionCount: Int = 0,
    val pointCount: Int = 0,
    val updatedAtMs: Long? = null,
)

/**
 * One past paper on the shelf (web PaperRecord projection):
 * display fields only — options/questions/sittings stay in the
 * opaque blob so the paper reprints exactly as web saved it.
 */
data class PaperSummary(
    val id: String,
    val title: String,
    val createdAtMs: Long = 0L,
    val questionCount: Int = 0,
    val sittingCount: Int = 0,
    /** Best sitting percentage (web bestSitting), null if unsat. */
    val bestPercentage: Double? = null,
    val labelIds: List<String> = emptyList(),
    /** Print-config subject (web `options.subject`), "" if none. */
    val subject: String = "",
    /** Logged sittings, newest first (web sitting history). */
    val sittings: List<PaperSittingSummary> = emptyList(),
)

/** One logged attempt at a past paper (web PaperSitting). */
data class PaperSittingSummary(
    val id: String,
    val takenAtMs: Long = 0L,
    val score: Int = 0,
    val total: Int = 0,
    val percentage: Double = 0.0,
    val minutes: Int? = null,
    val notes: String? = null,
)

/**
 * Print configuration a past paper was saved with (web
 * `ExamOptions`, `src/lib/exam-print.ts`), carried as plain
 * wire values so the data layer stays print-UI-free. Defaults
 * are web `defaultExamOptions()`.
 */
data class PaperPrintConfig(
    val title: String = "Practice Exam",
    val subject: String = "",
    val headerText: String? = "KNOWLY \u00b7 LEARNING PAPER",
    val footerText: String? = "Show your thinking \u00b7 Check your work",
    val date: String = "",
    val studentName: String = "",
    val studentClass: String = "",
    val instructions: String =
        "Answer all questions. Write clearly in the space " +
            "provided. No notes or devices allowed unless " +
            "stated otherwise.",
    val showNameLines: Boolean = true,
    val showInstructions: Boolean = true,
    val showPoints: Boolean = true,
    val pointsPerQuestion: Double = 1.0,
    val columns: Int = 1,
    /** Web spacing: "compact" | "roomy". */
    val spacing: String = "roomy",
    val answerLines: Int = 2,
    val includeAnswerKey: Boolean = true,
    val themeId: String? = "classic",
    val palette: String? = null,
    /** Web printStyle: "design" | "friendly". */
    val printStyle: String? = "design",
    val fontFamily: String = "default",
    /** Web fontSize: "small" | "normal" | "large". */
    val fontSize: String = "normal",
    val fontSizePt: Double? = null,
    val headerAlign: String = "left",
    val numberStyle: String = "dot",
    val optionCase: String = "upper",
    val paperSize: String = "a4",
    val orientation: String = "portrait",
    val marginTopMm: Double = 12.7,
    val marginRightMm: Double = 12.7,
    val marginBottomMm: Double = 12.7,
    val marginLeftMm: Double = 12.7,
    val customWidth: Double = 210.0,
    val customHeight: Double = 297.0,
    /** Web customPaper unit: "mm" | "in". */
    val customUnit: String = "mm",
)

/** One exam-grade question in a paper snapshot, raw JSON verbatim. */
data class PaperExamGradeQuestion(
    val question: ExamQuestion,
    /** Verbatim stored question JSON (unknown fields survive). */
    val rawJson: String = "",
    /** Authored index in the full snapshot pool, when known. */
    val position: Int? = null,
)

/** A past paper decoded for reprinting (web PaperRecord). */
data class PaperReprint(
    val id: String,
    val title: String,
    val config: PaperPrintConfig,
    val questions: List<Question>,
    val examGrade: List<PaperExamGradeQuestion> = emptyList(),
    val deckIds: List<String> = emptyList(),
)

data class StructuredLibraryState(
    val courses: List<CourseSummary> = emptyList(),
    val modules: List<ModuleSummary> = emptyList(),
    val cheatSheets: List<CheatSheetSummary> = emptyList(),
)

data class StructuredSearchHit(
    /** course | module | lesson | cheat-sheet | block */
    val entityKind: String,
    /** Top-level entity id (course/module/sheet). */
    val entityId: String,
    /** Lesson/block id for child hits. */
    val childId: String? = null,
    val title: String,
    val subtitle: String? = null,
)
