package io.github.frxdwashere.knowly.data.library.importing

import androidx.room.withTransaction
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
 * Transactional import apply (blueprint sections 6-7).
 *
 * Two apply shapes, both all-or-nothing in a single Room transaction:
 * - [applyAsNewGeneration]: backup restore / seed. Builds a candidate
 *   generation beside the active one, validates recomputed counts, then
 *   swaps the profile pointer. Any failure rolls the whole transaction
 *   back; the prior generation is untouched and still active.
 * - [applyDecksIntoActiveGeneration]: deck import. Replaces same-id decks
 *   inside the active generation; progress/settings/opaque blobs untouched.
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
        if (database.profileDao().profile(profileId) == null) {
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
        }
        val existing = database.profileDao().pointer(profileId)
        if (existing != null) {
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
        val problems = validateStagedImport(staged)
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
                if (!validation.isValid) {
                    // Throwing rolls back candidate rows and any pointer
                    // change: the prior generation remains active, whole.
                    throw IllegalStateException(
                        "candidate validation failed: " +
                            validation.problems.joinToString("; "),
                    )
                }

                val newPointer = GenerationLogic.swapPointer(
                    current = currentPointer?.let {
                        GenerationPointer(it.profileId, it.activeGenerationId, it.previousGenerationId)
                    },
                    profileId = staged.profileId,
                    candidateGenerationId = candidateId,
                )
                if (currentPointer != null) {
                    database.generationDao().setGenerationState(
                        currentPointer.activeGenerationId,
                        GenerationState.PREVIOUS.name,
                    )
                }
                database.generationDao().updateGenerationState(
                    generationId = candidateId,
                    state = GenerationState.ACTIVE.name,
                    validatedAtMs = now,
                    deckCount = actualDecks,
                    questionCount = actualQuestions,
                )
                database.profileDao().upsertPointer(
                    ProfilePointerEntity(
                        profileId = newPointer.profileId,
                        activeGenerationId = newPointer.activeGenerationId,
                        previousGenerationId = newPointer.previousGenerationId,
                        updatedAtMs = now,
                    ),
                )
                ImportApplyReport(
                    generationId = candidateId,
                    previousGenerationId = newPointer.previousGenerationId,
                    addedDecks = actualDecks,
                    addedQuestions = actualQuestions,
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

    suspend fun applyDecksIntoActiveGeneration(staged: StagedImport): ImportApplyResult {
        val problems = validateStagedImport(staged)
        if (problems.isNotEmpty()) return failure(problems)
        return try {
            val report = database.withTransaction {
                val now = clock()
                val pointer = database.profileDao().pointer(staged.profileId)
                    ?: throw IllegalStateException(
                        "no active generation for profile ${staged.profileId}",
                    )
                val generationId = pointer.activeGenerationId
                val existingIds = database.deckDao().deckIds(generationId).toSet()
                val replacedIds = staged.decks.map { it.deckId }.filter { it in existingIds }
                for (deckId in replacedIds) {
                    database.searchDao().deleteDocumentsForDeck(generationId, deckId)
                    database.srsDao().deleteCardsForDeck(generationId, deckId)
                    database.questionDao().deleteQuestionsForDeck(generationId, deckId)
                    database.deckDao().deleteDeck(generationId, deckId)
                }
                insertContent(generationId, staged, now, includeProfileState = false)
                val deckCount = database.deckDao().deckCount(generationId)
                val questionCount = database.questionDao().questionCount(generationId)
                val generation = database.generationDao().generation(generationId)
                database.generationDao().updateGenerationState(
                    generationId = generationId,
                    state = generation?.state ?: GenerationState.ACTIVE.name,
                    validatedAtMs = generation?.validatedAtMs,
                    deckCount = deckCount,
                    questionCount = questionCount,
                )
                ImportApplyReport(
                    generationId = generationId,
                    previousGenerationId = pointer.previousGenerationId,
                    addedDecks = staged.decks.size - replacedIds.size,
                    replacedDecks = replacedIds.size,
                    addedQuestions = staged.questions.size,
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
        val generations = database.generationDao().generationsForProfile(profileId).map { row ->
            GenerationInfo(
                generationId = row.generationId,
                profileId = row.profileId,
                state = GenerationState.valueOf(row.state),
                source = GenerationSource.valueOf(row.source),
                createdAtMs = row.createdAtMs,
                deckCount = row.deckCount,
                questionCount = row.questionCount,
            )
        }
        val toPrune = GenerationLogic.selectGenerationsToPrune(
            generations = generations,
            pointer = pointer,
            keepPrevious = keepPrevious,
            maxGenerations = maxGenerations,
        )
        val dao = database.generationDao()
        for (generationId in toPrune) {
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
        toPrune
    }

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
        if (database.profileDao().profile(staged.profileId) == null) {
            database.profileDao().upsertProfile(
                ProfileEntity(
                    profileId = staged.profileId,
                    kind = staged.profileKind.name,
                    displayName = staged.profileId,
                    isDemo = GenerationLogic.isDemoProfile(staged.profileId, staged.profileKind),
                    createdAtMs = now,
                    updatedAtMs = now,
                ),
            )
        }
    }

    private suspend fun insertContent(
        generationId: String,
        staged: StagedImport,
        now: Long,
        includeProfileState: Boolean,
    ) {
        staged.decks.chunked(INSERT_CHUNK).forEach { chunk ->
            database.deckDao().insertDecks(chunk.map { it.toEntity(generationId) })
        }
        staged.questions.chunked(INSERT_CHUNK).forEach { chunk ->
            database.questionDao().insertQuestions(chunk.map { it.toEntity(generationId) })
        }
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
                docId = "deck:${deck.deckId}",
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
                docId = "question:${question.deckId}:${question.questionId}",
                entityKind = "question",
                deckId = question.deckId,
                questionId = question.questionId,
                title = question.promptText.ifBlank { question.concept ?: "" },
                subtitle = deckTitles[question.deckId],
                titleShadow = ShadowText.shadowField(question.promptText),
                tagsShadow = ShadowText.shadowField(question.concept),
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
