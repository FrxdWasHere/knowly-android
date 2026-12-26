package io.github.frxdwashere.knowly.feature.print.layout

import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSheetLayout
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.MAX_IMAGE_DISPLAY_HEIGHT_PT
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.fitImageDisplayPt
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocTheme
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintPalette
import io.github.frxdwashere.knowly.feature.print.model.PrintText
import io.github.frxdwashere.knowly.feature.print.model.PrintTextRun
import io.github.frxdwashere.knowly.feature.print.model.joinPrintText
import io.github.frxdwashere.knowly.feature.print.model.optionLetter
import io.github.frxdwashere.knowly.feature.print.model.questionNumberLabel
import kotlin.math.max

/**
 * Deterministic pagination shared by preview, PDF, DOCX page setup and the
 * system print adapter. Text is measured through [PrintTextMeasurer]; the
 * default approximate measurer (average glyph widths for Helvetica/Times)
 * runs identically on JVM tests and device, so page counts in tests are
 * the page counts users see. A platform measurer can be injected later
 * without changing layout rules.
 */

interface PrintTextMeasurer {
    fun widthPt(text: String, fontSizePt: Double, bold: Boolean, serif: Boolean): Double
}

/**
 * A measurer whose width is exactly additive over characters,
 * which is what lets [wrapText] run in linear time (see there).
 */
internal interface AdditiveTextMeasurer : PrintTextMeasurer {
    fun charEm(ch: Char): Double
    fun factor(bold: Boolean, serif: Boolean): Double

    override fun widthPt(
        text: String,
        fontSizePt: Double,
        bold: Boolean,
        serif: Boolean,
    ): Double {
        var em = 0.0
        for (ch in text) em += charEm(ch)
        return em * fontSizePt * factor(bold, serif)
    }
}

/** Wide scripts (CJK, kana, hangul, fullwidth): a full em advance. */
internal fun isWideScript(ch: Char): Boolean =
    ch.code in 0x1100..0x11FF || ch.code in 0x2E80..0x9FFF ||
        ch.code in 0xA000..0xA4CF || ch.code in 0xAC00..0xD7A3 ||
        ch.code in 0xF900..0xFAFF || ch.code in 0xFE30..0xFE6F ||
        ch.code in 0xFF00..0xFF60

/** Per-character width factors (em fractions), Helvetica-like. */
object ApproxTextMeasurer : AdditiveTextMeasurer {
    /**
     * Em width of one character. Check order matters: `M`/`W`
     * are wide before they are uppercase.
     */
    override fun charEm(ch: Char): Double = when {
        ch == ' ' -> 0.28
        ch in "iljtf.,:;!'|()[]" -> 0.32
        ch in "mwMW" -> 0.86
        ch.isUpperCase() -> 0.68
        ch.isDigit() -> 0.56
        ch == '—' || ch == '–' -> 0.56
        ch == '→' -> 0.72
        // Wide scripts advance a full em in device fonts;
        // measuring them at the Latin default wrapped lines that
        // then overflowed the column in preview, flattened, and
        // device-raster PDF alike.
        isWideScript(ch) -> 1.0
        else -> 0.52
    }

    override fun factor(bold: Boolean, serif: Boolean): Double =
        (if (bold) 1.04 else 1.0) * (if (serif) 0.98 else 1.0)
}

/**
 * Monospace faces (explicit MONO typeface; lab-report/blueprint/
 * terminal themes): Courier in vector PDF and Typeface.MONOSPACE
 * in preview/flattened/raster advance every glyph 0.6em, bold and
 * italic included. Measuring them with [ApproxTextMeasurer]
 * priced `i`/space at ~0.3em, so mono lines wrapped far too late
 * and overflowed their column on every surface.
 */
object MonoApproxTextMeasurer : AdditiveTextMeasurer {
    override fun charEm(ch: Char): Double =
        if (isWideScript(ch)) 1.0 else 0.6

    override fun factor(bold: Boolean, serif: Boolean): Double = 1.0
}

enum class PlacedAlign { LEFT, CENTER, RIGHT }

data class PlacedText(
    val text: String,
    val xPt: Double,
    val yPt: Double,
    val widthPt: Double,
    val fontSizePt: Double,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: PlacedAlign = PlacedAlign.LEFT,
    val colorHex: String = PrintPalette.INK,
    /**
     * Monospace face regardless of the document typeface
     * (fenced code and inline code spans, as the reader
     * renders them): Courier in vector PDF, Typeface.MONOSPACE
     * / FontFamily.Monospace in flattened/raster/preview.
     * Measured at the 0.6em courier advance in pagination, and
     * verbatim in PDF — code is never read as LaTeX.
     */
    val mono: Boolean = false,
)

data class PlacedRect(
    val xPt: Double,
    val yPt: Double,
    val widthPt: Double,
    val heightPt: Double,
    val fillHex: String? = null,
    val strokeHex: String? = null,
    val strokeWidthPt: Double = 0.75,
)

data class PlacedRule(
    val x1Pt: Double,
    val y1Pt: Double,
    val x2Pt: Double,
    val y2Pt: Double,
    val colorHex: String = PrintPalette.BORDER,
    val widthPt: Double = 0.75,
)

/**
 * One embedded figure on a sheet, in points from the sheet's
 * top-left. [source] keys into the prepared-image map the renderers
 * share; the caption (if any) is ordinary [PlacedText] below it.
 */
data class PlacedImage(
    val source: String,
    val xPt: Double,
    val yPt: Double,
    val widthPt: Double,
    val heightPt: Double,
    val alt: String? = null,
)

data class PrintPage(
    val number: Int,
    val totalPages: Int,
    val geometry: PaperGeometry,
    val texts: List<PlacedText>,
    val rects: List<PlacedRect>,
    val rules: List<PlacedRule>,
    val isCover: Boolean = false,
    /** Themed light-paper colour for this sheet. */
    val paperHex: String = PrintPalette.PAPER,
    /** Embedded figures on this sheet (empty when none prepared). */
    val images: List<PlacedImage> = emptyList(),
)

/**
 * Word-wrap [text] to [maxWidthPt]; long words are hard-split.
 *
 * With an [AdditiveTextMeasurer] (the only measurers the app
 * ships) this runs in linear time: its width is additive per
 * character, so the running line width is accumulated character
 * by character in the same left-to-right order its widthPt sums a
 * candidate line — the floating-point sums, and therefore every
 * line break, are identical to re-measuring each candidate whole.
 * The previous implementation re-measured the whole candidate for
 * every word and re-measured shrinking prefixes for every
 * hard-split character, which is quadratic in paragraph length and
 * in long-word length; print preview re-paginates on every option
 * change, so a large deck paid that on each slider tick. Any other
 * [PrintTextMeasurer] keeps the measured-candidate algorithm
 * unchanged, since a platform measurer need not be additive.
 */
fun wrapText(
    text: String,
    maxWidthPt: Double,
    fontSizePt: Double,
    bold: Boolean,
    serif: Boolean,
    measurer: PrintTextMeasurer = ApproxTextMeasurer,
): List<String> {
    if (text.isBlank()) return listOf("")
    // The linear path relies on positive, monotonic widths; anything
    // degenerate (negative size, NaN bound) keeps the old algorithm
    // and its exact edge behaviour.
    val additive = measurer as? AdditiveTextMeasurer
    if (additive == null || fontSizePt < 0.0 || maxWidthPt.isNaN()) {
        return wrapTextMeasured(text, maxWidthPt, fontSizePt, bold, serif, measurer)
    }
    val scale = fontSizePt * additive.factor(bold, serif)
    val lines = mutableListOf<String>()
    for (paragraph in text.split("\n")) {
        if (paragraph.isBlank()) {
            lines += ""
            continue
        }
        val current = StringBuilder()
        // Em sum of [current], accumulated in candidate order.
        var currentEm = 0.0
        var index = 0
        while (index < paragraph.length) {
            // Words are maximal runs outside the Java regex \s set
            // ([ \t\n\x0B\f\r]; \n already split paragraphs), exactly
            // what split(Regex("\\s+")).filter { it.isNotEmpty() }
            // yielded, without compiling a regex per paragraph.
            while (index < paragraph.length && paragraph[index].isPrintSpace()) index++
            if (index >= paragraph.length) break
            val wordStart = index
            while (index < paragraph.length && !paragraph[index].isPrintSpace()) index++
            val wordEnd = index
            var candidateEm = currentEm
            if (current.isNotEmpty()) candidateEm += additive.charEm(' ')
            for (i in wordStart until wordEnd) {
                candidateEm += additive.charEm(paragraph[i])
            }
            when {
                candidateEm * scale <= maxWidthPt -> {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(paragraph, wordStart, wordEnd)
                    currentEm = candidateEm
                }
                current.isNotEmpty() -> {
                    lines += current.toString()
                    current.setLength(0)
                    currentEm = splitLongWordApprox(
                        paragraph, wordStart, wordEnd, maxWidthPt, scale,
                        additive, lines, current,
                    )
                }
                else -> currentEm = splitLongWordApprox(
                    paragraph, wordStart, wordEnd, maxWidthPt, scale,
                    additive, lines, current,
                )
            }
        }
        if (current.isNotEmpty() || lines.isEmpty()) lines += current.toString()
    }
    return lines
}

/** The Java regex `\s` set, for word scanning in [wrapText]. */
private fun Char.isPrintSpace(): Boolean =
    this == ' ' || this == '\t' || this == '\n' ||
        this == '\u000B' || this == '\u000C' || this == '\r'

