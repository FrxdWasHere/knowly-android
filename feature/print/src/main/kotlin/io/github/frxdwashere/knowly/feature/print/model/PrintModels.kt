package io.github.frxdwashere.knowly.feature.print.model

import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import kotlin.math.max
import kotlin.math.min

/**
 * Print model — Android mirror of the web print options
 * (`lib/print-options.ts`, `lib/exam-print.ts`). Paper geometry is in
 * millimetres (single source of truth, as on web); points are derived.
 *
 * Papers are ALWAYS light: [PrintPalette] has no dark variant and every
 * renderer (preview, PDF, DOCX, system print) paints the light paper pair
 * whatever the app theme is. Ink-friendly "friendly" style drops washes.
 */

enum class PaperSizeId(val wireName: String, val widthMm: Double, val heightMm: Double) {
    A7("a7", 74.0, 105.0),
    A6("a6", 105.0, 148.0),
    A5("a5", 148.0, 210.0),
    A4("a4", 210.0, 297.0),
    A3("a3", 297.0, 420.0),
    LETTER("letter", 215.9, 279.4),
    LEGAL("legal", 215.9, 355.6),
    B5("b5", 176.0, 250.0),
    CUSTOM("custom", 210.0, 297.0),
    ;

    companion object {
        fun fromWireName(name: String?): PaperSizeId =
            entries.firstOrNull { it.wireName == name } ?: A4
    }
}

enum class PaperOrientation { PORTRAIT, LANDSCAPE }

enum class PaperFontScale(val bodyPt: Double) {
    SMALL(9.5), NORMAL(11.0), LARGE(13.0),
}

enum class PaperTypeface { THEME, SANS, SERIF, MONO }

enum class PaperBreaks { FLOW, MODULES, LESSONS }

enum class PaperFooterStyle { COUNT, OF, PLAIN, NONE }

enum class PrintStyle { DESIGN, FRIENDLY }

enum class NumberStyle { DOT, Q, PAREN }

enum class OptionCase { UPPER, LOWER }

enum class HeaderAlign { LEFT, CENTER }

/** Deck print subdivision: question paper or flashcard fronts/backs. */
enum class DeckPrintMode { QUESTIONS, FLASHCARDS }

/**
 * PDF export mode (web #115): [VECTOR] draws text/rules directly
 * (small, sharp, selectable); [FLATTENED] is printer-safe — one
 * JPEG picture per sheet, no fonts and no per-glyph operators, for
 * printers/spoolers that crash on complex PDFs.
 */
enum class PdfExportMode { VECTOR, FLATTENED }

/** Which cards enter the flashcard pool (web `FlashcardSubset`, #113). */
enum class FlashcardSubset { ALL, DUE, MISSED, BOOKMARKED }

/**
 * How many of the filtered flashcard pool print (web #113): all of
 * them, N randomly drawn under a persisted seed, or the inclusive
 * 1-based range N through N. Selection applies AFTER the subset and
 * question-type filters, so "random 20 of my missed cards" works.
 */
enum class FlashcardSelectionMode { ALL, RANDOM, RANGE }

data class PrintMarginsMm(
    val top: Double = 12.7,
    val right: Double = 12.7,
    val bottom: Double = 12.7,
    val left: Double = 12.7,
) {
    fun coerced(): PrintMarginsMm = PrintMarginsMm(
        top.coerceIn(0.0, 60.0), right.coerceIn(0.0, 60.0),
        bottom.coerceIn(0.0, 60.0), left.coerceIn(0.0, 60.0),
    )

    companion object {
        val HALF_INCH = PrintMarginsMm()
        val NARROW = PrintMarginsMm(8.0, 8.0, 8.0, 8.0)
        val WIDE = PrintMarginsMm(20.0, 20.0, 20.0, 20.0)
    }
}

data class CustomPaperSize(
    val width: Double = 210.0,
    val height: Double = 297.0,
    val unitInches: Boolean = false,
) {
    /** Custom sheets stay printable: 50–1200 mm a side (web rule). */
    fun widthMm(): Double = (if (unitInches) width * 25.4 else width).coerceIn(50.0, 1200.0)
    fun heightMm(): Double = (if (unitInches) height * 25.4 else height).coerceIn(50.0, 1200.0)
}

/** Resolved sheet geometry in points (1pt = 1/72in). */
data class PaperGeometry(
    val widthPt: Double,
    val heightPt: Double,
    val margins: PrintMarginsMm,
) {
    val marginTopPt: Double get() = mmToPt(margins.top)
    val marginRightPt: Double get() = mmToPt(margins.right)
    val marginBottomPt: Double get() = mmToPt(margins.bottom)
    val marginLeftPt: Double get() = mmToPt(margins.left)
    val contentWidthPt: Double
        get() = max(72.0, widthPt - marginLeftPt - marginRightPt)
    val contentHeightPt: Double
        get() = max(72.0, heightPt - marginTopPt - marginBottomPt)

    companion object {
        fun mmToPt(mm: Double): Double = mm * 72.0 / 25.4
        fun ptToMm(pt: Double): Double = pt * 25.4 / 72.0
    }
}

