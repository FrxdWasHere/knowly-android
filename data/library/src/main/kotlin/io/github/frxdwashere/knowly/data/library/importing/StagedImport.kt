package io.github.frxdwashere.knowly.data.library.importing

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.backup.ParsedBackupSections
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind

/**
 * Staged import model: the parsed, validated candidate content handed to the
 * data layer for transactional apply (blueprint section 7). Parsing and
 * strict/tolerant validation regimes live upstream in contracts; this layer
 * re-checks structural integrity ([validateStagedImport]) before any write
 * and then applies all-or-nothing. Pure DTOs + validation, unit-tested.
 */

data class StagedDeck(
    val deckId: String,
    val title: String,
    val subject: String = "",
    val description: String? = null,
    val colorToken: String? = null,
    val tags: List<String> = emptyList(),
    val favorite: Boolean = false,
    val isStem: Boolean? = null,
    val needsEquations: Boolean? = null,
    val needsGraphs: Boolean? = null,
    val createdAtMs: Long = 0,
    val lastStudiedAtMs: Long? = null,
    val sortIndex: Int = 0,
    /** Deck JSON minus questions (learning path, unknown fields). */
    val payloadJson: String? = null,
)

data class StagedQuestion(
    val deckId: String,
    val questionId: String,
    /** QuestionType wire name. */
    val type: String,
    val difficulty: String = "medium",
    val concept: String? = null,
    val sortIndex: Int = 0,
    val promptText: String = "",
    val answerText: String? = null,
    /** Complete structured question JSON, verbatim. */
    val payloadJson: String,
    /** Extra plain text for search (tags, explanation, options text). */
    val searchBodyText: String = "",
    /**
     * Owner discriminator: "deck" (default) or lesson/module/assessment
     * for checkpoint questions. For non-deck owners [deckId] is the
     * owner scope key (see structuredQuestionScope), [ownerId] the
     * verbatim owner id and [courseId] the scoping course when any.
     */
    val ownerKind: String = StructuredOwnerKind.DECK,
    val ownerId: String = "",
    val courseId: String? = null,
)

data class StagedSrsCard(
    val deckId: String,
    val questionId: String,
    val ease: Double = 2.5,
    val intervalDays: Double = 0.0,
    val dueAtMs: Long = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReviewedAtMs: Long = 0,
    val streak: Int = 0,
    val suspended: Boolean = false,
    val bookmarked: Boolean = false,
    val mastered: Boolean = false,
    val note: String? = null,
    /** Unknown SRS-card fields from a backup, preserved opaquely (M2). */
    val payloadJson: String? = null,
)

/**
 * One per-answer history event (H3). Carried through backup export /
 * restore in the additive envelope `answerHistory` array; old backups
 * without that field restore with an empty history.
 */
data class StagedAnswerHistory(
    val eventId: String,
    val deckId: String,
    val questionId: String,
    val sessionId: String? = null,
    val answeredAtMs: Long = 0,
    /** Null = skipped (neither correct nor incorrect). */
    val correct: Boolean? = null,
    /** SRS grade wire name (again/hard/good/easy) or null. */
    val grade: String? = null,
    val responseMs: Long? = null,
    val xpAwarded: Int = 0,
    val payloadJson: String? = null,
)

data class StagedProgress(
    val xp: Long = 0,
    val lifetimeXp: Long = 0,
    val totalAnswered: Long = 0,
    val totalCorrect: Long = 0,
    val totalIncorrect: Long = 0,
    val totalSkipped: Long = 0,
    val studyTimeMs: Long = 0,
    val streak: Int = 0,
    val longestStreak: Int = 0,
    val lastStudyDay: String? = null,
    val nightOwl: Boolean = false,
    val earlyBird: Boolean = false,
    val perfectQuizzes: Int = 0,
    val quizzesCompleted: Int = 0,
    val bestAccuracy: Double = 0.0,
    val bestCombo: Int = 0,
    val payloadJson: String? = null,
)

data class StagedSessionSummary(
    val sessionId: String,
    val deckId: String? = null,
    val mode: String = "study",
    val startedAtMs: Long = 0,
    val endedAtMs: Long = 0,
    val total: Int = 0,
    val correct: Int = 0,
    val xpAwarded: Int = 0,
    val payloadJson: String? = null,
)

