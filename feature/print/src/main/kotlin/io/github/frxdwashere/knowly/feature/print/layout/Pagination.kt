package io.github.frxdwashere.knowly.feature.print.layout

import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintDocTheme
import io.github.frxdwashere.knowly.feature.print.model.PrintPalette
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

/** Per-character width factors (em fractions), Helvetica-like. */
object ApproxTextMeasurer : PrintTextMeasurer {
    override fun widthPt(text: String, fontSizePt: Double, bold: Boolean, serif: Boolean): Double {
        var em = 0.0
        for (ch in text) {
            em += when {
                ch == ' ' -> 0.28
                ch in "iljtf.,:;!'|()[]" -> 0.32
                ch in "mwMW" -> 0.86
                ch.isUpperCase() -> 0.68
                ch.isDigit() -> 0.56
                ch == '—' || ch == '–' -> 0.56
                ch == '→' -> 0.72
                else -> 0.52
            }
        }
        val factor = (if (bold) 1.04 else 1.0) * (if (serif) 0.98 else 1.0)
        return em * fontSizePt * factor
    }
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
)

/** Word-wrap [text] to [maxWidthPt]; long words are hard-split. */
fun wrapText(
    text: String,
    maxWidthPt: Double,
    fontSizePt: Double,
    bold: Boolean,
    serif: Boolean,
    measurer: PrintTextMeasurer = ApproxTextMeasurer,
): List<String> {
    if (text.isBlank()) return listOf("")
    val lines = mutableListOf<String>()
    for (paragraph in text.split("\n")) {
        if (paragraph.isBlank()) {
            lines += ""
            continue
        }
        var current = ""
        for (word in paragraph.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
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

object PrintPaginator {
    private data class FlowItem(
        val heightPt: Double,
        val keepWithNext: Boolean = false,
        val keepTogether: Boolean = false,
        val pageBreakBefore: Boolean = false,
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
    }

    fun paginate(
        document: PrintDocument,
        options: PrintOptions,
        measurer: PrintTextMeasurer = ApproxTextMeasurer,
    ): List<PrintPage> {
        val geometry = options.geometry()
        val theme = options.resolvedDocTheme(document.themeId)
        val accent = options.effectiveAccentHex(document.themeId)
        val serif = options.typeface.name == "SERIF" ||
            (options.typeface.name == "THEME" &&
                theme.typeface.name == "SERIF")
        val pages = mutableListOf<PageBuilder>()

        if (options.includeCover && options.coverAsPage) {
            pages += coverPage(document, options, geometry, measurer, theme, accent)
        }

        val headerReserve = if (options.runningHeader) 26.0 else 0.0
        val footerReserve = if (options.footerStyle.name != "NONE") 22.0 else 0.0
        val columnWidth = options.columnWidthPt(geometry)
        val columnHeight = geometry.contentHeightPt - headerReserve - footerReserve
        val contentTop = geometry.marginTopPt + headerReserve
        val columns = options.columnCount

        var page = PageBuilder(geometry)
        pages += page
        var column = 0
        var cursorY = contentTop

        fun columnX(): Double = geometry.marginLeftPt +
            column * (columnWidth + PrintOptions.COLUMN_GAP_PT)

        fun advanceColumnOrPage() {
            if (column + 1 < columns) {
                column++
            } else {
                column = 0
                page = PageBuilder(geometry)
                pages += page
            }
            cursorY = contentTop
        }

        val items = flowItems(document, options, columnWidth, measurer, serif, theme, accent)
        var index = 0
        while (index < items.size) {
            val item = items[index]
            if (item.pageBreakBefore) {
                // No blank page at the very start of the flow.
                val atStart = page.texts.isEmpty() && page.rects.isEmpty() && column == 0
                if (!atStart) {
                    column = columns - 1
                    advanceColumnOrPage()
                }
                index++
                continue
            }
            val remaining = contentTop + columnHeight - cursorY
            // Keep-with-next: heading + first line of the next item.
            val needed = if (item.keepWithNext && index + 1 < items.size) {
                item.heightPt + minOf(items[index + 1].heightPt, options.bodyPt * 2.2)
            } else {
                item.heightPt
            }
            val fits = needed <= remaining || cursorY <= contentTop + 0.5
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

        // Drop a trailing empty flow page (e.g. cover-only documents keep 1).
        val nonEmpty = pages.filterIndexed { i, builder ->
            i == 0 || builder.texts.isNotEmpty() || builder.rects.isNotEmpty() ||
                builder.rules.isNotEmpty()
        }
        val total = nonEmpty.size
        return nonEmpty.mapIndexed { i, builder ->
            val texts = builder.texts.toMutableList()
            val rules = builder.rules.toMutableList()
            if (!builder.isCover) {
                if (options.runningHeader) {
                    texts += PlacedText(
                        text = document.title,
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
        theme: PrintDocTheme,
        accent: String,
    ): PageBuilder {
        val builder = PageBuilder(geometry, isCover = true)
        val serif = options.typeface.name == "SERIF"
        val x = geometry.marginLeftPt
        val width = geometry.contentWidthPt
        var y = geometry.heightPt * 0.30
        val align = if (options.headerAlign == HeaderAlign.CENTER) {
            PlacedAlign.CENTER
        } else {
            PlacedAlign.LEFT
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
        measurer: PrintTextMeasurer,
        serif: Boolean,
        theme: PrintDocTheme,
        accent: String,
    ): List<FlowItem> {
        val items = mutableListOf<FlowItem>()
        val body = options.bodyPt
        val lineHeight = body * 1.42 * options.spacingFactor
        val gap = body * 0.55 * options.spacingFactor
        val friendly = options.printStyle.name == "FRIENDLY"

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
        ) {
            val wrapped = wrapText(
                text, columnWidth - indent, fontSize, bold, serif, measurer,
            )
            wrapped.forEachIndexed { i, line ->
                val isLast = i == wrapped.lastIndex
                items += FlowItem(
                    heightPt = fontSize * 1.42 * options.spacingFactor +
                        if (isLast) spaceAfter else 0.0,
                    keepWithNext = keepWithNext && isLast,
                ) { x, y, _, page ->
                    page.texts += PlacedText(
                        text = line,
                        xPt = x + indent,
                        yPt = y,
                        widthPt = columnWidth - indent,
                        fontSizePt = fontSize,
                        bold = bold,
                        italic = italic,
                        align = align,
                        colorHex = colorHex,
                    )
                }
            }
        }

        // Compact cover (not a page) + exam header come first.
        if (options.includeCover && !options.coverAsPage) {
            document.subject?.let {
                textLines(it.uppercase(), 9.5, bold = true, colorHex = accent, spaceAfter = 2.0)
            }
            textLines(document.title, body * 2.0, bold = true, spaceAfter = 4.0)
            document.subtitle?.let {
                textLines(it, body * 1.05, colorHex = theme.mutedHex)
            }
            items += FlowItem(heightPt = gap + 6.0) { x, y, width, page ->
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
                    items += FlowItem(heightPt = lineHeight + gap) { x, y, width, page ->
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
                textLines(meta.joinToString(" · "), body, bold = true)
            }
            header.instructions?.takeIf { it.isNotBlank() }?.let {
                textLines(it, body, italic = true)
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
                    )
                }
                is PrintBlock.Paragraph ->
                    textLines(block.text, body, italic = block.italic)
                is PrintBlock.Bullet -> {
                    val indent = 16.0 + block.level * 18.0
                    val wrapped = wrapText(
                        block.text, columnWidth - indent - 12.0, body, false, serif, measurer,
                    )
                    wrapped.forEachIndexed { i, line ->
                        items += FlowItem(
                            heightPt = lineHeight + if (i == wrapped.lastIndex) gap * 0.5 else 0.0,
                        ) { x, y, _, page ->
                            if (i == 0) {
                                page.texts += PlacedText(
                                    "•", x + indent - 12.0, y, 12.0, body,
                                    colorHex = accent,
                                )
                            }
                            page.texts += PlacedText(
                                line, x + indent, y, columnWidth - indent, body,
                            )
                        }
                    }
                }
                is PrintBlock.Callout -> {
                    // Split per line (#102): an oversized callout flows
                    // across pages instead of clipping past the footer.
                    val titleLines = block.title?.let {
                        wrapText(it, columnWidth - 24.0, body, true, serif, measurer)
                    } ?: emptyList()
                    val bodyLines = wrapText(
                        block.text, columnWidth - 24.0, body, false, serif, measurer,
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
                            page.texts += PlacedText(
                                line, x + 12.0, y + topPad, width - 24.0, body,
                                bold = bold,
                            )
                        }
                    }
                }
                is PrintBlock.Table -> appendTable(items, block, options, columnWidth, measurer, serif, friendly, theme)
                is PrintBlock.QuestionBlock ->
                    appendQuestion(items, block, options, columnWidth, measurer, serif, friendly, theme, accent)
                is PrintBlock.AnswerKeyEntry -> {
                    val text = "${questionNumberLabel(block.number, options.numberStyle)} ${block.answer}" +
                        (block.explanation?.let { " — $it" } ?: "")
                    textLines(text, body, spaceAfter = gap * 0.6)
                }
                is PrintBlock.Flashcard -> {
                    // Split per line (#102) like callouts.
                    val front = wrapText(block.front, columnWidth - 24.0, body * 1.05, true, serif, measurer)
                    val back = wrapText(block.back, columnWidth - 24.0, body, false, serif, measurer)
                    fun cardLine(line: String, bold: Boolean, size: Double, first: Boolean, last: Boolean) {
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
                            page.texts += PlacedText(
                                line, x + 12.0, y + topPad, width - 24.0, size,
                                bold = bold,
                            )
                        }
                    }
                    front.forEachIndexed { i, line ->
                        cardLine(line, bold = true, size = body * 1.05, first = i == 0, last = false)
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
                            last = i == back.lastIndex,
                        )
                    }
                }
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
            cells: List<String>,
            bold: Boolean,
            header: Boolean,
            repeatHeader: List<FlowItem> = emptyList(),
        ): List<FlowItem> {
            val wrapped = cells.map {
                wrapText(it, cellWidth - 12.0, body, bold, serif, measurer)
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
                            page.texts += PlacedText(
                                line,
                                x + column * cellWidth + 6.0,
                                y + topPad,
                                cellWidth - 12.0,
                                body,
                                bold = bold,
                            )
                        }
                    }
                }
            }
        }
        val headerItems = if (block.columns.isNotEmpty()) {
            rowItems(
                (if (hasLabels) listOf("") else emptyList()) + block.columns,
                bold = true, header = true,
            )
        } else {
            emptyList()
        }
        items += headerItems
        block.rows.forEachIndexed { index, row ->
            val cells = (if (hasLabels) {
                listOf(block.rowLabels.getOrElse(index) { "" })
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
        measurer: PrintTextMeasurer,
        serif: Boolean,
        friendly: Boolean,
        theme: PrintDocTheme,
        accent: String,
    ) {
        val body = options.bodyPt
        val lineHeight = body * 1.42 * options.spacingFactor
        val gap = body * 0.55 * options.spacingFactor
        val number = questionNumberLabel(block.number, options.numberStyle)
        val numberWidth = 34.0
        val pointsWidth = if (block.points != null) 64.0 else 0.0
        val promptLines = wrapText(
            block.prompt, columnWidth - numberWidth - pointsWidth, body, false, serif, measurer,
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
                page.texts += PlacedText(
                    line, x + numberWidth, y,
                    width - numberWidth - pointsWidth, body,
                )
            }
        }
        if (block.wordBank.isNotEmpty()) {
            val bankText = block.wordBank.joinToString("   ·   ")
            val bankLines = wrapText(
                bankText, columnWidth - numberWidth - 24.0, body, false, serif, measurer,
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
                    page.texts += PlacedText(
                        line, x + numberWidth + 12.0, y + topPad,
                        width - numberWidth - 24.0, body,
                    )
                }
            }
        }
        block.options.forEachIndexed { optionIndex, option ->
            val letter = optionLetter(optionIndex, options.optionCase)
            val indent = numberWidth + 14.0
            val wrapped = wrapText(
                option, columnWidth - indent - 26.0, body, false, serif, measurer,
            )
            wrapped.forEachIndexed { i, line ->
                items += FlowItem(heightPt = lineHeight) { x, y, width, page ->
                    if (i == 0) {
                        page.texts += PlacedText(
                            letter, x + indent, y, 26.0, body, bold = true,
                        )
                    }
                    page.texts += PlacedText(
                        line, x + indent + 26.0, y, width - indent - 26.0, body,
                    )
                }
            }
        }
        if (block.matchLeft.isNotEmpty()) {
            val rows = max(block.matchLeft.size, block.matchRight.size)
            val half = (columnWidth - numberWidth) / 2
            for (row in 0 until rows) {
                val left = block.matchLeft.getOrElse(row) { "" }
                val right = block.matchRight.getOrElse(row) { "" }
                val leftLines = wrapText(left, half - 44.0, body, false, serif, measurer)
                val rightLines = wrapText(right, half - 44.0, body, false, serif, measurer)
                val lines = max(leftLines.size, rightLines.size)
                for (lineIndex in 0 until lines) {
                    items += FlowItem(heightPt = lineHeight) { x, y, _, page ->
                        if (lineIndex == 0) {
                            page.texts += PlacedText(
                                "${row + 1}.", x + numberWidth, y, 26.0, body, bold = true,
                            )
                            if (right.isNotEmpty()) {
                                page.texts += PlacedText(
                                    optionLetter(row, options.optionCase),
                                    x + numberWidth + half, y, 26.0, body, bold = true,
                                )
                            }
                        }
                        leftLines.getOrNull(lineIndex)?.let { line ->
                            page.texts += PlacedText(
                                line, x + numberWidth + 26.0, y,
                                half - 44.0, body,
                            )
                        }
                        rightLines.getOrNull(lineIndex)?.let { line ->
                            page.texts += PlacedText(
                                line, x + numberWidth + half + 26.0, y,
                                half - 44.0, body,
                            )
                        }
                    }
                }
            }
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
