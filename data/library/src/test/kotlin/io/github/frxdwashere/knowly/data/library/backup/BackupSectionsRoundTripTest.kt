package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.AppProfile
import io.github.frxdwashere.knowly.data.library.generation.GenerationSource
import io.github.frxdwashere.knowly.data.library.importing.StagedImport
import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.BackupExportInput
import io.github.frxdwashere.knowly.data.library.mapping.buildBackupExportText
import io.github.frxdwashere.knowly.data.library.mapping.parsedBackupToStagedImport
import io.github.frxdwashere.knowly.data.library.mapping.parseJsonObjectOrNull
import io.github.frxdwashere.knowly.data.library.mapping.stringList
import io.github.frxdwashere.knowly.data.library.mapping.stringOrNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 3 backup coverage: study-systems history, goals/journal/
 * achievements and notebooks/media round-trip through backup v2
 * (additive `studySystems` section), with tolerant damaged-entry
 * handling and no stale-blob resurrection.
 */
class BackupSectionsRoundTripTest {

    private fun journalEntry(id: String, createdAt: Long): JsonObject =
        JsonObject(
            mapOf(
                "id" to JsonPrimitive(id),
                "createdAt" to JsonPrimitive(createdAt),
                "updatedAt" to JsonPrimitive(createdAt),
                "title" to JsonPrimitive("Entry $id"),
                "body" to JsonPrimitive("Body $id"),
                "mood" to JsonPrimitive("good"),
                "tags" to JsonArray(listOf(JsonPrimitive("exam"))),
                "sessionId" to JsonPrimitive("session-1"),
            ),
        )

    private fun notesJson(): JsonObject = parseJsonObjectOrNull(
        """
        {"notebooks": [{"id": "nb-1", "title": "Bio", "pageIds": ["pg-1"],
                        "bookmarkedPageIds": ["pg-1"], "futureField": 7}],
         "pages": [{"id": "pg-1", "notebookId": "nb-1", "template": "lined",
                    "elements": [
                      {"id": "el-1", "type": "image", "x": 0, "y": 0,
                       "width": 10, "height": 10,
                       "src": "data:image/png;base64,iVBORw0KGgo="},
                      {"id": "el-2", "type": "audio", "x": 0, "y": 0,
                       "width": 10, "height": 10,
                       "src": "data:audio/mp4;base64,AAAA",
                       "transcript": "hello"}
                    ],
                    "background": "data:image/png;base64,iVBORw0KGgo="}]}
        """.trimIndent(),
    )!!

    private fun studySystems() = StudySystemsBackup(
        examAttempts = listOf(
            ExamAttemptBackup(
                sessionId = "exam-1", deckIds = listOf("deck-1"),
                total = 10, correct = 8, accuracyPercent = 80.0,
                passed = true, durationMs = 60_000, finishedAtMs = 1_000,
            ),
        ),
        learningPaths = listOf(
            LearningPathBackup(
                id = "path-1", deckId = "deck-1", title = "Bio path",
                nodes = JsonArray(
                    listOf(
                        JsonObject(
                            mapOf(
                                "id" to JsonPrimitive("node-1"),
                                "title" to JsonPrimitive("Cells"),
                                "cardKeys" to JsonArray(
                                    listOf(JsonPrimitive("deck-1:q1")),
                                ),
                            ),
                        ),
                    ),
                ),
                updatedAtMs = 2_000,
            ),
        ),
        achievementUnlocks = listOf(
            AchievementUnlockBackup("first-deck", 500),
            AchievementUnlockBackup("hundred", 900),
        ),
        focusBlocks = listOf(FocusBlockBackup("focus-a", 1_500_000, 3_000)),
    )

    private fun exportInput(
        blobs: Map<String, String> = emptyMap(),
        study: StudySystemsBackup? = studySystems(),
        productivity: ProductivityBackup? = ProductivityBackup(
            dailyGoal = 35,
            journal = listOf(journalEntry("j-1", 100)),
        ),
        notebooks: JsonObject? = notesJson(),
    ) = BackupExportInput(
        decks = emptyList(),
        progress = Progress(unlockedAchievements = listOf("first-deck")),
        progressPayloadJson = """{"unlockedAchievements":["first-deck"]}""",
        settingsJson = """{"displayName":"Fred","dailyGoal":20}""",
        opaqueBlobs = blobs,
        historyEntryJson = emptyList(),
        studySystems = study,
        productivity = productivity,
        notebooks = notebooks,
        appVersion = "0.1.0-dev",
        createdAtIso = "2026-12-20T12:00:00Z",
    )

