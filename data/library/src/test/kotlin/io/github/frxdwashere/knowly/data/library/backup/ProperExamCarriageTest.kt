package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.model.Difficulty
import io.github.frxdwashere.knowly.core.model.Exam
import io.github.frxdwashere.knowly.core.model.ExamAttempt
import io.github.frxdwashere.knowly.core.model.ExamAttemptItem
import io.github.frxdwashere.knowly.core.model.ExamQuestion
import io.github.frxdwashere.knowly.core.model.ExamQuestionType
import io.github.frxdwashere.knowly.core.model.ExamSection
import io.github.frxdwashere.knowly.core.model.NumericAnswer
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.core.model.examPaperFingerprint
import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.BackupExportInput
import io.github.frxdwashere.knowly.data.library.mapping.buildBackupExportText
import io.github.frxdwashere.knowly.data.library.mapping.parsedBackupToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Backup/sync carriage of Proper Exams (web state v10): papers and
 * fingerprint-bound attempts round-trip through backup export and
 * restore staging, Keep both places attempts by paper stamp without
 * undoing an earlier transfer, and exam-grade deck/checkpoint
 * questions are preserved verbatim instead of dropped.
 */
class ProperExamCarriageTest {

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

    private fun attempt(
        id: String,
        examId: String,
        fingerprint: String?,
        submittedAt: Long = 1_000,
    ) = ExamAttempt(
        id = id,
        examId = examId,
        paperFingerprint = fingerprint,
        startedAt = submittedAt - 100,
        submittedAt = submittedAt,
        durationMs = 100,
        items = listOf(
            ExamAttemptItem("q1", "4", 2.0, 2.0, correct = true),
        ),
        score = 2.0,
        total = 2.0,
        percentage = 100.0,
        passed = true,
    )