/**
 * Hard-split the word at [start]..[end] of [paragraph] for an
 * [AdditiveTextMeasurer]: full chunks go to [lines], the remainder is
 * appended to [current] and its em sum returned. Each chunk is
 * found by accumulating em left to right until the bound is
 * exceeded — the same sums, in the same order, that measuring
 * shrinking prefixes produced, so cuts are identical (including
 * the one-character floor when a single glyph exceeds the bound).
 */
private fun splitLongWordApprox(
    paragraph: String,
    start: Int,
    end: Int,
    maxWidthPt: Double,
    scale: Double,
    additive: AdditiveTextMeasurer,
    lines: MutableList<String>,
    current: StringBuilder,
): Double {
    var chunkStart = start
    while (true) {
        var em = 0.0
        var cut = chunkStart
        while (cut < end) {
            val nextEm = em + additive.charEm(paragraph[cut])
            if (nextEm * scale > maxWidthPt) break
            em = nextEm
            cut++
        }
        if (cut == end) {
            // The whole remainder fits: it becomes the current line.
            current.append(paragraph, chunkStart, end)
            return em
        }
        // [cut] is the first index that does not fit; the chunk is
        // everything before it, floored at one character.
        val chunkEnd = max(cut, chunkStart + 1)
        lines += paragraph.substring(chunkStart, chunkEnd)
        chunkStart = chunkEnd
    }
}

private fun wrapTextMeasured(
    text: String,
    maxWidthPt: Double,
    fontSizePt: Double,
    bold: Boolean,
    serif: Boolean,
    measurer: PrintTextMeasurer,
): List<String> {
    val lines = mutableListOf<String>()
    for (paragraph in text.split("\n")) {
        if (paragraph.isBlank()) {
            lines += ""
            continue
        }
        var current = ""
        for (word in paragraph.split(WHITESPACE_RUN).filter { it.isNotEmpty() }) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            when {
                measurer.widthPt(candidate, fontSizePt, bold, serif) <= maxWidthPt ->
                    current = candidate
                current.isNotEmpty() -> {
                    lines += current
                    current = splitLongWord(word, maxWidthPt, fontSizePt, bold, serif, measurer, lines)
                }
                else -> current = splitLongWord(
                    word, maxWidthPt, fontSizePt, bold, serif, measurer, lines,
                )
            }
        }
        if (current.isNotEmpty() || lines.isEmpty()) lines += current
    }
    return lines
}

private val WHITESPACE_RUN = Regex("\\s+")

private fun splitLongWord(
    word: String,
    maxWidthPt: Double,
    fontSizePt: Double,
    bold: Boolean,
    serif: Boolean,
    measurer: PrintTextMeasurer,
    lines: MutableList<String>,
): String {
    if (measurer.widthPt(word, fontSizePt, bold, serif) <= maxWidthPt) return word
    var rest = word
    while (rest.isNotEmpty() &&
        measurer.widthPt(rest, fontSizePt, bold, serif) > maxWidthPt
    ) {
        var cut = rest.length - 1
        while (cut > 1 &&
            measurer.widthPt(rest.substring(0, cut), fontSizePt, bold, serif) > maxWidthPt
        ) {
            cut--
        }
        lines += rest.substring(0, cut)
        rest = rest.substring(cut)
    }
    return rest
}

/** One run of a wrapped rich line, with its measured width. */
internal data class RichLineRun(
    val text: String,
    val code: Boolean,
    val widthPt: Double,
)

/**
 * Word-wrap [text] like [wrapText], keeping inline code spans
 * as mono runs: code segments measure at the 0.6em courier
 * advance (a caller-injected measurer owns its widths, as for
 * fenced code) whatever the document face, so a line holding
 * `iiii` in code wraps where Courier actually ends, not where
 * proportional measurement guessed. Spacing inside a code span
 * is verbatim — `` `a  b` `` keeps both spaces and their mono
 * width, and a break may fall at a code space, consuming it
 * like a prose break. Prose spacing normalises exactly as
 * [wrapText] does, and text with no code span delegates to
 * [wrapText] so plain pagination is unchanged. A word wider
 * than the column hard-splits by character, code segments and
 * all, so a long identifier in backticks cannot overflow.
 */
internal fun wrapPrintText(
    text: PrintText,
    maxWidthPt: Double,
    fontSizePt: Double,
    bold: Boolean,
    serif: Boolean,
    measurer: PrintTextMeasurer = ApproxTextMeasurer,
): List<List<RichLineRun>> {
    if (!text.hasCode) {
        return wrapText(
            text.plainText, maxWidthPt, fontSizePt, bold, serif, measurer,
        ).map { line ->
            if (line.isEmpty()) {
                emptyList()
            } else {
                listOf(
                    RichLineRun(
                        line, code = false,
                        measurer.widthPt(line, fontSizePt, bold, serif),
                    ),
                )
            }
        }
    }
    val codeMeasurer = if (measurer === ApproxTextMeasurer) {
        MonoApproxTextMeasurer
    } else {
        measurer
    }
    fun widthOf(segment: String, code: Boolean): Double =
        (if (code) codeMeasurer else measurer)
            .widthPt(segment, fontSizePt, bold, serif)
    // Paragraphs split on newlines, inside code spans too: a
    // span authored across lines prints as two mono lines.
    val paragraphs = mutableListOf<List<PrintTextRun>>()
    var paragraph = mutableListOf<PrintTextRun>()
    for (run in text.runs) {
        run.text.split("\n").forEachIndexed { index, part ->
            if (index > 0) {
                paragraphs += paragraph
                paragraph = mutableListOf()
            }
            if (part.isNotEmpty()) {
                paragraph += PrintTextRun(part, run.code)
            }
        }
    }
    paragraphs += paragraph
    return paragraphs.flatMap { wrapRichParagraph(it, maxWidthPt, ::widthOf) }
}

/** One word of a rich paragraph: segments plus the separator
 * that preceded it (verbatim when it holds a code space, one
 * plain space otherwise). */
private data class RichWord(
    val segments: List<PrintTextRun>,
    val separatorBefore: List<PrintTextRun>,
)

private fun wrapRichParagraph(
    paragraph: List<PrintTextRun>,
    maxWidthPt: Double,
    widthOf: (String, Boolean) -> Double,
): List<List<RichLineRun>> {
    // Tokenise into words: maximal non-whitespace runs, which
    // may span plain/code boundaries (`foo`bar`baz` is one
    // word), with the whitespace before each word kept apart.
    val words = mutableListOf<RichWord>()
    var separator = mutableListOf<PrintTextRun>()
    var word = mutableListOf<PrintTextRun>()
    fun flushWord() {
        if (word.isEmpty()) return
        val keptSeparator = if (separator.any { it.code }) {
            PrintText.of(separator).runs
        } else if (separator.isEmpty()) {
            emptyList()
        } else {
            listOf(PrintTextRun(" "))
        }
        words += RichWord(PrintText.of(word).runs, keptSeparator)
        word = mutableListOf()
        separator = mutableListOf()
    }
    for (run in paragraph) {
        var index = 0
        while (index < run.text.length) {
            val space = run.text[index].isPrintSpace()
            var end = index
            while (end < run.text.length &&
                run.text[end].isPrintSpace() == space
            ) {
                end++
            }
            val chunk = PrintTextRun(
                run.text.substring(index, end), run.code,
            )
            if (space) {
                flushWord()
                separator += chunk
            } else {
                word += chunk
            }
            index = end
        }
    }
    flushWord()
    if (words.isEmpty()) return listOf(emptyList())

    fun segmentsWidth(segments: List<PrintTextRun>): Double =
        segments.sumOf { widthOf(it.text, it.code) }
    fun lineRuns(lineWords: List<RichWord>): List<RichLineRun> {
        val segments = mutableListOf<PrintTextRun>()
        lineWords.forEachIndexed { index, richWord ->
            if (index > 0) segments += richWord.separatorBefore
            segments += richWord.segments
        }
        return PrintText.of(segments).runs.map { run ->
            RichLineRun(run.text, run.code, widthOf(run.text, run.code))
        }
    }

    val lines = mutableListOf<List<RichLineRun>>()
    var lineWords = mutableListOf<RichWord>()
    var lineWidth = 0.0
    fun emitLine() {
        if (lineWords.isEmpty()) return
        lines += lineRuns(lineWords)
        lineWords = mutableListOf()
        lineWidth = 0.0
    }
    // Hard-split a word wider than the column by character,
    // full chunks as their own lines; the remainder stays as
    // the current line so following words can join it.
    fun placeOversized(richWord: RichWord) {
        var chunk = mutableListOf<PrintTextRun>()
        var chunkWidth = 0.0
        fun emitChunk() {
            if (chunk.isEmpty()) return
            lines += PrintText.of(chunk).runs.map { run ->
                RichLineRun(run.text, run.code, widthOf(run.text, run.code))
            }
            chunk = mutableListOf()
            chunkWidth = 0.0
        }
        for (segment in richWord.segments) {
            for (char in segment.text) {
                val charWidth = widthOf(char.toString(), segment.code)
                if (chunk.isNotEmpty() &&
                    chunkWidth + charWidth > maxWidthPt
                ) {
                    emitChunk()
                }
                chunk += PrintTextRun(char.toString(), segment.code)
                chunkWidth += charWidth
            }
        }
        lineWords = mutableListOf(
            RichWord(PrintText.of(chunk).runs, emptyList()),
        )
        lineWidth = chunkWidth
    }
    for (richWord in words) {
        val wordWidth = segmentsWidth(richWord.segments)
        val separatorWidth = if (lineWords.isEmpty()) {
            0.0
        } else {
            segmentsWidth(richWord.separatorBefore)
        }
        when {
            lineWidth + separatorWidth + wordWidth <= maxWidthPt -> {
                lineWords += richWord
                lineWidth += separatorWidth + wordWidth
            }
            wordWidth <= maxWidthPt -> {
                emitLine()
                lineWords += richWord
                lineWidth = wordWidth
            }
            else -> {
                emitLine()
                placeOversized(richWord)
            }
        }
    }
    emitLine()
    return lines.ifEmpty { listOf(emptyList()) }
}

