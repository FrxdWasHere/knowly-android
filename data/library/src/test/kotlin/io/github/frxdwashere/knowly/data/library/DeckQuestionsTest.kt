package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.domain.CommittedAnswer
import io.github.frxdwashere.knowly.core.domain.SessionMode
import io.github.frxdwashere.knowly.core.domain.SessionSummary
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.DeckWireRoute
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The `deckQuestions()` read seam (deck storage remainder P2):
 * one snapshot of native rows + preserved blob, assembled in
 * authored order. The Room transaction itself needs a device;
 * these pin the assembly every snapshot feeds and the interface
 * default's null-vs-empty contract test doubles inherit.
 */
class DeckQuestionsTest {

    private fun native(id: String) = Question(
        id = QuestionId(id),
        type = QuestionType.FLASHCARD,
        question = "Front $id",
        answer = "Back $id",
    )

    private fun preserved(
        id: String,
        container: String = "deck",
        containerId: String = "deck-a",
        position: Int? = null,
        type: ExamQuestionType = ExamQuestionType.ESSAY,
    ) = PreservedExamQuestion(
        container = container,
        containerId = containerId,
        question = ExamQuestion(id = id, type = type, question = "Q $id"),
        rawJson = "{\"id\":\"$id\",\"futureField\":true}",
        position = position,
    )

    @Test fun assemblyInterleavesOnlyThisDecksPreservedPool() {
        val pool = assembleDeckQuestions(
            native = listOf(native("n1"), native("n2")),
            preserved = listOf(
                preserved("e-mid", position = 1),
                // Other deck / other container never widen the pool.
                preserved("e-other-deck", containerId = "deck-b", position = 0),
                preserved(
                    "e-lesson",
                    container = "lesson",
                    position = 0,
                ),
                // Legacy unpositioned appends after the native pool.
                preserved("e-legacy"),
                // Native-typed preserved entries drop, never coerce.
                preserved(
                    "e-native-typed",
                    position = 0,
                    type = ExamQuestionType.MULTIPLE_CHOICE,
                ),
            ),
            deckId = "deck-a",
        )
        assertEquals(
            listOf("n1", "e-mid", "n2", "e-legacy"),
            pool.map { it.id },
        )
        assertEquals(
            listOf(
                DeckWireRoute.NATIVE,
                DeckWireRoute.PRESERVED_EXAM_GRADE,
                DeckWireRoute.NATIVE,
                DeckWireRoute.PRESERVED_EXAM_GRADE,
            ),
            pool.map { it.route },
        )
    }

    @Test fun assemblyOfEmptyHalvesIsEmpty() {
        assertTrue(
            assembleDeckQuestions(emptyList(), emptyList(), "deck-a")
                .isEmpty(),
        )
        // Preserved-only deck (all exam-grade) still pools.
        assertEquals(
            listOf("e1"),
            assembleDeckQuestions(
                emptyList(),
                listOf(preserved("e1", position = 0)),
                "deck-a",
            ).map { it.id },
        )
    }

    @Test fun defaultSeamIsNullForMissingDeckAndPoolsExisting() =
        runBlocking {
            val repo = FakeRepository(
                deck = Deck(
                    id = DeckId("deck-a"),
                    title = "A",
                    questions = listOf(native("n1")),
                ),
                preserved = listOf(preserved("e1", position = 0)),
            )
            assertNull(repo.deckQuestions(AppProfile.LOCAL, "deck-b"))
            assertEquals(
                listOf("e1", "n1"),
                repo.deckQuestions(AppProfile.LOCAL, "deck-a")
                    ?.map { it.id },
            )
            // Existing empty deck: empty list, not null.
            val empty = FakeRepository(
                deck = Deck(id = DeckId("deck-a"), title = "A"),
                preserved = emptyList(),
            )
            assertEquals(
                emptyList<String>(),
                empty.deckQuestions(AppProfile.LOCAL, "deck-a")
                    ?.map { it.id },
            )
        }

    @Test fun widerSeamCarriesDeckPoolAndRawPreserved() =
        runBlocking {
            val repo = FakeRepository(
                deck = Deck(
                    id = DeckId("deck-a"),
                    title = "A",
                    questions = listOf(native("n1")),
                    masteredIds = setOf(QuestionId("n1")),
                ),
                preserved = listOf(
                    preserved("e1", position = 0),
                    preserved("e-other", containerId = "deck-b"),
                ),
            )
            assertNull(repo.deckPool(AppProfile.LOCAL, "deck-b"))
            val pool = repo.deckPool(AppProfile.LOCAL, "deck-a")!!
            assertEquals("A", pool.deck.title)
            assertEquals(
                listOf("e1", "n1"), pool.questions.map { it.id },
            )
            // Raw preserved JSON rides the wider seam verbatim;
            // other decks' entries never widen it.
            assertEquals(listOf("e1"), pool.preserved.map {
                it.question.id
            })
            assertTrue(
                pool.preserved.single().rawJson
                    .contains("\"futureField\""),
            )
        }

