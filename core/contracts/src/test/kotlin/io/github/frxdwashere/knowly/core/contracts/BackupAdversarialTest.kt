package io.github.frxdwashere.knowly.core.contracts

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Adversarial backup-restore regressions (wave slice E): duplicate
 * JSON keys are disclosed instead of silently shadowed, notebook
 * preview counts match what restore stages, and re-parsing a
 * repaired backup is a no-op.
 */
class BackupAdversarialTest {

    private fun backup(state: String, notes: String): String = """
        {"kind":"knowly-backup","version":2,
         "state":$state,
         "notes":$notes,
         "localContent":{"restorePoints":[],"modulePrintPages":{}},
         "avatar":null,"wallpaper":null}
    """.trimIndent()

    private val emptyState =
        """{"version":10,"decks":[],"courses":[],"modules":[],"history":[],"settings":{}}"""
    private val emptyNotes = """{"notebooks":[],"pages":[]}"""

    @Test fun duplicateJsonKeysAreDisclosedLastCopyWins() {
        val text = backup(
            state = """{"version":10,"decks":[],"decks":[
                {"id":"kept","title":"Kept","subject":"S","questions":[]}],
                "courses":[],"modules":[],"history":[],"settings":{}}""",
            notes = emptyNotes,
        )
        val result = BackupParser.parse(text)
        assertTrue(result.report.errors.toString(), result.isValid)
        assertEquals(listOf("kept"), result.backup!!.decks.map { it.id })
        assertTrue(
            result.report.warnings.any {
                it.code == ContractCodes.DUPLICATE_KEY
            },
        )
    }

    @Test fun duplicateAndBlankNotebookIdsDoNotInflatePreviewCounts() {
        val text = backup(
            state = emptyState,
            notes = """{"notebooks":[
                {"id":"nb-1","title":"One"},
                {"id":"nb-1","title":"Duplicate"},
                {"id":"  ","title":"Blank"}],
              "pages":[
                {"id":"pg-1","notebookId":"nb-1"},
                {"id":"pg-1","notebookId":"nb-1"},
                {"id":"","notebookId":"nb-1"}]}""",
        )
        val result = BackupParser.parse(text)
        assertTrue(result.report.errors.toString(), result.isValid)
        val backup = result.backup!!
        assertEquals(1, backup.preview.counts.notebooks)
        assertEquals(1, backup.preview.counts.notebookPages)
        assertEquals(2, backup.repairs.droppedNotebooks)
        assertEquals(2, backup.repairs.droppedNotebookPages)
        val notebooks = backup.notes["notebooks"] as JsonArray
        assertEquals(
            "One",
            (notebooks.single() as JsonObject)["title"]
                ?.let { (it as JsonPrimitive).content },
        )
    }

    @Test fun reparsingRepairedBackupIsANoOp() {
        val text = backup(
            state = """{"version":10,"decks":[
                {"id":"d1","title":"Bio","subject":"Science","questions":[
                  {"id":"q1","type":"multiple-choice","question":"2+2?",
                   "options":["3","4"],"answer":"4"},
                  {"id":"q2","type":"essay","question":"Discuss cells.",
                   "answer":"Model answer"}]}],
                "courses":[],"modules":[],"history":[],"settings":{}}""",
            notes = """{"notebooks":[{"id":"nb-1"}],
              "pages":[{"id":"pg-1","notebookId":"nb-1"}]}""",
        )
        val first = BackupParser.parse(text)
        assertTrue(first.report.errors.toString(), first.isValid)
        val parsed = first.backup!!
        // Rebuild an envelope from the repaired parts, as export does.
        val rebuilt = buildJsonObject {
            put("kind", "knowly-backup")
            put("version", 2)
            put("state", parsed.state)
            put("notes", parsed.notes)
            put("localContent", parsed.localContent)
            put("avatar", JsonPrimitive(null as String?))
            put("wallpaper", JsonPrimitive(null as String?))
        }.toString()
        val second = BackupParser.parse(rebuilt)
        assertTrue(second.report.errors.toString(), second.isValid)
        // Counts match except cards: the essay now rides the
        // preserved side channel, which Android manifests do not
        // count as deck cards (documented BackupParser asymmetry).
        assertEquals(parsed.preview.counts.decks, second.backup!!.preview.counts.decks)
        assertEquals(2, parsed.preview.counts.cards)
        assertEquals(1, second.backup.preview.counts.cards)
        assertEquals(
            parsed.preview.counts.notebooks,
            second.backup.preview.counts.notebooks,
        )
        assertEquals(parsed.state, second.backup.state)
        assertEquals(parsed.notes, second.backup.notes)
        assertEquals(
            parsed.decks.map { it.id to it.questions.map { q -> q.id } },
            second.backup.decks.map { it.id to it.questions.map { q -> q.id } },
        )
    }
}
