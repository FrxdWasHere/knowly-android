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
    /** "en" | "fil" */
    val languageTag: String = "en",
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
) {
    val canConfirm: Boolean get() = report.isValid && kind != ImportSourceKind.UNKNOWN
}

data class ImportOutcome(
    val success: Boolean,
    val addedDecks: Int = 0,
    val replacedDecks: Int = 0,
    val addedQuestions: Int = 0,
    val problems: List<String> = emptyList(),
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

    /** Lossless backup-v2 export; null for demo (never exported). */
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
