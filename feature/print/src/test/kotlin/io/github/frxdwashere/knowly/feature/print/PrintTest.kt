package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.CheatPoint
import io.github.frxdwashere.knowly.core.model.CheatSection
import io.github.frxdwashere.knowly.core.model.CheatSheet
import io.github.frxdwashere.knowly.core.model.CheatSheetId
import io.github.frxdwashere.knowly.core.model.CheatSectionId
import io.github.frxdwashere.knowly.core.model.CheatPointId
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.KnowlyPrintAdapter
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.export.safeFileName
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.layout.wrapText
import io.github.frxdwashere.knowly.feature.print.model.ExamHeader
import io.github.frxdwashere.knowly.feature.print.model.PaperOrientation
import io.github.frxdwashere.knowly.feature.print.model.PaperSizeId
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.optionLetter
import io.github.frxdwashere.knowly.feature.print.model.questionNumberLabel
import io.github.frxdwashere.knowly.feature.print.model.NumberStyle
import io.github.frxdwashere.knowly.feature.print.model.OptionCase
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintTest {

    private fun question(
        id: String,
        type: QuestionType,
        prompt: String,
        answer: String,
        options: List<String> = emptyList(),
    ) = Question(
        id = QuestionId(id),
        type = type,
        question = prompt,
        answer = answer,
        options = options,
    )

    private fun sampleDeck(questionCount: Int = 6): Deck {
        val questions = (1..questionCount).map { i ->
            question(
                id = "q$i",
                type = QuestionType.MULTIPLE_CHOICE,
                prompt = "Question $i: Which organelle produces most ATP in the cell?",
                answer = "Mitochondrion",
                options = listOf("Nucleus", "Mitochondrion", "Ribosome", "Golgi body"),
            )
        }
        return Deck(
            id = DeckId("deck1"),
            title = "Cell Biology",
            subject = "Science",
            description = "Organelles and **energy**.",
            questions = questions,
        )
    }

    @Test
    fun deckDocumentHasQuestionsAndAnswerKey() {
        val document = PrintDocumentBuilders.deck(sampleDeck(), PrintOptions())
        val questionBlocks = document.blocks.filterIsInstance<PrintBlock.QuestionBlock>()
        val keyEntries = document.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(6, questionBlocks.size)
        assertEquals(6, keyEntries.size)
        assertEquals("Mitochondrion", keyEntries[0].answer.plainText)
        assertEquals(4, questionBlocks[0].options.size)

        val noKey = PrintDocumentBuilders.deck(
            sampleDeck(), PrintOptions(includeAnswerKey = false),
        )
        assertTrue(noKey.blocks.none { it is PrintBlock.AnswerKeyEntry })
    }

    @Test
    fun allQuestionTypesBuildPrintBlocks() {
        val questions = listOf(
            question("1", QuestionType.MULTIPLE_CHOICE, "Pick", "A", listOf("A", "B")),
            question("2", QuestionType.TRUE_FALSE, "Sky is blue", "True"),
            question("3", QuestionType.FILL_BLANK, "Water is ___", "H2O"),
            Question(
                id = QuestionId("4"), type = QuestionType.MATCHING,
                question = "Match", answer = "",
                pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen")),
            ),
            Question(
                id = QuestionId("5"), type = QuestionType.ORDERING,
                question = "Order", answer = "",
                items = listOf("First", "Second", "Third"),
            ),
            Question(
                id = QuestionId("6"), type = QuestionType.WORD_BANK,
                question = "The ___ is green", answer = "",
                blanks = listOf("leaf"), wordBank = listOf("leaf", "root"),
            ),
            Question(
                id = QuestionId("7"), type = QuestionType.MULTIPLE_SELECT,
                question = "Select primes", answer = "",
                options = listOf("2", "3", "4"), correctOptions = listOf("2", "3"),
            ),
        )
        val document = PrintDocumentBuilders.exam(
            "Quiz", "Science", questions, PrintOptions(), ExamHeader(),
        )
        val blocks = document.blocks.filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(7, blocks.size)
        assertEquals(listOf("True", "False"), blocks[1].options.map { it.plainText })
        assertTrue(blocks[2].answerLines > 0)
        assertEquals(listOf("H", "O"), blocks[3].matchLeft.map { it.plainText })
        assertEquals(setOf("Hydrogen", "Oxygen"), blocks[3].matchRight.map { it.plainText }.toSet())
        assertEquals(3, blocks[4].options.size)
        assertEquals(listOf("leaf", "root"), blocks[5].wordBank.map { it.plainText })
        val key = document.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals("H → Hydrogen; O → Oxygen", key[3].answer.plainText)
        assertEquals("2, 3", key[6].answer.plainText)
        assertEquals(7.0, document.examHeader!!.totalPoints!!, 0.001)
    }

    @Test
    fun moduleAndCheatSheetDocuments() {
        val module = StudyModule(
            id = ModuleId("m1"),
            title = "Photosynthesis",
            subject = "Science",
            objectives = listOf("Explain light reactions"),
            blocks = listOf(
                ContentBlock(
                    id = BlockId("b1"), type = BlockType.MARKDOWN,
                    markdown = "# Light reactions\nPlants capture **sunlight**.\n- Chlorophyll\n- Water",
                ),
                ContentBlock(
                    id = BlockId("b2"), type = BlockType.CALLOUT,
                    title = "Remember", markdown = "Oxygen comes from water.",
                ),
            ),
        )
        val document = PrintDocumentBuilders.module(module, PrintOptions())
        assertTrue(document.blocks.any { it is PrintBlock.Heading && it.text.plainText == "Light reactions" })
        assertTrue(document.blocks.any { it is PrintBlock.Callout })
        assertTrue(
            document.blocks.filterIsInstance<PrintBlock.Paragraph>()
                .any { it.text.plainText.contains("sunlight") &&
                    !it.text.plainText.contains("**") },
        )

        val sheet = CheatSheet(
            id = CheatSheetId("c1"),
            title = "Biology cheat sheet",
            subject = "Science",
            sections = listOf(
                CheatSection(
                    id = CheatSectionId("s1"), title = "Cells",
                    points = listOf(
                        CheatPoint(CheatPointId("p1"), "Mitochondria make ATP"),
                        CheatPoint(CheatPointId("p2"), "Ribosomes build proteins"),
                    ),
                ),
            ),
        )
        val sheetDocument = PrintDocumentBuilders.cheatSheet(sheet, PrintOptions())
        assertEquals(
            2,
            sheetDocument.blocks.filterIsInstance<PrintBlock.Bullet>().size,
        )
    }

    @Test
    fun paginationRespectsPaperAndCover() {
        val document = PrintDocumentBuilders.deck(sampleDeck(30), PrintOptions())
        val pages = PrintPaginator.paginate(document, PrintOptions())
        assertTrue(pages.size > 2)
        assertTrue(pages[0].isCover)
        assertEquals(pages.size, pages[0].totalPages)
        // A4 portrait geometry in points.
        assertEquals(595.28, pages[0].geometry.widthPt, 1.0)
        assertEquals(841.89, pages[0].geometry.heightPt, 1.0)
        // Every placed text sits inside the sheet.
        for (page in pages) {
            for (text in page.texts) {
                assertTrue(text.xPt >= 0)
                assertTrue(text.yPt >= 0)
                assertTrue(text.yPt <= page.geometry.heightPt)
            }
        }
        // Footer page numbers present on flow pages.
        assertTrue(
            pages.drop(1).all { page ->
                page.texts.any { it.text == "Page ${page.number}" }
            },
        )
    }

    @Test
    fun smallerPaperAndTwoColumnsChangePagination() {
        val document = PrintDocumentBuilders.deck(
            sampleDeck(40), PrintOptions(includeCover = false),
        )
        val a4 = PrintPaginator.paginate(
            document, PrintOptions(includeCover = false),
        )
        val a5 = PrintPaginator.paginate(
            document,
            PrintOptions(includeCover = false, paper = PaperSizeId.A5),
        )
        assertTrue(a5.size > a4.size)
        val twoColumn = PrintPaginator.paginate(
            document,
            PrintOptions(includeCover = false, columns = 2),
        )
        assertTrue(twoColumn.size <= a4.size)
        val landscape = PrintPaginator.paginate(
            document,
            PrintOptions(
                includeCover = false,
                orientation = PaperOrientation.LANDSCAPE,
            ),
        )
        assertTrue(landscape[0].geometry.widthPt > landscape[0].geometry.heightPt)
    }

    @Test
    fun wrapTextNeverExceedsWidth() {
        val lines = wrapText(
            "Photosynthesis converts light energy into chemical energy stored in glucose.",
            maxWidthPt = 180.0, fontSizePt = 11.0, bold = false, serif = false,
        )
        assertTrue(lines.size > 1)
        for (line in lines) {
            val width = io.github.frxdwashere.knowly.feature.print.layout
                .ApproxTextMeasurer.widthPt(line, 11.0, false, false)
            assertTrue(width <= 180.0 + 0.001)
        }
        val longWord = wrapText(
            "supercalifragilisticexpialidocious",
            maxWidthPt = 60.0, fontSizePt = 11.0, bold = false, serif = false,
        )
        assertTrue(longWord.size > 1)
        assertEquals(
            "supercalifragilisticexpialidocious",
            longWord.joinToString(""),
        )
    }

    @Test
    fun pdfIsARealFileWithCorrectStructure() {
        val document = PrintDocumentBuilders.deck(sampleDeck(12), PrintOptions())
        val options = PrintOptions()
        val pdf = PdfGenerator.generate(document, options)
        val text = pdf.toString(Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.4"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        assertTrue(text.contains("/Type /Catalog"))
        assertTrue(text.contains("/MediaBox [0 0 595.28 841.89]"))
        assertTrue(text.contains("Cell Biology"))
        // Classic print paper is pure white (web 1f31f7c paper
        // mode), painted on every page as a "1 1 1 rg" fill; the
        // warm screen paper #fcf9f3 never reaches the sheet.
        val pageCount = KnowlyPrintAdapter.countPdfPages(pdf)
        assertEquals(PrintPaginator.paginate(document, options).size, pageCount)
        assertTrue(
            Regex("""(?m)^1 1 1 rg$""").findAll(text).count() >= pageCount,
        )
        assertTrue(!text.contains("0.99 0.98 0.95 rg"))
        // Xref offsets point at real objects.
        val xrefStart = text.lastIndexOf("startxref")
        val offset = text.substring(xrefStart).lines()[1].trim().toInt()
        assertTrue(text.substring(offset).startsWith("xref"))
        val firstObjectOffset = Regex("""(?m)^(\d{10}) 00000 n""")
            .find(text.substring(offset))!!.groupValues[1].toInt()
        assertTrue(text.substring(firstObjectOffset).startsWith("1 0 obj"))
    }

    @Test
    fun pdfEscapesTextAndTransliterates() {
        assertEquals(
            "a \\(b\\) \\\\ c",
            PdfGenerator.escapePdfText("a (b) \\ c"),
        )
        assertTrue(PdfGenerator.escapePdfText("a → b").contains("->"))
        assertTrue(PdfGenerator.escapePdfText("“quote”").contains("\"quote\""))
    }

    @Test
    fun docxIsARealOoxmlZip() {
        val document = PrintDocumentBuilders.exam(
            title = "Science <Quiz> & Review",
            subject = "Science",
            questions = sampleDeck(4).questions,
            options = PrintOptions(),
            header = ExamHeader(instructions = "Answer all questions."),
        )
        val docx = DocxGenerator.generate(document, PrintOptions())
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(docx)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        assertEquals(
            setOf(
                "[Content_Types].xml", "_rels/.rels", "word/document.xml",
                "word/styles.xml", "word/numbering.xml", "word/footer1.xml",
                // Running header + empty first-page (cover) header.
                "word/header1.xml", "word/header2.xml",
                "word/_rels/document.xml.rels", "docProps/core.xml",
            ),
            entries.keys,
        )
        val documentXml = entries.getValue("word/document.xml")
        assertTrue(documentXml.contains("Science &lt;Quiz&gt; &amp; Review"))
        assertTrue(documentXml.contains("Answer all questions."))
        assertTrue(documentXml.contains("Name:"))
        // A4 section size in twips (210mm = 11906 twips).
        assertTrue(documentXml.contains("w:w=\"11906\""))
        assertTrue(entries.getValue("word/footer1.xml").contains("PAGE"))
        assertTrue(entries.getValue("[Content_Types].xml").contains("wordprocessingml"))
        // No dark background anywhere.
        assertTrue(entries.values.none { it.contains("w:background") })
    }

    @Test
    fun numberingAndOptionLetters() {
        assertEquals("1.", questionNumberLabel(1, NumberStyle.DOT))
        assertEquals("Q12.", questionNumberLabel(12, NumberStyle.Q))
        assertEquals("(3)", questionNumberLabel(3, NumberStyle.PAREN))
        assertEquals("A.", optionLetter(0, OptionCase.UPPER))
        assertEquals("b.", optionLetter(1, OptionCase.LOWER))
        assertEquals("AA.", optionLetter(26, OptionCase.UPPER))
        assertEquals("My- Quiz", safeFileName("My/ Quiz"))
        assertEquals("Knowly document", safeFileName("   "))
    }

    @Test
    fun markdownStrippingKeepsText() {
        assertEquals(
            "Bold and link and code",
            PrintDocumentBuilders.stripMarkdown("**Bold** and [link](https://x) and `code`"),
        )
        val blocks = PrintDocumentBuilders.markdownToBlocks(
            "# Title\n\nPara one.\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\n- item",
        )
        assertTrue(blocks.any { it is PrintBlock.Heading })
        assertTrue(blocks.any { it is PrintBlock.Table })
        assertTrue(blocks.any { it is PrintBlock.Bullet })
    }
}
