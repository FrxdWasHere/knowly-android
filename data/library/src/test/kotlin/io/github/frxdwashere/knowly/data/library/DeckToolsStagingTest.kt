package io.github.frxdwashere.knowly.data.library

import io.github.frxdwashere.knowly.core.domain.DeckSplitMode
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.data.library.backup.PreservedPoolState
import io.github.frxdwashere.knowly.data.library.backup.PreservedPoolUntrustedReason
import io.github.frxdwashere.knowly.data.library.backup.parsePreservedExamQuestions
import io.github.frxdwashere.knowly.data.library.importing.StagedSrsCard
import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Merge/split planning: staged result decks + source removal +
 * preserved-blob rewrite, incl. exam-grade carriage and stored
 * card-row merging. The applier swap itself is Room-bound; the
 * plan is pure and pinned here.
 */
class DeckToolsStagingTest {

    private fun q(id: String, vararg tags: String) = Question(
        id = QuestionId(id),
        type = QuestionType.FLASHCARD,
        question = "Q $id",
        answer = "A $id",
        tags = tags.toList(),
    )

    private fun source(
        deck: Deck,
        payloadJson: String? = null,
        cards: List<StagedSrsCard> = emptyList(),
        sortIndex: Int = 0,
    ) = DeckToolsSource(
        deck = deck,
        payloadJson = payloadJson,
        questionPayloads = deck.questions.associate {
            it.id.value to """{"id":"${it.id.value}","type":"flashcard",""" +
                """"question":"Q ${it.id.value}","answer":"A ${it.id.value}",""" +
                """"futureField":"keep-${it.id.value}"}"""
        },
        cards = cards,
        sortIndex = sortIndex,
    )

    private fun card(
        deckId: String,
        questionId: String,
        reps: Int = 0,
        bookmarked: Boolean = false,
        note: String? = null,
    ) = StagedSrsCard(
        deckId = deckId,
        questionId = questionId,
        reps = reps,
        intervalDays = reps.toDouble(),
        dueAtMs = reps * 100L,
        lastReviewedAtMs = if (reps > 0) 50L else 0L,
        bookmarked = bookmarked,
        note = note,
    )

    private fun preservedBlob(vararg entries: String): String =
        entries.joinToString(prefix = "[", postfix = "]")

    private fun examEntry(deckId: String, id: String, vararg tags: String): String {
        val tagJson = tags.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        return """{"container":"deck","containerId":"$deckId","question":{""" +
            """"id":"$id","type":"computation","question":"6*7?","answer":"42",""" +
            """"tags":$tagJson,"numeric":{"value":42}}}"""
    }

    @Test fun mergePlanReplacesSourcesAndCarriesState() {
        val a = Deck(
            id = DeckId("a"), title = "Bio A", subject = "Biology",
            questions = listOf(q("shared"), q("a1")),
        )
        val b = Deck(
            id = DeckId("b"), title = "Bio B", subject = "Biology",
            questions = listOf(q("shared"), q("b1")),
        )
        val plan = planDeckMerge(
            profileId = "local",
            sources = listOf(
                source(
                    a,
                    cards = listOf(
                        card("a", "shared", reps = 2, note = "first note"),
                        card("a", "ghost", reps = 9),
                    ),
                ),
                source(
                    b,
                    cards = listOf(
                        card("b", "shared", reps = 5, bookmarked = true, note = "second"),
                        card("b", "b1", reps = 1),
                    ),
                    sortIndex = 3,
                ),
            ),
            title = "",
            subject = "",
            newDeckId = "merged-1",
            nowMs = 123L,
            deckCount = 2,
            preservedPool = PreservedPoolState.Present(
                preservedBlob(
                    examEntry("a", "exam-1"),
                    examEntry("b", "exam-1"),
                    examEntry("b", "exam-2"),
                    examEntry("other", "exam-9"),
                ),
            ),
        )!!

        assertEquals(setOf("a", "b"), plan.removeDeckIds)
        assertEquals(listOf("merged-1"), plan.newDeckIds)
        val staged = plan.staged
        assertEquals(1, staged.decks.size)
        assertEquals("Merged deck", staged.decks[0].title)
        assertEquals("Biology", staged.decks[0].subject)
        assertEquals("var(--deck-3)", staged.decks[0].colorToken)
        assertEquals(
            listOf("shared", "a1", "b1"),
            staged.questions.map { it.questionId },
        )
        // Unknown question payload fields survive the merge.
        assertTrue(staged.questions[0].payloadJson.contains("futureField"))
        // Card merge: advanced schedule, OR flags, first note;
        // the orphan ghost row does not ride along.
        val shared = staged.srsCards.single { it.questionId == "shared" }
        assertEquals("merged-1", shared.deckId)
        assertEquals(5, shared.reps)
        assertTrue(shared.bookmarked)
        assertEquals("first note", shared.note)
        assertFalse(staged.srsCards.any { it.questionId == "ghost" })
        assertEquals(emptyList<String>(), validateStagedImport(staged))

        // Exam-grade pool dedupes first-wins into the merged deck;
        // other decks' entries stay put.
        val preserved = parsePreservedExamQuestions(plan.preservedBlobJson)
        // Kept entries stay ahead of the re-homed ones in the blob.
        assertEquals(
            listOf("other" to "exam-9", "merged-1" to "exam-1", "merged-1" to "exam-2"),
            preserved.map { it.containerId to it.question.id },
        )
    }

