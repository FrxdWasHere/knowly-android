package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Balanced-paren markdown link/image parsing in print,
 * mirroring the reader vectors (`MarkdownLatexTest`): sources
 * containing parentheses must not truncate at the first `)`
 * and leave a stray `)` in the printed text, angle-bracket
 * destinations and quoted titles parse, nested bracket labels
 * survive, escaped parens unescape, and inputs only the old
 * regexes understood keep parsing through the legacy fallback.
 */
class PrintMarkdownLinkImageTest {

    @Test
    fun balancedParenthesesInImageAndLinkDestinations() {
        val image = PrintDocumentBuilders.markdownImages(
            "![diagram](https://example.com/img_(1).png)",
        ).single()
        assertEquals("https://example.com/img_(1).png", image.source)
        assertEquals("diagram", image.alt)

        assertEquals(
            "Look at now",
            PrintDocumentBuilders.promptText(
                "Look at ![diagram](https://example.com/img_(1).png) now",
            ).plainText,
        )
        assertEquals(
            "Nucleus",
            PrintDocumentBuilders.textWithoutImages(
                "Nucleus ![diagram](https://example.com/img_(1).png)",
            ).plainText,
        )
        assertEquals(
            listOf(
                PrintBlock.Paragraph("See"),
                PrintBlock.Image(
                    "https://example.com/img_(1).png",
                    "diagram",
                ),
                PrintBlock.Paragraph("today"),
            ),
            PrintDocumentBuilders.splitMarkdownImages(
                "See ![diagram](https://example.com/img_(1).png) today",
            ),
        )
        assertEquals(
            "See Mercury today",
            PrintDocumentBuilders.stripMarkdown(
                "See [Mercury](https://en.wikipedia.org/wiki/Mercury_(planet)) today",
            ),
        )
        assertEquals(
            "diagram",
            PrintDocumentBuilders.stripMarkdown(
                "![diagram](https://example.com/img_(1).png)",
            ),
        )
    }

    @Test
    fun angleBracketDestinations() {
        val spaced = PrintDocumentBuilders.markdownImages(
            "![diagram](<https://example.com/a b_(1).png>)",
        ).single()
        assertEquals("https://example.com/a b_(1).png", spaced.source)
        assertEquals("diagram", spaced.alt)

        val titled = PrintDocumentBuilders.markdownImages(
            "![diagram](<leaf.png> \"Leaf (green)\")",
        ).single()
        assertEquals("leaf.png", titled.source)

        assertEquals(
            "See docs today",
            PrintDocumentBuilders.stripMarkdown(
                "See [docs](<https://example.com/a b>) today",
            ),
        )
        assertEquals(
            "Look at now",
            PrintDocumentBuilders.promptText(
                "Look at ![diagram](<leaf (1).png>) now",
            ).plainText,
        )
    }

    @Test
    fun quotedTitles() {
        val doubleQuoted = PrintDocumentBuilders.markdownImages(
            "![diagram](https://example.com/a_(b).png \"Guide (v2)\")",
        ).single()
        assertEquals("https://example.com/a_(b).png", doubleQuoted.source)

        val singleQuoted = PrintDocumentBuilders.markdownImages(
            "![diagram](leaf.png 'Leaf (green)')",
        ).single()
        assertEquals("leaf.png", singleQuoted.source)
        assertEquals(
            "",
            PrintDocumentBuilders.textWithoutImages(
                "![diagram](leaf.png 'Leaf (green)')",
            ).plainText,
        )

        assertEquals(
            "docs",
            PrintDocumentBuilders.stripMarkdown(
                "[docs](https://example.com/a_(b) \"Guide (v2)\")",
            ),
        )
    }

