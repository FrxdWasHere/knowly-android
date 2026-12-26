package io.github.frxdwashere.knowly.feature.print

import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseModule
import io.github.frxdwashere.knowly.core.model.CourseModuleId
import io.github.frxdwashere.knowly.core.model.Deck
import io.github.frxdwashere.knowly.core.model.DeckId
import io.github.frxdwashere.knowly.core.model.ExamPart
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.core.model.StimulusTable
import io.github.frxdwashere.knowly.feature.print.builders.PreservedPrintQuestion
import io.github.frxdwashere.knowly.feature.print.builders.PrintDocumentBuilders
import io.github.frxdwashere.knowly.feature.print.export.DocxGenerator
import io.github.frxdwashere.knowly.feature.print.export.PdfGenerator
import io.github.frxdwashere.knowly.feature.print.model.DeckPrintMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSelectionMode
import io.github.frxdwashere.knowly.feature.print.model.FlashcardSubset
import io.github.frxdwashere.knowly.feature.print.model.PrintBlock
import io.github.frxdwashere.knowly.feature.print.model.PrintOptions
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deck print must include the preserved exam-grade pool (the 20
 * types the nine-type deck model cannot hold) in questions mode,
 * flashcards, deck-as-exam, the answer key, and every count —
 * preview/PDF/DOCX/flattened all render the same PrintDocument.
 */
class DeckExamGradePrintTest {

    private fun native(n: Int) = Question(
        id = QuestionId("n$n"),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "Native $n?",
        answer = "Yes $n",
        options = listOf("Yes $n", "No $n"),
    )

    private fun deck(
        nativeCount: Int = 2,
        suspended: Set<QuestionId> = emptySet(),
        bookmarks: Set<QuestionId> = emptySet(),
    ) = Deck(
        id = DeckId("d1"),
        title = "Cells",
        subject = "Science",
        questions = (1..nativeCount).map { native(it) },
        suspended = suspended,
        bookmarks = bookmarks,
    )

    private val computation = ExamQuestion(
        id = "e-computation",
        type = ExamQuestionType.COMPUTATION,
        question = "6 * 7?",
        answer = "42",
        numeric = NumericAnswer(42.0, tolerance = 0.5),
        explanation = "Six sevens.",
        points = 3.0,
    )

    private val tableQuestion = ExamQuestion(
        id = "e-table",
        type = ExamQuestionType.TABLE_INTERPRETATION,
        question = "Which row is largest?",
        answer = "B",
        options = listOf("A", "B", "C"),
        stimulus = "Read the table.",
        stimulusTable = StimulusTable(
            columns = listOf("Row", "Value"),
            rows = listOf(listOf("A", "1"), listOf("B", "9")),
        ),
        points = 2.0,
    )

    private val essay = ExamQuestion(
        id = "e-essay",
        type = ExamQuestionType.ESSAY,
        question = "Discuss cells.",
        answer = "Model answer",
        rubric = listOf(RubricCriterion("Accuracy", 5.0)),
        points = 5.0,
    )

    private val pool = listOf(computation, tableQuestion, essay)

    @Test
    fun questionsModePrintsPoolWithContinuousNumberingAndKey() {
        val doc = PrintDocumentBuilders.deck(
            deck(), PrintOptions(), examGradePool = pool,
        )
        assertEquals("Science · 5 questions", doc.subtitle)
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(listOf(1, 2, 3, 4, 5), questions.map { it.number })
        assertEquals("6 * 7?", questions[2].prompt.plainText)
        // Stimulus + table render ahead of the table question.
        assertTrue(doc.blocks.any { it is PrintBlock.Table })
        assertTrue(
            doc.blocks.any {
                it is PrintBlock.Callout && it.text.plainText == "Read the table."
            },
        )
        // Authored option order, like native deck cards.
        assertEquals(listOf("A", "B", "C"), questions[3].options.map { it.plainText })
        // Essay gets ruled lines.
        assertEquals(14, questions[4].answerLines)

        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(listOf(1, 2, 3, 4, 5), key.map { it.number })
        assertEquals("42 (±0.5)", key[2].answer.plainText)
        assertEquals("Six sevens.", key[2].explanation?.plainText)
        assertEquals("B", key[3].answer.plainText)
        assertEquals("Model answer", key[4].answer.plainText)
        assertTrue(
            doc.blocks.any {
                it is PrintBlock.Bullet &&
                    it.text.plainText.contains("Rubric: Accuracy (5)")
            },
        )
    }

