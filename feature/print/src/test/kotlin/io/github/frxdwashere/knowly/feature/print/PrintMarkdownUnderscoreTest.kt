package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Underscore emphasis in print, mirroring the reader's
 * word-boundary rule (`feature/reader` Markdown.kt, pinned
 * there by `linksCodeAndSnakeCase`): print's old
 * boundary-free `__…__` / `_…_` patterns paired up intraword
 * underscores, so `snake_case_name` printed as
 * `snakecasename`, LaTeX subscripts lost their underscores,
 * and a prompt with two fill-in blanks (`___ and ___`)
 * printed with both blanks gone. Genuine underscore
 * emphasis/strong at word boundaries must still strip.
 */
class PrintMarkdownUnderscoreTest {

    @Test
    fun intrawordUnderscoresStayLiteral() {
        assertEquals(
            "snake_case_name",
            PrintDocumentBuilders.stripMarkdown("snake_case_name"),
        )
        assertEquals(
            "a_b_c",
            PrintDocumentBuilders.stripMarkdown("a_b_c"),
        )
        assertEquals(
            "file_name_v2.pdf and other_file.txt",
            PrintDocumentBuilders.stripMarkdown(
                "file_name_v2.pdf and other_file.txt",
            ),
        )
        assertEquals(
            "https://example.com/a_b_c",
            PrintDocumentBuilders.stripMarkdown(
                "https://example.com/a_b_c",
            ),
        )
        assertEquals(
            "a__b__c",
            PrintDocumentBuilders.stripMarkdown("a__b__c"),
        )
    }

    @Test
    fun latexSubscriptsAndCodeSpansSurviveStrip() {
        assertEquals(
            "\$x_1 + y_2\$",
            PrintDocumentBuilders.stripMarkdown("\$x_1 + y_2\$"),
        )
        assertEquals(
            "H_2O and CO_2",
            PrintDocumentBuilders.stripMarkdown("H_2O and CO_2"),
        )
        assertEquals(
            "a_b and c_d",
            PrintDocumentBuilders.stripMarkdown("`a_b` and `c_d`"),
        )
    }

    @Test
    fun fillInBlanksSurviveStrip() {
        assertEquals(
            "Fill ___ then ___ done",
            PrintDocumentBuilders.stripMarkdown(
                "Fill ___ then ___ done",
            ),
        )
        assertEquals(
            "Fill ____ and ____ done",
            PrintDocumentBuilders.stripMarkdown(
                "Fill ____ and ____ done",
            ),
        )
        assertEquals(
            "Water is ___.",
            PrintDocumentBuilders.stripMarkdown("Water is ___."),
        )
        assertEquals(
            "Fill ___ then ___ done",
            PrintDocumentBuilders.promptText(
                "Fill ___ then ___ done",
            ).plainText,
        )
    }

    @Test
    fun genuineUnderscoreEmphasisStillStrips() {
        assertEquals(
            "italic and bold and both",
            PrintDocumentBuilders.stripMarkdown(
                "_italic_ and __bold__ and ___both___",
            ),
        )
        assertEquals(
            "(word) and \"quoted\"",
            PrintDocumentBuilders.stripMarkdown(
                "(_word_) and \"_quoted_\"",
            ),
        )
        assertEquals(
            "one and two",
            PrintDocumentBuilders.stripMarkdown("_one_ and _two_"),
        )
        assertEquals(
            "one and two",
            PrintDocumentBuilders.stripMarkdown("__one__ and __two__"),
        )
        assertEquals(
            "snake_case and word",
            PrintDocumentBuilders.stripMarkdown(
                "snake_case and _word_",
            ),
        )
        assertEquals(
            "word and snake_case_name",
            PrintDocumentBuilders.stripMarkdown(
                "_word_ and snake_case_name",
            ),
        )
    }

    @Test
    fun emphasisWithIntrawordUnderscoreInsideStrips() {
        assertEquals(
            "a_b done",
            PrintDocumentBuilders.stripMarkdown("_a_b_ done"),
        )
        assertEquals(
            "a_b done",
            PrintDocumentBuilders.stripMarkdown("__a_b__ done"),
        )
        assertEquals(
            "a_b c_d end",
            PrintDocumentBuilders.stripMarkdown("_a_b c_d_ end"),
        )
        assertEquals(
            "unclosed _word",
            PrintDocumentBuilders.stripMarkdown("unclosed _word"),
        )
    }

    @Test
    fun snakeCaseSurvivesPrintPaths() {
        assertEquals(
            "snake_case_name",
            PrintDocumentBuilders.stripMarkdown(
                "[snake_case_name](https://example.com/a_b)",
            ),
        )
        assertEquals(
            "Use file_name_v2.pdf",
            PrintDocumentBuilders.textWithoutImages(
                "Use file_name_v2.pdf",
            ).plainText,
        )
        assertEquals(
            listOf(
                PrintBlock.Heading(1, "snake_case_name"),
                PrintBlock.Bullet("file_name_v2.pdf"),
                PrintBlock.Table.ofStrings(
                    columns = listOf("col_a", "col_b"),
                    rows = listOf(listOf("x_1", "y_2")),
                ),
                PrintBlock.Paragraph(
                    "The value \$x_1 + y_2\$ holds.",
                ),
            ),
            PrintDocumentBuilders.markdownToBlocks(
                "# snake_case_name\n\n" +
                    "- file_name_v2.pdf\n\n" +
                    "| col_a | col_b |\n" +
                    "|---|---|\n" +
                    "| x_1 | y_2 |\n\n" +
                    "The value \$x_1 + y_2\$ holds.",
            ),
        )
    }
}
