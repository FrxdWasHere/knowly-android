package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.ExamExport
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import io.github.frxdwashere.knowly.data.library.importing.StagedImportRegistry
import io.github.frxdwashere.knowly.data.library.importing.dedupeIds
import io.github.frxdwashere.knowly.data.library.mapping.ExportDeckInput
import io.github.frxdwashere.knowly.data.library.mapping.ExportQuestionInput
import io.github.frxdwashere.knowly.data.library.mapping.deckToStrictJson
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.progressFromJson
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Adversarial data-integrity regressions (wave slice E): minted ids
 * never steal authored ids, Keep both copies never collide,
 * preserved-pool merges are idempotent and never clobber a corrupt
 * blob, and section repair counts disclose damaged shapes.
 */
class DataIntegrityAdversarialTest {

    private fun exam(id: String, answer: String = "4") = Exam(
        id = id,
        title = "Paper $id",
        subject = "Math",
        sections = listOf(
            ExamSection(
                id = "s1",
                title = "Section A",
                questions = listOf(
                    ExamQuestion(
                        id = "q1",
                        type = ExamQuestionType.COMPUTATION,
                        question = "2 + 2?",
                        answer = answer,
                        numeric = NumericAnswer(answer.toDouble()),
                        difficulty = Difficulty.EASY,
                        points = 2.0,
                    ),
                ),
            ),
        ),
        createdAt = 100,
        updatedAt = 200,
    )

    private fun attempt(id: String, examId: String, fingerprint: String?) =
        ExamAttempt(
            id = id,
            examId = examId,
            paperFingerprint = fingerprint,
            startedAt = 900,
            submittedAt = 1_000,
            durationMs = 100,
            items = listOf(ExamAttemptItem("q1", "4", 2.0, 2.0, correct = true)),
            score = 2.0,
            total = 2.0,
            percentage = 100.0,
            passed = true,
        )

    // ------------------------------------------------------------ id minting

    @Test fun dedupeIdsFallbackNeverStealsAuthoredId() {
        assertEquals(
            listOf("event-1-2", "event-1"),
            dedupeIds(listOf(null, "event-1"), "event"),
        )
        assertEquals(
            listOf("a", "a-3", "a-2"),
            dedupeIds(listOf("a", "a", "a-2"), "event"),
        )
        assertEquals(
            listOf("x-1", "x-2"),
            dedupeIds(listOf(null, null), "x"),
        )
    }

    @Test fun journalMintedIdNeverStealsAuthoredId() {
        val journal = parseJsonObjectOrNull(
            """{"journal":[
                {"createdAt":1,"title":"minted"},
                {"id":"journal-restored-1","createdAt":2,"title":"authored"}]}""",
        )!!["journal"]
        val (data, _) = parseProductivityBackup(journal, null)
        val byTitle = data.journal.associateBy { it.stringOrNull("title") }
        assertEquals("journal-restored-1", byTitle["authored"]!!.stringOrNull("id"))
        assertEquals("journal-restored-1-2", byTitle["minted"]!!.stringOrNull("id"))
    }

    @Test fun focusDerivedIdNeverStealsAuthoredId() {
        val element = parseJsonObjectOrNull(
            """{"version":1,"focusBlocks":[
                {"workMs":1000,"finishedAtMs":10},
                {"id":"focus-10-1000-0","workMs":500,"finishedAtMs":20}]}""",
        )
        val (data, _) = parseStudySystemsBackup(element)
        val authored = data.focusBlocks.first { it.finishedAtMs == 20L }
        assertEquals("focus-10-1000-0", authored.id)
        assertEquals(
            data.focusBlocks.size,
            data.focusBlocks.map { it.id }.distinct().size,
        )
    }

    // ------------------------------------------------------------ keep both

