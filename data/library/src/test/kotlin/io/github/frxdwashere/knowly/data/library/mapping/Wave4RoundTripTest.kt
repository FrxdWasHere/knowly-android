package io.github.frxdwashere.knowly.data.library.mapping

import io.github.frxdwashere.knowly.core.contracts.BackupParser
import io.github.frxdwashere.knowly.core.contracts.StrictImportParser
import io.github.frxdwashere.knowly.core.model.Progress
import io.github.frxdwashere.knowly.data.library.importing.validateStagedImport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 4 slice A mapping regressions (C1 identity, H1 duplicate ids,
 * H3 answer-history round-trip, M1/M2 preservation edges). On Wave 3:
 * same-title decks shared a slug id and replaced each other, a
 * generated question id colliding with an authored one aborted the
 * whole restore, and answer history vanished on export.
 */
class Wave4RoundTripTest {

    private fun strictDeck(title: String, question: String, answer: String): String = """
        {"title": "$title", "subject": "Math", "questions": [
          {"id": "q1", "type": "flashcard", "question": "$question",
           "answer": "$answer"}
        ]}
    """.trimIndent()

    @Test fun sameTitleDifferentContentGetsDifferentDeckIds() {
        fun stagedId(json: String): String {
            val parsed = StrictImportParser.parse(json)
            assertTrue(parsed.report.errors.toString(), parsed.isValid)
            return deckDtoToStagedImport(parsed.deck!!).decks[0].deckId
        }
        val a = stagedId(strictDeck("Math 10!", "2+2?", "4"))
        val b = stagedId(strictDeck("Math 10?", "3+3?", "6"))
        val sameTitleDifferentContent = stagedId(strictDeck("Math 10!", "9+9?", "18"))
        assertNotEquals(a, b)
        assertNotEquals(a, sameTitleDifferentContent)
        // Identical content re-imports onto the same id (replace +
        // preserve), deterministically.
        assertEquals(a, stagedId(strictDeck("Math 10!", "2+2?", "4")))
        // Titles differing only after the 64-char slug truncation.
        val longPrefix = "A".repeat(70)
        assertNotEquals(
            stagedId(strictDeck(longPrefix + " Alpha", "Q?", "A")),
            stagedId(strictDeck(longPrefix + " Beta", "Q?", "A")),
        )
    }