    @Test fun mergePlanNeedsTwoSources() {
        assertNull(
            planDeckMerge(
                profileId = "local",
                sources = listOf(source(Deck(DeckId("a"), "A"))),
                title = "M",
                subject = "",
                newDeckId = "m",
                nowMs = 0L,
                deckCount = 1,
                preservedPool = PreservedPoolState.Absent,
            ),
        )
    }

    @Test fun splitByTagsPlanPartitionsCardsAndExamGrade() {
        val original = Deck(
            id = DeckId("d"), title = "Bio", subject = "Biology",
            color = "var(--deck-2)", favorite = true,
            labelIds = listOf("l1"),
            questions = listOf(q("q1", "cells"), q("q2", "plants"), q("q3")),
        )
        var nextId = 0
        val plan = planDeckSplit(
            profileId = "local",
            source = source(
                original,
                payloadJson = """{"title":"Bio","learningPath":{"x":1},""" +
                    """"futureDeckField":"keep","labelIds":["l1"]}""",
                cards = listOf(
                    card("d", "q1", reps = 3, note = "note 1"),
                    card("d", "q2", reps = 1),
                    card("d", "exam-1", reps = 4, bookmarked = true),
                    card("d", "ghost", reps = 9),
                ),
            ),
            mode = DeckSplitMode.TAGS,
            size = 20.0,
            pickedTags = emptyList(),
            newDeckId = { "piece-${++nextId}" },
            preservedPool = PreservedPoolState.Present(
                preservedBlob(
                    examEntry("d", "exam-1", "cells"),
                    examEntry("d", "exam-2"),
                ),
            ),
        )!!

        assertEquals(setOf("d"), plan.removeDeckIds)
        assertEquals(
            listOf("Bio — cells", "Bio — plants", "Bio — other"),
            plan.staged.decks.map { it.title },
        )
        // Colours advance from the original slot (deck-2 -> 3,4,5).
        assertEquals(
            listOf("var(--deck-3)", "var(--deck-4)", "var(--deck-5)"),
            plan.staged.decks.map { it.colorToken },
        )
        assertTrue(plan.staged.decks.all { it.favorite })
        // Payload: unknown fields + labels survive, learning path drops.
        val payload = plan.staged.decks[0].payloadJson!!
        assertTrue(payload.contains("futureDeckField"))
        assertTrue(payload.contains("labelIds"))
        assertFalse(payload.contains("learningPath"))
        assertEquals(
            listOf("piece-1" to "q1", "piece-2" to "q2", "piece-3" to "q3"),
            plan.staged.questions.map { it.deckId to it.questionId },
        )
        assertEquals(
            listOf("piece-1" to "q1", "piece-2" to "q2"),
            plan.staged.srsCards.map { it.deckId to it.questionId },
        )
        assertEquals(emptyList<String>(), validateStagedImport(plan.staged))

        // Exam-grade cards follow their tag; the untagged one lands
        // in "other"; its card row rides in extraCards.
        val preserved = parsePreservedExamQuestions(plan.preservedBlobJson)
        assertEquals(
            listOf("piece-1" to "exam-1", "piece-3" to "exam-2"),
            preserved.map { it.containerId to it.question.id },
        )
        assertEquals(1, plan.extraCards.size)
        assertEquals("piece-1", plan.extraCards[0].deckId)
        assertEquals(4, plan.extraCards[0].reps)
        assertTrue(plan.extraCards[0].bookmarked)
    }

