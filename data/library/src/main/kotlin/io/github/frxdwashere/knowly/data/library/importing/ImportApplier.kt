package io.github.frxdwashere.knowly.data.library.importing

import androidx.room.withTransaction
import io.github.frxdwashere.knowly.data.library.backup.ExternalBackupSnapshot
import io.github.frxdwashere.knowly.data.library.backup.PRESERVED_QUESTIONS_KEY
import io.github.frxdwashere.knowly.data.library.backup.PreservedPoolState
import io.github.frxdwashere.knowly.data.library.backup.mergePreservedEntries
import io.github.frxdwashere.knowly.data.library.backup.replaceStudySystemsBackup
import io.github.frxdwashere.knowly.data.library.backup.studySystemsProfileKey
import io.github.frxdwashere.knowly.data.library.db.AnswerHistoryEntity
import io.github.frxdwashere.knowly.data.library.db.BackupRecoverySnapshotEntity
import io.github.frxdwashere.knowly.data.library.db.DeckEntity
import io.github.frxdwashere.knowly.data.library.db.GenerationEntity
import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabase
import io.github.frxdwashere.knowly.data.library.db.OpaqueBlobEntity
import io.github.frxdwashere.knowly.data.library.db.ProfileEntity
import io.github.frxdwashere.knowly.data.library.db.ProfilePointerEntity
import io.github.frxdwashere.knowly.data.library.db.ProgressEntity
import io.github.frxdwashere.knowly.data.library.db.QuestionEntity
import io.github.frxdwashere.knowly.data.library.db.SearchDocumentEntity
import io.github.frxdwashere.knowly.data.library.db.SessionSummaryEntity
import io.github.frxdwashere.knowly.data.library.db.SettingsEntity
import io.github.frxdwashere.knowly.data.library.db.SrsCardEntity
import io.github.frxdwashere.knowly.data.library.generation.GenerationInfo
import io.github.frxdwashere.knowly.data.library.generation.GenerationLogic
import io.github.frxdwashere.knowly.data.library.generation.GenerationPointer
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.GenerationState
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import io.github.frxdwashere.knowly.data.library.mapping.mergeStagedDeckPreservingState
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.toProperExamAttemptEntity
import io.github.frxdwashere.knowly.data.library.mapping.toProperExamEntity
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import io.github.frxdwashere.knowly.data.library.mapping.toEntity
import io.github.frxdwashere.knowly.data.library.search.ShadowText
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Transactional import apply (blueprint sections 6-7; Wave 4 slice A).
 *
 * Both apply shapes build a candidate generation beside the active one
 * and swap the profile pointer in a single Room transaction:
 * - [applyAsNewGeneration]: backup restore / demo seed. The candidate
 *   is built from the staged import; the prior generation becomes
 *   PREVIOUS (recovery point).
 * - [applyDecksIntoActiveGeneration]: deck import. The candidate
 *   starts as an exact copy (recovery snapshot) of the active
 *   generation, same-id decks are replaced inside the copy with study
 *   state preserved by question id (C1), and the swap leaves the
 *   pre-import generation as PREVIOUS. The active generation is never
 *   mutated in place, so readers never see a half-replaced deck (M8).
 *
 * Every swap executes [GenerationLogic.planSwap]: old PREVIOUS is
 * demoted to RETIRED and retention pruning runs in the same
 * transaction (H2), bounded at active + previous + pinned. Every swap
 * also increments the pointer's library version (C2).
 *
 * Demo isolation is enforced here, not only at the repository surface
 * (H9 data half): deck/backup imports into the demo profile and seeds
 * into a non-demo profile are refused, as is any staged import whose
 * profile kind disagrees with the stored profile row.
 *
 * Constructor-injected database/clock/id generator; coordinator wires DI.
 * No network construction anywhere in this layer.
 */