object PrintPaginator {
    private data class FlowItem(
        val heightPt: Double,
        val keepWithNext: Boolean = false,
        val keepTogether: Boolean = false,
        val pageBreakBefore: Boolean = false,
        /**
         * Spans both columns in two-column mode (#114): compact
         * cover, exam header and level-1 section headings stay
         * full-width while the flow below them columns.
         */
        val fullWidth: Boolean = false,
        /**
         * Table header lines redrawn when this item starts a new
         * column/page (#102: headers repeat, rows never clip).
         */
        val repeatHeader: List<FlowItem> = emptyList(),
        val draw: (xPt: Double, yPt: Double, widthPt: Double, page: PageBuilder) -> Unit,
    )

    private class PageBuilder(val geometry: PaperGeometry, val isCover: Boolean = false) {
        val texts = mutableListOf<PlacedText>()
        val rects = mutableListOf<PlacedRect>()
        val rules = mutableListOf<PlacedRule>()
        val images = mutableListOf<PlacedImage>()
    }

    /**
     * Place one wrapped rich line as a [PlacedText] per run:
     * code runs carry `mono` (Courier/Consolas/monospace on
     * every surface) and stay upright, as fenced code does,
     * while prose runs keep the line's italic. Runs sit at
     * their measured offsets — the widths [wrapPrintText]
     * priced them at — so the mono segment starts exactly
     * where the prose before it ends. Each run's box runs to
     * the line end, so preview measuring cannot wrap a run
     * whose real face is a hair wider than the approximation.
     */
    private fun placeRichLine(
        page: PageBuilder,
        runs: List<RichLineRun>,
        xPt: Double,
        yPt: Double,
        widthPt: Double,
        fontSizePt: Double,
        bold: Boolean = false,
        italic: Boolean = false,
        align: PlacedAlign = PlacedAlign.LEFT,
        colorHex: String = PrintPalette.INK,
    ) {
        if (runs.isEmpty()) {
            page.texts += PlacedText(
                "", xPt, yPt, widthPt, fontSizePt,
                bold = bold, italic = italic,
                align = align, colorHex = colorHex,
            )
            return
        }
        val totalWidth = runs.sumOf { it.widthPt }
        var offset = when (align) {
            PlacedAlign.LEFT -> 0.0
            PlacedAlign.CENTER -> (widthPt - totalWidth) / 2
            PlacedAlign.RIGHT -> widthPt - totalWidth
        }
        for (run in runs) {
            page.texts += PlacedText(
                text = run.text,
                xPt = xPt + offset,
                yPt = yPt,
                widthPt = max(0.0, widthPt - offset),
                fontSizePt = fontSizePt,
                bold = bold,
                italic = if (run.code) false else italic,
                align = PlacedAlign.LEFT,
                colorHex = colorHex,
                mono = run.code,
            )
            offset += run.widthPt
        }
    }

    /**
     * Paginate [document]. [images] holds the prepared raster per
     * image source (see `PrintImages.kt`): a prepared source lays
     * out as a real figure at its aspect ratio, a source in
     * [pendingImageSources] reserves a figure box while it loads
     * (preview), and any other image source lays out as a labelled
     * placeholder figure — the export fallback when a fetch/decode
     * failed, so the sheet never silently loses the image.
     */
    fun paginate(
        document: PrintDocument,
        options: PrintOptions,
        measurer: PrintTextMeasurer = ApproxTextMeasurer,
        images: Map<String, PreparedPrintImage> = emptyMap(),
        pendingImageSources: Set<String> = emptySet(),
    ): List<PrintPage> {
        val geometry = options.geometry()
        val theme = options.effectiveDocTheme(document.themeId)
        val accent = options.effectiveAccentHex(document.themeId)
        val serif = options.typeface == PaperTypeface.SERIF ||
            (options.typeface == PaperTypeface.THEME &&
                theme.typeface == PaperTypeface.SERIF)
        val mono = options.typeface == PaperTypeface.MONO ||
            (options.typeface == PaperTypeface.THEME &&
                theme.typeface == PaperTypeface.MONO)
        // A mono face must be measured at its fixed advance, not
        // proportionally, or every line overflows its column. A
        // caller-injected measurer owns its own measurement.
        val effectiveMeasurer =
            if (mono && measurer === ApproxTextMeasurer) {
                MonoApproxTextMeasurer
            } else {
                measurer
            }

        // Flashcard sheets (#116): in flashcard mode the cards are
        // cut cards on an N-up grid — fronts sheet, then its
        // mirrored backs sheet — not flowing text, and the flowing
        // columns option does not apply (#114). Non-card blocks
        // (deck description, the empty-pool explanation) still flow
        // first so nothing is silently dropped; with no leading
        // blocks there is no cover page, so front/back sheet pairs
        // stay adjacent for duplex printing.
        val cards = document.blocks.filterIsInstance<PrintBlock.Flashcard>()
        if (document.kind == PrintDocumentKind.DECK &&
            options.deckPrintMode == DeckPrintMode.FLASHCARDS &&
            cards.isNotEmpty()
        ) {
            val leading = document.blocks.filter {
                it !is PrintBlock.Flashcard
            }
            val builders = mutableListOf<PageBuilder>()
            if (leading.isNotEmpty()) {
                builders += flowPages(
                    document.copy(blocks = leading),
                    options, geometry, effectiveMeasurer, serif, theme, accent,
                    images, pendingImageSources,
                )
            }
            builders += flashcardSheets(
                cards, options, geometry, effectiveMeasurer, serif, theme, accent,
                images,
            )
            return finishPages(
                builders, document, options, geometry, theme, accent,
            )
        }

        val builders = flowPages(
            document, options, geometry, effectiveMeasurer, serif, theme, accent,
            images, pendingImageSources,
        )
        return finishPages(
            builders, document, options, geometry, theme, accent,
        )
    }

    /** Flowing-document pagination (every subdivision but flashcards). */
    private fun flowPages(
        document: PrintDocument,
        options: PrintOptions,
        geometry: PaperGeometry,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        theme: PrintDocTheme,
        accent: String,
        images: Map<String, PreparedPrintImage>,
        pendingImageSources: Set<String>,
    ): List<PageBuilder> {
        val pages = mutableListOf<PageBuilder>()

        if (options.includeCover && options.coverAsPage) {
            pages += coverPage(
                document, options, geometry, measurer, serif, theme, accent,
            )
        }

        val headerReserve = if (options.runningHeader) 26.0 else 0.0
        val footerReserve = if (options.footerStyle.name != "NONE") 22.0 else 0.0
        val columnWidth = options.columnWidthPt(geometry)
        val columnHeight = geometry.contentHeightPt - headerReserve - footerReserve
        val contentTop = geometry.marginTopPt + headerReserve
        val columnBottom = contentTop + columnHeight
        val columns = options.columnCount

        var page = PageBuilder(geometry)
        pages += page
        var column = 0
        var cursorY = contentTop
        // Top of the current column band: full-width items (compact
        // cover, exam header, level-1 headings in two-column mode,
        // #114) span both columns and push the band below them.
        var flowTop = contentTop

        fun columnX(): Double = geometry.marginLeftPt +
            column * (columnWidth + PrintOptions.COLUMN_GAP_PT)

        fun advanceColumnOrPage() {
            if (column + 1 < columns) {
                column++
            } else {
                column = 0
                page = PageBuilder(geometry)
                pages += page
                flowTop = contentTop
            }
            cursorY = flowTop
        }

        fun advancePage() {
            column = columns - 1
            advanceColumnOrPage()
        }

        val items = flowItems(
            document, options, columnWidth, geometry.contentWidthPt,
            columnHeight, measurer, serif, theme, accent,
            images, pendingImageSources,
        )
        var index = 0
        while (index < items.size) {
            val item = items[index]
            if (item.pageBreakBefore) {
                // No blank page at the very start of the flow.
                val atStart = page.texts.isEmpty() && page.rects.isEmpty() &&
                    page.images.isEmpty() && column == 0
                if (!atStart) {
                    advancePage()
                }
                index++
                continue
            }
            // Keep-with-next: heading + first line of the next item.
            val needed = if (item.keepWithNext && index + 1 < items.size) {
                item.heightPt + minOf(items[index + 1].heightPt, options.bodyPt * 2.2)
            } else {
                item.heightPt
            }
            if (item.fullWidth && columns == 2) {
                // A full-width band can only start in the first
                // column; from the second column (or when it cannot
                // fit above the footer) it opens the next page.
                val fitsHere = column == 0 &&
                    (needed <= columnBottom - cursorY ||
                        cursorY <= contentTop + 0.5)
                if (!fitsHere) {
                    advancePage()
                    continue
                }
                item.draw(
                    geometry.marginLeftPt, cursorY,
                    geometry.contentWidthPt, page,
                )
                cursorY += item.heightPt
                flowTop = cursorY
                index++
                continue
            }
            val remaining = columnBottom - cursorY
            val fits = needed <= remaining || cursorY <= flowTop + 0.5
            if (!fits) {
                advanceColumnOrPage()
                // Continued table: repeat its header at the top of the
                // new column/page before the row that overflowed.
                for (headerItem in item.repeatHeader) {
                    headerItem.draw(columnX(), cursorY, columnWidth, page)
                    cursorY += headerItem.heightPt
                }
                continue
            }
            item.draw(columnX(), cursorY, columnWidth, page)
            cursorY += item.heightPt
            index++
        }

        // Drop empty flow pages (a cover-only document keeps its cover).
        val nonEmpty = pages.filter { builder ->
            builder.isCover || builder.texts.isNotEmpty() ||
                builder.rects.isNotEmpty() || builder.rules.isNotEmpty() ||
                builder.images.isNotEmpty()
        }
        return nonEmpty.ifEmpty { pages.take(1) }
    }

