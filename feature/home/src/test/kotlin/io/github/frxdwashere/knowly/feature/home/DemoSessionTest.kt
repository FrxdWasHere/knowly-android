package io.github.frxdwashere.knowly.feature.home

import io.github.frxdwashere.knowly.core.model.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSessionTest {
    private fun question(
        id: String,
        type: QuestionType,
        answer: String,
        options: List<String> = emptyList(),
        correctOptions: List<String> = emptyList(),
    ) = DemoQuestion(
        id = id,
        type = type,
        typeWireName = type.wireName,
        prompt = "Prompt $id",
        answer = answer,
        options = options,
        correctOptions = correctOptions,
    )

    private val mc = question(
        "q1", QuestionType.MULTIPLE_CHOICE, "B",
        options = listOf("A", "B", "C", "D"),
    )
    private val tf = question(
        "q2", QuestionType.TRUE_FALSE, "true",
        options = listOf("true", "false"),
    )
    private val flash = question("q3", QuestionType.FLASHCARD, "Gravity")

    @Test fun presentedOptionsAreDeterministicPermutation() {
        val a = presentedOptions(mc, seed = 42)
        val b = presentedOptions(mc, seed = 42)
        assertEquals(a, b)
        assertEquals(mc.options.sorted(), a.sorted())
    }

    @Test fun trueFalseKeepsAuthoredOrder() {
        assertEquals(listOf("true", "false"), presentedOptions(tf, seed = 7))
    }

    @Test fun multipleChoiceGradesOnTapAndAdvances() {
        var session = DemoSessionState.start(listOf(mc, tf))
        session = session.choose("B")
        assertTrue(session.graded)
        assertEquals(true, session.lastCorrect)
        assertEquals(1, session.correct)
        // Re-tapping after grading is a no-op.
        assertEquals(session, session.choose("A"))
        session = session.next()
        assertEquals(1, session.index)
        assertFalse(session.graded)
        session = session.choose("false").next()
        assertTrue(session.finished)
        assertEquals(1, session.correct)
        assertEquals(2, session.answered)
        assertEquals(1f, session.progress)
    }

    @Test fun multipleSelectNeedsExplicitCheck() {
        val ms = question(
            "q4", QuestionType.MULTIPLE_SELECT, "",
            options = listOf("A", "B", "C"),
            correctOptions = listOf("A", "C"),
        )
        var session = DemoSessionState.start(listOf(ms))
        assertEquals(session, session.checkMultipleSelect()) // nothing selected
        session = session.choose("A").choose("C")
        assertFalse(session.graded)
        session = session.checkMultipleSelect()
        assertEquals(true, session.lastCorrect)
    }

    @Test fun flashcardRevealsThenSelfGrades() {
        var session = DemoSessionState.start(listOf(flash))
        assertEquals(session, session.selfGrade(true)) // must reveal first
        session = session.reveal().selfGrade(false)
        assertEquals(false, session.lastCorrect)
        assertTrue(session.next().finished)
    }

    @Test fun nextBeforeGradingIsNoOp() {
        val session = DemoSessionState.start(listOf(mc, tf))
        assertEquals(session, session.next())
    }

    @Test fun mixedStartShufflesDeterministically() {
        val questions = (1..20).map {
            question("q$it", QuestionType.FLASHCARD, "a$it")
        }
        val a = DemoSessionState.start(questions, seed = 3, shuffleQuestions = true)
        val b = DemoSessionState.start(questions, seed = 3, shuffleQuestions = true)
        assertEquals(a.questions.map { it.id }, b.questions.map { it.id })
        assertEquals(questions.map { it.id }.sorted(), a.questions.map { it.id }.sorted())
    }

    @Test fun filterDecksMatchesDeckAndCardText() {
        val deck = DemoDeck(
            id = "d1", title = "Science", subject = "Science",
            description = "Cells and forces", questions = listOf(mc.copy(concept = "Waves")),
        )
        assertEquals(listOf(deck), filterDecks(listOf(deck), ""))
        assertEquals(listOf(deck), filterDecks(listOf(deck), "waves"))
        assertEquals(emptyList<DemoDeck>(), filterDecks(listOf(deck), "history"))
    }
}
