package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.MonoApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.imageSources
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remaining print markdown parity with the reader
 * (`feature/reader` Markdown.kt / ReaderText.kt): display
 * math is its own block, structure inside a quote survives,
 * ordered lists renumber from their first marker, and
 * fenced code prints in a mono face. Print used to collapse
 * `$$…$$` into the paragraph with delimiters showing,
 * flatten quoted headings/lists/code to callout text, print
 * `• 1.` with the authored (often lazy `1. 1. 1.`) numbers,
 * and set code in the document face measured proportionally.
 */
class PrintMarkdownRemainingParityTest {

    private val options = PrintOptions(
        includeCover = false,
        runningHeader = false,
        footerStyle = PaperFooterStyle.NONE,
    )

    private fun document(blocks: List<PrintBlock>) = PrintDocument(
        title = "Parity",
        kind = PrintDocumentKind.MODULE,
        blocks = blocks,
    )

    private fun documentXml(blocks: List<PrintBlock>): String {
        val entries = linkedMapOf<String, String>()
        ZipInputStream(
            ByteArrayInputStream(
                DocxGenerator.generate(document(blocks), options),
            ),
        ).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] =
                    zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return entries.getValue("word/document.xml")
    }

    // ------------------------------------------------ display math

    @Test
    fun displayMathIsItsOwnBlock() {
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Before"),
                PrintBlock.DisplayMath("\\frac{a}{b}"),
                PrintBlock.Paragraph("After"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Before\n\n\$\$\\frac{a}{b}\$\$\n\nAfter",
            ),
        )
        // Multi-line, interrupting a paragraph with no blank
        // lines around it, as the reader's startsBlock does.
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Intro"),
                PrintBlock.DisplayMath("x^2 +\ny^2"),
                PrintBlock.Paragraph("Outro"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Intro\n\$\$\nx^2 +\ny^2\n\$\$\nOutro",
            ),
        )
        // Unclosed display math consumes to end of input.
        assertEquals(
            listOf(PrintBlock.DisplayMath("x^2")),
            PrintDocumentBuilders.markdownToBlocks("\$\$\nx^2"),
        )
        // Inline display math mid-paragraph stays inline.
        assertEquals(
            listOf(
                PrintBlock.Paragraph(
                    "Energy \$\$E = mc^2\$\$ here",
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Energy \$\$E = mc^2\$\$ here",
            ),
        )
    }

    @Test
    fun displayMathPaginatesCentredAndExports() {
        val blocks = listOf(
            PrintBlock.DisplayMath("\\frac{a}{b}"),
        )
        val texts = PrintPaginator.paginate(document(blocks), options)
            .flatMap { it.texts }
        val math = texts.first { it.text == "\\frac{a}{b}" }
        assertEquals(PlacedAlign.CENTER, math.align)
        assertTrue(math.fontSizePt > options.bodyPt)

        // Vector PDF reads the latex as glyph text, with no
        // delimiters left showing.
        val pdf = PdfGenerator.generate(document(blocks), options)
            .toString(Charsets.ISO_8859_1)
        assertTrue(pdf, pdf.contains("(\\(a\\)/\\(b\\)) Tj"))
        assertFalse(pdf.contains("\$\$"))

        // DOCX centres the latex as its own paragraph.
        val xml = documentXml(blocks)
        assertTrue(xml.contains("<w:jc w:val=\"center\"/>"))
        assertTrue(xml.contains("\\frac{a}{b}"))
    }

    // ------------------------------------------------ quotes

    @Test
    fun structureInsideQuoteSurvives() {
        assertEquals(
            listOf(
                PrintBlock.Quote(
                    listOf(
                        PrintBlock.Heading(2, "Quoted title"),
                        PrintBlock.Bullet(
                            "first", marker = "1.",
                        ),
                        PrintBlock.Bullet(
                            "second", marker = "2.",
                        ),
                        PrintBlock.Code(
                            code = "val x = 1",
                            language = "kotlin",
                        ),
                        PrintBlock.DisplayMath("x^2"),
                    ),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "> ## Quoted title\n" +
                    "> 1. first\n" +
                    "> 1. second\n" +
                    "> ```kotlin\n" +
                    "> val x = 1\n" +
                    "> ```\n" +
                    "> \$\$x^2\$\$",
            ),
        )
        // A quoted table is a table, not pipe text.
        val quotedTable = PrintDocumentBuilders.markdownToBlocks(
            "> | A | B |\n> | --- | --- |\n> | 1 | 2 |",
        ).single() as PrintBlock.Quote
        assertEquals(
            PrintBlock.Table.ofStrings(
                columns = listOf("A", "B"),
                rows = listOf(listOf("1", "2")),
            ),
            quotedTable.children.single(),
        )
        // A figure inside a quote is prepared like a
        // top-level figure.
        val quotedFigure = document(
            PrintDocumentBuilders.markdownToBlocks(
                "> ## Look\n> ![diagram](img.png)",
            ),
        )
        assertEquals(listOf("img.png"), quotedFigure.imageSources())
    }

    @Test
    fun structuredQuotePaginatesIndentedBehindBar() {
        val blocks = PrintDocumentBuilders.markdownToBlocks(
            "Outside\n\n> ## Inside\n> - item\n> ```\n> code\n> ```",
        )
        val page = PrintPaginator.paginate(document(blocks), options)
            .single()
        val outside = page.texts.first { it.text == "Outside" }
        val heading = page.texts.first { it.text == "Inside" }
        val item = page.texts.first { it.text == "item" }
        val code = page.texts.first { it.text == "code" }
        assertTrue(heading.xPt > outside.xPt)
        assertTrue(item.xPt > outside.xPt)
        assertTrue(code.xPt > outside.xPt)
        assertTrue(code.mono)
        // The accent bar is a vertical rule left of the text.
        assertTrue(
            page.rules.any {
                it.x1Pt == it.x2Pt && it.x1Pt < heading.xPt &&
                    it.y2Pt > it.y1Pt
            },
        )

        // DOCX indents the quoted children, heading style kept.
        val xml = documentXml(blocks)
        assertTrue(xml.contains("Heading2"))
        assertTrue(xml.contains("<w:ind w:left=\"360\"/>"))
    }

    // ------------------------------------------------ ordered lists

    @Test
    fun orderedListsRenumberFromFirstMarker() {
        // Lazy numbering renumbers; the start number and the
        // `)` form are honoured; a blank line starts a new
        // list from its own first marker.
        assertEquals(
            listOf(
                PrintBlock.Bullet("one", marker = "1."),
                PrintBlock.Bullet("two", marker = "2."),
                PrintBlock.Bullet("three", marker = "3."),
                PrintBlock.Bullet("later", marker = "3."),
                PrintBlock.Bullet("next", marker = "4."),
                PrintBlock.Bullet("restart", marker = "1."),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "1. one\n1. two\n7. three\n\n" +
                    "3) later\n9) next\n\n1. restart",
            ),
        )
        // Reader grouping: one run, first marker decides.
        // Ordered-first numbers every item in run order,
        // nested included; unordered-first bullets them all.
        assertEquals(
            listOf(
                PrintBlock.Bullet("top", marker = "1."),
                PrintBlock.Bullet("sub", level = 1, marker = "2."),
                PrintBlock.Bullet("plain", marker = "3."),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "1. top\n  1. sub\n- plain",
            ),
        )
        assertEquals(
            listOf(
                PrintBlock.Bullet("top"),
                PrintBlock.Bullet("numbered"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "- top\n1. numbered",
            ),
        )
    }

    @Test
    fun numberedItemsPrintNumberNotBullet() {
        val blocks = (1..10).map {
            PrintBlock.Bullet("item $it", marker = "$it.")
        }
        val page = PrintPaginator.paginate(document(blocks), options)
            .single()
        assertTrue(page.texts.none { it.text == "•" })
        val ten = page.texts.first { it.text == "10." }
        val itemTen = page.texts.first { it.text == "item 10" }
        // The wide marker ends before the text starts.
        assertTrue(
            ten.xPt +
                MonoApproxTextMeasurer.widthPt(
                    "10.", ten.fontSizePt, true, false,
                ) <= itemTen.xPt,
        )

        // DOCX: literal number, no bullet numbering style.
        val xml = documentXml(
            listOf(PrintBlock.Bullet("first", marker = "1.")),
        )
        assertTrue(xml.contains("1. first"))
        assertFalse(xml.contains("ListBullet"))
    }

    // ------------------------------------------------ mono code

    @Test
    fun codePrintsMonoMeasuredAtCourierAdvance() {
        val blocks = listOf(
            PrintBlock.Paragraph("prose"),
            PrintBlock.Code(code = "i".repeat(200)),
        )
        val texts = PrintPaginator
            .paginate(document(blocks), options)
            .flatMap { it.texts }
        assertFalse(texts.first { it.text == "prose" }.mono)
        val codeLines = texts.filter { it.mono }
        assertTrue(codeLines.size > 1)
        for (line in codeLines) {
            assertTrue(
                line.text,
                MonoApproxTextMeasurer.widthPt(
                    line.text, line.fontSizePt, false, false,
                ) <= line.widthPt + 0.001,
            )
        }
        assertEquals(200, codeLines.sumOf { it.text.length })
    }

    @Test
    fun codePrintsInCourierInSansPdfVerbatim() {
        val blocks = listOf(
            PrintBlock.Paragraph("prose"),
            PrintBlock.Code(code = "print(\"\\alpha\")"),
        )
        val pdf = PdfGenerator.generate(
            document(blocks),
            options.copy(typeface = PaperTypeface.SANS),
        ).toString(Charsets.ISO_8859_1)
        // Courier family embedded for the code line only;
        // prose stays Helvetica.
        assertTrue(pdf.contains("/BaseFont /Courier"))
        assertTrue(pdf.contains("/BaseFont /Helvetica"))
        assertTrue(pdf, pdf.contains("/F6 "))
        // Code is verbatim: the LaTeX-looking source is not
        // read as a glyph (backslash escaped for the literal).
        assertTrue(pdf, pdf.contains("alpha"))
        assertFalse(pdf.contains("\u03b1"))
    }

    @Test
    fun monoDocumentNeedsNoExtraCourierFonts() {
        val blocks = listOf(PrintBlock.Code(code = "val x = 1"))
        val pdf = PdfGenerator.generate(
            document(blocks),
            options.copy(typeface = PaperTypeface.MONO),
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/BaseFont /Courier"))
        assertFalse(pdf.contains("/F6 "))
        assertTrue(pdf, pdf.contains("/F1 "))
    }
}
