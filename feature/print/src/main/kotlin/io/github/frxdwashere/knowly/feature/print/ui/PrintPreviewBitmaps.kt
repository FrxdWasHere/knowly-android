package io.github.frxdwashere.knowly.feature.print.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.frxdwashere.knowly.feature.print.layout.PlacedImage
import io.github.frxdwashere.knowly.feature.print.model.MAX_IMAGE_SOURCE_BYTES
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Off-main-thread bitmap decoding for [PrintPagePreview].
 *
 * Prepared images are already bounded by the loader (longest side
 * 1200 px), but decoding even a 1200 px JPEG/PNG for every figure
 * on a sheet synchronously during composition blocked the UI
 * thread on each page flip / option change. Here each distinct
 * source on the sheet is decoded once, on [Dispatchers.Default],
 * bounds-first and sampled down toward the size the figure
 * actually occupies in the preview — a half-column figure never
 * allocates a full-size bitmap just to be drawn small.
 */

/** Longest decoded side the preview ever allocates, in pixels. */
internal const val PREVIEW_MAX_DECODE_DIMENSION_PX: Int = 1600

/** Preview widths are bucketed to this step before keying decode. */
internal const val PREVIEW_WIDTH_BUCKET_PX: Int = 256

/** Widest preview width decode targets are computed for. */
internal const val PREVIEW_MAX_WIDTH_PX: Int = 2048

/** Assumed preview width when layout gives no finite width. */
internal const val PREVIEW_FALLBACK_WIDTH_PX: Int = 1024

/**
 * Round a measured preview width up to a coarse bucket, so minor
 * width changes (scrollbars, split-screen drags) do not re-decode
 * the sheet while a real size change (rotation, tablet) does.
 * Non-positive widths fall back to [PREVIEW_FALLBACK_WIDTH_PX].
 */
internal fun bucketPreviewWidthPx(widthPx: Int): Int {
    if (widthPx <= 0) return PREVIEW_FALLBACK_WIDTH_PX
    val capped = min(widthPx, PREVIEW_MAX_WIDTH_PX)
    val buckets = (capped + PREVIEW_WIDTH_BUCKET_PX - 1) /
        PREVIEW_WIDTH_BUCKET_PX
    return buckets * PREVIEW_WIDTH_BUCKET_PX
}

/**
 * Pixel size a figure needs in the preview: its placed size in
 * points scaled by the preview's px-per-point, never upscaled
 * past the source, and with the longest side capped at
 * [PREVIEW_MAX_DECODE_DIMENSION_PX] so a pathological prepared
 * image cannot force an unbounded allocation. Returns 0x0 for an
 * invalid source size (caller skips the figure); invalid placed
 * geometry falls back to the capped source size rather than a
 * blurry thumbnail.
 */
internal fun previewDecodeTargetPx(
    placedWidthPt: Double,
    placedHeightPt: Double,
    pageWidthPt: Double,
    previewWidthPx: Int,
    sourceWidthPx: Int,
    sourceHeightPx: Int,
): Pair<Int, Int> {
    if (sourceWidthPx <= 0 || sourceHeightPx <= 0) return 0 to 0
    val geometryValid = placedWidthPt.isFinite() &&
        placedHeightPt.isFinite() && pageWidthPt.isFinite() &&
        placedWidthPt > 0.0 && placedHeightPt > 0.0 &&
        pageWidthPt > 0.0 && previewWidthPx > 0
    var targetWidth = sourceWidthPx
    var targetHeight = sourceHeightPx
    if (geometryValid) {
        val pxPerPt = previewWidthPx / pageWidthPt
        targetWidth = ceil(placedWidthPt * pxPerPt).toInt()
            .coerceIn(1, sourceWidthPx)
        targetHeight = ceil(placedHeightPt * pxPerPt).toInt()
            .coerceIn(1, sourceHeightPx)
    }
    val longest = max(targetWidth, targetHeight)
    if (longest > PREVIEW_MAX_DECODE_DIMENSION_PX) {
        val scale = PREVIEW_MAX_DECODE_DIMENSION_PX.toDouble() / longest
        targetWidth = max(1, (targetWidth * scale).roundToInt())
        targetHeight = max(1, (targetHeight * scale).roundToInt())
    }
    return targetWidth to targetHeight
}

