package io.github.frxdwashere.knowly.data.library.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedImportTest {

    private fun deck(id: String): StagedDeck = StagedDeck(deckId = id, title = "Deck $id")

    private fun question(deckId: String, id: String, type: String = "flashcard"): StagedQuestion =
        StagedQuestion(
            deckId = deckId,
            questionId = id,
            type = type,
            promptText = "Prompt $id",
            payloadJson = "{\"id\":\"$id\"}",
        )

    @Test fun wellFormedStagedImportHasNoProblems() {
        val staged = StagedImport(
            profileId = "local",
            decks = listOf(deck("d1")),
            questions = listOf(question("d1", "q1"), question("d1", "q2", "multiple-choice")),
            srsCards = listOf(StagedSrsCard(deckId = "d1", questionId = "q1")),
            opaqueBlobs = listOf(StagedOpaqueBlob("notes", "{\"notebooks\":[]}")),
        )
        assertEquals(emptyList<String>(), validateStagedImport(staged))
    }

    @Test fun duplicateDeckIdsAreRejected() {
        val staged = StagedImport(
            profileId = "local",
            decks = listOf(deck("d1"), deck("d1")),
        )
        assertTrue(validateStagedImport(staged).any { it.contains("duplicate deck") })
    }

    @Test fun questionReferencingUnknownDeckOrTypeIsRejected() {
        val staged = StagedImport(
            profileId = "local",
            decks = listOf(deck("d1")),
            questions = listOf(
                question("missing-deck", "q1"),
                question("d1", "q2", type = "essay"),
            ),
        )
        val problems = validateStagedImport(staged)
        assertTrue(problems.any { it.contains("unknown deck") })
        assertTrue(problems.any { it.contains("unknown type") })
    }

    @Test fun sameQuestionIdInDifferentDecksIsAllowed() {
        val staged = StagedImport(
            profileId = "local",
            decks = listOf(deck("d1"), deck("d2")),
            questions = listOf(question("d1", "q1"), question("d2", "q1")),
        )
        assertEquals(emptyList<String>(), validateStagedImport(staged))

        val duplicate = staged.copy(
            questions = listOf(question("d1", "q1"), question("d1", "q1")),
        )
        assertTrue(
            validateStagedImport(duplicate).any { it.contains("duplicate question") },
        )
    }

    @Test fun srsCardMustReferenceKnownQuestionWithFiniteValues() {
        val staged = StagedImport(
            profileId = "local",
            decks = listOf(deck("d1")),
            questions = listOf(question("d1", "q1")),
            srsCards = listOf(
                StagedSrsCard(deckId = "d1", questionId = "ghost"),
                StagedSrsCard(deckId = "d1", questionId = "q1", ease = Double.NaN),
            ),
        )
        val problems = validateStagedImport(staged)
        assertTrue(problems.any { it.contains("unknown question") })
        assertTrue(problems.any { it.contains("non-finite") })
    }

    @Test fun duplicateBlobKeysAndSessionsAreRejected() {
        val staged = StagedImport(
            profileId = "local",
            sessionSummaries = listOf(
                StagedSessionSummary(sessionId = "s1"),
                StagedSessionSummary(sessionId = "s1"),
            ),
            opaqueBlobs = listOf(
                StagedOpaqueBlob("notes", "{}"),
                StagedOpaqueBlob("notes", "{}"),
            ),
        )
        val problems = validateStagedImport(staged)
        assertTrue(problems.any { it.contains("duplicate session") })
        assertTrue(problems.any { it.contains("duplicate opaque blob") })
    }

    @Test fun jsonStringArrayEscapesQuotesAndBackslashes() {
        assertEquals("[]", jsonStringArray(emptyList()))
        assertEquals(
            "[\"a\",\"b\\\"c\",\"d\\\\e\",\"f\\ng\"]",
            jsonStringArray(listOf("a", "b\"c", "d\\e", "f\ng")),
        )
    }
}