    @Test fun keepBothTwoDivergentPapersGetDistinctCopies() {
        val mineA = exam("exam-a", answer = "4")
        val mineB = exam("exam-b", answer = "4")
        val theirsA = exam("exam-a", answer = "5")
        val theirsB = exam("exam-b", answer = "6")
        val merged = mergeKeepBothExams(
            mine = ProperExamsBackup(exams = listOf(mineA, mineB)),
            theirs = ProperExamsBackup(
                exams = listOf(theirsA, theirsB),
                attempts = listOf(
                    attempt("t-a", "exam-a", examPaperFingerprint(theirsA)),
                    attempt("t-b", "exam-b", examPaperFingerprint(theirsB)),
                ),
            ),
            // The snapshot default factory is constant within a merge.
            idFactory = { "conflict-exam-fixed" },
        )
        assertEquals(4, merged.exams.size)
        assertEquals(4, merged.exams.map { it.id }.distinct().size)
        val byAttempt = merged.attempts.associateBy { it.id }
        assertTrue(byAttempt["t-a"]!!.examId != byAttempt["t-b"]!!.examId)
        assertTrue(byAttempt["t-a"]!!.examId !in setOf("exam-a", "exam-b"))
        assertTrue(byAttempt["t-b"]!!.examId !in setOf("exam-a", "exam-b"))
    }

    @Test fun keepBothDeckCopyIdNeverCollides() {
        val mine = parseJsonObjectOrNull(
            """{"decks":[{"id":"conflict-10-0-d1","title":"Mine","questions":[]}]}""",
        )!!
        val theirs = parseJsonObjectOrNull(
            """{"decks":[
                {"id":"d1","title":"Theirs","questions":[]},
                {"id":"d2","title":"Copy one","questions":[]},
                {"id":"d2","title":"Copy two","questions":[]}]}""",
        )!!
        val merged = mergeKeepBothSnapshots(mine, theirs, nowMs = 36L)
        val decks = (merged["decks"] as JsonArray)
            .map { it as JsonObject }
        val ids = decks.map { it.stringOrNull("id") }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue("conflict-10-0-d1-2" in ids)
        assertEquals(4, decks.size)
    }

    // ------------------------------------------------------------ preserved pool

    @Test fun interleaveDuplicatePositionsKeepsInputOrder() {
        fun q(id: String) = parseJsonObjectOrNull("""{"id":"$id"}""")!!
        val merged = interleaveByAuthoredPosition(
            native = listOf(q("a"), q("b")),
            preserved = listOf(1 to q("x"), 1 to q("y")),
        )
        assertEquals(
            listOf("a", "x", "y", "b"),
            merged.map { it.stringOrNull("id") },
        )
    }

    @Test fun replacePreservedRefusesCorruptExistingBlob() {
        val candidate =
            """{"id":"q1","type":"essay","question":"Discuss.","answer":"Model"}"""
        assertNull(
            replacePreservedEntries("{not json", "deck", "d1", listOf(candidate)),
        )
        assertNull(
            replacePreservedEntries(
                """{"not":"an array"}""", "deck", "d1", listOf(candidate),
            ),
        )
    }

    @Test fun mergePreservedKeepsCorruptExistingAndIsIdempotent() {
        val staged = """[
            {"container":"deck","containerId":"d1","question":
              {"id":"q1","type":"essay","question":"Q","answer":"A"}},
            42, {"bogus":true}]"""
        assertEquals(
            "{corrupt",
            mergePreservedEntries("{corrupt", staged),
        )
        val once = mergePreservedEntries("[]", staged)
        val twice = mergePreservedEntries(once, staged)
        assertEquals(once, twice)
    }

    @Test fun strictExportPreservedSuffixAvoidsPreservedAuthoredIds() {
        val deck = ExportDeckInput(
            deckId = "d1",
            title = "Bio",
            subject = "Science",
            description = null,
            colorToken = null,
            tags = emptyList(),
            favorite = false,
            isStem = null,
            needsEquations = null,
            needsGraphs = null,
            createdAtMs = 1,
            lastStudiedAtMs = null,
            payloadJson = null,
            questions = listOf(
                ExportQuestionInput(
                    questionId = "q1",
                    payloadJson = """{"id":"q1","type":"flashcard",
                        "question":"2+2?","answer":"4"}""",
                ),
            ),
            srs = emptyList(),
        )
        val preserved = listOf(
            parseJsonObjectOrNull(
                """{"id":"q1","type":"essay","question":"Discuss.","answer":"M"}""",
            )!!,
            parseJsonObjectOrNull(
                """{"id":"q1-2","type":"essay","question":"Explain.","answer":"M"}""",
            )!!,
        )
        val exported = deckToStrictJson(deck, preserved)!!
        val ids = (exported["questions"] as JsonArray)
            .map { (it as JsonObject).stringOrNull("id") }
        assertEquals(3, ids.size)
        assertEquals(ids.size, ids.distinct().size)
        assertTrue("q1" in ids && "q1-2" in ids && "q1-3" in ids)
    }

