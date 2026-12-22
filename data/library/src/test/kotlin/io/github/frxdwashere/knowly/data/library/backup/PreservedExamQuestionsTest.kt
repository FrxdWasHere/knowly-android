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
        assertEquals(listOf("q-comp", "q-essay"), all.map { it.question.id })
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
        assertEquals(
            1,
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
}
