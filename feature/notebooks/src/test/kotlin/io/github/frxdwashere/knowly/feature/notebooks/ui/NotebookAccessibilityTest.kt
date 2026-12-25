package io.github.frxdwashere.knowly.feature.notebooks.ui

import io.github.frxdwashere.knowly.feature.notebooks.model.HIGHLIGHTER_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.NOTE_COLORS
import io.github.frxdwashere.knowly.feature.notebooks.model.NoteElement
import io.github.frxdwashere.knowly.feature.notebooks.model.PEN_COLORS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Accessibility regressions: canvas text must not grow with
 * density/fontScale, hidden tape must not leak covered content
 * into the TalkBack summary, and every palette swatch must have
 * a spoken colour name instead of a raw hex.
 */
class NotebookAccessibilityTest {

    @Test
    fun `canvas text sp converts back to page px at any density and font scale`() {
        // 20-unit text box on an A4 page fitted to a 1080px-wide
        // canvas: scale = 1080/794 px per page unit.
        val scale = 1080f / 794f
        for ((density, fontScale) in listOf(
            1.0f to 1.0f, 2.0f to 1.0f, 2.625f to 1.3f, 3.5f to 2.0f,
        )) {
            val sp = canvasTextSizeSp(20.0, scale, density, fontScale)
            assertEquals(
                "density=$density fontScale=$fontScale",
                20.0 * scale, (sp * density * fontScale).toDouble(),
                0.01,
            )
        }
    }

    @Test
    fun `degenerate density or font scale falls back to px size`() {
        assertEquals(27.2f, canvasTextSizeSp(20.0, 1.36f, 0f, 1f), 0.01f)
        assertEquals(27.2f, canvasTextSizeSp(20.0, 1.36f, 2f, 0f), 0.01f)
    }

    private fun text(id: String, x: Double, y: Double, text: String) =
        NoteElement.TextBox(
            id = id, x = x, y = y, width = 200.0, height = 60.0,
            text = text,
        )

    @Test
    fun `accessible elements are reading order without strokes or blanks`() {
        val elements = listOf(
            text("b", 300.0, 400.0, "second row"),
            NoteElement.Stroke(id = "s", points = emptyList()),
            text("a", 80.0, 100.0, "first"),
            text("blank", 80.0, 200.0, "  "),
            text("c", 80.0, 400.0, "second row left"),
        )
        assertEquals(
            listOf("a", "c", "b"),
            accessibleNotebookElements(elements).map { it.id },
        )
    }

    @Test
    fun `hidden tape withholds covered content, revealed tape does not`() {
        val answer = text("answer", 100.0, 100.0, "Mitochondria")
        val hidden = NoteElement.Tape(
            id = "tape", x = 80.0, y = 80.0,
            width = 320.0, height = 120.0, revealed = false,
        )
        assertEquals(
            listOf("tape"),
            accessibleNotebookElements(listOf(answer, hidden))
                .map { it.id },
        )
        val revealed = hidden.copy(revealed = true)
        assertEquals(
            listOf("tape", "answer"),
            accessibleNotebookElements(listOf(answer, revealed))
                .map { it.id },
        )
    }

    @Test
    fun `summary caps element count and names the omitted tail`() {
        val descriptions = (1..15).map { "element $it" }
        val summary = canvasAccessibilitySummary(
            base = "Notebook page.",
            elementDescriptions = descriptions,
            moreDescription = { "and $it more elements" },
        )
        assertTrue(summary.startsWith("Notebook page. element 1."))
        assertTrue(summary.contains("element 12"))
        assertTrue(!summary.contains("element 13"))
        assertTrue(summary.endsWith("and 3 more elements."))
        // Nothing to add: base unchanged, no trailing tail.
        assertEquals(
            "Notebook page.",
            canvasAccessibilitySummary("Notebook page.", emptyList(), { "x" }),
        )
    }

    @Test
    fun `every palette colour has a spoken name, unknown stays hex`() {
        for (color in PEN_COLORS + HIGHLIGHTER_COLORS + NOTE_COLORS) {
            assertNotNull(color, colorNameRes(color))
            // Case-insensitive: imported bundles may upper-case hex.
            assertNotNull(color, colorNameRes(color.uppercase()))
        }
        assertNull(colorNameRes("#123456"))
        assertNull(colorNameRes("not-a-colour"))
    }
}
