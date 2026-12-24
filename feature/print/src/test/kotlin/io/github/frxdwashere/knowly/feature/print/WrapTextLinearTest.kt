package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.layout.ApproxTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.PrintTextMeasurer
import io.github.frxdwashere.knowly.feature.print.layout.wrapText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The linear [wrapText] path for [ApproxTextMeasurer] must produce
 * exactly the lines the previous re-measure-every-candidate
 * algorithm produced — pagination, page counts and every print
 * golden depend on it. The reference below is that algorithm,
 * verbatim in behaviour; it is only fed bounds where a single
 * glyph fits, because outside them the old hard-split loop never
 * terminated (see [singleGlyphWiderThanBoundTerminates]).
 */
class WrapTextLinearTest {

    private fun referenceWrap(
        text: String,
        maxWidthPt: Double,
        fontSizePt: Double,
        bold: Boolean,
        serif: Boolean,
    ): List<String> {
        if (text.isBlank()) return listOf("")
        val lines = mutableListOf<String>()
        for (paragraph in text.split("\n")) {
            if (paragraph.isBlank()) {
                lines += ""
                continue
            }
            var current = ""
            for (word in paragraph.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                when {
                    ApproxTextMeasurer.widthPt(candidate, fontSizePt, bold, serif) <=
                        maxWidthPt -> current = candidate
                    current.isNotEmpty() -> {
                        lines += current
                        current = referenceSplit(
                            word, maxWidthPt, fontSizePt, bold, serif, lines,
                        )
                    }
                    else -> current = referenceSplit(
                        word, maxWidthPt, fontSizePt, bold, serif, lines,
                    )
                }
            }
            if (current.isNotEmpty() || lines.isEmpty()) lines += current
        }
        return lines
    }

    private fun referenceSplit(
        word: String,
        maxWidthPt: Double,
        fontSizePt: Double,
        bold: Boolean,
        serif: Boolean,
        lines: MutableList<String>,
    ): String {
        if (ApproxTextMeasurer.widthPt(word, fontSizePt, bold, serif) <= maxWidthPt) {
            return word
        }
        var rest = word
        while (rest.isNotEmpty() &&
            ApproxTextMeasurer.widthPt(rest, fontSizePt, bold, serif) > maxWidthPt
        ) {
            var cut = rest.length - 1
            while (cut > 1 &&
                ApproxTextMeasurer.widthPt(rest.substring(0, cut), fontSizePt, bold, serif) >
                maxWidthPt
            ) {
                cut--
            }
            lines += rest.substring(0, cut)
            rest = rest.substring(cut)
        }
        return rest
    }

    private val corpus = listOf(
        "Photosynthesis converts light energy into chemical energy stored in glucose.",
        "supercalifragilisticexpialidocious antidisestablishmentarianism",
        "  leading   and\ttrailing\t whitespace  ",
        "tabs\tbetween\twords and\u000Bvertical\u000Cform\rreturn",
        "First paragraph here.\n\nThird after a blank line.\n",
        "\nstarts blank\nends blank\n",
        "MW mw Iljtf.,:;!'|()[] 0123456789 — dash – arrow → done",
        "Ünïcödé wörds with émojis 🎉 and CJK 漢字漢字漢字 mixed in",
        "non\u00A0breaking\u00A0space stays one word",
        "a",
        "i i i i i i i i i i i i i i i i i i i i i",
        "word ".repeat(200).trim(),
        "x".repeat(500),
        "short " + "y".repeat(120) + " tail words follow here",
        "Question 12: What is 3/4 + 1/2? (Show your working.) [5 marks]",
    )

    @Test
    fun linearWrapMatchesReferenceExactly() {
        val widths = listOf(24.0, 40.0, 60.0, 96.5, 180.0, 320.0, 1000.0)
        val sizes = listOf(8.0, 11.0, 13.5, 20.0)
        for (text in corpus) {
            for (width in widths) {
                for (size in sizes) {
                    // A single glyph must fit for the reference to
                    // terminate: widest em is 0.86, bold factor 1.04.
                    if (width < 0.86 * size * 1.04) continue
                    for (bold in listOf(false, true)) {
                        for (serif in listOf(false, true)) {
                            assertEquals(
                                "text=${text.take(40)} width=$width size=$size " +
                                    "bold=$bold serif=$serif",
                                referenceWrap(text, width, size, bold, serif),
                                wrapText(text, width, size, bold, serif),
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun singleGlyphWiderThanBoundTerminates() {
        // The old hard-split looped forever here: the final
        // one-character remainder still exceeded the bound, its cut
        // computed to 0, and the remainder never shrank. A narrow
        // table cell can produce exactly this bound.
        assertEquals(
            listOf("m", "m"),
            wrapText("mm", maxWidthPt = 5.0, fontSizePt = 11.0, bold = false, serif = false),
        )
        assertEquals(
            listOf("a", "b", "c"),
            wrapText("abc", maxWidthPt = 1.0, fontSizePt = 11.0, bold = false, serif = false),
        )
        // A following word still wraps against the remainder line.
        assertEquals(
            listOf("m", "m", "i"),
            wrapText("mm i", maxWidthPt = 9.5, fontSizePt = 11.0, bold = false, serif = false),
        )
    }

    @Test
    fun customMeasurerKeepsMeasuredAlgorithm() {
        var calls = 0
        val counting = object : PrintTextMeasurer {
            override fun widthPt(
                text: String,
                fontSizePt: Double,
                bold: Boolean,
                serif: Boolean,
            ): Double {
                calls++
                return text.length * fontSizePt
            }
        }
        val lines = wrapText(
            "one two three four",
            maxWidthPt = 77.0, fontSizePt = 11.0, bold = false, serif = false,
            measurer = counting,
        )
        assertEquals(listOf("one two", "three", "four"), lines)
        assertTrue("custom measurer must be consulted", calls > 0)
    }

    @Test
    fun longParagraphWrapsCompletely() {
        val text = "cellular respiration releases energy ".repeat(2_000).trim()
        val lines = wrapText(
            text, maxWidthPt = 180.0, fontSizePt = 11.0, bold = false, serif = false,
        )
        assertEquals(text.split(" ").size, lines.joinToString(" ").split(" ").size)
        for (line in lines) {
            assertTrue(
                ApproxTextMeasurer.widthPt(line, 11.0, false, false) <= 180.0 + 0.001,
            )
        }
    }
}