/**
 * Largest power-of-two [BitmapFactory.Options.inSampleSize] whose
 * decoded size still covers [targetWidthPx]x[targetHeightPx] on
 * both sides, so the sampled bitmap is at most ~2x the target in
 * each dimension. Invalid input samples by 1 (no downsampling).
 */
internal fun previewSampleSize(
    sourceWidthPx: Int,
    sourceHeightPx: Int,
    targetWidthPx: Int,
    targetHeightPx: Int,
): Int {
    if (sourceWidthPx <= 0 || sourceHeightPx <= 0 ||
        targetWidthPx <= 0 || targetHeightPx <= 0
    ) {
        return 1
    }
    var sample = 1
    while (sample < 32768 &&
        sourceWidthPx / (sample * 2) >= targetWidthPx &&
        sourceHeightPx / (sample * 2) >= targetHeightPx
    ) {
        sample *= 2
    }
    return sample
}

/**
 * One placement per distinct source — the largest on the sheet,
 * since that instance needs the most pixels — in first-appearance
 * order. The same figure repeated on a sheet decodes once.
 */
internal fun largestPreviewPlacementBySource(
    placedImages: List<PlacedImage>,
): Map<String, PlacedImage> {
    val largest = linkedMapOf<String, PlacedImage>()
    for (placed in placedImages) {
        val current = largest[placed.source]
        if (current == null ||
            placed.widthPt * placed.heightPt >
            current.widthPt * current.heightPt
        ) {
            largest[placed.source] = placed
        }
    }
    return largest
}

/**
 * Decode every distinct figure on one sheet, keyed by source.
 * Runs entirely on [dispatcher] (CPU-bound decode, so
 * [Dispatchers.Default] by default); cancellation is honoured
 * between figures, so flipping pages abandons the stale sheet's
 * remaining decodes. A source that is unprepared, oversized or
 * undecodable is simply absent — the sheet keeps its reserved
 * figure box, exactly as before.
 */
internal suspend fun decodePreviewBitmaps(
    placedImages: List<PlacedImage>,
    pageWidthPt: Double,
    previewWidthPx: Int,
    images: Map<String, PreparedPrintImage>,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Map<String, ImageBitmap> {
    if (placedImages.isEmpty() || images.isEmpty()) return emptyMap()
    return withContext(dispatcher) {
        buildMap {
            val placements = largestPreviewPlacementBySource(placedImages)
            for ((source, placed) in placements) {
                ensureActive()
                val prepared = images[source] ?: continue
                decodePreviewBitmap(
                    prepared, placed, pageWidthPt, previewWidthPx,
                )?.let { bitmap -> put(source, bitmap) }
            }
        }
    }
}

/** Bounds-first sampled decode of one prepared image; null on failure. */
private fun decodePreviewBitmap(
    prepared: PreparedPrintImage,
    placed: PlacedImage,
    pageWidthPt: Double,
    previewWidthPx: Int,
): ImageBitmap? = runCatching {
    val bytes = prepared.bytes
    if (bytes.isEmpty() || bytes.size > MAX_IMAGE_SOURCE_BYTES) {
        return@runCatching null
    }
    // Trust the encoded bounds over the prepared dimensions: they
    // are what BitmapFactory will actually allocate from.
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        return@runCatching null
    }
    val (targetWidth, targetHeight) = previewDecodeTargetPx(
        placedWidthPt = placed.widthPt,
        placedHeightPt = placed.heightPt,
        pageWidthPt = pageWidthPt,
        previewWidthPx = previewWidthPx,
        sourceWidthPx = bounds.outWidth,
        sourceHeightPx = bounds.outHeight,
    )
    if (targetWidth <= 0 || targetHeight <= 0) return@runCatching null
    BitmapFactory.decodeByteArray(
        bytes,
        0,
        bytes.size,
        BitmapFactory.Options().apply {
            inSampleSize = previewSampleSize(
                bounds.outWidth, bounds.outHeight,
                targetWidth, targetHeight,
            )
            // Explicit: transparent diagrams must keep their alpha
            // over the light paper (RGB_565 would drop it).
            inPreferredConfig = Bitmap.Config.ARGB_8888
        },
    )?.asImageBitmap()
}.getOrNull()
