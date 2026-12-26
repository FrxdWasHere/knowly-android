package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.layout.PrintPaginator
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.PreparedPrintImage
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintImageFormat
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import io.github.frxdwashere.knowly.feature.print.model.imageSources
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Option/answer images embed as real figures instead of alt
 * text: builders strip the markdown image out of option,
 * matching, word-bank, answer and explanation text and carry
 * the figures on the block, and pagination / PDF / DOCX /
 * flashcard sheets place them (labelled placeholder only when
 * a source was not prepared).
 */
class PrintOptionAnswerImageTest {

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
    ) + "option-jpeg".toByteArray() +
        byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun prepared(source: String) = PreparedPrintImage(
        source = source,
        bytes = jpegBytes,
        format = PrintImageFormat.JPEG,
        widthPx = 400,
        heightPx = 300,
    )

    private fun mcQuestion() = Question(
        id = QuestionId("q1"),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "Which organelle is shown?",
        answer = "![Mitochondrion answer](answer.jpg)",
        options = listOf(
            "Nucleus ![Nucleus diagram](nucleus.jpg)",
            "![Mitochondrion diagram](mito.jpg)",
            "Ribosome",
        ),
        explanation = "See ![labelled diagram](explain.jpg) for parts.",
    )

    private fun deckOf(vararg questions: Question) = Deck(
        id = DeckId("deck1"),
        title = "Cells",
        subject = "Science",
        questions = questions.toList(),
    )

    private fun noCover() = PrintOptions(
        includeCover = false,
        runningHeader = false,
    )

    @Test
    fun buildersCarryOptionAndAnswerFiguresNotAltText() {
        val document = PrintDocumentBuilders.deck(
            deckOf(mcQuestion()), PrintOptions(),
        )
        val block = document.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        // Option text keeps its words; the image markdown (and
        // its alt text) is gone, the figure rides with the option.
        assertEquals(
            listOf("Nucleus", "", "Ribosome"),
            block.options.map { it.plainText },
        )
        assertEquals(
            listOf(
                listOf("nucleus.jpg"),
                listOf("mito.jpg"),
                emptyList(),
            ),
            block.optionImages.map { images ->
                images.map { it.source }
            },
        )
        val key = document.blocks
            .filterIsInstance<PrintBlock.AnswerKeyEntry>().single()
        assertEquals("", key.answer.plainText)
        assertEquals(
            listOf("answer.jpg"),
            key.answerImages.map { it.source },
        )
        assertEquals("See for parts.", key.explanation?.plainText)
        assertEquals(
            listOf("explain.jpg"),
            key.explanationImages.map { it.source },
        )
        // The loader is asked for every figure source.
        assertEquals(
            listOf(
                "nucleus.jpg", "mito.jpg",
                "answer.jpg", "explain.jpg",
            ),
            document.imageSources(),
        )
    }

    @Test
    fun matchingWordBankAndOrderingFigures() {
        val matching = Question(
            id = QuestionId("m1"),
            type = QuestionType.MATCHING,
            question = "Match",
            answer = "",
            pairs = listOf(
                MatchPair("H ![hydrogen](h.jpg)", "Hydrogen"),
                MatchPair("O", "Oxygen ![oxygen](o.jpg)"),
            ),
        )
        val wordBank = Question(
            id = QuestionId("w1"),
            type = QuestionType.WORD_BANK,
            question = "The ___ is green",
            answer = "",
            blanks = listOf("leaf"),
            wordBank = listOf("leaf ![leaf](leaf.jpg)", "root"),
        )
        val ordering = Question(
            id = QuestionId("o1"),
            type = QuestionType.ORDERING,
            question = "Order",
            answer = "",
            items = listOf(
                "First ![first](first.jpg)", "Second", "Third",
            ),
        )
        val document = PrintDocumentBuilders.deck(
            deckOf(matching, wordBank, ordering),
            PrintOptions(includeAnswerKey = false),
        )
        val blocks = document.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(listOf("H", "O"), blocks[0].matchLeft.map { it.plainText })
        assertEquals(
            setOf("h.jpg", "o.jpg"),
            blocks[0].matchImages.map { it.source }.toSet(),
        )
        assertEquals(listOf("leaf", "root"), blocks[1].wordBank.map { it.plainText })
        assertEquals(
            listOf("leaf.jpg"),
            blocks[1].wordBankImages.map { it.source },
        )
        // Ordering figures stay parallel to their shuffled items.
        val firstIndex = blocks[2].options
            .indexOfFirst { it.plainText.contains("First") }
        assertTrue(firstIndex >= 0)
        assertEquals(
            listOf("first.jpg"),
            blocks[2].optionImages[firstIndex].map { it.source },
        )
        assertTrue(
            blocks.all { block ->
                (block.options + block.matchLeft + block.matchRight +
                    block.wordBank).none { it.plainText.contains("![") }
            },
        )
    }

    @Test
    fun paginationPdfAndDocxEmbedOptionAndAnswerFigures() {
        val document = PrintDocumentBuilders.deck(
            deckOf(mcQuestion()), noCover(),
        )
        val sources = document.imageSources()
        val images = sources.associateWith { prepared(it) }

        val pages = PrintPaginator.paginate(
            document, noCover(), images = images,
        )
        // Every option/answer figure is placed for real, and no
        // alt text survives as a text line.
        assertEquals(
            sources.toSet(),
            pages.flatMap { it.images }.map { it.source }.toSet(),
        )
        val texts = pages.flatMap { it.texts }.map { it.text }
        assertTrue(texts.none { it.contains("diagram") })
        assertTrue(texts.none { it.contains("[Image:") })

        val pdf = PdfGenerator.generate(
            document, noCover(), images = images,
        ).toString(Charsets.ISO_8859_1)
        assertEquals(
            sources.size,
            pdf.split("/Subtype /Image").size - 1,
        )
        assertFalse(pdf.contains("[Image:"))

        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(
            ByteArrayInputStream(
                DocxGenerator.generate(
                    document, noCover(), images = images,
                ),
            ),
        ).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readBytes()
                entry = zip.nextEntry
            }
        }
        assertEquals(
            sources.size,
            entries.keys.count { it.startsWith("word/media/") },
        )
        val documentXml = entries.getValue("word/document.xml")
            .toString(Charsets.UTF_8)
        assertEquals(
            sources.size,
            documentXml.split("r:embed=").size - 1,
        )
        assertFalse(documentXml.contains("[Image:"))
        // Alt text survives only as the drawing's accessibility
        // description, never as a printed text run.
        assertFalse(documentXml.contains(">Mitochondrion diagram<"))
        assertTrue(documentXml.contains("descr=\"Mitochondrion diagram\""))
    }

    @Test
    fun unpreparedOptionFigureDegradesToLabelledPlaceholder() {
        val document = PrintDocumentBuilders.deck(
            deckOf(mcQuestion()),
            noCover().copy(includeAnswerKey = false),
        )
        val pages = PrintPaginator.paginate(document, noCover())
        val texts = pages.flatMap { it.texts }.map { it.text }
        assertTrue(texts.contains("[Image: Nucleus diagram]"))
        assertTrue(texts.contains("[Image: Mitochondrion diagram]"))
        val pdf = PdfGenerator.generate(document, noCover())
            .toString(Charsets.ISO_8859_1)
        assertTrue(pdf.contains("([Image: Mitochondrion diagram])"))
    }

    @Test
    fun flashcardFrontAndBackFigures() {
        val document = PrintDocumentBuilders.deck(
            deckOf(mcQuestion()),
            noCover().copy(deckPrintMode = DeckPrintMode.FLASHCARDS),
        )
        val card = document.blocks
            .filterIsInstance<PrintBlock.Flashcard>().single()
        assertFalse(card.front.plainText.contains("diagram"))
        assertFalse(card.back.plainText.contains("diagram"))
        assertEquals(
            setOf("nucleus.jpg", "mito.jpg"),
            card.frontImages.map { it.source }.toSet(),
        )
        assertEquals(
            setOf("answer.jpg", "explain.jpg"),
            card.backImages.map { it.source }.toSet(),
        )
        // Sheet layout places front figures on the front page
        // and answer figures on the (mirrored) back page.
        val images = document.imageSources()
            .associateWith { prepared(it) }
        val pages = PrintPaginator.paginate(
            document,
            noCover().copy(deckPrintMode = DeckPrintMode.FLASHCARDS),
            images = images,
        )
        assertEquals(
            setOf("nucleus.jpg", "mito.jpg"),
            pages[0].images.map { it.source }.toSet(),
        )
        assertEquals(
            setOf("answer.jpg", "explain.jpg"),
            pages[1].images.map { it.source }.toSet(),
        )
    }

    @Test
    fun properExamOptionAndAnswerFigures() {
        val exam = Exam(
            id = "exam-1",
            title = "Biology Paper",
            subject = "Science",
            sections = listOf(
                ExamSection(
                    id = "s1",
                    title = "Section A",
                    questions = listOf(
                        ExamQuestion(
                            id = "q1",
                            type = ExamQuestionType.MULTIPLE_CHOICE,
                            question = "Which is shown?",
                            answer = "![answer](exam-answer.jpg)",
                            options = listOf(
                                "![option one](exam-opt.jpg)",
                                "Plain",
                            ),
                            points = 1.0,
                        ),
                    ),
                ),
            ),
        )
        val document = PrintDocumentBuilders.properExam(
            exam, PrintOptions(includeAnswerKey = true),
        )
        val block = document.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        // Options shuffle, figures stay with their option.
        val imageIndex = block.optionImages
            .indexOfFirst { it.isNotEmpty() }
        assertTrue(imageIndex >= 0)
        assertEquals("", block.options[imageIndex].plainText)
        assertEquals(
            listOf("exam-opt.jpg"),
            block.optionImages[imageIndex].map { it.source },
        )
        val key = document.blocks
            .filterIsInstance<PrintBlock.AnswerKeyEntry>().single()
        assertEquals("", key.answer.plainText)
        assertEquals(
            listOf("exam-answer.jpg"),
            key.answerImages.map { it.source },
        )
        assertEquals(
            setOf("exam-opt.jpg", "exam-answer.jpg"),
            document.imageSources().toSet(),
        )
    }
}
