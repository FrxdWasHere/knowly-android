package io.github.frxdwashere.knowly

import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.demoSeedToStagedImport
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bundled demo seed (Track T, wave 4): 6 decks x 20 real questions,
 * expanded from 3 x 20 toward web's 25 x 60 sample profile. The seed
 * parser is tolerant — malformed questions are silently dropped — so
 * this pins staged counts to authored counts: nothing in the asset
 * may fall out on the way into the DEMO profile.
 */
class DemoDecksAssetTest {

    private val seedText: String by lazy {
        listOf(
            File("src/main/assets/demo-decks.json"),
            File("app/src/main/assets/demo-decks.json"),
        ).first { it.isFile }.readText()
    }

    private val decks: List<JsonObject> by lazy {
        Json.parseToJsonElement(seedText).jsonObject
            .getValue("decks").jsonArray.map { it.jsonObject }
    }

    private fun JsonObject.str(key: String): String =
        getValue(key).jsonPrimitive.content

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }

    private fun questions(deck: JsonObject): List<JsonObject> =
        deck.getValue("questions").jsonArray.map { it.jsonObject }

    @Test fun sixDecksOfTwentyAllSurviveTheSeedParser() {
        assertEquals(
            listOf(
                "demo-science-10", "demo-math-10", "demo-language-10",
                "demo-ap-10", "demo-valed-10", "demo-tle-ict-10",
            ),
            decks.map { it.str("id") },
        )
        decks.forEach { deck ->
            assertEquals(deck.str("id"), 20, questions(deck).size)
        }
        val staged = demoSeedToStagedImport(seedText)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        assertEquals("demo", staged.profileId)
        assertEquals(6, staged.decks.size)
        // Tolerant parser dropped nothing and suffixed no id.
        assertEquals(120, staged.questions.size)
        assertEquals(
            decks.flatMap { deck -> questions(deck).map { it.str("id") } },
            staged.questions.map { it.questionId },
        )
        staged.decks.forEach { deck ->
            assertEquals(
                deck.deckId, 20,
                staged.questions.count { it.deckId == deck.deckId },
            )
        }
    }

    @Test fun everyDeckCoversAllNineNativeTypes() {
        val nine = setOf(
            "multiple-choice", "multiple-select", "true-false",
            "flashcard", "fill-blank", "short-answer", "ordering",
            "matching", "word-bank",
        )
        decks.forEach { deck ->
            assertEquals(
                deck.str("id"), nine,
                questions(deck).map { it.str("type") }.toSet(),
            )
        }
    }

    @Test fun authoredAnswersAreConsistentWithTheirPayloads() {
        val mcPositions = mutableListOf<Int>()
        decks.forEach { deck ->
            questions(deck).forEach { q ->
                val where = q.str("id")
                assertTrue(where, q.str("question").isNotBlank())
                assertTrue(where, q.str("answer").isNotBlank())
                assertTrue(
                    where,
                    q.str("difficulty") in setOf("easy", "medium"),
                )
                when (q.str("type")) {
                    "multiple-choice" -> {
                        val options = q.strings("options")
                        assertEquals(where, 4, options.size)
                        assertEquals(where, 4, options.toSet().size)
                        assertTrue(where, q.str("answer") in options)
                        mcPositions += options.indexOf(q.str("answer"))
                        assertTutorCoversWrongOptions(
                            q, options.filter { it != q.str("answer") },
                        )
                    }
                    "multiple-select" -> {
                        val options = q.strings("options")
                        val correct = q.strings("correctOptions")
                        assertTrue(where, correct.isNotEmpty())
                        assertTrue(where, options.containsAll(correct))
                        assertEquals(
                            where, correct,
                            Json.parseToJsonElement(q.str("answer"))
                                .jsonArray.map { it.jsonPrimitive.content },
                        )
                        assertTutorCoversWrongOptions(
                            q, options.filter { it !in correct },
                        )
                    }
                    "true-false" -> {
                        assertTrue(
                            where,
                            q.str("answer") in setOf("true", "false"),
                        )
                        assertEquals(
                            where, listOf("true", "false"),
                            q.strings("options"),
                        )
                    }
                    "ordering" -> assertEquals(
                        where, q.strings("items").joinToString(" | "),
                        q.str("answer"),
                    )
                    "matching" -> {
                        val pairs = q.getValue("pairs").jsonArray
                            .map { it.jsonObject }
                        assertEquals(
                            where,
                            pairs.joinToString(" | ") {
                                "${it.str("left")} => ${it.str("right")}"
                            },
                            q.str("answer"),
                        )
                        assertEquals(
                            where, pairs.size,
                            pairs.map { it.str("left") }.toSet().size,
                        )
                    }
                    "word-bank" -> {
                        val blanks = q.strings("blanks")
                        assertEquals(
                            where, blanks.joinToString(" | "),
                            q.str("answer"),
                        )
                        assertTrue(
                            where,
                            q.strings("wordBank").containsAll(blanks),
                        )
                        assertEquals(
                            where, blanks.size,
                            q.str("question").split("___").size - 1,
                        )
                    }
                    "fill-blank" -> assertTrue(
                        where, "___" in q.str("question"),
                    )
                }
            }
        }
        // Correct answers are spread over all four slots, never
        // parked in the first (the builder-default failure mode).
        val bySlot = mcPositions.groupingBy { it }.eachCount()
        assertEquals(setOf(0, 1, 2, 3), bySlot.keys)
        bySlot.values.forEach { count ->
            assertTrue("MC slot count $count", count in 6..12)
        }
    }

    private fun assertTutorCoversWrongOptions(
        q: JsonObject,
        wrongOptions: List<String>,
    ) {
        val tutor = q.getValue("tutor").jsonObject
        assertTrue(q.str("id"), tutor.str("whyCorrect").isNotBlank())
        val covered = tutor.getValue("whyWrong").jsonArray
            .map { it.jsonObject }
        assertEquals(
            q.str("id"), wrongOptions.toSet(),
            covered.map { it.str("option") }.toSet(),
        )
        covered.forEach {
            assertTrue(q.str("id"), it.str("why").isNotBlank())
        }
    }
}
