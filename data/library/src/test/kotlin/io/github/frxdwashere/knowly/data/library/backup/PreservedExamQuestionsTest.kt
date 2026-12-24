package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Preserved exam-grade side channel -> sit-able questions. */
class PreservedExamQuestionsTest {

    private val blob = """
        [
          {"container":"deck","containerId":"deck-1","question":{
            "id":"q-comp","type":"computation","question":"6 * 7?",
            "answer":"42","numeric":{"value":42,"tolerance":0.5}}},
          {"container":"lesson","containerId":"lesson-1","question":{
            "id":"q-essay","type":"essay","question":"Discuss.",
            "answer":"Model","rubric":[{"criterion":"Depth","points":5}]}},
          {"container":"deck","containerId":"deck-1","question":{
            "id":"q-comp","type":"computation","question":"dup?",
            "answer":"1","numeric":{"value":1}}},
          {"container":"deck","containerId":"deck-2","question":{
            "id":"q-mc","type":"multiple-choice","question":"Pick?",
            "answer":"a","options":["a","b"]}},
          {"container":"module","containerId":"mod-1","question":{
            "id":"q-broken","type":"computation","question":"No numeric?",
            "answer":"42"}},
          {"nope":true},
          "junk"
        ]
    """.trimIndent()

    @Test
    fun `parses exam-grade only, dedupes, drops malformed`() {
        val all = parsePreservedExamQuestions(blob)
        // The second q-comp has distinct content: it is suffixed
        // and kept, not collapsed into the first copy.
        assertEquals(
            listOf("q-comp", "q-essay", "q-comp-2"),
            all.map { it.question.id },
        )
        assertEquals(
            ExamQuestionType.COMPUTATION,
            all[0].question.type,
        )
        assertEquals(42.0, all[0].question.numeric!!.value, 0.0)
        assertEquals("deck", all[0].container)
        assertEquals("lesson-1", all[1].containerId)
    }

    @Test
    fun `same container id in different kinds does not dedupe`() {
        // A deck and a lesson sharing an id string are different
        // pools; keying dedupe on containerId alone dropped one.
        val shared = """
            [
              {"container":"deck","containerId":"same","question":{
                "id":"q1","type":"computation","question":"6*7?",
                "answer":"42","numeric":{"value":42}}},
              {"container":"lesson","containerId":"same","question":{
                "id":"q1","type":"essay","question":"Discuss.",
                "answer":"Model",
                "rubric":[{"criterion":"Depth","points":5}]}}
            ]
        """.trimIndent()
        val all = parsePreservedExamQuestions(shared)
        assertEquals(2, all.size)
        assertEquals(listOf("deck", "lesson"), all.map { it.container })
    }

    @Test
    fun `filters by container and owner, tolerant of junk`() {
        // q-comp plus its distinct same-id copy, kept as q-comp-2.
        assertEquals(
            2,
            parsePreservedExamQuestions(blob, "deck", "deck-1").size,
        )
        assertEquals(
            1,
            parsePreservedExamQuestions(blob, containerId = "lesson-1")
                .size,
        )
        assertTrue(parsePreservedExamQuestions(null).isEmpty())
        assertTrue(parsePreservedExamQuestions("").isEmpty())
        assertTrue(parsePreservedExamQuestions("not json").isEmpty())
        assertTrue(parsePreservedExamQuestions("{}").isEmpty())
    }

    @Test
    fun `checkpoint counts span lesson module assessment only`() {
        // Fixture blob: deck pool (2 sit-able), one lesson essay,
        // one malformed module computation (dropped), one native
        // deck multiple-choice (dropped). Summary checkpoint
        // counts must see the lesson pool and nothing else.
        val counts = preservedCheckpointExamCounts(blob)
        assertEquals(mapOf(("lesson" to "lesson-1") to 1), counts)
        assertEquals(1, counts.preservedCount("lesson", listOf("lesson-1")))
        assertEquals(0, counts.preservedCount("module", listOf("mod-1")))
        assertEquals(
            0,
            counts.preservedCount("lesson", listOf("missing")),
        )
        assertTrue(preservedCheckpointExamCounts(null).isEmpty())
        assertTrue(preservedCheckpointExamCounts("junk").isEmpty())
        // Multi-container parse skips the deck pool entirely.
        val course = parsePreservedExamQuestions(
            blob, containers = setOf("lesson", "assessment"),
        )
        assertEquals(listOf("q-essay"), course.map { it.question.id })
        assertTrue(
            parsePreservedExamQuestions(
                blob, containers = emptySet(),
            ).isEmpty(),
        )
    }