    @Test fun sectionsSurviveExportRestoreRoundTrip() {
        // Stale blobs from before promotion must lose to modelled data.
        val text = buildBackupExportText(
            exportInput(
                blobs = mapOf(
                    "state:journal" to
                        """[{"id":"stale","createdAt":1,"title":"old"}]""",
                    "notes" to """{"notebooks":[{"id":"nb-stale"}],"pages":[]}""",
                    "envelope:studySystems" to """{"version":1,"examAttempts":[]}""",
                ),
            ),
        )
        assertFalse(text.contains("stale"))
        assertFalse(text.contains("nb-stale"))

        val parsed = BackupParser.parse(text)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        assertEquals(1, parsed.backup!!.preview.counts.notebooks)
        assertEquals(1, parsed.backup!!.preview.counts.notebookPages)

        val staged = parsedBackupToStagedImport(parsed.backup!!)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        val sections = staged.backupSections!!
        assertTrue(sections.studySystemsPresent)
        assertEquals(studySystems(), sections.studySystems)
        assertEquals(35, sections.productivity.dailyGoal)
        assertEquals(
            listOf("j-1"),
            sections.productivity.journal.map { it.stringOrNull("id") },
        )
        // Unknown journal fields survive.
        assertEquals(
            "session-1",
            sections.productivity.journal[0].stringOrNull("sessionId"),
        )
        assertEquals(1, sections.notebooks.notebookCount)
        assertEquals(1, sections.notebooks.pageCount)
        val page = (sections.notebooks.notes["pages"] as JsonArray)[0]
            as JsonObject
        assertEquals(2, (page["elements"] as JsonArray).size)

        // No section is staged as a blob; markers record promotion.
        val blobKeys = staged.opaqueBlobs.map { it.blobKey }.toSet()
        assertFalse("notes" in blobKeys)
        assertFalse("state:journal" in blobKeys)
        assertFalse("envelope:studySystems" in blobKeys)
        assertTrue(BackupSectionMarkers.PRODUCTIVITY_PROMOTED in blobKeys)
        assertTrue(BackupSectionMarkers.NOTEBOOKS_PROMOTED in blobKeys)

        // Achievements union into progress + settings goal mirror.
        val progressPayload = parseJsonObjectOrNull(
            staged.progress!!.payloadJson,
        )!!
        assertEquals(
            setOf("first-deck", "hundred"),
            progressPayload.stringList("unlockedAchievements").toSet(),
        )
        assertTrue(staged.settingsJson!!.contains("\"dailyGoal\":35"))

        // Re-export from the staged sections is a fixed point.
        val reExported = buildBackupExportText(
            exportInput(
                blobs = staged.opaqueBlobs
                    .associate { it.blobKey to it.blobJson },
                study = sections.studySystems,
                productivity = sections.productivity,
                notebooks = sections.notebooks.notes,
            ),
        )
        val reparsed = BackupParser.parse(reExported)
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        val restaged = parsedBackupToStagedImport(reparsed.backup!!)
        assertEquals(sections.studySystems, restaged.backupSections!!.studySystems)
        assertEquals(
            sections.productivity,
            restaged.backupSections.productivity,
        )
        assertEquals(
            sections.notebooks.notes,
            restaged.backupSections.notebooks.notes,
        )
    }

    @Test fun webBackupWithoutStudySystemsRestoresEmptyHistory() {
        val webBackup = """
            {"kind": "knowly-backup", "version": 2,
             "state": {"version": 9, "decks": [], "courses": [],
               "modules": [], "history": [],
               "settings": {"dailyGoal": 15},
               "progress": {"unlockedAchievements": ["night-owl"]},
               "journal": [{"id": "j-web", "createdAt": 5,
                            "title": "Web entry", "mood": "great"}]},
             "notes": {"notebooks": [{"id": "nb-web", "pageIds": []}],
                       "pages": []},
             "localContent": {"restorePoints": [], "modulePrintPages": {}},
             "avatar": null, "wallpaper": null}
        """.trimIndent()
        val parsed = BackupParser.parse(webBackup)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        val sections = staged.backupSections!!
        assertFalse(sections.studySystemsPresent)
        assertTrue(sections.studySystems.examAttempts.isEmpty())
        assertTrue(sections.studySystems.focusBlocks.isEmpty())
        // Progress-only unlock recovered with unknown timestamp.
        assertEquals(
            listOf(AchievementUnlockBackup("night-owl", 0L)),
            sections.studySystems.achievementUnlocks,
        )
        assertEquals(15, sections.productivity.dailyGoal)
        assertEquals(1, sections.productivity.journal.size)
        assertEquals(1, sections.notebooks.notebookCount)
    }

