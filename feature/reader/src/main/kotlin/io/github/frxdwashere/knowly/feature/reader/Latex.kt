package io.github.frxdwashere.knowly.feature.reader

/**
 * LaTeX -> readable spans, without a TeX engine.
 *
 * Knowly STEM content carries real LaTeX (`$\frac{-b \pm \sqrt{b^2-4ac}}{2a}$`,
 * `H_2O`, `\ce{...}`). Rendering it verbatim would be unreadable; dropping
 * it would lose the lesson. This converts the authored subset to styled
 * text spans — fractions as (a)/(b), roots, super/subscripts, Greek and
 * operator symbols — while the UI keeps the original source available
 * (formula blocks show it; inline math exposes it as the accessibility
 * description). Unknown commands keep their name visible rather than
 * vanishing, so nothing is silently lost. Pure and unit-tested.
 */

enum class LatexSpanKind { NORMAL, SUPERSCRIPT, SUBSCRIPT }

data class LatexSpan(val text: String, val kind: LatexSpanKind = LatexSpanKind.NORMAL)

private val SYMBOLS: Map<String, String> = mapOf(
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ",
    "epsilon" to "ε", "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η",
    "theta" to "θ", "vartheta" to "ϑ", "iota" to "ι", "kappa" to "κ",
    "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
    "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ",
    "upsilon" to "υ", "phi" to "φ", "varphi" to "φ", "chi" to "χ",
    "psi" to "ψ", "omega" to "ω",
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ",
    "Xi" to "Ξ", "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ",
    "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω",
    "times" to "×", "div" to "÷", "cdot" to "·", "pm" to "±",
    "mp" to "∓", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
    "neq" to "≠", "ne" to "≠", "approx" to "≈", "equiv" to "≡",
    "propto" to "∝", "infty" to "∞", "in" to "∈", "notin" to "∉",
    "subset" to "⊂", "subseteq" to "⊆", "supset" to "⊃",
    "cup" to "∪", "cap" to "∩", "emptyset" to "∅", "varnothing" to "∅",
    "rightarrow" to "→", "leftarrow" to "←", "leftrightarrow" to "↔",
    "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔",
    "mapsto" to "↦", "longrightarrow" to "⟶",
    "sum" to "Σ", "prod" to "Π", "int" to "∫", "oint" to "∮",
    "partial" to "∂", "nabla" to "∇", "angle" to "∠",
    "perp" to "⊥", "parallel" to "∥", "triangle" to "△",
    "degree" to "°", "circ" to "°", "prime" to "′",
    "ldots" to "…", "cdots" to "⋯", "dots" to "…",
    "forall" to "∀", "exists" to "∃", "neg" to "¬",
    "land" to "∧", "lor" to "∨", "oplus" to "⊕", "otimes" to "⊗",
    "checkmark" to "✓", "star" to "★",
    "quad" to "  ", "qquad" to "    ",
    "sin" to "sin", "cos" to "cos", "tan" to "tan", "sec" to "sec",
    "csc" to "csc", "cot" to "cot", "log" to "log", "ln" to "ln",
    "lim" to "lim", "min" to "min", "max" to "max", "det" to "det",
    "gcd" to "gcd", "exp" to "exp", "deg" to "deg",
)

/** Commands whose braced argument is literal text to unwrap. */
private val UNWRAP = setOf(
    "text", "textbf", "textit", "mathrm", "mathbf", "mathit", "mathbb",
    "mathcal", "operatorname", "ce", "boxed", "colorbox",
)

/** Sizing/spacing commands with no readable content. */
private val DROP = setOf(
    "left", "right", "big", "Big", "bigg", "Bigg", "displaystyle",
    "textstyle", "limits", "nolimits", "hline", "centering",
    "small", "large", "Large", "huge", "tiny", "scriptsize",
    "footnotesize", "normalsize", "color", "displaystyle",
)

/** Convert [latex] (no `$` delimiters) to readable spans. Never throws. */
fun latexSpans(latex: String): List<LatexSpan> {
    val spans = mutableListOf<LatexSpan>()
    renderInto(latex, LatexSpanKind.NORMAL, spans)
    // Merge adjacent same-kind spans for a tidy span list.
    val merged = mutableListOf<LatexSpan>()
    for (span in spans) {
        if (span.text.isEmpty()) continue
        val last = merged.lastOrNull()
        if (last != null && last.kind == span.kind) {
            merged[merged.lastIndex] = last.copy(text = last.text + span.text)
        } else {
            merged += span
        }
    }
    return merged
}

/** Flat readable text for [latex] (semantics, plain-text projections). */
fun latexPlainText(latex: String): String =
    latexSpans(latex).joinToString("") { it.text }.trim()

