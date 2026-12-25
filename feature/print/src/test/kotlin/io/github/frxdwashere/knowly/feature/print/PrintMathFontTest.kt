package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.export.EmbeddedMathFont
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Embedded math font for vector PDF (web #112's embedded KaTeX
 * faces in Android terms): Greek/math glyphs print as selectable
 * vector text in the bundled Noto Sans Math subset, plain decks
 * embed no font, and a missing font falls back to transliteration.
 */
class PrintMathFontTest {

    private fun page(texts: List<PlacedText>) = PrintPage(
        number = 1,
        totalPages = 1,
        geometry = PaperGeometry(
            widthPt = 595.0,
            heightPt = 842.0,
            margins = PrintMarginsMm(15.0, 15.0, 15.0, 15.0),
        ),
        texts = texts,
        rects = emptyList(),
        rules = emptyList(),
    )

    private fun line(
        text: String,
        yPt: Double = 42.0,
        bold: Boolean = false,
        italic: Boolean = false,
    ) = PlacedText(
        text = text,
        xPt = 42.0, yPt = yPt, widthPt = 400.0, fontSizePt = 11.0,
        bold = bold, italic = italic,
    )

    private fun render(vararg texts: PlacedText): String =
        PdfGenerator.render(
            listOf(page(texts.toList())),
            "Math",
            PrintOptions(),
        ).toString(Charsets.ISO_8859_1)

    @Test
    fun `bundled subset covers exactly the declared charset`() {
        val font = EmbeddedMathFont.bundled()
        assertNotNull("math font resource must load on the JVM", font)
        font!!
        assertEquals(
            EmbeddedMathFont.MATH_FONT_CHARS.toSet(),
            font.coveredChars,
        )
        for (ch in "παβΔΣΩ≤≥≠≈∞√∑∫∈∪∩⊂∅→⇒∂∇θλμφω") {
            val gid = font.glyphId(ch)
            assertNotNull("glyph for $ch", gid)
            assertTrue("advance for $ch", font.advanceEm(gid!!) > 0.0)
        }
        assertEquals(null, font.glyphId('细'))
        assertEquals(null, font.glyphId('₱'))
    }

    @Test
    fun `latex reads as glyph text, currency survives`() {
        assertEquals(
            "(1)/(2) of √(9) is α, costs $5",
            PdfGenerator.readableMathText(
                """$\frac{1}{2}$ of $\sqrt{9}$ is $\alpha$, costs $5""",
            ),
        )
        assertEquals(
            "x ≤ π, ∫ f, a → b, ±2, ∑ n",
            PdfGenerator.readableMathText(
                "\$x \\leq \\pi\$, \$\\int f\$, \$a \\rightarrow b\$, \$\\pm2\$, \$\\sum n\$",
            ),
        )
        // Unknown commands keep their name; nothing vanishes.
        assertTrue(
            PdfGenerator.readableMathText("""$\frobnicate{x}$""")
                .contains("frobnicate"),
        )
    }

    @Test
    fun `math lines stay vector, beyond-subset scripts rasterize`() {
        assertFalse(PdfGenerator.needsDeviceRaster("π ≈ 3.14, α ≤ β"))
        assertFalse(PdfGenerator.needsDeviceRaster("""$\frac{1}{2}$"""))
        assertFalse(PdfGenerator.needsDeviceRaster("₱50 ✓"))
        assertTrue(PdfGenerator.needsDeviceRaster("π 细胞"))
        assertTrue(PdfGenerator.needsDeviceRaster("done 🎉"))
    }