    @Test
    fun nestedBracketAltAndLabel() {
        val image = PrintDocumentBuilders.markdownImages(
            "![see [1]](https://example.com/img.png)",
        ).single()
        assertEquals("https://example.com/img.png", image.source)
        assertEquals("see [1]", image.alt)

        // Image-only prompt keeps the nested-bracket alt as its line.
        assertEquals(
            "see [1]",
            PrintDocumentBuilders.promptText(
                "![see [1]](https://example.com/img.png)",
            ).plainText,
        )
        assertEquals(
            "see [1]",
            PrintDocumentBuilders.stripMarkdown(
                "[see [1]](https://example.com)",
            ),
        )
        assertEquals(
            "see docs",
            PrintDocumentBuilders.stripMarkdown(
                "[see [docs](https://example.com)](https://outer.example)",
            ),
        )
        assertEquals(
            "alt",
            PrintDocumentBuilders.stripMarkdown(
                "[![alt](img.png)](https://example.com)",
            ),
        )
    }

    @Test
    fun escapedParentheses() {
        val image = PrintDocumentBuilders.markdownImages(
            """![diagram](https://example.com/a_\(b\).png)""",
        ).single()
        assertEquals("https://example.com/a_(b).png", image.source)

        assertEquals(
            "docs",
            PrintDocumentBuilders.stripMarkdown(
                """[docs](https://example.com/a_\(b\))""",
            ),
        )

        // An escaped backslash does not escape the paren after
        // it: the destination ends there and the rest is text.
        val backslash = PrintDocumentBuilders.markdownImages(
            """![a](img\\).png)""",
        ).single()
        assertEquals("img\\", backslash.source)
        assertEquals(
            ".png)",
            PrintDocumentBuilders.textWithoutImages("""![a](img\\).png)""").plainText,
        )
    }

    @Test
    fun legacyFallbackPreservesImageExtraction() {
        // Unbalanced open paren: the old regex took everything
        // up to the first `)` as the source.
        val unbalanced = PrintDocumentBuilders.markdownImages(
            "![diagram](img_(1.png)",
        ).single()
        assertEquals("img_(1.png", unbalanced.source)
        assertEquals(
            "",
            PrintDocumentBuilders.textWithoutImages("![diagram](img_(1.png)").plainText,
        )

        val unbalancedTitled = PrintDocumentBuilders.markdownImages(
            "![diagram](img_(1 \"title\")",
        ).single()
        assertEquals("img_(1", unbalancedTitled.source)

        // Alt with an unbalanced `[` extracted under the old regex.
        val bracketAlt = PrintDocumentBuilders.markdownImages(
            "![a [b](leaf.png)",
        ).single()
        assertEquals("leaf.png", bracketAlt.source)
        assertEquals("a [b", bracketAlt.alt)

        // Empty angle brackets were a literal source before.
        val emptyAngle = PrintDocumentBuilders.markdownImages(
            "![diagram](<>)",
        ).single()
        assertEquals("<>", emptyAngle.source)
    }

    @Test
    fun legacyFallbackPreservesStripOnlyForms() {
        // Empty destinations stripped to their label before,
        // even though they never extracted as figures.
        assertEquals(
            "alt and label",
            PrintDocumentBuilders.stripMarkdown("![alt]() and [label]()"),
        )
        assertEquals(
            "alt",
            PrintDocumentBuilders.stripMarkdown("![alt]( )"),
        )

        // A space-containing destination was not an image under
        // the strict pattern, but stripping still reduced it to
        // its alt; both readings are preserved.
        assertTrue(
            PrintDocumentBuilders.markdownImages(
                "![alt](leaf.png extra)",
            ).isEmpty(),
        )
        assertEquals(
            "alt",
            PrintDocumentBuilders.textWithoutImages("![alt](leaf.png extra)").plainText,
        )
        assertEquals(
            "alt and label",
            PrintDocumentBuilders.stripMarkdown(
                "![alt](leaf.png extra) and [label](https://example.com extra)",
            ),
        )
    }

