package io.github.frxdwashere.knowly.feature.create

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForgeImportPreviewTest {

    @Test
    fun byteSizeFormatsAcrossUnits() {
        assertEquals("0 B", formatByteSize(0))
        assertEquals("512 B", formatByteSize(512))
        assertEquals("1 KB", formatByteSize(1024))
        assertEquals("12.4 KB", formatByteSize(12_700))
        assertEquals("3 MB", formatByteSize(3L * 1024 * 1024))
        assertEquals("64 MB", formatByteSize(64L * 1024 * 1024))
    }

    @Test
    fun shortTextPreviewIsUnchanged() {
        val text = "{\n  \"title\": \"Cells\"\n}"
        assertEquals(text, truncatedTextPreview(text))
        val picked = ForgePickedContent("cells.json", 24, text)
        assertFalse(picked.previewIsTruncated)
        assertEquals(3, picked.lineCount)
        assertEquals(text.length, picked.charCount)
    }

    @Test
    fun manyLineJsonPreviewIsBoundedByLines() {
        val text = (1..5_000).joinToString("\n") { "\"q$it\": $it," }
        val preview = truncatedTextPreview(text)
        assertTrue(preview.endsWith("\n…"))
        // 8 content lines + the ellipsis line, far under the source.
        assertEquals(9, preview.count { it == '\n' } + 1)
        assertTrue(preview.length < 700)
        val picked = ForgePickedContent("deck.json", 90_000, text)
        assertTrue(picked.previewIsTruncated)
        assertEquals(5_000, picked.lineCount)
    }

    @Test
    fun minifiedSingleLineJsonPreviewIsBoundedByChars() {
        val text = "{\"questions\":[" + "\"x\",".repeat(50_000) + "]}"
        val preview = truncatedTextPreview(text)
        assertTrue(preview.endsWith("\n…"))
        assertTrue(preview.length <= 602)
        assertEquals(1, ForgePickedContent("deck.json", 1, text).lineCount)
    }

    @Test
    fun hugePasteNeedsSummaryButNormalReplyStaysInline() {
        assertFalse(forgeContentNeedsSummary("x".repeat(20_000)))
        assertTrue(forgeContentNeedsSummary("x".repeat(20_001)))
    }
}
