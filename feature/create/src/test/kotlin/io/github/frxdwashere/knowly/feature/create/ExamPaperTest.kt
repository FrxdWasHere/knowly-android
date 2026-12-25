package io.github.frxdwashere.knowly.feature.create

import io.github.frxdwashere.knowly.core.model.ChartType
import io.github.frxdwashere.knowly.core.model.ChecklistStep
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamPart
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.ExamSource
import io.github.frxdwashere.knowly.core.model.ExamSourceKind
import io.github.frxdwashere.knowly.core.model.GridSpec
import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.RubricCriterion
import io.github.frxdwashere.knowly.core.model.StimulusChart
import io.github.frxdwashere.knowly.core.model.StimulusTable
import io.github.frxdwashere.knowly.core.model.Tier2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamPaperMappingTest {

    private fun paper(): Exam = Exam(
        id = "exam-1",
        title = "Midterm",
        subject = "Science",
        description = "Term paper",
        color = "#1d4e89",
        tags = listOf("term-2"),
        instructions = "Answer all questions.",
        timeLimitMinutes = 90.0,
        passingScore = 75.0,
        theme = "blueprint",
        sections = listOf(
            ExamSection(
                id = "s1",
                title = "Section A",
                instructions = "Choose the best answer.",
                stimulus = "Shared passage.",
                questions = listOf(
                    ExamQuestion(
                        id = "q-grid",
                        type = ExamQuestionType.GRID_SELECTION,
                        question = "Tick the mammals.",
                        answer = "[\"Dog × Mammal\"]",
                        grid = GridSpec(
                            rows = listOf("Dog", "Shark"),
                            columns = listOf("Mammal", "Fish"),
                            correct = listOf("Dog × Mammal"),
                        ),
                        points = 2.0,
                    ),
                    ExamQuestion(
                        id = "q-comp",
                        type = ExamQuestionType.COMPUTATION,
                        question = "6 × 8?",
                        answer = "48",
                        numeric = NumericAnswer(48.0, 0.5, "units"),
                        points = 3.0,
                    ),
                    ExamQuestion(
                        id = "q-parts",
                        type = ExamQuestionType.PASSAGE_SET,
                        question = "Read and answer.",
                        answer = "Yes | No",
                        stimulus = "The passage.",
                        parts = listOf(
                            ExamPart(
                                id = "p1", label = "a",
                                question = "First?", answer = "Yes",
                                options = listOf("Yes", "No"),
                                points = 1.0,
                            ),
                            ExamPart(
                                id = "p2", label = "b",
                                question = "Second?", answer = "No",
                            ),
                        ),
                        points = 4.0,
                    ),
                ),
            ),
            ExamSection(
                id = "s2",
                title = "Section B",
                questions = listOf(
                    ExamQuestion(
                        id = "q-essay",
                        type = ExamQuestionType.ESSAY,
                        question = "Discuss.",
                        answer = "Model answer.",
                        rubric = listOf(
                            RubricCriterion("Argument", 5.0),
                            RubricCriterion("Evidence", 5.0),
                        ),
                        points = 10.0,
                    ),
                    ExamQuestion(
                        id = "q-table",
                        type = ExamQuestionType.TABLE_INTERPRETATION,
                        question = "Which grew most?",
                        answer = "B",
                        options = listOf("A", "B"),
                        stimulusTable = StimulusTable(
                            columns = listOf("Plant", "Growth"),
                            rows = listOf(
                                listOf("A", "2"),
                                listOf("B", "5"),
                            ),
                        ),
                        stimulusChart = StimulusChart(
                            ChartType.BAR,
                            listOf("A", "B"),
                            listOf(2.0, 5.0),
                            "cm",
                        ),
                        points = 1.5,
                    ),
                    ExamQuestion(
                        id = "q-tier",
                        type = ExamQuestionType.TWO_TIER,
                        question = "Pick.",
                        answer = "X",
                        options = listOf("X", "Y"),
                        tier2 = Tier2(
                            "Why?", listOf("Because", "Guess"),
                            "Because",
                        ),
                    ),
                    ExamQuestion(
                        id = "q-practical",
                        type = ExamQuestionType.PRACTICAL_TASK,
                        question = "Do the experiment.",
                        checklist = listOf(
                            ChecklistStep("Set up", 2.0),
                            ChecklistStep("Record", 3.0),
                        ),
                        pairs = listOf(MatchPair("L", "R")),
                    ),
                ),
            ),
        ),
        source = ExamSource(ExamSourceKind.COURSE, "course-1", "Bio"),
        favorite = true,
        createdAt = 10L,
        updatedAt = 20L,
    )

    @Test
    fun paperDraftRoundTripIsLossless() {
        val exam = paper()
        val draft = exam.toPaperDraft()
        assertTrue(draft.isExisting)
        assertEquals("90", draft.timeLimitMinutes)
        assertEquals("75", draft.passingScore)
        assertEquals(22.5, draft.totalMarks, 0.0)
        assertTrue(validateExamPaper(draft).errors().isEmpty())

        val saved = draft.toExam(nowMs = 99L)
        assertEquals(exam.id, saved.id)
        assertEquals(exam.title, saved.title)
        assertEquals(exam.instructions, saved.instructions)
        assertEquals(exam.theme, saved.theme)
        assertEquals(exam.source, saved.source)
        assertEquals(exam.favorite, saved.favorite)
        assertEquals(10L, saved.createdAt)
        assertEquals(99L, saved.updatedAt)
        assertEquals(exam.totalPoints, saved.totalPoints, 0.0)
        // Every payload survives the round trip byte-for-byte at
        // the domain level, canonical answers included.
        assertEquals(exam.sections, saved.sections)
    }

    @Test
    fun editedMarksAndPayloadsReachDomain() {
        val draft = paper().toPaperDraft()
        val edited = draft.copy(
            sections = draft.sections.mapIndexed { index, section ->
                if (index != 0) {
                    section
                } else {
                    section.copy(
                        instructions = "New instructions.",
                        questions = section.questions.map { question ->
                            when (question.id) {
                                "q-grid" -> question.copy(
                                    points = "6",
                                    gridCorrect = listOf(
                                        "Dog × Mammal", "Shark × Fish",
                                    ),
                                )
                                "q-comp" -> question.copy(
                                    numericValue = "49",
                                    numericTolerance = "",
                                )
                                else -> question
                            }
                        },
                    )
                }
            },
        )
        assertTrue(validateExamPaper(edited).errors().isEmpty())
        val saved = edited.toExam(nowMs = 1L)
        val grid = saved.questions.first { it.id == "q-grid" }
        assertEquals(6.0, grid.points, 0.0)
        assertEquals(
            listOf("Dog × Mammal", "Shark × Fish"), grid.grid?.correct,
        )
        assertEquals(
            "[\"Dog × Mammal\",\"Shark × Fish\"]", grid.answer,
        )
        val comp = saved.questions.first { it.id == "q-comp" }
        assertEquals(49.0, comp.numeric?.value ?: 0.0, 0.0)
        assertNull(comp.numeric?.tolerance)
        assertEquals("49", comp.answer)
        assertEquals(
            "New instructions.", saved.sections[0].instructions,
        )
    }

    @Test
    fun canonicalAnswersDeriveFromPayload() {
        fun answerOf(draft: ExamQuestionDraft): String =
            draft.copy(payloadLoaded = true).toExamQuestion().answer
        assertEquals(
            "a \\| b | c",
            answerOf(
                ExamQuestionDraft(
                    type = "ordering", items = listOf("a | b", "c"),
                ),
            ),
        )
        assertEquals(
            "L => R | L2 => R2",
            answerOf(
                ExamQuestionDraft(
                    type = "matching",
                    pairs = listOf(
                        PairDraft("L", "R"), PairDraft("L2", "R2"),
                    ),
                ),
            ),
        )
        assertEquals(
            "[\"A\",\"C\"]",
            answerOf(
                ExamQuestionDraft(
                    type = "multiple-select",
                    options = listOf("A", "B", "C"),
                    correctOptions = listOf("A", "C"),
                ),
            ),
        )
        assertEquals(
            "true",
            answerOf(
                ExamQuestionDraft(type = "true-false", answer = "True"),
            ),
        )
    }

    @Test
    fun seededPayloadOpensEditableRows() {
        val grid = ExamQuestionDraft().seededExamPayload("grid-selection")
        assertTrue(grid.payloadLoaded)
        assertEquals(2, grid.gridRows.size)
        assertEquals(2, grid.gridColumns.size)
        val parts = ExamQuestionDraft().seededExamPayload("multi-part")
        assertEquals(listOf("a", "b"), parts.parts.map { it.label })
        // Seeding never destroys authored values.
        val authored = ExamQuestionDraft(
            type = "ordering", items = listOf("one", "two", "three"),
        ).seededExamPayload("ranking")
        assertEquals(listOf("one", "two", "three"), authored.items)
    }

    @Test
    fun examEnvelopeCodecRoundTrips() {
        val draft = paper().toPaperDraft()
        val envelope = draft.toEnvelope("exam:${draft.id}", 5L)
        assertEquals(ArtifactKind.EXAM, envelope.artifactKind())
        assertEquals(draft, envelope.decodeExamPaper())
        assertNull(envelope.decodeDeck())
    }
}

