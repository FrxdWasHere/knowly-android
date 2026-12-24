package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.EXAM_THEME_IDS
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PrintDocThemes
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.settings.PrintOptionsCodec
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Doc themes (web EXAM_THEMES): 35 ids, light paper, render paths. */
class PrintDocThemeTest {

    private fun luminance(hex: String): Double {
        val v = hex.removePrefix("#").toLong(16)
        val r = ((v shr 16) and 0xFF) / 255.0
        val g = ((v shr 8) and 0xFF) / 255.0
        val b = (v and 0xFF) / 255.0
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    @Test
    fun `all 35 web theme ids in order, unique, light paper dark ink`() {
        assertEquals(35, PrintDocThemes.all.size)
        assertEquals(EXAM_THEME_IDS, PrintDocThemes.all.map { it.id })
        assertEquals(35, PrintDocThemes.all.map { it.id }.toSet().size)
        for (theme in PrintDocThemes.all) {
            assertTrue(theme.id, luminance(theme.paperHex) > 0.75)
            assertTrue(theme.id, luminance(theme.inkHex) < 0.35)
            assertTrue(theme.id, theme.label.isNotBlank())
        }
        assertEquals("classic", PrintDocThemes.byId(null).id)
        assertEquals("classic", PrintDocThemes.byId("no-such-theme").id)
    }

    @Test
    fun `classic print paper is pure white, warm stays on screen`() {
        // Web 1f31f7c: classic paper mode is #ffffff with no
        // pattern; #fcf9f3 is screen-only. Android print is
        // always paper mode and draws no page pattern, so the
        // classic sheet (and the unknown-theme fallback to it)
        // must be pure white in preview/PDF/DOCX alike.
        val classic = PrintDocThemes.byId("classic")
        assertEquals("#ffffff", classic.paperHex)
        assertEquals("#1b1610", classic.inkHex)
        assertEquals("#c1282e", classic.accentHex)
        val doc = PrintDocumentBuilders.properExam(
            paper(null),
            PrintOptions(includeCover = false),
        )
        val pages = PrintPaginator.paginate(
            doc,
            PrintOptions(includeCover = false),
        )
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { it.paperHex == "#ffffff" })
    }

    private fun paper(theme: String?) = Exam(
        id = "exam-theme",
        title = "Themed Paper",
        subject = "Science",
        theme = theme,
        sections = listOf(
            ExamSection(
                id = "s1",
                title = "Section A",
                questions = listOf(
                    ExamQuestion(
                        id = "q1",
                        type = ExamQuestionType.MULTIPLE_CHOICE,
                        question = "Pick one?",
                        answer = "A",
                        options = listOf("A", "B"),
                    ),
                ),
            ),
        ),
    )

    @Test
    fun `paper theme flows to pages, explicit studio theme wins`() {
        val doc = PrintDocumentBuilders.properExam(
            paper("ocean"),
            PrintOptions(includeCover = false),
        )
        assertEquals("ocean", doc.themeId)
        val ocean = PrintDocThemes.byId("ocean")
        val pages = PrintPaginator.paginate(
            doc,
            PrintOptions(includeCover = false),
        )
        assertTrue(pages.isNotEmpty())
        assertTrue(pages.all { it.paperHex == ocean.paperHex })
        // Heading/rule accent comes from the paper theme.
        assertTrue(
            pages.flatMap { it.rules }
                .any { it.colorHex == ocean.accentHex },
        )
        // Explicit studio choice overrides the paper theme.
        val sunset = PrintDocThemes.byId("sunset")
        val overridden = PrintPaginator.paginate(
            doc,
            PrintOptions(includeCover = false, docThemeId = "sunset"),
        )
        assertTrue(overridden.all { it.paperHex == sunset.paperHex })
        // Unknown stored theme falls back to classic, never crashes.
        val unknown = PrintDocumentBuilders.properExam(
            paper("from-the-future"),
            PrintOptions(includeCover = false),
        )
        assertTrue(
            PrintPaginator.paginate(
                unknown,
                PrintOptions(includeCover = false),
            ).all {
                it.paperHex == PrintDocThemes.byId("classic").paperHex
            },
        )
    }

    @Test
    fun `pdf and docx carry theme colours`() {
        val doc = PrintDocumentBuilders.properExam(
            paper("ocean"),
            PrintOptions(includeCover = false),
        )
        val options = PrintOptions(includeCover = false)
        val pdf = String(
            PdfGenerator.generate(doc, options),
            Charsets.ISO_8859_1,
        )
        assertTrue(pdf.startsWith("%PDF-1.4"))
        // Ocean paper #eff8fb painted as an rg fill.
        assertTrue(pdf.contains("0.94 0.97 0.98 rg"))
        val docx = DocxGenerator.generate(doc, options)
        var styles = ""
        ZipInputStream(docx.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/styles.xml") {
                    styles = zip.readBytes().toString(Charsets.UTF_8)
                }
                entry = zip.nextEntry
            }
        }
        // Ocean accent + ink in styles.
        assertTrue(styles.contains("0369A1"))
        assertTrue(styles.contains("123A4D"))
    }

    @Test
    fun `settings codec round-trips theme, rejects unknown`() {
        val options = PrintOptions(docThemeId = "botanical")
        assertEquals(
            "botanical",
            PrintOptionsCodec.decode(
                PrintOptionsCodec.encode(options),
            ).docThemeId,
        )
        assertEquals(
            null,
            PrintOptionsCodec.decode(
                mapOf("docThemeId" to "bogus"),
            ).docThemeId,
        )
        assertEquals(
            null,
            PrintOptionsCodec.decode(emptyMap()).docThemeId,
        )
    }
}