data class PrintOptions(
    val paper: PaperSizeId = PaperSizeId.A4,
    val orientation: PaperOrientation = PaperOrientation.PORTRAIT,
    val fontScale: PaperFontScale = PaperFontScale.NORMAL,
    /** Word-style point size; wins over [fontScale] when set (web rule). */
    val fontSizePt: Double? = null,
    val typeface: PaperTypeface = PaperTypeface.THEME,
    /** Density percent of normal rhythm, 60–150 step 5; 85 default (web). */
    val spacingPercent: Int = 85,
    val breaks: PaperBreaks = PaperBreaks.MODULES,
    val footerStyle: PaperFooterStyle = PaperFooterStyle.COUNT,
    val includeCover: Boolean = true,
    val coverAsPage: Boolean = true,
    val includeToc: Boolean = true,
    val includeAnswerKey: Boolean = true,
    val includeNotesLines: Boolean = false,
    val runningHeader: Boolean = true,
    val margins: PrintMarginsMm = PrintMarginsMm.HALF_INCH,
    val customPaper: CustomPaperSize = CustomPaperSize(),
    val printStyle: PrintStyle = PrintStyle.DESIGN,
    val columns: Int = 1,
    val numberStyle: NumberStyle = NumberStyle.DOT,
    val optionCase: OptionCase = OptionCase.UPPER,
    val answerLines: Int = 2,
    val headerAlign: HeaderAlign = HeaderAlign.LEFT,
    /** Accent hex for headings/rules; always rendered on light paper. */
    val accentHex: String = "#c1282e",
    /**
     * Doc theme id (web EXAM_THEMES, 35 themes); null = the
     * document's own theme (a Proper Exam paper's theme), else
     * classic. Selecting a theme in the studio sets this explicitly
     * so it wins over the document theme.
     */
    val docThemeId: String? = null,
    /**
     * Colour palette layered over the doc theme (web EXAM_PALETTES);
     * null/"theme" keeps the theme's own colours. A palette the
     * resolved theme cannot wear is ignored, never rendered.
     */
    val paletteId: String? = null,
    /**
     * Masthead/running-header text (web ExamOptions.headerText);
     * null keeps the document's own header, else the title.
     * Blank hides the cover masthead; running header falls
     * back to the document title.
     */
    val headerText: String? = null,
    /** Deck documents only: question paper vs flashcard fronts/backs. */
    val deckPrintMode: DeckPrintMode = DeckPrintMode.QUESTIONS,
    /** Flashcard pool filter; ignored outside flashcard mode. */
    val flashcardSubset: FlashcardSubset = FlashcardSubset.ALL,
    /**
     * Flashcard pool type filter over all 29 deck-wire types
     * (native nine + preserved exam-grade twenty); null = every
     * type. Persisted as the wire name, so saves written when the
     * filter named only the native nine load unchanged.
     */
    val flashcardTypeFilter: ExamQuestionType? = null,
    val flashcardSelectionMode: FlashcardSelectionMode =
        FlashcardSelectionMode.ALL,
    /** Random selection: cards to draw (clamped to the pool). */
    val flashcardSelectionCount: Int = 20,
    /** Range selection: first position in the filtered pool, 1-based. */
    val flashcardSelectionStart: Int = 1,
    /** Range selection: last position, 1-based, inclusive. */
    val flashcardSelectionEnd: Int = 20,
    /**
     * Random selection draw seed, persisted with the print settings
     * so preview, PDF, DOCX and system print all print the exact set
     * on screen; Redraw mints a fresh seed.
     */
    val flashcardSelectionSeed: String = DEFAULT_FLASHCARD_SEED,
    /**
     * Typable cards per flashcard sheet (web #116); clamped to the
     * sheet's ceiling by [effectiveCardsPerPage]. At 6+ the card
     * backs print the answer only.
     */
    val flashcardCardsPerPage: Int =
        FlashcardSheetLayout.DEFAULT_CARDS_PER_PAGE,
    /** Vector vs flattened printer-safe PDF (web #115). */
    val pdfMode: PdfExportMode = PdfExportMode.VECTOR,
    /** Flattened sheet DPI: 150 / 200 / 300 (200 default, web). */
    val flattenedDpi: Int = DEFAULT_FLATTENED_DPI,
) {
    /** Theme this print run wears for [documentThemeId]. */
    fun resolvedDocTheme(documentThemeId: String?): PrintDocTheme =
        PrintDocThemes.byId(docThemeId ?: documentThemeId)

    /** Palette this print run wears, if the theme can wear it. */
    fun resolvedPalette(documentThemeId: String?): PrintDocPalette? =
        PrintDocPalettes.resolve(
            resolvedDocTheme(documentThemeId).id, paletteId,
        )

    /** Theme with palette wash/border layered over it. */
    fun effectiveDocTheme(documentThemeId: String?): PrintDocTheme {
        val theme = resolvedDocTheme(documentThemeId)
        val palette = resolvedPalette(documentThemeId) ?: return theme
        return theme.copy(
            washHex = palette.softHex,
            borderHex = palette.borderHex,
        )
    }

    /** Masthead text: studio override, else document header. */
    fun effectiveHeaderText(documentHeaderText: String?): String? =
        headerText ?: documentHeaderText

    /**
     * Heading/rule accent: an explicitly chosen doc theme brings its
     * own accent; a document theme does too while the accent is
     * still the default; otherwise the learner's accent choice wins.
     */
    fun effectiveAccentHex(documentThemeId: String?): String = when {
        // Explicit palette wins over theme/accent (web paperThemeVars;
        // classic's brand ink is the no-palette default below).
        resolvedPalette(documentThemeId) != null ->
            resolvedPalette(documentThemeId)!!.accentHex
        docThemeId != null -> resolvedDocTheme(documentThemeId).accentHex
        documentThemeId != null && accentHex == DEFAULT_ACCENT_HEX ->
            resolvedDocTheme(documentThemeId).accentHex
        else -> accentHex
    }

    val bodyPt: Double get() = (fontSizePt ?: fontScale.bodyPt).coerceIn(7.0, 24.0)
    val spacingFactor: Double get() = spacingPercent.coerceIn(60, 150) / 100.0
    val columnCount: Int get() = if (columns == 2) 2 else 1

    fun geometry(): PaperGeometry {
        val (wMm, hMm) = if (paper == PaperSizeId.CUSTOM) {
            customPaper.widthMm() to customPaper.heightMm()
        } else {
            paper.widthMm to paper.heightMm
        }
        val (widthMm, heightMm) = if (orientation == PaperOrientation.LANDSCAPE) {
            max(wMm, hMm) to min(wMm, hMm)
        } else {
            min(wMm, hMm) to max(wMm, hMm)
        }
        return PaperGeometry(
            widthPt = PaperGeometry.mmToPt(widthMm),
            heightPt = PaperGeometry.mmToPt(heightMm),
            margins = margins.coerced(),
        )
    }

    /** Flattened DPI snapped to the offered choices (web rule). */
    val effectiveFlattenedDpi: Int
        get() = if (flattenedDpi in FLATTENED_DPI_CHOICES) {
            flattenedDpi
        } else {
            DEFAULT_FLATTENED_DPI
        }

    /** Sheet size in millimetres, orientation applied. */
    fun sheetSizeMm(): Pair<Double, Double> {
        val geometry = geometry()
        return PaperGeometry.ptToMm(geometry.widthPt) to
            PaperGeometry.ptToMm(geometry.heightPt)
    }

    /** Most cards one sheet of the chosen paper may hold (#116). */
    fun cardsPerPageCeiling(): Int {
        val (widthMm, heightMm) = sheetSizeMm()
        return FlashcardSheetLayout.ceilingForSheet(widthMm, heightMm)
    }

    /** Typed cards-per-page clamped to this sheet's ceiling. */
    fun effectiveCardsPerPage(): Int =
        FlashcardSheetLayout.clampCardsPerPage(
            flashcardCardsPerPage,
            cardsPerPageCeiling(),
        )

    /** True when backs print the answer only (6+ per page, #116). */
    fun flashcardBacksAnswerOnly(): Boolean =
        FlashcardSheetLayout.flashcardBackOmitsExplanation(
            effectiveCardsPerPage(),
        )

    /** Width of one column inside the content area (web `columnWidth`). */
    fun columnWidthPt(geometry: PaperGeometry = geometry()): Double =
        if (columnCount == 2) {
            max(100.0, (geometry.contentWidthPt - COLUMN_GAP_PT) / 2)
        } else {
            geometry.contentWidthPt
        }

    companion object {
        const val DEFAULT_ACCENT_HEX: String = "#c1282e"
        const val COLUMN_GAP_PT: Double = 18.0
        const val SPACING_MIN: Int = 60
        const val SPACING_MAX: Int = 150
        const val SPACING_STEP: Int = 5
        const val SPACING_DEFAULT: Int = 85
        const val DEFAULT_FLASHCARD_SEED: String = "flashcard-print"
        const val DEFAULT_FLATTENED_DPI: Int = 200
        val FLATTENED_DPI_CHOICES: List<Int> = listOf(150, 200, 300)
    }
}