    @Test fun damagedSectionEntriesAreDroppedOrRepaired() {
        val damaged = """
            {"kind": "knowly-backup", "version": 2,
             "state": {"version": 9, "decks": [], "courses": [],
               "modules": [], "history": [],
               "settings": {"dailyGoal": "lots"},
               "progress": {},
               "journal": [
                 {"id": "j-1", "createdAt": 10, "mood": "ecstatic"},
                 {"id": "j-1", "createdAt": 20, "title": "duplicate"},
                 {"createdAt": 30, "title": "no id, kept"},
                 "garbage", 42
               ]},
             "notes": {
               "notebooks": [
                 {"id": "nb-1", "pageIds": ["pg-1", "pg-gone"]},
                 {"id": "nb-1", "title": "duplicate"},
                 {"title": "no id"}
               ],
               "pages": [
                 {"id": "pg-1", "notebookId": "nb-1", "elements": [
                   {"id": "e1", "type": "image", "src": "media:md_123"},
                   {"id": "e2", "type": "image",
                    "src": "javascript:alert(1)"},
                   {"id": "e3", "type": "text", "text": "keep me"}
                 ], "background": "http://example.com/x.png"},
                 {"id": "pg-orphan", "notebookId": "nb-missing"},
                 {"id": "pg-1", "notebookId": "nb-1"}
               ]},
             "localContent": {"restorePoints": [], "modulePrintPages": {}},
             "avatar": null, "wallpaper": null,
             "studySystems": {"version": 1,
               "examAttempts": [
                 {"sessionId": "s1", "total": 5, "correct": 9,
                  "accuracyPercent": 400},
                 {"sessionId": "s1", "total": 5, "correct": 5},
                 {"total": 5, "correct": 5}
               ],
               "learningPaths": [
                 {"id": "p1", "deckId": "d1", "nodes": [
                   {"id": "n1", "title": "N", "cardKeys": ["a", 3],
                    "state": "DONE"},
                   {"title": "no id"}
                 ]},
                 {"id": "p2"}
               ],
               "achievementUnlocks": [
                 {"id": "hundred", "unlockedAtMs": 900},
                 {"id": "hundred", "unlockedAtMs": 500},
                 {"unlockedAtMs": 1}
               ],
               "focusBlocks": [
                 {"workMs": 1000, "finishedAtMs": 10},
                 {"id": "f-neg", "workMs": -5, "finishedAtMs": 10},
                 {"id": "f-zero", "workMs": 0, "finishedAtMs": 10}
               ]}}
        """.trimIndent()
        val parsed = BackupParser.parse(damaged)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        val sections = staged.backupSections!!
        assertTrue(sections.droppedEntries > 0)
        assertTrue(sections.sanitizedMedia >= 3)

        // Goal repaired to default; journal deduped, mood repaired,
        // id-less entry kept with a minted id, newest first.
        assertEquals(DEFAULT_DAILY_GOAL, sections.productivity.dailyGoal)
        assertEquals(3, sections.productivity.journal.size)
        assertEquals(
            "no id, kept",
            sections.productivity.journal[0].stringOrNull("title"),
        )
        val first = sections.productivity.journal
            .first { it.stringOrNull("id") == "j-1" }
        assertEquals("okay", first.stringOrNull("mood"))

        // Only the portable page survives, unsafe media stripped.
        assertEquals(1, sections.notebooks.notebookCount)
        assertEquals(1, sections.notebooks.pageCount)
        val page = (sections.notebooks.notes["pages"] as JsonArray)[0]
            as JsonObject
        assertNull(page["background"])
        val elements = page["elements"] as JsonArray
        assertEquals(1, elements.size)
        assertEquals(
            "keep me",
            (elements[0] as JsonObject).stringOrNull("text"),
        )
        val meta = (sections.notebooks.notes["notebooks"] as JsonArray)[0]
            as JsonObject
        assertEquals(listOf("pg-1"), meta.stringList("pageIds"))

        // Exam clamped + accuracy recomputed; unlock earliest wins;
        // focus id derived deterministically.
        val attempt = sections.studySystems.examAttempts.single()
        assertEquals(5, attempt.correct)
        assertEquals(100.0, attempt.accuracyPercent, 0.001)
        assertEquals(
            listOf(AchievementUnlockBackup("hundred", 500)),
            sections.studySystems.achievementUnlocks,
        )
        val focus = sections.studySystems.focusBlocks.single()
        assertEquals(derivedFocusBlockId(10, 1000, 0), focus.id)
        val path = sections.studySystems.learningPaths.single()
        val node = (path.nodes[0] as JsonObject)
        assertEquals(listOf("a"), node.stringList("cardKeys"))
        assertNull(node["state"])
    }

