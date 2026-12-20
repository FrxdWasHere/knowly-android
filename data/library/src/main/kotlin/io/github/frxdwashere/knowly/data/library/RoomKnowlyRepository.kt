package io.github.frxdwashere.knowly.data.library

import androidx.room.withTransaction
import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.contracts.ContractCodes
import io.github.frxdwashere.knowly.core.contracts.ImportKind
import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.contracts.ValidationError
import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.domain.nextStreak
import io.github.frxdwashere.knowly.core.model.ConceptStat
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.db.AnswerHistoryEntity
import io.github.frxdwashere.knowly.data.library.db.DeckEntity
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
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.StagedImportRegistry
import io.github.frxdwashere.knowly.data.library.importing.StagedSrsCard
import io.github.frxdwashere.knowly.data.library.importing.computeImportImpact
import io.github.frxdwashere.knowly.data.library.mapping.BackupExportInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportAnswerHistoryInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportDeckInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportQuestionInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportSrsInput
import io.github.frxdwashere.knowly.data.library.mapping.buildBackupExportText
import io.github.frxdwashere.knowly.data.library.mapping.conceptStatsFromProgressJson
import io.github.frxdwashere.knowly.data.library.mapping.deckDtoToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.deckSlug
import io.github.frxdwashere.knowly.data.library.mapping.deckToStrictJson
import io.github.frxdwashere.knowly.data.library.mapping.demoSeedToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.isFlagOnlySrs
import io.github.frxdwashere.knowly.data.library.mapping.parsedBackupToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.progressToJson
import io.github.frxdwashere.knowly.data.library.mapping.questionPayloadToModel
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import io.github.frxdwashere.knowly.data.library.mapping.studyDaysFromProgressJson
import io.github.frxdwashere.knowly.data.library.mapping.toPrettyJsonText
import io.github.frxdwashere.knowly.data.library.mapping.unlockedAchievementsFromProgressJson
import io.github.frxdwashere.knowly.data.library.search.SearchHit
import io.github.frxdwashere.knowly.data.library.search.SearchQuery
import io.github.frxdwashere.knowly.data.library.search.SearchReranker
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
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
) : KnowlyRepository {

    private val applier = ImportApplier(database, clock)
    private val writeMutex = Mutex()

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
        if (profile != AppProfile.DEMO || demoSeedJson.isNullOrBlank()) return
        // Seed exactly once: only while the demo generation is empty.
        if (database.deckDao().deckCount(pointer.activeGenerationId) > 0) return
        val staged = demoSeedToStagedImport(demoSeedJson)
        if (staged.decks.isEmpty()) return
        applier.applyAsNewGeneration(staged)
    }

    private suspend fun activeGenerationId(profile: AppProfile): String? =
        database.profileDao().pointer(profile.profileId)?.activeGenerationId

    // ------------------------------------------------------------ library

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        database.profileDao().observePointer(profile.profileId).flatMapLatest { pointer ->
            if (pointer == null) {
                flowOf(LibraryState(profile = profile, isDemo = profile == AppProfile.DEMO))
            } else {
                val generationId = pointer.activeGenerationId
                combine(
                    database.deckDao().observeDecks(generationId),
                    database.questionDao().observeQuestionsForGeneration(generationId),
                    database.srsDao().observeCards(generationId),
                    database.progressDao().observeProgress(generationId),
                ) { decks, questions, cards, progress ->
                    libraryState(profile, decks, questions, cards, progress, clock())
                }
            }
        }

    private fun libraryState(
        profile: AppProfile,
        decks: List<DeckEntity>,
        questions: List<QuestionEntity>,
        cards: List<SrsCardEntity>,
        progress: ProgressEntity?,
        nowMs: Long,
    ): LibraryState {
        val cardByKey = cards.associateBy { it.deckId to it.questionId }
        val questionsByDeck = questions.groupBy { it.deckId }
        var dueTotal = 0
        var newTotal = 0
        val summaries = decks.map { deck ->
            val deckQuestions = questionsByDeck[deck.deckId].orEmpty()
            var due = 0
            var new = 0
            for (question in deckQuestions) {
                val card = cardByKey[deck.deckId to question.questionId]
                when {
                    card?.suspended == true -> Unit
                    card == null || card.isFlagOnly() -> new++
                    card.dueAtMs <= nowMs -> due++
                }
            }
            dueTotal += due
            newTotal += new
            DeckSummary(
                id = DeckId(deck.deckId),
                title = deck.title,
                cardCount = deckQuestions.size,
                dueCount = due,
                subject = deck.subject,
                description = deck.description,
                favorite = deck.favorite,
                newCount = new,
            )
        }
        return LibraryState(
            profile = profile,
            isDemo = profile == AppProfile.DEMO,
            decks = summaries,
            progress = progress?.toModel() ?: Progress(),
            dueCount = dueTotal,
            newCount = newTotal,
            totalQuestions = questions.size,
        )
    }

    // ------------------------------------------------------------ deck

    override suspend fun deck(profile: AppProfile, deckId: String): Deck? =
        // One transaction: pointer, deck, questions, and cards are a
        // single snapshot even if an import swaps generations (M8).
        database.withTransaction {
            val generationId = activeGenerationId(profile)
                ?: return@withTransaction null
            val deck = database.deckDao().deck(generationId, deckId)
                ?: return@withTransaction null
            val questions = database.questionDao().questions(generationId, deckId)
            val cards = database.srsDao().cardsForDeck(generationId, deckId)
            deck.toModel(questions, cards)
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?> =
        database.profileDao().observePointer(profile.profileId).flatMapLatest { pointer ->
            if (pointer == null) {
                flowOf<Deck?>(null)
            } else {
                val generationId = pointer.activeGenerationId
                combine(
                    database.deckDao().observeDecks(generationId)
                        .map { decks -> decks.firstOrNull { it.deckId == deckId } },
                    database.questionDao().observeQuestions(generationId, deckId),
                    database.srsDao().observeCardsForDeck(generationId, deckId),
                ) { deck, questions, cards ->
                    deck?.toModel(questions, cards)
                }
            }
        }

    private fun DeckEntity.toModel(
        questions: List<QuestionEntity>,
        cards: List<SrsCardEntity>,
    ): Deck {
        val payload = parseJsonObjectOrNull(payloadJson)
        val questionIds = questions.map { it.questionId }.toSet()
        val rows = cards.filter { it.questionId in questionIds }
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
            masteredIds = rows.filter { it.mastered }.map { QuestionId(it.questionId) }.toSet(),
            bookmarks = rows.filter { it.bookmarked }.map { QuestionId(it.questionId) }.toSet(),
            suspended = rows.filter { it.suspended }.map { QuestionId(it.questionId) }.toSet(),
            notes = rows.mapNotNull { row ->
                row.note?.let { QuestionId(row.questionId) to it }
            }.toMap(),
            srs = rows.filter { !it.isFlagOnly() }.associate { row ->
                QuestionId(row.questionId) to row.toSrsCard()
            },
            labelIds = payload?.stringList("labelIds") ?: emptyList(),
            linkedModuleIds = payload?.stringList("linkedModuleIds") ?: emptyList(),
        )
    }

    // ------------------------------------------------------------ review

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

        data class Candidate(
            val question: QuestionEntity,
            val card: SrsCardEntity?,
            val deckSort: Int,
        )

        val candidates = questions.mapNotNull { question ->
            val deck = deckById[question.deckId] ?: return@mapNotNull null
            Candidate(question, cardByKey[question.deckId to question.questionId], deck.sortIndex)
        }
        val overdue = candidates
            .filter { candidate ->
                val card = candidate.card
                card != null && !card.isFlagOnly() && !card.suspended &&
                    card.dueAtMs <= nowMs
            }
            .sortedWith(
                compareBy<Candidate> { it.card!!.dueAtMs }
                    .thenBy { it.deckSort }
                    .thenBy { it.question.sortIndex }
                    .thenBy { it.question.deckId }
                    .thenBy { it.question.questionId },
            )
        val fresh = candidates
            .filter { candidate ->
                val card = candidate.card
                (card == null || card.isFlagOnly()) && card?.suspended != true
            }
            .sortedWith(
                compareBy<Candidate> { it.deckSort }
                    .thenBy { it.question.sortIndex }
                    .thenBy { it.question.deckId }
                    .thenBy { it.question.questionId },
            )
            .take(newCap.coerceAtLeast(0))

        fun Candidate.toItem(isNew: Boolean): ReviewItem = ReviewItem(
            deckId = question.deckId,
            deckTitle = deckById[question.deckId]?.title ?: "",
            question = question.toModel(),
            srs = if (isNew) null else card?.toSrsCard(),
            isNew = isNew,
        )
        overdue.map { it.toItem(isNew = false) } +
            fresh.map { it.toItem(isNew = true) }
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
        SearchReranker.rerank(hits, query)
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

        val strict = StrictImportParser.parse(text)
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
                val (title, questionCount) = when (strict.kind) {
                    ImportKind.MODULE ->
                        (strict.module?.title ?: fileName) to
                            (strict.module?.questions?.size ?: 0)
                    ImportKind.COURSE -> {
                        val course = strict.course
                        val count = course?.modules?.sumOf { module ->
                            module.lessons.sumOf { it.questions.size } +
                                (module.quiz?.questions?.size ?: 0)
                        }?.plus(course.finalExam?.questions?.size ?: 0) ?: 0
                        (course?.title ?: fileName) to count
                    }
                    else -> (strict.cheatSheet?.title ?: fileName) to 0
                }
                val kindName = when (strict.kind) {
                    ImportKind.MODULE -> "Module"
                    ImportKind.COURSE -> "Course"
                    else -> "Cheat-sheet"
                }
                ImportPreview(
                    id = newPreviewId(),
                    kind = ImportSourceKind.UNKNOWN,
                    title = title,
                    questionCount = questionCount,
                    report = ValidationReport(
                        errors = strict.report.errors + ValidationError(
                            ContractCodes.UNKNOWN_IMPORT_KIND,
                            "$",
                            "$kindName import is not in Knowly 0.1 yet; " +
                                "deck, question-pack, and backup files import now.",
                        ),
                        warnings = strict.report.warnings,
                    ),
                )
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
    ): ImportPreview = writeMutex.withLock {
        ensureProfileLocked(profile)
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
        ImportPreview(
            id = previewId,
            kind = kind,
            title = title,
            deckCount = staged.decks.size,
            questionCount = staged.questions.size,
            duplicateDeckIds = impact.replacedDeckIds,
            report = report,
            repairs = repairs,
            replacesLibrary = replacesLibrary,
            impact = impact,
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
            val result = when (holder.kind) {
                ImportSourceKind.BACKUP_V2 -> applier.applyAsNewGeneration(staged)
                ImportSourceKind.DECK_JSON ->
                    applier.applyDecksIntoActiveGeneration(staged)
                ImportSourceKind.UNKNOWN -> return@withLock ImportOutcome(
                    success = false,
                    problems = listOf("That file kind cannot be imported in 0.1."),
                )
            }
            when (result) {
                is ImportApplyResult.Success -> ImportOutcome(
                    success = true,
                    addedDecks = result.report.addedDecks,
                    replacedDecks = result.report.replacedDecks,
                    addedQuestions = result.report.addedQuestions,
                    preservedCards = result.report.preservedCards,
                    retainedOrphanCards = result.report.retainedOrphanCards,
                    recoveryGenerationId = result.report.recoveryGenerationId,
                )
                is ImportApplyResult.Failure -> ImportOutcome(
                    success = false,
                    problems = result.report.problems.ifEmpty {
                        listOf("Import failed; your library is unchanged.")
                    },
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
            applier.restoreGeneration(profile.profileId, generationId)
        }
    }

    override suspend fun pruneGenerations(profile: AppProfile): List<String> {
        if (profile == AppProfile.DEMO) return emptyList()
        return writeMutex.withLock { applier.pruneGenerations(profile.profileId) }
    }

    // ------------------------------------------------------------ export

    override suspend fun exportBackup(profile: AppProfile): ExportPayload? {
        if (profile == AppProfile.DEMO) return null
        // Null (not an empty backup) when the pointer is dangling (M3).
        val input = readBackupExportInput(profile) ?: return null
        val text = withContext(Dispatchers.Default) { buildBackupExportText(input) }
        val stamp = EXPORT_STAMP.format(
            Instant.ofEpochMilli(clock()).atZone(ZoneId.systemDefault()),
        )
        return ExportPayload(
            fileName = "knowly-backup-$stamp.json",
            jsonText = text,
            deckCount = input.decks.size,
            questionCount = input.decks.sumOf { it.questions.size },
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
            val json = deckToStrictJson(input) ?: return@withTransaction null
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
        val sessions = database.progressDao().sessionSummaries(generationId)
        val answerEvents = database.progressDao().answerEvents(generationId)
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
            opaqueBlobs = blobs,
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
        )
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
                        mastered = existingCard?.mastered ?: false,
                        note = existingCard?.note,
                        payloadJson = existingCard?.payloadJson,
                    ),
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
            val streakAfter = nextStreak(
                progressBefore.lastStudyDay, todayKey, yesterdayKey, progressBefore.streak,
            )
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
                lastStudyDay = todayKey,
                studyDays = progressBefore.studyDays + (
                    todayKey to ((progressBefore.studyDays[todayKey] ?: 0) +
                        if (answer.skipped) 0 else 1)
                    ),
                nightOwl = progressBefore.nightOwl || hour < 4,
                earlyBird = progressBefore.earlyBird || (hour >= 4 && hour < 7),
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
        if (answer.sessionId.isNotBlank()) fields["sessionId"] = JsonPrimitive(answer.sessionId)
        fields["answeredAt"] = JsonPrimitive(nowMs)
        return JsonObject(fields).toString()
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
                            if (quizCredit && summary.answered > 0 &&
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
    ) = updateCardFlags(profile, deckId, questionId) { it.copy(bookmarked = bookmarked) }

    override suspend fun setSuspended(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        suspended: Boolean,
    ) = updateCardFlags(profile, deckId, questionId) { it.copy(suspended = suspended) }

    private suspend fun updateCardFlags(
        profile: AppProfile,
        deckId: String,
        questionId: QuestionId,
        update: (SrsCardEntity) -> SrsCardEntity,
    ) {
        writeMutex.withLock {
            ensureProfileLocked(profile)
            val generationId = activeGenerationId(profile) ?: return@withLock
            database.withTransaction {
                // No orphan flag rows for bogus ids (M7).
                if (database.questionDao()
                        .question(generationId, deckId, questionId.value) == null
                ) {
                    return@withTransaction
                }
                val existing = database.srsDao()
                    .card(generationId, deckId, questionId.value)
                    ?: SrsCardEntity(
                        generationId = generationId,
                        deckId = deckId,
                        questionId = questionId.value,
                        ease = 2.5,
                        intervalDays = 0.0,
                        dueAtMs = 0L,
                        reps = 0,
                        lapses = 0,
                        lastReviewedAtMs = 0L,
                        streak = 0,
                        suspended = false,
                        bookmarked = false,
                        mastered = false,
                        note = null,
                    )
                database.srsDao().upsertCard(update(existing))
                database.profileDao().bumpLibraryVersion(profile.profileId, clock())
            }
        }
    }

    private companion object {
        const val MAX_STAGED_IMPORTS: Int = 8
        const val SEARCH_CANDIDATE_LIMIT: Int = 200
        const val SEARCH_RESULT_LIMIT: Int = 50
        val EXPORT_STAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
    }
}

// ------------------------------------------------------------ conversions

private val AppProfile.profileId: String
    get() = if (this == AppProfile.DEMO) ProfileIds.DEMO else ProfileIds.LOCAL

private val AppProfile.profileKind: ProfileKind
    get() = if (this == AppProfile.DEMO) ProfileKind.DEMO else ProfileKind.LOCAL

private fun SrsCardEntity.isFlagOnly(): Boolean =
    isFlagOnlySrs(reps, lastReviewedAtMs, intervalDays)

private fun SrsCardEntity.toSrsCard(): SrsCard = SrsCard(
    ease = ease,
    intervalDays = intervalDays,
    dueMs = dueAtMs,
    reps = reps,
    lapses = lapses,
    lastReviewedMs = lastReviewedAtMs,
    streak = streak,
)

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
    return Progress(
        xp = xp,
        lifetimeXp = lifetimeXp,
        totalAnswered = totalAnswered.toInt(),
        totalCorrect = totalCorrect.toInt(),
        totalIncorrect = totalIncorrect.toInt(),
        totalSkipped = totalSkipped.toInt(),
        studyTimeMs = studyTimeMs,
        streak = streak,
        longestStreak = longestStreak,
        lastStudyDay = lastStudyDay,
        studyDays = studyDaysFromProgressJson(payload),
        nightOwl = nightOwl,
        earlyBird = earlyBird,
        unlockedAchievements = unlockedAchievementsFromProgressJson(payload),
        perfectQuizzes = perfectQuizzes,
        quizzesCompleted = quizzesCompleted,
        bestAccuracy = bestAccuracy,
        bestCombo = bestCombo,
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