/**
 * The one and only print palette: light paper, dark ink (Bound Edition
 * Paper). There is deliberately no dark variant to select by accident.
 */
object PrintPalette {
    const val PAPER: String = "#ffffff"
    const val INK: String = "#1f2937"
    const val MUTED: String = "#5b6472"
    const val BORDER: String = "#9ca3af"
    const val WASH: String = "#eef1f5"
    const val SUCCESS: String = "#127a4a"
    const val WARNING: String = "#a05e0a"
    const val DESTRUCTIVE: String = "#b3261e"
}

enum class PrintDocumentKind { DECK, MODULE, COURSE, CHEAT_SHEET, EXAM, NOTEBOOK }

/**
 * One printable block. Builders produce these; layout/renderers
 * consume. Text fields are [PrintText] so inline code spans
 * print mono (see [PrintTextRun]); each block also keeps a
 * plain-String secondary constructor for label text that was
 * never markdown (titles, "Answer key", chart labels), which
 * prints in the document face exactly as before.
 */
sealed interface PrintBlock {
    data class Heading(val level: Int, val text: PrintText) : PrintBlock {
        constructor(level: Int, text: String) :
            this(level, PrintText.plain(text))
    }

    data class Paragraph(
        val text: PrintText,
        val italic: Boolean = false,
    ) : PrintBlock {
        constructor(text: String, italic: Boolean = false) :
            this(PrintText.plain(text), italic)
    }