    @Test
    fun plainAndDataUriImagesStillParse() {
        val plain = PrintDocumentBuilders.markdownImages(
            "Look: ![Stem](stem.png)",
        ).single()
        assertEquals("stem.png", plain.source)
        assertEquals("Stem", plain.alt)

        val titled = PrintDocumentBuilders.markdownImages(
            "![Root](root.png \"Root title\")",
        ).single()
        assertEquals("root.png", titled.source)
        assertEquals("Root", titled.alt)

        val emptyAlt = PrintDocumentBuilders.markdownImages(
            "![](leaf.png)",
        ).single()
        assertEquals("leaf.png", emptyAlt.source)
        assertNull(emptyAlt.alt)
        assertEquals(
            "",
            PrintDocumentBuilders.textWithoutImages("![](leaf.png)").plainText,
        )

        val dataPng = PrintDocumentBuilders.markdownImages(
            "![pixel](data:image/png;base64,iVBORw0KGgo=)",
        ).single()
        assertEquals("data:image/png;base64,iVBORw0KGgo=", dataPng.source)

        val dataSvg = PrintDocumentBuilders.markdownImages(
            "![icon](data:image/svg+xml;utf8,<svg><text>a+b</text></svg>)",
        ).single()
        assertEquals(
            "data:image/svg+xml;utf8,<svg><text>a+b</text></svg>",
            dataSvg.source,
        )
        assertEquals(
            "Icon: done",
            PrintDocumentBuilders.promptText(
                "Icon: ![icon](data:image/svg+xml;utf8,<svg></svg>) done",
            ).plainText,
        )
    }

    @Test
    fun multipleImagesKeepOrderAndSplit() {
        val text = "Before ![Leaf](leaf_(1).png) middle " +
            "![Root](root.png \"Root title\") after."
        assertEquals(
            listOf("leaf_(1).png", "root.png"),
            PrintDocumentBuilders.markdownImages(text).map { it.source },
        )
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Before"),
                PrintBlock.Image("leaf_(1).png", "Leaf"),
                PrintBlock.Paragraph("middle"),
                PrintBlock.Image("root.png", "Root"),
                PrintBlock.Paragraph("after."),
            ),
            PrintDocumentBuilders.splitMarkdownImages(text),
        )
        assertEquals(
            "Before middle after.",
            PrintDocumentBuilders.promptText(text).plainText,
        )
    }

    @Test
    fun imageOnlyPromptKeepsAltText() {
        assertEquals(
            "diagram",
            PrintDocumentBuilders.promptText(
                "![diagram](https://example.com/img_(1).png)",
            ).plainText,
        )
        assertEquals(
            "",
            PrintDocumentBuilders.textWithoutImages(
                "![diagram](https://example.com/img_(1).png)",
            ).plainText,
        )
    }

    @Test
    fun malformedMarkupStaysLiteral() {
        assertTrue(
            PrintDocumentBuilders.markdownImages(
                "![broken](https://example.com/a_(b",
            ).isEmpty(),
        )
        assertEquals(
            "[broken](https://example.com/a_(b",
            PrintDocumentBuilders.stripMarkdown(
                "[broken](https://example.com/a_(b",
            ),
        )
        assertEquals(
            "Look ![broken](leaf_(1.png",
            PrintDocumentBuilders.promptText("Look ![broken](leaf_(1.png").plainText,
        )

        // Unclosed title: not an image, but stripping still
        // reduces it to its alt as the lenient pattern did.
        assertTrue(
            PrintDocumentBuilders.markdownImages(
                "![alt](leaf.png \"unclosed)",
            ).isEmpty(),
        )
        assertEquals(
            "alt",
            PrintDocumentBuilders.stripMarkdown(
                "![alt](leaf.png \"unclosed)",
            ),
        )

        // Empty link label stayed literal before and still does.
        assertEquals(
            "[](https://example.com)",
            PrintDocumentBuilders.stripMarkdown("[](https://example.com)"),
        )
    }
}
