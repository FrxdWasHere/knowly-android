package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Proper Exam grading: a faithful port of web `answers.ts`
 * (`gradeQuestionFraction` / `checkAnswer`), `compound-answer.ts` and the
 * partial-credit paths of `interactive.ts` as of PR #94/#95.
 *
 * Responses are the web serialised strings (compound codec for parts /
 * cloze / two-tier / confidence / odd-one-out / ranking / pairs, JSON
 * arrays for multiple-select / grid / practical checklist), so an attempt
 * recorded here grades identically on web and vice versa. Self-marked
 * types (short-response, essay, practical checklist is self-checked,
 * flashcard) are never auto-passed: without a learner-supplied
 * self-mark fraction they earn 0.
 */

// ---------------------------------------------------------- compound codec

private fun escapeCompoundPart(part: String): String =
    part.replace("\\", "\\\\").replace("|", "\\|").replace(" => ", " =\\> ")

private fun unescapeCompoundPart(part: String): String {
    val out = StringBuilder(part.length)
    var i = 0
    while (i < part.length) {
        val next = part.getOrNull(i + 1)
        if (part[i] == '\\' && (next == '\\' || next == '|' || next == '>')) {
            out.append(next)
            i += 2
        } else {
            out.append(part[i])
            i += 1
        }
    }
    return out.toString()
}

/** Lossless `"a | b"` encoding: `\`, `|` and ` => ` inside a part escape. */
fun encodeCompoundAnswer(parts: List<String>): String =
    parts.joinToString(" | ") { escapeCompoundPart(it) }

fun decodeCompoundAnswer(value: String): List<String> =
    value.split(" | ").map(::unescapeCompoundPart)

fun encodePairAnswer(pairs: List<MatchPair>): String =
    pairs.joinToString(" | ") {
        "${escapeCompoundPart(it.left)} => ${escapeCompoundPart(it.right)}"
    }

fun decodePairAnswer(value: String): List<MatchPair> {
    if (value.isEmpty()) return emptyList()
    return value.split(" | ").mapNotNull { chunk ->
        val at = chunk.indexOf(" => ")
        if (at == -1) {
            null
        } else {
            MatchPair(
                unescapeCompoundPart(chunk.substring(0, at)),
                unescapeCompoundPart(chunk.substring(at + 4)),
            )
        }
    }
}

/** JSON array of strings, as web `JSON.stringify(string[])` emits. */
fun encodeJsonStringArray(values: List<String>): String =
    values.joinToString(",", "[", "]") { jsonQuote(it) }

fun encodeJsonIntArray(values: List<Int>): String =
    values.joinToString(",", "[", "]")

private fun jsonQuote(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            else -> if (ch < ' ') {
                out.append("\\u")
                out.append(ch.code.toString(16).padStart(4, '0'))
            } else {
                out.append(ch)
            }
        }
    }
    out.append('"')
    return out.toString()
}

/** Minimal JSON-array reader for stored responses; null when malformed. */
private fun parseJsonArray(value: String): List<Any?>? {
    var i = 0
    fun skipWs() {
        while (i < value.length && value[i].isWhitespace()) i++
    }
    fun parseString(): String? {
        if (value.getOrNull(i) != '"') return null
        i++
        val out = StringBuilder()
        while (i < value.length) {
            val ch = value[i++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    val esc = value.getOrNull(i++) ?: return null
                    when (esc) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'u' -> {
                            if (i + 4 > value.length) return null
                            val code = value.substring(i, i + 4).toIntOrNull(16) ?: return null
                            out.append(code.toChar())
                            i += 4
                        }
                        else -> return null
                    }
                }
                else -> out.append(ch)
            }
        }
        return null
    }
    skipWs()
    if (value.getOrNull(i) != '[') return null
    i++
    val items = mutableListOf<Any?>()
    skipWs()
    if (value.getOrNull(i) == ']') {
        i++
        skipWs()
        return if (i == value.length) items else null
    }
    while (true) {
        skipWs()
        when (val ch = value.getOrNull(i)) {
            '"' -> items += parseString() ?: return null
            else -> {
                if (ch == null) return null
                val start = i
                while (i < value.length && value[i] !in ",] \t\n\r") i++
                val token = value.substring(start, i)
                items += token.toDoubleOrNull() ?: return null
            }
        }
        skipWs()
        when (value.getOrNull(i)) {
            ',' -> i++
            ']' -> {
                i++
                skipWs()
                return if (i == value.length) items else null
            }
            else -> return null
        }
    }
}

