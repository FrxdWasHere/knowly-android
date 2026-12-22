package io.github.frxdwashere.knowly.data.library.search

import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamGradeSearchTest {

    private fun preserved(
        deckId: String = "bio",
        id: String = "eq1",
        prompt: String = "Which organelle produces ATP in José's cell model?",
        concept: String? = "Cellular respiration",
        answer: String = "Mitochondrion",
        options: List<String> = listOf("Ribosome", "Mitochondrion"),
    ) = PreservedExamQuestion(
        container = "deck",
        containerId = deckId,
        question = ExamQuestion(
            id = id,
            type = ExamQuestionType.COMPUTATION,
            question = prompt,
            answer = answer,
            options = options,
            concept = concept,
            tags = listOf("energy"),
        ),
    )

    private val titles = mapOf("bio" to "Cell Biology")

    @Test fun promptTextIsFindableWithFtsSemantics() {
        // Final token is a prefix (typing), diacritics fold.
        val hits = examGradeSearchHits(
            listOf(preserved()), titles, "organelle jose",
        )
        assertEquals(1, hits.size)
        assertEquals("bio", hits[0].deckId)
        assertEquals("eq1", hits[0].questionId)
        assertEquals("Cell Biology", hits[0].subtitle)
        assertTrue(hits[0].title.contains("organelle"))
    }

    @Test fun earlierTokensMustMatchExactly() {
        // "organel" is only a prefix; as a non-final token it must
        // not match, exactly like the FTS MATCH query.
        assertTrue(
            examGradeSearchHits(
                listOf(preserved()), titles, "organel atp",
            ).isEmpty(),
        )
        assertTrue(
            examGradeSearchHits(
                listOf(preserved()), titles, "organelle nonexistent",
            ).isEmpty(),
        )
    }

    @Test fun conceptTagsDeckTitleAndAnswerAreIndexed() {
        val pool = listOf(preserved())
        assertEquals(
            1,
            examGradeSearchHits(pool, titles, "respiration").size,
        )
        assertEquals(
            1,
            examGradeSearchHits(pool, titles, "energy").size,
        )
        assertEquals(
            1,
            examGradeSearchHits(pool, titles, "biology").size,
        )
        assertEquals(
            1,
            examGradeSearchHits(pool, titles, "mitochondrion").size,
        )
    }

    @Test fun orphanDeckAndTokenlessQueryReturnNothing() {
        assertTrue(
            examGradeSearchHits(
                listOf(preserved(deckId = "gone")), titles, "organelle",
            ).isEmpty(),
        )
        assertTrue(
            examGradeSearchHits(listOf(preserved()), titles, "  ")
                .isEmpty(),
        )
        assertTrue(examGradeSearchHits(emptyList(), titles, "atp").isEmpty())
    }

    @Test fun hitsRerankWithNativeHitsOnSameScale() {
        val examHits = examGradeSearchHits(
            listOf(preserved()), titles, "organelle",
        )
        val native = SearchHit(
            docId = "question:3:bio:2:q1",
            entityKind = "question",
            deckId = "bio",
            questionId = "q1",
            title = "Name the organelle",
            subtitle = "Cell Biology",
            titleShadow = "name the organelle",
            tagsShadow = "",
            bodyShadow = "",
        )
        val ranked = SearchReranker.rerank(examHits + native, "organelle")
        assertEquals(2, ranked.size)
        assertTrue(ranked.all { it.score > 0 })
    }
}
