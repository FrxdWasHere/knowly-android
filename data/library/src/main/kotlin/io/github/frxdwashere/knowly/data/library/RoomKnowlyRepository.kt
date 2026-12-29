package io.github.frxdwashere.knowly.data.library

import androidx.room.withTransaction
import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.contracts.ContractCodes
import io.github.frxdwashere.knowly.core.contracts.ImportKind
import io.github.frxdwashere.knowly.core.contracts.LenientImportParser
import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.PaperSittingLogic
import io.github.frxdwashere.knowly.core.domain.ReadinessItem
import io.github.frxdwashere.knowly.core.domain.isWeakCard
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.domain.nextStreak
import io.github.frxdwashere.knowly.core.domain.recordCheckpoint
import io.github.frxdwashere.knowly.core.domain.schedule
import io.github.frxdwashere.knowly.core.domain.withAssessmentResult
import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.BinderLabel
import io.github.frxdwashere.knowly.core.model.AssessmentResult
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseProgress
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ModuleProgress
import io.github.frxdwashere.knowly.core.model.ReadingStatus
import io.github.frxdwashere.knowly.core.model.SrsGrade
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.core.model.TimetableSlot
import io.github.frxdwashere.knowly.data.library.backup.BackupParticipant
import io.github.frxdwashere.knowly.data.library.backup.BackupSection
import io.github.frxdwashere.knowly.data.library.backup.BackupSectionMarkers
import io.github.frxdwashere.knowly.data.library.backup.ExternalBackupSnapshot
import io.github.frxdwashere.knowly.data.library.backup.PreparedBackupReplace
import io.github.frxdwashere.knowly.data.library.backup.ProductivityBackup
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_QUESTIONS_KEY
import io.github.frxdwashere.knowly.data.library.backup.PreservedBlobQuarantineReason
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.backup.PreservedPoolState
import io.github.frxdwashere.knowly.data.library.backup.parseNotebooksBackup
import io.github.frxdwashere.knowly.data.library.backup.parsePreservedExamQuestions
import io.github.frxdwashere.knowly.data.library.backup.preservedBackupExportBlobJson
import io.github.frxdwashere.knowly.data.library.backup.preservedBlobQuarantineReason
import io.github.frxdwashere.knowly.data.library.backup.preservedCheckpointExamCounts
import io.github.frxdwashere.knowly.data.library.backup.preservedCount
import io.github.frxdwashere.knowly.data.library.backup.replacePreservedEntries
import io.github.frxdwashere.knowly.data.library.db.OpaqueBlobEntity
import io.github.frxdwashere.knowly.data.library.backup.productivityFromParticipantPayload
import io.github.frxdwashere.knowly.data.library.backup.readStudySystemsBackup
import io.github.frxdwashere.knowly.data.library.db.AnswerHistoryEntity
import io.github.frxdwashere.knowly.data.library.db.DeckEntity
import io.github.frxdwashere.knowly.data.library.db.DeckLibraryRow
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.ProgressEntity
import io.github.frxdwashere.knowly.data.library.db.QuestionEntity
import io.github.frxdwashere.knowly.data.library.db.SessionSummaryEntity
import io.github.frxdwashere.knowly.data.library.db.SrsCardEntity
import io.github.frxdwashere.knowly.data.library.generation.GenerationInfo
import io.github.frxdwashere.knowly.data.library.generation.ProfileIds
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import io.github.frxdwashere.knowly.data.library.importing.ImportApplier
import io.github.frxdwashere.knowly.data.library.importing.ImportApplyResult
import io.github.frxdwashere.knowly.data.library.importing.ExistingDeckState
import io.github.frxdwashere.knowly.data.library.importing.StagedDeck
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.StagedImportRegistry
import io.github.frxdwashere.knowly.data.library.importing.StagedOpaqueBlob
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedStructuredContent
import io.github.frxdwashere.knowly.data.library.importing.StructuredOwnerKind
import io.github.frxdwashere.knowly.data.library.importing.StagedSrsCard
import io.github.frxdwashere.knowly.data.library.importing.computeImportImpact
import io.github.frxdwashere.knowly.data.library.mapping.BackupExportInput
import io.github.frxdwashere.knowly.data.library.mapping.BlobPromotionRegistry
import io.github.frxdwashere.knowly.data.library.mapping.BinderLabelCodec
import io.github.frxdwashere.knowly.data.library.mapping.PaperShelfCodec
import io.github.frxdwashere.knowly.data.library.mapping.TimetableCodec
import io.github.frxdwashere.knowly.data.library.mapping.cheatSheetDtoToStructuredImport
import io.github.frxdwashere.knowly.data.library.mapping.cheatSheetToJson
import io.github.frxdwashere.knowly.data.library.mapping.courseDtoToStructuredImport
import io.github.frxdwashere.knowly.data.library.mapping.courseProgressToStaged
import io.github.frxdwashere.knowly.data.library.mapping.courseToJson
import io.github.frxdwashere.knowly.data.library.mapping.moduleDtoToStructuredImport
import io.github.frxdwashere.knowly.data.library.mapping.moduleProgressToStaged
import io.github.frxdwashere.knowly.data.library.mapping.moduleToJson
import io.github.frxdwashere.knowly.data.library.mapping.toExam
import io.github.frxdwashere.knowly.data.library.mapping.toExamAttempt
import io.github.frxdwashere.knowly.data.library.mapping.toProperExamAttemptEntity
import io.github.frxdwashere.knowly.data.library.mapping.toProperExamEntity
import io.github.frxdwashere.knowly.data.library.mapping.stagedToCheatSheet
import io.github.frxdwashere.knowly.data.library.mapping.stagedToCourse
import io.github.frxdwashere.knowly.data.library.mapping.stagedToCourseProgress
import io.github.frxdwashere.knowly.data.library.mapping.stagedToModule
import io.github.frxdwashere.knowly.data.library.mapping.stagedToModuleProgress
import io.github.frxdwashere.knowly.data.library.mapping.structuredFromBackupState
import io.github.frxdwashere.knowly.data.library.mapping.toEntity
import io.github.frxdwashere.knowly.data.library.mapping.toStaged
import io.github.frxdwashere.knowly.data.library.mapping.toStagedStructured
import io.github.frxdwashere.knowly.data.library.mapping.ExportAnswerHistoryInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportDeckInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportQuestionInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportSrsInput
import io.github.frxdwashere.knowly.data.library.mapping.buildBackupExportText
import io.github.frxdwashere.knowly.data.library.mapping.conceptStatsFromProgressJson
import io.github.frxdwashere.knowly.data.library.mapping.deckContentUpdateToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.deckDtoToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.validateDeckContentUpdate
import io.github.frxdwashere.knowly.data.library.mapping.deckSlug
import io.github.frxdwashere.knowly.data.library.mapping.deckToStrictJson
import io.github.frxdwashere.knowly.data.library.mapping.demoSeedToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.parsedBackupToStagedImport
import io.github.frxdwashere.knowly.data.library.importing.jsonStringArray
import io.github.frxdwashere.knowly.data.library.mapping.doubleOrNull
import io.github.frxdwashere.knowly.data.library.mapping.longOrNull
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stringArrayJson
import io.github.frxdwashere.knowly.data.library.mapping.progressToJson
import io.github.frxdwashere.knowly.data.library.mapping.questionPayloadToModel
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.studyDaysFromProgressJson
import io.github.frxdwashere.knowly.data.library.mapping.toJsonText
import io.github.frxdwashere.knowly.data.library.mapping.toPrettyJsonText
import io.github.frxdwashere.knowly.data.library.mapping.unlockedAchievementsFromProgressJson
import io.github.frxdwashere.knowly.data.library.search.SearchHit
import io.github.frxdwashere.knowly.data.library.search.SearchQuery
import io.github.frxdwashere.knowly.data.library.search.SearchReranker
import io.github.frxdwashere.knowly.data.library.search.examGradeSearchHits
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Room-backed [KnowlyRepository] (Wave 3 slice A).
 *
 * Profiles are isolated generations in one database: LOCAL (`local`)
 * starts empty, DEMO (`demo`) seeds once from the bundled asset and is
 * never imported into, merged, or exported. Every read resolves the
 * profile's active generation, so candidate/previous generations are
 * invisible and a pointer swap re-emits through the observe flows.
 *
 * Counts: `due` = reviewed cards due at/before now and not suspended;
 * `new` = never-reviewed cards (no srs row, or a flag-only row created
 * by bookmark/suspend/note) and not suspended. The two never overlap.
 *
 * Progress is folded per committed answer in [commitAnswer] (XP, totals,
 * streak, studyDays, conceptStats); [finishSession] only upserts the
 * session summary and, once per new quiz session, the quiz counters
 * (quizzesCompleted/perfectQuizzes/bestAccuracy) that per-answer folding
 * cannot know. No network type is constructed anywhere in this layer.
 */
