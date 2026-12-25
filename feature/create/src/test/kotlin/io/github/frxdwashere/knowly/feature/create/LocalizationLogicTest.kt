package io.github.frxdwashere.knowly.feature.create

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structured validation locators + typed save failures: the logic
 * layer must never build user-facing English; the UI renders
 * [LocatorKind] / [SaveFailure] from EN/FIL string resources.
 */
class LocalizationLogicTest {

    @Test
    fun courseIssuePathIsNestedStructuredLocator() {
        val course = CourseDraft(
            title = "Science",
            modules = listOf(
                CourseModuleDraft(
                    title = "Cells",
                    lessons = listOf(
                        LessonDraft(
                            title = "Intro",
                            questions = listOf(
                                QuestionDraft(
                                    type = "flashcard",
                                    question = " ",
                                    answer = "A",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        val issue = validateCourse(course).first {
            it.code == DraftIssueCode.QUESTION_BLANK
        }
        assertEquals(LocatorKind.CHECKPOINT, issue.path.kind)
        assertEquals(1, issue.path.number)
        assertEquals(LocatorKind.LESSON, issue.path.parent?.kind)
        assertEquals(
            LocatorKind.MODULE, issue.path.parent?.parent?.kind,
        )
        assertNull(issue.detail)
        assertNull(issue.detailLocator)
    }

    @Test
    fun blockContentDetailIsStructuredLocator() {
        val issues = validateBlockContent(
            "timeline",
            BlockContentDraft(
                timelineEvents = listOf(
                    TimelineEventDraft(date = "", label = "Start"),
                ),
            ),
            IssueLocator(LocatorKind.BLOCK, 2),
        )
        val blank = issues.first {
            it.code == DraftIssueCode.CONTENT_FIELD_BLANK
        }
        assertEquals(IssueLocator(LocatorKind.BLOCK, 2), blank.path)
        assertEquals(
            IssueLocator(LocatorKind.EVENT_DATE, 1),
            blank.detailLocator,
        )
        val tooFew = issues.first {
            it.code == DraftIssueCode.CONTENT_TOO_FEW
        }
        assertEquals(LocatorKind.MINIMUM, tooFew.detailLocator?.kind)
        assertEquals(2, tooFew.detailLocator?.number)
        assertEquals(
            LocatorKind.EVENTS, tooFew.detailLocator?.parent?.kind,
        )
    }

    @Test
    fun choiceQuestionOptionsRangeLocatorKeepsCounts() {
        val issues = validateBlockContent(
            "chart",
            BlockContentDraft(
                chartType = "bar",
                chartPoints = listOf(
                    ChartPointDraft(label = "A", value = "1"),
                    ChartPointDraft(label = "B", value = "2"),
                ),
                chartQuestions = listOf(
                    ChoiceQuestionDraft(
                        question = "Pick?",
                        options = listOf("Only"),
                        answer = "Only",
                    ),
                ),
            ),
            IssueLocator(LocatorKind.BLOCK, 1),
        )
        val range = issues.first {
            it.detailLocator?.kind == LocatorKind.OPTIONS_RANGE
        }
        assertEquals(2, range.detailLocator?.number)
        assertEquals(6, range.detailLocator?.number2)
        assertEquals(1, range.detailLocator?.number3)
        assertEquals(
            LocatorKind.QUESTION, range.detailLocator?.parent?.kind,
        )
    }

    @Test
    fun duplicateIdIsNotReportedAsDuplicateText() {
        val deck = DeckDraft(
            title = "Math",
            questions = listOf(
                QuestionDraft(
                    id = "same", type = "flashcard",
                    question = "Front", answer = "Back",
                ),
            ),
            examQuestions = listOf(
                ExamQuestionDraft(
                    id = "same", type = "computation",
                    question = "1 + 1?", answer = "2",
                ),
            ),
            examQuestionsLoaded = true,
        )
        val codes = validateDeck(deck).map { it.code }
        assertTrue(DraftIssueCode.DUPLICATE_QUESTION_ID in codes)
        assertTrue(DraftIssueCode.DUPLICATE_QUESTION !in codes)
    }

    @Test
    fun examPlaceholderMismatchDetailIsCountsNotEnglish() {
        val issues = validateExamQuestionPayload(
            ExamQuestionDraft(
                type = "word-bank",
                question = "The ___ sat on the ___.",
                blanks = listOf("cat"),
                wordBank = listOf("cat", "dog", "mat"),
                points = "1",
                difficulty = "easy",
                payloadLoaded = true,
            ),
            IssueLocator(LocatorKind.QUESTION, 1),
        )
        val mismatch = issues.first {
            it.code == DraftIssueCode.PLACEHOLDER_MISMATCH
        }
        assertEquals(
            LocatorKind.PLACEHOLDER_COUNTS,
            mismatch.detailLocator?.kind,
        )
        assertEquals(2, mismatch.detailLocator?.number)
        assertEquals(1, mismatch.detailLocator?.number2)
        assertNull(mismatch.detail)
    }

    @Test
    fun nextSectionLabelFillsGapsAndNeverPassesZ() {
        assertEquals("A", nextExamSectionLabel(emptyList()))
        assertEquals(
            "B",
            nextExamSectionLabel(listOf("Section A", "Section C")),
        )
        assertEquals("C", nextExamSectionLabel(listOf("A", "B")))
        // A word merely ending in a letter is not a section label.
        assertEquals("A", nextExamSectionLabel(listOf("Algebra")))
        val all = ('A'..'Z').map { "Section $it" }
        assertEquals("27", nextExamSectionLabel(all))
    }
}