class ImportApplier(
    private val database: KnowlyDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newGenerationId: () -> String = { "gen-" + UUID.randomUUID().toString() },
) {

    /** First-run bootstrap: profile row + empty active generation. Idempotent. */
    suspend fun ensureProfile(
        profileId: String,
        kind: ProfileKind,
        displayName: String,
    ): GenerationPointer = database.withTransaction {
        val now = clock()
        val existingProfile = database.profileDao().profile(profileId)
        if (existingProfile == null) {
            database.profileDao().upsertProfile(
                ProfileEntity(
                    profileId = profileId,
                    kind = kind.name,
                    displayName = displayName,
                    isDemo = GenerationLogic.isDemoProfile(profileId, kind),
                    createdAtMs = now,
                    updatedAtMs = now,
                ),
            )
        } else {
            check(existingProfile.kind == kind.name) {
                "profile $profileId is ${existingProfile.kind}, not ${kind.name}"
            }
        }
        val existing = database.profileDao().pointer(profileId)
        if (existing != null) {
            // Dangling-pointer rescue (M3): if the generation row is
            // gone but content rows remain under its id, recreating the
            // row resurrects the library instead of reading as empty
            // (and export refusing / overwriting a real backup).
            if (database.generationDao().generation(existing.activeGenerationId) == null) {
                database.generationDao().insertGeneration(
                    GenerationEntity(
                        generationId = existing.activeGenerationId,
                        profileId = profileId,
                        state = GenerationState.ACTIVE.name,
                        source = GenerationSource.MIGRATION.name,
                        createdAtMs = now,
                        validatedAtMs = now,
                        deckCount = database.deckDao()
                            .deckCount(existing.activeGenerationId),
                        questionCount = database.questionDao()
                            .questionCount(existing.activeGenerationId),
                        manifestJson = null,
                    ),
                )
            }
            return@withTransaction GenerationPointer(
                profileId = existing.profileId,
                activeGenerationId = existing.activeGenerationId,
                previousGenerationId = existing.previousGenerationId,
            )
        }
        val generationId = newGenerationId()
        database.generationDao().insertGeneration(
            GenerationEntity(
                generationId = generationId,
                profileId = profileId,
                state = GenerationState.ACTIVE.name,
                source = GenerationSource.EMPTY.name,
                createdAtMs = now,
                validatedAtMs = now,
                deckCount = 0,
                questionCount = 0,
                manifestJson = null,
            ),
        )
        database.profileDao().upsertPointer(
            ProfilePointerEntity(
                profileId = profileId,
                activeGenerationId = generationId,
                previousGenerationId = null,
                updatedAtMs = now,
            ),
        )
        GenerationPointer(profileId, generationId, null)
    }

    /**
     * Demo-seed top-up (2026-12-28, demo grew 3 -> 6 decks): insert
     * only the seed decks missing from the demo profile's active
     * generation, so existing demo installs gain new bundled decks
     * instead of keeping the original seed forever. One transaction:
     * existing decks/questions/SRS/progress/settings are untouched
     * (missing ids only; deck/question/search inserts ABORT on any
     * conflict and roll the whole top-up back), generation counts
     * are recomputed from the tables, and the library version bumps
     * so staged-import bindings notice. Refuses anything that is
     * not the demo SEED staged import; returns decks inserted
     * (0 = already complete, the steady state every launch).
     */
    suspend fun seedMissingDemoDecks(staged: StagedImport): Int {
        val problems = validateStagedImport(staged) +
            kindGuardProblems(staged, seed = true)
        check(problems.isEmpty()) {
            "demo top-up refused: " + problems.joinToString("; ")
        }
        check(staged.source == GenerationSource.SEED) {
            "demo top-up requires a SEED staged import"
        }
        return database.withTransaction {
            val pointer = database.profileDao().pointer(staged.profileId)
                ?: return@withTransaction 0
            val generationId = pointer.activeGenerationId
            val existingIds = database.deckDao()
                .deckIds(generationId).toSet()
            val missing = missingDemoSeed(staged, existingIds)
            if (missing.decks.isEmpty()) return@withTransaction 0
            val now = clock()
            insertDecksQuestionsSearch(generationId, missing, now)
            val generation = database.generationDao()
                .generation(generationId)
            database.generationDao().updateGenerationState(
                generationId = generationId,
                state = generation?.state
                    ?: GenerationState.ACTIVE.name,
                validatedAtMs = generation?.validatedAtMs ?: now,
                deckCount = database.deckDao().deckCount(generationId),
                questionCount = database.questionDao()
                    .questionCount(generationId),
            )
            database.profileDao()
                .bumpLibraryVersion(staged.profileId, now)
            missing.decks.size
        }
    }

    suspend fun applyAsNewGeneration(staged: StagedImport): ImportApplyResult {
        val problems = validateStagedImport(staged) + kindGuardProblems(staged, seed = true)
        if (problems.isNotEmpty()) return failure(problems)
        return try {
            val report = database.withTransaction {
                val now = clock()
                ensureProfileRow(staged, now)
                val currentPointer = database.profileDao().pointer(staged.profileId)
                val candidateId = newGenerationId()
                database.generationDao().insertGeneration(
                    GenerationEntity(
                        generationId = candidateId,
                        profileId = staged.profileId,
                        state = GenerationState.CANDIDATE.name,
                        source = staged.source.name,
                        createdAtMs = now,
                        validatedAtMs = null,
                        deckCount = 0,
                        questionCount = 0,
                        manifestJson = null,
                    ),
                )
                insertContent(candidateId, staged, now, includeProfileState = true)

                val actualDecks = database.deckDao().deckCount(candidateId)
                val actualQuestions = database.questionDao().questionCount(candidateId)
                val actualDocuments = database.searchDao().documentCount(candidateId)
                val validation = GenerationLogic.validateCandidate(
                    candidate = GenerationInfo(
                        generationId = candidateId,
                        profileId = staged.profileId,
                        state = GenerationState.CANDIDATE,
                        source = staged.source,
                        createdAtMs = now,
                        deckCount = actualDecks,
                        questionCount = actualQuestions,
                    ),
                    expectedDeckCount = staged.decks.size,
                    expectedQuestionCount = staged.questions.count {
                        it.ownerKind == StructuredOwnerKind.DECK
                    },
                    actualDeckCount = actualDecks,
                    actualQuestionCount = actualQuestions,
                    actualSearchDocumentCount = actualDocuments,
                    expectedSearchDocumentCount = actualDecks + actualQuestions +
                        database.searchDao().structuredDocumentCount(candidateId),
                )
                val countProblems = validation.problems + countProblems(
                    generationId = candidateId,
                    expectedSrs = staged.srsCards.size,
                    expectedSessions = staged.sessionSummaries.size,
                    expectedHistory = staged.answerHistory.size,
                ) + structuredCountProblems(candidateId, staged.structured)
                if (countProblems.isNotEmpty()) {
                    // Throwing rolls back candidate rows and any pointer
                    // change: the prior generation remains active, whole.
                    throw IllegalStateException(
                        "candidate validation failed: " +
                            countProblems.joinToString("; "),
                    )
                }

                val plan = swapPlan(staged.profileId, currentPointer, candidateId)
                executeSwap(
                    plan = plan,
                    candidateId = candidateId,
                    now = now,
                    deckCount = actualDecks,
                    questionCount = actualQuestions,
                    currentLibraryVersion = currentPointer?.libraryVersion ?: 0L,
                    manifestJson = manifestJson(
                        source = staged.source,
                        createdAtMs = now,
                        deckCount = actualDecks,
                        questionCount = actualQuestions,
                        srsCount = staged.srsCards.size,
                        sessionCount = staged.sessionSummaries.size,
                        historyCount = staged.answerHistory.size,
                    ),
                )
                // Backup sections replace whole, in the same
                // transaction as the generation swap: study history
                // can never half-restore or resurrect stale rows.
                // Demo seed (backupSections null) touches nothing.
                val sections = staged.backupSections
                if (sections != null &&
                    staged.source == GenerationSource.BACKUP_RESTORE &&
                    staged.profileKind != ProfileKind.DEMO
                ) {
                    database.replaceStudySystemsBackup(
                        studySystemsProfileKey(staged.profileId),
                        sections.studySystems,
                    )
                    // Proper Exams carriage (state v10): papers +
                    // attempts replace whole in the same transaction
                    // (absent section staged empty = papers cleared,
                    // the pre-restore set lives in the external
                    // recovery snapshot). Never a silent keep-current.
                    replaceProperExams(
                        studySystemsProfileKey(staged.profileId),
                        staged.properExams,
                        staged.properExamAttempts,
                    )
                }
                writeRecoverySnapshot(
                    profileId = staged.profileId,
                    generationId = plan.pointer.previousGenerationId,
                    snapshotJson = staged.recoveryExternalSnapshotJson,
                    now = now,
                )
                ImportApplyReport(
                    generationId = candidateId,
                    previousGenerationId = plan.pointer.previousGenerationId,
                    addedDecks = actualDecks,
                    addedQuestions = actualQuestions,
                    addedCourses = staged.structured.courses.size,
                    addedModules = staged.structured.modules.size,
                    addedCheatSheets = staged.structured.cheatSheets.size,
                    preservedCards = staged.srsCards.size,
                    recoveryGenerationId = plan.pointer.previousGenerationId,
                    restoredExamAttempts =
                        staged.backupSections?.studySystems?.examAttempts?.size ?: 0,
                    restoredProperExams = if (
                        staged.source == GenerationSource.BACKUP_RESTORE
                    ) {
                        staged.properExams.size
                    } else {
                        0
                    },
                    restoredProperExamAttempts =
                        staged.properExamAttempts.size,
                    restoredLearningPaths =
                        staged.backupSections?.studySystems?.learningPaths?.size ?: 0,
                    restoredAchievementUnlocks = staged.backupSections
                        ?.studySystems?.achievementUnlocks?.size ?: 0,
                    restoredFocusBlocks =
                        staged.backupSections?.studySystems?.focusBlocks?.size ?: 0,
                    restoredJournalEntries =
                        staged.backupSections?.productivity?.journal?.size ?: 0,
                    restoredNotebooks =
                        staged.backupSections?.notebooks?.notebookCount ?: 0,
                    restoredNotebookPages =
                        staged.backupSections?.notebooks?.pageCount ?: 0,
                    droppedBackupEntries =
                        staged.backupSections?.droppedEntries ?: 0,
                    libraryUnchanged = false,
                )
            }
            ImportApplyResult.Success(report)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure(listOf(error.message ?: error.javaClass.simpleName))
        }
    }

    /**
     * One-way blob promotion for a pre-v3 generation: structured rows
     * are inserted into the active generation, the promoted
     * `state:*` blobs are deleted, and the promotion marker is
     * written — all in one transaction, so export can never
     * resurrect the stale blob copy afterwards. No-op (false) when
     * the marker already exists or no promoted blob is present.
     * [structured]/[questions] come from tolerant backup parsing of
     * the blob state (repository side).
     */
    suspend fun promoteLegacyStructured(
        profileId: String,
        structured: StagedStructuredContent,
        questions: List<StagedQuestion>,
    ): Boolean {
        val problems = validateStagedStructured(structured, questions)
        if (problems.isNotEmpty()) return false
        return database.withTransaction {
            val pointer = database.profileDao().pointer(profileId)
                ?: return@withTransaction false
            val generationId = pointer.activeGenerationId
            // Presence checks only: EXISTS point lookups, never load
            // every blob body (unrelated opaque blobs can be huge).
            val markerKey = io.github.frxdwashere.knowly.data.library
                .mapping.BlobPromotionRegistry.PROMOTED_MARKER_KEY
            if (database.settingsDao()
                    .opaqueBlobExists(generationId, markerKey)
            ) {
                return@withTransaction false
            }
            val promotedKeys = listOf(
                "state:courses", "state:courseProgress", "state:modules",
                "state:moduleProgress", "state:cheatSheets",
            )
            if (!database.settingsDao()
                    .anyOpaqueBlobExists(generationId, promotedKeys)
            ) {
                return@withTransaction false
            }
            val now = clock()
            questions.chunked(INSERT_CHUNK).forEach { chunk ->
                database.questionDao()
                    .insertQuestions(chunk.map { it.toEntity(generationId) })
            }
            insertStructured(generationId, structured)
            val stub = StagedImport(
                profileId = profileId,
                profileKind = ProfileKind.LOCAL,
                source = GenerationSource.MIGRATION,
                questions = questions,
                structured = structured,
            )
            structuredSearchDocuments(generationId, stub, now)
                .chunked(INSERT_CHUNK)
                .forEach { chunk ->
                    database.searchDao().insertDocuments(chunk)
                }
            for (key in promotedKeys) {
                database.settingsDao().deleteOpaqueBlob(generationId, key)
            }
            database.settingsDao().upsertOpaqueBlobs(
                listOf(
                    OpaqueBlobEntity(
                        generationId = generationId,
                        blobKey = markerKey,
                        blobJson = PROMOTED_MARKER_JSON,
                        byteSize = PROMOTED_MARKER_JSON
                            .toByteArray(Charsets.UTF_8).size.toLong(),
                        updatedAtMs = now,
                    ),
                ),
            )
            database.profileDao().bumpLibraryVersion(profileId, now)
            true
        }
    }

    /**
     * Deck import via recovery snapshot (C1): copy the active
     * generation, replace same-id decks in the copy preserving study
     * state, swap. Despite the historical name, the active generation
     * is never mutated in place.
     *
     * Deck merge/split (web deck-tools) rides the same swap:
     * [removeDeckIds] decks are deleted from the candidate copy
     * (their result decks arrive in [staged]), [extraCards] carries
     * card rows for preserved exam-grade questions (which staged
     * validation cannot key to native questions), and
     * [replacePreservedBlobJson] replaces the preserved pool
     * whole instead of merging per container (null leaves the
     * copied pool untouched). All of it lands
     * or none of it does; the pre-swap generation is the recovery
     * point either way.
     */
    suspend fun applyDecksIntoActiveGeneration(
        staged: StagedImport,
        removeDeckIds: Set<String> = emptySet(),
        extraCards: List<StagedSrsCard> = emptyList(),
        replacePreservedBlobJson: String? = null,
    ): ImportApplyResult {
        val problems = validateStagedImport(staged) + kindGuardProblems(staged, seed = false)
        if (problems.isNotEmpty()) return failure(problems)
        return try {
            val report = database.withTransaction {
                val now = clock()
                ensureProfileRow(staged, now)
                val pointer = database.profileDao().pointer(staged.profileId)
                    ?: throw IllegalStateException(
                        "no active generation for profile ${staged.profileId}",
                    )
                val activeId = pointer.activeGenerationId
                if (staged.decks.isEmpty() && staged.structured.isEmpty &&
                    removeDeckIds.isEmpty()
                ) {
                    return@withTransaction ImportApplyReport(
                        generationId = activeId,
                        previousGenerationId = pointer.previousGenerationId,
                        libraryUnchanged = true,
                    )
                }

                // Snapshot existing state for replaced decks before any
                // write, so preservation merges from the pre-import rows.
                val existingDecks = database.deckDao().decks(activeId)
                val existingById = existingDecks.associateBy { it.deckId }
                val replacedIds = staged.decks.map { it.deckId }
                    .filter { it in existingById }
                // Merge/split sources: deleted from the candidate,
                // never preservation-merged (their state was planned
                // into the result decks upstream). A staged deck with
                // the same id wins over removal.
                val removedIds = removeDeckIds.filter {
                    it in existingById && it !in replacedIds
                }
                val existingQuestionCount = database.questionDao().questionCount(activeId)
                var replacedQuestionCount = 0
                var removedQuestionCount = 0
                for (deckId in removedIds) {
                    removedQuestionCount +=
                        database.questionDao().questionCountForDeck(activeId, deckId)
                }
                val mergedDecks = staged.decks.map { incoming ->
                    val existing = existingById[incoming.deckId]
                    if (existing == null) {
                        incoming
                    } else {
                        // Colour/labels/linked modules/favourite/
                        // learning path/unknown payload fields survive
                        // every same-id replace (C1, editor save).
                        mergeStagedDeckPreservingState(
                            existing.toStagedDeck(), incoming,
                        )
                    }
                }
                val preservedCards = mutableListOf<StagedSrsCard>()
                var preservedCount = 0
                var orphanCount = 0
                val incomingQuestionIds = staged.questions
                    .filter { it.ownerKind == StructuredOwnerKind.DECK }
                    .groupBy({ it.deckId }, { it.questionId })
                    .mapValues { it.value.toSet() }
                for (deckId in replacedIds) {
                    replacedQuestionCount +=
                        database.questionDao().questionCountForDeck(activeId, deckId)
                    val existingCards = database.srsDao().cardsForDeck(activeId, deckId)
                        .map { it.toStagedCard() }
                    val incomingCards = staged.srsCards.filter { it.deckId == deckId }
                    val merged = mergeSrsCardsPreserving(existingCards, incomingCards)
                    preservedCards += merged
                    val incomingIds = incomingQuestionIds[deckId].orEmpty()
                    preservedCount += merged.count { it.questionId in incomingIds }
                    orphanCount += merged.count { it.questionId !in incomingIds }
                }
                // Incoming cards for brand-new decks pass through as-is.
                preservedCards += staged.srsCards.filter { it.deckId !in replacedIds }

                // Candidate = exact copy of the active generation
                // (recovery snapshot), then deck changes inside the copy.
                val candidateId = newGenerationId()
                database.generationDao().insertGeneration(
                    GenerationEntity(
                        generationId = candidateId,
                        profileId = staged.profileId,
                        state = GenerationState.CANDIDATE.name,
                        source = GenerationSource.DECK_IMPORT.name,
                        createdAtMs = now,
                        validatedAtMs = null,
                        deckCount = 0,
                        questionCount = 0,
                        manifestJson = null,
                    ),
                )
                copyGeneration(activeId, candidateId)
                for (deckId in replacedIds + removedIds) {
                    database.searchDao().deleteDocumentsForDeck(candidateId, deckId)
                    // Cards are rewritten from the merged set below;
                    // answer history is never deleted (H3/C1).
                    database.srsDao().deleteCardsForDeck(candidateId, deckId)
                    database.questionDao().deleteQuestionsForDeck(candidateId, deckId)
                    database.deckDao().deleteDeck(candidateId, deckId)
                }
                // Structured replace: content rows for same-id
                // course/module/cheat sheet are rewritten in the copy;
                // progress/stats/results/checkpoint SRS rows copied
                // from the active generation stay, so study state
                // survives the replace. Stale promoted blobs are
                // deleted so export can never resurrect them.
                deleteStructuredForReplace(candidateId, staged.structured)
                val stagedForInsert = staged.copy(
                    decks = mergedDecks,
                    srsCards = preservedCards,
                )
                insertDecksQuestionsSearch(candidateId, stagedForInsert, now)
                insertStructured(candidateId, staged.structured)
                if (!staged.structured.isEmpty) {
                    database.settingsDao().upsertOpaqueBlobs(
                        listOf(
                            OpaqueBlobEntity(
                                generationId = candidateId,
                                blobKey = io.github.frxdwashere.knowly.data.library
                                    .mapping.BlobPromotionRegistry.PROMOTED_MARKER_KEY,
                                blobJson = PROMOTED_MARKER_JSON,
                                byteSize = PROMOTED_MARKER_JSON
                                    .toByteArray(Charsets.UTF_8).size.toLong(),
                                updatedAtMs = now,
                            ),
                        ),
                    )
                    for (field in listOf(
                        "courses", "courseProgress", "modules",
                        "moduleProgress", "cheatSheets",
                    )) {
                        database.settingsDao()
                            .deleteOpaqueBlob(candidateId, "state:$field")
                    }
                }
                // Staged preserved exam-grade entries (deck/module/
                // course import) merge per-container into the
                // copied pool, resolved from its shadow rows /
                // quarantine / marker (blob as fallback while
                // dual-written); other containers stay untouched.
                // Merge/split instead replaces the pool whole: its
                // plan already re-homed the removed decks' entries
                // under the result decks, and a null plan leaves
                // the copied pool exactly as copied.
                if (replacePreservedBlobJson != null) {
                    database.settingsDao().replacePreservedPool(
                        candidateId,
                        replacePreservedBlobJson,
                        now,
                    )
                }
                staged.opaqueBlobs
                    .firstOrNull { it.blobKey == PRESERVED_BLOB_KEY }
                    ?.let { blob ->
                        mergeStagedPreservedPool(
                            candidateId,
                            blob.blobJson,
                            now,
                        )
                    }
                preservedCards.chunked(INSERT_CHUNK).forEach { chunk ->
                    database.srsDao().insertCards(chunk.map { it.toEntity(candidateId) })
                }
                // Exam-grade card rows planned by merge/split; their
                // questions live in the preserved blob, not the
                // questions table, so they insert beside the staged
                // cards rather than through staged validation.
                extraCards.chunked(INSERT_CHUNK).forEach { chunk ->
                    database.srsDao().insertCards(chunk.map { it.toEntity(candidateId) })
                }

                val actualDecks = database.deckDao().deckCount(candidateId)
                val actualQuestions = database.questionDao().questionCount(candidateId)
                val expectedDecks = existingDecks.size -
                    replacedIds.size - removedIds.size + staged.decks.size
                val expectedQuestions = existingQuestionCount -
                    replacedQuestionCount - removedQuestionCount +
                    staged.questions.count {
                        it.ownerKind == StructuredOwnerKind.DECK
                    }
                val validation = GenerationLogic.validateCandidate(
                    candidate = GenerationInfo(
                        generationId = candidateId,
                        profileId = staged.profileId,
                        state = GenerationState.CANDIDATE,
                        source = GenerationSource.DECK_IMPORT,
                        createdAtMs = now,
                        deckCount = actualDecks,
                        questionCount = actualQuestions,
                    ),
                    expectedDeckCount = expectedDecks,
                    expectedQuestionCount = expectedQuestions,
                    actualDeckCount = actualDecks,
                    actualQuestionCount = actualQuestions,
                    actualSearchDocumentCount =
                        database.searchDao().documentCount(candidateId),
                    expectedSearchDocumentCount = actualDecks + actualQuestions +
                        database.searchDao().structuredDocumentCount(candidateId),
                )
                if (!validation.isValid) {
                    throw IllegalStateException(
                        "candidate validation failed: " +
                            validation.problems.joinToString("; "),
                    )
                }

                val plan = swapPlan(staged.profileId, pointer, candidateId)
                executeSwap(
                    plan = plan,
                    candidateId = candidateId,
                    now = now,
                    deckCount = actualDecks,
                    questionCount = actualQuestions,
                    currentLibraryVersion = pointer.libraryVersion,
                    manifestJson = manifestJson(
                        source = GenerationSource.DECK_IMPORT,
                        createdAtMs = now,
                        deckCount = actualDecks,
                        questionCount = actualQuestions,
                        srsCount = database.generationDao().srsCardCount(candidateId),
                        sessionCount =
                            database.generationDao().sessionSummaryCount(candidateId),
                        historyCount =
                            database.generationDao().answerHistoryCount(candidateId),
                    ),
                )
                // Proper Exam papers land in the same transaction
                // as the swap: a failed import never leaves a paper
                // behind, and a paper never lands without its import.
                if (staged.properExams.isNotEmpty()) {
                    database.properExamDao().upsertExams(
                        staged.properExams.map { exam ->
                            exam.toProperExamEntity(
                                studySystemsProfileKey(staged.profileId),
                            )
                        },
                    )
                }
                // External sections are untouched by a deck import,
                // but snapshot them against the recovery generation
                // so restoring it later reverts them too.
                writeRecoverySnapshot(
                    profileId = staged.profileId,
                    generationId = plan.pointer.previousGenerationId,
                    snapshotJson = staged.recoveryExternalSnapshotJson,
                    now = now,
                )
                ImportApplyReport(
                    generationId = candidateId,
                    previousGenerationId = plan.pointer.previousGenerationId,
                    addedDecks = staged.decks.size - replacedIds.size,
                    replacedDecks = replacedIds.size,
                    removedDecks = removedIds.size,
                    addedQuestions = staged.questions.count {
                        it.ownerKind == StructuredOwnerKind.DECK
                    },
                    addedCourses = staged.structured.courses.size,
                    addedModules = staged.structured.modules.size,
                    addedCheatSheets = staged.structured.cheatSheets.size,
                    addedExams = staged.properExams.size,
                    preservedCards = preservedCount,
                    retainedOrphanCards = orphanCount,
                    recoveryGenerationId = plan.pointer.previousGenerationId,
                    libraryUnchanged = false,
                )
            }
            ImportApplyResult.Success(report)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure(listOf(error.message ?: error.javaClass.simpleName))
        }
    }

    /** All generations of a profile, newest first, pinned included. */
    suspend fun generations(profileId: String): List<GenerationInfo> =
        database.generationDao().generationsForProfile(profileId).map { it.toInfo() }

    /** Pin/unpin a manual restore point. False if not this profile's. */
    suspend fun setGenerationPinned(
        profileId: String,
        generationId: String,
        pinned: Boolean,
    ): Boolean = database.withTransaction {
        val row = database.generationDao().generation(generationId)
        if (row == null || row.profileId != profileId) {
            false
        } else {
            database.generationDao().setGenerationPinned(profileId, generationId, pinned)
            true
        }
    }

    /**
     * Restore a PREVIOUS/RETIRED/pinned generation as active. The
     * generation being replaced becomes PREVIOUS, so restore is
     * reversible; retention pruning runs in the same transaction.
     */
    suspend fun restoreGeneration(
        profileId: String,
        generationId: String,
        currentExternalSnapshotJson: String? = null,
    ): Boolean =
        database.withTransaction {
            val now = clock()
            val pointer = database.profileDao().pointer(profileId)
                ?: return@withTransaction false
            if (pointer.activeGenerationId == generationId) {
                return@withTransaction false
            }
            val row = database.generationDao().generation(generationId)
                ?: return@withTransaction false
            if (row.profileId != profileId) return@withTransaction false
            val state = GenerationState.valueOf(row.state)
            val restorable = state == GenerationState.PREVIOUS ||
                state == GenerationState.RETIRED || row.pinned
            if (!restorable || state == GenerationState.CANDIDATE ||
                state == GenerationState.FAILED
            ) {
                return@withTransaction false
            }
            val profileKey = studySystemsProfileKey(profileId)
            val targetSnapshot = database.studySystemsDao()
                .recoverySnapshot(profileKey, generationId)
                ?.let { ExternalBackupSnapshot.fromJsonText(it.payloadJson) }
            val replacedGenerationId = pointer.activeGenerationId
            val plan = swapPlan(profileId, pointer, generationId)
            executeSwap(
                plan = plan,
                candidateId = generationId,
                now = now,
                deckCount = row.deckCount,
                questionCount = row.questionCount,
                currentLibraryVersion = pointer.libraryVersion,
                manifestJson = row.manifestJson,
                validatedAtMs = row.validatedAtMs ?: now,
            )
            // Revert study history with the library; participant
            // sections are reverted by the repository from the same
            // snapshot. No snapshot (pre-Wave-3 generation) leaves
            // history untouched rather than guessing.
            if (targetSnapshot != null) {
                database.replaceStudySystemsBackup(
                    profileKey,
                    targetSnapshot.studySystems,
                )
                // Papers revert with the library when the snapshot
                // captured them; a pre-carriage snapshot (null)
                // leaves papers untouched rather than guessing.
                targetSnapshot.properExams?.let { papers ->
                    replaceProperExams(
                        profileKey,
                        papers.exams,
                        papers.attempts,
                    )
                }
            }
            writeRecoverySnapshot(
                profileId = profileId,
                generationId = replacedGenerationId,
                snapshotJson = currentExternalSnapshotJson,
                now = now,
            )
            true
        }

    /** Delete generations retention says are safe; returns pruned ids. */
    suspend fun pruneGenerations(
        profileId: String,
        keepPrevious: Int = 1,
        maxGenerations: Int = 4,
    ): List<String> = database.withTransaction {
        val pointerRow = database.profileDao().pointer(profileId)
        val pointer = pointerRow?.let {
            GenerationPointer(it.profileId, it.activeGenerationId, it.previousGenerationId)
        }
        val generations = database.generationDao().generationsForProfile(profileId)
            .map { it.toInfo() }
        val toPrune = GenerationLogic.selectGenerationsToPrune(
            generations = generations,
            pointer = pointer,
            keepPrevious = keepPrevious,
            maxGenerations = maxGenerations,
        )
        deleteGenerations(toPrune)
        toPrune
    }

    /** Whole-profile paper+attempt replace; caller owns the txn. */
    private suspend fun replaceProperExams(
        profileKey: String,
        exams: List<io.github.frxdwashere.knowly.core.model.Exam>,
        attempts: List<io.github.frxdwashere.knowly.core.model.ExamAttempt>,
    ) {
        val dao = database.properExamDao()
        dao.deleteAllAttempts(profileKey)
        dao.deleteAllExams(profileKey)
        if (exams.isNotEmpty()) {
            dao.upsertExams(exams.map { it.toProperExamEntity(profileKey) })
        }
        if (attempts.isNotEmpty()) {
            dao.upsertAttempts(
                attempts.map { it.toProperExamAttemptEntity(profileKey) },
            )
        }
    }

    // ------------------------------------------------------------ internals

    /**
     * Demo/kind guard (H9 data half): seeds only into DEMO, deck and
     * backup imports never into DEMO.
     */
    private fun kindGuardProblems(staged: StagedImport, seed: Boolean): List<String> {
        val isDemo = GenerationLogic.isDemoProfile(staged.profileId, staged.profileKind)
        return when {
            seed && staged.source == GenerationSource.SEED && !isDemo ->
                listOf("demo seed cannot be applied to a non-demo profile")
            seed && staged.source != GenerationSource.SEED && isDemo ->
                listOf("the demo profile cannot import")
            !seed && isDemo ->
                listOf("the demo profile cannot import")
            else -> emptyList()
        }
    }

    private suspend fun swapPlan(
        profileId: String,
        currentPointer: ProfilePointerEntity?,
        candidateId: String,
    ): GenerationLogic.SwapPlan {
        val generations = database.generationDao().generationsForProfile(profileId)
            .map { it.toInfo() }
        return GenerationLogic.planSwap(
            generations = generations,
            currentPointer = currentPointer?.let {
                GenerationPointer(it.profileId, it.activeGenerationId, it.previousGenerationId)
            },
            profileId = profileId,
            candidateGenerationId = candidateId,
        )
    }

    /**
     * Execute a swap plan: state demotions, candidate counts/manifest,
     * pointer upsert with library-version increment, retention prune —
     * all inside the caller's transaction.
     */
    private suspend fun executeSwap(
        plan: GenerationLogic.SwapPlan,
        candidateId: String,
        now: Long,
        deckCount: Int,
        questionCount: Int,
        currentLibraryVersion: Long,
        manifestJson: String?,
        validatedAtMs: Long? = now,
    ) {
        for ((generationId, state) in plan.stateChanges) {
            if (generationId == candidateId) continue
            database.generationDao().setGenerationState(generationId, state.name)
        }
        database.generationDao().updateGenerationState(
            generationId = candidateId,
            state = GenerationState.ACTIVE.name,
            validatedAtMs = validatedAtMs,
            deckCount = deckCount,
            questionCount = questionCount,
        )
        if (manifestJson != null) {
            database.generationDao().setGenerationManifest(candidateId, manifestJson)
        }
        database.profileDao().upsertPointer(
            ProfilePointerEntity(
                profileId = plan.pointer.profileId,
                activeGenerationId = plan.pointer.activeGenerationId,
                previousGenerationId = plan.pointer.previousGenerationId,
                updatedAtMs = now,
                libraryVersion = currentLibraryVersion + 1,
            ),
        )
        deleteGenerations(plan.pruneGenerationIds)
    }

    private suspend fun writeRecoverySnapshot(
        profileId: String,
        generationId: String?,
        snapshotJson: String?,
        now: Long,
    ) {
        if (generationId == null || snapshotJson == null) return
        // Only store snapshots that parse back; a damaged capture
        // must not become a false recovery promise.
        if (ExternalBackupSnapshot.fromJsonText(snapshotJson) == null) return
        database.studySystemsDao().upsertRecoverySnapshot(
            BackupRecoverySnapshotEntity(
                profile = studySystemsProfileKey(profileId),
                generationId = generationId,
                payloadJson = snapshotJson,
                createdAtMs = now,
            ),
        )
    }

    private suspend fun deleteGenerations(generationIds: List<String>) {
        if (generationIds.isNotEmpty()) {
            database.studySystemsDao()
                .deleteRecoverySnapshotsForGenerations(generationIds)
        }
        val dao = database.generationDao()
        for (generationId in generationIds) {
            dao.deleteSearchDocuments(generationId)
            dao.deleteAnswerHistory(generationId)
            dao.deleteSessionSummaries(generationId)
            dao.deleteSrsCards(generationId)
            dao.deleteQuestions(generationId)
            dao.deleteDecks(generationId)
            dao.deleteProgress(generationId)
            dao.deleteSettings(generationId)
            dao.deleteOpaqueBlobs(generationId)
            deleteStructuredForGeneration(generationId)
            dao.deleteGenerationRow(generationId)
        }
    }

    private suspend fun copyGeneration(fromGenerationId: String, toGenerationId: String) {
        val dao = database.generationDao()
        dao.copyDecks(fromGenerationId, toGenerationId)
        dao.copyQuestions(fromGenerationId, toGenerationId)
        dao.copySrsCards(fromGenerationId, toGenerationId)
        dao.copyProgress(fromGenerationId, toGenerationId)
        dao.copyAnswerHistory(fromGenerationId, toGenerationId)
        dao.copySessionSummaries(fromGenerationId, toGenerationId)
        dao.copySettings(fromGenerationId, toGenerationId)
        dao.copyOpaqueBlobs(fromGenerationId, toGenerationId)
        copyStructured(fromGenerationId, toGenerationId)
        dao.copySearchDocuments(fromGenerationId, toGenerationId)
    }

    private suspend fun countProblems(
        generationId: String,
        expectedSrs: Int,
        expectedSessions: Int,
        expectedHistory: Int,
    ): List<String> {
        val dao = database.generationDao()
        val problems = mutableListOf<String>()
        val srs = dao.srsCardCount(generationId)
        if (srs != expectedSrs) problems += "srs cards $srs != expected $expectedSrs"
        val sessions = dao.sessionSummaryCount(generationId)
        if (sessions != expectedSessions) {
            problems += "session summaries $sessions != expected $expectedSessions"
        }
        val history = dao.answerHistoryCount(generationId)
        if (history != expectedHistory) {
            problems += "answer history $history != expected $expectedHistory"
        }
        return problems
    }

    private fun manifestJson(
        source: GenerationSource,
        createdAtMs: Long,
        deckCount: Int,
        questionCount: Int,
        srsCount: Int,
        sessionCount: Int,
        historyCount: Int,
    ): String = "{" +
        "\"source\":\"${source.name}\"," +
        "\"createdAtMs\":$createdAtMs," +
        "\"decks\":$deckCount," +
        "\"questions\":$questionCount," +
        "\"srsCards\":$srsCount," +
        "\"sessions\":$sessionCount," +
        "\"answerHistory\":$historyCount}"

    private fun failure(problems: List<String>): ImportApplyResult.Failure =
        ImportApplyResult.Failure(
            ImportApplyReport(
                generationId = null,
                previousGenerationId = null,
                failedItems = problems.size,
                libraryUnchanged = true,
                problems = problems,
            ),
        )

    private suspend fun ensureProfileRow(staged: StagedImport, now: Long) {
        val existing = database.profileDao().profile(staged.profileId)
        if (existing == null) {
            database.profileDao().upsertProfile(
                ProfileEntity(
                    profileId = staged.profileId,
                    kind = staged.profileKind.name,
                    displayName = staged.profileId,
                    isDemo = GenerationLogic.isDemoProfile(
                        staged.profileId,
                        staged.profileKind,
                    ),
                    createdAtMs = now,
                    updatedAtMs = now,
                ),
            )
        } else {
            check(existing.kind == staged.profileKind.name) {
                "profile ${staged.profileId} is ${existing.kind}, " +
                    "not ${staged.profileKind.name}"
            }
        }
    }

    /**
     * Merge staged preserved entries into [generationId]'s
     * stored pool per container. The base pool resolves from
     * shadow rows / quarantine / presence marker with the
     * dual-written blob as fallback
     * (SettingsDao.preservedPoolStateForWrite), never from
     * the blob column alone, so a rows-only or
     * quarantine-only pool merges exactly as a blob pool
     * does — including [mergePreservedEntries]' keep-verbatim
     * rule for a corrupt/non-array base. An untrusted stored
     * pool is left exactly as stored and the staged entries
     * are not merged: writing any replacement would derive
     * rows/quarantine/marker from the new text and discard
     * the only copies the untrusted claims may hold, the
     * same outcome a corrupt blob already produced (staged
     * entries unmerged, pool preserved) without the clobber.
     */
    private suspend fun mergeStagedPreservedPool(
        generationId: String,
        stagedEntriesJson: String,
        now: Long,
    ) {
        val base = when (
            val state = database.settingsDao()
                .preservedPoolStateForWrite(generationId)
        ) {
            PreservedPoolState.Absent -> null
            is PreservedPoolState.Present -> state.json
            is PreservedPoolState.Untrusted -> return
        }
        database.settingsDao().replacePreservedPool(
            generationId,
            mergePreservedEntries(base, stagedEntriesJson),
            now,
        )
    }

    private suspend fun insertContent(
        generationId: String,
        staged: StagedImport,
        now: Long,
        includeProfileState: Boolean,
    ) {
        insertDecksQuestionsSearch(generationId, staged, now)
        insertStructured(generationId, staged.structured)
        staged.srsCards.chunked(INSERT_CHUNK).forEach { chunk ->
            database.srsDao().insertCards(chunk.map { it.toEntity(generationId) })
        }
        if (includeProfileState) {
            staged.progress?.let {
                database.progressDao().upsertProgress(it.toEntity(generationId, now))
            }
            staged.sessionSummaries.forEach {
                database.progressDao().upsertSessionSummary(it.toEntity(generationId))
            }
            staged.answerHistory.chunked(INSERT_CHUNK).forEach { chunk ->
                database.progressDao().insertAnswerEvents(
                    chunk.map { it.toEntity(generationId) },
                )
            }
            staged.settingsJson?.let { settingsJson ->
                database.settingsDao().upsertSettings(
                    SettingsEntity(generationId, settingsJson, now),
                )
            }
            if (staged.opaqueBlobs.isNotEmpty()) {
                val plain = staged.opaqueBlobs
                    .filter { it.blobKey != PRESERVED_BLOB_KEY }
                if (plain.isNotEmpty()) {
                    database.settingsDao().upsertOpaqueBlobs(
                        plain.map { blob ->
                            OpaqueBlobEntity(
                                generationId = generationId,
                                blobKey = blob.blobKey,
                                blobJson = blob.blobJson,
                                byteSize = blob.blobJson
                                    .toByteArray(Charsets.UTF_8)
                                    .size.toLong(),
                                updatedAtMs = now,
                            )
                        },
                    )
                }
                // Preserved exam-grade entries merge
                // per-container into the pool already stored
                // for this generation, resolved from shadow
                // rows / quarantine / marker; a single-item
                // import must never clobber other containers'
                // pools. Duplicate staged preserved entries
                // each merge against the same pre-import pool
                // and the last write wins, as the previous
                // single upsert of the mapped list did.
                val stagedPreserved = staged.opaqueBlobs
                    .filter { it.blobKey == PRESERVED_BLOB_KEY }
                if (stagedPreserved.isNotEmpty()) {
                    val state = database.settingsDao()
                        .preservedPoolStateForWrite(generationId)
                    // Untrusted stored pool: leave it exactly
                    // as stored (see mergeStagedPreservedPool).
                    if (state !is PreservedPoolState.Untrusted) {
                        val base =
                            (state as? PreservedPoolState.Present)
                                ?.json
                        for (blob in stagedPreserved) {
                            database.settingsDao()
                                .replacePreservedPool(
                                    generationId,
                                    mergePreservedEntries(
                                        base,
                                        blob.blobJson,
                                    ),
                                    now,
                                )
                        }
                    }
                }
            }
        }
    }

    private suspend fun insertDecksQuestionsSearch(
        generationId: String,
        staged: StagedImport,
        now: Long,
    ) {
        staged.decks.chunked(INSERT_CHUNK).forEach { chunk ->
            database.deckDao().insertDecks(chunk.map { it.toEntity(generationId) })
        }
        staged.questions.chunked(INSERT_CHUNK).forEach { chunk ->
            database.questionDao().insertQuestions(chunk.map { it.toEntity(generationId) })
        }
        searchDocuments(generationId, staged, now).chunked(INSERT_CHUNK).forEach { chunk ->
            database.searchDao().insertDocuments(chunk)
        }
    }

    private fun searchDocuments(
        generationId: String,
        staged: StagedImport,
        now: Long,
    ): List<SearchDocumentEntity> {
        val deckTitles = staged.decks.associate { it.deckId to it.title }
        val documents = ArrayList<SearchDocumentEntity>(staged.decks.size + staged.questions.size)
        for (deck in staged.decks) {
            documents += SearchDocumentEntity(
                generationId = generationId,
                profileId = staged.profileId,
                docId = deckSearchDocId(deck.deckId),
                entityKind = "deck",
                deckId = deck.deckId,
                questionId = null,
                title = deck.title,
                subtitle = deck.subject.ifBlank { null },
                titleShadow = ShadowText.shadowField(deck.title),
                tagsShadow = ShadowText.shadowField(deck.tags.joinToString(" "), deck.subject),
                bodyShadow = ShadowText.shadowField(deck.description, deck.subject),
                updatedAtMs = now,
            )
        }
        for (question in staged.questions) {
            if (question.ownerKind != StructuredOwnerKind.DECK) continue
            documents += SearchDocumentEntity(
                generationId = generationId,
                profileId = staged.profileId,
                docId = questionSearchDocId(question.deckId, question.questionId),
                entityKind = "question",
                deckId = question.deckId,
                questionId = question.questionId,
                title = question.promptText.ifBlank { question.concept ?: "" },
                subtitle = deckTitles[question.deckId],
                titleShadow = ShadowText.shadowField(question.promptText),
                // Deck title indexed on question docs too (M5).
                tagsShadow = ShadowText.shadowField(
                    question.concept,
                    deckTitles[question.deckId],
                ),
                bodyShadow = ShadowText.shadowField(
                    question.answerText,
                    question.searchBodyText,
                    question.concept,
                ),
                updatedAtMs = now,
            )
        }
        documents += structuredSearchDocuments(generationId, staged, now)
        return documents
    }

    /**
     * Search docs for structured content. `deck_id` carries the owning
     * top-level entity id (course/module/sheet) so replace deletes are
     * one query; `question_id` carries the child id (lesson/block).
     */
    private fun structuredSearchDocuments(
        generationId: String,
        staged: StagedImport,
        now: Long,
    ): List<SearchDocumentEntity> {
        val structured = staged.structured
        if (structured.isEmpty) return emptyList()
        val documents = mutableListOf<SearchDocumentEntity>()
        fun doc(
            entityKind: String,
            entityId: String,
            childId: String?,
            title: String,
            subtitle: String?,
            tags: String,
            body: String,
        ) {
            documents += SearchDocumentEntity(
                generationId = generationId,
                profileId = staged.profileId,
                docId = structuredSearchDocId(entityKind, entityId, childId),
                entityKind = entityKind,
                deckId = entityId,
                questionId = childId,
                title = title,
                subtitle = subtitle,
                titleShadow = ShadowText.shadowField(title),
                tagsShadow = ShadowText.shadowField(tags),
                bodyShadow = ShadowText.shadowField(body),
                updatedAtMs = now,
            )
        }
        for (course in structured.courses) {
            doc(
                "course", course.courseId, null, course.title, course.subject,
                course.tags.joinToString(" "),
                listOfNotNull(
                    course.description,
                    course.objectives.joinToString(" "),
                ).joinToString(" "),
            )
        }
        val courseTitles = structured.courses.associate { it.courseId to it.title }
        for (lesson in structured.lessons) {
            val checkpointText = staged.questions
                .filter {
                    it.ownerKind == StructuredOwnerKind.LESSON &&
                        it.courseId == lesson.courseId &&
                        it.ownerId == lesson.lessonId
                }
                .joinToString(" ") { it.promptText + " " + it.searchBodyText }
            doc(
                "lesson", lesson.courseId, lesson.lessonId, lesson.title,
                courseTitles[lesson.courseId],
                lesson.objectives.joinToString(" "),
                listOfNotNull(lesson.summary, checkpointText).joinToString(" "),
            )
        }
        for (module in structured.modules) {
            val checkpointText = staged.questions
                .filter {
                    it.ownerKind == StructuredOwnerKind.MODULE &&
                        it.ownerId == module.moduleId
                }
                .joinToString(" ") { it.promptText + " " + it.searchBodyText }
            doc(
                "module", module.moduleId, null, module.title, module.subject,
                module.tags.joinToString(" "),
                listOfNotNull(
                    module.description,
                    module.objectives.joinToString(" "),
                    checkpointText,
                ).joinToString(" "),
            )
        }
        for (sheet in structured.cheatSheets) {
            val pointsText = structured.cheatPoints
                .filter { it.sheetId == sheet.sheetId }
                .joinToString(" ") { it.text }
            val sectionsText = structured.cheatSections
                .filter { it.sheetId == sheet.sheetId }
                .joinToString(" ") { it.title }
            doc(
                "cheat-sheet", sheet.sheetId, null, sheet.title, sheet.subject,
                sectionsText, pointsText,
            )
        }
        val checkpointPrompts = staged.questions
            .filter { it.ownerKind != StructuredOwnerKind.DECK }
            .associateBy { it.questionId }
        for (block in structured.blocks) {
            val entityId = if (block.ownerKind == StructuredOwnerKind.LESSON) {
                block.courseId
            } else {
                block.ownerId
            }
            val title = block.title
                ?: block.markdown?.lineSequence()?.firstOrNull { it.isNotBlank() }
                    ?.take(120)
                ?: block.type
            val checkpointText = block.questionId
                ?.let { checkpointPrompts[it] }
                ?.let { it.promptText + " " + it.searchBodyText }
                ?: ""
            doc(
                "block", entityId, block.blockId, title, block.type,
                block.type,
                block.searchBodyText + " " + checkpointText,
            )
        }
        return documents
    }

    private suspend fun insertStructured(
        generationId: String,
        structured: StagedStructuredContent,
    ) {
        if (structured.isEmpty && !structured.hasProgress) return
        val dao = database.structuredDao()
        structured.courses.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertCourses(chunk.map { it.toEntity(generationId) })
        }
        structured.courseSources.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertCourseSources(chunk.map { it.toEntity(generationId) })
        }
        structured.courseModules.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertCourseModules(chunk.map { it.toEntity(generationId) })
        }
        structured.lessons.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertLessons(chunk.map { it.toEntity(generationId) })
        }
        structured.assessments.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertAssessments(chunk.map { it.toEntity(generationId) })
        }
        structured.modules.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertModules(chunk.map { it.toEntity(generationId) })
        }
        structured.blocks.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertContentBlocks(chunk.map { it.toEntity(generationId) })
        }
        structured.cheatSheets.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertCheatSheets(chunk.map { it.toEntity(generationId) })
        }
        structured.cheatSections.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertCheatSections(chunk.map { it.toEntity(generationId) })
        }
        structured.cheatPoints.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.insertCheatPoints(chunk.map { it.toEntity(generationId) })
        }
        // Progress rows REPLACE: a backup restore builds a fresh
        // generation, and a structured re-import must not clobber
        // progress recorded since (staged progress is empty there).
        structured.courseProgress.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.upsertCourseProgress(chunk.map { it.toEntity(generationId) })
        }
        structured.lessonProgress.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.upsertLessonProgress(chunk.map { it.toEntity(generationId) })
        }
        structured.moduleProgress.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.upsertModuleProgress(chunk.map { it.toEntity(generationId) })
        }
        structured.questionStats.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.upsertCheckpointQuestionStats(
                chunk.map { it.toEntity(generationId) },
            )
        }
        structured.assessmentResults.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.upsertAssessmentResults(chunk.map { it.toEntity(generationId) })
        }
        structured.checkpointSrs.chunked(INSERT_CHUNK).forEach { chunk ->
            dao.upsertCheckpointSrs(chunk.map { it.toEntity(generationId) })
        }
    }

    /** Delete content (not progress) rows a structured replace rewrites. */
    private suspend fun deleteStructuredForReplace(
        generationId: String,
        structured: StagedStructuredContent,
    ) {
        val dao = database.structuredDao()
        for (course in structured.courses) {
            database.searchDao()
                .deleteStructuredDocumentsForEntity(generationId, course.courseId)
            dao.deleteCourseQuestions(generationId, course.courseId)
            dao.deleteLessonBlocksForCourse(generationId, course.courseId)
            dao.deleteAssessmentsForCourse(generationId, course.courseId)
            dao.deleteLessonsForCourse(generationId, course.courseId)
            dao.deleteCourseModules(generationId, course.courseId)
            dao.deleteCourseSources(generationId, course.courseId)
            dao.deleteCourse(generationId, course.courseId)
        }
        for (module in structured.modules) {
            database.searchDao()
                .deleteStructuredDocumentsForEntity(generationId, module.moduleId)
            dao.deleteModuleQuestions(generationId, module.moduleId)
            dao.deleteModuleBlocks(generationId, module.moduleId)
            dao.deleteModule(generationId, module.moduleId)
        }
        for (sheet in structured.cheatSheets) {
            database.searchDao()
                .deleteStructuredDocumentsForEntity(generationId, sheet.sheetId)
            dao.deleteCheatPoints(generationId, sheet.sheetId)
            dao.deleteCheatSections(generationId, sheet.sheetId)
            dao.deleteCheatSheet(generationId, sheet.sheetId)
        }
    }

    private suspend fun copyStructured(fromGenerationId: String, toGenerationId: String) {
        val dao = database.structuredDao()
        dao.copyCourses(fromGenerationId, toGenerationId)
        dao.copyCourseSources(fromGenerationId, toGenerationId)
        dao.copyCourseModules(fromGenerationId, toGenerationId)
        dao.copyLessons(fromGenerationId, toGenerationId)
        dao.copyAssessments(fromGenerationId, toGenerationId)
        dao.copyModules(fromGenerationId, toGenerationId)
        dao.copyContentBlocks(fromGenerationId, toGenerationId)
        dao.copyCheatSheets(fromGenerationId, toGenerationId)
        dao.copyCheatSections(fromGenerationId, toGenerationId)
        dao.copyCheatPoints(fromGenerationId, toGenerationId)
        dao.copyCourseProgress(fromGenerationId, toGenerationId)
        dao.copyLessonProgress(fromGenerationId, toGenerationId)
        dao.copyModuleProgress(fromGenerationId, toGenerationId)
        dao.copyCheckpointQuestionStats(fromGenerationId, toGenerationId)
        dao.copyAssessmentResults(fromGenerationId, toGenerationId)
        dao.copyCheckpointSrs(fromGenerationId, toGenerationId)
    }

    private suspend fun deleteStructuredForGeneration(generationId: String) {
        val dao = database.structuredDao()
        dao.deleteCheckpointSrsForGeneration(generationId)
        dao.deleteAssessmentResultsForGeneration(generationId)
        dao.deleteCheckpointQuestionStatsForGeneration(generationId)
        dao.deleteModuleProgressForGeneration(generationId)
        dao.deleteLessonProgressForGeneration(generationId)
        dao.deleteCourseProgressForGeneration(generationId)
        dao.deleteCheatPointsForGeneration(generationId)
        dao.deleteCheatSectionsForGeneration(generationId)
        dao.deleteCheatSheetsForGeneration(generationId)
        dao.deleteContentBlocksForGeneration(generationId)
        dao.deleteModulesForGeneration(generationId)
        dao.deleteAssessmentsForGeneration(generationId)
        dao.deleteLessonsForGeneration(generationId)
        dao.deleteCourseModulesForGeneration(generationId)
        dao.deleteCourseSourcesForGeneration(generationId)
        dao.deleteCoursesForGeneration(generationId)
    }

    private suspend fun structuredCountProblems(
        generationId: String,
        structured: StagedStructuredContent,
    ): List<String> {
        val dao = database.structuredDao()
        val problems = mutableListOf<String>()
        val courses = dao.courseCount(generationId)
        if (courses != structured.courses.size) {
            problems += "courses $courses != expected ${structured.courses.size}"
        }
        val modules = dao.moduleCount(generationId)
        if (modules != structured.modules.size) {
            problems += "modules $modules != expected ${structured.modules.size}"
        }
        val sheets = dao.cheatSheetCount(generationId)
        if (sheets != structured.cheatSheets.size) {
            problems += "cheat sheets $sheets != expected ${structured.cheatSheets.size}"
        }
        return problems
    }

    private companion object {
        const val PRESERVED_BLOB_KEY: String =
            "state:$PRESERVED_QUESTIONS_KEY"
        const val INSERT_CHUNK: Int = 500
        const val PROMOTED_MARKER_JSON: String =
            "[\"cheatSheets\",\"courseProgress\",\"courses\"," +
                "\"moduleProgress\",\"modules\"]"
    }
}

