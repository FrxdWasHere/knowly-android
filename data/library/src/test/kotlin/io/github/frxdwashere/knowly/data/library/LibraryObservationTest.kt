package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.db.CardStateRow
import io.github.frxdwashere.knowly.data.library.db.DeckLibraryRow
import io.github.frxdwashere.knowly.data.library.db.ProfilePointerEntity
import io.github.frxdwashere.knowly.data.library.mapping.BlobPromotionRegistry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Perf regressions: pointer version bumps must not resubscribe the
 * library content flows, and the legacy-promotion gate must only
 * skip generations already proven clean.
 */
class LibraryObservationTest {

    private fun pointer(
        generationId: String,
        libraryVersion: Long,
        previousGenerationId: String? = null,
        updatedAtMs: Long = libraryVersion,
    ): ProfilePointerEntity = ProfilePointerEntity(
        profileId = "local",
        activeGenerationId = generationId,
        previousGenerationId = previousGenerationId,
        updatedAtMs = updatedAtMs,
        libraryVersion = libraryVersion,
    )

    @Test
    fun versionBumpsDoNotReemitGeneration() = runBlocking {
        val generations = flowOf(
            null,
            pointer("gen-a", libraryVersion = 1),
            // Every mutating write bumps version/updated-at and may
            // change previous; none of that is observed state.
            pointer("gen-a", libraryVersion = 2),
            pointer(
                "gen-a",
                libraryVersion = 3,
                previousGenerationId = "gen-old",
                updatedAtMs = 99,
            ),
            pointer("gen-b", libraryVersion = 4),
            pointer("gen-b", libraryVersion = 5),
            null,
            null,
            // Reappearing generation is a real swap again.
            pointer("gen-b", libraryVersion = 6),
        ).distinctActiveGenerationIds().toList()

        assertEquals(
            listOf(null, "gen-a", "gen-b", null, "gen-b"),
            generations,
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun flatMapLatestResubscribesOnlyOnGenerationSwap() = runBlocking {
        val subscriptions = mutableListOf<String?>()
        val emissions = flowOf(
            pointer("gen-a", libraryVersion = 1),
            pointer("gen-a", libraryVersion = 2),
            pointer("gen-a", libraryVersion = 3),
            pointer("gen-b", libraryVersion = 4),
            pointer("gen-b", libraryVersion = 5),
        ).distinctActiveGenerationIds()
            .flatMapLatest { generationId ->
                flowOf(generationId).onStart {
                    subscriptions += generationId
                }
            }
            .toList()

        assertEquals(listOf("gen-a", "gen-b"), subscriptions)
        assertEquals(listOf("gen-a", "gen-b"), emissions)
    }

    @Test
    fun promotionGateSkipsOnlyMarkedGenerations() {
        val gate = LegacyPromotionGate()
        assertFalse(gate.isChecked("gen-a"))
        gate.markChecked("gen-a")
        assertTrue(gate.isChecked("gen-a"))
        // A swap to a new generation must recheck: it may carry
        // legacy blobs the old generation did not.
        assertFalse(gate.isChecked("gen-b"))
    }

    @Test
    fun promotionGateIsBoundedAndRemarkingDoesNotEvict() {
        val gate = LegacyPromotionGate(maxEntries = 2)
        gate.markChecked("gen-a")
        gate.markChecked("gen-a")
        gate.markChecked("gen-b")
        assertTrue(gate.isChecked("gen-a"))
        assertTrue(gate.isChecked("gen-b"))
        // Overflow clears rather than growing without bound; the
        // evicted generations simply recheck via EXISTS.
        gate.markChecked("gen-c")
        assertFalse(gate.isChecked("gen-a"))
        assertFalse(gate.isChecked("gen-b"))
        assertTrue(gate.isChecked("gen-c"))
    }

    @Test
    fun targetedPromotionFetchCoversExactlyThePromotedKeys() {
        // promoteLegacyStructuredLocked fetches only these keys'
        // bodies; they must stay the five promoted state:* blobs
        // ImportApplier deletes/marks, never the whole blob table.
        assertEquals(
            setOf(
                "state:courses",
                "state:courseProgress",
                "state:modules",
                "state:moduleProgress",
                "state:cheatSheets",
            ),
            BlobPromotionRegistry.structuredFields
                .map { "state:$it" }.toSet(),
        )
    }

    // -- buildLibraryState: SQL aggregate rows + exam-grade fold ------
    // The SQL half (DeckDao.deckLibraryRows) is verified against the
    // old per-question counting by construction of its CASE rules;
    // these tests pin the Kotlin fold: exam-grade due/new, orphan
    // totals, and summary passthrough.

    private fun row(
        deckId: String,
        cardCount: Int = 0,
        dueCount: Int = 0,
        newCount: Int = 0,
        payloadJson: String? = null,
    ) = DeckLibraryRow(
        deckId = deckId,
        title = "Deck $deckId",
        subject = "General",
        description = null,
        favorite = false,
        payloadJson = payloadJson,
        cardCount = cardCount,
        dueCount = dueCount,
        newCount = newCount,
    )

    private fun exam(deckId: String, questionId: String) =
        PreservedExamQuestion(
            container = "deck",
            containerId = deckId,
            question = ExamQuestion(
                id = questionId,
                type = ExamQuestionType.MULTIPLE_CHOICE,
                question = "Q $questionId",
            ),
        )

    private fun card(
        deckId: String,
        questionId: String,
        dueAtMs: Long,
        reps: Int = 1,
        lastReviewedAtMs: Long = 1L,
        intervalDays: Double = 1.0,
        suspended: Boolean = false,
    ) = CardStateRow(
        deckId = deckId,
        questionId = questionId,
        dueAtMs = dueAtMs,
        reps = reps,
        lastReviewedAtMs = lastReviewedAtMs,
        intervalDays = intervalDays,
        suspended = suspended,
    )

    @Test
    fun aggregateRowsPassThroughWithTotals() {
        val state = buildLibraryState(
            profile = AppProfile.LOCAL,
            rows = listOf(
                row("a", cardCount = 10, dueCount = 3, newCount = 2),
                row("b", cardCount = 5, dueCount = 0, newCount = 5),
            ),
            totalDeckQuestions = 15,
            progress = Progress(xp = 42L),
            examGrade = emptyList(),
            examCards = emptyList(),
            nowMs = 1_000L,
        )
        assertEquals(3, state.dueCount)
        assertEquals(7, state.newCount)
        assertEquals(15, state.totalQuestions)
        assertEquals(42L, state.progress.xp)
        assertEquals(
            DeckSummary(
                id = DeckId("a"), title = "Deck a", cardCount = 10,
                dueCount = 3, subject = "General", newCount = 2,
            ),
            state.decks[0],
        )
    }

    @Test
    fun deckLabelIdsRideTheSummary() {
        val state = buildLibraryState(
            profile = AppProfile.LOCAL,
            rows = listOf(
                row("a", payloadJson = """{"labelIds":["l1","l2"]}"""),
                row("b", payloadJson = "{corrupt"),
                row("c"),
            ),
            totalDeckQuestions = 0,
            progress = Progress(),
            examGrade = emptyList(),
            examCards = emptyList(),
            nowMs = 1_000L,
        )
        assertEquals(listOf("l1", "l2"), state.decks[0].labelIds)
        assertEquals(emptyList<String>(), state.decks[1].labelIds)
        assertEquals(emptyList<String>(), state.decks[2].labelIds)
    }

    @Test
    fun examGradeCountsFollowDueNewRules() {
        val now = 1_000L
        val state = buildLibraryState(
            profile = AppProfile.LOCAL,
            rows = listOf(row("a", cardCount = 1, dueCount = 1, newCount = 0)),
            totalDeckQuestions = 1,
            progress = Progress(),
            examGrade = listOf(
                exam("a", "no-card"),       // new
                exam("a", "flag-only"),     // new (never reviewed)
                exam("a", "due"),           // due (boundary: == now)
                exam("a", "not-yet"),       // neither
                exam("a", "suspended-due"), // neither
                exam("a", "suspended-new"), // neither
            ),
            examCards = listOf(
                card("a", "flag-only", dueAtMs = 0L, reps = 0,
                    lastReviewedAtMs = 0L, intervalDays = 0.0),
                card("a", "due", dueAtMs = now),
                card("a", "not-yet", dueAtMs = now + 1),
                card("a", "suspended-due", dueAtMs = 0L, suspended = true),
                card("a", "suspended-new", dueAtMs = 0L, reps = 0,
                    lastReviewedAtMs = 0L, intervalDays = 0.0,
                    suspended = true),
                // Same question id in another deck must not match.
                card("other", "no-card", dueAtMs = 0L),
            ),
            nowMs = now,
        )
        assertEquals(7, state.decks[0].cardCount)
        assertEquals(2, state.dueCount)
        assertEquals(2, state.newCount)
        assertEquals(7, state.totalQuestions)
    }

    @Test
    fun orphanQuestionsAndMissingDecksKeepPriorTotals() {
        // totalDeckQuestions includes questions whose deck row is
        // gone (in the total, in no summary); preserved questions
        // for a missing deck are excluded everywhere.
        val state = buildLibraryState(
            profile = AppProfile.DEMO,
            rows = listOf(row("a", cardCount = 2, dueCount = 0, newCount = 2)),
            totalDeckQuestions = 5,
            progress = Progress(),
            examGrade = listOf(exam("gone", "x"), exam("a", "y")),
            examCards = listOf(card("gone", "x", dueAtMs = 0L)),
            nowMs = 1_000L,
        )
        assertTrue(state.isDemo)
        assertEquals(3, state.decks[0].cardCount)
        assertEquals(0, state.dueCount)
        assertEquals(3, state.newCount)
        assertEquals(6, state.totalQuestions)
    }

    @Test
    fun emptyLibraryStaysEmpty() {
        val state = buildLibraryState(
            profile = AppProfile.LOCAL,
            rows = emptyList(),
            totalDeckQuestions = 0,
            progress = Progress(),
            examGrade = listOf(exam("gone", "x")),
            examCards = emptyList(),
            nowMs = 1_000L,
        )
        assertTrue(state.isEmpty)
        assertEquals(0, state.totalQuestions)
        assertEquals(0, state.dueCount)
        assertEquals(0, state.newCount)
    }
}
