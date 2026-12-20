package io.github.frxdwashere.knowly.core.domain

/**
 * The two web normalizers, ported exactly — they differ on purpose and must
 * not be unified (P0-03/P0-04 golden vectors).
 *
 * Neither folds diacritics, applies Unicode normalization, or treats numbers
 * equivalently: `Jose Rizal` != `José Rizal`, `well known` != `well-known`.
 * Lowercasing is locale-independent (Kotlin [String.lowercase] uses the
 * invariant locale mapping, matching JS `toLowerCase` for these inputs).
 */

private val ANSWER_PUNCTUATION = Regex("[.,;:!?\"'`]")
// JS \s is Unicode-aware; Android's ICU regex rejects the JVM (?U)
// inline flag (PatternSyntaxException in <clinit> on API 26 — this
// crashed Check for multiple-select/matching/ordering/word-bank),
// so spell out the JS \s set explicitly: ASCII whitespace plus
// NBSP, Ogham space, en/em spaces, line/paragraph separators,
// narrow NBSP, medium math space, ideographic space, and BOM.
private val WHITESPACE_RUN =
    Regex("[\\s\u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF]+")

/**
 * Text-answer normalizer (web `answers.ts`): lowercase, trim, strip
 * `[.,;:!?"'`]`, collapse whitespace runs to one space. Order matters and
 * matches the web chain exactly (no re-trim after stripping).
 */
fun normalizeAnswerText(value: String): String =
    value.lowercase().trim().replace(ANSWER_PUNCTUATION, "").replace(WHITESPACE_RUN, " ")

/**
 * Interactive normalizer (web `interactive.ts`, used for multiple-select /
 * ordering / matching / word-bank): lowercase, trim, collapse whitespace.
 * Punctuation is kept, so `"Pula."` does not match `"Pula"`.
 */
fun normalizeInteractiveText(value: String): String =
    value.lowercase().trim().replace(WHITESPACE_RUN, " ")

/**
 * Token-set similarity (web `answers.ts`): size of the intersection of the
 * two normalized token sets over the larger set size. Duplicate tokens
 * collapse; either side empty yields 0.
 */
fun tokenSimilarity(a: String, b: String): Double {
    val aTokens = normalizeAnswerText(a).split(" ").filter { it.isNotEmpty() }.toSet()
    val bTokens = normalizeAnswerText(b).split(" ").filter { it.isNotEmpty() }.toSet()
    if (aTokens.isEmpty() || bTokens.isEmpty()) return 0.0
    val hits = aTokens.count { it in bTokens }
    return hits.toDouble() / maxOf(aTokens.size, bTokens.size).toDouble()
}