private fun renderInto(
    source: String,
    kind: LatexSpanKind,
    out: MutableList<LatexSpan>,
) {
    var i = 0
    val text = StringBuilder()
    fun flush() {
        if (text.isNotEmpty()) {
            out += LatexSpan(text.toString(), kind)
            text.clear()
        }
    }
    while (i < source.length) {
        val c = source[i]
        when {
            c == '\\' -> {
                val command = readCommand(source, i)
                if (command == null) {
                    // Escaped literal: \% \$ \{ \} \\ \, \; \:
                    val next = source.getOrNull(i + 1)
                    when (next) {
                        '%', '$', '{', '}', '#', '&', '_' -> text.append(next)
                        '\\' -> text.append('\n')
                        ',', ';', ':' -> text.append(' ')
                        '!' -> Unit
                        null -> Unit
                        else -> text.append(next)
                    }
                    i += if (next == null) 1 else 2
                } else {
                    i = renderCommand(source, command, kind, out, text, ::flush)
                }
            }
            c == '^' || c == '_' -> {
                flush()
                val scriptKind = if (c == '^') {
                    LatexSpanKind.SUPERSCRIPT
                } else {
                    LatexSpanKind.SUBSCRIPT
                }
                val (arg, next) = readArgument(source, i + 1)
                // ^\circ is a degree sign, not a superscript circle.
                if (c == '^' && arg.trim() == "\\circ") {
                    out += LatexSpan("°", kind)
                } else {
                    renderInto(arg, scriptKind, out)
                }
                i = next
            }
            c == '{' -> {
                val (arg, next) = readArgument(source, i)
                flush()
                renderInto(arg, kind, out)
                i = next
            }
            c == '}' -> i++ // stray close brace: skip, keep the rest
            c == '~' -> {
                text.append(' ')
                i++
            }
            else -> {
                text.append(c)
                i++
            }
        }
    }
    flush()
}

/** `\name` at [start]; returns name to index just past it. */
private fun readCommand(source: String, start: Int): Pair<String, Int>? {
    var j = start + 1
    if (j >= source.length || !source[j].isLetter()) return null
    while (j < source.length && source[j].isLetter()) j++
    return source.substring(start + 1, j) to j
}

/**
 * One TeX argument at [start]: a `{…}` group (nesting-aware), a `\command`,
 * or a single character. Returns the argument text and the next index.
 */
private fun readArgument(source: String, start: Int): Pair<String, Int> {
    var i = start
    while (i < source.length && source[i] == ' ') i++
    if (i >= source.length) return "" to i
    return when {
        source[i] == '{' -> {
            var depth = 0
            var j = i
            while (j < source.length) {
                when (source[j]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return source.substring(i + 1, j) to j + 1
                        }
                    }
                }
                j++
            }
            source.substring(i + 1) to source.length
        }
        source[i] == '\\' -> {
            val command = readCommand(source, i)
            if (command == null) {
                source.substring(i, minOf(i + 2, source.length)) to
                    minOf(i + 2, source.length)
            } else {
                source.substring(i, command.second) to command.second
            }
        }
        else -> source[i].toString() to i + 1
    }
}

private fun renderCommand(
    source: String,
    command: Pair<String, Int>,
    kind: LatexSpanKind,
    out: MutableList<LatexSpan>,
    text: StringBuilder,
    flush: () -> Unit,
): Int {
    val (name, afterName) = command
    return when {
        name == "frac" || name == "dfrac" || name == "tfrac" -> {
            val (numerator, afterNum) = readArgument(source, afterName)
            val (denominator, afterDen) = readArgument(source, afterNum)
            flush()
            out += LatexSpan("(", kind)
            renderInto(numerator, kind, out)
            out += LatexSpan(")/(", kind)
            renderInto(denominator, kind, out)
            out += LatexSpan(")", kind)
            afterDen
        }
        name == "sqrt" -> {
            var cursor = afterName
            // Optional root index: \sqrt[3]{x} -> ∛(x) style "3√(x)".
            var index: String? = null
            val trimmed = source.substring(cursor).trimStart()
            if (trimmed.startsWith("[")) {
                val close = trimmed.indexOf(']')
                if (close > 0) {
                    index = trimmed.substring(1, close)
                    cursor = source.length - trimmed.length + close + 1
                }
            }
            val (arg, afterArg) = readArgument(source, cursor)
            flush()
            if (index != null) renderInto(index, LatexSpanKind.SUPERSCRIPT, out)
            out += LatexSpan("√(", kind)
            renderInto(arg, kind, out)
            out += LatexSpan(")", kind)
            afterArg
        }
        name in UNWRAP -> {
            val (arg, afterArg) = readArgument(source, afterName)
            flush()
            renderInto(arg, kind, out)
            afterArg
        }
        name in DROP -> {
            // \color{red} and friends carry an argument to skip.
            if (name == "color") {
                readArgument(source, afterName).second
            } else {
                afterName
            }
        }
        SYMBOLS.containsKey(name) -> {
            text.append(SYMBOLS.getValue(name))
            // Keep the following space: authored content writes
            // "\alpha + \beta" expecting readable spacing, unlike TeX.
            afterName
        }
        else -> {
            // Unknown command: keep it visible, render any braced
            // argument after it so its content is not lost either.
            text.append('\\').append(name)
            afterName
        }
    }
}
