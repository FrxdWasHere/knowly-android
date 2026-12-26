package io.github.frxdwashere.knowly.feature.print.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import io.github.frxdwashere.knowly.feature.print.layout.PlacedText
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.packPrintImageRaster
import kotlin.math.ceil
import kotlin.math.max

/**
 * Device-font raster faces for vector PDF lines the WinAnsi core
 * fonts cannot carry (web #112: CJK, emoji, other scripts print as
 * rasterized device-font faces, not `?`). Only lines
 * [PdfGenerator.needsDeviceRaster] flags are rasterized — every
 * other line stays selectable vector text (Greek/math in the
 * embedded math font) — each as a transparent
 * bitmap at print resolution, packed with an alpha plane so it sits
 * on any paper/callout fill. A line that cannot be rasterized is
 * simply absent from the map and prints the visible `?` fallback,
 * never a refused export.
 */
object PrintTextRasterizer {

    /** Raster resolution for device-font faces. */
    const val RASTER_DPI: Int = 300

    /** Longest raster side; longer lines scale down to fit. */
    const val MAX_SIDE_PX: Int = 4096

    private const val PAD_PX: Int = 2

    /**
     * Vector PDF for [document] with device-rasterized non-WinAnsi
     * lines embedded; identical to [PdfGenerator.generate] when the
     * document needs no raster faces.
     */
    fun generateVectorPdf(
        document: PrintDocument,
        options: PrintOptions,
        images: Map<String, PreparedPrintImage> = emptyMap(),
        shouldContinue: () -> Boolean = { true },
    ): ByteArray {
        val pages = PrintPaginator.paginate(
            document, options, images = images,
        )
        val rasterText = rasterize(pages, document, options)
        return PdfGenerator.render(
            pages, document.title, options, document.themeId,
            images, shouldContinue, rasterText,
        )
    }

    /** Raster runs for every flagged placed line, deduped by line. */
    fun rasterize(
        pages: List<PrintPage>,
        document: PrintDocument,
        options: PrintOptions,
    ): Map<PlacedText, PdfGenerator.RasterTextRun> {
        val theme = options.resolvedDocTheme(document.themeId)
        val baseTypeface = when {
            options.typeface == PaperTypeface.SERIF ||
                (options.typeface == PaperTypeface.THEME &&
                    theme.typeface == PaperTypeface.SERIF) ->
                Typeface.SERIF
            options.typeface == PaperTypeface.MONO ||
                (options.typeface == PaperTypeface.THEME &&
                    theme.typeface == PaperTypeface.MONO) ->
                Typeface.MONOSPACE
            else -> Typeface.SANS_SERIF
        }
        val runs = linkedMapOf<PlacedText, PdfGenerator.RasterTextRun>()
        for (page in pages) {
            for (text in page.texts) {
                if (text.text.isEmpty() || text in runs) continue
                if (!PdfGenerator.needsDeviceRaster(text.text)) continue
                rasterizeLine(text, baseTypeface)?.let { runs[text] = it }
            }
        }
        return runs
    }

    private fun rasterizeLine(
        text: PlacedText,
        baseTypeface: Typeface,
    ): PdfGenerator.RasterTextRun? {
        val style = when {
            text.bold && text.italic -> Typeface.BOLD_ITALIC
            text.bold -> Typeface.BOLD
            text.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // Code runs (fenced lines, inline spans) are mono
            // whatever the document face, as in vector PDF.
            typeface = Typeface.create(
                if (text.mono) Typeface.MONOSPACE else baseTypeface,
                style,
            )
            color = parseColor(text.colorHex)
        }
        // Measure at the nominal scale first, then shrink the scale
        // (never the printed size) if a very long line would exceed
        // the side cap.
        // Print the readable glyph text, not raw LaTeX source:
        // a CJK + $\frac{1}{2}$ line rasterizes as 细胞 (1)/(2).
        // Mono code is verbatim: `\alpha` stays `\alpha`.
        val printText = if (text.mono) {
            text.text
        } else {
            PdfGenerator.readableMathText(text.text)
        }
        var scale = RASTER_DPI / 72.0
        paint.textSize = (text.fontSizePt * scale).toFloat()
        val measuredPx = paint.measureText(printText)
        if (measuredPx <= 0f) return null
        val longest = max(measuredPx, paint.fontMetrics.let {
            it.descent - it.ascent
        })
        if (longest + PAD_PX * 2 > MAX_SIDE_PX) {
            scale *= (MAX_SIDE_PX - PAD_PX * 2) / longest
            paint.textSize = (text.fontSizePt * scale).toFloat()
        }
        val metrics = paint.fontMetrics
        val widthPx = max(1, ceil(paint.measureText(printText)).toInt()) +
            PAD_PX * 2
        val heightPx = max(
            1, ceil(metrics.descent - metrics.ascent).toInt(),
        ) + PAD_PX * 2
        val bitmap = Bitmap.createBitmap(
            widthPx, heightPx, Bitmap.Config.ARGB_8888,
        )
        try {
            val canvas = Canvas(bitmap)
            canvas.drawText(
                printText,
                PAD_PX.toFloat(),
                PAD_PX - metrics.ascent,
                paint,
            )
            val pixels = IntArray(widthPx * heightPx)
            bitmap.getPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
            return PdfGenerator.RasterTextRun(
                raster = packPrintImageRaster(pixels, widthPx, heightPx),
                widthPt = widthPx / scale,
                heightPt = heightPx / scale,
                baselineFromTopPt = (PAD_PX - metrics.ascent) / scale,
                xOffsetPt = -PAD_PX / scale,
            )
        } finally {
            bitmap.recycle()
        }
    }

    /** #rgb / #rrggbb / #aarrggbb to an opaque Android colour. */
    private fun parseColor(hex: String): Int {
        val raw = hex.trim().removePrefix("#")
        val value = raw.toLongOrNull(16) ?: return 0xFF1F2937.toInt()
        return when (raw.length) {
            3 -> {
                val r = ((value shr 8) and 0xF).toInt() * 17
                val g = ((value shr 4) and 0xF).toInt() * 17
                val b = (value and 0xF).toInt() * 17
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> (0xFF shl 24) or value.toInt()
            8 -> value.toInt()
            else -> 0xFF1F2937.toInt()
        }
    }
}
