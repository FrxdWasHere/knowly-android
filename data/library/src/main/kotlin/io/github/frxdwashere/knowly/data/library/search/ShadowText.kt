package io.github.frxdwashere.knowly.data.library.search

import java.text.Normalizer
import java.util.Locale

/**
 * Shadow-text normalization for platform FTS4 (P0-13 flip condition adopted:
 * universal APK + FTS4 + pre-normalized shadow columns + app-layer rerank).
 *
 * Both indexed text and user queries pass through the exact same folding, so
 * matching is symmetric: lowercase, diacritic-stripped (NFD + combining-mark
 * removal, so Filipino `pañuelo`/`José` match `panuelo`/`jose` on API 26
 * where unicode61 remove_diacritics=2 does not exist), punctuation folded to
 * token boundaries. Original text is always what the UI displays.
 *
 * Extraction-time expansions cover what a tokenizer cannot: subscript/
 * superscript digits (`H₂SO₄` -> `h2so4`), LaTeX commands (`\frac` ->
 * `frac fraction`, `x^2` -> `x2 squared`), Greek names, and chemical
 * formula sub-tokens (`h2so4` also indexes `h2` and `so4`). No stemming:
 * Porter is English-only and harmful for Filipino morphology; prefix-on-
 * final-token covers typing instead.
 *
 * Pure JVM logic: no Android or Room imports, unit-tested directly.
 */
object ShadowText {

    private val combiningMarks = Regex("\\p{M}+")
    private val nonTokenChars = Regex("[^a-z0-9]+")
    private val latexCommand = Regex("""\\([a-z]+)""")
    private val squared = Regex("""\^\{?2\}?""")
    private val cubed = Regex("""\^\{?3\}?""")
    private val powerNumber = Regex("""\^\{?(-?\d+)\}?""")
    private val powerLetter = Regex("""\^([a-z])""")
    private val latexSubscriptNumber = Regex("""_\{?(\d+)\}?""")
    private val formulaGroups = Regex("[a-z]+[0-9]*")
    private val lettersThenDigits = Regex("^([a-z]+)([0-9]+)$")

    private val latexSynonyms: Map<String, String> = mapOf(
        "frac" to "frac fraction",
        "sqrt" to "sqrt square root",
        "cdot" to "cdot times",
        "times" to "times",
        "div" to "div divided",
        "pm" to "pm plus minus",
        "leq" to "leq less equal",
        "geq" to "geq greater equal",
        "neq" to "neq not equal",
        "approx" to "approx approximately",
        "infty" to "infty infinity",
        "int" to "int integral",
        "sum" to "sum summation",
        "prod" to "prod product",
        "log" to "log logarithm",
        "ln" to "ln natural logarithm",
        "sin" to "sin sine",
        "cos" to "cos cosine",
        "tan" to "tan tangent",
        "pi" to "pi",
        "theta" to "theta",
        "alpha" to "alpha",
        "beta" to "beta",
        "gamma" to "gamma",
        "delta" to "delta",
        "lambda" to "lambda",
        "mu" to "mu micro",
        "sigma" to "sigma",
        "omega" to "omega",
        "degree" to "degree degrees",
    )

    /** Letters NFD cannot decompose, folded by hand (input already lowercase). */
    private val letterFolds: Map<Char, String> = mapOf(
        'ß' to "ss",
        'æ' to "ae",
        'œ' to "oe",
        'ø' to "o",
        'đ' to "d",
        'ð' to "d",
        'ł' to "l",
        'þ' to "th",
        'ı' to "i",
        'ŋ' to "n",
    )

    private val greekNames: Map<Char, String> = mapOf(
        'α' to " alpha ",
        'β' to " beta ",
        'γ' to " gamma ",
        'δ' to " delta ",
        'ε' to " epsilon ",
        'θ' to " theta ",
        'λ' to " lambda ",
        'μ' to " mu micro ",
        'π' to " pi ",
        'σ' to " sigma ",
        'τ' to " tau ",
        'φ' to " phi ",
        'ω' to " omega ",
        '°' to " degrees ",
        '×' to " times ",
        '÷' to " divided ",
        '≤' to " less equal ",
        '≥' to " greater equal ",
        '≠' to " not equal ",
        '≈' to " approximately ",
        '∞' to " infinity ",
        '√' to " square root ",
        '²' to "2 squared ",
        '³' to "3 cubed ",
    )