    @Test
    fun questionsModeKeyOffAndSuspendedAndDuplicatePoolExcluded() {
        val suspendedEssay = deck(suspended = setOf(QuestionId("e-essay")))
        val duplicate = computation.copy(id = "n1")
        val doc = PrintDocumentBuilders.deck(
            suspendedEssay,
            PrintOptions(includeAnswerKey = false),
            examGradePool = pool + duplicate,
        )
        // 2 native + computation + table; essay suspended, the
        // n1 duplicate never prints twice.
        assertEquals("Science · 4 questions", doc.subtitle)
        assertFalse(
            doc.blocks.any { it is PrintBlock.AnswerKeyEntry },
        )
        assertFalse(
            doc.blocks.filterIsInstance<PrintBlock.QuestionBlock>()
                .any { it.prompt.plainText.contains("Discuss cells") },
        )
    }

    @Test
    fun orderingPoolItemsShuffleButKeyKeepsAuthoredOrder() {
        val ordering = ExamQuestion(
            id = "e-ordering",
            type = ExamQuestionType.RANKING,
            question = "Rank by size.",
            answer = "Ant, Cat, Horse",
            items = listOf("Ant", "Cat", "Horse"),
        )
        val doc = PrintDocumentBuilders.deck(
            deck(nativeCount = 0), PrintOptions(),
            examGradePool = listOf(ordering),
        )
        val question = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        assertEquals(
            setOf("___  Ant", "___  Cat", "___  Horse"),
            question.options.map { it.plainText }.toSet(),
        )
        val key = doc.blocks
            .filterIsInstance<PrintBlock.AnswerKeyEntry>().single()
        // textWithoutImages collapses the join's double spaces.
        assertEquals("1. Ant 2. Cat 3. Horse", key.answer.plainText)
    }

    @Test
    fun multiPartPoolPromptAndKeyCarryParts() {
        val multiPart = ExamQuestion(
            id = "e-multi",
            type = ExamQuestionType.MULTI_PART,
            question = "Answer both.",
            answer = "",
            parts = listOf(
                ExamPart("p1", "(a)", "Name the organelle.", "Nucleus"),
                ExamPart("p2", "(b)", "State its job.", "Control"),
            ),
        )
        val doc = PrintDocumentBuilders.deck(
            deck(nativeCount = 0), PrintOptions(),
            examGradePool = listOf(multiPart),
        )
        val question = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>().single()
        assertTrue(question.prompt.plainText.contains("(a) Name the organelle."))
        assertTrue(question.prompt.plainText.contains("(b) State its job."))
        val key = doc.blocks
            .filterIsInstance<PrintBlock.AnswerKeyEntry>().single()
        assertEquals("(a) Nucleus; (b) Control", key.answer.plainText)
    }

    @Test
    fun flashcardsIncludePoolInPoolSizeSelectionAndCards() {
        val options = PrintOptions(deckPrintMode = DeckPrintMode.FLASHCARDS)
        val doc = PrintDocumentBuilders.deck(
            deck(), options, examGradePool = pool,
        )
        assertEquals(5, doc.flashcardPoolSize)
        assertEquals("Science · 5 flashcards", doc.subtitle)
        val cards = doc.blocks.filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(5, cards.size)
        val computationCard = cards.single { it.front.plainText.contains("6 * 7?") }
        assertTrue(computationCard.back.plainText.contains("42 (±0.5)"))
        assertTrue(computationCard.back.plainText.contains("Six sevens."))
        val tableCard = cards.single {
            it.front.plainText.contains("Which row is largest?")
        }
        assertTrue(tableCard.front.plainText.contains("Read the table."))
        assertTrue(tableCard.front.plainText.contains("Row | Value"))
        assertTrue(tableCard.front.plainText.contains("B | 9"))
        // Options print lettered on the front, answer on the back.
        assertTrue(tableCard.front.plainText.contains(". B"))
        assertEquals("B", tableCard.back.plainText)
        val essayCard = cards.single { it.front.plainText.contains("Discuss cells.") }
        assertTrue(essayCard.back.plainText.contains("Model answer"))
        assertTrue(essayCard.back.plainText.contains("Rubric: Accuracy (5)"))

        // Range selection counts into the unified pool: positions
        // 3..4 are the first two exam-grade cards.
        val ranged = PrintDocumentBuilders.deck(
            deck(),
            options.copy(
                flashcardSelectionMode = FlashcardSelectionMode.RANGE,
                flashcardSelectionStart = 3,
                flashcardSelectionEnd = 4,
            ),
            examGradePool = pool,
        )
        assertEquals(5, ranged.flashcardPoolSize)
        val rangedCards = ranged.blocks
            .filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(2, rangedCards.size)
        assertTrue(rangedCards[0].front.plainText.contains("6 * 7?"))
        assertTrue(
            rangedCards[1].front.plainText.contains("Which row is largest?"),
        )
    }

