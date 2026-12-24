package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PrintDocPalettes
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.settings.PrintOptionsCodec
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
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
