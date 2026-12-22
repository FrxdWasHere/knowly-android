package io.github.frxdwashere.knowly.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exam-grade questions inside deck/module/course pools: they stage
 * through the preserved side channel, checkpoint blocks may
 * reference them, and invalid payloads fail strict import.
 */
class ExamPoolImportTest {

    private val computation = """
        {"id":"eq1","type":"computation","question":"180 km in 2.5 h. Speed?",
         "numeric":{"value":72,"tolerance":0.5,"unit":"km/h"},"points":2}
    """.trimIndent()

    @Test
    fun `module exam checkpoint question parses and block resolves`() {
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,
             "blocks":[
               {"type":"checkpoint","content":{"questionIds":["eq1"]}}],
             "questions":[$computation]}
            """.trimIndent(),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.MODULE, result.kind)
        assertEquals(0, result.module!!.questions.size)
        assertEquals(1, result.module!!.preservedExamQuestions.size)
        assertTrue(
            result.module!!.blocks.single().content.toString()
                .contains("\"eq1\""),
        )
    }

    @Test
    fun `course lesson and assessment exam questions parse`() {
        val result = StrictImportParser.parse(
            """
            {"title":"C","modules":[
              {"title":"Mod","lessons":[
                {"title":"L",
                 "blocks":[{"type":"checkpoint",
                            "content":{"questionIds":["eq1"]}}],
                 "questions":[$computation]}],
               "quiz":{"title":"Quiz","questions":[$computation]}}],
             "finalExam":{"title":"Final","questions":[$computation]}}
            """.trimIndent(),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        val module = result.course!!.modules.single()
        assertEquals(
            1,
            module.lessons.single().preservedExamQuestions.size,
        )
        assertEquals(1, module.quiz!!.preservedExamQuestions.size)
        assertEquals(
            1,
            result.course!!.finalExam!!.preservedExamQuestions.size,
        )
    }

    @Test
    fun `deck exam question parses into preserved pool`() {
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[$computation]}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(1, result.deck!!.preservedExamQuestions.size)
    }

    @Test
    fun `exam pool question without id fails`() {
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[],
             "questions":[{"type":"computation","question":"1+1?",
               "numeric":{"value":2},"points":1}]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `invalid exam payload fails strict import`() {
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[],
             "questions":[{"id":"eq1","type":"computation",
               "question":"1+1?","points":1}]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `duplicate id across nine-type and exam pools fails`() {
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[],
             "questions":[
               {"id":"eq1","type":"multiple-choice","question":"Red?",
                "options":["Mars","Venus"],"answer":"Mars"},
               $computation]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
    }
}