    @Test
    fun flashcardFiltersApplyToPool() {
        val flashcards = PrintOptions(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
        )
        // A native type filter excludes every exam-grade type.
        val typed = PrintDocumentBuilders.deck(
            deck(),
            flashcards.copy(
                flashcardTypeFilter = ExamQuestionType.MULTIPLE_CHOICE,
            ),
            examGradePool = pool,
        )
        assertEquals(2, typed.flashcardPoolSize)

        // An exam-grade type filter selects exactly that type
        // from the preserved pool (native cards excluded).
        val essayOnly = PrintDocumentBuilders.deck(
            deck(),
            flashcards.copy(
                flashcardTypeFilter = ExamQuestionType.ESSAY,
            ),
            examGradePool = pool,
        )
        assertEquals(1, essayOnly.flashcardPoolSize)
        assertTrue(
            essayOnly.blocks.filterIsInstance<PrintBlock.Flashcard>()
                .single().front.plainText.contains("Discuss cells."),
        )
        val computationOnly = PrintDocumentBuilders.deck(
            deck(),
            flashcards.copy(
                flashcardTypeFilter = ExamQuestionType.COMPUTATION,
            ),
            examGradePool = pool,
        )
        assertEquals(1, computationOnly.flashcardPoolSize)

        // Bookmarked subset reads pool ids from the deck bookmark set.
        val bookmarked = PrintDocumentBuilders.deck(
            deck(bookmarks = setOf(QuestionId("e-essay"))),
            flashcards.copy(flashcardSubset = FlashcardSubset.BOOKMARKED),
            examGradePool = pool,
        )
        assertEquals(1, bookmarked.flashcardPoolSize)
        assertTrue(
            bookmarked.blocks.filterIsInstance<PrintBlock.Flashcard>()
                .single().front.plainText.contains("Discuss cells."),
        )

        // Suspended pool cards never enter the flashcard pool.
        val suspended = PrintDocumentBuilders.deck(
            deck(suspended = setOf(QuestionId("e-essay"))),
            flashcards,
            examGradePool = pool,
        )
        assertEquals(4, suspended.flashcardPoolSize)
    }

    @Test
    fun answerOnlyFlashcardBacksDropPoolExtras() {
        val card = PrintDocumentBuilders.examFlashcard(
            essay, omitExplanation = true,
        )
        assertEquals("Model answer", card.back.plainText)
        val computationCard = PrintDocumentBuilders.examFlashcard(
            computation, omitExplanation = true,
        )
        assertEquals("42 (±0.5)", computationCard.back.plainText)
    }