    /**
     * One list item. [marker] is the printed marker when it is
     * not the default bullet: ordered markdown items carry
     * their renumbered reader marker (`"3."`, see
     * `markdownToBlocks`), so pagination/DOCX print the number
     * instead of a bullet plus the authored number as text.
     */
    data class Bullet(
        val text: PrintText,
        val level: Int = 0,
        val marker: String? = null,
    ) : PrintBlock {
        constructor(
            text: String,
            level: Int = 0,
            marker: String? = null,
        ) : this(PrintText.plain(text), level, marker)
    }

    data class Callout(
        val title: PrintText?,
        val text: PrintText,
        val tone: String = "info",
    ) : PrintBlock {
        constructor(
            title: String?,
            text: String,
            tone: String = "info",
        ) : this(
            title?.let { PrintText.plain(it) },
            PrintText.plain(text),
            tone,
        )
    }

    /**
     * A blockquote whose content has structure (reader
     * `MdNode.Quote`): [children] are the recursively parsed
     * blocks inside the quote — headings, lists, code, tables,
     * display math, nested quotes — printed indented behind an
     * accent bar. A quote of plain paragraphs stays a
     * [Callout], the established print look for a simple quote.
     */
    data class Quote(val children: List<PrintBlock>) : PrintBlock

    /**
     * Display math (reader `MdNode.MathBlock`): a `$$…$$` block,
     * [latex] verbatim with delimiters stripped. Print has no
     * LaTeX renderer, so it prints as its own centred block —
     * PDF reads the LaTeX as glyph text (`\frac{a}{b}` ->
     * `(a)/(b)`) exactly as inline math does — instead of
     * collapsing into the surrounding paragraph with its `$$`
     * delimiters showing.
     */
    data class DisplayMath(val latex: String) : PrintBlock

    /**
     * A fenced code block (reader `MdNode.CodeBlock`): [code] is
     * verbatim — line breaks, indentation and markdown-looking
     * lines (`# comment`, `- item`) are content, never markup —
     * and [language] is the fence info string. The reader does
     * not label the language, so print does not either; it is
     * kept so the block round-trips what was authored.
     */
    data class Code(val code: String, val language: String? = null) : PrintBlock

    data class Table(
        val columns: List<PrintText>,
        val rows: List<List<PrintText>>,
        val rowLabels: List<PrintText> = emptyList(),
    ) : PrintBlock {
        companion object {
            /** Plain-string table (structured data, no code spans). */
            fun ofStrings(
                columns: List<String>,
                rows: List<List<String>>,
                rowLabels: List<String> = emptyList(),
            ): Table = Table(
                columns.map { PrintText.plain(it) },
                rows.map { row -> row.map { PrintText.plain(it) } },
                rowLabels.map { PrintText.plain(it) },
            )
        }
    }

    data class QuestionBlock(
        val number: Int,
        val prompt: PrintText,
        val options: List<PrintText> = emptyList(),
        val points: Double? = null,
        val answerLines: Int = 0,
        /** Word-bank pool printed above the blanks. */
        val wordBank: List<PrintText> = emptyList(),
        /** Matching pairs: left column and (shuffled) right column. */
        val matchLeft: List<PrintText> = emptyList(),
        val matchRight: List<PrintText> = emptyList(),
        /**
         * Figures embedded in the question prompt itself (markdown
         * images in the stored prompt), printed between the prompt
         * text and the options/answer lines — the same prepared-
         * image pipeline as standalone [Image] figures, so preview,
         * PDF, DOCX and flattened sheets all embed them for real
         * and an unprepared source degrades to the labelled
         * placeholder instead of alt text inline in the prompt.
         */
        val promptImages: List<Image> = emptyList(),
        /**
         * Figures embedded in each printed option (markdown
         * images in the stored option/item text), parallel to
         * [options]: entry i prints under option i, so an
         * image-only option is the figure itself, never its alt
         * text. Empty (or a short list) means no option figures.
         */
        val optionImages: List<List<Image>> = emptyList(),
        /** Figures embedded in word-bank entries, printed under
         * the bank (the bank line itself carries no alt text). */
        val wordBankImages: List<Image> = emptyList(),
        /** Figures embedded in matching left/right entries,
         * printed under the matching rows. */
        val matchImages: List<Image> = emptyList(),
    ) : PrintBlock {
        constructor(
            number: Int,
            prompt: String,
            options: List<String> = emptyList(),
            points: Double? = null,
            answerLines: Int = 0,
            wordBank: List<String> = emptyList(),
            matchLeft: List<String> = emptyList(),
            matchRight: List<String> = emptyList(),
            promptImages: List<Image> = emptyList(),
            optionImages: List<List<Image>> = emptyList(),
            wordBankImages: List<Image> = emptyList(),
            matchImages: List<Image> = emptyList(),
        ) : this(
            number,
            PrintText.plain(prompt),
            options.map { PrintText.plain(it) },
            points,
            answerLines,
            wordBank.map { PrintText.plain(it) },
            matchLeft.map { PrintText.plain(it) },
            matchRight.map { PrintText.plain(it) },
            promptImages,
            optionImages,
            wordBankImages,
            matchImages,
        )
    }

