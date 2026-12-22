package io.github.frxdwashere.knowly.feature.print.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import android.media.ExifInterface
import io.github.frxdwashere.knowly.feature.print.model.MAX_IMAGE_BYTES
import io.github.frxdwashere.knowly.feature.print.model.MAX_IMAGE_DIMENSION_PX
import io.github.frxdwashere.knowly.feature.print.model.MAX_IMAGE_SOURCE_BYTES
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintImageBudget
import io.github.frxdwashere.knowly.feature.print.model.PrintImageFormat
import io.github.frxdwashere.knowly.feature.print.model.PrintSvg
import io.github.frxdwashere.knowly.feature.print.model.PrintTiff
import io.github.frxdwashere.knowly.feature.print.model.fitImageDimensions
import io.github.frxdwashere.knowly.feature.print.model.imageSampleSize
import io.github.frxdwashere.knowly.feature.print.model.imageSources
import io.github.frxdwashere.knowly.feature.print.model.packPrintImageRaster
import io.github.frxdwashere.knowly.feature.print.model.sniffImageFormat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches and prepares a document's content images for embedding —
 * the Android half of print image embedding, mirroring the reader's
 * bounded loader and web's DOCX image pipeline:
 *
 * - sources are the stored references (`data:` URI, http(s) URL,
 *   content/file URI), read with a hard byte cap while streaming,
 *   never materialised unbounded;
 * - decoding is bounds-first with power-of-two sampling, then an
 *   exact downscale so the longest side is at most
 *   [MAX_IMAGE_DIMENSION_PX]; EXIF rotation is honoured;
 * - a JPEG already within bounds embeds as-is (no re-encode loss);
 *   anything else re-encodes to PNG (JPEG when PNG would blow the
 *   per-image cap and the image is opaque), and a PNG also carries
 *   its packed raster for the vector PDF;
 * - per-image and whole-document budgets cap the export; an image
 *   that fails any step is absent from the result and prints as a
 *   labelled placeholder instead of failing the export;
 * - SVG and TIFF sources (no platform decoder exists for
 *   either) decode through the bounded pure-Kotlin subset
 *   renderer/decoder in `PrintSvg.kt` / `PrintTiff.kt` and then
 *   follow the same PNG encode/cap path as any diagram.
 *   Formats Android cannot decode and the subsets do not cover
 *   (e.g. JPEG-compressed TIFF) keep the labelled placeholder.
 *
 * Blocking IO: call off the main thread. Cancellation is checked
 * between images via [shouldContinue].
 */
object PrintImageLoader {

    /** JPEG re-encode quality (web uses 0.82 for shrunk JPEGs). */
    const val JPEG_QUALITY: Int = 88

    /**
     * Prepare every distinct image source in [document], keyed by
     * source. Failed/oversized sources are omitted (placeholder
     * fallback). Throws [PdfCancelledException] when
     * [shouldContinue] goes false between images.
     */
    fun load(
        context: Context,
        document: PrintDocument,
        shouldContinue: () -> Boolean = { true },
    ): Map<String, PreparedPrintImage> {
        val sources = document.imageSources()
        if (sources.isEmpty()) return emptyMap()
        val appContext = context.applicationContext
        val budget = PrintImageBudget()
        val prepared = linkedMapOf<String, PreparedPrintImage>()
        for (source in sources) {
            if (!shouldContinue()) throw PdfCancelledException()
            val image = prepare(appContext, source) ?: continue
            if (!budget.tryReserve(image.budgetBytes)) continue
            prepared[source] = image
        }
        return prepared
    }

    /** Prepare one source; null on any fetch/decode/cap failure. */
    fun prepare(context: Context, source: String): PreparedPrintImage? =
        runCatching {
            val bytes = fetchBytes(context, source) ?: return null
            if (bytes.size > MAX_IMAGE_SOURCE_BYTES) return null
            prepareBytes(source, bytes)
        }.getOrNull()