    @Test
    fun `math glyphs embed as Type0 CIDFont with ToUnicode`() {
        val pdf = PdfGenerator.render(
            listOf(
                page(
                    listOf(
                        line("plain vector line"),
                        line("π ≈ 3.14 and α ≤ β", yPt = 70.0),
                    ),
                ),
            ),
            "Math",
            PrintOptions(),
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Subtype /Type0"))
        assertTrue(pdf.contains("/Subtype /CIDFontType2"))
        assertTrue(pdf.contains("/FontFile2"))
        assertTrue(pdf.contains("/ToUnicode"))
        assertTrue(pdf.contains("/Encoding /Identity-H"))
        assertTrue(pdf.contains("/F5 "))
        // Core-font runs stay ordinary selectable text.
        assertTrue(pdf.contains("(plain vector line) Tj"))
        assertTrue(pdf.contains("( 3.14 and ) Tj"))
        // Math runs are 2-byte glyph ids, never transliterated names.
        assertFalse(pdf.contains("(pi"))
        assertFalse(pdf.contains("alpha"))
        assertTrue(Regex("<[0-9A-F]{4,}> Tj").containsMatchIn(pdf))
    }

    @Test
    fun `bold math synthesizes fill and stroke then resets`() {
        // The subset is single-weight: a bold heading's math run
        // must not drop to regular beside bold Latin (F2). Tr 2
        // (fill+stroke) at fontSize/30, reset to Tr 0 after the
        // run so later text does not inherit the stroke.
        val pdf = render(
            line("Area π r", bold = true),
            line("plain after", yPt = 70.0),
        )
        assertTrue(pdf.contains("/F2 "))
        assertTrue(pdf.contains("/F5 "))
        assertTrue(
            Regex("2 Tr 0\\.37 w [0-9.]+ [0-9.]+ [0-9.]+ RG")
                .containsMatchIn(pdf),
        )
        assertTrue(Regex("<[0-9A-F]+> Tj 0 Tr ET").containsMatchIn(pdf))
        // The following regular line is untouched vector text.
        assertTrue(pdf.contains("(plain after) Tj ET"))
        assertEquals(1, Regex("2 Tr").findAll(pdf).count())
    }

    @Test
    fun `italic math synthesizes oblique shear`() {
        val pdf = render(line("angle θ grows", italic = true))
        assertTrue(pdf.contains("/F3 "))
        assertTrue(pdf.contains("/F5 "))
        // Sheared text matrix on the math run only; no stroke.
        assertTrue(
            Regex("1 0 0\\.21 1 [0-9.]+ [0-9.]+ Tm <[0-9A-F]+> Tj")
                .containsMatchIn(pdf),
        )
        assertFalse(pdf.contains("2 Tr"))
    }

    @Test
    fun `bold italic math gets both syntheses, regular gets none`() {
        val both = render(line("sum ∑ n", bold = true, italic = true))
        assertTrue(both.contains("/F4 "))
        assertTrue(both.contains("2 Tr"))
        assertTrue(both.contains("1 0 0.21 1 "))
        assertTrue(Regex("<[0-9A-F]+> Tj 0 Tr ET").containsMatchIn(both))

        val regular = render(line("sum ∑ n"))
        assertFalse(regular.contains("2 Tr"))
        assertFalse(regular.contains("1 0 0.21 1"))
        assertTrue(
            Regex("1 0 0 1 [0-9.]+ [0-9.]+ Tm <[0-9A-F]+> Tj ET")
                .containsMatchIn(regular),
        )
    }

    @Test
    fun `plain deck embeds no font at all`() {
        val pdf = PdfGenerator.render(
            listOf(page(listOf(line("plain — text • ok")))),
            "Plain",
            PrintOptions(),
        ).toString(Charsets.ISO_8859_1)
        assertFalse(pdf.contains("/FontFile2"))
        assertFalse(pdf.contains("/Type0"))
        assertFalse(pdf.contains("/F5"))
    }

    @Test
    fun `missing math font falls back to transliteration`() {
        val pdf = PdfGenerator.render(
            listOf(page(listOf(line("π and α")))),
            "Fallback",
            PrintOptions(),
            mathFont = null,
        ).toString(Charsets.ISO_8859_1)
        assertFalse(pdf.contains("/FontFile2"))
        assertTrue(pdf.contains("pi and alpha"))
    }

    @Test
    fun `transliteration fallback is unchanged`() {
        val (text, substituted) = PdfGenerator.transliterateForPdf(
            "π ≈ 3.14, ₱50, α + β, √x, a ≤ b, x → y",
        )
        assertEquals(0, substituted)
        assertTrue(text.contains("pi"))
        assertTrue(text.contains("PHP 50"))
        assertTrue(text.contains("alpha + beta"))
        assertTrue(text.contains("sqrtx"))
        assertTrue(text.contains("<="))
        assertTrue(text.contains("->"))
    }
}
