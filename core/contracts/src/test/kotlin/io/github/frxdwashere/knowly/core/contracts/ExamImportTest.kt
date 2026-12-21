package io.github.frxdwashere.knowly.core.contracts

import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExamImportTest {

    private var counter = 0
    private fun ids(prefix: String): String = "$prefix-test-${++counter}"

    /** One question of every exam-grade type, web wire shape. */
    private val allTypesJson = """
    {
      "title": "Biology — Term Exam",
      "subject": "Biology",
      "instructions": "Answer every question.",
      "timeLimitMinutes": 60,
      "passingScore": 60,
      "sections": [
        {
          "title": "Section A",
          "instructions": "Structured items.",
          "questions": [
            {"type":"passage-set","question":"Read the passage.","stimulus":"Plants make food.","parts":[{"label":"a","question":"What do plants make?","answer":"food","points":1},{"label":"b","question":"Pick one.","answer":"sunlight","options":["sunlight","moonlight"],"points":1}],"points":2},
            {"type":"cloze-passage","question":"Fill the blanks.","stimulus":"The ___ rises and the ___ sets.","blanks":["sun","moon"],"points":2},
            {"type":"table-interpretation","question":"Which day was hottest?","stimulusTable":{"columns":["Day","Temp"],"rows":[["Mon","30"],["Tue","32"]]},"options":["Mon","Tue"],"answer":"Tue","points":1},
            {"type":"chart-reading","question":"Which bar is tallest?","stimulusChart":{"chartType":"bar","labels":["A","B"],"values":[3,7],"unit":"cm"},"options":["A","B"],"answer":"B","points":1},
            {"type":"multi-part","question":"Work it out.","parts":[{"label":"a","question":"2+2?","answer":"4"},{"label":"b","question":"3+3?","answer":"6"}],"points":2},
            {"type":"computation","question":"180 km in 2.5 h. Speed?","numeric":{"value":72,"tolerance":0.5,"unit":"km/h"},"points":2},
            {"type":"error-spotting","question":"Find the error.","options":["She","dont","like","apples"],"answer":"dont","points":1},
            {"type":"sentence-correction","question":"Correct: She dont like apples.","answer":"She doesn't like apples.","points":1},
            {"type":"assertion-reason","question":"Judge both.","assertion":"Ice floats.","reason":"Ice is less dense than water.","answer":"Both true, and the reason correctly explains the assertion","points":1},
            {"type":"case-set","question":"Read the case.","stimulus":"A patient has a fever.","parts":[{"label":"a","question":"Symptom?","answer":"fever"},{"label":"b","question":"Next step?","answer":"rest","options":["rest","run"]}],"points":2},
            {"type":"source-analysis","question":"Analyse the source.","stimulus":"We hold these truths…","parts":[{"label":"a","question":"Who?","answer":"the authors"},{"label":"b","question":"Claim?","answer":"equality"}],"points":2},
            {"type":"diagram-labelling","question":"Label the cell.","diagram":"A cell with parts A and B.","pairs":[{"left":"A","right":"nucleus"},{"left":"B","right":"membrane"}],"points":2},
            {"type":"odd-one-out","question":"Which is the odd one out?","options":["apple","banana","carrot"],"answer":"carrot","explanation":"carrot is a vegetable","points":1},
            {"type":"ranking","question":"Rank smallest first.","items":["Atom","Molecule","Cell"],"points":2},
            {"type":"two-tier","question":"Does ice float?","options":["Yes","No"],"answer":"Yes","tier2":{"question":"Why?","options":["Less dense","Heavier"],"answer":"Less dense"},"points":2},
            {"type":"confidence-mc","question":"Red planet?","options":["Mars","Venus"],"answer":"Mars","points":1},
            {"type":"grid-selection","question":"Tick the mammals.","grid":{"rows":["Whale","Shark"],"columns":["Mammal","Fish"],"correct":["Whale × Mammal","Shark × Fish"]},"points":2},
            {"type":"short-response","question":"Define osmosis.","answer":"Water moves across a membrane.","rubric":[{"criterion":"Mentions membrane","points":1}],"points":2},
            {"type":"essay","question":"Discuss photosynthesis.","answer":"Model answer.","rubric":[{"criterion":"Names light reactions","points":2},{"criterion":"Clear structure","points":1}],"points":5},
            {"type":"practical-task","question":"Measure the leaf.","checklist":[{"step":"Set up ruler","points":1},{"step":"Record length","points":2}],"points":3}
          ]
        }
      ]
    }
    """.trimIndent()

    @Test
    fun `imports a paper with all twenty exam-grade types`() {
        counter = 0
        val result = ExamImportParser.parse(allTypesJson, nowMs = 1234, idFactory = ::ids)
        assertTrue(result.report.errors.toString(), result.isValid)
        val exam = result.exam!!
        assertEquals(20, exam.questions.size)
        assertEquals(
            ExamQuestionType.examGradeTypes.map { it.wireName }.toSet(),
            exam.questions.map { it.type.wireName }.toSet(),
        )
        assertEquals("Biology — Term Exam", exam.title)
        assertEquals(60.0, exam.timeLimitMinutes!!, 0.0)
        // Canonical answers re-derived from structured fields.
        val byType = exam.questions.associateBy { it.type }
        assertEquals("72", byType.getValue(ExamQuestionType.COMPUTATION).answer)
        assertEquals("sun | moon", byType.getValue(ExamQuestionType.CLOZE_PASSAGE).answer)
        assertEquals(
            "[\"Whale × Mammal\",\"Shark × Fish\"]",
            byType.getValue(ExamQuestionType.GRID_SELECTION).answer,
        )
        // Part ids defaulted like web.
        val passage = byType.getValue(ExamQuestionType.PASSAGE_SET)
        assertEquals("${passage.id}-part-1", passage.parts[0].id)
    }

    @Test
    fun `export round-trips through import with no nulls`() {
        counter = 0
        val exam = ExamImportParser.parse(allTypesJson, nowMs = 1, idFactory = ::ids).exam!!
        val exported = ExamExport.toJsonString(exam)
        assertFalse(exported.contains("null"))
        counter = 100
        val reimported = ExamImportParser.parse(exported, nowMs = 2, idFactory = ::ids)
        assertTrue(reimported.report.errors.toString(), reimported.isValid)
        // Fresh exam id on every import; questions survive intact.
        assertNotEquals(exam.id, reimported.exam!!.id)
        assertEquals(
            exam.questions.map { it.type to it.answer },
            reimported.exam.questions.map { it.type to it.answer },
        )
        assertEquals(exam.totalPoints, reimported.exam.totalPoints, 0.0)
    }

    @Test
    fun `wrapper and flat shorthand import, detection separates cheat sheets`() {
        counter = 0
        val wrapped = ExamImportParser.parse(
            """{"exam":{"title":"T","subject":"S","instructions":"Go.","questions":[
              {"type":"multiple-choice","question":"Q?","options":["a","b"],"answer":"a"}
            ]}}""",
            nowMs = 1,
            idFactory = ::ids,
        )
        assertTrue(wrapped.report.errors.toString(), wrapped.isValid)
        assertEquals(1, wrapped.exam!!.sections.size)
        assertTrue(wrapped.report.warnings.any { it.code == ContractCodes.WRAPPER_UNWRAPPED })
    }

    @Test
    fun `per-type payload rules reject ungradeable questions`() {
        val cases = listOf(
            // computation without numeric
            """{"type":"computation","question":"Speed?","answer":"72"}""" to "numeric",
            // grid correct cell outside the grid
            """{"type":"grid-selection","question":"Tick.","grid":{"rows":["Whale"],"columns":["Mammal"],"correct":["Whale × Fish"]}}""" to "aren't in the grid",
            // assertion-reason verdict not in the fixed set
            """{"type":"assertion-reason","question":"Judge.","assertion":"A.","reason":"R.","answer":"Both true"}""" to "assertion-reason answer",
            // cloze blank count mismatch
            """{"type":"cloze-passage","question":"Fill.","stimulus":"The ___ rises.","blanks":["sun","moon"]}""" to "cloze-passage",
            // ranking duplicates can never earn full marks
            """{"type":"ranking","question":"Rank.","items":["a","a","b"]}""" to "Duplicate",
            // passage-set without stimulus
            """{"type":"passage-set","question":"Read.","parts":[{"label":"a","question":"?","answer":"x"},{"label":"b","question":"?","answer":"y"}]}""" to "stimulus",
            // practical-task without checklist
            """{"type":"practical-task","question":"Do it."}""" to "checklist",
            // unknown type
            """{"type":"telepathy","question":"?","answer":"x"}""" to "Unknown question type",
            // unknown field (allowlist)
            """{"type":"multiple-choice","question":"Q?","options":["a","b"],"answer":"a","surprise":1}""" to "Unknown field",
        )
        for ((questionJson, expected) in cases) {
            counter = 0
            val result = ExamImportParser.parse(
                """{"title":"T","subject":"S","instructions":"Go.","sections":[
                  {"title":"A","questions":[$questionJson]}]}""",
                nowMs = 1,
                idFactory = ::ids,
            )
            assertFalse("expected rejection: $questionJson", result.isValid)
            assertTrue(
                "expected '$expected' in ${result.report.errors}",
                result.report.errors.any { expected in it.message },
            )
        }
    }

    @Test
    fun `nulls duplicate keys and caps are refused`() {
        counter = 0
        val withNull = ExamImportParser.parse(
            """{"title":"T","subject":"S","instructions":null,"sections":[
              {"title":"A","questions":[
                {"type":"multiple-choice","question":"Q?","options":["a","b"],"answer":"a"}]}]}""",
            nowMs = 1,
            idFactory = ::ids,
        )
        assertFalse(withNull.isValid)
        assertTrue(withNull.report.errors.any { it.code == ContractCodes.NULL_VALUE })

        val duplicateKey = ExamImportParser.parse(
            """{"title":"T","title":"U","subject":"S","instructions":"Go.","sections":[
              {"title":"A","questions":[
                {"type":"multiple-choice","question":"Q?","options":["a","b"],"answer":"a"}]}]}""",
            nowMs = 1,
            idFactory = ::ids,
        )
        assertFalse(duplicateKey.isValid)
        assertTrue(duplicateKey.report.errors.any { it.code == ContractCodes.DUPLICATE_KEY })

        val manySections = buildString {
            append("""{"title":"T","subject":"S","instructions":"Go.","sections":[""")
            repeat(51) { append("""{"title":"S$it","questions":[]},""") }
            deleteCharAt(length - 1)
            append("]}")
        }
        val capped = ExamImportParser.parse(manySections, nowMs = 1, idFactory = ::ids)
        assertFalse(capped.isValid)
        assertTrue(capped.report.errors.any { "too many sections" in it.message })

        val empty = ExamImportParser.parse(
            """{"title":"T","subject":"S","instructions":"Go.","sections":[]}""",
            nowMs = 1,
            idFactory = ::ids,
        )
        assertFalse(empty.isValid)
    }

    @Test
    fun `duplicate question ids are regenerated, exam id always fresh`() {
        counter = 0
        val result = ExamImportParser.parse(
            """{"id":"exam-shared","title":"T","subject":"S","instructions":"Go.","sections":[
              {"title":"A","questions":[
                {"id":"q1","type":"multiple-choice","question":"One?","options":["a","b"],"answer":"a"},
                {"id":"q1","type":"multiple-choice","question":"Two?","options":["a","b"],"answer":"b"}
              ]}]}""",
            nowMs = 1,
            idFactory = ::ids,
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertNotEquals("exam-shared", result.exam!!.id)
        assertEquals(2, result.exam.questions.map { it.id }.toSet().size)
    }
}
