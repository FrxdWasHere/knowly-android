package io.github.frxdwashere.knowly.feature.print.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Preview text must render at the placed point size scaled to
 * canvas px — not density/fontScale times larger. Passing
 * pt*scale as sp (the old code) rendered cover titles ~2x too
 * large on the API 26 emulator, re-wrapping over the rule and
 * subtitle below (CI 51493540601 print-preview frames).
 */
class PrintPreviewFontSizeTest {

    @Test
    fun `sp converts back to placed px at any density and font scale`() {
        // Cover title 28.6pt on an A4 sheet previewed at
        // 974px wide: scale = 974/595.28 px per pt.
        val scale = 974.0 / 595.28
        for ((density, fontScale) in listOf(
            1.0f to 1.0f, 2.0f to 1.0f, 2.625f to 1.3f, 3.5f to 2.0f,
        )) {
            val sp = previewFontSizeSp(28.6, scale, density, fontScale)
            val renderedPx = sp * density * fontScale
            assertEquals(
                "density=$density fontScale=$fontScale",
                (28.6 * scale).toFloat(), renderedPx, 0.01f,
            )
        }
    }

    @Test
    fun `degenerate density or font scale falls back to px size`() {
        assertEquals(
            46.8f, previewFontSizeSp(28.6, 46.8 / 28.6, 0f, 1f), 0.01f,
        )
        assertEquals(
            46.8f, previewFontSizeSp(28.6, 46.8 / 28.6, 2f, 0f), 0.01f,
        )
    }
}