    @Test fun futureStudySystemsVersionRestoresEmptyNotGuessed() {
        val (data, summary) = parseStudySystemsBackup(
            parseJsonObjectOrNull(
                """{"version": 99, "examAttempts": [{"sessionId": "s"}]}""",
            ),
        )
        assertTrue(data.isEmpty)
        assertEquals(1, summary.droppedEntries)
    }

    @Test fun promotedMarkersSuppressStaleBlobsWithoutParticipant() {
        val text = buildBackupExportText(
            exportInput(
                blobs = mapOf(
                    BackupSectionMarkers.PRODUCTIVITY_PROMOTED to "true",
                    BackupSectionMarkers.NOTEBOOKS_PROMOTED to "true",
                    "state:journal" to
                        """[{"id":"stale","createdAt":1}]""",
                    "notes" to
                        """{"notebooks":[{"id":"nb-stale"}],"pages":[]}""",
                ),
                study = StudySystemsBackup(),
                productivity = null,
                notebooks = null,
            ),
        )
        assertFalse(text.contains("stale"))
        val parsed = BackupParser.parse(text)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        assertEquals(0, parsed.backup!!.preview.counts.notebooks)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        assertTrue(staged.backupSections!!.productivity.journal.isEmpty())
        // Explicit empty study section wins over the stale envelope
        // blob; only the progress-carried unlock is recovered.
        assertTrue(staged.backupSections.studySystems.examAttempts.isEmpty())
        assertTrue(staged.backupSections.studySystems.focusBlocks.isEmpty())
        assertEquals(
            listOf(AchievementUnlockBackup("first-deck", 0L)),
            staged.backupSections.studySystems.achievementUnlocks,
        )
    }

    @Test fun recoverySnapshotCodecRoundTripsAndRejectsDamage() {
        val snapshot = ExternalBackupSnapshot(
            studySystems = studySystems(),
            productivity = ProductivityBackup(
                35, listOf(journalEntry("j-1", 100)),
            ).toJson(),
            notebooks = notesJson(),
        )
        assertEquals(
            snapshot,
            ExternalBackupSnapshot.fromJsonText(snapshot.toJsonText()),
        )
        assertNull(ExternalBackupSnapshot.fromJsonText("not json"))
        assertNull(ExternalBackupSnapshot.fromJsonText("""{"version": 99}"""))
        assertNull(ExternalBackupSnapshot.fromJsonText(null))
    }

    @Test fun snapshotParticipantPrepareCommitRollback() = runBlocking {
        var stored: kotlinx.serialization.json.JsonElement? =
            ProductivityBackup(20, listOf(journalEntry("old", 1))).toJson()
        val seenProfiles = mutableListOf<AppProfile>()
        val participant = SnapshotBackupParticipant(
            section = BackupSection.PRODUCTIVITY,
            export = { profile ->
                seenProfiles += profile
                stored
            },
            replace = { profile, payload ->
                seenProfiles += profile
                stored = payload
            },
        )
        val replacement = ProductivityBackup(
            40, listOf(journalEntry("new", 2)),
        ).toJson()

        // Rollback without commit changes nothing.
        participant.prepareReplace(AppProfile.LOCAL, replacement).rollback()
        assertEquals(
            listOf("old"),
            productivityFromParticipantPayload(stored)
                .journal.map { it.stringOrNull("id") },
        )

        // Commit swaps; rollback after commit restores the recovery copy.
        val prepared = participant.prepareReplace(
            AppProfile.LOCAL, replacement,
        )
        prepared.commit()
        assertEquals(
            listOf("new"),
            productivityFromParticipantPayload(stored)
                .journal.map { it.stringOrNull("id") },
        )
        prepared.rollback()
        assertEquals(
            listOf("old"),
            productivityFromParticipantPayload(stored)
                .journal.map { it.stringOrNull("id") },
        )
        assertTrue(seenProfiles.all { it == AppProfile.LOCAL })
    }

    @Test fun backupSectionsRejectedOnDeckImport() {
        val problems = validateStagedImport(
            StagedImport(
                profileId = "local",
                source = GenerationSource.DECK_IMPORT,
                backupSections = ParsedBackupSections(),
            ),
        )
        assertTrue(problems.any { it.contains("backup sections") })
    }

    @Test fun migration45StatementsCoverCompositePkAndSnapshots() {
        val statements =
            io.github.frxdwashere.knowly.data.library.db
                .KnowlyDatabaseFactory.MIGRATION_4_5_STATEMENTS
        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("PRIMARY KEY(`profile`, `session_id`)"))
        assertTrue(joined.contains("backup_recovery_snapshot"))
        assertTrue(joined.contains("ADD COLUMN `block_id`"))
        // Existing attempts are copied, not dropped.
        assertTrue(joined.contains("INSERT INTO `exam_attempt_new`"))
    }
}
