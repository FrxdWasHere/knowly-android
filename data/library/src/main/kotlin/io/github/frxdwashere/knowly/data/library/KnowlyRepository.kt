package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.contracts.RepairSummary
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.generation.GenerationInfo
import io.github.frxdwashere.knowly.data.library.importing.ImportImpact
import kotlinx.coroutines.flow.Flow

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
)

interface DeviceSettingsStore {
    val settings: Flow<DeviceSettings>
    suspend fun setTheme(theme: String)
    suspend fun setLanguageTag(tag: String)
    suspend fun setPotatoMode(enabled: Boolean)
    suspend fun setActiveProfile(profile: AppProfile)
}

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

data class ReviewItem(
    val deckId: String,
    val deckTitle: String,
    val question: Question,
    val srs: SrsCard? = null,
    val isNew: Boolean = false,
)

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
) {
    val canConfirm: Boolean get() = report.isValid && kind != ImportSourceKind.UNKNOWN
}

data class ImportOutcome(
    val success: Boolean,
    val addedDecks: Int = 0,
    val replacedDecks: Int = 0,
    val addedQuestions: Int = 0,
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
)

data class ExportPayload(
    val fileName: String,
    val jsonText: String,
    val deckCount: Int,
    val questionCount: Int,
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
     * so restore is itself reversible. False when not restorable.
     */
    suspend fun restoreGeneration(
        profile: AppProfile,
        generationId: String,
    ): Boolean = false

    /** Prune generations beyond retention; returns pruned ids. */
    suspend fun pruneGenerations(profile: AppProfile): List<String> = emptyList()

    /**
     * Lossless backup-v2 export incl. per-answer history (additive
     * envelope `answerHistory`); null for demo (never exported) and
     * null when the generation pointer is dangling, rather than
     * emitting an empty backup that could overwrite a real one (M3).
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

    suspend fun finishSession(
        profile: AppProfile,
        sessionId: String,
        mode: SessionMode,
        deckId: String?,
        summary: SessionSummary,
        startedAtMs: Long,
        endedAtMs: Long,
    )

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
}
