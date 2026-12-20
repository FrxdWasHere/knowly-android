package io.github.frxdwashere.knowly.core.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4 Slice B regressions: H4 caps as resource bounds, H5 strict
 * learningPath/block-content internals, H7 tutor/word-bank errors,
 * M9 TF options, M12 strict typing + duplicate keys. Hostile-shape
 * tests assert bounded structure (error counts, caps, truncation
 * markers), never wall-clock timing.
 */
class StrictImportHardeningTest {

    private fun codes(result: StrictImportResult): Set<String> =
        result.report.errors.map { it.code }.toSet()

    private fun paths(result: StrictImportResult, code: String): List<String> =
        result.report.errors.filter { it.code == code }.map { it.path }

    private val mcTutor = """
        "tutor":{"whyCorrect":"Tama ito.",
                 "whyWrong":[{"option":"B","why":"Hindi B."}]}
    """.trimIndent()

    // ------------------------------------------------------------ H7

    @Test fun tutorLessMcMsTfAreErrorsNotWarnings() {
        val mc = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"A","options":["A","B"]}]}""",
        )
        assertFalse(mc.isValid)
        assertTrue(ContractCodes.WHYCORRECT_MISSING in codes(mc))
        assertTrue(ContractCodes.WHYWRONG_INCOMPLETE in codes(mc))
        assertTrue(mc.report.warnings.none { it.code == ContractCodes.WHYCORRECT_MISSING })

        val ms = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-select","question":"Q?",
               "options":["A","B","C"],"correctOptions":["A","B"]}]}""",
        )
        assertFalse(ms.isValid)
        assertTrue(ContractCodes.WHYCORRECT_MISSING in codes(ms))

        val tf = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"true-false","question":"Q?","answer":"true",
               "tutor":{"whyCorrect":"Oo."}}]}""",
        )
        assertFalse(tf.isValid)
        assertTrue(ContractCodes.WHYWRONG_INCOMPLETE in codes(tf))
    }

    @Test fun whyWrongStaleDuplicateAndCorrectOptionAreErrors() {
        val stale = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"A","options":["A","B"],
               "tutor":{"whyCorrect":"Tama.",
                        "whyWrong":[{"option":"B","why":"Hindi."},
                                    {"option":"Z","why":"Wala ito."}]}}]}""",
        )
        assertEquals(
            listOf("$.questions[0].tutor.whyWrong[1].option"),
            paths(stale, ContractCodes.WHYWRONG_STALE),
        )

        val duplicate = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"A","options":["A","B"],
               "tutor":{"whyCorrect":"Tama.",
                        "whyWrong":[{"option":"B","why":"Hindi."},
                                    {"option":"B","why":"Hindi ulit."}]}}]}""",
        )
        assertTrue(ContractCodes.WHYWRONG_DUPLICATE in codes(duplicate))

        val correctOption = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"A","options":["A","B"],
               "tutor":{"whyCorrect":"Tama.",
                        "whyWrong":[{"option":"A","why":"Ito ang tama."},
                                    {"option":"B","why":"Hindi."}]}}]}""",
        )
        assertTrue(ContractCodes.WHYWRONG_CORRECT_OPTION in codes(correctOption))
        assertFalse(correctOption.isValid)
    }

    @Test fun wordBankFewerThanTwoDistractorsIsError() {
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"word-bank","question":"Ang ___ dito.",
               "blanks":["x"],"wordBank":["x","y"]}]}""",
        )
        assertFalse(result.isValid)
        assertTrue(ContractCodes.WORDBANK_FEW_DISTRACTORS in codes(result))
    }

    // ------------------------------------------------------------ M9

    @Test fun trueFalseOptionsMustBeGradeableSides() {
        val bad = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"true-false","question":"Q?","answer":"true",
               "options":["yes","no"],
               "tutor":{"whyCorrect":"Oo.",
                        "whyWrong":[{"option":"false","why":"Hindi."}]}}]}""",
        )
        assertFalse(bad.isValid)
        assertTrue(paths(bad, ContractCodes.ENUM_VALUE).contains("$.questions[0].options"))

        val flipped = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"true-false","question":"Q?","answer":"false",
               "options":["false","true"],
               "tutor":{"whyCorrect":"Hindi.",
                        "whyWrong":[{"option":"true","why":"Mali."}]}}]}""",
        )
        assertTrue(flipped.report.errors.toString(), flipped.isValid)
        // Canonical presentation order is fixed True-then-False.
        assertEquals(listOf("true", "false"), flipped.deck!!.questions.single().options)
    }

    // ------------------------------------------------------------ M12

    @Test fun strictTypingRejectsStringNumbersAndBooleans() {
        val difficulty = StrictImportParser.parse(
            """{"title":"M","difficulty":"2","blocks":[],"questions":[]}""",
        )
        assertFalse(difficulty.isValid)
        assertTrue(paths(difficulty, ContractCodes.ENUM_VALUE).contains("$.difficulty"))

        val bool = StrictImportParser.parse(
            """{"title":"D","isSTEM":"true","questions":[
              {"type":"flashcard","question":"Q?","answer":"A"}]}""",
        )
        assertFalse(bool.isValid)
        assertTrue(paths(bool, ContractCodes.TYPE_MISMATCH).contains("$.isSTEM"))

        val chartValue = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"chart","content":{"chartType":"bar",
               "labels":["a","b"],"values":["3",4]}}],"questions":[]}""",
        )
        assertFalse(chartValue.isValid)
        assertTrue(paths(chartValue, ContractCodes.TYPE_MISMATCH).contains("$.blocks[0].content.values[0]"))
    }

    @Test fun duplicateJsonKeysAreErrorsAndCannotHideNulls() {
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"fill-blank","question":"Ang ___ dito.","answer":"x",
               "tutor":{"whyCorrect":null,"whyCorrect":"tinago"}}]}""",
        )
        assertFalse(result.isValid)
        assertTrue(ContractCodes.DUPLICATE_KEY in codes(result))
        // The hidden null is still named by the recursive hunt... via the
        // duplicate-key error, since the parser collapsed it last-wins.
        assertTrue(
            paths(result, ContractCodes.DUPLICATE_KEY)
                .contains("$.questions[0].tutor.whyCorrect"),
        )

        val escaped = StrictImportParser.parse(
            """{"title":"D","tit\u006ce":"E","questions":[
              {"type":"flashcard","question":"Q?","answer":"A"}]}""",
        )
        assertTrue(ContractCodes.DUPLICATE_KEY in codes(escaped))
    }

    // ------------------------------------------------------------ H5 content

    @Test fun comparisonTableRowsAndCellsAreStrict() {
        val nonObjectRow = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"comparison-table","content":{
               "columns":["A","B"],"rows":["not-a-row"]}}],"questions":[]}""",
        )
        assertFalse(nonObjectRow.isValid)
        assertTrue(
            paths(nonObjectRow, ContractCodes.TYPE_MISMATCH)
                .contains("$.blocks[0].content.rows[0]"),
        )

        val badCells = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"comparison-table","content":{
               "columns":["A","B"],
               "rows":[{"label":"r","cells":["ok",42]}]}}],"questions":[]}""",
        )
        assertTrue(
            paths(badCells, ContractCodes.TYPE_MISMATCH)
                .contains("$.blocks[0].content.rows[0].cells[1]"),
        )

        val missingCells = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"comparison-table","content":{
               "columns":["A","B"],"rows":[{"label":"r"}]}}],"questions":[]}""",
        )
        assertTrue(
            paths(missingCells, ContractCodes.REQUIRED_FIELD)
                .contains("$.blocks[0].content.rows[0].cells"),
        )
    }

    @Test fun nestedContentInternalsAreStrict() {
        // Optional nested fields with wrong types used to pass unchecked.
        val timeline = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"timeline","content":{"events":[
                {"date":"1900","label":"a","detail":42},
                {"date":"2000","label":"b","surprise":true}]}}],"questions":[]}""",
        )
        assertFalse(timeline.isValid)
        assertTrue(
            paths(timeline, ContractCodes.TYPE_MISMATCH)
                .contains("$.blocks[0].content.events[0].detail"),
        )
        assertTrue(
            paths(timeline, ContractCodes.UNKNOWN_FIELD)
                .contains("$.blocks[0].content.events[1].surprise"),
        )

        val flowchart = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"flowchart","content":{"steps":[
                {"label":"S","kind":"decision","branch":{"yes":"go"}}]}}],
             "questions":[]}""",
        )
        assertTrue(
            paths(flowchart, ContractCodes.TYPE_MISMATCH)
                .contains("$.blocks[0].content.steps[0].branch"),
        )

        val mindMap = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"mind-map","content":{"center":"C","branches":[
                {"label":"b","children":"not-a-list"}]}}],"questions":[]}""",
        )
        assertTrue(
            paths(mindMap, ContractCodes.TYPE_MISMATCH)
                .contains("$.blocks[0].content.branches[0].children"),
        )

        val worked = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"worked-problem","content":{
               "problem":"1+1","hint":7,"steps":[{"body":"2"}]}}],"questions":[]}""",
        )
        assertTrue(
            paths(worked, ContractCodes.TYPE_MISMATCH)
                .contains("$.blocks[0].content.hint"),
        )
    }

    @Test fun readingPassageLineRangesAreChecked() {
        val result = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"reading-passage","content":{
               "passage":"line one\nline two","lineOffset":-1,
               "questions":[{"question":"Q?","options":["a","b"],"answer":"a",
                             "lineStart":2,"lineEnd":9}]}}],"questions":[]}""",
        )
        assertFalse(result.isValid)
        assertTrue(paths(result, ContractCodes.ENUM_VALUE).contains("$.blocks[0].content.lineOffset"))
        assertTrue(
            paths(result, ContractCodes.ENUM_VALUE)
                .contains("$.blocks[0].content.questions[0].lineEnd"),
        )
    }

    // ------------------------------------------------------------ H5 learningPath

    private fun deckWithPath(pathJson: String): String = """
        {"title":"D","questions":[
          {"id":"q1","type":"multiple-choice","question":"Q1?","answer":"A",
           "options":["A","B"],$mcTutor},
          {"id":"q2","type":"flashcard","question":"Q2?","answer":"A"}],
         "learningPath":$pathJson}
    """.trimIndent()

    @Test fun authoredLearningPathImports() {
        val result = StrictImportParser.parse(
            deckWithPath(
                """{"title":"Path","description":"Journey.","estimatedMinutes":20,
                    "conceptsCovered":["c1"],
                    "stages":[{"title":"S1","purpose":"concept-exposure",
                               "objectives":["o"],"concepts":["c1"],
                               "prerequisiteConcepts":[],"difficultyTarget":"easy",
                               "estimatedMinutes":10,
                               "activities":[{"type":"concept-introduction",
                                              "title":"Meet","questions":[1,2]}]}]}""",
            ),
        )
        assertTrue(result.report.errors.toString(), result.isValid)
    }

    @Test fun learningPathShapeAndReferencesAreStrict() {
        val dangling = StrictImportParser.parse(
            deckWithPath(
                """{"title":"Path","stages":[{"title":"S1","purpose":"mastery",
                    "activities":[{"type":"quiz","title":"Check","questions":[1,99]}]}]}""",
            ),
        )
        assertFalse(dangling.isValid)
        assertTrue(ContractCodes.LEARNING_PATH_UNRESOLVED in codes(dangling))

        val unknownField = StrictImportParser.parse(
            deckWithPath(
                """{"title":"Path","surprise":1,"stages":[{"title":"S1","purpose":"mastery",
                    "activities":[{"type":"quiz","title":"Check","questions":[1]}]}]}""",
            ),
        )
        assertTrue(paths(unknownField, ContractCodes.UNKNOWN_FIELD).contains("$.learningPath.surprise"))

        val badEnums = StrictImportParser.parse(
            deckWithPath(
                """{"title":"Path","stages":[{"title":"S1","purpose":" vibes ",
                    "activities":[{"type":"dance","title":"Check","questions":[1]}]}]}""",
            ),
        )
        assertFalse(badEnums.isValid)
        assertTrue(paths(badEnums, ContractCodes.ENUM_VALUE).contains("$.learningPath.stages[0].purpose"))
        assertTrue(
            paths(badEnums, ContractCodes.ENUM_VALUE)
                .contains("$.learningPath.stages[0].activities[0].type"),
        )

        val notObject = StrictImportParser.parse(deckWithPath("""[1,2,3]"""))
        assertTrue(paths(notObject, ContractCodes.TYPE_MISMATCH).contains("$.learningPath"))

        val duplicateRef = StrictImportParser.parse(
            deckWithPath(
                """{"title":"Path","stages":[{"title":"S1","purpose":"mastery",
                    "activities":[{"type":"quiz","title":"Check","questions":[1,"q1"]}]}]}""",
            ),
        )
        assertTrue(ContractCodes.DUPLICATE_ID in codes(duplicateRef))
    }

    @Test fun storedLearningPathShapeIsStrictToo() {
        val ok = StrictImportParser.parse(
            deckWithPath(
                """{"id":"path-1","deckId":"deck-1","title":"Path","source":"manual",
                    "createdAt":1797638400000,"updatedAt":1797638400000,
                    "totalMasteryPct":0,"conceptsCovered":[],"estimatedMinutes":30,
                    "reinforcementQuestionIds":[],
                    "stages":[{"id":"stage-1","index":0,"title":"S1",
                               "purpose":"concept-exposure","objectives":[],
                               "concepts":[],"difficultyTarget":"easy",
                               "progress":{"status":"not-started",
                                           "totalQuestionsAnswered":0,
                                           "correctAnswers":0,
                                           "questionsRequiringReinforcement":[]},
                               "activities":[{"id":"act-1",
                                              "type":"concept-introduction",
                                              "title":"Meet","estimatedMinutes":5,
                                              "masteryPct":0,"completed":false,
                                              "questions":[{"questionId":"q1",
                                                            "mastered":false,
                                                            "attempts":0,
                                                            "correctAttempts":0}]}],
                               "masteryPct":0,"estimatedMinutes":10}]}""",
            ),
        )
        assertTrue(ok.report.errors.toString(), ok.isValid)

        val badProgress = StrictImportParser.parse(
            deckWithPath(
                """{"title":"Path","stages":[{"title":"S1","purpose":"mastery",
                    "progress":{"status":"done","totalQuestionsAnswered":1,
                                "correctAnswers":5,
                                "questionsRequiringReinforcement":["ghost"]},
                    "activities":[{"type":"quiz","title":"Check","questions":[1]}]}]}""",
            ),
        )
        assertFalse(badProgress.isValid)
        assertTrue(ContractCodes.LEARNING_PATH_UNRESOLVED in codes(badProgress))
        assertTrue(
            paths(badProgress, ContractCodes.ENUM_VALUE)
                .contains("$.learningPath.stages[0].progress.correctAnswers"),
        )
    }

    // ------------------------------------------------------------ H4 bounds

    @Test fun oversizedCollectionsStopAtCapWithBoundedErrors() {
        // 30k options: cap error once, validation work bounded by the cap,
        // report bounded — structure assertions, no timing.
        val options = (1..30_000).joinToString(",") { "\"opt-$it\"" }
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"opt-1",
               "options":[$options]}]}""",
        )
        assertFalse(result.isValid)
        assertTrue(ContractCodes.MAX_ITEMS in codes(result))
        assertTrue(
            "errors=${result.report.errors.size}",
            result.report.errors.size <= 501,
        )
    }

    @Test fun questionPoolCapStopsAccumulation() {
        val questions = (1..15_000).joinToString(",") {
            """{"type":"flashcard","question":"Q$it?","answer":"A"}"""
        }
        val result = StrictImportParser.parse("""{"title":"D","questions":[$questions]}""")
        assertFalse(result.isValid)
        assertTrue(ContractCodes.MAX_ITEMS in codes(result))
        assertTrue(result.report.errors.size <= 501)
    }

    @Test fun containerCountsAreCapped() {
        val modules = (1..250).joinToString(",") {
            """{"title":"M$it","lessons":[{"title":"L","blocks":[],"questions":[]}]}"""
        }
        val result = StrictImportParser.parse("""{"title":"C","modules":[$modules]}""")
        assertFalse(result.isValid)
        assertTrue(paths(result, ContractCodes.MAX_ITEMS).contains("$.modules"))
    }

    @Test fun whyWrongAndHighlightsAreCapped() {
        val whyWrong = (1..200).joinToString(",") {
            """{"option":"opt-$it","why":"w"}"""
        }
        val tutor = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"multiple-choice","question":"Q?","answer":"A","options":["A","B"],
               "tutor":{"whyCorrect":"Tama.","whyWrong":[$whyWrong]}}]}""",
        )
        assertTrue(
            paths(tutor, ContractCodes.MAX_ITEMS).contains("$.questions[0].tutor.whyWrong"),
        )
        assertTrue(tutor.report.errors.size <= 501)

        val highlights = (1..500).joinToString(",") { "\"word$it\"" }
        val block = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"word1 word2",
               "highlightedText":[$highlights]}],"questions":[]}""",
        )
        assertTrue(
            paths(block, ContractCodes.MAX_ITEMS).contains("$.blocks[0].highlightedText"),
        )
        // At most the 50 capped entries can produce substring errors.
        assertTrue(
            paths(block, ContractCodes.HIGHLIGHT_NOT_SUBSTRING).size <= 50,
        )
    }

    @Test fun errorBagTruncationIsMarkedNotSilent() {
        // 400 MC questions, each with an unknown field and no tutor
        // explanation: >500 errors, bounded report with an explicit
        // truncation marker, never silent loss.
        val questions = (1..400).joinToString(",") {
            """{"type":"multiple-choice","question":"Q$it?",
               "options":["A","B"],"answer":"A","bogus":$it}"""
        }
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[$questions]}""",
        )
        assertFalse(result.isValid)
        assertEquals(501, result.report.errors.size)
        assertTrue(ContractCodes.UNKNOWN_FIELD in codes(result))
        assertTrue(ContractCodes.ERRORS_TRUNCATED in codes(result))
    }

    @Test fun nodeFloodAndDeepNestingFailFast() {
        val flood = buildString {
            append("""{"title":"D","questions":[""")
            append("0,".repeat(2_100_000))
            append("0]}")
        }
        val flooded = StrictImportParser.parse(flood)
        assertFalse(flooded.isValid)
        assertTrue(
            ContractCodes.NODE_CAP in codes(flooded) ||
                ContractCodes.MAX_ITEMS in codes(flooded),
        )
        assertTrue(flooded.report.errors.size <= 501)

        val deep = "[".repeat(200) + "]".repeat(200)
        val deepResult = StrictImportParser.parse(deep)
        assertTrue(ContractCodes.DEPTH_CAP in codes(deepResult))
    }

    @Test fun byteCapIsByteAccurateAndByteEntryPointWorks() {
        // Each 'é' is 2 UTF-8 bytes: a string under the char count can
        // still exceed the byte cap. Use the byte entry point directly.
        val oversized = ByteArray(50 * 1024 * 1024 + 1) { 'a'.code.toByte() }
        val result = StrictImportParser.parse(oversized)
        assertFalse(result.isValid)
        assertTrue(ContractCodes.SIZE_CAP in codes(result))

        val ok = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"type":"flashcard","question":"Q?","answer":"A"}]}"""
                .toByteArray(Charsets.UTF_8),
        )
        assertTrue(ok.report.errors.toString(), ok.isValid)
    }

    @Test fun checkpointResolutionWithLargePoolAndManyBlocks() {
        // Shape that was quadratic: many checkpoint blocks over a large
        // pool. Asserts correctness/structure only.
        val questions = (1..2_000).joinToString(",") {
            """{"id":"q$it","type":"flashcard","question":"Q$it?","answer":"A"}"""
        }
        val blocks = (1..2_000).joinToString(",") {
            """{"type":"checkpoint","questionId":"q$it"}"""
        }
        val result = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[$blocks],"questions":[$questions]}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(2_000, result.module!!.blocks.size)
    }

    @Test fun highlightSubstringCheckExactAndBounded() {
        val body = "alpha ".repeat(5_000) + "needle phrase here " + "omega ".repeat(5_000)
        val result = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[
              {"type":"markdown","markdown":"$body",
               "highlightedText":["needle phrase","Needle Phrase","absent"]}],
             "questions":[]}""",
        )
        assertFalse(result.isValid)
        assertEquals(
            listOf("$.blocks[0].highlightedText[1]", "$.blocks[0].highlightedText[2]"),
            paths(result, ContractCodes.HIGHLIGHT_NOT_SUBSTRING),
        )
    }
}
