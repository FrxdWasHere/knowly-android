package io.github.frxdwashere.knowly.feature.studysystems

import io.github.frxdwashere.knowly.core.model.MatchPair
import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.QuestionTypeRegistry
import org.junit.Assert.assertTrue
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

    // QA SS-D3/D5 residual: feedback/review answer text must be
    // human-readable, never the flat wire string.
    @Test fun displayAnswerLocalizesTrueFalseAndJoinsStructured() {
        fun q(type: QuestionType, answer: String = "") = Question(
            id = QuestionId("q"), type = type, question = "P?", answer = answer,
            correctOptions = listOf("A", "C"), items = listOf("a", "b"),
            pairs = listOf(MatchPair("PH", "Manila")), blanks = listOf("x", "y"),
        )
        assertEquals("True", StudyStrings.EN.displayAnswer(q(QuestionType.TRUE_FALSE, "true")))
        assertEquals("False", StudyStrings.EN.displayAnswer(q(QuestionType.TRUE_FALSE, "false")))
        assertEquals("Totoo", StudyStrings.FIL.displayAnswer(q(QuestionType.TRUE_FALSE, "true")))
        assertEquals("Mali", StudyStrings.FIL.displayAnswer(q(QuestionType.TRUE_FALSE, "false")))
        assertEquals("A, C", StudyStrings.EN.displayAnswer(q(QuestionType.MULTIPLE_SELECT)))
        assertEquals("a \u2192 b", StudyStrings.EN.displayAnswer(q(QuestionType.ORDERING)))
        assertEquals("PH \u2192 Manila", StudyStrings.EN.displayAnswer(q(QuestionType.MATCHING)))
        assertEquals("x, y", StudyStrings.EN.displayAnswer(q(QuestionType.WORD_BANK)))
    }

    // QA SS-D1/D5/D7: KPI + chip/eyebrow labels are catalogue copy
    // in both locales, and every enum value has a label (no raw
    // wire/enum name can leak through the fallback).
    @Test fun kpiAndChipLabelsCoverEveryEnumValue() {
        assertEquals("Antas", StudyStrings.FIL.level)
        for (strings in listOf(StudyStrings.EN, StudyStrings.FIL)) {
            assertTrue(strings.achievementsBody.isNotBlank())
            assertTrue(strings.statsBody.isNotBlank())
            assertTrue(strings.achievementsBody != strings.stats)
            assertTrue(strings.statsBody != strings.accuracy)
            for (flag in CardFlag.entries) {
                assertTrue(flag.name, strings.flagLabel(flag.name) != flag.name)
            }
            for (sort in CardSort.entries) {
                assertTrue(sort.name, strings.sortLabel(sort.name) != sort.name)
            }
            for (state in PathNodeState.entries) {
                assertTrue(state.name, strings.pathStateLabel(state.name) != state.name)
            }
            for (difficulty in listOf("easy", "medium", "hard")) {
                assertTrue(difficulty, strings.difficultyLabel(difficulty) != difficulty)
            }
        }
    }

    @Test fun unknownWireStillEchoesItself() {
        assertEquals("hologram", StudyStrings.EN.typeLabel("hologram"))
        assertEquals("hologram", StudyStrings.FIL.typeLabel("hologram"))
    }
}
