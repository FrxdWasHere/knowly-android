package io.github.frxdwashere.knowly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Unified deck-pool accessor (unification step 3): all 29 wire
 * types read through one shape, native conversion is
 * field-for-field with the canonical answer, preserved questions
 * pass through by identity, and the side-channel invariant
 * (exam-grade only) fails closed.
 */
class DeckQuestionTest {

    private fun native(type: QuestionType) = Question(
        id = QuestionId("n-${type.wireName}"),
        type = type,
        question = "Prompt ${type.wireName}",
        answer = "stored",
        difficulty = Difficulty.HARD,
        options = listOf("a", "b"),
        correctOptions = listOf("a"),
        items = listOf("first", "second"),
        pairs = listOf(MatchPair("L", "R")),
        blanks = listOf("Earth", "Sun"),
        wordBank = listOf("Earth", "Sun", "Moon"),
        explanation = "why",
        incorrectExplanation = "why not",
        concept = "concept",
        hint = "hint",
        tags = listOf("tag"),
        tutor = TutorNotes(whyCorrect = "because"),
    )

    private fun preserved(type: ExamQuestionType) = ExamQuestion(
        id = "e-${type.wireName}",
        type = type,
        question = "Prompt ${type.wireName}",
        answer = "model",
        difficulty = Difficulty.EASY,
        options = listOf("x", "y"),
        points = 2.5,
        stimulus = "stimulus",
        rubric = listOf(RubricCriterion("criterion", 1.0)),
        checklist = listOf(ChecklistStep("step", 1.0)),
    )

    @Test fun all29TypesReadThroughOneAccessor() {
        val pool = QuestionType.entries.map { native(it).toDeckQuestion() } +
            ExamQuestionType.examGradeTypes.map {
                preserved(it).toDeckQuestionOrNull()!!
            }
        assertEquals(29, pool.size)
        assertEquals(
            ExamQuestionType.entries.map { it.wireName }.toSet(),
            pool.map { it.wireName }.toSet(),
        )
        assertEquals(
            9, pool.count { it.route == DeckWireRoute.NATIVE },
        )
        assertEquals(
            20,
            pool.count { it.route == DeckWireRoute.PRESERVED_EXAM_GRADE },
        )
        for (question in pool) {
            assertEquals(
                question.wireName,
                QuestionTypeRegistry.fromWireName(question.wireName),
                question.typeInfo,
            )
            assertTrue(question.id.endsWith(question.wireName))
            assertTrue(question.question.endsWith(question.wireName))
            assertEquals(question.typeInfo.autoGraded, question.autoGraded)
            assertEquals(question.typeInfo.selfMarked, question.selfMarked)
            // The exam shape always carries the same identity/type.
            val exam = question.toExamQuestion()
            assertEquals(question.id, exam.id)
            assertEquals(question.wireName, exam.type.wireName)
            assertEquals(question.answer, exam.answer)
        }
    }

    @Test fun nativeConversionIsFieldForFieldWithCanonicalAnswer() {
        val ordering = native(QuestionType.ORDERING).toDeckQuestion()
        // Canonical answer re-derived from structured items, not
        // the stored flat string.
        assertEquals("first | second", ordering.answer)
        assertEquals(1.0, ordering.points, 0.0)
        assertNull(ordering.stimulus)
        assertTrue(ordering.rubric.isEmpty())
        assertSame(ordering.native, ordering.toNativeQuestion())

        val exam = ordering.toExamQuestion()
        val source = ordering.native!!
        assertEquals(source.options, exam.options)
        assertEquals(source.correctOptions, exam.correctOptions)
        assertEquals(source.items, exam.items)
        assertEquals(source.pairs, exam.pairs)
        assertEquals(source.blanks, exam.blanks)
        assertEquals(source.wordBank, exam.wordBank)
        assertEquals(source.explanation, exam.explanation)
        assertEquals(source.incorrectExplanation, exam.incorrectExplanation)
        assertEquals(source.concept, exam.concept)
        assertEquals(source.hint, exam.hint)
        assertEquals(source.tags, exam.tags)
        assertEquals(source.tutor, exam.tutor)
        assertEquals(source.difficulty, exam.difficulty)

        assertEquals(
            "[\"a\"]",
            native(QuestionType.MULTIPLE_SELECT).toDeckQuestion().answer,
        )
        assertEquals(
            "L => R",
            native(QuestionType.MATCHING).toDeckQuestion().answer,
        )
        assertEquals(
            "Earth | Sun",
            native(QuestionType.WORD_BANK).toDeckQuestion().answer,
        )
    }

