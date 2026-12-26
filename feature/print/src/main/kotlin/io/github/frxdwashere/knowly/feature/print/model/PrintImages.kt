package io.github.frxdwashere.knowly.feature.print.model

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Print images: the prepared, bounded raster every renderer embeds.
 *
 * A [PrintBlock.Image] only carries its stored source (a `data:` URI,
 * an http(s) URL or a content/file URI, exactly as the reader loads
 * it). Before preview/export the Android loader
 * (`export/PrintImageLoader.kt`) fetches and decodes each source once,
 * bounded like web's DOCX image pipeline (#112/M1): longest side
 * [MAX_IMAGE_DIMENSION_PX], per-image encoded cap
 * [MAX_IMAGE_BYTES], whole-document budget [TOTAL_IMAGE_BYTES].
 * The result is a [PreparedPrintImage] keyed by source; pagination,
 * the vector PDF, the DOCX and the flattened rasterizer all consume
 * the same map, so what is previewed is what prints. A source that
 * cannot be fetched/decoded (or blows a cap) is simply absent from
 * the map and every renderer falls back to a labelled placeholder
 * figure — never a silent drop, never a refused export.
 *
 * This file is pure JVM (no Android types) so the sizing, sniffing,
 * budgeting and PDF-raster packing rules unit-test directly.
 */

/** Encoded formats a prepared image can carry into PDF/DOCX. */
enum class PrintImageFormat(val extension: String, val mimeType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
}

/**
 * PDF-ready raster for a non-JPEG image: zlib-deflated RGB rows
 * (FlateDecode, DeviceRGB, 8 bits/component) plus, when the source
 * had any transparency, a deflated grayscale alpha plane for the
 * `/SMask`. Alpha is composited by the viewer over the always-light
 * paper, so transparent diagrams stay transparent on the sheet.
 */
data class PrintImageRaster(
    val widthPx: Int,
    val heightPx: Int,
    val rgbFlate: ByteArray,
    val alphaFlate: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is PrintImageRaster && widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            rgbFlate.contentEquals(other.rgbFlate) &&
            alphaFlate.contentEqualsNullable(other.alphaFlate)

    override fun hashCode(): Int {
        var result = 31 * widthPx + heightPx
        result = 31 * result + rgbFlate.contentHashCode()
        result = 31 * result + (alphaFlate?.contentHashCode() ?: 0)
        return result
    }
}

private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean =
    if (this == null || other == null) this === other else contentEquals(other)

/**
 * One decoded, bounded image ready to embed. [bytes] is the encoded
 * JPEG/PNG the DOCX carries (and the vector PDF embeds directly when
 * [format] is JPEG, DCTDecode); a PNG also carries its [raster] so
 * the vector PDF can embed it losslessly as FlateDecode instead of
 * re-encoding. [widthPx]/[heightPx] are the prepared pixel size,
 * which pagination turns into the printed figure size.
 */
data class PreparedPrintImage(
    val source: String,
    val bytes: ByteArray,
    val format: PrintImageFormat,
    val widthPx: Int,
    val heightPx: Int,
    val raster: PrintImageRaster? = null,
) {
    /** Bytes this image charges against the document budget. */
    val budgetBytes: Int
        get() = bytes.size + (raster?.rgbFlate?.size ?: 0) +
            (raster?.alphaFlate?.size ?: 0)

    override fun equals(other: Any?): Boolean =
        other is PreparedPrintImage && source == other.source &&
            format == other.format && widthPx == other.widthPx &&
            heightPx == other.heightPx && bytes.contentEquals(other.bytes) &&
            raster == other.raster

    override fun hashCode(): Int {
        var result = source.hashCode()
        result = 31 * result + format.hashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + (raster?.hashCode() ?: 0)
        return result
    }
}

/** Longest prepared side, matching web's embedded-image cap. */
const val MAX_IMAGE_DIMENSION_PX: Int = 1200

/** Per-image encoded cap after downscale/re-encode (web: 2 MB). */
const val MAX_IMAGE_BYTES: Int = 2_000_000

/** Whole-document embedded-image budget (web: 20 MB). */
const val TOTAL_IMAGE_BYTES: Int = 20_000_000

/**
 * Source bytes read cap: a source larger than this is never
 * materialised (web refuses to decode over 32 MB; the reader caps
 * display loads at 8 MB — print sits between, since a print figure
 * is downscaled to [MAX_IMAGE_DIMENSION_PX] anyway).
 */
const val MAX_IMAGE_SOURCE_BYTES: Int = 16 * 1024 * 1024

/** Web figure cap: `max-h-64` = 256 CSS px = 192 pt at 96 dpi. */
const val MAX_IMAGE_DISPLAY_HEIGHT_PT: Double = 192.0

/** CSS px → pt, the natural-size basis web figures print at. */
const val IMAGE_PX_TO_PT: Double = 0.75

/**
 * Distinct image sources a document prints, in document order:
 * standalone figures plus the figures embedded in question
 * prompts, options, word banks and matching lists, answer-key
 * answers/explanations, and flashcard fronts/backs, so the
 * loader prepares (and the preview reserves boxes for) every
 * source any renderer will place.
 */
fun PrintDocument.imageSources(): List<String> =
    blocks.flatMap { block -> block.figures().map { it.source } }
        .filter { it.isNotBlank() }.distinct()

