package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.model.Question
import io.github.frxdwashere.knowly.core.model.QuestionId
import io.github.frxdwashere.knowly.core.model.QuestionType
import io.github.frxdwashere.knowly.core.model.TutorNotes
import io.github.frxdwashere.knowly.core.model.WhyWrong
import io.github.frxdwashere.knowly.data.library.DeckContentUpdate
import io.github.frxdwashere.knowly.data.library.importing.StagedDeck
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun payloadOf(deck: StagedDeck): JsonObject =
    Json.parseToJsonElement(deck.payloadJson!!).jsonObject

private fun storedDeck() = StagedDeck(
    deckId = "deck-1",
    title = "Old title",
    subject = "Science",
    description = "Old description",
    colorToken = "var(--deck-2)",
    tags = listOf("cells"),
    favorite = true,
    isStem = true,
    createdAtMs = 100L,
    lastStudiedAtMs = 500L,
    sortIndex = 3,
    payloadJson = """
        {"id":"deck-1","title":"Old title","subject":"Science",
         "description":"Old description","color":"var(--deck-2)",
         "tags":["cells"],"isSTEM":true,"favorite":true,
         "labelIds":["label-1","label-2"],
         "linkedModuleIds":["module-1"],
         "learningPath":{"units":[{"id":"u1"}]},
         "lengthPreset":"short",
         "futureDeckField":{"nested":true},
         "srs":{"q1":{"reps":3}},"notes":{"q1":"my note"},
         "potatoMode":true}
    """.trimIndent(),
)

private fun authoredIncoming() = StagedDeck(
    deckId = "deck-1",
    title = "New title",
    subject = "Biology",
    description = null,
    tags = emptyList(),
    payloadJson = """
        {"title":"New title","subject":"Biology"}
    """.trimIndent(),
)

class DeckPreservationMergeTest {