    /**
     * N-up flashcard sheets (#116): chunks of the effective
     * cards-per-page, each chunk a fronts sheet followed by its
     * mirrored backs sheet (long-edge duplex), cut guides on every
     * occupied cell. Header/footer reserves match the flowing
     * layout so the grid geometry is identical on both sides.
     */
    private fun flashcardSheets(
        cards: List<PrintBlock.Flashcard>,
        options: PrintOptions,
        geometry: PaperGeometry,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        theme: PrintDocTheme,
        accent: String,
        images: Map<String, PreparedPrintImage> = emptyMap(),
    ): List<PageBuilder> {
        val perPage = options.effectiveCardsPerPage()
        val (sheetWmm, sheetHmm) = options.sheetSizeMm()
        val grid = FlashcardSheetLayout.multiCardGrid(
            perPage, sheetWmm, sheetHmm,
        )
        val landscape = geometry.widthPt > geometry.heightPt
        val headerReserve = if (options.runningHeader) 26.0 else 0.0
        val footerReserve = if (options.footerStyle.name != "NONE") 22.0 else 0.0
        val gridX = geometry.marginLeftPt
        val gridY = geometry.marginTopPt + headerReserve
        val cellWidth = geometry.contentWidthPt / grid.cols
        val cellHeight = (geometry.contentHeightPt -
            headerReserve - footerReserve) / grid.rows
        val friendly = options.printStyle.name == "FRIENDLY"

        fun drawCell(
            page: PageBuilder,
            cellIndex: Int,
            text: PrintText,
            bold: Boolean,
            cardNumber: Int,
            figures: List<PrintBlock.Image> = emptyList(),
        ) {
            val col = cellIndex % grid.cols
            val row = cellIndex / grid.cols
            val x = gridX + col * cellWidth
            val y = gridY + row * cellHeight
            page.rects += PlacedRect(
                x, y, cellWidth, cellHeight,
                fillHex = if (friendly) null else theme.washHex,
                strokeHex = theme.borderHex,
            )
            val inset = minOf(12.0, cellWidth / 6, cellHeight / 6)
            val textWidth = max(24.0, cellWidth - inset * 2)
            // Shrink to fit the cell (web shrink-to-fit); only when
            // even the floor size overflows does the last line clip
            // with an ellipsis instead of spilling over the guide.
            // Figures (prompt/option on the front, answer on
            // the back) share the cell under the text:
            // reserve up to 42% of the cell for them and shrink
            // the text into what remains, so neither spills over
            // the cut guide.
            val figureAreaHeight = if (figures.isEmpty()) {
                0.0
            } else {
                minOf(
                    cellHeight * 0.42,
                    max(0.0, cellHeight - inset * 2 - 14.0 - 28.0),
                )
            }
            var fontSize = options.bodyPt * if (bold) 1.05 else 1.0
            var lines = wrapPrintText(
                text, textWidth, fontSize, bold, serif, measurer,
            )
            fun fits(size: Double, wrapped: List<List<RichLineRun>>): Boolean =
                wrapped.size * size * 1.35 <=
                    cellHeight - inset * 2 - 14.0 - figureAreaHeight
            while (!fits(fontSize, lines) && fontSize > 7.0) {
                fontSize = max(7.0, fontSize - 0.5)
                lines = wrapPrintText(
                    text, textWidth, fontSize, bold, serif, measurer,
                )
            }
            val lineHeight = fontSize * 1.35
            val maxLines = max(
                1,
                ((cellHeight - inset * 2 - 14.0 - figureAreaHeight) /
                    lineHeight).toInt(),
            )
            val shown = if (lines.size > maxLines) {
                lines.take(maxLines).toMutableList().also { clipped ->
                    clipped[clipped.lastIndex] =
                        clipped[clipped.lastIndex] + RichLineRun(
                            " …", code = false,
                            measurer.widthPt(
                                " …", fontSize, bold, serif,
                            ),
                        )
                }
            } else {
                lines
            }
            shown.forEachIndexed { lineIndex, line ->
                placeRichLine(
                    page, line,
                    xPt = x + inset,
                    yPt = y + inset + lineIndex * lineHeight,
                    widthPt = textWidth,
                    fontSizePt = fontSize,
                    bold = bold,
                )
            }
            if (figures.isNotEmpty() && figureAreaHeight > 8.0) {
                val slotHeight = figureAreaHeight / figures.size
                var figureY = y + inset + shown.size * lineHeight + 4.0
                for (figure in figures) {
                    val prepared = images[figure.source]
                    val (figureWidth, figureHeight) = if (prepared != null) {
                        fitImageDisplayPt(
                            prepared.widthPx, prepared.heightPx,
                            textWidth, max(8.0, slotHeight - 4.0),
                        ).let { (w, h) ->
                            // fitImageDisplayPt never upscales past
                            // natural size; a small prompt figure
                            // still centres in its slot.
                            w to h
                        }
                    } else {
                        minOf(textWidth, 288.0) to
                            max(8.0, slotHeight - 4.0)
                    }
                    val figureX = x + inset +
                        (textWidth - figureWidth) / 2
                    if (prepared != null) {
                        page.images += PlacedImage(
                            source = figure.source,
                            xPt = figureX,
                            yPt = figureY,
                            widthPt = figureWidth,
                            heightPt = figureHeight,
                            alt = figure.alt,
                        )
                        page.rects += PlacedRect(
                            figureX, figureY, figureWidth, figureHeight,
                            strokeHex = theme.borderHex,
                        )
                    } else {
                        page.rects += PlacedRect(
                            figureX, figureY, figureWidth, figureHeight,
                            fillHex = if (friendly) null else theme.paperHex,
                            strokeHex = theme.borderHex,
                        )
                        // Pending (preview) and failed (export)
                        // share the labelled placeholder in-cell.
                        page.texts += PlacedText(
                            text = "[Image: " +
                                (figure.alt?.takeIf { it.isNotBlank() }
                                    ?: "image") + "]",
                            xPt = figureX,
                            yPt = figureY + max(
                                0.0,
                                (figureHeight - fontSize * 1.35) / 2,
                            ),
                            widthPt = figureWidth,
                            fontSizePt = fontSize,
                            italic = true,
                            align = PlacedAlign.CENTER,
                            // On the wash cell: ink, not muted
                            // (muted-on-wash < 4.5:1 in 7 themes).
                            colorHex = theme.inkHex,
                        )
                    }
                    figureY += slotHeight
                }
            }
            page.texts += PlacedText(
                text = "$cardNumber / ${cards.size}",
                xPt = x + inset,
                yPt = y + cellHeight - inset - 10.0,
                widthPt = textWidth,
                fontSizePt = 8.0,
                // On the wash cell: ink, not muted.
                colorHex = theme.inkHex,
                align = PlacedAlign.RIGHT,
            )
            // Accent tick so fronts and backs read as one set.
            if (!friendly) {
                page.rules += PlacedRule(
                    x + inset, y + inset - 4.0,
                    x + inset + minOf(28.0, textWidth), y + inset - 4.0,
                    colorHex = accent, widthPt = 2.0,
                )
            }
        }

        val builders = mutableListOf<PageBuilder>()
        cards.chunked(perPage).forEachIndexed { chunkIndex, chunk ->
            val fronts = PageBuilder(geometry)
            chunk.forEachIndexed { offset, card ->
                drawCell(
                    fronts, offset, card.front, bold = true,
                    cardNumber = chunkIndex * perPage + offset + 1,
                    figures = card.promptImages + card.frontImages,
                )
            }
            builders += fronts
            val backs = PageBuilder(geometry)
            chunk.forEachIndexed { offset, card ->
                drawCell(
                    backs,
                    FlashcardSheetLayout.mirroredCellIndex(
                        offset, grid, landscape,
                    ),
                    card.back, bold = false,
                    cardNumber = chunkIndex * perPage + offset + 1,
                    figures = card.backImages,
                )
            }
            builders += backs
        }
        return builders
    }

    /** Number the sheets and stamp running header + footer. */
    private fun finishPages(
        builders: List<PageBuilder>,
        document: PrintDocument,
        options: PrintOptions,
        geometry: PaperGeometry,
        theme: PrintDocTheme,
        accent: String,
    ): List<PrintPage> {
        val total = builders.size
        return builders.mapIndexed { i, builder ->
            val texts = builder.texts.toMutableList()
            val rules = builder.rules.toMutableList()
            if (!builder.isCover) {
                if (options.runningHeader) {
                    texts += PlacedText(
                        text = options.effectiveHeaderText(
                            document.headerText,
                        )?.takeIf { it.isNotBlank() } ?: document.title,
                        xPt = geometry.marginLeftPt,
                        yPt = geometry.marginTopPt,
                        widthPt = geometry.contentWidthPt,
                        fontSizePt = 8.5,
                        colorHex = theme.mutedHex,
                        align = if (options.headerAlign == HeaderAlign.CENTER) {
                            PlacedAlign.CENTER
                        } else {
                            PlacedAlign.LEFT
                        },
                    )
                    rules += PlacedRule(
                        geometry.marginLeftPt,
                        geometry.marginTopPt + 16.0,
                        geometry.widthPt - geometry.marginRightPt,
                        geometry.marginTopPt + 16.0,
                        colorHex = accent,
                        widthPt = 1.25,
                    )
                }
                footerText(document, options, i + 1, total)?.let { footer ->
                    texts += PlacedText(
                        text = footer,
                        xPt = geometry.marginLeftPt,
                        yPt = geometry.heightPt - geometry.marginBottomPt - 12.0,
                        widthPt = geometry.contentWidthPt,
                        fontSizePt = 8.5,
                        colorHex = theme.mutedHex,
                        align = PlacedAlign.CENTER,
                    )
                }
            }
            PrintPage(
                number = i + 1,
                totalPages = total,
                geometry = geometry,
                texts = texts,
                rects = builder.rects,
                rules = rules,
                isCover = builder.isCover,
                paperHex = theme.paperHex,
                images = builder.images,
            )
        }
    }

