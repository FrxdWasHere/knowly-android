package io.github.frxdwashere.knowly.core.contracts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Authored pool indices across the regime split: strict imports
 * carry native [QuestionDto.authoredPosition] plus the position
 * mirror on preserved exam-grade raw objects (which the mapping
 * layer promotes to the side-channel envelope), and backup repair
 * mints blank exam-grade ids, records envelope positions, and
 * normalizes the stored blob instead of collapsing distinct
 * blank-id questions on a nullable-id dedupe.
 */
class PreservedAuthoredPositionTest {

    private fun flash(id: String, text: String): String =
        """{"id":"$id","type":"flashcard","question":"$text","answer":"A"}"""

    private fun comp(id: String?, text: String): String {
        val idField = if (id == null) "" else """"id":"$id","""
        return """{$idField"type":"computation","question":"$text",""" +
            """"numeric":{"value":42},"points":2}"""
    }

    private fun mirrorOf(raw: JsonObject): Int? =
        (raw[BackupParser.PRESERVED_POSITION_QUESTION_KEY]
            as? JsonPrimitive)?.intOrNull

    // ---------------------------------------------------------- strict

    @Test
    fun `strict deck pool carries authored indices across the split`() {
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[
              ${flash("n0", "First?")},
              ${comp("e1", "6*7?")},
              ${flash("n2", "Third?")},
              ${comp("e3", "6*8?")}
            ]}""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        val deck = result.deck!!
        assertEquals(listOf("n0", "n2"), deck.questions.map { it.id })
        assertEquals(
            listOf(0, 2),
            deck.questions.map { it.authoredPosition },
        )
        assertEquals(
            listOf("e1", "e3"),
            deck.preservedExamQuestions.map { it.stringOrNull("id") },
        )
        assertEquals(
            listOf(1, 3),
            deck.preservedExamQuestions.map { mirrorOf(it) },
        )
    }

    @Test
    fun `strict question pack pool carries authored indices`() {
        val result = StrictImportParser.parse(
            """[${comp("e0", "6*7?")},${flash("n1", "Second?")}]""",
        )
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(
            listOf(1),
            result.deck!!.questions.map { it.authoredPosition },
        )
        assertEquals(
            listOf(0),
            result.deck.preservedExamQuestions.map { mirrorOf(it) },
        )
    }

    @Test
    fun `strict module and course pools carry authored indices`() {
        val module = StrictImportParser.parse(
            """{"title":"M","difficulty":2,"blocks":[],
              "questions":[${flash("n0", "First?")},${comp("e1", "6*7?")}]}""",
        )
        assertTrue(module.report.errors.toString(), module.isValid)
        assertEquals(
            listOf(0),
            module.module!!.questions.map { it.authoredPosition },
        )
        assertEquals(
            listOf(1),
            module.module.preservedExamQuestions.map { mirrorOf(it) },
        )

        val course = StrictImportParser.parse(
            """{"title":"C","modules":[
              {"title":"Mod","lessons":[
                {"title":"L","blocks":[],
                 "questions":[${flash("n0", "First?")},
                              ${comp("e1", "6*7?")}]}],
               "quiz":{"title":"Quiz",
                 "questions":[${comp("e0", "6*7?")},
                              ${flash("n1", "Second?")}]}}],
             "finalExam":{"title":"Final",
               "questions":[${comp("e0", "6*7?")}]}}""",
        )
        assertTrue(course.report.errors.toString(), course.isValid)
        val courseModule = course.course!!.modules.single()
        val lesson = courseModule.lessons.single()
        assertEquals(
            listOf(0),
            lesson.questions.map { it.authoredPosition },
        )
        assertEquals(
            listOf(1),
            lesson.preservedExamQuestions.map { mirrorOf(it) },
        )
        assertEquals(
            listOf(1),
            courseModule.quiz!!.questions.map { it.authoredPosition },
        )
        assertEquals(
            listOf(0),
            courseModule.quiz.preservedExamQuestions.map { mirrorOf(it) },
        )
        assertEquals(
            listOf(0),
            course.course.finalExam!!.preservedExamQuestions
                .map { mirrorOf(it) },
        )
    }

    @Test
    fun `authored position mirror in a strict file is rejected`() {
        // The mirror is parser-added carriage, never authored input:
        // a file carrying it fails unknown-field validation, so a
        // position cannot be spoofed.
        val result = StrictImportParser.parse(
            """{"title":"D","questions":[
              {"id":"e0","type":"computation","question":"6*7?",
               "numeric":{"value":42},"points":2,
               "__knowlyAuthoredPosition":0}]}""",
        )
        assertFalse(result.isValid)
    }

    @Test
    fun `learning path references resolve across the whole pool`() {
        // Pool: n0 (index 1), e1 exam-grade (index 2), n2 (index 3).
        // Every learning-path reference form — 1-based index, id
        // string, questionIds, reference object, reinforcement ids
        // (path- and stage-level) — must resolve against the full
        // authored pool, not the native nine alone: index 2 is the
        // exam-grade question, index 3 exists even though only two
        // native questions do.
        fun deckWithRefs(refs: String, reinforcement: String = "[]") =
            """{"title":"D","questions":[
              ${flash("n0", "First?")},
              ${comp("e1", "6*7?")},
              ${flash("n2", "Third?")}],
             "learningPath":{"title":"Path",
               "reinforcementQuestionIds":$reinforcement,
               "stages":[{"title":"S1","purpose":"mastery",
                 "progress":{"status":"not-started",
                   "questionsRequiringReinforcement":$reinforcement},
                 "activities":[{"type":"quiz","title":"Check",
                   "questions":$refs}]}]}}"""
        val ok = StrictImportParser.parse(
            deckWithRefs(
                """[2,"n2",{"questionId":"n0"}]""",
                reinforcement = """["e1"]""",
            ),
        )
        assertTrue(ok.report.errors.toString(), ok.isValid)
        assertEquals(1, ok.deck!!.preservedExamQuestions.size)

        // Index 2 and id "e1" name the same exam-grade question:
        // duplicate detection must see through both forms (a
        // native-only pool resolves index 2 to n2 and misses it).
        val duplicate = StrictImportParser.parse(
            deckWithRefs("""[2,"e1"]"""),
        )
        assertFalse(duplicate.isValid)
        assertTrue(
            duplicate.report.errors.any {
                it.code == ContractCodes.DUPLICATE_ID
            },
        )

        // Past the full pool is still dangling.
        val dangling = StrictImportParser.parse(
            deckWithRefs("""[4]"""),
        )
        assertFalse(dangling.isValid)
        assertTrue(
            dangling.report.errors.any {
                it.code == ContractCodes.LEARNING_PATH_UNRESOLVED
            },
        )
    }

    // ---------------------------------------------------------- backup

    private fun backup(stateBody: String): String =
        """{"kind":"knowly-backup","version":2,"state":{$stateBody},
          "notes":{"notebooks":[],"pages":[]},
          "localContent":{"restorePoints":[],"modulePrintPages":{}}}"""

    private fun blobEntries(parsed: ParsedBackup): List<JsonObject> =
        (parsed.state[BackupParser.PRESERVED_QUESTIONS_KEY] as JsonArray)
            .map { it as JsonObject }

    private fun entryId(entry: JsonObject): String? =
        (entry["question"] as JsonObject).stringOrNull("id")

    private fun entryPosition(entry: JsonObject): Int? =
        (entry[BackupParser.PRESERVED_POSITION_KEY] as? JsonPrimitive)
            ?.intOrNull

    /** Re-parsing the repaired state must be a no-op. */
    private fun assertReparseIsNoOp(text: String): ParsedBackup {
        val first = BackupParser.parse(text)
        assertTrue(first.report.errors.toString(), first.isValid)
        val second = BackupParser.parse(
            backup(
                first.backup!!.state.entries.joinToString(",") {
                    "\"${it.key}\":${it.value}"
                },
            ),
        )
        assertTrue(second.report.errors.toString(), second.isValid)
        assertEquals(first.backup.state, second.backup!!.state)
        return first.backup
    }

    @Test
    fun `backup blank exam ids are minted by authored position`() {
        val parsed = assertReparseIsNoOp(
            backup(
                """"decks":[{"id":"deck-1","title":"Bio","questions":[
                  ${flash("n0", "First?")},
                  ${comp(null, "6*7?")},
                  ${flash("n2", "Third?")},
                  {"id":"","type":"essay","question":"Discuss.",
                   "answer":"Model"}
                ]}],"settings":{},"history":[]""",
            ),
        )
        assertEquals(0, parsed.repairs.droppedQuestions)
        assertEquals(
            listOf(0, 2),
            parsed.decks.single().questions.map { it.authoredPosition },
        )
        val entries = blobEntries(parsed)
        assertEquals(
            listOf("deck-1-exam-2", "deck-1-exam-4"),
            entries.map { entryId(it) },
        )
        assertEquals(listOf(1, 3), entries.map { entryPosition(it) })
        assertTrue(
            entries.all {
                it.stringOrNull("container") == "deck" &&
                    it.stringOrNull("containerId") == "deck-1" &&
                    BackupParser.PRESERVED_POSITION_QUESTION_KEY !in
                    (it["question"] as JsonObject)
            },
        )
    }

    @Test
    fun `backup duplicate exam ids suffix and native id wins`() {
        val parsed = assertReparseIsNoOp(
            backup(
                """"decks":[{"id":"deck-1","title":"Bio","questions":[
                  ${comp("dup", "6*7?")},
                  ${comp("dup", "6*8?")},
                  ${comp("shared", "6*9?")},
                  ${flash("shared", "Native?")},
                  ${comp(null, "7*7?")},
                  ${flash("deck-1-exam-5", "Mint collision?")}
                ]}],"settings":{},"history":[]""",
            ),
        )
        assertEquals(0, parsed.repairs.droppedQuestions)
        assertEquals(
            listOf("shared", "deck-1-exam-5"),
            parsed.decks.single().questions.map { it.id },
        )
        val entries = blobEntries(parsed)
        // First dup keeps the id; the native question wins "shared";
        // the blank mint at position 4 would steal the authored
        // native id deck-1-exam-5, so it suffixes instead.
        assertEquals(
            listOf("dup", "dup-2", "shared-2", "deck-1-exam-5-2"),
            entries.map { entryId(it) },
        )
        assertEquals(
            listOf(0, 1, 2, 4),
            entries.map { entryPosition(it) },
        )
    }

    @Test
    fun `backup blank and duplicate deck ids resolve for containers`() {
        val parsed = assertReparseIsNoOp(
            backup(
                """"decks":[
                  {"title":"No id","questions":[${comp(null, "6*7?")}]},
                  {"id":"deck-1","title":"First",
                   "questions":[${comp("e0", "6*8?")}]},
                  {"id":"deck-1","title":"Second",
                   "questions":[${comp(null, "6*9?")}]}
                ],"settings":{},"history":[]""",
            ),
        )
        assertEquals(
            listOf("deck-restored-1", "deck-1", "deck-1-2"),
            parsed.decks.map { it.id },
        )
        val entries = blobEntries(parsed)
        assertEquals(
            listOf("deck-restored-1", "deck-1", "deck-1-2"),
            entries.map { it.stringOrNull("containerId") },
        )
        assertEquals(
            listOf("deck-restored-1-exam-1", "e0", "deck-1-2-exam-1"),
            entries.map { entryId(it) },
        )
    }

    @Test
    fun `backup deck id minting never steals a later authored id`() {
        // [deck-restored-2, blank, d, d, d-2]: the blank deck's
        // fallback and the duplicate's suffix would both steal an
        // authored id if authored ids were not reserved up front.
        val parsed = assertReparseIsNoOp(
            backup(
                """"decks":[
                  {"id":"deck-restored-2","title":"Authored","questions":[]},
                  {"title":"Blank","questions":[]},
                  {"id":"d","title":"First","questions":[]},
                  {"id":"d","title":"Duplicate","questions":[]},
                  {"id":"d-2","title":"Authored suffix","questions":[]}
                ],"settings":{},"history":[]""",
            ),
        )
        assertEquals(
            listOf(
                "deck-restored-2", "deck-restored-2-2",
                "d", "d-3", "d-2",
            ),
            parsed.decks.map { it.id },
        )
    }

    @Test
    fun `backup blob merge keeps distinct blanks and drops exact dupes`() {
        val parsed = assertReparseIsNoOp(
            backup(
                """"decks":[{"id":"deck-1","title":"Bio","questions":[
                  ${flash("n0", "First?")},
                  ${comp("eq1", "6*7?")}
                ]}],"settings":{},"history":[],
                "__knowlyPreservedExamQuestions":[
                  {"container":"deck","containerId":"deck-1","position":2,
                   "question":${comp(null, "7*7?")}},
                  {"container":"deck","containerId":"deck-1","position":3,
                   "question":${comp("", "8*8?")}},
                  {"container":"deck","containerId":"deck-1","position":2,
                   "question":${comp(null, "7*7?")}},
                  {"container":"deck","containerId":"deck-1",
                   "question":${comp("eq1", "6*7?")}}
                ]""",
            ),
        )
        val entries = blobEntries(parsed)
        // Distinct blank-id blob questions both survive with minted
        // ids; their exact duplicate drops; the stored eq1 copy
        // absorbs the extracted duplicate and gains its position.
        assertEquals(
            listOf("deck-1-exam-3", "deck-1-exam-4", "eq1"),
            entries.map { entryId(it) },
        )
        assertEquals(listOf(2, 3, 1), entries.map { entryPosition(it) })
    }

    @Test
    fun `backup blob only blank ids normalize without extraction`() {
        val parsed = assertReparseIsNoOp(
            backup(
                """"decks":[{"id":"deck-1","title":"Bio","questions":[
                  ${flash("n0", "First?")}
                ]}],"settings":{},"history":[],
                "__knowlyPreservedExamQuestions":[
                  {"container":"deck","containerId":"deck-1","position":1,
                   "question":${comp(null, "6*7?")}},
                  {"container":"deck","containerId":"deck-1",
                   "question":${comp(null, "6*8?")}},
                  {"container":"deck","containerId":"deck-1",
                   "position":"bogus",
                   "question":{"type":"computation","question":"6*9?",
                     "numeric":{"value":54},
                     "__knowlyAuthoredPosition":5}},
                  42,
                  {"question":${comp("orphan", "1+1?")}}
                ]""",
            ),
        )
        val raw = parsed.state[BackupParser.PRESERVED_QUESTIONS_KEY]
            as JsonArray
        // Malformed entries are kept verbatim (non-object last);
        // the mirror-only position is promoted to the envelope and
        // the mirror stripped; the unpositioned blank mints from
        // its occurrence within the container.
        assertEquals(5, raw.size)
        assertEquals(JsonPrimitive(42), raw.last())
        val entries = raw.dropLast(1).map { it as JsonObject }
        assertEquals(
            listOf("deck-1-exam-2", "deck-1-exam-2-2", "deck-1-exam-6"),
            entries.take(3).map { entryId(it) },
        )
        assertEquals(
            listOf(1, null, 5),
            entries.take(3).map { entryPosition(it) },
        )
        assertTrue(
            entries.take(3).all {
                BackupParser.PRESERVED_POSITION_QUESTION_KEY !in
                    (it["question"] as JsonObject)
            },
        )
        assertEquals("orphan", entryId(entries[3]))
    }
}