    data class AnswerKeyEntry(
        val number: Int,
        val answer: PrintText,
        val explanation: PrintText? = null,
        /** Figures embedded in the answer itself, printed under
         * the entry instead of alt text inline in [answer]. */
        val answerImages: List<Image> = emptyList(),
        /** Figures embedded in [explanation], likewise. */
        val explanationImages: List<Image> = emptyList(),
    ) : PrintBlock {
        constructor(
            number: Int,
            answer: String,
            explanation: String? = null,
            answerImages: List<Image> = emptyList(),
            explanationImages: List<Image> = emptyList(),
        ) : this(
            number,
            PrintText.plain(answer),
            explanation?.let { PrintText.plain(it) },
            answerImages,
            explanationImages,
        )
    }

    data class Flashcard(
        val front: PrintText,
        val back: PrintText,
        /** Prompt figures printed on the card front (see
         * [QuestionBlock.promptImages]). */
        val promptImages: List<Image> = emptyList(),
        /** Figures embedded in the front's options/items/lists,
         * printed with the prompt figures on the front. */
        val frontImages: List<Image> = emptyList(),
        /** Figures embedded in the back's answer/explanation,
         * printed on the back instead of alt text. */
        val backImages: List<Image> = emptyList(),
    ) : PrintBlock {
        constructor(
            front: String,
            back: String,
            promptImages: List<Image> = emptyList(),
            frontImages: List<Image> = emptyList(),
            backImages: List<Image> = emptyList(),
        ) : this(
            PrintText.plain(front),
            PrintText.plain(back),
            promptImages,
            frontImages,
            backImages,
        )
    }

    /**
     * A content image (web print figure): [source] is the stored
     * image reference (`data:` URI, http(s) URL, content/file URI),
     * embedded for real in preview, PDF and DOCX once the loader has
     * prepared it (see `PrintImages.kt`); an unprepared/failed source
     * prints as a labelled placeholder figure. [caption] prints
     * centred, italic and muted under the image (web `figcaption`);
     * [alt] is the accessibility text and placeholder label.
     */
    data class Image(
        val source: String,
        val alt: String? = null,
        val caption: String? = null,
    ) : PrintBlock

    data class RuledLines(val count: Int) : PrintBlock
    data object Divider : PrintBlock
    data object PageBreak : PrintBlock
}

data class PrintDocument(
    val title: String,
    val subtitle: String? = null,
    val subject: String? = null,
    val kind: PrintDocumentKind,
    val blocks: List<PrintBlock> = emptyList(),
    /** Exam header fields (name/date/class lines) when kind == EXAM. */
    val examHeader: ExamHeader? = null,
    val footerText: String? = null,
    /** Masthead text the document carries (saved-paper headerText). */
    val headerText: String? = null,
    /** Doc theme the document itself carries (Proper Exam theme). */
    val themeId: String? = null,
    /**
     * Flashcard documents: size of the filtered pool the selection
     * drew from, so the studio can clamp its controls to the numbers
     * that actually print and disable them on an empty pool (#113).
     * Null for non-flashcard documents.
     */
    val flashcardPoolSize: Int? = null,
)

data class ExamHeader(
    val studentName: String = "",
    val studentClass: String = "",
    val date: String = "",
    val instructions: String? = null,
    val showNameLines: Boolean = true,
    val totalPoints: Double? = null,
    val timeLimitMinutes: Double? = null,
)

/** Question number label per [NumberStyle]: `1.` / `Q1.` / `(1)`. */
fun questionNumberLabel(number: Int, style: NumberStyle): String = when (style) {
    NumberStyle.DOT -> "$number."
    NumberStyle.Q -> "Q$number."
    NumberStyle.PAREN -> "($number)"
}

/** Option letter per [OptionCase]: `A.` or `a.` (wraps past Z as AA). */
fun optionLetter(index: Int, case: OptionCase): String {
    var n = index
    var letters = ""
    do {
        letters = ('A' + (n % 26)) + letters
        n = n / 26 - 1
    } while (n >= 0)
    val cased = if (case == OptionCase.LOWER) letters.lowercase() else letters
    return "$cased."
}

/**
 * One doc theme (web EXAM_THEMES): a light-paper palette +
 * typeface a printed document wears. A few accent/muted hexes
 * are darkened a step from web so heading/caption text clears
 * 4.5:1 on its paper (workbook amber was 3.13:1, sunset
 * orange 3.35:1); ids, labels and papers are web's verbatim.
 * Papers ALWAYS render light, so every
 * theme's paper is a pale tint and its ink stays dark — even
 * "chalkboard"/"neon"/"terminal" print as light sheets with themed
 * accents, never dark pages (print rule). Ids are the exact 35 web
 * theme ids, in web order, so an exam paper's stored theme renders
 * here and round-trips unchanged.
 */