    private fun footerText(
        document: PrintDocument,
        options: PrintOptions,
        page: Int,
        total: Int,
    ): String? = when (options.footerStyle.name) {
        "COUNT" -> "Page $page"
        "OF" -> "Page $page of $total"
        "PLAIN" -> document.footerText ?: document.title
        else -> null
    }

    private fun coverPage(
        document: PrintDocument,
        options: PrintOptions,
        geometry: PaperGeometry,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        theme: PrintDocTheme,
        accent: String,
    ): PageBuilder {
        val builder = PageBuilder(geometry, isCover = true)
        val x = geometry.marginLeftPt
        val width = geometry.contentWidthPt
        var y = geometry.heightPt * 0.30
        val align = if (options.headerAlign == HeaderAlign.CENTER) {
            PlacedAlign.CENTER
        } else {
            PlacedAlign.LEFT
        }
        options.effectiveHeaderText(document.headerText)
            ?.takeIf { it.isNotBlank() }?.let { header ->
                builder.texts += PlacedText(
                    header.uppercase(), x, y, width, 9.5,
                    bold = true, align = align, colorHex = accent,
                )
                y += 22.0
            }
        document.subject?.takeIf { it.isNotBlank() }?.let { subject ->
            builder.texts += PlacedText(
                subject.uppercase(), x, y, width, 11.0,
                bold = true, align = align, colorHex = accent,
            )
            y += 30.0
        }
        val titleSize = max(26.0, options.bodyPt * 2.6)
        for (line in wrapText(document.title, width, titleSize, true, serif, measurer)) {
            builder.texts += PlacedText(
                line, x, y, width, titleSize, bold = true, align = align,
                colorHex = theme.inkHex,
            )
            y += titleSize * 1.18
        }
        y += 10.0
        builder.rules += PlacedRule(
            x, y, x + minOf(width, 120.0), y,
            colorHex = accent, widthPt = 3.0,
        )
        y += 22.0
        document.subtitle?.takeIf { it.isNotBlank() }?.let { subtitle ->
            for (line in wrapText(subtitle, width, 13.0, false, serif, measurer)) {
                builder.texts += PlacedText(
                    line, x, y, width, 13.0, align = align,
                    colorHex = theme.mutedHex,
                )
                y += 19.0
            }
        }
        builder.texts += PlacedText(
            text = "Knowly",
            xPt = x,
            yPt = geometry.heightPt - geometry.marginBottomPt - 16.0,
            widthPt = width,
            fontSizePt = 10.0,
            bold = true,
            align = align,
            colorHex = theme.mutedHex,
        )
        return builder
    }

    // ------------------------------------------------------------ flow items

