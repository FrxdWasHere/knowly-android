package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocPalettes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.PrintStyle
import io.github.frxdwashere.knowly.feature.print.settings.PrintOptionsCodec
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Print palettes + headerText (web EXAM_PALETTES / ExamOptions). */
class PrintPaletteHeaderTest {

    @Test
    fun `15 web palettes, every theme offers a compatible subset`() {
        assertEquals(15, PrintDocPalettes.all.size)
        assertEquals(
            listOf(
                "oxford", "burgundy", "forest", "graphite", "mustard",
                "teal", "plum", "terracotta", "rose", "copper", "ink",
                "jade", "sky", "iris", "olive",
            ),
            PrintDocPalettes.all.map { it.id },
        )
        for (theme in PrintDocThemes.all) {
            val offered = PrintDocPalettes.forTheme(theme.id)
            assertTrue(theme.id, offered.isNotEmpty())
            assertTrue(theme.id, offered.size < 15)
        }
        // Web classic order starts ink/graphite/oxford.
        assertEquals(
            listOf("ink", "graphite", "oxford"),
            PrintDocPalettes.forTheme("classic").take(3).map { it.id },
        )
    }

    @Test
    fun `palette resolves only when theme can wear it`() {
        assertEquals(
            "oxford",
            PrintDocPalettes.resolve("classic", "oxford")?.id,
        )
        // Jade is not in classic's web list: ignored, not rendered.
        assertNull(PrintDocPalettes.resolve("classic", "jade"))
        assertNull(PrintDocPalettes.resolve("classic", "theme"))
        assertNull(PrintDocPalettes.resolve("classic", null))
        assertNull(PrintDocPalettes.resolve("classic", "nope"))
    }

    @Test
    fun `palette wins accent wash border, theme paper ink stay`() {
        val options = PrintOptions(
            docThemeId = "classic", paletteId = "oxford",
        )
        val palette = PrintDocPalettes.resolve("classic", "oxford")!!
        assertEquals(palette.accentHex, options.effectiveAccentHex(null))
        val theme = options.effectiveDocTheme(null)
        assertEquals(palette.softHex, theme.washHex)
        assertEquals(palette.borderHex, theme.borderHex)
        assertEquals(
            PrintDocThemes.byId("classic").paperHex, theme.paperHex,
        )
        // Incompatible palette falls back to classic brand accent.
        assertEquals(
            PrintDocThemes.byId("classic").accentHex,
            PrintOptions(docThemeId = "classic", paletteId = "jade")
                .effectiveAccentHex(null),
        )
    }

    private fun examDoc(headerText: String?) =
        PrintDocumentBuilders.exam(
            title = "Midterm",
            subject = "Science",
            questions = listOf(
                Question(
                    id = QuestionId("q1"),
                    type = QuestionType.MULTIPLE_CHOICE,
                    question = "Pick one?",
                    answer = "A",
                    options = listOf("A", "B"),
                ),
            ),
            options = PrintOptions(),
            headerText = headerText,
        )

