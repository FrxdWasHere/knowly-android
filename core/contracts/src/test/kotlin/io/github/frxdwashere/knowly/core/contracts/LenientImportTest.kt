package io.github.frxdwashere.knowly.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * whyCorrect compatibility ruling: lenient import accepts existing
 * content with missing/null/blank/forbidden whyCorrect (warning +
 * repair, never fabricated), while strict generator validation keeps
 * rejecting it. Everything else strict stays strict in both regimes.
 */
class LenientImportTest {

    private val mcMissingWhyCorrect = """
        {"title":"D","questions":[
          {"id":"q1","type":"multiple-choice","question":"Kabisera?",
           "answer":"Maynila","options":["Maynila","Cebu"]}]}
    """.trimIndent()

    @Test fun strictRejectsMissingWhyCorrectLenientAcceptsWithWarning() {
        val strict = StrictImportParser.parse(mcMissingWhyCorrect)
        assertFalse(strict.isValid)
        assertTrue(
            strict.report.errors.any {
                it.code == ContractCodes.WHYCORRECT_MISSING
            },
        )

        val lenient = LenientImportParser.parse(mcMissingWhyCorrect)
        assertTrue(lenient.report.errors.toString(), lenient.isValid)
        assertEquals(1, lenient.deck!!.questions.size)
        assertTrue(
            lenient.report.warnings.any {
                it.code == ContractCodes.WHYCORRECT_MISSING
            },
        )
    }

    @Test fun lenientRepairsNullWhyCorrectByDeletingKey() {
        val json = """
            {"title":"D","questions":[
              {"id":"q1","type":"multiple-choice","question":"Kabisera?",
               "answer":"Maynila","options":["Maynila","Cebu"],
               "tutor":{"whyCorrect":null,
                        "whyWrong":[{"option":"Cebu","why":"Hindi kabisera."}]}}]}
        """.trimIndent()
        assertFalse(StrictImportParser.parse(json).isValid)
        val lenient = LenientImportParser.parse(json)
        assertTrue(lenient.report.errors.toString(), lenient.isValid)
        assertTrue(
            lenient.report.warnings.any {
                it.code == ContractCodes.WHYCORRECT_REPAIRED
            },
        )
    }

    @Test fun lenientRepairsForbiddenAndBlankWhyCorrect() {
        val forbidden = """
            {"title":"D","questions":[
              {"type":"fill-blank","question":"Ang ___ ay tubig.",
               "answer":"H2O","tutor":{"whyCorrect":"Dahil dito."}}]}
        """.trimIndent()
        assertFalse(StrictImportParser.parse(forbidden).isValid)
        val lenientForbidden = LenientImportParser.parse(forbidden)
        assertTrue(
            lenientForbidden.report.errors.toString(),
            lenientForbidden.isValid,
        )
        assertTrue(
            lenientForbidden.report.warnings.any {
                it.code == ContractCodes.WHYCORRECT_REPAIRED
            },
        )

        val blank = """
            {"title":"D","questions":[
              {"id":"q1","type":"true-false","question":"Bituin ang Araw.",
               "answer":"true","tutor":{"whyCorrect":"  "}}]}
        """.trimIndent()
        val lenientBlank = LenientImportParser.parse(blank)
        assertTrue(lenientBlank.report.errors.toString(), lenientBlank.isValid)
    }

    @Test fun lenientStillRejectsOtherDefects() {
        // Unknown field.
        val unknown = """{"title":"D","answerIndex":0,"questions":[]}"""
        assertFalse(LenientImportParser.parse(unknown).isValid)
        // Non-whyCorrect null.
        val otherNull = """
            {"title":"D","questions":[
              {"type":"flashcard","question":"Q?","answer":"A","concept":null}]}
        """.trimIndent()
        assertFalse(LenientImportParser.parse(otherNull).isValid)
        // Dangling checkpoint.
        val dangling = """
            {"title":"M","difficulty":2,
             "blocks":[{"type":"checkpoint","questionId":"q-missing"}],
             "questions":[]}
        """.trimIndent()
        assertFalse(LenientImportParser.parse(dangling).isValid)
        // Non-verbatim highlight (list asserted before iterating).
        val highlight = """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"Ang bilayer ay manipis.",
               "highlightedText":["Bilayer"]}],
             "questions":[]}
        """.trimIndent()
        assertFalse(LenientImportParser.parse(highlight).isValid)
        val highlightString = """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"Ang bilayer ay manipis.",
               "highlightedText":"bilayer"}],
             "questions":[]}
        """.trimIndent()
        assertFalse(LenientImportParser.parse(highlightString).isValid)
    }

    @Test fun storedShapeFieldsParseStrictAndLenient() {
        val module = """
            {"id":"mod-1","title":"M","difficulty":3,"favorite":true,
             "labelIds":["lbl-1"],"archived":false,
             "createdAt":1700000000000,"updatedAt":1700000001000,
             "notes":"tala","notebookId":"nb-1",
             "blocks":[{"type":"markdown","markdown":"Teksto."}],
             "questions":[]}
        """.trimIndent()
        for (result in listOf(
            StrictImportParser.parse(module),
            LenientImportParser.parse(module),
        )) {
            assertTrue(result.report.errors.toString(), result.isValid)
            val dto = result.module!!
            assertEquals("mod-1", dto.id)
            assertTrue(dto.favorite)
            assertEquals(listOf("lbl-1"), dto.labelIds)
            assertEquals(1700000000000L, dto.createdAt)
            assertEquals("nb-1", dto.notebookId)
        }

        val sheet = """
            {"id":"sheet-1","title":"Sheet","subject":"Science",
             "createdAt":1700000000000,"updatedAt":1700000002000,
             "sections":[{"id":"sec-1","title":"S1","points":[
               {"id":"pt-1","text":"Unang punto."},
               "Pangalawang punto."]}]}
        """.trimIndent()
        val parsedSheet = StrictImportParser.parse(sheet)
        assertTrue(parsedSheet.report.errors.toString(), parsedSheet.isValid)
        val dto = parsedSheet.cheatSheet!!
        assertEquals("sheet-1", dto.id)
        assertEquals("pt-1", dto.sections[0].points[0].id)
        assertEquals("Pangalawang punto.", dto.sections[0].points[1].text)
    }

    @Test fun duplicateCheatPointIdsRejected() {
        val sheet = """
            {"title":"Sheet","sections":[
              {"title":"S1","points":[{"id":"pt-1","text":"A."}]},
              {"title":"S2","points":[{"id":"pt-1","text":"B."}]}]}
        """.trimIndent()
        assertFalse(StrictImportParser.parse(sheet).isValid)
        assertFalse(LenientImportParser.parse(sheet).isValid)
    }
}
