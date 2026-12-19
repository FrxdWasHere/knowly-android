package io.github.frxdwashere.knowly.data.library.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchQueryTest {

    @Test fun finalTokenGetsPrefixEarlierTokensExact() {
        assertEquals("\"jose\" AND \"panu\"*", SearchQuery.buildMatchQuery("José pañu"))
        assertEquals(
            "\"sulfuric\" AND \"acid\"*",
            SearchQuery.buildMatchQuery("sulfuric acid"),
        )
    }

    @Test fun singleTokenIsPrefix() {
        assertEquals("\"h2so4\"*", SearchQuery.buildMatchQuery("H₂SO₄"))
    }

    @Test fun tokenlessQueriesReturnNull() {
        assertNull(SearchQuery.buildMatchQuery(""))
        assertNull(SearchQuery.buildMatchQuery("   "))
        assertNull(SearchQuery.buildMatchQuery("\"* :"))
        assertNull(SearchQuery.buildPhraseMatchQuery("!!!"))
    }

    @Test fun hostileSyntaxBecomesPlainTokens() {
        // NEAR / column filters typed literally are searched as words,
        // never interpreted as FTS4 syntax.
        assertEquals("\"near\"*", SearchQuery.buildMatchQuery("\"* NEAR"))
        assertEquals(
            "\"title\" AND \"jose\"*",
            SearchQuery.buildMatchQuery("title: jose"),
        )
    }

    @Test fun phraseQueryQuotesWholePhrase() {
        assertEquals(
            "\"jose rizal\"",
            SearchQuery.buildPhraseMatchQuery("José  Rizal"),
        )
    }

    private fun hit(
        docId: String,
        kind: String = "question",
        titleShadow: String = "",
        tagsShadow: String = "",
        bodyShadow: String = "",
    ): SearchHit = SearchHit(
        docId = docId,
        entityKind = kind,
        deckId = "deck-1",
        questionId = if (kind == "question") docId else null,
        title = titleShadow,
        subtitle = null,
        titleShadow = titleShadow,
        tagsShadow = tagsShadow,
        bodyShadow = bodyShadow,
    )

    @Test fun exactTitleBeatsBodyMatch() {
        val exact = hit("a", kind = "deck", titleShadow = "jose rizal")
        val body = hit("b", titleShadow = "philippine heroes", bodyShadow = "jose rizal wrote noli")
        val ranked = SearchReranker.rerank(listOf(body, exact), "jose rizal")
        assertEquals(listOf("a", "b"), ranked.map { it.hit.docId })
        assertTrue(ranked[0].score > ranked[1].score)
    }

    @Test fun titlePrefixWhileTypingBeatsTagMatch() {
        val title = hit("a", kind = "deck", titleShadow = "panuelo weaving")
        val tagged = hit("b", titleShadow = "textiles", tagsShadow = "panuelo")
        val ranked = SearchReranker.rerank(listOf(tagged, title), "panu")
        assertEquals("a", ranked[0].hit.docId)
    }

    @Test fun deckBoostBreaksOtherwiseEqualMatches() {
        val question = hit("q", titleShadow = "photosynthesis")
        val deck = hit("d", kind = "deck", titleShadow = "photosynthesis")
        val ranked = SearchReranker.rerank(listOf(question, deck), "photosynthesis")
        assertEquals(listOf("d", "q"), ranked.map { it.hit.docId })
    }

    @Test fun rerankFiltersZeroScoresAndEmptyQuery() {
        val noMatch = hit("x", titleShadow = "volcanoes", bodyShadow = "magma lava")
        assertTrue(SearchReranker.rerank(listOf(noMatch), "jose").isEmpty())
        assertTrue(SearchReranker.rerank(listOf(noMatch), "  ").isEmpty())
    }

    @Test fun equalScoresKeepRetrievalOrder() {
        val first = hit("first", bodyShadow = "magma")
        val second = hit("second", bodyShadow = "magma")
        val ranked = SearchReranker.rerank(listOf(first, second), "magma")
        assertEquals(listOf("first", "second"), ranked.map { it.hit.docId })
        assertEquals(ranked[0].score, ranked[1].score)
    }
}