    private fun flowItems(
        document: PrintDocument,
        options: PrintOptions,
        columnWidth: Double,
        contentWidth: Double,
        columnHeight: Double,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        theme: PrintDocTheme,
        accent: String,
        images: Map<String, PreparedPrintImage>,
        pendingImageSources: Set<String>,
    ): List<FlowItem> {
        val items = mutableListOf<FlowItem>()
        val body = options.bodyPt
        val lineHeight = body * 1.42 * options.spacingFactor
        val gap = body * 0.55 * options.spacingFactor
        val friendly = options.printStyle.name == "FRIENDLY"

        fun textLines(
            text: PrintText,
            fontSize: Double,
            bold: Boolean = false,
            italic: Boolean = false,
            indent: Double = 0.0,
            colorHex: String = theme.inkHex,
            spaceAfter: Double = gap,
            keepWithNext: Boolean = false,
            align: PlacedAlign = PlacedAlign.LEFT,
            fullWidth: Boolean = false,
        ) {
            val lineWidth = if (fullWidth) contentWidth else columnWidth
            val wrapped = wrapPrintText(
                text, lineWidth - indent, fontSize, bold, serif, measurer,
            )
            wrapped.forEachIndexed { i, line ->
                val isLast = i == wrapped.lastIndex
                items += FlowItem(
                    heightPt = fontSize * 1.42 * options.spacingFactor +
                        if (isLast) spaceAfter else 0.0,
                    keepWithNext = keepWithNext && isLast,
                    fullWidth = fullWidth,
                ) { x, y, width, page ->
                    placeRichLine(
                        page, line,
                        xPt = x + indent,
                        yPt = y,
                        widthPt = width - indent,
                        fontSizePt = fontSize,
                        bold = bold,
                        italic = italic,
                        align = align,
                        colorHex = colorHex,
                    )
                }
            }
        }

        // Plain label text (cover, exam header) through the
        // same line flow, document face throughout.
        fun textLines(
            text: String,
            fontSize: Double,
            bold: Boolean = false,
            italic: Boolean = false,
            indent: Double = 0.0,
            colorHex: String = theme.inkHex,
            spaceAfter: Double = gap,
            keepWithNext: Boolean = false,
            align: PlacedAlign = PlacedAlign.LEFT,
            fullWidth: Boolean = false,
        ) = textLines(
            PrintText.plain(text), fontSize, bold, italic, indent,
            colorHex, spaceAfter, keepWithNext, align, fullWidth,
        )

        // Compact cover (not a page) + exam header come first and
        // stay full-width in two-column mode (#114).
        if (options.includeCover && !options.coverAsPage) {
            options.effectiveHeaderText(document.headerText)
                ?.takeIf { it.isNotBlank() }?.let {
                    textLines(
                        it.uppercase(), 9.5, bold = true,
                        colorHex = accent, spaceAfter = 2.0,
                        fullWidth = true,
                    )
                }
            document.subject?.let {
                textLines(
                    it.uppercase(), 9.5, bold = true, colorHex = accent,
                    spaceAfter = 2.0, fullWidth = true,
                )
            }
            textLines(
                document.title, body * 2.0, bold = true,
                spaceAfter = 4.0, fullWidth = true,
            )
            document.subtitle?.let {
                textLines(
                    it, body * 1.05, colorHex = theme.mutedHex,
                    fullWidth = true,
                )
            }
            items += FlowItem(
                heightPt = gap + 6.0, fullWidth = true,
            ) { x, y, width, page ->
                page.rules += PlacedRule(
                    x, y + 2.0, x + minOf(width, 120.0), y + 2.0,
                    colorHex = accent, widthPt = 2.5,
                )
            }
        }
        document.examHeader?.let { header ->
            if (header.showNameLines) {
                val fields = listOf(
                    "Name" to header.studentName,
                    "Class / Section" to header.studentClass,
                    "Date" to header.date,
                )
                for ((label, value) in fields) {
                    items += FlowItem(
                        heightPt = lineHeight + gap, fullWidth = true,
                    ) { x, y, width, page ->
                        page.texts += PlacedText(
                            "$label:", x, y, 110.0, body, bold = true,
                        )
                        if (value.isNotBlank()) {
                            page.texts += PlacedText(value, x + 116.0, y, width - 116.0, body)
                        }
                        page.rules += PlacedRule(
                            x + 116.0, y + body + 4.0, x + width, y + body + 4.0,
                        )
                    }
                }
            }
            val meta = listOfNotNull(
                header.totalPoints?.let { "Total: ${formatPoints(it)} points" },
                header.timeLimitMinutes?.let { "Time: ${formatPoints(it)} minutes" },
            )
            if (meta.isNotEmpty()) {
                textLines(
                    meta.joinToString(" · "), body, bold = true,
                    fullWidth = true,
                )
            }
            header.instructions?.takeIf { it.isNotBlank() }?.let {
                textLines(it, body, italic = true, fullWidth = true)
            }
        }

        for (block in document.blocks) {
            when (block) {
                is PrintBlock.Heading -> {
                    val size = when (block.level) {
                        1 -> body * 1.55
                        2 -> body * 1.3
                        else -> body * 1.12
                    }
                    textLines(
                        block.text, size, bold = true,
                        colorHex = if (friendly) theme.inkHex else accent,
                        spaceAfter = gap * 0.8,
                        keepWithNext = true,
                        // Section headings stay full-width while the
                        // questions/lesson below them column (#114).
                        fullWidth = block.level == 1,
                    )
                }
                is PrintBlock.Paragraph ->
                    textLines(block.text, body, italic = block.italic)
                is PrintBlock.Bullet -> {
                    val baseIndent = 16.0 + block.level * 18.0
                    // A renumbered marker (`10.`) is wider than
                    // the 12pt bullet slot; push the text right
                    // so the number never runs into it (the
                    // reader reserves a 28dp marker column).
                    val marker = block.marker
                    val markerWidth = marker?.let {
                        measurer.widthPt(it, body, true, serif)
                    } ?: 0.0
                    val indent = baseIndent +
                        max(0.0, markerWidth + 6.0 - 12.0)
                    val wrapped = wrapPrintText(
                        block.text, columnWidth - indent - 12.0,
                        body, false, serif, measurer,
                    )
                    wrapped.forEachIndexed { i, line ->
                        items += FlowItem(
                            heightPt = lineHeight + if (i == wrapped.lastIndex) gap * 0.5 else 0.0,
                        ) { x, y, _, page ->
                            if (i == 0) {
                                page.texts += PlacedText(
                                    marker ?: "•",
                                    x + indent - 12.0 -
                                        max(0.0, markerWidth + 6.0 - 12.0),
                                    y,
                                    max(12.0, markerWidth + 6.0),
                                    body,
                                    // Reader markers are always bold
                                    // in the primary colour (ReaderText
                                    // ListBlock), numbered or plain
                                    // bullet alike; bold also keeps the
                                    // marker out of the quote restyle
                                    // below, as the reader sets it.
                                    bold = true,
                                    colorHex = accent,
                                )
                            }
                            placeRichLine(
                                page, line,
                                xPt = x + indent, yPt = y,
                                widthPt = columnWidth - indent,
                                fontSizePt = body,
                            )
                        }
                    }
                }
                is PrintBlock.Callout -> {
                    // Split per line (#102): an oversized callout flows
                    // across pages instead of clipping past the footer.
                    val titleLines = block.title?.let {
                        wrapPrintText(
                            it, columnWidth - 24.0,
                            body, true, serif, measurer,
                        )
                    } ?: emptyList()
                    val bodyLines = wrapPrintText(
                        block.text, columnWidth - 24.0,
                        body, false, serif, measurer,
                    )
                    val allLines = titleLines.map { it to true } +
                        bodyLines.map { it to false }
                    allLines.forEachIndexed { i, (line, bold) ->
                        val topPad = if (i == 0) 10.0 else 0.0
                        val bottomPad = if (i == allLines.lastIndex) 10.0 + gap else 0.0
                        val height = lineHeight + topPad + bottomPad
                        items += FlowItem(heightPt = height) { x, y, width, page ->
                            val boxHeight = height -
                                if (i == allLines.lastIndex) gap else 0.0
                            if (!friendly) {
                                page.rects += PlacedRect(
                                    x, y, width, boxHeight,
                                    fillHex = theme.washHex,
                                    strokeHex = accent,
                                )
                            } else {
                                page.rules += PlacedRule(
                                    x, y, x, y + boxHeight,
                                    colorHex = accent, widthPt = 2.5,
                                )
                            }
                            placeRichLine(
                                page, line,
                                xPt = x + 12.0, yPt = y + topPad,
                                widthPt = width - 24.0,
                                fontSizePt = body,
                                bold = bold,
                            )
                        }
                    }
                }
                is PrintBlock.Quote -> {
                    // Structured quote (reader MdNode.Quote):
                    // children flow at the reduced width behind
                    // an accent bar, italic and muted as the
                    // reader sets them, recursively — a nested
                    // quote indents again. Each child flow item
                    // keeps its height/keep rules (table header
                    // repeats included) so a long quoted list or
                    // table still splits across pages; only the
                    // full-width claim is dropped, a quoted
                    // level-1 heading stays inside the quote.
                    val quoteIndent = 18.0
                    fun quoted(item: FlowItem): FlowItem = item.copy(
                        fullWidth = false,
                        repeatHeader = item.repeatHeader.map(::quoted),
                    ) { x, y, width, page ->
                        page.rules += PlacedRule(
                            x + 2.0, y, x + 2.0, y + item.heightPt,
                            colorHex = accent, widthPt = 2.5,
                        )
                        val textStart = page.texts.size
                        val rectStart = page.rects.size
                        item.draw(
                            x + quoteIndent, y,
                            width - quoteIndent, page,
                        )
                        // Reader quote style (ReaderText
                        // MdNode.Quote): children print italic
                        // in the muted colour, not upright ink
                        // like the body around them. Bold runs
                        // keep their own look — headings (the
                        // reader's heading style overrides the
                        // quote italic), bullet markers and
                        // table headers stay accent/bold — and
                        // mono code keeps the foreground, as in
                        // the reader. Muted is only guaranteed
                        // 4.5:1 on the paper, not on the wash
                        // (see PrintContrastTest), so text
                        // sitting on a wash box drawn with it
                        // (callout / display-math / figure
                        // placeholder) turns italic but keeps
                        // its ink. Idempotent, so a nested
                        // quote restyling twice is harmless.
                        val washRects = page.rects
                            .subList(rectStart, page.rects.size)
                            .filter { it.fillHex == theme.washHex }
                        for (index in textStart until page.texts.size) {
                            val text = page.texts[index]
                            if (text.bold || text.mono) continue
                            val onWash = washRects.any { rect ->
                                text.xPt >= rect.xPt &&
                                    text.xPt < rect.xPt + rect.widthPt &&
                                    text.yPt >= rect.yPt &&
                                    text.yPt < rect.yPt + rect.heightPt
                            }
                            val inkColoured =
                                text.colorHex == theme.inkHex ||
                                    text.colorHex == PrintPalette.INK
                            page.texts[index] = text.copy(
                                italic = true,
                                colorHex = if (inkColoured && !onWash) {
                                    theme.mutedHex
                                } else {
                                    text.colorHex
                                },
                            )
                        }
                    }
                    items += flowItems(
                        document.copy(
                            blocks = block.children,
                            examHeader = null,
                        ),
                        options.copy(includeCover = false),
                        columnWidth - quoteIndent,
                        columnWidth - quoteIndent,
                        columnHeight,
                        measurer, serif, theme, accent,
                        images, pendingImageSources,
                    ).map(::quoted)
                }
                is PrintBlock.DisplayMath -> {
                    // Centred formula in a wash box (reader
                    // MathBlock), split per line like callouts
                    // so a multi-line derivation flows. The
                    // latex prints verbatim here; vector PDF
                    // reads it as glyph text, as inline math.
                    val size = body * 1.12
                    val mathLines = block.latex.split("\n")
                        .flatMap { line ->
                            wrapText(
                                line, columnWidth - 24.0, size,
                                false, serif, measurer,
                            )
                        }
                    mathLines.forEachIndexed { i, line ->
                        val topPad = if (i == 0) 10.0 else 0.0
                        val bottomPad =
                            if (i == mathLines.lastIndex) {
                                10.0 + gap
                            } else {
                                0.0
                            }
                        val height = size * 1.42 *
                            options.spacingFactor + topPad + bottomPad
                        items += FlowItem(heightPt = height) { x, y, width, page ->
                            page.rects += PlacedRect(
                                x, y, width,
                                height - if (i == mathLines.lastIndex) {
                                    gap
                                } else {
                                    0.0
                                },
                                fillHex = if (friendly) {
                                    null
                                } else {
                                    theme.washHex
                                },
                                strokeHex = theme.borderHex,
                            )
                            page.texts += PlacedText(
                                line, x + 12.0, y + topPad,
                                width - 24.0, size,
                                align = PlacedAlign.CENTER,
                            )
                        }
                    }
                }
                is PrintBlock.Code -> {
                    // Verbatim lines in a wash box (reader code
                    // block), split per line like callouts so a
                    // long listing flows across pages. Leading
                    // indentation is placed, not wrapped away:
                    // wrapText collapses spaces, so the indent
                    // becomes an x offset (capped so a deeply
                    // indented line still has room to wrap) and
                    // the remainder chunks by character width,
                    // preserving internal spacing (`"a  b"` in a
                    // string literal stays two spaces). Tabs
                    // expand to four spaces — a raw tab has no
                    // reliable glyph advance on paper. Code is
                    // monospace whatever the document face (the
                    // reader's mono style), so chunks measure at
                    // the 0.6em courier advance — proportional
                    // measurement priced `i` at ~0.3em and the
                    // Courier line then overflowed its box. A
                    // caller-injected measurer owns its widths.
                    val codeMeasurer =
                        if (measurer === ApproxTextMeasurer) {
                            MonoApproxTextMeasurer
                        } else {
                            measurer
                        }
                    val rendered = block.code.split("\n")
                        .flatMap { raw ->
                            val expanded = raw.replace("\t", "    ")
                            val indentSpaces = expanded
                                .takeWhile { it == ' ' }.length
                            val indentPt = minOf(
                                indentSpaces * body * 0.6,
                                (columnWidth - 24.0) / 2.0,
                            ).coerceAtLeast(0.0)
                            val content = expanded
                                .substring(indentSpaces).trimEnd()
                            val maxWidth =
                                columnWidth - 24.0 - indentPt
                            val chunks = mutableListOf<String>()
                            val chunk = StringBuilder()
                            var chunkWidth = 0.0
                            for (char in content) {
                                val charWidth = codeMeasurer.widthPt(
                                    char.toString(), body, false, serif,
                                )
                                if (chunk.isNotEmpty() &&
                                    chunkWidth + charWidth > maxWidth
                                ) {
                                    chunks += chunk.toString()
                                    chunk.clear()
                                    chunkWidth = 0.0
                                }
                                chunk.append(char)
                                chunkWidth += charWidth
                            }
                            chunks += chunk.toString()
                            chunks.map { indentPt to it }
                        }
                    rendered.forEachIndexed { i, (indentPt, line) ->
                        val topPad = if (i == 0) 10.0 else 0.0
                        val bottomPad =
                            if (i == rendered.lastIndex) {
                                10.0 + gap
                            } else {
                                0.0
                            }
                        val height = lineHeight + topPad + bottomPad
                        items += FlowItem(heightPt = height) { x, y, width, page ->
                            page.rects += PlacedRect(
                                x, y, width,
                                height - if (i == rendered.lastIndex) {
                                    gap
                                } else {
                                    0.0
                                },
                                fillHex = if (friendly) {
                                    null
                                } else {
                                    theme.washHex
                                },
                                strokeHex = theme.borderHex,
                            )
                            page.texts += PlacedText(
                                line, x + 12.0 + indentPt, y + topPad,
                                width - 24.0 - indentPt, body,
                                mono = true,
                            )
                        }
                    }
                }
                is PrintBlock.Table -> appendTable(items, block, options, columnWidth, measurer, serif, friendly, theme)
                is PrintBlock.QuestionBlock ->
                    appendQuestion(
                        items, block, options, columnWidth, columnHeight,
                        measurer, serif, friendly, theme, accent,
                        images, pendingImageSources,
                    )
                is PrintBlock.AnswerKeyEntry -> {
                    val text = PrintText.plain(
                        "${questionNumberLabel(block.number, options.numberStyle)} ",
                    ) + block.answer +
                        (block.explanation?.let {
                            PrintText.plain(" — ") + it
                        } ?: PrintText.EMPTY)
                    textLines(text, body, spaceAfter = gap * 0.6)
                    // Answer/explanation figures embed under the
                    // entry instead of alt text inline.
                    for (figure in block.answerImages +
                        block.explanationImages
                    ) {
                        appendFigure(
                            items, figure, options, columnWidth,
                            columnHeight, measurer, serif, friendly,
                            theme, images, pendingImageSources,
                            indentPt = 34.0,
                        )
                    }
                }
                is PrintBlock.Flashcard -> {
                    // Split per line (#102) like callouts.
                    val front = wrapPrintText(
                        block.front, columnWidth - 24.0,
                        body * 1.05, true, serif, measurer,
                    )
                    val back = wrapPrintText(
                        block.back, columnWidth - 24.0,
                        body, false, serif, measurer,
                    )
                    fun cardLine(
                        line: List<RichLineRun>,
                        bold: Boolean,
                        size: Double,
                        first: Boolean,
                        last: Boolean,
                    ) {
                        val topPad = if (first) 10.0 else 0.0
                        val bottomPad = if (last) 10.0 + gap else 0.0
                        val height = lineHeight + topPad + bottomPad
                        items += FlowItem(heightPt = height) { x, y, width, page ->
                            page.rects += PlacedRect(
                                x, y, width,
                                height - if (last) gap else 0.0,
                                fillHex = if (friendly) null else theme.washHex,
                                strokeHex = theme.borderHex,
                            )
                            placeRichLine(
                                page, line,
                                xPt = x + 12.0, yPt = y + topPad,
                                widthPt = width - 24.0,
                                fontSizePt = size,
                                bold = bold,
                            )
                        }
                    }
                    front.forEachIndexed { i, line ->
                        cardLine(line, bold = true, size = body * 1.05, first = i == 0, last = false)
                    }
                    for (figure in block.promptImages +
                        block.frontImages
                    ) {
                        appendFigure(
                            items, figure, options, columnWidth,
                            columnHeight, measurer, serif, friendly,
                            theme, images, pendingImageSources,
                            indentPt = 12.0,
                            backgroundHex = if (friendly) {
                                null
                            } else {
                                theme.washHex
                            },
                        )
                    }
                    items += FlowItem(heightPt = 12.0) { x, y, width, page ->
                        page.rects += PlacedRect(
                            x, y, width, 12.0,
                            fillHex = if (friendly) null else theme.washHex,
                            strokeHex = theme.borderHex,
                        )
                        page.rules += PlacedRule(
                            x + 12.0, y + 2.0, x + width - 12.0, y + 2.0,
                        )
                    }
                    back.forEachIndexed { i, line ->
                        cardLine(
                            line, bold = false, size = body, first = false,
                            last = i == back.lastIndex &&
                                block.backImages.isEmpty(),
                        )
                    }
                    for (figure in block.backImages) {
                        appendFigure(
                            items, figure, options, columnWidth,
                            columnHeight, measurer, serif, friendly,
                            theme, images, pendingImageSources,
                            indentPt = 12.0,
                            backgroundHex = if (friendly) {
                                null
                            } else {
                                theme.washHex
                            },
                        )
                    }
                }
                is PrintBlock.Image -> appendFigure(
                    items, block, options, columnWidth, columnHeight,
                    measurer, serif, friendly, theme, images,
                    pendingImageSources,
                )
                is PrintBlock.RuledLines -> {
                    repeat(block.count.coerceIn(0, 60)) {
                        items += FlowItem(heightPt = lineHeight * 1.5) { x, y, width, page ->
                            page.rules += PlacedRule(x, y + lineHeight, x + width, y + lineHeight)
                        }
                    }
                    items += FlowItem(heightPt = gap) { _, _, _, _ -> }
                }
                PrintBlock.Divider -> items += FlowItem(heightPt = gap * 2) { x, y, width, page ->
                    page.rules += PlacedRule(x, y + gap, x + width, y + gap)
                }
                PrintBlock.PageBreak -> items += FlowItem(
                    heightPt = 0.0, pageBreakBefore = true,
                ) { _, _, _, _ -> }
            }
        }
        return items
    }