    @Test
    fun `headerText prints as masthead and running header`() {
        val doc = examDoc("KNOWLY · LEARNING PAPER")
        assertEquals("KNOWLY · LEARNING PAPER", doc.headerText)
        val pages = PrintPaginator.paginate(
            doc, PrintOptions(includeCover = true, coverAsPage = false),
        )
        val texts = pages.flatMap { it.texts }.map { it.text }
        assertTrue(texts.any { it.contains("LEARNING PAPER") })
        // Studio override wins over the document header.
        val overridden = PrintPaginator.paginate(
            doc,
            PrintOptions(
                includeCover = false, headerText = "SCHOOL HEADER",
            ),
        )
        assertTrue(
            overridden.flatMap { it.texts }
                .any { it.text == "SCHOOL HEADER" },
        )
        // DOCX carries the masthead too.
        val docx = DocxGenerator.generate(
            doc, PrintOptions(includeCover = true),
        )
        var documentXml = ""
        ZipInputStream(docx.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    documentXml = zip.readBytes().decodeToString()
                }
                entry = zip.nextEntry
            }
        }
        assertTrue(documentXml.contains("LEARNING PAPER"))
    }

    private fun paletteDoc() = PrintDocument(
        title = "Midterm",
        kind = PrintDocumentKind.EXAM,
        headerText = "DOC HEADER",
        blocks = listOf(
            PrintBlock.Heading(1, "Section"),
            PrintBlock.Callout("Remember", "Callout body"),
            PrintBlock.Table(
                columns = listOf("A", "B"),
                rows = listOf(listOf("1", "2")),
            ),
        ),
    )

    private fun docxEntries(bytes: ByteArray): Map<String, String> {
        val entries = linkedMapOf<String, String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] =
                    zip.readBytes().decodeToString()
                entry = zip.nextEntry
            }
        }
        return entries
    }

    @Test
    fun `palette and header render in placed pages and pdf`() {
        // Placed pages are what preview, vector/flattened PDF and
        // system print all draw, so palette ink here is palette
        // ink on every one of those surfaces.
        val palette = PrintDocPalettes.resolve("classic", "oxford")!!
        val options = PrintOptions(
            docThemeId = "classic", paletteId = "oxford",
            includeCover = false, headerText = "SCHOOL HEADER",
        )
        val pages = PrintPaginator.paginate(paletteDoc(), options)
        val texts = pages.flatMap { it.texts }
        assertTrue(
            texts.any {
                it.text == "SCHOOL HEADER" &&
                    it.colorHex == PrintDocThemes.byId("classic").mutedHex
            },
        )
        assertTrue(
            texts.any {
                it.text == "Section" &&
                    it.colorHex == palette.accentHex
            },
        )
        assertTrue(
            pages.flatMap { it.rules }
                .any { it.colorHex == palette.accentHex },
        )
        val rects = pages.flatMap { it.rects }
        // Callout + table-header wash, table border.
        assertTrue(rects.any { it.fillHex == palette.softHex })
        assertTrue(rects.any { it.strokeHex == palette.borderHex })
        assertTrue(rects.any { it.strokeHex == palette.accentHex })

        val pdf = String(
            PdfGenerator.generate(paletteDoc(), options),
            Charsets.ISO_8859_1,
        )
        assertTrue(pdf.contains("(SCHOOL HEADER)"))
        // Oxford accent #1e3a8a and wash #eef3ff as PDF fills.
        assertTrue(pdf.contains("0.12 0.23 0.54 rg"))
        assertTrue(pdf.contains("0.93 0.95 1 rg"))
    }

    @Test
    fun `docx running header renders headerText without cover`() {
        val options = PrintOptions(
            docThemeId = "classic", paletteId = "oxford",
            includeCover = false, headerText = "SCHOOL HEADER",
        )
        val entries = docxEntries(
            DocxGenerator.generate(paletteDoc(), options),
        )
        // Header lives in its own part, not the cover masthead.
        assertFalse(
            entries.getValue("word/document.xml")
                .contains("SCHOOL HEADER"),
        )
        val header = entries.getValue("word/header1.xml")
        assertTrue(header.contains("SCHOOL HEADER"))
        // Palette accent rule + theme muted ink.
        assertTrue(header.contains("1E3A8A"))
        assertTrue(header.contains("6B5D4F"))
        assertFalse(entries.containsKey("word/header2.xml"))
        val documentXml = entries.getValue("word/document.xml")
        assertTrue(documentXml.contains("rIdHeader"))
        assertFalse(documentXml.contains("titlePg"))
        assertTrue(
            entries.getValue("[Content_Types].xml")
                .contains("/word/header1.xml"),
        )
        assertTrue(
            entries.getValue("word/_rels/document.xml.rels")
                .contains("relationships/header"),
        )
        // Palette wash shades the callout style; accent headings.
        val styles = entries.getValue("word/styles.xml")
        assertTrue(styles.contains("w:fill=\"EEF3FF\""))
        assertTrue(styles.contains("1E3A8A"))
        // Friendly drops the wash, as pagination does.
        val friendly = docxEntries(
            DocxGenerator.generate(
                paletteDoc(),
                options.copy(printStyle = PrintStyle.FRIENDLY),
            ),
        ).getValue("word/styles.xml")
        assertFalse(friendly.contains("EEF3FF"))
    }

    @Test
    fun `docx cover suppresses running header, blank falls back`() {
        val cover = docxEntries(
            DocxGenerator.generate(
                paletteDoc(),
                PrintOptions(
                    includeCover = true, coverAsPage = true,
                    headerText = "SCHOOL HEADER",
                ),
            ),
        )
        // Masthead on the cover, empty first-page header, running
        // header from page two.
        assertTrue(
            cover.getValue("word/document.xml")
                .contains("SCHOOL HEADER"),
        )
        assertTrue(cover.getValue("word/header1.xml")
            .contains("SCHOOL HEADER"))
        assertFalse(cover.getValue("word/header2.xml")
            .contains("SCHOOL HEADER"))
        assertTrue(
            cover.getValue("word/document.xml").contains("titlePg"),
        )
        // Blank override: no masthead, running header = title.
        val blank = docxEntries(
            DocxGenerator.generate(
                paletteDoc(),
                PrintOptions(includeCover = true, headerText = ""),
            ),
        )
        assertTrue(blank.getValue("word/header1.xml")
            .contains("Midterm"))
        assertFalse(blank.getValue("word/document.xml")
            .contains("DOC HEADER"))
        // Running header off: no header parts or references.
        val off = docxEntries(
            DocxGenerator.generate(
                paletteDoc(),
                PrintOptions(
                    includeCover = false, runningHeader = false,
                    headerText = "SCHOOL HEADER",
                ),
            ),
        )
        assertFalse(off.containsKey("word/header1.xml"))
        assertFalse(off.getValue("word/document.xml")
            .contains("headerReference"))
    }

    @Test
    fun `palette and headerText round-trip print settings`() {
        val custom = PrintOptions(
            paletteId = "oxford", headerText = "KNOWLY · LEARNING PAPER",
        )
        assertEquals(
            custom,
            PrintOptionsCodec.decode(PrintOptionsCodec.encode(custom)),
        )
        // Unknown palette degrades to theme colours, never crashes.
        assertNull(
            PrintOptionsCodec.decode(mapOf("paletteId" to "nope"))
                .paletteId,
        )
    }
}