class ExamPaperValidationTest {

    private fun paperWith(
        question: ExamQuestionDraft,
    ): ExamPaperDraft = ExamPaperDraft(
        title = "Paper",
        sections = listOf(
            ExamSectionDraft(
                title = "Section A",
                questions = listOf(
                    question.copy(payloadLoaded = true),
                ),
            ),
        ),
    )

    @Test
    fun marksMustBeInRange() {
        val bad = paperWith(
            ExamQuestionDraft(
                type = "multiple-choice", question = "Q?",
                options = listOf("A", "B"), answer = "A",
                points = "0",
            ),
        )
        assertTrue(
            validateExamPaper(bad).errors().any {
                it.code == DraftIssueCode.CONTENT_VALUE_INVALID
            },
        )
        val fractional = paperWith(
            ExamQuestionDraft(
                type = "multiple-choice", question = "Q?",
                options = listOf("A", "B"), answer = "A",
                points = "2.5",
            ),
        )
        assertTrue(validateExamPaper(fractional).errors().isEmpty())
    }

    @Test
    fun payloadRulesPerType() {
        // Grid cell outside the grid.
        val grid = paperWith(
            ExamQuestionDraft(
                type = "grid-selection", question = "Tick.",
                gridRows = listOf("Dog"), gridColumns = listOf("Mammal"),
                gridCorrect = listOf("Cat × Mammal"),
            ),
        )
        assertTrue(
            validateExamPaper(grid).errors().any {
                it.code == DraftIssueCode.CORRECT_NOT_IN_OPTIONS
            },
        )
        // Computation without a numeric value.
        val comp = paperWith(
            ExamQuestionDraft(type = "computation", question = "1+1?"),
        )
        assertTrue(validateExamPaper(comp).errors().isNotEmpty())
        // Assertion-reason verdict must be a fixed verdict.
        val assertion = paperWith(
            ExamQuestionDraft(
                type = "assertion-reason", question = "Judge.",
                assertion = "A", reason = "R", answer = "Both true",
            ),
        )
        assertTrue(validateExamPaper(assertion).errors().isNotEmpty())
        // Cloze blanks must match ___ count in the stimulus.
        val cloze = paperWith(
            ExamQuestionDraft(
                type = "cloze-passage", question = "Fill in.",
                stimulus = "The ___ sat on the ___.",
                blanks = listOf("cat"),
            ),
        )
        assertTrue(
            validateExamPaper(cloze).errors().any {
                it.code == DraftIssueCode.PLACEHOLDER_MISMATCH
            },
        )
        // Chart labels/values must align and be numeric.
        val chart = paperWith(
            ExamQuestionDraft(
                type = "chart-reading", question = "Read.",
                options = listOf("A", "B"), answer = "A",
                chartLabels = listOf("A", "B"),
                chartValues = listOf("1", "many"),
            ),
        )
        assertTrue(validateExamPaper(chart).errors().isNotEmpty())
        // Table row width must match columns.
        val table = paperWith(
            ExamQuestionDraft(
                type = "table-interpretation", question = "Read.",
                options = listOf("A", "B"), answer = "A",
                tableColumns = listOf("X", "Y"),
                tableRows = listOf(ExamTableRowDraft(listOf("1"))),
            ),
        )
        assertTrue(validateExamPaper(table).errors().isNotEmpty())
        // Practical task needs a checklist; essay rubric is a
        // warning only, mirroring strict import.
        val practical = paperWith(
            ExamQuestionDraft(
                type = "practical-task", question = "Do it.",
            ),
        )
        assertTrue(validateExamPaper(practical).errors().isNotEmpty())
        val essay = paperWith(
            ExamQuestionDraft(
                type = "essay", question = "Discuss.",
                answer = "Model.",
            ),
        )
        assertTrue(validateExamPaper(essay).errors().isEmpty())
        assertTrue(validateExamPaper(essay).warnings().isNotEmpty())
    }