data class PrintDocTheme(
    val id: String,
    val label: String,
    val paperHex: String,
    val inkHex: String,
    val mutedHex: String,
    val accentHex: String,
    val secondaryHex: String,
    val washHex: String,
    val borderHex: String,
    val typeface: PaperTypeface = PaperTypeface.SANS,
)

object PrintDocThemes {
    val all: List<PrintDocTheme> = listOf(
        // Classic = Paper & Ink: espresso, coral + grape. Print
        // paper is pure white with no pattern (web 1f31f7c
        // documentThemeStyle paper mode: paperPage #ffffff,
        // pattern none); the warm #fcf9f3 stays the app/screen
        // background, never the printed sheet. Android print
        // draws no page pattern for any theme, so white paper
        // is the whole port.
        PrintDocTheme("classic", "Classic", "#ffffff", "#1b1610", "#6b5d4f", "#c1282e", "#8a4ada", "#f3ead9", "#cbbfa8", PaperTypeface.SERIF),
        PrintDocTheme("module", "Module", "#ffffff", "#1f2937", "#5b6472", "#1d4e89", "#35735b", "#eef1f5", "#9ca3af"),
        PrintDocTheme("field-notes", "Field Notes", "#fdf6e3", "#3d3225", "#7a6a52", "#b45309", "#35735b", "#f7ecd2", "#d8c49a", PaperTypeface.SERIF),
        PrintDocTheme("lab-report", "Lab Report", "#fbfdff", "#17293d", "#54677c", "#0e7490", "#2563eb", "#e6f2f7", "#a8c3d4", PaperTypeface.MONO),
        PrintDocTheme("workbook", "Workbook", "#fffdf5", "#2b2118", "#75624e", "#ae6005", "#c1282e", "#fdf0d5", "#e0c48f"),
        PrintDocTheme("blueprint", "Blueprint", "#eef4fb", "#16324f", "#4d6a86", "#1d4e89", "#0e7490", "#dcebf8", "#93b4d4", PaperTypeface.MONO),
        PrintDocTheme("manuscript", "Manuscript", "#fbf7ec", "#2e2417", "#77644a", "#7c4a1e", "#991b1b", "#f3e8cf", "#cdbb96", PaperTypeface.SERIF),
        PrintDocTheme("newspaper", "Newspaper", "#f7f5ef", "#171717", "#5c5c5c", "#171717", "#991b1b", "#ece9e0", "#b8b2a4", PaperTypeface.SERIF),
        PrintDocTheme("comic", "Comic", "#fffbe8", "#1c1917", "#655f52", "#dc2626", "#2563eb", "#fef3c7", "#e7c65a"),
        PrintDocTheme("botanical", "Botanical", "#f6faf1", "#21351f", "#5d7157", "#35735b", "#b45309", "#e6f0dc", "#aec49c", PaperTypeface.SERIF),
        PrintDocTheme("terminal", "Terminal", "#f2f7f2", "#123524", "#4d6b57", "#127a4a", "#0e7490", "#e0efe2", "#9fc4a8", PaperTypeface.MONO),
        PrintDocTheme("minimalist", "Minimalist", "#ffffff", "#262626", "#737373", "#262626", "#737373", "#f5f5f5", "#d4d4d4"),
        PrintDocTheme("retro", "Retro", "#fdf3e3", "#3b2314", "#7c5a3a", "#c2410c", "#0f766e", "#fbe7c8", "#dfae7e"),
        PrintDocTheme("neon", "Neon", "#fdf4ff", "#2e1065", "#6d5a8f", "#ba25cd", "#0891b2", "#f5e0fa", "#d8a7e8"),
        PrintDocTheme("watercolor", "Watercolor", "#fcfaf6", "#334155", "#657385", "#7968aa", "#4f9d8f", "#eef0f7", "#c3cbe0", PaperTypeface.SERIF),
        PrintDocTheme("leather", "Leather", "#faf3ea", "#33241a", "#75604e", "#92400e", "#7f1d1d", "#f1e2cf", "#cda87f", PaperTypeface.SERIF),
        PrintDocTheme("chalkboard", "Chalkboard", "#f4f7f4", "#1e3329", "#56705f", "#35735b", "#b45309", "#e2ede4", "#a9c2ae"),
        PrintDocTheme("denim", "Denim", "#eff4fa", "#1e3a5f", "#55708f", "#2456a6", "#b45309", "#dce8f5", "#9db8d6"),
        PrintDocTheme("marble", "Marble", "#fafafa", "#27272a", "#63636b", "#52525b", "#a16207", "#f0f0f1", "#c9c9cd", PaperTypeface.SERIF),
        PrintDocTheme("vintage-map", "Vintage Map", "#f8f1de", "#40351f", "#7d6c48", "#90632c", "#35735b", "#efe3c2", "#cbb27e", PaperTypeface.SERIF),
        PrintDocTheme("forest-green", "Forest Green", "#f3f8f2", "#17351f", "#4f6d55", "#1e6b3a", "#b45309", "#e0efe0", "#9dbf9f"),
        PrintDocTheme("sunset", "Sunset", "#fff7ed", "#431407", "#7c5540", "#c3490a", "#be185d", "#ffe8d1", "#f0b98a"),
        PrintDocTheme("ocean", "Ocean", "#eff8fb", "#123a4d", "#4d7285", "#0369a1", "#0f766e", "#d9eef5", "#93c4d8"),
        PrintDocTheme("desert", "Desert", "#fdf6ec", "#402a12", "#7d6242", "#b45309", "#9a3412", "#f7e8cf", "#deb887"),
        PrintDocTheme("arctic", "Arctic", "#f4fafc", "#1c3a47", "#55707e", "#0277b4", "#0f766e", "#e2f1f6", "#a9ccd9"),
        PrintDocTheme("autumn", "Autumn", "#fdf5ec", "#3f2312", "#7a5a40", "#c2410c", "#a16207", "#f9e6d2", "#dfb287"),
        PrintDocTheme("cherry-blossom", "Cherry Blossom", "#fdf4f6", "#40202b", "#7d5a66", "#be185d", "#7c6aae", "#fbe3ea", "#e8b3c4", PaperTypeface.SERIF),
        PrintDocTheme("concrete", "Concrete", "#f5f5f4", "#292524", "#65605c", "#44403c", "#b45309", "#e9e8e6", "#bdb9b4"),
        PrintDocTheme("gold-leaf", "Gold Leaf", "#fdfaf0", "#38300f", "#736a45", "#a16207", "#7f1d1d", "#f6edd0", "#d9c37a", PaperTypeface.SERIF),
        PrintDocTheme("indigo", "Indigo", "#f2f3fc", "#23255c", "#5a5e8f", "#4338ca", "#be185d", "#e1e3f7", "#a9aede"),
        PrintDocTheme("coral", "Coral", "#fff5f2", "#402019", "#7d5a52", "#da1c46", "#0f766e", "#ffe3da", "#f0b3a3"),
        PrintDocTheme("sage", "Sage", "#f6f8f3", "#2c3a2a", "#63705e", "#5b7a52", "#b45309", "#e7eee0", "#b3c2a6"),
        PrintDocTheme("charcoal", "Charcoal", "#f7f7f7", "#1f1f1f", "#5f5f5f", "#1f1f1f", "#c1282e", "#ebebeb", "#bcbcbc"),
        PrintDocTheme("mint", "Mint", "#f1fbf6", "#173d2e", "#4f7263", "#04815b", "#0369a1", "#dcf5e9", "#9fd8bf"),
        PrintDocTheme("burnt-sienna", "Burnt Sienna", "#fbf3ec", "#3d2013", "#78594a", "#9a3412", "#35735b", "#f4e0cf", "#d8a98a", PaperTypeface.SERIF),
    )

