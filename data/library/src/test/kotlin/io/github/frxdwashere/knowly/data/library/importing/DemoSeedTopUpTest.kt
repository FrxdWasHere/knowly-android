package io.github.frxdwashere.knowly.data.library.importing

import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.generation.ProfileKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Demo-seed top-up filter (demo grew 3 -> 6 decks 2026-12-28):
 * existing demo installs gain only the missing bundled decks.
 */
class DemoSeedTopUpTest {

    private fun seed(vararg deckIds: String): StagedImport =
        StagedImport(
            profileId = "demo",
            profileKind = ProfileKind.DEMO,
            source = GenerationSource.SEED,
            decks = deckIds.map { StagedDeck(deckId = it, title = "Deck $it") },
            questions = deckIds.flatMap { deckId ->
                listOf("q1", "q2").map { qid ->
                    StagedQuestion(
                        deckId = deckId,
                        questionId = qid,
                        type = "flashcard",
                        promptText = "Prompt $deckId/$qid",
                        payloadJson = "{\"id\":\"$qid\"}",
                    )
                }
            },
            srsCards = listOf(StagedSrsCard(deckId = "ap", questionId = "q1")),
            progress = StagedProgress(),
            settingsJson = "{}",
            opaqueBlobs = listOf(StagedOpaqueBlob("notes", "{}")),
        )

    @Test fun existingThreeDeckInstallGetsOnlyTheNewThree() {
        val missing = missingDemoSeed(
            seed("science", "math", "english", "ap", "valed", "tle"),
            existingDeckIds = setOf("science", "math", "english"),
        )
        assertEquals(
            listOf("ap", "valed", "tle"),
            missing.decks.map { it.deckId },
        )
        assertEquals(6, missing.questions.size)
        assertTrue(missing.questions.all {
            it.deckId in setOf("ap", "valed", "tle")
        })
        assertEquals(emptyList<String>(), validateStagedImport(missing))
    }

    @Test fun completeInstallIsANoOp() {
        val missing = missingDemoSeed(
            seed("science", "math", "english", "ap", "valed", "tle"),
            existingDeckIds = setOf(
                "science", "math", "english", "ap", "valed", "tle",
            ),
        )
        assertTrue(missing.decks.isEmpty())
        assertTrue(missing.questions.isEmpty())
    }

    @Test fun unrelatedExistingDecksAreNeverTouchedOrDuplicated() {
        // A deck the seed does not know (user content sharing the
        // generation) neither blocks nor joins the top-up, and a
        // seed deck already present is never re-inserted.
        val missing = missingDemoSeed(
            seed("science", "ap"),
            existingDeckIds = setOf("science", "my-own-deck"),
        )
        assertEquals(listOf("ap"), missing.decks.map { it.deckId })
    }

    @Test fun topUpCarriesDecksOnlyNeverStudyState() {
        val missing = missingDemoSeed(
            seed("ap"),
            existingDeckIds = emptySet(),
        )
        assertTrue(missing.srsCards.isEmpty())
        assertEquals(null, missing.progress)
        assertEquals(null, missing.settingsJson)
        assertTrue(missing.opaqueBlobs.isEmpty())
        assertTrue(missing.structured.isEmpty)
        assertEquals(null, missing.backupSections)
        assertTrue(missing.properExams.isEmpty())
        assertTrue(missing.properExamAttempts.isEmpty())
    }
}