    @Test
    fun paperLevelRules() {
        val empty = ExamPaperDraft(title = "Paper", sections = emptyList())
        assertTrue(
            validateExamPaper(empty).errors().any {
                it.code == DraftIssueCode.NO_SECTIONS
            },
        )
        val badMeta = paperWith(
            ExamQuestionDraft(
                type = "flashcard", question = "Front", answer = "Back",
            ),
        ).copy(passingScore = "120", timeLimitMinutes = "-5")
        val codes = validateExamPaper(badMeta).errors().map { it.code }
        assertTrue(DraftIssueCode.PASSING_SCORE_INVALID in codes)
        assertTrue(DraftIssueCode.CONTENT_VALUE_INVALID in codes)
        // Duplicate question ids across sections are an error.
        val question = ExamQuestionDraft(
            id = "same", type = "flashcard",
            question = "Front", answer = "Back", payloadLoaded = true,
        )
        val duplicate = ExamPaperDraft(
            title = "Paper",
            sections = listOf(
                ExamSectionDraft(
                    title = "A", questions = listOf(question),
                ),
                ExamSectionDraft(
                    title = "B",
                    questions = listOf(
                        question.copy(question = "Other front"),
                    ),
                ),
            ),
        )
        assertTrue(
            validateExamPaper(duplicate).errors().any {
                it.code == DraftIssueCode.DUPLICATE_QUESTION_ID
            },
        )
    }

