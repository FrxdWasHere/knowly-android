package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.SrsCard
import io.github.frxdwashere.knowly.feature.print.builders.FlashcardSelection
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfCancelledException
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.export.safeFileName
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSelectionMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSubset
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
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
 * Web #111–#113 backport: flashcard selection (random N / range
 * N..N after subset+type filters), no clipped banner, vector-PDF
 * edge cases (transliteration, cancellation, never refuses).
 */
class FlashcardSelectionTest {

    private fun question(
        n: Int,
        type: QuestionType = QuestionType.MULTIPLE_CHOICE,
    ) = Question(
        id = QuestionId("q$n"),
        type = type,
        question = "Question $n?",
        answer = "Answer $n",
        options = listOf("Answer $n", "Wrong $n"),
        explanation = "Because $n.",
    )

    private fun deck(count: Int = 10): Deck = Deck(
        id = DeckId("d1"),
        title = "Cells",
        subject = "Science",
        questions = (1..count).map { question(it) },
    )

    private fun flashcards(options: PrintOptions, deck: Deck = deck()) =
        PrintDocumentBuilders.deck(
            deck,
            options.copy(deckPrintMode = DeckPrintMode.FLASHCARDS),
            nowMs = NOW,
        )

    @Test
    fun seededShuffleMatchesWebVector() {
        // Web seededShuffle (FNV-1a + mulberry32), seed
        // "flashcard-print": same draw on both platforms.
        assertEquals(
            listOf(3, 9, 7, 8, 1, 5, 4, 0, 2, 6),
            FlashcardSelection.seededShuffle((0..9).toList(), "flashcard-print"),
        )
    }

    @Test
    fun randomDrawIsSeedStableDistinctAndClamped() {
        val options = PrintOptions(
            flashcardSelectionMode = FlashcardSelectionMode.RANDOM,
            flashcardSelectionCount = 4,
        )
        val first = flashcards(options).blocks
            .filterIsInstance<PrintBlock.Flashcard>()
        val second = flashcards(options).blocks
            .filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(first, second)
        assertEquals(4, first.size)
        assertEquals(4, first.map { it.front }.toSet().size)
        // Count larger than the pool clamps to the pool.
        val clamped = flashcards(
            options.copy(flashcardSelectionCount = 999),
        ).blocks.filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(10, clamped.size)
    }

    @Test
    fun rangeIsInclusiveOneBasedAndBackwardsReadsForwards() {
        val options = PrintOptions(
            flashcardSelectionMode = FlashcardSelectionMode.RANGE,
            flashcardSelectionStart = 3,
            flashcardSelectionEnd = 5,
        )
        val cards = flashcards(options).blocks
            .filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(3, cards.size)
        assertTrue(cards[0].front.plainText.startsWith("Question 3?"))
        assertTrue(cards[2].front.plainText.startsWith("Question 5?"))
        val backwards = flashcards(
            options.copy(
                flashcardSelectionStart = 5,
                flashcardSelectionEnd = 3,
            ),
        ).blocks.filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(cards, backwards)
        // Positions clamp into the pool.
        val clamped = flashcards(
            options.copy(flashcardSelectionStart = 8, flashcardSelectionEnd = 999),
        ).blocks.filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(3, clamped.size)
    }

