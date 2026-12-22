package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import org.junit.Assert.assertEquals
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
}
