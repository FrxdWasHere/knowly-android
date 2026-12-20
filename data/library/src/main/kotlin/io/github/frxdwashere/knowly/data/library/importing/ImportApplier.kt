package io.github.frxdwashere.knowly.data.library.importing

import androidx.room.withTransaction
import io.github.frxdwashere.knowly.data.library.db.AnswerHistoryEntity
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
                    expectedQuestionCount = staged.questions.size,
                    actualDeckCount = actualDecks,
                    actualQuestionCount = actualQuestions,
                    actualSearchDocumentCount = actualDocuments,
                )
                val countProblems = validation.problems + countProblems(
                    generationId = candidateId,
                    expectedSrs = staged.srsCards.size,
                    expectedSessions = staged.sessionSummaries.size,
                    expectedHistory = staged.answerHistory.size,
                )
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
                ImportApplyReport(
                    generationId = candidateId,
                    previousGenerationId = plan.pointer.previousGenerationId,
                    addedDecks = actualDecks,
                    addedQuestions = actualQuestions,
                    preservedCards = staged.srsCards.size,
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

    /**
     * Deck import via recovery snapshot (C1): copy the active
     * generation, replace same-id decks in the copy preserving study
     * state, swap. Despite the historical name, the active generation
     * is never mutated in place.
     */
    suspend fun applyDecksIntoActiveGeneration(staged: StagedImport): ImportApplyResult {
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
                if (staged.decks.isEmpty()) {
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
                val existingQuestionCount = database.questionDao().questionCount(activeId)
                var replacedQuestionCount = 0
                val mergedDecks = staged.decks.map { incoming ->
                    val existing = existingById[incoming.deckId]
                    if (existing == null) {
                        incoming
                    } else {
                        mergeDeckPreservingState(existing.toStagedDeck(), incoming)
                    }
                }
                val preservedCards = mutableListOf<StagedSrsCard>()
                var preservedCount = 0
                var orphanCount = 0
                val incomingQuestionIds = staged.questions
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
                for (deckId in replacedIds) {
                    database.searchDao().deleteDocumentsForDeck(candidateId, deckId)
                    // Cards are rewritten from the merged set below;
                    // answer history is never deleted (H3/C1).
                    database.srsDao().deleteCardsForDeck(candidateId, deckId)
                    database.questionDao().deleteQuestionsForDeck(candidateId, deckId)
                    database.deckDao().deleteDeck(candidateId, deckId)
                }
                val stagedForInsert = staged.copy(
                    decks = mergedDecks,
                    srsCards = preservedCards,
                )
                insertDecksQuestionsSearch(candidateId, stagedForInsert, now)
                preservedCards.chunked(INSERT_CHUNK).forEach { chunk ->
                    database.srsDao().insertCards(chunk.map { it.toEntity(candidateId) })
                }

                val actualDecks = database.deckDao().deckCount(candidateId)
                val actualQuestions = database.questionDao().questionCount(candidateId)
                val expectedDecks =
                    existingDecks.size - replacedIds.size + staged.decks.size
                val expectedQuestions =
                    existingQuestionCount - replacedQuestionCount + staged.questions.size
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
                ImportApplyReport(
                    generationId = candidateId,
                    previousGenerationId = plan.pointer.previousGenerationId,
                    addedDecks = staged.decks.size - replacedIds.size,
                    replacedDecks = replacedIds.size,
                    addedQuestions = staged.questions.size,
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
    suspend fun restoreGeneration(profileId: String, generationId: String): Boolean =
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

    private suspend fun deleteGenerations(generationIds: List<String>) {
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

    private suspend fun insertContent(
        generationId: String,
        staged: StagedImport,
        now: Long,
        includeProfileState: Boolean,
    ) {
        insertDecksQuestionsSearch(generationId, staged, now)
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
                database.settingsDao().upsertOpaqueBlobs(
                    staged.opaqueBlobs.map { blob ->
                        OpaqueBlobEntity(
                            generationId = generationId,
                            blobKey = blob.blobKey,
                            blobJson = blob.blobJson,
                            byteSize = blob.blobJson.toByteArray(Charsets.UTF_8).size.toLong(),
                            updatedAtMs = now,
                        )
                    },
                )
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
        return documents
    }

    private companion object {
        const val INSERT_CHUNK: Int = 500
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

/** Existing-row snapshot for preservation merge (user-state fields only). */
private fun DeckEntity.toStagedDeck(): StagedDeck = StagedDeck(
    deckId = deckId,
    title = title,
    subject = subject,
    favorite = favorite,
    createdAtMs = createdAtMs,
    lastStudiedAtMs = lastStudiedAtMs,
    sortIndex = sortIndex,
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
