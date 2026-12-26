package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Print markdown leniency, mirroring the reader
 * (`feature/reader` Markdown.kt): tables without outer pipes
 * and with short / colon separators print as tables, `\|`
 * is cell content, short rows pad to the header width, and
 * backslash escapes print their literal character instead
 * of opening emphasis, links or code — while LaTeX commands
 * (`\frac`, `\alpha`) survive untouched. Print used to
 * require a leading `|` plus a `---` separator and printed
 * the backslashes in `\*not italic\*` while still pairing
 * the stars, so the same content read as a table / literal
 * text on screen and as raw pipes / emphasis on paper.
 */
class PrintMarkdownLeniencyTest {

    @Test
    fun lenientTableWithoutOuterPipesPrintsAsTable() {
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Intro"),
                PrintBlock.Table.ofStrings(
                    columns = listOf("Name", "Score"),
                    rows = listOf(
                        listOf("Ana", "9"),
                        listOf("Ben", "7"),
                    ),
                ),
                PrintBlock.Paragraph("After"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Intro\n" +
                    "Name | Score\n" +
                    "--- | ---\n" +
                    "Ana | 9\n" +
                    "Ben|7\n" +
                    "\n" +
                    "After",
            ),
        )
    }

    @Test
    fun separatorWithColonsAndShortDashesPrintsAsTable() {
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("Left", "Center", "Right"),
                    rows = listOf(listOf("1", "2", "3")),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Left | Center | Right\n" +
                    "--|:--:|--:\n" +
                    "1 | 2 | 3",
            ),
        )
        // The separator's column count is not checked against
        // the header, as in the reader.
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("A", "B"),
                    rows = listOf(listOf("x", "y")),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "A | B\n---\nx | y",
            ),
        )
    }

    @Test
    fun strictTableStillPrintsAsTable() {
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("A", "B"),
                    rows = listOf(listOf("1", "2")),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "| A | B |\n|---|---|\n| 1 | 2 |",
            ),
        )
        // One outer pipe only, on either side.
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("A", "B"),
                    rows = listOf(listOf("1", "2")),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "| A | B\n---|---|\n| 1 | 2",
            ),
        )
    }

    @Test
    fun escapedPipeStaysInsideItsCell() {
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("Expr", "Value"),
                    rows = listOf(
                        listOf("a | b", "either"),
                        // A trailing \| is content, not a border.
                        listOf("ends with |", "pipe"),
                    ),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Expr | Value\n" +
                    "--- | ---\n" +
                    """a \| b | either""" + "\n" +
                    """ends with \| | pipe""",
            ),
        )
    }

    @Test
    fun bodyRowsPadAndTruncateToHeaderWidth() {
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("A", "B", "C"),
                    rows = listOf(
                        listOf("1", "", ""),
                        listOf("1", "2", "3"),
                        listOf("1", "2", "3"),
                    ),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "A | B | C\n" +
                    "---|---|---\n" +
                    "1 |\n" +
                    "1 | 2 | 3\n" +
                    "1 | 2 | 3 | 4 | 5",
            ),
        )
    }

    @Test
    fun tableRowsStopAtBlankOrPipelessLine() {
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("A", "B"),
                    rows = listOf(listOf("1", "2")),
                ),
                PrintBlock.Paragraph("trailing text"),
                PrintBlock.Table.ofStrings(
                    columns = listOf("C", "D"),
                    rows = listOf(listOf("3", "4")),
                ),
                PrintBlock.Paragraph("done"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "A | B\n---|---\n1 | 2\n" +
                    "trailing text\n\n" +
                    "C | D\n---|---\n3 | 4\n\n" +
                    "done",
            ),
        )
    }

    @Test
    fun paragraphOverDividerIsNotATable() {
        // No pipe in the first line: paragraph + divider,
        // never a one-column table, with or without a blank
        // line before the divider.
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Just a paragraph"),
                PrintBlock.Divider,
                PrintBlock.Paragraph("Next"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Just a paragraph\n\n---\n\nNext",
            ),
        )
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Just a paragraph"),
                PrintBlock.Divider,
                PrintBlock.Paragraph("Next"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Just a paragraph\n---\nNext",
            ),
        )
        // A separator-looking line with no dash is no table
        // either, even under a piped header line.
        assertEquals(
            listOf(
                PrintBlock.Paragraph("A | B |:| x | y"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "A | B\n|:|\nx | y",
            ),
        )
    }

    @Test
    fun tableHeaderWinsOverListButNotQuote() {
        // Reader block order: quote, then table, then list.
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("- a", "b"),
                    rows = listOf(listOf("1", "2")),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "- a | b\n---|---\n1 | 2",
            ),
        )
        assertEquals(
            listOf(
                PrintBlock.Callout(null, "a | b", "info"),
                PrintBlock.Paragraph("---|---"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "> a | b\n---|---",
            ),
        )
    }

    @Test
    fun tableCellsStripMarkdownAndEscapes() {
        assertEquals(
            listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("A", "B"),
                    rows = listOf(listOf("*x*", "link")),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "**A** | B\n" +
                    "---|---\n" +
                    """\*x\* | [link](https://example.com)""",
            ),
        )
    }

    @Test
    fun escapedEmphasisAndCodeMarkersPrintLiterally() {
        assertEquals(
            "*not italic*",
            PrintDocumentBuilders.stripMarkdown(
                """\*not italic\*""",
            ),
        )
        assertEquals(
            "**not bold** and _not italic_",
            PrintDocumentBuilders.stripMarkdown(
                """\*\*not bold\*\* and \_not italic\_""",
            ),
        )
        assertEquals(
            "`not code` and code",
            PrintDocumentBuilders.stripMarkdown(
                """\`not code\` and `code`""",
            ),
        )
        // Escaped markers inside real markup stay literal
        // while the markup itself still strips.
        assertEquals(
            "a * b and c_d",
            PrintDocumentBuilders.stripMarkdown(
                """**a \* b** and **c\_d**""",
            ),
        )
        assertEquals(
            "real italic and *literal*",
            PrintDocumentBuilders.stripMarkdown(
                """*real italic* and \*literal\*""",
            ),
        )
    }

    @Test
    fun escapedLinkAndImageOpenersPrintLiterally() {
        assertEquals(
            "[not a link](https://example.com)",
            PrintDocumentBuilders.stripMarkdown(
                """\[not a link](https://example.com)""",
            ),
        )
        assertEquals(
            "a ] b",
            PrintDocumentBuilders.stripMarkdown(
                """[a \] b](https://example.com)""",
            ),
        )
        // \! is a literal bang; the bracketed part is then a
        // plain link, and no figure is extracted for print.
        assertEquals(
            "!alt",
            PrintDocumentBuilders.stripMarkdown(
                """\![alt](img.png)""",
            ),
        )
        assertTrue(
            PrintDocumentBuilders.markdownImages(
                """\![alt](img.png)""",
            ).isEmpty(),
        )
        assertEquals(
            listOf(PrintBlock.Paragraph("!alt")),
            PrintDocumentBuilders.markdownToBlocks(
                """\![alt](img.png)""",
            ),
        )
        // An escaped backslash before a real image leaves
        // the image a figure.
        assertEquals(
            1,
            PrintDocumentBuilders.markdownImages(
                """\\![alt](img.png)""",
            ).size,
        )
    }

    @Test
    fun escapedBackslashAndPunctuationPrintLiterally() {
        assertEquals(
            """a \ b""",
            PrintDocumentBuilders.stripMarkdown("""a \\ b"""),
        )
        assertEquals(
            "# Not a heading",
            PrintDocumentBuilders.stripMarkdown(
                """\# Not a heading""",
            ),
        )
        assertEquals(
            listOf(PrintBlock.Paragraph("# Not a heading")),
            PrintDocumentBuilders.markdownToBlocks(
                """\# Not a heading""",
            ),
        )
        assertEquals(
            "- not a bullet, > not a quote, a | b, {x}, (y), " +
                "1. first, wow! a+b",
            PrintDocumentBuilders.stripMarkdown(
                """\- not a bullet, \> not a quote, a \| b, """ +
                    """\{x\}, \(y\), 1\. first, wow\! a\+b""",
            ),
        )
    }

    @Test
    fun latexCommandsSurviveEscapes() {
        assertEquals(
            """$\frac{1}{2}$ and $\alpha$ and $\sqrt{9}$""",
            PrintDocumentBuilders.stripMarkdown(
                """$\frac{1}{2}$ and $\alpha$ and $\sqrt{9}$""",
            ),
        )
        // Escapes inside math are LaTeX source, not markdown
        // escapes; outside math the same sequences unescape.
        assertEquals(
            """$\{1, 2\}$""",
            PrintDocumentBuilders.stripMarkdown(
                """$\{1, 2\}$""",
            ),
        )
        assertEquals(
            "{1, 2}",
            PrintDocumentBuilders.stripMarkdown("""\{1, 2\}"""),
        )
        // Escaped dollars are literal dollars, not math
        // delimiters, and the command between them survives.
        assertEquals(
            """$\frac{1}{2}$ costs $5""",
            PrintDocumentBuilders.stripMarkdown(
                """\$\frac{1}{2}\$ costs \$5""",
            ),
        )
        // Markup characters inside math are LaTeX, not
        // emphasis; display math keeps its delimiters too.
        assertEquals(
            "\$a * b * c\$ and \$\$\\frac{1}{2}\$\$",
            PrintDocumentBuilders.stripMarkdown(
                "\$a * b * c\$ and \$\$\\frac{1}{2}\$\$",
            ),
        )
        // Currency dollars do not open math and swallow the
        // escape between them.
        assertEquals(
            "Costs $5, *sale* today, was $10",
            PrintDocumentBuilders.stripMarkdown(
                """Costs $5, \*sale\* today, was $10""",
            ),
        )
    }

    @Test
    fun escapesInsideCodeSpansAreNotProcessed() {
        assertEquals(
            """\*x\* and \alpha""",
            PrintDocumentBuilders.stripMarkdown(
                """`\*x\*` and `\alpha`""",
            ),
        )
        // The code span still strips its backticks.
        assertEquals(
            "run code now",
            PrintDocumentBuilders.stripMarkdown(
                "run `code` now",
            ),
        )
        // Markup inside a code span is literal code, not
        // emphasis or a link.
        assertEquals(
            "**not bold** [x](https://example.com)",
            PrintDocumentBuilders.stripMarkdown(
                "`**not bold** [x](https://example.com)`",
            ),
        )
    }

    @Test
    fun malformedEscapesStayLiteral() {
        // Trailing backslash, backslash before a letter or a
        // space: none of these is an escape.
        assertEquals(
            """abc\""",
            PrintDocumentBuilders.stripMarkdown("""abc\"""),
        )
        assertEquals(
            """a\nb and C:\path""",
            PrintDocumentBuilders.stripMarkdown(
                """a\nb and C:\path""",
            ),
        )
        assertEquals(
            """a\ b""",
            PrintDocumentBuilders.stripMarkdown("""a\ b"""),
        )
        assertEquals(
            "[unclosed and *unclosed",
            PrintDocumentBuilders.stripMarkdown(
                """\[unclosed and \*unclosed""",
            ),
        )
    }
}