    /**
     * One figure as a single flow item: web figure rules (centred,
     * break-inside-avoid, max-h-64, hairline border, italic muted
     * caption under it) shared by standalone images, question
     * prompt figures ([indentPt] aligns them under the prompt) and
     * flashcard fronts ([backgroundHex] keeps the card wash behind
     * the figure). A prepared source places a real [PlacedImage];
     * a pending or failed source places the labelled placeholder
     * box, never a silent gap. The height cap also keeps the
     * figure inside one column on small paper.
     */
    private fun appendFigure(
        items: MutableList<FlowItem>,
        block: PrintBlock.Image,
        options: PrintOptions,
        columnWidth: Double,
        columnHeight: Double,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        friendly: Boolean,
        theme: PrintDocTheme,
        images: Map<String, PreparedPrintImage>,
        pendingImageSources: Set<String>,
        indentPt: Double = 0.0,
        backgroundHex: String? = null,
    ) {
        val body = options.bodyPt
        val gap = body * 0.55 * options.spacingFactor
        val availableWidth = max(48.0, columnWidth - indentPt)
        val captionSize = body * 0.85
        val captionLines = block.caption?.takeIf { it.isNotBlank() }
            ?.let {
                wrapText(
                    it, availableWidth, captionSize,
                    false, serif, measurer,
                )
            } ?: emptyList()
        val captionHeight = if (captionLines.isEmpty()) {
            0.0
        } else {
            4.0 + captionLines.size *
                captionSize * 1.42 * options.spacingFactor
        }
        val maxFigureHeight = minOf(
            MAX_IMAGE_DISPLAY_HEIGHT_PT,
            max(36.0, columnHeight - captionHeight - gap),
        )
        val prepared = images[block.source]
        val pending = prepared == null &&
            block.source in pendingImageSources
        val (figureWidth, figureHeight) = when {
            prepared != null -> fitImageDisplayPt(
                prepared.widthPx, prepared.heightPx,
                availableWidth, maxFigureHeight,
            )
            pending -> {
                val w = minOf(availableWidth, 288.0)
                w to minOf(maxFigureHeight, w * 2.0 / 3.0)
            }
            else -> minOf(availableWidth, 288.0) to
                minOf(maxFigureHeight, 72.0)
        }
        val label = block.alt?.takeIf { it.isNotBlank() }
            ?: block.caption?.takeIf { it.isNotBlank() }
            ?: "image"
        items += FlowItem(
            heightPt = figureHeight + captionHeight + gap,
        ) { x, y, width, page ->
            if (backgroundHex != null) {
                page.rects += PlacedRect(
                    x, y, width,
                    figureHeight + captionHeight,
                    fillHex = backgroundHex,
                    strokeHex = theme.borderHex,
                )
            }
            val figureX = x + indentPt +
                (width - indentPt - figureWidth) / 2
            if (prepared != null) {
                page.images += PlacedImage(
                    source = block.source,
                    xPt = figureX,
                    yPt = y,
                    widthPt = figureWidth,
                    heightPt = figureHeight,
                    alt = block.alt,
                )
                page.rects += PlacedRect(
                    figureX, y, figureWidth, figureHeight,
                    strokeHex = theme.borderHex,
                )
            } else {
                // Loading (preview) or failed/absent (export): a
                // labelled figure box on the light paper.
                page.rects += PlacedRect(
                    figureX, y, figureWidth, figureHeight,
                    fillHex = if (friendly) null else theme.washHex,
                    strokeHex = theme.borderHex,
                )
                page.texts += PlacedText(
                    text = "[Image: $label]",
                    xPt = figureX,
                    yPt = y + max(
                        0.0,
                        (figureHeight - body * 1.42) / 2,
                    ),
                    widthPt = figureWidth,
                    fontSizePt = body,
                    italic = true,
                    align = PlacedAlign.CENTER,
                    // On the wash figure box: ink, not muted.
                    colorHex = theme.inkHex,
                )
            }
            captionLines.forEachIndexed { i, line ->
                page.texts += PlacedText(
                    text = line,
                    xPt = x + indentPt,
                    yPt = y + figureHeight + 4.0 + i *
                        captionSize * 1.42 * options.spacingFactor,
                    widthPt = width - indentPt,
                    fontSizePt = captionSize,
                    italic = true,
                    align = PlacedAlign.CENTER,
                    colorHex = theme.mutedHex,
                )
            }
        }
    }

