package io.github.frxdwashere.knowly.data.library.importing

/**
 * Collision-safe identifier helpers for staged imports (Wave 4 slice A).
 *
 * Wire ids are opaque and may contain any punctuation, including colons,
 * so composite keys are length-prefixed instead of separator-joined:
 * deck `a:b` + question `c` and deck `a` + question `b:c` must never
 * produce the same search docId (H1).
 */

// Lengths are code-point counts, matching SQLite length(text), so the
// generation-copy SQL recomputes byte-identical docIds (ImportApplier).
private fun String.codePointLength(): Int = codePointCount(0, length)

/** Search docId for a deck row; injective for arbitrary deck ids. */
fun deckSearchDocId(deckId: String): String = "deck:${deckId.codePointLength()}:$deckId"

/** Search docId for a question row; injective for arbitrary id pairs. */
fun questionSearchDocId(deckId: String, questionId: String): String =
    "question:${deckId.codePointLength()}:$deckId:${questionId.codePointLength()}:$questionId"

/**
 * Deterministically resolve child ids inside one deck (H1).
 *
 * [authoredIds] is the authored id per item in authored order (null/blank
 * when absent). Rules:
 * - the first occurrence of an authored id keeps it verbatim, so study
 *   state keyed by that id (SRS, bookmarks, notes) stays attached;
 * - a duplicate authored id is suffixed `-2`, `-3`, …;
 * - a missing id is generated as `<deckId>-q<index+1>` and suffixed the
 *   same way when it collides;
 * - suffixing/generation never steals an id that some item authored
 *   (all first-occurrence authored ids are reserved up front), so the
 *   result does not depend on which copy is processed first.
 *
 * The output has the same size/order as the input and contains no
 * duplicates. Pure and unit-tested.
 */
fun resolveChildIds(deckId: String, authoredIds: List<String?>): List<String> {
    val reserved = HashSet<String>()
    for (authored in authoredIds) {
        val id = authored?.takeIf { it.isNotBlank() } ?: continue
        reserved += id
    }
    val used = HashSet<String>()
    val seenAuthored = HashSet<String>()
    return authoredIds.mapIndexed { index, authored ->
        val id = authored?.takeIf { it.isNotBlank() }
        if (id != null && seenAuthored.add(id)) {
            used += id
            id
        } else {
            val base = id ?: "$deckId-q${index + 1}"
            var candidate = base
            var suffix = 2
            while (candidate in used || (candidate != base && candidate in reserved) ||
                (id == null && candidate in reserved)
            ) {
                candidate = "$base-$suffix"
                suffix++
            }
            used += candidate
            candidate
        }
    }
}

/**
 * Deterministically suffix duplicate ids in a flat list (answer-history
 * event ids, session ids): first occurrence keeps the id, later copies
 * get `-2`, `-3`, … avoiding every authored id. Blank ids are replaced
 * by `<fallbackPrefix>-<index+1>`, suffixed the same way when that
 * fallback would steal an id some entry authored.
 */
fun dedupeIds(ids: List<String?>, fallbackPrefix: String): List<String> {
    val reserved = ids.mapNotNull { it?.takeIf { id -> id.isNotBlank() } }.toSet()
    val used = HashSet<String>()
    val seenAuthored = HashSet<String>()
    return ids.mapIndexed { index, authored ->
        val id = authored?.takeIf { it.isNotBlank() }
        if (id != null && seenAuthored.add(id)) {
            // First authored occurrence keeps its id verbatim, even
            // when an earlier blank entry's fallback would have
            // minted the same string (references key on authored ids).
            used += id
            id
        } else {
            val base = id ?: "$fallbackPrefix-${index + 1}"
            var candidate = base
            var suffix = 2
            while (candidate in used || candidate in reserved) {
                candidate = "$base-$suffix"
                suffix++
            }
            used += candidate
            candidate
        }
    }
}
