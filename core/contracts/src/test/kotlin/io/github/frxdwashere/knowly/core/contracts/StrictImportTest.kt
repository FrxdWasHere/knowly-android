package io.github.frxdwashere.knowly.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Authored strict-import cases: Fred's validator lessons as tests. */
class StrictImportTest {

    private fun codes(result: StrictImportResult): Set<String> =
        result.report.errors.map { it.code }.toSet()

    private fun paths(result: StrictImportResult, code: String): List<String> =
        result.report.errors.filter { it.code == code }.map { it.path }

    private val validDeck = """
        {"title":"Agham","subject":"Science","questions":[
          {"id":"q1","type":"multiple-choice","question":"Simbolo ng tubig?",
           "answer":"H2O","options":["CO2","H2O","O2","NaCl"],"difficulty":"easy",
           "tutor":{"whyCorrect":"Dalawang hydrogen, isang oxygen.",
                    "whyWrong":[{"option":"CO2","why":"Carbon dioxide iyon."},
                                {"option":"O2","why":"Oxygen gas iyon."},
                                {"option":"NaCl","why":"Asin iyon."}]}},
          {"id":"q2","type":"word-bank","question":"Ang ___ ay kabisera ng ___.",
           "blanks":["Maynila","Pilipinas"],
           "wordBank":["Maynila","Pilipinas","Cebu","Davao"]}
        ]}
    """.trimIndent()

