package io.github.frxdwashere.knowly.feature.reader

import io.github.frxdwashere.knowly.core.domain.grade
import io.github.frxdwashere.knowly.core.domain.present
import io.github.frxdwashere.knowly.core.model.Assessment
import io.github.frxdwashere.knowly.core.model.AssessmentId
import io.github.frxdwashere.knowly.core.model.BlockId
import io.github.frxdwashere.knowly.core.model.BlockType
import io.github.frxdwashere.knowly.core.model.ContentBlock
import io.github.frxdwashere.knowly.core.model.ContentBlockData
import io.github.frxdwashere.knowly.core.model.CheatPoint
import io.github.frxdwashere.knowly.core.model.CheatPointId
import io.github.frxdwashere.knowly.core.model.CheatSection
import io.github.frxdwashere.knowly.core.model.CheatSectionId
import io.github.frxdwashere.knowly.core.model.Course
import io.github.frxdwashere.knowly.core.model.CourseId
import io.github.frxdwashere.knowly.core.model.CourseModule
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.CourseModuleId
import io.github.frxdwashere.knowly.core.model.Lesson
import io.github.frxdwashere.knowly.core.model.LessonId
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.ModuleId
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.StudyModule
import io.github.frxdwashere.knowly.data.library.StructuredSearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderLogicTest {

    private fun question(
        type: QuestionType,
        answer: String = "",
        options: List<String> = emptyList(),
        correctOptions: List<String> = emptyList(),
        items: List<String> = emptyList(),
        pairs: List<MatchPair> = emptyList(),
        blanks: List<String> = emptyList(),
        wordBank: List<String> = emptyList(),
    ) = Question(
        id = QuestionId("q-${type.wireName}"),
        type = type,
        question = "Prompt?",
        answer = answer,
        options = options,
        correctOptions = correctOptions,
        items = items,
        pairs = pairs,
        blanks = blanks,
        wordBank = wordBank,
    )

    private fun assertGrades(
        question: Question,
        draft: AnswerDraft,
        expected: Boolean,
    ) {
        val submission = draft.submission(question)
        assertEquals(
            "submission for ${question.type}",
            expected,
            submission != null && grade(question, submission).correct,
        )
    }

    @Test
    fun checkpointDraftsAllNineTypes() {
        val mc = question(
            QuestionType.MULTIPLE_CHOICE, answer = "B",
            options = listOf("A", "B", "C"),
        )
        assertFalse(AnswerDraft().isReady(mc))
        assertGrades(mc, AnswerDraft(text = "B"), true)
        assertGrades(mc, AnswerDraft(text = "A"), false)

        val tf = question(QuestionType.TRUE_FALSE, answer = "true")
        assertGrades(tf, AnswerDraft(text = "true"), true)
        assertGrades(tf, AnswerDraft(text = "false"), false)

        val ms = question(
            QuestionType.MULTIPLE_SELECT,
            options = listOf("A", "B", "C"),
            correctOptions = listOf("A", "C"),
        )
        assertGrades(ms, AnswerDraft(selected = setOf("C", "A")), true)
        assertGrades(ms, AnswerDraft(selected = setOf("A")), false)

        val fill = question(QuestionType.FILL_BLANK, answer = "mitochondria")
        assertGrades(fill, AnswerDraft(text = "Mitochondria"), true)
        assertGrades(fill, AnswerDraft(text = "nucleus"), false)

        val short = question(
            QuestionType.SHORT_ANSWER, answer = "plants make food from sunlight",
        )
        assertGrades(
            short,
            AnswerDraft(text = "plants make food from sunlight"),
            true,
        )

        val flash = question(QuestionType.FLASHCARD, answer = "back")
        assertFalse(AnswerDraft(revealed = true).isReady(flash))
        assertGrades(flash, AnswerDraft(revealed = true, selfGrade = true), true)
        assertGrades(
            flash, AnswerDraft(revealed = true, selfGrade = false), false,
        )

        val ordering = question(
            QuestionType.ORDERING, items = listOf("first", "second", "third"),
        )
        assertGrades(
            ordering,
            AnswerDraft(sequence = listOf("first", "second", "third")),
            true,
        )
        assertGrades(
            ordering,
            AnswerDraft(sequence = listOf("second", "first", "third")),
            false,
        )

        val matching = question(
            QuestionType.MATCHING,
            pairs = listOf(MatchPair("PH", "Manila"), MatchPair("JP", "Tokyo")),
        )
        assertFalse(AnswerDraft(pairs = mapOf("PH" to "Manila")).isReady(matching))
        assertGrades(
            matching,
            AnswerDraft(pairs = mapOf("PH" to "Manila", "JP" to "Tokyo")),
            true,
        )
        assertGrades(
            matching,
            AnswerDraft(pairs = mapOf("PH" to "Tokyo", "JP" to "Manila")),
            false,
        )

        val wordBank = question(
            QuestionType.WORD_BANK,
            blanks = listOf("sun", "moon"),
            wordBank = listOf("sun", "moon", "star"),
        )
        assertFalse(AnswerDraft(sequence = listOf("sun", "")).isReady(wordBank))
        assertGrades(
            wordBank, AnswerDraft(sequence = listOf("sun", "moon")), true,
        )
        assertGrades(
            wordBank, AnswerDraft(sequence = listOf("moon", "sun")), false,
        )
    }

    @Test
    fun draftForPresentedOrderingAndWordBank() {
        val ordering = question(
            QuestionType.ORDERING, items = listOf("a", "b", "c", "d"),
        )
        val presented = present(ordering, seed = 42)
        val draft = draftFor(presented)
        assertEquals(presented.items.toSet(), draft.sequence.toSet())
        // Deranged presentation: not already solved.
        assertFalse(draft.sequence == ordering.items)

        val wordBank = question(
            QuestionType.WORD_BANK, blanks = listOf("x", "y"),
            wordBank = listOf("x", "y", "z"),
        )
        assertEquals(
            listOf("", ""),
            draftFor(present(wordBank, seed = 1)).sequence,
        )
    }

    @Test
    fun correctAnswerTextPerType() {
        assertEquals(
            "A, C",
            correctAnswerText(
                question(
                    QuestionType.MULTIPLE_SELECT,
                    correctOptions = listOf("A", "C"),
                ), "True", "False",
            ),
        )
        assertEquals(
            "PH → Manila; JP → Tokyo",
            correctAnswerText(
                question(
                    QuestionType.MATCHING,
                    pairs = listOf(
                        MatchPair("PH", "Manila"), MatchPair("JP", "Tokyo"),
                    ),
                ), "True", "False",
            ),
        )
        // QA SS-D3 residual: true/false feedback/review localizes,
        // never the lowercase wire values.
        assertEquals(
            "Tama",
            correctAnswerText(
                question(QuestionType.TRUE_FALSE, answer = "true"),
                "Tama", "Mali",
            ),
        )
        assertEquals(
            "Mali",
            correctAnswerText(
                question(QuestionType.TRUE_FALSE, answer = "false"),
                "Tama", "Mali",
            ),
        )
        assertEquals(
            "Tama",
            draftAnswerText(
                question(QuestionType.TRUE_FALSE, answer = "false"),
                AnswerDraft(text = "true"), "Tama", "Mali",
            ),
        )
        )
    }

    @Test
    fun movedReordersWithinBounds() {
        assertEquals(
            listOf("b", "a", "c"), listOf("a", "b", "c").moved(0, 1),
        )
        assertEquals(
            listOf("a", "b", "c"), listOf("a", "b", "c").moved(0, -1),
        )
        assertEquals(
            listOf("a", "b", "c"), listOf("a", "b", "c").moved(2, 1),
        )
    }

    // ------------------------------------------------------------ assessment

    @Test
    fun assessmentGradingAndPassing() {
        val assessment = Assessment(
            id = AssessmentId("exam"),
            title = "Final",
            questions = listOf(
                question(QuestionType.MULTIPLE_CHOICE, answer = "B"),
                question(QuestionType.TRUE_FALSE, answer = "true"),
                question(QuestionType.FILL_BLANK, answer = "sun"),
                question(QuestionType.SHORT_ANSWER, answer = "moon"),
            ),
            passingScore = 75.0,
        )
        val drafts = listOf(
            AnswerDraft(text = "B"),
            AnswerDraft(text = "true"),
            AnswerDraft(text = "sun"),
            AnswerDraft(), // unanswered grades wrong
        )
        val outcome = gradeAssessment(assessment, drafts)
        assertEquals(3, outcome.score)
        assertEquals(4, outcome.total)
        assertEquals(75.0, outcome.percentage, 0.001)
        assertTrue(outcome.passed)
        assertEquals(listOf(true, true, true, false), outcome.correctByIndex)
        assertEquals(1, unansweredCount(assessment, drafts))
    }

    @Test
    fun assessmentExamGradeDirectWeightedPartialAndSelfMark() {
        val assessment = Assessment(
            id = AssessmentId("quiz"),
            title = "Quiz",
            questions = listOf(
                question(QuestionType.MULTIPLE_CHOICE, answer = "B"),
            ),
            passingScore = 50.0,
        )
        val computation = ExamQuestion(
            id = "calc",
            type = ExamQuestionType.COMPUTATION,
            question = "6 x 12?",
            answer = "72",
            numeric = NumericAnswer(value = 72.0),
            points = 2.0,
        )
        val essay = ExamQuestion(
            id = "essay",
            type = ExamQuestionType.ESSAY,
            question = "Explain cells.",
            answer = "Model answer",
            points = 4.0,
        )
        val flashcard = ExamQuestion(
            id = "card",
            type = ExamQuestionType.FLASHCARD,
            question = "Powerhouse?",
            answer = "Mitochondria",
            points = 1.0,
        )
        val exam = listOf(computation, essay, flashcard)
        assertTrue(examQuestionNeedsSelfMark(essay))
        assertFalse(examQuestionNeedsSelfMark(flashcard))
        assertEquals(
            2,
            unansweredCount(
                assessment,
                listOf(AnswerDraft(text = "B")),
                exam,
                mapOf("calc" to "72"),
            ),
        )
        // No self-mark yet: essay earns nothing (never auto-passed).
        val unmarked = gradeAssessment(
            assessment,
            listOf(AnswerDraft(text = "B")),
            exam,
            mapOf("calc" to "72", "essay" to "Cells...", "card" to "got-it"),
        )
        assertEquals(4.0, unmarked.earnedMarks, 0.001)
        assertEquals(8.0, unmarked.possibleMarks, 0.001)
        assertEquals(50.0, unmarked.percentage, 0.001)
        assertTrue(unmarked.passed)
        assertEquals(4, unmarked.total)
        // Half self-mark adds 2 of the essay's 4 marks.
        val marked = gradeAssessment(
            assessment,
            listOf(AnswerDraft(text = "B")),
            exam,
            mapOf("calc" to "72", "essay" to "Cells...", "card" to "missed-it"),
            selfMarks = mapOf("essay" to 0.5),
        )
        assertEquals(5.0, marked.earnedMarks, 0.001)
        assertEquals(listOf(1.0, 1.0, 0.5, 0.0), marked.fractionByIndex)
        // Exam-only assessment (no regular questions) still sits.
        val examOnly = gradeAssessment(
            assessment.copy(questions = emptyList()),
            emptyList(),
            listOf(computation),
            mapOf("calc" to "72"),
        )
        assertEquals(100.0, examOnly.percentage, 0.001)
        assertTrue(examOnly.passed)
    }

    @Test
    fun assessmentTimer() {
        assertNull(remainingMs(null, startedAtMs = 0, nowMs = 0))
        assertEquals(
            30_000L,
            remainingMs(1.0, startedAtMs = 0, nowMs = 30_000),
        )
        assertEquals(
            0L, remainingMs(1.0, startedAtMs = 0, nowMs = 999_999),
        )
        assertEquals("1:05", formatCountdown(65_000))
        assertEquals("1:01:01", formatCountdown(3_661_000))
    }

    @Test
    fun countdownTickWakesOncePerDisplayedSecond() {
        // Display rounds up: 6.5s shows 0:07 until 6.0s, then 0:06.
        assertEquals(500L, countdownTickDelayMs(6_500L))
        assertEquals(1_000L, countdownTickDelayMs(6_000L))
        assertEquals(1L, countdownTickDelayMs(6_001L))
        // Never sleeps past the deadline; expired wakes at once.
        assertEquals(250L, countdownTickDelayMs(250L))
        assertEquals(0L, countdownTickDelayMs(0L))
        assertEquals(0L, countdownTickDelayMs(-5L))
    }

    @Test
    fun cheatFilterKeepsTitleMatchesWholeAndDropsEmptySections() {
        val sections = listOf(
            CheatSection(
                id = CheatSectionId("s1"),
                title = "Acids",
                points = listOf(
                    CheatPoint(CheatPointId("p1"), "pH below 7"),
                    CheatPoint(CheatPointId("p2"), "Turns litmus red"),
                ),
            ),
            CheatSection(
                id = CheatSectionId("s2"),
                title = "Bases",
                points = listOf(
                    CheatPoint(CheatPointId("p3"), "pH above 7"),
                ),
            ),
        )
        // Blank query: same instance, lazy list identity is stable.
        assertSame(sections, filterCheatSections(sections, "  "))
        // Title match keeps every point in that section only.
        val byTitle = filterCheatSections(sections, "acid")
        assertEquals(1, byTitle.size)
        assertEquals(2, byTitle[0].points.size)
        // Point match keeps only matching points, across sections.
        val byPoint = filterCheatSections(sections, "PH")
        assertEquals(2, byPoint.size)
        assertEquals(listOf("p1"), byPoint[0].points.map { it.id.value })
        assertEquals(listOf("p3"), byPoint[1].points.map { it.id.value })
        assertTrue(filterCheatSections(sections, "zzz").isEmpty())
    }

    // ------------------------------------------------------------ progress

    @Test
    fun scrollFractionBounds() {
        // Shorter than viewport: fully read.
        assertEquals(
            1.0,
            scrollReadFraction(0, 0, 100, totalItems = 3, visibleItems = 5),
            0.001,
        )
        assertEquals(
            0.0,
            scrollReadFraction(0, 0, 100, totalItems = 10, visibleItems = 2),
            0.001,
        )
        assertEquals(
            1.0,
            scrollReadFraction(8, 0, 100, totalItems = 10, visibleItems = 2),
            0.001,
        )
        val mid = scrollReadFraction(4, 50, 100, totalItems = 10, visibleItems = 2)
        assertTrue(mid in 0.5..0.6)
        assertEquals(0, percentOf(Double.NaN))
        assertEquals(100, percentOf(1.4))
        assertEquals(33, percentOf(0.333))
    }

    // ------------------------------------------------------------ charts

    @Test
    fun chartNormalisation() {
        val data = chartData(
            labels = listOf("A", "B", "C"),
            values = listOf(10.0, 30.0, -20.0),
        )
        assertEquals(3, data.size)
        assertEquals(1.0, data[1].fractionOfMax, 0.001)
        assertEquals(0.25, data[0].shareOfTotal, 0.001)
        assertEquals(0.0, data[2].shareOfTotal, 0.001)
        assertTrue(chartData(emptyList(), listOf(Double.NaN)).isEmpty())
        assertEquals("30 kg", formatChartValue(30.0, "kg"))
        assertEquals("2.5", formatChartValue(2.5, null))
    }

    // ------------------------------------------------------------ routing

    @Test
    fun searchHitRouting() {
        assertEquals(
            ReaderDestination.CourseDetail("c1"),
            destinationForHit(
                StructuredSearchHit("course", "c1", null, "Course"),
            ),
        )
        assertEquals(
            ReaderDestination.Lesson("c1", "l1"),
            destinationForHit(
                StructuredSearchHit("lesson", "c1", "l1", "Lesson"),
            ),
        )
        assertEquals(
            ReaderDestination.CheatSheet("s1"),
            destinationForHit(
                StructuredSearchHit("cheat-sheet", "s1", null, "Sheet"),
            ),
        )
        // Block hits need resolution against loaded content.
        assertNull(
            destinationForHit(
                StructuredSearchHit("block", "c1", "b1", "Block"),
            ),
        )
    }

    @Test
    fun blockHitResolution() {
        val course = Course(
            id = CourseId("c1"),
            title = "Course",
            modules = listOf(
                CourseModule(
                    id = CourseModuleId("m1"),
                    title = "Module",
                    lessons = listOf(
                        Lesson(
                            id = LessonId("l1"),
                            title = "Lesson",
                            blocks = listOf(
                                ContentBlock(
                                    id = BlockId("b1"),
                                    type = BlockType.MARKDOWN,
                                    markdown = "hi",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(
            ReaderDestination.Lesson("c1", "l1", "b1"),
            blockDestination(course, null, "b1"),
        )
        assertEquals(
            ReaderDestination.CourseDetail("c1"),
            blockDestination(course, null, "missing"),
        )
        val module = StudyModule(id = ModuleId("mod1"), title = "Module")
        assertEquals(
            ReaderDestination.Module("mod1", "b9"),
            blockDestination(null, module, "b9"),
        )
        assertNull(blockDestination(null, null, "b1"))
    }

    @Test
    fun blockDisplayability() {
        assertTrue(
            ContentBlock(
                id = BlockId("u"), type = null, typeName = "future-block",
                data = ContentBlockData.Unknown("{}"),
            ).hasDisplayableContent(),
        )
        assertFalse(
            ContentBlock(
                id = BlockId("e"), type = BlockType.MARKDOWN, markdown = "  ",
            ).hasDisplayableContent(),
        )
        assertTrue(
            ContentBlock(
                id = BlockId("d"), type = BlockType.DIVIDER,
            ).hasDisplayableContent(),
        )
        assertFalse(
            ContentBlock(
                id = BlockId("c"), type = BlockType.CHECKPOINT,
            ).hasDisplayableContent(),
        )
    }

    @Test
    fun wordBankAvailabilityCountsDuplicates() {
        // Nothing placed: every slot usable, duplicates included.
        assertEquals(
            listOf(true, true, true),
            wordBankAvailability(listOf("a", "b", "a"), emptyList()),
        )
        // One "a" placed of two in the pool: both "a" slots stay
        // usable (matches the old per-chip count comparison).
        assertEquals(
            listOf(true, true, true),
            wordBankAvailability(listOf("a", "b", "a"), listOf("a")),
        )
        // Both copies placed: "a" slots exhausted, "b" untouched.
        assertEquals(
            listOf(false, true, false),
            wordBankAvailability(
                listOf("a", "b", "a"), listOf("a", "a"),
            ),
        )
        // Blank slots in the placed sequence never exhaust a word.
        assertEquals(
            listOf(true),
            wordBankAvailability(listOf("a"), listOf("", "")),
        )
        assertEquals(
            emptyList<Boolean>(),
            wordBankAvailability(emptyList(), listOf("a")),
        )
    }
}