private fun GenerationEntity.toInfo(): GenerationInfo = GenerationInfo(
    generationId = generationId,
    profileId = profileId,
    state = GenerationState.valueOf(state),
    source = GenerationSource.valueOf(source),
    createdAtMs = createdAtMs,
    deckCount = deckCount,
    questionCount = questionCount,
    pinned = pinned,
)

/**
 * Existing-row snapshot for the preservation merge: the whole row,
 * payload included, so colour/labels/linked modules/learning path
 * and unknown fields can survive the replace.
 */
private fun DeckEntity.toStagedDeck(): StagedDeck = StagedDeck(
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
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

private fun SrsCardEntity.toStagedCard(): StagedSrsCard = StagedSrsCard(
    deckId = deckId,
    questionId = questionId,
    ease = ease,
    intervalDays = intervalDays,
    dueAtMs = dueAtMs,
    reps = reps,
    lapses = lapses,
    lastReviewedAtMs = lastReviewedAtMs,
    streak = streak,
    suspended = suspended,
    bookmarked = bookmarked,
    mastered = mastered,
    note = note,
    payloadJson = payloadJson,
)

private fun StagedDeck.toEntity(generationId: String): DeckEntity = DeckEntity(
    generationId = generationId,
    deckId = deckId,
    title = title,
    subject = subject,
    description = description,
    colorToken = colorToken,
    tagsJson = jsonStringArray(tags),
    favorite = favorite,
    isStem = isStem,
    needsEquations = needsEquations,
    needsGraphs = needsGraphs,
    createdAtMs = createdAtMs,
    lastStudiedAtMs = lastStudiedAtMs,
    sortIndex = sortIndex,
    payloadJson = payloadJson,
)

private fun StagedQuestion.toEntity(generationId: String): QuestionEntity = QuestionEntity(
    generationId = generationId,
    deckId = deckId,
    questionId = questionId,
    type = type,
    difficulty = difficulty,
    concept = concept,
    sortIndex = sortIndex,
    promptText = promptText,
    answerText = answerText,
    payloadJson = payloadJson,
    ownerKind = ownerKind,
    ownerId = if (ownerKind == StructuredOwnerKind.DECK) deckId else ownerId,
    courseId = courseId,
)

private fun StagedSrsCard.toEntity(generationId: String): SrsCardEntity = SrsCardEntity(
    generationId = generationId,
    deckId = deckId,
    questionId = questionId,
    ease = ease,
    intervalDays = intervalDays,
    dueAtMs = dueAtMs,
    reps = reps,
    lapses = lapses,
    lastReviewedAtMs = lastReviewedAtMs,
    streak = streak,
    suspended = suspended,
    bookmarked = bookmarked,
    mastered = mastered,
    note = note,
    payloadJson = payloadJson,
)

private fun StagedAnswerHistory.toEntity(generationId: String): AnswerHistoryEntity =
    AnswerHistoryEntity(
        generationId = generationId,
        eventId = eventId,
        deckId = deckId,
        questionId = questionId,
        sessionId = sessionId,
        answeredAtMs = answeredAtMs,
        correct = correct,
        grade = grade,
        responseMs = responseMs,
        xpAwarded = xpAwarded,
        payloadJson = payloadJson,
    )

private fun StagedProgress.toEntity(generationId: String, now: Long): ProgressEntity =
    ProgressEntity(
        generationId = generationId,
        xp = xp,
        lifetimeXp = lifetimeXp,
        totalAnswered = totalAnswered,
        totalCorrect = totalCorrect,
        totalIncorrect = totalIncorrect,
        totalSkipped = totalSkipped,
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
        updatedAtMs = now,
    )

private fun StagedSessionSummary.toEntity(generationId: String): SessionSummaryEntity =
    SessionSummaryEntity(
        generationId = generationId,
        sessionId = sessionId,
        deckId = deckId,
        mode = mode,
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        total = total,
        correct = correct,
        xpAwarded = xpAwarded,
        payloadJson = payloadJson,
    )

/**
 * The subset of a demo [staged] seed whose decks are absent from
 * [existingDeckIds], with only those decks' questions. Everything
 * else (SRS, progress, settings, blobs, structured content) is
 * cleared: a top-up may add bundled decks and nothing else, so it
 * can never reset demo study state or touch a user deck that
 * happens to share the generation. Pure; pinned by
 * DemoSeedTopUpTest.
 */
fun missingDemoSeed(
    staged: StagedImport,
    existingDeckIds: Set<String>,
): StagedImport {
    val missingDecks = staged.decks
        .filter { it.deckId !in existingDeckIds }
    val missingIds = missingDecks.map { it.deckId }.toSet()
    return staged.copy(
        decks = missingDecks,
        questions = staged.questions.filter {
            it.ownerKind == StructuredOwnerKind.DECK &&
                it.deckId in missingIds
        },
        srsCards = emptyList(),
        progress = null,
        sessionSummaries = emptyList(),
        answerHistory = emptyList(),
        settingsJson = null,
        opaqueBlobs = emptyList(),
        structured = StagedStructuredContent(),
        structuredDroppedEntries = 0,
        backupSections = null,
        recoveryExternalSnapshotJson = null,
        properExams = emptyList(),
        properExamAttempts = emptyList(),
    )
}
