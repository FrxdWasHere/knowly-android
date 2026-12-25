package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.MonoApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.layout.wrapText
import io.github.frxdwashere.knowly.feature.print.model.PaperFooterStyle
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Monospace print faces (explicit MONO typeface and the mono doc
 * themes: lab-report/blueprint/terminal) advance every glyph the
 * same 0.6em — Courier in vector PDF, Typeface.MONOSPACE in
 * preview/flattened/raster. Pagination must measure them that way:
 * the proportional measurer prices `i`/space at ~0.3em, so mono
 * lines wrapped far too late and overflowed their column (PDF ran
 * off the sheet; preview re-wrapped over the line below).
 */
class PrintMonoTypefaceTest {

    @Test
    fun `mono measurer prices every glyph at courier advance`() {
        // Narrow and wide glyphs cost the same; bold changes nothing
        // (Courier-Bold keeps the 600-unit advance).
        assertEquals(
            4 * 0.6 * 11.0,
            MonoApproxTextMeasurer.widthPt("iiii", 11.0, false, false),
            0.001,
        )
        assertEquals(
            MonoApproxTextMeasurer.widthPt("iiii", 11.0, false, false),
            MonoApproxTextMeasurer.widthPt("WWWW", 11.0, true, false),
            0.001,
        )
        // Wide scripts still advance a full em in device fonts.
        assertEquals(1.0, MonoApproxTextMeasurer.charEm('细'), 0.0)
        assertEquals(0.6, MonoApproxTextMeasurer.charEm(' '), 0.0)
    }

    @Test
    fun `mono wrap keeps lines inside the bound, hard-splits too`() {
        val text = "illuminating little lists fill fifteen lines"
        val lines = wrapText(
            text, 120.0, 11.0, bold = false, serif = false,
            measurer = MonoApproxTextMeasurer,
        )
        assertTrue(lines.size > 1)
        for (line in lines) {
            assertTrue(
                line,
                MonoApproxTextMeasurer.widthPt(line, 11.0, false, false) <=
                    120.0 + 0.001,
            )
        }
        assertEquals(text, lines.joinToString(" "))
        val split = wrapText(
            "i".repeat(100), 66.0, 11.0, bold = false, serif = false,
            measurer = MonoApproxTextMeasurer,
        )
        // 66pt / (0.6em * 11pt) = 10 glyphs per chunk.
        assertEquals(List(10) { "i".repeat(10) }, split)
    }

    private fun narrowDoc() = PrintDocument(
        title = "Mono",
        kind = PrintDocumentKind.DECK,
        blocks = listOf(
            PrintBlock.Paragraph(
                "illuminating little lists fill fifteen fine lines " +
                    "with slim letters in it still ".repeat(6),
            ),
        ),
    )

    private fun bodyLines(options: PrintOptions) =
        PrintPaginator.paginate(narrowDoc(), options)
            .flatMap { it.texts }
            .filter { it.text.isNotBlank() }

    @Test
    fun `explicit mono and mono themes paginate inside the column`() {
        val base = PrintOptions(
            includeCover = false,
            runningHeader = false,
            footerStyle = PaperFooterStyle.NONE,
        )
        val sans = bodyLines(base.copy(typeface = PaperTypeface.SANS))
        for (
            options in listOf(
                base.copy(typeface = PaperTypeface.MONO),
                // THEME + a mono doc theme is the same face.
                base.copy(docThemeId = "terminal"),
                base.copy(docThemeId = "lab-report"),
            )
        ) {
            val lines = bodyLines(options)
            // Mono wraps earlier than sans for narrow-glyph text…
            assertTrue(
                "${options.typeface}/${options.docThemeId}: " +
                    "${lines.size} vs sans ${sans.size}",
                lines.size > sans.size,
            )
            // …and every placed line fits its box at 0.6em/glyph.
            for (line in lines) {
                assertTrue(
                    line.text,
                    MonoApproxTextMeasurer.widthPt(
                        line.text, line.fontSizePt, line.bold, false,
                    ) <= line.widthPt + 0.001,
                )
            }
        }
    }

    @Test
    fun `centred mono pdf text centres on courier width`() {
        val text = PlacedText(
            text = "iiiiiiiiii",
            xPt = 42.0, yPt = 42.0, widthPt = 400.0, fontSizePt = 11.0,
            align = PlacedAlign.CENTER,
        )
        val page = PrintPage(
            number = 1,
            totalPages = 1,
            geometry = PaperGeometry(
                widthPt = 595.0,
                heightPt = 842.0,
                margins = PrintMarginsMm(15.0, 15.0, 15.0, 15.0),
            ),
            texts = listOf(text),
            rects = emptyList(),
            rules = emptyList(),
        )
        val pdf = PdfGenerator.render(
            listOf(page), "Mono",
            PrintOptions(typeface = PaperTypeface.MONO),
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Courier"))
        // x = 42 + (400 - 10 glyphs * 0.6em * 11pt) / 2 = 209.
        assertTrue(pdf, pdf.contains("209 "))
        assertTrue(pdf.contains("(iiiiiiiiii) Tj"))
    }
}