// ------------------------------------------------------------- normalising

private val DECIMAL_SENTINEL = "\u0000"
private val DIGIT_DECIMAL = Regex("(\\d)\\.(?=\\d)")
private val LEADING_DECIMAL = Regex("(^|[\\s-])\\.(?=\\d)")
private val ANSWER_PUNCT = Regex("[.,;:!?\"'`]")
private val WS_RUN =
    Regex("[\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

/**
 * Web `answers.ts` normalizer after PR #94: decimal points are meaning
 * ("1.2" must never normalise to "12"), parked behind a sentinel while
 * other punctuation is stripped. The deck normalizer in Normalize.kt
 * predates this and is intentionally not unified here.
 */
fun normalizeExamAnswerText(value: String): String =
    value.lowercase().trim()
        .replace(DIGIT_DECIMAL) { "${it.groupValues[1]}$DECIMAL_SENTINEL" }
        .replace(LEADING_DECIMAL) { "${it.groupValues[1]}$DECIMAL_SENTINEL" }
        .replace(ANSWER_PUNCT, "")
        .replace(DECIMAL_SENTINEL, ".")
        .replace(WS_RUN, " ")

private fun examSimilarity(a: String, b: String): Double {
    val at = normalizeExamAnswerText(a).split(" ").filter { it.isNotEmpty() }.toSet()
    val bt = normalizeExamAnswerText(b).split(" ").filter { it.isNotEmpty() }.toSet()
    if (at.isEmpty() || bt.isEmpty()) return 0.0
    return at.count { it in bt }.toDouble() / max(at.size, bt.size)
}

private val NUMERIC_PATTERN = Regex("-?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?")

private val LEADING_FRACTION =
    Regex("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*/\\s*(\\d+(?:\\.\\d+)?)")

/**
 * Strict numeric parse: "72 km/h" and "1,200" parse; "" is NaN, never 0.
 * A leading simple fraction is its value ("1/2" = 0.5, never the
 * numerator 1 — web #109); only when it leads, so "72 km/h" stays 72.
 */
fun parseNumericAnswer(given: String): Double {
    val cleaned = given.replace(",", "")
    LEADING_FRACTION.find(cleaned)?.let { fraction ->
        val denominator = fraction.groupValues[2].toDoubleOrNull()
        val numerator = fraction.groupValues[1].toDoubleOrNull()
        if (denominator != null && denominator != 0.0 && numerator != null) {
            return numerator / denominator
        }
    }
    return NUMERIC_PATTERN.find(cleaned)?.value?.toDoubleOrNull() ?: Double.NaN
}

private fun punctTokens(value: String): List<String> =
    value.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .map { it.trimStart('"', '“', '”', '(', '[', '{').trimEnd('"', '“', '”', ')', ']', '}') }
        .filter { it.isNotEmpty() }

private fun multisetDiff(a: List<String>, b: List<String>): List<String> {
    val counts = b.groupingBy { it }.eachCount().toMutableMap()
    val out = mutableListOf<String>()
    for (token in a) {
        val left = counts[token] ?: 0
        if (left > 0) counts[token] = left - 1 else out += token
    }
    return out
}

/**
 * Sentence correction (web): similarity alone passes the unchanged error,
 * so when the erroneous sentence is embedded in the prompt/stimulus the
 * token diff defines the fix — every corrected token must appear and no
 * error token may survive beyond its count in the model.
 */
private fun checkSentenceCorrection(question: ExamQuestion, given: String): Boolean {
    val answerTokens = punctTokens(question.answer)
    val givenTokens = punctTokens(given)
    if (givenTokens.joinToString(" ") == answerTokens.joinToString(" ")) return true
    if (examSimilarity(given, question.answer) < 0.8) return false
    var original: List<String>? = null
    var bestShare = 0.0
    val answerNorm = normalizeExamAnswerText(question.answer).split(" ").filter { it.isNotEmpty() }
    for (candidate in listOf(question.question, question.stimulus ?: "")) {
        if (candidate.isBlank()) continue
        val normTokens = normalizeExamAnswerText(candidate).split(" ").filter { it.isNotEmpty() }
        val shared = answerNorm.size - multisetDiff(answerNorm, normTokens).size
        val share = if (answerNorm.isEmpty()) 0.0 else shared.toDouble() / answerNorm.size
        if (share > bestShare) {
            bestShare = share
            original = punctTokens(candidate)
        }
    }
    if (original == null || bestShare < 0.5) return true
    val added = multisetDiff(answerTokens, original)
    if (multisetDiff(added, givenTokens).isNotEmpty()) return false
    val removed = multisetDiff(original, answerTokens)
    for (token in removed.toSet()) {
        if (givenTokens.count { it == token } > answerTokens.count { it == token }) return false
    }
    return true
}

// ------------------------------------------------------------ binary check

private fun normInteractive(value: String): String = normalizeInteractiveText(value)

private fun parseCompoundResponse(
    value: String,
    validParts: List<String>?,
    structurallyValid: ((List<String>) -> Boolean)? = null,
): List<String> {
    val decoded = decodeCompoundAnswer(value)
    if (validParts.isNullOrEmpty()) return decoded
    val valid = validParts.map(::normInteractive).toSet()
    fun fits(parts: List<String>) =
        parts.all { it.isBlank() || normInteractive(it) in valid }
    fun acceptable(parts: List<String>) =
        fits(parts) && (structurallyValid?.invoke(parts) ?: true)
    if (acceptable(decoded)) return decoded
    val legacy = value.split(" | ")
    return if (acceptable(legacy)) legacy else decoded
}

private fun isPermutationOf(parts: List<String>, items: List<String>, normalise: Boolean): Boolean {
    if (parts.size != items.size) return false
    val key = { list: List<String> ->
        list.map { if (normalise) normInteractive(it) else it }.sorted()
    }
    return key(parts) == key(items)
}

private fun parsePairResponse(value: String, validPairs: List<MatchPair>?): List<MatchPair> {
    val decoded = decodePairAnswer(value)
    if (validPairs.isNullOrEmpty()) return decoded
    val lefts = validPairs.map { normInteractive(it.left) }.toSet()
    val rights = validPairs.map { normInteractive(it.right) }.toSet()
    fun acceptable(pairs: List<MatchPair>) =
        pairs.all { normInteractive(it.left) in lefts && normInteractive(it.right) in rights } &&
            pairs.map { normInteractive(it.left) }.toSet().size == pairs.size
    if (acceptable(decoded)) return decoded
    val legacy = value.split(" | ").mapNotNull { chunk ->
        val parts = chunk.split(" => ")
        if (parts.size == 2) MatchPair(parts[0], parts[1]) else null
    }
    return if (acceptable(legacy)) legacy else decoded
}

/** Binary grading for one exam item (web `checkAnswer`). */
fun checkExamAnswer(question: ExamQuestion, given: String): Boolean {
    if (given.isBlank()) return false
    when (question.type) {
        ExamQuestionType.GRID_SELECTION -> {
            val got = parseJsonArray(given)?.map { normInteractive(it.toString()) }?.sorted()
                ?: return false
            val expected = (question.grid?.correct ?: emptyList())
                .map(::normInteractive).sorted()
            // Fail closed (web #122): no correct cells is a malformed
            // question; "[]" must not auto-pass it.
            if (expected.isEmpty()) return false
            return got == expected
        }
        ExamQuestionType.PRACTICAL_TASK -> {
            val checked = parseJsonArray(given)
                ?.mapNotNull { (it as? Double)?.toInt() } ?: return false
            // Fail closed (web #122): an empty checklist is malformed,
            // not vacuously complete.
            if (question.checklist.isEmpty()) return false
            return question.checklist.indices.all { it in checked }
        }
        ExamQuestionType.CONFIDENCE_MC, ExamQuestionType.ODD_ONE_OUT -> {
            val choice = normInteractive(decodeCompoundAnswer(given).firstOrNull() ?: "")
            // Fail closed (web #122): an empty choice against an empty
            // (malformed) answer is not a hit.
            return choice.isNotEmpty() && choice == normInteractive(question.answer)
        }
        ExamQuestionType.TWO_TIER -> {
            val parts = decodeCompoundAnswer(given)
            val tier2 = question.tier2
            val first = normInteractive(parts.getOrNull(0) ?: "")
            return first.isNotEmpty() && first == normInteractive(question.answer) &&
                (tier2 == null ||
                    normInteractive(parts.getOrNull(1) ?: "") ==
                    normInteractive(tier2.answer))
        }
        ExamQuestionType.MULTIPLE_SELECT -> {
            val correct = question.correctOptions.map(::normInteractive)
            val selected = parseJsonArray(given)
                ?.mapNotNull { it as? String }?.map(::normInteractive) ?: return false
            if (correct.isEmpty() || correct.size != selected.size) return false
            return correct.toSet().size == correct.size &&
                selected.toSet().size == selected.size &&
                correct.all { it in selected.toSet() }
        }
        ExamQuestionType.MATCHING, ExamQuestionType.DIAGRAM_LABELLING -> {
            val expected = question.pairs.associate {
                normInteractive(it.left) to normInteractive(it.right)
            }
            val got = parsePairResponse(given, question.pairs).associate {
                normInteractive(it.left) to normInteractive(it.right)
            }
            return expected.isNotEmpty() && expected.size == got.size && expected == got
        }
        ExamQuestionType.ORDERING, ExamQuestionType.RANKING,
        ExamQuestionType.WORD_BANK, ExamQuestionType.CLOZE_PASSAGE,
        ExamQuestionType.PASSAGE_SET, ExamQuestionType.CASE_SET,
        ExamQuestionType.SOURCE_ANALYSIS, ExamQuestionType.MULTI_PART,
        -> {
            val expectedParts = when (question.type) {
                ExamQuestionType.ORDERING, ExamQuestionType.RANKING -> question.items
                ExamQuestionType.WORD_BANK, ExamQuestionType.CLOZE_PASSAGE -> question.blanks
                else -> question.parts.map { it.answer }
            }
            val pool = when (question.type) {
                ExamQuestionType.ORDERING -> expectedParts
                ExamQuestionType.WORD_BANK ->
                    question.blanks + question.wordBank.filter { it !in question.blanks }
                else -> null
            }
            val got = parseCompoundResponse(
                given,
                pool?.takeIf { it.isNotEmpty() },
                if (question.type == ExamQuestionType.ORDERING) {
                    { candidate -> isPermutationOf(candidate, expectedParts, normalise = true) }
                } else {
                    null
                },
            )
            val a = expectedParts.map(::normInteractive)
            val b = got.map(::normInteractive)
            return a.isNotEmpty() && a.size == b.size && a.indices.all { a[it] == b[it] }
        }
        else -> Unit
    }
    val g = normalizeExamAnswerText(given)
    val a = normalizeExamAnswerText(question.answer)
    if (g.isEmpty()) return false
    return when (question.type) {
        ExamQuestionType.MULTIPLE_CHOICE, ExamQuestionType.TRUE_FALSE,
        ExamQuestionType.TABLE_INTERPRETATION, ExamQuestionType.CHART_READING,
        ExamQuestionType.ERROR_SPOTTING, ExamQuestionType.ASSERTION_REASON,
        -> g == a
        ExamQuestionType.FILL_BLANK -> g == a || examSimilarity(given, question.answer) >= 0.8
        ExamQuestionType.SHORT_ANSWER -> g == a || examSimilarity(given, question.answer) >= 0.55
        ExamQuestionType.SENTENCE_CORRECTION -> checkSentenceCorrection(question, given)
        ExamQuestionType.SHORT_RESPONSE -> g == a || examSimilarity(given, question.answer) >= 0.8
        // Self-marked against a rubric; never auto-passed by typed text.
        ExamQuestionType.ESSAY, ExamQuestionType.FLASHCARD -> false
        ExamQuestionType.COMPUTATION -> {
            val numeric = question.numeric ?: return g == a
            val value = parseNumericAnswer(given)
            value.isFinite() && abs(value - numeric.value) <= (numeric.tolerance ?: 0.0)
        }
        // Structured types returned above; never auto-pass here.
        else -> false
    }
}

// --------------------------------------------------------- fraction grading

/**
 * Fraction of an item's marks earned, 0–1 (web `gradeQuestionFraction`).
 * Structured types earn partial credit per correct part; confidence
 * weights its mark; ranking is Kendall pair credit; grid/multiple-select
 * penalise wrong picks. Self-marked types take [selfMarkFraction] when
 * supplied and otherwise earn nothing automatically.
 */
/** NaN-safe 0-1 clamp: min/max propagate NaN, coerceIn passes it. */
private fun clampFraction(value: Double): Double =
    if (value.isNaN()) 0.0 else value.coerceIn(0.0, 1.0)

fun gradeExamQuestionFraction(
    question: ExamQuestion,
    given: String,
    selfMarkFraction: Double? = null,
): Double {
    val fraction = gradeExamQuestionFractionImpl(question, given, selfMarkFraction)
    // Contract is 0-1; corrupt points/tolerance must not leak NaN
    // into a stored attempt's earned/score/percentage.
    return clampFraction(fraction)
}

private fun gradeExamQuestionFractionImpl(
    question: ExamQuestion,
    given: String,
    selfMarkFraction: Double? = null,
): Double {
    if (given.isBlank() && selfMarkFraction == null) return 0.0
    when (question.type) {
        ExamQuestionType.CLOZE_PASSAGE -> {
            val expected = question.blanks
            if (expected.isNotEmpty()) {
                val got = decodeCompoundAnswer(given)
                val hits = expected.indices.count { i ->
                    (got.getOrNull(i) ?: "").trim().lowercase() ==
                        expected[i].trim().lowercase()
                }
                return hits.toDouble() / expected.size
            }
        }
        ExamQuestionType.DIAGRAM_LABELLING -> {
            if (question.pairs.isNotEmpty()) {
                val got = decodePairAnswer(given).associate {
                    it.left.trim().lowercase() to it.right.trim().lowercase()
                }
                val hits = question.pairs.count { pair ->
                    got[pair.left.trim().lowercase()] == pair.right.trim().lowercase()
                }
                return hits.toDouble() / question.pairs.size
            }
        }
        ExamQuestionType.RANKING -> {
            val expected = question.items
            if (expected.isNotEmpty()) {
                val got = decodeCompoundAnswer(given)
                var totalPairs = 0
                var rightPairs = 0
                for (i in expected.indices) {
                    for (j in i + 1 until expected.size) {
                        totalPairs++
                        val gi = got.indexOfFirst {
                            it.trim().lowercase() == expected[i].trim().lowercase()
                        }
                        val gj = got.indexOfFirst {
                            it.trim().lowercase() == expected[j].trim().lowercase()
                        }
                        if (gi != -1 && gj != -1 && gi < gj) rightPairs++
                    }
                }
                return if (totalPairs > 0) rightPairs.toDouble() / totalPairs else 0.0
            }
        }
        ExamQuestionType.TWO_TIER -> {
            val parts = decodeCompoundAnswer(given)
            var earned = 0.0
            if (parts.getOrNull(0)?.trim()?.lowercase() ==
                question.answer.trim().lowercase() && !parts.getOrNull(0).isNullOrEmpty()
            ) {
                earned += 0.5
            }
            val tier2 = question.tier2
            if (tier2 != null &&
                parts.getOrNull(1)?.trim()?.lowercase() == tier2.answer.trim().lowercase() &&
                !parts.getOrNull(1).isNullOrEmpty()
            ) {
                earned += 0.5
            }
            return earned
        }
        ExamQuestionType.CONFIDENCE_MC -> {
            val parts = decodeCompoundAnswer(given)
            val choice = parts.getOrNull(0) ?: ""
            // Confidence alone earns nothing.
            if (choice.isBlank()) return 0.0
            val parsedConfidence = parts.getOrNull(1)?.toDoubleOrNull()
            val confidence = min(3.0, max(1.0, if (parsedConfidence == null || parsedConfidence.isNaN()) 1.0 else parsedConfidence))
            val correct = choice.trim().lowercase() == question.answer.trim().lowercase()
            return if (correct) {
                0.6 + 0.4 * confidence / 3
            } else {
                max(0.0, 0.3 - 0.1 * confidence)
            }
        }
        ExamQuestionType.GRID_SELECTION -> {
            val correct = question.grid?.correct ?: emptyList()
            if (correct.isNotEmpty()) {
                val got = parseJsonArray(given)?.map { it.toString() }
                    ?: decodeCompoundAnswer(given).filter { it.isNotEmpty() }
                val normSet = correct.map { it.trim().lowercase() }.toSet()
                val unique = got.map { it.trim().lowercase() }.toSet()
                val hits = unique.count { it in normSet }
                val wrong = unique.size - hits
                return min(1.0, max(0.0, (hits - wrong).toDouble() / correct.size))
            }
        }
        ExamQuestionType.ODD_ONE_OUT -> {
            val parts = decodeCompoundAnswer(given)
            val choice = (parts.getOrNull(0) ?: "").trim()
            // Fail closed (web #122): empty choice + empty answer earns 0,
            // not the 0.7 choice share.
            val picked = choice.isNotEmpty() &&
                choice.lowercase() == question.answer.trim().lowercase()
            if (!picked) return 0.0
            if (selfMarkFraction != null) {
                return 0.7 + 0.3 * clampFraction(selfMarkFraction)
            }
            val justification = parts.getOrNull(1) ?: ""
            return if (justification.isNotBlank()) {
                0.7 + 0.3 * min(1.0, examSimilarity(justification, question.explanation ?: "") * 2)
            } else {
                0.7
            }
        }
        ExamQuestionType.PRACTICAL_TASK -> {
            if (question.checklist.isNotEmpty()) {
                val checked = parseJsonArray(given)
                    ?.mapNotNull { (it as? Double)?.toInt() } ?: emptyList()
                val possible = question.checklist.sumOf { it.points }
                val earned = question.checklist.indices
                    .filter { it in checked }
                    .sumOf { question.checklist[it].points }
                return if (possible > 0) earned / possible else 0.0
            }
        }
        ExamQuestionType.SHORT_RESPONSE, ExamQuestionType.ESSAY ->
            return selfMarkFraction?.let { clampFraction(it) } ?: 0.0
        else -> Unit
    }
    if (question.parts.isNotEmpty()) {
        var earned = 0.0
        var possible = 0.0
        val answers = decodeCompoundAnswer(given)
        question.parts.forEachIndexed { i, part ->
            val pts = part.points ?: 1.0
            possible += pts
            val sub = question.copy(
                type = if (part.options.isNotEmpty()) {
                    ExamQuestionType.MULTIPLE_CHOICE
                } else {
                    ExamQuestionType.SHORT_ANSWER
                },
                question = part.question,
                answer = part.answer,
                options = part.options,
                parts = emptyList(),
            )
            if (checkExamAnswer(sub, answers.getOrNull(i) ?: "")) earned += pts
        }
        return if (possible > 0) earned / possible else 0.0
    }
    question.numeric?.let { numeric ->
        val value = parseNumericAnswer(given)
        if (!value.isFinite()) return 0.0
        return if (abs(value - numeric.value) <= (numeric.tolerance ?: 0.0)) 1.0 else 0.0
    }
    if (question.rubric.isNotEmpty() || question.type == ExamQuestionType.FLASHCARD) {
        return selfMarkFraction?.let { clampFraction(it) } ?: 0.0
    }
    when (question.type) {
        ExamQuestionType.MATCHING, ExamQuestionType.ORDERING,
        ExamQuestionType.WORD_BANK, ExamQuestionType.MULTIPLE_SELECT,
        -> {
            if (checkExamAnswer(question, given)) return 1.0
            val expected = when (question.type) {
                ExamQuestionType.MATCHING ->
                    question.pairs.map { "${it.left} => ${it.right}" }
                ExamQuestionType.ORDERING -> question.items
                ExamQuestionType.WORD_BANK -> question.blanks
                else -> question.correctOptions
            }
            if (expected.isEmpty()) return 0.0
            if (question.type == ExamQuestionType.MULTIPLE_SELECT) {
                val got = parseJsonArray(given)?.mapNotNull { it as? String } ?: emptyList()
                val unique = got.map { it.trim().lowercase() }.toSet()
                val hits = unique.count { g ->
                    expected.any { it.trim().lowercase() == g }
                }
                val wrong = unique.size - hits
                return min(1.0, max(0.0, (hits - wrong).toDouble() / expected.size))
            }
            if (question.type == ExamQuestionType.MATCHING) {
                // Partial credit by mapping identity, not position.
                val chosen = parsePairResponse(given, question.pairs).associate {
                    it.left.trim().lowercase() to it.right.trim().lowercase()
                }
                val hits = question.pairs.count { pair ->
                    chosen[pair.left.trim().lowercase()] == pair.right.trim().lowercase()
                }
                return hits.toDouble() / expected.size
            }
            val pool = if (question.type == ExamQuestionType.ORDERING) {
                question.items
            } else {
                question.blanks + question.wordBank.filter { it !in question.blanks }
            }
            val got = parseCompoundResponse(
                given,
                pool,
                if (question.type == ExamQuestionType.ORDERING && question.items.isNotEmpty()) {
                    { candidate -> isPermutationOf(candidate, question.items, normalise = true) }
                } else {
                    null
                },
            )
            val hits = expected.indices.count { i ->
                (got.getOrNull(i) ?: "").trim().lowercase() == expected[i].trim().lowercase()
            }
            return hits.toDouble() / expected.size
        }
        else -> Unit
    }
    return if (checkExamAnswer(question, given)) 1.0 else 0.0
}

// ------------------------------------------------------------- whole paper

/** One learner response: serialised [given] plus optional rubric self-mark. */
data class ExamResponse(val given: String = "", val selfMarkFraction: Double? = null)

/**
 * Preserve fractional marks exactly, trimming float dust (web
 * exactMarks). Half-up like JS `Math.round`, not Kotlin `round`
 * (ties to even).
 */
fun exactMarks(value: Double): Double = floor(value * 1e6 + 0.5) / 1e6

/** Grade a whole sitting into a paper-bound attempt (web submit()). */
fun gradeExam(
    exam: Exam,
    responses: Map<String, ExamResponse>,
    attemptId: String,
    startedAt: Long,
    submittedAt: Long,
): ExamAttempt {
    val items = exam.questions.map { q ->
        val response = responses[q.id] ?: ExamResponse()
        val fraction = gradeExamQuestionFraction(q, response.given, response.selfMarkFraction)
        ExamAttemptItem(
            questionId = q.id,
            given = response.given,
            earned = exactMarks(fraction * q.points),
            possible = q.points,
            correct = fraction >= 0.999,
            selfMarked = response.selfMarkFraction != null,
        )
    }
    val total = exam.totalPoints
    val score = exactMarks(items.sumOf { it.earned })
    val percentage = if (total > 0) score / total * 100 else 0.0
    return ExamAttempt(
        id = attemptId,
        examId = exam.id,
        paperFingerprint = examPaperFingerprint(exam),
        startedAt = startedAt,
        submittedAt = submittedAt,
        durationMs = (submittedAt - startedAt).coerceAtLeast(0L),
        items = items,
        score = score,
        total = total,
        percentage = percentage,
        passed = percentage >= exam.passingScore,
    )
}

/**
 * Re-grade an attempt after rubric self-marks change (web handleSelfMark).
 * Refuses (null) when the paper changed under the review — the stored
 * attempt's fingerprint no longer matches — so marks are never silently
 * recomputed against different questions.
 */
fun regradeExamAttempt(
    exam: Exam,
    attempt: ExamAttempt,
    responses: Map<String, ExamResponse>,
): ExamAttempt? {
    if (attempt.examId != exam.id) return null
    if (attempt.paperFingerprint != null &&
        attempt.paperFingerprint != examPaperFingerprint(exam)
    ) {
        return null
    }
    val regraded = gradeExam(exam, responses, attempt.id, attempt.startedAt, attempt.submittedAt)
    return regraded.copy(
        paperFingerprint = attempt.paperFingerprint ?: regraded.paperFingerprint,
        durationMs = attempt.durationMs,
    )
}

/** Human-readable answer key text for one item (web displayAnswer). */
fun examDisplayAnswer(question: ExamQuestion): String = when (question.type) {
    ExamQuestionType.MULTIPLE_SELECT -> question.correctOptions.joinToString(", ")
    ExamQuestionType.ORDERING, ExamQuestionType.RANKING ->
        question.items.mapIndexed { i, item -> "${i + 1}. $item" }.joinToString("  ")
    ExamQuestionType.MATCHING, ExamQuestionType.DIAGRAM_LABELLING ->
        question.pairs.joinToString("   ·   ") { "${it.left} → ${it.right}" }
            .ifEmpty { question.answer }
    ExamQuestionType.WORD_BANK, ExamQuestionType.CLOZE_PASSAGE ->
        question.blanks.joinToString(", ")
    ExamQuestionType.GRID_SELECTION -> question.grid?.correct?.joinToString(", ") ?: question.answer
    ExamQuestionType.PASSAGE_SET, ExamQuestionType.MULTI_PART,
    ExamQuestionType.CASE_SET, ExamQuestionType.SOURCE_ANALYSIS,
    -> question.parts.joinToString("   ·   ") { "(${it.label}) ${it.answer}" }
    ExamQuestionType.TWO_TIER ->
        question.tier2?.let { "${question.answer} — because: ${it.answer}" } ?: question.answer
    ExamQuestionType.COMPUTATION -> question.numeric?.let { numeric ->
        buildString {
            append(trimNumber(numeric.value))
            numeric.unit?.let { append(" $it") }
            numeric.tolerance?.takeIf { it != 0.0 }?.let { append(" (±${trimNumber(it)})") }
        }
    } ?: question.answer
    ExamQuestionType.SHORT_RESPONSE, ExamQuestionType.ESSAY ->
        if (question.rubric.isNotEmpty()) {
            question.rubric.joinToString("   ·   ") { "${it.criterion} [${trimNumber(it.points)}]" }
        } else {
            question.answer
        }
    ExamQuestionType.PRACTICAL_TASK ->
        question.checklist.joinToString("   ·   ") { "${it.step} [${trimNumber(it.points)}]" }
    else -> question.answer
}

private fun trimNumber(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
