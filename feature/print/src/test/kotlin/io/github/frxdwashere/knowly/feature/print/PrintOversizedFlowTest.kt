package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #102: oversized callouts/flashcards/table rows/word banks/matching
 * rows flow across pages instead of clipping, and a continued table
 * repeats its header. Every placed line stays inside the content box.
 */
class PrintOversizedFlowTest {

    private val options = PrintOptions(includeCover = false)

    private fun longText(tag: String, words: Int): String =
        (1..words).joinToString(" ") { "$tag$it" }

    private fun assertAllTextInsideContent(blocks: List<PrintBlock>, tags: List<String>) {
        val document = PrintDocument(
            title = "Oversized",
            kind = PrintDocumentKind.MODULE,
            blocks = blocks,
        )
        val pages = PrintPaginator.paginate(document, options)
        assertTrue("expected multiple pages, got ${pages.size}", pages.size > 1)
        val allText = pages.flatMap { page -> page.texts.map { it.text } }
            .joinToString(" ")
        for (tag in tags) {
            assertTrue("missing $tag in paginated output", tag in allText)
        }
        for (page in pages) {
            val geometry = page.geometry
            val contentBottom = geometry.heightPt - geometry.marginBottomPt
            for (text in page.texts) {
                assertTrue(
                    "text '${text.text.take(40)}' at y=${text.yPt} clips past " +
                        "content bottom $contentBottom on page ${page.number}",
                    text.yPt + text.fontSizePt <= contentBottom + 0.5,
                )
            }
            for (rect in page.rects) {
                assertTrue(
                    "rect at y=${rect.yPt} h=${rect.heightPt} clips on " +
                        "page ${page.number}",
                    rect.yPt + rect.heightPt <= contentBottom + 0.5,
                )
            }
        }
    }

    @Test
    fun oversizedCalloutAndFlashcardFlowAcrossPages() {
        assertAllTextInsideContent(
            blocks = listOf(
                PrintBlock.Callout("Remember", longText("calloutword", 900)),
                PrintBlock.Flashcard(
                    longText("frontword", 300),
                    longText("backword", 900),
                ),
            ),
            tags = listOf("calloutword900", "frontword300", "backword900"),
        )
    }

    @Test
    fun oversizedTableRowFlowsAndHeaderRepeats() {
        val document = PrintDocument(
            title = "Table",
            kind = PrintDocumentKind.MODULE,
            blocks = listOf(
                PrintBlock.Table.ofStrings(
                    columns = listOf("TermHeader", "MeaningHeader"),
                    rows = listOf(
                        listOf(longText("cellword", 700), longText("defword", 700)),
                    ),
                ),
            ),
        )
        val pages = PrintPaginator.paginate(document, options)
        assertTrue(pages.size > 1)
        val allText = pages.flatMap { page -> page.texts.map { it.text } }
            .joinToString(" ")
        assertTrue("cellword700" in allText)
        assertTrue("defword700" in allText)
        // Header repeats on the continuation page(s).
        val headerPages = pages.count { page ->
            page.texts.any { it.text.contains("TermHeader") }
        }
        assertTrue(
            "header should repeat, found on $headerPages page(s)",
            headerPages >= 2,
        )
        for (page in pages) {
            val contentBottom =
                page.geometry.heightPt - page.geometry.marginBottomPt
            for (text in page.texts) {
                assertTrue(text.yPt + text.fontSizePt <= contentBottom + 0.5)
            }
        }
    }

    @Test
    fun oversizedWordBankAndMatchingFlowAcrossPages() {
        assertAllTextInsideContent(
            blocks = listOf(
                PrintBlock.QuestionBlock(
                    number = 1,
                    prompt = "Fill in the blanks.",
                    wordBank = (1..400).map { "bankword$it" },
                ),
                PrintBlock.QuestionBlock(
                    number = 2,
                    prompt = "Match them.",
                    matchLeft = listOf(longText("leftword", 500)),
                    matchRight = listOf(longText("rightword", 500)),
                ),
            ),
            tags = listOf("bankword400", "leftword500", "rightword500"),
        )
    }
}
