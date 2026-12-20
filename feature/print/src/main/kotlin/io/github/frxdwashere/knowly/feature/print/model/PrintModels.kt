package io.github.frxdwashere.knowly.feature.print.model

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
) {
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

    /** Width of one column inside the content area (web `columnWidth`). */
    fun columnWidthPt(geometry: PaperGeometry = geometry()): Double =
        if (columnCount == 2) {
            max(100.0, (geometry.contentWidthPt - COLUMN_GAP_PT) / 2)
        } else {
            geometry.contentWidthPt
        }

    companion object {
        const val COLUMN_GAP_PT: Double = 18.0
        const val SPACING_MIN: Int = 60
        const val SPACING_MAX: Int = 150
        const val SPACING_STEP: Int = 5
        const val SPACING_DEFAULT: Int = 85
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

/** One printable block. Builders produce these; layout/renderers consume. */
sealed interface PrintBlock {
    data class Heading(val level: Int, val text: String) : PrintBlock
    data class Paragraph(val text: String, val italic: Boolean = false) : PrintBlock
    data class Bullet(val text: String, val level: Int = 0) : PrintBlock
    data class Callout(val title: String?, val text: String, val tone: String = "info") : PrintBlock
    data class Table(
        val columns: List<String>,
        val rows: List<List<String>>,
        val rowLabels: List<String> = emptyList(),
    ) : PrintBlock

    data class QuestionBlock(
        val number: Int,
        val prompt: String,
        val options: List<String> = emptyList(),
        val points: Double? = null,
        val answerLines: Int = 0,
        /** Word-bank pool printed above the blanks. */
        val wordBank: List<String> = emptyList(),
        /** Matching pairs: left column and (shuffled) right column. */
        val matchLeft: List<String> = emptyList(),
        val matchRight: List<String> = emptyList(),
    ) : PrintBlock

    data class AnswerKeyEntry(
        val number: Int,
        val answer: String,
        val explanation: String? = null,
    ) : PrintBlock

    data class Flashcard(val front: String, val back: String) : PrintBlock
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