    @Test fun batchSeamCollapsesDuplicatesAndOmitsMissing() =
        runBlocking {
            val repo = FakeRepository(
                deck = Deck(
                    id = DeckId("deck-a"),
                    title = "A",
                    questions = listOf(native("n1")),
                ),
                preserved = listOf(preserved("e1", position = 0)),
            )
            val pools = repo.deckPools(
                AppProfile.LOCAL,
                listOf("deck-a", "deck-missing", "deck-a"),
            )
            assertEquals(listOf("deck-a"), pools.keys.toList())
            assertEquals(
                listOf("e1", "n1"),
                pools.getValue("deck-a").questions.map { it.id },
            )
            assertTrue(
                repo.deckPools(AppProfile.LOCAL, emptyList())
                    .isEmpty(),
            )
        }

    /**
     * Shadow-read parity pin (deck storage P3 prep): however a
     * storage read hands over the preserved half — here a double
     * that ignores the container filter entirely, the widest
     * possible read — `deckQuestions()`, `deckPool()`, and
     * `deckPools()` must agree on the pool, and the snapshot's
     * `preserved` must be exactly that pool's preserved half:
     * this deck's exam-grade entries only, read order and
     * verbatim rawJson intact. A shadow-row implementation has
     * to pass this same shape before it can replace the blob.
     */
    @Test fun seamsAgreeAndPreservedIsExactlyThePoolsHalf() =
        runBlocking {
            val repo = FakeRepository(
                deck = Deck(
                    id = DeckId("deck-a"),
                    title = "A",
                    questions = listOf(native("n1"), native("n2")),
                    masteredIds = setOf(QuestionId("e-mid")),
                ),
                preserved = listOf(
                    preserved("e-mid", position = 1),
                    preserved("e-other-deck", containerId = "deck-b"),
                    preserved("e-lesson", container = "lesson"),
                    // Native-typed: the Room blob parse drops
                    // these; the snapshot must not resurrect one
                    // in `preserved` while `questions` drops it.
                    preserved(
                        "e-native-typed",
                        position = 0,
                        type = ExamQuestionType.MULTIPLE_CHOICE,
                    ),
                    preserved("e-legacy"),
                ),
                ignorePreservedFilter = true,
            )
            val expectedIds = listOf("n1", "e-mid", "n2", "e-legacy")
            assertEquals(
                expectedIds,
                repo.deckQuestions(AppProfile.LOCAL, "deck-a")
                    ?.map { it.id },
            )
            val pool = repo.deckPool(AppProfile.LOCAL, "deck-a")!!
            assertEquals(expectedIds, pool.questions.map { it.id })
            assertEquals(
                listOf("e-mid", "e-legacy"),
                pool.preserved.map { it.question.id },
            )
            assertEquals(
                pool.questions.mapNotNull { it.preserved?.id },
                pool.preserved.map { it.question.id },
            )
            assertTrue(
                pool.preserved.all {
                    it.rawJson.contains("\"futureField\"")
                },
            )
            val batch = repo.deckPools(
                AppProfile.LOCAL, listOf("deck-a"),
            ).getValue("deck-a")
            assertEquals(
                pool.questions.map { it.id },
                batch.questions.map { it.id },
            )
            assertEquals(
                pool.preserved.map { it.question.id },
                batch.preserved.map { it.question.id },
            )
            assertEquals(pool.deck, batch.deck)
        }

    /** Only the seam's two composed reads carry fixtures. */
    private class FakeRepository(
        private val deck: Deck?,
        private val preserved: List<PreservedExamQuestion>,
        private val ignorePreservedFilter: Boolean = false,
    ) : KnowlyRepository {
        override fun observeLibrary(
            profile: AppProfile,
        ): Flow<LibraryState> =
            flowOf(LibraryState(profile, profile == AppProfile.DEMO))

        override suspend fun ensureProfile(
            profile: AppProfile,
            demoSeedJson: String?,
        ) = Unit

        override suspend fun deck(
            profile: AppProfile,
            deckId: String,
        ): Deck? = deck?.takeIf { it.id.value == deckId }

        override fun observeDeck(
            profile: AppProfile,
            deckId: String,
        ): Flow<Deck?> = flowOf(null)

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
        ): ImportPreview = throw UnsupportedOperationException()

        override suspend fun confirmImport(
            previewId: String,
        ): ImportOutcome = throw UnsupportedOperationException()

        override suspend fun cancelImport(previewId: String) = Unit

        override suspend fun preservedExamQuestions(
            profile: AppProfile,
            container: String?,
            containerId: String?,
        ): List<PreservedExamQuestion> =
            if (ignorePreservedFilter) {
                preserved
            } else {
                preserved.filter {
                    (container == null || it.container == container) &&
                        (containerId == null ||
                            it.containerId == containerId)
                }
            }

        override suspend fun exportBackup(
            profile: AppProfile,
        ): ExportPayload? = null

        override suspend fun exportDeck(
            profile: AppProfile,
            deckId: String,
        ): ExportPayload? = null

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
    }
}