    @Test
    fun authoredReplacePreservesColourLabelsLinksFavouriteAndUnknown() {
        val merged = mergeStagedDeckPreservingState(
            storedDeck(), authoredIncoming(),
        )
        assertEquals("New title", merged.title)
        assertEquals("Biology", merged.subject)
        assertEquals("var(--deck-2)", merged.colorToken)
        assertTrue(merged.favorite)
        assertEquals(100L, merged.createdAtMs)
        assertEquals(500L, merged.lastStudiedAtMs)
        assertEquals(3, merged.sortIndex)
        val payload = payloadOf(merged)
        assertEquals("var(--deck-2)", payload["color"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("label-1", "label-2"),
            payload["labelIds"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("module-1"),
            payload["linkedModuleIds"]!!.jsonArray
                .map { it.jsonPrimitive.content },
        )
        assertTrue(payload.containsKey("learningPath"))
        assertEquals(
            "short", payload["lengthPreset"]!!.jsonPrimitive.content,
        )
        assertTrue(payload.containsKey("futureDeckField"))
        assertEquals("true", payload["favorite"]!!.jsonPrimitive.content)
    }

    @Test
    fun clearingEditableFieldsDeletesThemInsteadOfResurrecting() {
        val merged = mergeStagedDeckPreservingState(
            storedDeck(), authoredIncoming(),
        )
        val payload = payloadOf(merged)
        // Description/tags/STEM flag cleared in the edit stay cleared.
        assertFalse(payload.containsKey("description"))
        assertFalse(payload.containsKey("tags"))
        assertFalse(payload.containsKey("isSTEM"))
        assertEquals("New title", payload["title"]!!.jsonPrimitive.content)
        assertEquals("Biology", payload["subject"]!!.jsonPrimitive.content)
    }

    @Test
    fun studyStateAndPotatoModeNeverEnterPayload() {
        val merged = mergeStagedDeckPreservingState(
            storedDeck(), authoredIncoming(),
        )
        val payload = payloadOf(merged)
        for (key in listOf(
            "srs", "notes", "masteredIds", "bookmarks", "suspended",
            "questions", "potatoMode",
        )) {
            assertFalse("payload must not carry $key", payload.containsKey(key))
        }
    }

    @Test
    fun explicitIncomingNonEditableFieldsWin() {
        val incoming = authoredIncoming().copy(
            colorToken = "var(--deck-5)",
            payloadJson = """
                {"title":"New title","subject":"Biology",
                 "color":"var(--deck-5)","labelIds":["label-9"],
                 "linkedModuleIds":[],"favorite":false,
                 "learningPath":{"units":[]}}
            """.trimIndent(),
        )
        val merged = mergeStagedDeckPreservingState(storedDeck(), incoming)
        assertEquals("var(--deck-5)", merged.colorToken)
        val payload = payloadOf(merged)
        assertEquals(
            listOf("label-9"),
            payload["labelIds"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertTrue(payload["linkedModuleIds"]!!.jsonArray.isEmpty())
        // Favourite is OR-preserved: an authored payload cannot
        // un-favourite a deck, and payload/column stay in agreement.
        assertTrue(merged.favorite)
        assertEquals("true", payload["favorite"]!!.jsonPrimitive.content)
    }

    @Test
    fun colourOnlyInPayloadIsPreservedAndReconciled() {
        val stored = storedDeck().copy(colorToken = null)
        val merged = mergeStagedDeckPreservingState(stored, authoredIncoming())
        assertEquals("var(--deck-2)", merged.colorToken)
        assertEquals(
            "var(--deck-2)",
            payloadOf(merged)["color"]!!.jsonPrimitive.content,
        )
    }
}

class QuestionPayloadMergeTest {

    @Test
    fun unknownFieldsSurviveRemovedKnownFieldsDoNotResurrect() {
        val existing = """
            {"id":"q1","type":"multiple-choice","question":"Old?",
             "answer":"A","options":["A","B"],
             "explanation":"old explanation",
             "futureQuestionField":42,
             "tutor":{"whyCorrect":"old why","futureTutorField":"keep"}}
        """.trimIndent()
        val edited = Json.parseToJsonElement(
            """
            {"id":"q1","type":"flashcard","question":"Front",
             "answer":"Back"}
            """.trimIndent(),
        ).jsonObject
        val merged = mergeQuestionPayloadPreserving(existing, edited)
        assertEquals("flashcard", merged["type"]!!.jsonPrimitive.content)
        assertEquals("42", merged["futureQuestionField"]!!.jsonPrimitive.content)
        // Cross-type/removed known keys stay deleted.
        assertFalse(merged.containsKey("options"))
        assertFalse(merged.containsKey("explanation"))
        val tutor = merged["tutor"]!!.jsonObject
        assertEquals(
            "keep", tutor["futureTutorField"]!!.jsonPrimitive.content,
        )
        assertFalse(tutor.containsKey("whyCorrect"))
    }
}

class DeckContentUpdateTest {

    private fun mc(id: String = "q1") = Question(
        id = QuestionId(id),
        type = QuestionType.MULTIPLE_CHOICE,
        question = "2+2?",
        answer = "4",
        options = listOf("3", "4"),
        tutor = TutorNotes(
            whyCorrect = "Two plus two.",
            whyWrong = listOf(WhyWrong("3", "Too small.")),
        ),
    )

    @Test
    fun validUpdatePassesAndMissingWhyCorrectIsLenient() {
        assertTrue(
            validateDeckContentUpdate(
                DeckContentUpdate(title = "Math", questions = listOf(mc())),
            ).isEmpty(),
        )
        // Hand-authored decks were saved through lenient import before
        // updateDeck; missing tutor text must not become unsavable.
        val noTutor = mc().copy(tutor = null)
        assertTrue(
            validateDeckContentUpdate(
                DeckContentUpdate(title = "Math", questions = listOf(noTutor)),
            ).isEmpty(),
        )
    }

    @Test
    fun blankAndDuplicateQuestionIdsAreRejected() {
        val blank = validateDeckContentUpdate(
            DeckContentUpdate(title = "Math", questions = listOf(mc(""))),
        )
        assertTrue(blank.any { it.contains("blank id") })
        val duplicate = validateDeckContentUpdate(
            DeckContentUpdate(
                title = "Math", questions = listOf(mc(), mc()),
            ),
        )
        assertTrue(duplicate.any { it.contains("Duplicate question id") })
    }

    @Test
    fun invalidQuestionShapeIsRejected() {
        val bad = mc().copy(answer = "5")
        val problems = validateDeckContentUpdate(
            DeckContentUpdate(title = "Math", questions = listOf(bad)),
        )
        assertTrue("expected problems, got none", problems.isNotEmpty())
    }

    @Test
    fun stagedImportKeepsIdsOrderAndUnknownQuestionFields() {
        val ordering = Question(
            id = QuestionId("q2"),
            type = QuestionType.ORDERING,
            question = "Order them",
            answer = "stale",
            items = listOf("first", "second"),
        )
        val update = DeckContentUpdate(
            title = "Math",
            subject = "Arithmetic",
            questions = listOf(mc(), ordering),
        )
        val staged = deckContentUpdateToStagedImport(
            deckId = "deck-1",
            update = update,
            profileId = "local",
            existingQuestionPayloads = mapOf(
                "q1" to """{"id":"q1","futureQuestionField":"keep-me"}""",
            ),
        )
        assertEquals(1, staged.decks.size)
        assertEquals("deck-1", staged.decks[0].deckId)
        // Staged deck carries no colour/favourite/labels: the applier
        // merge fills them from the stored row.
        assertEquals(null, staged.decks[0].colorToken)
        assertFalse(staged.decks[0].favorite)
        assertEquals(listOf("q1", "q2"), staged.questions.map { it.questionId })
        assertEquals(listOf(0, 1), staged.questions.map { it.sortIndex })
        // Canonical answer re-derived for structured types.
        assertEquals("first | second", staged.questions[1].answerText)
        assertEquals("2+2?", staged.questions[0].promptText)
        assertTrue(staged.questions[0].searchBodyText.contains("Two plus two"))
        val q1Payload = Json.parseToJsonElement(
            staged.questions[0].payloadJson,
        ).jsonObject
        assertEquals(
            "keep-me",
            q1Payload["futureQuestionField"]!!.jsonPrimitive.content,
        )
        assertEquals(
            "Two plus two.",
            q1Payload["tutor"]!!.jsonObject["whyCorrect"]!!
                .jsonPrimitive.content,
        )
    }

    @Test
    fun editPreservationRoundTripThroughBackupExport() {
        // Simulate the editor save: staged update merged over the
        // stored row, then backup export with the deck's study rows.
        val update = DeckContentUpdate(
            title = "Renamed",
            subject = "Biology",
            questions = listOf(mc()),
        )
        val staged = deckContentUpdateToStagedImport(
            "deck-1", update, "local",
        )
        val merged = mergeStagedDeckPreservingState(
            storedDeck(), staged.decks[0],
        )
        val backup = deckToBackupJson(
            ExportDeckInput(
                deckId = merged.deckId,
                title = merged.title,
                subject = merged.subject,
                description = merged.description,
                colorToken = merged.colorToken,
                tags = merged.tags,
                favorite = merged.favorite,
                isStem = merged.isStem,
                needsEquations = merged.needsEquations,
                needsGraphs = merged.needsGraphs,
                createdAtMs = merged.createdAtMs,
                lastStudiedAtMs = merged.lastStudiedAtMs,
                payloadJson = merged.payloadJson,
                questions = staged.questions.map {
                    ExportQuestionInput(it.questionId, it.payloadJson)
                },
                srs = listOf(
                    ExportSrsInput(
                        questionId = "q1",
                        ease = 2.5, intervalDays = 6.0, dueAtMs = 9_000L,
                        reps = 3, lapses = 1, lastReviewedAtMs = 5_000L,
                        streak = 2, suspended = false, bookmarked = true,
                        mastered = false, note = "my note",
                    ),
                    // Orphan for a removed question: retained, exports.
                    ExportSrsInput(
                        questionId = "q-removed",
                        ease = 2.5, intervalDays = 1.0, dueAtMs = 9_000L,
                        reps = 1, lapses = 0, lastReviewedAtMs = 4_000L,
                        streak = 1, suspended = true, bookmarked = false,
                        mastered = true, note = "orphan note",
                    ),
                ),
            ),
        )
        assertEquals("Renamed", backup["title"]!!.jsonPrimitive.content)
        assertEquals(
            "var(--deck-2)", backup["color"]!!.jsonPrimitive.content,
        )
        assertEquals("true", backup["favorite"]!!.jsonPrimitive.content)
        assertEquals(
            listOf("label-1", "label-2"),
            backup["labelIds"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("module-1"),
            backup["linkedModuleIds"]!!.jsonArray
                .map { it.jsonPrimitive.content },
        )
        assertTrue(backup.containsKey("learningPath"))
        assertEquals(
            listOf("q1"),
            backup["bookmarks"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
        assertEquals(
            listOf("q-removed"),
            backup["masteredIds"]!!.jsonArray
                .map { it.jsonPrimitive.content },
        )
        val notes = backup["notes"]!!.jsonObject
        assertEquals("my note", notes["q1"]!!.jsonPrimitive.content)
        assertEquals(
            "orphan note", notes["q-removed"]!!.jsonPrimitive.content,
        )
        assertTrue(backup["srs"]!!.jsonObject.containsKey("q1"))
        assertFalse(backup.containsKey("potatoMode"))
        // No JSON nulls anywhere in the exported deck.
        assertFalse(backup.toString().contains("null"))
    }
}