    @Test
    fun `raw json is carried verbatim for editors`() {
        val first = parsePreservedExamQuestions(blob).first()
        assertTrue(first.rawJson.contains("\"numeric\""))
        assertTrue(first.rawJson.contains("\"q-comp\""))
    }

    @Test
    fun `replace entries keeps other containers, validates candidates`() {
        val edited = """{"id":"q-comp","type":"computation",
            "question":"6 * 8?","answer":"48",
            "numeric":{"value":48,"tolerance":0.5}} """.trimIndent()
        val merged = replacePreservedEntries(
            blob, "deck", "deck-1", listOf(edited),
        )
        assertNotNull(merged)
        val all = parsePreservedExamQuestions(merged)
        assertEquals(listOf("q-essay", "q-comp"), all.map { it.question.id })
        assertEquals("48", all[1].question.answer)
        // Invalid candidate (computation without numeric) refuses.
        assertNull(
            replacePreservedEntries(
                blob, "deck", "deck-1",
                listOf(
                    """{"id":"x","type":"computation","question":"?",
                        "answer":"1"}""".trimIndent(),
                ),
            ),
        )
        // Duplicate ids and unknown containers refuse.
        assertNull(
            replacePreservedEntries(
                blob, "deck", "deck-1", listOf(edited, edited),
            ),
        )
        assertNull(replacePreservedEntries(blob, "nope", "deck-1", emptyList()))
        // Empty list deletes the container's questions only.
        val cleared = replacePreservedEntries(blob, "deck", "deck-1", emptyList())
        assertEquals(
            listOf("q-essay"),
            parsePreservedExamQuestions(cleared).map { it.question.id },
        )
    }

    @Test
    fun `merge replaces staged container, keeps others verbatim`() {
        val existing = """[
          {"container":"deck","containerId":"d1","question":{"id":"a"}},
          {"container":"module","containerId":"m1","question":{"id":"b"}},
          {"nope":true}
        ]"""
        val staged = """[
          {"container":"module","containerId":"m1","question":{"id":"c"}}
        ]"""
        val merged = mergePreservedEntries(existing, staged)
        assertTrue(merged.contains("\"id\":\"a\""))
        assertTrue(merged.contains("\"id\":\"c\""))
        assertTrue(!merged.contains("\"id\":\"b\""))
        assertTrue(merged.contains("nope"))
    }

    @Test
    fun `merge with empty or malformed staged keeps existing`() {
        val existing = """[{"container":"deck","containerId":"d1"}]"""
        assertEquals(existing, mergePreservedEntries(existing, "[]"))
        assertEquals(existing, mergePreservedEntries(existing, "junk"))
        assertEquals("[]", mergePreservedEntries(null, "junk"))
    }

    @Test
    fun `blank-id questions are minted distinct stable ids`() {
        val blankBlob = """
            [
              {"container":"deck","containerId":"d1","position":1,
               "question":{"type":"computation","question":"6*7?",
                 "answer":"42","numeric":{"value":42}}},
              {"container":"deck","containerId":"d1","position":3,
               "question":{"id":"","type":"computation",
                 "question":"6*8?","answer":"48",
                 "numeric":{"value":48}}},
              {"container":"deck","containerId":"d1","position":1,
               "question":{"type":"computation","question":"6*7?",
                 "answer":"42","numeric":{"value":42}}}
            ]
        """.trimIndent()
        val all = parsePreservedExamQuestions(blankBlob)
        // Distinct blank-id questions survive with distinct minted
        // ids; the exact duplicate does not resurrect.
        assertEquals(
            listOf("d1-exam-2", "d1-exam-4"),
            all.map { it.question.id },
        )
        assertEquals(listOf(1, 3), all.map { it.position })
        // Raw JSON carries the minted id, never the position mirror.
        assertTrue(all[0].rawJson.contains("d1-exam-2"))
        assertTrue(!all[0].rawJson.contains("__knowlyAuthoredPosition"))
        // Re-importing the normalized blob is a no-op.
        val entries = kotlinx.serialization.json.Json
            .parseToJsonElement(blankBlob)
            as kotlinx.serialization.json.JsonArray
        val normalized = normalizePreservedEntries(
            entries.mapNotNull {
                it as? kotlinx.serialization.json.JsonObject
            },
        )
        assertEquals(
            normalized.toString(),
            normalizePreservedEntries(normalized).toString(),
        )
        assertEquals(
            all.map { it.question.id },
            parsePreservedExamQuestions(
                kotlinx.serialization.json.JsonArray(normalized)
                    .toString(),
            ).map { it.question.id },
        )
    }

