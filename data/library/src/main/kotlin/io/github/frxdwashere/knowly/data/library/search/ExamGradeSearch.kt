package io.github.frxdwashere.knowly.data.library.search

import io.github.frxdwashere.knowly.data.library.backup.PreservedExamQuestion
import io.github.frxdwashere.knowly.data.library.importing.questionSearchDocId

/**
 * Search hits for preserved exam-grade deck questions.
 *
 * Exam-grade questions live in the opaque preserved-questions blob,
 * not the questions table, so they have no FTS search document:
 * indexing them would need a reindex on every blob mutation path
 * (import merge, editor save, keep-both, backup restore) plus
 * generation-validation count changes. Instead the repository
 * merges these query-time hits with the FTS candidates and reranks
 * both together, so search can never go stale against the blob.
 *
 * Matching mirrors the FTS MATCH semantics exactly
 * ([SearchQuery.buildMatchQuery]): every query token must match,
 * earlier tokens exactly and the final token as a prefix, over the
 * same shadow fields a native question document carries — prompt as
 * title, concept/tags/deck title as tags, answer/explanation/option
 * text as body. Only questions whose deck still exists are
 * returned. Pure JVM logic, unit-tested directly.
 */
fun examGradeSearchHits(
    preserved: List<PreservedExamQuestion>,
    deckTitles: Map<String, String>,
    rawQuery: String,
): List<SearchHit> {
    val queryTokens = ShadowText.tokens(rawQuery)
    if (queryTokens.isEmpty() || preserved.isEmpty()) return emptyList()
    return preserved.mapNotNull { entry ->
        val deckTitle = deckTitles[entry.containerId]
            ?: return@mapNotNull null
        // Unified deck-pool accessor: the same shared shape a
        // native question exposes, exam-grade payloads included.
        val question = entry.deckQuestion
        val titleShadow = ShadowText.shadowField(question.question)
        val tagsShadow = ShadowText.shadowField(
            question.concept,
            question.tags.joinToString(" "),
            deckTitle,
        )
        val bodyShadow = ShadowText.shadowField(
            question.answer,
            question.explanation,
            question.options.joinToString(" "),
            question.items.joinToString(" "),
            question.pairs.joinToString(" ") { "${it.left} ${it.right}" },
            question.blanks.joinToString(" "),
            question.wordBank.joinToString(" "),
            question.stimulus,
            question.assertion,
            question.reason,
            question.concept,
        )
        val indexedTokens = HashSet<String>().apply {
            addAll(titleShadow.split(' '))
            addAll(tagsShadow.split(' '))
            addAll(bodyShadow.split(' '))
            remove("")
        }
        val matches = queryTokens.withIndex().all { (index, token) ->
            if (index == queryTokens.lastIndex) {
                indexedTokens.any { it.startsWith(token) }
            } else {
                token in indexedTokens
            }
        }
        if (!matches) return@mapNotNull null
        SearchHit(
            docId = questionSearchDocId(entry.containerId, question.id),
            entityKind = "question",
            deckId = entry.containerId,
            questionId = question.id,
            title = question.question.ifBlank { question.concept ?: "" },
            subtitle = deckTitle,
            titleShadow = titleShadow,
            tagsShadow = tagsShadow,
            bodyShadow = bodyShadow,
        )
    }
}
