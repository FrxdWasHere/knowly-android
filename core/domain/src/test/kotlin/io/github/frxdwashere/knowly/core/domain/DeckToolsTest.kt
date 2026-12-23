package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Web deck-tools parity: merge dedupe/first-wins/advanced-SRS and
 * the #122 split semantics (position partition keeping duplicate
 * ids, floored size, NaN -> 1, notes first-wins).
 */
class DeckToolsTest {

    private fun q(id: String, vararg tags: String) = Question(
        id = QuestionId(id),
        type = QuestionType.FLASHCARD,
        question = "Q $id",
        answer = "A $id",
        tags = tags.toList(),
    )

    private fun deck(
        id: String,
        questions: List<Question>,
        title: String = "Deck $id",
    ) = Deck(id = DeckId(id), title = title, questions = questions)

    @Test fun mergeNeedsTwoDecks() {
        assertNull(
            mergeDecks(
                listOf(deck("a", listOf(q("q1")))),
                DeckId("m"), "Merged", "Bio", "var(--deck-1)", 1L,
            ),
        )
        assertNull(
            mergeDecks(
                emptyList(), DeckId("m"), "Merged", "Bio",
                "var(--deck-1)", 1L,
            ),
        )
    }

    @Test fun mergeDedupesQuestionsFirstWins() {
        val first = q("shared").copy(question = "from first")
        val second = q("shared").copy(question = "from second")
        val merged = mergeDecks(
            listOf(
                deck("a", listOf(first, q("a1"))),
                deck("b", listOf(second, q("b1"))),
            ),
            DeckId("m"), "Merged", "Bio", "var(--deck-2)", 99L,
        )!!
        assertEquals(
            listOf("shared", "a1", "b1"),
            merged.questions.map { it.id.value },
        )
        assertEquals("from first", merged.questions[0].question)
        assertEquals("Merged", merged.title)
        assertEquals(99L, merged.createdAtMs)
        assertFalse(merged.favorite)
    }

    @Test fun mergeKeepsMoreAdvancedSrsAndPrunesOrphans() {
        val a = deck("a", listOf(q("q1"), q("q2"))).copy(
            srs = mapOf(
                QuestionId("q1") to SrsCard(reps = 2, intervalDays = 6.0, dueMs = 10),
                QuestionId("ghost") to SrsCard(reps = 9, intervalDays = 9.0, dueMs = 9),
            ),
            masteredIds = setOf(QuestionId("q1"), QuestionId("ghost")),
            bookmarks = setOf(QuestionId("q2")),
        )
        val b = deck("b", listOf(q("q1"), q("q3"))).copy(
            srs = mapOf(
                QuestionId("q1") to SrsCard(reps = 5, intervalDays = 1.0, dueMs = 5),
            ),
            suspended = setOf(QuestionId("q3"), QuestionId("ghost")),
        )
        val merged = mergeDecks(
            listOf(a, b), DeckId("m"), "M", "Bio", "var(--deck-1)", 1L,
        )!!
        // More reps wins even with the shorter interval.
        assertEquals(5, merged.srs.getValue(QuestionId("q1")).reps)
        assertFalse(QuestionId("ghost") in merged.srs)
        assertEquals(setOf(QuestionId("q1")), merged.masteredIds)
        assertEquals(setOf(QuestionId("q2")), merged.bookmarks)
        assertEquals(setOf(QuestionId("q3")), merged.suspended)
    }

    @Test fun mergeSrsTieBreaksIntervalThenDue() {
        val base = SrsCard(reps = 3, intervalDays = 4.0, dueMs = 100)
        assertTrue(isMoreAdvancedSrsCard(base.copy(intervalDays = 5.0), base))
        assertFalse(isMoreAdvancedSrsCard(base.copy(intervalDays = 3.0), base))
        assertTrue(isMoreAdvancedSrsCard(base.copy(dueMs = 101), base))
        assertFalse(isMoreAdvancedSrsCard(base, base.copy()))
    }

    @Test fun mergeNotesFirstWinsAndTagsUnion() {
        val a = deck("a", listOf(q("q1"))).copy(
            tags = listOf("bio", "cells"),
            labelIds = listOf("l1"),
            notes = mapOf(
                QuestionId("q1") to "first note",
                QuestionId("ghost") to "orphan",
            ),
        )
        val b = deck("b", listOf(q("q1"), q("q2"))).copy(
            tags = listOf("cells", "plants"),
            labelIds = listOf("l1", "l2"),
            linkedModuleIds = listOf("mod-1"),
            notes = mapOf(
                QuestionId("q1") to "second note",
                QuestionId("q2") to "b note",
            ),
        )
        val merged = mergeDecks(
            listOf(a, b), DeckId("m"), "M", "Bio", "var(--deck-1)", 1L,
        )!!
        assertEquals("first note", merged.notes[QuestionId("q1")])
        assertEquals("b note", merged.notes[QuestionId("q2")])
        assertFalse(QuestionId("ghost") in merged.notes)
        assertEquals(listOf("bio", "cells", "plants"), merged.tags)
        assertEquals(listOf("l1", "l2"), merged.labelIds)
        assertEquals(listOf("mod-1"), merged.linkedModuleIds)
    }

    @Test fun mergeSkipsNonFiniteSrsCards() {
        val a = deck("a", listOf(q("q1"))).copy(
            srs = mapOf(
                QuestionId("q1") to SrsCard(
                    reps = 3, intervalDays = Double.NaN, dueMs = 1,
                ),
            ),
        )
        val b = deck("b", listOf(q("q1"))).copy(
            srs = mapOf(
                QuestionId("q1") to SrsCard(reps = 1, intervalDays = 1.0, dueMs = 2),
            ),
        )
        val merged = mergeDecks(
            listOf(a, b), DeckId("m"), "M", "Bio", "var(--deck-1)", 1L,
        )!!
        assertEquals(1, merged.srs.getValue(QuestionId("q1")).reps)
    }

