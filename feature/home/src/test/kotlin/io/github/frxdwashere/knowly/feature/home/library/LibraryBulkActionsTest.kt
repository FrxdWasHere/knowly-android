package io.github.frxdwashere.knowly.feature.home.library

import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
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
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryBulkActionsTest {

    private fun question(id: String) = Question(
        id = QuestionId(id),
        type = QuestionType.FLASHCARD,
        question = "Q $id",
        answer = "A $id",
    )

    private fun deck(id: String, tags: List<String> = emptyList()) = Deck(
        id = DeckId(id),
        title = "Deck $id",
        subject = "Science",
        tags = tags,
        questions = listOf(question("$id-q1")),
    )

    /**
     * In-memory repository double: only the APIs bulk actions use are
     * real; everything else is an inert stub.
     */
    private class FakeRepository(
        decks: List<Deck>,
    ) : KnowlyRepository {
        val decksById = decks.associateBy { it.id.value }.toMutableMap()
        val favoriteCalls = mutableListOf<Pair<String, Boolean>>()
        val updates = mutableListOf<Pair<String, DeckContentUpdate>>()
        val importedJson = mutableListOf<String>()
        val cancelledPreviews = mutableListOf<String>()
        var failFavoriteFor: Set<String> = emptySet()
        var exportNullFor: Set<String> = emptySet()
        var previewValid: Boolean = true
        private var previewCounter = 0
        private val pendingPreviews = mutableMapOf<String, String>()

        override fun observeLibrary(profile: AppProfile): Flow<LibraryState> =
            flowOf(LibraryState(profile = profile, isDemo = false))

        override suspend fun ensureProfile(
            profile: AppProfile,
            demoSeedJson: String?,
        ) = Unit

        override suspend fun deck(profile: AppProfile, deckId: String): Deck? =
            decksById[deckId]

        override fun observeDeck(
            profile: AppProfile,
            deckId: String,
        ): Flow<Deck?> = flowOf(decksById[deckId])

        override suspend fun reviewQueue(
            profile: AppProfile,
            nowMs: Long,
            newCap: Int,
        ): List<ReviewItem> = emptyList()

        override suspend fun search(
            profile: AppProfile,
            query: String,
        ): List<SearchResult> = emptyList()

        override suspend fun previewImport(
            profile: AppProfile,
            fileName: String,
            text: String,
        ): ImportPreview {
            val id = "preview-${++previewCounter}"
            pendingPreviews[id] = text
            return ImportPreview(
                id = id,
                kind = if (previewValid) {
                    ImportSourceKind.DECK_JSON
                } else {
                    ImportSourceKind.UNKNOWN
                },
                title = fileName,
                deckCount = 1,
            )
        }

        override suspend fun confirmImport(previewId: String): ImportOutcome {
            val text = pendingPreviews.remove(previewId)
                ?: return ImportOutcome(success = false)
            importedJson += text
            return ImportOutcome(success = true, addedDecks = 1)
        }

        override suspend fun cancelImport(previewId: String) {
            pendingPreviews.remove(previewId)
            cancelledPreviews += previewId
        }

        override suspend fun exportBackup(
            profile: AppProfile,
        ): ExportPayload? = null

        override suspend fun exportDeck(
            profile: AppProfile,
            deckId: String,
        ): ExportPayload? {
            val deck = decksById[deckId] ?: return null
            if (deckId in exportNullFor || deck.questions.isEmpty()) return null
            return ExportPayload(
                fileName = "${deck.title.lowercase().replace(' ', '-')}.json",
                jsonText = """{"title":"${deck.title}","subject":"Science",""" +
                    """"questions":[{"id":"q1"}]}""",
                deckCount = 1,
                questionCount = deck.questions.size,
            )
        }

        override suspend fun commitAnswer(
            profile: AppProfile,
            deckId: String,
            answer: CommittedAnswer,
            updatedSrs: SrsCard?,
            nowMs: Long,
            todayKey: String,
            yesterdayKey: String,
        ): Progress = Progress()

        override suspend fun finishSession(
            profile: AppProfile,
            sessionId: String,
            mode: SessionMode,
            deckId: String?,
            summary: SessionSummary,
            startedAtMs: Long,
            endedAtMs: Long,
        ) = Unit

        override suspend fun setBookmarked(
            profile: AppProfile,
            deckId: String,
            questionId: QuestionId,
            bookmarked: Boolean,
        ) = Unit

        override suspend fun setSuspended(
            profile: AppProfile,
            deckId: String,
            questionId: QuestionId,
            suspended: Boolean,
        ) = Unit

        override suspend fun setDeckFavorite(
            profile: AppProfile,
            deckId: String,
            favorite: Boolean,
        ): Boolean {
            favoriteCalls += deckId to favorite
            return deckId in decksById && deckId !in failFavoriteFor
        }

        override suspend fun updateDeck(
            profile: AppProfile,
            deckId: String,
            update: DeckContentUpdate,
        ): DeckUpdateResult {
            val existing = decksById[deckId]
                ?: return DeckUpdateResult.NotFound
            updates += deckId to update
            val updated = existing.copy(
                title = update.title,
                subject = update.subject,
                description = update.description,
                tags = update.tags,
                questions = update.questions,
            )
            decksById[deckId] = updated
            return DeckUpdateResult.Updated(updated)
        }
    }

    @Test
    fun `bulk favourite reports per-deck failures and dedupes picks`() =
        runBlocking {
            val repository = FakeRepository(listOf(deck("a"), deck("b")))
            repository.failFavoriteFor = setOf("b")

            val result = bulkSetFavorite(
                repository,
                AppProfile.LOCAL,
                listOf("a", "b", "a", "missing"),
                favorite = true,
            )

            assertEquals(listOf("a"), result.succeeded)
            assertEquals(listOf("b", "missing"), result.failed)
            assertTrue(result.hasFailures)
            assertEquals(
                listOf("a" to true, "b" to true, "missing" to true),
                repository.favoriteCalls,
            )
        }

    @Test
    fun `bulk tag adds via updateDeck preserving content and skips tagged`() =
        runBlocking {
            val repository = FakeRepository(
                listOf(
                    deck("a", tags = listOf("biology")),
                    deck("b", tags = listOf("Exam")),
                ),
            )

            val result = bulkAddTag(
                repository,
                AppProfile.LOCAL,
                listOf("a", "b", "missing"),
                " exam ",
            )

            assertEquals(listOf("a"), result.succeeded)
            assertEquals(listOf("b"), result.skipped)
            assertEquals(listOf("missing"), result.failed)
            // Only deck a was rewritten, with its own content plus the tag.
            assertEquals(1, repository.updates.size)
            val (deckId, update) = repository.updates.single()
            assertEquals("a", deckId)
            assertEquals("Deck a", update.title)
            assertEquals(listOf("biology", "exam"), update.tags)
            assertEquals(
                listOf(QuestionId("a-q1")),
                update.questions.map { it.id },
            )
        }

    @Test
    fun `bulk tag refuses an unusable tag without touching decks`() =
        runBlocking {
            val repository = FakeRepository(listOf(deck("a")))

            val result = bulkAddTag(
                repository,
                AppProfile.LOCAL,
                listOf("a"),
                "one, two",
            )

            assertEquals(listOf("a"), result.failed)
            assertTrue(repository.updates.isEmpty())
        }

    @Test
    fun `bulk duplicate retitles through the import pipeline`() = runBlocking {
        val repository = FakeRepository(listOf(deck("a"), deck("empty")))
        repository.decksById["empty"] =
            deck("empty").copy(questions = emptyList())

        val result = bulkDuplicate(
            repository,
            AppProfile.LOCAL,
            listOf("a", "empty"),
            copySuffix = " copy",
        )

        assertEquals(listOf("a"), result.succeeded)
        // A deck with no cards has no strict export, so it cannot copy.
        assertEquals(listOf("empty"), result.failed)
        assertEquals(1, repository.importedJson.size)
        assertTrue(
            repository.importedJson.single()
                .contains(""""title":"Deck a copy""""),
        )
    }

    @Test
    fun `bulk duplicate cancels an unconfirmable preview`() = runBlocking {
        val repository = FakeRepository(listOf(deck("a")))
        repository.previewValid = false

        val result = bulkDuplicate(
            repository,
            AppProfile.LOCAL,
            listOf("a"),
            copySuffix = " copy",
        )

        assertEquals(listOf("a"), result.failed)
        assertTrue(repository.importedJson.isEmpty())
        assertEquals(1, repository.cancelledPreviews.size)
    }

    @Test
    fun `retitleDeckJson rejects non-deck text`() {
        assertNull(retitleDeckJson("not json", " copy"))
        assertNull(retitleDeckJson("""{"questions":[]}""", " copy"))
        assertNull(retitleDeckJson("""{"title":"  "}""", " copy"))
        assertEquals(
            """{"title":"Bio copy","questions":[]}""",
            retitleDeckJson("""{"title":"Bio","questions":[]}""", " copy"),
        )
    }

    @Test
    fun `bulk export collects payloads and names failed decks`() = runBlocking {
        val repository = FakeRepository(listOf(deck("a"), deck("b")))
        repository.exportNullFor = setOf("b")

        val collected = collectBulkExport(
            repository,
            AppProfile.LOCAL,
            listOf("a", "b", "missing"),
        )

        assertEquals(1, collected.payloads.size)
        assertEquals(listOf("b", "missing"), collected.failedDeckIds)
        assertEquals("knowly-decks-3.zip", bulkExportFileName(3))
    }

    @Test
    fun `bulk export zip holds one json per deck with unique names`() {
        val payloads = listOf(
            ExportPayload("bio.json", """{"title":"Bio"}""", 1, 2),
            ExportPayload("bio.json", """{"title":"Bio again"}""", 1, 3),
            ExportPayload("chem.json", """{"title":"Chem"}""", 1, 1),
        )

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bulkExportZip(payloads))).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }

        assertEquals(
            mapOf(
                "bio.json" to """{"title":"Bio"}""",
                "bio-2.json" to """{"title":"Bio again"}""",
                "chem.json" to """{"title":"Chem"}""",
            ),
            entries,
        )
    }
}
