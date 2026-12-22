package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.contracts.ValidationReport
import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.DeckContentUpdate
import io.github.frxdwashere.knowly.data.library.DeckUpdateResult
import io.github.frxdwashere.knowly.data.library.ExportPayload
import io.github.frxdwashere.knowly.data.library.ImportOutcome
import io.github.frxdwashere.knowly.data.library.ImportPreview
import io.github.frxdwashere.knowly.data.library.ImportSourceKind
import io.github.frxdwashere.knowly.data.library.KnowlyRepository
import io.github.frxdwashere.knowly.data.library.LibraryState
import io.github.frxdwashere.knowly.data.library.ReviewItem
import io.github.frxdwashere.knowly.data.library.SearchResult
import java.io.File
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

    override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
        flowOf(LibraryState(profile, profile == AppProfile.DEMO))

    override suspend fun ensureProfile(profile: AppProfile, demoSeedJson: String?) = Unit
    override suspend fun deck(profile: AppProfile, deckId: String): Deck? = null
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
        return true
    }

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
}