    @Test fun preservedPassesThroughByIdentityWithPayload() {
        val source = preserved(ExamQuestionType.ESSAY)
        val question = source.toDeckQuestionOrNull()!!
        assertSame(source, question.toExamQuestion())
        assertNull(question.toNativeQuestion())
        assertEquals(2.5, question.points, 0.0)
        assertEquals("stimulus", question.stimulus)
        assertEquals(source.rubric, question.rubric)
        assertEquals(source.checklist, question.checklist)
        assertTrue(question.selfMarked)
    }

    @Test fun invariantFailsClosed() {
        // Native-typed exam question never enters via preserved.
        assertNull(
            preserved(ExamQuestionType.MULTIPLE_CHOICE)
                .toDeckQuestionOrNull(),
        )
        try {
            DeckQuestion(
                preserved = preserved(ExamQuestionType.MULTIPLE_CHOICE),
            )
            fail("native-typed preserved must be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            DeckQuestion()
            fail("empty DeckQuestion must be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            DeckQuestion(
                native = native(QuestionType.FLASHCARD),
                preserved = preserved(ExamQuestionType.ESSAY),
            )
            fail("both halves must be rejected")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }
    @Test fun authoredPoolMergeInterleavesAndAppendsLegacy() {
        val pool = deckQuestionPool(
            native = listOf(
                native(QuestionType.FLASHCARD),
                native(QuestionType.TRUE_FALSE),
            ),
            preserved = listOf(
                1 to preserved(ExamQuestionType.ESSAY),
                null to preserved(ExamQuestionType.COMPUTATION),
                // Native-typed preserved entries never enter.
                0 to preserved(ExamQuestionType.MULTIPLE_CHOICE),
            ),
        )
        assertEquals(
            listOf("flashcard", "essay", "true-false", "computation"),
            pool.map { it.wireName },
        )
    }

    @Test fun authoredPoolMergeClampsAndKeepsDuplicateOrder() {
        assertEquals(
            listOf("a", "x", "y", "b", "z"),
            mergeAuthoredPool(
                native = listOf("a", null, "b"),
                preserved = listOf(
                    1 to "x",
                    1 to "y",
                    99 to "z",
                ),
            ),
        )
    }

    @Test fun nullNullableFieldsReadAsNullOnBothHalves() {
        // Regression: nullable accessors must not elvis-fall
        // through from a native question with null fields into
        // the absent preserved half (NPE). Bare questions carry
        // null explanation / incorrectExplanation / concept /
        // hint / tutor on both halves.
        val bareNative = Question(
            id = QuestionId("bare-n"),
            type = QuestionType.FLASHCARD,
            question = "Front",
            answer = "Back",
        ).toDeckQuestion()
        assertNull(bareNative.explanation)
        assertNull(bareNative.incorrectExplanation)
        assertNull(bareNative.concept)
        assertNull(bareNative.hint)
        assertNull(bareNative.tutor)

        val barePreserved = ExamQuestion(
            id = "bare-e",
            type = ExamQuestionType.ESSAY,
            question = "Discuss.",
        ).toDeckQuestionOrNull()!!
        assertNull(barePreserved.explanation)
        assertNull(barePreserved.incorrectExplanation)
        assertNull(barePreserved.concept)
        assertNull(barePreserved.hint)
        assertNull(barePreserved.tutor)
    }
}
