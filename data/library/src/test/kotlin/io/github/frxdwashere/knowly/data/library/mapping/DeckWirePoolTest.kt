package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.data.library.importing.StagedModule
import io.github.frxdwashere.knowly.data.library.importing.StagedQuestion
import io.github.frxdwashere.knowly.data.library.importing.StagedStructuredContent
import io.github.frxdwashere.knowly.data.library.importing.StructuredOwnerKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unified deck-wire pool serializer (unification step 3): the
 * one path strict deck export and structured single-file export
 * share. Pins authored-position interleaving, position-mirror
 * stripping, unknown-type verbatim carriage, and id-collision
 * suffixing that can never emit a duplicate id — including the
 * structured-export case (native `x`, preserved `x` and `x-2`)
 * the pre-unification structured copy exported as two `x-2`s.
 */
class DeckWirePoolTest {

    private fun obj(json: String): JsonObject =
        parseJsonObjectOrNull(json)!!

    private fun entry(
        container: String,
        containerId: String,
        position: Int?,
        questionJson: String,
    ): JsonObject {
        val positionField =
            position?.let { """"position":$it,""" } ?: ""
        return obj(
            """{"container":"$container","containerId":"$containerId",""" +
                positionField + """"question":$questionJson}""",
        )
    }

    private fun essay(id: String, prompt: String = "Discuss."): String =
        """{"id":"$id","type":"essay","question":"$prompt",""" +
            """"answer":"Model.","rubric":[{"criterion":"c","points":1}],""" +
            """"points":2}"""

    private fun ids(questions: List<JsonObject>): List<String?> =
        questions.map { it.stringOrNull("id") }

    @Test fun interleavesAtAuthoredPositionsAndStripsMirror() {
        val native = listOf(
            obj("""{"id":"n1","type":"flashcard","question":"Q1","answer":"A1"}"""),
            null, // export-filtered native still counts for positions
            obj("""{"id":"n2","type":"flashcard","question":"Q2","answer":"A2"}"""),
        )
        val pool = unifiedQuestionPoolJson(
            native = native,
            nativeIds = setOf("n1", "dropped", "n2"),
            preservedEntries = listOf(
                entry(
                    "deck", "d1", position = 1,
                    questionJson = essay("e1").dropLast(1) +
                        ""","__knowlyAuthoredPosition":1}""",
                ),
                // Unpositioned legacy entry appends, payload intact.
                entry("deck", "d1", position = null, essay("e2")),
            ),
        )
        assertEquals(listOf("n1", "e1", "n2", "e2"), ids(pool))
        assertTrue(pool.none { "__knowlyAuthoredPosition" in it })
        val e1 = pool.single { it.stringOrNull("id") == "e1" }
        assertEquals("essay", e1.stringOrNull("type"))
        assertTrue("rubric" in e1)
    }

    @Test fun collisionSuffixAvoidsPreservedAuthoredIds() {
        val pool = unifiedQuestionPoolJson(
            native = listOf(
                obj("""{"id":"x","type":"flashcard","question":"Q","answer":"A"}"""),
            ),
            nativeIds = setOf("x"),
            preservedEntries = listOf(
                entry("deck", "d1", null, essay("x", "First.")),
                entry("deck", "d1", null, essay("x-2", "Second.")),
            ),
        )
        // x (native), x -> x-3 (x-2 is authored), x-2 kept.
        assertEquals(listOf("x", "x-3", "x-2"), ids(pool))
        assertEquals(3, ids(pool).toSet().size)
    }

    @Test fun unknownPreservedTypeEmittedVerbatim() {
        val pool = unifiedQuestionPoolJson(
            native = emptyList(),
            nativeIds = emptySet(),
            preservedEntries = listOf(
                entry(
                    "deck", "d1", null,
                    """{"id":"future","type":"hologram","question":"?",""" +
                        """"payload":{"nested":[1,2]}}""",
                ),
            ),
        )
        assertEquals(listOf("future"), ids(pool))
        assertEquals("hologram", pool.single().stringOrNull("type"))
        assertTrue("payload" in pool.single())
    }

    @Test fun structuredModuleExportUsesUnifiedCollisionRule() {
        val module = StagedModule(moduleId = "mod-1", title = "Module")
        val native = StagedQuestion(
            deckId = "mod-1",
            questionId = "x",
            type = "flashcard",
            payloadJson =
                """{"id":"x","type":"flashcard","question":"Q","answer":"A"}""",
            ownerKind = StructuredOwnerKind.MODULE,
            ownerId = "mod-1",
        )
        val exported = moduleToJson(
            module,
            StagedStructuredContent(),
            listOf(native),
            includePayload = false,
            preserved = listOf(
                entry("module", "mod-1", null, essay("x", "First.")),
                entry("module", "mod-1", null, essay("x-2", "Second.")),
                // Another container's pool never leaks in.
                entry("module", "other", null, essay("alien")),
            ),
        )
        val questions = (exported["questions"] as JsonArray)
            .map { it as JsonObject }
        assertEquals(listOf("x", "x-3", "x-2"), ids(questions))
    }

    @Test fun strictDeckExportUsesUnifiedCollisionRule() {
        val deck = ExportDeckInput(
            deckId = "d1",
            title = "Deck",
            subject = "General",
            description = null,
            colorToken = null,
            tags = emptyList(),
            favorite = false,
            isStem = null,
            needsEquations = null,
            needsGraphs = null,
            createdAtMs = 0L,
            lastStudiedAtMs = null,
            payloadJson = null,
            questions = listOf(
                ExportQuestionInput(
                    questionId = "x",
                    payloadJson =
                        """{"id":"x","type":"flashcard","question":"Q","answer":"A"}""",
                ),
            ),
            srs = emptyList(),
        )
        val exported = deckToStrictJson(
            deck,
            preservedExamQuestions = listOf(
                obj(essay("x", "First.")),
                obj(essay("x-2", "Second.")),
            ),
        )!!
        val questions = (exported["questions"] as JsonArray)
            .map { it as JsonObject }
        assertEquals(listOf("x", "x-3", "x-2"), ids(questions))
    }
}