/** Every figure a block prints, in order (for DOCX media order). */
fun PrintBlock.figures(): List<PrintBlock.Image> = when (this) {
    is PrintBlock.Image -> listOf(this)
    // Figures inside a structured quote print too, so the
    // loader must prepare them like top-level figures.
    is PrintBlock.Quote -> children.flatMap { it.figures() }
    is PrintBlock.QuestionBlock -> promptImages +
        optionImages.flatten() + wordBankImages + matchImages
    is PrintBlock.AnswerKeyEntry -> answerImages + explanationImages
    is PrintBlock.Flashcard -> promptImages + frontImages + backImages
    else -> emptyList()
}

/**
 * Scale pixel dimensions down so neither side exceeds
 * [maxDimension], preserving aspect (web `fitImageDimensions`).
 * Already-fitting images return unchanged; invalid input is 0×0.
 */
fun fitImageDimensions(
    widthPx: Int,
    heightPx: Int,
    maxDimension: Int = MAX_IMAGE_DIMENSION_PX,
): Pair<Int, Int> {
    if (widthPx <= 0 || heightPx <= 0 || maxDimension <= 0) return 0 to 0
    val scale = min(1.0, maxDimension.toDouble() / max(widthPx, heightPx))
    return max(1, (widthPx * scale).roundToInt()) to
        max(1, (heightPx * scale).roundToInt())
}

/**
 * Power-of-two decode sample size bringing the longest side to at
 * most [maxDimension] (bounds-first decode: never allocate the
 * full-size bitmap of a huge photo just to shrink it).
 */
fun imageSampleSize(
    widthPx: Int,
    heightPx: Int,
    maxDimension: Int = MAX_IMAGE_DIMENSION_PX,
): Int {
    if (widthPx <= 0 || heightPx <= 0) return 1
    var sample = 1
    while (max(widthPx, heightPx) / (sample * 2) >= maxDimension) {
        sample *= 2
    }
    return sample
}

/**
 * Printed figure size in points: natural size at 96 dpi, shrunk to
 * fit the column width and the web `max-h-64` height cap, never
 * upscaled (a small icon stays small, as on web). [maxHeightPt] may
 * be tightened by pagination so a figure always fits one column.
 */
fun fitImageDisplayPt(
    widthPx: Int,
    heightPx: Int,
    columnWidthPt: Double,
    maxHeightPt: Double = MAX_IMAGE_DISPLAY_HEIGHT_PT,
): Pair<Double, Double> {
    if (widthPx <= 0 || heightPx <= 0 || columnWidthPt <= 0.0) {
        return 0.0 to 0.0
    }
    val naturalW = widthPx * IMAGE_PX_TO_PT
    val naturalH = heightPx * IMAGE_PX_TO_PT
    val scale = min(
        1.0,
        min(columnWidthPt / naturalW, maxHeightPt / naturalH),
    )
    return naturalW * scale to naturalH * scale
}

/** Sniff an encoded image format from magic bytes; null = unknown. */
fun sniffImageFormat(bytes: ByteArray): PrintImageFormat? = when {
    bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte() -> PrintImageFormat.JPEG
    bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte() ->
        PrintImageFormat.PNG
    else -> null
}

/**
 * Running whole-document image budget (web `DocxImageBudget`):
 * reserve per prepared image; once spent, later images degrade to
 * placeholders instead of bloating the export without bound.
 */
class PrintImageBudget(val totalBytes: Int = TOTAL_IMAGE_BYTES) {
    var reservedBytes: Int = 0
        private set

    fun tryReserve(bytes: Int): Boolean {
        if (bytes < 0 || reservedBytes + bytes > totalBytes) return false
        reservedBytes += bytes
        return true
    }
}

/**
 * Pack ARGB pixels (row-major, `widthPx * heightPx` entries) into a
 * [PrintImageRaster]: deflated RGB, plus a deflated alpha plane
 * only when some pixel is not fully opaque.
 */
fun packPrintImageRaster(
    argb: IntArray,
    widthPx: Int,
    heightPx: Int,
): PrintImageRaster {
    require(widthPx > 0 && heightPx > 0) { "Invalid image size" }
    require(argb.size >= widthPx * heightPx) { "Pixel buffer too small" }
    val rgb = ByteArray(widthPx * heightPx * 3)
    var alpha: ByteArray? = null
    for (i in 0 until widthPx * heightPx) {
        val pixel = argb[i]
        rgb[i * 3] = (pixel shr 16).toByte()
        rgb[i * 3 + 1] = (pixel shr 8).toByte()
        rgb[i * 3 + 2] = pixel.toByte()
        val a = (pixel ushr 24) and 0xFF
        if (a != 0xFF) {
            val plane = alpha ?: ByteArray(widthPx * heightPx) { 0xFF.toByte() }
                .also { alpha = it }
            plane[i] = a.toByte()
        }
    }
    return PrintImageRaster(
        widthPx = widthPx,
        heightPx = heightPx,
        rgbFlate = deflate(rgb),
        alphaFlate = alpha?.let { deflate(it) },
    )
}

/** zlib-deflate [bytes] (the stream PDF FlateDecode expects). */
fun deflatePrintBytes(bytes: ByteArray): ByteArray = deflate(bytes)

private fun deflate(bytes: ByteArray): ByteArray {
    val deflater = Deflater(Deflater.BEST_COMPRESSION)
    try {
        deflater.setInput(bytes)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            if (count > 0) out.write(buffer, 0, count)
        }
        return out.toByteArray()
    } finally {
        deflater.end()
    }
}
