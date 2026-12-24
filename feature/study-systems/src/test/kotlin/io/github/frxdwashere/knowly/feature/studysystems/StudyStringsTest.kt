package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import org.junit.Assert.assertEquals
import org.junit.Test

class StudyStringsTest {
    @Test fun nativeTypeLabelsStayVerbatim() {
        // EN sentence-case differs from the registry's Title Case exam
        // labels on purpose; delegation must not normalize it away.
        assertEquals("Multiple choice", StudyStrings.EN.typeLabel("multiple-choice"))
        assertEquals("Multiple select", StudyStrings.EN.typeLabel("multiple-select"))
        assertEquals("True or false", StudyStrings.EN.typeLabel("true-false"))
        assertEquals("Totoo o mali", StudyStrings.FIL.typeLabel("true-false"))
        assertEquals("Pagtutugma", StudyStrings.FIL.typeLabel("matching"))
        for (info in QuestionTypeRegistry.nativeTypes) {
            assertEquals(info.wireName, info.labelFil, StudyStrings.FIL.typeLabel(info.wireName))
        }
    }

    @Test fun examGradeTypeLabelsDelegateToRegistry() {
        for (info in QuestionTypeRegistry.examGradeTypes) {
            assertEquals(info.wireName, info.labelEn, StudyStrings.EN.typeLabel(info.wireName))
            assertEquals(info.wireName, info.labelFil, StudyStrings.FIL.typeLabel(info.wireName))
        }
        assertEquals("Essay / Long Answer", StudyStrings.EN.typeLabel("essay"))
        assertEquals("Sanaysay / mahabang sagot", StudyStrings.FIL.typeLabel("essay"))
    }

    @Test fun countOfOneUsesSingular() {
        assertEquals("1 card", StudyStrings.EN.cardsCount(1))
        assertEquals("2 cards", StudyStrings.EN.cardsCount(2))
        assertEquals("0 cards", StudyStrings.EN.cardsCount(0))
        assertEquals("1 life left", StudyStrings.EN.livesLeftCount(1))
        assertEquals("3 lives left", StudyStrings.EN.livesLeftCount(3))
        assertEquals("1 card", StudyStrings.FIL.cardsCount(1))
        assertEquals("1 buhay pa", StudyStrings.FIL.livesLeftCount(1))
    }

    @Test fun unknownWireStillEchoesItself() {
        assertEquals("hologram", StudyStrings.EN.typeLabel("hologram"))
        assertEquals("hologram", StudyStrings.FIL.typeLabel("hologram"))
    }
}
