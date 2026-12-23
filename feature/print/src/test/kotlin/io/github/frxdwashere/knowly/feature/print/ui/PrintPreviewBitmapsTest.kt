package io.github.frxdwashere.knowly.feature.print.ui

import io.github.frxdwashere.knowly.feature.print.layout.PlacedImage
import io.github.frxdwashere.knowly.feature.print.model.MAX_IMAGE_SOURCE_BYTES
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintImageFormat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Preview bitmap decode policy: figures decode off the main
 * thread, sampled toward their on-screen size and bounded, so a
 * page flip never blocks composition on a full-size decode. The
 * Android decode itself is not exercised here (no Robolectric in
 * this module); the pure sizing/sampling/dedupe rules and the
 * failure paths that must degrade to the reserved figure box are.
 */
class PrintPreviewBitmapsTest {

    @Test
    fun `preview width buckets up and clamps`() {
        assertEquals(PREVIEW_FALLBACK_WIDTH_PX, bucketPreviewWidthPx(0))
        assertEquals(PREVIEW_FALLBACK_WIDTH_PX, bucketPreviewWidthPx(-5))
        assertEquals(256, bucketPreviewWidthPx(1))
        assertEquals(256, bucketPreviewWidthPx(256))
        assertEquals(512, bucketPreviewWidthPx(257))
        assertEquals(1280, bucketPreviewWidthPx(1080))
        assertEquals(PREVIEW_MAX_WIDTH_PX, bucketPreviewWidthPx(10_000))
        assertEquals(PREVIEW_MAX_WIDTH_PX, bucketPreviewWidthPx(Int.MAX_VALUE))
    }

    @Test
    fun `decode target scales placed points to preview pixels`() {
        // Half-page-wide figure on a 612pt sheet previewed at
        // 1224px: needs 612x306 of its 1200x600 source.
        assertEquals(
            612 to 306,
            previewDecodeTargetPx(
                placedWidthPt = 306.0, placedHeightPt = 153.0,
                pageWidthPt = 612.0, previewWidthPx = 1224,
                sourceWidthPx = 1200, sourceHeightPx = 600,
            ),
        )
    }

    @Test
    fun `decode target never upscales past the source`() {
        assertEquals(
            100 to 50,
            previewDecodeTargetPx(
                placedWidthPt = 612.0, placedHeightPt = 306.0,
                pageWidthPt = 612.0, previewWidthPx = 2048,
                sourceWidthPx = 100, sourceHeightPx = 50,
            ),
        )
    }

    @Test
    fun `decode target caps the longest side`() {
        // Pathological prepared image: even a full-width figure
        // on the widest preview targets at most the cap.
        assertEquals(
            PREVIEW_MAX_DECODE_DIMENSION_PX to
                PREVIEW_MAX_DECODE_DIMENSION_PX / 2,
            previewDecodeTargetPx(
                placedWidthPt = 612.0, placedHeightPt = 306.0,
                pageWidthPt = 612.0, previewWidthPx = 2048,
                sourceWidthPx = 8000, sourceHeightPx = 4000,
            ),
        )
    }

    @Test
    fun `decode target handles invalid input`() {
        // Invalid source: 0x0, caller skips the figure.
        assertEquals(
            0 to 0,
            previewDecodeTargetPx(
                placedWidthPt = 100.0, placedHeightPt = 50.0,
                pageWidthPt = 612.0, previewWidthPx = 1024,
                sourceWidthPx = 0, sourceHeightPx = 600,
            ),
        )
        // Invalid geometry: capped source size, not a thumbnail.
        assertEquals(
            1200 to 600,
            previewDecodeTargetPx(
                placedWidthPt = Double.NaN, placedHeightPt = 50.0,
                pageWidthPt = 612.0, previewWidthPx = 1024,
                sourceWidthPx = 1200, sourceHeightPx = 600,
            ),
        )
        // A sliver of a figure still targets at least 1px.
        val (width, height) = previewDecodeTargetPx(
            placedWidthPt = 0.1, placedHeightPt = 0.1,
            pageWidthPt = 612.0, previewWidthPx = 256,
            sourceWidthPx = 1200, sourceHeightPx = 600,
        )
        assertTrue(width >= 1 && height >= 1)
    }

    @Test
    fun `sample size is the largest power of two covering the target`() {
        // Target at/above source: no sampling.
        assertEquals(1, previewSampleSize(1200, 600, 1200, 600))
        assertEquals(1, previewSampleSize(1200, 600, 612, 306))
        // Exact quarter: sampled by 4, decoded exactly on target.
        assertEquals(4, previewSampleSize(1200, 600, 300, 150))
        // Between powers: decoded stays within ~2x of target.
        assertEquals(2, previewSampleSize(1200, 600, 400, 200))
        // Huge source toward the cap: bounded, never full-size.
        assertEquals(
            4,
            previewSampleSize(
                8000, 8000,
                PREVIEW_MAX_DECODE_DIMENSION_PX,
                PREVIEW_MAX_DECODE_DIMENSION_PX,
            ),
        )
        // Invalid input never samples.
        assertEquals(1, previewSampleSize(0, 600, 300, 150))
        assertEquals(1, previewSampleSize(1200, 600, 0, 150))
    }

    @Test
    fun `repeated source decodes once at its largest placement`() {
        val small = PlacedImage("a", 0.0, 0.0, 100.0, 50.0)
        val large = PlacedImage("a", 0.0, 60.0, 300.0, 150.0)
        val other = PlacedImage("b", 0.0, 220.0, 200.0, 100.0)
        val largest = largestPreviewPlacementBySource(
            listOf(small, other, large),
        )
        assertEquals(listOf("a", "b"), largest.keys.toList())
        assertEquals(large, largest["a"])
        assertEquals(other, largest["b"])
        assertTrue(largestPreviewPlacementBySource(emptyList()).isEmpty())
    }

    @Test
    fun `decode of nothing missing or garbage degrades to empty`() =
        runBlocking {
            val placed = PlacedImage("a", 0.0, 0.0, 300.0, 150.0)
            assertTrue(
                decodePreviewBitmaps(
                    emptyList(), 612.0, 1024, emptyMap(),
                ).isEmpty(),
            )
            // Source not prepared (loader failure): absent, the
            // sheet keeps its reserved figure box.
            assertTrue(
                decodePreviewBitmaps(
                    listOf(placed), 612.0, 1024, emptyMap(),
                ).isEmpty(),
            )
            // Undecodable bytes: absent, never a crash. (On the
            // JVM the BitmapFactory stub throws; runCatching in
            // the decoder turns that into the same absence.)
            val garbage = PreparedPrintImage(
                source = "a",
                bytes = byteArrayOf(1, 2, 3, 4),
                format = PrintImageFormat.PNG,
                widthPx = 1200,
                heightPx = 600,
            )
            assertTrue(
                decodePreviewBitmaps(
                    listOf(placed), 612.0, 1024,
                    mapOf("a" to garbage),
                ).isEmpty(),
            )
        }

    @Test
    fun `oversized prepared bytes are refused before decode`() =
        runBlocking {
            val placed = PlacedImage("a", 0.0, 0.0, 300.0, 150.0)
            val oversized = PreparedPrintImage(
                source = "a",
                bytes = ByteArray(MAX_IMAGE_SOURCE_BYTES + 1),
                format = PrintImageFormat.PNG,
                widthPx = 1200,
                heightPx = 600,
            )
            assertTrue(
                decodePreviewBitmaps(
                    listOf(placed), 612.0, 1024,
                    mapOf("a" to oversized),
                ).isEmpty(),
            )
        }
}
