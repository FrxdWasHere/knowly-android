package io.github.frxdwashere.knowly.feature.print.export

import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.HeaderAlign
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocTheme
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintText
import io.github.frxdwashere.knowly.feature.print.model.PrintTextRun
import io.github.frxdwashere.knowly.feature.print.model.joinPrintText
import io.github.frxdwashere.knowly.feature.print.model.figures
import io.github.frxdwashere.knowly.feature.print.model.fitImageDisplayPt
import io.github.frxdwashere.knowly.feature.print.model.optionLetter
import io.github.frxdwashere.knowly.feature.print.model.questionNumberLabel
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

/**
 * Real DOCX (Office Open XML) generation with no third-party library:
 * a zip of `[Content_Types].xml`, package rels, `word/document.xml`,
 * styles, numbering, a footer with a page-number field, and core
 * properties, plus a running-header part carrying the
 * headerText/title exactly as pagination stamps it (suppressed on
 * a cover page via a first-page header). Paper size/margins come
 * from [PrintOptions] and the
 * document is always light — no dark background is ever emitted.
 * Two columns (#114) is a continuous two-column section after the
 * cover/title/exam-header prefix, which stays full-width; the
 * flashcard grid is its own column layout, so flashcard DOCX stays
 * single-column.
 */
object DocxGenerator {
    const val MIME: String =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    /**
     * Generate the DOCX. [images] holds the prepared raster per
     * image source: a prepared source embeds for real as a
     * `word/media/` part with a DrawingML inline figure; an absent
     * source (fetch/decode failed, or no loader ran) prints the
     * labelled `[Image: …]` placeholder paragraph, as web does.
     */
    fun generate(
        document: PrintDocument,
        options: PrintOptions,
        images: Map<String, PreparedPrintImage> = emptyMap(),
    ): ByteArray {
        val geometry = options.geometry()
        // One media part per distinct prepared source the document
        // actually prints, in first-use order.
        val media = document.blocks
            .flatMap { it.figures() }
            .mapNotNull { images[it.source] }
            .distinctBy { it.source }
            .mapIndexed { index, image ->
                DocxMedia(
                    image = image,
                    partName = "word/media/image${index + 1}." +
                        image.format.extension,
                    relId = "rIdImage${index + 1}",
                )
            }
        val mediaBySource = media.associateBy { it.image.source }
        val entries = linkedMapOf<String, ByteArray>(
            "[Content_Types].xml" to
                contentTypes(media, options).toByteArray(Charsets.UTF_8),
            "_rels/.rels" to packageRels().toByteArray(Charsets.UTF_8),
            "word/document.xml" to documentXml(
                document, options, geometry, mediaBySource,
            ).toByteArray(Charsets.UTF_8),
            "word/styles.xml" to
                stylesXml(document, options).toByteArray(Charsets.UTF_8),
            "word/numbering.xml" to
                numberingXml().toByteArray(Charsets.UTF_8),
            "word/footer1.xml" to
                footerXml(document, options).toByteArray(Charsets.UTF_8),
        )
        if (options.runningHeader) {
            entries["word/header1.xml"] =
                headerXml(document, options).toByteArray(Charsets.UTF_8)
            if (options.includeCover && options.coverAsPage) {
                // Cover sheet carries the masthead, not the running
                // header (pagination stamps non-cover pages only).
                entries["word/header2.xml"] =
                    emptyHeaderXml().toByteArray(Charsets.UTF_8)
            }
        }
        entries["word/_rels/document.xml.rels"] =
            documentRels(media, options).toByteArray(Charsets.UTF_8)
        entries["docProps/core.xml"] =
            coreProps(document).toByteArray(Charsets.UTF_8)
        for (part in media) {
            entries[part.partName] = part.image.bytes
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** One embedded media part + its relationship id. */
    private data class DocxMedia(
        val image: PreparedPrintImage,
        val partName: String,
        val relId: String,
    )

    // ------------------------------------------------------------ document

    private fun documentXml(
        document: PrintDocument,
        options: PrintOptions,
        geometry: PaperGeometry,
        mediaBySource: Map<String, DocxMedia>,
    ): String {
        val theme = options.effectiveDocTheme(document.themeId)
        // Cover/title + exam header: the full-width prefix a
        // two-column export keeps single-column (#114).
        val prefix = StringBuilder()
        if (options.includeCover) {
            options.effectiveHeaderText(document.headerText)
                ?.takeIf { it.isNotBlank() }?.let {
                    prefix.append(paragraph(it.uppercase(), style = "Eyebrow", options = options, theme = theme))
                }
            document.subject?.takeIf { it.isNotBlank() }?.let {
                prefix.append(paragraph(it.uppercase(), style = "Eyebrow", options = options, theme = theme))
            }
            prefix.append(paragraph(document.title, style = "Title", options = options, theme = theme))
            document.subtitle?.takeIf { it.isNotBlank() }?.let {
                prefix.append(paragraph(it, style = "Subtitle", options = options, theme = theme))
            }
            if (options.coverAsPage) prefix.append(pageBreakParagraph())
        }
        document.examHeader?.let { header ->
            if (header.showNameLines) {
                prefix.append(paragraph("Name: ${header.studentName.ifBlank { "________________________" }}", options = options, theme = theme))
                prefix.append(paragraph("Class / Section: ${header.studentClass.ifBlank { "________________________" }}", options = options, theme = theme))
                prefix.append(paragraph("Date: ${header.date.ifBlank { "________________________" }}", options = options, theme = theme))
            }
            val meta = listOfNotNull(
                header.totalPoints?.let { "Total: ${formatPoints(it)} points" },
                header.timeLimitMinutes?.let { "Time: ${formatPoints(it)} minutes" },
            )
            if (meta.isNotEmpty()) {
                prefix.append(paragraph(meta.joinToString(" · "), bold = true, options = options, theme = theme))
            }
            header.instructions?.takeIf { it.isNotBlank() }?.let {
                prefix.append(paragraph(it, italic = true, options = options, theme = theme))
            }
        }
        val body = StringBuilder()
        for (block in document.blocks) {
            body.append(blockXml(block, options, theme, mediaBySource))
        }
        // Section properties: paper size + margins in twips (1/1440in).
        val widthTwips = (geometry.widthPt * 20).roundToInt()
        val heightTwips = (geometry.heightPt * 20).roundToInt()
        fun marginTwips(mm: Double): Int = (PaperGeometry.mmToPt(mm) * 20).roundToInt()
        val orient = if (geometry.widthPt > geometry.heightPt) "landscape" else "portrait"
        fun sectionProperties(
            twoColumns: Boolean,
            continuous: Boolean,
            firstSection: Boolean = false,
        ): String =
            """
            <w:sectPr>
              ${if (continuous) "<w:type w:val=\"continuous\"/>" else ""}
              ${if (options.runningHeader) {
                "<w:headerReference w:type=\"default\" r:id=\"rIdHeader\"/>"
            } else {
                ""
            }}
              ${if (firstSection && options.runningHeader &&
                options.includeCover && options.coverAsPage
            ) {
                "<w:headerReference w:type=\"first\" " +
                    "r:id=\"rIdHeaderFirst\"/><w:titlePg/>"
            } else {
                ""
            }}
              <w:footerReference w:type="default" r:id="rIdFooter"/>
              <w:pgSz w:w="$widthTwips" w:h="$heightTwips" w:orient="$orient"/>
              <w:pgMar w:top="${marginTwips(geometry.margins.top)}"
                       w:right="${marginTwips(geometry.margins.right)}"
                       w:bottom="${marginTwips(geometry.margins.bottom)}"
                       w:left="${marginTwips(geometry.margins.left)}"
                       w:header="360" w:footer="360" w:gutter="0"/>
              ${if (twoColumns) "<w:cols w:space=\"480\" w:num=\"2\" w:equalWidth=\"1\"/>" else ""}
            </w:sectPr>
            """.trimIndent()
        val twoColumns = options.columnCount == 2 &&
            !(document.kind == PrintDocumentKind.DECK &&
                options.deckPrintMode == DeckPrintMode.FLASHCARDS)
        val documentBody = if (twoColumns && prefix.isNotEmpty()) {
            // Cover/title full-width, body in two columns on the
            // same page flow: a continuous section break, never a
            // forced new page (compact covers share page 1).
            prefix.toString() +
                "<w:p><w:pPr>" +
                sectionProperties(
                    twoColumns = false, continuous = false,
                    firstSection = true,
                ) +
                "</w:pPr></w:p>" +
                body.toString() +
                sectionProperties(twoColumns = true, continuous = true)
        } else {
            prefix.toString() + body.toString() +
                sectionProperties(
                    twoColumns = twoColumns, continuous = false,
                    firstSection = true,
                )
        }
        return xmlHeader() + """
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                        xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
              <w:body>$documentBody</w:body>
            </w:document>
        """.trimIndent()
    }

    private fun blockXml(
        block: PrintBlock,
        options: PrintOptions,
        theme: PrintDocTheme,
        mediaBySource: Map<String, DocxMedia> = emptyMap(),
        indentTwips: Int = 0,
        // Inside a structured quote: prose children print
        // italic in the muted colour, as the reader sets
        // quote children and pagination now places them.
        // Headings and mono code keep their own look.
        inQuote: Boolean = false,
    ): String = when (block) {
        is PrintBlock.Heading -> paragraph(
            block.text,
            style = "Heading${block.level.coerceIn(1, 3)}",
            indentTwips = indentTwips,
            options = options, theme = theme,
        )
        is PrintBlock.Paragraph -> paragraph(
            block.text, italic = block.italic || inQuote,
            colorHex = if (inQuote) theme.mutedHex else null,
            indentTwips = indentTwips,
            options = options, theme = theme,
        )
        is PrintBlock.Bullet -> if (block.marker != null) {
            // Renumbered ordered item: the number is literal
            // text, never the bullet numbering style on top of
            // it (which printed `• 1. text`).
            paragraph(
                PrintText.plain("${block.marker} ") + block.text,
                italic = inQuote,
                colorHex = if (inQuote) theme.mutedHex else null,
                indentTwips = indentTwips + 360 + block.level * 360,
                options = options, theme = theme,
            )
        } else {
            paragraph(
                block.text,
                italic = inQuote,
                colorHex = if (inQuote) theme.mutedHex else null,
                style = if (block.level > 0) "ListBullet2" else "ListBullet",
                // Inside a quote the direct indent must carry
                // the numbering level's own left/hanging, or it
                // overrides them and the bullet loses its hang.
                indentTwips = if (indentTwips == 0) {
                    0
                } else {
                    indentTwips + if (block.level > 0) 1080 else 720
                },
                hangingTwips = if (indentTwips == 0) 0 else 360,
                options = options, theme = theme,
            )
        }
        is PrintBlock.Callout -> {
            val sb = StringBuilder()
            // As bullets: a direct indent inside a quote
            // restates the Callout style's own 240/240 so the
            // box padding survives the override.
            val boxIndent = if (indentTwips == 0) 0 else indentTwips + 240
            val boxRight = if (indentTwips == 0) 0 else 240
            block.title?.let {
                sb.append(
                    paragraph(
                        it, bold = true, style = "Callout",
                        indentTwips = boxIndent,
                        rightIndentTwips = boxRight,
                        options = options, theme = theme,
                    ),
                )
            }
            sb.append(
                paragraph(
                    block.text, style = "Callout",
                    // Italic in a quote; ink kept, the
                    // callout wash is not a muted surface.
                    italic = inQuote,
                    indentTwips = boxIndent,
                    rightIndentTwips = boxRight,
                    options = options, theme = theme,
                ),
            )
            sb.toString()
        }
        is PrintBlock.Quote ->
            // Structured quote: children keep their own styles,
            // indented one step per nesting level, as
            // pagination indents them behind the accent bar;
            // prose children also take the reader's quote
            // italic/muted (see inQuote).
            block.children.joinToString("") { child ->
                blockXml(
                    child, options, theme, mediaBySource,
                    indentTwips = indentTwips + 360,
                    inQuote = true,
                )
            }
        is PrintBlock.DisplayMath -> paragraph(
            block.latex,
            center = true,
            italic = inQuote,
            colorHex = if (inQuote) theme.mutedHex else null,
            indentTwips = indentTwips,
            options = options, theme = theme,
        )
        is PrintBlock.Code -> paragraph(
            block.code,
            style = "Code",
            mono = true,
            indentTwips = if (indentTwips == 0) 0 else indentTwips + 240,
            rightIndentTwips = if (indentTwips == 0) 0 else 240,
            options = options, theme = theme,
        )
        is PrintBlock.Table -> tableXml(block, options, theme, inQuote = inQuote)
        is PrintBlock.QuestionBlock ->
            questionXml(block, options, theme, mediaBySource)
        is PrintBlock.AnswerKeyEntry -> paragraph(
            PrintText.plain(
                "${questionNumberLabel(block.number, options.numberStyle)} ",
            ) + block.answer +
                (block.explanation?.let {
                    PrintText.plain(" — ") + it
                } ?: PrintText.EMPTY),
            options = options, theme = theme,
        ) + (block.answerImages + block.explanationImages)
            .joinToString("") { figure ->
                imageXml(figure, options, theme, mediaBySource)
            }
        is PrintBlock.Flashcard ->
            paragraph(block.front, bold = true, style = "Callout", options = options, theme = theme) +
                (block.promptImages + block.frontImages)
                    .joinToString("") { figure ->
                        imageXml(figure, options, theme, mediaBySource)
                    } +
                paragraph(block.back, style = "Callout", options = options, theme = theme) +
                block.backImages.joinToString("") { figure ->
                    imageXml(figure, options, theme, mediaBySource)
                }
        is PrintBlock.Image -> imageXml(block, options, theme, mediaBySource)
        is PrintBlock.RuledLines -> buildString {
            repeat(block.count.coerceIn(0, 60)) {
                append(paragraph("________________________________________________________________", options = options, theme = theme))
            }
        }
        PrintBlock.Divider -> paragraph(
            "",
            bottomBorder = true,
            options = options, theme = theme,
        )
        PrintBlock.PageBreak -> pageBreakParagraph()
    }

    /**
     * Figure paragraph(s): the embedded DrawingML inline image
     * centred at the same display size pagination uses (column
     * width, web max-h-64 cap, never upscaled), then the caption
     * centred/italic/muted. Without a prepared media part this is
     * web's labelled `[Image: …]` placeholder — never a silent drop.
     */
    private fun imageXml(
        block: PrintBlock.Image,
        options: PrintOptions,
        theme: PrintDocTheme,
        mediaBySource: Map<String, DocxMedia>,
    ): String {
        val caption = block.caption?.takeIf { it.isNotBlank() }
        val captionXml = caption?.let {
            paragraph(it, style = "Caption", italic = true, options = options, theme = theme)
        } ?: ""
        val media = mediaBySource[block.source]
            ?: return paragraph(
                "[Image: ${block.alt?.takeIf { it.isNotBlank() } ?: caption ?: "image"}]",
                style = "Caption",
                italic = true,
                options = options,
                theme = theme,
            ) + captionXml
        val image = media.image
        val (widthPt, heightPt) = fitImageDisplayPt(
            image.widthPx, image.heightPx, options.columnWidthPt(),
        )
        // DrawingML extent is in EMUs: 12700 per point.
        val cx = (widthPt * 12700).roundToInt().coerceAtLeast(1)
        val cy = (heightPt * 12700).roundToInt().coerceAtLeast(1)
        val name = escapeXml(
            block.alt?.takeIf { it.isNotBlank() } ?: caption ?: "Image",
        )
        val drawing = """
            <w:p><w:pPr><w:jc w:val="center"/><w:keepNext/></w:pPr><w:r><w:drawing>
            <wp:inline xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" distT="0" distB="0" distL="0" distR="0">
            <wp:extent cx="$cx" cy="$cy"/>
            <wp:docPr id="${media.relId.removePrefix("rIdImage")}" name="$name" descr="$name"/>
            <a:graphic xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
            <a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture">
            <pic:pic xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
            <pic:nvPicPr><pic:cNvPr id="0" name="$name" descr="$name"/><pic:cNvPicPr/></pic:nvPicPr>
            <pic:blipFill><a:blip r:embed="${media.relId}"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>
            <pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="$cx" cy="$cy"/></a:xfrm>
            <a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr>
            </pic:pic></a:graphicData></a:graphic></wp:inline>
            </w:drawing></w:r></w:p>
        """.trimIndent().replace("\n", "")
        return drawing + captionXml
    }

    private fun questionXml(
        block: PrintBlock.QuestionBlock,
        options: PrintOptions,
        theme: PrintDocTheme,
        mediaBySource: Map<String, DocxMedia> = emptyMap(),
    ): String {
        val sb = StringBuilder()
        val points = block.points?.let { " (${formatPoints(it)} pt)" } ?: ""
        sb.append(
            paragraph(
                PrintText.plain(
                    "${questionNumberLabel(block.number, options.numberStyle)} ",
                ) + block.prompt + points,
                options = options, theme = theme,
                keepNext = true,
            ),
        )
        // Prompt figures embed between the prompt and the word
        // bank / options, exactly where pagination places them.
        for (figure in block.promptImages) {
            sb.append(imageXml(figure, options, theme, mediaBySource))
        }
        if (block.wordBank.isNotEmpty()) {
            sb.append(
                paragraph(
                    block.wordBank.joinPrintText("   ·   "),
                    style = "Callout",
                    options = options, theme = theme,
                ),
            )
        }
        for (figure in block.wordBankImages) {
            sb.append(imageXml(figure, options, theme, mediaBySource))
        }
        block.options.forEachIndexed { index, option ->
            sb.append(
                paragraph(
                    PrintText.plain(
                        "${optionLetter(index, options.optionCase)} ",
                    ) + option,
                    indentTwips = 720,
                    options = options, theme = theme,
                ),
            )
            // The option's own figures embed directly under it.
            for (figure in block.optionImages
                .getOrElse(index) { emptyList() }
            ) {
                sb.append(
                    imageXml(figure, options, theme, mediaBySource),
                )
            }
        }
        if (block.matchLeft.isNotEmpty()) {
            val rows = maxOf(block.matchLeft.size, block.matchRight.size)
            val tableRows = (0 until rows).map { row ->
                listOf(
                    PrintText.plain("${row + 1}. ") +
                        block.matchLeft
                            .getOrElse(row) { PrintText.EMPTY },
                    if (row < block.matchRight.size) {
                        PrintText.plain(
                            "${optionLetter(row, options.optionCase)} ",
                        ) + block.matchRight[row]
                    } else {
                        PrintText.EMPTY
                    },
                )
            }
            sb.append(tableXml(PrintBlock.Table(emptyList(), tableRows), options, theme))
        }
        for (figure in block.matchImages) {
            sb.append(imageXml(figure, options, theme, mediaBySource))
        }
        repeat(block.answerLines.coerceIn(0, 8)) {
            sb.append(paragraph("________________________________________________________________", options = options, theme = theme))
        }
        return sb.toString()
    }

    private fun tableXml(
        block: PrintBlock.Table,
        options: PrintOptions,
        theme: PrintDocTheme,
        inQuote: Boolean = false,
    ): String {
        val sb = StringBuilder()
        sb.append("<w:tbl><w:tblPr><w:tblW w:w=\"0\" w:type=\"auto\"/>")
        sb.append(
            "<w:tblBorders>" +
                listOf("top", "left", "bottom", "right", "insideH", "insideV")
                    .joinToString("") {
                        "<w:$it w:val=\"single\" w:sz=\"4\" w:space=\"0\" " +
                            "w:color=\"${theme.borderHex.removePrefix("#")}\"/>"
                    } +
                "</w:tblBorders></w:tblPr>",
        )
        fun row(cells: List<PrintText>, bold: Boolean, shade: Boolean) {
            sb.append("<w:tr>")
            for (cell in cells) {
                sb.append("<w:tc><w:tcPr>")
                if (shade) {
                    sb.append(
                        "<w:shd w:val=\"clear\" w:color=\"auto\" " +
                            "w:fill=\"${theme.washHex.removePrefix("#")}\"/>",
                    )
                }
                sb.append("</w:tcPr>")
                sb.append(
                    paragraph(
                        cell, bold = bold,
                        italic = inQuote,
                        // Muted only off the header wash.
                        colorHex = if (inQuote && !shade) {
                            theme.mutedHex
                        } else {
                            null
                        },
                        options = options, theme = theme,
                    ),
                )
                sb.append("</w:tc>")
            }
            sb.append("</w:tr>")
        }
        val hasLabels = block.rowLabels.isNotEmpty()
        if (block.columns.isNotEmpty()) {
            row(
                (if (hasLabels) {
                    listOf(PrintText.EMPTY)
                } else {
                    emptyList()
                }) + block.columns,
                bold = true,
                shade = options.printStyle.name == "DESIGN",
            )
        }
        block.rows.forEachIndexed { index, cells ->
            row(
                (if (hasLabels) {
                    listOf(
                        block.rowLabels
                            .getOrElse(index) { PrintText.EMPTY },
                    )
                } else {
                    emptyList()
                }) + cells,
                bold = false,
                shade = false,
            )
        }
        sb.append("</w:tbl>")
        sb.append(paragraph("", options = options, theme = theme))
        return sb.toString()
    }

    /** Plain label text through [paragraph] (document face). */
    private fun paragraph(
        text: String,
        style: String? = null,
        bold: Boolean = false,
        italic: Boolean = false,
        mono: Boolean = false,
        colorHex: String? = null,
        indentTwips: Int = 0,
        rightIndentTwips: Int = 0,
        hangingTwips: Int = 0,
        bottomBorder: Boolean = false,
        keepNext: Boolean = false,
        center: Boolean = false,
        options: PrintOptions,
        theme: PrintDocTheme = PrintDocThemes.byId(null),
    ): String = paragraph(
        PrintText.plain(text), style, bold, italic, mono, colorHex,
        indentTwips, rightIndentTwips, hangingTwips, bottomBorder,
        keepNext, center, options, theme,
    )

    private fun paragraph(
        text: PrintText,
        style: String? = null,
        bold: Boolean = false,
        italic: Boolean = false,
        mono: Boolean = false,
        colorHex: String? = null,
        indentTwips: Int = 0,
        rightIndentTwips: Int = 0,
        hangingTwips: Int = 0,
        bottomBorder: Boolean = false,
        keepNext: Boolean = false,
        center: Boolean = false,
        options: PrintOptions,
        theme: PrintDocTheme = PrintDocThemes.byId(null),
    ): String {
        val align = if (center) {
            "center"
        } else if (style == "Title" || style == "Subtitle" || style == "Eyebrow") {
            if (options.headerAlign == HeaderAlign.CENTER) "center" else "left"
        } else {
            null
        }
        val pPr = StringBuilder("<w:pPr>")
        style?.let { pPr.append("<w:pStyle w:val=\"$it\"/>") }
        if (keepNext) pPr.append("<w:keepNext/>")
        if (indentTwips > 0 || rightIndentTwips > 0 || hangingTwips > 0) {
            pPr.append("<w:ind")
            if (indentTwips > 0) pPr.append(" w:left=\"$indentTwips\"")
            if (rightIndentTwips > 0) {
                pPr.append(" w:right=\"$rightIndentTwips\"")
            }
            if (hangingTwips > 0) {
                pPr.append(" w:hanging=\"$hangingTwips\"")
            }
            pPr.append("/>")
        }
        align?.let { pPr.append("<w:jc w:val=\"$it\"/>") }
        if (bottomBorder) {
            pPr.append(
                "<w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"4\" " +
                    "w:color=\"${theme.borderHex.removePrefix("#")}\"/></w:pBdr>",
            )
        }
        pPr.append("</w:pPr>")
        // Run properties per run: an inline code span (or the
        // whole paragraph, for fenced code) takes Consolas
        // whatever the document face, and stays upright in the
        // foreground as pagination places it (the quote muted
        // colour is prose-only); bold carries over.
        fun runProperties(runMono: Boolean): String {
            val runItalic = italic && !runMono
            val runColorHex = if (runMono) null else colorHex
            if (!bold && !runItalic && !runMono && runColorHex == null) {
                return ""
            }
            val rPr = StringBuilder("<w:rPr>")
            if (runColorHex != null) {
                rPr.append(
                    "<w:color w:val=\"" +
                        runColorHex.removePrefix("#").uppercase() +
                        "\"/>",
                )
            }
            if (runMono) {
                rPr.append(
                    "<w:rFonts w:ascii=\"Consolas\" " +
                        "w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>",
                )
            }
            if (bold) rPr.append("<w:b/>")
            if (runItalic) rPr.append("<w:i/>")
            rPr.append("</w:rPr>")
            return rPr.toString()
        }
        // Lines join with a real break: adjacent runs with no
        // <w:br/> render as one concatenated line in Word, so
        // multi-line text (code, quotes, prompts) lost its
        // line breaks in DOCX while PDF kept them. A newline
        // inside a code span breaks the line the same way.
        val lines = mutableListOf<List<PrintTextRun>>()
        var line = mutableListOf<PrintTextRun>()
        for (run in text.runs) {
            run.text.split("\n").forEachIndexed { index, part ->
                if (index > 0) {
                    lines += line
                    line = mutableListOf()
                }
                if (part.isNotEmpty()) {
                    line += PrintTextRun(part, run.code)
                }
            }
        }
        lines += line
        val runs = lines.mapIndexed { index, lineRuns ->
            val breakRun = if (index == 0) {
                ""
            } else {
                "<w:r><w:br/></w:r>"
            }
            val lineXml = if (lineRuns.isEmpty()) {
                "<w:r>${runProperties(mono)}" +
                    "<w:t xml:space=\"preserve\"></w:t></w:r>"
            } else {
                lineRuns.joinToString("") { run ->
                    "<w:r>${runProperties(mono || run.code)}" +
                        "<w:t xml:space=\"preserve\">" +
                        "${escapeXml(run.text)}</w:t></w:r>"
                }
            }
            breakRun + lineXml
        }.joinToString("")
        return "<w:p>$pPr$runs</w:p>"
    }

    private fun pageBreakParagraph(): String =
        "<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>"

    // ------------------------------------------------------------ parts

    private fun xmlHeader(): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"

    private fun contentTypes(
        media: List<DocxMedia>,
        options: PrintOptions,
    ): String {
        val imageDefaults = media
            .map { it.image.format }
            .distinct()
            .joinToString("") { format ->
                "  <Default Extension=\"${format.extension}\" " +
                    "ContentType=\"${format.mimeType}\"/>\n"
            }
        return xmlHeader() + """
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
          <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
          <Default Extension="xml" ContentType="application/xml"/>
        $imageDefaults
          <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
          <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
          <Override PartName="/word/numbering.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml"/>
          <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
          ${if (options.runningHeader) {
              "<Override PartName=\"/word/header1.xml\" " +
                  "ContentType=\"application/vnd.openxmlformats-" +
                  "officedocument.wordprocessingml.header+xml\"/>"
          } else {
              ""
          }}
          ${if (options.runningHeader && options.includeCover &&
              options.coverAsPage
          ) {
              "<Override PartName=\"/word/header2.xml\" " +
                  "ContentType=\"application/vnd.openxmlformats-" +
                  "officedocument.wordprocessingml.header+xml\"/>"
          } else {
              ""
          }}
          <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
        </Types>
    """.trimIndent()
    }

    private fun packageRels(): String = xmlHeader() + """
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
          <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
        </Relationships>
    """.trimIndent()

    private fun documentRels(
        media: List<DocxMedia>,
        options: PrintOptions,
    ): String {
        val imageRels = media.joinToString("") { part ->
            "  <Relationship Id=\"${part.relId}\" " +
                "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" " +
                "Target=\"${part.partName.removePrefix("word/")}\"/>\n"
        }
        return xmlHeader() + """
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
          <Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
          <Relationship Id="rIdNumbering" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/numbering" Target="numbering.xml"/>
          <Relationship Id="rIdFooter" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
          ${if (options.runningHeader) {
              "<Relationship Id=\"rIdHeader\" " +
                  "Type=\"http://schemas.openxmlformats.org/" +
                  "officeDocument/2006/relationships/header\" " +
                  "Target=\"header1.xml\"/>"
          } else {
              ""
          }}
          ${if (options.runningHeader && options.includeCover &&
              options.coverAsPage
          ) {
              "<Relationship Id=\"rIdHeaderFirst\" " +
                  "Type=\"http://schemas.openxmlformats.org/" +
                  "officeDocument/2006/relationships/header\" " +
                  "Target=\"header2.xml\"/>"
          } else {
              ""
          }}
        $imageRels</Relationships>
    """.trimIndent()
    }

    private fun stylesXml(document: PrintDocument, options: PrintOptions): String {
        val theme = options.effectiveDocTheme(document.themeId)
        val font = when {
            options.typeface == PaperTypeface.SERIF ||
                (options.typeface == PaperTypeface.THEME &&
                    theme.typeface == PaperTypeface.SERIF) -> "Georgia"
            options.typeface == PaperTypeface.MONO ||
                (options.typeface == PaperTypeface.THEME &&
                    theme.typeface == PaperTypeface.MONO) -> "Consolas"
            else -> "Calibri"
        }
        val bodyHalfPoints = (options.bodyPt * 2).roundToInt()
        val accent = options.effectiveAccentHex(document.themeId).removePrefix("#").uppercase()
        val wash = theme.washHex.removePrefix("#").uppercase()
        val friendly = options.printStyle.name == "FRIENDLY"
        // Pagination headings wear the accent in DESIGN, ink in
        // FRIENDLY; the masthead eyebrow keeps the accent either way.
        val headingColor = if (friendly) {
            theme.inkHex.removePrefix("#").uppercase()
        } else {
            accent
        }
        // Callout box as pagination draws it: palette wash fill
        // (DESIGN only) inside an accent left rule.
        val calloutExtra = "<w:ind w:left=\"240\" w:right=\"240\"/>" +
            "<w:pBdr><w:left w:val=\"single\" w:sz=\"18\" " +
            "w:space=\"8\" w:color=\"$accent\"/></w:pBdr>" +
            if (friendly) {
                ""
            } else {
                "<w:shd w:val=\"clear\" w:color=\"auto\" " +
                    "w:fill=\"$wash\"/>"
            }
        val ink = theme.inkHex.removePrefix("#").uppercase()
        val muted = theme.mutedHex.removePrefix("#").uppercase()
        fun style(
            id: String,
            name: String,
            sizeHalfPoints: Int,
            bold: Boolean = false,
            color: String = ink,
            before: Int = 0,
            after: Int = 120,
            basedOn: String = "Normal",
            extra: String = "",
        ): String = """
            <w:style w:type="paragraph" w:styleId="$id">
              <w:name w:val="$name"/>
              <w:basedOn w:val="$basedOn"/>
              <w:pPr><w:spacing w:before="$before" w:after="$after" w:line="320" w:lineRule="auto"/>$extra</w:pPr>
              <w:rPr>${if (bold) "<w:b/>" else ""}<w:color w:val="$color"/>
                <w:sz w:val="$sizeHalfPoints"/><w:szCs w:val="$sizeHalfPoints"/></w:rPr>
            </w:style>
        """.trimIndent()
        return xmlHeader() + """
            <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:docDefaults><w:rPrDefault><w:rPr>
                <w:rFonts w:ascii="$font" w:hAnsi="$font" w:cs="$font"/>
                <w:color w:val="$ink"/>
                <w:sz w:val="$bodyHalfPoints"/><w:szCs w:val="$bodyHalfPoints"/>
                <w:lang w:val="en-PH"/>
              </w:rPr></w:rPrDefault></w:docDefaults>
              <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
                <w:name w:val="Normal"/>
                <w:pPr><w:spacing w:after="120" w:line="320" w:lineRule="auto"/></w:pPr>
              </w:style>
              ${style("Title", "Title", (options.bodyPt * 2 * 2.2).roundToInt(), bold = true, after = 160)}
              ${style("Subtitle", "Subtitle", (options.bodyPt * 2 * 1.15).roundToInt(), color = muted)}
              ${style("Eyebrow", "Eyebrow", 19, bold = true, color = accent, after = 60)}
              ${style("Heading1", "heading 1", (options.bodyPt * 2 * 1.55).roundToInt(), bold = true, color = headingColor, before = 280, after = 120, extra = "<w:keepNext/>")}
              ${style("Heading2", "heading 2", (options.bodyPt * 2 * 1.3).roundToInt(), bold = true, color = headingColor, before = 220, after = 100, extra = "<w:keepNext/>")}
              ${style("Heading3", "heading 3", (options.bodyPt * 2 * 1.12).roundToInt(), bold = true, color = headingColor, before = 180, after = 80, extra = "<w:keepNext/>")}
              ${style("Callout", "Callout", bodyHalfPoints, after = 80, extra = calloutExtra)}
              ${style("Code", "Code", bodyHalfPoints, after = 80, extra = calloutExtra)}
              ${style("Caption", "Caption", (options.bodyPt * 2 * 0.85).roundToInt(), color = muted, after = 120, extra = "<w:jc w:val=\"center\"/>")}
              <w:style w:type="paragraph" w:styleId="ListBullet">
                <w:name w:val="List Bullet"/><w:basedOn w:val="Normal"/>
                <w:pPr><w:numPr><w:ilvl w:val="0"/><w:numId w:val="1"/></w:numPr>
                <w:spacing w:after="60"/></w:pPr>
              </w:style>
              <w:style w:type="paragraph" w:styleId="ListBullet2">
                <w:name w:val="List Bullet 2"/><w:basedOn w:val="Normal"/>
                <w:pPr><w:numPr><w:ilvl w:val="1"/><w:numId w:val="1"/></w:numPr>
                <w:spacing w:after="60"/></w:pPr>
              </w:style>
            </w:styles>
        """.trimIndent()
    }

    private fun numberingXml(): String = xmlHeader() + """
        <w:numbering xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
          <w:abstractNum w:abstractNumId="0">
            <w:lvl w:ilvl="0"><w:start w:val="1"/><w:numFmt w:val="bullet"/>
              <w:lvlText w:val="•"/><w:lvlJc w:val="left"/>
              <w:pPr><w:ind w:left="720" w:hanging="360"/></w:pPr></w:lvl>
            <w:lvl w:ilvl="1"><w:start w:val="1"/><w:numFmt w:val="bullet"/>
              <w:lvlText w:val="–"/><w:lvlJc w:val="left"/>
              <w:pPr><w:ind w:left="1080" w:hanging="360"/></w:pPr></w:lvl>
          </w:abstractNum>
          <w:num w:numId="1"><w:abstractNumId w:val="0"/></w:num>
        </w:numbering>
    """.trimIndent()

    /**
     * Running header part: the same text pagination stamps on every
     * non-cover sheet (studio headerText, else the document's, else
     * the title; blank falls back to the title), muted over an
     * accent rule — so headerText renders in DOCX even with the
     * cover off, not only as the cover masthead.
     */
    private fun headerXml(
        document: PrintDocument,
        options: PrintOptions,
    ): String {
        val theme = options.effectiveDocTheme(document.themeId)
        val muted = theme.mutedHex.removePrefix("#").uppercase()
        val accent = options.effectiveAccentHex(document.themeId)
            .removePrefix("#").uppercase()
        val text = escapeXml(
            options.effectiveHeaderText(document.headerText)
                ?.takeIf { it.isNotBlank() } ?: document.title,
        )
        val align = if (options.headerAlign == HeaderAlign.CENTER) {
            "center"
        } else {
            "left"
        }
        return xmlHeader() +
            "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/" +
            "wordprocessingml/2006/main\">" +
            "<w:p><w:pPr><w:jc w:val=\"$align\"/>" +
            "<w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" " +
            "w:space=\"4\" w:color=\"$accent\"/></w:pBdr></w:pPr>" +
            "<w:r><w:rPr><w:color w:val=\"$muted\"/>" +
            "<w:sz w:val=\"17\"/></w:rPr>" +
            "<w:t xml:space=\"preserve\">$text</w:t></w:r></w:p></w:hdr>"
    }

    /** Empty first-page header: the cover sheet stays unstamped. */
    private fun emptyHeaderXml(): String = xmlHeader() +
        "<w:hdr xmlns:w=\"http://schemas.openxmlformats.org/" +
        "wordprocessingml/2006/main\"><w:p/></w:hdr>"

    private fun footerXml(document: PrintDocument, options: PrintOptions): String {
        val muted = options.effectiveDocTheme(document.themeId).mutedHex.removePrefix("#").uppercase()
        val text = when (options.footerStyle.name) {
            "PLAIN" -> escapeXml(document.footerText ?: document.title)
            "NONE" -> ""
            else -> null // page-number field below
        }
        val content = if (text != null) {
            if (text.isEmpty()) {
                "<w:p/>"
            } else {
                "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>" +
                    "<w:r><w:rPr><w:color w:val=\"$muted\"/><w:sz w:val=\"17\"/></w:rPr>" +
                    "<w:t xml:space=\"preserve\">$text</w:t></w:r></w:p>"
            }
        } else {
            val label = if (options.footerStyle.name == "OF") "Page " else "Page "
            val ofField = if (options.footerStyle.name == "OF") {
                "<w:r><w:t xml:space=\"preserve\"> of </w:t></w:r>" +
                    fieldRun(" NUMPAGES ")
            } else {
                ""
            }
            "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>" +
                "<w:r><w:rPr><w:color w:val=\"$muted\"/><w:sz w:val=\"17\"/></w:rPr>" +
                "<w:t xml:space=\"preserve\">$label</w:t></w:r>" +
                fieldRun(" PAGE ") + ofField + "</w:p>"
        }
        return xmlHeader() +
            "<w:ftr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
            content + "</w:ftr>"
    }

    private fun fieldRun(instruction: String): String =
        "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>" +
            "<w:r><w:instrText xml:space=\"preserve\">$instruction</w:instrText></w:r>" +
            "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"

    private fun coreProps(document: PrintDocument): String = xmlHeader() + """
        <cp:coreProperties
            xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
            xmlns:dc="http://purl.org/dc/elements/1.1/">
          <dc:title>${escapeXml(document.title)}</dc:title>
          <dc:creator>Knowly</dc:creator>
          <cp:lastModifiedBy>Knowly</cp:lastModifiedBy>
        </cp:coreProperties>
    """.trimIndent()

    fun escapeXml(text: String): String = buildString {
        for (ch in text) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> if (ch.code >= 0x20 || ch == '\t') append(ch)
            }
        }
    }

    private fun formatPoints(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else "%.1f".format(value)
}
