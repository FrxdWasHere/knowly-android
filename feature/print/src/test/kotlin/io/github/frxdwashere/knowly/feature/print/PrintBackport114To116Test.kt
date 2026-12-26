package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.export.exportFileName
import io.github.frxdwashere.knowly.feature.print.export.PrintExportFormat
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSheetLayout
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PdfExportMode
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintDocument
import io.github.frxdwashere.knowly.feature.print.model.PrintDocumentKind
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.settings.PrintOptionsCodec
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Web #114–#116 backport: two columns across flowing subdivisions
 * (headings/covers full-width, DOCX continuous section, flashcards
 * excluded), flattened printer-safe PDF mode, and typable
 * cards-per-page with answer-only backs at 6+.
 */
class PrintBackport114To116Test {

    private fun question(n: Int) = Question(
        id = QuestionId("q$n"),
        type = QuestionType.FLASHCARD,
        question = "Question $n?",
        answer = "Answer $n",
        explanation = "Because $n, at length.",
    )

    private fun deck(count: Int = 10) = Deck(
        id = DeckId("d1"),
        title = "Cells",
        subject = "Science",
        questions = (1..count).map { question(it) },
    )

    private fun flashcards(options: PrintOptions, count: Int = 10) =
        PrintDocumentBuilders.deck(
            deck(count),
            options.copy(deckPrintMode = DeckPrintMode.FLASHCARDS),
        )

