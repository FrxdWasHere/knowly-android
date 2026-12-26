package io.github.frxdwashere.knowly.feature.print.model

/**
 * One run of printed text. A [code] run is an inline code span
 * (markdown backticks): it prints in the monospace face whatever
 * the document typeface is — Courier in vector PDF (the F6–F9
 * family fenced code already takes), Consolas in DOCX,
 * Typeface.MONOSPACE / FontFamily.Monospace in flattened, raster
 * and preview — and its text is verbatim, never read as LaTeX or
 * markdown. Every other run takes the document face.
 */
data class PrintTextRun(val text: String, val code: Boolean = false)

/**
 * Printed text as a list of runs, so an inline code span keeps
 * its identity from the builders through pagination and DOCX
 * instead of flattening to a plain string in the document face.
 * Runs are normalised on construction: empty runs drop and
 * adjacent runs of the same kind merge, so two texts that print
 * identically compare equal however they were assembled.
 * [plainText] is the readable text with code spans inlined —
 * exactly what the old plain-string model carried.
 */
class PrintText private constructor(val runs: List<PrintTextRun>) {

    /** Readable text, code spans inlined without backticks. */
    val plainText: String by lazy { runs.joinToString("") { it.text } }

    /** True when any run is an inline code span. */
    val hasCode: Boolean get() = runs.any { it.code }

    fun isBlank(): Boolean = plainText.isBlank()

    fun isNotBlank(): Boolean = plainText.isNotBlank()

    operator fun plus(other: PrintText): PrintText =
        of(runs + other.runs)

    operator fun plus(text: String): PrintText = plus(plain(text))

    /**
     * Edge whitespace trimmed from the plain runs at each end.
     * A code run at an edge stops the trim: its content is
     * verbatim (the markdown parser already trimmed inside the
     * backticks), so trimming must not eat into it.
     */
    fun trim(): PrintText {
        val trimmed = runs.toMutableList()
        while (trimmed.isNotEmpty() && !trimmed.first().code) {
            val first = trimmed.first()
            val text = first.text.trimStart()
            if (text.isEmpty()) {
                trimmed.removeAt(0)
            } else {
                trimmed[0] = first.copy(text = text)
                break
            }
        }
        while (trimmed.isNotEmpty() && !trimmed.last().code) {
            val last = trimmed.last()
            val text = last.text.trimEnd()
            if (text.isEmpty()) {
                trimmed.removeAt(trimmed.lastIndex)
            } else {
                trimmed[trimmed.lastIndex] = last.copy(text = text)
                break
            }
        }
        return of(trimmed)
    }

    /**
     * Runs of spaces/tabs in the plain runs collapsed to one
     * space (the prompt/option normalisation print has always
     * applied). Code runs are untouched: `` `a  b` `` keeps its
     * two spaces, as a fenced listing does.
     */
    fun collapseSpaces(): PrintText = of(
        runs.map { run ->
            if (run.code) {
                run
            } else {
                run.copy(text = SPACE_RUN.replace(run.text, " "))
            }
        },
    )

    override fun equals(other: Any?): Boolean =
        other is PrintText && runs == other.runs

    override fun hashCode(): Int = runs.hashCode()

    override fun toString(): String = plainText

    companion object {
        val EMPTY: PrintText = PrintText(emptyList())

        private val SPACE_RUN = Regex("[ \\t]+")

        /** Plain document-face text (no code spans). */
        fun plain(text: String): PrintText =
            if (text.isEmpty()) {
                EMPTY
            } else {
                PrintText(listOf(PrintTextRun(text)))
            }

        /** One inline code span, verbatim. */
        fun code(text: String): PrintText =
            if (text.isEmpty()) {
                EMPTY
            } else {
                PrintText(listOf(PrintTextRun(text, code = true)))
            }

        /** Normalised text from [runs] (see class doc). */
        fun of(runs: List<PrintTextRun>): PrintText {
            val merged = mutableListOf<PrintTextRun>()
            for (run in runs) {
                if (run.text.isEmpty()) continue
                val last = merged.lastOrNull()
                if (last != null && last.code == run.code) {
                    merged[merged.lastIndex] =
                        last.copy(text = last.text + run.text)
                } else {
                    merged += run
                }
            }
            return if (merged.isEmpty()) EMPTY else PrintText(merged)
        }
    }
}

/** Join with a plain [separator] between entries, runs intact. */
fun Iterable<PrintText>.joinPrintText(separator: String): PrintText {
    var joined = PrintText.EMPTY
    var first = true
    for (text in this) {
        if (!first) joined += separator
        joined += text
        first = false
    }
    return joined
}