    @Test fun splitByTagsPartitionsByPositionKeepingDuplicates() {
        val original = deck(
            "d",
            listOf(
                q("dup", "a"),
                q("both", "a", "b"),
                q("dup", "b"),
                q("plain"),
            ),
            title = "Bio",
        )
        val groups = splitDeckGroups(
            original, DeckSplitMode.TAGS, 20.0, listOf("a", "b"),
        )
        assertEquals(3, groups.size)
        // First picked tag wins for the two-tag question; both
        // duplicate-id positions survive, one per piece.
        assertEquals(
            listOf("dup", "both"),
            groups[0].questions.map { it.id.value },
        )
        assertEquals(listOf("dup"), groups[1].questions.map { it.id.value })
        assertEquals(listOf("plain"), groups[2].questions.map { it.id.value })
        assertEquals("Bio — a", groups[0].title)
        assertEquals("Bio — other", groups[2].title)
        assertEquals(listOf("a"), groups[0].tags)
        assertEquals(emptyList<String>(), groups[2].tags)
        // Partition: every position exactly once.
        assertEquals(4, groups.sumOf { it.questions.size })
    }

    @Test fun splitByTagsUnpickedTagsFallToOther() {
        val original = deck(
            "d",
            listOf(q("q1", "a"), q("q2", "b"), q("q3")),
            title = "Bio",
        )
        val groups = splitDeckGroups(
            original, DeckSplitMode.TAGS, 20.0, listOf("a"),
        )
        assertEquals(
            listOf("q1"),
            groups[0].questions.map { it.id.value },
        )
        assertEquals(
            listOf("q2", "q3"),
            groups[1].questions.map { it.id.value },
        )
    }

    @Test fun splitBySizeChunksInOrderWithDeckTags() {
        val original = deck(
            "d",
            (1..7).map { q("q$it") },
            title = "Bio",
        ).copy(tags = listOf("bio"))
        val groups = splitDeckGroups(
            original, DeckSplitMode.SIZE, 3.0, emptyList(),
        )
        assertEquals(listOf(3, 3, 1), groups.map { it.questions.size })
        assertEquals("Bio (1)", groups[0].title)
        assertEquals("Bio (3)", groups[2].title)
        assertEquals(listOf("bio"), groups[0].tags)
        assertEquals(
            (1..7).map { "q$it" },
            groups.flatMap { it.questions }.map { it.id.value },
        )
    }

    @Test fun splitSizeFloorsClampsAndNaNIsOne() {
        assertEquals(1, normalizeSplitSize(Double.NaN))
        assertEquals(2, normalizeSplitSize(2.9))
        assertEquals(1, normalizeSplitSize(0.5))
        assertEquals(1, normalizeSplitSize(-4.0))
        assertEquals(200, normalizeSplitSize(500.0))
        assertEquals(200, normalizeSplitSize(Double.POSITIVE_INFINITY))
        assertEquals(1, normalizeSplitSize(Double.NEGATIVE_INFINITY))
        val original = deck("d", listOf(q("q1"), q("q2"), q("q3")))
        val groups = splitDeckGroups(
            original, DeckSplitMode.SIZE, Double.NaN, emptyList(),
        )
        assertEquals(3, groups.size)
    }

    @Test fun splitPieceFiltersStateAndCarriesDeckFields() {
        val original = deck(
            "d",
            listOf(q("q1", "a"), q("q2", "b")),
            title = "Bio",
        ).copy(
            subject = "Biology",
            description = "Cells and plants",
            favorite = true,
            isSTEM = true,
            labelIds = listOf("l1"),
            masteredIds = setOf(QuestionId("q1"), QuestionId("q2")),
            bookmarks = setOf(QuestionId("q2")),
            notes = mapOf(
                QuestionId("q1") to "note 1",
                QuestionId("q2") to "note 2",
            ),
            srs = mapOf(
                QuestionId("q1") to SrsCard(reps = 2),
                QuestionId("q2") to SrsCard(reps = 4),
            ),
        )
        val group = splitDeckGroups(
            original, DeckSplitMode.TAGS, 20.0, listOf("a", "b"),
        )[0]
        val piece = buildSplitDeckPiece(
            original, group, DeckId("p1"), "var(--deck-3)",
        )
        assertEquals(DeckId("p1"), piece.id)
        assertEquals("Bio — a", piece.title)
        assertEquals("var(--deck-3)", piece.color)
        assertEquals(listOf("q1"), piece.questions.map { it.id.value })
        assertEquals(setOf(QuestionId("q1")), piece.masteredIds)
        assertTrue(piece.bookmarks.isEmpty())
        assertEquals(mapOf(QuestionId("q1") to "note 1"), piece.notes)
        assertEquals(setOf(QuestionId("q1")), piece.srs.keys)
        assertEquals("Biology", piece.subject)
        assertEquals("Cells and plants", piece.description)
        assertTrue(piece.favorite)
        assertEquals(true, piece.isSTEM)
        assertEquals(listOf("l1"), piece.labelIds)
    }

    @Test fun deckToolColorsCycleLikeWeb() {
        assertEquals("var(--deck-1)", mergeDeckColor(0))
        assertEquals("var(--deck-3)", mergeDeckColor(8))
        assertEquals("var(--deck-2)", splitPieceColor("var(--deck-1)", 0))
        assertEquals("var(--deck-1)", splitPieceColor("var(--deck-6)", 0))
        assertEquals("var(--deck-1)", splitPieceColor("not-a-token", 0))
        assertEquals("var(--deck-3)", splitPieceColor("not-a-token", 2))
    }
}
