package io.github.frxdwashere.knowly.feature.create

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamSectionMoveTest {

    private fun question(
        id: String,
        points: String = "1",
    ): ExamQuestionDraft = ExamQuestionDraft(
        id = id,
        type = "flashcard",
        question = "Front $id",
        answer = "Back $id",
        points = points,
        payloadLoaded = true,
    )

    private fun paper(): ExamPaperDraft = ExamPaperDraft(
        title = "Paper",
        sections = listOf(
            ExamSectionDraft(
                id = "s1",
                title = "Section A",
                instructions = "Choose the best answer.",
                stimulus = "Shared passage.",
                questions = listOf(
                    question("q1", points = "2"),
                    question("q2", points = "3.5"),
                    question("q3"),
                ),
            ),
            ExamSectionDraft(
                id = "s2",
                title = "Section B",
                instructions = "Show your work.",
                questions = listOf(question("q4", points = "5")),
            ),
            ExamSectionDraft(
                id = "s3",
                title = "Section C",
                questions = listOf(question("q5")),
            ),
        ),
    )

    private fun ExamPaperDraft.ids(): List<List<String>> =
        sections.map { section -> section.questions.map { it.id } }

    @Test
    fun moveAppendsToTargetEndAndPreservesEverythingElse() {
        val draft = paper()
        val moved = draft.moveExamQuestion(
            fromSectionIndex = 0, questionIndex = 1, toSectionIndex = 1,
        )
        assertEquals(
            listOf(listOf("q1", "q3"), listOf("q4", "q2"), listOf("q5")),
            moved.ids(),
        )
        // The exact draft object is relocated: id, marks, payload
        // and rawJson cannot drift.
        assertSame(
            draft.sections[0].questions[1],
            moved.sections[1].questions[1],
        )
        assertEquals("3.5", moved.sections[1].questions[1].points)
        // Totals, counts and section metadata are invariant.
        assertEquals(draft.totalMarks, moved.totalMarks, 0.0)
        assertEquals(
            draft.sections.map { it.id }, moved.sections.map { it.id },
        )
        assertEquals("Section A", moved.sections[0].title)
        assertEquals(
            "Choose the best answer.", moved.sections[0].instructions,
        )
        assertEquals("Shared passage.", moved.sections[0].stimulus)
        assertEquals("Show your work.", moved.sections[1].instructions)
        // Paper meta and the original draft are untouched.
        assertEquals(draft.copy(sections = moved.sections), moved)
        assertEquals(
            listOf(listOf("q1", "q2", "q3"), listOf("q4"), listOf("q5")),
            draft.ids(),
        )
        assertTrue(validateExamPaper(moved).errors().isEmpty())
    }

    @Test
    fun moveToEarlierSectionAndExplicitPosition() {
        val draft = paper()
        val backwards = draft.moveExamQuestion(
            fromSectionIndex = 2, questionIndex = 0, toSectionIndex = 0,
        )
        assertEquals(
            listOf(
                listOf("q1", "q2", "q3", "q5"),
                listOf("q4"),
                emptyList(),
            ),
            backwards.ids(),
        )
        val inserted = draft.moveExamQuestion(
            fromSectionIndex = 0, questionIndex = 0,
            toSectionIndex = 1, toQuestionIndex = 0,
        )
        assertEquals(listOf("q1", "q4"), inserted.ids()[1])
        // Out-of-range insertion positions clamp to the ends.
        val clampedEnd = draft.moveExamQuestion(
            fromSectionIndex = 0, questionIndex = 0,
            toSectionIndex = 1, toQuestionIndex = 99,
        )
        assertEquals(listOf("q4", "q1"), clampedEnd.ids()[1])
        val clampedStart = draft.moveExamQuestion(
            fromSectionIndex = 0, questionIndex = 0,
            toSectionIndex = 1, toQuestionIndex = -3,
        )
        assertEquals(listOf("q1", "q4"), clampedStart.ids()[1])
    }

    @Test
    fun emptyingSourceSectionRetainsItWithWarningOnly() {
        val moved = paper().moveExamQuestion(
            fromSectionIndex = 1, questionIndex = 0, toSectionIndex = 2,
        )
        assertEquals(
            listOf(listOf("q1", "q2", "q3"), emptyList(), listOf("q5", "q4")),
            moved.ids(),
        )
        assertEquals(3, moved.sections.size)
        assertEquals("Section B", moved.sections[1].title)
        val issues = validateExamPaper(moved)
        assertTrue(issues.errors().isEmpty())
        assertTrue(
            issues.warnings().any {
                it.code == DraftIssueCode.NO_QUESTIONS &&
                    it.path == IssueLocator(LocatorKind.SECTION, 2)
            },
        )
    }

    @Test
    fun inapplicableMovesAreNoOps() {
        val draft = paper()
        // Same section, stale/out-of-range indices either side.
        assertSame(draft, draft.moveExamQuestion(0, 1, 0))
        assertSame(draft, draft.moveExamQuestion(0, 9, 1))
        assertSame(draft, draft.moveExamQuestion(0, -1, 1))
        assertSame(draft, draft.moveExamQuestion(9, 0, 1))
        assertSame(draft, draft.moveExamQuestion(0, 0, 9))
        assertSame(draft, draft.moveExamQuestion(0, 0, -1))
        val empty = ExamPaperDraft(title = "Paper", sections = emptyList())
        assertSame(empty, empty.moveExamQuestion(0, 0, 1))
    }

    @Test
    fun movedQuestionKeepsPayloadAndRawJsonLosslessly() {
        val rich = ExamQuestionDraft(
            id = "q-comp",
            type = "computation",
            question = "6 × 8?",
            answer = "48",
            points = "2.5",
            numericValue = "48",
            numericTolerance = "0.5",
            numericUnit = "units",
            payloadLoaded = true,
            rawJson = """{"id":"q-comp","type":"computation",""" +
                """"question":"6 × 8?","answer":"48",""" +
                """"futureField":{"keep":true}}""",
        )
        val draft = ExamPaperDraft(
            title = "Paper",
            sections = listOf(
                ExamSectionDraft(
                    id = "s1", title = "Section A",
                    questions = listOf(rich),
                ),
                ExamSectionDraft(
                    id = "s2", title = "Section B",
                    questions = listOf(question("q-other")),
                ),
            ),
        )
        val moved = draft.moveExamQuestion(0, 0, 1)
        assertSame(rich, moved.sections[1].questions[1])
        assertTrue(validateExamPaper(moved).errors().isEmpty())
        val saved = moved.toExam(nowMs = 7L)
        assertEquals(listOf("s1", "s2"), saved.sections.map { it.id })
        assertTrue(saved.sections[0].questions.isEmpty())
        val domain = saved.sections[1].questions[1]
        assertEquals("q-comp", domain.id)
        assertEquals(2.5, domain.points, 0.0)
        assertEquals(48.0, domain.numeric?.value ?: 0.0, 0.0)
        assertEquals(0.5, domain.numeric?.tolerance ?: 0.0, 0.0)
        assertEquals("units", domain.numeric?.unit)
        assertEquals(draft.totalMarks, saved.totalPoints, 0.0)
        // Unknown stored fields still survive through the raw overlay.
        assertTrue(
            moved.sections[1].questions[1].toRawJson()
                .contains(""""futureField""""),
        )
    }

    @Test
    fun validationStaysStrictAfterMove() {
        // Invalid marks are not laundered by moving sections.
        val draft = paper().let { base ->
            base.copy(
                sections = base.sections.mapIndexed { index, section ->
                    if (index != 0) {
                        section
                    } else {
                        section.copy(
                            questions = section.questions.map {
                                if (it.id == "q2") {
                                    it.copy(points = "0")
                                } else {
                                    it
                                }
                            },
                        )
                    }
                },
            )
        }
        val moved = draft.moveExamQuestion(0, 1, 1)
        assertTrue(
            validateExamPaper(moved).errors().any {
                it.code == DraftIssueCode.CONTENT_VALUE_INVALID &&
                    it.path.parent ==
                        IssueLocator(LocatorKind.SECTION, 2)
            },
        )
        // A duplicate id across sections is still an error, and
        // moving one copy does not create or hide a duplicate.
        val duplicate = ExamPaperDraft(
            title = "Paper",
            sections = listOf(
                ExamSectionDraft(
                    title = "A", questions = listOf(question("same")),
                ),
                ExamSectionDraft(
                    title = "B",
                    questions = listOf(
                        question("same").copy(question = "Other front"),
                    ),
                ),
                ExamSectionDraft(
                    title = "C", questions = listOf(question("q9")),
                ),
            ),
        )
        val movedDuplicate = duplicate.moveExamQuestion(1, 0, 2)
        assertEquals(
            listOf(listOf("same"), emptyList(), listOf("q9", "same")),
            movedDuplicate.ids(),
        )
        assertTrue(
            validateExamPaper(movedDuplicate).errors().any {
                it.code == DraftIssueCode.DUPLICATE_QUESTION_ID
            },
        )
    }
}