    @Test
    fun selectionAppliesAfterSubsetAndTypeFilters() {
        val base = deck(10).copy(
            bookmarks = setOf(QuestionId("q2"), QuestionId("q4"), QuestionId("q6")),
            srs = mapOf(
                QuestionId("q1") to SrsCard(dueMs = NOW + 100_000, lapses = 2),
                QuestionId("q2") to SrsCard(dueMs = NOW - 1, lapses = 0),
                QuestionId("q3") to SrsCard(dueMs = NOW + 100_000, lapses = 1),
            ),
        )
        // Bookmarked pool is q2,q4,q6; range 2..3 of THAT pool.
        val ranged = flashcards(
            PrintOptions(
                flashcardSubset = FlashcardSubset.BOOKMARKED,
                flashcardSelectionMode = FlashcardSelectionMode.RANGE,
                flashcardSelectionStart = 2,
                flashcardSelectionEnd = 3,
            ),
            base,
        )
        assertEquals(3, ranged.flashcardPoolSize)
        val cards = ranged.blocks.filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(2, cards.size)
        assertTrue(cards[0].front.plainText.startsWith("Question 4?"))
        // Missed = lapsed (q1, q3); due = no card or dueMs <= now.
        assertEquals(
            listOf("q1", "q3"),
            FlashcardSelection.pool(base, FlashcardSubset.MISSED, null, NOW)
                .map { it.id.value },
        )
        assertTrue(
            FlashcardSelection.pool(base, FlashcardSubset.DUE, null, NOW)
                .map { it.id.value }
                .containsAll(listOf("q2", "q4")),
        )
        // Type filter narrows before selection.
        val typed = base.copy(
            questions = base.questions.mapIndexed { i, q ->
                if (i % 2 == 0) q else q.copy(type = QuestionType.TRUE_FALSE)
            },
        )
        assertEquals(
            5,
            FlashcardSelection.pool(
                typed, FlashcardSubset.ALL, ExamQuestionType.TRUE_FALSE, NOW,
            ).size,
        )
    }

    @Test
    fun emptyPoolPrintsExplanationNotBlankOrRefusal() {
        val doc = flashcards(
            PrintOptions(flashcardSubset = FlashcardSubset.BOOKMARKED),
        )
        assertEquals(0, doc.flashcardPoolSize)
        assertTrue(doc.blocks.any {
            it is PrintBlock.Paragraph && it.text.plainText.contains("No cards match")
        })
        // PDF/DOCX generation still succeeds (#112 never refuses).
        assertTrue(PdfGenerator.generate(doc, PrintOptions()).isNotEmpty())
        assertTrue(DocxGenerator.generate(doc, PrintOptions()).isNotEmpty())
    }

    @Test
    fun frontCarriesPayloadBackCarriesAnswerAndExplanationOnce() {
        val matching = Question(
            id = QuestionId("m1"),
            type = QuestionType.MATCHING,
            question = "Match the symbols",
            answer = "",
            pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen")),
            explanation = "H -> Hydrogen; O -> Oxygen",
        )
        val front = PrintDocumentBuilders.flashcardFront(matching).plainText
        assertTrue(front.contains("Hydrogen") && front.contains("Oxygen"))
        assertTrue(front.contains("H") && front.contains("O"))
        val back = PrintDocumentBuilders.flashcardBack(matching).plainText
        // Explanation restates the answer: printed once, not twice.
        assertEquals(1, back.split("Hydrogen").size - 1)
        val mc = question(1)
        assertTrue(
            PrintDocumentBuilders.flashcardBack(mc).plainText
                .contains("Answer 1\nBecause 1."),
        )
        assertTrue(
            PrintDocumentBuilders.flashcardFront(mc).plainText.contains("Wrong 1"),
        )
    }