    @Test fun backupWithGeneratedQuestionIdCollisionRestores() {
        // Authored id "deck-1-q2" plus a missing id at index 1 whose
        // generated id would be exactly "deck-1-q2" (H1 abort on Wave 3).
        val backupJson = """
            {"kind": "knowly-backup", "version": 2,
             "state": {"version": 9, "decks": [
               {"id": "deck-1", "title": "D", "subject": "S",
                "questions": [
                  {"id": "deck-1-q2", "type": "flashcard",
                   "question": "First?", "answer": "A"},
                  {"type": "flashcard", "question": "Second?",
                   "answer": "B"},
                  {"id": "deck-1-q2", "type": "flashcard",
                   "question": "Third?", "answer": "C"}
                ],
                "bookmarks": ["deck-1-q2"],
                "srs": {"deck-1-q2": {"ease": 2.5, "interval": 1,
                  "due": 100, "reps": 1, "lapses": 0,
                  "lastReviewed": 50, "streak": 1, "futureSrsField": 7}}}
             ], "courses": [], "modules": [], "settings": {},
             "progress": {}, "history": []},
             "notes": {"notebooks": [], "pages": []},
             "localContent": {"restorePoints": [], "modulePrintPages": {}},
             "avatar": null, "wallpaper": null}
        """.trimIndent()
        val parsed = BackupParser.parse(backupJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        val ids = staged.questions.map { it.questionId }
        assertEquals(ids.size, ids.toSet().size)
        assertEquals("deck-1-q2", ids[0]) // first copy keeps id + state
        // Bookmark/SRS stayed on the first copy; unknown SRS field kept.
        val card = staged.srsCards.single()
        assertEquals("deck-1-q2", card.questionId)
        assertTrue(card.bookmarked)
        assertTrue(card.payloadJson!!.contains("futureSrsField"))
    }

    @Test fun answerHistorySurvivesBackupRoundTripFieldByField() {
        val events = listOf(
            ExportAnswerHistoryInput(
                eventId = "evt-1", deckId = "deck-1", questionId = "q1",
                sessionId = "session-1", answeredAtMs = 1797638400000L,
                correct = true, grade = "good", responseMs = 4200L,
                xpAwarded = 10,
                payloadJson = """{"eventId":"evt-1","comboAfter":3}""",
            ),
            ExportAnswerHistoryInput(
                eventId = "evt-2", deckId = "deck-1", questionId = "q2",
                sessionId = null, answeredAtMs = 1797638460000L,
                correct = null, grade = null, responseMs = null,
                xpAwarded = 0, payloadJson = null,
            ),
            ExportAnswerHistoryInput(
                eventId = "evt-3", deckId = "deck:x", questionId = "q:y",
                sessionId = "session-2", answeredAtMs = 1797638520000L,
                correct = false, grade = "again", responseMs = 900L,
                xpAwarded = 2, payloadJson = "not json",
            ),
        )
        val text = buildBackupExportText(
            BackupExportInput(
                decks = emptyList(),
                progress = Progress(),
                progressPayloadJson = null,
                settingsJson = null,
                opaqueBlobs = emptyMap(),
                historyEntryJson = emptyList(),
                answerHistory = events,
                appVersion = "0.1.0-dev",
                createdAtIso = "2026-12-20T00:00:00Z",
            ),
        )
        assertTrue(text.contains("\"answerHistory\""))
        val reparsed = BackupParser.parse(text)
        assertTrue(reparsed.report.errors.toString(), reparsed.isValid)
        val staged = parsedBackupToStagedImport(reparsed.backup!!)
        assertEquals(emptyList<String>(), validateStagedImport(staged))
        assertEquals(events.size, staged.answerHistory.size)
        for ((expected, actual) in events.zip(staged.answerHistory)) {
            assertEquals(expected.eventId, actual.eventId)
            assertEquals(expected.deckId, actual.deckId)
            assertEquals(expected.questionId, actual.questionId)
            assertEquals(expected.sessionId, actual.sessionId)
            assertEquals(expected.answeredAtMs, actual.answeredAtMs)
            assertEquals(expected.correct, actual.correct)
            assertEquals(expected.grade, actual.grade)
            assertEquals(expected.responseMs, actual.responseMs)
            assertEquals(expected.xpAwarded, actual.xpAwarded)
        }
        // Payload object round-trips; non-JSON payload string too.
        assertTrue(staged.answerHistory[0].payloadJson!!.contains("comboAfter"))
        assertEquals("not json", staged.answerHistory[2].payloadJson)
        // Modelled, not left as an opaque blob.
        assertFalse(
            staged.opaqueBlobs.any { it.blobKey == "envelope:answerHistory" },
        )
    }

    @Test fun oldBackupWithoutAnswerHistoryImportsWithEmptyHistory() {
        val oldBackup = """
            {"kind": "knowly-backup", "version": 2,
             "state": {"version": 9, "decks": [], "courses": [],
               "modules": [], "settings": {}, "progress": {},
               "history": []},
             "notes": {"notebooks": [], "pages": []},
             "localContent": {"restorePoints": [], "modulePrintPages": {}},
             "avatar": null, "wallpaper": null}
        """.trimIndent()
        val parsed = BackupParser.parse(oldBackup)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        assertTrue(staged.answerHistory.isEmpty())
        assertEquals(emptyList<String>(), validateStagedImport(staged))
    }

    @Test fun potatoModeNeverSurvivesPayloadsOrOpaqueBlobs() {
        val backupJson = """
            {"kind": "knowly-backup", "version": 2,
             "state": {"version": 9, "decks": [
               {"id": "deck-1", "title": "D", "subject": "S",
                "potatoMode": true,
                "questions": [
                  {"id": "q1", "type": "flashcard", "question": "Q?",
                   "answer": "A", "potatoMode": true}
                ]}
             ], "courses": [], "modules": [], "settings": {},
             "progress": {"xp": 1, "potatoMode": true}, "history": [],
             "futureState": {"potatoMode": true, "keep": 1}},
             "notes": {"notebooks": [], "pages": [], "potatoMode": true},
             "localContent": {"restorePoints": [], "modulePrintPages": {}},
             "avatar": null, "wallpaper": null,
             "futureEnvelope": {"potatoMode": true, "keep": 2}}
        """.trimIndent()
        val parsed = BackupParser.parse(backupJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        val stored = buildString {
            append(staged.decks[0].payloadJson)
            append(staged.questions[0].payloadJson)
            append(staged.progress!!.payloadJson)
            staged.opaqueBlobs.forEach { append(it.blobJson) }
            append(staged.settingsJson)
        }
        assertFalse(stored.contains("potatoMode"))
        assertTrue(stored.contains("keep"))
    }

    @Test fun stripPotatoModeHandlesDeepNestingIteratively() {
        var element: kotlinx.serialization.json.JsonElement =
            parseJsonObjectOrNull("""{"potatoMode": true, "keep": 1}""")!!
        repeat(400) {
            element = kotlinx.serialization.json.JsonObject(
                mapOf("nested" to element),
            )
        }
        val stripped = stripPotatoMode(element).toString()
        assertFalse(stripped.contains("potatoMode"))
        assertTrue(stripped.contains("keep"))
    }

    @Test fun orphanSrsFlagsSurviveBackupRestore() {
        // C1/N2: a card whose question was removed by a deck update is
        // retained as an orphan; backup/restore must not drop it.
        val backupJson = """
            {"kind": "knowly-backup", "version": 2,
             "state": {"version": 9, "decks": [
               {"id": "deck-1", "title": "D", "subject": "S",
                "questions": [
                  {"id": "q1", "type": "flashcard",
                   "question": "First?", "answer": "A"}
                ],
                "srs": {"gone": {"ease": 2.6, "interval": 6, "due": 123,
                                 "reps": 3, "lapses": 1,
                                 "lastReviewed": 100, "streak": 2}},
                "bookmarks": ["gone"],
                "notes": {"gone": "remember this"}}
             ], "courses": [], "modules": [], "settings": {},
             "progress": {}, "history": []},
             "notes": {"notebooks": [], "pages": []},
             "localContent": {"restorePoints": [], "modulePrintPages": {}},
             "avatar": null, "wallpaper": null}
        """.trimIndent()
        val parsed = BackupParser.parse(backupJson)
        assertTrue(parsed.report.errors.toString(), parsed.isValid)
        val staged = parsedBackupToStagedImport(parsed.backup!!)
        val orphan = staged.srsCards.single { it.questionId == "gone" }
        assertEquals(3, orphan.reps)
        assertTrue(orphan.bookmarked)
        assertEquals("remember this", orphan.note)
    }
}