    private fun appendTable(
        items: MutableList<FlowItem>,
        block: PrintBlock.Table,
        options: PrintOptions,
        columnWidth: Double,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        friendly: Boolean,
        theme: PrintDocTheme,
    ) {
        val body = options.bodyPt
        val lineHeight = body * 1.35 * options.spacingFactor
        val hasLabels = block.rowLabels.isNotEmpty()
        val columnCount = max(1, block.columns.size + if (hasLabels) 1 else 0)
        val cellWidth = columnWidth / columnCount
        fun rowItems(
            cells: List<PrintText>,
            bold: Boolean,
            header: Boolean,
            repeatHeader: List<FlowItem> = emptyList(),
        ): List<FlowItem> {
            val wrapped = cells.map {
                wrapPrintText(
                    it, cellWidth - 12.0, body, bold, serif, measurer,
                )
            }
            val lines = max(1, wrapped.maxOfOrNull { it.size } ?: 1)
            // Per-line items (#102): a row taller than a page flows
            // instead of clipping; continuation repeats the header.
            return (0 until lines).map { lineIndex ->
                val topPad = if (lineIndex == 0) 4.0 else 0.0
                val bottomPad = if (lineIndex == lines - 1) 4.0 else 0.0
                val height = lineHeight + topPad + bottomPad
                FlowItem(
                    heightPt = height,
                    keepWithNext = header && lineIndex == lines - 1,
                    repeatHeader = if (header) emptyList() else repeatHeader,
                ) { x, y, width, page ->
                    if (header && !friendly) {
                        page.rects += PlacedRect(x, y, width, height, fillHex = theme.washHex)
                    }
                    if (lineIndex == lines - 1) {
                        page.rules += PlacedRule(x, y + height, x + width, y + height)
                    }
                    wrapped.forEachIndexed { column, cellLines ->
                        cellLines.getOrNull(lineIndex)?.let { line ->
                            placeRichLine(
                                page, line,
                                xPt = x + column * cellWidth + 6.0,
                                yPt = y + topPad,
                                widthPt = cellWidth - 12.0,
                                fontSizePt = body,
                                bold = bold,
                            )
                        }
                    }
                }
            }
        }
        val headerItems = if (block.columns.isNotEmpty()) {
            rowItems(
                (if (hasLabels) {
                    listOf(PrintText.EMPTY)
                } else {
                    emptyList()
                }) + block.columns,
                bold = true, header = true,
            )
        } else {
            emptyList()
        }
        items += headerItems
        block.rows.forEachIndexed { index, row ->
            val cells = (if (hasLabels) {
                listOf(
                    block.rowLabels.getOrElse(index) { PrintText.EMPTY },
                )
            } else {
                emptyList()
            }) + row
            items += rowItems(
                cells, bold = false, header = false, repeatHeader = headerItems,
            )
        }
        items += FlowItem(heightPt = body * 0.55) { _, _, _, _ -> }
    }

    private fun appendQuestion(
        items: MutableList<FlowItem>,
        block: PrintBlock.QuestionBlock,
        options: PrintOptions,
        columnWidth: Double,
        columnHeight: Double,
        measurer: PrintTextMeasurer,
        serif: Boolean,
        friendly: Boolean,
        theme: PrintDocTheme,
        accent: String,
        images: Map<String, PreparedPrintImage>,
        pendingImageSources: Set<String>,
    ) {
        val body = options.bodyPt
        val lineHeight = body * 1.42 * options.spacingFactor
        val gap = body * 0.55 * options.spacingFactor
        val number = questionNumberLabel(block.number, options.numberStyle)
        val numberWidth = 34.0
        val pointsWidth = if (block.points != null) 64.0 else 0.0
        val promptLines = wrapPrintText(
            block.prompt, columnWidth - numberWidth - pointsWidth,
            body, false, serif, measurer,
        )
        promptLines.forEachIndexed { i, line ->
            items += FlowItem(
                heightPt = lineHeight,
                keepWithNext = i == promptLines.lastIndex,
            ) { x, y, width, page ->
                if (i == 0) {
                    page.texts += PlacedText(number, x, y, numberWidth, body, bold = true)
                    block.points?.let { points ->
                        page.texts += PlacedText(
                            "(${formatPoints(points)} pt)",
                            x + width - pointsWidth, y, pointsWidth, body,
                            align = PlacedAlign.RIGHT,
                            colorHex = theme.mutedHex,
                        )
                    }
                }
                placeRichLine(
                    page, line,
                    xPt = x + numberWidth, yPt = y,
                    widthPt = width - numberWidth - pointsWidth,
                    fontSizePt = body,
                )
            }
        }
        // Prompt figures print under the prompt text and above
        // the word bank / options / answer lines, indented to the
        // prompt column like every other part of the item.
        for (figure in block.promptImages) {
            appendFigure(
                items, figure, options, columnWidth, columnHeight,
                measurer, serif, friendly, theme, images,
                pendingImageSources, indentPt = numberWidth,
            )
        }
        if (block.wordBank.isNotEmpty()) {
            val bankText = block.wordBank.joinPrintText("   ·   ")
            val bankLines = wrapPrintText(
                bankText, columnWidth - numberWidth - 24.0,
                body, false, serif, measurer,
            )
            bankLines.forEachIndexed { i, line ->
                val topPad = if (i == 0) 8.0 else 0.0
                val bottomPad = if (i == bankLines.lastIndex) 8.0 else 0.0
                val height = lineHeight + topPad + bottomPad
                items += FlowItem(
                    heightPt = height,
                    keepWithNext = i == bankLines.lastIndex,
                ) { x, y, width, page ->
                    val rectTop = if (i == 0) 2.0 else 0.0
                    val rectTrim = rectTop +
                        if (i == bankLines.lastIndex) 4.0 else 0.0
                    page.rects += PlacedRect(
                        x + numberWidth, y + rectTop,
                        width - numberWidth,
                        height - rectTrim,
                        fillHex = if (friendly) null else theme.washHex,
                        strokeHex = theme.borderHex,
                    )
                    placeRichLine(
                        page, line,
                        xPt = x + numberWidth + 12.0,
                        yPt = y + topPad,
                        widthPt = width - numberWidth - 24.0,
                        fontSizePt = body,
                    )
                }
            }
        }
        for (figure in block.wordBankImages) {
            appendFigure(
                items, figure, options, columnWidth, columnHeight,
                measurer, serif, friendly, theme, images,
                pendingImageSources, indentPt = numberWidth,
            )
        }
        block.options.forEachIndexed { optionIndex, option ->
            val letter = optionLetter(optionIndex, options.optionCase)
            val indent = numberWidth + 14.0
            val wrapped = wrapPrintText(
                option, columnWidth - indent - 26.0,
                body, false, serif, measurer,
            )
            wrapped.forEachIndexed { i, line ->
                items += FlowItem(heightPt = lineHeight) { x, y, width, page ->
                    if (i == 0) {
                        page.texts += PlacedText(
                            letter, x + indent, y, 26.0, body, bold = true,
                        )
                    }
                    placeRichLine(
                        page, line,
                        xPt = x + indent + 26.0, yPt = y,
                        widthPt = width - indent - 26.0,
                        fontSizePt = body,
                    )
                }
            }
            // The option's own figures embed directly under it,
            // aligned with the option text.
            for (figure in block.optionImages
                .getOrElse(optionIndex) { emptyList() }
            ) {
                appendFigure(
                    items, figure, options, columnWidth,
                    columnHeight, measurer, serif, friendly, theme,
                    images, pendingImageSources,
                    indentPt = indent + 26.0,
                )
            }
        }
        if (block.matchLeft.isNotEmpty()) {
            val rows = max(block.matchLeft.size, block.matchRight.size)
            val half = (columnWidth - numberWidth) / 2
            for (row in 0 until rows) {
                val left = block.matchLeft
                    .getOrElse(row) { PrintText.EMPTY }
                val right = block.matchRight
                    .getOrElse(row) { PrintText.EMPTY }
                val leftLines = wrapPrintText(
                    left, half - 44.0, body, false, serif, measurer,
                )
                val rightLines = wrapPrintText(
                    right, half - 44.0, body, false, serif, measurer,
                )
                val lines = max(leftLines.size, rightLines.size)
                for (lineIndex in 0 until lines) {
                    items += FlowItem(heightPt = lineHeight) { x, y, _, page ->
                        if (lineIndex == 0) {
                            page.texts += PlacedText(
                                "${row + 1}.", x + numberWidth, y, 26.0, body, bold = true,
                            )
                            if (right.plainText.isNotEmpty()) {
                                page.texts += PlacedText(
                                    optionLetter(row, options.optionCase),
                                    x + numberWidth + half, y, 26.0, body, bold = true,
                                )
                            }
                        }
                        leftLines.getOrNull(lineIndex)?.let { line ->
                            placeRichLine(
                                page, line,
                                xPt = x + numberWidth + 26.0, yPt = y,
                                widthPt = half - 44.0,
                                fontSizePt = body,
                            )
                        }
                        rightLines.getOrNull(lineIndex)?.let { line ->
                            placeRichLine(
                                page, line,
                                xPt = x + numberWidth + half + 26.0,
                                yPt = y,
                                widthPt = half - 44.0,
                                fontSizePt = body,
                            )
                        }
                    }
                }
            }
        }
        for (figure in block.matchImages) {
            appendFigure(
                items, figure, options, columnWidth, columnHeight,
                measurer, serif, friendly, theme, images,
                pendingImageSources, indentPt = numberWidth,
            )
        }
        repeat(block.answerLines.coerceIn(0, 8)) {
            items += FlowItem(heightPt = lineHeight * 1.5) { x, y, width, page ->
                page.rules += PlacedRule(
                    x + numberWidth, y + lineHeight, x + width, y + lineHeight,
                )
            }
        }
        items += FlowItem(heightPt = gap) { _, _, _, _ -> }
    }

    private fun formatPoints(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else "%.1f".format(value)
}
