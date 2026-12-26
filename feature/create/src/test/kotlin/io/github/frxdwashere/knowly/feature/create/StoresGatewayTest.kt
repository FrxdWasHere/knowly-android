package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseModule
import io.github.frxdwashere.knowly.core.model.CourseModuleId
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckQuestion
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckContentUpdate
import io.github.frxdwashere.knowly.data.library.DeckPoolSnapshot
import io.github.frxdwashere.knowly.data.library.DeckSummary
import io.github.frxdwashere.knowly.data.library.DeckUpdateResult
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.SearchResult
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoresTest {

    @Test
    fun fileDraftStoreRoundTripsAndDeletes() = runBlocking {
        val dir = Files.createTempDirectory("drafts").toFile()
        try {
            val store = FileDraftStore(dir)
            val draft = DeckDraft(
                title = "Recovered",
                questions = listOf(
                    QuestionDraft(question = "Q?", answer = "A"),
                ),
            )
            val envelope = draft.toEnvelope("deck:new-1", nowMs = 42L)
            store.save(envelope)
            assertEquals(1, store.list().size)
            val loaded = store.load("deck:new-1")
            assertNotNull(loaded)
            assertEquals("Recovered", loaded!!.decodeDeck()?.title)
            assertEquals(ArtifactKind.DECK, loaded.artifactKind())
            // Pathological ids cannot escape the directory.
            store.save(envelope.copy(draftId = "../../evil"))
            assertTrue(dir.listFiles()!!.all { it.parentFile == dir })
            store.delete("deck:new-1")
            assertNull(store.load("deck:new-1"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun collidingDraftIdsKeepSeparateDrafts() = runBlocking {
        // "deck:Aa" and "deck:BB" collide under String.hashCode()
        // (the legacy filename); SHA-256 names must keep both.
        val dir = Files.createTempDirectory("draft-collision").toFile()
        try {
            val store = FileDraftStore(dir)
            fun envelope(id: String, title: String, nowMs: Long) =
                DeckDraft(title = title).toEnvelope(id, nowMs = nowMs)
            store.save(envelope("deck:Aa", "First", 1L))
            store.save(envelope("deck:BB", "Second", 2L))
            assertEquals(2, store.list().size)
            assertEquals(
                "First",
                store.load("deck:Aa")?.decodeDeck()?.title,
            )
            assertEquals(
                "Second",
                store.load("deck:BB")?.decodeDeck()?.title,
            )
            store.delete("deck:Aa")
            assertNull(store.load("deck:Aa"))
            assertEquals(
                "Second",
                store.load("deck:BB")?.decodeDeck()?.title,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun legacyHashNamedDraftMigratesWithoutTouchingSibling() =
        runBlocking {
            val dir = Files.createTempDirectory("draft-legacy").toFile()
            try {
                val store = FileDraftStore(dir)
                // Hand-write deck:Aa under the legacy hash name
                // (deck:Aa / deck:BB share hashCode 0x5bed38b1).
                val legacy = File(dir, "draft-5bed38b1.json")
                val aa = DeckDraft(title = "Legacy")
                    .toEnvelope("deck:Aa", nowMs = 1L)
                legacy.writeText(
                    kotlinx.serialization.json.Json
                        .encodeToString(
                            DraftEnvelope.serializer(), aa,
                        ),
                )
                assertEquals(
                    "Legacy",
                    store.load("deck:Aa")?.decodeDeck()?.title,
                )
                // Saving the colliding sibling must not delete or
                // overwrite the legacy file.
                store.save(
                    DeckDraft(title = "Sibling")
                        .toEnvelope("deck:BB", nowMs = 2L),
                )
                assertTrue(legacy.isFile)
                assertEquals(
                    "Legacy",
                    store.load("deck:Aa")?.decodeDeck()?.title,
                )
                assertEquals(2, store.list().size)
                // Saving the owner migrates and removes the legacy
                // file; the draft still lists exactly once.
                store.save(
                    DeckDraft(title = "Migrated")
                        .toEnvelope("deck:Aa", nowMs = 3L),
                )
                assertFalse(legacy.isFile)
                assertEquals(
                    "Migrated",
                    store.load("deck:Aa")?.decodeDeck()?.title,
                )
                assertEquals(2, store.list().size)
            } finally {
                dir.deleteRecursively()
            }
        }

    @Test
    fun fileProductivityStorePersistsGoalAndJournal() = runBlocking {
        val dir = Files.createTempDirectory("productivity").toFile()
        try {
            val file = File(dir, "productivity.json")
            val store = FileProductivityStore(file)
            assertEquals(20, store.current().dailyGoal)
            store.setDailyGoal(30)
            store.upsertJournal(
                JournalEntryDraft(
                    id = "j1", createdAtMs = 2L, updatedAtMs = 2L,
                    title = "Cells clicked", body = "Mitochondria!",
                    mood = "great", tags = listOf("science"),
                ),
            )
            // A fresh store over the same file sees the same state:
            // persistence is real, not in-memory.
            val reopened = FileProductivityStore(file)
            assertEquals(30, reopened.current().dailyGoal)
            assertEquals(1, reopened.current().journal.size)
            assertEquals("Cells clicked", reopened.current().journal[0].title)
            reopened.deleteJournal("j1")
            assertTrue(FileProductivityStore(file).current().journal.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun oversizedStoreFilesFailClosedWithoutReadingWhole() = runBlocking {
        val dir = Files.createTempDirectory("oversized").toFile()
        try {
            // Sparse files past each cap: refused by length, never
            // materialised. Drafts list/load skip them; productivity
            // falls back to defaults (damaged-file behaviour).
            val draftFile = File(dir, "draft-deadbeef.json")
            RandomAccessFile(draftFile, "rw").use {
                it.setLength(CreateStoreLimits.MAX_DRAFT_BYTES + 1L)
            }
            val drafts = FileDraftStore(dir)
            assertTrue(drafts.list().isEmpty())
            assertNull(draftFile.readTextCapped(CreateStoreLimits.MAX_DRAFT_BYTES))
            val productivity = File(dir, "productivity.json")
            RandomAccessFile(productivity, "rw").use {
                it.setLength(CreateStoreLimits.MAX_PRODUCTIVITY_BYTES + 1L)
            }
            assertEquals(20, FileProductivityStore(productivity).current().dailyGoal)
            // A file exactly at a small cap still reads.
            val small = File(dir, "small.txt").apply { writeText("knowly") }
            assertEquals("knowly", small.readTextCapped(6))
            assertNull(small.readTextCapped(5))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun draftEnvelopeCodecs() {
        val module = ModuleDraft(title = "M")
        val envelope = module.toEnvelope("module:${module.id}", 1L)
        assertEquals(module.id, envelope.decodeModule()?.id)
        assertNull(envelope.decodeDeck()?.takeIf { it.title == "M" })
    }
}

/** Repository double recording the import pipeline calls. */
private class FakeRepository(
    var previewReport: ValidationReport = ValidationReport(),
    var confirmOutcome: ImportOutcome = ImportOutcome(success = true),
    var updateResult: DeckUpdateResult = DeckUpdateResult.Updated(
        deck = Deck(id = DeckId("deck-123"), title = "Math"),
    ),
) : KnowlyRepository {
    var previewedJson: String? = null
    var previewedFileName: String? = null
    var confirmedPreviewId: String? = null
    var replacedDeckId: String? = null
    var cancelledPreviewId: String? = null
    var updatedProfile: AppProfile? = null
    var updatedDeckId: String? = null
    var deckUpdate: DeckContentUpdate? = null
    var replacedExamRaw: List<String>? = null
    val replacedPools =
        mutableListOf<Triple<String, String, List<String>>>()
    var replaceSucceeds: Boolean = true
    var preserved: List<PreservedExamQuestion> = emptyList()
    var deckFixtures: Map<String, Deck> = emptyMap()
    /** When set, the deckQuestions() seam serves exactly this
     * pool per deck id (absent id = deck gone); null = the
     * interface default composing deck() + preserved. */
    var seamPools: Map<String, List<DeckQuestion>>? = null
    var deckQuestionsCalls: Int = 0
    var deckPoolCalls: Int = 0
    var deckPoolsCalls: Int = 0

    override suspend fun deckPool(
        profile: AppProfile,
        deckId: String,
    ): DeckPoolSnapshot? {
        deckPoolCalls++
        val pools = seamPools
            ?: return super.deckPool(profile, deckId)
        val questions = pools[deckId] ?: return null
        val deck = deckFixtures[deckId] ?: return null
        return DeckPoolSnapshot(
            deck = deck,
            questions = questions,
            preserved = preserved.filter {
                it.container == "deck" && it.containerId == deckId
            },
        )
    }

    override suspend fun deckPools(
        profile: AppProfile,
        deckIds: Collection<String>,
    ): Map<String, DeckPoolSnapshot> {
        deckPoolsCalls++
        return super.deckPools(profile, deckIds)
    }

    override suspend fun deckQuestions(
        profile: AppProfile,
        deckId: String,
    ): List<DeckQuestion>? {
        deckQuestionsCalls++
        val pools = seamPools
            ?: return super.deckQuestions(profile, deckId)
        return pools[deckId]
    }
    var courseFixture: Course? = null
    var examFixture: Exam? = null
    var savedExam: Exam? = null
    var saveExamSucceeds: Boolean = true

    override suspend fun exams(profile: AppProfile): List<Exam> =
        listOfNotNull(examFixture)

    override suspend fun exam(
        profile: AppProfile,
        examId: String,
    ): Exam? = examFixture?.takeIf { it.id == examId }

    override suspend fun saveExam(
        profile: AppProfile,
        exam: Exam,
    ): Boolean {
        savedExam = exam
        return saveExamSucceeds
    }
    var moduleFixture: StudyModule? = null

    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        flowOf(LibraryState(profile, profile == AppProfile.DEMO))

    override suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String?) = Unit
    override suspend fun deck(profile: AppProfile, deckId: String): Deck? =
        deckFixtures[deckId]
    override fun observeDeck(profile: AppProfile, deckId: String): Flow<Deck?> =
        flowOf(null)
    override suspend fun reviewQueue(
        profile: AppProfile, nowMs: Long, newCap: Int,
    ): List<ReviewItem> = emptyList()
    override suspend fun search(
        profile: AppProfile, query: String,
    ): List<SearchResult> = emptyList()

    override suspend fun previewImport(
        profile: AppProfile, fileName: String, text: String,
    ): ImportPreview {
        previewedFileName = fileName
        previewedJson = text
        return ImportPreview(
            id = "preview-1",
            kind = ImportSourceKind.DECK_JSON,
            title = fileName,
            report = previewReport,
        )
    }

    override suspend fun confirmImport(previewId: String): ImportOutcome {
        confirmedPreviewId = previewId
        return confirmOutcome
    }

    override suspend fun confirmImportReplacing(
        previewId: String, replaceDeckId: String,
    ): ImportOutcome {
        confirmedPreviewId = previewId
        replacedDeckId = replaceDeckId
        return confirmOutcome
    }

    override suspend fun updateDeck(
        profile: AppProfile,
        deckId: String,
        update: DeckContentUpdate,
    ): DeckUpdateResult {
        updatedProfile = profile
        updatedDeckId = deckId
        deckUpdate = update
        return updateResult
    }

    override suspend fun replacePreservedExamQuestions(
        profile: AppProfile,
        container: String,
        containerId: String,
        rawQuestions: List<String>,
    ): Boolean {
        replacedExamRaw = rawQuestions
        replacedPools += Triple(container, containerId, rawQuestions)
        return replaceSucceeds
    }

    override suspend fun preservedExamQuestions(
        profile: AppProfile,
        container: String?,
        containerId: String?,
    ): List<PreservedExamQuestion> = preserved.filter {
        (container == null || it.container == container) &&
            (containerId == null || it.containerId == containerId)
    }

    override suspend fun course(
        profile: AppProfile,
        courseId: CourseId,
    ): Course? = courseFixture?.takeIf { it.id == courseId }

    override suspend fun studyModule(
        profile: AppProfile,
        moduleId: ModuleId,
    ): StudyModule? = moduleFixture?.takeIf { it.id == moduleId }

    override suspend fun cancelImport(previewId: String) {
        cancelledPreviewId = previewId
    }

    override suspend fun exportBackup(profile: AppProfile): ExportPayload? = null
    override suspend fun exportDeck(
        profile: AppProfile, deckId: String,
    ): ExportPayload? = null

    override suspend fun commitAnswer(
        profile: AppProfile, deckId: String, answer: CommittedAnswer,
        updatedSrs: SrsCard?, nowMs: Long, todayKey: String,
        yesterdayKey: String,
    ): Progress = Progress()

    override suspend fun finishSession(
        profile: AppProfile, sessionId: String, mode: SessionMode,
        deckId: String?, summary: SessionSummary,
        startedAtMs: Long, endedAtMs: Long,
    ) = Unit

    override suspend fun setBookmarked(
        profile: AppProfile, deckId: String,
        questionId: QuestionId, bookmarked: Boolean,
    ) = Unit

    override suspend fun setSuspended(
        profile: AppProfile, deckId: String,
        questionId: QuestionId, suspended: Boolean,
    ) = Unit
}

class GatewayTest {

    private fun validDeck(existingId: String? = null) = DeckDraft(
        existingDeckId = existingId,
        title = "Math",
        questions = listOf(
            QuestionDraft(
                type = "multiple-choice",
                question = "2+2?",
                answer = "4",
                options = listOf("3", "4"),
                tutorWhyCorrect = "Two plus two.",
                tutorWhyWrong = listOf(WhyWrongDraft("3", "Too small.")),
            ),
        ),
    )

    @Test
    fun newDeckSavesThroughPreviewAndConfirm() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val result = gateway.saveDeck(AppProfile.LOCAL, validDeck())
        assertTrue(result is SaveResult.Saved)
        assertEquals("deck-math.json", repo.previewedFileName)
        assertTrue(repo.previewedJson!!.contains("\"title\""))
        assertEquals("preview-1", repo.confirmedPreviewId)
        assertNull(repo.replacedDeckId)
    }

    @Test
    fun deckEditUsesLosslessUpdateDeckNotImport() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val draft = validDeck("deck-123").copy(
            color = "#123456",
            labelIds = listOf("label-1"),
            linkedModuleIds = listOf("module-1"),
            favorite = true,
        )
        val result = gateway.saveDeck(AppProfile.LOCAL, draft)
        assertTrue(result is SaveResult.UpdatedDeck)
        assertTrue(result.isSavedSuccess)
        // The edit path never round-trips through authored JSON import.
        assertNull(repo.previewedJson)
        assertNull(repo.replacedDeckId)
        assertEquals(AppProfile.LOCAL, repo.updatedProfile)
        assertEquals("deck-123", repo.updatedDeckId)
        val update = repo.deckUpdate!!
        assertEquals("Math", update.title)
        assertEquals(1, update.questions.size)
        assertEquals("4", update.questions[0].answer)
        assertEquals("Two plus two.", update.questions[0].tutor?.whyCorrect)
    }

    @Test
    fun deckEditFailuresAreNotReportedAsSaved() = runBlocking {
        for (failure in listOf(
            DeckUpdateResult.NotFound,
            DeckUpdateResult.DemoReadOnly,
            DeckUpdateResult.Invalid(listOf("bad")),
            DeckUpdateResult.Failed(listOf("boom")),
        )) {
            val repo = FakeRepository(updateResult = failure)
            val gateway = RepositoryCreateGateway(repo)
            val result = gateway.saveDeck(
                AppProfile.LOCAL, validDeck("deck-123"),
            )
            assertTrue(
                "$failure must fail honestly",
                result is SaveResult.Failed,
            )
            // Gateway-owned reasons are typed codes the UI
            // localises; repository problems pass through verbatim.
            val failed = result as SaveResult.Failed
            when (failure) {
                DeckUpdateResult.NotFound -> assertEquals(
                    SaveFailure.DECK_NOT_FOUND, failed.failure,
                )
                DeckUpdateResult.DemoReadOnly -> assertEquals(
                    SaveFailure.DEMO_CANNOT_SAVE, failed.failure,
                )
                is DeckUpdateResult.Invalid ->
                    assertEquals(listOf("bad"), failed.problems)
                is DeckUpdateResult.Failed ->
                    assertEquals(listOf("boom"), failed.problems)
                is DeckUpdateResult.Updated ->
                    throw AssertionError("not a failure fixture")
            }
            assertFalse(result.isSavedSuccess)
            assertNull(repo.previewedJson)
        }
    }

    @Test
    fun demoDeckEditNeverReachesRepository() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val result = gateway.saveDeck(
            AppProfile.DEMO, validDeck("deck-123"),
        )
        assertTrue(result is SaveResult.Failed)
        assertNull(repo.updatedDeckId)
        assertNull(repo.previewedJson)
    }

    @Test
    fun invalidDraftNeverReachesImport() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val result = gateway.saveDeck(
            AppProfile.LOCAL,
            DeckDraft(title = "", questions = emptyList()),
        )
        assertTrue(result is SaveResult.InvalidDraft)
        assertNull(repo.previewedJson)
    }

    @Test
    fun invalidImportCancelsPreviewAndReports() = runBlocking {
        val repo = FakeRepository(
            previewReport = ValidationReport(
                errors = listOf(
                    io.github.frxdwashere.knowly.core.contracts.ValidationError(
                        "UNKNOWN_FIELD", "$.bogus", "Unknown field 'bogus'.",
                    ),
                ),
            ),
        )
        val gateway = RepositoryCreateGateway(repo)
        val result = gateway.saveDeck(AppProfile.LOCAL, validDeck())
        assertTrue(result is SaveResult.InvalidImport)
        assertEquals("preview-1", repo.cancelledPreviewId)
        assertNull(repo.confirmedPreviewId)
    }

    @Test
    fun demoCannotSave() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val result = gateway.saveDeck(AppProfile.DEMO, validDeck())
        assertTrue(result is SaveResult.Failed)
        assertEquals(
            SaveFailure.DEMO_CANNOT_SAVE,
            (result as SaveResult.Failed).failure,
        )
        assertTrue(result.problems.isEmpty())
        assertNull(repo.previewedJson)
    }

    @Test
    fun moduleSaveCarriesStableId() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val module = ModuleDraft(
            title = "Bio",
            blocks = listOf(
                BlockDraft(type = "markdown", markdown = "Hello."),
            ),
        )
        val result = gateway.saveModule(AppProfile.LOCAL, module, nowMs = 5L)
        assertTrue(result is SaveResult.Saved)
        assertTrue(repo.previewedJson!!.contains(module.id))
        assertFalse(repo.previewedJson!!.contains("null"))
    }
    private fun preserved(
        container: String,
        containerId: String,
        id: String,
    ) = PreservedExamQuestion(
        container = container,
        containerId = containerId,
        // A real preserved question always carries its numeric
        // payload: parsePreservedExamQuestions drops anything the
        // strict exam parser refuses, and computation requires
        // numeric {value}. Keep the fixture in that shape or the
        // payload validation on save rightly refuses it.
        question = ExamQuestion(
            id = id,
            type = ExamQuestionType.COMPUTATION,
            question = "6 * 8?",
            answer = "48",
            numeric = NumericAnswer(value = 48.0),
        ),
        rawJson = "{\"id\":\"$id\",\"type\":\"computation\"," +
            "\"question\":\"6 * 8?\",\"answer\":\"48\"," +
            "\"numeric\":{\"value\":48}}",
    )

    @Test
    fun masteredDeckCountIncludesPreservedPool() = runBlocking {
        fun native(id: String) = Question(
            id = QuestionId(id),
            type = QuestionType.MULTIPLE_CHOICE,
            question = "Q $id?", answer = "A",
            options = listOf("A", "B"),
        )
        fun deck(
            id: String,
            questions: List<Question>,
            mastered: Set<String>,
        ) = Deck(
            id = DeckId(id), title = id, questions = questions,
            masteredIds = mastered.map { QuestionId(it) }.toSet(),
        )
        val repo = FakeRepository()
        // mixed: native mastered, exam-grade not -> not mastered.
        // examOnly: no native questions, pool mastered -> mastered.
        // full: native + pool all mastered -> mastered.
        // empty: no questions at all -> never mastered.
        repo.deckFixtures = mapOf(
            "mixed" to deck("mixed", listOf(native("a")), setOf("a")),
            "examOnly" to deck("examOnly", emptyList(), setOf("eq-1")),
            "full" to deck(
                "full", listOf(native("b")), setOf("b", "eq-2"),
            ),
            "empty" to deck("empty", emptyList(), emptySet()),
        )
        repo.preserved = listOf(
            preserved("deck", "mixed", "eq-0"),
            preserved("deck", "examOnly", "eq-1"),
            preserved("deck", "full", "eq-2"),
            // Other containers never gate a deck.
            preserved("module", "mixed", "eq-9"),
        )
        val library = LibraryState(
            profile = AppProfile.LOCAL, isDemo = false,
            decks = listOf(
                DeckSummary(DeckId("mixed"), "mixed", cardCount = 2, dueCount = 0),
                DeckSummary(DeckId("examOnly"), "examOnly", cardCount = 1, dueCount = 0),
                DeckSummary(DeckId("full"), "full", cardCount = 2, dueCount = 0),
                DeckSummary(DeckId("empty"), "empty", cardCount = 0, dueCount = 0),
            ),
        )
        val gateway = RepositoryCreateGateway(repo)
        assertEquals(
            2,
            gateway.masteredDeckCount(AppProfile.LOCAL, library),
        )
        // One batch deckPools() read joins every deck; no
        // per-deck seam fan-out.
        assertEquals(1, repo.deckPoolsCalls)
        assertEquals(0, repo.deckQuestionsCalls)
    }

    @Test
    fun forgeDeckSourceReadsPoolThroughSeam() = runBlocking {
        fun native(id: String, text: String) = Question(
            id = QuestionId(id),
            type = QuestionType.MULTIPLE_CHOICE,
            question = text, answer = "A",
            options = listOf("A", "B"),
        )
        val repo = FakeRepository()
        // deck() supplies metadata; its question list is stale
        // on purpose — the seam pool is the source of truth.
        repo.deckFixtures = mapOf(
            "deck-1" to Deck(
                id = DeckId("deck-1"), title = "Math",
                questions = listOf(native("stale", "Stale?")),
            ),
        )
        repo.seamPools = mapOf(
            "deck-1" to listOf(
                DeckQuestion.ofNative(native("q1", "2 + 2?")),
                DeckQuestion(
                    preserved = preserved("deck", "deck-1", "eq-1")
                        .question,
                ),
            ),
        )
        val gateway = RepositoryCreateGateway(repo)
        val material = gateway.loadForgeSource(
            AppProfile.LOCAL,
            ForgeSourceOption(ForgeSourceKind.DECK, "deck-1", "Math"),
        )!!
        assertEquals(1, repo.deckPoolCalls)
        assertTrue(material.text.contains("Deck: Math"))
        // Native block first, then the exam block, one numbering
        // — the pre-seam rendering, fed from the seam pool.
        assertTrue(material.text.contains("1. [multiple-choice] 2 + 2?"))
        assertTrue(material.text.contains("2. [computation] 6 * 8?"))
        assertFalse(material.text.contains("Stale?"))
    }

    @Test
    fun forgeDeckSourceNullWhenSeamPoolGone() = runBlocking {
        val repo = FakeRepository()
        repo.deckFixtures = mapOf(
            "deck-1" to Deck(id = DeckId("deck-1"), title = "Math"),
        )
        // Deck metadata read succeeds, seam says the deck is
        // gone: no source, never an empty-deck prompt.
        repo.seamPools = emptyMap()
        val gateway = RepositoryCreateGateway(repo)
        assertNull(
            gateway.loadForgeSource(
                AppProfile.LOCAL,
                ForgeSourceOption(
                    ForgeSourceKind.DECK, "deck-1", "Math",
                ),
            ),
        )
    }

    @Test
    fun loadDeckDraftKeepsVerbatimRawJsonThroughWiderSeam() = runBlocking {
        val repo = FakeRepository()
        repo.deckFixtures = mapOf(
            "deck-1" to Deck(id = DeckId("deck-1"), title = "Math"),
        )
        repo.preserved = listOf(
            preserved("deck", "deck-1", "eq-1").copy(
                rawJson = "{\"id\":\"eq-1\"," +
                    "\"type\":\"computation\"," +
                    "\"question\":\"6 * 8?\",\"answer\":\"48\"," +
                    "\"numeric\":{\"value\":48}," +
                    "\"futureField\":{\"keep\":true}}",
                position = 3,
            ),
        )
        val gateway = RepositoryCreateGateway(repo)
        val draft = gateway.loadDeckDraft(AppProfile.LOCAL, "deck-1")!!
        assertTrue(draft.examQuestionsLoaded)
        // The verbatim blob rides into the draft so unknown
        // fields survive the next save's overlay; the wider
        // deckPool() seam carries it beside the pool.
        assertTrue(
            draft.examQuestions.single().rawJson
                .contains("\"futureField\""),
        )
        assertEquals(1, repo.deckPoolCalls)
        assertEquals(0, repo.deckQuestionsCalls)
    }

    @Test
    fun moduleSaveReplacesExamCheckpointPool() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        val module = ModuleDraft(
            id = "module-1",
            title = "Bio",
            blocks = listOf(
                BlockDraft(type = "checkpoint", questionId = "eq-1"),
            ),
            examQuestions = listOf(
                ExamQuestionDraft(
                    id = "eq-1", type = "computation",
                    question = "6 * 8?", answer = "48",
                ),
            ),
            examQuestionsLoaded = true,
        )
        val result = gateway.saveModule(AppProfile.LOCAL, module, 5L)
        assertTrue(result is SaveResult.Saved)
        assertEquals(1, repo.replacedPools.size)
        assertEquals("module", repo.replacedPools[0].first)
        assertEquals("module-1", repo.replacedPools[0].second)
        assertTrue(repo.replacedPools[0].third[0].contains("eq-1"))
    }

    @Test
    fun recoveredModuleDraftNeverClearsUnseenPool() = runBlocking {
        val repo = FakeRepository()
        val gateway = RepositoryCreateGateway(repo)
        // Pre-pool recovered draft: examQuestionsLoaded=false, empty.
        val module = ModuleDraft(
            id = "module-1", title = "Bio",
            blocks = listOf(
                BlockDraft(type = "markdown", markdown = "Hi."),
            ),
        )
        val result = gateway.saveModule(AppProfile.LOCAL, module, 5L)
        assertTrue(result is SaveResult.Saved)
        assertTrue(repo.replacedPools.isEmpty())
    }

    @Test
    fun moduleExamReplaceFailureIsHonest() = runBlocking {
        val repo = FakeRepository().apply { replaceSucceeds = false }
        val gateway = RepositoryCreateGateway(repo)
        val module = ModuleDraft(
            id = "module-1", title = "Bio",
            blocks = listOf(
                BlockDraft(type = "markdown", markdown = "Hi."),
            ),
            examQuestions = listOf(
                ExamQuestionDraft(
                    id = "eq-1", type = "computation",
                    question = "6 * 8?", answer = "48",
                ),
            ),
            examQuestionsLoaded = true,
        )
        val result = gateway.saveModule(AppProfile.LOCAL, module, 5L)
        assertTrue(result is SaveResult.Failed)
        assertFalse(result.isSavedSuccess)
    }

    @Test
    fun courseLoadAndSaveExamPoolsWithStaleCleanup() = runBlocking {
        val repo = FakeRepository()
        repo.courseFixture = Course(
            id = CourseId("course-1"),
            title = "Science",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("cm-1"),
                    title = "Unit 1",
                    lessons = listOf(
                        Lesson(id = LessonId("lesson-1"), title = "Cells"),
                        Lesson(id = LessonId("lesson-2"), title = "Gone"),
                    ),
                    quiz = Assessment(
                        id = AssessmentId("quiz-1"), title = "Quiz",
                    ),
                ),
            ),
            finalExam = Assessment(
                id = AssessmentId("final-1"), title = "Final",
            ),
        )
        repo.preserved = listOf(
            preserved("lesson", "lesson-1", "eq-l"),
            preserved("lesson", "lesson-2", "eq-gone"),
            preserved("assessment", "quiz-1", "eq-q"),
            preserved("assessment", "final-1", "eq-f"),
            preserved("deck", "deck-9", "eq-other"),
        )
        val gateway = RepositoryCreateGateway(repo)
        val draft = gateway.loadCourseDraft(AppProfile.LOCAL, "course-1")!!
        val lesson = draft.modules[0].lessons[0]
        assertEquals(listOf("eq-l"), lesson.examQuestions.map { it.id })
        assertTrue(lesson.examQuestionsLoaded)
        assertEquals(
            listOf("eq-q"),
            draft.modules[0].quiz!!.examQuestions.map { it.id },
        )
        assertEquals(
            listOf("eq-f"),
            draft.finalExam!!.examQuestions.map { it.id },
        )
        // Remove lesson-2 and the final exam, then save: their
        // pools are cleared; live pools are replaced; the deck
        // pool is never touched.
        val edited = draft.copy(
            modules = draft.modules.map { module ->
                module.copy(
                    lessons = module.lessons
                        .filter { it.id == "lesson-1" }
                        .map { lesson ->
                            lesson.copy(
                                blocks = listOf(
                                    BlockDraft(
                                        type = "markdown",
                                        markdown = "Cells.",
                                    ),
                                ),
                            )
                        },
                )
            },
            finalExam = null,
        )
        val result = gateway.saveCourse(AppProfile.LOCAL, edited, 5L)
        assertTrue("saveCourse result: $result", result is SaveResult.Saved)
        val byContainer = repo.replacedPools.associate {
            (it.first to it.second) to it.third
        }
        assertEquals(1, byContainer["lesson" to "lesson-1"]!!.size)
        assertEquals(0, byContainer["lesson" to "lesson-2"]!!.size)
        assertEquals(1, byContainer["assessment" to "quiz-1"]!!.size)
        assertEquals(0, byContainer["assessment" to "final-1"]!!.size)
        assertFalse(byContainer.keys.any { it.first == "deck" })
    }

    @Test
    fun courseSaveAuthorsNewAssessmentExamQuestionsLosslessly() =
        runBlocking {
            val repo = FakeRepository()
            repo.courseFixture = Course(
                id = CourseId("course-1"),
                title = "Science",
                modules = listOf(
                    CourseModule(
                        id = CourseModuleId("cm-1"),
                        title = "Unit 1",
                        lessons = listOf(
                            Lesson(
                                id = LessonId("lesson-1"),
                                title = "Cells",
                                // A stored lesson carries content:
                                // an empty block list seeds a blank
                                // markdown block in the draft, which
                                // validation refuses on save
                                // (BLOCK_MARKDOWN_BLANK), so the
                                // course would never reach the pools.
                                blocks = listOf(
                                    ContentBlock(
                                        id = BlockId("block-1"),
                                        type = BlockType.MARKDOWN,
                                        markdown = "Cells.",
                                    ),
                                ),
                            ),
                        ),
                        quiz = Assessment(
                            id = AssessmentId("quiz-1"),
                            title = "Quiz",
                        ),
                    ),
                ),
                finalExam = Assessment(
                    id = AssessmentId("final-1"),
                    title = "Final",
                ),
            )
            // One preserved quiz question carrying an unknown
            // future field; the final exam pool starts empty.
            repo.preserved = listOf(
                preserved("assessment", "quiz-1", "eq-q").copy(
                    rawJson = "{\"id\":\"eq-q\"," +
                        "\"type\":\"computation\"," +
                        "\"question\":\"6 * 8?\"," +
                        "\"answer\":\"48\"," +
                        "\"numeric\":{\"value\":48}," +
                        "\"futureField\":{\"keep\":true}}",
                ),
            )
            val gateway = RepositoryCreateGateway(repo)
            val draft = gateway.loadCourseDraft(
                AppProfile.LOCAL, "course-1",
            )!!
            val quiz = draft.modules[0].quiz!!
            assertTrue(quiz.examQuestionsLoaded)
            assertTrue(draft.finalExam!!.examQuestionsLoaded)
            // Author one new question into each assessment pool,
            // exactly as the editor's add button seeds it.
            val newQuizQuestion = ExamQuestionDraft(
                id = "eq-new", payloadLoaded = true,
            ).seededExamPayload("odd-one-out").copy(
                question = "Which is the odd one out?",
                options = listOf("Apple", "Banana", "Rock", "Mango"),
                answer = "Rock",
                points = "2.5",
            )
            val newFinalQuestion = ExamQuestionDraft(
                id = "eq-final-new", payloadLoaded = true,
            ).seededExamPayload("computation").copy(
                question = "7 * 6?",
                answer = "42",
                numericValue = "42",
            )
            val edited = draft.copy(
                modules = draft.modules.map { module ->
                    module.copy(
                        quiz = quiz.copy(
                            examQuestions =
                                quiz.examQuestions + newQuizQuestion,
                        ),
                    )
                },
                finalExam = draft.finalExam!!.copy(
                    examQuestions = listOf(newFinalQuestion),
                ),
            )
            val result = gateway.saveCourse(
                AppProfile.LOCAL, edited, 5L,
            )
            assertTrue(
                "saveCourse result: $result",
                result is SaveResult.Saved,
            )
            val byContainer = repo.replacedPools.associate {
                (it.first to it.second) to it.third
            }
            val quizPool = byContainer["assessment" to "quiz-1"]!!
            assertEquals(2, quizPool.size)
            // The preserved question keeps its unknown field;
            // the authored one carries type/answer/marks.
            assertTrue(
                "preserved quiz question: ${quizPool[0]}",
                quizPool[0].contains("\"futureField\""),
            )
            assertTrue(
                "authored quiz question: ${quizPool[1]}",
                quizPool[1].contains("\"id\":\"eq-new\""),
            )
            assertTrue(
                "authored quiz question: ${quizPool[1]}",
                quizPool[1].contains("\"type\":\"odd-one-out\""),
            )
            assertTrue(
                "authored quiz question: ${quizPool[1]}",
                quizPool[1].contains("\"points\":2.5"),
            )
            assertFalse(
                "authored quiz question: ${quizPool[1]}",
                quizPool[1].contains("null"),
            )
            val finalPool =
                byContainer["assessment" to "final-1"]!!
            assertEquals(1, finalPool.size)
            assertTrue(
                "authored final question: ${finalPool[0]}",
                finalPool[0].contains("\"id\":\"eq-final-new\""),
            )
            assertTrue(
                "authored final question: ${finalPool[0]}",
                finalPool[0].contains("\"numeric\""),
            )
        }

    @Test
    fun moduleLoadCarriesExamCheckpointPool() = runBlocking {
        val repo = FakeRepository()
        repo.moduleFixture = StudyModule(
            id = ModuleId("module-1"), title = "Bio",
        )
        repo.preserved = listOf(preserved("module", "module-1", "eq-1"))
        val gateway = RepositoryCreateGateway(repo)
        val draft = gateway.loadModuleDraft(AppProfile.LOCAL, "module-1")!!
        assertEquals(listOf("eq-1"), draft.examQuestions.map { it.id })
        assertTrue(draft.examQuestionsLoaded)
    }

    @Test
    fun examPaperLoadSaveRoundTripsThroughGateway() = runBlocking {
        val repo = FakeRepository()
        repo.examFixture = Exam(
            id = "exam-1",
            title = "Midterm",
            instructions = "Answer all.",
            sections = listOf(
                ExamSection(
                    id = "s1",
                    title = "Section A",
                    instructions = "Pick one.",
                    questions = listOf(
                        ExamQuestion(
                            id = "q1",
                            type = ExamQuestionType.MULTIPLE_CHOICE,
                            question = "2 + 2?",
                            answer = "4",
                            options = listOf("3", "4"),
                            points = 2.5,
                        ),
                    ),
                ),
            ),
        )
        val gateway = RepositoryCreateGateway(repo)
        assertEquals(
            listOf("exam-1"),
            gateway.exams(AppProfile.LOCAL).map { it.id },
        )
        val draft = gateway.loadExamDraft(AppProfile.LOCAL, "exam-1")!!
        assertEquals("Answer all.", draft.instructions)
        assertEquals(
            "Pick one.", draft.sections.single().instructions,
        )
        val edited = draft.copy(
            instructions = "Answer all questions.",
            sections = draft.sections.map { section ->
                section.copy(
                    questions = section.questions.map {
                        it.copy(points = "5")
                    },
                )
            },
        )
        val result = gateway.saveExam(AppProfile.LOCAL, edited, 99L)
        assertTrue(result is SaveResult.SavedExam)
        assertEquals("exam-1", repo.savedExam?.id)
        assertEquals(
            "Answer all questions.", repo.savedExam?.instructions,
        )
        assertEquals(5.0, repo.savedExam!!.totalPoints, 0.0)
        assertEquals(99L, repo.savedExam?.updatedAt)

        // Invalid paper never reaches the repository.
        repo.savedExam = null
        val invalid = gateway.saveExam(
            AppProfile.LOCAL, edited.copy(title = " "), 100L,
        )
        assertTrue(invalid is SaveResult.InvalidDraft)
        assertNull(repo.savedExam)

        // Demo cannot save a paper.
        val demo = gateway.saveExam(AppProfile.DEMO, edited, 101L)
        assertTrue(demo is SaveResult.Failed)
        assertEquals(
            SaveFailure.DEMO_CANNOT_SAVE,
            (demo as SaveResult.Failed).failure,
        )
        assertNull(repo.savedExam)
    }
}
