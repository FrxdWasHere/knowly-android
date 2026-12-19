package io.github.frxdwashere.knowly.data.library.search

/**
 * FTS4 MATCH construction and app-layer reranking (P0-13: retrieve a
 * generous candidate set from FTS4, rerank with field weights and
 * exact/prefix boosts — at one student's library scale this is trivial
 * compute and more controllable than matchinfo() scoring).
 *
 * User text is never raw FTS syntax: the query is shadow-normalized first,
 * leaving only [a-z0-9] tokens, each emitted as a quoted FTS4 term. Hostile
 * input (`"`, `*`, `NEAR`, `title:` typed literally) becomes plain tokens.
 * Pure JVM logic, unit-tested directly.
 */
object SearchQuery {

    /**
     * Multi-token AND with prefix matching on the final token (typing).
     * Returns null for a query with no tokens; callers must return an empty
     * result rather than issuing `MATCH ''`.
     *
     * Example: `buildMatchQuery("José pañu")` -> `"jose" AND "panu"*`
     */
    fun buildMatchQuery(rawQuery: String): String? {
        val tokens = ShadowText.tokens(rawQuery)
        if (tokens.isEmpty()) return null
        return tokens.mapIndexed { index, token ->
            if (index == tokens.lastIndex) "\"$token\"*" else "\"$token\""
        }.joinToString(" AND ")
    }

    /** Exact-phrase MATCH, for quoted-phrase search. Null when no tokens. */
    fun buildPhraseMatchQuery(rawQuery: String): String? {
        val tokens = ShadowText.tokens(rawQuery)
        if (tokens.isEmpty()) return null
        return "\"${tokens.joinToString(" ")}\""
    }
}

/** One candidate hit as mapped from a search document row. */
data class SearchHit(
    val docId: String,
    /** "deck" or "question". */
    val entityKind: String,
    val deckId: String,
    val questionId: String?,
    /** Original title/prompt for display. */
    val title: String,
    val subtitle: String?,
    val titleShadow: String,
    val tagsShadow: String,
    val bodyShadow: String,
)

data class ScoredSearchHit(
    val hit: SearchHit,
    val score: Int,
)

/**
 * Field-weighted rerank: exact title > title prefix > title token >
 * tags > body, with a small deck boost (decks surface before questions for
 * the same match quality). Ties keep FTS retrieval order (stable sort).
 */
object SearchReranker {

    fun rerank(hits: List<SearchHit>, rawQuery: String): List<ScoredSearchHit> {
        val queryTokens = ShadowText.tokens(rawQuery)
        if (queryTokens.isEmpty()) return emptyList()
        val phrase = queryTokens.joinToString(" ")
        return hits
            .map { hit -> ScoredSearchHit(hit, score(hit, queryTokens, phrase)) }
            .filter { it.score > 0 }
            .sortedByDescending { it.score }
    }

    fun score(hit: SearchHit, queryTokens: List<String>, phrase: String): Int {
        var score = 0
        val titleTokens = hit.titleShadow.split(' ').filter { it.isNotEmpty() }
        val tagTokens = hit.tagsShadow.split(' ').filter { it.isNotEmpty() }
        val bodyTokens = hit.bodyShadow.split(' ').filter { it.isNotEmpty() }

        if (hit.titleShadow == phrase) score += 100
        if (hit.titleShadow.startsWith(phrase)) score += 60

        queryTokens.forEachIndexed { index, token ->
            val isFinal = index == queryTokens.lastIndex
            score += when {
                token in titleTokens -> 30
                isFinal && titleTokens.any { it.startsWith(token) } -> 18
                else -> 0
            }
            score += when {
                token in tagTokens -> 12
                isFinal && tagTokens.any { it.startsWith(token) } -> 7
                else -> 0
            }
            score += when {
                token in bodyTokens -> 4
                isFinal && bodyTokens.any { it.startsWith(token) } -> 2
                else -> 0
            }
        }

        if (hit.entityKind == "deck") score += 5
        return score
    }
}