    @Test fun splitBySizePlanChunksAndRefusesSinglePiece() {
        val original = Deck(
            id = DeckId("d"), title = "Bio",
            questions = (1..5).map { q("q$it") },
        )
        var nextId = 0
        val plan = planDeckSplit(
            profileId = "local",
            source = source(original),
            mode = DeckSplitMode.SIZE,
            size = 2.9,
            pickedTags = emptyList(),
            newDeckId = { "piece-${++nextId}" },
            preservedPool = PreservedPoolState.Absent,
        )!!
        assertEquals(
            listOf("Bio (1)", "Bio (2)", "Bio (3)"),
            plan.staged.decks.map { it.title },
        )
        assertEquals(
            listOf(2, 2, 1),
            plan.newDeckIds.map { deckId ->
                plan.staged.questions.count { it.deckId == deckId }
            },
        )

        assertNull(
            planDeckSplit(
                profileId = "local",
                source = source(original),
                mode = DeckSplitMode.SIZE,
                size = 200.0,
                pickedTags = emptyList(),
                newDeckId = { "piece-x" },
                preservedPool = PreservedPoolState.Absent,
            ),
        )
    }

    @Test fun splitDuplicateQuestionIdNeverStealsAuthoredSuffix() {
        // [q, q, q-2] in one piece: the duplicate suffixes to
        // q-3, so the authored q-2 keeps its id and card row.
        val original = Deck(
            id = DeckId("d"), title = "Bio",
            questions = listOf(q("q"), q("q"), q("q-2"), q("x"), q("y")),
        )
        var nextId = 0
        val plan = planDeckSplit(
            profileId = "local",
            source = source(
                original,
                cards = listOf(card("d", "q-2", reps = 7)),
            ),
            mode = DeckSplitMode.SIZE,
            size = 3.0,
            pickedTags = emptyList(),
            newDeckId = { "piece-${++nextId}" },
            preservedPool = PreservedPoolState.Absent,
        )!!
        assertEquals(
            listOf("q", "q-3", "q-2", "x", "y"),
            plan.staged.questions.map { it.questionId },
        )
        assertEquals(
            listOf("piece-1" to "q-2"),
            plan.staged.srsCards.map { it.deckId to it.questionId },
        )
        assertEquals(7, plan.staged.srsCards[0].reps)
        assertEquals(emptyList<String>(), validateStagedImport(plan.staged))
    }

    @Test fun splitExamGradeOnlyPiecesStillCount() {
        // One native card, three exam-grade: size-1 split makes
        // three pieces, two of them exam-grade only.
        val original = Deck(
            id = DeckId("d"), title = "Bio",
            questions = listOf(q("q1")),
        )
        var nextId = 0
        val plan = planDeckSplit(
            profileId = "local",
            source = source(original),
            mode = DeckSplitMode.SIZE,
            size = Double.NaN,
            pickedTags = emptyList(),
            newDeckId = { "piece-${++nextId}" },
            preservedPool = PreservedPoolState.Present(
                preservedBlob(
                    examEntry("d", "exam-1"),
                    examEntry("d", "exam-2"),
                    examEntry("d", "exam-3"),
                ),
            ),
        )!!
        assertEquals(3, plan.staged.decks.size)
        val preserved = parsePreservedExamQuestions(plan.preservedBlobJson)
        assertEquals(
            listOf("piece-1", "piece-2", "piece-3"),
            preserved.map { it.containerId },
        )
    }

