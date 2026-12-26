package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintPalette
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reader quote style in print (ReaderText `MdNode.Quote`:
 * children italic in the muted colour). Structured-quote
 * children used to print upright in ink, indistinguishable
 * from the body around them except for the accent bar.
 * Headings and mono code keep their own look, as in the
 * reader, and muted never lands on a wash box, where it is
 * not guaranteed 4.5:1 (see PrintContrastTest).
 */
class PrintQuoteStyleParityTest {

    private val options = PrintOptions(
        includeCover = false,
        runningHeader = false,
        footerStyle = PaperFooterStyle.NONE,
    )

    // Default print run: classic theme, DESIGN style.
    private val theme = PrintDocThemes.byId(null)

    private fun document(blocks: List<PrintBlock>) = PrintDocument(
        title = "Quote",
        kind = PrintDocumentKind.MODULE,
        blocks = blocks,
    )

    private val quotedBlocks = PrintDocumentBuilders.markdownToBlocks(
        "Outside words\n\n" +
            "> ## Inside\n" +
            "> quoted words\n" +
            "> - item\n" +
            "> ```\n" +
            "> code\n" +
            "> ```\n" +
            "> \$\$x^2\$\$\n" +
            "> | A | B |\n" +
            "> | --- | --- |\n" +
            "> | 1 | 2 |",
    )

    @Test
    fun quoteChildrenPaginateItalicMuted() {
        val texts = PrintPaginator
            .paginate(document(quotedBlocks), options)
            .flatMap { it.texts }
        fun text(value: String) = texts.first { it.text == value }

        // Body outside the quote is untouched.
        val outside = text("Outside words")
        assertFalse(outside.italic)
        assertEquals(theme.inkHex, outside.colorHex)

        // A plain bullet marker outside a quote is bold too:
        // the reader sets every list marker bold in the primary
        // colour, numbered or not (only numbered markers used
        // to print bold, which is how the quoted marker above
        // fell into the italic/muted restyle).
        val plainMarker = PrintPaginator.paginate(
            document(listOf(PrintBlock.Bullet("plain item"))),
            options,
        ).flatMap { it.texts }.first { it.text == "•" }
        assertTrue(plainMarker.bold)
        assertFalse(plainMarker.italic)
        assertFalse(plainMarker.colorHex == theme.mutedHex)

        // Prose, bullet text and table body take the quote
        // style.
        for (value in listOf("quoted words", "item", "1", "2")) {
            val placed = text(value)
            assertTrue(value, placed.italic)
            assertEquals(value, theme.mutedHex, placed.colorHex)
        }

        // Heading, bullet marker and table header stay bold
        // and upright, as the reader sets them.
        for (value in listOf("Inside", "•", "A", "B")) {
            val placed = text(value)
            assertTrue(value, placed.bold)
            assertFalse(value, placed.italic)
            assertFalse(value, placed.colorHex == theme.mutedHex)
        }

        // Mono code keeps the foreground, never italic.
        val code = text("code")
        assertTrue(code.mono)
        assertFalse(code.italic)
        assertEquals(PrintPalette.INK, code.colorHex)

        // Display math turns italic but keeps its ink on the
        // wash box; without the wash (FRIENDLY) it is muted.
        val math = text("x^2")
        assertTrue(math.italic)
        assertEquals(PrintPalette.INK, math.colorHex)
        val friendlyMath = PrintPaginator.paginate(
            document(quotedBlocks),
            options.copy(printStyle = PrintStyle.FRIENDLY),
        ).flatMap { it.texts }.first { it.text == "x^2" }
        assertTrue(friendlyMath.italic)
        assertEquals(theme.mutedHex, friendlyMath.colorHex)
    }

    @Test
    fun nestedQuoteRestylesOnce() {
        val blocks = listOf(
            PrintBlock.Quote(
                listOf(
                    PrintBlock.Quote(
                        listOf(PrintBlock.Paragraph("deep words")),
                    ),
                    PrintBlock.Paragraph("shallow words"),
                ),
            ),
        )
        val texts = PrintPaginator
            .paginate(document(blocks), options)
            .flatMap { it.texts }
        for (value in listOf("deep words", "shallow words")) {
            val placed = texts.first { it.text == value }
            assertTrue(value, placed.italic)
            assertEquals(value, theme.mutedHex, placed.colorHex)
        }
        // The nested quote indents behind a second bar.
        val deep = texts.first { it.text == "deep words" }
        val shallow = texts.first { it.text == "shallow words" }
        assertTrue(deep.xPt > shallow.xPt)
    }

    @Test
    fun quoteStyleReachesPdfAndDocx() {
        // Vector PDF draws the quoted prose in the italic
        // face (classic is serif) with the muted colour.
        val pdf = PdfGenerator.generate(document(quotedBlocks), options)
            .toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/BaseFont /Times-Italic"))
        assertTrue(pdf.contains("(quoted words) Tj"))

        val entries = linkedMapOf<String, String>()
        ZipInputStream(
            ByteArrayInputStream(
                DocxGenerator.generate(document(quotedBlocks), options),
            ),
        ).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] =
                    zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        val xml = entries.getValue("word/document.xml")
        val muted = theme.mutedHex.removePrefix("#").uppercase()
        // Quoted prose / bullet / math / table body runs are
        // muted + italic; the heading keeps its style and
        // the code run stays mono with no muted colour.
        assertTrue(
            xml,
            xml.contains(
                "<w:color w:val=\"$muted\"/><w:i/></w:rPr>" +
                    "<w:t xml:space=\"preserve\">quoted words</w:t>",
            ),
        )
        assertTrue(xml.contains("Heading2"))
        assertTrue(
            xml,
            xml.contains(
                "<w:rFonts w:ascii=\"Consolas\" " +
                    "w:hAnsi=\"Consolas\" w:cs=\"Consolas\"/>" +
                    "</w:rPr><w:t xml:space=\"preserve\">code</w:t>",
            ),
        )
        // Outside prose carries no direct muted/italic run.
        assertFalse(
            xml.contains(
                "<w:color w:val=\"$muted\"/><w:i/></w:rPr>" +
                    "<w:t xml:space=\"preserve\">Outside words</w:t>",
            ),
        )
    }
}
