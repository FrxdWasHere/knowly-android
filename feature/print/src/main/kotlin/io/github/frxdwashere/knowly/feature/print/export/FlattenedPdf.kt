package io.github.frxdwashere.knowly.feature.print.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import io.github.frxdwashere.knowly.feature.print.layout.PlacedAlign
import io.github.frxdwashere.knowly.feature.print.layout.PrintPage
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PaperTypeface
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Flattened printer-safe PDF (#115), Android side: each paginated
 * sheet is drawn once onto a bitmap at the chosen DPI (capped like
 * web's canvas rasterizer) over its light paper colour — white-ish
 * background, no alpha — compressed as JPEG, and handed to
 * [PdfGenerator.renderFlattened], which emits one image per page
 * and no fonts at all. One bitmap lives at a time and is recycled
 * before the next sheet, so huge decks stay within memory.
 */
object FlattenedPdf {

    /** Longest bitmap side, matching web's flattened cap. */
    const val MAX_SIDE_PX: Int = 4960

    /** JPEG quality: web flattened sheets use 0.85. */
    const val JPEG_QUALITY: Int = 85

    fun generate(
        document: PrintDocument,
        options: PrintOptions,
        images: Map<String, PreparedPrintImage> = emptyMap(),
        shouldContinue: () -> Boolean = { true },
    ): ByteArray {
        val pages = PrintPaginator.paginate(
            document, options, images = images,
        )
        val sheets = pages.map { page ->
            if (!shouldContinue()) throw PdfCancelledException()
            rasterizeSheet(page, options, images, document.themeId)
        }
        return PdfGenerator.renderFlattened(
            pages, document.title, sheets, shouldContinue,
        )
    }

    /** Pixel size of one sheet at [dpi], capped at [MAX_SIDE_PX]. */
    fun sheetPixelSize(
        widthPt: Double,
        heightPt: Double,
        dpi: Int,
    ): Pair<Int, Int> {
        val scale = dpi / 72.0
        val fit = min(
            1.0,
            min(
                MAX_SIDE_PX / (widthPt * scale),
                MAX_SIDE_PX / (heightPt * scale),
            ),
        )
        return max(64, (widthPt * scale * fit).roundToInt()) to
            max(64, (heightPt * scale * fit).roundToInt())
    }

    private fun rasterizeSheet(
        page: PrintPage,
        options: PrintOptions,
        images: Map<String, PreparedPrintImage> = emptyMap(),
        documentThemeId: String? = null,
    ): PdfGenerator.FlattenedSheet {
        val (widthPx, heightPx) = sheetPixelSize(
            page.geometry.widthPt,
            page.geometry.heightPt,
            options.effectiveFlattenedDpi,
        )
        val bitmap = Bitmap.createBitmap(
            widthPx, heightPx, Bitmap.Config.ARGB_8888,
        )
        try {
            val canvas = Canvas(bitmap)
            val scale = widthPx / page.geometry.widthPt.toFloat()
            // Always-light paper, fully opaque: no alpha for a
            // printer RIP to flatten.
            canvas.drawColor(parseColor(page.paperHex))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            // Embedded figures under their border rects, decoded
            // from the prepared (already bounded) bytes one at a
            // time and recycled — the flattened sheet stays a
            // single JPEG with the image baked in (#115).
            for (placed in page.images) {
                val prepared = images[placed.source] ?: continue
                val bitmap = BitmapFactory.decodeByteArray(
                    prepared.bytes, 0, prepared.bytes.size,
                ) ?: continue
                try {
                    canvas.drawBitmap(
                        bitmap,
                        null,
                        RectF(
                            placed.xPt.toFloat() * scale,
                            placed.yPt.toFloat() * scale,
                            (placed.xPt + placed.widthPt).toFloat() * scale,
                            (placed.yPt + placed.heightPt).toFloat() * scale,
                        ),
                        Paint(Paint.FILTER_BITMAP_FLAG),
                    )
                } finally {
                    bitmap.recycle()
                }
            }
            for (rect in page.rects) {
                val bounds = RectF(
                    rect.xPt.toFloat() * scale,
                    rect.yPt.toFloat() * scale,
                    (rect.xPt + rect.widthPt).toFloat() * scale,
                    (rect.yPt + rect.heightPt).toFloat() * scale,
                )
                rect.fillHex?.let { fill ->
                    paint.style = Paint.Style.FILL
                    paint.color = parseColor(fill)
                    canvas.drawRect(bounds, paint)
                }
                rect.strokeHex?.let { stroke ->
                    paint.style = Paint.Style.STROKE
                    paint.color = parseColor(stroke)
                    paint.strokeWidth =
                        max(1f, rect.strokeWidthPt.toFloat() * scale)
                    canvas.drawRect(bounds, paint)
                }
            }
            for (rule in page.rules) {
                paint.style = Paint.Style.STROKE
                paint.color = parseColor(rule.colorHex)
                paint.strokeWidth = max(1f, rule.widthPt.toFloat() * scale)
                canvas.drawLine(
                    rule.x1Pt.toFloat() * scale,
                    rule.y1Pt.toFloat() * scale,
                    rule.x2Pt.toFloat() * scale,
                    rule.y2Pt.toFloat() * scale,
                    paint,
                )
            }
            // Document theme (not just a studio override) picks
            // the typeface, as in vector PDF; palette colours and
            // headerText already ride the placed page items.
            val theme = options.resolvedDocTheme(documentThemeId)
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
            paint.style = Paint.Style.FILL
            for (text in page.texts) {
                if (text.text.isEmpty()) continue
                val style = when {
                    text.bold && text.italic -> Typeface.BOLD_ITALIC
                    text.bold -> Typeface.BOLD
                    text.italic -> Typeface.ITALIC
                    else -> Typeface.NORMAL
                }
                // Code runs (fenced lines, inline spans) are
                // mono whatever the document face, as in PDF.
                paint.typeface = Typeface.create(
                    if (text.mono) Typeface.MONOSPACE else baseTypeface,
                    style,
                )
                paint.textSize = text.fontSizePt.toFloat() * scale
                paint.color = parseColor(text.colorHex)
                val textWidth = paint.measureText(text.text)
                val x = when (text.align) {
                    PlacedAlign.LEFT -> text.xPt.toFloat() * scale
                    PlacedAlign.CENTER -> text.xPt.toFloat() * scale +
                        (text.widthPt.toFloat() * scale - textWidth) / 2
                    PlacedAlign.RIGHT -> text.xPt.toFloat() * scale +
                        text.widthPt.toFloat() * scale - textWidth
                }
                // Placed y is the top of the line; baseline ~0.85em.
                val baseline = (text.yPt + text.fontSizePt * 0.85)
                    .toFloat() * scale
                canvas.drawText(text.text, x, baseline, paint)
            }
            val out = ByteArrayOutputStream()
            check(
                bitmap.compress(
                    Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out,
                ),
            ) { "Could not flatten a sheet to JPEG" }
            return PdfGenerator.FlattenedSheet(
                jpeg = out.toByteArray(),
                widthPx = widthPx,
                heightPx = heightPx,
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
