package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.ApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.model.PaperGeometry
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.model.PrintMarginsMm
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.packPrintImageRaster
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Device-font raster faces for non-WinAnsi vector-PDF lines
 * (web #112): flagged lines embed as transparent image XObjects,
 * everything else stays selectable vector text, and a caller that
 * supplies no raster keeps the visible `?` fallback.
 */
class PrintDeviceRasterTest {

    @Test
    fun `only lines with no WinAnsi equivalent need device raster`() {
        assertTrue(PdfGenerator.needsDeviceRaster("cell 细胞"))
        assertTrue(PdfGenerator.needsDeviceRaster("こんにちは"))
        assertTrue(PdfGenerator.needsDeviceRaster("done 🎉"))
        // Transliterated equivalents stay vector text.
        assertFalse(PdfGenerator.needsDeviceRaster("π ≈ 3.14, ₱50"))
        assertFalse(PdfGenerator.needsDeviceRaster("plain — text • ok"))
        assertFalse(PdfGenerator.needsDeviceRaster(""))
    }

    @Test
    fun `wide scripts measure a full em so wrapped lines fit`() {
        assertTrue(ApproxTextMeasurer.charEm('细') == 1.0)
        assertTrue(ApproxTextMeasurer.charEm('あ') == 1.0)
        assertTrue(ApproxTextMeasurer.charEm('한') == 1.0)
        assertTrue(ApproxTextMeasurer.charEm('a') == 0.52)
    }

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

    private fun fakeRun(): PdfGenerator.RasterTextRun {
        // 4x2 mostly-transparent raster with one ink pixel.
        val pixels = IntArray(8) { 0 }
        pixels[0] = 0xFF1F2937.toInt()
        return PdfGenerator.RasterTextRun(
            raster = packPrintImageRaster(pixels, 4, 2),
            widthPt = 40.0,
            heightPt = 12.0,
            baselineFromTopPt = 10.0,
            xOffsetPt = -0.5,
        )
    }

    @Test
    fun `rasterized line embeds as XObject, other lines stay vector`() {
        val cjk = PlacedText(
            text = "细胞 cell",
            xPt = 42.0, yPt = 42.0, widthPt = 400.0, fontSizePt = 11.0,
        )
        val plain = PlacedText(
            text = "plain vector line",
            xPt = 42.0, yPt = 70.0, widthPt = 400.0, fontSizePt = 11.0,
        )
        val pdf = PdfGenerator.render(
            listOf(page(listOf(cjk, plain))),
            "Raster",
            PrintOptions(),
            rasterText = mapOf(cjk to fakeRun()),
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("/Tx0 Do"))
        assertTrue(pdf.contains("/SMask"))
        assertTrue(pdf.contains("(plain vector line) Tj"))
        // The CJK line is not also drawn as substituted text.
        assertFalse(pdf.contains("?? cell"))
    }

    @Test
    fun `without a raster the line keeps the visible placeholder`() {
        val cjk = PlacedText(
            text = "细胞 cell",
            xPt = 42.0, yPt = 42.0, widthPt = 400.0, fontSizePt = 11.0,
            align = PlacedAlign.CENTER,
        )
        val pdf = PdfGenerator.render(
            listOf(page(listOf(cjk))),
            "Fallback",
            PrintOptions(),
        ).toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("(?? cell) Tj"))
        assertFalse(pdf.contains("/Tx0"))
    }

    @Test
    fun `same rasterized line on two pages embeds once`() {
        val cjk = PlacedText(
            text = "细胞",
            xPt = 42.0, yPt = 42.0, widthPt = 400.0, fontSizePt = 11.0,
        )
        val pdf = PdfGenerator.render(
            listOf(page(listOf(cjk)), page(listOf(cjk))),
            "Dedupe",
            PrintOptions(),
            rasterText = mapOf(cjk to fakeRun()),
        ).toString(Charsets.ISO_8859_1)
        // One image XObject (+ its SMask) serves both sheets.
        assertTrue(
            Regex("/Subtype /Image").findAll(pdf).count() == 2,
        )
        assertTrue(Regex("/Tx0 Do").findAll(pdf).count() == 2)
    }
}
