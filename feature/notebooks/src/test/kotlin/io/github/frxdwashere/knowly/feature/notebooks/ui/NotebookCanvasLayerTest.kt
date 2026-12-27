package io.github.frxdwashere.knowly.feature.notebooks.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Static-layer pan/zoom (perf): the whole page rasterises once
 * at the settled zoom and the gesture is a graphics-layer
 * transform. These tests pin the transform to the direct-draw
 * geometry it replaces — page origin and corners land exactly
 * where `pageTransform` + per-point scaling put them, for any
 * zoom/pan/settled combination — and pin the layer pixel budget
 * that decides where layer mode ends and direct draw resumes.
 */
class NotebookCanvasLayerTest {

    // A4 page in a 1080x1920 canvas: fit by width.
    private val pageWidth = 794f
    private val pageHeight = 1123f
    private val viewport = Size(1080f, 1920f)
    private val fit = 1080f / 794f

    private fun displayedPoint(
        qx: Float,
        qy: Float,
        zoom: Float,
        pan: Offset,
        layerZoom: Float,
    ): Offset {
        val layerSize = staticLayerSizePx(
            pageWidth, pageHeight, fit, layerZoom,
        )
        val offset = staticLayerOffsetPx(
            viewport, pageWidth, pageHeight, fit, layerZoom,
        )
        val placement = staticLayerPlacement(
            viewport, pageWidth, pageHeight, fit,
            zoom, pan, layerZoom, layerSize,
        )
        // Layer point of q: drawn at size.width / pageWidth scale.
        val layerX = qx * layerSize.width / pageWidth
        val layerY = qy * layerSize.height / pageHeight
        return Offset(
            x = offset.x + placement.translation.x +
                layerX * placement.scale.x,
            y = offset.y + placement.translation.y +
                layerY * placement.scale.y,
        )
    }

    private fun directPoint(
        qx: Float,
        qy: Float,
        zoom: Float,
        pan: Offset,
    ): Offset = Offset(
        x = (viewport.width - pageWidth * fit * zoom) / 2f +
            pan.x + qx * fit * zoom,
        y = (viewport.height - pageHeight * fit * zoom) / 2f +
            pan.y + qy * fit * zoom,
    )

    @Test
    fun `layer transform matches direct draw geometry`() {
        val zooms = listOf(0.5f, 1f, 1.7f, 2.2f, 6f)
        val layerZooms = listOf(0.5f, 1f, 2f)
        val pans = listOf(
            Offset.Zero,
            Offset(240f, -180f),
            Offset(-1500f, 2200f),
        )
        val points = listOf(
            0f to 0f,
            pageWidth to 0f,
            0f to pageHeight,
            pageWidth to pageHeight,
            pageWidth / 2f to pageHeight / 2f,
        )
        for (zoom in zooms) {
            for (layerZoom in layerZooms) {
                for (pan in pans) {
                    for ((qx, qy) in points) {
                        val layer = displayedPoint(
                            qx, qy, zoom, pan, layerZoom,
                        )
                        val direct = directPoint(qx, qy, zoom, pan)
                        assertEquals(
                            "x zoom=$zoom layerZoom=$layerZoom " +
                                "pan=$pan q=($qx,$qy)",
                            direct.x, layer.x, 0.01f,
                        )
                        assertEquals(
                            "y zoom=$zoom layerZoom=$layerZoom " +
                                "pan=$pan q=($qx,$qy)",
                            direct.y, layer.y, 0.01f,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `settled layer is identity transform at rest`() {
        // zoom == layerZoom and no pan: scale 1 (within pixel
        // rounding), translation 0 — the raster shows as drawn.
        val layerSize = staticLayerSizePx(
            pageWidth, pageHeight, fit, layerZoom = 1.7f,
        )
        val placement = staticLayerPlacement(
            viewport, pageWidth, pageHeight, fit,
            zoom = 1.7f, pan = Offset.Zero,
            layerZoom = 1.7f, layerSizePx = layerSize,
        )
        assertEquals(1f, placement.scale.x, 0.001f)
        assertEquals(1f, placement.scale.y, 0.001f)
        assertEquals(0f, placement.translation.x, 0.01f)
        assertEquals(0f, placement.translation.y, 0.01f)
    }

    @Test
    fun `zoom cap respects the pixel budget`() {
        val normal = staticLayerZoomCap(
            pageWidth, pageHeight, fit, potato = false,
        )
        val potato = staticLayerZoomCap(
            pageWidth, pageHeight, fit, potato = true,
        )
        // A4 fitted to 1080 wide is ~1080x1528 px at zoom 1:
        // 8 MP allows ~2.2x, Potato's 4 MP ~1.55x.
        assertTrue("normal cap $normal", normal in 2f..2.4f)
        assertTrue("potato cap $potato", potato in 1.4f..1.7f)
        assertTrue(potato < normal)
        for ((cap, maxArea, maxSide) in listOf(
            Triple(normal, 8_000_000f, 4096f),
            Triple(potato, 4_000_000f, 2560f),
        )) {
            val size = staticLayerSizePx(
                pageWidth, pageHeight, fit, cap,
            )
            assertTrue(
                "area ${size.width}x${size.height}",
                size.width.toFloat() * size.height <= maxArea * 1.01f,
            )
            assertTrue(size.width <= maxSide && size.height <= maxSide)
        }
    }

    @Test
    fun `zoom cap never drops below fit zoom`() {
        // A huge viewport whose fitted page already exceeds the
        // budget: layer mode still covers zoom 1 (the raster is
        // no bigger than the direct canvas), deep zoom is direct.
        val hugeFit = 4000f / pageWidth
        assertEquals(
            1f,
            staticLayerZoomCap(
                pageWidth, pageHeight, hugeFit, potato = true,
            ),
            0.001f,
        )
        // Degenerate geometry falls back to fit zoom.
        assertEquals(
            1f,
            staticLayerZoomCap(pageWidth, pageHeight, 0f, false),
            0.001f,
        )
    }

    @Test
    fun `layer size is the whole page at layer zoom`() {
        val size = staticLayerSizePx(
            pageWidth, pageHeight, fit, layerZoom = 2f,
        )
        assertEquals(
            (pageWidth * fit * 2f).toInt(), size.width,
        )
        assertEquals(
            (pageHeight * fit * 2f).toInt(), size.height,
        )
        // Aspect preserved within rounding.
        val aspect = size.width.toFloat() / size.height
        assertEquals(pageWidth / pageHeight, aspect, 0.001f)
    }
}