    @Test fun validDeckImportsWithCanonicalAnswers() {
        val result = StrictImportParser.parse(validDeck)
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.DECK, result.kind)
        val deck = result.deck!!
        assertEquals(2, deck.questions.size)
        assertEquals("Maynila | Pilipinas", deck.questions[1].answer)
    }

    @Test fun bareArrayIsQuestionPack() {
        val result = StrictImportParser.parse(
            """[{"type":"flashcard","question":"Kabisera?","answer":"Maynila"}]""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.QUESTION_PACK, result.kind)
        assertEquals("Imported Deck", result.deck!!.title)
    }

    @Test fun highlightStringFormIsNotListError() {
        // The shipped bug: highlightedText as a string must fail loudly,
        // never be iterated character by character.
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":3,"blocks":[
              {"type":"markdown","markdown":"Ang **phospholipid bilayer** ay manipis.",
               "highlightedText":"phospholipid bilayer"}],
             "questions":[]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
        assertEquals(
            listOf("$.blocks[0].highlightedText"),
            paths(result, ContractCodes.HIGHLIGHT_NOT_LIST),
        )
    }

    @Test fun highlightMustBeExactSubstringOfOwnBlock() {
        val paraphrase = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"Ang phospholipid bilayer ay manipis.",
               "highlightedText":["Phospholipid Bilayer"]}],
             "questions":[]}
            """.trimIndent(),
        )
        assertFalse(paraphrase.isValid)
        assertTrue(ContractCodes.HIGHLIGHT_NOT_SUBSTRING in codes(paraphrase))

        val exact = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"Ang **phospholipid bilayer** ay manipis.",
               "highlightedText":["phospholipid bilayer"]}],
             "questions":[]}
            """.trimIndent(),
        )
        assertTrue(exact.report.errors.toString(), exact.isValid)
        assertEquals(
            listOf("phospholipid bilayer"),
            exact.module!!.blocks.single().highlightedText,
        )
    }

    @Test fun highlightMarkupDuplicateAndNoBody() {
        val markup = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"Ang **bilayer** dito.",
               "highlightedText":["**bilayer**","**bilayer**"]}],
             "questions":[]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.HIGHLIGHT_HAS_MARKUP in codes(markup))
        assertTrue(ContractCodes.HIGHLIGHT_DUPLICATE in codes(markup))

        val noBody = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"divider","highlightedText":["x"]}],
             "questions":[]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.HIGHLIGHT_NO_BODY in codes(noBody))
    }

    @Test fun recursiveNullHuntFindsEveryNullWithPath() {
        val result = StrictImportParser.parse(
            """
            {"title":"Deck","questions":[
              {"type":"fill-blank","question":"Ang ___ ay tubig.","answer":"H2O",
               "tutor":{"whyCorrect":null},"concept":null,"futureField":{"deep":null}}]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
        val nullPaths = paths(result, ContractCodes.NULL_VALUE)
        assertTrue(nullPaths.contains("$.questions[0].tutor.whyCorrect"))
        assertTrue(nullPaths.contains("$.questions[0].concept"))
        assertTrue(nullPaths.contains("$.questions[0].futureField.deep"))
        // Unknown field carrying the null is also named.
        assertTrue(ContractCodes.UNKNOWN_FIELD in codes(result))
        assertNull(result.deck)
    }

    @Test fun whyCorrectForbiddenOffMcMsTf() {
        for (type in listOf("fill-blank", "matching", "word-bank", "ordering")) {
            val extra = when (type) {
                "fill-blank" -> """"question":"Ang ___ dito.","answer":"x""""
                "matching" -> """"question":"Itugma.","pairs":[{"left":"a","right":"1"},{"left":"b","right":"2"}]"""
                "word-bank" -> """"question":"Ang ___ dito.","blanks":["x"],"wordBank":["x","y","z"]"""
                else -> """"question":"Ayusin.","items":["una","ikalawa"]"""
            }
            val result = StrictImportParser.parse(
                """{"title":"D","questions":[{"type":"$type",$extra,
                   "tutor":{"whyCorrect":"Dahil dito."}}]}""",
            )
            assertFalse(type, result.isValid)
            assertEquals(
                type,
                listOf("$.questions[0].tutor.whyCorrect"),
                paths(result, ContractCodes.WHYCORRECT_FORBIDDEN),
            )
        }
    }

    @Test fun danglingCheckpointUnresolved() {
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,
             "blocks":[{"type":"checkpoint","questionId":"q-missing"}],
             "questions":[{"id":"q1","type":"flashcard","question":"Q?","answer":"A"}]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
        assertEquals(
            listOf("$.blocks[0].questionId"),
            paths(result, ContractCodes.CHECKPOINT_UNRESOLVED),
        )
    }

    @Test fun checkpointResolvesExactlyOnceAndDuplicateIdsError() {
        val ok = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,
             "blocks":[{"type":"checkpoint","questionId":"q1"}],
             "questions":[{"id":"q1","type":"flashcard","question":"Q?","answer":"A"}]}
            """.trimIndent(),
        )
        assertTrue(ok.report.errors.toString(), ok.isValid)

        val dup = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,
             "blocks":[{"type":"checkpoint","questionId":"q1"}],
             "questions":[
               {"id":"q1","type":"flashcard","question":"Q1?","answer":"A"},
               {"id":"q1","type":"flashcard","question":"Q2?","answer":"B"}]}
            """.trimIndent(),
        )
        assertFalse(dup.isValid)
        assertTrue(ContractCodes.QUESTION_ID_DUPLICATE in codes(dup))
        assertTrue(ContractCodes.CHECKPOINT_AMBIGUOUS in codes(dup))
    }

    @Test fun wordBankPlaceholderCountMustEqualBlanks() {
        val result = StrictImportParser.parse(
            """
            {"title":"D","questions":[
              {"type":"word-bank","question":"Ang ___ at ___ dito.",
               "blanks":["isa"],"wordBank":["isa","dalawa","tatlo"]}]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
        assertTrue(ContractCodes.PLACEHOLDER_COUNT_MISMATCH in codes(result))
    }

    @Test fun wordBankBlankMustBeInPool() {
        val result = StrictImportParser.parse(
            """
            {"title":"D","questions":[
              {"type":"word-bank","question":"Ang ___ dito.",
               "blanks":["Maynila"],"wordBank":["Cebu","Davao","Iloilo"]}]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.WORDBANK_BLANK_NOT_IN_POOL in codes(result))
    }

    @Test fun unknownAndCrossTypeFieldsError() {
        val result = StrictImportParser.parse(
            """
            {"title":"D","answerIndex":0,"questions":[
              {"type":"flashcard","question":"Q?","answer":"A",
               "options":["A","B"],"blanks":["A"]}]}
            """.trimIndent(),
        )
        assertFalse(result.isValid)
        assertTrue(paths(result, ContractCodes.UNKNOWN_FIELD).contains("$.answerIndex"))
        assertTrue(paths(result, ContractCodes.CROSS_TYPE_FIELD).contains("$.questions[0].options"))
        assertTrue(paths(result, ContractCodes.CROSS_TYPE_FIELD).contains("$.questions[0].blanks"))
    }

    @Test fun duplicateQuestionTextAndAnswerConflict() {
        val dupText = StrictImportParser.parse(
            """
            {"title":"D","questions":[
              {"type":"flashcard","question":"Pareho?","answer":"A"},
              {"type":"flashcard","question":" pareho? ","answer":"B"}]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.DUPLICATE_QUESTION_TEXT in codes(dupText))

        val conflict = StrictImportParser.parse(
            """
            {"title":"D","questions":[
              {"type":"ordering","question":"Ayusin.","items":["una","ikalawa"],
               "answer":"ikalawa | una"}]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.ANSWER_CONFLICT in codes(conflict))
    }

    @Test fun mcAnswerMustMatchOptionAndMsCanonicalDerived() {
        val badMc = StrictImportParser.parse(
            """
            {"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"Wala",
               "options":["A","B"]}]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.ANSWER_NOT_IN_OPTIONS in codes(badMc))

        val ms = StrictImportParser.parse(
            """
            {"title":"D","questions":[
              {"type":"multiple-select","question":"Alin?",
               "options":["Pula","Berde","Asul","Dilaw"],
               "correctOptions":["Pula","Asul","Dilaw"],
               "tutor":{"whyCorrect":"Tatlo ang tama.",
                        "whyWrong":[{"option":"Berde","why":"Hindi kasama."}]}}]}
            """.trimIndent(),
        )
        assertTrue(ms.report.errors.toString(), ms.isValid)
        assertEquals("""["Pula","Asul","Dilaw"]""", ms.deck!!.questions.single().answer)
    }

    @Test fun courseWithLessonCheckpointAndStructuredBlock() {
        val result = StrictImportParser.parse(
            """
            {"title":"Course","modules":[
              {"title":"Module 1","lessons":[
                {"title":"Lesson 1",
                 "blocks":[
                   {"type":"markdown","markdown":"Tubig ay H2O.",
                    "highlightedText":["H2O"]},
                   {"type":"timeline","content":{"events":[
                     {"date":"1900","label":"Simula"},
                     {"date":"2000","label":"Wakas"}]}},
                   {"type":"checkpoint","questionId":"q1"}],
                 "questions":[
                   {"id":"q1","type":"true-false","question":"Bituin ang Araw.",
                    "answer":"true",
                    "tutor":{"whyCorrect":"Oo, bituin ito.",
                             "whyWrong":[{"option":"false","why":"Hindi planeta ang Araw."}]}}]}]}]}
            """.trimIndent(),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.COURSE, result.kind)
        assertNotNull(result.course)
        assertEquals(3, result.course!!.modules.single().lessons.single().blocks.size)
    }

    @Test fun crossTypeContentFieldErrors() {
        val result = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[
              {"type":"timeline","content":{"latex":"x^2","events":[
                {"date":"1","label":"a"},{"date":"2","label":"b"}]}}],
             "questions":[]}
            """.trimIndent(),
        )
        assertTrue(paths(result, ContractCodes.CROSS_TYPE_FIELD).contains("$.blocks[0].content.latex"))
    }

    @Test fun cheatSheetCapsAreErrorsNotTrims() {
        val sections = (1..21).joinToString(",") { """{"title":"S$it","points":["p"]}""" }
        val result = StrictImportParser.parse(
            """{"title":"Sheet","sections":[$sections]}""",
        )
        assertFalse(result.isValid)
        assertTrue(ContractCodes.MAX_ITEMS in codes(result))
    }

    @Test fun wrapperUnwrapIsListedWarning() {
        val result = StrictImportParser.parse(
            """{"module":{"title":"M","difficulty":2,"blocks":[],"questions":[]}}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(ImportKind.MODULE, result.kind)
        assertTrue(result.report.warnings.any { it.code == "WRAPPER_UNWRAPPED" })
    }

    @Test fun garbageInputsNeverThrow() {
        for (input in listOf("", "null", "42", "\"deck\"", "{bad", "[[[[[[[[[[")) {
            val result = StrictImportParser.parse(input)
            assertFalse("input=$input", result.isValid)
            assertTrue(result.report.errors.isNotEmpty())
        }
    }

    @Test fun unknownQuestionAndBlockTypesError() {
        val badQuestion = StrictImportParser.parse(
            """{"title":"D","questions":[{"type":"hologram","question":"Q?","answer":"A"}]}""",
        )
        assertTrue(ContractCodes.ENUM_VALUE in codes(badQuestion))

        val badBlock = StrictImportParser.parse(
            """
            {"title":"M","difficulty":2,"blocks":[{"type":"hologram"}],
             "questions":[]}
            """.trimIndent(),
        )
        assertTrue(ContractCodes.ENUM_VALUE in codes(badBlock))
    }
}