    @Test fun mergeAndSplitRefuseUnrewritablePool() {
        // A corrupt/non-array or untrusted pool cannot be
        // re-homed entry by entry; rewriting it whole would
        // silently destroy every other container's exam-grade
        // questions. Both plans refuse, as editor save does.
        val a = Deck(DeckId("a"), "A", questions = listOf(q("a1")))
        val b = Deck(DeckId("b"), "B", questions = listOf(q("b1")))
        val original = Deck(
            id = DeckId("d"), title = "Bio",
            questions = listOf(q("q1"), q("q2")),
        )
        val unrewritable = listOf(
            PreservedPoolState.Present("{not json"),
            PreservedPoolState.Present("""{"kept":true}"""),
            PreservedPoolState.Untrusted(
                PreservedPoolUntrustedReason.INCONSISTENT_SHADOW_ROWS,
            ),
        )
        for (pool in unrewritable) {
            assertNull(
                planDeckMerge(
                    profileId = "local",
                    sources = listOf(source(a), source(b, sortIndex = 1)),
                    title = "M",
                    subject = "",
                    newDeckId = "m",
                    nowMs = 0L,
                    deckCount = 2,
                    preservedPool = pool,
                ),
            )
            assertNull(
                planDeckSplit(
                    profileId = "local",
                    source = source(original),
                    mode = DeckSplitMode.SIZE,
                    size = 1.0,
                    pickedTags = emptyList(),
                    newDeckId = { "piece-x" },
                    preservedPool = pool,
                ),
            )
        }
        // A blank pool carries no entries and rewrites like
        // an empty one.
        assertTrue(
            planDeckMerge(
                profileId = "local",
                sources = listOf(source(a), source(b, sortIndex = 1)),
                title = "M",
                subject = "",
                newDeckId = "m",
                nowMs = 0L,
                deckCount = 2,
                preservedPool = PreservedPoolState.Present("  "),
            ) != null,
        )
    }

    @Test fun absentPoolStaysAbsentAndMalformedEntriesSurvive() {
        val a = Deck(DeckId("a"), "A", questions = listOf(q("a1")))
        val b = Deck(DeckId("b"), "B", questions = listOf(q("b1")))
        // No pool anywhere: the plan leaves the copied pool
        // untouched (null), never inventing [].
        val absentPlan = planDeckMerge(
            profileId = "local",
            sources = listOf(source(a), source(b, sortIndex = 1)),
            title = "M",
            subject = "",
            newDeckId = "m",
            nowMs = 0L,
            deckCount = 2,
            preservedPool = PreservedPoolState.Absent,
        )!!
        assertNull(absentPlan.preservedBlobJson)
        // Present-but-empty stays present: [] rewrites to [].
        val emptyPlan = planDeckMerge(
            profileId = "local",
            sources = listOf(source(a), source(b, sortIndex = 1)),
            title = "M",
            subject = "",
            newDeckId = "m",
            nowMs = 0L,
            deckCount = 2,
            preservedPool = PreservedPoolState.Present("[]"),
        )!!
        assertEquals("[]", emptyPlan.preservedBlobJson)
        // Malformed non-object entries are kept verbatim,
        // exactly as editor save and import merge keep them;
        // other containers' entries stay put.
        val malformedPlan = planDeckMerge(
            profileId = "local",
            sources = listOf(source(a), source(b, sortIndex = 1)),
            title = "M",
            subject = "",
            newDeckId = "m",
            nowMs = 0L,
            deckCount = 2,
            preservedPool = PreservedPoolState.Present(
                preservedBlob(
                    examEntry("other", "exam-9"),
                    "\"junk\"",
                    "42",
                ),
            ),
        )!!
        val rewritten = malformedPlan.preservedBlobJson!!
        assertTrue(rewritten.contains("\"junk\""))
        assertTrue(rewritten.contains("42"))
        assertEquals(
            listOf("other" to "exam-9"),
            parsePreservedExamQuestions(rewritten)
                .map { it.containerId to it.question.id },
        )
    }
}