    // ------------------------------------------------------------ backup sections

    @Test fun notebookPageReferencesAreDeduped() {
        val notes = parseJsonObjectOrNull(
            """{"notebooks":[{"id":"nb-1",
                "pageIds":["pg-1","pg-1","pg-2"],
                "bookmarkedPageIds":["pg-2","pg-2"]}],
              "pages":[
                {"id":"pg-1","notebookId":"nb-1"},
                {"id":"pg-2","notebookId":"nb-1"}]}""",
        )
        val (data, _) = parseNotebooksBackup(notes)
        val meta = (data.notes["notebooks"] as JsonArray).single() as JsonObject
        assertEquals(listOf("pg-1", "pg-2"), meta.stringList("pageIds"))
        assertEquals(listOf("pg-2"), meta.stringList("bookmarkedPageIds"))
    }

    @Test fun invalidFirstExamCopyDoesNotBlockValidDuplicate() {
        val valid = ExamExport.toJson(exam("exam-1"))
        val state = JsonObject(
            mapOf(
                "exams" to JsonArray(
                    listOf(
                        parseJsonObjectOrNull(
                            """{"id":"exam-1","title":"broken"}""",
                        )!!,
                        valid,
                    ),
                ),
                "examAttempts" to JsonArray(emptyList()),
            ),
        )
        val sections = parseBackupSections(
            state = state,
            notes = JsonObject(emptyMap()),
            studySystemsElement = null,
        )
        assertEquals(listOf("exam-1"), sections.properExams.exams.map { it.id })
    }

    @Test fun nonArraySectionIsCountedAsDropped() {
        val element = parseJsonObjectOrNull(
            """{"version":1,"examAttempts":"garbage","focusBlocks":42}""",
        )
        val (data, summary) = parseStudySystemsBackup(element)
        assertTrue(data.isEmpty)
        assertEquals(2, summary.droppedEntries)
    }

    // ------------------------------------------------------------ corrupt progress

    @Test fun progressReadTrimsLedgerAndDedupesUnlocks() {
        val progress = progressFromJson(
            parseJsonObjectOrNull(
                """{"appliedSessionIds":[" s1 ","","s1","s2"],
                    "unlockedAchievements":["a"," a ","","b"],
                    "lastStudyDay":"  "}""",
            ),
        )
        assertEquals(listOf("s1", "s2"), progress.appliedSessionIds)
        assertEquals(listOf("a", "b"), progress.unlockedAchievements)
        assertNull(progress.lastStudyDay)
    }

    // ------------------------------------------------------------ erase staging

    @Test fun clearProfileDropsOnlyThatProfilesPreviews() {
        val registry = StagedImportRegistry<String>()
        registry.stage(
            "p-local", "local-copy",
            StagedImportRegistry.Binding("local", "gen-1", 1L),
        )
        registry.stage(
            "p-demo", "demo-copy",
            StagedImportRegistry.Binding("demo", "gen-2", 1L),
        )
        registry.clearProfile("local")
        assertEquals(1, registry.size)
        assertEquals(
            StagedImportRegistry.ConsumeResult.Missing,
            registry.consume("p-local", "local", "gen-1", 1L),
        )
        val demo = registry.consume("p-demo", "demo", "gen-2", 1L)
        assertTrue(demo is StagedImportRegistry.ConsumeResult.Ready)
        assertEquals(
            "demo-copy",
            (demo as StagedImportRegistry.ConsumeResult.Ready).holder,
        )
    }
}
