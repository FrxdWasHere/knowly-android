package io.github.frxdwashere.knowly.feature.print.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The preview sheet is a canvas; its TalkBack description must
 * carry the placed text, not just "page 1 of 4".
 */
class PrintPreviewDescriptionTest {

    @Test
    fun `description carries placed text in order`() {
        assertEquals(
            "Print preview, page 1 of 2. Biology. Cell structure",
            printPreviewDescription(
                "Print preview, page 1 of 2.",
                listOf("Biology", "  ", "Cell structure"),
            ),
        )
    }

    @Test
    fun `adjacent duplicates collapse, empty sheet keeps base`() {
        assertEquals(
            "Page 1. Knowly",
            printPreviewDescription(
                "Page 1.", listOf("Knowly", "Knowly"),
            ),
        )
        assertEquals(
            "Page 1.",
            printPreviewDescription("Page 1.", listOf("", " ")),
        )
    }

    @Test
    fun `dense sheet truncates with ellipsis`() {
        val description = printPreviewDescription(
            "Page 1.",
            listOf("x".repeat(900)),
            maxChars = 100,
        )
        assertTrue(description.endsWith("…"))
        assertTrue(description.length <= "Page 1. ".length + 101)
    }
}