    private fun docxXml(document: PrintDocument, options: PrintOptions): String {
        var xml = ""
        ZipInputStream(
            ByteArrayInputStream(DocxGenerator.generate(document, options)),
        ).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    xml = zip.readBytes().toString(Charsets.UTF_8)
                }
                entry = zip.nextEntry
            }
        }
        return xml
    }

    // ------------------------------------------------------------ #116 math

    @Test
    fun gridMathMatchesWeb() {
        fun grid(count: Int, w: Double, h: Double) =
            FlashcardSheetLayout.multiCardGrid(count, w, h)
                .let { it.cols to it.rows }
        assertEquals(2 to 4, grid(8, 210.0, 297.0))
        assertEquals(4 to 2, grid(8, 297.0, 210.0))
        assertEquals(3 to 3, grid(9, 210.0, 297.0))
        assertEquals(4 to 3, grid(12, 297.0, 210.0))
        // Prime counts pack near-square with an empty cell.
        assertEquals(2 to 3, grid(5, 210.0, 297.0))
        assertEquals(3 to 2, grid(5, 297.0, 210.0))
        assertEquals(1 to 1, grid(1, 210.0, 297.0))
        // Presets keep their historic grids.
        assertEquals(1 to 2, grid(2, 210.0, 297.0))
        assertEquals(2 to 1, grid(2, 297.0, 210.0))
        assertEquals(2 to 2, grid(4, 210.0, 297.0))
        assertEquals(2 to 3, grid(6, 210.0, 297.0))
        assertEquals(3 to 2, grid(6, 297.0, 210.0))
        // No strip grids at high counts.
        assertEquals(4 to 6, grid(22, 210.0, 297.0))
    }

    @Test
    fun typedCountClampsToSheetCeiling() {
        assertEquals(8, FlashcardSheetLayout.clampCardsPerPage(8))
        assertEquals(1, FlashcardSheetLayout.clampCardsPerPage(0))
        assertEquals(1, FlashcardSheetLayout.clampCardsPerPage(-3))
        assertEquals(24, FlashcardSheetLayout.clampCardsPerPage(999))
        assertEquals(4, FlashcardSheetLayout.clampCardsPerPage(null))
        assertEquals(11, FlashcardSheetLayout.clampCardsPerPage(20, 11))
        // Area ceiling: A5 11, A4 23, A3 hits the 24 cap.
        assertEquals(11, FlashcardSheetLayout.derivedMaxCardsPerPage(148.0, 210.0))
        assertEquals(23, FlashcardSheetLayout.derivedMaxCardsPerPage(210.0, 297.0))
        assertEquals(24, FlashcardSheetLayout.derivedMaxCardsPerPage(297.0, 420.0))
        assertEquals(23, FlashcardSheetLayout.derivedMaxCardsPerPage(0.0, 0.0))
        // Below A5 the sheet holds one card.
        assertEquals(1, FlashcardSheetLayout.ceilingForSheet(105.0, 148.0))
        assertEquals(1, FlashcardSheetLayout.ceilingForSheet(74.0, 105.0))
        assertEquals(11, FlashcardSheetLayout.ceilingForSheet(148.0, 210.0))
        // Effective count follows the chosen paper.
        assertEquals(
            23,
            PrintOptions(flashcardCardsPerPage = 99).effectiveCardsPerPage(),
        )
        assertEquals(
            8,
            PrintOptions(flashcardCardsPerPage = 8).effectiveCardsPerPage(),
        )
        assertEquals(
            1,
            PrintOptions(
                paper = PaperSizeId.A6,
                flashcardCardsPerPage = 8,
            ).effectiveCardsPerPage(),
        )
        assertEquals(
            4,
            PrintOptions(
                paper = PaperSizeId.A5,
                flashcardCardsPerPage = 4,
            ).effectiveCardsPerPage(),
        )
    }

    @Test
    fun backsAnswerOnlyAtSixPlus() {
        assertFalse(FlashcardSheetLayout.flashcardBackOmitsExplanation(5))
        assertTrue(FlashcardSheetLayout.flashcardBackOmitsExplanation(6))
        assertTrue(FlashcardSheetLayout.flashcardBackOmitsExplanation(24))

        fun backs(perPage: Int) = flashcards(
            PrintOptions(flashcardCardsPerPage = perPage),
        ).blocks.filterIsInstance<PrintBlock.Flashcard>().map { it.back.plainText }

        assertTrue(backs(4).first().contains("Because 1"))
        assertEquals("Answer 1", backs(6).first())
        assertEquals("Answer 1", backs(8).first())
        // DOCX carries the same backs: explanation below 6, gone at 8.
        val four = docxXml(
            flashcards(PrintOptions(flashcardCardsPerPage = 4)),
            PrintOptions(
                deckPrintMode = DeckPrintMode.FLASHCARDS,
                flashcardCardsPerPage = 4,
            ),
        )
        assertTrue(four.contains("Because 1"))
        val eight = docxXml(
            flashcards(PrintOptions(flashcardCardsPerPage = 8)),
            PrintOptions(
                deckPrintMode = DeckPrintMode.FLASHCARDS,
                flashcardCardsPerPage = 8,
            ),
        )
        assertTrue(eight.contains("Answer 1"))
        assertFalse(eight.contains("Because 1"))
    }

    @Test
    fun flashcardSheetsChunkAndMirrorBacks() {
        val options = PrintOptions(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
            flashcardCardsPerPage = 8,
            orientation = PaperOrientation.LANDSCAPE,
            runningHeader = false,
            includeCover = true,
        )
        val document = flashcards(options)
        val pages = PrintPaginator.paginate(document, options)
        // 8 + 2 fronts, each with its mirrored back sheet; no cover
        // sheet breaks the duplex pairs.
        assertEquals(4, pages.size)
        assertFalse(pages.any { it.isCover })
        fun texts(page: Int) = pages[page].texts.map { it.text }
        assertTrue(texts(0).any { it.contains("Question 1?") })
        assertTrue(texts(0).any { it.contains("Question 8?") })
        assertTrue(texts(1).any { it == "Answer 1" })
        assertTrue(texts(2).any { it.contains("Question 9?") })
        assertTrue(texts(3).any { it == "Answer 10" })
        // Answer-only at 8 per page in the paginated backs too.
        assertFalse(texts(1).any { it.contains("Because") })
        // Mirroring: landscape long-edge flip mirrors rows, so card
        // 1's back sits below where its front sat (grid 4x2).
        val frontY = pages[0].texts.first {
            it.text.contains("Question 1?")
        }.yPt
        val backY = pages[1].texts.first { it.text == "Answer 1" }.yPt
        assertTrue(backY > frontY)
        // Portrait mirrors columns instead.
        val portrait = options.copy(
            orientation = PaperOrientation.PORTRAIT,
            flashcardCardsPerPage = 4,
        )
        val portraitPages = PrintPaginator.paginate(
            flashcards(portrait), portrait,
        )
        val frontX = portraitPages[0].texts.first {
            it.text.contains("Question 1?")
        }.xPt
        val backX = portraitPages[1].texts.first {
            it.text.contains("Answer 1")
        }.xPt
        assertTrue(backX > frontX)
    }

    @Test
    fun columnsDoNotApplyToFlashcardGrid() {
        val base = PrintOptions(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
            flashcardCardsPerPage = 4,
            runningHeader = false,
        )
        val document = flashcards(base)
        val one = PrintPaginator.paginate(document, base.copy(columns = 1))
        val two = PrintPaginator.paginate(document, base.copy(columns = 2))
        assertEquals(one.size, two.size)
        assertEquals(
            one.map { page -> page.texts.map { it.text to it.xPt } },
            two.map { page -> page.texts.map { it.text to it.xPt } },
        )
    }

    // ------------------------------------------------------------ #114

    @Test
    fun twoColumnsHeadingAndCoverStayFullWidth() {
        val document = PrintDocument(
            title = "A Very Long Module Title That Spans The Sheet",
            subtitle = "Science",
            subject = "Science",
            kind = PrintDocumentKind.MODULE,
            blocks = listOf(
                PrintBlock.Heading(1, "Section heading"),
                PrintBlock.Paragraph(
                    "Body text that flows in a column. ".repeat(30),
                ),
                PrintBlock.Heading(1, "Answer key"),
                PrintBlock.AnswerKeyEntry(1, "Paris"),
            ),
        )
        val options = PrintOptions(
            columns = 2,
            includeCover = true,
            coverAsPage = false,
            runningHeader = false,
        )
        val pages = PrintPaginator.paginate(document, options)
        val geometry = options.geometry()
        val heading = pages.flatMap { it.texts }
            .first { it.text == "Section heading" }
        // Full content width, starting at the left margin.
        assertEquals(geometry.marginLeftPt, heading.xPt, 0.01)
        assertEquals(geometry.contentWidthPt, heading.widthPt, 0.01)
        // Body text is column width, narrower than the heading.
        val body = pages.flatMap { it.texts }
            .first { it.text.contains("Body text") }
        assertTrue(body.widthPt < heading.widthPt)
        // Compact cover title is full-width too.
        val title = pages.flatMap { it.texts }
            .first { it.text.startsWith("A Very Long") }
        assertEquals(geometry.contentWidthPt, title.widthPt, 0.01)
        // Single-column keeps the same content on no more pages.
        val single = PrintPaginator.paginate(
            document, options.copy(columns = 1),
        )
        assertTrue(pages.size <= single.size)
    }

    @Test
    fun docxTwoColumnsContinuousSectionAfterTitle() {
        val document = PrintDocument(
            title = "Cell membranes",
            subtitle = "Science",
            subject = "Science",
            kind = PrintDocumentKind.CHEAT_SHEET,
            blocks = listOf(
                PrintBlock.Heading(1, "Structure"),
                PrintBlock.Paragraph("Phospholipid bilayer."),
            ),
        )
        val two = docxXml(document, PrintOptions(columns = 2))
        assertTrue(two.contains("<w:cols w:space=\"480\" w:num=\"2\""))
        assertTrue(two.contains("<w:type w:val=\"continuous\"/>"))
        // Title precedes the column section: it stays full-width.
        assertTrue(
            two.indexOf("Cell membranes") < two.indexOf("<w:cols"),
        )
        val single = docxXml(document, PrintOptions(columns = 1))
        assertFalse(single.contains("<w:cols"))
        // Flashcard DOCX never columns: the grid is its layout.
        val flash = docxXml(
            flashcards(PrintOptions(columns = 2)),
            PrintOptions(
                columns = 2,
                deckPrintMode = DeckPrintMode.FLASHCARDS,
            ),
        )
        assertFalse(flash.contains("<w:cols"))
        // A module printed while flashcard mode is the persisted
        // deck subdivision still columns.
        val moduleWhileFlashcards = docxXml(
            document.copy(kind = PrintDocumentKind.MODULE),
            PrintOptions(
                columns = 2,
                deckPrintMode = DeckPrintMode.FLASHCARDS,
            ),
        )
        assertTrue(moduleWhileFlashcards.contains("<w:cols"))
    }

    // ------------------------------------------------------------ #115

    @Test
    fun flattenedPdfIsOneJpegPerPageWithNoFonts() {
        val document = flashcards(
            PrintOptions(flashcardCardsPerPage = 4),
            count = 4,
        )
        val options = PrintOptions(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
            flashcardCardsPerPage = 4,
            pdfMode = PdfExportMode.FLATTENED,
            flattenedDpi = 150,
        )
        val pages = PrintPaginator.paginate(document, options)
        // Minimal valid JPEG header bytes stand in for the canvas
        // rasterizer (Android side); assembly is what is verified.
        val jpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00,
            0xFF.toByte(), 0xD9.toByte(),
        )
        val sheets = pages.map {
            PdfGenerator.FlattenedSheet(jpeg, 1240, 1754)
        }
        val pdf = PdfGenerator.renderFlattened(
            pages, document.title, sheets,
        )
        val text = pdf.toString(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertEquals(pages.size, text.split("/Subtype /Image").size - 1)
        assertEquals(pages.size, text.split("/Filter /DCTDecode").size - 1)
        assertFalse(text.contains("/Font"))
        assertFalse(text.contains("/SMask"))
        // Vector mode is the contrasting shape: fonts, no images.
        val vector = PdfGenerator.generate(document, options)
            .toString(Charsets.ISO_8859_1)
        assertTrue(vector.contains("/BaseFont"))
        assertFalse(vector.contains("/Subtype /Image"))
        // Wrong sheet count and non-JPEG sheets fail loudly.
        try {
            PdfGenerator.renderFlattened(pages, "x", sheets.drop(1))
            fail("expected sheet-count failure")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        try {
            PdfGenerator.renderFlattened(
                pages, "x",
                pages.map {
                    PdfGenerator.FlattenedSheet(byteArrayOf(1, 2, 3), 10, 10)
                },
            )
            fail("expected JPEG failure")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        // Flattened file name carries the suffix.
        assertEquals(
            "Cells-flattened.pdf",
            exportFileName(document, PrintExportFormat.PDF, options),
        )
        assertEquals(
            "Cells.pdf",
            exportFileName(
                document, PrintExportFormat.PDF,
                options.copy(pdfMode = PdfExportMode.VECTOR),
            ),
        )
    }

    @Test
    fun newSettingsRoundTripAndCorruptFallsBack() {
        val options = PrintOptions(
            flashcardCardsPerPage = 12,
            pdfMode = PdfExportMode.FLATTENED,
            flattenedDpi = 300,
            columns = 2,
        )
        assertEquals(
            options,
            PrintOptionsCodec.decode(PrintOptionsCodec.encode(options)),
        )
        val corrupt = PrintOptionsCodec.decode(
            mapOf(
                "flashcardCardsPerPage" to "lots",
                "pdfMode" to "raster-ish",
                "flattenedDpi" to "999",
            ),
        )
        assertEquals(4, corrupt.flashcardCardsPerPage)
        assertEquals(PdfExportMode.VECTOR, corrupt.pdfMode)
        assertEquals(200, corrupt.flattenedDpi)
        // Old saves load with the new defaults.
        val old = PrintOptionsCodec.decode(emptyMap())
        assertEquals(4, old.flashcardCardsPerPage)
        assertEquals(PdfExportMode.VECTOR, old.pdfMode)
        assertEquals(200, old.flattenedDpi)
        // DPI snaps to the offered choices wherever it came from.
        assertEquals(200, PrintOptions(flattenedDpi = 72).effectiveFlattenedDpi)
        assertEquals(150, PrintOptions(flattenedDpi = 150).effectiveFlattenedDpi)
    }
}
