package io.github.frxdwashere.knowly.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Strict-import dispatch for Proper Exams (web PR #94): exam papers
 * must win over the cheat-sheet `sections[]` branch, the `{exam: …}`
 * wrapper must unwrap, and cheat sheets must stay cheat sheets.
 */
class ExamDispatchTest {

    private val examJson = """
        {
          "title": "Science — Term Exam",
          "subject": "Science",
          "instructions": "Answer every question.",
          "passingScore": 60,
          "sections": [
            {
              "title": "Section A",
              "questions": [
                {"type":"multiple-choice","question":"Red planet?",
                 "options":["Mars","Venus"],"answer":"Mars","points":1},
                {"type":"computation","question":"180 km in 2.5 h. Speed?",
                 "numeric":{"value":72,"tolerance":0.5,"unit":"km/h"},
                 "points":2}
              ]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `exam sections dispatch to EXAM not cheat sheet`() {
        val result = StrictImportParser.parse(examJson)
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.EXAM, result.kind)
        assertNotNull(result.exam)
        assertEquals(2, result.exam!!.questions.size)
        assertNull(result.cheatSheet)
        assertNull(result.deck)
    }

    @Test
    fun `exam wrapper unwraps through dispatch`() {
        val result = StrictImportParser.parse("""{"exam": $examJson}""")
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.EXAM, result.kind)
        assertEquals("Science — Term Exam", result.exam!!.title)
    }

    @Test
    fun `flat exam shorthand with exam markers dispatches to EXAM`() {
        val result = StrictImportParser.parse(
            """
            {"title":"Quick paper","instructions":"Go.",
             "passingScore":50,
             "questions":[
               {"type":"true-false","question":"Ice floats.",
                "answer":"true","points":1}
             ]}
            """.trimIndent(),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.EXAM, result.kind)
        assertEquals(1, result.exam!!.questions.size)
    }

    @Test
    fun `cheat sheet sections stay cheat sheets`() {
        val result = StrictImportParser.parse(
            """
            {"title":"Bio sheet","subject":"Biology",
             "sections":[
               {"title":"Cells","points":[{"text":"Mitochondria make ATP."}]}
             ]}
            """.trimIndent(),
        )
        assertEquals(ImportKind.CHEAT_SHEET, result.kind)
        assertNull(result.exam)
    }

    @Test
    fun `stored paper re-read preserves identity`() {
        val imported = ExamImportParser.parse(examJson).exam!!
        val stored = ExamExport.toJsonString(imported)
        val reread = ExamImportParser.parseStored(stored, imported.id)
        assertNotNull(reread)
        assertEquals(imported.id, reread!!.id)
        assertEquals(
            imported.questions.map { it.id },
            reread.questions.map { it.id },
        )
    }
}