    @Test
    fun `papers and attempts round-trip through backup export and staging`() {
        val paper = exam("exam-1")
        val stamp = examPaperFingerprint(paper)
        val sitting = attempt("attempt-1", "exam-1", stamp)
        val text = buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = """{"displayName":"Fred"}""",
                opaqueBlobs = mapOf(
                    // Stale pre-carriage blob must not resurrect.
                    "state:exams" to """[{"id":"ghost"}]""",
                ),
                historyEntryJson = emptyList(),
                properExams = listOf(paper),
                properExamAttempts = listOf(sitting),
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-22T00:00:00Z",
            ),
        )
        assertFalse(text.contains("ghost"))
        val root = parseJsonObjectOrNull(text)!!
        val state = root["state"] as JsonObject
        assertEquals(
            10,
            (state["version"] as kotlinx.serialization.json.JsonPrimitive)
                .content.toInt(),
        )
        assertEquals(1, (state["exams"] as JsonArray).size)
        assertEquals(1, (state["examAttempts"] as JsonArray).size)
        // Preserved-stamp side channel regenerated for old clients.
        assertEquals(
            1,
            (state[PRESERVED_ATTEMPT_FINGERPRINTS_KEY] as JsonArray).size,
        )

        val parsed = BackupParser.parse(text).backup!!
        val staged = parsedBackupToStagedImport(parsed)
        assertTrue(validateStagedImport(staged).isEmpty())
        assertEquals(listOf("exam-1"), staged.properExams.map { it.id })
        assertEquals(
            ExamQuestionType.COMPUTATION,
            staged.properExams.single().questions.single().type,
        )
        assertEquals(listOf(sitting), staged.properExamAttempts)
        assertTrue(staged.backupSections!!.properExamsPresent)
        // Modelled fields never stage as opaque blobs.
        assertFalse(
            staged.opaqueBlobs.any {
                it.blobKey == "state:exams" ||
                    it.blobKey == "state:examAttempts"
            },
        )
    }

    @Test
    fun `pre-v10 backup stages empty papers, never keep-current`() {
        val text = """
            {"kind":"knowly-backup","version":2,
             "manifest":{"version":2,"appVersion":"x","createdAt":"",
               "owner":"","counts":{"decks":0,"cards":0,"courses":0,
               "modules":0,"sessions":0,"notebooks":0,"notebookPages":0,
               "restorePoints":0,"modulePrintPages":0},"byteSize":0},
             "state":{"version":9,"decks":[],"courses":[],"modules":[],
               "settings":{},"progress":{},"history":[]},
             "notes":{"notebooks":[],"pages":[]},
             "localContent":{"restorePoints":[],"modulePrintPages":{}},
             "avatar":null,"wallpaper":null}
        """.trimIndent()
        val staged = parsedBackupToStagedImport(
            BackupParser.parse(text).backup!!,
        )
        assertTrue(staged.properExams.isEmpty())
        assertTrue(staged.properExamAttempts.isEmpty())
        assertFalse(staged.backupSections!!.properExamsPresent)
    }

    @Test
    fun `preserved stamp side channel rebinds unstamped attempt`() {
        val paper = exam("exam-1")
        val stamp = examPaperFingerprint(paper)
        val state = parseJsonObjectOrNull(
            """
            {"exams":[],"examAttempts":[
              {"id":"a1","examId":"exam-1","startedAt":0,
               "submittedAt":10,"durationMs":10,"score":1,"total":1,
               "percentage":100,"passed":true,"items":[]}],
             "$PRESERVED_ATTEMPT_FINGERPRINTS_KEY":[
              {"attemptId":"a1","paperFingerprint":"$stamp"}]}
            """.trimIndent(),
        )!!
        val sections = parseBackupSections(
            state = state,
            notes = JsonObject(emptyMap()),
            studySystemsElement = null,
        )
        assertEquals(
            stamp,
            sections.properExams.attempts.single().paperFingerprint,
        )
    }

    @Test
    fun `keep both copies unseen paper and places divergent attempts by stamp`() {
        val mine = exam("exam-1", answer = "4")
        val theirs = exam("exam-1", answer = "5")
        val unseen = exam("exam-2")
        val merged = mergeKeepBothExams(
            mine = ProperExamsBackup(
                exams = listOf(mine),
                attempts = listOf(
                    attempt("mine-1", "exam-1", examPaperFingerprint(mine)),
                ),
            ),
            theirs = ProperExamsBackup(
                exams = listOf(theirs, unseen),
                attempts = listOf(
                    // Sat on my revision: stays on my paper.
                    attempt("t-mine", "exam-1", examPaperFingerprint(mine), 2_000),
                    // Sat on their revision: moves to a copy.
                    attempt("t-theirs", "exam-1", examPaperFingerprint(theirs), 3_000),
                    // Unstamped legacy: moves to the copy too.
                    attempt("t-legacy", "exam-1", null, 4_000),
                    attempt("t-unseen", "exam-2", examPaperFingerprint(unseen), 5_000),
                ),
            ),
            idFactory = { "copy-1" },
        )
        assertEquals(
            setOf("exam-1", "exam-2", "copy-1"),
            merged.exams.map { it.id }.toSet(),
        )
        val byId = merged.attempts.associateBy { it.id }
        assertEquals("exam-1", byId["t-mine"]!!.examId)
        assertEquals("copy-1", byId["t-theirs"]!!.examId)
        assertEquals("copy-1", byId["t-legacy"]!!.examId)
        assertEquals("exam-2", byId["t-unseen"]!!.examId)
        assertEquals(
            "Paper exam-1 (from other device)",
            merged.exams.first { it.id == "copy-1" }.title,
        )
    }

    @Test
    fun `keep both never undoes an earlier transfer`() {
        // Earlier transfer: my attempt already sits on the copy of
        // their divergent paper; theirs still shows it on the
        // original id. A later Keep both must keep my assignment.
        val mine = exam("exam-1", answer = "4")
        val theirs = exam("exam-1", answer = "5")
        val copy = theirs.copy(id = "copy-1")
        val stamp = examPaperFingerprint(theirs)
        val merged = mergeKeepBothExams(
            mine = ProperExamsBackup(
                exams = listOf(mine, copy),
                attempts = listOf(attempt("a1", "copy-1", stamp)),
            ),
            theirs = ProperExamsBackup(
                exams = listOf(theirs),
                attempts = listOf(attempt("a1", "exam-1", stamp)),
            ),
            idFactory = { "copy-2" },
        )
        assertEquals("copy-1", merged.attempts.single().examId)
        assertFalse(merged.exams.any { it.id == "copy-2" })
    }

    @Test
    fun `keep both reconciles attempt to the paper its stamp proves`() {
        // Both hold attempt a1; mine filed it under my revision,
        // but its stamp proves their divergent paper.
        val mine = exam("exam-1", answer = "4")
        val theirs = exam("exam-1", answer = "5")
        val stamp = examPaperFingerprint(theirs)
        val merged = mergeKeepBothExams(
            mine = ProperExamsBackup(
                exams = listOf(mine),
                attempts = listOf(attempt("a1", "exam-1", stamp)),
            ),
            theirs = ProperExamsBackup(
                exams = listOf(theirs),
                attempts = listOf(attempt("a1", "exam-1", stamp)),
            ),
            idFactory = { "copy-1" },
        )
        // Same exam id on both sides: assignment already agrees.
        assertEquals("exam-1", merged.attempts.single().examId)
    }

    @Test
    fun `exam-grade deck and checkpoint questions are preserved, not dropped`() {
        val text = """
            {"kind":"knowly-backup","version":2,
             "manifest":{"version":2,"appVersion":"x","createdAt":"",
               "owner":"","counts":{"decks":1,"cards":1,"courses":0,
               "modules":1,"sessions":0,"notebooks":0,"notebookPages":0,
               "restorePoints":0,"modulePrintPages":0},"byteSize":0},
             "state":{"version":10,
               "decks":[{"id":"deck-1","title":"Bio","subject":"Science",
                 "questions":[
                   {"id":"q1","type":"multiple-choice","question":"2+2?",
                    "options":["3","4"],"answer":"4"},
                   {"id":"q2","type":"essay","question":"Discuss cells.",
                    "answer":"Model answer"}]}],
               "courses":[],
               "modules":[{"id":"mod-1","title":"Cells","subject":"Science",
                 "questions":[
                   {"id":"c1","type":"computation","question":"3*3?",
                    "answer":"9"}],
                 "blocks":[{"id":"b1","type":"checkpoint",
                   "content":{"questionIds":["c1"]}}]}],
               "settings":{},"progress":{},"history":[],
               "exams":[],"examAttempts":[]},
             "notes":{"notebooks":[],"pages":[]},
             "localContent":{"restorePoints":[],"modulePrintPages":{}},
             "avatar":null,"wallpaper":null}
        """.trimIndent()
        val result = BackupParser.parse(text)
        val parsed = result.backup!!
        // Deck keeps the nine-type question; essay is preserved.
        assertEquals(1, parsed.decks.single().questions.size)
        assertEquals(0, parsed.repairs.droppedQuestions)
        val staged = parsedBackupToStagedImport(parsed)
        val blob = staged.opaqueBlobs
            .first { it.blobKey == "state:$PRESERVED_QUESTIONS_KEY" }
        val entries = parseJsonObjectOrNull(
            """{"entries":${blob.blobJson}}""",
        )!!["entries"] as JsonArray
        val containers = entries.map {
            val entry = it as JsonObject
            entry.stringOrNull("container") to
                (entry["question"] as JsonObject).stringOrNull("id")
        }
        assertEquals(
            setOf("deck" to "q2", "module" to "c1"),
            containers.toSet(),
        )
        // The checkpoint block referencing the exam-grade question
        // survives restore instead of dropping as dangling.
        val blocks = staged.structured.blocks
        assertEquals(1, blocks.size)
        assertTrue(
            blocks.single().payloadJson!!.contains("\"c1\""),
        )
    }

    @Test
    fun `external snapshot carries papers and old snapshots read as null`() {
        val paper = exam("exam-1")
        val snapshot = ExternalBackupSnapshot(
            properExams = ProperExamsBackup(
                exams = listOf(paper),
                attempts = listOf(
                    attempt("a1", "exam-1", examPaperFingerprint(paper)),
                ),
            ),
        )
        val back = ExternalBackupSnapshot.fromJsonText(snapshot.toJsonText())!!
        assertEquals(listOf("exam-1"), back.properExams!!.exams.map { it.id })
        assertEquals(1, back.properExams!!.attempts.size)

        val legacy = ExternalBackupSnapshot.fromJsonText(
            """{"version":1,"studySystems":{"version":1},
               "productivity":null,"notebooks":null}""",
        )!!
        assertEquals(null, legacy.properExams)
    }
}
