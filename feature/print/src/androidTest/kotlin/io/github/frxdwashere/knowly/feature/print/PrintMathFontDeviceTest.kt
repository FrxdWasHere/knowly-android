package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.export.EmbeddedMathFont
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * On-device proof that the bundled math-font subset resource
 * actually loads from the packaged app (the JVM tests cannot
 * prove Android resource packaging) and embeds in a vector PDF.
 */
class PrintMathFontDeviceTest {

    @Test
    fun bundledMathFontLoadsAndEmbedsOnDevice() {
        val font = EmbeddedMathFont.bundled()
        assertNotNull("math font resource must load on device", font)
        assertNotNull(font!!.glyphId('π'))
        val page = PrintPage(
            number = 1,
            totalPages = 1,
            geometry = PaperGeometry(
                widthPt = 595.0,
                heightPt = 842.0,
                margins = PrintMarginsMm(15.0, 15.0, 15.0, 15.0),
            ),
            texts = listOf(
                PlacedText(
                    text = "π ≈ 3.14",
                    xPt = 42.0, yPt = 42.0,
                    widthPt = 400.0, fontSizePt = 11.0,
                ),
            ),
            rects = emptyList(),
            rules = emptyList(),
        )
        val pdf = PdfGenerator.render(
            listOf(page), "Math", PrintOptions(),
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Subtype /CIDFontType2"))
        assertTrue(pdf.contains("/FontFile2"))
    }
}