    @Test
    fun `merge carries stored position and is idempotent`() {
        val existing = """
            [{"container":"deck","containerId":"d1","position":1,
              "question":{"id":"e1","type":"computation",
                "question":"6*7?","answer":"42",
                "numeric":{"value":42}}}]
        """.trimIndent()
        // Re-imported pool without positions (split upstream):
        // the stored slot is inherited, not demoted to the end.
        val staged = """
            [{"container":"deck","containerId":"d1",
              "question":{"id":"e1","type":"computation",
                "question":"6*7?","answer":"42",
                "numeric":{"value":42}}}]
        """.trimIndent()
        val merged = mergePreservedEntries(existing, staged)
        assertEquals(
            listOf(1),
            parsePreservedExamQuestions(merged).map { it.position },
        )
        // Re-importing the same staged pool again changes nothing.
        assertEquals(merged, mergePreservedEntries(merged, staged))
    }

    @Test
    fun `replace keeps authored slots and mints blank ids`() {
        val positioned = """
            [
              {"container":"deck","containerId":"d1","position":1,
               "question":{"id":"e1","type":"computation",
                 "question":"6*7?","answer":"42",
                 "numeric":{"value":42}}},
              {"container":"deck","containerId":"d1","position":3,
               "question":{"id":"e2","type":"computation",
                 "question":"6*8?","answer":"48",
                 "numeric":{"value":48}}}
            ]
        """.trimIndent()
        // Pure reorder permutes the old slots.
        val reordered = replacePreservedEntries(
            positioned, "deck", "d1",
            listOf(
                """{"id":"e2","type":"computation","question":"6*8?",
                    "answer":"48","numeric":{"value":48}}""",
                """{"id":"e1","type":"computation","question":"6*7?",
                    "answer":"42","numeric":{"value":42}}""",
            ),
        )
        assertEquals(
            listOf("e2" to 1, "e1" to 3),
            parsePreservedExamQuestions(reordered)
                .map { it.question.id to it.position },
        )
        // A new blank-id question appends after the last slot with
        // a minted id instead of refusing the save.
        val appended = replacePreservedEntries(
            positioned, "deck", "d1",
            listOf(
                """{"id":"e1","type":"computation","question":"6*7?",
                    "answer":"42","numeric":{"value":42}}""",
                """{"type":"computation","question":"6*9?",
                    "answer":"54","numeric":{"value":54}}""",
            ),
        )
        assertNotNull(appended)
        val parsed = parsePreservedExamQuestions(appended)
        assertEquals(2, parsed.size)
        assertEquals(1, parsed[0].position)
        assertEquals(4, parsed[1].position)
        assertTrue(parsed[1].question.id.isNotBlank())
    }

    @Test
    fun `interleave reproduces authored order, legacy appends`() {
        fun q(id: String) = kotlinx.serialization.json.JsonObject(
            mapOf(
                "id" to kotlinx.serialization.json.JsonPrimitive(id),
            ),
        )
        val merged = interleaveByAuthoredPosition(
            listOf(q("n0"), q("n2"), q("n4")),
            listOf(1 to q("e1"), 3 to q("e3"), null to q("legacy")),
        )
        assertEquals(
            listOf("n0", "e1", "n2", "e3", "n4", "legacy"),
            merged.map {
                (it["id"] as kotlinx.serialization.json.JsonPrimitive)
                    .content
            },
        )
    }
}