class RoomKnowlyRepository(
    private val database: KnowlyDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val appVersion: String = "0.1.0-dev",
    private val newPreviewId: () -> String = { "preview-" + UUID.randomUUID().toString() },
    /**
     * Productivity/notebook backup participants registered by the
     * composition root (at most one per section). Without a
     * participant, that section is preserved as an opaque blob on
     * restore and exported from the blob; with one, the participant
     * store is canonical and stale blobs are suppressed. Demo
     * export/import never calls participants.
     */
    backupParticipants: List<BackupParticipant> = emptyList(),
) : KnowlyRepository {

    private val participantsBySection: Map<BackupSection, BackupParticipant> =
        backupParticipants.associateBy { it.section }.also { bySection ->
            require(bySection.size == backupParticipants.size) {
                "duplicate backup participant section"
            }
        }

    private val applier = ImportApplier(database, clock)
    private val writeMutex = Mutex()

    /**
     * Last preserved-checkpoint counts by exact blob text. The
     * structured-library flow re-emits on course/module/sheet
     * writes that leave the preserved blob untouched; recounting
     * would strict-parse every lesson/module/assessment exam-grade
     * question again. Benign race: concurrent recounts agree.
     */
    @Volatile
    private var checkpointCountsCache:
        Pair<String?, Map<Pair<String, String>, Int>>? = null

    private fun checkpointExamCounts(
        blobJson: String?,
    ): Map<Pair<String, String>, Int> {
        checkpointCountsCache?.let { (cachedBlob, counts) ->
            if (cachedBlob == blobJson) return counts
        }
        val counts = preservedCheckpointExamCounts(blobJson)
        checkpointCountsCache = blobJson to counts
        return counts
    }

    /**
     * Read the preserved JSON for [generationId] through the
     * shadow-row flip: the DAO transaction proves or repairs
     * P3 shadow-row parity against the blob (pre-v7 generations
     * gain rows lazily) and returns the JSON reassembled from
     * the rows in entry-index order when parity is proven, the
     * blob text exactly as stored otherwise (see
     * SettingsDao.preservedBlobJsonBackfillingShadows). The
     * blob is still dual-written and remains the fallback
     * authority — it is not dropped — so entry-for-entry the
     * result equals the blob; only text formatting compacts.
     * Absent-blob pools resolve from whichever only copy
     * remains: a self-consistent quarantine row verbatim, a
     * self-consistent shadow-row set reassembled, or `[]`
     * from the presence marker; absent with none of those,
     * or a stale/self-inconsistent claim, stays absent, and
     * no read ever clears absent-blob rows. No proven-parity
     * cache: a cached proof would return blob text without
     * reading rows, which is exactly the unflipped read this
     * replaces, so every read pays blob + rows + parity
     * derivation until the blob can drop. Safe inside a
     * caller's read snapshot transaction (the check/repair
     * joins it, so rows and snapshot agree). Write paths
     * resolve through SettingsDao.preservedPoolStateForWrite
     * instead, which fails closed on untrusted claims a read
     * may simply not see. A flip
     * failure never fails the read: the pre-read blob text is
     * returned exactly as before the flip, parity stays
     * unproven, and the next read retries.
     */
    private suspend fun readPreservedBlobJson(
        generationId: String,
    ): String? {
        val blobJson = database.settingsDao().opaqueBlob(
            generationId, "state:$PRESERVED_QUESTIONS_KEY",
        )?.blobJson
        return flippedPreservedBlobJson(generationId, blobJson)
    }

    /**
     * [readPreservedBlobJson] for callers that already hold the
     * blob text (list reads, the observed-blob flow): run the
     * same prove/repair/flip transaction and return what the
     * caller should read — reassembled from shadow rows under
     * proven parity, [blobJson] itself on any mismatch or
     * failure. Callers must use the return value, not the text
     * they passed in, or their read stays unflipped.
     */
    private suspend fun flippedPreservedBlobJson(
        generationId: String,
        blobJson: String?,
    ): String? = try {
        database.settingsDao()
            .preservedBlobJsonBackfillingShadows(generationId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Blob fallback: a failed derived-row repair or row
        // read (disk full, locked DB) must not fail a read that
        // succeeded before the flip existed. The blob text the
        // caller already holds is returned exactly as stored;
        // parity stays unproven, so the next preserved read
        // retries the repair and the flip.
        blobJson
    }

    /**
     * Generations proven to need no legacy promotion; guarded by
     * [writeMutex] like every promotion check. See
     * [LegacyPromotionGate] for why generation-keying is safe.
     */
    private val legacyPromotionGate = LegacyPromotionGate()

    /**
     * Staged previews, single-use and bound to the library state they
     * were previewed against (C2). All access is serialized by
     * [writeMutex]: staging, consuming, and cancelling.
     */
    private val stagedImports = StagedImportRegistry<StagedHolder>(
        maxStaged = MAX_STAGED_IMPORTS,
    )

    private data class StagedHolder(
        val profile: AppProfile,
        val kind: ImportSourceKind,
        val staged: StagedImport,
    )

    // ------------------------------------------------------------ profiles

    override suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String?) {
        writeMutex.withLock { ensureProfileLocked(profile, demoSeedJson) }
    }

    private suspend fun ensureProfileLocked(profile: AppProfile, demoSeedJson: String? = null) {
        val pointer = applier.ensureProfile(
            profileId = profile.profileId,
            kind = profile.profileKind,
            displayName = if (profile == AppProfile.DEMO) "Demo" else "Local",
        )
        if (profile != AppProfile.DEMO) {
            promoteLegacyStructuredLocked(profile)
            return
        }
        if (demoSeedJson.isNullOrBlank()) return
        val staged = demoSeedToStagedImport(demoSeedJson)
        if (staged.decks.isEmpty()) return
        if (database.deckDao().deckCount(pointer.activeGenerationId) == 0) {
            // First run: seed the whole bundled set as a generation.
            applier.applyAsNewGeneration(staged)
        } else {
            // Existing demo install: top up seed decks added by a
            // later app version (demo grew 3 -> 6 decks 2026-12-28)
            // without touching existing decks or study state.
            // No-op once complete.
            applier.seedMissingDemoDecks(staged)
        }
    }

    private suspend fun activeGenerationId(profile: AppProfile): String? =
        database.profileDao().pointer(profile.profileId)?.activeGenerationId

    // ------------------------------------------------------------ library

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        database.profileDao().observePointer(profile.profileId)
            // Pointer bumps (library version) must not resubscribe
            // every content flow; only a generation swap may.
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf(
                        LibraryState(
                            profile = profile,
                            isDemo = profile == AppProfile.DEMO,
                        ),
                    )
                } else {
                    // Perf: LibraryState is counts + deck metadata,
                    // so never materialize deck/question/SRS payloads
                    // for it. Invalidation of any table it reads
                    // re-runs one SQL aggregate (DeckLibraryRow) plus
                    // a question COUNT, the progress row, and the
                    // preserved pool; exam-grade card
                    // state is fetched by id only when that pool is
                    // non-empty. A suspend aggregate (not a Flow DAO
                    // query) keeps due counts on a fresh clock per
                    // emission instead of the subscription time.
                    // Invalidation is table-level, so writes to other
                    // generations also re-run the (cheap) aggregate;
                    // distinctUntilChanged keeps equal states from
                    // recomposing the shell, as before.
                    database.invalidationTracker.createFlow(
                        "decks", "questions", "srs_cards",
                        "progress", *PRESERVED_POOL_TABLES,
                    )
                        .map { loadLibraryState(profile, generationId) }
                        .distinctUntilChanged()
                }
            }
            // The preserved-pool parse and the equality
            // check stay off the collector's thread (Main); the
            // queries themselves run on Room's executors.
            .flowOn(Dispatchers.Default)

    /**
     * One aggregate snapshot of [generationId]. The table reads run
     * in a single transaction; the preserved-blob parse (strict
     * validation, cached by blob text) runs after it so a first
     * parse never holds the transaction against writers. Exam-grade
     * card state is then read by id — any skew against the blob
     * snapshot self-corrects on the next invalidation, since both
     * tables are tracked.
     */
    private suspend fun loadLibraryState(
        profile: AppProfile,
        generationId: String,
    ): LibraryState {
        val snapshot = database.withTransaction {
            LibrarySnapshot(
                rows = database.deckDao()
                    .deckLibraryRows(generationId, clock()),
                totalDeckQuestions = database.questionDao()
                    .questionCount(generationId),
                progress = database.progressDao()
                    .progress(generationId)?.toModel() ?: Progress(),
                preservedBlobJson = readPreservedBlobJson(generationId),
            )
        }
        val examGrade = preservedDeckQuestions(snapshot.preservedBlobJson)
        // Exam-grade deck cards count toward Daily Review due/new
        // exactly like the original nine; only their scheduling
        // state is needed, fetched by id in chunks below SQLite's
        // bound-variable limit (999 on API 26).
        val examCards = if (examGrade.isEmpty()) {
            emptyList()
        } else {
            examGrade.map { it.question.id }.distinct()
                .chunked(EXAM_CARD_STATE_CHUNK)
                .flatMap { ids ->
                    database.srsDao()
                        .cardStatesForQuestions(generationId, ids)
                }
        }
        return buildLibraryState(
            profile = profile,
            rows = snapshot.rows,
            totalDeckQuestions = snapshot.totalDeckQuestions,
            progress = snapshot.progress,
            examGrade = examGrade,
            examCards = examCards,
            nowMs = clock(),
        )
    }

    // ------------------------------------------------------------ deck

    /**
     * Raw deck-pool reads for [generationId]/[deckId]. Must be
     * called inside a transaction: deck row, native questions,
     * card rows (when [includeCards]), and the preserved-questions
     * blob are one snapshot, so the native and preserved halves
     * of the pool can never skew across a concurrent import or
     * editor save. Null when the deck does not exist. The blob
     * parse (cached by blob text) runs after the transaction in
     * callers so a first parse never holds it against writers,
     * as in loadLibraryState.
     */
    private suspend fun readDeckSnapshot(
        generationId: String,
        deckId: String,
        includeCards: Boolean,
    ): DeckSnapshot? {
        val deck = database.deckDao().deck(generationId, deckId)
            ?: return null
        return DeckSnapshot(
            deck = deck,
            questions = database.questionDao()
                .questions(generationId, deckId),
            cards = if (includeCards) {
                database.srsDao().cardsForDeck(generationId, deckId)
            } else {
                emptyList()
            },
            preservedBlobJson = readPreservedBlobJson(generationId),
        )
    }

    /** One-transaction snapshot of the profile's active deck. */
    private suspend fun loadDeckSnapshot(
        profile: AppProfile,
        deckId: String,
        includeCards: Boolean,
    ): DeckSnapshot? = database.withTransaction {
        // Pointer inside the transaction too: an import swapping
        // generations mid-read cannot mix generations (M8).
        val generationId = activeGenerationId(profile)
            ?: return@withTransaction null
        readDeckSnapshot(generationId, deckId, includeCards)
    }

    private fun DeckSnapshot.toDeck(deckId: String): Deck =
        deck.toModel(
            questions = questions,
            cards = cards,
            preservedQuestionIds = preservedDeckQuestionIds(
                preservedDeckQuestions(preservedBlobJson),
                deckId,
            ),
        )

    override suspend fun deck(profile: AppProfile, deckId: String): Deck? =
        loadDeckSnapshot(profile, deckId, includeCards = true)
            ?.toDeck(deckId)

    override suspend fun deckQuestions(
        profile: AppProfile,
        deckId: String,
    ): List<DeckQuestion>? {
        // The unified read seam: native rows and the preserved
        // blob come from the same transaction snapshot, then
        // assemble in authored order. Card state is not read.
        val snapshot = loadDeckSnapshot(
            profile, deckId, includeCards = false,
        ) ?: return null
        return assembleDeckQuestions(
            native = snapshot.questions.map { it.toModel() },
            preserved = preservedDeckQuestions(
                snapshot.preservedBlobJson,
            ),
            deckId = deckId,
        )
    }

    override suspend fun deckPool(
        profile: AppProfile,
        deckId: String,
    ): DeckPoolSnapshot? {
        // Wider seam: deck + card state + unified pool + raw
        // preserved entries, all from the one transaction
        // snapshot loadDeckSnapshot already reads.
        val snapshot = loadDeckSnapshot(
            profile, deckId, includeCards = true,
        ) ?: return null
        // One assembly for every deckPool()/deckPools() path:
        // it narrows the whole deck-container parse to this
        // deck's exam-grade entries, so `preserved` is exactly
        // the preserved half of `questions`.
        return assembleDeckPool(
            deck = snapshot.toDeck(deckId),
            preserved = preservedDeckQuestions(
                snapshot.preservedBlobJson,
            ),
        )
    }

    override suspend fun deckPools(
        profile: AppProfile,
        deckIds: Collection<String>,
    ): Map<String, DeckPoolSnapshot> {
        val wanted = deckIds.distinct()
        if (wanted.isEmpty()) return emptyMap()
        val wantedSet = wanted.toHashSet()
        // Batch seam: generation pointer, deck rows, native
        // questions, card rows, and the preserved blob in ONE
        // transaction; the blob parses once (cached) after it.
        // Generation-wide DAO reads already exist, so no
        // per-deck query fan-out and no cross-deck skew.
        val raw = database.withTransaction {
            val generationId = activeGenerationId(profile)
                ?: return@withTransaction null
            BatchDeckSnapshot(
                decks = database.deckDao().decks(generationId)
                    .filter { it.deckId in wantedSet },
                questions = database.questionDao()
                    .questionsForGeneration(generationId)
                    .filter { it.deckId in wantedSet },
                cards = database.srsDao().cards(generationId)
                    .filter { it.deckId in wantedSet },
                preservedBlobJson = readPreservedBlobJson(generationId),
            )
        } ?: return emptyMap()
        val preservedByDeck = preservedDeckQuestions(
            raw.preservedBlobJson,
        ).groupBy { it.containerId }
        val questionsByDeck = raw.questions.groupBy { it.deckId }
        val cardsByDeck = raw.cards.groupBy { it.deckId }
        val decksById = raw.decks.associateBy { it.deckId }
        return buildMap {
            for (deckId in wanted) {
                val entity = decksById[deckId] ?: continue
                val questionRows = questionsByDeck[deckId].orEmpty()
                val preserved = preservedByDeck[deckId].orEmpty()
                put(
                    deckId,
                    assembleDeckPool(
                        deck = entity.toModel(
                            questions = questionRows,
                            cards = cardsByDeck[deckId].orEmpty(),
                            preservedQuestionIds =
                                preservedDeckQuestionIds(
                                    preserved, deckId,
                                ),
                        ),
                        preserved = preserved,
                    ),
                )
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?> =
        database.profileDao().observePointer(profile.profileId)
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf<Deck?>(null)
                } else {
                    // Invalidation + one-transaction snapshot (the
                    // observeLibrary pattern), not a combine of
                    // per-table flows: a write touching questions
                    // and the preserved blob together can never
                    // emit a transient mix of the two states.
                    // Pool membership is part of deck state, so
                    // the preserved-pool tables are tracked
                    // alongside decks, questions, and srs_cards;
                    // invalidation is table-level, so unrelated
                    // writes re-read the snapshot and
                    // distinctUntilChanged suppresses equal decks.
                    database.invalidationTracker.createFlow(
                        "decks", "questions", "srs_cards",
                        *PRESERVED_POOL_TABLES,
                    )
                        .map {
                            database.withTransaction {
                                readDeckSnapshot(
                                    generationId, deckId,
                                    includeCards = true,
                                )
                            }?.toDeck(deckId)
                        }
                        .distinctUntilChanged()
                }
            }
            // Payload parsing in toModel stays off Main.
            .flowOn(Dispatchers.Default)

    /**
     * Live exam-grade ids for deck detail. Tracks only what
     * the set depends on — the deck row (existence) and the
     * preserved-pool tables — instead of piggybacking on
     * [observeDeck], whose distinct-suppressed [Deck] can stay
     * equal across a preserved-only edit and would leave the
     * detail counts/practice entry stale. Deck row + pool are
     * read in one transaction (a concurrent replace/import can
     * never pair a deck from one state with a pool from
     * another); the pool parse is the cached
     * [preservedDeckQuestions], so unrelated table writes only
     * re-read the row/pool and [distinctUntilChanged]
     * suppresses equal sets before they can recompose readers.
     * A missing deck or generation reads as the empty set.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeDeckExamGradeIds(
        profile: AppProfile,
        deckId: String,
    ): Flow<Set<QuestionId>> =
        database.profileDao().observePointer(profile.profileId)
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf<Set<QuestionId>>(emptySet())
                } else {
                    database.invalidationTracker.createFlow(
                        "decks", *PRESERVED_POOL_TABLES,
                    )
                        .map {
                            // Null covers both "deck missing"
                            // and "no preserved pool": either
                            // way the id set is empty.
                            val blobJson = database.withTransaction {
                                if (
                                    database.deckDao().deck(
                                        generationId, deckId,
                                    ) == null
                                ) {
                                    null
                                } else {
                                    readPreservedBlobJson(generationId)
                                }
                            }
                            examGradeIdsOf(
                                preservedDeckQuestions(blobJson),
                                deckId,
                            )
                        }
                        .distinctUntilChanged()
                }
            }
            // Blob parsing stays off the collector's thread.
            .flowOn(Dispatchers.Default)

    /**
     * Lossless editor save. Validation first (nothing written on
     * refusal), existence checked under the write mutex, then the
     * edit is staged as a same-id deck replace and applied through
     * the import applier's recovery-snapshot path: the pre-edit
     * generation becomes the recovery point, study state merges by
     * question id (orphans retained), and the preserving deck merge
     * keeps colour/labels/linked modules/favourite/learning path/
     * unknown payload fields. Question payloads overlay the stored
     * payload so unknown question fields survive too.
     */
    override suspend fun updateDeck(
        profile: AppProfile,
        deckId: String,
        update: DeckContentUpdate,
    ): DeckUpdateResult = withContext(Dispatchers.Default) {
        // Validation serializes + parses the whole deck; keep it off
        // the caller's (possibly main) thread like previewImport.
        val problems = validateDeckContentUpdate(update)
        if (problems.isNotEmpty()) {
            return@withContext DeckUpdateResult.Invalid(problems)
        }
        writeMutex.withLock {
            if (profile == AppProfile.DEMO) {
                return@withLock DeckUpdateResult.DemoReadOnly
            }
            ensureProfileLocked(profile)
            val generationId = activeGenerationId(profile)
                ?: return@withLock DeckUpdateResult.NotFound
            if (database.deckDao().deck(generationId, deckId) == null) {
                return@withLock DeckUpdateResult.NotFound
            }
            val existingPayloads = database.questionDao()
                .questions(generationId, deckId)
                .associate { it.questionId to it.payloadJson }
            val staged = deckContentUpdateToStagedImport(
                deckId = deckId,
                update = update,
                profileId = profile.profileId,
                existingQuestionPayloads = existingPayloads,
            )
            when (val result = applier.applyDecksIntoActiveGeneration(staged)) {
                is ImportApplyResult.Failure ->
                    DeckUpdateResult.Failed(result.report.problems)
                is ImportApplyResult.Success -> {
                    val updated = deck(profile, deckId)
                    if (updated == null) {
                        DeckUpdateResult.Failed(
                            listOf("Deck $deckId vanished during update."),
                        )
                    } else {
                        DeckUpdateResult.Updated(
                            deck = updated,
                            preservedCards = result.report.preservedCards,
                            retainedOrphanCards =
                                result.report.retainedOrphanCards,
                            recoveryGenerationId =
                                result.report.recoveryGenerationId,
                        )
                    }
                }
            }
        }
    }

    private fun DeckEntity.toModel(
        questions: List<QuestionEntity>,
        cards: List<SrsCardEntity>,
        preservedQuestionIds: Set<String>,
    ): Deck {
        val payload = parseJsonObjectOrNull(payloadJson)
        // Card state covers the whole pool (native ∪ preserved
        // exam-grade); orphan rows stay excluded. See DeckCardState.
        val cardState = deckCardState(
            cards = cards,
            nativeQuestionIds = questions.map { it.questionId }.toSet(),
            preservedQuestionIds = preservedQuestionIds,
        )
        return Deck(
            id = DeckId(deckId),
            title = title,
            subject = subject,
            description = description,
            color = colorToken ?: payload?.stringOrNull("color") ?: "",
            tags = parseJsonObjectOrNull("""{"tags":$tagsJson}""")?.stringList("tags")
                ?: emptyList(),
            createdAtMs = createdAtMs,
            lastStudiedAtMs = lastStudiedAtMs,
            favorite = favorite,
            isSTEM = isStem,
            needsEquations = needsEquations,
            needsGraphs = needsGraphs,
            questions = questions.map { it.toModel() },
            masteredIds = cardState.masteredIds,
            bookmarks = cardState.bookmarks,
            suspended = cardState.suspended,
            notes = cardState.notes,
            srs = cardState.srs,
            labelIds = payload?.stringList("labelIds") ?: emptyList(),
            linkedModuleIds = payload?.stringList("linkedModuleIds") ?: emptyList(),
        )
    }

    // ------------------------------------------------------------ review

    /**
     * Deck merge (web deck-tools): plan from the stored source
     * decks, then one applier swap deletes the sources and inserts
     * the merged deck, so the pre-merge library is the recovery
     * generation. See DeckToolsStaging for the carriage rules.
     */
    override suspend fun mergeDecks(
        profile: AppProfile,
        deckIds: List<String>,
        title: String,
        subject: String,
    ): DeckToolsResult = withContext(Dispatchers.Default) {
        val distinctIds = deckIds.distinct()
        if (distinctIds.size < 2) {
            return@withContext DeckToolsResult.Invalid(
                listOf("Merge needs at least two decks."),
            )
        }
        writeMutex.withLock {
            if (profile == AppProfile.DEMO) {
                return@withLock DeckToolsResult.DemoReadOnly
            }
            ensureProfileLocked(profile)
            val loaded = loadDeckToolsSources(profile, distinctIds)
                ?: return@withLock DeckToolsResult.NotFound
            if (!loaded.preservedPoolRewritable) {
                return@withLock DeckToolsResult.Invalid(
                    listOf(PRESERVED_POOL_DAMAGED_MESSAGE),
                )
            }
            val plan = planDeckMerge(
                profileId = profile.profileId,
                sources = loaded.sources,
                title = title,
                subject = subject,
                newDeckId = "deck-" + UUID.randomUUID().toString(),
                nowMs = clock(),
                deckCount = loaded.deckCount,
                preservedPool = loaded.preservedPool,
            ) ?: return@withLock DeckToolsResult.Invalid(
                listOf("Merge needs at least two decks."),
            )
            applyDeckToolsPlan(plan)
        }
    }

    /**
     * Deck split (web deck-tools): same swap as [mergeDecks], with
     * the pieces planned from the one source deck. Refused when
     * fewer than two non-empty pieces would result.
     */
    override suspend fun splitDeck(
        profile: AppProfile,
        deckId: String,
        mode: io.github.frxdwashere.knowly.core.domain.DeckSplitMode,
        size: Double,
        pickedTags: List<String>,
    ): DeckToolsResult = withContext(Dispatchers.Default) {
        writeMutex.withLock {
            if (profile == AppProfile.DEMO) {
                return@withLock DeckToolsResult.DemoReadOnly
            }
            ensureProfileLocked(profile)
            val loaded = loadDeckToolsSources(profile, listOf(deckId))
                ?: return@withLock DeckToolsResult.NotFound
            if (!loaded.preservedPoolRewritable) {
                return@withLock DeckToolsResult.Invalid(
                    listOf(PRESERVED_POOL_DAMAGED_MESSAGE),
                )
            }
            val plan = planDeckSplit(
                profileId = profile.profileId,
                source = loaded.sources.single(),
                mode = mode,
                size = size,
                pickedTags = pickedTags,
                newDeckId = { "deck-" + UUID.randomUUID().toString() },
                preservedPool = loaded.preservedPool,
            ) ?: return@withLock DeckToolsResult.Invalid(
                listOf("This deck cannot be split into two or more decks."),
            )
            applyDeckToolsPlan(plan)
        }
    }

    private data class LoadedDeckToolsSources(
        val sources: List<DeckToolsSource>,
        val deckCount: Int,
        val preservedPool: PreservedPoolState,
    ) {
        /**
         * Whether merge/split may rewrite the pool whole:
         * absent, array, and blank pools may; an untrusted
         * pool or a present corrupt/non-array pool may not
         * (its entries cannot be re-homed, and replacing it
         * would destroy them — DeckToolsStaging refuses the
         * same states; this check only names the refusal).
         */
        val preservedPoolRewritable: Boolean
            get() = when (val pool = preservedPool) {
                PreservedPoolState.Absent -> true
                is PreservedPoolState.Present -> {
                    val reason =
                        preservedBlobQuarantineReason(pool.json)
                    reason == null ||
                        reason ==
                        PreservedBlobQuarantineReason.BLANK
                }
                is PreservedPoolState.Untrusted -> false
            }
    }

    /**
     * Load the stored rows a merge/split plan needs, in [deckIds]
     * order, as one snapshot. Null when any deck is missing — the
     * operation then writes nothing.
     */
    private suspend fun loadDeckToolsSources(
        profile: AppProfile,
        deckIds: List<String>,
    ): LoadedDeckToolsSources? {
        val snapshot = database.withTransaction {
            val generationId = activeGenerationId(profile)
                ?: return@withTransaction null
            val rows = deckIds.map { deckId ->
                val entity = database.deckDao().deck(generationId, deckId)
                    ?: return@withTransaction null
                Triple(
                    entity,
                    database.questionDao().questions(generationId, deckId),
                    database.srsDao().cardsForDeck(generationId, deckId),
                )
            }
            LoadedDeckToolsSources(
                sources = rows.map { (entity, questions, cards) ->
                    DeckToolsSource(
                        deck = entity.toModel(
                            questions = questions,
                            cards = cards,
                            preservedQuestionIds = emptySet(),
                        ),
                        payloadJson = entity.payloadJson,
                        questionPayloads = questions.associate {
                            it.questionId to it.payloadJson
                        },
                        cards = cards.map { card ->
                            StagedSrsCard(
                                deckId = card.deckId,
                                questionId = card.questionId,
                                ease = card.ease,
                                intervalDays = card.intervalDays,
                                dueAtMs = card.dueAtMs,
                                reps = card.reps,
                                lapses = card.lapses,
                                lastReviewedAtMs = card.lastReviewedAtMs,
                                streak = card.streak,
                                suspended = card.suspended,
                                bookmarked = card.bookmarked,
                                mastered = card.mastered,
                                note = card.note,
                                payloadJson = card.payloadJson,
                            )
                        },
                        sortIndex = entity.sortIndex,
                    )
                },
                deckCount = database.deckDao().deckCount(generationId),
                // Write-path resolution, not the flipped read:
                // an untrusted pool must refuse the plan, not
                // read as an empty pool the rewrite clobbers.
                preservedPool = database.settingsDao()
                    .preservedPoolStateForWrite(generationId),
            )
        }
        return snapshot
    }

    /** Apply a planned merge/split through the applier swap. */
    private suspend fun applyDeckToolsPlan(
        plan: DeckToolsPlan,
    ): DeckToolsResult =
        when (
            val result = applier.applyDecksIntoActiveGeneration(
                staged = plan.staged,
                removeDeckIds = plan.removeDeckIds,
                extraCards = plan.extraCards,
                replacePreservedBlobJson = plan.preservedBlobJson,
            )
        ) {
            is ImportApplyResult.Failure ->
                DeckToolsResult.Failed(result.report.problems)
            is ImportApplyResult.Success -> DeckToolsResult.Done(
                newDeckIds = plan.newDeckIds,
                recoveryGenerationId = result.report.recoveryGenerationId,
            )
        }

    /**
     * Daily Review queue over all 29 types: overdue cards first
     * (uncapped, oldest due first), then new cards up to the shared
     * [newCap] — preserved exam-grade deck questions compete for the
     * same new-card budget as the original nine, never a second
     * allowance. Suspended excluded from both halves.
     */
    override suspend fun reviewQueue(
        profile: AppProfile,
        nowMs: Long,
        newCap: Int,
    ): List<ReviewItem> = database.withTransaction {
        val generationId = activeGenerationId(profile)
            ?: return@withTransaction emptyList()
        val decks = database.deckDao().decks(generationId)
        val deckById = decks.associateBy { it.deckId }
        val questions = database.questionDao().questionsForGeneration(generationId)
        val cardByKey = database.srsDao().cards(generationId)
            .associateBy { it.deckId to it.questionId }
        val blob = readPreservedBlobJson(generationId)
        val examGrade = preservedDeckQuestions(blob)

        data class Candidate(
            val deckId: String,
            val questionId: String,
            val card: SrsCardEntity?,
            val deckSort: Int,
            val sortIndex: Int,
            val item: (Boolean) -> ReviewItem,
        )

        val nine = questions.mapNotNull { question ->
            val deck = deckById[question.deckId] ?: return@mapNotNull null
            val card = cardByKey[question.deckId to question.questionId]
            Candidate(
                deckId = question.deckId,
                questionId = question.questionId,
                card = card,
                deckSort = deck.sortIndex,
                sortIndex = question.sortIndex,
            ) { isNew ->
                ReviewItem(
                    deckId = question.deckId,
                    deckTitle = deck.title,
                    question = question.toModel(),
                    srs = if (isNew) null else card?.toSrsCard(),
                    isNew = isNew,
                )
            }
        }
        // Exam-grade cards sort after the deck's nine-type cards
        // (sortIndex offset), in preserved order within the deck.
        val exam = examGrade.mapIndexedNotNull { index, preserved ->
            val deck = deckById[preserved.containerId]
                ?: return@mapIndexedNotNull null
            val card = cardByKey[preserved.containerId to preserved.question.id]
            Candidate(
                deckId = preserved.containerId,
                questionId = preserved.question.id,
                card = card,
                deckSort = deck.sortIndex,
                sortIndex = EXAM_GRADE_SORT_OFFSET + index,
            ) { isNew ->
                ReviewItem(
                    deckId = preserved.containerId,
                    deckTitle = deck.title,
                    examQuestion = preserved.question,
                    srs = if (isNew) null else card?.toSrsCard(),
                    isNew = isNew,
                )
            }
        }
        val candidates = nine + exam
        val overdue = candidates
            .filter { candidate ->
                val card = candidate.card
                card != null && !card.isFlagOnly() && !card.suspended &&
                    card.dueAtMs <= nowMs
            }
            .sortedWith(
                compareBy<Candidate> { it.card!!.dueAtMs }
                    .thenBy { it.deckSort }
                    .thenBy { it.sortIndex }
                    .thenBy { it.deckId }
                    .thenBy { it.questionId },
            )
        val fresh = candidates
            .filter { candidate ->
                val card = candidate.card
                (card == null || card.isFlagOnly()) && card?.suspended != true
            }
            .sortedWith(
                compareBy<Candidate> { it.deckSort }
                    .thenBy { it.sortIndex }
                    .thenBy { it.deckId }
                    .thenBy { it.questionId },
            )
            .take(newCap.coerceAtLeast(0))

        overdue.map { it.item(false) } + fresh.map { it.item(true) }
    }

    // Perf: the preserved blob is re-parsed (strict exam validation
    // per question) only when its text actually changes; library
    // emissions for notes/bookmarks/SRS writes reuse the parse.
    private var preservedCacheBlob: String? = null
    private var preservedCache: List<PreservedExamQuestion> = emptyList()

    @Synchronized
    private fun preservedDeckQuestions(
        blobJson: String?,
    ): List<PreservedExamQuestion> {
        if (blobJson == preservedCacheBlob) return preservedCache
        val parsed = parsePreservedExamQuestions(blobJson, container = "deck")
        preservedCacheBlob = blobJson
        preservedCache = parsed
        return parsed
    }

    // ------------------------------------------------------------ search

    override suspend fun search(
        profile: AppProfile,
        query: String,
    ): List<SearchResult> = database.withTransaction {
        val matchQuery = SearchQuery.buildMatchQuery(query)
            ?: return@withTransaction emptyList()
        val generationId = activeGenerationId(profile)
            ?: return@withTransaction emptyList()
        val candidates = database.searchDao().search(
            generationId = generationId,
            profileId = profile.profileId,
            matchQuery = matchQuery,
            limit = SEARCH_CANDIDATE_LIMIT,
        )
        val deckTitles = database.deckDao().decks(generationId)
            .associate { it.deckId to it.title }
        // Preserved exam-grade deck questions have no FTS document
        // (they live in the opaque blob, not the questions table);
        // merge query-time hits so their prompt text is findable
        // and reranked on the same scale. FTS wins a docId tie.
        val preservedBlob = readPreservedBlobJson(generationId)
        val examHits = examGradeSearchHits(
            preserved = preservedDeckQuestions(preservedBlob),
            deckTitles = deckTitles,
            rawQuery = query,
        )
        val hits = candidates.map { doc ->
            SearchHit(
                docId = doc.docId,
                entityKind = doc.entityKind,
                deckId = doc.deckId,
                questionId = doc.questionId,
                title = doc.title,
                subtitle = doc.subtitle,
                titleShadow = doc.titleShadow,
                tagsShadow = doc.tagsShadow,
                bodyShadow = doc.bodyShadow,
            )
        }
        val ftsDocIds = hits.mapTo(HashSet()) { it.docId }
        SearchReranker.rerank(
            hits + examHits.filter { it.docId !in ftsDocIds },
            query,
        )
            .take(SEARCH_RESULT_LIMIT)
            .map { scored ->
                SearchResult(
                    deckId = scored.hit.deckId,
                    deckTitle = deckTitles[scored.hit.deckId] ?: scored.hit.title,
                    questionId = scored.hit.questionId,
                    title = scored.hit.title,
                    subtitle = scored.hit.subtitle,
                )
            }
    }

    // ------------------------------------------------------------ import

    override suspend fun previewImport(
        profile: AppProfile,
        fileName: String,
        text: String,
    ): ImportPreview = withContext(Dispatchers.Default) {
        // Parsing a 10-64 MiB file must never run on the main thread (N1).
        previewImportOnWorker(profile, fileName, text)
    }

    private suspend fun previewImportOnWorker(
        profile: AppProfile,
        fileName: String,
        text: String,
    ): ImportPreview {
        if (profile == AppProfile.DEMO) {
            return ImportPreview(
                id = newPreviewId(),
                kind = ImportSourceKind.UNKNOWN,
                title = fileName,
                report = ValidationReport(
                    errors = listOf(
                        ValidationError(
                            ContractCodes.UNKNOWN_IMPORT_KIND,
                            "$",
                            "The demo profile cannot import. Exit demo to import " +
                                "into your own library.",
                        ),
                    ),
                ),
            )
        }

        val backupResult = BackupParser.parse(text)
        val backup = backupResult.backup
        val looksLikeBackup = backup != null ||
            parseJsonObjectOrNull(text)?.stringOrNull("kind") == "knowly-backup"
        if (looksLikeBackup) {
            if (backup == null || !backupResult.report.isValid) {
                return ImportPreview(
                    id = newPreviewId(),
                    kind = ImportSourceKind.BACKUP_V2,
                    title = fileName,
                    report = backupResult.report,
                    replacesLibrary = true,
                )
            }
            val staged = parsedBackupToStagedImport(backup, profile.profileId)
            return stagePreview(
                profile = profile,
                kind = ImportSourceKind.BACKUP_V2,
                staged = staged,
                title = backup.preview.owner.ifBlank { fileName },
                report = backupResult.report,
                repairs = backup.repairs,
                replacesLibrary = true,
            )
        }

        // Lenient import (Fred ruling): existing content with missing
        // or null whyCorrect imports with warnings/repairs; strict
        // generator validation stays available via StrictImportParser.
        val strict = LenientImportParser.parse(text)
        return when (strict.kind) {
            ImportKind.DECK, ImportKind.QUESTION_PACK -> {
                val dto = strict.deck
                if (dto == null || !strict.report.isValid) {
                    ImportPreview(
                        id = newPreviewId(),
                        kind = ImportSourceKind.DECK_JSON,
                        title = fileName,
                        report = strict.report,
                    )
                } else {
                    val staged = deckDtoToStagedImport(dto, profile.profileId, clock())
                    stagePreview(
                        profile = profile,
                        kind = ImportSourceKind.DECK_JSON,
                        staged = staged,
                        title = dto.title,
                        report = strict.report,
                        repairs = null,
                        replacesLibrary = false,
                    )
                }
            }
            ImportKind.MODULE, ImportKind.COURSE, ImportKind.CHEAT_SHEET -> {
                val structuredKind = when (strict.kind) {
                    ImportKind.MODULE -> StructuredKind.MODULE
                    ImportKind.COURSE -> StructuredKind.COURSE
                    else -> StructuredKind.CHEAT_SHEET
                }
                val title = when (strict.kind) {
                    ImportKind.MODULE -> strict.module?.title ?: fileName
                    ImportKind.COURSE -> strict.course?.title ?: fileName
                    else -> strict.cheatSheet?.title ?: fileName
                }
                if (!strict.report.isValid) {
                    ImportPreview(
                        id = newPreviewId(),
                        kind = ImportSourceKind.DECK_JSON,
                        title = title,
                        structuredKind = structuredKind,
                        report = strict.report,
                    )
                } else {
                    val imported = when (strict.kind) {
                        ImportKind.MODULE ->
                            moduleDtoToStructuredImport(strict.module!!, clock())
                        ImportKind.COURSE ->
                            courseDtoToStructuredImport(strict.course!!, clock())
                        else ->
                            cheatSheetDtoToStructuredImport(strict.cheatSheet!!, clock())
                    }
                    val staged = StagedImport(
                        profileId = profile.profileId,
                        profileKind = ProfileKind.LOCAL,
                        source = io.github.frxdwashere.knowly.data.library
                            .generation.GenerationSource.DECK_IMPORT,
                        questions = imported.questions,
                        structured = imported.structured,
                        structuredDroppedEntries = imported.droppedEntries,
                        opaqueBlobs = preservedBlob(
                            imported.preservedExamQuestions,
                        ),
                    )
                    stagePreview(
                        profile = profile,
                        kind = ImportSourceKind.DECK_JSON,
                        staged = staged,
                        title = title,
                        report = strict.report,
                        repairs = null,
                        replacesLibrary = false,
                        structuredKind = structuredKind,
                    )
                }
            }
            ImportKind.EXAM -> {
                val exam = strict.exam
                if (exam == null || !strict.report.isValid) {
                    ImportPreview(
                        id = newPreviewId(),
                        kind = ImportSourceKind.DECK_JSON,
                        title = exam?.title ?: fileName,
                        report = strict.report,
                    )
                } else {
                    val staged = StagedImport(
                        profileId = profile.profileId,
                        profileKind = ProfileKind.LOCAL,
                        source = io.github.frxdwashere.knowly.data.library
                            .generation.GenerationSource.DECK_IMPORT,
                        properExams = listOf(exam),
                    )
                    stagePreview(
                        profile = profile,
                        kind = ImportSourceKind.DECK_JSON,
                        staged = staged,
                        title = exam.title,
                        report = strict.report,
                        repairs = null,
                        replacesLibrary = false,
                    )
                }
            }
            ImportKind.SELECTION -> {
                // Web multi-select bulk export (PR #97): every entry
                // validated all-or-nothing by the parser; stage them
                // as one merged import so preview/apply stay atomic.
                if (!strict.report.isValid || strict.items.isEmpty()) {
                    ImportPreview(
                        id = newPreviewId(),
                        kind = ImportSourceKind.DECK_JSON,
                        title = fileName,
                        report = strict.report,
                    )
                } else {
                    val now = clock()
                    var decks = emptyList<StagedDeck>()
                    var questions = emptyList<StagedQuestion>()
                    var structured = StagedStructuredContent()
                    var exams = emptyList<Exam>()
                    var dropped = 0
                    var preserved =
                        emptyList<kotlinx.serialization.json.JsonObject>()
                    for ((index, item) in strict.items.withIndex()) {
                        when {
                            item.deck != null -> {
                                val stagedDeck = deckDtoToStagedImport(
                                    item.deck!!, profile.profileId, now,
                                )
                                decks = decks + stagedDeck.decks
                                questions = questions + stagedDeck.questions
                                preserved = preserved +
                                    item.deck!!.preservedExamQuestions
                                        .map { raw ->
                                            io.github.frxdwashere.knowly
                                                .data.library.mapping
                                                .preservedEntry(
                                                    "deck",
                                                    stagedDeck.decks
                                                        .first().deckId,
                                                    raw,
                                                )
                                        }
                            }
                            item.module != null ||
                                item.course != null ||
                                item.cheatSheet != null -> {
                                val imported = when {
                                    item.module != null ->
                                        moduleDtoToStructuredImport(
                                            item.module!!, now, index,
                                        )
                                    item.course != null ->
                                        courseDtoToStructuredImport(
                                            item.course!!, now, index,
                                        )
                                    else ->
                                        cheatSheetDtoToStructuredImport(
                                            item.cheatSheet!!, now, index,
                                        )
                                }
                                questions = questions + imported.questions
                                dropped += imported.droppedEntries
                                preserved = preserved +
                                    imported.preservedExamQuestions
                                val add = imported.structured
                                structured = StagedStructuredContent(
                                    courses = structured.courses + add.courses,
                                    courseSources = structured.courseSources +
                                        add.courseSources,
                                    courseModules = structured.courseModules +
                                        add.courseModules,
                                    lessons = structured.lessons + add.lessons,
                                    assessments = structured.assessments +
                                        add.assessments,
                                    modules = structured.modules + add.modules,
                                    blocks = structured.blocks + add.blocks,
                                    cheatSheets = structured.cheatSheets +
                                        add.cheatSheets,
                                    cheatSections = structured.cheatSections +
                                        add.cheatSections,
                                    cheatPoints = structured.cheatPoints +
                                        add.cheatPoints,
                                    courseProgress = structured.courseProgress +
                                        add.courseProgress,
                                    lessonProgress = structured.lessonProgress +
                                        add.lessonProgress,
                                    moduleProgress = structured.moduleProgress +
                                        add.moduleProgress,
                                    questionStats = structured.questionStats +
                                        add.questionStats,
                                    assessmentResults =
                                        structured.assessmentResults +
                                            add.assessmentResults,
                                    checkpointSrs = structured.checkpointSrs +
                                        add.checkpointSrs,
                                )
                            }
                            item.exam != null -> exams = exams + item.exam!!
                        }
                    }
                    val staged = StagedImport(
                        profileId = profile.profileId,
                        profileKind = ProfileKind.LOCAL,
                        source = io.github.frxdwashere.knowly.data.library
                            .generation.GenerationSource.DECK_IMPORT,
                        decks = decks,
                        questions = questions,
                        structured = structured,
                        structuredDroppedEntries = dropped,
                        properExams = exams,
                        opaqueBlobs = preservedBlob(preserved),
                    )
                    val label = when (strict.selectionKind) {
                        "deck" -> "decks"
                        "course" -> "courses"
                        "module" -> "modules"
                        "cheat-sheet" -> "cheat sheets"
                        "exam" -> "exams"
                        else -> "items"
                    }
                    stagePreview(
                        profile = profile,
                        kind = ImportSourceKind.DECK_JSON,
                        staged = staged,
                        title = "${strict.items.size} $label",
                        report = strict.report,
                        repairs = null,
                        replacesLibrary = false,
                    )
                }
            }
            null -> ImportPreview(
                id = newPreviewId(),
                kind = ImportSourceKind.UNKNOWN,
                title = fileName,
                report = strict.report,
            )
        }
    }

    /**
     * Stage a validated import bound to the current library state
     * (C2) and compute its preservation/collision impact (C1) from the
     * same snapshot, all under the write mutex.
     */
    private suspend fun stagePreview(
        profile: AppProfile,
        kind: ImportSourceKind,
        staged: StagedImport,
        title: String,
        report: ValidationReport,
        repairs: io.github.frxdwashere.knowly.core.contracts.RepairSummary?,
        replacesLibrary: Boolean,
        structuredKind: StructuredKind? = null,
    ): ImportPreview = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val staged = if (replacesLibrary) {
            staged
        } else {
            adjustStructuredForExisting(profile, staged)
        }
        val pointer = database.profileDao().pointer(profile.profileId)
        val existing = existingDeckStates(pointer?.activeGenerationId)
        val impact = computeImportImpact(staged, existing, replacesLibrary)
        val previewId = newPreviewId()
        stagedImports.stage(
            previewId = previewId,
            holder = StagedHolder(profile, kind, staged),
            binding = StagedImportRegistry.Binding(
                profileId = profile.profileId,
                generationId = pointer?.activeGenerationId,
                libraryVersion = pointer?.libraryVersion ?: 0L,
            ),
        )
        val effectiveReport = if (staged.structuredDroppedEntries > 0) {
            report.copy(
                warnings = report.warnings + ValidationError(
                    ContractCodes.UNKNOWN_IMPORT_KIND,
                    "$",
                    "${staged.structuredDroppedEntries} damaged structured " +
                        "entr" + if (staged.structuredDroppedEntries == 1) {
                            "y was"
                        } else {
                            "ies were"
                        } + " dropped during tolerant import.",
                ),
            )
        } else {
            report
        }
        ImportPreview(
            id = previewId,
            kind = kind,
            title = title,
            deckCount = staged.decks.size,
            // Preserved exam-grade questions ride in the staged
            // opaque blob, not staged.questions; count the ones
            // that validate (the ones that will actually land).
            questionCount = staged.questions.size +
                staged.properExams.sumOf { it.questions.size } +
                parsePreservedExamQuestions(
                    staged.opaqueBlobs.firstOrNull {
                        it.blobKey == "state:$PRESERVED_QUESTIONS_KEY"
                    }?.blobJson,
                ).size,
            structuredKind = structuredKind,
            courseCount = staged.structured.courses.size,
            moduleCount = staged.structured.modules.size,
            cheatSheetCount = staged.structured.cheatSheets.size,
            examCount = staged.properExams.size,
            duplicateDeckIds = impact.replacedDeckIds,
            report = effectiveReport,
            repairs = repairs,
            replacesLibrary = replacesLibrary,
            impact = impact,
            examAttemptCount =
                staged.backupSections?.studySystems?.examAttempts?.size ?: 0,
            learningPathCount =
                staged.backupSections?.studySystems?.learningPaths?.size ?: 0,
            achievementUnlockCount = staged.backupSections
                ?.studySystems?.achievementUnlocks?.size ?: 0,
            focusBlockCount =
                staged.backupSections?.studySystems?.focusBlocks?.size ?: 0,
            journalEntryCount =
                staged.backupSections?.productivity?.journal?.size ?: 0,
            notebookCount =
                staged.backupSections?.notebooks?.notebookCount ?: 0,
            notebookPageCount =
                staged.backupSections?.notebooks?.pageCount ?: 0,
            droppedBackupEntries =
                staged.backupSections?.droppedEntries ?: 0,
            studySystemsPresent =
                staged.backupSections?.studySystemsPresent ?: false,
            properExamAttemptCount = staged.properExamAttempts.size,
            properExamsPresent =
                staged.backupSections?.properExamsPresent ?: false,
        )
    }

    /** Existing deck/question/card snapshot for preview impact. */
    private suspend fun existingDeckStates(
        generationId: String?,
    ): List<ExistingDeckState> {
        if (generationId == null) return emptyList()
        val decks = database.deckDao().decks(generationId)
        val questionIds = database.questionDao().questionsForGeneration(generationId)
            .groupBy({ it.deckId }, { it.questionId })
            .mapValues { it.value.toSet() }
        val cards = database.srsDao().cards(generationId).groupBy { it.deckId }
        return decks.map { deck ->
            ExistingDeckState(
                deckId = deck.deckId,
                title = deck.title,
                questionIds = questionIds[deck.deckId].orEmpty(),
                cards = cards[deck.deckId].orEmpty().map { card ->
                    StagedSrsCard(
                        deckId = card.deckId,
                        questionId = card.questionId,
                        bookmarked = card.bookmarked,
                        note = card.note,
                    )
                },
            )
        }
    }

    override suspend fun confirmImport(previewId: String): ImportOutcome =
        confirmImportInternal(previewId, replaceDeckId = null)

    override suspend fun confirmImportReplacing(
        previewId: String,
        replaceDeckId: String,
    ): ImportOutcome = confirmImportInternal(previewId, replaceDeckId)

    private suspend fun confirmImportInternal(
        previewId: String,
        replaceDeckId: String?,
    ): ImportOutcome =
        writeMutex.withLock {
            // Consume the preview atomically inside the mutex, before
            // applying (C2): a concurrent/double confirm finds it gone,
            // a stale preview is rejected, and a failed or
            // unknown-outcome confirm cannot be retried with the same
            // id — the user re-previews against current state.
            val binding = stagedImports.bindingOf(previewId)
                ?: return@withLock ImportOutcome(
                    success = false,
                    problems = listOf(
                        "That import preview is no longer available; " +
                            "pick the file again.",
                    ),
                )
            val pointer = database.profileDao().pointer(binding.profileId)
            val consumed = stagedImports.consume(
                previewId = previewId,
                currentProfileId = binding.profileId,
                currentGenerationId = pointer?.activeGenerationId,
                currentLibraryVersion = pointer?.libraryVersion ?: 0L,
            )
            val holder = when (consumed) {
                is StagedImportRegistry.ConsumeResult.Ready -> consumed.holder
                is StagedImportRegistry.ConsumeResult.Stale ->
                    return@withLock ImportOutcome(
                        success = false,
                        stalePreview = true,
                        problems = listOf(
                            "Your library changed since this preview; " +
                                "preview the file again before importing.",
                        ),
                    )
                is StagedImportRegistry.ConsumeResult.Missing ->
                    return@withLock ImportOutcome(
                        success = false,
                        problems = listOf(
                            "That import preview is no longer available; " +
                                "pick the file again.",
                        ),
                    )
            }
            if (holder.profile == AppProfile.DEMO) {
                return@withLock ImportOutcome(
                    success = false,
                    problems = listOf("The demo profile cannot import."),
                )
            }
            ensureProfileLocked(holder.profile)
            // Explicit replace choice for a same-title collision: the
            // incoming deck adopts the existing deck's id so the
            // applier's preservation merge applies (C1).
            val staged = if (replaceDeckId != null &&
                holder.kind == ImportSourceKind.DECK_JSON &&
                holder.staged.decks.size == 1
            ) {
                val incomingId = holder.staged.decks[0].deckId
                holder.staged.copy(
                    decks = holder.staged.decks.map {
                        it.copy(deckId = replaceDeckId)
                    },
                    questions = holder.staged.questions.map {
                        if (it.deckId == incomingId) {
                            it.copy(deckId = replaceDeckId)
                        } else {
                            it
                        }
                    },
                    srsCards = holder.staged.srsCards.map {
                        if (it.deckId == incomingId) {
                            it.copy(deckId = replaceDeckId)
                        } else {
                            it
                        }
                    },
                )
            } else {
                holder.staged
            }
            if (holder.kind == ImportSourceKind.UNKNOWN) {
                return@withLock ImportOutcome(
                    success = false,
                    problems = listOf("That file kind cannot be imported in 0.1."),
                )
            }
            // Capture pre-import external state (study history +
            // participant sections) for the recovery snapshot, and
            // stage participant replacements, before any write. A
            // capture/prepare failure aborts with the library
            // unchanged rather than restoring without a way back.
            val prepared = mutableListOf<PreparedBackupReplace>()
            try {
                val snapshot = captureExternalSnapshot(holder.profile)
                var stagedForApply = staged.copy(
                    recoveryExternalSnapshotJson = snapshot.toJsonText(),
                )
                if (holder.kind == ImportSourceKind.BACKUP_V2) {
                    stagedForApply =
                        adjustStagedForParticipants(stagedForApply)
                    prepared += prepareParticipantReplaces(
                        holder.profile,
                        stagedForApply,
                    )
                }
                val result = when (holder.kind) {
                    ImportSourceKind.BACKUP_V2 ->
                        applier.applyAsNewGeneration(stagedForApply)
                    ImportSourceKind.DECK_JSON ->
                        applier.applyDecksIntoActiveGeneration(stagedForApply)
                    ImportSourceKind.UNKNOWN -> error("unreachable")
                }
                when (result) {
                    is ImportApplyResult.Success -> {
                        try {
                            prepared.forEach { it.commit() }
                        } catch (error: Exception) {
                            rollbackAll(prepared)
                            return@withLock ImportOutcome(
                                success = false,
                                problems = listOf(
                                    "Your library was restored, but a " +
                                        "section (journal/notebooks) " +
                                        "could not be written: " +
                                        (error.message ?: "unknown error") +
                                        ". The previous library is kept " +
                                        "as a recovery generation.",
                                ),
                                recoveryGenerationId =
                                    result.report.recoveryGenerationId,
                            )
                        }
                        ImportOutcome(
                            success = true,
                            addedDecks = result.report.addedDecks,
                            replacedDecks = result.report.replacedDecks,
                            addedQuestions = result.report.addedQuestions,
                            addedCourses = result.report.addedCourses,
                            addedModules = result.report.addedModules,
                            addedCheatSheets = result.report.addedCheatSheets,
                            addedExams = result.report.addedExams,
                            preservedCards = result.report.preservedCards,
                            retainedOrphanCards =
                                result.report.retainedOrphanCards,
                            recoveryGenerationId =
                                result.report.recoveryGenerationId,
                            restoredExamAttempts =
                                result.report.restoredExamAttempts,
                            restoredProperExams =
                                result.report.restoredProperExams,
                            restoredProperExamAttempts =
                                result.report.restoredProperExamAttempts,
                            restoredJournalEntries =
                                result.report.restoredJournalEntries,
                            restoredNotebooks =
                                result.report.restoredNotebooks,
                            droppedBackupEntries =
                                result.report.droppedBackupEntries,
                        )
                    }
                    is ImportApplyResult.Failure -> {
                        rollbackAll(prepared)
                        ImportOutcome(
                            success = false,
                            problems = result.report.problems.ifEmpty {
                                listOf(
                                    "Import failed; your library is unchanged.",
                                )
                            },
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                rollbackAll(prepared)
                throw cancelled
            } catch (error: Exception) {
                rollbackAll(prepared)
                ImportOutcome(
                    success = false,
                    problems = listOf(
                        "Import failed before anything was changed: " +
                            (error.message ?: error.javaClass.simpleName),
                    ),
                )
            }
        }

    override suspend fun cancelImport(previewId: String) {
        writeMutex.withLock { stagedImports.cancel(previewId) }
    }

    override suspend fun cancelAllImports() {
        writeMutex.withLock { stagedImports.clear() }
    }

    // ------------------------------------------------------------ recovery

    override suspend fun recoveryGenerations(
        profile: AppProfile,
    ): List<GenerationInfo> {
        if (profile == AppProfile.DEMO) return emptyList()
        return applier.generations(profile.profileId)
    }

    override suspend fun setGenerationPinned(
        profile: AppProfile,
        generationId: String,
        pinned: Boolean,
    ): Boolean {
        if (profile == AppProfile.DEMO) return false
        return writeMutex.withLock {
            applier.setGenerationPinned(profile.profileId, generationId, pinned)
        }
    }

    override suspend fun restoreGeneration(
        profile: AppProfile,
        generationId: String,
    ): Boolean {
        if (profile == AppProfile.DEMO) return false
        return writeMutex.withLock {
            ensureProfileLocked(profile)
            val targetSnapshot = database.studySystemsDao()
                .recoverySnapshot(profile.name, generationId)
                ?.let { ExternalBackupSnapshot.fromJsonText(it.payloadJson) }
            // Capture current external state first so this restore
            // is itself reversible; failure aborts the restore.
            val currentSnapshot = try {
                captureExternalSnapshot(profile)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return@withLock false
            }
            val replacedGenerationId = activeGenerationId(profile)
            val prepared = mutableListOf<PreparedBackupReplace>()
            try {
                if (targetSnapshot != null) {
                    for ((section, participant) in participantsBySection) {
                        val payload = targetSnapshot.payloadFor(section)
                            ?: continue
                        prepared += participant.prepareReplace(
                            profile,
                            payload,
                        )
                    }
                }
                val restored = applier.restoreGeneration(
                    profile.profileId,
                    generationId,
                    currentSnapshot.toJsonText(),
                )
                if (!restored) {
                    rollbackAll(prepared)
                    return@withLock false
                }
                try {
                    prepared.forEach { it.commit() }
                } catch (error: Exception) {
                    rollbackAll(prepared)
                    // Participant write failed after the swap: put
                    // the library + study history back so the three
                    // never disagree about which restore happened.
                    if (replacedGenerationId != null) {
                        applier.restoreGeneration(
                            profile.profileId,
                            replacedGenerationId,
                            targetSnapshot?.toJsonText(),
                        )
                    }
                    return@withLock false
                }
                true
            } catch (cancelled: CancellationException) {
                rollbackAll(prepared)
                throw cancelled
            } catch (error: Exception) {
                rollbackAll(prepared)
                false
            }
        }
    }

    override suspend fun pruneGenerations(profile: AppProfile): List<String> {
        if (profile == AppProfile.DEMO) return emptyList()
        return writeMutex.withLock { applier.pruneGenerations(profile.profileId) }
    }

    override suspend fun eraseLocalProfile(profile: AppProfile): Boolean {
        if (profile == AppProfile.DEMO) return false
        return writeMutex.withLock {
            // A staged import preview holds a full copy of incoming
            // content; it must not survive the erase (#101). Only
            // this profile's previews go — another profile's staged
            // import is not the erase's to discard.
            stagedImports.clearProfile(profile.profileId)
            val dao = database.eraseDao()
            val erased = database.withTransaction {
                val ids = dao.generationIds(profile.profileId)
                if (ids.isNotEmpty()) {
                    dao.deleteSearchDocuments(ids)
                    dao.deleteAnswerHistory(ids)
                    dao.deleteSessionSummaries(ids)
                    dao.deleteSrsCards(ids)
                    dao.deleteQuestions(ids)
                    dao.deleteDecks(ids)
                    dao.deleteProgress(ids)
                    dao.deleteSettings(ids)
                    dao.deleteOpaqueBlobs(ids)
                    dao.deleteCourses(ids)
                    dao.deleteCourseSources(ids)
                    dao.deleteCourseModules(ids)
                    dao.deleteLessons(ids)
                    dao.deleteAssessments(ids)
                    dao.deleteModules(ids)
                    dao.deleteContentBlocks(ids)
                    dao.deleteCheatSheets(ids)
                    dao.deleteCheatSections(ids)
                    dao.deleteCheatPoints(ids)
                    dao.deleteCourseProgress(ids)
                    dao.deleteLessonProgress(ids)
                    dao.deleteModuleProgress(ids)
                    dao.deleteCheckpointStats(ids)
                    dao.deleteAssessmentResults(ids)
                    dao.deleteCheckpointSrs(ids)
                }
                dao.deleteSittingSnapshot(profile.name)
                dao.deleteExamAttempts(profile.name)
                dao.deleteLearningPaths(profile.name)
                dao.deleteAchievementUnlocks(profile.name)
                dao.deleteFocusBlocks(profile.name)
                dao.deleteRecoverySnapshots(profile.name)
                dao.deleteProperExams(profile.name)
                dao.deleteProperExamAttempts(profile.name)
                dao.deleteGenerations(profile.profileId)
                dao.deletePointer(profile.profileId)
                dao.deleteProfile(profile.profileId)
                // Verify absence inside the same transaction; a copy
                // left behind in ANY generation- or profile-scoped
                // table fails the erase instead of a false success
                // message.
                dao.generationCount(profile.profileId) == 0 &&
                    dao.profileResidualCount(profile.name) == 0 &&
                    (ids.isEmpty() ||
                        dao.generationResidualCount(ids) == 0)
            }
            if (!erased) return@withLock false
            // Re-bootstrap a fresh empty profile so the shell never
            // observes a dangling pointer.
            ensureProfileLocked(profile)
            true
        }
    }

    // ------------------------------------------------------------ export

    override suspend fun exportBackup(profile: AppProfile): ExportPayload? {
        // Demo never exports and participants are never called for
        // it, so demo journal/notebooks cannot leak into a backup.
        if (profile == AppProfile.DEMO) return null
        val input = writeMutex.withLock {
            ensureProfileLocked(profile)
            promoteLegacyStructuredLocked(profile)
            // Null (not an empty backup) when the pointer is
            // dangling (M3), and null when a participant section
            // cannot be read: an incomplete backup that overwrites
            // a complete one is worse than no backup.
            val base = readBackupExportInput(profile)
                ?: return@withLock null
            val productivity: ProductivityBackup?
            val notebooks: JsonObject?
            try {
                productivity = participantProductivity(profile)
                notebooks = participantNotebooks(profile)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return@withLock null
            }
            base.copy(
                studySystems = database.readStudySystemsBackup(profile.name),
                productivity = productivity,
                notebooks = notebooks,
            )
        } ?: return null
        val text = withContext(Dispatchers.Default) { buildBackupExportText(input) }
        val stamp = EXPORT_STAMP.format(
            Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()),
        )
        return ExportPayload(
            fileName = "knowly-backup-$stamp.json",
            jsonText = text,
            deckCount = input.decks.size,
            // Plus the preserved exam-grade pool, which exports
            // inside the opaque state blob rather than deck rows.
            questionCount = input.decks.sumOf { it.questions.size } +
                input.structuredQuestions.size +
                parsePreservedExamQuestions(
                    input.opaqueBlobs["state:$PRESERVED_QUESTIONS_KEY"],
                ).size,
            courseCount = input.structured?.courses?.size ?: 0,
            moduleCount = input.structured?.modules?.size ?: 0,
            cheatSheetCount = input.structured?.cheatSheets?.size ?: 0,
            examCount = input.properExams?.size ?: 0,
            properExamAttemptCount = input.properExamAttempts?.size ?: 0,
            examAttemptCount = input.studySystems?.examAttempts?.size ?: 0,
            journalEntryCount = input.productivity?.journal?.size ?: 0,
            notebookCount = (input.notebooks?.get("notebooks") as? JsonArray)
                ?.size ?: 0,
            notebookPageCount = (input.notebooks?.get("pages") as? JsonArray)
                ?.size ?: 0,
        )
    }

    override suspend fun exportDeck(
        profile: AppProfile,
        deckId: String,
    ): ExportPayload? {
        if (profile == AppProfile.DEMO) return null
        return database.withTransaction {
            val generationId = activeGenerationId(profile)
                ?: return@withTransaction null
            val deck = database.deckDao().deck(generationId, deckId)
                ?: return@withTransaction null
            val questions = database.questionDao().questions(generationId, deckId)
            val cards = database.srsDao().cardsForDeck(generationId, deckId)
            val input = deck.toExportInput(questions, cards)
            val preservedRaw = preservedEntries(generationId)
                .filter { entry ->
                    (entry["container"] as? JsonPrimitive)
                        ?.content == "deck" &&
                        (entry["containerId"] as? JsonPrimitive)
                            ?.content == deckId
                }
                .mapNotNull { it["question"] as? JsonObject }
            val json = deckToStrictJson(input, preservedRaw)
                ?: return@withTransaction null
            ExportPayload(
                fileName = deckSlug(deck.title) + ".json",
                jsonText = json.toPrettyJsonText(),
                deckCount = 1,
                // Count what actually exported, not the pre-filter
                // total (M2): unparseable questions are omitted.
                questionCount = (json["questions"] as? JsonArray)?.size ?: 0,
            )
        }
    }

    /**
     * Backup export snapshot. Pointer resolution and every read happen
     * in one transaction (M8). Returns null when the pointer references
     * a missing generation row (dangling): exporting an empty backup
     * then could overwrite the user's real backup (M3). A profile with
     * no pointer at all is a genuinely empty library and exports empty.
     */
    private suspend fun readBackupExportInput(
        profile: AppProfile,
    ): BackupExportInput? = database.withTransaction {
        val pointer = database.profileDao().pointer(profile.profileId)
        if (pointer == null) {
            return@withTransaction BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = emptyMap(),
                historyEntryJson = emptyList(),
                properExams = database.properExamDao().exams(profile.name)
                    .mapNotNull { it.toExam() },
                properExamAttempts = database.properExamDao()
                    .allAttempts(profile.name)
                    .mapNotNull { it.toExamAttempt() },
                appVersion = appVersion,
                createdAtIso = Instant.ofEpochMilli(clock()).toString(),
            )
        }
        val generationId = pointer.activeGenerationId
        if (database.generationDao().generation(generationId) == null) {
            return@withTransaction null
        }
        val decks = database.deckDao().decks(generationId)
        val questions = database.questionDao().questionsForGeneration(generationId)
            .groupBy { it.deckId }
        val cards = database.srsDao().cards(generationId).groupBy { it.deckId }
        val progress = database.progressDao().progress(generationId)
        val settings = database.settingsDao().settings(generationId)
        val blobs = database.settingsDao().opaqueBlobs(generationId)
            .associate { it.blobKey to it.blobJson }
        // Export reads the preserved pool through the flip too:
        // reassembled from shadow rows under proven parity, the
        // stored blob text on any mismatch/failure. A present
        // blob always wins verbatim, blank/corrupt/non-array
        // included — synthesis from rows never replaces the
        // only copy of an unrepresentable blob (see
        // preservedBackupExportBlobJson).
        val preservedKey = "state:$PRESERVED_QUESTIONS_KEY"
        val storedPreserved = blobs[preservedKey]
        val exportPreserved = if (storedPreserved != null) {
            flippedPreservedBlobJson(generationId, storedPreserved)
        } else {
            // Blob absent: the state key comes from whichever
            // only copy remains — a self-consistent quarantine
            // row verbatim (the post-drop state of an
            // unrepresentable blob), else synthesis from shadow
            // rows, else `[]` from an empty-array presence
            // marker (the post-drop present-but-empty state);
            // a stale/self-inconsistent quarantine row
            // fails closed to absent, rows included (see
            // preservedBackupExportBlobJson). The flipped read
            // resolves the same states now, but its failure
            // fallback returns the absent blob text — a backup
            // silently missing the pool — so export keeps this
            // direct decision whose read failure fails the
            // export instead. Absent blob + no
            // quarantine + no marker + no/invalid rows stays
            // absent, exactly as before. A row-, quarantine-,
            // or marker-read failure fails the export (null)
            // instead of emitting a backup silently missing the pool:
            // unlike the flip, there is no blob text to fall
            // back to.
            try {
                preservedBackupExportBlobJson(
                    generationId,
                    blobJson = null,
                    rows = database.settingsDao()
                        .preservedShadows(generationId),
                    quarantine = database.settingsDao()
                        .preservedBlobQuarantine(generationId),
                    presence = database.settingsDao()
                        .preservedBlobPresence(generationId),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return@withTransaction null
            }
        }
        val exportBlobs = if (exportPreserved != null) {
            blobs + (preservedKey to exportPreserved)
        } else {
            blobs
        }
        val sessions = database.progressDao().sessionSummaries(generationId)
        val answerEvents = database.progressDao().answerEvents(generationId)
        val structuredSnapshot = readStructuredSnapshot(generationId)
        BackupExportInput(
            decks = decks.map { deck ->
                deck.toExportInput(
                    questions[deck.deckId].orEmpty(),
                    cards[deck.deckId].orEmpty(),
                )
            },
            progress = progress?.toModel() ?: Progress(),
            progressPayloadJson = progress?.payloadJson,
            settingsJson = settings?.settingsJson,
            opaqueBlobs = exportBlobs,
            historyEntryJson = sessions.map { it.toHistoryJson() },
            answerHistory = answerEvents.map { event ->
                ExportAnswerHistoryInput(
                    eventId = event.eventId,
                    deckId = event.deckId,
                    questionId = event.questionId,
                    sessionId = event.sessionId,
                    answeredAtMs = event.answeredAtMs,
                    correct = event.correct,
                    grade = event.grade,
                    responseMs = event.responseMs,
                    xpAwarded = event.xpAwarded,
                    payloadJson = event.payloadJson,
                )
            },
            appVersion = appVersion,
            createdAtIso = Instant.ofEpochMilli(clock()).toString(),
            // Non-null even when empty: modelled rows are the source
            // of truth and stale promoted blobs must not resurrect.
            structured = structuredSnapshot.structured,
            structuredQuestions = structuredSnapshot.questions,
            // Modelled papers/attempts overlay state v10; a stored
            // paper that no longer validates is omitted, never faked.
            properExams = database.properExamDao().exams(profile.name)
                .mapNotNull { it.toExam() },
            properExamAttempts = database.properExamDao()
                .allAttempts(profile.name)
                .mapNotNull { it.toExamAttempt() },
        )
    }


    // ------------------------------------------------------------ backup sections

    /** Normalized productivity payload, or null when unregistered/uninitialized. */
    private suspend fun participantProductivity(
        profile: AppProfile,
    ): ProductivityBackup? {
        val participant = participantsBySection[BackupSection.PRODUCTIVITY]
            ?: return null
        val payload = participant.exportPayload(profile) ?: return null
        return productivityFromParticipantPayload(payload)
    }

    /** Normalized notebooks payload, or null when unregistered/uninitialized. */
    private suspend fun participantNotebooks(
        profile: AppProfile,
    ): JsonObject? {
        val participant = participantsBySection[BackupSection.NOTEBOOKS]
            ?: return null
        val payload = participant.exportPayload(profile) ?: return null
        return parseNotebooksBackup(payload).first.notes
    }

    /**
     * Snapshot of everything outside the generations, normalized.
     * Participant payloads are null when unregistered/uninitialized
     * (restore then leaves that section untouched).
     */
    private suspend fun captureExternalSnapshot(
        profile: AppProfile,
    ): ExternalBackupSnapshot = ExternalBackupSnapshot(
        studySystems = database.readStudySystemsBackup(profile.name),
        productivity = participantProductivity(profile)?.toJson(),
        notebooks = participantNotebooks(profile),
        properExams = io.github.frxdwashere.knowly.data.library.backup
            .ProperExamsBackup(
                exams = database.properExamDao().exams(profile.name)
                    .mapNotNull { it.toExam() },
                attempts = database.properExamDao()
                    .allAttempts(profile.name)
                    .mapNotNull { it.toExamAttempt() },
            ),
    )

    /**
     * When no participant is registered for a section, preserve its
     * restored payload as the opaque fallback blob (and drop the
     * promoted marker) so a later participant migration can adopt
     * it. With a participant, the marker stays and no blob is
     * staged, so the stale copy can never resurrect.
     */
    private fun adjustStagedForParticipants(
        staged: StagedImport,
    ): StagedImport {
        val sections = staged.backupSections ?: return staged
        var blobs = staged.opaqueBlobs
        if (BackupSection.PRODUCTIVITY !in participantsBySection) {
            blobs = blobs.filterNot {
                it.blobKey == BackupSectionMarkers.PRODUCTIVITY_PROMOTED
            } + StagedOpaqueBlob(
                "state:journal",
                JsonArray(sections.productivity.journal).toJsonText(),
            )
        }
        if (BackupSection.NOTEBOOKS !in participantsBySection) {
            blobs = blobs.filterNot {
                it.blobKey == BackupSectionMarkers.NOTEBOOKS_PROMOTED
            } + StagedOpaqueBlob(
                "notes",
                sections.notebooks.notes.toJsonText(),
            )
        }
        return if (blobs == staged.opaqueBlobs) staged
        else staged.copy(opaqueBlobs = blobs)
    }

    /** Stage participant replacements for a backup restore. */
    private suspend fun prepareParticipantReplaces(
        profile: AppProfile,
        staged: StagedImport,
    ): List<PreparedBackupReplace> {
        val sections = staged.backupSections ?: return emptyList()
        val prepared = mutableListOf<PreparedBackupReplace>()
        try {
            participantsBySection[BackupSection.PRODUCTIVITY]?.let {
                prepared += it.prepareReplace(
                    profile,
                    sections.productivity.toJson(),
                )
            }
            participantsBySection[BackupSection.NOTEBOOKS]?.let {
                prepared += it.prepareReplace(
                    profile,
                    sections.notebooks.notes,
                )
            }
        } catch (error: Exception) {
            rollbackAll(prepared)
            throw error
        }
        return prepared
    }

    /** Best-effort rollback; a rollback failure must not mask the cause. */
    private suspend fun rollbackAll(prepared: List<PreparedBackupReplace>) {
        for (replace in prepared.asReversed()) {
            try {
                replace.rollback()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The original failure is already being reported.
            }
        }
    }

    private fun DeckEntity.toExportInput(
        questions: List<QuestionEntity>,
        cards: List<SrsCardEntity>,
    ): ExportDeckInput = ExportDeckInput(
        deckId = deckId,
        title = title,
        subject = subject,
        description = description,
        colorToken = colorToken,
        tags = parseJsonObjectOrNull("""{"tags":$tagsJson}""")?.stringList("tags")
            ?: emptyList(),
        favorite = favorite,
        isStem = isStem,
        needsEquations = needsEquations,
        needsGraphs = needsGraphs,
        createdAtMs = createdAtMs,
        lastStudiedAtMs = lastStudiedAtMs,
        payloadJson = payloadJson,
        questions = questions.map {
            ExportQuestionInput(
                questionId = it.questionId,
                payloadJson = it.payloadJson,
                type = it.type,
                promptText = it.promptText,
                answerText = it.answerText,
            )
        },
        srs = cards.map { card ->
            ExportSrsInput(
                questionId = card.questionId,
                ease = card.ease,
                intervalDays = card.intervalDays,
                dueAtMs = card.dueAtMs,
                reps = card.reps,
                lapses = card.lapses,
                lastReviewedAtMs = card.lastReviewedAtMs,
                streak = card.streak,
                suspended = card.suspended,
                bookmarked = card.bookmarked,
                mastered = card.mastered,
                note = card.note,
                payloadJson = card.payloadJson,
            )
        },
    )

    private fun SessionSummaryEntity.toHistoryJson(): String {
        val payload = parseJsonObjectOrNull(payloadJson)
        if (payload != null) return payload.toString()
        val fields = LinkedHashMap<String, JsonPrimitive>()
        fields["id"] = JsonPrimitive(sessionId)
        deckId?.let { fields["deckId"] = JsonPrimitive(it) }
        fields["mode"] = JsonPrimitive(mode)
        fields["answered"] = JsonPrimitive(total)
        fields["correct"] = JsonPrimitive(correct)
        fields["skipped"] = JsonPrimitive(0)
        fields["durationMs"] = JsonPrimitive((endedAtMs - startedAtMs).coerceAtLeast(0L))
        fields["xpEarned"] = JsonPrimitive(xpAwarded)
        fields["createdAt"] = JsonPrimitive(endedAtMs)
        return JsonObject(fields).toString()
    }

    // ------------------------------------------------------------ structured

    /**
     * Lazy one-way blob promotion (pre-v3 generations): if promoted
     * `state:*` blobs exist without the marker, parse them tolerantly
     * and hand them to the applier, which inserts rows + deletes the
     * blobs + writes the marker atomically. Caller holds [writeMutex]
     * (or is ensureProfileLocked, which runs under it).
     */
    private suspend fun promoteLegacyStructuredLocked(profile: AppProfile) {
        if (profile == AppProfile.DEMO) return
        val generationId = activeGenerationId(profile) ?: return
        // This runs on nearly every repository operation (via
        // ensureProfileLocked, under writeMutex): never load every
        // opaque blob just to check the marker. Gate first, then an
        // EXISTS point lookup, then only the promoted keys' bodies.
        if (legacyPromotionGate.isChecked(generationId)) return
        val settingsDao = database.settingsDao()
        if (settingsDao.opaqueBlobExists(
                generationId,
                BlobPromotionRegistry.PROMOTED_MARKER_KEY,
            )
        ) {
            legacyPromotionGate.markChecked(generationId)
            return
        }
        val blobs = settingsDao.opaqueBlobsForKeys(
            generationId,
            BlobPromotionRegistry.structuredFields.map { "state:$it" },
        ).associate { it.blobKey to it.blobJson }
        if (blobs.isEmpty()) {
            // No legacy blobs; imports land in a new generation id,
            // so this generation can never gain any (see gate doc).
            legacyPromotionGate.markChecked(generationId)
            return
        }
        val stateFields = LinkedHashMap<String, JsonElement>()
        for (field in BlobPromotionRegistry.structuredFields) {
            val raw = blobs["state:$field"] ?: continue
            val parsed = runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(raw)
            }.getOrNull() ?: continue
            stateFields[field] = parsed
        }
        // Unparseable/failed promotion is not gate-marked: it keeps
        // the previous retry-on-next-call behaviour.
        if (stateFields.isEmpty()) return
        val imported = structuredFromBackupState(JsonObject(stateFields))
        val promoted = applier.promoteLegacyStructured(
            profileId = profile.profileId,
            structured = imported.structured,
            questions = imported.questions,
        )
        if (promoted) legacyPromotionGate.markChecked(generationId)
    }

    private data class StructuredSnapshot(
        val structured: StagedStructuredContent,
        val questions: List<StagedQuestion>,
    )

    private suspend fun readStructuredSnapshot(
        generationId: String,
    ): StructuredSnapshot {
        val dao = database.structuredDao()
        return StructuredSnapshot(
            structured = StagedStructuredContent(
                courses = dao.courses(generationId).map { it.toStaged() },
                courseSources = dao.courseSources(generationId).map { it.toStaged() },
                courseModules = dao.courseModules(generationId).map { it.toStaged() },
                lessons = dao.lessons(generationId).map { it.toStaged() },
                assessments = dao.assessments(generationId).map { it.toStaged() },
                modules = dao.modules(generationId).map { it.toStaged() },
                blocks = dao.blocks(generationId).map { it.toStaged() },
                cheatSheets = dao.cheatSheets(generationId).map { it.toStaged() },
                cheatSections = dao.cheatSections(generationId).map { it.toStaged() },
                cheatPoints = dao.cheatPoints(generationId).map { it.toStaged() },
                courseProgress = dao.courseProgress(generationId).map { it.toStaged() },
                lessonProgress = dao.lessonProgress(generationId).map { it.toStaged() },
                moduleProgress = dao.moduleProgress(generationId).map { it.toStaged() },
                questionStats = dao.questionStats(generationId)
                    .map { it.toStaged() },
                assessmentResults = dao.assessmentResults(generationId)
                    .map { it.toStaged() },
                checkpointSrs = dao.checkpointSrs(generationId).map { it.toStaged() },
            ),
            questions = database.questionDao().structuredQuestions(generationId)
                .map { it.toStagedStructured() },
        )
    }

    private fun structuredLibraryState(
        snapshot: StructuredSnapshot,
        preservedCounts: Map<Pair<String, String>, Int> = emptyMap(),
    ): StructuredLibraryState {
        val structured = snapshot.structured
        val lessonsByCourse = structured.lessons.groupBy { it.courseId }
        val blocksByModule = structured.blocks
            .filter { it.ownerKind == StructuredOwnerKind.MODULE }
            .groupBy { it.ownerId }
        val courseQuestions = snapshot.questions
            .filter { it.courseId != null }
            .groupBy { it.courseId }
        val moduleQuestions = snapshot.questions
            .filter { it.ownerKind == StructuredOwnerKind.MODULE }
            .groupBy { it.ownerId }
        val assessmentsByCourse = structured.assessments
            .groupBy { it.courseId }
        return StructuredLibraryState(
            courses = structured.courses.map { course ->
                val lessons = lessonsByCourse[course.courseId].orEmpty()
                val progress = stagedToCourseProgress(
                    course.courseId, structured,
                )
                CourseSummary(
                    id = CourseId(course.courseId),
                    title = course.title,
                    subject = course.subject,
                    description = course.description,
                    level = course.level,
                    color = course.colorToken,
                    emoji = course.emoji,
                    favorite = course.favorite,
                    archived = course.archived,
                    labelIds = course.labelIds,
                    lessonCount = lessons.size,
                    // Native lesson/assessment rows plus their
                    // preserved exam-grade pools: the same total
                    // the course detail rows sit.
                    checkpointCount = courseQuestions[course.courseId]
                        .orEmpty().size +
                        preservedCounts.preservedCount(
                            "lesson", lessons.map { it.lessonId },
                        ) +
                        preservedCounts.preservedCount(
                            "assessment",
                            assessmentsByCourse[course.courseId]
                                .orEmpty().map { it.assessmentId },
                        ),
                    completionFraction = if (lessons.isEmpty()) {
                        0.0
                    } else {
                        lessons.sumOf { lesson ->
                            val state = progress?.lessons
                                ?.get(LessonId(lesson.lessonId))
                            when (state?.status) {
                                ReadingStatus.COMPLETED -> 1.0
                                ReadingStatus.IN_PROGRESS ->
                                    (state.readFraction ?: 0.0)
                                        .coerceIn(0.0, 1.0)
                                else -> 0.0
                            }
                        } / lessons.size
                    },
                    updatedAtMs = course.updatedAtMs,
                )
            },
            modules = structured.modules.map { module ->
                val progress = stagedToModuleProgress(module.moduleId, structured)
                ModuleSummary(
                    id = ModuleId(module.moduleId),
                    title = module.title,
                    subject = module.subject,
                    description = module.description,
                    color = module.colorToken,
                    emoji = module.emoji,
                    favorite = module.favorite,
                    archived = module.archived,
                    labelIds = module.labelIds,
                    blockCount = blocksByModule[module.moduleId].orEmpty().size,
                    checkpointCount = moduleQuestions[module.moduleId]
                        .orEmpty().size +
                        preservedCounts.preservedCount(
                            "module", listOf(module.moduleId),
                        ),
                    completionFraction = when (progress?.status) {
                        ReadingStatus.COMPLETED -> 1.0
                        ReadingStatus.IN_PROGRESS ->
                            (progress.readFraction ?: 0.0).coerceIn(0.0, 1.0)
                        else -> 0.0
                    },
                    updatedAtMs = module.updatedAtMs,
                )
            },
            cheatSheets = structured.cheatSheets.map { sheet ->
                CheatSheetSummary(
                    id = CheatSheetId(sheet.sheetId),
                    title = sheet.title,
                    subject = sheet.subject,
                    color = sheet.colorToken,
                    sectionCount = structured.cheatSections
                        .count { it.sheetId == sheet.sheetId },
                    pointCount = structured.cheatPoints
                        .count { it.sheetId == sheet.sheetId },
                    updatedAtMs = sheet.updatedAtMs,
                )
            },
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeStructuredLibrary(
        profile: AppProfile,
    ): Flow<StructuredLibraryState> =
        database.profileDao().observePointer(profile.profileId)
            .distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                if (generationId == null) {
                    flowOf(StructuredLibraryState())
                } else {
                    combine(
                        database.structuredDao().observeCourses(generationId),
                        database.structuredDao().observeModules(generationId),
                        database.structuredDao().observeCheatSheets(generationId),
                        // Summary checkpoint counts span the
                        // preserved pool, so a pool-only edit
                        // (lesson/module/assessment exam-grade
                        // editor save) must re-emit too. The
                        // pool tables are tracked, not the blob
                        // row: every pool write rewrites its
                        // shadow/quarantine/marker carrier (see
                        // PRESERVED_POOL_TABLES).
                        database.invalidationTracker.createFlow(
                            *PRESERVED_POOL_TABLES,
                        ),
                    ) { _, _, _, _ -> generationId }
                        .map { id ->
                            structuredLibraryState(
                                readStructuredSnapshot(id),
                                checkpointExamCounts(
                                    readPreservedBlobJson(id),
                                ),
                            )
                        }
                }
            }
            // Snapshot mapping stays off Main.
            .flowOn(Dispatchers.Default)

    override suspend fun structuredLibrary(
        profile: AppProfile,
    ): StructuredLibraryState = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock StructuredLibraryState()
        val blobJson = readPreservedBlobJson(generationId)
        structuredLibraryState(
            readStructuredSnapshot(generationId),
            checkpointExamCounts(blobJson),
        )
    }

    override suspend fun course(
        profile: AppProfile,
        courseId: CourseId,
    ): Course? = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val course = snapshot.structured.courses
            .firstOrNull { it.courseId == courseId.value }
            ?: return@withLock null
        stagedToCourse(course, snapshot.structured, snapshot.questions)
    }

    override suspend fun studyModule(
        profile: AppProfile,
        moduleId: ModuleId,
    ): StudyModule? = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val module = snapshot.structured.modules
            .firstOrNull { it.moduleId == moduleId.value }
            ?: return@withLock null
        stagedToModule(module, snapshot.structured, snapshot.questions)
    }

    override suspend fun cheatSheet(
        profile: AppProfile,
        sheetId: CheatSheetId,
    ): CheatSheet? = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val sheet = snapshot.structured.cheatSheets
            .firstOrNull { it.sheetId == sheetId.value }
            ?: return@withLock null
        stagedToCheatSheet(sheet, snapshot.structured)
    }

    override suspend fun courseProgress(
        profile: AppProfile,
        courseId: CourseId,
    ): CourseProgress? = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        stagedToCourseProgress(courseId.value, snapshot.structured)
    }

    override suspend fun moduleProgress(
        profile: AppProfile,
        moduleId: ModuleId,
    ): ModuleProgress? = writeMutex.withLock {
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        stagedToModuleProgress(moduleId.value, snapshot.structured)
    }

    /**
     * Persist [progress] into the active generation, preserving
     * unknown payload fields already stored on its rows. Caller holds
     * [writeMutex]; returns false for demo/missing generation.
     */
    private suspend fun saveCourseProgressLocked(
        profile: AppProfile,
        progress: CourseProgress,
    ): Boolean {
        if (profile == AppProfile.DEMO) return false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return false
        val existing = readStructuredSnapshot(generationId).structured
        val staged = courseProgressToStaged(progress, existing)
        database.withTransaction {
            val dao = database.structuredDao()
            dao.upsertCourseProgress(
                staged.courseProgress.map { it.toEntity(generationId) },
            )
            dao.upsertLessonProgress(
                staged.lessonProgress.map { it.toEntity(generationId) },
            )
            dao.upsertCheckpointQuestionStats(
                staged.questionStats.map { it.toEntity(generationId) },
            )
            dao.upsertAssessmentResults(
                staged.assessmentResults.map { it.toEntity(generationId) },
            )
            dao.upsertCheckpointSrs(
                staged.checkpointSrs.map { it.toEntity(generationId) },
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        return true
    }

    private suspend fun saveModuleProgressLocked(
        profile: AppProfile,
        progress: ModuleProgress,
    ): Boolean {
        if (profile == AppProfile.DEMO) return false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return false
        val existing = readStructuredSnapshot(generationId).structured
        val staged = moduleProgressToStaged(progress, existing)
        database.withTransaction {
            val dao = database.structuredDao()
            dao.upsertModuleProgress(
                staged.moduleProgress.map { it.toEntity(generationId) },
            )
            dao.upsertCheckpointQuestionStats(
                staged.questionStats.map { it.toEntity(generationId) },
            )
            dao.upsertCheckpointSrs(
                staged.checkpointSrs.map { it.toEntity(generationId) },
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        return true
    }

    override suspend fun saveCourseProgress(
        profile: AppProfile,
        progress: CourseProgress,
    ): Boolean = writeMutex.withLock { saveCourseProgressLocked(profile, progress) }

    override suspend fun saveModuleProgress(
        profile: AppProfile,
        progress: ModuleProgress,
    ): Boolean = writeMutex.withLock { saveModuleProgressLocked(profile, progress) }

    override suspend fun recordCourseCheckpointAnswer(
        profile: AppProfile,
        courseId: CourseId,
        lessonId: LessonId,
        questionId: QuestionId,
        correct: Boolean,
        grade: SrsGrade?,
    ): CourseProgress? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val current = stagedToCourseProgress(courseId.value, snapshot.structured)
            ?: CourseProgress(courseId = courseId, startedAtMs = clock())
        val existingCard = current.lessons[lessonId]?.srs?.get(questionId)
        val effectiveGrade = grade ?: if (correct) {
            SrsGrade.GOOD
        } else {
            SrsGrade.AGAIN
        }
        val now = clock()
        val updated = current.recordCheckpoint(
            lessonId = lessonId,
            questionId = questionId,
            correct = correct,
            updatedSrs = schedule(existingCard, effectiveGrade, now),
            nowMs = now,
        )
        if (saveCourseProgressLocked(profile, updated)) updated else null
    }

    override suspend fun recordModuleCheckpointAnswer(
        profile: AppProfile,
        moduleId: ModuleId,
        questionId: QuestionId,
        correct: Boolean,
        grade: SrsGrade?,
    ): ModuleProgress? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val current = stagedToModuleProgress(moduleId.value, snapshot.structured)
            ?: ModuleProgress(moduleId = moduleId)
        val effectiveGrade = grade ?: if (correct) {
            SrsGrade.GOOD
        } else {
            SrsGrade.AGAIN
        }
        val now = clock()
        val updated = current.recordCheckpoint(
            questionId = questionId,
            correct = correct,
            updatedSrs = schedule(current.srs[questionId], effectiveGrade, now),
            nowMs = now,
        )
        if (saveModuleProgressLocked(profile, updated)) updated else null
    }

    override suspend fun recordAssessmentResult(
        profile: AppProfile,
        courseId: CourseId,
        assessmentId: String,
        score: Double,
        total: Double,
    ): CourseProgress? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        if (!score.isFinite() || !total.isFinite() ||
            score < 0.0 || total < 0.0 || score > total
        ) {
            return@withLock null
        }
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val current = stagedToCourseProgress(courseId.value, snapshot.structured)
            ?: CourseProgress(courseId = courseId, startedAtMs = clock())
        val now = clock()
        val percentage = if (total > 0) {
            score * 100.0 / total
        } else {
            0.0
        }
        val passingScore = snapshot.structured.assessments
            .firstOrNull {
                it.courseId == courseId.value &&
                    it.assessmentId == assessmentId
            }?.passingScore
        val updated = current.withAssessmentResult(
            AssessmentResult(
                id = assessmentId + "#" +
                    (current.assessments[AssessmentId(assessmentId)]
                        ?.size ?: 0),
                assessmentId = AssessmentId(assessmentId),
                createdAtMs = now,
                score = score,
                total = total,
                percentage = percentage,
                passed = passingScore?.let { percentage >= it } ?: (percentage >= 80.0),
            ),
        )
        if (saveCourseProgressLocked(profile, updated)) updated else null
    }

    override suspend fun setCourseFavorite(
        profile: AppProfile,
        courseId: CourseId,
        favorite: Boolean,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock false
        val existing = database.structuredDao().course(generationId, courseId.value)
            ?: return@withLock false
        database.withTransaction {
            database.structuredDao().upsertCourses(
                listOf(existing.copy(favorite = favorite, updatedAtMs = clock())),
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun setModuleFavorite(
        profile: AppProfile,
        moduleId: ModuleId,
        favorite: Boolean,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock false
        val existing = database.structuredDao().module(generationId, moduleId.value)
            ?: return@withLock false
        database.withTransaction {
            database.structuredDao().upsertModules(
                listOf(existing.copy(favorite = favorite, updatedAtMs = clock())),
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun deleteCourse(
        profile: AppProfile,
        courseId: CourseId,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock false
        if (database.structuredDao().course(generationId, courseId.value) == null) {
            return@withLock false
        }
        database.withTransaction {
            val dao = database.structuredDao()
            database.searchDao()
                .deleteStructuredDocumentsForEntity(generationId, courseId.value)
            dao.deleteCourseQuestions(generationId, courseId.value)
            dao.deleteLessonBlocksForCourse(generationId, courseId.value)
            dao.deleteAssessmentsForCourse(generationId, courseId.value)
            dao.deleteLessonsForCourse(generationId, courseId.value)
            dao.deleteCourseModules(generationId, courseId.value)
            dao.deleteCourseSources(generationId, courseId.value)
            dao.deleteCheckpointSrsForCourse(generationId, courseId.value)
            dao.deleteAssessmentResultsForCourse(generationId, courseId.value)
            dao.deleteCheckpointQuestionStatsForCourse(
                generationId,
                courseId.value,
            )
            dao.deleteLessonProgressForCourse(generationId, courseId.value)
            dao.deleteCourseProgress(generationId, courseId.value)
            dao.deleteCourse(generationId, courseId.value)
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun deleteModule(
        profile: AppProfile,
        moduleId: ModuleId,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock false
        if (database.structuredDao().module(generationId, moduleId.value) == null) {
            return@withLock false
        }
        database.withTransaction {
            val dao = database.structuredDao()
            database.searchDao()
                .deleteStructuredDocumentsForEntity(generationId, moduleId.value)
            dao.deleteModuleQuestions(generationId, moduleId.value)
            dao.deleteModuleBlocks(generationId, moduleId.value)
            dao.deleteCheckpointQuestionStatsForModule(
                generationId,
                moduleId.value,
            )
            dao.deleteModuleProgress(generationId, moduleId.value)
            dao.deleteModule(generationId, moduleId.value)
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun deleteCheatSheet(
        profile: AppProfile,
        sheetId: CheatSheetId,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock false
        if (database.structuredDao()
                .cheatSheet(generationId, sheetId.value) == null
        ) {
            return@withLock false
        }
        database.withTransaction {
            val dao = database.structuredDao()
            database.searchDao()
                .deleteStructuredDocumentsForEntity(generationId, sheetId.value)
            dao.deleteCheatPoints(generationId, sheetId.value)
            dao.deleteCheatSections(generationId, sheetId.value)
            dao.deleteCheatSheet(generationId, sheetId.value)
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun exportCourse(
        profile: AppProfile,
        courseId: CourseId,
    ): ExportPayload? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val course = snapshot.structured.courses
            .firstOrNull { it.courseId == courseId.value }
            ?: return@withLock null
        val json = courseToJson(
            course,
            snapshot.structured,
            snapshot.questions,
            includePayload = false,
            preserved = preservedEntries(generationId),
        )
        ExportPayload(
            fileName = deckSlug(course.title) + ".course.json",
            jsonText = json.toPrettyJsonText(),
            deckCount = 0,
            questionCount = countExportedQuestions(json),
            courseCount = 1,
        )
    }

    override suspend fun exportModule(
        profile: AppProfile,
        moduleId: ModuleId,
    ): ExportPayload? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val module = snapshot.structured.modules
            .firstOrNull { it.moduleId == moduleId.value }
            ?: return@withLock null
        val json = moduleToJson(
            module,
            snapshot.structured,
            snapshot.questions,
            includePayload = false,
            preserved = preservedEntries(generationId),
        )
        ExportPayload(
            fileName = deckSlug(module.title) + ".module.json",
            jsonText = json.toPrettyJsonText(),
            deckCount = 0,
questionCount = countExportedQuestions(json),
            moduleCount = 1,
        )
    }

    override suspend fun exportCheatSheet(
        profile: AppProfile,
        sheetId: CheatSheetId,
    ): ExportPayload? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock null
        val snapshot = readStructuredSnapshot(generationId)
        val sheet = snapshot.structured.cheatSheets
            .firstOrNull { it.sheetId == sheetId.value }
            ?: return@withLock null
        val json = cheatSheetToJson(
            sheet,
            snapshot.structured,
            includePayload = false,
        )
        ExportPayload(
            fileName = deckSlug(sheet.title) + ".cheat-sheet.json",
            jsonText = json.toPrettyJsonText(),
            deckCount = 0,
            questionCount = 0,
            cheatSheetCount = 1,
        )
    }

    // ------------------------------------------------ Proper Exams

    override suspend fun exams(profile: AppProfile): List<Exam> =
        database.properExamDao().exams(profile.name)
            .mapNotNull { it.toExam() }

    override suspend fun exam(profile: AppProfile, examId: String): Exam? =
        database.properExamDao().exam(profile.name, examId)?.toExam()

    /** Questions actually present in exported JSON pools. */
    private fun countExportedQuestions(
        element: kotlinx.serialization.json.JsonElement,
    ): Int = when (element) {
        is JsonObject -> element.entries.sumOf { (key, value) ->
            if (key == "questions" && value is JsonArray) {
                value.size
            } else {
                countExportedQuestions(value)
            }
        }
        is JsonArray -> element.sumOf { countExportedQuestions(it) }
        else -> 0
    }

    /** Raw preserved side-channel entries for single-file export. */
    private suspend fun preservedEntries(
        generationId: String,
    ): List<JsonObject> {
        val blob = readPreservedBlobJson(generationId)
            ?: return emptyList()
        val array = runCatching {
            kotlinx.serialization.json.Json
                .parseToJsonElement(blob) as? JsonArray
        }.getOrNull() ?: return emptyList()
        return array.mapNotNull { it as? JsonObject }
    }

    /** Staged preserved-entries blob (merged per-container on apply). */
    private fun preservedBlob(
        entries: List<kotlinx.serialization.json.JsonObject>,
    ): List<StagedOpaqueBlob> = if (entries.isEmpty()) {
        emptyList()
    } else {
        listOf(
            StagedOpaqueBlob(
                "state:$PRESERVED_QUESTIONS_KEY",
                kotlinx.serialization.json.JsonArray(entries).toString(),
            ),
        )
    }

    /**
     * Preserved blob of the profile's active generation, read in
     * one transaction with the generation pointer so a generation
     * swap mid-read cannot hand back the previous generation's
     * pool. Parsing runs after the transaction.
     */
    private suspend fun preservedBlobJson(
        profile: AppProfile,
    ): String? = database.withTransaction {
        val generationId = activeGenerationId(profile)
            ?: return@withTransaction null
        readPreservedBlobJson(generationId)
    }

    override suspend fun preservedExamQuestions(
        profile: AppProfile,
        container: String?,
        containerId: String?,
    ): List<PreservedExamQuestion> = parsePreservedExamQuestions(
        preservedBlobJson(profile), container, containerId,
    )

    override suspend fun preservedExamQuestionsInContainers(
        profile: AppProfile,
        containers: Set<String>,
    ): List<PreservedExamQuestion> {
        if (containers.isEmpty()) return emptyList()
        return parsePreservedExamQuestions(
            preservedBlobJson(profile), containers = containers,
        )
    }

    override suspend fun replacePreservedExamQuestions(
        profile: AppProfile,
        container: String,
        containerId: String,
        rawQuestions: List<String>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        database.withTransaction {
            // A non-empty pool must attach to a live container (no
            // orphans); an empty replace is a clear and stays
            // allowed for a just-removed lesson/assessment.
            if (rawQuestions.isNotEmpty()) {
                val exists = when (container) {
                    "deck" -> database.deckDao()
                        .deck(generationId, containerId) != null
                    "module" -> database.structuredDao()
                        .module(generationId, containerId) != null
                    "lesson" -> database.structuredDao()
                        .lesson(generationId, containerId) != null
                    "assessment" -> database.structuredDao()
                        .assessment(generationId, containerId) != null
                    else -> false
                }
                if (!exists) return@withTransaction false
            }
            // Base pool from shadow rows / quarantine /
            // marker (blob as fallback while dual-written),
            // never the blob column alone: a rows-only pool
            // keeps its other containers, an unrepresentable
            // pool refuses inside replacePreservedEntries,
            // and an untrusted pool refuses here rather than
            // reading as empty and clobbering the only copy.
            val base = when (
                val state = database.settingsDao()
                    .preservedPoolStateForWrite(generationId)
            ) {
                PreservedPoolState.Absent -> null
                is PreservedPoolState.Present -> state.json
                is PreservedPoolState.Untrusted ->
                    return@withTransaction false
            }
            val merged = replacePreservedEntries(
                base, container, containerId, rawQuestions,
            ) ?: return@withTransaction false
            val now = clock()
            database.settingsDao().replacePreservedPool(
                generationId,
                merged,
                now,
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, now)
            true
        }
    }

    override suspend fun saveExam(
        profile: AppProfile,
        exam: Exam,
    ): Boolean = writeMutex.withLock {
        if (exam.id.isBlank() || exam.questions.isEmpty()) {
            return@withLock false
        }
        database.properExamDao()
            .upsertExam(exam.toProperExamEntity(profile.name))
        true
    }

    override suspend fun examAttempts(
        profile: AppProfile,
        examId: String,
    ): List<ExamAttempt> =
        database.properExamDao().attempts(profile.name, examId)
            .mapNotNull { it.toExamAttempt() }

    override suspend fun allExamAttempts(
        profile: AppProfile,
    ): List<ExamAttempt> =
        database.properExamDao().allAttempts(profile.name)
            .mapNotNull { it.toExamAttempt() }

    override suspend fun recordExamAttempt(
        profile: AppProfile,
        attempt: ExamAttempt,
    ): Boolean = writeMutex.withLock {
        // The paper must exist for this profile: an attempt can
        // never bind to another profile's paper or a deleted one.
        val paper = database.properExamDao()
            .exam(profile.name, attempt.examId)
            ?: return@withLock false
        // Paper-bound attempts (web PR #95): refuse a fingerprint
        // that does not match the stored paper revision.
        if (attempt.paperFingerprint != null &&
            attempt.paperFingerprint != paper.fingerprint
        ) {
            return@withLock false
        }
        val bound = if (attempt.paperFingerprint == null) {
            attempt.copy(paperFingerprint = paper.fingerprint)
        } else {
            attempt
        }
        database.properExamDao().upsertAttempt(
            bound.toProperExamAttemptEntity(profile.name),
        )
        true
    }

    override suspend fun deleteExam(
        profile: AppProfile,
        examId: String,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        database.withTransaction {
            database.properExamDao()
                .deleteAttemptsForExam(profile.name, examId)
            database.properExamDao().deleteExam(profile.name, examId) > 0
        }
    }

    override suspend fun exportExam(
        profile: AppProfile,
        examId: String,
    ): ExportPayload? {
        if (profile == AppProfile.DEMO) return null
        val row = database.properExamDao().exam(profile.name, examId)
            ?: return null
        val exam = row.toExam() ?: return null
        return ExportPayload(
            fileName = deckSlug(exam.title) + ".exam.json",
            jsonText = row.payloadJson,
            deckCount = 0,
            questionCount = exam.questions.size,
        )
    }

    override suspend fun searchStructured(
        profile: AppProfile,
        query: String,
    ): List<StructuredSearchHit> {
        val matchQuery = SearchQuery.buildMatchQuery(query) ?: return emptyList()
        return writeMutex.withLock {
            ensureProfileLocked(profile)
            promoteLegacyStructuredLocked(profile)
            val generationId = activeGenerationId(profile)
                ?: return@withLock emptyList()
            database.searchDao().searchStructured(
                generationId = generationId,
                profileId = profile.profileId,
                matchQuery = matchQuery,
                limit = SEARCH_CANDIDATE_LIMIT,
            ).map { doc ->
                StructuredSearchHit(
                    entityKind = doc.entityKind,
                    entityId = doc.deckId,
                    childId = doc.questionId,
                    title = doc.title,
                    subtitle = doc.subtitle,
                )
            }.take(SEARCH_RESULT_LIMIT)
        }
    }

    /**
     * Adjust a staged structured import against the existing library:
     * same-id items keep their sort position, new items append, and a
     * re-imported cheat sheet keeps its existing point ids (exact text
     * match first, then same section/index) so per-point state keyed
     * by point id survives edits. Caller holds [writeMutex].
     */
    private suspend fun adjustStructuredForExisting(
        profile: AppProfile,
        staged: StagedImport,
    ): StagedImport {
        if (staged.structured.isEmpty) return staged
        val generationId = activeGenerationId(profile) ?: return staged
        val existing = readStructuredSnapshot(generationId).structured
        val structured = staged.structured
        val courses = structured.courses.map { course ->
            val prior = existing.courses.firstOrNull { it.courseId == course.courseId }
            course.copy(
                sortIndex = prior?.sortIndex
                    ?: ((existing.courses.maxOfOrNull { it.sortIndex } ?: -1) + 1),
            )
        }
        val modules = structured.modules.map { module ->
            val prior = existing.modules.firstOrNull { it.moduleId == module.moduleId }
            module.copy(
                sortIndex = prior?.sortIndex
                    ?: ((existing.modules.maxOfOrNull { it.sortIndex } ?: -1) + 1),
            )
        }
        val sheets = structured.cheatSheets.map { sheet ->
            val prior = existing.cheatSheets.firstOrNull { it.sheetId == sheet.sheetId }
            sheet.copy(
                sortIndex = prior?.sortIndex
                    ?: ((existing.cheatSheets.maxOfOrNull { it.sortIndex } ?: -1) + 1),
            )
        }
        var sections = structured.cheatSections
        var points = structured.cheatPoints
        for (sheet in structured.cheatSheets) {
            val priorSections = existing.cheatSections
                .filter { it.sheetId == sheet.sheetId }
            if (priorSections.isEmpty()) continue
            val priorPoints = existing.cheatPoints
                .filter { it.sheetId == sheet.sheetId }
            val sectionIdRemap = HashMap<String, String>()
            sections = sections.map { section ->
                if (section.sheetId != sheet.sheetId) {
                    section
                } else {
                    val prior = priorSections.firstOrNull {
                        it.title == section.title
                    } ?: priorSections.getOrNull(section.sortIndex)
                    if (prior == null) {
                        section
                    } else {
                        sectionIdRemap[section.sectionId] = prior.sectionId
                        section.copy(sectionId = prior.sectionId)
                    }
                }
            }
            val usedPointIds = HashSet<String>()
            points = points.map { point ->
                if (point.sheetId != sheet.sheetId) {
                    point
                } else {
                    val remappedSection = sectionIdRemap[point.sectionId]
                        ?: point.sectionId
                    val byText = priorPoints.firstOrNull {
                        it.text == point.text && it.pointId !in usedPointIds
                    }
                    val byPosition = priorPoints.firstOrNull {
                        it.sectionId == remappedSection &&
                            it.sortIndex == point.sortIndex &&
                            it.pointId !in usedPointIds
                    }
                    val chosen = byText ?: byPosition
                    if (chosen == null) {
                        usedPointIds += point.pointId
                        point.copy(sectionId = remappedSection)
                    } else {
                        usedPointIds += chosen.pointId
                        point.copy(
                            sectionId = remappedSection,
                            pointId = chosen.pointId,
                        )
                    }
                }
            }
        }
        return staged.copy(
            structured = structured.copy(
                courses = courses,
                modules = modules,
                cheatSheets = sheets,
                cheatSections = sections,
                cheatPoints = points,
            ),
        )
    }


    // ------------------------------------------------------------ study writes

    override suspend fun commitAnswer(
        profile: AppProfile,
        deckId: String,
        answer: CommittedAnswer,
        updatedSrs: SrsCard?,
        nowMs: Long,
        todayKey: String,
        yesterdayKey: String,
    ): Progress = writeMutex.withLock {
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock Progress()
        database.withTransaction {
            val existingProgress = database.progressDao().progress(generationId)
            val progressBefore = existingProgress?.toModel() ?: Progress()

            // Idempotent by eventId: a replay changes nothing.
            if (database.progressDao().answerEvent(generationId, answer.eventId) != null) {
                return@withTransaction progressBefore
            }
            // No orphan SRS/XP for bogus deck/question ids (M7): an
            // answer for content that does not exist changes nothing.
            if (database.deckDao().deck(generationId, deckId) == null ||
                database.questionDao()
                    .question(generationId, deckId, answer.questionId.value) == null
            ) {
                return@withTransaction progressBefore
            }

            val questionId = answer.questionId.value
            val existingCard = database.srsDao().card(generationId, deckId, questionId)
            if (updatedSrs != null) {
                database.srsDao().upsertCard(
                    SrsCardEntity(
                        generationId = generationId,
                        deckId = deckId,
                        questionId = questionId,
                        ease = updatedSrs.ease,
                        intervalDays = updatedSrs.intervalDays,
                        dueAtMs = updatedSrs.dueMs,
                        reps = updatedSrs.reps,
                        lapses = updatedSrs.lapses,
                        lastReviewedAtMs = updatedSrs.lastReviewedMs,
                        streak = updatedSrs.streak,
                        suspended = existingCard?.suspended ?: false,
                        bookmarked = existingCard?.bookmarked ?: false,
                        // #109: "mastered" means currently mastered —
                        // a lapse (again) un-masters the card.
                        mastered = (existingCard?.mastered ?: false) &&
                            answer.srsGrade != SrsGrade.AGAIN,
                        note = existingCard?.note,
                        payloadJson = existingCard?.payloadJson,
                    ),
                )
            } else if (answer.srsGrade == SrsGrade.AGAIN &&
                existingCard?.mastered == true
            ) {
                database.srsDao().upsertCard(
                    existingCard.copy(mastered = false),
                )
            }

            database.progressDao().insertAnswerEvents(
                listOf(
                    AnswerHistoryEntity(
                        generationId = generationId,
                        eventId = answer.eventId,
                        deckId = deckId,
                        questionId = questionId,
                        sessionId = answer.sessionId.ifBlank { null },
                        answeredAtMs = nowMs,
                        correct = if (answer.skipped) null else answer.correct,
                        grade = answer.srsGrade?.wireName,
                        responseMs = answer.timeMs,
                        xpAwarded = answer.xpEarned,
                        payloadJson = answerPayloadJson(deckId, answer, nowMs),
                    ),
                ),
            )

            if (!answer.firstAttempt) {
                // Repeat presentations are history only: no XP/totals/
                // concept/streak/study-day folding (H6).
                database.profileDao().bumpLibraryVersion(profile.profileId, nowMs)
                return@withTransaction progressBefore
            }
            val hour = Instant.ofEpochMilli(nowMs)
                .atZone(ZoneId.systemDefault()).hour
            // #109: a skip is a blank, not study — it must not extend
            // the streak, mark today studied, or earn night-owl /
            // early-bird. Only an answered question does that.
            val studied = !answer.skipped
            val streakAfter = if (studied) {
                nextStreak(
                    progressBefore.lastStudyDay, todayKey, yesterdayKey,
                    progressBefore.streak,
                )
            } else {
                progressBefore.streak
            }
            val conceptStats = progressBefore.conceptStats.toMutableMap()
            val concept = answer.concept
            if (concept != null && !answer.skipped) {
                val previous = conceptStats[concept]
                conceptStats[concept] = ConceptStat(
                    correct = (previous?.correct ?: 0) + if (answer.correct) 1 else 0,
                    total = (previous?.total ?: 0) + 1,
                )
            }
            val progressAfter = progressBefore.copy(
                xp = progressBefore.xp + answer.xpEarned,
                lifetimeXp = progressBefore.lifetimeXp + answer.xpEarned,
                totalAnswered = progressBefore.totalAnswered +
                    if (answer.skipped) 0 else 1,
                totalCorrect = progressBefore.totalCorrect +
                    if (!answer.skipped && answer.correct) 1 else 0,
                totalIncorrect = progressBefore.totalIncorrect +
                    if (!answer.skipped && !answer.correct) 1 else 0,
                totalSkipped = progressBefore.totalSkipped +
                    if (answer.skipped) 1 else 0,
                studyTimeMs = progressBefore.studyTimeMs + answer.timeMs.coerceAtLeast(0L),
                streak = streakAfter,
                longestStreak = maxOf(progressBefore.longestStreak, streakAfter),
                lastStudyDay = if (studied) todayKey else progressBefore.lastStudyDay,
                studyDays = if (studied) {
                    progressBefore.studyDays + (
                        todayKey to ((progressBefore.studyDays[todayKey] ?: 0) + 1)
                        )
                } else {
                    progressBefore.studyDays
                },
                nightOwl = progressBefore.nightOwl || (studied && hour < 4),
                earlyBird = progressBefore.earlyBird ||
                    (studied && hour >= 4 && hour < 7),
                bestCombo = maxOf(progressBefore.bestCombo, answer.comboAfter),
                conceptStats = conceptStats,
            )
            database.progressDao().upsertProgress(
                progressAfter.toEntity(
                    generationId = generationId,
                    payloadJson = progressToJson(
                        progressAfter,
                        parseJsonObjectOrNull(existingProgress?.payloadJson),
                    ).toString(),
                    updatedAtMs = nowMs,
                ),
            )
            // Mutating write: staged previews bound to the old library
            // version are now stale (C2).
            database.profileDao().bumpLibraryVersion(profile.profileId, nowMs)
            progressAfter
        }
    }

    private fun answerPayloadJson(
        deckId: String,
        answer: CommittedAnswer,
        nowMs: Long,
    ): String {
        val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        fields["eventId"] = JsonPrimitive(answer.eventId)
        fields["deckId"] = JsonPrimitive(deckId)
        fields["questionId"] = JsonPrimitive(answer.questionId.value)
        fields["type"] = JsonPrimitive(answer.type.wireName)
        fields["difficulty"] = JsonPrimitive(answer.difficulty.wireName)
        answer.concept?.let { fields["concept"] = JsonPrimitive(it) }
        fields["correct"] = JsonPrimitive(answer.correct)
        fields["skipped"] = JsonPrimitive(answer.skipped)
        fields["xpEarned"] = JsonPrimitive(answer.xpEarned)
        answer.srsGrade?.let { fields["grade"] = JsonPrimitive(it.wireName) }
        fields["comboAfter"] = JsonPrimitive(answer.comboAfter)
        fields["timeMs"] = JsonPrimitive(answer.timeMs)
        fields["hintUsed"] = JsonPrimitive(answer.hintUsed)
        fields["firstAttempt"] = JsonPrimitive(answer.firstAttempt)
        if (answer.amended) fields["amended"] = JsonPrimitive(true)
        if (answer.sessionId.isNotBlank()) fields["sessionId"] = JsonPrimitive(answer.sessionId)
        fields["answeredAt"] = JsonPrimitive(nowMs)
        return JsonObject(fields).toString()
    }


    override suspend fun readinessItems(profile: AppProfile): List<ReadinessItem> =
        database.withTransaction {
            val generationId = activeGenerationId(profile)
                ?: return@withTransaction emptyList()
            val decks = database.deckDao().decks(generationId)
            val deckById = decks.associateBy { it.deckId }
            val cardByKey = database.srsDao().cards(generationId)
                .associateBy { it.deckId to it.questionId }
            fun item(
                deckId: String,
                questionId: String,
                concept: String?,
            ): ReadinessItem? {
                val deck = deckById[deckId] ?: return null
                val card = cardByKey[deckId to questionId]
                val seen = card != null && !card.isFlagOnly()
                return ReadinessItem(
                    deckId = deckId,
                    deckTitle = deck.title,
                    concept = concept,
                    dueMs = if (seen) card.dueAtMs else null,
                    weak = seen && isWeakCard(card.toSrsCard()),
                    suspended = card?.suspended == true,
                )
            }
            val deckItems = database.questionDao()
                .questionsForGeneration(generationId)
                .mapNotNull { item(it.deckId, it.questionId, it.concept) }
            // 29-type unification: preserved exam-grade deck questions
            // plan (and carry SRS) exactly like the original nine.
            val examGradeItems = parsePreservedExamQuestions(
                readPreservedBlobJson(generationId),
                container = "deck",
            )
                .mapNotNull {
                    item(it.containerId, it.question.id, it.question.concept)
                }
            deckItems + examGradeItems
        }

    override suspend fun amendAnswer(
        profile: AppProfile,
        deckId: String,
        amended: CommittedAnswer,
        updatedSrs: SrsCard,
        nowMs: Long,
    ): Progress? {
        if (profile == AppProfile.DEMO || !amended.amended || !amended.correct) {
            return null
        }
        return writeMutex.withLock {
            ensureProfileLocked(profile)
            val generationId = activeGenerationId(profile)
                ?: return@withLock null
            database.withTransaction {
                val stored = database.progressDao()
                    .answerEvent(generationId, amended.eventId)
                    ?: return@withTransaction null
                if (stored.deckId != deckId ||
                    stored.questionId != amended.questionId.value
                ) {
                    return@withTransaction null
                }
                val progressEntity = database.progressDao().progress(generationId)
                val progressBefore = progressEntity?.toModel() ?: Progress()
                // Replay of an already-amended event: no-op, same progress.
                if (stored.correct == true && stored.grade == amended.srsGrade?.wireName) {
                    return@withTransaction progressBefore
                }
                // Only a stored miss graded again can be amended.
                if (stored.correct != false || stored.grade != SrsGrade.AGAIN.wireName) {
                    return@withTransaction null
                }
                val existingCard = database.srsDao()
                    .card(generationId, deckId, amended.questionId.value)
                database.srsDao().upsertCard(
                    SrsCardEntity(
                        generationId = generationId,
                        deckId = deckId,
                        questionId = amended.questionId.value,
                        ease = updatedSrs.ease,
                        intervalDays = updatedSrs.intervalDays,
                        dueAtMs = updatedSrs.dueMs,
                        reps = updatedSrs.reps,
                        lapses = updatedSrs.lapses,
                        lastReviewedAtMs = updatedSrs.lastReviewedMs,
                        streak = updatedSrs.streak,
                        suspended = existingCard?.suspended ?: false,
                        bookmarked = existingCard?.bookmarked ?: false,
                        // Mastered was un-set by the lapse; amend does
                        // not invent it back (pre-miss state unknown).
                        mastered = existingCard?.mastered ?: false,
                        note = existingCard?.note,
                        payloadJson = existingCard?.payloadJson,
                    ),
                )
                database.progressDao().insertAnswerEvents(
                    listOf(
                        stored.copy(
                            correct = true,
                            grade = amended.srsGrade?.wireName,
                            xpAwarded = amended.xpEarned,
                            payloadJson = answerPayloadJson(deckId, amended, stored.answeredAtMs),
                        ),
                    ),
                )
                val xpDelta = amended.xpEarned - stored.xpAwarded
                val conceptStats = progressBefore.conceptStats.toMutableMap()
                val concept = amended.concept
                if (concept != null) {
                    val previous = conceptStats[concept]
                    if (previous != null) {
                        conceptStats[concept] = ConceptStat(
                            correct = minOf(previous.total, previous.correct + 1),
                            total = previous.total,
                        )
                    }
                }
                val progressAfter = progressBefore.copy(
                    xp = progressBefore.xp + xpDelta,
                    lifetimeXp = progressBefore.lifetimeXp + xpDelta,
                    totalCorrect = progressBefore.totalCorrect + 1,
                    totalIncorrect = maxOf(0, progressBefore.totalIncorrect - 1),
                    bestCombo = maxOf(progressBefore.bestCombo, amended.comboAfter),
                    conceptStats = conceptStats,
                )
                database.progressDao().upsertProgress(
                    progressAfter.toEntity(
                        generationId = generationId,
                        payloadJson = progressToJson(
                            progressAfter,
                            parseJsonObjectOrNull(progressEntity?.payloadJson),
                        ).toString(),
                        updatedAtMs = nowMs,
                    ),
                )
                database.profileDao().bumpLibraryVersion(profile.profileId, nowMs)
                progressAfter
            }
        }
    }

    override suspend fun commitExamGradeAnswer(
        profile: AppProfile,
        deckId: String,
        question: ExamQuestion,
        correct: Boolean,
        grade: SrsGrade,
        eventId: String,
        nowMs: Long,
        todayKey: String,
        yesterdayKey: String,
        scheduleSrs: Boolean,
    ): Boolean {
        if (profile == AppProfile.DEMO || eventId.isBlank() ||
            !question.type.examGrade
        ) {
            return false
        }
        return writeMutex.withLock {
            ensureProfileLocked(profile)
            val generationId = activeGenerationId(profile)
                ?: return@withLock false
            database.withTransaction {
                if (database.progressDao().answerEvent(generationId, eventId) != null) {
                    return@withTransaction true // idempotent replay
                }
                // Orphan guard: only a preserved exam-grade question of
                // this deck may create an SRS row outside the nine types.
                // Membership resolves from shadow rows / quarantine /
                // marker, not the blob column; an untrusted pool
                // knows no questions (fail closed, as a corrupt
                // blob parsed to none before).
                val known = when (
                    val state = database.settingsDao()
                        .preservedPoolStateForWrite(generationId)
                ) {
                    PreservedPoolState.Absent -> false
                    is PreservedPoolState.Present ->
                        parsePreservedExamQuestions(
                            state.json,
                            container = "deck",
                            containerId = deckId,
                        ).any { it.question.id == question.id }
                    is PreservedPoolState.Untrusted -> false
                }
                if (!known || database.deckDao().deck(generationId, deckId) == null) {
                    return@withTransaction false
                }
                val existingCard = database.srsDao()
                    .card(generationId, deckId, question.id)
                if (scheduleSrs) {
                val baseCard = existingCard
                    ?.takeIf { !it.isFlagOnly() }?.toSrsCard()
                val updated = schedule(baseCard, grade, nowMs)
                database.srsDao().upsertCard(
                    SrsCardEntity(
                        generationId = generationId,
                        deckId = deckId,
                        questionId = question.id,
                        ease = updated.ease,
                        intervalDays = updated.intervalDays,
                        dueAtMs = updated.dueMs,
                        reps = updated.reps,
                        lapses = updated.lapses,
                        lastReviewedAtMs = updated.lastReviewedMs,
                        streak = updated.streak,
                        suspended = existingCard?.suspended ?: false,
                        bookmarked = existingCard?.bookmarked ?: false,
                        mastered = (existingCard?.mastered ?: false) &&
                            grade != SrsGrade.AGAIN,
                        note = existingCard?.note,
                        payloadJson = existingCard?.payloadJson,
                    ),
                )
                }
                val xp = io.github.frxdwashere.knowly.core.domain.xpForAnswer(
                    correct = correct, skipped = false,
                    difficulty = question.difficulty, combo = 0,
                )
                val fields = LinkedHashMap<String, JsonElement>()
                fields["eventId"] = JsonPrimitive(eventId)
                fields["deckId"] = JsonPrimitive(deckId)
                fields["questionId"] = JsonPrimitive(question.id)
                fields["type"] = JsonPrimitive(question.type.wireName)
                fields["difficulty"] = JsonPrimitive(question.difficulty.wireName)
                question.concept?.let { fields["concept"] = JsonPrimitive(it) }
                fields["correct"] = JsonPrimitive(correct)
                fields["skipped"] = JsonPrimitive(false)
                fields["xpEarned"] = JsonPrimitive(xp)
                if (scheduleSrs) {
                    fields["grade"] = JsonPrimitive(grade.wireName)
                }
                fields["examGrade"] = JsonPrimitive(true)
                fields["answeredAt"] = JsonPrimitive(nowMs)
                database.progressDao().insertAnswerEvents(
                    listOf(
                        AnswerHistoryEntity(
                            generationId = generationId,
                            eventId = eventId,
                            deckId = deckId,
                            questionId = question.id,
                            sessionId = null,
                            answeredAtMs = nowMs,
                            correct = correct,
                            grade = if (scheduleSrs) {
                                grade.wireName
                            } else null,
                            responseMs = 0L,
                            xpAwarded = xp,
                            payloadJson = JsonObject(fields).toString(),
                        ),
                    ),
                )
                val progressEntity = database.progressDao().progress(generationId)
                val before = progressEntity?.toModel() ?: Progress()
                val streakAfter = nextStreak(
                    before.lastStudyDay, todayKey, yesterdayKey, before.streak,
                )
                val conceptStats = before.conceptStats.toMutableMap()
                question.concept?.let { concept ->
                    val previous = conceptStats[concept]
                    conceptStats[concept] = ConceptStat(
                        correct = (previous?.correct ?: 0) + if (correct) 1 else 0,
                        total = (previous?.total ?: 0) + 1,
                    )
                }
                val after = before.copy(
                    xp = before.xp + xp,
                    lifetimeXp = before.lifetimeXp + xp,
                    totalAnswered = before.totalAnswered + 1,
                    totalCorrect = before.totalCorrect + if (correct) 1 else 0,
                    totalIncorrect = before.totalIncorrect + if (correct) 0 else 1,
                    streak = streakAfter,
                    longestStreak = maxOf(before.longestStreak, streakAfter),
                    lastStudyDay = todayKey,
                    studyDays = before.studyDays + (
                        todayKey to ((before.studyDays[todayKey] ?: 0) + 1)
                        ),
                    conceptStats = conceptStats,
                )
                database.progressDao().upsertProgress(
                    after.toEntity(
                        generationId = generationId,
                        payloadJson = progressToJson(
                            after,
                            parseJsonObjectOrNull(progressEntity?.payloadJson),
                        ).toString(),
                        updatedAtMs = nowMs,
                    ),
                )
                database.profileDao().bumpLibraryVersion(profile.profileId, nowMs)
                true
            }
        }
    }

    override suspend fun finishSession(
        profile: AppProfile,
        sessionId: String,
        mode: SessionMode,
        deckId: String?,
        summary: SessionSummary,
        startedAtMs: Long,
        endedAtMs: Long,
    ) {
        writeMutex.withLock {
            ensureProfileLocked(profile)
            val generationId = activeGenerationId(profile) ?: return@withLock
            database.withTransaction {
                // Replay of a recorded session changes nothing: the
                // stored summary is not overwritten and quiz counters
                // are not folded twice (M7).
                val alreadyRecorded = database.progressDao()
                    .sessionSummary(generationId, sessionId) != null
                if (alreadyRecorded) return@withTransaction
                database.progressDao().upsertSessionSummary(
                    SessionSummaryEntity(
                        generationId = generationId,
                        sessionId = sessionId,
                        deckId = deckId,
                        mode = mode.name.lowercase(Locale.ROOT),
                        startedAtMs = startedAtMs,
                        endedAtMs = endedAtMs,
                        total = summary.total,
                        correct = summary.correct,
                        xpAwarded = summary.xpEarned,
                        payloadJson = sessionPayloadJson(
                            sessionId, mode, deckId, summary, startedAtMs, endedAtMs,
                        ),
                    ),
                )
                // Quiz counters fold once per new quiz session; per-answer
                // folding in commitAnswer cannot know them.
                run {
                    val existing = database.progressDao().progress(generationId)
                    val before = existing?.toModel() ?: Progress()
                    val quizCredit = mode == SessionMode.QUIZ && summary.answered > 0
                    val after = before.copy(
                        appliedSessionIds = (before.appliedSessionIds + sessionId)
                            .filter { it.isNotBlank() }.distinct().takeLast(512),
                        quizzesCompleted = before.quizzesCompleted + if (quizCredit) 1 else 0,
                        perfectQuizzes = before.perfectQuizzes +
                            if (quizCredit && summary.skipped == 0 &&
                                summary.correct == summary.answered
                            ) {
                                1
                            } else {
                                0
                            },
                        bestAccuracy = if (quizCredit) {
                            maxOf(before.bestAccuracy, summary.accuracyPercent)
                        } else {
                            before.bestAccuracy
                        },
                    )
                    database.progressDao().upsertProgress(
                        after.toEntity(
                            generationId = generationId,
                            payloadJson = progressToJson(
                                after,
                                parseJsonObjectOrNull(existing?.payloadJson),
                            ).toString(),
                            updatedAtMs = endedAtMs,
                        ),
                    )
                }
                database.profileDao().bumpLibraryVersion(profile.profileId, endedAtMs)
            }
        }
    }

    override suspend fun sessionHistory(
        profile: AppProfile,
    ): List<SessionHistoryEntry> {
        val generationId = activeGenerationId(profile) ?: return emptyList()
        return database.progressDao().sessionSummaries(generationId)
            .map { entity ->
                val payload = parseJsonObjectOrNull(entity.payloadJson)
                val answered = payload?.longOrNull("answered")
                    ?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()
                    ?: entity.total
                val config = payload?.get("config") as? JsonObject
                SessionHistoryEntry(
                    sessionId = entity.sessionId,
                    deckId = entity.deckId,
                    mode = entity.mode,
                    startedAtMs = entity.startedAtMs,
                    endedAtMs = entity.endedAtMs,
                    total = entity.total,
                    answered = answered.coerceAtMost(entity.total),
                    correct = entity.correct,
                    xpEarned = entity.xpAwarded,
                    durationMs = payload?.longOrNull("durationMs")
                        ?.coerceAtLeast(0L)
                        ?: (entity.endedAtMs - entity.startedAtMs)
                            .coerceAtLeast(0L),
                    percentage = payload?.doubleOrNull("percentage")
                        ?.takeIf { it.isFinite() },
                    passingScore = (config?.longOrNull("passingScore")
                        ?: payload?.longOrNull("passingScore"))
                        ?.coerceIn(0L, 100L)?.toInt(),
                )
            }
            .sortedBy { it.endedAtMs }
    }

    override suspend fun grantXp(
        profile: AppProfile,
        amount: Int,
        source: String,
        idempotencyKey: String,
        nowMs: Long,
    ): XpGrantResult {
        // Demo progress is seeded/ephemeral and social awards
        // never target it; refuse before touching the database.
        if (profile == AppProfile.DEMO) {
            return XpGrantResult.Rejected(Progress())
        }
        return writeMutex.withLock {
            ensureProfileLocked(profile)
            val generationId = activeGenerationId(profile)
                ?: return@withLock XpGrantResult.Rejected(Progress())
            database.withTransaction {
                val existing = database.progressDao().progress(generationId)
                val before = existing?.toModel() ?: Progress()
                val transition = applyXpGrant(
                    progress = before,
                    payload = parseJsonObjectOrNull(existing?.payloadJson),
                    amount = amount,
                    source = source,
                    idempotencyKey = idempotencyKey,
                )
                val granted = transition.result as? XpGrantResult.Granted
                    ?: return@withTransaction transition.result
                database.progressDao().upsertProgress(
                    granted.progress.toEntity(
                        generationId = generationId,
                        payloadJson = transition.payloadJson,
                        updatedAtMs = nowMs,
                    ),
                )
                database.profileDao()
                    .bumpLibraryVersion(profile.profileId, nowMs)
                granted
            }
        }
    }

    private fun sessionPayloadJson(
        sessionId: String,
        mode: SessionMode,
        deckId: String?,
        summary: SessionSummary,
        startedAtMs: Long,
        endedAtMs: Long,
    ): String {
        val fields = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        fields["id"] = JsonPrimitive(sessionId)
        deckId?.let { fields["deckId"] = JsonPrimitive(it) }
        fields["mode"] = JsonPrimitive(mode.name.lowercase(Locale.ROOT))
        fields["total"] = JsonPrimitive(summary.total)
        fields["answered"] = JsonPrimitive(summary.answered)
        fields["correct"] = JsonPrimitive(summary.correct)
        fields["incorrect"] = JsonPrimitive(summary.incorrect)
        fields["skipped"] = JsonPrimitive(summary.skipped)
        fields["durationMs"] = JsonPrimitive(summary.durationMs)
        fields["xpEarned"] = JsonPrimitive(summary.xpEarned)
        fields["bestCombo"] = JsonPrimitive(summary.bestCombo)
        fields["percentage"] = JsonPrimitive(summary.accuracyPercent)
        fields["startedAt"] = JsonPrimitive(startedAtMs)
        fields["endedAt"] = JsonPrimitive(endedAtMs)
        fields["createdAt"] = JsonPrimitive(endedAtMs)
        return JsonObject(fields).toString()
    }

    override suspend fun setBookmarked(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        bookmarked: Boolean,
    ) {
        updateCardFlags(profile, deckId, questionId) {
            it.copy(bookmarked = bookmarked)
        }
    }

    override suspend fun setSuspended(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        suspended: Boolean,
    ) {
        updateCardFlags(profile, deckId, questionId) {
            it.copy(suspended = suspended)
        }
    }

    override suspend fun setDeckFavorite(
        profile: AppProfile,
        deckId: String,
        favorite: Boolean,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile) ?: return@withLock false
        val existing = database.deckDao().deck(generationId, deckId)
            ?: return@withLock false
        database.withTransaction {
            database.deckDao().upsertDeck(existing.copy(favorite = favorite))
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun setQuestionNote(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        note: String?,
    ): Boolean {
        if (profile == AppProfile.DEMO) return false
        val cleaned = note?.trim()?.takeIf { it.isNotEmpty() }
        // Reuse the flag-row path: it refuses bogus question ids
        // (native and preserved exam-grade ids of the deck are
        // both writable) and creates a flag-only SRS row when the
        // card was never reviewed.
        return updateCardFlags(profile, deckId, questionId) {
            it.copy(note = cleaned)
        }
    }

    override suspend fun timetableSlots(
        profile: AppProfile,
    ): List<TimetableSlot> {
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile) ?: return emptyList()
        val blob = database.settingsDao()
            .opaqueBlob(generationId, TimetableCodec.BLOB_KEY)
        return TimetableCodec.decode(blob?.blobJson)
    }

    override suspend fun saveTimetableSlots(
        profile: AppProfile,
        slots: List<TimetableSlot>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val json = TimetableCodec.encode(slots)
        database.withTransaction {
            database.settingsDao().upsertOpaqueBlobs(
                listOf(
                    OpaqueBlobEntity(
                        generationId = generationId,
                        blobKey = TimetableCodec.BLOB_KEY,
                        blobJson = json,
                        byteSize = json.toByteArray(Charsets.UTF_8)
                            .size.toLong(),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun binderLabels(
        profile: AppProfile,
    ): List<BinderLabel> {
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile) ?: return emptyList()
        val blob = database.settingsDao()
            .opaqueBlob(generationId, BinderLabelCodec.BLOB_KEY)
        return BinderLabelCodec.decode(blob?.blobJson)
    }

    override suspend fun saveBinderLabels(
        profile: AppProfile,
        labels: List<BinderLabel>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val json = BinderLabelCodec.encode(labels)
        database.withTransaction {
            database.settingsDao().upsertOpaqueBlobs(
                listOf(
                    OpaqueBlobEntity(
                        generationId = generationId,
                        blobKey = BinderLabelCodec.BLOB_KEY,
                        blobJson = json,
                        byteSize = json.toByteArray(Charsets.UTF_8)
                            .size.toLong(),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    /**
     * Web `deleteLabel`: drop the label and peel it off decks
     * (payload `labelIds`), courses/modules (`label_ids_json`)
     * and papers (the `state:papers` blob), all in one
     * transaction so no surface can show a dangling label id.
     */
    override suspend fun deleteBinderLabel(
        profile: AppProfile,
        labelId: String,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val labelsBlob = database.settingsDao()
            .opaqueBlob(generationId, BinderLabelCodec.BLOB_KEY)
        val labels = BinderLabelCodec.decode(labelsBlob?.blobJson)
        if (labels.none { it.id == labelId }) return@withLock false
        val decks = database.deckDao().decks(generationId)
        val courses = database.structuredDao().courses(generationId)
        val modules = database.structuredDao().modules(generationId)
        val papersBlob = database.settingsDao()
            .opaqueBlob(generationId, PaperShelfCodec.BLOB_KEY)
        val peeledPapers = papersBlob?.blobJson
            ?.let { peelLabelFromPapers(it, labelId) }
        val labelsJson = BinderLabelCodec.encode(
            labels.filter { it.id != labelId },
        )
        database.withTransaction {
            val blobs = mutableListOf(
                OpaqueBlobEntity(
                    generationId = generationId,
                    blobKey = BinderLabelCodec.BLOB_KEY,
                    blobJson = labelsJson,
                    byteSize = labelsJson.toByteArray(Charsets.UTF_8)
                        .size.toLong(),
                    updatedAtMs = clock(),
                ),
            )
            if (peeledPapers != null &&
                peeledPapers != papersBlob?.blobJson
            ) {
                blobs += OpaqueBlobEntity(
                    generationId = generationId,
                    blobKey = PaperShelfCodec.BLOB_KEY,
                    blobJson = peeledPapers,
                    byteSize = peeledPapers.toByteArray(Charsets.UTF_8)
                        .size.toLong(),
                    updatedAtMs = clock(),
                )
            }
            database.settingsDao().upsertOpaqueBlobs(blobs)
            decks.forEach { deck ->
                val payload = parseJsonObjectOrNull(deck.payloadJson)
                if (payload != null &&
                    labelId in payload.stringList("labelIds")
                ) {
                    database.deckDao().upsertDeck(
                        deck.copy(
                            payloadJson = payloadWithLabelIds(
                                payload,
                                payload.stringList("labelIds")
                                    .filter { it != labelId },
                            ),
                        ),
                    )
                }
            }
            val peeledCourses = courses.mapNotNull { course ->
                val ids = parseJsonOrNull(course.labelIdsJson)
                    ?.let { (it as? JsonArray) }
                    ?.mapNotNull { el ->
                        (el as? JsonPrimitive)
                            ?.takeIf { p -> p.isString }?.content
                    }.orEmpty()
                if (labelId in ids) {
                    course.copy(
                        labelIdsJson = jsonStringArray(
                            ids.filter { it != labelId },
                        ),
                        updatedAtMs = clock(),
                    )
                } else {
                    null
                }
            }
            if (peeledCourses.isNotEmpty()) {
                database.structuredDao().upsertCourses(peeledCourses)
            }
            val peeledModules = modules.mapNotNull { module ->
                val ids = parseJsonOrNull(module.labelIdsJson)
                    ?.let { (it as? JsonArray) }
                    ?.mapNotNull { el ->
                        (el as? JsonPrimitive)
                            ?.takeIf { p -> p.isString }?.content
                    }.orEmpty()
                if (labelId in ids) {
                    module.copy(
                        labelIdsJson = jsonStringArray(
                            ids.filter { it != labelId },
                        ),
                        updatedAtMs = clock(),
                    )
                } else {
                    null
                }
            }
            if (peeledModules.isNotEmpty()) {
                database.structuredDao().upsertModules(peeledModules)
            }
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun setDeckLabelIds(
        profile: AppProfile,
        deckId: String,
        labelIds: List<String>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val existing = database.deckDao().deck(generationId, deckId)
            ?: return@withLock false
        val payload = parseJsonObjectOrNull(existing.payloadJson)
            ?: JsonObject(emptyMap())
        database.withTransaction {
            database.deckDao().upsertDeck(
                existing.copy(
                    payloadJson = payloadWithLabelIds(
                        payload, labelIds.distinct(),
                    ),
                ),
            )
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun setCourseLabelIds(
        profile: AppProfile,
        courseId: String,
        labelIds: List<String>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val existing = database.structuredDao()
            .course(generationId, courseId) ?: return@withLock false
        database.withTransaction {
            database.structuredDao().upsertCourses(
                listOf(
                    existing.copy(
                        labelIdsJson = jsonStringArray(
                            labelIds.distinct(),
                        ),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao()
                .bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun setModuleLabelIds(
        profile: AppProfile,
        moduleId: String,
        labelIds: List<String>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        promoteLegacyStructuredLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val existing = database.structuredDao()
            .module(generationId, moduleId) ?: return@withLock false
        database.withTransaction {
            database.structuredDao().upsertModules(
                listOf(
                    existing.copy(
                        labelIdsJson = jsonStringArray(
                            labelIds.distinct(),
                        ),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao()
                .bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun paperSummaries(
        profile: AppProfile,
    ): List<PaperSummary> {
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return emptyList()
        val blob = database.settingsDao()
            .opaqueBlob(generationId, PaperShelfCodec.BLOB_KEY)
        return PaperShelfCodec.summaries(blob?.blobJson)
    }

    override suspend fun setPaperLabelIds(
        profile: AppProfile,
        paperId: String,
        labelIds: List<String>,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val blob = database.settingsDao()
            .opaqueBlob(generationId, PaperShelfCodec.BLOB_KEY)
            ?: return@withLock false
        // Null = missing paper or corrupt blob: write nothing,
        // never destroy a damaged shelf over a label toggle.
        val next = PaperShelfCodec.withLabelIds(
            blob.blobJson, paperId, labelIds,
        ) ?: return@withLock false
        database.withTransaction {
            database.settingsDao().upsertOpaqueBlobs(
                listOf(
                    OpaqueBlobEntity(
                        generationId = generationId,
                        blobKey = PaperShelfCodec.BLOB_KEY,
                        blobJson = next,
                        byteSize = next.toByteArray(Charsets.UTF_8)
                            .size.toLong(),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao()
                .bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun addPaperSitting(
        profile: AppProfile,
        paperId: String,
        score: Int,
        minutes: Int?,
        notes: String?,
    ): Boolean = rewritePapersBlob(profile) { blobJson ->
        // Total comes from the snapshotted questions in the
        // blob, never the caller, so a stale shelf cannot log
        // a sitting against the wrong paper size.
        val total = PaperShelfCodec.questionCount(
            blobJson, paperId,
        ) ?: return@rewritePapersBlob null
        if (score < 0 || score > total ||
            (minutes != null && minutes < 0)
        ) {
            return@rewritePapersBlob null
        }
        PaperShelfCodec.withSitting(
            blobJson,
            paperId,
            PaperSittingSummary(
                id = UUID.randomUUID().toString(),
                takenAtMs = clock(),
                score = score,
                total = total,
                percentage = PaperSittingLogic
                    .percentage(score, total).toDouble(),
                minutes = minutes,
                notes = notes?.trim()?.takeIf { it.isNotEmpty() },
            ),
        )
    }

    override suspend fun removePaperSitting(
        profile: AppProfile,
        paperId: String,
        sittingId: String,
    ): Boolean = rewritePapersBlob(profile) { blobJson ->
        PaperShelfCodec.withoutSitting(
            blobJson, paperId, sittingId,
        )
    }

    override suspend fun deletePaper(
        profile: AppProfile,
        paperId: String,
    ): Boolean = rewritePapersBlob(profile) { blobJson ->
        PaperShelfCodec.withoutPaper(blobJson, paperId)
    }

    /**
     * One guarded `state:papers` rewrite: demo and a missing
     * blob write nothing; a null transform result (missing
     * paper/sitting, corrupt blob, invalid sitting) writes
     * nothing, so a damaged shelf is never destroyed.
     */
    private suspend fun rewritePapersBlob(
        profile: AppProfile,
        transform: (String) -> String?,
    ): Boolean = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock false
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        val blob = database.settingsDao()
            .opaqueBlob(generationId, PaperShelfCodec.BLOB_KEY)
            ?: return@withLock false
        val next = transform(blob.blobJson)
            ?: return@withLock false
        database.withTransaction {
            database.settingsDao().upsertOpaqueBlobs(
                listOf(
                    OpaqueBlobEntity(
                        generationId = generationId,
                        blobKey = PaperShelfCodec.BLOB_KEY,
                        blobJson = next,
                        byteSize = next.toByteArray(Charsets.UTF_8)
                            .size.toLong(),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao()
                .bumpLibraryVersion(profile.profileId, clock())
        }
        true
    }

    override suspend fun paperReprint(
        profile: AppProfile,
        paperId: String,
    ): PaperReprint? {
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile) ?: return null
        val blob = database.settingsDao()
            .opaqueBlob(generationId, PaperShelfCodec.BLOB_KEY)
        return PaperShelfCodec.snapshot(blob?.blobJson, paperId)
    }

    override suspend fun savePaperToShelf(
        profile: AppProfile,
        title: String,
        config: PaperPrintConfig,
        questions: List<Question>,
        examGrade: List<PaperExamGradeQuestion>,
        deckIds: List<String>,
    ): String? = writeMutex.withLock {
        if (profile == AppProfile.DEMO) return@withLock null
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock null
        val blob = database.settingsDao()
            .opaqueBlob(generationId, PaperShelfCodec.BLOB_KEY)
        val paperId = "paper-" + UUID.randomUUID().toString()
        // Null = empty pool or corrupt blob: write nothing,
        // never destroy a damaged shelf over a save.
        val next = PaperShelfCodec.withNewPaper(
            blobJson = blob?.blobJson,
            paperId = paperId,
            title = title,
            createdAtMs = clock(),
            config = config,
            questions = questions,
            examGrade = examGrade,
            deckIds = deckIds,
        ) ?: return@withLock null
        database.withTransaction {
            database.settingsDao().upsertOpaqueBlobs(
                listOf(
                    OpaqueBlobEntity(
                        generationId = generationId,
                        blobKey = PaperShelfCodec.BLOB_KEY,
                        blobJson = next,
                        byteSize = next.toByteArray(Charsets.UTF_8)
                            .size.toLong(),
                        updatedAtMs = clock(),
                    ),
                ),
            )
            database.profileDao()
                .bumpLibraryVersion(profile.profileId, clock())
        }
        paperId
    }

    /** Deck payload with `labelIds` set, or removed when empty. */
    private fun payloadWithLabelIds(
        payload: JsonObject,
        labelIds: List<String>,
    ): String? {
        val fields = LinkedHashMap<String, JsonElement>(payload)
        if (labelIds.isEmpty()) {
            fields.remove("labelIds")
        } else {
            fields["labelIds"] = stringArrayJson(labelIds)
        }
        return fields.takeIf { it.isNotEmpty() }
            ?.let { JsonObject(it).toJsonText() }
    }

    /**
     * Peel [labelId] from every paper in the `state:papers`
     * blob, preserving every other field verbatim. Null when the
     * blob is not a JSON array (left untouched, never destroyed).
     */
    private fun peelLabelFromPapers(
        blobJson: String,
        labelId: String,
    ): String? {
        val root = parseJsonOrNull(blobJson) as? JsonArray
            ?: return null
        return JsonArray(
            root.map { element ->
                val obj = element as? JsonObject ?: return@map element
                val ids = obj.stringList("labelIds")
                if (labelId !in ids) {
                    element
                } else {
                    val fields = LinkedHashMap<String, JsonElement>(obj)
                    fields["labelIds"] = stringArrayJson(
                        ids.filter { it != labelId },
                    )
                    JsonObject(fields)
                }
            },
        ).toJsonText()
    }

    /**
     * Apply a flag/note update to one card row, creating a
     * flag-only row when the question was never reviewed. False
     * (nothing written) for a missing deck or a question outside
     * the deck's pool — native nine-type and preserved exam-grade
     * questions are both writable; bogus ids get no orphan flag
     * row (M7).
     */
    private suspend fun updateCardFlags(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        update: (SrsCardEntity) -> SrsCardEntity,
    ): Boolean = writeMutex.withLock {
        ensureProfileLocked(profile)
        val generationId = activeGenerationId(profile)
            ?: return@withLock false
        database.withTransaction {
            if (database.deckDao().deck(generationId, deckId) == null) {
                return@withTransaction false
            }
            val nativeExists = database.questionDao()
                .question(generationId, deckId, questionId.value) != null
            // The preserved pool is resolved (cached parse) only
            // when the id is not native, keeping the common flag
            // write off the pool entirely. Resolution reads
            // shadow rows / quarantine / marker, not the blob
            // column; an untrusted pool knows no questions.
            val known = nativeExists || isKnownDeckQuestion(
                questionId = questionId.value,
                deckId = deckId,
                nativeExists = false,
                preserved = preservedDeckQuestions(
                    when (
                        val state = database.settingsDao()
                            .preservedPoolStateForWrite(generationId)
                    ) {
                        PreservedPoolState.Absent -> null
                        is PreservedPoolState.Present -> state.json
                        is PreservedPoolState.Untrusted -> null
                    },
                ),
            )
            if (!known) return@withTransaction false
            val existing = database.srsDao()
                .card(generationId, deckId, questionId.value)
                ?: newFlagCardEntity(generationId, deckId, questionId.value)
            database.srsDao().upsertCard(update(existing))
            database.profileDao().bumpLibraryVersion(profile.profileId, clock())
            true
        }
    }

    private companion object {
        const val MAX_STAGED_IMPORTS: Int = 8

        /**
         * Tables every preserved-pool write touches, tracked
         * for flow invalidation instead of `opaque_blobs`:
         * the pool write seam rewrites shadow rows,
         * quarantine, and marker together (a pool state is
         * always carried by at least one of the three, and
         * every write deletes/re-inserts its carrier), and
         * generation copy/prune/erase and explicit pool
         * deletion clear them together. Other opaque blobs
         * (timetable, labels, shelves) feed none of the
         * observed states, so their writes no longer
         * re-emit library/deck/structured flows.
         */
        const val PRESERVED_POOL_DAMAGED_MESSAGE: String =
            "The exam-grade question pool is damaged, so decks " +
                "cannot be merged or split until it is repaired."

        val PRESERVED_POOL_TABLES: Array<String> = arrayOf(
            "preserved_exam_question_shadows",
            "preserved_blob_quarantine",
            "preserved_blob_presence",
        )

        /** IN-list chunk for exam card state (API 26 SQLite: 999 vars max). */
        const val EXAM_CARD_STATE_CHUNK: Int = 400
        const val EXAM_GRADE_SORT_OFFSET: Int = 1_000_000
        const val SEARCH_CANDIDATE_LIMIT: Int = 200
        const val SEARCH_RESULT_LIMIT: Int = 50
        val EXPORT_STAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
    }
}

// ------------------------------------------------------------ conversions

/** Raw aggregate reads for one library emission; see loadLibraryState. */
private data class LibrarySnapshot(
    val rows: List<DeckLibraryRow>,
    val totalDeckQuestions: Int,
    val progress: Progress,
    val preservedBlobJson: String?,
)

/** Raw reads for a batch deck-pool load; see deckPools(). */
private data class BatchDeckSnapshot(
    val decks: List<DeckEntity>,
    val questions: List<QuestionEntity>,
    val cards: List<SrsCardEntity>,
    val preservedBlobJson: String?,
)

/** Raw reads for one deck load; see deck(). */
private data class DeckSnapshot(
    val deck: DeckEntity,
    val questions: List<QuestionEntity>,
    val cards: List<SrsCardEntity>,
    val preservedBlobJson: String?,
)

private val AppProfile.profileId: String
    get() = if (this == AppProfile.DEMO) ProfileIds.DEMO else ProfileIds.LOCAL

private val AppProfile.profileKind: ProfileKind
    get() = if (this == AppProfile.DEMO) ProfileKind.DEMO else ProfileKind.LOCAL

private fun QuestionEntity.toModel() = questionPayloadToModel(
    payloadJson = payloadJson,
    questionId = questionId,
    typeWireName = type,
    promptText = promptText,
    answerText = answerText,
    difficultyWireName = difficulty,
    concept = concept,
)

private fun ProgressEntity.toModel(): Progress {
    val payload = parseJsonObjectOrNull(payloadJson)
    // Corrupt-state repair on read (web #122): a damaged row must not
    // surface negative totals or >100% accuracy to the UI/graders.
    fun count(value: Long): Int =
        value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    return Progress(
        xp = xp.coerceAtLeast(0L),
        lifetimeXp = lifetimeXp.coerceAtLeast(0L),
        totalAnswered = count(totalAnswered),
        totalCorrect = count(totalCorrect),
        totalIncorrect = count(totalIncorrect),
        totalSkipped = count(totalSkipped),
        studyTimeMs = studyTimeMs.coerceAtLeast(0L),
        streak = streak.coerceAtLeast(0),
        longestStreak = longestStreak.coerceAtLeast(0),
        lastStudyDay = lastStudyDay,
        studyDays = studyDaysFromProgressJson(payload),
        nightOwl = nightOwl,
        earlyBird = earlyBird,
        unlockedAchievements = unlockedAchievementsFromProgressJson(payload),
        perfectQuizzes = perfectQuizzes.coerceAtLeast(0),
        quizzesCompleted = quizzesCompleted.coerceAtLeast(0),
        bestAccuracy = if (bestAccuracy.isFinite()) {
            bestAccuracy.coerceIn(0.0, 100.0)
        } else {
            0.0
        },
        bestCombo = bestCombo.coerceAtLeast(0),
        conceptStats = conceptStatsFromProgressJson(payload),
        appliedSessionIds = (payload?.stringList("appliedSessionIds") ?: emptyList())
            .filter { it.isNotBlank() }.distinct().takeLast(512),
    )
}

private fun Progress.toEntity(
    generationId: String,
    payloadJson: String?,
    updatedAtMs: Long,
): ProgressEntity = ProgressEntity(
    generationId = generationId,
    xp = xp,
    lifetimeXp = lifetimeXp,
    totalAnswered = totalAnswered.toLong(),
    totalCorrect = totalCorrect.toLong(),
    totalIncorrect = totalIncorrect.toLong(),
    totalSkipped = totalSkipped.toLong(),
    studyTimeMs = studyTimeMs,
    streak = streak,
    longestStreak = longestStreak,
    lastStudyDay = lastStudyDay,
    nightOwl = nightOwl,
    earlyBird = earlyBird,
    perfectQuizzes = perfectQuizzes,
    quizzesCompleted = quizzesCompleted,
    bestAccuracy = bestAccuracy,
    bestCombo = bestCombo,
    payloadJson = payloadJson,
    updatedAtMs = updatedAtMs,
)