    @Test
    fun selectionSettingsRoundTripAndCorruptFallsBack() {
        val options = PrintOptions(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
            flashcardSubset = FlashcardSubset.MISSED,
            flashcardTypeFilter = ExamQuestionType.MATCHING,
            flashcardSelectionMode = FlashcardSelectionMode.RANDOM,
            flashcardSelectionCount = 7,
            flashcardSelectionStart = 2,
            flashcardSelectionEnd = 9,
            flashcardSelectionSeed = "flashcard-print-123",
        )
        assertEquals(options, PrintOptionsCodec.decode(PrintOptionsCodec.encode(options)))
        val corrupt = PrintOptionsCodec.decode(
            mapOf(
                "flashcardSelectionMode" to "bogus",
                "flashcardSelectionCount" to "not-a-number",
                "flashcardSelectionSeed" to "",
                "flashcardTypeFilter" to "nope",
            ),
        )
        assertEquals(FlashcardSelectionMode.ALL, corrupt.flashcardSelectionMode)
        assertEquals(20, corrupt.flashcardSelectionCount)
        assertEquals("flashcard-print", corrupt.flashcardSelectionSeed)
        assertEquals(null, corrupt.flashcardTypeFilter)
        // Legacy native wire name loads as itself; an exam-grade
        // wire name now round-trips instead of falling back to All.
        assertEquals(
            ExamQuestionType.MATCHING,
            PrintOptionsCodec.decode(
                mapOf("flashcardTypeFilter" to "matching"),
            ).flashcardTypeFilter,
        )
        assertEquals(
            ExamQuestionType.ESSAY,
            PrintOptionsCodec.decode(
                mapOf("flashcardTypeFilter" to "essay"),
            ).flashcardTypeFilter,
        )
        assertEquals(
            "essay",
            PrintOptionsCodec.encode(
                PrintOptions(
                    flashcardTypeFilter = ExamQuestionType.ESSAY,
                ),
            )["flashcardTypeFilter"],
        )
        // Old saves (no selection keys) load as All.
        assertEquals(
            FlashcardSelectionMode.ALL,
            PrintOptionsCodec.decode(emptyMap()).flashcardSelectionMode,
        )
    }

    @Test
    fun pdfTransliteratesGreekMathPesoAndLatex() {
        val (text, substituted) = PdfGenerator.transliterateForPdf(
            "π ≈ 3.14, ₱50, α + β, √x, a ≤ b, x → y",
        )
        assertEquals(0, substituted)
        assertTrue(text.contains("pi"))
        assertTrue(text.contains("PHP 50"))
        assertTrue(text.contains("alpha + beta"))
        assertTrue(text.contains("sqrtx"))
        assertTrue(text.contains("<="))
        assertTrue(text.contains("->"))
        val (latex, _) = PdfGenerator.transliterateForPdf(
            """$\frac{1}{2}$ of $\sqrt{9}$ is $\alpha$, costs $5""",
        )
        assertTrue(latex.contains("(1)/(2)"))
        assertTrue(latex.contains("sqrt(9)"))
        assertTrue(latex.contains("alpha"))
        assertTrue(latex.contains("$5"))
        // Scripts with no equivalent become visible ?, counted.
        val (cjk, count) = PdfGenerator.transliterateForPdf("cell 细胞")
        assertTrue(cjk.contains("??"))
        assertEquals(2, count)
        // WinAnsi punctuation survives as octal escapes, not ?.
        assertTrue(PdfGenerator.escapePdfText("a—b").contains("\\227"))
        assertFalse(PdfGenerator.escapePdfText("a—b").contains("?"))
    }

    @Test
    fun pdfRenderIsCancellablePerSheet() {
        val doc = flashcards(PrintOptions())
        try {
            PdfGenerator.generate(doc, PrintOptions()) { false }
            fail("expected cancellation")
        } catch (_: PdfCancelledException) {
            // Expected.
        }
    }

    @Test
    fun unicodeFilenameIsCapped() {
        val name = safeFileName("細胞".repeat(60) + " / deck: one?")
        assertTrue(name.length <= 80)
        assertFalse(name.contains("/"))
        assertFalse(name.contains(":"))
    }

    @Test
    fun docxCarriesTheSameSelectedCards() {
        val doc = flashcards(
            PrintOptions(
                flashcardSelectionMode = FlashcardSelectionMode.RANGE,
                flashcardSelectionStart = 2,
                flashcardSelectionEnd = 3,
            ),
        )
        val bytes = DocxGenerator.generate(doc, PrintOptions())
        var xml = ""
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    xml = zip.readBytes().toString(Charsets.UTF_8)
                }
                entry = zip.nextEntry
            }
        }
        assertTrue(xml.contains("Question 2?"))
        assertTrue(xml.contains("Question 3?"))
        assertFalse(xml.contains("Question 4?"))
    }

    private companion object {
        const val NOW: Long = 1_800_000_000_000L
    }
}
