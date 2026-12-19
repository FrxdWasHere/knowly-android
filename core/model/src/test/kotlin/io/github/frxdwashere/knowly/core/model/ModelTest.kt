package io.github.frxdwashere.knowly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelTest {
    @Test fun difficultyWireNamesRoundTrip() {
        assertEquals(3, Difficulty.entries.size)
        for (difficulty in Difficulty.entries) {
            assertEquals(difficulty, Difficulty.fromWireName(difficulty.wireName))
        }
        assertNull(Difficulty.fromWireName("extreme"))
    }

    @Test fun srsGradeWireNamesRoundTrip() {
        assertEquals(4, SrsGrade.entries.size)
        for (grade in SrsGrade.entries) {
            assertEquals(grade, SrsGrade.fromWireName(grade.wireName))
        }
        assertNull(SrsGrade.fromWireName("perfect"))
    }

    @Test fun canonicalAnswerDerivesFromStructuredFields() {
        val base = Question(
            id = QuestionId("q1"),
            type = QuestionType.MULTIPLE_SELECT,
            question = "Pick",
            answer = "stale flat string",
            options = listOf("Pula", "Asul", "Dilaw"),
            correctOptions = listOf("Pula", "Asul"),
        )
        assertEquals("""["Pula","Asul"]""", base.canonicalAnswer())
        assertEquals(
            "yelo | tubig | singaw",
            base.copy(
                type = QuestionType.ORDERING,
                items = listOf("yelo", "tubig", "singaw"),
            ).canonicalAnswer(),
        )
        assertEquals(
            "H => Hydrogen | O => Oxygen",
            base.copy(
                type = QuestionType.MATCHING,
                pairs = listOf(MatchPair("H", "Hydrogen"), MatchPair("O", "Oxygen")),
            ).canonicalAnswer(),
        )
        assertEquals(
            "Maynila | Pilipinas",
            base.copy(
                type = QuestionType.WORD_BANK,
                blanks = listOf("Maynila", "Pilipinas"),
            ).canonicalAnswer(),
        )
        // Text types keep their answer; empty structured fields fall back to it.
        assertEquals(
            "H2O",
            base.copy(type = QuestionType.MULTIPLE_CHOICE, answer = "H2O").canonicalAnswer(),
        )
        assertEquals(
            "fallback",
            base.copy(
                type = QuestionType.ORDERING,
                answer = "fallback",
                items = emptyList(),
            ).canonicalAnswer(),
        )
    }

    @Test fun canonicalAnswerEscapesJsonStrings() {
        val question = Question(
            id = QuestionId("q1"),
            type = QuestionType.MULTIPLE_SELECT,
            question = "Pick",
            answer = "",
            correctOptions = listOf("say \"hi\"", "back\\slash"),
        )
        assertEquals("""["say \"hi\"","back\\slash"]""", question.canonicalAnswer())
    }

    @Test fun deckActiveQuestionsExcludeSuspended() {
        val q1 = Question(QuestionId("q1"), QuestionType.FLASHCARD, "a", "b")
        val q2 = Question(QuestionId("q2"), QuestionType.FLASHCARD, "c", "d")
        val deck = Deck(
            id = DeckId("deck-1"),
            title = "Synthetic",
            questions = listOf(q1, q2),
            suspended = setOf(QuestionId("q2")),
        )
        assertEquals(listOf(q1), deck.activeQuestions)
        assertEquals(q2, deck.question(QuestionId("q2")))
        assertNull(deck.question(QuestionId("missing")))
    }

    @Test fun defaultsMatchWebShapes() {
        val progress = Progress()
        assertEquals(0L, progress.xp)
        assertNull(progress.lastStudyDay)
        assertEquals(10.0, SrsConfig.DEFAULT.learningStepMinutes, 1e-9)
        assertEquals(1.25, SrsConfig.DEFAULT.easyBonus, 1e-9)
        assertEquals(365.0, SrsConfig.DEFAULT.maxIntervalDays, 1e-9)
        assertEquals(20, SrsConfig.DEFAULT.dailyNewCardCap)
        val card = SrsCard(dueMs = 123L)
        assertEquals(2.5, card.ease, 1e-9)
        assertEquals(0, card.reps)
    }
}
