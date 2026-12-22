package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.db.SrsCardEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression: deck card state must cover the whole question pool
 * (native nine-type ∪ preserved exam-grade), not native ids only.
 * Before the fix, DeckEntity.toModel filtered card rows to native
 * ids, so a loaded deck's srs/masteredIds/bookmarks/suspended
 * held no exam-grade state and stats/mastered gates joining pool
 * ids against them read zeros — exam-only decks could never
 * master. Orphan rows (removed questions) must stay excluded.
 */
class DeckCardStateTest {

    private fun preserved(
        container: String = "deck",
        containerId: String = "deck-a",
        questionId: String,
    ) = PreservedExamQuestion(
        container = container,
        containerId = containerId,
        question = ExamQuestion(
            id = questionId,
            type = ExamQuestionType.MULTIPLE_CHOICE,
            question = "Q $questionId",
        ),
    )

    private fun card(
        questionId: String,
        deckId: String = "deck-a",
        reps: Int = 3,
        mastered: Boolean = false,
        bookmarked: Boolean = false,
        suspended: Boolean = false,
        note: String? = null,
    ) = SrsCardEntity(
        generationId = "gen-a",
        deckId = deckId,
        questionId = questionId,
        ease = 2.6,
        intervalDays = if (reps == 0) 0.0 else 6.0,
        dueAtMs = if (reps == 0) 0L else 5_000L,
        reps = reps,
        lapses = 1,
        lastReviewedAtMs = if (reps == 0) 0L else 1_000L,
        streak = 2,
        suspended = suspended,
        bookmarked = bookmarked,
        mastered = mastered,
        note = note,
    )

    @Test
    fun poolCardStateRoundTripsThroughDeckProjection() {
        val pool = listOf(
            preserved(questionId = "exam-mastered"),
            preserved(questionId = "exam-flagged"),
        )
        val state = deckCardState(
            cards = listOf(
                card("native-1", mastered = true),
                card(
                    "exam-mastered",
                    mastered = true,
                    bookmarked = true,
                    note = "pool note",
                ),
                // Flag-only pool row: flags surface, no SRS entry.
                card(
                    "exam-flagged",
                    reps = 0,
                    bookmarked = true,
                    suspended = true,
                ),
            ),
            nativeQuestionIds = setOf("native-1"),
            preservedQuestionIds = preservedDeckQuestionIds(pool, "deck-a"),
        )

        assertEquals(
            setOf(QuestionId("native-1"), QuestionId("exam-mastered")),
            state.masteredIds,
        )
        assertEquals(
            setOf(QuestionId("exam-mastered"), QuestionId("exam-flagged")),
            state.bookmarks,
        )
        assertEquals(setOf(QuestionId("exam-flagged")), state.suspended)
        assertEquals(
            mapOf(QuestionId("exam-mastered") to "pool note"),
            state.notes,
        )
        assertEquals(
            SrsCard(
                ease = 2.6,
                intervalDays = 6.0,
                dueMs = 5_000L,
                reps = 3,
                lapses = 1,
                lastReviewedMs = 1_000L,
                streak = 2,
            ),
            state.srs[QuestionId("exam-mastered")],
        )
        assertFalse(QuestionId("exam-flagged") in state.srs)
    }

    @Test
    fun examOnlyDeckKeepsItsCardState() {
        // No native questions at all: the whole pool is preserved.
        val state = deckCardState(
            cards = listOf(card("exam-1", mastered = true)),
            nativeQuestionIds = emptySet(),
            preservedQuestionIds = preservedDeckQuestionIds(
                listOf(preserved(questionId = "exam-1")),
                "deck-a",
            ),
        )

        assertEquals(setOf(QuestionId("exam-1")), state.masteredIds)
        assertTrue(QuestionId("exam-1") in state.srs)
    }

    @Test
    fun orphanRowsStayExcluded() {
        val pool = listOf(
            preserved(questionId = "exam-1"),
            // Same pool shape, wrong owners: neither widens deck-a.
            preserved(containerId = "deck-b", questionId = "exam-other"),
            preserved(
                container = "lesson",
                containerId = "deck-a",
                questionId = "exam-lesson",
            ),
        )
        val orphan = card(
            "removed-1",
            mastered = true,
            bookmarked = true,
            suspended = true,
            note = "orphan note",
        )
        val state = deckCardState(
            cards = listOf(
                card("native-1"),
                card("exam-1", mastered = true),
                orphan,
                card("exam-other", mastered = true, bookmarked = true),
                card("exam-lesson", mastered = true, suspended = true),
            ),
            nativeQuestionIds = setOf("native-1"),
            preservedQuestionIds = preservedDeckQuestionIds(pool, "deck-a"),
        )

        assertEquals(setOf(QuestionId("exam-1")), state.masteredIds)
        assertTrue(state.bookmarks.isEmpty())
        assertTrue(state.suspended.isEmpty())
        assertTrue(state.notes.isEmpty())
        assertEquals(
            setOf(QuestionId("native-1"), QuestionId("exam-1")),
            state.srs.keys,
        )
    }

    @Test
    fun flagToggleOnPoolIdPersistsAndReloads() {
        val pool = listOf(preserved(questionId = "exam-1"))

        // Write gate: pool id of this deck is writable, bogus and
        // other-deck pool ids are refused, native needs no pool.
        assertTrue(
            isKnownDeckQuestion(
                questionId = "exam-1",
                deckId = "deck-a",
                nativeExists = false,
                preserved = pool,
            ),
        )
        assertFalse(
            isKnownDeckQuestion(
                questionId = "bogus",
                deckId = "deck-a",
                nativeExists = false,
                preserved = pool,
            ),
        )
        assertFalse(
            isKnownDeckQuestion(
                questionId = "exam-1",
                deckId = "deck-b",
                nativeExists = false,
                preserved = pool,
            ),
        )
        assertTrue(
            isKnownDeckQuestion(
                questionId = "native-1",
                deckId = "deck-a",
                nativeExists = true,
                preserved = emptyList(),
            ),
        )

        // Toggle on a never-reviewed pool question creates the
        // flag-only row updateCardFlags upserts; reloading the
        // deck projection surfaces the bookmark.
        val stored = newFlagCardEntity("gen-a", "deck-a", "exam-1")
            .copy(bookmarked = true)
        val reloaded = deckCardState(
            cards = listOf(stored),
            nativeQuestionIds = emptySet(),
            preservedQuestionIds = preservedDeckQuestionIds(pool, "deck-a"),
        )
        assertEquals(setOf(QuestionId("exam-1")), reloaded.bookmarks)
        assertTrue(reloaded.srs.isEmpty())

        // Toggling suspend on a reviewed pool row keeps its SRS.
        val reviewed = card("exam-1", mastered = true)
            .copy(suspended = true)
        val afterSuspend = deckCardState(
            cards = listOf(reviewed),
            nativeQuestionIds = emptySet(),
            preservedQuestionIds = preservedDeckQuestionIds(pool, "deck-a"),
        )
        assertEquals(setOf(QuestionId("exam-1")), afterSuspend.suspended)
        assertEquals(setOf(QuestionId("exam-1")), afterSuspend.masteredIds)
        assertEquals(3, afterSuspend.srs[QuestionId("exam-1")]?.reps)
    }
}
