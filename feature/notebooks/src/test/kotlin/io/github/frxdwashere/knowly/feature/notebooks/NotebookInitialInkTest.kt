package io.github.frxdwashere.knowly.feature.notebooks

import io.github.frxdwashere.knowly.feature.notebooks.model.NOTE_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.PEN_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.hexLuminance
import io.github.frxdwashere.knowly.feature.notebooks.model.useDarkInkOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QA-WAVE3 item 12: the notebook-row initial was white text on an
 * arbitrary stored colour. White on every NOTE_COLORS entry is
 * only 2.0-3.5:1, so the ink must follow the fill and always
 * reach WCAG AA 4.5:1 (titleMedium is not large text).
 */
class NotebookInitialInkTest {

    private fun contrast(luminance: Double, darkInk: Boolean): Double =
        if (darkInk) {
            (luminance + 0.05) / 0.05
        } else {
            1.05 / (luminance + 0.05)
        }

    @Test
    fun everyNoteColorGetsAaInk() {
        NOTE_COLORS.forEach { hex ->
            val dark = useDarkInkOn(hex)
            assertTrue("$hex should parse", dark != null)
            val ratio = contrast(hexLuminance(hex)!!, dark!!)
            assertTrue("$hex ink contrast $ratio < 4.5", ratio >= 4.5)
        }
    }

    @Test
    fun arbitraryStoredColorsGetAaInk() {
        // Imported bundles can carry any colour, incl. near-white,
        // near-black, and the crossover mid-grey (~#757575).
        listOf(
            "#ffffff", "#fde68a", "#000000", "#1f2937",
            "#757575", "#808080", "#ff0000", "#00ff00", "#0000ff",
        ).forEach { hex ->
            val dark = useDarkInkOn(hex)!!
            val ratio = contrast(hexLuminance(hex)!!, dark)
            assertTrue("$hex ink contrast $ratio < 4.5", ratio >= 4.5)
        }
        assertEquals(true, useDarkInkOn("#ffffff"))
        assertEquals(false, useDarkInkOn("#000000"))
    }

    @Test
    fun penColorsAlsoResolve() {
        PEN_COLORS.forEach { hex ->
            assertTrue("$hex should parse", useDarkInkOn(hex) != null)
        }
    }

    @Test
    fun shortAndAlphaHexParse() {
        assertEquals(true, useDarkInkOn("#fff"))
        assertEquals(false, useDarkInkOn("#000"))
        assertEquals(true, useDarkInkOn("#80ffffff"))
        assertEquals(false, useDarkInkOn("#ff000000"))
    }

    @Test
    fun unparseableColorIsNullForFallback() {
        assertNull(useDarkInkOn(""))
        assertNull(useDarkInkOn("not-a-color"))
        assertNull(useDarkInkOn("#12345"))
    }
}
