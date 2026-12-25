package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3 storage split: shadow rows mirror the preserved blob
 * exactly (blob authoritative, rows derived). The DAO seam that
 * rewrites rows on every blob write needs Room, which this
 * module's host tests do not run; these tests pin the derivation
 * the seam calls, the blob transforms the import / editor-save /
 * backup-restore paths feed it, and the additive migration.
 */
class PreservedShadowRowsTest {

    private val blob = """
        [
          {"container":"deck","containerId":"deck-1","position":2,"question":{
            "id":"q-comp","type":"computation","question":"6 * 7?",
            "answer":"42","numeric":{"value":42,"tolerance":0.5}}},
          {"container":"lesson","containerId":"lesson-1","question":{
            "id":"q-essay","type":"essay","question":"Discuss.",
            "answer":"Model","__knowlyAuthoredPosition":5}},
          {"container":"deck","containerId":"deck-1","question":{
            "id":"q-comp","type":"computation","question":"dup?",
            "answer":"1","numeric":{"value":1}}},
          {"container":"module","containerId":"mod-1","question":{
            "id":"  ","type":"diagram-labelling","question":"Label."}},
          {"nope":true},
          "junk",
          42
        ]
    """.trimIndent()

    @Test
    fun `shadow rows mirror every blob entry in order`() {
        val rows = preservedShadowRows("gen-1", blob)
        val entries = Json.parseToJsonElement(blob) as JsonArray
        assertEquals(entries.size, rows.size)
        assertEquals(entries.indices.toList(), rows.map { it.entryIndex })
        assertTrue(rows.all { it.generationId == "gen-1" })
        // Raw entry JSON reassembles the blob array exactly.
        assertEquals(
            entries,
            JsonArray(rows.map { Json.parseToJsonElement(it.rawEntryJson) }),
        )
    }

    @Test
    fun `identity columns project container question type position`() {
        val rows = preservedShadowRows("gen-1", blob)
        assertEquals("deck", rows[0].containerKind)
        assertEquals("deck-1", rows[0].containerId)
        assertEquals("q-comp", rows[0].questionId)
        assertEquals("computation", rows[0].wireType)
        assertEquals(2, rows[0].authoredPosition)
        // Position mirrored inside the question object is read too.
        assertEquals(5, rows[1].authoredPosition)
        assertEquals("essay", rows[1].wireType)
        // Duplicate authored ids are mirrored, not collapsed:
        // entry_index is the row key, not the question id.
        assertEquals("q-comp", rows[2].questionId)
        assertNull(rows[2].authoredPosition)
        // Blank question id extracts as absent; type still mirrors.
        assertNull(rows[3].questionId)
        assertEquals("diagram-labelling", rows[3].wireType)
        // Malformed entries keep a row with null identity.
        for (row in rows.drop(4)) {
            assertNull(row.containerKind)
            assertNull(row.containerId)
            assertNull(row.questionId)
            assertNull(row.wireType)
            assertNull(row.authoredPosition)
        }
    }

    @Test
    fun `blank corrupt and non-array blobs derive zero rows`() {
        assertTrue(preservedShadowRows("gen-1", null).isEmpty())
        assertTrue(preservedShadowRows("gen-1", "").isEmpty())
        assertTrue(preservedShadowRows("gen-1", "  ").isEmpty())
        assertTrue(preservedShadowRows("gen-1", "not json").isEmpty())
        assertTrue(preservedShadowRows("gen-1", """{"a":1}""").isEmpty())
        assertTrue(preservedShadowRows("gen-1", "[]").isEmpty())
    }

    @Test
    fun `parity holds after import merge transform`() {
        // Import apply merges staged entries per container, then
        // upserts the merged blob through the DAO seam.
        val staged = """
            [{"container":"deck","containerId":"deck-9","position":0,
              "question":{"id":"q-new","type":"essay","question":"Why?",
              "answer":"Model"}}]
        """.trimIndent()
        val merged = mergePreservedEntries(blob, staged)
        assertParity("gen-2", merged)
    }

    @Test
    fun `parity holds after editor save transform`() {
        // Editor save replaces one container's entries, then
        // upserts the new blob through the DAO seam.
        val edited = replacePreservedEntries(
            blob,
            "deck",
            "deck-1",
            listOf(
                """{"id":"q-comp","type":"computation","question":"6 * 7?",""" +
                    """"answer":"42","numeric":{"value":42,"tolerance":0.5}}""",
            ),
        )
        assertTrue(edited != null)
        assertParity("gen-3", edited)
    }

    @Test
    fun `parity holds for a whole restored blob`() {
        // Backup restore upserts the restored blob as-is.
        assertParity("gen-4", blob)
    }

    private fun assertParity(generationId: String, blobJson: String?) {
        val rows = preservedShadowRows(generationId, blobJson)
        val entries = Json.parseToJsonElement(blobJson!!) as JsonArray
        assertEquals(entries.size, rows.size)
        assertEquals(
            entries,
            JsonArray(rows.map { Json.parseToJsonElement(it.rawEntryJson) }),
        )
    }

    @Test
    fun `preserved blob key is the side channel key`() {
        assertEquals(
            "state:__knowlyPreservedExamQuestions",
            PRESERVED_BLOB_KEY,
        )
    }

    @Test
    fun `migration 6 to 7 is additive shadow table only`() {
        val statements = KnowlyDatabaseFactory.MIGRATION_6_7_STATEMENTS
        assertTrue(statements.isNotEmpty())
        assertTrue(
            statements.all {
                it.startsWith("CREATE TABLE IF NOT EXISTS") ||
                    it.startsWith("CREATE INDEX IF NOT EXISTS")
            },
        )
        val joined = statements.joinToString("\n")
        assertTrue(joined.contains("`preserved_exam_question_shadows`"))
        assertTrue(
            joined.contains("PRIMARY KEY(`generation_id`, `entry_index`)"),
        )
        assertFalse(joined.contains("DROP"))
        assertFalse(joined.contains("ALTER"))
        assertFalse(joined.contains("UPDATE"))
        assertFalse(joined.contains("INSERT"))
    }
}
