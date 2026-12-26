package io.github.frxdwashere.knowly.feature.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownLatexTest {

    @Test
    fun headingsParagraphsAndEmphasis() {
        val nodes = parseMarkdown("# Title\n\nSome **bold** and *italic* text.")
        assertEquals(2, nodes.size)
        val heading = nodes[0] as MdNode.Heading
        assertEquals(1, heading.level)
        assertEquals("Title", heading.inlines.plainText())
        val paragraph = nodes[1] as MdNode.Paragraph
        assertEquals("Some bold and italic text.", paragraph.inlines.plainText())
        assertTrue(paragraph.inlines.any { it is MdInline.Strong })
        assertTrue(paragraph.inlines.any { it is MdInline.Emphasis })
    }

    @Test
    fun listsOrderedAndNested() {
        val nodes = parseMarkdown("- one\n- two\n  - nested\n\n1. first\n2. second")
        val bullet = nodes[0] as MdNode.ListBlock
        assertEquals(false, bullet.ordered)
        assertEquals(3, bullet.items.size)
        assertEquals(1, bullet.items[2].level)
        val ordered = nodes[1] as MdNode.ListBlock
        assertTrue(ordered.ordered)
        assertEquals(1, ordered.start)
        assertEquals("second", ordered.items[1].inlines.plainText())
    }

    @Test
    fun tableAndCodeAndQuote() {
        val markdown = """
            | Name | Value |
            | --- | --- |
            | a | 1 |
            | b | 2 |

            ```kotlin
            val x = 1
            ```

            > quoted **line**
        """.trimIndent()
        val nodes = parseMarkdown(markdown)
        val table = nodes[0] as MdNode.Table
        assertEquals(2, table.headers.size)
        assertEquals("Value", table.headers[1].plainText())
        assertEquals("2", table.rows[1][1].plainText())
        val code = nodes[1] as MdNode.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1", code.code)
        assertTrue(nodes[2] is MdNode.Quote)
    }

    @Test
    fun tableColumnWidthsAreSharedAndClamped() {
        // One width per column (header + body), driven by the
        // longest cell in that column only, clamped 120..260dp so
        // rows line up instead of sizing cells to their content.
        val table = parseMarkdown(
            """
            | Name | A very long header cell that keeps going |
            | --- | --- |
            | a | 1 |
            | Alexander the Great of Macedon | 2 |
            """.trimIndent(),
        )[0] as MdNode.Table
        val widths = markdownTableColumnWidthsDp(table)
        assertEquals(2, widths.size)
        // 30-char body cell: 30 * 8 + 24 = 264, capped at 260.
        assertEquals(260, widths[0])
        // 40-char header: also capped, not wider than the body cap.
        assertEquals(260, widths[1])
        val short = parseMarkdown(
            "| Name | Value |\n| --- | --- |\n| a | 1 |",
        )[0] as MdNode.Table
        assertEquals(listOf(120, 120), markdownTableColumnWidthsDp(short))
    }

    @Test
    fun inlineMathAndCurrency() {
        val math = parseInlines("Energy is ${'$'}E = mc^2${'$'} here")
        assertTrue(math.any { it is MdInline.Math && it.latex == "E = mc^2" })
        // Currency must not be swallowed as math.
        val money = parseInlines("It costs $5 and $10 total")
        assertTrue(money.none { it is MdInline.Math })
        assertEquals("It costs $5 and $10 total", money.plainText())
    }

    @Test
    fun displayMathBlock() {
        val nodes = parseMarkdown("Before\n\n\$\$\\frac{a}{b}\$\$\n\nAfter")
        assertTrue(nodes.any { it is MdNode.MathBlock && it.latex == "\\frac{a}{b}" })
    }

    @Test
    fun highlightsAreExactSubstrings() {
        val nodes = parseMarkdown(
            "The mitochondria is the powerhouse.",
            highlights = listOf("mitochondria", "not present"),
        )
        val paragraph = nodes.single() as MdNode.Paragraph
        val highlight = paragraph.inlines
            .filterIsInstance<MdInline.Highlight>().single()
        assertEquals("mitochondria", highlight.children.plainText())
        assertEquals(
            "The mitochondria is the powerhouse.",
            paragraph.inlines.plainText(),
        )
    }

    @Test
    fun highlightInsideFormattingSurvives() {
        val inlines = parseInlines(
            markHighlights("A **very important** point", listOf("very important")),
        )
        assertEquals("A very important point", inlines.plainText())
        assertTrue(inlines.any { it is MdInline.Strong })
    }

    @Test
    fun linksCodeAndSnakeCase() {
        val inlines = parseInlines(
            "See [docs](https://example.com) and `code_here` and snake_case_name",
        )
        val link = inlines.filterIsInstance<MdInline.Link>().single()
        assertEquals("https://example.com", link.url)
        assertEquals("docs", link.label.plainText())
        assertTrue(inlines.any { it is MdInline.Code && it.text == "code_here" })
        assertTrue(inlines.plainText().contains("snake_case_name"))
    }

    @Test
    fun linkUrlsWithParenthesesAreNotTruncated() {
        // Wikipedia-style URLs contain balanced parentheses; the
        // destination must not end at the first ')' and leave a
        // stray ')' in the rendered text.
        val inlines = parseInlines(
            "See [Mercury](https://en.wikipedia.org/wiki/Mercury_(planet)) today",
        )
        val link = inlines.filterIsInstance<MdInline.Link>().single()
        assertEquals(
            "https://en.wikipedia.org/wiki/Mercury_(planet)",
            link.url,
        )
        assertEquals("See Mercury today", inlines.plainText())

        val image = parseInlines(
            "![diagram](https://example.com/img_(1).png)",
        ).filterIsInstance<MdInline.Image>().single()
        assertEquals("https://example.com/img_(1).png", image.url)
        assertEquals("diagram", image.alt)
    }

    @Test
    fun linkTitlesAngleBracketsAndNestedLabelBrackets() {
        val titled = parseInlines(
            "[docs](https://example.com/a_(b) \"Guide (v2)\")",
        ).filterIsInstance<MdInline.Link>().single()
        assertEquals("https://example.com/a_(b)", titled.url)

        val angled = parseInlines(
            "[docs](<https://example.com/a b>)",
        ).filterIsInstance<MdInline.Link>().single()
        assertEquals("https://example.com/a b", angled.url)

        val nested = parseInlines(
            "[see [1]](https://example.com)",
        ).filterIsInstance<MdInline.Link>().single()
        assertEquals("see [1]", nested.label.plainText())
        assertEquals("https://example.com", nested.url)

        val escaped = parseInlines(
            "[docs](https://example.com/a_\\(b\\))",
        ).filterIsInstance<MdInline.Link>().single()
        assertEquals("https://example.com/a_(b)", escaped.url)
    }

    @Test
    fun unbalancedLinkDestinationStaysLiteral() {
        val inlines = parseInlines("[broken](https://example.com/a_(b")
        assertTrue(inlines.none { it is MdInline.Link })
        assertEquals(
            "[broken](https://example.com/a_(b",
            inlines.plainText(),
        )
    }

    @Test
    fun malformedMarkupStaysLiteral() {
        val inlines = parseInlines("**unclosed and [broken]( and \$unclosed")
        assertTrue(inlines.plainText().contains("unclosed"))
    }

    // ------------------------------------------------------------ LaTeX

    @Test
    fun latexFractionRootAndScripts() {
        assertEquals(
            "x = (-b ± √(b²-4ac))/(2a)",
            latexPlainText("x = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}")
                .replace("b2", "b²"),
        )
        val spans = latexSpans("H_2O and x^{10}")
        assertTrue(
            spans.any {
                it.text == "2" && it.kind == LatexSpanKind.SUBSCRIPT
            },
        )
        assertTrue(
            spans.any {
                it.text == "10" && it.kind == LatexSpanKind.SUPERSCRIPT
            },
        )
    }

    @Test
    fun latexSymbolsAndText() {
        assertEquals("α + β ≤ π", latexPlainText("\\alpha + \\beta \\leq \\pi"))
        assertEquals(
            "speed = distance/time",
            latexPlainText("\\text{speed} = \\text{distance/time}"),
        )
        assertEquals("90°", latexPlainText("90^\\circ"))
        assertEquals("2 × 3 ÷ 4", latexPlainText("2 \\times 3 \\div 4"))
    }

    @Test
    fun latexUnknownCommandStaysVisible() {
        val text = latexPlainText("\\frobnicate{x}")
        assertTrue(text.contains("\\frobnicate"))
        assertTrue(text.contains("x"))
    }

    @Test
    fun offMainParseThreshold() {
        // Small blocks stay synchronous (first-frame render, no flash).
        assertFalse(shouldParseMarkdownOffMain("Short **block**.", emptyList()))
        assertFalse(
            shouldParseMarkdownOffMain(
                "x".repeat(MARKDOWN_OFF_MAIN_CHARS), emptyList(),
            ),
        )
        assertTrue(
            shouldParseMarkdownOffMain(
                "x".repeat(MARKDOWN_OFF_MAIN_CHARS + 1), emptyList(),
            ),
        )
        // Each distinct highlight is another full scan of the source,
        // so a highlighted mid-size block crosses sooner; empty and
        // duplicate highlights add no scan and must not count.
        val mid = "x".repeat(MARKDOWN_OFF_MAIN_CHARS * 3 / 8)
        assertFalse(shouldParseMarkdownOffMain(mid, listOf("", "")))
        assertFalse(shouldParseMarkdownOffMain(mid, listOf("x", "x")))
        assertTrue(shouldParseMarkdownOffMain(mid, listOf("x", "y")))
    }

    @Test
    fun markdownCacheCostScalesWithSourceAndHighlights() {
        val base = markdownCacheCostBytes("x".repeat(100), emptyList())
        assertTrue(markdownCacheCostBytes("x".repeat(200), emptyList()) > base)
        assertTrue(
            markdownCacheCostBytes("x".repeat(100), listOf("highlight")) > base,
        )
        assertEquals(base, markdownCacheCostBytes("x".repeat(100), emptyList()))
    }

    @Test
    fun latexNestedFractions() {
        assertEquals(
            "((1)/(2))/((3)/(4))",
            latexPlainText("\\frac{\\frac{1}{2}}{\\frac{3}{4}}"),
        )
    }
}