    /** Theme by web id; unknown/null ids fall back to classic. */
    fun byId(id: String?): PrintDocTheme =
        all.firstOrNull { it.id == id } ?: all.first()

    fun isKnown(id: String?): Boolean = all.any { it.id == id }
}

/**
 * One colour palette layered over a doc theme (web EXAM_PALETTES):
 * swaps accent ink, paper wash and rule colour; paper/ink stay the
 * theme's, so sheets stay light. Ids/labels are web's verbatim;
 * mustard's accent is darkened a step for 4.5:1 text contrast.
 */
data class PrintDocPalette(
    val id: String,
    val label: String,
    val accentHex: String,
    val softHex: String,
    val borderHex: String,
)

object PrintDocPalettes {
    /** Wire value meaning "keep the theme's own colours" (web). */
    const val THEME: String = "theme"

    val all: List<PrintDocPalette> = listOf(
        PrintDocPalette("oxford", "Oxford blue", "#1e3a8a", "#eef3ff", "#c3d3f2"),
        PrintDocPalette("burgundy", "Burgundy", "#8c1d2f", "#fdf1f3", "#eec4cb"),
        PrintDocPalette("forest", "Forest", "#256b4d", "#eef7f1", "#c2e0d1"),
        PrintDocPalette("graphite", "Graphite", "#334155", "#f1f5f9", "#cbd5e1"),
        PrintDocPalette("mustard", "Mustard", "#976909", "#fffaeb", "#efdcaa"),
        PrintDocPalette("teal", "Deep teal", "#0f766e", "#eefaf7", "#b6e2d8"),
        PrintDocPalette("plum", "Plum", "#6b21a8", "#f8f2ff", "#dcc7f1"),
        PrintDocPalette("terracotta", "Terracotta", "#b8460f", "#fff3ec", "#f5cdb8"),
        PrintDocPalette("rose", "Rose", "#be185d", "#fff1f5", "#f6c8da"),
        PrintDocPalette("copper", "Copper", "#7c4a22", "#fbf4ec", "#e4cbb5"),
        PrintDocPalette("ink", "Printer's ink", "#111827", "#f4f4f5", "#cdced3"),
        PrintDocPalette("jade", "Jade", "#047857", "#ecfdf5", "#a5eed0"),
        PrintDocPalette("sky", "Coastal sky", "#0369a1", "#eff8ff", "#b6e2fb"),
        PrintDocPalette("iris", "Iris", "#4f46e5", "#f2f2ff", "#cdcbf7"),
        PrintDocPalette("olive", "Olive grove", "#5f6b21", "#f8f9ec", "#d8ddb4"),
    )

