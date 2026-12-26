package io.github.frxdwashere.knowly.core.domain

import io.github.frxdwashere.knowly.core.model.ChecklistStep
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamPart
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.GridSpec
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.Tier2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Web answers.ts parity vectors (PR #94 exams.test.ts + grading rules). */
class ExamGradingTest {

    private fun q(
        type: ExamQuestionType,
        answer: String = "",
        question: String = "Q?",
        options: List<String> = emptyList(),
        correctOptions: List<String> = emptyList(),
        items: List<String> = emptyList(),
        pairs: List<MatchPair> = emptyList(),
        blanks: List<String> = emptyList(),
        wordBank: List<String> = emptyList(),
        stimulus: String? = null,
        explanation: String? = null,
        numeric: NumericAnswer? = null,
        rubric: List<RubricCriterion> = emptyList(),
        parts: List<ExamPart> = emptyList(),
        points: Double = 1.0,
        grid: GridSpec? = null,
        checklist: List<ChecklistStep> = emptyList(),
        tier2: Tier2? = null,
    ) = ExamQuestion(
        id = "q1", type = type, question = question, answer = answer,
        options = options, correctOptions = correctOptions, items = items,
        pairs = pairs, blanks = blanks, wordBank = wordBank, stimulus = stimulus,
        explanation = explanation, numeric = numeric, rubric = rubric, parts = parts,
        points = points, grid = grid, checklist = checklist, tier2 = tier2,
    )

    private fun fraction(
        question: ExamQuestion,
        given: String,
        selfMark: Double? = null,
    ): Double = gradeExamQuestionFraction(question, given, selfMark)

    @Test
    fun `exactMarks trims dust rounding half-up like web Math round`() {
        assertEquals(3.5, exactMarks(3.5), 0.0)
        // 2.5e-6 tie: half-up gives 3e-6, ties-to-even would give 2e-6.
        assertEquals(0.000003, exactMarks(0.0000025), 0.0)
    }

    @Test
    fun `compound codec round-trips separators and backslashes`() {
        val parts = listOf("a | b", "C:\\temp", "x => y", "")
        assertEquals(parts, decodeCompoundAnswer(encodeCompoundAnswer(parts)))
        val pairs = listOf(MatchPair("a | b", "x => y"), MatchPair("left", "right"))
        assertEquals(pairs, decodePairAnswer(encodePairAnswer(pairs)))
        // Ordinary answers encode to themselves (legacy compatibility).
        assertEquals("Mars | Venus", encodeCompoundAnswer(listOf("Mars", "Venus")))
    }

    @Test
    fun `computation uses tolerance and strict numeric parsing`() {
        val question = q(
            ExamQuestionType.COMPUTATION,
            answer = "72",
            numeric = NumericAnswer(72.0, tolerance = 0.5, unit = "km/h"),
        )
        assertEquals(1.0, fraction(question, "72.4"), 0.0)
        assertEquals(1.0, fraction(question, "72 km/h"), 0.0)
        assertEquals(0.0, fraction(question, "80"), 0.0)
        assertEquals(0.0, fraction(question, ""), 0.0)
        assertEquals(0.5, parseNumericAnswer(".5"), 0.0)
        assertTrue(parseNumericAnswer("").isNaN())
    }

    @Test
    fun `cloze and parts earn per-part partial credit`() {
        val cloze = q(
            ExamQuestionType.CLOZE_PASSAGE,
            blanks = listOf("sun", "moon"),
            stimulus = "The ___ rises and the ___ sets.",
        )
        assertEquals(0.5, fraction(cloze, "sun | fire"), 0.0)
        assertEquals(1.0, fraction(cloze, "Sun | Moon"), 0.0)

        val parts = listOf(
            ExamPart("p1", "a", "2+2?", "4", points = 1.0),
            ExamPart("p2", "b", "3+3?", "6", points = 3.0),
        )
        for (type in listOf(
            ExamQuestionType.MULTI_PART, ExamQuestionType.PASSAGE_SET,
            ExamQuestionType.CASE_SET, ExamQuestionType.SOURCE_ANALYSIS,
        )) {
            val question = q(type, parts = parts, stimulus = "Stimulus.")
            assertEquals(type.wireName, 0.25, fraction(question, "4 | 7"), 0.0)
            assertEquals(type.wireName, 1.0, fraction(question, "4 | 6"), 0.0)
        }
    }

    @Test
    fun `ranking partial credit is Kendall pair based`() {
        val question = q(ExamQuestionType.RANKING, items = listOf("a", "b", "c"))
        assertEquals(1.0, fraction(question, "a | b | c"), 0.0)
        assertEquals(0.0, fraction(question, "c | b | a"), 0.0)
        assertEquals(2.0 / 3, fraction(question, "b | a | c"), 1e-9)
    }

    @Test
    fun `two-tier confidence grid and odd-one-out weighting`() {
        val twoTier = q(
            ExamQuestionType.TWO_TIER,
            answer = "Yes",
            options = listOf("Yes", "No"),
            tier2 = Tier2("Why?", listOf("Because X", "Because Y"), "Because X"),
        )
        assertEquals(0.5, fraction(twoTier, "Yes | Because Y"), 0.0)
        assertEquals(1.0, fraction(twoTier, "Yes | Because X"), 0.0)

        val confidence = q(
            ExamQuestionType.CONFIDENCE_MC,
            answer = "Mars",
            options = listOf("Mars", "Venus"),
        )
        assertEquals(1.0, fraction(confidence, "Mars | 3"), 1e-9)
        assertTrue(fraction(confidence, "Mars | 1") < 1.0)
        assertEquals(0.0, fraction(confidence, "Venus | 3"), 0.0)
        assertEquals(0.0, fraction(confidence, " | 1"), 0.0) // confidence alone: nothing

        val grid = q(
            ExamQuestionType.GRID_SELECTION,
            grid = GridSpec(listOf("R1"), listOf("C1", "C2"), listOf("R1 × C1")),
        )
        assertEquals(1.0, fraction(grid, "[\"R1 × C1\"]"), 0.0)
        assertEquals(0.0, fraction(grid, "[\"R1 × C1\",\"R1 × C2\"]"), 0.0)
        // Duplicates do not double-count.
        assertEquals(1.0, fraction(grid, "[\"R1 × C1\",\"R1 × C1\"]"), 0.0)

        val odd = q(
            ExamQuestionType.ODD_ONE_OUT,
            answer = "banana",
            options = listOf("apple", "banana"),
            explanation = "banana is yellow fruit",
        )
        assertEquals(0.0, fraction(odd, "apple | banana is yellow fruit"), 0.0)
        assertEquals(0.7, fraction(odd, "banana | "), 1e-9)
        assertTrue(fraction(odd, "banana | banana is yellow fruit") > 0.9)
        assertEquals(1.0, fraction(odd, "banana | x", selfMark = 1.0), 1e-9)
    }

    @Test
    fun `self-marked types never auto-pass`() {
        val essay = q(
            ExamQuestionType.ESSAY,
            answer = "Model answer",
            rubric = listOf(RubricCriterion("Names it", 2.0)),
        )
        assertEquals(0.0, fraction(essay, "A long essay…"), 0.0)
        assertEquals(0.8, fraction(essay, "A long essay…", selfMark = 0.8), 0.0)
        assertFalse(checkExamAnswer(essay, "Model answer"))

        val short = q(
            ExamQuestionType.SHORT_RESPONSE,
            answer = "Model",
            rubric = listOf(RubricCriterion("Point", 1.0)),
        )
        assertEquals(0.0, fraction(short, "Model"), 0.0)
        assertEquals(0.5, fraction(short, "Model", selfMark = 0.5), 0.0)

        val practical = q(
            ExamQuestionType.PRACTICAL_TASK,
            checklist = listOf(
                ChecklistStep("Set up", 1.0),
                ChecklistStep("Measure", 3.0),
            ),
        )
        assertEquals(0.75, fraction(practical, "[1]"), 0.0)
        assertEquals(1.0, fraction(practical, "[0,1]"), 0.0)
        assertEquals(0.0, fraction(practical, "done"), 0.0)
    }

    @Test
    fun `choice-like exam types grade by exact option`() {
        for (type in listOf(
            ExamQuestionType.TABLE_INTERPRETATION, ExamQuestionType.CHART_READING,
            ExamQuestionType.ERROR_SPOTTING, ExamQuestionType.ASSERTION_REASON,
            ExamQuestionType.MULTIPLE_CHOICE,
        )) {
            val question = q(type, answer = "1.2", options = listOf("1.2", "12"))
            assertEquals(type.wireName, 1.0, fraction(question, "1.2"), 0.0)
            // Decimal point is meaning: "12" must not pass for "1.2".
            assertEquals(type.wireName, 0.0, fraction(question, "12"), 0.0)
        }
    }

    @Test
    fun `sentence correction requires the actual fix`() {
        val question = q(
            ExamQuestionType.SENTENCE_CORRECTION,
            question = "Correct: She dont like apples very much at all today.",
            answer = "She doesn't like apples very much at all today.",
        )
        assertTrue(checkExamAnswer(question, "She doesn't like apples very much at all today."))
        // The unchanged error is similar but must fail.
        assertFalse(checkExamAnswer(question, "She dont like apples very much at all today."))
    }

    @Test
    fun `diagram labelling is order-insensitive with partial credit`() {
        val question = q(
            ExamQuestionType.DIAGRAM_LABELLING,
            pairs = listOf(MatchPair("A", "nucleus"), MatchPair("B", "membrane")),
        )
        assertEquals(
            1.0,
            fraction(question, "B => membrane | A => nucleus"),
            0.0,
        )
        assertEquals(0.5, fraction(question, "A => nucleus | B => nucleus"), 0.0)
    }

    @Test
    fun `original nine keep partial credit in exam grading`() {
        val matching = q(
            ExamQuestionType.MATCHING,
            pairs = listOf(MatchPair("Force", "newton"), MatchPair("Energy", "joule")),
        )
        assertEquals(0.5, fraction(matching, "Energy => joule"), 0.0)
        val ordering = q(ExamQuestionType.ORDERING, items = listOf("a", "b", "c"))
        assertEquals(1.0 / 3, fraction(ordering, "a | c | b"), 1e-9)
        val wordBank = q(
            ExamQuestionType.WORD_BANK,
            blanks = listOf("cat", "dog"),
            wordBank = listOf("cat", "dog", "fish"),
        )
        assertEquals(0.5, fraction(wordBank, "cat | fish"), 0.0)
        val multi = q(
            ExamQuestionType.MULTIPLE_SELECT,
            options = listOf("a", "b", "c"),
            correctOptions = listOf("a", "b"),
        )
        assertEquals(1.0, fraction(multi, "[\"a\",\"b\"]"), 0.0)
        assertEquals(0.0, fraction(multi, "[\"a\",\"c\"]"), 0.0)
        assertEquals(0.5, fraction(multi, "[\"a\"]"), 0.0)
        assertEquals(
            1.0,
            fraction(q(ExamQuestionType.TRUE_FALSE, answer = "true"), "True"),
            0.0,
        )
        assertEquals(
            1.0,
            fraction(q(ExamQuestionType.FILL_BLANK, answer = "Manila"), "manila"),
            0.0,
        )
        assertEquals(
            0.0,
            fraction(q(ExamQuestionType.FLASHCARD, answer = "back"), "back"),
            0.0,
        )
    }

    @Test
    fun `whole paper grading binds fingerprint and pass mark`() {
        val exam = Exam(
            id = "exam-1",
            title = "Paper",
            passingScore = 60.0,
            sections = listOf(
                ExamSection(
                    id = "s1",
                    title = "A",
                    questions = listOf(
                        q(
                            ExamQuestionType.MULTIPLE_CHOICE,
                            answer = "Mars",
                            options = listOf("Mars", "Venus"),
                            points = 2.0,
                        ),
                        q(
                            ExamQuestionType.ESSAY,
                            answer = "Model",
                            rubric = listOf(RubricCriterion("Point", 3.0)),
                            points = 3.0,
                        ).copy(id = "q2"),
                    ),
                ),
            ),
        )
        val attempt = gradeExam(
            exam,
            mapOf(
                "q1" to ExamResponse("Mars"),
                "q2" to ExamResponse("writing", selfMarkFraction = 0.5),
            ),
            attemptId = "exa-1",
            startedAt = 1000,
            submittedAt = 61_000,
        )
        assertEquals(3.5, attempt.score, 0.0)
        assertEquals(5.0, attempt.total, 0.0)
        assertEquals(70.0, attempt.percentage, 0.0)
        assertTrue(attempt.passed)
        assertEquals(60_000L, attempt.durationMs)
        assertTrue(attempt.items[1].selfMarked)
        assertTrue(attempt.paperFingerprint!!.matches(Regex("[0-9a-f]{32}")))

        // Self-mark regrade works on the same paper, refuses a changed one.
        val regraded = regradeExamAttempt(
            exam,
            attempt,
            mapOf(
                "q1" to ExamResponse("Mars"),
                "q2" to ExamResponse("writing", selfMarkFraction = 1.0),
            ),
        )
        assertEquals(5.0, regraded!!.score, 0.0)
        val changed = exam.copy(
            sections = listOf(
                exam.sections[0].copy(
                    questions = exam.questions.map {
                        if (it.id == "q1") it.copy(answer = "Venus") else it
                    },
                ),
            ),
        )
        assertNull(
            regradeExamAttempt(
                changed,
                attempt,
                mapOf("q1" to ExamResponse("Mars")),
            ),
        )
    }

    @Test
    fun `empty structured questions never auto-pass (web 122)`() {
        // Grid with no correct cells: "[]" is not a pass.
        val grid = q(ExamQuestionType.GRID_SELECTION)
        assertFalse(checkExamAnswer(grid, "[]"))
        assertEquals(0.0, fraction(grid, "[]"), 0.0)
        // Practical task with no checklist is not vacuously complete.
        val practical = q(ExamQuestionType.PRACTICAL_TASK)
        assertFalse(checkExamAnswer(practical, "[]"))
        assertEquals(0.0, fraction(practical, "[]"), 0.0)
        // Empty choice against an empty (malformed) answer earns nothing.
        val odd = q(ExamQuestionType.ODD_ONE_OUT, answer = "")
        assertFalse(checkExamAnswer(odd, " | because"))
        assertEquals(0.0, fraction(odd, " | because"), 0.0)
        val confidence = q(ExamQuestionType.CONFIDENCE_MC, answer = "")
        assertFalse(checkExamAnswer(confidence, " | 3"))
        val twoTier = q(ExamQuestionType.TWO_TIER, answer = "")
        assertFalse(checkExamAnswer(twoTier, " | because"))
    }

    @Test
    fun `NaN confidence and self-marks never leak into fractions`() {
        val confidence = q(
            ExamQuestionType.CONFIDENCE_MC,
            answer = "Mars",
            options = listOf("Mars", "Venus"),
        )
        // NaN confidence is unparseable: defaults to 1, like garbage.
        assertEquals(
            fraction(confidence, "Mars | 1"),
            fraction(confidence, "Mars | NaN"),
            0.0,
        )
        assertEquals(0.2, fraction(confidence, "Venus | NaN"), 1e-9)

        val essay = q(ExamQuestionType.ESSAY, answer = "Model")
        assertEquals(0.0, fraction(essay, "writing", selfMark = Double.NaN), 0.0)
        val odd = q(
            ExamQuestionType.ODD_ONE_OUT,
            answer = "banana",
            options = listOf("apple", "banana"),
        )
        assertEquals(
            0.7,
            fraction(odd, "banana | x", selfMark = Double.NaN),
            1e-9,
        )
    }
}
