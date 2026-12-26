package io.github.frxdwashere.knowly.data.library.backup

import io.github.frxdwashere.knowly.data.library.db.KnowlyDatabaseFactory
import io.github.frxdwashere.knowly.data.library.db.PreservedExamQuestionShadowEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3 storage split: shadow rows mirror the preserved blob
 * exactly (blob authoritative, rows derived). The DAO seams that
 * rewrite rows on every blob write, backfill them on read, and
 * sweep every generation need Room, which this module's host
 * tests do not run; these tests pin the derivation, the
 * parity/rewrite decision, and the all-generations backfill
 * plan those seams call, the blob transforms the import /
 * editor-save / backup-restore paths feed them, and the
 * additive migration.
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
    fun `parity holds for derived rows in any order`() {
        val rows = preservedShadowRows("gen-1", blob)
        assertTrue(preservedShadowsInParity("gen-1", blob, rows))
        assertTrue(
            preservedShadowsInParity("gen-1", blob, rows.reversed()),
        )
        assertNull(preservedShadowRewrite("gen-1", blob, rows))
    }

    @Test
    fun `missing rows for a pre-v7 blob rewrite from the blob`() {
        // Pre-v7 generation: blob present, no shadow rows yet.
        assertFalse(preservedShadowsInParity("gen-1", blob, emptyList()))
        assertEquals(
            preservedShadowRows("gen-1", blob),
            preservedShadowRewrite("gen-1", blob, emptyList()),
        )
    }

    @Test
    fun `same-count stale rows are not parity`() {
        // A count-only check would pass this set: same size, one
        // entry's content drifted from the blob.
        val rows = preservedShadowRows("gen-1", blob).toMutableList()
        rows[0] = rows[0].copy(rawEntryJson = """{"container":"deck"}""")
        assertFalse(preservedShadowsInParity("gen-1", blob, rows))
        assertEquals(
            preservedShadowRows("gen-1", blob),
            preservedShadowRewrite("gen-1", blob, rows),
        )
    }

    @Test
    fun `identity column drift alone is not parity`() {
        val rows = preservedShadowRows("gen-1", blob).toMutableList()
        rows[1] = rows[1].copy(wireType = "computation")
        assertFalse(preservedShadowsInParity("gen-1", blob, rows))
        assertTrue(preservedShadowRewrite("gen-1", blob, rows) != null)
    }

    @Test
    fun `stale rows beside an absent or empty blob clear`() {
        val rows = preservedShadowRows("gen-1", blob)
        for (gone in listOf(null, "", "[]", "not json")) {
            assertFalse(preservedShadowsInParity("gen-1", gone, rows))
            assertTrue(
                preservedShadowRewrite("gen-1", gone, rows)!!.isEmpty(),
            )
        }
        // No blob and no rows is already parity: nothing to write.
        assertTrue(preservedShadowsInParity("gen-1", null, emptyList()))
        assertNull(preservedShadowRewrite("gen-1", null, emptyList()))
        assertNull(preservedShadowRewrite("gen-1", "[]", emptyList()))
    }

    @Test
    fun `rows of another generation are not parity`() {
        val rows = preservedShadowRows("gen-other", blob)
        assertFalse(preservedShadowsInParity("gen-1", blob, rows))
        assertEquals(
            preservedShadowRows("gen-1", blob),
            preservedShadowRewrite("gen-1", blob, rows),
        )
    }

    private val otherBlob = """
        [{"container":"deck","containerId":"deck-2","question":{
          "id":"q-1","type":"essay","question":"Why?",
          "answer":"Model"}}]
    """.trimIndent()

    /** In-memory apply of a plan, mirroring the DAO sweep. */
    private fun applyPlan(
        existing: Map<String, List<PreservedExamQuestionShadowEntity>>,
        plan: PreservedShadowBackfillPlan,
    ): Map<String, List<PreservedExamQuestionShadowEntity>> {
        val next = existing.toMutableMap()
        for ((generationId, rows) in plan.rewrites) {
            if (rows.isEmpty()) {
                next.remove(generationId)
            } else {
                next[generationId] = rows
            }
        }
        return next
    }

    @Test
    fun `sweep plan covers never-read orphan and stale generations`() {
        // gen-never-read: pre-v7 blob, no rows, never read since
        // v7 — the gap backfill-on-read cannot close.
        // gen-orphan-blob: blob with no generations-table entry.
        // gen-stale: rows beside a deleted blob (must clear).
        // gen-parity: already mirrored. gen-empty: neither.
        val parityRows = preservedShadowRows("gen-parity", otherBlob)
        val staleRows = preservedShadowRows("gen-stale", otherBlob)
        val plan = preservedShadowBackfillPlan(
            generationIds = listOf(
                "gen-parity", "gen-never-read", "gen-empty",
                "gen-stale", "gen-never-read",
            ),
            preservedBlobsByGeneration = mapOf(
                "gen-never-read" to blob,
                "gen-parity" to otherBlob,
                "gen-orphan-blob" to otherBlob,
            ),
            existingRowsByGeneration = mapOf(
                "gen-parity" to parityRows,
                "gen-stale" to staleRows,
            ),
        )
        // Checked set is the sorted union of all three sources,
        // duplicates collapsed.
        assertEquals(
            listOf(
                "gen-empty", "gen-never-read", "gen-orphan-blob",
                "gen-parity", "gen-stale",
            ),
            plan.checkedGenerationIds,
        )
        // Only out-of-parity generations rewrite, in sorted order.
        assertEquals(
            listOf("gen-never-read", "gen-orphan-blob", "gen-stale"),
            plan.rewrites.keys.toList(),
        )
        assertEquals(
            preservedShadowRows("gen-never-read", blob),
            plan.rewrites["gen-never-read"],
        )
        assertEquals(
            preservedShadowRows("gen-orphan-blob", otherBlob),
            plan.rewrites["gen-orphan-blob"],
        )
        // Stale rows beside a gone blob clear, not survive.
        assertTrue(plan.rewrites.getValue("gen-stale").isEmpty())
        assertEquals(5, plan.report.checkedGenerations)
        assertEquals(3, plan.report.rewrittenGenerations)
        assertEquals(
            preservedShadowRows("gen-never-read", blob).size + 1,
            plan.report.rowsWritten,
        )
    }

    @Test
    fun `sweep plan is idempotent once applied`() {
        val blobs = mapOf(
            "gen-a" to blob,
            "gen-b" to otherBlob,
            // Corrupt blob derives zero rows; its stale rows
            // clear and stay cleared (blob itself untouched).
            "gen-corrupt" to "not json",
        )
        val existing = mapOf(
            "gen-b" to preservedShadowRows("gen-b", otherBlob)
                .map { it.copy(wireType = "computation") },
            "gen-corrupt" to
                preservedShadowRows("gen-corrupt", otherBlob),
        )
        val first = preservedShadowBackfillPlan(
            listOf("gen-a", "gen-b", "gen-corrupt"), blobs, existing,
        )
        assertEquals(3, first.report.rewrittenGenerations)
        assertTrue(first.rewrites.getValue("gen-corrupt").isEmpty())
        val second = preservedShadowBackfillPlan(
            listOf("gen-a", "gen-b", "gen-corrupt"),
            blobs,
            applyPlan(existing, first),
        )
        assertEquals(first.checkedGenerationIds, second.checkedGenerationIds)
        assertTrue(second.rewrites.isEmpty())
        assertEquals(0, second.report.rewrittenGenerations)
        assertEquals(0, second.report.rowsWritten)
        // Every checked generation is in exact parity afterwards.
        val applied = applyPlan(existing, first)
        for (generationId in second.checkedGenerationIds) {
            assertTrue(
                preservedShadowsInParity(
                    generationId,
                    blobs[generationId],
                    applied[generationId].orEmpty(),
                ),
            )
        }
    }

    @Test
    fun `sweep plan derives from blob never from existing rows`() {
        // Rows claiming content the blob does not carry lose:
        // the rewrite is a fresh derivation from the blob.
        val lyingRows = preservedShadowRows("gen-a", otherBlob)
        val plan = preservedShadowBackfillPlan(
            generationIds = listOf("gen-a"),
            preservedBlobsByGeneration = mapOf("gen-a" to blob),
            existingRowsByGeneration = mapOf("gen-a" to lyingRows),
        )
        assertEquals(
            preservedShadowRows("gen-a", blob),
            plan.rewrites["gen-a"],
        )
    }

    @Test
    fun `sweep plan restamps rows filed under another generation`() {
        val misfiled = preservedShadowRows("gen-other", otherBlob)
        val plan = preservedShadowBackfillPlan(
            generationIds = listOf("gen-a"),
            preservedBlobsByGeneration = mapOf("gen-a" to otherBlob),
            existingRowsByGeneration = mapOf("gen-a" to misfiled),
        )
        assertEquals(
            preservedShadowRows("gen-a", otherBlob),
            plan.rewrites["gen-a"],
        )
    }

    @Test
    fun `empty sweep plan checks and rewrites nothing`() {
        val plan = preservedShadowBackfillPlan(
            emptyList(), emptyMap(), emptyMap(),
        )
        assertTrue(plan.checkedGenerationIds.isEmpty())
        assertTrue(plan.rewrites.isEmpty())
        assertEquals(
            PreservedShadowBackfillReport(0, 0, 0), plan.report,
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
