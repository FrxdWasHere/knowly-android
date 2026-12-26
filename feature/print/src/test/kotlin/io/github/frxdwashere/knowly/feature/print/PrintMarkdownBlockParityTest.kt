package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Print markdown block parity with the reader
 * (`feature/reader` Markdown.kt `parseBlocks`): fenced code
 * is verbatim, headings need their space, quotes need none,
 * `+` is a list marker with reader nesting/continuation, and
 * rules are any spaced dash/star/underscore run. Print used
 * to have no fence at all — the language printed as text and
 * code lines like `# comment` printed as headings — and
 * classified `#hashtag` as a heading, `>text` and `+ item`
 * as raw paragraphs, and `___` / `- - -` as literal text,
 * so the same lesson read one way on screen and printed
 * another. Inline: strong/strikethrough end at the next
 * double marker, so a single star/tilde inside is content.
 */
class PrintMarkdownBlockParityTest {

    @Test
    fun fencedCodePrintsVerbatim() {
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Before"),
                PrintBlock.Code(
                    code = "val x = 1\n" +
                        "# not heading\n" +
                        "- not bullet\n" +
                        "    indented",
                    language = "kotlin",
                ),
                PrintBlock.Paragraph("After"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Before\n\n" +
                    "```kotlin\n" +
                    "val x = 1\n" +
                    "# not heading\n" +
                    "- not bullet\n" +
                    "    indented\n" +
                    "```\n\n" +
                    "After",
            ),
        )
    }

    @Test
    fun unclosedFenceIsStillCodeAndInterruptsParagraph() {
        // Reader: an unclosed fence consumes to end of input;
        // blank lines inside the body are preserved.
        assertEquals(
            listOf(
                PrintBlock.Code(
                    code = "line one\n\nline two",
                    language = null,
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "```\nline one\n\nline two",
            ),
        )
        assertEquals(
            listOf(
                PrintBlock.Paragraph("Intro"),
                PrintBlock.Code(code = "code", language = null),
                PrintBlock.Paragraph("Outro"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "Intro\n```\ncode\n```\nOutro",
            ),
        )
        assertEquals(
            listOf(PrintBlock.Code(code = "", language = null)),
            PrintDocumentBuilders.markdownToBlocks("```\n```"),
        )
    }

    @Test
    fun headingNeedsItsSpace() {
        assertEquals(
            listOf(
                PrintBlock.Paragraph("#hashtag not heading"),
                PrintBlock.Heading(2, "Title"),
                PrintBlock.Heading(3, "Deep"),
                PrintBlock.Paragraph("####### seven"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "#hashtag not heading\n\n" +
                    "## Title ##\n\n" +
                    "#### Deep\n\n" +
                    "####### seven",
            ),
        )
    }

    @Test
    fun quoteNeedsNoSpaceAndMergesLines() {
        assertEquals(
            listOf(
                PrintBlock.Callout(
                    title = null,
                    text = "first line\nsecond\n\nthird",
                    tone = "info",
                ),
                // Nested quote keeps its structure: a quote
                // around the inner simple quote's callout.
                PrintBlock.Quote(
                    listOf(
                        PrintBlock.Callout(
                            title = null,
                            text = "nested",
                            tone = "info",
                        ),
                    ),
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                ">first line\n> second\n>\n> third\n\n>> nested",
            ),
        )
    }

    @Test
    fun listMarkersNestingAndContinuation() {
        assertEquals(
            listOf(
                PrintBlock.Bullet("one"),
                PrintBlock.Bullet("two"),
                PrintBlock.Bullet("Tabbed"),
                PrintBlock.Bullet("top", level = 0),
                PrintBlock.Bullet("mid", level = 1),
                PrintBlock.Bullet("deep", level = 2),
                PrintBlock.Bullet("deeper", level = 3),
                PrintBlock.Bullet("first wrapped here"),
                PrintBlock.Bullet("second"),
                // One consecutive run is one reader list and
                // its first marker (`+`) is unordered, so the
                // authored numbers drop and these bullet too.
                PrintBlock.Bullet("ordered"),
                PrintBlock.Bullet("sub", level = 1),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "+ one\n+ two\n-\tTabbed\n" +
                    "- top\n  - mid\n    - deep\n      - deeper\n" +
                    "- first\n  wrapped here\n- second\n" +
                    "1. ordered\n  1. sub",
            ),
        )
    }

    @Test
    fun ruleVariantsPrintAsDividers() {
        assertEquals(
            listOf(
                PrintBlock.Divider,
                PrintBlock.Divider,
                PrintBlock.Divider,
                PrintBlock.Divider,
                PrintBlock.Bullet("item"),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "___\n\n- - -\n\n----\n\n* * *\n\n- item",
            ),
        )
    }

    @Test
    fun strongAndStrikethroughKeepSingleMarkersInside() {
        assertEquals(
            "a b c",
            PrintDocumentBuilders.stripMarkdown("**a *b* c**"),
        )
        assertEquals(
            "2 * 3 = 6",
            PrintDocumentBuilders.stripMarkdown("**2 * 3 = 6**"),
        )
        assertEquals(
            "a ~b",
            PrintDocumentBuilders.stripMarkdown("~~a ~b~~"),
        )
        // Adjacent spans still strip separately, and an empty
        // span stays literal, as in the reader.
        assertEquals(
            "a and b",
            PrintDocumentBuilders.stripMarkdown("**a** and **b**"),
        )
        assertEquals(
            "****",
            PrintDocumentBuilders.stripMarkdown("****"),
        )
    }

    @Test
    fun codeSpanTickRunsMatchReader() {
        // Reader (`parseInlines`): a tick run opens and the
        // same run closes, so the single ticks inside a
        // double-tick span are literal code content, not a
        // nested span — the code text is "a `b` c" verbatim.
        assertEquals(
            "a `b` c done",
            PrintDocumentBuilders.stripMarkdown("``a `b` c`` done"),
        )
        assertEquals(
            "`",
            PrintDocumentBuilders.stripMarkdown("`` ` ``"),
        )
        assertEquals(
            "code",
            PrintDocumentBuilders.stripMarkdown("` code `"),
        )
        assertEquals(
            "`open",
            PrintDocumentBuilders.stripMarkdown("`open"),
        )
    }

    @Test
    fun codeBlockPaginatesAndExportsToDocx() {
        val document = PrintDocument(
            title = "Code",
            kind = PrintDocumentKind.MODULE,
            blocks = listOf(
                PrintBlock.Code(
                    code = "if x:\n    print(\"a  b\")",
                    language = "python",
                ),
            ),
        )
        val options = PrintOptions(includeCover = false)
        val texts = PrintPaginator.paginate(document, options)
            .flatMap { page -> page.texts }
        val outer = texts.first { it.text == "if x:" }
        val inner = texts.first { it.text == "print(\"a  b\")" }
        // Indentation is placed, and the language is not
        // printed as a label (the reader does not label it).
        assertTrue(inner.xPt > outer.xPt)
        assertTrue(texts.none { it.text.contains("python") })

        val entries = linkedMapOf<String, String>()
        ZipInputStream(
            ByteArrayInputStream(
                DocxGenerator.generate(document, options),
            ),
        ).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] =
                    zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        val documentXml = entries.getValue("word/document.xml")
        assertTrue(documentXml.contains("Consolas"))
        assertTrue(documentXml.contains("<w:br/>"))
        assertTrue(documentXml.contains("if x:"))
        // Indentation survives as literal leading spaces in a
        // space-preserving run (Word trims w:t edge spaces
        // without xml:space="preserve"); the quotes are
        // XML-escaped by escapeXml, hence &quot; in the raw
        // part. Pin the whole run so the preserve attribute,
        // the 4-space indent and the inner double space are
        // all asserted together.
        assertTrue(
            documentXml.contains(
                "<w:t xml:space=\"preserve\">" +
                    "    print(&quot;a  b&quot;)</w:t>",
            ),
        )
        assertTrue(
            entries.getValue("word/styles.xml")
                .contains("w:styleId=\"Code\""),
        )
    }
}