    /** Palettes each theme can wear (web THEME_PALETTES, verbatim). */
    private val byTheme: Map<String, List<String>> = mapOf(
        "classic" to listOf("ink", "graphite", "oxford", "burgundy", "forest", "teal", "copper", "plum", "rose", "mustard", "olive", "sky"),
        "module" to listOf("oxford", "sky", "teal", "jade", "iris", "plum", "rose", "terracotta", "mustard", "forest", "burgundy"),
        "field-notes" to listOf("olive", "copper", "forest", "mustard", "terracotta", "teal", "burgundy", "plum", "rose", "graphite"),
        "lab-report" to listOf("sky", "teal", "graphite", "oxford", "jade", "iris", "forest", "ink", "plum"),
        "workbook" to listOf("mustard", "terracotta", "rose", "jade", "sky", "iris", "plum", "teal", "oxford", "forest"),
        "blueprint" to listOf("sky", "oxford", "teal", "graphite", "jade", "iris", "ink", "forest"),
        "manuscript" to listOf("copper", "burgundy", "forest", "olive", "mustard", "plum", "terracotta", "ink", "rose"),
        "newspaper" to listOf("ink", "graphite", "oxford", "burgundy", "forest", "copper", "plum", "teal"),
        "comic" to listOf("terracotta", "rose", "plum", "iris", "mustard", "sky", "jade", "oxford", "teal", "burgundy"),
        "botanical" to listOf("forest", "olive", "jade", "teal", "rose", "copper", "plum", "mustard"),
        "terminal" to listOf("mustard", "terracotta", "rose", "teal", "sky", "iris", "burgundy", "plum", "forest", "copper"),
        "minimalist" to listOf("graphite", "ink", "oxford", "forest", "teal", "sky", "iris", "plum", "rose"),
        "retro" to listOf("copper", "terracotta", "mustard", "olive", "burgundy", "rose", "forest", "graphite"),
        "neon" to listOf("rose", "iris", "plum", "sky", "teal", "jade", "terracotta", "mustard"),
        "watercolor" to listOf("iris", "sky", "plum", "teal", "rose", "jade", "oxford", "forest"),
        "leather" to listOf("copper", "burgundy", "terracotta", "olive", "forest", "graphite", "ink", "mustard"),
        "chalkboard" to listOf("jade", "terracotta", "rose", "sky", "iris", "mustard", "plum", "teal"),
        "denim" to listOf("oxford", "sky", "iris", "teal", "graphite", "rose", "burgundy", "forest"),
        "marble" to listOf("graphite", "ink", "oxford", "burgundy", "forest", "plum", "copper", "rose"),
        "vintage-map" to listOf("copper", "olive", "forest", "mustard", "burgundy", "terracotta", "graphite", "ink"),
        "forest-green" to listOf("forest", "jade", "olive", "teal", "sky", "copper", "burgundy", "plum"),
        "sunset" to listOf("terracotta", "mustard", "rose", "plum", "iris", "copper", "burgundy"),
        "ocean" to listOf("sky", "teal", "jade", "oxford", "iris", "forest", "graphite", "plum"),
        "desert" to listOf("terracotta", "copper", "mustard", "rose", "olive", "burgundy"),
        "arctic" to listOf("sky", "oxford", "iris", "teal", "jade", "graphite", "ink"),
        "autumn" to listOf("terracotta", "burgundy", "copper", "mustard", "olive", "forest", "graphite"),
        "cherry-blossom" to listOf("rose", "plum", "iris", "terracotta", "jade", "sky", "teal"),
        "concrete" to listOf("graphite", "ink", "oxford", "forest", "plum", "copper", "burgundy"),
        "gold-leaf" to listOf("mustard", "copper", "terracotta", "burgundy", "olive", "graphite", "ink"),
        "indigo" to listOf("iris", "oxford", "plum", "sky", "teal", "jade", "copper"),
        "coral" to listOf("rose", "terracotta", "sky", "teal", "mustard", "iris", "plum"),
        "sage" to listOf("jade", "forest", "olive", "teal", "copper", "burgundy", "plum", "graphite"),
        "charcoal" to listOf("graphite", "ink", "oxford", "burgundy", "forest", "plum", "rose"),
        "mint" to listOf("jade", "teal", "sky", "iris", "oxford", "rose", "plum"),
        "burnt-sienna" to listOf("terracotta", "burgundy", "copper", "mustard", "olive", "forest", "plum"),
    )

    fun isKnown(id: String?): Boolean = all.any { it.id == id }

    /** Palettes offered for [themeId], in web order for that theme. */
    fun forTheme(themeId: String?): List<PrintDocPalette> =
        (byTheme[themeId] ?: byTheme.getValue("classic"))
            .mapNotNull { id -> all.firstOrNull { it.id == id } }

    /**
     * Web resolveThemePalette: a palette only applies when the theme
     * can wear it; "theme"/null/unknown/incompatible -> no palette.
     */
    fun resolve(themeId: String?, paletteId: String?): PrintDocPalette? =
        forTheme(themeId).firstOrNull { it.id == paletteId }
}