data class StagedOpaqueBlob(
    val blobKey: String,
    val blobJson: String,
)

data class StagedImport(
    val profileId: String,
    val profileKind: ProfileKind = ProfileKind.LOCAL,
    val source: GenerationSource = GenerationSource.BACKUP_RESTORE,
    val decks: List<StagedDeck> = emptyList(),
    val questions: List<StagedQuestion> = emptyList(),
    val srsCards: List<StagedSrsCard> = emptyList(),
    val progress: StagedProgress? = null,
    val sessionSummaries: List<StagedSessionSummary> = emptyList(),
    val answerHistory: List<StagedAnswerHistory> = emptyList(),
    /** Settings JSON with device/Potato fields already stripped upstream. */
    val settingsJson: String? = null,
    val opaqueBlobs: List<StagedOpaqueBlob> = emptyList(),
    /** Structured content (courses/modules/cheat sheets/progress). */
    val structured: StagedStructuredContent = StagedStructuredContent(),
    /** Damaged structured entries dropped by tolerant backup parsing. */
    val structuredDroppedEntries: Int = 0,
    /**
     * Backup sections outside the generations (study-systems
     * history, productivity goal/journal, notebooks/media).
     * Non-null only for backup restore: applying replaces those
     * sections whole (absent section = empty, never keep-current).
     * Null for deck/structured imports, which must not touch them.
     */
    val backupSections: ParsedBackupSections? = null,
    /**
     * Pre-import external state (ExternalBackupSnapshot JSON)
     * captured by the repository at confirm time; the applier
     * stores it against the recovery (previous) generation in the
     * same transaction as the swap. Null when capture was not
     * possible / not applicable (demo seed).
     */
    val recoveryExternalSnapshotJson: String? = null,
    /**
     * Proper Exam papers carried by a single-file exam import.
     * Applied (upserted) inside the same transaction as the
     * generation swap; empty for deck/backup imports, which must
     * not touch stored papers.
     */
    val properExams: List<Exam> = emptyList(),
    /**
     * Proper Exam attempts carried by a backup restore (state v10).
     * Only meaningful with [backupSections]: the applier replaces
     * papers + attempts whole. Empty for single-paper imports.
     */
    val properExamAttempts: List<ExamAttempt> = emptyList(),
)

/**
 * Exact outcome of an apply attempt (blueprint section 7, stage REPORTED).
 * On failure [libraryUnchanged] is true and all counts are zero: the prior
 * generation is intact, never partially applied.
 */
data class ImportApplyReport(
    val generationId: String?,
    val previousGenerationId: String?,
    val addedDecks: Int = 0,
    val replacedDecks: Int = 0,
    /** Decks deleted by a merge/split swap (sources of the result). */
    val removedDecks: Int = 0,
    val addedQuestions: Int = 0,
    /** Study-state rows preserved across a deck replace (C1). */
    val preservedCards: Int = 0,
    /** Cards retained for questions removed by the incoming deck. */
    val retainedOrphanCards: Int = 0,
    /** Generation holding the pre-import library (recovery point). */
    val recoveryGenerationId: String? = null,
    val addedCourses: Int = 0,
    val addedModules: Int = 0,
    val addedCheatSheets: Int = 0,
    val addedExams: Int = 0,
    /** Backup-section counts restored (0 for deck imports). */
    val restoredExamAttempts: Int = 0,
    /** Proper Exam papers/attempts restored by a backup replace. */
    val restoredProperExams: Int = 0,
    val restoredProperExamAttempts: Int = 0,
    val restoredLearningPaths: Int = 0,
    val restoredAchievementUnlocks: Int = 0,
    val restoredFocusBlocks: Int = 0,
    val restoredJournalEntries: Int = 0,
    val restoredNotebooks: Int = 0,
    val restoredNotebookPages: Int = 0,
    /** Damaged backup-section entries dropped by tolerant parsing. */
    val droppedBackupEntries: Int = 0,
    val skippedDecks: Int = 0,
    val failedItems: Int = 0,
    val libraryUnchanged: Boolean = false,
    val problems: List<String> = emptyList(),
)

sealed interface ImportApplyResult {
    val report: ImportApplyReport