    /**
     * Prepare already-fetched [bytes] for [source]: bounds-check,
     * bounded decode, downscale, re-encode within caps. Split from
     * fetching so the decode policy is one place.
     */
    fun prepareBytes(source: String, bytes: ByteArray): PreparedPrintImage? {
        if (PrintSvg.isSvg(bytes)) {
            return prepareSvgBytes(source, bytes)
        }
        if (PrintTiff.isTiff(bytes)) {
            return prepareTiffBytes(source, bytes)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sniffed = sniffImageFormat(bytes)
        val rotation = exifRotationDegrees(bytes)
        val withinDims = maxOf(bounds.outWidth, bounds.outHeight) <=
            MAX_IMAGE_DIMENSION_PX
        // A JPEG that already fits embeds byte-for-byte (web rule):
        // no generation loss, no raster needed (DCTDecode).
        if (sniffed == PrintImageFormat.JPEG && withinDims &&
            rotation == 0 && bytes.size <= MAX_IMAGE_BYTES
        ) {
            return PreparedPrintImage(
                source = source,
                bytes = bytes,
                format = PrintImageFormat.JPEG,
                widthPx = bounds.outWidth,
                heightPx = bounds.outHeight,
            )
        }
        val decoded = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = imageSampleSize(
                    bounds.outWidth, bounds.outHeight,
                )
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null
        var bitmap = decoded
        try {
            if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(
                    bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true,
                )
                if (rotated !== bitmap) {
                    bitmap.recycle()
                    bitmap = rotated
                }
            }
            val (targetW, targetH) = fitImageDimensions(
                bitmap.width, bitmap.height,
            )
            if (targetW <= 0 || targetH <= 0) return null
            if (targetW != bitmap.width || targetH != bitmap.height) {
                val scaled = Bitmap.createScaledBitmap(
                    bitmap, targetW, targetH, true,
                )
                if (scaled !== bitmap) {
                    bitmap.recycle()
                    bitmap = scaled
                }
            }
            return encode(source, bitmap, sniffed)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Rasterize an SVG source into a bitmap and encode it like any
     * other diagram (PNG + PDF raster, caps enforced by [encode]).
     * Null when the subset renderer cannot draw it — the labelled
     * placeholder prints instead.
     */
    private fun prepareSvgBytes(
        source: String,
        bytes: ByteArray,
    ): PreparedPrintImage? {
        val raster = PrintSvg.rasterize(bytes) ?: return null
        val bitmap = Bitmap.createBitmap(
            raster.argb, raster.widthPx, raster.heightPx,
            Bitmap.Config.ARGB_8888,
        )
        try {
            return encode(source, bitmap, sniffed = null)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Decode a TIFF source (bounded subset: uncompressed, LZW,
     * PackBits, Deflate; see `PrintTiff.kt`) into a bitmap and
     * encode it like any other diagram. Null when the subset
     * cannot decode it — the labelled placeholder prints instead.
     */
    private fun prepareTiffBytes(
        source: String,
        bytes: ByteArray,
    ): PreparedPrintImage? {
        val raster = PrintTiff.decode(bytes) ?: return null
        val bitmap = Bitmap.createBitmap(
            raster.argb, raster.widthPx, raster.heightPx,
            Bitmap.Config.ARGB_8888,
        )
        try {
            return encode(source, bitmap, sniffed = null)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Encode the bounded [bitmap]: PNG by default (diagrams stay
     * crisp, alpha survives into the PDF /SMask), JPEG when the
     * source was JPEG or PNG blows the per-image cap on an opaque
     * image (a photo). Null when even JPEG cannot fit the cap.
     */
    private fun encode(
        source: String,
        bitmap: Bitmap,
        sniffed: PrintImageFormat?,
    ): PreparedPrintImage? {
        val hasAlpha = bitmap.hasAlpha() && hasTransparentPixel(bitmap)
        if (sniffed != PrintImageFormat.JPEG || hasAlpha) {
            // PNG (plus its PDF raster) must fit the caps; a
            // transparent image that does not fit shrinks and
            // retries instead of degrading to a placeholder, an
            // opaque one falls through to JPEG below.
            var candidate = bitmap
            var shrinks = 0
            try {
                while (true) {
                    val png = compress(
                        candidate, Bitmap.CompressFormat.PNG, 100,
                    )
                    if (png != null && png.size <= MAX_IMAGE_BYTES) {
                        val pixels = IntArray(
                            candidate.width * candidate.height,
                        )
                        candidate.getPixels(
                            pixels, 0, candidate.width, 0, 0,
                            candidate.width, candidate.height,
                        )
                        val raster = packPrintImageRaster(
                            pixels, candidate.width, candidate.height,
                        )
                        if (png.size + raster.rgbFlate.size +
                            (raster.alphaFlate?.size ?: 0) <=
                            MAX_IMAGE_BYTES * 2
                        ) {
                            return PreparedPrintImage(
                                source = source,
                                bytes = png,
                                format = PrintImageFormat.PNG,
                                widthPx = candidate.width,
                                heightPx = candidate.height,
                                raster = raster,
                            )
                        }
                    }
                    if (!hasAlpha || shrinks >= 3 ||
                        minOf(candidate.width, candidate.height) <= 64
                    ) {
                        break
                    }
                    val scaled = Bitmap.createScaledBitmap(
                        candidate,
                        maxOf(1, candidate.width * 7 / 10),
                        maxOf(1, candidate.height * 7 / 10),
                        true,
                    )
                    if (candidate !== bitmap) candidate.recycle()
                    candidate = scaled
                    shrinks++
                }
            } finally {
                if (candidate !== bitmap && !candidate.isRecycled) {
                    candidate.recycle()
                }
            }
            if (hasAlpha) return null
        }
        // JPEG path: flatten any alpha onto white — papers are
        // always light, so transparency prints as paper.
        val flat = if (hasAlpha) {
            Bitmap.createBitmap(
                bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888,
            ).also { canvasBitmap ->
                val canvas = Canvas(canvasBitmap)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bitmap, 0f, 0f, null)
            }
        } else {
            bitmap
        }
        try {
            var quality = JPEG_QUALITY
            while (quality >= 50) {
                val jpeg = compress(flat, Bitmap.CompressFormat.JPEG, quality)
                if (jpeg != null && jpeg.size <= MAX_IMAGE_BYTES) {
                    return PreparedPrintImage(
                        source = source,
                        bytes = jpeg,
                        format = PrintImageFormat.JPEG,
                        widthPx = bitmap.width,
                        heightPx = bitmap.height,
                    )
                }
                quality -= 12
            }
            return null
        } finally {
            if (flat !== bitmap && !flat.isRecycled) flat.recycle()
        }
    }

    private fun compress(
        bitmap: Bitmap,
        format: Bitmap.CompressFormat,
        quality: Int,
    ): ByteArray? {
        val out = ByteArrayOutputStream()
        return if (bitmap.compress(format, quality, out)) {
            out.toByteArray()
        } else {
            null
        }
    }

    private fun hasTransparentPixel(bitmap: Bitmap): Boolean {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(
            pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height,
        )
        return pixels.any { (it ushr 24) != 0xFF }
    }

    /** EXIF orientation as clockwise degrees; 0 when absent/invalid. */
    private fun exifRotationDegrees(bytes: ByteArray): Int = runCatching {
        val exif = ExifInterface(ByteArrayInputStream(bytes))
        when (
            exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        ) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }.getOrDefault(0)

    /**
     * Read source bytes with the cap enforced while reading (the
     * reader's policy): `data:` URIs reject before decoding
     * allocates, http(s) streams capped, content/file URIs via the
     * resolver. Null on any failure.
     */
    private fun fetchBytes(context: Context, source: String): ByteArray? =
        runCatching {
            when {
                source.startsWith("data:") -> decodeDataUri(source)
                source.startsWith("http://") ||
                    source.startsWith("https://") -> {
                    val connection = URL(source).openConnection()
                        as HttpURLConnection
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 15_000
                    connection.instanceFollowRedirects = true
                    try {
                        if (connection.responseCode !in 200..299) {
                            return null
                        }
                        connection.inputStream.use { input ->
                            readCapped(input, MAX_IMAGE_SOURCE_BYTES)
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                else -> context.contentResolver
                    .openInputStream(Uri.parse(source))
                    ?.use { readCapped(it, MAX_IMAGE_SOURCE_BYTES) }
            }
        }.getOrNull()

    /**
     * Decode a `data:` URI: base64 payloads, and plain /
     * percent-encoded payloads (how SVG usually travels:
     * `data:image/svg+xml;utf8,<svg …>`). Both reject before
     * decoding allocates past the source cap. A raw `+` stays a
     * plus (this is not form encoding).
     */
    internal fun decodeDataUri(source: String): ByteArray? {
        val comma = source.indexOf(',')
        if (comma < 0) return null
        val header = source.substring(5, comma).lowercase()
        val payload = source.substring(comma + 1)
        if (header.split(';').contains("base64")) {
            if (payload.isEmpty()) return null
            // Reject before decoding allocates: 3 -> 4.
            if (payload.length >
                (MAX_IMAGE_SOURCE_BYTES / 3 + 1) * 4
            ) {
                return null
            }
            return Base64.decode(payload, Base64.DEFAULT)
        }
        if (payload.length > MAX_IMAGE_SOURCE_BYTES * 3) return null
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < payload.length) {
            val ch = payload[i]
            if (ch == '%' && i + 2 < payload.length) {
                val hex = payload.substring(i + 1, i + 3)
                    .toIntOrNull(16)
                if (hex != null) {
                    out.write(hex)
                    i += 3
                    continue
                }
            }
            val encoded = ch.toString().toByteArray(Charsets.UTF_8)
            out.write(encoded)
            i++
            if (out.size() > MAX_IMAGE_SOURCE_BYTES) return null
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /** Read at most [maxBytes]; null the moment the cap is exceeded. */
    internal fun readCapped(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) return null
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }
}