    @Test
    fun deckAsExamIncludesPoolMarksAndKey() {
        val doc = PrintDocumentBuilders.exam(
            title = "Cells",
            subject = "Science",
            questions = deck().activeQuestions,
            options = PrintOptions(),
            pointsPerQuestion = 1.0,
            examGradePool = pool,
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(listOf(1, 2, 3, 4, 5), questions.map { it.number })
        // Native 1 mark each; pool items keep their own marks.
        assertEquals(
            listOf(1.0, 1.0, 3.0, 2.0, 5.0),
            questions.map { it.points },
        )
        assertEquals(12.0, doc.examHeader!!.totalPoints!!, 0.0)
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(5, key.size)
        assertEquals("42 (±0.5)", key[2].answer.plainText)
    }

    @Test
    fun docxAndPdfCarryPoolQuestionsAndKey() {
        val options = PrintOptions()
        val doc = PrintDocumentBuilders.deck(
            deck(), options, examGradePool = pool,
        )
        val docx = DocxGenerator.generate(doc, options)
        var documentXml = ""
        ZipInputStream(ByteArrayInputStream(docx)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    documentXml = zip.readBytes().decodeToString()
                }
                entry = zip.nextEntry
            }
        }
        assertTrue(documentXml.contains("Which row is largest?"))
        assertTrue(documentXml.contains("Discuss cells."))
        assertTrue(documentXml.contains("Answer key"))
        assertTrue(PdfGenerator.generate(doc, options).isNotEmpty())
    }

    @Test
    fun emptyPoolKeepsNativeOnlyDocument() {
        val doc = PrintDocumentBuilders.deck(deck(), PrintOptions())
        assertEquals("Science · 2 questions", doc.subtitle)
        assertEquals(
            2,
            doc.blocks.filterIsInstance<PrintBlock.QuestionBlock>().size,
        )
    }

    // ------------------------------------------------ authored order

    @Test
    fun questionsModeInterleavesPoolAtAuthoredPositions() {
        // Authored pool: computation, n1, essay, n2, n3, then the
        // legacy unpositioned table question appends.
        val doc = PrintDocumentBuilders.deck(
            deck(nativeCount = 3), PrintOptions(),
            examGradeEntries = listOf(
                PreservedPrintQuestion(computation, position = 0),
                PreservedPrintQuestion(essay, position = 2),
                PreservedPrintQuestion(tableQuestion),
            ),
        )
        assertEquals("Science · 6 questions", doc.subtitle)
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(
            listOf(
                "6 * 7?", "Native 1?", "Discuss cells.",
                "Native 2?", "Native 3?", "Which row is largest?",
            ),
            questions.map { it.prompt.plainText },
        )
        assertEquals((1..6).toList(), questions.map { it.number })
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals((1..6).toList(), key.map { it.number })
        assertEquals(
            listOf(
                "42 (±0.5)", "Yes 1", "Model answer",
                "Yes 2", "Yes 3", "B",
            ),
            key.map { it.answer.plainText },
        )
    }

    @Test
    fun authoredPositionCountsSuspendedNativeCards() {
        // Authored pool: n1, n2 (suspended), computation, n3.
        // The suspended card still occupies its authored slot,
        // so computation prints before n3, not after it.
        val doc = PrintDocumentBuilders.deck(
            deck(
                nativeCount = 3,
                suspended = setOf(QuestionId("n2")),
            ),
            PrintOptions(),
            examGradeEntries = listOf(
                PreservedPrintQuestion(computation, position = 2),
            ),
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(
            listOf("Native 1?", "6 * 7?", "Native 3?"),
            questions.map { it.prompt.plainText },
        )
        assertEquals(listOf(1, 2, 3), questions.map { it.number })
    }

    @Test
    fun duplicateAuthoredPositionsKeepPoolOrder() {
        // Corrupt/legacy pools can carry two preserved items at
        // the same authored position. Export keeps their pool
        // order (mergeAuthoredPool); print must match, not
        // reverse them by inserting each at the same index.
        val doc = PrintDocumentBuilders.deck(
            deck(), PrintOptions(),
            examGradeEntries = listOf(
                PreservedPrintQuestion(computation, position = 1),
                PreservedPrintQuestion(essay, position = 1),
            ),
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(
            listOf(
                "Native 1?", "6 * 7?", "Discuss cells.", "Native 2?",
            ),
            questions.map { it.prompt.plainText },
        )
        assertEquals(listOf(1, 2, 3, 4), questions.map { it.number })
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(
            listOf("Yes 1", "42 (±0.5)", "Model answer", "Yes 2"),
            key.map { it.answer.plainText },
        )
    }

    @Test
    fun flashcardsPoolAndRangeFollowAuthoredOrder() {
        // Authored pool: n1, computation, n2, essay, then the
        // legacy unpositioned table card appends.
        val entries = listOf(
            PreservedPrintQuestion(computation, position = 1),
            PreservedPrintQuestion(essay, position = 3),
            PreservedPrintQuestion(tableQuestion),
        )
        val options = PrintOptions(
            deckPrintMode = DeckPrintMode.FLASHCARDS,
        )
        val doc = PrintDocumentBuilders.deck(
            deck(), options, examGradeEntries = entries,
        )
        assertEquals(5, doc.flashcardPoolSize)
        val fronts = doc.blocks
            .filterIsInstance<PrintBlock.Flashcard>()
            .map { it.front }
        assertTrue(fronts[0].plainText.contains("Native 1?"))
        assertTrue(fronts[1].plainText.contains("6 * 7?"))
        assertTrue(fronts[2].plainText.contains("Native 2?"))
        assertTrue(fronts[3].plainText.contains("Discuss cells."))
        assertTrue(fronts[4].plainText.contains("Which row is largest?"))

        // Range counts into the authored pool: 2..3 is the
        // computation card and n2.
        val ranged = PrintDocumentBuilders.deck(
            deck(),
            options.copy(
                flashcardSelectionMode = FlashcardSelectionMode.RANGE,
                flashcardSelectionStart = 2,
                flashcardSelectionEnd = 3,
            ),
            examGradeEntries = entries,
        )
        val rangedCards = ranged.blocks
            .filterIsInstance<PrintBlock.Flashcard>()
        assertEquals(2, rangedCards.size)
        assertTrue(rangedCards[0].front.plainText.contains("6 * 7?"))
        assertTrue(rangedCards[1].front.plainText.contains("Native 2?"))
    }

    @Test
    fun deckAsExamInterleavesPoolMarksAndKey() {
        // Authored pool: n1, computation, n2, essay (legacy).
        val doc = PrintDocumentBuilders.exam(
            title = "Cells",
            subject = "Science",
            questions = deck().activeQuestions,
            options = PrintOptions(),
            pointsPerQuestion = 1.0,
            examGradeEntries = listOf(
                PreservedPrintQuestion(computation, position = 1),
                PreservedPrintQuestion(essay),
            ),
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(
            listOf(
                "Native 1?", "6 * 7?", "Native 2?", "Discuss cells.",
            ),
            questions.map { it.prompt.plainText },
        )
        assertEquals(
            listOf(1.0, 3.0, 1.0, 5.0),
            questions.map { it.points },
        )
        assertEquals(10.0, doc.examHeader!!.totalPoints!!, 0.0)
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(listOf(1, 2, 3, 4), key.map { it.number })
        assertEquals("42 (±0.5)", key[1].answer.plainText)
    }

    // ------------------------------------------------ module / course

    private fun checkpoint(id: String, questionId: String) =
        ContentBlock(
            id = BlockId(id),
            type = BlockType.CHECKPOINT,
            questionId = QuestionId(questionId),
        )

    @Test
    fun moduleCheckpointResolvesPreservedExamGradeQuestion() {
        val module = StudyModule(
            id = ModuleId("m1"),
            title = "Cells",
            subject = "Science",
            blocks = listOf(
                checkpoint("b1", "n1"),
                checkpoint("b2", "e-computation"),
                checkpoint("b3", "n2"),
                checkpoint("b4", "missing"),
            ),
            questions = listOf(native(1), native(2)),
        )
        val entries = listOf(
            PreservedPrintQuestion(
                computation, container = "module", containerId = "m1",
            ),
        )
        val doc = PrintDocumentBuilders.module(
            module, PrintOptions(), examGradeEntries = entries,
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        // One checkpoint sequence across native + preserved;
        // the dangling checkpoint still drops.
        assertEquals(
            listOf("Native 1?", "6 * 7?", "Native 2?"),
            questions.map { it.prompt.plainText },
        )
        assertEquals(listOf(1, 2, 3), questions.map { it.number })
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(1, key.size)
        assertEquals(2, key.single().number)
        assertEquals("42 (±0.5)", key.single().answer.plainText)

        // Key off: the question still prints, no key entry.
        val noKey = PrintDocumentBuilders.module(
            module,
            PrintOptions(includeAnswerKey = false),
            examGradeEntries = entries,
        )
        assertEquals(
            3,
            noKey.blocks
                .filterIsInstance<PrintBlock.QuestionBlock>().size,
        )
        assertFalse(
            noKey.blocks.any { it is PrintBlock.AnswerKeyEntry },
        )

        // An entry tagged for another module never resolves here.
        val other = PrintDocumentBuilders.module(
            module, PrintOptions(),
            examGradeEntries = listOf(
                PreservedPrintQuestion(
                    computation,
                    container = "module", containerId = "other",
                ),
            ),
        )
        assertEquals(
            listOf("Native 1?", "Native 2?"),
            other.blocks.filterIsInstance<PrintBlock.QuestionBlock>()
                .map { it.prompt.plainText },
        )
    }

    @Test
    fun courseLessonCheckpointAndAssessmentsIncludePreserved() {
        val lesson = Lesson(
            id = LessonId("l1"),
            title = "Organelles",
            blocks = listOf(
                checkpoint("b1", "n1"),
                checkpoint("b2", "e-essay"),
            ),
            questions = listOf(native(1)),
        )
        val quiz = Assessment(
            id = AssessmentId("qz"),
            title = "Quiz",
            questions = listOf(native(11), native(12)),
        )
        val finalExam = Assessment(
            id = AssessmentId("fin"),
            title = "Final",
            questions = listOf(native(21)),
        )
        val course = Course(
            id = CourseId("c1"),
            title = "Biology",
            subject = "Science",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("cm1"),
                    title = "Cells",
                    lessons = listOf(lesson),
                    quiz = quiz,
                ),
            ),
            finalExam = finalExam,
        )
        val finalComputation = computation.copy(
            id = "e-final", question = "Final computation?",
        )
        val doc = PrintDocumentBuilders.course(
            course, PrintOptions(),
            examGradeEntries = listOf(
                PreservedPrintQuestion(
                    essay, container = "lesson", containerId = "l1",
                ),
                // Quiz authored pool: n11, computation, n12,
                // then the legacy table question appends.
                PreservedPrintQuestion(
                    computation, position = 1,
                    container = "assessment", containerId = "qz",
                ),
                PreservedPrintQuestion(
                    tableQuestion,
                    container = "assessment", containerId = "qz",
                ),
                // Final authored pool: computation, n21.
                PreservedPrintQuestion(
                    finalComputation, position = 0,
                    container = "assessment", containerId = "fin",
                ),
            ),
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(
            listOf(
                // Lesson checkpoints.
                "Native 1?", "Discuss cells.",
                // Quiz, interleaved.
                "Native 11?", "6 * 7?", "Native 12?",
                "Which row is largest?",
                // Final exam, interleaved.
                "Final computation?", "Native 21?",
            ),
            questions.map { it.prompt.plainText },
        )
        assertEquals(
            listOf(1, 2, 1, 2, 3, 4, 1, 2),
            questions.map { it.number },
        )
        // Lesson key inline; quiz + final keys under headings,
        // numbering matching their questions.
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(
            listOf(2, 1, 2, 3, 4, 1, 2),
            key.map { it.number },
        )
        assertEquals(
            listOf(
                "Model answer", "Yes 11", "42 (±0.5)", "Yes 12",
                "B", "42 (±0.5)", "Yes 21",
            ),
            key.map { it.answer.plainText },
        )
        assertEquals(
            2,
            doc.blocks.filterIsInstance<PrintBlock.Heading>()
                .count { it.text.plainText == "Answer key" },
        )
    }

    @Test
    fun courseQuizOfOnlyPreservedQuestionsStillPrintsKey() {
        val course = Course(
            id = CourseId("c1"),
            title = "Biology",
            subject = "Science",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("cm1"),
                    title = "Cells",
                    quiz = Assessment(
                        id = AssessmentId("qz"),
                        title = "Quiz",
                        questions = emptyList(),
                    ),
                ),
            ),
        )
        val doc = PrintDocumentBuilders.course(
            course, PrintOptions(),
            examGradeEntries = listOf(
                PreservedPrintQuestion(
                    computation, position = 0,
                    container = "assessment", containerId = "qz",
                ),
            ),
        )
        val questions = doc.blocks
            .filterIsInstance<PrintBlock.QuestionBlock>()
        assertEquals(listOf("6 * 7?"), questions.map { it.prompt.plainText })
        val key = doc.blocks.filterIsInstance<PrintBlock.AnswerKeyEntry>()
        assertEquals(listOf(1), key.map { it.number })
        assertTrue(
            doc.blocks.filterIsInstance<PrintBlock.Heading>()
                .any { it.text.plainText == "Answer key" },
        )
    }
}