    data class Success(override val report: ImportApplyReport) : ImportApplyResult
    data class Failure(override val report: ImportApplyReport) : ImportApplyResult
}

/**
 * Structural integrity check run before any write. Returns problem strings
 * (empty = safe to apply). Content-level strictness (answer shapes, option
 * uniqueness, whyWrong coverage) is the contracts layer's job, upstream.
 */
fun validateStagedImport(staged: StagedImport): List<String> {
    val problems = mutableListOf<String>()
    if (staged.profileId.isBlank()) problems += "profile id is blank"

    val deckIds = HashSet<String>()
    for (deck in staged.decks) {
        if (deck.deckId.isBlank()) problems += "deck with blank id"
        if (!deckIds.add(deck.deckId)) problems += "duplicate deck id: ${deck.deckId}"
    }

    val questionKeys = HashSet<Pair<String, String>>()
    for (question in staged.questions) {
        if (question.questionId.isBlank()) {
            problems += "question with blank id in deck ${question.deckId}"
        }
        if (question.ownerKind == StructuredOwnerKind.DECK &&
            question.deckId !in deckIds
        ) {
            problems += "question ${question.questionId} references unknown deck ${question.deckId}"
        }
        if (question.ownerKind != StructuredOwnerKind.DECK &&
            question.ownerId.isBlank()
        ) {
            problems += "structured question ${question.questionId} has blank owner id"
        }
        if (!questionKeys.add(question.deckId to question.questionId)) {
            problems += "duplicate question id ${question.questionId} in deck ${question.deckId}"
        }
        if (QuestionTypeRegistry.nativeFromWireName(question.type) == null) {
            problems += "question ${question.questionId} has unknown type: ${question.type}"
        }
        if (question.payloadJson.isBlank()) {
            problems += "question ${question.questionId} has blank payload"
        }
        if (question.difficulty !in setOf("easy", "medium", "hard")) {
            problems += "question ${question.questionId} has unknown difficulty: " +
                question.difficulty
        }
    }

    val srsKeys = HashSet<Pair<String, String>>()
    for (card in staged.srsCards) {
        if (!srsKeys.add(card.deckId to card.questionId)) {
            problems += "duplicate SRS card for ${card.deckId}/${card.questionId}"
        }
        if ((card.deckId to card.questionId) !in questionKeys) {
            problems += "SRS card references unknown question ${card.deckId}/${card.questionId}"
        }
        if (!card.ease.isFinite() || !card.intervalDays.isFinite()) {
            problems += "SRS card ${card.deckId}/${card.questionId} has non-finite ease/interval"
        }
        if (card.ease <= 0.0 || card.intervalDays < 0.0 || card.reps < 0 ||
            card.lapses < 0 || card.streak < 0 || card.dueAtMs < 0L ||
            card.lastReviewedAtMs < 0L
        ) {
            problems += "SRS card ${card.deckId}/${card.questionId} has out-of-range values"
        }
    }

    // Answer history may reference decks/questions that no longer exist
    // (retained orphans), so existence is not required; ids must be
    // present and unique so restore cannot abort on the primary key.
    val eventIds = HashSet<String>()
    for (event in staged.answerHistory) {
        if (event.eventId.isBlank() || event.deckId.isBlank() ||
            event.questionId.isBlank()
        ) {
            problems += "answer history event with blank id"
        }
        if (!eventIds.add(event.eventId)) {
            problems += "duplicate answer history event id: ${event.eventId}"
        }
        if (event.answeredAtMs < 0L || (event.responseMs ?: 0L) < 0L ||
            event.xpAwarded < 0
        ) {
            problems += "answer history event ${event.eventId} has out-of-range values"
        }
    }

    staged.progress?.let { progress ->
        if (progress.xp < 0L || progress.lifetimeXp < 0L ||
            progress.totalAnswered < 0L || progress.totalCorrect < 0L ||
            progress.totalIncorrect < 0L || progress.totalSkipped < 0L ||
            progress.studyTimeMs < 0L || progress.streak < 0 ||
            progress.longestStreak < 0 || !progress.bestAccuracy.isFinite()
        ) {
            problems += "progress has out-of-range values"
        }
    }

    val sessionIds = HashSet<String>()
    for (session in staged.sessionSummaries) {
        if (session.sessionId.isBlank()) problems += "session summary with blank id"
        if (!sessionIds.add(session.sessionId)) {
            problems += "duplicate session id: ${session.sessionId}"
        }
        if (session.total < 0 || session.correct < 0 ||
            session.correct > session.total || session.xpAwarded < 0
        ) {
            problems += "session summary ${session.sessionId} has out-of-range values"
        }
    }

    problems += validateStagedStructured(staged.structured, staged.questions)

    val properExamIds = HashSet<String>()
    for (exam in staged.properExams) {
        if (exam.id.isBlank() || !properExamIds.add(exam.id)) {
            problems += "proper exam with blank/duplicate id: ${exam.id}"
        }
        if (exam.questions.isEmpty()) {
            problems += "proper exam ${exam.id} has no questions"
        }
    }
    val properAttemptIds = HashSet<String>()
    for (attempt in staged.properExamAttempts) {
        if (attempt.id.isBlank() || attempt.examId.isBlank() ||
            !properAttemptIds.add(attempt.id)
        ) {
            problems += "proper exam attempt with blank/duplicate id"
        }
        if (!attempt.score.isFinite() || !attempt.total.isFinite() ||
            !attempt.percentage.isFinite() ||
            attempt.percentage !in 0.0..100.0 ||
            attempt.startedAt < 0L || attempt.submittedAt < 0L ||
            attempt.durationMs < 0L
        ) {
            problems += "proper exam attempt ${attempt.id} has " +
                "out-of-range values"
        }
    }
    if (staged.properExamAttempts.isNotEmpty() &&
        staged.backupSections == null
    ) {
        problems += "proper exam attempts staged outside a backup restore"
    }

    staged.backupSections?.let { sections ->
        if (staged.source != GenerationSource.BACKUP_RESTORE) {
            problems += "backup sections staged for a non-backup import"
        }
        val study = sections.studySystems
        val sessionIds = HashSet<String>()
        for (attempt in study.examAttempts) {
            if (attempt.sessionId.isBlank() ||
                !sessionIds.add(attempt.sessionId)
            ) {
                problems += "exam attempt with blank/duplicate session id"
            }
            if (attempt.total < 0 || attempt.correct < 0 ||
                attempt.correct > attempt.total ||
                !attempt.accuracyPercent.isFinite() ||
                attempt.durationMs < 0L || attempt.finishedAtMs < 0L
            ) {
                problems += "exam attempt ${attempt.sessionId} has " +
                    "out-of-range values"
            }
        }
        val pathIds = HashSet<String>()
        for (path in study.learningPaths) {
            if (path.id.isBlank() || path.deckId.isBlank() ||
                !pathIds.add(path.id)
            ) {
                problems += "learning path with blank/duplicate id"
            }
        }
        val unlockIds = HashSet<String>()
        for (unlock in study.achievementUnlocks) {
            if (unlock.id.isBlank() || !unlockIds.add(unlock.id) ||
                unlock.unlockedAtMs < 0L
            ) {
                problems += "achievement unlock with blank/duplicate id"
            }
        }
        val focusIds = HashSet<String>()
        for (block in study.focusBlocks) {
            if (block.id.isBlank() || !focusIds.add(block.id) ||
                block.workMs <= 0L || block.finishedAtMs < 0L
            ) {
                problems += "focus block with blank/duplicate id or " +
                    "out-of-range values"
            }
        }
        if (sections.productivity.dailyGoal !in 1..500) {
            problems += "daily goal out of range"
        }
    }

    val blobKeys = HashSet<String>()
    for (blob in staged.opaqueBlobs) {
        if (blob.blobKey.isBlank()) problems += "opaque blob with blank key"
        if (!blobKeys.add(blob.blobKey)) problems += "duplicate opaque blob key: ${blob.blobKey}"
    }

    return problems
}

/** Minimal JSON string-array encoding for tag storage (no JSON dep needed). */
fun jsonStringArray(values: List<String>): String =
    values.joinToString(prefix = "[", postfix = "]", separator = ",") { value ->
        buildString {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch < ' ') {
                        append("\\u")
                        append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
            append('"')
        }
    }
