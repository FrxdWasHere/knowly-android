package io.github.frxdwashere.knowly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionTypeRegistryTest {
    @Test fun coversAll29TypesExactlyOnce() {
        assertEquals(29, QuestionTypeRegistry.all.size)
        assertEquals(29, QuestionTypeRegistry.all.map { it.wireName }.toSet().size)
        assertEquals(
            ExamQuestionType.entries.map { it.wireName }.toSet(),
            QuestionTypeRegistry.all.map { it.wireName }.toSet(),
        )
    }

    @Test fun nineNativeTwentyExamGrade() {
        assertEquals(9, QuestionTypeRegistry.nativeTypes.size)
        assertEquals(20, QuestionTypeRegistry.examGradeTypes.size)
        assertTrue(QuestionTypeRegistry.nativeTypes.none { it.examGrade })
        assertTrue(QuestionTypeRegistry.examGradeTypes.all { it.native == null })
    }

    @Test fun nativeMappingIsBijective() {
        for (type in QuestionType.entries) {
            val info = QuestionTypeRegistry.of(type)
            assertEquals(type, info.native)
            assertEquals(type.wireName, info.exam.wireName)
            assertEquals(info, QuestionTypeRegistry.fromWireName(type.wireName))
        }
        for (exam in ExamQuestionType.entries) {
            assertEquals(exam, QuestionTypeRegistry.of(exam).exam)
        }
    }

    @Test fun unknownWireNameIsNullNotGuessed() {
        assertNull(QuestionTypeRegistry.fromWireName("hologram"))
        assertNull(QuestionTypeRegistry.fromWireName(""))
        assertNull(QuestionTypeRegistry.routeForWireName("hologram"))
        assertNull(QuestionTypeRegistry.routeForWireName(""))
    }

    @Test fun deckWireRouteSplitsNineNativeTwentyPreserved() {
        val byRoute = QuestionTypeRegistry.all.groupBy { it.deckWireRoute }
        assertEquals(9, byRoute.getValue(DeckWireRoute.NATIVE).size)
        assertEquals(
            20,
            byRoute.getValue(DeckWireRoute.PRESERVED_EXAM_GRADE).size,
        )
        for (info in QuestionTypeRegistry.all) {
            assertEquals(
                info.wireName,
                info.deckWireRoute,
                QuestionTypeRegistry.routeForWireName(info.wireName),
            )
            assertEquals(
                info.wireName,
                info.native != null,
                info.deckWireRoute == DeckWireRoute.NATIVE,
            )
        }
        assertEquals(
            DeckWireRoute.NATIVE,
            QuestionTypeRegistry.routeForWireName("multiple-choice"),
        )
        assertEquals(
            DeckWireRoute.PRESERVED_EXAM_GRADE,
            QuestionTypeRegistry.routeForWireName("essay"),
        )
    }

    @Test fun selfMarkedMatchesExamQuestionRule() {
        val selfMarked = QuestionTypeRegistry.all.filter { it.selfMarked }
            .map { it.wireName }.toSet()
        assertEquals(
            setOf("flashcard", "short-response", "essay", "practical-task"),
            selfMarked,
        )
        for (info in QuestionTypeRegistry.all) {
            val q = ExamQuestion(id = "q", type = info.exam, question = "?")
            assertEquals(info.wireName, info.selfMarked, q.isSelfMarked)
            assertEquals(info.wireName, !info.autoGraded, info.selfMarked)
        }
    }

    @Test fun labelSelectorPicksLanguageAndEnMatchesExamLabel() {
        for (info in QuestionTypeRegistry.all) {
            assertEquals(info.wireName, info.exam.label, info.label(filipino = false))
            assertEquals(info.wireName, info.labelFil, info.label(filipino = true))
        }
    }

    @Test fun enFilLabelsPresentForEveryType() {
        for (info in QuestionTypeRegistry.all) {
            assertTrue(info.wireName, info.labelEn.isNotBlank())
            assertTrue(info.wireName, info.labelFil.isNotBlank())
            assertFalse(info.wireName, info.labelFil == info.wireName)
        }
    }
}