    @Test
    fun checkpointPoolPayloadValidationIsLoadedGated() {
        val broken = ExamQuestionDraft(
            type = "computation", question = "6 × 8?", answer = "48",
        )
        // Recovered pre-payload draft: not payload-validated.
        assertTrue(
            validateExamQuestions(listOf(broken)).errors().isEmpty(),
        )
        // Loaded/authored payload: missing numeric is caught.
        assertTrue(
            validateExamQuestions(
                listOf(broken.copy(payloadLoaded = true)),
            ).errors().isNotEmpty(),
        )
    }
}

class ExamRawOverlayTest {

    @Test
    fun loadedPayloadOverlaysRawJson() {
        val draft = ExamQuestionDraft(
            id = "eq1",
            type = "computation",
            question = "6 × 8?",
            answer = "48",
            points = "2.5",
            numericValue = "48",
            numericTolerance = "0.5",
            payloadLoaded = true,
            rawJson = """{"id":"eq1","type":"computation",""" +
                """"question":"6*7?","answer":"42",""" +
                """"numeric":{"value":42},"futureField":{"keep":true}}""",
        )
        val raw = draft.toRawJson()
        assertTrue(raw.contains(""""points":2.5"""))
        assertTrue(raw.contains(""""value":48.0"""))
        assertTrue(raw.contains(""""tolerance":0.5"""))
        assertTrue(raw.contains(""""futureField""""))
        assertFalse(raw.contains("null"))
    }

    @Test
    fun legacyDraftNeverBlanksStoredPayload() {
        val draft = ExamQuestionDraft(
            id = "eq1",
            type = "computation",
            question = "6 × 8?",
            answer = "48",
            rawJson = """{"id":"eq1","type":"computation",""" +
                """"question":"6*7?","answer":"42",""" +
                """"numeric":{"value":42,"tolerance":0.5}}""",
        )
        val raw = draft.toRawJson()
        assertTrue(raw.contains(""""numeric""""))
        assertTrue(raw.contains(""""value":42"""))
        assertFalse(raw.contains(""""points""""))
    }
}