    private val subscriptDigits: Map<Char, Char> = mapOf(
        '₀' to '0', '₁' to '1', '₂' to '2', '₃' to '3', '₄' to '4',
        '₅' to '5', '₆' to '6', '₇' to '7', '₈' to '8', '₉' to '9',
        '⁰' to '0', '¹' to '1', '⁴' to '4', '⁵' to '5', '⁶' to '6',
        '⁷' to '7', '⁸' to '8', '⁹' to '9',
    )

    /**
     * Base folding only, no expansions: the canonical form used for query
     * tokens and exact-title comparison. Idempotent.
     */
    fun normalize(input: String): String = tokens(input).joinToString(" ")

    /** Base tokens of [input] after folding, in order, duplicates kept. */
    fun tokens(input: String): List<String> {
        if (input.isBlank()) return emptyList()
        var text = input.lowercase(Locale.ROOT)
        text = buildString(text.length) {
            for (ch in text) {
                when {
                    subscriptDigits.containsKey(ch) -> append(subscriptDigits.getValue(ch))
                    greekNames.containsKey(ch) -> append(greekNames.getValue(ch))
                    letterFolds.containsKey(ch) -> append(letterFolds.getValue(ch))
                    ch == '\'' || ch == '’' || ch == '‘' || ch == '`' -> Unit
                    else -> append(ch)
                }
            }
        }
        text = squared.replace(text, "2 squared ")
        text = cubed.replace(text, "3 cubed ")
        text = powerNumber.replace(text) { " power ${it.groupValues[1]} " }
        text = powerLetter.replace(text) { " power ${it.groupValues[1]} " }
        text = latexSubscriptNumber.replace(text) { it.groupValues[1] }
        text = latexCommand.replace(text) { match ->
            val name = match.groupValues[1]
            " ${latexSynonyms[name] ?: name} "
        }
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val stripped = combiningMarks.replace(decomposed, "")
        return nonTokenChars.split(stripped).filter { it.isNotEmpty() }
    }

    /**
     * Index tokens for [input]: base tokens plus expansion tokens
     * (formula sub-tokens, letter/digit splits), de-duplicated in order.
     */
    fun shadowTokens(input: String): List<String> {
        val base = tokens(input)
        val result = LinkedHashSet<String>(base)
        for (token in base) {
            result.addAll(expansionsFor(token))
        }
        return result.toList()
    }

    /** Shadow column value built from several source fields. */
    fun shadowField(vararg parts: String?): String {
        val result = LinkedHashSet<String>()
        for (part in parts) {
            if (!part.isNullOrBlank()) result.addAll(shadowTokens(part))
        }
        return result.joinToString(" ")
    }

    private fun expansionsFor(token: String): List<String> {
        val hasLetter = token.any { it in 'a'..'z' }
        val hasDigit = token.any { it in '0'..'9' }
        if (!hasLetter || !hasDigit) return emptyList()
        val expansions = LinkedHashSet<String>()
        // Chemical-formula sub-tokens: h2so4 -> h2, so4 ; c6h12o6 -> c6, h12, o6.
        for (group in formulaGroups.findAll(token)) {
            if (group.value != token) expansions.add(group.value)
        }
        // Letter/digit split: x2 -> x, 2 ; 10kg is digit-first, handled below.
        lettersThenDigits.matchEntire(token)?.let { match ->
            expansions.add(match.groupValues[1])
            expansions.add(match.groupValues[2])
        }
        val digitPrefix = token.takeWhile { it in '0'..'9' }
        if (digitPrefix.isNotEmpty() && digitPrefix.length < token.length) {
            expansions.add(digitPrefix)
            expansions.add(token.substring(digitPrefix.length))
        }
        expansions.remove(token)
        return expansions.toList()
    }
}
